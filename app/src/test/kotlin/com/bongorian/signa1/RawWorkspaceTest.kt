package com.bongorian.signa1

import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.*
import org.junit.Test

class RawWorkspaceTest {
    private val w = 1025
    private val h = 515
    private val input = ByteArray(w * h * 2).also(Random(491)::nextBytes)
    private val frame = FaultModel(789).apply(
        EffectState.defaults().chain(126).amount(.9f).snapshot(false, 2), FaultConfig.defaults()
    )

    @Test fun parallelBandsMatchSerialWithOddDimensionsAndCrossRowReads() {
        val before = input.clone()
        RawWorkspace(8).use { workspace ->
            val config = FaultConfig.defaults().experimental(true)
            val model = FaultModel(422)
            val extra = listOf(Effects.MOTION_BLUR, Effects.THERMAL_NOISE, Effects.SMEAR).map {
                model.inspect(it, EffectParameters.defaults(), .8f, config)
            }
            val full = (extra + frame.nodes).sortedBy { Effects.rank(it.id) }.map { n ->
                val overrides = when (n.id) {
                    Effects.ADDRESS_ERROR -> mapOf("addressRegion" to 79f, "byteOffset" to 17f, "addressProbability" to 1f)
                    Effects.MOTION_BLUR -> mapOf("blurX" to .071f, "blurY" to .032f)
                    Effects.THERMAL_NOISE -> mapOf("noiseGrain" to 7.2f, "noiseAmplitude" to .1f)
                    Effects.SMEAR -> mapOf("smearLength" to .2f, "smearAmount" to .7f)
                    else -> emptyMap()
                }
                FaultNode(n.id, n.identity, n.motion, n.event, n.profile, n.mechanism + overrides)
            }
            for (nodes in listOf(frame.nodes, full)) {
                val f = EffectState.Frame(nodes.map { it.id }.toIntArray(), frame.amount, frame.parameters, 1, .1, nodes)
                val expected = RawGlitch.chain(input, w, h, 4095, 256, f)
                val threads = ConcurrentHashMap.newKeySet<Thread>()
                workspace.process(input, w, h, 4095, 256, f, true, { threads.add(Thread.currentThread()) }) {
                    assertArrayEquals(expected, it)
                }
                assertTrue(threads.size > 1)
                assertArrayEquals(before, input)
            }
        }
    }

    @Test fun reuseRespectsBudgetEvictionAndFailure() {
        RawWorkspace(8, 2L * input.size).use { ws ->
            fun draw(): ByteArray {
                lateinit var result: ByteArray
                ws.process(input, w, h, 4095, 256, frame, false, {}) { result = it }
                return result
            }
            val first = draw()
            val reference = first.clone()
            first.fill(123)
            assertSame(first, draw())
            assertArrayEquals(reference, first)
            ws.clear()
            val second = draw()
            assertNotSame(first, second)
            val caller = Thread.currentThread()
            val failure = runCatching {
                ws.process(input, w, h, 4095, 256, frame, true, {
                    if (Thread.currentThread() !== caller) throw InterruptedException("cancel")
                }) { fail("must not publish") }
            }.exceptionOrNull()
            assertTrue(failure is InterruptedException)
            val third = draw()
            assertNotSame(second, third)
            assertArrayEquals(reference, third)
        }
        RawWorkspace(4, 0).use { ws ->
            var last: ByteArray? = null
            repeat(2) {
                ws.process(input, w, h, 4095, 256, frame, true, {}) {
                    assertNotSame(last, it)
                    last = it
                }
            }
        }
    }

    @Test fun zeroStrengthStillClampsTheFirstStageAndKeepsLaterRowsIntact() {
        val cfg = FaultConfig.defaults().experimental(true)
        val model = FaultModel(43)
        val params = EffectParameters.defaults()
        val zeros = mapOf(
            Effects.MOTION_BLUR to mapOf("blurX" to 0f, "blurY" to 0f),
            Effects.THERMAL_NOISE to mapOf("noiseAmplitude" to 0f),
            Effects.PIXEL_DAMAGE to mapOf("sensorNoise" to 0f, "pixelDensity" to 0f, "columnDensity" to 0f),
            Effects.EXPOSURE to mapOf("exposureDepth" to 0f),
            Effects.SMEAR to mapOf("smearAmount" to 0f, "smearLength" to .1f),
            Effects.BIT_ERROR to mapOf("bitProbability" to 0f),
            Effects.CFA_ERROR to mapOf("cfaCoverage" to 0f),
        )
        val nodes = zeros.map { (id, zero) ->
            val n = model.inspect(id, params, .9f, cfg)
            FaultNode(id, n.identity, n.motion, n.event, n.profile, n.mechanism + zero)
        }
        val small = input.copyOf(17 * 11 * 2)
        val bounded = small.clone()
        for (i in 0 until 17 * 11) RawGlitch.write(bounded, i, minOf(4095, RawGlitch.read(small, i)))
        for (n in nodes) assertArrayEquals(bounded, RawGlitch.apply(small, 17, 11, 4095, 256, n))
        val f = EffectState.Frame(nodes.map { it.id }.toIntArray(), .9f, params, 1, .1, nodes, true)
        assertArrayEquals(bounded, RawGlitch.chain(small, 17, 11, 4095, 256, f))
    }
}
