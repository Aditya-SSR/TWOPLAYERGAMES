package studio.touchline.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import studio.touchline.core.RematchTalk.Stage

class RematchTalkTest {
    private val id = "match-1"
    private fun host(seconds: Int = 45) = RematchTalk(true, id, seconds)
    private fun guest(seconds: Int = 45) = RematchTalk(false, id, seconds)

    /** Delivers whatever [from] decided to send to [to], returning what [to] decides to do about it. */
    private fun deliver(step: RematchTalk.Step, to: RematchTalk) = step.send?.let(to::receive) ?: RematchTalk.Step()

    @Test
    fun hostOfferAcceptedByGuestStartsAtTheOfferedLength() {
        val h = host()
        val g = guest()
        h.adjust(1)
        val offer = h.primary()
        assertEquals(60, (offer.send as MatchMessage.RematchOffer).seconds)
        assertEquals(Stage.OFFERED, h.stage)
        deliver(offer, g)
        assertEquals(Stage.INCOMING, g.stage)
        assertEquals(60, g.seconds)
        val reply = g.primary()
        assertEquals(Stage.ACCEPTED, g.stage)
        assertEquals(60, deliver(reply, h).start)
    }

    @Test
    fun guestOfferAcceptedByHostStartsOnTheHost() {
        val h = host()
        val g = guest()
        g.adjust(1)
        g.adjust(1)
        deliver(g.primary(), h)
        assertEquals(Stage.INCOMING, h.stage)
        assertEquals(75, h.primary().start)
    }

    @Test
    fun changingTheLengthMakesTheAnswerACounterOffer() {
        val h = host()
        val g = guest()
        deliver(h.primary(), g)
        g.adjust(1)
        val counter = g.primary()
        assertTrue((counter.send as MatchMessage.RematchOffer).counter)
        assertNull(counter.start)
        deliver(counter, h)
        assertEquals(Stage.INCOMING, h.stage)
        assertEquals(60, h.offered)
        assertEquals(60, h.primary().start)
    }

    @Test
    fun counterReplacesAnOfferOnTheHostEvenThoughTheHostOfferedFirst() {
        val h = host()
        val g = guest()
        deliver(h.primary(), g)
        g.adjust(-1)
        deliver(g.primary(), h)
        assertEquals(Stage.INCOMING, h.stage)
        assertEquals(30, h.offered)
    }

    @Test
    fun matchingOffersFromBothStartWithoutAnotherTap() {
        val h = host()
        val g = guest()
        val fromHost = h.primary()
        val fromGuest = g.primary()
        assertEquals(45, deliver(fromGuest, h).start)
        deliver(fromHost, g)
        assertEquals("the guest keeps waiting for the host", Stage.OFFERED, g.stage)
    }

    @Test
    fun crossedOffersWithDifferentLengthsLetTheHostWin() {
        val h = host()
        val g = guest()
        g.adjust(1)
        val fromHost = h.primary()
        val fromGuest = g.primary()
        assertNull(deliver(fromGuest, h).start)
        assertEquals("the host's offer stands", Stage.OFFERED, h.stage)
        assertEquals(45, h.offered)
        deliver(fromHost, g)
        assertEquals(Stage.INCOMING, g.stage)
        assertEquals(45, g.seconds)
    }

    @Test
    fun declineTellsTheOffererAndShowsTheNotice() {
        val h = host()
        val g = guest()
        deliver(h.primary(), g)
        val decline = g.decline()
        assertFalse((decline.send as MatchMessage.RematchReply).accept)
        assertEquals(Stage.CHOOSING, g.stage)
        deliver(decline, h)
        assertEquals(Stage.CHOOSING, h.stage)
        assertTrue(h.declined)
        h.primary()
        assertFalse("a new offer clears the notice", h.declined)
    }

    @Test
    fun cancelWithdrawsAnOfferFromTheOtherPhone() {
        val h = host()
        val g = guest()
        deliver(h.primary(), g)
        deliver(h.cancel(), g)
        assertEquals(Stage.CHOOSING, g.stage)
        assertNull(h.resend())
    }

    @Test
    fun pendingMessageIsResentUntilAnswered() {
        val g = guest()
        assertNull(g.resend())
        val offer = g.primary()
        assertEquals(offer.send, g.resend())
        g.cancel()
        assertNull(g.resend())
    }

    @Test
    fun duplicateOffersDoNotDisturbAnAnswerInProgress() {
        val h = host()
        val g = guest()
        val offer = h.primary()
        deliver(offer, g)
        g.adjust(1)
        deliver(offer, g)
        assertEquals("the guest's own choice is kept", 60, g.seconds)
        assertEquals(45, g.offered)
    }

    @Test
    fun messagesForAnotherMatchAreIgnored() {
        val g = guest()
        g.receive(MatchMessage.RematchOffer("other", 90))
        assertEquals(Stage.CHOOSING, g.stage)
    }

    @Test
    fun stepperStaysInsideTheValidLengths() {
        val g = guest(600)
        g.adjust(1)
        assertEquals(600, g.seconds)
        val short = guest(15)
        short.adjust(-1)
        assertEquals(15, short.seconds)
        assertTrue(RematchTalk.LENGTHS.all(MatchLength::valid))
        val custom = guest(37)
        custom.adjust(1)
        assertEquals(45, custom.seconds)
        custom.adjust(-1)
        assertEquals(30, custom.seconds)
    }

    @Test
    fun stepperIsLockedWhileWaiting() {
        val g = guest()
        g.primary()
        g.adjust(1)
        assertEquals(45, g.seconds)
    }
}
