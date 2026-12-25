package uz.tayanch.app.data.arena

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import uz.tayanch.app.data.arena.ArenaEvent.Reason
import uz.tayanch.app.data.arena.ArenaEvent.Winner
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureClock
import kotlin.math.abs
import kotlin.random.Random

/**
 * Offline demo (USE_REAL_BACKEND=false): the same event sequence as [LiveArena], but
 * against a simulated opponent that is right ~62% of the time and needs 2–8 s.
 */
class DemoArena(private val repo: TayanchRepository) : Arena {

    override fun play(answers: ReceiveChannel<ArenaAnswer>): Flow<ArenaEvent> = flow {
        emit(ArenaEvent.Waiting)
        delay(1500)
        val opponent = repo.findDemoOpponent()
        val questions = repo.getDemoBattleDeck().questions
        emit(ArenaEvent.Matched(opponent, questions.size))

        var my = 0; var opp = 0
        var myMs = 0L; var oppMs = 0L
        questions.forEachIndexed { i, q ->
            emit(ArenaEvent.Round(i, q))
            val start = SecureClock.nowMonotonic()
            var answer: ArenaAnswer? = null
            withTimeoutOrNull((q.duration_sec + 2) * 1000L) {
                do { answer = answers.receive() } while (answer?.round != i)
            }
            val elapsed = SecureClock.nowMonotonic() - start
            val myCorrect = answer?.optionId?.let { repo.gradeQuestion(QuizSubmitRequest(q.id, listOf(it))).is_correct } == true
            if (myCorrect) { my++; myMs += elapsed }

            val oppTook = Random.nextLong(2000, 8000)
            val oppCorrect = Random.nextInt(100) < 62
            if (oppCorrect) { opp++; oppMs += oppTook }
            delay((oppTook - elapsed).coerceAtLeast(0))

            emit(ArenaEvent.RoundResult(myCorrect, oppCorrect, my, opp))
            delay(3000)
        }

        val winner = when {
            my != opp -> if (my > opp) Winner.YOU else Winner.OPPONENT
            myMs != oppMs -> if (myMs < oppMs) Winner.YOU else Winner.OPPONENT
            else -> Winner.DRAW
        }
        val reason = if (my == opp && winner != Winner.DRAW) Reason.SPEED else Reason.SCORE
        emit(ArenaEvent.End(winner, reason, my, opp, abs(myMs - oppMs) / 1000.0))
    }
}
