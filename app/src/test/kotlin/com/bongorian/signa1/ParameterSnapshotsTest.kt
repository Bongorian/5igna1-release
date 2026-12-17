package com.bongorian.signa1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ParameterSnapshotsTest {
    @Test fun editsShareOnlyImmutableStagesAndLeaveCapturedValuesIntact() {
        val row = Effects.ROW_ERROR
        val defaults = EffectParameters.defaults()
        val original = defaults.encode()
        val edited = defaults.with(row, "loss", .91f).reseed(row, 17L)
            .withEventIdentity(row, 41L).override(row, "timeScale", 2f)
        val capture = EffectState.defaults().edit(true, 1 shl row, edited).snapshot(false, 0)
        val saved = capture.parameters.encode()
        val other = edited.override(Effects.EXPOSURE, "timeScale", 3f)
        assertSame(edited.overrides(row), other.overrides(row))
        assertTrue(runCatching { (other.overrides(row) as MutableMap).clear() }.isFailure)
        val reset = other.reset(row)
        assertEquals(17L, reset.identity(row))
        assertTrue(!reset.fixedEventIdentity(row) && !reset.manual(row, "timeScale"))
        assertEquals(defaults.get(row, "loss"), reset.get(row, "loss"), 0f)
        assertTrue(reset.sameStage(Effects.EXPOSURE, other))
        assertTrue(!other.automatic(row, "timeScale").manual(row, "timeScale"))
        assertEquals(saved, capture.parameters.encode())
        assertEquals(saved, EffectParameters.decode(saved).encode())
        assertEquals(original, EffectParameters.defaults().encode())
    }

    @Test fun smallPhotoSizesRemainDistinguishable() {
        assertEquals("120×160", CameraOptions.photoSummary(120, 160))
        assertEquals("0.1 MP", CameraOptions.photoSummary(250, 200))
        assertEquals("12.0 MP", CameraOptions.photoSummary(4000, 3000))
    }
}
