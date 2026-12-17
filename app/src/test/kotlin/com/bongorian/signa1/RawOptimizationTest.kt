package com.bongorian.signa1

import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertEquals
import org.junit.Test

class RawOptimizationTest {
    @Test
    fun matchesOriginalBytesAcrossSeedsLevelsLiveStatesAndChains() {
        val random = Random(0x51a1)
        val sizes = arrayOf(1 to 1, 1 to 17, 19 to 1, 3 to 5, 32 to 24, 63 to 47)
        val levels = floatArrayOf(0f, .01f, .25f, .55f, .8f, 1f)
        val ranges = arrayOf(1 to 0, 255 to 0, 4095 to 256, 65535 to 1024, 4095 to 4095)
        val rawMask = Effects.ORDER.filter { it in Effects.PIXEL_DAMAGE..Effects.CFA_ERROR }.fold(0) { mask, id -> mask or (1 shl id) }
        for (case in 0..<1500) {
            val (w, h) = sizes[(case / 8) % sizes.size]
            val (white, black) = ranges[(case / (8 * sizes.size)) % ranges.size]
            val rawIds = Effects.ORDER.filter { it in Effects.PIXEL_DAMAGE..Effects.CFA_ERROR }
            val route = case % 8
            val mask = when {
                route < rawIds.size -> 1 shl rawIds[route]
                route == 6 -> rawMask
                else -> random.nextInt() and rawMask
            }
            val config = FaultConfig.defaults().enabled((case / 8) % 2 == 0)
            val model = FaultModel(random.nextLong())
            val inputs = FaultModel.Inputs()
            for (tick in 0..<12) {
                inputs.sensorNs = 1 + tick * 16666667L
                model.advance(tick / 60.0, inputs, config)
            }
            val frame = model.apply(
                EffectState.defaults().chain(mask).amount(levels[(case / 8) % levels.size])
                    .snapshot(false, 2),
                config,
            )
            val input = ByteArray(w * h * 2).also(random::nextBytes)
            val original = input.clone()
            val expected = RawGlitchReference.chain(input, w, h, white, black, frame)
            val actual = RawGlitch.chain(input, w, h, white, black, frame)
            assertArrayEquals("Case $case, ${w}x$h, mask $mask", expected, actual)
            assertArrayEquals("Input changed in case $case", original, input)
            assertNotSame(input, actual)
        }
    }

    @Test
    fun preservesRegionEdgesOddByteOffsetsCfaPhasesAndRounding() {
        val random = Random(731)
        val cases = mutableListOf<Pair<Int, Map<String, Float>>>()
        for (block in intArrayOf(2, 3, 5, 17))
            for (probability in floatArrayOf(0f, .5f, 1f))
                for (bit in floatArrayOf(0f, .5f, 1f))
                    cases += Effects.BIT_ERROR to mapOf(
                        "bitBlock" to block.toFloat(), "bitProbability" to probability, "bitIndex" to bit,
                    )
        for (region in intArrayOf(2, 3, 5, 17))
            for (offset in intArrayOf(0, 1, 3, 20))
                for (probability in floatArrayOf(0f, .5f, 1f))
                    cases += Effects.ADDRESS_ERROR to mapOf(
                        "addressRegion" to region.toFloat(), "byteOffset" to offset.toFloat(),
                        "addressProbability" to probability,
                    )
        for (region in intArrayOf(2, 3, 5, 17))
            for (phase in 0..2)
                for (coverage in floatArrayOf(0f, .5f, 1f))
                    cases += Effects.CFA_ERROR to mapOf(
                        "cfaRegion" to region.toFloat(), "cfaPhase" to phase.toFloat(),
                        "cfaCoverage" to coverage,
                    )
        for (depth in floatArrayOf(0f, .5f, 1f))
            for (phase in floatArrayOf(0f, .1234567f, 3.1415927f))
                cases += Effects.EXPOSURE to mapOf("exposureDepth" to depth, "exposurePhase" to phase)
        for ((id, parameters) in cases) {
            val base = FaultModel(random.nextLong()).apply(
                EffectState.defaults().single(id).amount(1f).snapshot(false, 2),
                FaultConfig.defaults(),
            ).nodes.single()
            val node = FaultNode(id, base.identity, base.motion, base.event,
                base.profile, base.mechanism + parameters, base.internal)
            for ((w, h) in arrayOf(1 to 1, 1 to 17, 19 to 1, 3 to 5, 32 to 24, 63 to 47)) {
                val input = ByteArray(w * h * 2).also(random::nextBytes)
                val original = input.clone()
                assertArrayEquals("Effect $id, ${w}x$h, $parameters",
                    RawGlitchReference.apply(input, w, h, 4095, 256, node),
                    RawGlitch.apply(input, w, h, 4095, 256, node))
                assertArrayEquals(original, input)
            }
        }
    }


    @Test
    fun privateScratchMatchesReferenceAcrossUnalignedRegionsAndPauseBoundaries() {
        val w = 129
        val h = 67
        val input = ByteArray(w * h * 2).also(Random(177)::nextBytes)
        val original = input.clone()
        val state = FaultModel(789).apply(
            EffectState.defaults().chain(126).amount(.9f).snapshot(false, 2), FaultConfig.defaults()
        )
        for (offset in listOf(0, 1, 2, 17)) for (region in listOf(3, 17, 128, 8195)) {
            val nodes = state.nodes.map { n ->
                val overrides = when (n.id) {
                    Effects.ADDRESS_ERROR -> mapOf("addressRegion" to region.toFloat(),
                        "byteOffset" to offset.toFloat(), "addressProbability" to 1f)
                    Effects.CFA_ERROR -> mapOf("cfaCoverage" to .5f, "cfaPhase" to (offset % 3).toFloat(),
                        "cfaRegion" to 7f)
                    Effects.ROW_ERROR -> mapOf("weakRows" to 1f, "rowOffset" to .9f, "lineHeight" to .2f)
                    Effects.BIT_ERROR -> mapOf("bitProbability" to .5f, "bitBlock" to 17f)
                    else -> emptyMap()
                }
                FaultNode(n.id, n.identity, n.motion, n.event, n.profile, n.mechanism + overrides, n.internal)
            }
            val frame = EffectState.Frame(state.ids(), state.amount, state.parameters, 1, .1, nodes)
            var checkpoints = 0
            val output = RawGlitch.chain(input, w, h, 4095, 256, frame) { checkpoints++ }
            assertArrayEquals("Offset $offset, region $region",
                RawGlitchReference.chain(input, w, h, 4095, 256, frame), output)
            assertEquals(6 + 5 * h + (w * h + 4095) / 4096, checkpoints)
            assertArrayEquals(original, input)
        }
    }

    @Test
    fun thermalCellsKeepFractionalCoordinatesRoundingAndInputOwnership() {
        val random = Random(77)
        val w = 57
        val h = 47
        val config = FaultConfig.defaults().experimental(true)
        val base = FaultModel(42).inspect(Effects.THERMAL_NOISE, EffectParameters.defaults(), .7f, config)
        for (grain in listOf(1f, 1.01f, 1.5f, 3.7f, 8f, 16f)) {
            for ((white, black) in listOf(4095 to 256, 65535 to 0, 1023 to 1023)) {
                val identity = FaultNode.Identity(random.nextLong())
                val grainSeed = random.nextFloat() * 997f
                val n = FaultNode(base.id, identity, base.motion, base.event, base.profile,
                    mapOf("noiseAmplitude" to .17f, "noiseGrain" to grain, "grainSeed" to grainSeed))
                val input = ByteArray(w * h * 2)
                for (i in 0 until w * h) RawGlitch.write(input, i, random.nextInt(white + 1))
                val expected = ByteArray(input.size)
                val seed = identity.seed xor grainSeed.toRawBits().toLong()
                for (y in 0 until h) for (x in 0 until w) {
                    val index = y * w + x
                    val key = ((x / grain).toInt().toLong() shl 32) xor (y / grain).toInt().toLong()
                    fun noise(s: Long) = FaultModel.random(s xor FaultModel.mix(key))
                    val delta = noise(seed) + noise(seed + 19) + noise(seed + 73) - 1.5f
                    val value = RawGlitch.read(input, index) + delta * .17f * maxOf(1, white - black)
                    RawGlitch.write(expected, index, kotlin.math.round(value).toInt().coerceIn(0, white))
                }
                val before = input.clone()
                assertArrayEquals(expected, RawGlitch.apply(input, w, h, white, black, n))
                assertArrayEquals(before, input)
            }
        }
    }

    @Test
    fun smearRoundsHalfToEvenAndClipsOverexposedSamples() {
        val config = FaultConfig.defaults().experimental(true)
        val base = FaultModel(42).inspect(Effects.SMEAR, EffectParameters.defaults(), .7f, config)
        val smear = FaultNode(base.id, base.identity, base.motion, base.event,
            mapOf("smearLength" to .05f, "smearThreshold" to 0f, "smearAmount" to 1f / 128))
        for (black in 0..1) {
            val input = ByteArray(6)
            RawGlitch.write(input, 0, 128 + black)
            RawGlitch.write(input, 1, 65535)
            val out = RawGlitch.apply(input, 3, 1, black + 256, black, smear)
            // Eight identical samples add exactly 0.5 to both 128 and 129.
            assertEquals(if (black == 0) 128 else 130, RawGlitch.read(out, 0))
            assertEquals(256 + black, RawGlitch.read(out, 1))
            assertEquals(0, RawGlitch.read(out, 2))
        }
    }

    @Test
    fun scratchBuffersDoNotEscapeIntoOtherCaptures() {
        val input = ByteArray(17 * 13 * 2).also(Random(997)::nextBytes)
        val original = input.clone()
        val config = FaultConfig.defaults()
        val frame = FaultModel(37).apply(EffectState.defaults().chain(126).snapshot(false,2),config)
        val first = RawGlitch.chain(input,17,13,4095,256,frame)
        val expected = RawGlitchReference.chain(input,17,13,4095,256,frame)
        val next = RawGlitch.chain(first,17,13,4095,256,frame)
        assertArrayEquals(expected,first)
        assertArrayEquals(original,input)
        assertNotSame(first,next)
        next.fill(0)
        assertArrayEquals(expected,first)
        assertArrayEquals(original,input)
    }

}
