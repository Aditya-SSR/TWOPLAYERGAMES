package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballMatchTest {
    @Test
    fun countdownDoesNotSpendMatchTime() {
        val match = FootballMatch("countdown")
        steps(match, 280)
        assertEquals(Phase.READY, match.frame().phase)
        assertEquals(45f, match.frame().seconds, 0f)
        steps(match, 70)
        assertEquals(Phase.PLAY, match.frame().phase)
        assertTrue(match.frame().seconds < 45f)
    }

    @Test
    fun mirroredSimultaneousInputsMoveBothPlayers() {
        val match = FootballMatch("movement")
        steps(match, 310)
        val start = match.frame()
        match.input(0, Controls(x = 1f, y = 1f))
        match.input(1, Controls(x = -1f, y = -1f))
        steps(match, 40)
        val players = match.frame().players
        assertTrue(players[0].x > start.players[0].x)
        assertTrue(players[1].x < start.players[1].x)
        assertEquals(Pitch.WIDTH, players.sumOf { it.x.toDouble() }.toFloat(), 0.01f)
        assertEquals(Pitch.HEIGHT, players.sumOf { it.y.toDouble() }.toFloat(), 0.01f)
    }

    @Test
    fun chargedKickIsFasterAndReplayedInputDoesNotKickTwice() {
        fun hit(id: String, power: Float): Pair<FootballMatch, Frame> {
            val match = FootballMatch(id)
            approach(match)
            match.input(0, Controls(kick = 1, power = power))
            match.advance()
            return match to match.frame()
        }
        val (_, tap) = hit("tap", 0f)
        val (match, charged) = hit("charged", 1f)
        assertTrue(charged.ball.vy > tap.ball.vy + 350f)
        assertEquals(1f, charged.events.last { it.type == Hit.KICK }.intensity, 0f)
        repeat(60) {
            match.input(0, Controls(kick = 1, power = 1f))
            match.advance()
        }
        assertEquals(1, match.frame().events.count { it.type == Hit.KICK })
    }

    @Test
    fun straightShotScoresWhenOpponentMovesAwayAndResetsPositions() {
        val match = FootballMatch("goal")
        approach(match, clearGoal = true)
        match.input(0, Controls(kick = 1, power = 1f))
        steps(match, 110)
        assertEquals(Phase.GOAL, match.frame().phase)
        assertEquals(listOf(1, 0), match.frame().scores)
        assertEquals(0, match.frame().lastScorer)
        steps(match, 165)
        assertEquals(Phase.READY, match.frame().phase)
        assertEquals(Body(Pitch.CENTER_X, Pitch.CENTER_Y), match.frame().ball)
    }

    @Test
    fun tiedClockGoesToGoldenGoalAndFirstScoreFinishes() {
        val match = FootballMatch("golden", duration = 0.05f)
        steps(match, 600)
        assertTrue(match.frame().goldenGoal)
        assertEquals(0f, match.frame().seconds, 0f)
        approach(match, clearGoal = true, skipCountdown = true)
        match.input(0, Controls(kick = 1, power = 1f))
        steps(match, 160)
        val result = match.frame()
        assertEquals(Phase.FINISHED, result.phase)
        assertEquals(0, result.winner)
        assertEquals(listOf(1, 0), result.scores)
        steps(match, 300)
        assertEquals(result, match.frame())
        val rematch = FootballMatch("golden-rematch").frame()
        assertNotEquals(result.matchId, rematch.matchId)
        assertEquals(listOf(0, 0), rematch.scores)
        assertFalse(rematch.goldenGoal)
    }

    @Test
    fun playerCannotPushOutsideTheArena() {
        val match = FootballMatch("boundary")
        steps(match, 310)
        match.input(0, Controls(x = -1f, y = -1f))
        steps(match, 900)
        val position = match.frame().players[0]
        assertEquals(Pitch.LEFT + Pitch.PLAYER_RADIUS, position.x)
        assertEquals(Pitch.BOTTOM + Pitch.PLAYER_RADIUS, position.y)
    }

    @Test
    fun bankShotReversesBallDirectionAndEmitsImpact() {
        val match = FootballMatch("bank")
        approach(match)
        match.input(0, Controls(x = 1f, y = 0.55f, kick = 1, power = 1f))
        match.advance()
        assertTrue(match.frame().ball.vx > 400f)
        steps(match, 34)
        assertTrue(match.frame().ball.vx < -100f)
        assertTrue(match.frame().events.any { it.type == Hit.WALL })
        assertEquals(listOf(0, 0), match.frame().scores)
    }

    @Test
    fun wireFormatRejectsInvalidInputsAndSnapshots() {
        val move = MatchMessage.Input("test-match", Controls(0.25f, -0.7f, 9, 0.4f))
        assertEquals(move, MatchProtocol.decode(MatchProtocol.encode(move)))
        val invalid = move.copy(value = Controls(x = 2f))
        assertNull(MatchProtocol.decode(MatchProtocol.encode(invalid)))
        assertNull(MatchProtocol.decode(byteArrayOf(-1)))
        assertNull(MatchProtocol.decode(ByteArray(8193)))
        val snapshot = MatchMessage.Snapshot(FootballMatch("snapshot").frame())
        assertEquals(snapshot, MatchProtocol.decode(MatchProtocol.encode(snapshot)))
        val badSnapshot = snapshot.copy(frame = snapshot.frame.copy(players = emptyList()))
        assertNull(MatchProtocol.decode(MatchProtocol.encode(badSnapshot)))
    }

    private fun approach(match: FootballMatch, clearGoal: Boolean = false, skipCountdown: Boolean = false) {
        if (!skipCountdown) steps(match, 310)
        if (clearGoal) match.input(1, Controls(1f, 0f))
        steps(match, 52)
        match.input(0, Controls(0f, 1f))
        steps(match, 45)
    }

    private fun steps(match: FootballMatch, count: Int) = repeat(count) { match.advance() }
}
