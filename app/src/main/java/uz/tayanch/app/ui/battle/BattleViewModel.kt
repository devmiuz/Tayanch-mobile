package uz.tayanch.app.ui.battle

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.arena.Arena
import uz.tayanch.app.data.arena.ArenaAnswer
import uz.tayanch.app.data.arena.ArenaEvent
import uz.tayanch.app.data.arena.ArenaEvent.Reason
import uz.tayanch.app.data.arena.ArenaEvent.Winner
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.ui.components.UiState

/**
 * 1v1 Arena. This class only mirrors what the [Arena] reports: the server opens the
 * rounds, grades and times both players and names the winner. All the app decides is
 * which option to send.
 */
class BattleViewModel(
    private val arena: Arena,
    private val res: ResourceProvider,
) : ViewModel() {

    var loadState by mutableStateOf<UiState<Unit>>(UiState.Loading); private set
    var opponent by mutableStateOf<OpponentDto?>(null); private set

    var current by mutableStateOf<QuizQuestionDto?>(null); private set
    var index by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(0); private set
    var selected by mutableStateOf<String?>(null); private set
    /** My answer is locked in; the opponent may still be thinking. */
    var answered by mutableStateOf(false); private set
    var inResult by mutableStateOf(false); private set

    var myScore by mutableIntStateOf(0); private set
    var oppScore by mutableIntStateOf(0); private set
    var lastMyCorrect by mutableStateOf<Boolean?>(null); private set
    var lastOppCorrect by mutableStateOf(false); private set

    var winner by mutableStateOf<Winner?>(null); private set
    var resultDetail by mutableStateOf(""); private set
    val isComplete: Boolean get() = winner != null

    private var answers = Channel<ArenaAnswer>(Channel.UNLIMITED)
    private var battle: Job? = null

    /** Starts looking for an opponent; a no-op while a battle is on or finished. */
    fun load() {
        if (battle?.isActive == true || isComplete) return
        loadState = UiState.Loading
        current = null
        myScore = 0
        oppScore = 0
        answers = Channel(Channel.UNLIMITED)
        battle = viewModelScope.launch {
            try {
                arena.play(answers).collect(::onEvent)
                // The connection closed without a verdict.
                if (!isComplete && loadState !is UiState.Error) fail(R.string.battle_connection_lost)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isComplete) return@launch
                if (current != null) fail(R.string.battle_connection_lost)
                else loadState = UiState.Error(res.error(e, R.string.error_matchmaking))
            }
        }
    }

    private fun onEvent(e: ArenaEvent) {
        when (e) {
            ArenaEvent.Waiting -> Unit
            ArenaEvent.NoOpponent -> fail(R.string.battle_no_opponent)
            is ArenaEvent.Matched -> { opponent = e.opponent; total = e.total }
            is ArenaEvent.Round -> {
                index = e.index
                selected = null
                answered = false
                inResult = false
                current = e.question
                loadState = UiState.Success(Unit)
            }
            is ArenaEvent.RoundResult -> {
                lastMyCorrect = e.myCorrect
                lastOppCorrect = e.opponentCorrect
                myScore = e.myScore
                oppScore = e.opponentScore
                inResult = true
            }
            is ArenaEvent.End -> {
                myScore = e.myScore
                oppScore = e.opponentScore
                resultDetail = when (e.reason) {
                    Reason.FORFEIT -> res.string(R.string.battle_forfeit_win)
                    Reason.SPEED -> res.string(R.string.battle_tie_speed, "%.1f".format(e.timeDiffSec))
                    Reason.SCORE -> res.string(R.string.battle_final_score, e.myScore, e.opponentScore)
                }
                winner = e.winner
                loadState = UiState.Success(Unit)
            }
        }
    }

    private fun fail(message: Int) { loadState = UiState.Error(res.string(message)) }

    fun choose(optionId: String) {
        if (!inResult && !answered) selected = optionId
    }

    fun submit(auto: Boolean = false) {
        if (!auto && selected == null) return
        send(selected)
    }

    private fun send(optionId: String?) {
        if (current == null || inResult || answered || isComplete) return
        answered = true
        answers.trySend(ArenaAnswer(index, optionId))
    }

    /**
     * Pillar 9 — lifecycle anti-cheat. Leaving the app mid-round (to look up the
     * answer) gives the round up; leaving while still searching stops the search, so
     * nobody is paired with a player who is not there.
     */
    fun onBackgrounded() {
        if (current != null) {
            selected = selected.takeIf { answered }
            send(null)
        } else if (battle?.isActive == true) {
            battle?.cancel()
            fail(R.string.battle_search_stopped)
        }
    }
}
