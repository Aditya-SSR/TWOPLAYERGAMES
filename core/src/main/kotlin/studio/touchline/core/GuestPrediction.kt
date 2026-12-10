package studio.touchline.core

import kotlin.math.exp
import kotlin.math.hypot

/** Replays local input the host has not simulated yet. Scores always come from snapshots. */
class GuestPrediction(private val ballLead: Float = SMOOTH_BALL_LEAD) {
    private data class Step(val tick: Int, val controls: Controls)

    private val history = ArrayDeque<Step>()
    private var matchId: String? = null
    private var active = false
    private var lastBallReset = 0
    private var ballAge = 0f
    private var speculativeKick = 0
    private var lastLocalKick = 0

    var tick = 0
        private set
    var player: Body? = null
        private set
    var ball: Body? = null
        private set

    fun accept(frame: Frame, play: Boolean) {
        if (matchId != frame.matchId) {
            matchId = frame.matchId
            history.clear()
            tick = 0
            lastLocalKick = 0
            speculativeKick = 0
            lastBallReset = frame.ballResetCount
            ball = null
        }
        if (!play) {
            stop(frame)
            return
        }
        if (frame.ballResetCount != lastBallReset) {
            lastBallReset = frame.ballResetCount
            speculativeKick = 0
        }

        while (history.isNotEmpty() && history.first().tick <= frame.guestTick) history.removeFirst()
        tick = maxOf(tick, frame.guestTick)
        var corrected = frame.players[1]
        for (step in history) corrected = FootballMotion.move(corrected, step.controls)
        player = corrected
        active = true
        val accepted = frame.guestKick >= speculativeKick && speculativeKick != 0
        val continueShot = accepted && speculativeKick == lastLocalKick &&
            frame.events.any { it.type == Hit.KICK && it.player == 1 && it.kick == speculativeKick } &&
            ball?.let { hypot(it.x - frame.ball.x, it.y - frame.ball.y) <= 34f } == true
        if (continueShot) {
            // The host has confirmed this shot. Keep its trajectory and blend out small position differences.
            val predicted = requireNotNull(ball)
            ball = frame.ball.copy(x = predicted.x + (frame.ball.x - predicted.x) * 0.32f,
                y = predicted.y + (frame.ball.y - predicted.y) * 0.32f)
            ballAge = 0.045f
            speculativeKick = 0
        } else if (speculativeKick == 0 || accepted || ballAge >= MAX_SHOT_LEAD) {
            ball = frame.ball
            ballAge = 0f
            speculativeKick = 0
        }
    }

    fun stop(frame: Frame) {
        lastBallReset = frame.ballResetCount
        history.clear()
        active = false
        player = frame.players[1]
        ball = frame.ball
        ballAge = 0f
        speculativeKick = 0
        lastLocalKick = maxOf(lastLocalKick, frame.guestKick)
    }

    fun advance(input: Controls, opponent: Body): Impact? {
        if (!active) return null
        tick++
        if (history.size >= MAX_HISTORY) history.removeFirst()
        history.addLast(Step(tick, input))
        val moved = FootballMotion.move(requireNotNull(player), input)
        player = separate(moved, opponent)
        var preview: Impact? = null
        val currentBall = requireNotNull(ball)
        if (input.kick > lastLocalKick) {
            lastLocalKick = input.kick
            if (speculativeKick == 0) {
                FootballMotion.kick(requireNotNull(player), currentBall, input.power)?.let { shot ->
                    ball = shot
                    ballAge = 0f
                    speculativeKick = input.kick
                    preview = Impact(0, Hit.KICK, currentBall.x, currentBall.y,
                        0.4f + 0.6f * input.power, 1, input.kick)
                }
            }
        }
        val limit = if (speculativeKick == 0) ballLead else MAX_SHOT_LEAD
        if (ballAge < limit) {
            val moving = requireNotNull(ball)
            val step = Pitch.STEP.coerceAtMost(limit - ballAge)
            ballAge += step
            val friction = exp(-0.78f * step)
            ball = moving.copy(
                x = (moving.x + moving.vx * step).coerceIn(Pitch.LEFT, Pitch.RIGHT),
                y = (moving.y + moving.vy * step).coerceIn(Pitch.BOTTOM - 10f, Pitch.TOP + 10f),
                vx = moving.vx * friction,
                vy = moving.vy * friction,
            )
        }
        return preview
    }

    private fun separate(player: Body, opponent: Body): Body {
        val dx = player.x - opponent.x
        val dy = player.y - opponent.y
        val distance = hypot(dx, dy)
        val reach = 2f * Pitch.PLAYER_RADIUS
        if (distance >= reach || distance < 0.01f) return player
        val correction = (reach - distance) / distance * 0.5f
        return FootballMotion.bounded(player.copy(x = player.x + dx * correction, y = player.y + dy * correction))
    }

    companion object {
        /**
         * How far past the newest snapshot the ball is advanced when no shot is pending. Snapshots normally arrive
         * every 36 ms, so this only matters when the link stalls, and then it keeps the ball moving instead of
         * freezing it. [PLAIN_BALL_LEAD] is the earlier, shorter value.
         */
        const val SMOOTH_BALL_LEAD = 0.12f
        const val PLAIN_BALL_LEAD = 0.065f
        private const val MAX_HISTORY = 42
        private const val MAX_SHOT_LEAD = 0.23f
    }
}
