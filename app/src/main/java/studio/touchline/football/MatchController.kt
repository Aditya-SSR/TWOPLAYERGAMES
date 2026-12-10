package studio.touchline.football

import android.os.SystemClock
import java.util.UUID
import studio.touchline.core.Controls
import studio.touchline.core.FootballMatch
import studio.touchline.core.Frame
import studio.touchline.core.GuestPrediction
import studio.touchline.core.Impact
import studio.touchline.core.MatchMessage
import studio.touchline.core.Phase
import studio.touchline.core.Pitch
import studio.touchline.core.SendCadence

/** Owns one scene's match state. Only the render thread calls this class. */
class MatchController(private val mode: Mode, private val app: FootballApp, private val duration: Int) {
    private val link = if (mode == Mode.LOCAL) null else app.nearby
    private var match = if (mode == Mode.GUEST) null else newMatch()
    private val trace = app.latencyTrace
    private val prediction = if (mode == Mode.GUEST) GuestPrediction() else null
    private var guestFrame: Frame? = null
    private var reconciledFrame: Frame? = null
    private var preview: Impact? = null
    private val inputs = Array(2) { Controls() }
    private val rematch = BooleanArray(2)
    private var guestReady = false
    private var accumulator = 0f
    private val sendCadence = SendCadence(if (mode == Mode.HOST) 36_000_000L else 32_000_000L)
    private var lastSentMoving = false
    private var readyIn = 0f
    private var silence = Float.POSITIVE_INFINITY
    private var remoteAway = false
    private var previousLink = LinkStatus.IDLE
    private var savedId: String? = null
    private var receivedGuestTick = 0
    private var appliedGuestTick = 0
    private var lastSentKick = 0
    private var lastSentEvent = 0
    private var nextPingAt = 0L
    private var pendingPing = 0L

    var pingMs: Int? = null
        private set
    var paused = false
        private set
    var frame: Frame? = match?.frame()
        private set
    val linkState get() = link?.state?.value
    val ready get() = if (mode == Mode.GUEST) guestReady else rematch[0]
    val predictedPlayer get() = prediction?.player
    val predictedBall get() = prediction?.ball
    val waiting get() = mode != Mode.LOCAL &&
        (linkState?.status != LinkStatus.CONNECTED || remoteAway || silence > 1.25f || guestFrame?.away == true)

    fun update(delta: Float, localInputs: Array<Controls>) {
        val status = linkState?.status ?: LinkStatus.IDLE
        if (status != previousLink) {
            silence = Float.POSITIVE_INFINITY
            remoteAway = false
            sendCadence.reset()
            pendingPing = 0
            nextPingAt = 0
            pingMs = null
            previousLink = status
        }
        silence += delta
        while (true) consume(link?.receive() ?: break)
        val simulator = match
        if (simulator != null) {
            inputs[0] = localInputs[0]
            if (mode == Mode.LOCAL) inputs[1] = localInputs[1]
            if (!paused && !waiting) {
                simulator.input(0, inputs[0])
                simulator.input(1, inputs[1])
                advance(delta) {
                    if (mode == Mode.HOST && frame?.phase == Phase.PLAY) {
                        appliedGuestTick = maxOf(appliedGuestTick + 1, receivedGuestTick)
                            .coerceAtMost(receivedGuestTick + 10)
                    }
                    simulator.advance()
                }
            } else {
                accumulator = 0f
            }
            frame = simulator.frame(rematch.toList(), away = paused || waiting, guestTick = appliedGuestTick)
        } else {
            frame = guestFrame
            val remote = guestFrame
            if (remote != null && prediction != null) {
                val play = !paused && !waiting && remote.phase == Phase.PLAY
                if (remote !== reconciledFrame) {
                    val isNew = reconciledFrame?.matchId != remote.matchId
                    val priorPlayer = if (trace != null && play && !isNew) prediction.player else null
                    val priorBall = if (trace != null && play && !isNew) prediction.ball else null
                    prediction.accept(remote, play)
                    if (priorPlayer != null) prediction.player?.let {
                        trace?.record("player_correction_milliunits",
                            (kotlin.math.hypot(it.x - priorPlayer.x, it.y - priorPlayer.y) * 1000).toLong(), remote.tick)
                    }
                    if (priorBall != null) prediction.ball?.let {
                        trace?.record("ball_correction_milliunits",
                            (kotlin.math.hypot(it.x - priorBall.x, it.y - priorBall.y) * 1000).toLong(), remote.tick)
                    }
                    reconciledFrame = remote
                    if (isNew) {
                        lastSentKick = 0
                        sendCadence.reset()
                        lastSentMoving = false
                    }
                }
                if (play) {
                    advance(delta) {
                        prediction.advance(localInputs[1], remote.players[0])?.let { preview = it }
                    }
                } else {
                    accumulator = 0f
                    prediction.stop(remote)
                    preview = null
                }
            }
        }

        readyIn -= delta
        val current = frame
        if (status == LinkStatus.CONNECTED && current != null) sendUpdate(current, localInputs[1])
        if (current?.phase == Phase.FINISHED && savedId != current.matchId) {
            savedId = current.matchId
            app.save(current, mode)
        }
    }

    fun takePreview(): Impact? = preview.also { preview = null }

    fun setPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        if (mode != Mode.LOCAL) link?.send(MatchMessage.Presence(value))
    }

    fun requestRematch() {
        val current = frame ?: return
        if (current.phase != Phase.FINISHED || waiting) return
        when (mode) {
            Mode.LOCAL -> resetMatch()
            Mode.HOST -> {
                rematch[0] = true
                if (rematch[1]) resetMatch()
            }
            Mode.GUEST -> {
                guestReady = true
                link?.send(MatchMessage.Ready(current.matchId))
            }
        }
    }

    private inline fun advance(delta: Float, step: () -> Unit) {
        accumulator += delta
        while (accumulator >= Pitch.STEP) {
            step()
            accumulator -= Pitch.STEP
        }
    }

    private fun sendUpdate(current: Frame, controls: Controls) {
        val now = System.nanoTime()
        val clock = SystemClock.elapsedRealtime()
        if (clock >= nextPingAt) {
            pendingPing = clock
            nextPingAt = clock + 1_750L
            link?.send(MatchMessage.Ping(clock))
        }
        if (mode == Mode.HOST) {
            val event = current.events.lastOrNull()?.id ?: 0
            if (sendCadence.due(now, urgent = event != lastSentEvent)) {
                lastSentEvent = event
                link?.sendRealtime(MatchMessage.Snapshot(current))
            }
            return
        }
        val active = !paused && !waiting && current.phase == Phase.PLAY
        val moving = active && (kotlin.math.abs(controls.x) > 0.08f || kotlin.math.abs(controls.y) > 0.08f)
        val urgentKick = controls.kick > lastSentKick && active
        if (sendCadence.due(now, urgent = urgentKick || lastSentMoving != moving)) {
            lastSentMoving = moving
            lastSentKick = controls.kick
            val input = MatchMessage.Input(current.matchId,
                if (paused || waiting) controls.neutral() else controls, paused, prediction?.tick ?: 0)
            if (urgentKick) link?.send(input) else link?.sendRealtime(input)
        }
        if (guestReady && current.phase == Phase.FINISHED && !current.rematch[1] && readyIn <= 0f) {
            readyIn = 0.35f
            link?.send(MatchMessage.Ready(current.matchId))
        }
    }

    private fun consume(message: MatchMessage) {
        when (message) {
            is MatchMessage.Input -> if (mode == Mode.HOST && message.matchId == match?.id &&
                message.clientTick >= receivedGuestTick && message.value.kick >= inputs[1].kick) {
                inputs[1] = message.value
                receivedGuestTick = message.clientTick
                remoteAway = message.away
                silence = 0f
            }
            is MatchMessage.Snapshot -> if (mode == Mode.GUEST) {
                val old = guestFrame
                if (old == null || old.matchId != message.frame.matchId) guestReady = false
                if (old == null || old.matchId != message.frame.matchId || message.frame.tick >= old.tick) {
                    guestFrame = message.frame
                    silence = 0f
                }
            }
            is MatchMessage.Ready -> if (mode == Mode.HOST && message.matchId == match?.id &&
                frame?.phase == Phase.FINISHED) {
                rematch[1] = true
                if (rematch[0]) resetMatch()
            }
            is MatchMessage.Presence -> {
                remoteAway = message.away
                inputs[1] = inputs[1].neutral()
            }
            is MatchMessage.Ping -> link?.send(MatchMessage.Pong(message.nonce))
            is MatchMessage.Pong -> if (message.nonce == pendingPing) {
                val raw = SystemClock.elapsedRealtime() - pendingPing
                trace?.record("application_rtt_ns", raw * 1_000_000)
                val measured = raw.coerceIn(1, 2000).toInt()
                pingMs = pingMs?.let { (it * 2 + measured) / 3 } ?: measured
            }
            is MatchMessage.Hello, MatchMessage.Leave -> Unit
        }
    }

    private fun resetMatch() {
        rematch.fill(false)
        accumulator = 0f
        receivedGuestTick = 0
        appliedGuestTick = 0
        lastSentEvent = 0
        sendCadence.reset()
        inputs.fill(Controls())
        match = newMatch()
        frame = match?.frame()
    }

    private fun newMatch() = FootballMatch(UUID.randomUUID().toString(), duration.toFloat())
}
