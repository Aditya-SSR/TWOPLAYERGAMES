package studio.touchline.core

import kotlin.math.abs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestPredictionTest {
    @Test
    fun movementStartsWhileHostSnapshotsAreDelayed() {
        val start = playing()
        val guest = GuestPrediction()
        guest.accept(start, play = true)
        val local = Controls(x = 1f)
        repeat(18) { guest.advance(local, start.players[0]) }
        val predicted = requireNotNull(guest.player)
        assertTrue(predicted.x - start.players[1].x > 20f)

        // The next host snapshot reflects only six ticks of this input.
        var host = start.players[1]
        repeat(6) { host = FootballMotion.move(host, local) }
        assertTrue(predicted.x - host.x > 15f)
        guest.accept(start.copy(guestTick = 6, players = listOf(start.players[0], host)), play = true)
        assertEquals(predicted.x, requireNotNull(guest.player).x, 0.001f)

        repeat(12) { guest.advance(Controls(x = -1f), start.players[0]) }
        assertTrue(requireNotNull(guest.player).x < predicted.x)
    }

    @Test
    fun shotAppearsBeforeHostConfirmationAndRejectionCorrectsIt() {
        val start = playing().let {
            it.copy(players = listOf(it.players[0], Body(180f, 393f, facingY = -1f)))
        }
        val guest = GuestPrediction()
        guest.accept(start, play = true)
        val preview = guest.advance(Controls(kick = 1, power = 1f), start.players[0])
        assertNotNull(preview)
        assertEquals(1, preview!!.kick)
        assertTrue(requireNotNull(guest.ball).vy < -700f)
        assertEquals(listOf(0, 0), start.scores)
        assertNull(guest.advance(Controls(kick = 1, power = 1f), start.players[0]))

        // The authority received the kick but rejected contact.
        guest.accept(start.copy(guestTick = 2, guestKick = 1), play = true)
        assertEquals(start.ball, guest.ball)
    }

    @Test
    fun predictionPausesAndRematchStartsWithIndependentInput() {
        val start = playing()
        val guest = GuestPrediction()
        guest.accept(start, play = true)
        repeat(10) { guest.advance(Controls(y = -1f), start.players[0]) }
        guest.stop(start)
        assertEquals(start.players[1], guest.player)
        assertNull(guest.advance(Controls(kick = 1), start.players[0]))
        val next = start.copy(matchId = "rematch")
        guest.accept(next, play = true)
        assertEquals(0, guest.tick)
        assertEquals(next.players[1], guest.player)
    }

    @Test
    fun customDurationSurvivesTheWireAndStartsGoldenGoalAtZero() {
        assertEquals(90, MatchLength.parse("90"))
        assertEquals(127, MatchLength.parse("127"))
        assertNull(MatchLength.parse("601"))
        assertNull(MatchLength.parse("00"))
        assertNull(MatchLength.parse(""))
        assertNull(MatchLength.parse("1.5"))

        val match = FootballMatch("custom", 127f)
        var frame = match.frame()
        assertEquals(127, frame.duration)
        assertEquals(127f, frame.seconds, 0.001f)
        while (frame.phase != Phase.PLAY) {
            match.advance()
            frame = match.frame()
        }
        repeat(120 * 127 - 1) { match.advance() }
        assertFalse(match.frame().goldenGoal)
        assertTrue(abs(match.frame().seconds - Pitch.STEP) < 0.001f)
        match.advance()
        assertTrue(match.frame().goldenGoal)
        assertEquals(0f, match.frame().seconds, 0f)
        val message = MatchMessage.Snapshot(match.frame())
        assertEquals(message, MatchProtocol.decode(MatchProtocol.encode(message)))
    }

    @Test
    fun gameplayPacketsAreCompactAndVersionOneHelloIsReadable() {
        val json = Json { classDiscriminator = "kind" }
        val input = MatchMessage.Input("85e5f1c8-6352-442e-a27c-1fa53242b84b",
            Controls(0.57f, -0.95f, 2, 0.62f, 0.94f), clientTick = 200)
        val frame = playing().copy(seconds = 20.343f, rematch = listOf(true, false))
        val snapshot = MatchMessage.Snapshot(frame)
        for (message in listOf(input, snapshot)) {
            val bytes = MatchProtocol.encode(message)
            val jsonBytes = json.encodeToString<MatchMessage>(message).encodeToByteArray()
            assertTrue("Binary ${bytes.size} vs JSON ${jsonBytes.size}", bytes.size * 2 < jsonBytes.size)
            assertEquals(message, MatchProtocol.decode(bytes))
        }

        val old = MatchMessage.Hello(1, "peer")
        assertEquals(old, MatchProtocol.decode(json.encodeToString<MatchMessage>(old).encodeToByteArray()))
        assertNull(MatchProtocol.decode(byteArrayOf(2, -1)))
    }

    private fun playing(): Frame {
        val match = FootballMatch("prediction")
        repeat(302) { match.advance() }
        return match.frame()
    }
}
