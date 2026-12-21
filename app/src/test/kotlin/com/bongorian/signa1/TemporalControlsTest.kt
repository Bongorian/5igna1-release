package com.bongorian.signa1

import org.junit.Test

class TemporalControlsTest {
    private val stream = Effects.STREAM_ERROR
    private val vhs = Effects.VHS
    private val defaults = EffectParameters.defaults()
    private val controls = listOf("datamosh", "feedback", "lineDecay")
    private fun state(p: EffectParameters) = EffectState.defaults()
        .edit(true, (1 shl stream) or (1 shl vhs), p).amount(.5f)

    private fun frame(p: EffectParameters, amount: Float = .5f) =
        FaultModel().apply(state(p).amount(amount).snapshot(false, 0), FaultConfig.defaults())

    @Test fun existingLooksAndPhotoDescriptionsRemainReadable() {
        val p = defaults.with(stream, "loss", .36f).with(vhs, "tracking", .67f)
        val legacy = p.encode().replace(Regex(",(?:datamosh|feedback|lineDecay|tapeDamage)=[^,;]+"), "")
        check(legacy != p.encode())
        check(EffectParameters.decode(legacy).encode() == p.encode())
        val compact = p.describe(state(p).ids())
        check((controls + "tapeDamage").none { "$it=" in compact })
        val saved = SavedSignal.read("5igna1 1.8.0 | STREAM ERROR → VHS | LEVEL=0.5$compact")
        check(saved?.state?.encode() == state(p).encode())
        check(frame(p).temporalStream == null)
        check(frame(p).nodes.last().get("tapeDamage") == 0f)
    }

    @Test fun onlyDigitalStreamWithPositiveOutputNeedsHistory() {
        for (key in controls) {
            val p = defaults.with(stream, key, .8f)
            check(frame(p).temporalStream?.get(key) == .4f)
            check(frame(p, 0f).temporalStream == null)
            check(frame(p.override(stream, key, 0f)).temporalStream == null)
            check(frame(defaults.override(stream, key, .3f)).temporalStream?.get(key) == .3f)
            check(frame(p.with(stream, "streamModel", 1f)).temporalStream == null)
            check(frame(p).through(Effects.Point.COLOR).temporalStream == null)
            check(frame(p.reset(stream)).temporalStream == null)
            check(state(p).snapshot(false, 2).ids().isEmpty())
        }
    }

    @Test fun tapeIsIsolatedAndNewControlsSurvivePresetsAndLocks() {
        val p = defaults.with(vhs, "tapeDamage", .6f).with(stream, "feedback", .9f)
        check(frame(p).nodes.last().get("tapeDamage") == .3f)
        for (kind in 1..3) {
            val other = p.with(vhs, "transport", kind / 3f)
            check(FaultCapabilities.active(vhs, other, false).none { it.key == "tapeDamage" })
            check(frame(other).nodes.last().get("tapeDamage") == 0f)
        }
        val locks = RandomLocks.NONE.toggle(stream, "feedback").toggle(vhs, "tapeDamage")
        val look = Look(state(p), locks)
        check(Look.decode(look.encode()).same(look))
        check(p.shuffled(stream, locks, java.util.Random(17)).get(stream, "feedback") == .9f)
        check(p.shuffled(vhs, locks, java.util.Random(18)).get(vhs, "tapeDamage") == .6f)
    }
}
