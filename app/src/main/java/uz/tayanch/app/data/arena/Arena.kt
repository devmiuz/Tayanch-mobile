package uz.tayanch.app.data.arena

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.QuizQuestionDto

/** My choice for one round; a null [optionId] means "no answer". */
data class ArenaAnswer(val round: Int, val optionId: String?)

sealed interface ArenaEvent {
    data object Waiting : ArenaEvent
    data object NoOpponent : ArenaEvent
    data class Matched(val opponent: OpponentDto, val total: Int) : ArenaEvent
    data class Round(val index: Int, val question: QuizQuestionDto) : ArenaEvent
    data class RoundResult(
        val myCorrect: Boolean,
        val opponentCorrect: Boolean,
        val myScore: Int,
        val opponentScore: Int,
    ) : ArenaEvent
    data class End(
        val winner: Winner,
        val reason: Reason,
        val myScore: Int,
        val opponentScore: Int,
        val timeDiffSec: Double,
    ) : ArenaEvent

    enum class Winner { YOU, OPPONENT, DRAW }
    enum class Reason { SCORE, SPEED, FORFEIT }
}

/**
 * One 1v1 battle. The rounds, grading, timing and the winner come from the other
 * side as events; the app only sends [ArenaAnswer]s. Cancelling the collector
 * leaves the battle.
 */
fun interface Arena {
    fun play(answers: ReceiveChannel<ArenaAnswer>): Flow<ArenaEvent>
}
