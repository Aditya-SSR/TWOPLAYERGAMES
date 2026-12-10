package studio.touchline.football

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import studio.touchline.core.FourPosition
import studio.touchline.core.MatchLength
import studio.touchline.core.MatchMessage
import studio.touchline.core.RematchTalk

/** Main-thread session. The guest shows one predicted drop while waiting for a host reply. */
internal class FourSession(application: Application) : AndroidViewModel(application) {
    private val app = application as FootballApp
    private lateinit var mode: Mode
    private var link: NearbyLink? = null
    private var generation = 0
    private var roundId = ""
    private var board: FourPosition? = null
    private var pending: MatchMessage.FourMove? = null
    private var talk: RematchTalk? = null
    var boardSynced by mutableStateOf(false)
        private set
    var tally by mutableStateOf(listOf(0, 0))
        private set
    private var connected = false

    var position by mutableStateOf<FourPosition?>(null)
        private set
    var canPlay by mutableStateOf(false)
        private set
    var awaitingMove by mutableStateOf(false)
        private set
    var offer by mutableStateOf<RematchTalk.Stage?>(null)
        private set
    var declined by mutableStateOf(false)
        private set

    fun start(mode: Mode) {
        if (this::mode.isInitialized) return
        this.mode = mode
        if (mode != Mode.GUEST) newRound(0)
        if (mode == Mode.LOCAL) return
        val nearby = app.nearby
        link = nearby
        viewModelScope.launch {
            nearby.state.collect { state ->
                val now = state.status == LinkStatus.CONNECTED
                if (connected == now) return@collect
                connected = now
                boardSynced = now && mode == Mode.HOST
                // Restart an offer after a disconnect so either player can act even if a reply was lost.
                if (!now) {
                    pending = null
                    talk = if (board?.finished == true) rematchTalk() else null
                } else {
                    if (mode == Mode.HOST) publish() else nearby.send(MatchMessage.FourSync)
                }
                showBoard()
            }
        }
        viewModelScope.launch {
            nearby.boardMessages.collect {
                while (true) receive(nearby.receive() ?: break)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(650)
                if (!connected) continue
                val waitingForHostMove = board?.let { !it.finished && it.turn == 0 } == true
                val waitForBoard = mode == Mode.GUEST && (!boardSynced || waitingForHostMove ||
                    offer == RematchTalk.Stage.OFFERED || offer == RematchTalk.Stage.ACCEPTED)
                val message = pending ?: if (waitForBoard) MatchMessage.FourSync else null
                message?.let(nearby::send)
            }
        }
    }

    fun drop(column: Int) {
        val current = board ?: return
        if (!canPlay || !current.canDrop(column)) return
        if (mode == Mode.GUEST) {
            pending = MatchMessage.FourMove(roundId, current.moves.size, column).also { link?.send(it) }
            showBoard()
        } else {
            current.drop(column)?.let(::commit)
            publish()
        }
    }

    fun rematch() {
        if (mode == Mode.LOCAL && board?.finished == true) newRound(generation + 1)
        else if (connected && boardSynced) talk?.primary()?.let(::perform)
    }

    fun declineOrCancel() {
        if (!connected || !boardSynced) return
        val negotiation = talk ?: return
        perform(if (negotiation.stage == RematchTalk.Stage.INCOMING) negotiation.decline() else negotiation.cancel())
    }

    fun leave() {
        link?.leave()
        link = null
    }

    override fun onCleared() {
        leave()
        super.onCleared()
    }

    private fun newRound(number: Int) {
        generation = number
        roundId = UUID.randomUUID().toString()
        talk = null
        pending = null
        commit(FourPosition.start(number % 2))
    }

    private fun commit(next: FourPosition) {
        val finishedNow = next.finished && board?.finished != true
        board = next
        if (finishedNow) {
            next.winner?.let { winner ->
                tally = tally.mapIndexed { player, score -> if (player == winner) score + 1 else score }
            }
            app.saveFour(roundId, mode, next.winner)
            if (mode != Mode.LOCAL) talk = rematchTalk()
        }
        showBoard()
    }

    private fun rematchTalk() = RematchTalk(mode == Mode.HOST, roundId, MatchLength.DEFAULT)

    private fun showBoard() {
        position = pending?.let { board?.drop(it.column, player = 1, ply = it.ply) } ?: board
        awaitingMove = pending != null
        val current = board
        canPlay = current != null && !current.finished && when (mode) {
            Mode.LOCAL -> true
            Mode.HOST -> connected && current.turn == 0
            Mode.GUEST -> connected && boardSynced && !awaitingMove && current.turn == 1
        }
        offer = talk?.stage
        declined = talk?.declined == true
    }

    private fun publish(replyTo: Int = -1) {
        val current = board ?: return
        link?.send(MatchMessage.FourState(roundId, generation, current.moves, replyTo))
    }

    private fun receive(message: MatchMessage) {
        when (message) {
            MatchMessage.FourSync -> if (mode == Mode.HOST) publish()
            is MatchMessage.FourMove -> if (mode == Mode.HOST && message.matchId == roundId) {
                board?.drop(message.column, player = 1, ply = message.ply)?.let(::commit)
                publish(message.ply)
            }
            is MatchMessage.FourState -> if (mode == Mode.GUEST) accept(message)
            is MatchMessage.RematchOffer, is MatchMessage.RematchReply, is MatchMessage.RematchCancel ->
                talk?.receive(message)?.let(::perform)
            else -> Unit
        }
    }

    private fun accept(message: MatchMessage.FourState) {
        val current = board
        if (current != null) {
            if (message.round < generation || (message.round == generation) != (message.matchId == roundId)) return
            if (message.round == generation && message.moves.take(current.moves.size) != current.moves) return
            if (message.round == generation && message.moves == current.moves && boardSynced &&
                (pending == null || message.replyTo != pending?.ply)) return
        }
        val next = FourPosition.replay(message.round % 2, message.moves) ?: return
        if (message.matchId != roundId) {
            generation = message.round
            roundId = message.matchId
            board = null
            talk = null
            pending = null
        }
        pending?.let {
            if (message.moves.size > it.ply || message.replyTo == it.ply) pending = null
        }
        boardSynced = true
        commit(next)
    }

    private fun perform(step: RematchTalk.Step) {
        step.send?.let { link?.send(it) }
        if (step.start != null) {
            newRound(generation + 1)
            publish()
        } else {
            showBoard()
        }
    }
}
