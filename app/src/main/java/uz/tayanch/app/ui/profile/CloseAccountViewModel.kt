package uz.tayanch.app.ui.profile

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.SignOutSender
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.mvi.MviViewModel

data class CloseAccountState(
    val password: String = "",
    val sending: Boolean = false,
    val done: Boolean = false,
    val error: String? = null,
) {
    val canSend: Boolean get() = password.isNotBlank() && !sending
}

sealed interface CloseAccountIntent {
    data class Password(val value: String) : CloseAccountIntent
    data object Confirm : CloseAccountIntent
}

/** Pillar 28 — closes the account for good. The password keeps a borrowed, unlocked phone from doing it. */
class CloseAccountViewModel(
    private val repo: TayanchRepository,
    private val signOut: SignOutSender,
    private val res: ResourceProvider,
) : MviViewModel<CloseAccountState, CloseAccountIntent, Nothing>(CloseAccountState()) {

    override fun onIntent(intent: CloseAccountIntent) {
        when (intent) {
            is CloseAccountIntent.Password -> reduce { copy(password = intent.value.take(64), error = null) }
            CloseAccountIntent.Confirm -> confirm()
        }
    }

    private fun confirm() {
        if (!current.canSend) return
        reduce { copy(sending = true, error = null) }
        viewModelScope.launch {
            val password = current.password.toCharArray()
            val result = runCatching { repo.closeAccount(password) }
            password.fill('\u0000')
            result.fold(
                onSuccess = {
                    signOut.forget()
                    reduce { CloseAccountState(done = true) }
                },
                onFailure = { e -> reduce { copy(sending = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }
}
