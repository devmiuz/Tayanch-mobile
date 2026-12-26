package uz.tayanch.app.data.dto

import kotlinx.serialization.Serializable

/** One row of the account's sign-in history (Pillar 23). Times are UTC. */
@Serializable
data class LoginEventDto(
    val ip: String,
    val channel: String,
    val success: Boolean,
    val user_agent: String = "",
    val this_device: Boolean = false,
    val created_at: String,
)

/** A sign-in from a new device that the owner has not explained yet (Pillar 30). */
@Serializable
data class SecurityAlertDto(
    val id: String,
    val device: String,
    val ip: String,
    val created_at: String,
)

@Serializable
data class AlertAnswer(val mine: Boolean)

@Serializable
data class LogoutRequest(val token: String)

/** One visit to an article: how long it was really read and how often attention was lost. */
@Serializable
data class ReadingSessionRequest(val focused_sec: Int, val distractions: Int, val completed: Boolean)

@Serializable
data class QuestionReportRequest(
    val question_id: String,
    val reason: String,
)
