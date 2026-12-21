package com.bongorian.signa1

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.BatteryManager
import android.os.Debug
import android.os.PowerManager
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** On-device comparison against the frozen renderer, using identical shader source and inputs. */
internal object FaultRenderChecks {
    private val identity = floatArrayOf(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, 0f,0f,0f,1f)

    private fun frame(state: EffectState, live: Boolean, time: Double): EffectState.Frame {
        val model = FaultModel(9981)
        val config = FaultConfig.defaults().enabled(live)
        val input = FaultModel.Inputs()
        model.advance(0.0, input, config)
        input.sensorNs = 1 + (time * 1e9).toLong()
        model.advance(time, input, config)
        return model.apply(state.snapshot(true, 0), config)
    }

    private fun fixture(w: Int, h: Int): Bitmap {
        val colors = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            (255 shl 24) or (((x * 13 + y * 3) and 255) shl 16) or
                (((y * 7 + x) and 255) shl 8) or (((x / 7 + y / 9) % 2) * 255)
        }
        return Bitmap.createBitmap(colors, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun pixels(target: SignalBuffer, bytes: ByteBuffer): ByteArray {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target.fbo)
        bytes.clear()
        GLES20.glReadPixels(0, 0, target.width, target.height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Comparison readback" }
        bytes.rewind()
        return ByteArray(target.width * target.height * 4).also { bytes.get(it) }
    }

    private fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun thermal(context: Context): JSONObject {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))!!
        return JSONObject().put("status", context.getSystemService(PowerManager::class.java).currentThermalStatus)
            .put("batteryC", battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
            .put("plugged", battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0))
    }

    fun run(context: Context, benchmark: Boolean, transportOnly: Boolean = false, investigation: Boolean = false, gpuDetail: JSONObject? = null, pipelineOnly: Boolean = false): String {
        val display = EglLease.acquire()
        var egl = EGL14.EGL_NO_CONTEXT
        var surface = EGL14.EGL_NO_SURFACE
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display, intArrayOf(
                EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,
                EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_NONE
            ),0,configs,0,1,count,0) && count[0] > 0)
            egl = EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
            surface = EGL14.eglCreatePbufferSurface(display,configs[0],
                intArrayOf(EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE),0)
            check(EGL14.eglMakeCurrent(display,surface,surface,egl))
            val report = if (pipelineOnly) pipeline(context) else if (gpuDetail != null) GpuDetailInvestigation.run(context, gpuDetail) else if (investigation) LoadInvestigation.gpu(context) else if (transportOnly) transportCompare(context) else compare(context, benchmark)
            val directory = File(context.filesDir, "verification").also { it.mkdirs() }
            File(directory, "fault-render.json").writeText(report.toString(2))
            return report.toString()
        } finally {
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,surface)
            if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,egl)
            EglLease.release()
            EGL14.eglReleaseThread()
        }
    }

    /** Offscreen only. Measure GL occupancy separately from file-thread pixel conversion. */
    private fun hardware() = GpuRecommendation.kind(
        GLES20.glGetString(GLES20.GL_VENDOR), GLES20.glGetString(GLES20.GL_RENDERER)
    ) == GpuRecommendation.Kind.HARDWARE

    private fun pipeline(context: Context): JSONObject {
        val report = JSONArray()
        val transfers = SignalBuffer.Transfers()
        val shader = PhotoRenderer.shaderSource(context)
        val current = EffectChain(shader, false)
        val original = EffectChain(shader, false)
        val source = SignalBuffer()
        val target = SignalBuffer()
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val params = EffectParameters.defaults().override(Effects.MOTION_BLUR,"blurX",.04f)
            .override(Effects.THERMAL_NOISE,"noiseAmplitude",.12f)
        val config = FaultConfig.defaults().experimental(true)
        val model = FaultModel(9981)
        try {
            for ((w, h) in listOf(1088 to 1440, 1920 to 1080)) {
                source.allocate(w, h)
                target.allocate(w, h)
                val bitmap = fixture(w, h)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source.texture)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                bitmap.recycle()
                val buffer = ByteBuffer.allocateDirect(w * h * 4)
                for (id in listOf(Effects.MOTION_BLUR, Effects.THERMAL_NOISE)) {
                    val ids = intArrayOf(id, Effects.PIXEL_DAMAGE)
                    val f = EffectState.Frame(ids, .7f, params, 1, .1,
                        ids.map { model.inspect(it, params, .7f, config) }, true)
                    fun draw(fused: Boolean) {
                        val chain = if (fused) current else original
                        chain.render(source.texture, false, identity, f, w, h, w, h, target.fbo,
                            if (fused) target.texture else 0)
                    }
                    draw(false)
                    val expected = pixels(target, buffer)
                    draw(true)
                    check(current.scratchCount == (if (hardware()) 0 else 1) && original.scratchCount == 1)
                    val actual = pixels(target, buffer)
                    check(expected.contentEquals(actual)) {
                        "Full-size overlay id=$id ${w}x$h differs in ${actual.indices.count { expected[it] != actual[it] }} bytes"
                    }
                    val draws = JSONArray()
                    repeat(4) { i ->
                        val fused = i == 1 || i == 2
                        val start = System.nanoTime()
                        repeat(8) { draw(fused) }
                        GLES20.glFinish()
                        draws.put((System.nanoTime() - start) / 8e6)
                    }
                    report.put(JSONObject().put("width", w).put("id", id).put("drawMsABBA", draws))
                }
                val times = JSONArray()
                val reference = legacyRead(w,h)
                try {
                    repeat(8) { i ->
                        val deferred = i % 4 in 1..2
                        val start = System.nanoTime()
                        val bytes = if (deferred) transfers.snapshot(w,h,16L shl 20) else null
                        val immediate = if (bytes == null) legacyRead(w,h) else null
                        val glMs = (System.nanoTime() - start) / 1e6
                        val result = immediate ?: worker.submit<Bitmap> { requireNotNull(bytes).finish() }.get()
                        val totalMs = (System.nanoTime() - start) / 1e6
                        try { check(reference.sameAs(result)) } finally { result.recycle() }
                        times.put(JSONObject().put("deferred", deferred).put("glMs", glMs).put("totalMs", totalMs))
                    }
                } finally { reference.recycle() }
                report.put(JSONObject().put("width", w).put("height", h).put("read", times))
            }
        } finally {
            worker.shutdown()
            source.release()
            target.release()
            current.release()
            original.release()
        }
        return JSONObject().put("fused", hardware()).put("samples", report)
    }

    /** 1.8.0 pre-optimization 32-row transfer for paired timing and bitmap comparisons. */
    private fun legacyRead(w: Int, h: Int): Bitmap {
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bytes = ByteBuffer.allocateDirect(w * 32 * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val words = bytes.asIntBuffer()
        val pixels = IntArray(w * 32)
        for (y in 0 until h step 32) {
            val rows = minOf(32, h - y)
            bytes.clear()
            GLES20.glReadPixels(0,y,w,rows,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,bytes)
            words.rewind()
            words.get(pixels,0,w * rows)
            for (i in 0 until w * rows) {
                val c = pixels[i]
                pixels[i] = (c and 0xff00ff00.toInt()) or ((c and 255) shl 16) or ((c ushr 16) and 255)
            }
            image.setPixels(pixels,(rows - 1) * w,-w,0,h - y - rows,w,rows)
        }
        check(GLES20.glGetError() == 0)
        return image
    }

    private fun transportCompare(context: Context): JSONObject {
        val chain = EffectChain(PhotoRenderer.shaderSource(context), false)
        val source = SignalBuffer()
        val target = SignalBuffer()
        val w = 960; val h = 720
        val bytes = ByteBuffer.allocateDirect(w * h * 4)
        source.allocate(w, h); target.allocate(w, h)
        val image = fixture(w, h)
        fun upload(invert: Boolean) {
            val bitmap = if (!invert) image else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.MAGENTA) }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source.texture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            if (invert) bitmap.recycle()
        }
        fun render(parameters: EffectParameters, mask: Int, owned: Boolean = true): ByteArray {
            val state = EffectState.defaults().edit(true, mask, parameters).amount(.8f)
            chain.render(source.texture, false, identity, frame(state, false, 0.0), w, h, w, h, target.fbo, if (owned) target.texture else 0)
            return pixels(target, bytes)
        }
        val defaults = EffectParameters.defaults()
        val media = 1 shl Effects.VHS
        val display = 1 shl Effects.CRT
        try {
            upload(false)
            val clean = render(defaults, 0)
            // Both the off-thread conversion and the partial final stripe must match the GL bytes.
            for (limit in listOf(0L, Long.MAX_VALUE)) {
                val read = SignalBuffer.Transfers().snapshot(w, h, limit).finish()
                try {
                    val colors = IntArray(w * h)
                    read.getPixels(colors, 0, w, 0, 0, w, h)
                    val words = ByteBuffer.wrap(clean).asIntBuffer()
                    for (y in 0 until h) for (x in 0 until w) {
                        val rgba = words.get((h - y - 1) * w + x)
                        check(colors[y * w + x] == Integer.rotateRight(rgba, 8)) { "Readback mismatch at $x,$y" }
                    }
                } finally { read.recycle() }
            }
            val tape = render(defaults, media)
            val damaged = defaults.with(Effects.VHS, "tapeDamage", 1f)
            val wear = render(damaged, media)
            check(!wear.contentEquals(tape) && wear.contentEquals(render(damaged, media))) { "Tape wear missing or unstable" }
            check(!wear.contentEquals(render(damaged.reseed(Effects.VHS, 176L), media)))
            check(tape.contentEquals(render(defaults, media))) { "Tape wear leaked after reset" }
            val digital = defaults.with(Effects.VHS, "transport", 2f / 3)
            check(clean.contentEquals(render(digital, media))) { "Digital media changed pixels" }
            check(clean.contentEquals(render(digital.with(Effects.CRT, "transport", 1f / 3), media or display))) { "Digital chain changed pixels" }
            val hashes = HashSet<String>()
            for (m in 0..3) for (d in 0..3) {
                val parameters = defaults.with(Effects.VHS, "transport", m / 3f).with(Effects.VHS, "reduce", 1f)
                    .with(Effects.CRT, "transport", d / 3f)
                val result = render(parameters, media or display)
                hashes.add(hash(result))
                check(result.contentEquals(render(parameters, media or display, owned = false))) {
                    "Direct transport target changed pixels at $m/$d"
                }
            }
            check(hashes.size >= 12) { "Transport profiles produced indistinguishable frames" }
            for (m in 0..1) {
                val parameters = defaults.with(Effects.VHS, "transport", m / 3f)
                check(!render(parameters, media).contentEquals(render(parameters.with(Effects.VHS, "reduce", 1f), media))) { "Media reduction did not change pixels" }
            }
            val analog = defaults.with(Effects.VHS, "transport", 1f).with(Effects.CRT, "transport", 1f / 3)
            check(!render(analog, media or display).contentEquals(render(analog.with(Effects.VHS, "cable", 1f), media or display))) { "Composite/component match" }
            check(!render(analog, media or display).contentEquals(render(analog.with(Effects.CRT, "upconvert", 0f), media or display))) { "Upsampling choices match" }
            val network = defaults.with(Effects.CRT, "networkRate", 1f).with(Effects.CRT, "transport", 2f / 3).override(Effects.CRT, "networkStall", 0f)
            val before = render(network, display)
            upload(true)
            check(before.contentEquals(render(network.override(Effects.CRT, "networkStall", 1f), display))) { "Network stall did not retain preceding pixels" }
            check(!before.contentEquals(render(network, display))) { "Network did not resume" }
            val solid = render(defaults, 0)
            val led = defaults.with(Effects.CRT, "transport", 1f).with(Effects.CRT, "scan", 1f)
                .with(Effects.CRT, "convergence", 0f).with(Effects.CRT, "sync", 0f)
            check(solid.contentEquals(render(led, display))) { "LED added element-gap lines" }
            checkTransportFaultGeometry(context)
            checkNetworkDelivery(context)
            checkTemporalStream(context)
            upload(false)
            // Reuse the same specialized programs after switching away from transport models.
            chain.releaseBuffers()
            check(clean.contentEquals(render(digital, media)))
            return JSONObject().put("result", "PASS DATAMOSH, FEEDBACK, LINE DECAY, TAPE DAMAGE, history resets, digital identity, 16 media/display combinations, media resolution, cable models, upconversion, network frame hold/resume, source-color preservation, resolution loss, frame cadence, ECHO-safe holds, source epochs and held-frame metadata, square LED modules in both aspect ratios without black gaps")
                .put("uniqueFrames", hashes.size)
        } finally {
            image.recycle(); chain.release(); source.release(); target.release()
        }
    }

    private fun checkTransportFaultGeometry(context: Context) {
        val chain = EffectChain(PhotoRenderer.shaderSource(context), false)
        val source = SignalBuffer(); val target = SignalBuffer()
        try {
            for ((w,h) in listOf(960 to 720, 720 to 960)) {
                source.allocate(w,h); target.allocate(w,h)
                val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,source.texture)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bitmap,0); bitmap.recycle()
                fun render(kind: Float, live: Boolean = false, time: Double = 0.0): ByteArray {
                    val p = EffectParameters.defaults().with(Effects.CRT,"transport",kind)
                        .override(Effects.CRT,"transportDamage",1f).override(Effects.CRT,"transportLoss",0f)
                        .override(Effects.CRT,"refreshBand",0f).override(Effects.CRT,"networkStall",0f)
                    val state=EffectState.defaults().edit(true,1 shl Effects.CRT,p).amount(1f)
                    chain.render(source.texture,false,identity,frame(state,live,time),w,h,w,h,target.fbo,target.texture)
                    return pixels(target,ByteBuffer.allocateDirect(w*h*4))
                }
                val led=render(1f)
                check(led.contentEquals(render(1f))) { "Fixed LED seed changed" }
                val module=(minOf(w,h)/180).coerceAtLeast(1)*8
                var failures=0
                for (y in 0 until h step module) for (x in 0 until w step module) {
                    val value=led[(y*w+x)*4].toInt() and 255
                    if(value<128) failures++
                    for (dy in 0 until minOf(module,h-y)) for (dx in 0 until minOf(module,w-x)) {
                        check(kotlin.math.abs((led[((y+dy)*w+x+dx)*4].toInt() and 255)-value)<=1) { "LED module is not a coherent square at $w x $h" }
                    }
                }
                check(failures>0) { "LED has no failed modules" }
                val network=render(2f/3)
                check(network.contentEquals(render(2f/3))) { "Fixed NETWORK seed changed" }
                check(network.all { (it.toInt() and 255) == 255 }) { "NETWORK added synthetic color to a white source" }
                check(render(2f/3, true, 4.2).all { (it.toInt() and 255) == 255 }) { "LIVE added NETWORK noise" }
            }
        } finally { chain.release(); source.release(); target.release() }
    }

    private fun checkTemporalStream(context: Context) {
        val chain = EffectChain(PhotoRenderer.shaderSource(context), false)
        val source = SignalBuffer()
        val target = SignalBuffer()
        val w = 192; val h = 128
        val bytes = ByteBuffer.allocateDirect(w * h * 4)
        val id = Effects.STREAM_ERROR
        val base = EffectParameters.defaults().with(id, "loss", 0f)
        fun draw(red: Boolean, p: EffectParameters, tick: Int, epoch: Long = 0, downstream: Int = 0): ByteArray {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, source.fbo)
            if (red) GLES20.glClearColor(1f, 0f, 0f, 1f) else GLES20.glClearColor(0f, 1f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val state = EffectState.defaults().edit(true, (1 shl id) or downstream, p).amount(1f)
            val f = frame(state, false, tick / 30.0)
            val current = EffectState.Frame(f.ids(), f.amount, f.parameters, f.cameraNs, f.time,
                f.nodes, f.experimental, f.injection, f.deliveryNs, epoch, f.clockVersion)
            chain.render(source.texture, false, identity, current, w, h, w, h, target.fbo, target.texture)
            return pixels(target, bytes)
        }
        try {
            source.allocate(w,h); target.allocate(w,h)
            val green = draw(false, base, 0)
            val red = draw(true, base, 1)
            val hashes = HashSet<Int>()
            for (key in listOf("datamosh", "feedback", "lineDecay")) {
                val p = base.with(id, key, 1f)
                check(red.contentEquals(draw(true, p, 2))) { "$key dirty first frame" }
                val trail = draw(false, p, 3)
                check(trail.indices.step(4).count { (trail[it].toInt() and 255) > 15 } > w*h/20) { "$key missing trail" }
                check(hashes.add(trail.contentHashCode())) { "$key identical trail" }
                check(green.contentEquals(draw(false, p, 4, epoch = 1))) { "$key crossed source epoch" }
                check(red.contentEquals(draw(true, p, 5))) { "$key stale after switch" }
                check(green.contentEquals(draw(false, p.reseed(id, 817L), 6))) { "$key crossed seed" }
                draw(true, p, 7)
                check(green.contentEquals(draw(false, p, 100))) { "$key crossed suspension" }
                draw(true, p, 101)
                check(green.contentEquals(draw(false, p, 90))) { "$key crossed rewind" }
                draw(true, p, 91)
                check(green.contentEquals(draw(false, base, 92))) { "$key disabled" }
                check(green.contentEquals(draw(false, p, 93))) { "$key stale after disable" }
                chain.releaseBuffers()
            }
            val tape = 1 shl Effects.VHS
            val p = base.with(id, "feedback", 1f)
            val cleanTape = draw(false, base, 1, downstream = tape)
            draw(true, p, 2, downstream = tape)
            check(!cleanTape.contentEquals(draw(false, p, 3, downstream = tape))) { "Tape lost upstream echo" }
            check(chain.scratchCount == 1) { "Compound temporal chain allocated redundant scratch" }
            draw(true, p.with(id, "streamModel", 1f), 4)
            check(green.contentEquals(draw(false, p, 5))) { "FPV retained digital history" }
        } finally {
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            chain.release(); source.release(); target.release()
        }
    }

    private fun checkNetworkDelivery(context: Context) {
        val chain = EffectChain(PhotoRenderer.shaderSource(context), false)
        val source = SignalBuffer(); val target = SignalBuffer()
        val w = 320; val h = 240
        source.allocate(w, h); target.allocate(w, h)
        val p = EffectParameters.defaults().with(Effects.CRT, "transport", 2f / 3)
            .with(Effects.CRT, "networkRate", 9f / 29).with(Effects.CRT, "networkResolution", 1f)
        fun upload(color: Int) {
            val b = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,source.texture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,b,0); b.recycle()
        }
        fun draw(t: Double, settings: EffectParameters = p, contentNs: Long? = null, epoch: Long = 0, amount: Float = 1f,
                 upstream: Int = 0): ByteArray {
            val state = EffectState.defaults().edit(true, (1 shl Effects.CRT) or upstream, settings).amount(amount)
            val evaluated = frame(state,false,t)
            val current = EffectState.Frame(evaluated.ids(),evaluated.amount,evaluated.parameters,
                contentNs ?: evaluated.cameraNs,evaluated.time,evaluated.nodes,evaluated.experimental,evaluated.injection,
                evaluated.deliveryNs,epoch,evaluated.clockVersion)
            chain.render(source.texture,false,identity,current,w,h,w,h,target.fbo,target.texture)
            if (t == .2) {
                val held = chain.renderedFrame(current)
                check(held.cameraNs == 100_000_001L && held.deliveryNs == current.deliveryNs) { "Held pixels lost delivery/source provenance" }
                check(held.parameters.get(Effects.CRT,"networkResolution") == 1f) { "Held pixels described with newer settings" }
            }
            return pixels(target, ByteBuffer.allocateDirect(w*h*4))
        }
        try {
            upload(android.graphics.Color.RED)
            val red = draw(0.0)
            upload(android.graphics.Color.BLUE)
            check(draw(.05).contentEquals(red)) { "NETWORK ignored 10 fps cap" }
            val upstream = (1 shl Effects.ROW_ERROR) or (1 shl Effects.BLOCK_ERROR)
            check(draw(.06, upstream = upstream).contentEquals(red))
            check(chain.scratchCount == 0) { "Rate-limited frame ran upstream passes" }
            val blue = draw(.1)
            check(!blue.contentEquals(red)) { "NETWORK missed delivery deadline" }
            upload(android.graphics.Color.GREEN)
            chain.presentSource(source.texture, false, identity, w, h, 1, 1)
            val sourcePixel = ByteBuffer.allocateDirect(4)
            GLES20.glReadPixels(0, 0, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, sourcePixel)
            check(sourcePixel.get(0).toInt() == 0 && sourcePixel.get(1).toInt() == -1 && sourcePixel.get(2).toInt() == 0)
            check(pixels(target, ByteBuffer.allocateDirect(w*h*4)).contentEquals(blue)) { "Compare changed processed pixels" }
            // Exercise the actual pre-FAULT copy between deliveries, not just a past timestamp.
            chain.sampleSource(source.texture, false, identity, w, h, target)
            check(!pixels(target, ByteBuffer.allocateDirect(w*h*4)).contentEquals(blue))
            val stalled = p.with(Effects.CRT, "networkResolution", 0f).override(Effects.CRT,"networkStall",1f)
            check(draw(.2, stalled, contentNs = 1, upstream = upstream).contentEquals(blue)) { "Resolution edit or ECHO timestamp erased held frame" }
            check(chain.scratchCount == 0) { "Stalled delivery ran upstream passes" }
            check(!draw(.21, stalled.override(Effects.CRT,"networkStall",0f), upstream = upstream).contentEquals(blue)) { "NETWORK did not resume" }
            check(chain.scratchCount > 0) { "Upstream passes did not resume" }
            upload(android.graphics.Color.MAGENTA)
            val replaced = draw(.3, stalled, contentNs = 1, epoch = 1)
            check(!replaced.contentEquals(blue)) { "A new source did not reset Network history" }
            val clean = draw(.31, stalled, epoch = 1, amount = 0f)
            check(replaced.contentEquals(clean)) { "Zero FAULT did not bypass delivery" }
            // High-frequency source distinguishes real resampling from a noise overlay.
            val bitmap = fixture(w,h)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,source.texture)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bitmap,0); bitmap.recycle()
            val clear = draw(.4)
            val reduced = draw(.6, p.with(Effects.CRT,"networkResolution",0f))
            check(!clear.contentEquals(reduced)) { "NETWORK resolution control had no effect" }
            chain.releaseBuffers()
            check(draw(.7).contentEquals(clear)) { "NETWORK retained released history" }
        } finally { chain.release(); source.release(); target.release() }
    }

    private fun compare(context: Context, benchmark: Boolean): JSONObject {
        val source = PhotoRenderer.shaderSource(context)
        var old = EffectChainReference(source, true)
        var current = EffectChain(source, true)
        val beforeTarget = SignalBuffer()
        val afterTarget = SignalBuffer()
        val texture = IntArray(2)
        GLES20.glGenTextures(2, texture, 0)
        for (i in 0..1) {
            val target = if (i == 0) GLES20.GL_TEXTURE_2D else GLES11Ext.GL_TEXTURE_EXTERNAL_OES
            GLES20.glBindTexture(target, texture[i])
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        val image = fixture(128, 96)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0)
        val stream = SurfaceTexture(texture[1]).also { it.setDefaultBufferSize(128, 96) }
        val producer = Surface(stream)
        val canvas = producer.lockCanvas(null)
        canvas.drawBitmap(image, 0f, 0f, null)
        producer.unlockCanvasAndPost(canvas)
        stream.updateTexImage()
        val externalMatrix = FloatArray(16).also(stream::getTransformMatrix)
        image.recycle()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocateDirect(192 * 144 * 4)
        var comparisons = 0
        val matrix = identity.clone()
        fun checkFrame(state: EffectState, live: Boolean, time: Double, oes: Boolean, label: String) {
            val f = frame(state, live, time)
            // Alternate target allocation, source dimensions and mutations of the same matrix object.
            val w = if (comparisons % 3 == 0) 97 else 128
            val h = if (comparisons % 3 == 0) 65 else 96
            val sw = if (comparisons % 5 == 0) 192 else 128
            val sh = if (comparisons % 5 == 0) 144 else 96
            (if (oes) externalMatrix else identity).copyInto(matrix)
            if (comparisons % 4 == 0) { matrix[0] = -matrix[0]; matrix[12] = 1f - matrix[12] }
            beforeTarget.allocate(w, h)
            afterTarget.allocate(w, h)
            old.render(texture[if (oes) 1 else 0],oes,matrix,f,w,h,sw,sh,beforeTarget.fbo)
            val expected = pixels(beforeTarget, buffer)
            current.render(texture[if (oes) 1 else 0],oes,matrix,f,w,h,sw,sh,afterTarget.fbo,afterTarget.texture)
            val actual = pixels(afterTarget, buffer)
            if (!expected.contentEquals(actual)) {
                val mismatch = expected.indices.first { expected[it] != actual[it] }
                error("GPU bytes differ: $label oes=$oes live=$live time=$time byte=$mismatch")
            }
            check(current.scratchCount == if (f.nodes.size > 1) 1 else 0) {
                "Unexpected scratch buffer count for $label"
            }
            digest.update(actual)
            comparisons++
        }
        try {
            for (oes in listOf(false, true)) {
                for (id in Effects.ORDER) {
                    for (level in floatArrayOf(0f, .25f, 1f))
                        for (live in listOf(false, true))
                            checkFrame(EffectState.defaults().single(id).amount(level),live,.77,oes,"id=$id level=$level")
                    for (control in Effects.CONTROLS[id]) {
                        // The frozen pre-transport renderer has no media buffers or profile reset.
                        // Profile controls are verified by transportCompare, not this legacy oracle.
                        if ((id == Effects.VHS && control.key in setOf("transport", "reduce", "cable")) ||
                            (id == Effects.CRT && control.key in setOf("transport", "upconvert"))) continue
                        val state = EffectState.defaults().single(id)
                        for (value in floatArrayOf(0f, 1f)) {
                            val changed = state.edit(false,state.mask,state.parameters().with(id,control.key,value))
                            checkFrame(changed,true,2.31,oes,"id=$id ${control.key}=$value")
                            if (id == Effects.STREAM_ERROR && changed.parameters().analogFpv(id)) {
                                // The frozen reference predates streamKind and never resets it.
                                // Keep the production program warm across FPV -> Digital and
                                // compare the next digital output against a fresh reference.
                                old.release()
                                old = EffectChainReference(source, true)
                            }
                        }
                    }
                }
                val masks = (0..13).map { length -> (1 shl (length + 1)) - 2 } +
                    listOf(16256, (1 shl 2) or (1 shl 8) or (1 shl 13))
                for (mask in masks)
                    for (time in doubleArrayOf(0.0,.1,1.2,4.9,.1))
                        checkFrame(EffectState.defaults().chain(mask),true,time,oes,"chain=$mask")
            }
            var overlayChecks = 0
            val config = FaultConfig.defaults().experimental(true)
            val params = EffectParameters.defaults().override(Effects.MOTION_BLUR, "blurX", .04f)
                .override(Effects.THERMAL_NOISE, "noiseAmplitude", .12f)
            for (oes in listOf(false, true)) for (id in listOf(Effects.MOTION_BLUR, Effects.THERMAL_NOISE)) {
                val first = FaultModel(566).inspect(id, params, .7f, config)
                val src = texture[if (oes) 1 else 0]
                val transform = if (oes) externalMatrix else identity
                for (salt in listOf(566L, 811L, 320L, 95277L)) {
                    val base = FaultModel(salt).inspect(Effects.PIXEL_DAMAGE, params, .7f, config)
                    val damage = if (salt != 320L) base else FaultNode(base.id, base.identity, base.motion,
                        base.event, base.profile, base.mechanism + ("sensorNoise" to .01f))
                    val f = EffectState.Frame(intArrayOf(id, Effects.PIXEL_DAMAGE), .7f, params, 1, .1,
                        listOf(first, damage), true)
                    for ((w, h) in listOf(128 to 96, 97 to 65, 192 to 144)) {
                        beforeTarget.allocate(w, h)
                        afterTarget.allocate(w, h)
                        old.render(src, oes, transform, f, w, h, 128, 96, beforeTarget.fbo)
                        current.render(src, oes, transform, f, w, h, 128, 96, afterTarget.fbo, afterTarget.texture)
                        val expected = pixels(beforeTarget, buffer)
                        val actual = pixels(afterTarget, buffer)
                        check(expected.contentEquals(actual)) { "Overlay $id $w x $h oes=$oes seed=$salt" }
                        check(current.scratchCount == if (hardware() && damage.get("sensorNoise") == 0f) 0 else 1)
                        overlayChecks++
                    }
                }
            }
            // Source/output aliasing must fall back to independent intermediates.
            for (mask in intArrayOf(6, 896, 16256, 16382)) {
                val w = 128
                val h = 96
                beforeTarget.allocate(w,h)
                afterTarget.allocate(w,h)
                val original = fixture(w,h)
                for (target in listOf(beforeTarget,afterTarget)) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,target.texture)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,original,0)
                }
                original.recycle()
                val f = frame(EffectState.defaults().chain(mask),true,1.2)
                old.render(beforeTarget.texture,false,identity,f,w,h,w,h,beforeTarget.fbo)
                val expected = pixels(beforeTarget,buffer)
                current.render(afterTarget.texture,false,identity,f,w,h,w,h,afterTarget.fbo,afterTarget.texture)
                val actual = pixels(afterTarget,buffer)
                check(expected.contentEquals(actual)) { "Aliased input/target changed: $mask" }
                digest.update(actual)
                comparisons++
                // No target-texture opt-in keeps the original private-buffer route available.
                old.render(texture[0],false,identity,f,w,h,w,h,beforeTarget.fbo)
                val separate = pixels(beforeTarget,buffer)
                current.render(texture[0],false,identity,f,w,h,w,h,afterTarget.fbo)
                check(current.scratchCount == minOf(2, f.nodes.size - 1))
                val fallback = pixels(afterTarget,buffer)
                check(separate.contentEquals(fallback)) { "Private-buffer fallback changed: $mask" }
                digest.update(fallback)
                comparisons++
            }
            // Exercise the two-sampler OES variant with an actual SurfaceTexture producer.
            val id = Effects.STREAM_ERROR
            val memory = EffectParameters.defaults().with(id, "feedback", 1f).with(id, "loss", 0f)
            val selection = EffectState.defaults().edit(false, 1 shl id, memory).amount(1f)
            afterTarget.allocate(128,96)
            fun external(color: Int, time: Double): ByteArray {
                val next = producer.lockCanvas(null)
                next.drawColor(color)
                producer.unlockCanvasAndPost(next)
                stream.updateTexImage()
                stream.getTransformMatrix(externalMatrix)
                current.render(texture[1], true, externalMatrix, frame(selection, false, time),
                    128, 96, 128, 96, afterTarget.fbo, afterTarget.texture)
                return pixels(afterTarget, buffer)
            }
            external(android.graphics.Color.RED, 0.0)
            check((external(android.graphics.Color.GREEN, .033)[0].toInt() and 255) > 150) { "External feedback missing" }
            current.discardStreamHistory()
            check((external(android.graphics.Color.GREEN, .066)[0].toInt() and 255) < 10) { "Draft leaked" }
            // Release/recreate both caches in the same context and verify their first draw again.
            old.release()
            current.release()
            old = EffectChainReference(source, true)
            current = EffectChain(source, true)
            checkFrame(EffectState.defaults().chain(16256),true,1.2,false,"recreated")
            val report = JSONObject().put("comparisons",comparisons).put("overlayChecks", overlayChecks)
                .put("comparisonSha256",digest.digest().joinToString("") { "%02x".format(it) })
                .put("shaderSha256",hash(source.toByteArray()))
                .put("vendor",GLES20.glGetString(GLES20.GL_VENDOR))
                .put("renderer",GLES20.glGetString(GLES20.GL_RENDERER))
                .put("version",GLES20.glGetString(GLES20.GL_VERSION))
            if (benchmark) {
                val w = 1920
                val h = 1080
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture[0])
                val large = fixture(w,h)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,large,0)
                large.recycle()
                beforeTarget.allocate(w,h)
                afterTarget.allocate(w,h)
                val readback = ByteBuffer.allocateDirect(w*h*4)
                val records = JSONArray()
                val workloads = (7..13).map { Triple(1 shl it,true,Effects.name(it)) } + listOf(
                    Triple(16256,false,"Downstream seven / fixed"),
                    Triple(16256,true,"Downstream seven / LIVE"),
                    Triple(16382,true,"All thirteen / LIVE"),
                )
                for ((mask, live, name) in workloads) {
                    val state = EffectState.defaults().chain(mask)
                    val frames = (0..<90).map { frame(state,live,if (live) it / 30.0 else 1.2) }
                    var expectedHash: String? = null
                    fun draw(optimized: Boolean, index: Int) {
                        val target = if (optimized) afterTarget else beforeTarget
                        if (optimized) current.render(texture[0],false,identity,frames[index],w,h,w,h,target.fbo,target.texture)
                        else old.render(texture[0],false,identity,frames[index],w,h,w,h,target.fbo)
                    }
                    for (round in 1..3) {
                        for (i in 0..<30) for (optimized in listOf(false,true)) {
                            draw(optimized,i)
                            GLES20.glFinish()
                        }
                        val walls = arrayOf(JSONArray(),JSONArray())
                        val cpus = arrayOf(JSONArray(),JSONArray())
                        for (i in 30..<90) {
                            // Counterbalance each adjacent pair to reduce clock/governor drift.
                            for (position in 0..1) {
                                val variant = (i + round + position) % 2
                                val started = System.nanoTime()
                                val cpuStarted = Debug.threadCpuTimeNanos()
                                draw(variant == 1,i)
                                val cpuElapsed = Debug.threadCpuTimeNanos() - cpuStarted
                                GLES20.glFinish()
                                walls[variant].put((System.nanoTime()-started)/1e6)
                                cpus[variant].put(cpuElapsed/1e6)
                            }
                        }
                        for (variant in 0..1) {
                            val target = if (variant == 1) afterTarget else beforeTarget
                            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,target.fbo)
                            readback.clear()
                            GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,readback)
                            readback.rewind()
                            val outputDigest = MessageDigest.getInstance("SHA-256")
                            outputDigest.update(readback)
                            val outputHash = outputDigest.digest().joinToString("") { "%02x".format(it) }
                            if (expectedHash == null) expectedHash = outputHash
                            check(expectedHash == outputHash) { "Benchmark output changed: $name" }
                            records.put(JSONObject().put("name",name).put("mask",mask).put("live",live)
                                .put("round",round).put("variant",if (variant == 1) "after" else "before")
                                .put("wallMillis",walls[variant]).put("submissionCpuMillis",cpus[variant])
                                .put("sha256",outputHash).put("thermal",thermal(context)))
                        }
                    }
                }
                report.put("width",w).put("height",h).put("benchmark",records)
            }
            return report
        } finally {
            beforeTarget.release()
            afterTarget.release()
            old.release()
            current.release()
            producer.release()
            stream.release()
            GLES20.glDeleteTextures(2,texture,0)
        }
    }
}
