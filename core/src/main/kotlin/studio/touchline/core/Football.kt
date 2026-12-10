package studio.touchline.core

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

object Pitch {
    const val WIDTH = 360f
    const val HEIGHT = 720f
    const val LEFT = 22f
    const val RIGHT = 338f
    const val BOTTOM = 154f
    const val TOP = 566f
    const val CENTER_X = WIDTH / 2
    const val CENTER_Y = HEIGHT / 2
    const val GOAL_HALF = 54f
    const val PLAYER_RADIUS = 17f
    const val BALL_RADIUS = 8f
    const val POST_RADIUS = 4f
    const val STEPS_PER_SECOND = 120
    const val STEP = 1f / STEPS_PER_SECOND
}

object MatchLength {
    const val DEFAULT = 45
    const val MIN = 15
    const val MAX = 600

    fun valid(seconds: Int) = seconds in MIN..MAX
    fun parse(value: String) = value.toIntOrNull()?.takeIf(::valid)
}

@Serializable
enum class Phase { READY, PLAY, GOAL, FINISHED }

@Serializable
enum class Hit { KICK, WALL, SAVE, GOAL, WHISTLE }

@Serializable
data class Impact(
    val id: Int,
    val type: Hit,
    val x: Float,
    val y: Float,
    val intensity: Float,
    val player: Int = -1,
    val kick: Int = 0,
)

@Serializable
data class Body(
    val x: Float,
    val y: Float,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val facingX: Float = 0f,
    val facingY: Float = 0f,
)

@Serializable
data class Controls(
    val x: Float = 0f,
    val y: Float = 0f,
    val kick: Int = 0,
    val power: Float = 0f,
    val charge: Float = 0f,
) {
    fun valid() = x.isFinite() && y.isFinite() && x in -1f..1f && y in -1f..1f &&
        kick in 0..1_000_000 && power in 0f..1f && charge in 0f..1f

    fun neutral() = Controls(kick = kick)
}

@Serializable
data class Frame(
    val matchId: String,
    val tick: Int,
    val phase: Phase,
    val phaseTime: Float,
    val seconds: Float,
    val goldenGoal: Boolean,
    val scores: List<Int>,
    val players: List<Body>,
    val ball: Body,
    val events: List<Impact>,
    val lastScorer: Int,
    val winner: Int,
    val rematch: List<Boolean> = listOf(false, false),
    val away: Boolean = false,
    val duration: Int = MatchLength.DEFAULT,
    val guestTick: Int = 0,
    val guestKick: Int = 0,
    val ballResetIn: Int = 0,
    val ballResetCount: Int = 0,
)

/** The host owns this simulation. Each step advances exactly 1/120 second. */
class FootballMatch(val id: String, private val duration: Float = MatchLength.DEFAULT.toFloat()) {
    private data class Player(
        var body: Body,
        var kickSeen: Int,
        var kickCooldown: Float = 0f,
    )

    private val players = Array(2) { Player(spawn(it), 0) }
    private val inputs = Array(2) { Controls() }
    private var ball = centerBall()
    private val events = ArrayDeque<Impact>(8)
    private val scores = IntArray(2)
    private var tick = 0
    private var eventId = 0
    private var phase = Phase.READY
    private var phaseTime = 2.5f
    private var remainingTicks = (duration / Pitch.STEP).roundToInt()
    private var goldenGoal = false
    private var lastScorer = -1
    private var winner = -1
    private var lastTouch = -1
    private var wallCooldown = 0f
    private val edgeStall = EdgeStallCountdown()
    private var ballResetCount = 0

    fun input(slot: Int, controls: Controls) {
        if (slot in players.indices && controls.valid() && controls.kick >= inputs[slot].kick) {
            inputs[slot] = controls
        }
    }

    fun advance() {
        if (phase == Phase.FINISHED) return
        tick++
        if (phase != Phase.PLAY) {
            players.forEachIndexed { slot, player -> player.kickSeen = inputs[slot].kick }
            phaseTime -= Pitch.STEP
            if (phaseTime <= 0f) {
                if (phase == Phase.GOAL) {
                    resetPositions()
                    phase = Phase.READY
                    phaseTime = 1.15f
                } else {
                    phase = Phase.PLAY
                    phaseTime = 0f
                    emit(Hit.WHISTLE, ball.x, ball.y, 0.55f)
                }
            }
            return
        }

        wallCooldown -= Pitch.STEP
        players.forEachIndexed { slot, player -> move(player, inputs[slot]) }
        separatePlayers()
        players.forEachIndexed { slot, player -> kick(slot, player, inputs[slot]) }
        val friction = exp(-0.78f * Pitch.STEP)
        ball = Body(
            ball.x + ball.vx * Pitch.STEP, ball.y + ball.vy * Pitch.STEP,
            ball.vx * friction, ball.vy * friction,
        )
        for (slot in players.indices) collideWithPlayer(slot)
        resolveBoundaries()
        if (phase == Phase.PLAY && !goldenGoal) {
            if (--remainingTicks <= 0) {
                if (scores[0] == scores[1]) {
                    goldenGoal = true
                    resetPositions()
                    phase = Phase.READY
                    phaseTime = 2f
                } else {
                    finish(if (scores[0] > scores[1]) 0 else 1)
                }
            }
        }
        if (phase != Phase.PLAY) {
            edgeStall.clear()
        } else if (edgeStall.advance(ball)) {
            ball = centerBall()
            lastTouch = -1
            wallCooldown = 0f
            ballResetCount++
            emit(Hit.WHISTLE, ball.x, ball.y, 0.55f)
        }
    }

    fun frame(
        rematch: List<Boolean> = listOf(false, false),
        away: Boolean = false,
        guestTick: Int = 0,
    ) = Frame(
        id, tick, phase, phaseTime.coerceAtLeast(0f), (remainingTicks * Pitch.STEP).coerceIn(0f, duration), goldenGoal, scores.toList(),
        players.map { it.body }, ball, events.toList(), lastScorer, winner, rematch, away,
        duration.toInt().coerceAtLeast(MatchLength.MIN), guestTick, players[1].kickSeen,
        ballResetIn = edgeStall.secondsLeft, ballResetCount = ballResetCount,
    )

    private fun move(player: Player, input: Controls) {
        player.body = FootballMotion.move(player.body, input)
        player.kickCooldown -= Pitch.STEP
    }

    private fun separatePlayers() {
        val a = players[0].body
        val b = players[1].body
        val dx = b.x - a.x
        val dy = b.y - a.y
        val distance = hypot(dx, dy)
        val separation = 2f * Pitch.PLAYER_RADIUS
        if (distance >= separation) return
        val nx = if (distance > 0.01f) dx / distance else 0f
        val ny = if (distance > 0.01f) dy / distance else 1f
        val correction = (separation - distance) * 0.5f
        players[0].body = FootballMotion.bounded(a.copy(x = a.x - nx * correction, y = a.y - ny * correction))
        players[1].body = FootballMotion.bounded(b.copy(x = b.x + nx * correction, y = b.y + ny * correction))
    }

    private fun kick(slot: Int, player: Player, input: Controls) {
        if (player.kickSeen == input.kick) return
        player.kickSeen = input.kick
        if (player.kickCooldown > 0f) return
        ball = FootballMotion.kick(player.body, ball, input.power) ?: return
        lastTouch = slot
        player.kickCooldown = 0.24f
        emit(Hit.KICK, ball.x, ball.y, 0.4f + 0.6f * input.power, slot, input.kick)
    }

    private fun collideWithPlayer(slot: Int) {
        val player = players[slot].body
        val dx = ball.x - player.x
        val dy = ball.y - player.y
        val distance = hypot(dx, dy)
        val limit = Pitch.PLAYER_RADIUS + Pitch.BALL_RADIUS
        if (distance >= limit) return
        val nx = if (distance > 0.01f) dx / distance else player.facingX
        val ny = if (distance > 0.01f) dy / distance else player.facingY
        val relative = (ball.vx - player.vx) * nx + (ball.vy - player.vy) * ny
        ball = ball.copy(x = player.x + nx * limit, y = player.y + ny * limit)
        if (relative >= 0f) return
        val speed = hypot(ball.vx, ball.vy)
        if (speed > 370f && lastTouch != slot) {
            emit(Hit.SAVE, ball.x, ball.y, (speed / 840f).coerceIn(0.35f, 1f), slot)
        }
        val change = (-relative * 1.38f).coerceAtMost(1250f)
        lastTouch = slot
        ball = ball.copy(vx = ball.vx + change * nx, vy = ball.vy + change * ny)
    }

    private fun resolveBoundaries() {
        val goalLeft = Pitch.CENTER_X - Pitch.GOAL_HALF
        val goalRight = Pitch.CENTER_X + Pitch.GOAL_HALF
        bouncePost(goalLeft, Pitch.BOTTOM)
        bouncePost(goalRight, Pitch.BOTTOM)
        bouncePost(goalLeft, Pitch.TOP)
        bouncePost(goalRight, Pitch.TOP)
        val left = Pitch.LEFT + Pitch.BALL_RADIUS
        val right = Pitch.RIGHT - Pitch.BALL_RADIUS
        if (ball.x < left || ball.x > right) {
            val vx = if (ball.x < left) max(0f, ball.vx) + max(0f, -ball.vx) * 0.87f
            else -max(0f, -ball.vx) - max(0f, ball.vx) * 0.87f
            wall(absSpeed = kotlin.math.abs(ball.vx - vx) * 0.5f)
            ball = ball.copy(x = ball.x.coerceIn(left, right), vx = vx)
        }
        if (ball.x in (goalLeft + Pitch.BALL_RADIUS)..(goalRight - Pitch.BALL_RADIUS)) {
            if (ball.y < Pitch.BOTTOM - Pitch.BALL_RADIUS) score(1)
            if (ball.y > Pitch.TOP + Pitch.BALL_RADIUS) score(0)
            return
        }
        val bottom = Pitch.BOTTOM + Pitch.BALL_RADIUS
        val top = Pitch.TOP - Pitch.BALL_RADIUS
        if (ball.y < bottom || ball.y > top) {
            val vy = if (ball.y < bottom) max(0f, ball.vy) + max(0f, -ball.vy) * 0.82f
            else -max(0f, -ball.vy) - max(0f, ball.vy) * 0.82f
            wall(kotlin.math.abs(ball.vy - vy) * 0.5f)
            ball = ball.copy(y = ball.y.coerceIn(bottom, top), vy = vy)
        }
    }

    private fun bouncePost(x: Float, y: Float) {
        val dx = ball.x - x
        val dy = ball.y - y
        val limit = Pitch.BALL_RADIUS + Pitch.POST_RADIUS
        val squared = dx * dx + dy * dy
        if (squared >= limit * limit) return
        val distance = sqrt(squared)
        val nx = if (distance > 0.01f) dx / distance else 0f
        val ny = if (distance > 0.01f) dy / distance else if (y < Pitch.CENTER_Y) 1f else -1f
        val dot = ball.vx * nx + ball.vy * ny
        if (dot < 0f) wall(-dot)
        val impulse = max(0f, -dot) * 1.8f
        ball = Body(x + nx * limit, y + ny * limit, ball.vx + nx * impulse, ball.vy + ny * impulse)
    }

    private fun wall(absSpeed: Float) {
        if (wallCooldown > 0f || absSpeed < 155f) return
        wallCooldown = 0.085f
        emit(Hit.WALL, ball.x, ball.y, (absSpeed / 780f).coerceIn(0.2f, 1f))
    }

    private fun score(slot: Int) {
        scores[slot]++
        lastScorer = slot
        ball = ball.copy(vx = 0f, vy = 0f)
        emit(Hit.GOAL, ball.x, ball.y, 1f, slot)
        if (scores[slot] == 3 || goldenGoal) {
            finish(slot)
        } else {
            phase = Phase.GOAL
            phaseTime = 1.2f
        }
    }

    private fun finish(slot: Int) {
        winner = slot
        phase = Phase.FINISHED
        phaseTime = 0f
        emit(Hit.WHISTLE, ball.x, ball.y, 0.7f, slot)
    }

    private fun resetPositions() {
        edgeStall.clear()
        players.forEachIndexed { slot, player ->
            player.body = spawn(slot)
            player.kickSeen = inputs[slot].kick
            player.kickCooldown = 0f
        }
        ball = centerBall()
        lastTouch = -1
    }

    private fun emit(type: Hit, x: Float, y: Float, intensity: Float, slot: Int = -1, kick: Int = 0) {
        if (events.size == 8) events.removeFirst()
        events.addLast(Impact(++eventId, type, x, y, intensity, slot, kick))
    }

    private fun spawn(slot: Int) =
        Body(Pitch.CENTER_X, Pitch.CENTER_Y + if (slot == 0) -113f else 113f,
            facingY = if (slot == 0) 1f else -1f)

    private fun centerBall() = Body(Pitch.CENTER_X, Pitch.CENTER_Y)
}


/** The same movement and shot math runs on the host and in guest prediction. */
object FootballMotion {
    const val KICK_REACH = 44f

    fun move(current: Body, input: Controls): Body {
        val magnitude = hypot(input.x, input.y)
        val speed = if (input.charge > 0f) 185f else 225f
        val factor = speed / max(magnitude, 1f)
        val acceleration = 1f - exp(-24f * Pitch.STEP)
        val vx = current.vx + (input.x * factor - current.vx) * acceleration
        val vy = current.vy + (input.y * factor - current.vy) * acceleration
        return bounded(Body(
            current.x + vx * Pitch.STEP, current.y + vy * Pitch.STEP, vx, vy,
            if (magnitude > 0.14f) input.x / magnitude else current.facingX,
            if (magnitude > 0.14f) input.y / magnitude else current.facingY,
        ))
    }

    fun kick(body: Body, ball: Body, power: Float): Body? {
        val dx = ball.x - body.x
        val dy = ball.y - body.y
        val distance = hypot(dx, dy)
        if (distance > KICK_REACH) return null

        val outwardX = if (distance > 0.01f) dx / distance else body.facingX
        val outwardY = if (distance > 0.01f) dy / distance else body.facingY
        // Blend the contact normal into the aim so a shot always leaves the player's feet.
        val dot = outwardX * body.facingX + outwardY * body.facingY
        val blend = if (dot > 0.1f) 0.70f else 0.20f
        val aimX = body.facingX * blend + outwardX * (1f - blend)
        val aimY = body.facingY * blend + outwardY * (1f - blend)
        val impulse = (460f + 425f * power) / max(0.01f, hypot(aimX, aimY))
        return ball.copy(vx = aimX * impulse, vy = aimY * impulse)
    }

    fun bounded(body: Body) = body.copy(
        x = body.x.coerceIn(Pitch.LEFT + Pitch.PLAYER_RADIUS, Pitch.RIGHT - Pitch.PLAYER_RADIUS),
        y = body.y.coerceIn(Pitch.BOTTOM + Pitch.PLAYER_RADIUS, Pitch.TOP - Pitch.PLAYER_RADIUS),
    )

}
