package dev.sigil.android.core

import org.junit.Assert.*
import org.junit.Test

class CaptureGateTest {
    private fun frame(x: Double = .5, sharpness: Double = 500.0) = FocusMeasure(true, x, .5, .5, sharpness, 70.0, 180.0)
    @Test fun focusesAndCapturesOnlyAfterStableSharpFrames() {
        val gate = CaptureGate()
        assertTrue(gate.update(frame(), 0, true).focus)
        gate.focused()
        assertFalse(gate.update(frame(), 300, true).capture)
        assertFalse(gate.update(frame(sharpness = 550.0), 600, true).capture)
        assertTrue(gate.update(frame(sharpness = 560.0), 900, true).capture)
    }
    @Test fun blurMovementAndUnarmedManualModeCannotTriggerCapture() {
        val gate = CaptureGate()
        repeat(12) { assertFalse(gate.update(frame(sharpness = 8.0), it * 350L, true).capture) }
        gate.reset()
        repeat(10) { assertFalse(gate.update(frame(x = if (it % 2 == 0) .3 else .6), it * 350L, true).capture) }
        gate.reset()
        repeat(10) { assertFalse(gate.update(frame(), it * 350L, false).capture) }
        assertEquals(CaptureStage.SEARCH, gate.update(FocusMeasure(false), 9000, true).status.stage)
    }
}
