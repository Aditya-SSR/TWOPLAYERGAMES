package studio.touchline.football

import com.badlogic.gdx.math.Vector2
import kotlin.math.hypot

/** Correlates local control callbacks with the first affected frame submitted by the renderer. */
internal class InputLatency(private val trace: LatencyTrace) {
    private data class Steering(val id: Int, val at: Long, val x: Float, val y: Float)
    private data class Kick(val id: Int, val at: Long)
    private val steering = arrayOfNulls<Steering>(2)
    private val kicks = LinkedHashMap<Pair<Int, Int>, Kick>()
    private var preview: Kick? = null
    private var confirmed: Kick? = null
    private var sequence = 0

    fun input(slot: Int, kick: Int, position: Vector2) {
        val now = System.nanoTime()
        val id = ++sequence
        if (kick == 0) {
            steering[slot]?.let { trace.record("steer_superseded", 1, it.id, now) }
            steering[slot] = Steering(id, now, position.x, position.y)
        } else {
            if (kicks.size == 16) kicks.remove(kicks.keys.first())
            kicks[slot to kick] = Kick(id, now)
            trace.record("kick_released", 1, id, now)
        }
    }

    fun kickVisible(slot: Int, kick: Int, predicted: Boolean) {
        if (predicted) preview = kicks[slot to kick]
        else confirmed = kicks.remove(slot to kick)
    }

    fun frameSubmitted(positions: Array<Vector2>, now: Long) {
        for (slot in positions.indices) {
            val sample = steering[slot] ?: continue
            val distance = hypot(positions[slot].x - sample.x, positions[slot].y - sample.y)
            if (distance >= 0.35f) {
                trace.elapsed("steer_to_submit_ns", sample.at, sample.id, now)
                steering[slot] = null
            } else if (now - sample.at >= 250_000_000L) {
                trace.record("steer_no_motion", 1, sample.id, now)
                steering[slot] = null
            }
        }
        preview?.let { trace.elapsed("kick_preview_to_submit_ns", it.at, it.id, now) }
        confirmed?.let { trace.elapsed("kick_confirmed_to_submit_ns", it.at, it.id, now) }
        preview = null
        confirmed = null
    }

    fun clear() {
        steering.fill(null)
        kicks.clear()
    }
}
