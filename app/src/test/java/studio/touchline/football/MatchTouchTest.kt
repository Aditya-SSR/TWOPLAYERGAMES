package studio.touchline.football

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.viewport.Viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchTouchTest {
    private var steering = true
    private var shooting = true
    private val pitchCoordinates = object : Viewport() {
        override fun unproject(screenCoords: Vector2): Vector2 = screenCoords
    }

    private fun controls(mode: Mode = Mode.LOCAL) =
        MatchTouch(pitchCoordinates, mode, { steering }, { shooting }, { _, _ -> false })

    @Test
    fun joystickKeepsMovingAndChangingDirectionWhileShotCharges() {
        val touch = controls()
        assertTrue(touch.touchDown(282, 60, 5, 0))
        assertTrue(touch.touchDown(78, 60, 1, 0))
        assertTrue(touch.touchDragged(78, 100, 1))
        val forward = touch.update(0.31f)[0]
        assertEquals(1f, forward.y, 0.001f)
        assertEquals(0.5f, forward.charge, 0.001f)
        assertTrue(touch.touchDragged(38, 60, 1))
        assertTrue(touch.touchDragged(78, 60, 5))
        assertEquals(-1f, touch.update(0.31f)[0].x, 0.001f)
        assertTrue(touch.touchUp(78, 60, 5, 0))
        val released = touch.update(0f)[0]
        assertEquals(1, released.kick)
        assertEquals(1f, released.power, 0.001f)
        assertEquals(0f, released.charge, 0.001f)
        assertEquals(-1f, released.x, 0.001f)
        assertTrue(touch.touchUp(38, 60, 1, 0))
        assertEquals(0f, touch.update(0f)[0].x, 0.001f)
    }

    @Test
    fun thumbHeldDuringKickoffWorksWhenPlayStarts() {
        val touch = controls(Mode.GUEST)
        shooting = false
        assertTrue(touch.touchDown(78, 98, 2, 0))
        assertFalse(touch.touchDown(282, 60, 3, 0))
        shooting = true
        assertEquals(-1f, touch.update(0.016f)[1].y, 0.001f)
        assertTrue(touch.touchDown(282, 60, 3, 0))
        assertTrue(touch.touchDragged(110, 60, 2))
        val input = touch.update(0.16f)[1]
        assertEquals(-1f, input.x, 0.001f)
        assertTrue(input.charge > 0f)
    }

    @Test
    fun dragCanRecoverSteeringAfterAnInterruptedTouch() {
        val touch = controls()
        steering = false
        assertFalse(touch.touchDown(78, 60, 6, 0))
        steering = true
        assertTrue(touch.touchDragged(106, 62, 6))
        assertTrue(touch.update(0.016f)[0].x > 0.9f)
        assertTrue(touch.touchDown(282, 60, 4, 0))
        assertTrue(touch.touchCancelled(282, 60, 4, 0))
        val input = touch.update(0.016f)[0]
        assertEquals(0, input.kick)
        assertTrue(input.x > 0.9f)
    }
}
