package uz.tayanch.app.ui.security

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.SecurityAlertDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.ui.mvi.MviViewModel

data class DeviceAlertState(
    /** Asked one at a time; the first one is on screen. */
    val alerts: List<SecurityAlertDto> = emptyList(),
    val sending: Boolean = false,
    val error: String? = null,
)

sealed interface DeviceAlertIntent {
    data class Answer(val mine: Boolean) : DeviceAlertIntent
}

sealed interface DeviceAlertEffect {
    /** Somebody else knows the password: sign out here and set a new one. */
    data object ResetPassword : DeviceAlertEffect
}

/** Pillar 30 — asks the owner about sign-ins from a device the account never used before. */
class DeviceAlertViewModel(
    private val repo: TayanchRepository,
    private val store: SecureSessionStore,
    private val res: ResourceProvider,
) : MviViewModel<DeviceAlertState, DeviceAlertIntent, DeviceAlertEffect>(DeviceAlertState()) {

    init {
        viewModelScope.launch {
            // Without a connection there is nothing to ask; the next start tries again.
            runCatching { repo.getAlerts() }.onSuccess { found -> reduce { copy(alerts = found) } }
        }
    }

    override fun onIntent(intent: DeviceAlertIntent) {
        when (intent) {
            is DeviceAlertIntent.Answer -> answer(intent.mine)
        }
    }

    private fun answer(mine: Boolean) {
        val alert = current.alerts.firstOrNull() ?: return
        if (current.sending) return
        reduce { copy(sending = true, error = null) }
        viewModelScope.launch {
            runCatching { repo.answerAlert(alert.id, mine) }.fold(
                onSuccess = {
                    reduce { copy(alerts = alerts - alert, sending = false) }
                    if (!mine) {
                        store.clear()
                        emit(DeviceAlertEffect.ResetPassword)
                    }
                },
                onFailure = { e -> reduce { copy(sending = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }
}
