package uz.tayanch.app.ui.battle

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
import uz.tayanch.app.ui.exam.Breach
import uz.tayanch.app.ui.exam.ExamPlace
import uz.tayanch.app.ui.exam.ExamReporter
import uz.tayanch.app.ui.mvi.MviViewModel
import uz.tayanch.app.ui.mvi.countdown

data class BattleState(
    val load: UiState<Unit> = UiState.Loading,
    val opponent: OpponentDto? = null,
    val question: QuizQuestionDto? = null,
    val index: Int = 0,
    val total: Int = 0,
    val remaining: Int = 0,
    val selected: String? = null,
    /** My answer is locked in; the opponent may still be thinking. */
    val answered: Boolean = false,
    val inResult: Boolean = false,
    val myScore: Int = 0,
    val oppScore: Int = 0,
    val lastMyCorrect: Boolean? = null,
    val lastOppCorrect: Boolean = false,
    val winner: Winner? = null,
    val resultDetail: String = "",
    val ended: Breach? = null,
) {
    val isComplete: Boolean get() = winner != null
}

sealed interface BattleIntent {
    /** Starts looking for an opponent; a no-op while a battle is on or finished. */
    data object Search : BattleIntent
    data class Choose(val optionId: String) : BattleIntent
    data object Submit : BattleIntent
    data class Broken(val breach: Breach) : BattleIntent
}

/**
 * 1v1 Arena. This class only mirrors what the [Arena] reports: the server opens the
 * rounds, grades and times both players and names the winner. All the app decides is
 * which option to send.
 */
class BattleViewModel(
    private val arena: Arena,
    private val res: ResourceProvider,
    private val exam: ExamReporter,
) : MviViewModel<BattleState, BattleIntent, Nothing>(BattleState()) {

    private var answers = Channel<ArenaAnswer>(Channel.UNLIMITED)
    private var battle: Job? = null
    private var timer: Job? = null

    override fun onIntent(intent: BattleIntent) {
        when (intent) {
            BattleIntent.Search -> search()
            is BattleIntent.Choose -> reduce { if (inResult || answered) this else copy(selected = intent.optionId) }
            BattleIntent.Submit -> current.selected?.let(::send)
            is BattleIntent.Broken -> onBreach(intent.breach)
        }
    }

    private fun search() {
        if (battle?.isActive == true || current.isComplete || current.ended != null) return
        reduce { BattleState() }
        answers = Channel(Channel.UNLIMITED)
        battle = viewModelScope.launch {
            try {
                arena.play(answers).collect(::onEvent)
                // The connection closed without a verdict.
                if (!current.isComplete && current.load !is UiState.Error) fail(R.string.battle_connection_lost)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current.isComplete) return@launch
                if (current.question != null) fail(R.string.battle_connection_lost)
                else reduce { copy(load = UiState.Error(res.error(e, R.string.error_matchmaking))) }
            } finally {
                timer?.cancel()
            }
        }
    }

    private fun onEvent(e: ArenaEvent) {
        when (e) {
            ArenaEvent.Waiting -> Unit
            ArenaEvent.NoOpponent -> fail(R.string.battle_no_opponent)
            is ArenaEvent.Matched -> reduce { copy(opponent = e.opponent, total = e.total) }
            is ArenaEvent.Round -> {
                reduce {
                    copy(
                        load = UiState.Success(Unit),
                        question = e.question,
                        index = e.index,
                        remaining = e.question.duration_sec,
                        selected = null,
                        answered = false,
                        inResult = false,
                    )
                }
                timer?.cancel()
                timer = viewModelScope.launch {
                    countdown(e.question.duration_sec) { left -> reduce { copy(remaining = left) } }
                    send(current.selected)
                }
            }
            is ArenaEvent.RoundResult -> {
                timer?.cancel()
                reduce {
                    copy(
                        inResult = true,
                        lastMyCorrect = e.myCorrect,
                        lastOppCorrect = e.opponentCorrect,
                        myScore = e.myScore,
                        oppScore = e.opponentScore,
                    )
                }
            }
            is ArenaEvent.End -> {
                timer?.cancel()
                reduce {
                    copy(
                        load = UiState.Success(Unit),
                        winner = e.winner,
                        myScore = e.myScore,
                        oppScore = e.opponentScore,
                        resultDetail = when (e.reason) {
                            Reason.FORFEIT -> res.string(R.string.battle_forfeit_win)
                            Reason.SPEED -> res.string(R.string.battle_tie_speed, "%.1f".format(e.timeDiffSec))
                            Reason.SCORE -> res.string(R.string.battle_final_score, e.myScore, e.opponentScore)
                        },
                    )
                }
            }
        }
    }

    private fun fail(message: Int) = reduce { copy(load = UiState.Error(res.string(message))) }

    private fun send(optionId: String?) {
        val s = current
        if (s.question == null || s.inResult || s.answered || s.isComplete) return
        reduce { copy(answered = true) }
        answers.trySend(ArenaAnswer(s.index, optionId))
    }

    /**
     * Pillar 9 — leaving the app, taking a call... during a battle gives it up: the
     * opponent wins. While still searching it only stops the search, so nobody is paired with a player who is not there.
     */
    private fun onBreach(breach: Breach) {
        if (current.isComplete || current.ended != null || battle?.isActive != true) return
        battle?.cancel()
        if (current.question == null) return fail(R.string.battle_search_stopped)
        reduce { copy(ended = breach) }
        exam.broken(ExamPlace.ARENA, breach)
    }
}
