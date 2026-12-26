package uz.tayanch.app.ui.security

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.LoginEventDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.MviViewModel

data class SignInsState(val events: UiState<List<LoginEventDto>> = UiState.Loading)

sealed interface SignInsIntent {
    data object Retry : SignInsIntent
}

/** The account's last sign-ins, as the server recorded them. */
class SignInsViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : MviViewModel<SignInsState, SignInsIntent, Nothing>(SignInsState()) {

    init { load() }

    override fun onIntent(intent: SignInsIntent) {
        when (intent) {
            SignInsIntent.Retry -> load()
        }
    }

    private fun load() {
        reduce { copy(events = UiState.Loading) }
        viewModelScope.launch {
            val result = runCatching { repo.getLogins() }.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(res.error(it, R.string.error_request_failed)) },
            )
            reduce { copy(events = result) }
        }
    }
}
