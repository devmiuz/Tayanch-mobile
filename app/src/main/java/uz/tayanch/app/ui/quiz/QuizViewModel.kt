package uz.tayanch.app.ui.quiz

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.dto.QuestionType
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.InputSanitizer
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel
import uz.tayanch.app.ui.mvi.countdown

/** The per-question UI phase. */
sealed interface QuizPhase {
    data object Answering : QuizPhase
    data class Reviewing(
        val grade: QuizGradeResponse?,
        val savedOffline: Boolean,
        val voided: Boolean = false,
    ) : QuizPhase
}

/** The "report a problem" sheet. */
enum class ReportStep { CHOOSING, UPLOADING, SENT, FAILED }

data class QuizState(
    val load: UiState<Unit> = UiState.Loading,
    val title: String = "",
    /** The open question. The server reveals it — and starts its clock — one at a time. */
    val question: QuizQuestionDto? = null,
    val index: Int = 0,
    val total: Int = 0,
    val remaining: Int = 0,
    val phase: QuizPhase = QuizPhase.Answering,
    val selectedOptions: Set<String> = emptySet(),
    val inputAnswer: String = "",
    val grading: Boolean = false,
    val correctCount: Int = 0,
    val totalXpEarned: Int = 0,
    val pendingSyncCount: Int = 0,
    val isComplete: Boolean = false,
    /** Null while the sheet is closed. */
    val report: ReportStep? = null,
) {
    val isLast: Boolean get() = index >= total - 1
    val canSubmit: Boolean
        get() = when (question?.type) {
            null -> false
            QuestionType.INPUT -> inputAnswer.isNotBlank()
            else -> selectedOptions.isNotEmpty()
        }
}

sealed interface QuizIntent {
    /** Opens the quiz; after a failed load it tries the same question again. */
    data class Load(val contentId: String) : QuizIntent
    data class ToggleOption(val id: String) : QuizIntent
    data class Input(val value: String) : QuizIntent
    data object Submit : QuizIntent
    data object Next : QuizIntent
    data object Backgrounded : QuizIntent
    data object OpenReport : QuizIntent
    data class SendReport(val reason: String) : QuizIntent
    data object CloseReport : QuizIntent
}

class QuizViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val completion: CompletionStore,
) : MviViewModel<QuizState, QuizIntent, Nothing>(QuizState()) {

    private var contentId: String? = null
    private var questionIds: List<String> = emptyList()
    private var timer: Job? = null

    override fun onIntent(intent: QuizIntent) {
        when (intent) {
            is QuizIntent.Load -> load(intent.contentId)
            is QuizIntent.ToggleOption -> reduce { toggled(intent.id) }
            is QuizIntent.Input -> reduce {
                if (phase is QuizPhase.Answering) copy(inputAnswer = intent.value.take(80)) else this
            }
            QuizIntent.Submit -> if (current.canSubmit) submit()
            QuizIntent.Next -> next()
            QuizIntent.Backgrounded -> voidQuestion()
            QuizIntent.OpenReport -> reduce { copy(report = ReportStep.CHOOSING) }
            is QuizIntent.SendReport -> sendReport(intent.reason)
            QuizIntent.CloseReport -> reduce { copy(report = null) }   // sending goes on
        }
    }

    private fun load(contentId: String) {
        if (questionIds.isNotEmpty()) {
            if (current.load is UiState.Error) openQuestion()   // retry the one that failed to load
            return
        }
        this.contentId = contentId
        reduce { copy(load = UiState.Loading) }
        viewModelScope.launch {
            // The global quiz is assembled from the user's interests (Pillar:
            // interest-driven content); topic quizzes load by their content id.
            runCatching {
                if (contentId == "quiz-global") repo.getGlobalQuiz() else repo.getContent(contentId)
            }.fold(
                onSuccess = { detail ->
                    questionIds = detail.question_ids
                    reduce { copy(title = detail.title, total = questionIds.size) }
                    if (questionIds.isEmpty()) reduce { copy(load = UiState.Error(res.string(R.string.quiz_no_questions))) }
                    else openQuestion()
                },
                onFailure = ::showLoadError,
            )
        }
    }

    private fun showLoadError(e: Throwable) =
        reduce { copy(load = UiState.Error(res.error(e, R.string.error_load_quiz))) }

    private fun openQuestion() {
        timer?.cancel()
        reduce { copy(load = UiState.Loading, question = null) }
        viewModelScope.launch {
            runCatching { repo.startQuestion(questionIds[current.index]) }.fold(
                onSuccess = { q ->
                    reduce {
                        copy(
                            load = UiState.Success(Unit),
                            question = q,
                            phase = QuizPhase.Answering,
                            remaining = q.duration_sec,
                            selectedOptions = emptySet(),
                            inputAnswer = "",
                        )
                    }
                    timer = viewModelScope.launch {
                        countdown(q.duration_sec) { left -> reduce { copy(remaining = left) } }
                        submit()   // time is up: whatever is chosen goes
                    }
                },
                onFailure = ::showLoadError,
            )
        }
    }

    private fun QuizState.toggled(id: String): QuizState = when {
        phase !is QuizPhase.Answering || question == null -> this
        question.type != QuestionType.MULTI -> copy(selectedOptions = setOf(id))
        id in selectedOptions -> copy(selectedOptions = selectedOptions - id)
        else -> copy(selectedOptions = selectedOptions + id)
    }

    /** Submit just the choice. The server grades it and measures the time itself. */
    private fun submit() {
        val s = current
        val q = s.question ?: return
        if (s.phase !is QuizPhase.Answering || s.grading) return
        reduce { copy(grading = true) }
        val submission = QuizSubmitRequest(
            question_id = q.id,
            selected_option_ids = s.selectedOptions.toList(),
            input_answer = InputSanitizer.clean(s.inputAnswer).ifBlank { null },
        )
        viewModelScope.launch {
            val result = runCatching { repo.gradeQuestion(submission) }
            timer?.cancel()
            result.fold(
                onSuccess = { grade ->
                    reduce {
                        copy(
                            grading = false,
                            phase = QuizPhase.Reviewing(grade, savedOffline = false),
                            correctCount = correctCount + if (grade.is_correct) 1 else 0,
                            totalXpEarned = totalXpEarned + if (grade.is_correct) grade.xp_earned else 0,
                        )
                    }
                },
                onFailure = {
                    // Pillar 5 — offline resilience: cache and let WorkManager retry
                    // later. The user keeps their place and never loses progress.
                    OfflineAnswerQueue.enqueue(submission)
                    reduce {
                        copy(
                            grading = false,
                            phase = QuizPhase.Reviewing(grade = null, savedOffline = true),
                            pendingSyncCount = OfflineAnswerQueue.size,
                        )
                    }
                },
            )
        }
    }

    /**
     * Pillar 9 — lifecycle anti-cheat. Backgrounding the app or entering split-
     * screen mid-question (to look up the answer) voids the current question: it
     * moves straight to review with no grade and earns zero XP.
     */
    private fun voidQuestion() {
        val s = current
        if (s.question == null || s.phase !is QuizPhase.Answering || s.grading) return
        timer?.cancel()
        reduce { copy(phase = QuizPhase.Reviewing(grade = null, savedOffline = false, voided = true)) }
    }

    private fun next() {
        if (current.isLast) {
            reduce { copy(isComplete = true) }
            // Mark the quiz node completed (green check on Home); the global quiz
            // id ("quiz-global") matches no roadmap node, so that's a harmless no-op.
            contentId?.let(completion::markCompleted)
        } else {
            reduce { copy(index = index + 1) }
            openQuestion()
        }
    }

    private fun sendReport(reason: String) {
        val question = current.question ?: return
        if (current.report != ReportStep.CHOOSING && current.report != ReportStep.FAILED) return
        reduce { copy(report = ReportStep.UPLOADING) }
        viewModelScope.launch {
            val sent = runCatching { repo.reportQuestion(question.id, reason) }.isSuccess
            reduce { if (report == ReportStep.UPLOADING) copy(report = if (sent) ReportStep.SENT else ReportStep.FAILED) else this }
        }
    }
}
