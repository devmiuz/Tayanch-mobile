package uz.tayanch.app.ui.quiz

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.QuestionType
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.CompletionStore
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.InputSanitizer
import uz.tayanch.app.ui.components.UiState

/** The per-question UI phase. */
sealed interface QuizPhase {
    data object Answering : QuizPhase
    data class Reviewing(
        val grade: QuizGradeResponse?,
        val savedOffline: Boolean,
        val voided: Boolean = false,
    ) : QuizPhase
}

class QuizViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val completion: CompletionStore,
) : ViewModel() {

    var loadState by mutableStateOf<UiState<Unit>>(UiState.Loading)
        private set

    private var contentId: String? = null
    private var questionIds: List<String> = emptyList()

    /** The open question. The server reveals it — and starts its clock — one at a time. */
    var current by mutableStateOf<QuizQuestionDto?>(null); private set

    var quizTitle by mutableStateOf(""); private set
    var index by mutableIntStateOf(0); private set
    var phase by mutableStateOf<QuizPhase>(QuizPhase.Answering); private set
    var selectedOptions by mutableStateOf<Set<String>>(emptySet()); private set
    var inputAnswer by mutableStateOf(""); private set
    var grading by mutableStateOf(false); private set

    var correctCount by mutableIntStateOf(0); private set
    var totalXpEarned by mutableIntStateOf(0); private set
    var isComplete by mutableStateOf(false); private set
    var pendingSyncCount by mutableIntStateOf(0); private set

    val total: Int get() = questionIds.size
    val isLast: Boolean get() = index >= questionIds.lastIndex

    fun load(contentId: String) {
        if (questionIds.isNotEmpty()) {
            if (loadState is UiState.Error) openQuestion()   // retry the one that failed to load
            return
        }
        this.contentId = contentId
        loadState = UiState.Loading
        viewModelScope.launch {
            // The global quiz is assembled from the user's interests (Pillar:
            // interest-driven content); topic quizzes load by their content id.
            runCatching {
                if (contentId == "quiz-global") repo.getGlobalQuiz() else repo.getContent(contentId)
            }.fold(
                onSuccess = { detail ->
                    questionIds = detail.question_ids
                    quizTitle = detail.title
                    if (questionIds.isEmpty()) loadState = UiState.Error(res.string(R.string.quiz_no_questions))
                    else openQuestion()
                },
                onFailure = { loadState = UiState.Error(res.error(it, R.string.error_load_quiz)) },
            )
        }
    }

    private fun openQuestion() {
        loadState = UiState.Loading
        current = null
        viewModelScope.launch {
            runCatching { repo.startQuestion(questionIds[index]) }.fold(
                onSuccess = { q ->
                    selectedOptions = emptySet()
                    inputAnswer = ""
                    current = q
                    phase = QuizPhase.Answering
                    loadState = UiState.Success(Unit)
                },
                onFailure = { loadState = UiState.Error(res.error(it, R.string.error_load_quiz)) },
            )
        }
    }

    fun toggleOption(optionId: String) {
        val q = current ?: return
        if (phase !is QuizPhase.Answering) return
        selectedOptions = when (q.type) {
            QuestionType.MULTI ->
                if (optionId in selectedOptions) selectedOptions - optionId else selectedOptions + optionId
            else -> setOf(optionId)
        }
    }

    fun setInput(value: String) {
        if (phase is QuizPhase.Answering) inputAnswer = value.take(80)
    }

    val canSubmit: Boolean
        get() {
            val q = current ?: return false
            return when (q.type) {
                QuestionType.INPUT -> inputAnswer.isNotBlank()
                else -> selectedOptions.isNotEmpty()
            }
        }

    /** Submit just the choice. The server grades it and measures the time itself. */
    fun submit(auto: Boolean = false) {
        val q = current ?: return
        if (phase !is QuizPhase.Answering || grading) return
        if (!auto && !canSubmit) return
        grading = true
        val submission = QuizSubmitRequest(
            question_id = q.id,
            selected_option_ids = selectedOptions.toList(),
            input_answer = InputSanitizer.clean(inputAnswer).ifBlank { null },
        )
        viewModelScope.launch {
            runCatching { repo.gradeQuestion(submission) }.fold(
                onSuccess = { grade ->
                    if (grade.is_correct) {
                        correctCount++
                        totalXpEarned += grade.xp_earned
                    }
                    phase = QuizPhase.Reviewing(grade, savedOffline = false)
                },
                onFailure = {
                    // Pillar 5 — offline resilience: cache and let WorkManager retry
                    // later. The user keeps their place and never loses progress.
                    OfflineAnswerQueue.enqueue(submission)
                    pendingSyncCount = OfflineAnswerQueue.size
                    phase = QuizPhase.Reviewing(grade = null, savedOffline = true)
                },
            )
            grading = false
        }
    }

    /**
     * Pillar 9 — lifecycle anti-cheat. Backgrounding the app or entering split-
     * screen mid-question (to look up the answer) voids the current question: it
     * moves straight to review with no grade and earns zero XP.
     */
    fun onBackgrounded() {
        if (current != null && phase is QuizPhase.Answering && !grading) {
            phase = QuizPhase.Reviewing(grade = null, savedOffline = false, voided = true)
        }
    }

    fun next() {
        if (isLast) {
            isComplete = true
            // Mark the quiz node completed (green check on Home); the global quiz
            // id ("quiz-global") matches no roadmap node, so that's a harmless no-op.
            contentId?.let(completion::markCompleted)
        } else {
            index++
            openQuestion()
        }
    }
}
