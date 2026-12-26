package uz.tayanch.app.data.dto

import kotlinx.serialization.Serializable

/**
 * A single, flexible content payload deserialized straight from the JSONB-style
 * mock. Only the field matching [type] is populated. Crucially, quiz options
 * carry NO "is_correct" flag — the client never sees the answer key
 * (Pillar 3, Zero-Trust grading).
 */
@Serializable
data class ContentDetailDto(
    val content_id: String,
    val type: String,
    val title: String,
    val reward_xp: Int,
    val markdown: String? = null,
    val url: String? = null,
    val estimated_minutes: Int = 0,
    val flashcards: List<FlashcardDto> = emptyList(),
    /** A quiz lists only ids; each question is fetched when it starts (/quiz/start). */
    val question_ids: List<String> = emptyList(),
    /** Filled only in the offline demo's Arena deck. */
    val questions: List<QuizQuestionDto> = emptyList(),
)

@Serializable
data class FlashcardDto(
    val id: String,
    val front: String,
    val back: String,
    val code: String? = null,
    val language: String? = null,
)

object QuestionType {
    const val SINGLE = "SINGLE"
    const val MULTI = "MULTI"
    const val INPUT = "INPUT"
    const val TRUE_FALSE = "TRUE_FALSE"
}

@Serializable
data class QuizQuestionDto(
    val id: String,
    val type: String,
    val text: String,
    val code: String? = null,
    val language: String? = null,
    val options: List<QuizOptionDto> = emptyList(),
    val duration_sec: Int = 30,
)

@Serializable
data class QuizOptionDto(
    val id: String,
    val text: String,
)

/**
 * What the client submits: only the choice. The answer time is measured by the
 * server from its own /quiz/start timestamp, so the client never reports it
 * (Pillar 4).
 */
@Serializable
data class QuizSubmitRequest(
    val question_id: String,
    val selected_option_ids: List<String> = emptyList(),
    val input_answer: String? = null,
)

/** A test, deck or battle that ended early. [id] is made once, so a resent report counts once. */
@Serializable
data class TestEndRequest(
    val id: String,
    val place: String,
    val reason: String,
    val question_ids: List<String> = emptyList(),
)

@Serializable
data class TestEndResponse(val xp_lost: Int, val new_total_xp: Int)

/** Server grades and returns the verdict — the only place correctness lives. */
@Serializable
data class QuizGradeResponse(
    val question_id: String,
    val is_correct: Boolean,
    val correct_option_ids: List<String> = emptyList(),
    val explanation: String,
    val xp_earned: Int,
    val new_total_xp: Int,
    /** The answer reached the server after the question's time, so it earned nothing. */
    val timed_out: Boolean = false,
)
