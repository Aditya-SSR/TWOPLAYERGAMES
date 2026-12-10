package studio.touchline.core

/** Tracks confined motion near the boards, including jitter from repeated player contact. */
internal class EdgeStallCountdown {
    private var anchorX = 0f
    private var anchorY = 0f
    private var trappedSteps = 0

    val secondsLeft: Int
        get() = if (trappedSteps < NOTICE_STEPS) 0
        else RESET_SECONDS - trappedSteps / Pitch.STEPS_PER_SECOND

    /** Returns true exactly once when the ball has stayed trapped for five seconds of play. */
    fun advance(ball: Body): Boolean {
        val nearWall = ball.x <= Pitch.LEFT + WALL_BAND || ball.x >= Pitch.RIGHT - WALL_BAND ||
            ball.y <= Pitch.BOTTOM + WALL_BAND || ball.y >= Pitch.TOP - WALL_BAND
        if (!nearWall) {
            clear()
            return false
        }
        val dx = ball.x - anchorX
        val dy = ball.y - anchorY
        if (trappedSteps == 0 || dx * dx + dy * dy > DRIFT_RADIUS * DRIFT_RADIUS) {
            anchorX = ball.x
            anchorY = ball.y
            trappedSteps = 0
        }
        if (++trappedSteps < RESET_STEPS) return false
        clear()
        return true
    }

    fun clear() {
        trappedSteps = 0
    }

    companion object {
        const val RESET_SECONDS = 5
        private const val RESET_STEPS = RESET_SECONDS * Pitch.STEPS_PER_SECOND
        private const val NOTICE_STEPS = Pitch.STEPS_PER_SECOND / 5
        private const val WALL_BAND = Pitch.BALL_RADIUS + 12f
        private const val DRIFT_RADIUS = Pitch.BALL_RADIUS * 2f
    }
}
