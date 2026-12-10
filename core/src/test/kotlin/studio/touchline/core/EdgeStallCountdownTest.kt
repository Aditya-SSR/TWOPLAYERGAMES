package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeStallCountdownTest {
    private val wallBall = Body(Pitch.RIGHT - Pitch.BALL_RADIUS, Pitch.CENTER_Y)

    @Test
    fun jitteringBallCountsDownAndResetsOnceAtFiveSeconds() {
        val stall = EdgeStallCountdown()
        repeat(599) { tick ->
            val ball = wallBall.copy(y = wallBall.y + tick % 4 - 2f, vy = if (tick % 2 == 0) 9f else -9f)
            assertFalse(stall.advance(ball))
            if (tick == 30) assertEquals(5, stall.secondsLeft)
            if (tick == 239) assertEquals(3, stall.secondsLeft)
            if (tick == 598) assertEquals(1, stall.secondsLeft)
        }

        assertTrue(stall.advance(wallBall))
        assertEquals(0, stall.secondsLeft)
        assertFalse(stall.advance(centerBall()))
    }

    @Test
    fun escapingTheEdgeCancelsAndRequiresAWholeNewCountdown() {
        val stall = EdgeStallCountdown()
        repeat(400) { assertFalse(stall.advance(wallBall)) }
        assertEquals(2, stall.secondsLeft)
        assertFalse(stall.advance(centerBall()))
        assertEquals(0, stall.secondsLeft)
        repeat(599) { assertFalse(stall.advance(wallBall)) }
        assertTrue(stall.advance(wallBall))
    }

    @Test
    fun rollingAlongTheWallAndWaitingAtMidfieldDoNotReset() {
        val stall = EdgeStallCountdown()
        for (i in 0 until 1000) {
            val alongBoards = wallBall.copy(y = Pitch.BOTTOM + 20 + i % 360)
            assertFalse(stall.advance(alongBoards))
            assertEquals(0, stall.secondsLeft)
        }
        repeat(700) { assertFalse(stall.advance(centerBall())) }
        assertEquals(0, stall.secondsLeft)
    }

    @Test
    fun matchReturnsThePinnedBallToMidfieldWithoutRestartingPlay() {
        val match = FootballMatch("pinned")
        repeat(310) { match.advance() }
        move(match, -1f, 0f, 35)
        move(match, 0f, 1f, 49)
        move(match, 1f, 0.2f, 330)
        val startingClock = match.frame().seconds
        var sawCountdown = false
        repeat(1000) {
            val previous = match.frame()
            match.advance()
            val frame = match.frame()
            sawCountdown = sawCountdown || frame.ballResetIn > 0
            if (frame.ballResetCount > 0) {
                assertTrue(sawCountdown)
                assertEquals(centerBall(), frame.ball)
                assertEquals(previous.players, frame.players)
                assertEquals(listOf(0, 0), frame.scores)
                assertEquals(Phase.PLAY, frame.phase)
                assertEquals(0, frame.ballResetIn)
                assertTrue(frame.seconds < startingClock)
                assertEquals(MatchMessage.Snapshot(frame),
                    MatchProtocol.decode(MatchProtocol.encode(MatchMessage.Snapshot(frame))))
                return
            }
        }
        error("The pinned ball was never reset: ${match.frame()}")
    }

    @Test
    fun guestDiscardsAProjectedShotWhenTheHostCentersTheBall() {
        val host = FootballMatch("restart")
        repeat(310) { host.advance() }
        val frame = host.frame()
        val guest = GuestPrediction()
        val edge = frame.copy(
            ball = wallBall,
            players = listOf(frame.players[0], Body(303f, Pitch.CENTER_Y, facingX = 1f)),
            ballResetIn = 1,
        )
        val countdown = MatchMessage.Snapshot(edge)
        assertEquals(countdown, MatchProtocol.decode(MatchProtocol.encode(countdown)))
        guest.accept(edge, play = true)
        assertTrue(guest.advance(Controls(kick = 1, power = 1f), frame.players[0]) != null)
        guest.accept(edge.copy(ball = centerBall(), ballResetIn = 0, ballResetCount = 1), play = true)
        assertEquals(centerBall(), guest.ball)
    }

    private fun move(match: FootballMatch, x: Float, y: Float, steps: Int) {
        match.input(0, Controls(x = x, y = y))
        repeat(steps) { match.advance() }
    }

    private fun centerBall() = Body(Pitch.CENTER_X, Pitch.CENTER_Y)
}
