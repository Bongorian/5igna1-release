package com.bongorian.signa1

import java.util.Random
import org.junit.Test

class CreativeEditsTest {
    private val pixel = Effects.PIXEL_DAMAGE
    private val row = Effects.ROW_ERROR
    private val original = EffectState.defaults().single(pixel).amount(.19f)
    private val controls = original.parameters().with(pixel, "density", .11f)
        .override(pixel, "timeScale", 2f).override(pixel, "timeOffset", -2f)
        .withEventIdentity(row, 77L)
    private val chain = original.edit(true, (1 shl pixel) or (1 shl row), controls)
    private val locks = RandomLocks.NONE.toggleLevel().toggle(pixel, "density")
        .toggle(pixel, RandomLocks.SEED).toggle(pixel, "@timeScale").toggle(row, RandomLocks.EVENT)

    @Test fun presetRoundTripIncludesHiddenStagesAndManualValues() {
        val look = Look(chain.single(pixel), locks)
        val restored = Look.decode(look.encode())
        check(restored.same(look) && restored.encode() == look.encode())
        check(!restored.same(Look(original, locks)))
        check(restored.effects.parameters().eventIdentity(row, 0L) == 77L)
        listOf("2\n\n" + chain.encode(), "1\n1:unknown\n" + chain.encode(),
            "1\n99:*\n" + chain.encode(), "1\nlevel\n3|1|4|NaN|").forEach {
            check(runCatching { Look.decode(it) }.isFailure)
        }
    }

    @Test fun partialLocksKeepValuesAndMembershipButLetOtherValuesChange() {
        val random = Random(23)
        repeat(150) {
            val next = EffectRandomizer.chain(chain, Effects.ORDER, random, locks)
            check(next.enabled(pixel) && next.enabled(row) && next.ids().size in 2..5)
            check(next.amount == chain.amount)
            val p = next.parameters()
            check(p.identity(pixel) == controls.identity(pixel))
            check(p.get(pixel, "density") == .11f && p.get(pixel, "hot") != controls.get(pixel, "hot"))
            check(p.overrides(pixel) == mapOf("timeScale" to 2f))
            check(p.eventIdentity(row, 0L) == 77L)
        }
        val next = EffectRandomizer.reseed(chain, Effects.ORDER, random, locks)
        check(next.parameters().sameStage(pixel, controls))
        check(next.parameters().identity(row) != controls.identity(row))
        check(controls.overrides(pixel).size == 2)
    }

    @Test fun wholeLocksPreserveBypassedStagesWithoutActivatingDormantOnes() {
        val protected = locks.toggle(pixel, RandomLocks.ALL)
        val next = EffectRandomizer.chain(chain, intArrayOf(pixel), Random(99), protected)
        check(chain.sameControls(next))
        val single = EffectRandomizer.chain(chain.single(pixel), intArrayOf(pixel), Random(99), protected)
        check(!single.enabled(row) && single.parameters().sameStage(row, controls))
        val all = Effects.ORDER.filter { it > 0 }
        val pinned = all.fold(RandomLocks.NONE.toggleLevel()) { acc, id -> acc.toggle(id, RandomLocks.ALL) }
        val full = chain.chain(all.fold(0) { mask, id -> mask or (1 shl id) })
        check(full.sameControls(EffectRandomizer.chain(full, Effects.ORDER, Random(8), pinned)))
    }

    @Test fun batchedShuffleMatchesLegacyControlOrder() {
        val reference = Random(730)
        val batched = Random(730)
        for (id in Effects.ORDER) {
            if (id == Effects.CLEAN) continue
            var expected = controls.clearOverrides(id).reseed(id, reference.nextLong())
            for (control in Effects.CONTROLS[id]) expected = expected.with(id, control.key, reference.nextFloat())
            val next = controls.shuffled(id, RandomLocks.NONE, batched)
            check(expected.encode() == next.encode())
        }
    }

    @Test fun historyBoundsBranchingAndNoOp() {
        fun at(n: Int) = Look(original.amount(n / 100f), locks)
        val history = LookHistory()
        for (i in 0 until 80) history.record(at(i), at(i+1))
        var current = at(80)
        repeat(LookHistory.LIMIT) { current = checkNotNull(history.step(current, false)) }
        check(current.same(at(30)) && !history.canUndo)
        history.record(current, Look.decode(current.encode()))
        current = checkNotNull(history.step(current, true))
        check(current.same(at(31)))
        history.record(current, Look(current.effects, locks.toggleLevel()))
        check(!history.canRedo && history.canUndo)
    }
}
