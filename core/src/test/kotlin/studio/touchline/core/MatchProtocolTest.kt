package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchProtocolTest {
    private fun roundTrip(message: MatchMessage) = MatchProtocol.decode(MatchProtocol.encode(message))

    @Test
    fun rematchMessagesSurviveEncoding() {
        listOf(
            MatchMessage.RematchOffer("abc-1", 90),
            MatchMessage.RematchOffer("abc-1", 120, counter = true),
            MatchMessage.RematchReply("abc-1", accept = true),
            MatchMessage.RematchReply("abc-1", accept = false),
            MatchMessage.RematchCancel("abc-1"),
        ).forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test
    fun offerOutsideTheValidLengthsIsRejected() {
        assertNull(roundTrip(MatchMessage.RematchOffer("abc-1", 5)))
        assertNull(roundTrip(MatchMessage.RematchOffer("abc-1", 100_000)))
    }

    @Test
    fun rematchMessagesNeedAValidMatchId() {
        assertNull(roundTrip(MatchMessage.RematchOffer("bad id!", 60)))
        assertNull(roundTrip(MatchMessage.RematchCancel("")))
    }

    @Test
    fun oldRematchTagIsNoLongerUnderstood() {
        assertNull(MatchProtocol.decode(byteArrayOf(3, 10, 5, 97, 98, 99, 45, 49)))
    }
}
