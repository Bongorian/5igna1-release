package com.bongorian.signa1

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** RAW16 representation adapter for the SAME immutable fault nodes as RGB/video. */
internal object RawGlitch {
    fun read(data: ByteArray, index: Int): Int {
        val p = index * 2
        return (data[p].toInt() and 255) or ((data[p + 1].toInt() and 255) shl 8)
    }

    fun write(data: ByteArray, index: Int, value: Int) {
        val p = index * 2
        data[p] = value.toByte()
        data[p + 1] = (value ushr 8).toByte()
    }

    fun chain(
        input: ByteArray,
        w: Int,
        h: Int,
        white: Int,
        black: Int,
        frame: EffectState.Frame,
        checkpoint: () -> Unit = {},
    ): ByteArray = process(input, w, h, white, black, frame, RawWorkspace.Scratch(), null, checkpoint)

    internal fun process(
        input: ByteArray, w: Int, h: Int, white: Int, black: Int, frame: EffectState.Frame,
        scratch: RawWorkspace.Scratch, bands: RawWorkspace?, checkpoint: () -> Unit,
    ): ByteArray {
        require(
            !(w <= 0 ||
                h <= 0 ||
                input.size.toLong() != w.toLong() * h * 2 ||
                white < 1 ||
                white > 65535 ||
                black < 0 ||
                black > white)
        ) {
            "RAW dimensions/levels"
        }
        var current = input
        for (node in frame.nodes) if (Effects.raw(node.id)) {
            checkpoint()
            // Pointwise stages and forward byte reads can overwrite private scratch storage.
            val inPlace = when (node.id) {
                Effects.THERMAL_NOISE, Effects.PIXEL_DAMAGE, Effects.EXPOSURE, Effects.BIT_ERROR, Effects.ADDRESS_ERROR -> true
                else -> false
            }
            val output = if (inPlace && current !== input) current else if (current === scratch.first) {
                scratch.second ?: ByteArray(input.size).also { scratch.second = it }
            } else {
                scratch.first ?: ByteArray(input.size).also { scratch.first = it }
            }
            val source = current
            // ADDRESS_ERROR can read forward across a band boundary in the same array.
            if (bands == null || node.id == Effects.ADDRESS_ERROR) {
                applyInto(source, output, w, h, white, black, node, checkpoint, source !== input)
            } else {
                bands.rows(h) { rows ->
                    applyInto(source, output, w, h, white, black, node, checkpoint, source !== input, rows)
                }
            }
            current = output
        }
        // Even an empty chain returns owned storage rather than exposing its input.
        return if (current === input) input.clone() else current
    }

    /** Sample only pixels of the same Bayer phase, including at odd-sized edges. */
    private fun coordinate(p: Int, delta: Float, limit: Int): Int {
        val shifted = p + 2 * kotlin.math.round(delta / 2f).toInt()
        return shifted.coerceIn(p and 1, limit - 1 - ((limit - 1 - p) and 1))
    }

    private fun motionBlur(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val dx = (n.mechanism["blurX"] ?: 0f) * w
        val dy = (n.mechanism["blurY"] ?: 0f) * h
        val columns = Array(9) { tap ->
            val offset = dx * (tap / 8f - .5f)
            IntArray(w) { coordinate(it, offset, w) }
        }
        val sums = IntArray(w)
        for (y in rows) {
            checkpoint()
            sums.fill(0)
            for (tap in columns.indices) {
                val base = coordinate(y, dy * (tap / 8f - .5f), h) * w
                val xs = columns[tap]
                for (x in 0 until w) sums[x] += read(input, base + xs[x])
            }
            // Nine unsigned 16-bit samples sum exactly in both Int and Float. An
            // odd divisor cannot produce a half-integer, so nearest is unambiguous.
            for (x in 0 until w) write(out, y * w + x, min(white, (sums[x] + 4) / 9))
        }
    }

    private fun thermalNoise(
        input: ByteArray, out: ByteArray, w: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val range = (white - black).coerceAtLeast(1).toFloat()
        val grain = (n.mechanism["noiseGrain"] ?: 1f).coerceAtLeast(1f)
        val seed = (n.mechanism["grainSeed"] ?: 0f).toRawBits().toLong() xor n.identity.seed
        val amplitude = n.mechanism["noiseAmplitude"] ?: 0f
        // Keep fractional grain boundaries identical to the sensor model. Store
        // just one row of cells, never a full-resolution noise plane.
        val cells = IntArray(w) { (it / grain).toInt() }
        val delta = FloatArray(cells.last() + 1)
        var previous = -1
        for (y in rows) {
            checkpoint()
            val row = (y / grain).toInt()
            if (row != previous) {
                for (cell in delta.indices) {
                    val key = FaultModel.mix((cell.toLong() shl 32) xor row.toLong())
                    val noise = FaultModel.random(seed xor key) + FaultModel.random((seed + 19) xor key) +
                        FaultModel.random((seed + 73) xor key) - 1.5f
                    delta[cell] = noise * amplitude * range
                }
                previous = row
            }
            for (x in 0 until w) {
                val i = y * w + x
                write(out, i, roundSample(read(input, i) + delta[cells[x]], white))
            }
        }
    }

    private fun smear(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val range = (white - black).coerceAtLeast(1).toFloat()
        val length = n.mechanism["smearLength"] ?: 0f
        val threshold = n.mechanism["smearThreshold"] ?: 0f
        val amount = n.mechanism["smearAmount"] ?: 0f
        // Above this code the clamped light term is constant. Preserve the
        // original expression, including the degenerate black == white range.
        val last = min(65535, max(white, black + 1))
        val weights = FloatArray(last + 1) { sample ->
            val light = ((sample - black) / range).coerceIn(0f, 1f)
            light * (light - threshold).coerceAtLeast(0f) / (1 - threshold).coerceAtLeast(.01f)
        }
        val sums = FloatArray(w)
        for (y in rows) {
            checkpoint()
            sums.fill(0f)
            // Scan a contiguous row per tap, retaining the exact addition order.
            if (length > 0f) for (tap in 0..7) {
                val base = coordinate(y, (tap / 7f - .5f) * length * h, h) * w
                for (x in 0 until w) sums[x] += weights[min(last, read(input, base + x))]
            }
            for (x in 0 until w) {
                val i = y * w + x
                val value = read(input, i) + sums[x] * amount * range / 8f
                write(out, i, roundSample(value, white))
            }
        }
    }

    /** Equivalent to round(value).toInt().coerceIn(0, white), including ties to even. */
    private fun roundSample(value: Float, white: Int): Int {
        if (value <= 0f) return 0
        if (value >= white) return white
        val whole = value.toInt()
        val fraction = value - whole
        return if (fraction > .5f || (fraction == .5f && whole and 1 != 0)) whole + 1 else whole
    }

    private fun hash(seed: Long, x: Int, y: Int): Float {
        return FaultModel.random(
            seed xor FaultModel.mix((x.toLong() shl 32) xor (y.toLong() and 0xffffffffL))
        )
    }

    fun apply(input: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode): ByteArray =
        ByteArray(input.size).also { applyInto(input, it, w, h, white, black, n) }

    private fun applyInto(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode,
        checkpoint: () -> Unit = {}, bounded: Boolean = false, rows: IntRange = 0 until h,
    ) {
        // A previous pass already clamped every sample. Unmodified spans of such
        // buffers need no per-pixel reads or range checks.
        val inactive = when (n.id) {
            Effects.MOTION_BLUR -> (n.mechanism["blurX"] ?: 0f) == 0f && (n.mechanism["blurY"] ?: 0f) == 0f
            Effects.THERMAL_NOISE -> (n.mechanism["noiseAmplitude"] ?: 0f) == 0f
            Effects.SMEAR -> (n.mechanism["smearAmount"] ?: 0f) == 0f || (n.mechanism["smearLength"] ?: 0f) <= 0f
            Effects.BIT_ERROR -> n.get("bitProbability") == 0f
            Effects.EXPOSURE -> n.get("exposureDepth") == 0f
            Effects.CFA_ERROR -> n.get("cfaCoverage") == 0f
            else -> false
        }
        if (inactive) {
            for (y in rows) {
                checkpoint()
                val base = y * w
                if (!bounded && white < 65535) {
                    for (i in base until base + w) write(out, i, min(white, read(input, i)))
                } else if (input !== out) input.copyInto(out, base * 2, base * 2, (base + w) * 2)
            }
            return
        }
        when (n.id) {
            Effects.MOTION_BLUR -> motionBlur(input, out, w, h, white, n, checkpoint, rows)
            Effects.THERMAL_NOISE -> thermalNoise(input, out, w, white, black, n, checkpoint, rows)
            Effects.SMEAR -> smear(input, out, w, h, white, black, n, checkpoint, rows)
            Effects.PIXEL_DAMAGE -> pixelDamage(input, out, w, white, black, n, checkpoint, rows)
            Effects.EXPOSURE -> exposure(input, out, w, h, white, black, n, checkpoint, rows)
            Effects.ROW_ERROR -> rowError(input, out, w, h, white, black, n, checkpoint, bounded, rows)
            Effects.BIT_ERROR -> bitError(input, out, w, white, n, checkpoint, rows)
            Effects.ADDRESS_ERROR -> addressError(input, out, w, h, white, black, n, checkpoint)
            Effects.CFA_ERROR -> cfaError(input, out, w, h, white, n, checkpoint, bounded, rows)
            else -> for (y in rows) for (x in 0..<w) {
                if (x == 0) checkpoint()
                val index = y * w + x
                write(out, index, max(0, min(white, read(input, index))))
            }
        }
    }

    private fun exposure(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val depth = n.get("exposureDepth")
        val integration = n.get("integration")
        val scanPhase = n.get("scanPhase")
        val exposurePhase = n.get("exposurePhase")
        for (y in rows) {
            checkpoint()
            // Keep the original Float/Double conversions and multiplication order.
            val gain = 1 - depth * (.5f + .5f * integration *
                sin((y / h.toFloat() * scanPhase + exposurePhase).toDouble()).toFloat())
            for (x in 0..<w) {
                val index = y * w + x
                val value = black + Math.round((read(input, index) - black) * gain)
                write(out, index, max(0, min(white, value)))
            }
        }
    }

    private fun bitError(
        input: ByteArray, out: ByteArray, w: Int, white: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val seed = n.identity.seed xor n.event.pattern.toLong()
        val block = max(2, n.get("bitBlock").toInt())
        val blockHeight = max(1, block / 2)
        val probability = n.get("bitProbability")
        val bits = 32 - Integer.numberOfLeadingZeros(white)
        val flip = 1 shl Math.round(n.get("bitIndex") * (bits - 1))
        val affected = BooleanArray((w - 1) / block + 1)
        var previousGroup = -1
        for (y in rows) {
            checkpoint()
            val group = y / blockHeight
            if (group != previousGroup) {
                for (bx in affected.indices) affected[bx] = hash(seed, bx, group) < probability
                previousGroup = group
            }
            for (bx in affected.indices) {
                if (!affected[bx] && input === out) continue
                val mask = if (affected[bx]) flip else 0
                val start = bx * block
                val count = min(block, w - start)
                val first = y * w + start
                for (i in first until first + count) write(out, i, min(white, read(input, i) xor mask))
            }
        }
    }

    private fun addressError(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit = {},
    ) {
        val seed = n.identity.seed
        val bytes = max(2, n.get("addressRegion").toInt())
        val offset = n.get("byteOffset").toInt()
        val probability = n.get("addressProbability")
        // Regions count bytes, not samples. Round each end up to the next
        // sample boundary even for odd sizes and regions crossing rows.
        val samples = w * h
        var first = 0
        while (first < samples) {
            if (first and 4095 == 0) checkpoint()
            val region = first * 2 / bytes
            val remaining = bytes - (first * 2 % bytes)
            val count = min(remaining / 2 + remaining % 2, 4096 - (first and 4095))
            val end = min(samples, first + count)
            if (offset > 0 && hash(seed, region, 0) < probability) {
                // Strictly forward offset: both bytes are read before this sample
                // is written, so later samples never depend on overwritten bytes.
                for (i in first until end) {
                    val src = i * 2 + offset
                    val value = if (src < input.size - 1)
                        (input[src].toInt() and 255) or ((input[src + 1].toInt() and 255) shl 8)
                    else black
                    write(out, i, min(white, value))
                }
            } else if (input !== out) {
                for (i in first until end) write(out, i, min(white, read(input, i)))
            }
            first = end
        }
    }

    private fun cfaError(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, n: FaultNode, checkpoint: () -> Unit, bounded: Boolean, rows: IntRange,
    ) {
        val seed = n.identity.seed
        val region = max(2, n.get("cfaRegion").toInt())
        val coverage = n.get("cfaCoverage")
        val phase = n.get("cfaPhase").toInt()
        val affected = BooleanArray((w - 1) / region + 1)
        var previousGroup = -1
        for (y in rows) {
            checkpoint()
            val group = y / region
            if (group != previousGroup) {
                for (bx in affected.indices) affected[bx] = hash(seed, bx, group) < coverage
                previousGroup = group
            }
            val base = y * w
            if (bounded) input.copyInto(out, base * 2, base * 2, (base + w) * 2)
            for (bx in affected.indices) {
                if (!affected[bx] && bounded) continue
                val start = bx * region
                val end = start + min(region, w - start)
                val sy = if (!affected[bx] || phase == 0) y else y xor 1
                val flip = if (affected[bx] && phase != 1) 1 else 0
                for (x in start until end) {
                    val sx = x xor flip
                    val src = if (sx < w && sy < h) sy * w + sx else base + x
                    write(out, base + x, min(white, read(input, src)))
                }
            }
        }
    }

    private fun pixelDamage(
        input: ByteArray, out: ByteArray, w: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit, rows: IntRange,
    ) {
        val seed = n.identity.seed
        val columnDensity = n.get("columnDensity")
        val pixelDensity = n.get("pixelDensity")
        val hotFraction = n.get("hotFraction")
        val hotValue = black + Math.round((white - black) * n.get("hotValue"))
        val grainSeed = seed xor n.get("grainSeed").toLong()
        val sensorNoise = n.get("sensorNoise")
        // A column fault is identical at every row. Keep its test separate from its value.
        val damagedColumns = BooleanArray(w)
        val columnValues = IntArray(w)
        for (x in 0..<w) {
            damagedColumns[x] = columnDensity > 0f && hash(seed, x, 0) < columnDensity
            if (damagedColumns[x])
                columnValues[x] = if (hash(seed + 71, x, 0) < hotFraction) hotValue else black
        }
        for (y in rows) for (x in 0..<w) {
            if (x == 0) checkpoint()
            val index = y * w + x
            var value = read(input, index)
            if (damagedColumns[x]) value = columnValues[x]
            else if (pixelDensity > 0f && hash(seed, x, y + 1) < pixelDensity)
                value = if (hash(seed + 71, x, y + 1) < hotFraction) hotValue else black
            // Preserve operation order and rounding exactly, including noise before clamping.
            if (sensorNoise != 0f) value += Math.round((hash(grainSeed, x, y) - .5f) * sensorNoise * (white - black))
            write(out, index, max(0, min(white, value)))
        }
    }

    private fun rowError(
        input: ByteArray, out: ByteArray, w: Int, h: Int, white: Int, black: Int, n: FaultNode, checkpoint: () -> Unit, bounded: Boolean, rows: IntRange,
    ) {
        val seed = n.identity.seed
        val rowGroups = n.get("rowGroups")
        val weakRows = n.get("weakRows")
        val rowOffset = n.get("rowOffset")
        val readoutShear = n.get("readoutShear")
        val start = (n.get("linePosition") * h / 2).toInt() * 2
        val lineHeight = n.get("lineHeight")
        val lineRetention = n.get("lineRetention")
        val lineLoss = n.get("lineLoss")
        for (y in rows) {
            checkpoint()
            val row = ((y and 1.inv()) / h.toFloat() * rowGroups).toInt()
            var displacement =
                if (hash(seed, row, 0) < weakRows) (hash(seed + 17, row, 0) - .5f) * rowOffset
                else 0f
            displacement += ((y and 1.inv()) / h.toFloat() - .5f) * readoutShear
            val offset = Math.round(displacement * w / 2) * 2
            val retain = y >= start && y < start + lineHeight * h
            if (bounded && !retain) {
                val base = y * w
                val startX = (-offset).coerceIn(0, w)
                val endX = w - offset.coerceIn(0, w)
                for (x in 0 until startX) write(out, base + x, black)
                if (startX < endX) input.copyInto(out, 2 * (base + startX),
                    2 * (base + startX + offset), 2 * (base + endX + offset))
                for (x in endX until w) write(out, base + x, black)
                continue
            }
            val previous = start - 2 + (y and 1)
            for (x in 0..<w) {
                val sx = x + offset
                var value = if (sx < 0 || sx >= w) black else read(input, y * w + sx)
                if (retain) {
                    var retained =
                        if (previous < 0 || sx < 0 || sx >= w) black
                        else read(input, previous * w + sx)
                    retained = black + Math.round((retained - black) * lineRetention)
                    value = Math.round(value * (1 - lineLoss) + retained * lineLoss)
                }
                write(out, y * w + x, max(0, min(white, value)))
            }
        }
    }

}
