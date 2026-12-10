package studio.touchline.core

import kotlin.math.exp
import kotlin.math.hypot

/**
 * Draws a remote body without freezes or jumps when snapshots arrive late or bunched together.
 *
 * Between snapshots it extrapolates the last one along its velocity, so a stalled link keeps the body moving for up
 * to [maxExtrapolation] seconds instead of stopping. When the next snapshot arrives, the difference between where the
 * body was drawn and where the new snapshot says it is gets folded in over [decay] seconds, so a burst of catch-up
 * does not show as a jump. A difference larger than [snapDistance] (a respawn, say) is applied at once.
 *
 * Unlike a jitter buffer this adds no delay, so the body stays on the same timeline as the locally predicted player
 * and ball. The cost is that a sudden change of direction during a stall is drawn wrongly until the next snapshot.
 * Times are in seconds from any steady clock, such as [System.nanoTime] divided by 1e9.
 */
class RemoteSmoother(
    private val maxExtrapolation: Float = 0.15f,
    private val decay: Float = 0.09f,
    private val snapDistance: Float = 48f,
) {
    private var anchor: Body? = null
    private var anchorAt = 0.0
    private var errorX = 0f
    private var errorY = 0f
    private var errorAt = 0.0

    var x = 0f
        private set
    var y = 0f
        private set

    init {
        require(maxExtrapolation >= 0f && decay > 0f && snapDistance > 0f)
    }

    /** Places the body exactly on [body] with no blending. */
    fun snap(body: Body, now: Double) {
        anchor = body
        anchorAt = now
        errorX = 0f
        errorY = 0f
        errorAt = now
        x = body.x
        y = body.y
    }

    /** Takes a newer snapshot and carries the visible position across to it without a jump. */
    fun accept(body: Body, now: Double) {
        if (anchor == null) {
            snap(body, now)
            return
        }
        sample(now)
        val shownX = x
        val shownY = y
        anchor = body
        anchorAt = now
        val differenceX = shownX - body.x
        val differenceY = shownY - body.y
        if (hypot(differenceX, differenceY) > snapDistance) {
            errorX = 0f
            errorY = 0f
        } else {
            errorX = differenceX
            errorY = differenceY
        }
        errorAt = now
        sample(now)
    }

    /** Updates [x] and [y] for time [now]. */
    fun sample(now: Double) {
        val base = anchor ?: return
        val ahead = (now - anchorAt).toFloat().coerceIn(0f, maxExtrapolation)
        val remaining = exp(-(now - errorAt).coerceAtLeast(0.0) / decay).toFloat()
        // Same bounds the host applies to a player, so extrapolation never leaves the pitch.
        x = (base.x + base.vx * ahead).coerceIn(Pitch.LEFT + Pitch.PLAYER_RADIUS, Pitch.RIGHT - Pitch.PLAYER_RADIUS) +
            errorX * remaining
        y = (base.y + base.vy * ahead).coerceIn(Pitch.BOTTOM + Pitch.PLAYER_RADIUS, Pitch.TOP - Pitch.PLAYER_RADIUS) +
            errorY * remaining
    }
}
