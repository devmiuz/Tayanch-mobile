package uz.tayanch.app.ui.jobs

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.VacancyListResponse
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class JobsState(
    val vacancies: UiState<VacancyListResponse> = UiState.Loading,
    val query: String = "",
    val category: String = "Barchasi",
    /** A new result is on its way; the previous one stays on screen meanwhile. */
    val searching: Boolean = false,
)

sealed interface JobsIntent {
    data class Search(val query: String) : JobsIntent
    data class SelectCategory(val category: String) : JobsIntent
    data object Retry : JobsIntent
}

class JobsViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : MviViewModel<JobsState, JobsIntent, Nothing>(JobsState()) {

    private val retries = MutableStateFlow(0)

    init {
        observeSearch()
        viewModelScope.launch { repo.refresh.collect { onIntent(JobsIntent.Retry) } }
    }

    override fun onIntent(intent: JobsIntent) {
        when (intent) {
            is JobsIntent.Search -> reduce { copy(query = intent.query.take(40)) }
            is JobsIntent.SelectCategory -> reduce { copy(category = intent.category) }
            JobsIntent.Retry -> {
                reduce { copy(vacancies = UiState.Loading) }
                retries.value++
            }
        }
    }

    /**
     * Debounce: the request leaves only after [DEBOUNCE_MS] without typing, not on
     * every letter. A category tap or a cleared field is sent at once, and
     * collectLatest cancels a request whose result is no longer wanted.
     */
    @OptIn(FlowPreview::class)
    private fun observeSearch() {
        val words = state.map { it.query.trim() }.distinctUntilChanged()
            .debounce { if (it.isEmpty()) 0L else DEBOUNCE_MS }
            .distinctUntilChanged()
        val category = state.map { it.category }.distinctUntilChanged()
        viewModelScope.launch {
            combine(words, category, retries) { q, c, _ -> q to c }.collectLatest { (q, c) -> search(q, c) }
        }
    }

    private suspend fun search(q: String, c: String) {
        reduce { copy(searching = true) }
        val result = try {
            UiState.Success(repo.getVacancies(q, c))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UiState.Error(res.error(e, R.string.error_load_jobs))
        }
        reduce { copy(vacancies = result, searching = false) }
    }

    private companion object { const val DEBOUNCE_MS = 300L }
}
