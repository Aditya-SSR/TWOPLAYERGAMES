package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CourierRunTest {
    @Test
    fun fiveSignalsBuildAShieldThatAbsorbsOneCollision() {
        val run = CourierRun(seed = 42)
        repeat(CourierRun.SIGNALS_PER_SHIELD) {
            assertEquals(CourierRun.Crossing.SIGNAL, pass(run, run.gates.first().signalLane))
        }
        assertEquals(125, run.score)
        assertEquals(5, run.streak)
        assertTrue(run.shield)

        assertEquals(CourierRun.Crossing.SHIELD, pass(run, blockedLane(run)))
        assertEquals(125, run.score)
        assertEquals(0, run.streak)
        assertFalse(run.shield)
        assertFalse(run.crashed)

        assertEquals(CourierRun.Crossing.CRASH, pass(run, blockedLane(run)))
        assertEquals(6, run.cleared)
        assertTrue(run.crashed)
        val distance = run.distance
        assertNull(run.step(0.05))
        assertEquals(distance, run.distance, 0.0)
        assertEquals(125, run.score)
    }

    @Test
    fun detourScoresTenAndBreaksTheStreak() {
        val run = CourierRun(seed = 97)
        assertEquals(CourierRun.Crossing.SIGNAL, pass(run, run.gates.first().signalLane))
        assertEquals(CourierRun.Crossing.DETOUR, pass(run, checkNotNull(run.gates.first().detourLane)))
        assertEquals(25, run.score)
        assertEquals(0, run.streak)
        assertFalse(run.crashed)
    }

    @Test
    fun seededTracksStayPlayableAndDifficultyIsBounded() {
        val run = CourierRun(seed = 55)
        val same = CourierRun(seed = 55)
        val initialSpeed = run.speed
        repeat(90) {
            assertEquals(4, run.gates.size)
            assertEquals(run.gates, same.gates)
            assertTrue(run.gates.zipWithNext().all { (a, b) -> b.distance > a.distance })
            assertTrue(run.gates.all { gate ->
                gate.signalLane in 0..2 && (gate.detourLane == null ||
                    gate.detourLane in 0..2 && gate.detourLane != gate.signalLane)
            })
            assertEquals(pass(run, run.gates.first().signalLane), pass(same, same.gates.first().signalLane))
        }
        assertTrue(run.speed > initialSpeed)
        assertEquals(1.88, run.speed, 0.0)
        assertEquals(run.score, same.score)
    }

    @Test
    fun invalidInputsAndLongFramesDoNotSkipAGate() {
        val run = CourierRun(seed = 8)
        run.choose(-1)
        run.choose(CourierRun.LANES)
        assertEquals(1, run.lane)
        assertNull(run.step(Double.NaN))
        assertNull(run.step(-1.0))
        assertEquals(0.0, run.distance, 0.0)
        assertNull(run.step(30.0))
        assertEquals(run.speed * 0.05, run.distance, 1e-9)
        assertEquals(0, run.cleared)
    }

    private fun blockedLane(run: CourierRun): Int {
        val gate = run.gates.first()
        return (0 until CourierRun.LANES).first { it != gate.signalLane && it != gate.detourLane }
    }

    private fun pass(run: CourierRun, lane: Int): CourierRun.Crossing {
        run.choose(lane)
        repeat(80) { run.step(0.05)?.let { return it } }
        error("Expected to reach the next gate")
    }
}
