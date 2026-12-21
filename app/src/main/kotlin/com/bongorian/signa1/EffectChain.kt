package com.bongorian.signa1

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/** Ordered GPU passes. Each pass reads the previous result, never its own attachment. */
internal class EffectChain(private val source: String, private val supportsExternal: Boolean) {
    private class Scalar(val location: Int) {
        var initialized = false
        var bits = 0
    }

    private class Program(val id: Int) {
        val position = GLES20.glGetAttribLocation(id, "p")
        val sampler = GLES20.glGetUniformLocation(id, "cam")
        val matrix = GLES20.glGetUniformLocation(id, "st")
        val sourceSize = GLES20.glGetUniformLocation(id, "sourceSize")
        val scalars = HashMap<String, Scalar>()
        var initialized = false
        val transform = FloatArray(16)
        var sourceW = 0
        var sourceH = 0

        private fun bindScalars(values: Map<String, Float>) {
            for ((name, value) in values) bindScalar(name, value)
        }

        private fun bindScalar(name: String, value: Float) {
            val scalar = scalars.getOrPut(name) { Scalar(GLES20.glGetUniformLocation(id, name)) }
            if (scalar.location < 0) return
            val bits = value.toRawBits()
            if (!scalar.initialized || scalar.bits != bits) {
                GLES20.glUniform1f(scalar.location, value)
                scalar.bits = bits
                scalar.initialized = true
            }
        }

        fun bindHistory(history: StreamHistory) {
            if (!initialized) GLES20.glUniform1i(GLES20.glGetUniformLocation(id, "prior"), 1)
            bindScalar("historyStep", history.step)
            bindScalar("historyClock", history.clock)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, history.buffer.texture)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }

        fun bindDamage(node: FaultNode) {
            // The preceding physical stage may use its own grainSeed.
            bindScalar("identitySeed", node.get("identitySeed"))
            bindScalar("pixelDensity", node.get("pixelDensity"))
            bindScalar("columnDensity", node.get("columnDensity"))
            bindScalar("hotFraction", node.get("hotFraction"))
            bindScalar("hotValue", node.get("hotValue"))
            bindScalar("sensorNoise", 0f)
        }

        fun bind(node: FaultNode?, matrixValue: FloatArray, w: Int, h: Int) {
            // Uniform values belong to this private GL program and survive program switches.
            if (!initialized) GLES20.glUniform1i(sampler, 0)
            if (!initialized || transform.indices.any {
                    transform[it].toRawBits() != matrixValue[it].toRawBits()
                }) {
                GLES20.glUniformMatrix4fv(matrix, 1, false, matrixValue, 0)
                matrixValue.copyInto(transform, endIndex = 16)
            }
            if (!initialized || sourceW != w || sourceH != h) {
                GLES20.glUniform2f(sourceSize, w.toFloat(), h.toFloat())
                sourceW = w
                sourceH = h
            }
            if (node != null) {
                // Retain profile-then-mechanism override order, including overlapping names.
                if (node.id == Effects.VHS || node.id == Effects.CRT) bindScalar("transportKind", node.profile["transportKind"] ?: 0f)
                if (node.id == Effects.STREAM_ERROR) bindScalar("streamKind", node.profile["streamKind"] ?: 0f)
                bindScalars(node.profile)
                bindScalars(node.mechanism)
            }
            initialized = true
        }
    }

    // One bounded, post-STREAM image. Downstream tape/display artifacts never feed back.
    private class StreamHistory {
        val buffer = SignalBuffer()
        private var stamp = Long.MIN_VALUE
        private var epoch = 0L
        private var seed = 0L
        private var width = 0
        private var height = 0
        var step = 1f
        var clock = 0f

        fun invalidate() { stamp = Long.MIN_VALUE }

        fun reset() {
            if (buffer.texture != 0) buffer.release()
            stamp = Long.MIN_VALUE
        }

        fun matches(frame: EffectState.Frame, w: Int, h: Int) = buffer.texture != 0 &&
            epoch == frame.sourceEpoch && seed == frame.temporalStream?.identity?.seed &&
            width == w && height == h

        fun prepare(frame: EffectState.Frame): Boolean {
            if (buffer.texture == 0 || stamp == Long.MIN_VALUE) return false
            val delta = frame.deliveryNs - stamp
            if (delta !in 1L..2_000_000_000L) return false
            step = (delta / 33_333_333f).coerceIn(.25f, 6f)
            clock = ((frame.deliveryNs / 33_333_333L) % 4096).toFloat()
            return true
        }

        fun store(frame: EffectState.Frame, w: Int, h: Int): Boolean {
            if (stamp == frame.deliveryNs) return false
            val scale = minOf(1f, 768f / max(w, h))
            buffer.allocate(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
            stamp = frame.deliveryNs
            epoch = frame.sourceEpoch
            seed = requireNotNull(frame.temporalStream).identity.seed
            width = w
            height = h
            return true
        }
    }

    private val history = StreamHistory()

    // Draft cancellation can run without a current EGL surface. Retire history at the next draw.
    fun discardStreamHistory() { history.invalidate() }

    fun discardLookHistory() {
        history.invalidate()
        networkValid = false
        networkSnapshot = null
    }

    private val programs = HashMap<Int, Program>()
    // SwiftShader's nominal 1:1 resample can change channel values. Keep the original
    // intermediate for software and unidentified renderers, including odd LED targets.
    private val canOmitTransfer = GpuRecommendation.kind(
        GLES20.glGetString(GLES20.GL_VENDOR).orEmpty(),
        GLES20.glGetString(GLES20.GL_RENDERER).orEmpty(),
    ) == GpuRecommendation.Kind.HARDWARE
    private var allowOverlay = canOmitTransfer
    // Ordinary and transport passes are mutually exclusive. Share their scratch targets.
    private val scratch = Array(2) { SignalBuffer() }
    internal val scratchCount: Int get() = scratch.count { it.texture != 0 }
    private val networkFrame = SignalBuffer()
    private val vertices: FloatBuffer =
        ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        vertices.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
        program(Effects.CLEAN, false)
        if (supportsExternal) program(Effects.CLEAN, true)
    }

    private fun program(fault: Int, oes: Boolean, fused: Boolean = false, temporal: Boolean = false): Program {
        require(!(oes && !supportsExternal)) { "External signal unsupported" }
        val key = (if (temporal) 2 * Effects.NAMES.size else if (fused) -fault * 2 else fault * 2) + (if (oes) 1 else 0)
        val cached = programs.get(key)
        if (cached != null) return cached
        // Specialization removes unrelated fault uniforms/branches on small ES2 GPUs.
        var shader = source.replace("uniform int mode;", "const int mode=" + fault + ";")
        if (temporal) shader = shader.replace("precision highp float;", "#define STREAM_MEMORY\nprecision highp float;")
        if (fused) shader = shader.replace("precision highp float;", "#define DAMAGE_OVERLAY\nprecision highp float;")
        if (!oes)
            shader =
                shader
                    .replace("#extension GL_OES_EGL_image_external : require", "")
                    .replace("samplerExternalOES", "sampler2D")
        val result = Program(PhotoRenderer.program(shader))
        programs[key] = result
        return result
    }

    private fun trimScratch(used: Int) {
        for (i in used until scratch.size) if (scratch[i].texture != 0) scratch[i].release()
    }

    private fun resetNetwork() {
        networkValid = false
        networkSnapshot = null
        networkFrame.release()
    }

    private var networkValid = false
    private var networkIdentity = 0L
    private val networkDelivery = NetworkDelivery()
    private var networkOutputW = 0
    private var networkOutputH = 0
    private var networkEpoch = 0L
    private var networkSnapshot: EffectState.Frame? = null

    fun renderedFrame(current: EffectState.Frame): EffectState.Frame =
        if (networkValid) networkSnapshot?.deliveredAt(current) ?: current else current

    private fun drawStage(input: Int, external: Boolean, matrix: FloatArray, node: FaultNode?,
                          sourceWidth: Int, sourceHeight: Int, destination: Int, w: Int, h: Int, temporal: Boolean = false) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, destination)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val program = program(node?.id ?: Effects.CLEAN, external, temporal = temporal)
        GLES20.glUseProgram(program.id)
        GLES20.glBindTexture(if (external) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, input)
        if (temporal) program.bindHistory(history)
        program.bind(node, matrix, sourceWidth, sourceHeight)
        vertices.position(0)
        GLES20.glEnableVertexAttribArray(program.position)
        GLES20.glVertexAttribPointer(program.position, 2, GLES20.GL_FLOAT, false, 0, vertices)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (temporal) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
    }

    /** A clean window draw must not clear the network history via render(). */
    fun presentSource(texture: Int, external: Boolean, transform: FloatArray,
                      sourceW: Int, sourceH: Int, w: Int, h: Int) {
        drawStage(texture, external, transform, null, sourceW, sourceH, 0, w, h)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Source preview failed" }
    }

    /** TIME ECHO samples the source before effects. Sampling must leave delivery history intact. */
    fun sampleSource(texture: Int, oes: Boolean, transform: FloatArray, sourceW: Int, sourceH: Int,
                     destination: SignalBuffer) {
        drawStage(texture, oes, transform, null, sourceW, sourceH, destination.fbo,
            destination.width, destination.height)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Source sampling failed" }
    }

    private fun remember(frame: EffectState.Frame, texture: Int, w: Int, h: Int) {
        if (!history.store(frame, w, h)) return
        val prior = history.buffer
        drawStage(texture, false, IDENTITY, null, w, h, prior.fbo, prior.width, prior.height)
    }

    private fun renderTransport(texture: Int, oes: Boolean, transform: FloatArray?, frame: EffectState.Frame,
                                w: Int, h: Int, sourceW: Int, sourceH: Int, target: Int, targetTexture: Int) {
        var input = texture
        var iw = sourceW; var ih = sourceH
        var first = true
        var analog = false
        var nearest = false
        var used = 0
        // On a held delivery neither the retained image nor upstream history advances.
        // Leave its dimensions and snapshot untouched even if the draft resolution changes.
        val display = frame.networkDisplay
        if (display == null) {
            if (networkFrame.texture != 0) resetNetwork()
        } else {
            val valid = networkValid && networkOutputW == w && networkOutputH == h &&
                networkIdentity == display.identity.seed && networkEpoch == frame.sourceEpoch
            if (!networkDelivery.update(frame.deliveryNs, display.mechanism["networkFps"] ?: 0f,
                    display.get("networkStall") >= .5f, valid)) {
                drawStage(networkFrame.texture, false, IDENTITY, null, networkFrame.width,
                    networkFrame.height, target, w, h)
                check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Network presentation failed" }
                return
            }
            networkValid = false
        }
        var finalWritten = false
        for (node in frame.nodes) {
            val kind = Math.round(node.profile["transportKind"] ?: 0f)
            // Digital media is an exact pass-through: no render or resampling at this stage.
            if (node.id == Effects.VHS && kind == 2) continue
            if (node.id == Effects.CRT && kind == 1) {
                nearest = analog && node.get("upconvert") < .5f
                continue
            }
            var ow = w; var oh = h
            if (node.id == Effects.VHS) {
                analog = kind == 0 || kind == 3
                if (kind == 3 || (node.profile["mediaReduce"] ?: 0f) >= .5f) {
                    val capW = if (kind == 0 || (kind == 3 && node.get("cableKind") < .5f)) 320 else 720
                    ow = minOf(w, capW); oh = minOf(h, 480)
                }
            }
            val network = node === display
            if (network) {
                val factor = 1f - node.get("transportLoss") * .8f
                ow = max(16, (w * factor).toInt()); oh = max(16, (h * factor).toInt())
            }
            // Keep the final sampling pass for compound transport chains. Even at 1:1,
            // shader coordinate precision can affect the final RGBA values.
            val led = node.id == Effects.CRT && kind == 3
            val sw = if (led) ow else iw
            val sh = if (led) oh else ih
            // Keep square LED modules at native dimensions. Software filtering of a
            // transformed input or an odd-size grid needs the reference copy.
            val nativeGrid = !oes && sourceW == w && sourceH == h && w % 2 == 0 && h % 2 == 0
            if (frame.nodes.size == 1 && led && (canOmitTransfer || nativeGrid) &&
                target != 0 && targetTexture != 0 && targetTexture != texture && targetTexture != input) {
                drawStage(input, first && oes, if (first) requireNotNull(transform) else IDENTITY,
                    node, sw, sh, target, w, h)
                finalWritten = true
                break
            }
            val buffer = if (network) networkFrame else {
                val index = if (scratch[0].texture == input) 1 else 0
                used = max(used, index + 1)
                scratch[index]
            }
            buffer.allocate(ow, oh)
            drawStage(input, first && oes, if (first) requireNotNull(transform) else IDENTITY,
                node, sw, sh, buffer.fbo, ow, oh, node === frame.temporalStream && history.prepare(frame))
            if (node === frame.temporalStream) remember(frame, buffer.texture, ow, oh)
            if (network) {
                networkValid = true
                networkIdentity = node.identity.seed
                networkOutputW = w
                networkOutputH = h
                networkEpoch = frame.sourceEpoch
                networkSnapshot = frame
            }
            input = buffer.texture; iw = buffer.width; ih = buffer.height; first = false
        }
        trimScratch(used)
        if (nearest && !first) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, input)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        }
        if (!finalWritten)
            drawStage(input, first && oes, if (first) requireNotNull(transform) else IDENTITY, null, iw, ih, target, w, h)
        if (nearest && !first) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Transport GPU draw failed" }
    }

    fun render(
        texture: Int,
        oes: Boolean,
        transform: FloatArray?,
        frame: EffectState.Frame,
        w: Int,
        h: Int,
        sourceW: Int,
        sourceH: Int,
        target: Int,
        targetTexture: Int = 0,
    ) {
        if (history.buffer.texture != 0 && !history.matches(frame, w, h)) history.reset()
        val owned = target != 0 && targetTexture != 0 && targetTexture != texture
        if ((!owned && frame.temporalStream != null) || frame.nodes.any { (it.profile["transportKind"] ?: 0f) > 0f || (it.profile["mediaReduce"] ?: 0f) > 0f }) {
            renderTransport(texture, oes, transform, frame, w, h, sourceW, sourceH, target, targetTexture)
            return
        }
        if (networkFrame.texture != 0) resetNetwork()
        val nodes = frame.nodes
        // Opt in only for an owned RGBA8 target texture of exactly w × h. The callers keep it
        // unpublished until render returns. Unknown targets and source aliases use private buffers.
        val borrowTarget = nodes.size > 1 && owned
        // A dark/hot-site replacement needs no intermediate color. Additive noise does:
        // keep its RGBA8 quantization and leave transport, aliasing and external targets alone.
        val damage = if (allowOverlay && borrowTarget && Effects.physical(nodes[0].id))
            nodes.indexOfFirst { it.id == Effects.PIXEL_DAMAGE } else -1
        val combined = if (damage > 0 && nodes[damage].get("sensorNoise") == 0f &&
            (nodes[damage - 1].id == Effects.MOTION_BLUR || nodes[damage - 1].id == Effects.THERMAL_NOISE)) {
            try {
                program(nodes[damage - 1].id, damage == 1 && oes, fused = true)
            } catch (_: IllegalStateException) {
                // Some ES2 drivers have too few uniforms for a combined variant.
                allowOverlay = false
                null
            }
        } else null
        val count = nodes.size - if (combined != null) 1 else 0
        val needed = when {
            count <= 1 -> 0
            borrowTarget || count == 2 -> 1
            else -> 2
        }
        trimScratch(needed)
        for (i in 0 until needed) scratch[i].allocate(w, h)
        var input = texture
        val passes = max(1, count)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        vertices.position(0)
        var previousPosition = -1
        for (i in 0..<passes) {
            val first = i == 0
            val last = i == passes - 1
            val destination = if (borrowTarget) {
                if ((passes - i) % 2 == 1) target else scratch[0].fbo
            } else if (last) target else scratch[i % 2].fbo
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, destination)
            val node = if (count == 0) null else nodes[if (combined != null && i >= damage) i + 1 else i]
            // Preserve the normal ping-pong and fusion path even with temporal effects.
            if (node != null && node === frame.temporalStream) {
                val output = if (destination == target) targetTexture else scratch[0].texture
                drawStage(input, first && oes, if (first) requireNotNull(transform) else IDENTITY,
                    node, sourceW, sourceH, destination, w, h, history.prepare(frame))
                remember(frame, output, w, h)
                GLES20.glViewport(0, 0, w, h)
                if (last) GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, destination)
                previousPosition = -1
                input = output
                continue
            }
            val overlay = if (i == damage - 1) combined else null
            val program = overlay ?: program(node?.id ?: Effects.CLEAN, first && oes)
            GLES20.glUseProgram(program.id)
            GLES20.glBindTexture(
                if (first && oes) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D,
                input,
            )
            program.bind(node, if (first) requireNotNull(transform) else IDENTITY, sourceW, sourceH)
            if (overlay != null) program.bindDamage(nodes[damage])
            if (program.position != previousPosition) {
                GLES20.glEnableVertexAttribArray(program.position)
                GLES20.glVertexAttribPointer(program.position, 2, GLES20.GL_FLOAT, false, 0, vertices)
                previousPosition = program.position
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            if (!last) input = if (borrowTarget) {
                if (destination == target) targetTexture else scratch[0].texture
            } else scratch[i % 2].texture
        }
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Fault GPU draw failed" }
    }

    fun releaseBuffers() {
        history.reset()
        trimScratch(0)
        resetNetwork()
    }

    fun release() {
        releaseBuffers()
        for (program in programs.values) GLES20.glDeleteProgram(program.id)
        programs.clear()
    }

    companion object {
        private val IDENTITY =
            floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    }
}
