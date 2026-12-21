package com.bongorian.signa1

import org.junit.Test

class StudioLooksTest {
    @Test fun studioLooksAreDistinctAndPortable() {
        val looks = StudioLooks.collection
        check(looks.size == 8 && looks.map { it.encode() }.toSet().size == 8)
        for (look in looks) {
            check(Look.decode(look.encode()).same(look))
            val state = look.effects
            check(state.amount in .1f..1f && state.ids().size >= 2)
            check(state.ids().all { Effects.point(it) > Effects.Point.READOUT && !Effects.physical(it) })
            val config = FaultConfig.defaults().enabled(false)
            val applied = FaultModel().apply(state.snapshot(false, 0), config)
            check(applied.afterReadout().nodes.size == state.ids().size)
            val changed = state.amount(.1f)
            check(changed.amount != state.amount)
        }
    }

    @Test fun cameraAndStudioHaveIndependentHistory() {
        val camera = Look(EffectState.defaults(), RandomLocks.NONE.toggleLevel())
        val session = CameraHistory()
        val first = StudioLooks.collection.first()
        val last = StudioLooks.collection.last()
        session.edits.record(camera, first)
        session.studioEdits.record(first, last)
        check(session.studioEdits.step(last, false)!!.same(first))
        session.studioEdits = LookHistory()
        check(!session.studioEdits.canRedo && !session.studioEdits.canUndo)
        check(session.edits.step(first, false)!!.same(camera))
    }
}
