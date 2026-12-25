package uz.tayanch.app.data.dto

import kotlinx.serialization.Serializable

@Serializable
data class VacancyDto(
    val id: String,
    val title: String,
    val company: String,
    val salary: Int,             // UZS per month
    val location: String,
    val type: String,            // "Toʻliq stavka", "Masofaviy", ...
    val category: String,        // job sphere / category
    val level: String,           // Junior / Middle / Senior
    val tags: List<String> = emptyList(),
    val description: String = "",
    val requirements: List<String> = emptyList(),
    val posted_at: String = "",
    val logo_url: String? = null, // path on the API server
    val is_applied: Boolean = false,
    val application_status: String? = null,   // PENDING | ACCEPTED | REJECTED
)

@Serializable
data class VacancyListResponse(
    val categories: List<String>,
    val vacancies: List<VacancyDto>,
)
