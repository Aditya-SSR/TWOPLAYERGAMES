package studio.touchline.core

/**
 * One phone's side of the conversation after a match ends: offer a rematch with a chosen length, accept or decline
 * the opponent's offer, or answer it with a different length. Only the host starts the new match, so the host is the
 * one place where two matching offers can turn into a start.
 *
 * It holds no clock and sends nothing itself. Each action returns a [Step] saying what to send and whether to start a
 * match, and [resend] gives the message to repeat until the opponent has answered.
 */
class RematchTalk(private val host: Boolean, private val matchId: String, current: Int) {
    enum class Stage {
        /** Nothing on the table. The stepper is live. */
        CHOOSING,
        /** I offered [offered] and am waiting for an answer. */
        OFFERED,
        /** The opponent offered [offered]. The stepper is live, and a different length makes my answer a counter. */
        INCOMING,
        /** The guest accepted and is waiting for the host to start. */
        ACCEPTED,
    }

    /** What the caller should do now. [start] is only ever set on the host. */
    class Step(val send: MatchMessage? = null, val start: Int? = null)

    var stage = Stage.CHOOSING
        private set

    /** The length shown on the stepper. */
    var seconds = current.coerceIn(MatchLength.MIN, MatchLength.MAX)
        private set

    /** The length on the table: mine while OFFERED or ACCEPTED, the opponent's while INCOMING. */
    var offered = seconds
        private set

    /** True after the opponent declined, until the next action. */
    var declined = false
        private set

    private var pending: MatchMessage? = null

    /** Moves the stepper one notch shorter ([direction] below zero) or longer. Only live while choosing or answering. */
    fun adjust(direction: Int) {
        if (stage != Stage.CHOOSING && stage != Stage.INCOMING) return
        seconds = LENGTHS.step(seconds, direction)
    }

    /** The big button: offer when choosing, accept when answering at the offered length, counter when it differs. */
    fun primary(): Step = when (stage) {
        Stage.CHOOSING -> offer(counter = false)
        Stage.INCOMING -> if (seconds == offered) accept() else offer(counter = true)
        Stage.OFFERED, Stage.ACCEPTED -> Step()
    }

    fun decline(): Step {
        if (stage != Stage.INCOMING) return Step()
        stage = Stage.CHOOSING
        pending = null
        return Step(send = MatchMessage.RematchReply(matchId, accept = false))
    }

    fun cancel(): Step {
        if (stage != Stage.OFFERED && stage != Stage.ACCEPTED) return Step()
        stage = Stage.CHOOSING
        pending = null
        return Step(send = MatchMessage.RematchCancel(matchId))
    }

    /** The message to send again while waiting, since a lost offer would otherwise leave both phones waiting. */
    fun resend(): MatchMessage? = pending

    fun receive(message: MatchMessage): Step = when (message) {
        is MatchMessage.RematchOffer -> if (message.matchId == matchId) onOffer(message) else Step()
        is MatchMessage.RematchReply -> if (message.matchId == matchId) onReply(message) else Step()
        is MatchMessage.RematchCancel -> {
            if (message.matchId == matchId && stage == Stage.INCOMING) stage = Stage.CHOOSING
            Step()
        }
        else -> Step()
    }

    private fun offer(counter: Boolean): Step {
        declined = false
        stage = Stage.OFFERED
        offered = seconds
        val message = MatchMessage.RematchOffer(matchId, seconds, counter)
        pending = message
        return Step(send = message)
    }

    private fun accept(): Step {
        declined = false
        if (host) {
            pending = null
            return Step(start = offered)
        }
        stage = Stage.ACCEPTED
        val message = MatchMessage.RematchReply(matchId, accept = true)
        pending = message
        return Step(send = message)
    }

    private fun onOffer(message: MatchMessage.RematchOffer): Step {
        when (stage) {
            Stage.CHOOSING -> incoming(message.seconds, follow = true)
            Stage.INCOMING -> incoming(message.seconds, follow = seconds == offered)
            Stage.ACCEPTED -> if (message.seconds != offered) incoming(message.seconds, follow = true)
            Stage.OFFERED -> when {
                // A counter answers my offer, so it replaces it on either side.
                message.counter -> incoming(message.seconds, follow = true)
                // Both offered the same length: the host starts, and the guest simply waits for it.
                message.seconds == offered -> if (host) return Step(start = offered)
                // Offers crossed with different lengths: the host's stands and the guest gives way.
                !host -> incoming(message.seconds, follow = true)
            }
        }
        return Step()
    }

    private fun onReply(message: MatchMessage.RematchReply): Step {
        if (stage != Stage.OFFERED && stage != Stage.ACCEPTED) return Step()
        if (message.accept) return if (host && stage == Stage.OFFERED) Step(start = offered) else Step()
        stage = Stage.CHOOSING
        declined = true
        pending = null
        return Step()
    }

    /** [follow] moves the stepper to the new length, unless the player was already choosing a different one. */
    private fun incoming(length: Int, follow: Boolean) {
        stage = Stage.INCOMING
        pending = null
        declined = false
        offered = length
        if (follow) seconds = length
    }

    companion object {
        /** The lengths the stepper moves between. */
        val LENGTHS = intArrayOf(15, 30, 45, 60, 75, 90, 105, 120, 150, 180, 240, 300, 420, 600)

        private fun IntArray.step(current: Int, direction: Int): Int = when {
            direction > 0 -> firstOrNull { it > current } ?: current
            direction < 0 -> lastOrNull { it < current } ?: current
            else -> current
        }
    }
}
