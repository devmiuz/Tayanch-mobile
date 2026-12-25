package uz.tayanch.app.ui.jobs

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.VacancyDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class JobDetailState(
    val vacancy: UiState<VacancyDto> = UiState.Loading,
    val applying: Boolean = false,
    /** Applying needs an uploaded resume; the screen offers to add one. */
    val needsResume: Boolean = false,
    val message: String? = null,
)

sealed interface JobDetailIntent {
    data class Load(val vacancyId: String) : JobDetailIntent
    data object Apply : JobDetailIntent
    data object AddResume : JobDetailIntent
    data object DismissDialog : JobDetailIntent
}

sealed interface JobDetailEffect {
    data object OpenResume : JobDetailEffect
}

class JobDetailViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : MviViewModel<JobDetailState, JobDetailIntent, JobDetailEffect>(JobDetailState()) {

    override fun onIntent(intent: JobDetailIntent) {
        when (intent) {
            is JobDetailIntent.Load -> load(intent.vacancyId)
            JobDetailIntent.Apply -> apply()
            JobDetailIntent.AddResume -> {
                closeDialog()
                emit(JobDetailEffect.OpenResume)
            }
            JobDetailIntent.DismissDialog -> closeDialog()
        }
    }

    private fun closeDialog() = reduce { copy(needsResume = false, message = null) }

    private fun load(id: String) {
        if ((current.vacancy as? UiState.Success)?.data?.id == id) return
        reduce { copy(vacancy = UiState.Loading) }
        viewModelScope.launch {
            runCatching { repo.getVacancy(id) }.fold(
                onSuccess = { v -> reduce { copy(vacancy = UiState.Success(v)) } },
                onFailure = { e -> reduce { copy(vacancy = UiState.Error(res.error(e, R.string.error_load_vacancy))) } },
            )
        }
    }

    private fun apply() {
        val vacancy = (current.vacancy as? UiState.Success)?.data ?: return
        if (vacancy.is_applied || current.applying) return
        reduce { copy(applying = true) }
        viewModelScope.launch {
            runCatching {
                val hasResume = repo.getResumeInfo() != null
                if (hasResume) repo.applyVacancy(vacancy.id)
                hasResume
            }.fold(
                onSuccess = { sent ->
                    reduce {
                        if (sent) copy(applying = false, vacancy = UiState.Success(vacancy.copy(is_applied = true)))
                        else copy(applying = false, needsResume = true)
                    }
                },
                onFailure = { e -> reduce { copy(applying = false, message = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }
}
