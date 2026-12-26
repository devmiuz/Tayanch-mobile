package uz.tayanch.app.ui.career

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.AssignmentSubmitRequest
import uz.tayanch.app.data.dto.CareerHubDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class CareerState(
    val hub: UiState<CareerHubDto> = UiState.Loading,
    /** GitHub links being typed, by level id. */
    val links: Map<String, String> = emptyMap(),
    val busy: Boolean = false,
    val message: String? = null,
)

sealed interface CareerIntent {
    data object Retry : CareerIntent
    data class EditLink(val levelId: String, val value: String) : CareerIntent
    data class SubmitAssignment(val levelId: String) : CareerIntent
    data object DismissMessage : CareerIntent
}

class CareerViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : MviViewModel<CareerState, CareerIntent, Nothing>(CareerState()) {

    init {
        load()
        viewModelScope.launch { repo.refresh.collect { load() } }
    }

    override fun onIntent(intent: CareerIntent) {
        when (intent) {
            CareerIntent.Retry -> load()
            is CareerIntent.EditLink -> reduce { copy(links = links + (intent.levelId to intent.value)) }
            is CareerIntent.SubmitAssignment -> submitAssignment(intent.levelId)
            CareerIntent.DismissMessage -> reduce { copy(message = null) }
        }
    }

    private fun load() {
        reduce { copy(hub = UiState.Loading) }
        viewModelScope.launch {
            runCatching { repo.getCareerHub() }.fold(
                onSuccess = { hub -> reduce { copy(hub = UiState.Success(hub)) } },
                onFailure = { e -> reduce { copy(hub = UiState.Error(res.error(e, R.string.error_load_career))) } },
            )
        }
    }

    /** Validates the link locally (Pillar 1) before the server stores it defanged. */
    private fun submitAssignment(levelId: String) {
        if (current.busy) return
        val url = current.links[levelId].orEmpty().trim()
        val looksValid = url.contains("github.com/", ignoreCase = true)
        if (!looksValid) {
            reduce { copy(message = res.string(R.string.error_invalid_github)) }
            return
        }
        reduce { copy(busy = true) }
        viewModelScope.launch {
            runCatching { repo.submitAssignment(AssignmentSubmitRequest(levelId, url)) }.fold(
                onSuccess = { reply ->
                    reduce { copy(busy = false, message = reply.message) }
                    load() // refresh so the status flips to PENDING
                },
                onFailure = { e -> reduce { copy(busy = false, message = res.error(e, R.string.error_submission_failed)) } },
            )
        }
    }
}
