package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendCadenceTest {
    @Test
    fun carriesFractionalFrameTimeInsteadOfQuantizingEveryInterval() {
        val cadence = SendCadence(36_000_000)
        val frames = (0..600).filter { cadence.due(it * 16_666_667L) }
        assertEquals(278, frames.size)
        assertTrue(frames.zipWithNext().any { (a, b) -> b - a == 2 })
        assertTrue(frames.zipWithNext().all { (a, b) -> b - a <= 3 })
    }

    @Test
    fun longStallDoesNotBurstOldUpdates() {
        val cadence = SendCadence(36)
        assertTrue(cadence.due(0))
        assertTrue(cadence.due(400))
        assertFalse(cadence.due(400))
        assertFalse(cadence.due(431))
        assertTrue(cadence.due(432))
    }

    @Test
    fun urgentTransitionSendsImmediatelyAndRestartsDeadline() {
        val cadence = SendCadence(36)
        assertTrue(cadence.due(0))
        assertFalse(cadence.due(5))
        assertTrue(cadence.due(5, urgent = true))
        assertFalse(cadence.due(36))
        assertTrue(cadence.due(41))
        cadence.reset()
        assertTrue(cadence.due(42))
    }
}
