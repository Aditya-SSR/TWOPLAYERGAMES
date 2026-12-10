package studio.touchline.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class FourPositionTest {
    @Test
    fun winsInEveryDirection() {
        val diagonal = listOf(0, 1, 1, 2, 6, 2, 2, 3, 6, 3, 5, 3, 3)
        val rounds = listOf(
            listOf(0, 0, 1, 1, 2, 2, 3) to listOf(35, 36, 37, 38),
            listOf(0, 1, 0, 1, 0, 1, 0) to listOf(14, 21, 28, 35),
            diagonal to listOf(35, 29, 23, 17),
            diagonal.map { FourPosition.COLUMNS - 1 - it } to listOf(17, 25, 33, 41),
        )
        for ((moves, line) in rounds) {
            val position = checkNotNull(FourPosition.replay(0, moves))
            assertEquals(0, position.winner)
            assertEquals(line, position.winningCells)
            assertTrue(position.finished)
            assertNull(position.drop(4))
            assertNull(FourPosition.replay(0, moves + 4))
        }
    }

    @Test
    fun aFiveDiscRunShowsFourIncludingTheLastDrop() {
        val moves = listOf(0, 0, 1, 1, 3, 3, 4, 4, 2)
        val position = checkNotNull(FourPosition.replay(0, moves))
        assertEquals(0, position.winner)
        assertEquals(listOf(35, 36, 37, 38), position.winningCells)
    }

    @Test
    fun fullBoardWithoutWinnerIsDraw() {
        val moves = listOf(
            5, 5, 1, 3, 4, 4, 1, 1, 0, 2, 4, 0, 2, 5, 5, 1, 6, 4, 3, 5, 5,
            1, 4, 4, 3, 6, 0, 3, 3, 2, 2, 3, 2, 6, 6, 6, 1, 0, 2, 6, 0, 0,
        )
        val position = checkNotNull(FourPosition.replay(0, moves))
        assertTrue(position.finished)
        assertNull(position.winner)
    }

    @Test
    fun staleMovesWrongTurnsAndFullColumnsCannotChangeBoard() {
        val start = FourPosition.start(first = 1)
        assertEquals(1, start.turn)
        assertNull(start.drop(3, player = 0))
        val first = checkNotNull(start.drop(3, player = 1, ply = 0))
        assertEquals(1, first.cell(3, 5))
        assertEquals(FourPosition.EMPTY, start.cell(3, 5))
        assertNull(first.drop(4, player = 0, ply = 0))
        assertNull(first.drop(7))
        val fullColumn = checkNotNull(FourPosition.replay(0, List(6) { 3 }))
        assertFalse(fullColumn.canDrop(3))
        assertTrue(fullColumn.canDrop(4))
    }

    @Test
    fun packetsValidateRangeAndReplayBoard() {
        val packets = listOf(
            MatchMessage.FourMove("round-a", 4, 6),
            MatchMessage.FourState("round-a", 1, listOf(0, 1, 3), replyTo = 2),
            MatchMessage.FourSync,
        )
        for (packet in packets) assertEquals(packet, MatchProtocol.decode(MatchProtocol.encode(packet)))

        val invalid = listOf(
            MatchMessage.FourMove("round-a", 42, 6),
            MatchMessage.FourMove("round-a", 1, 7),
            MatchMessage.FourState("round-a", 1, List(7) { 3 }),
            MatchMessage.FourState("round-a", -1, emptyList()),
            MatchMessage.FourState("round-a", 1, emptyList(), replyTo = 42),
        )
        for (packet in invalid) assertNull(MatchProtocol.decode(MatchProtocol.encode(packet)))
    }
}
