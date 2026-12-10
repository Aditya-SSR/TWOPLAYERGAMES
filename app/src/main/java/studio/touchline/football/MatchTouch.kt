package studio.touchline.football

import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.viewport.Viewport
import kotlin.math.hypot
import studio.touchline.core.Controls
import studio.touchline.core.Pitch

class MatchTouch(
    private val viewport: Viewport,
    private val mode: Mode,
    private val steeringEnabled: () -> Boolean,
    private val shootingEnabled: () -> Boolean,
    private val onTap: (Float, Float) -> Boolean,
    internal var sampledInput: ((slot: Int, kick: Int) -> Unit)? = null,
) : InputAdapter() {
    private class Pad {
        var stick = -1
        var kickFinger = -1
        var x = 0f
        var y = 0f
        var held = 0f
        var kick = 0
        var power = 0f
    }

    private val pads = Array(2) { Pad() }
    private val point = Vector2()
    private val impulses = Array(2) { Controls() }

    fun update(delta: Float): Array<Controls> {
        for ((slot, pad) in pads.withIndex()) {
            if (pad.kickFinger >= 0) pad.held = (pad.held + delta).coerceAtMost(CHARGE_TIME)
            val flipped = mode == Mode.GUEST || mode == Mode.LOCAL && slot == 1
            val sign = if (flipped) -1f else 1f
            impulses[slot] = Controls(
                pad.x * sign, pad.y * sign, pad.kick, pad.power,
                if (pad.kickFinger >= 0) (pad.held / CHARGE_TIME).coerceAtLeast(0.01f) else 0f,
            )
        }
        return impulses
    }

    fun stick(slot: Int, target: Vector2): Vector2 = target.set(pads[slot].x, pads[slot].y)

    override fun touchDown(x: Int, y: Int, pointer: Int, button: Int): Boolean {
        // A reused pointer can only own one control, even after an interrupted gesture.
        release(pointer, shoot = false)
        viewport.unproject(point.set(x.toFloat(), y.toFloat()))
        if (onTap(point.x, point.y)) return true
        if (!steeringEnabled()) return false
        val slot = slotAtTouch()
        if (slot < 0) return false
        orientTouch(slot)
        if (claimStick(slot, pointer)) return true

        val pad = pads[slot]
        if (!shootingEnabled() || pad.kickFinger >= 0 || hypot(point.x - KICK_X, point.y - PAD_Y) > 59f) {
            return false
        }
        pad.kickFinger = pointer
        pad.held = 0f
        return true
    }

    override fun touchDragged(x: Int, y: Int, pointer: Int): Boolean {
        // The charging finger keeps its original role even if it crosses the joystick.
        if (pads.any { it.kickFinger == pointer }) return true
        if (!steeringEnabled()) return false
        val ownedSlot = pads.indexOfFirst { it.stick == pointer }
        viewport.unproject(point.set(x.toFloat(), y.toFloat()))
        val slot = if (ownedSlot >= 0) ownedSlot else slotAtTouch()
        if (slot < 0) return false
        orientTouch(slot)
        if (ownedSlot < 0) return claimStick(slot, pointer)
        move(pads[slot], point.x, point.y)
        return true
    }

    override fun touchUp(x: Int, y: Int, pointer: Int, button: Int): Boolean =
        release(pointer, shootingEnabled())

    private fun slotAtTouch(): Int = when {
        point.x !in 0f..Pitch.WIDTH -> -1
        point.y in 0f..113f -> if (mode == Mode.GUEST) 1 else 0
        mode == Mode.LOCAL && point.y in (Pitch.HEIGHT - 113f)..Pitch.HEIGHT -> 1
        else -> -1
    }

    private fun orientTouch(slot: Int) {
        if (mode == Mode.LOCAL && slot == 1) point.set(Pitch.WIDTH - point.x, Pitch.HEIGHT - point.y)
    }

    private fun claimStick(slot: Int, pointer: Int): Boolean {
        val pad = pads[slot]
        if (pad.stick >= 0 || hypot(point.x - STICK_X, point.y - PAD_Y) > 62f) return false
        pad.stick = pointer
        move(pad, point.x, point.y)
        return true
    }

    override fun touchCancelled(x: Int, y: Int, pointer: Int, button: Int): Boolean = release(pointer, false)

    fun clear(resetKick: Boolean = false) {
        pads.forEach { pad ->
            pad.stick = -1
            pad.kickFinger = -1
            pad.x = 0f
            pad.y = 0f
            pad.held = 0f
            if (resetKick) {
                pad.kick = 0
                pad.power = 0f
            }
        }
    }

    private fun release(pointer: Int, shoot: Boolean): Boolean {
        for ((slot, pad) in pads.withIndex()) {
            if (pad.stick == pointer) {
                pad.stick = -1
                pad.x = 0f
                pad.y = 0f
                return true
            }
            if (pad.kickFinger == pointer) {
                pad.kickFinger = -1
                if (shoot) {
                    pad.kick++
                    sampledInput?.invoke(slot, pad.kick)
                    pad.power = pad.held / CHARGE_TIME
                }
                pad.held = 0f
                return true
            }
        }
        return false
    }

    private fun move(pad: Pad, x: Float, y: Float) {
        val dx = x - STICK_X
        val dy = y - PAD_Y
        val divisor = hypot(dx, dy).coerceAtLeast(29f)
        val xAxis = dx / divisor
        val yAxis = dy / divisor
        if (sampledInput != null && hypot(xAxis - pad.x, yAxis - pad.y) > 0.1f) {
            sampledInput?.invoke(if (pad === pads[0]) 0 else 1, 0)
        }
        pad.x = xAxis
        pad.y = yAxis
    }

    companion object {
        const val STICK_X = 78f
        const val KICK_X = 282f
        const val PAD_Y = 60f
        private const val CHARGE_TIME = 0.62f
    }
}
