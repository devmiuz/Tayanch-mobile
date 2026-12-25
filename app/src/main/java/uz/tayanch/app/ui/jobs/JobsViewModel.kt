package uz.tayanch.app.ui.jobs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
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

class JobsViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : ViewModel() {

    var state by mutableStateOf<UiState<VacancyListResponse>>(UiState.Loading); private set
    var query by mutableStateOf(""); private set
    var category by mutableStateOf("Barchasi"); private set

    /** A new result is on its way; the previous one stays on screen meanwhile. */
    var searching by mutableStateOf(false); private set

    private val typed = MutableStateFlow("")
    private val chosen = MutableStateFlow(category)
    private val retries = MutableStateFlow(0)

    init { observeSearch() }

    /**
     * Debounce: the request leaves only after [DEBOUNCE_MS] without typing, not on
     * every letter. A category tap or a cleared field is sent at once, and
     * collectLatest cancels a request whose result is no longer wanted.
     */
    @OptIn(FlowPreview::class)
    private fun observeSearch() {
        val words = typed.map { it.trim() }
            .debounce { if (it.isEmpty()) 0L else DEBOUNCE_MS }
            .distinctUntilChanged()
        viewModelScope.launch {
            combine(words, chosen, retries) { q, c, _ -> q to c }.collectLatest { (q, c) -> search(q, c) }
        }
    }

    private suspend fun search(q: String, c: String) {
        searching = true
        try {
            state = UiState.Success(repo.getVacancies(q, c))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = UiState.Error(res.error(e, R.string.error_load_jobs))
        }
        searching = false
    }

    fun load() {
        state = UiState.Loading
        retries.value++
    }

    fun onQuery(q: String) {
        query = q.take(40)
        typed.value = query
    }

    fun selectCategory(c: String) {
        category = c
        chosen.value = c
    }

    private companion object { const val DEBOUNCE_MS = 300L }
}
