package uz.tayanch.app.ui.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.PasswordResetConfirm
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.BreachCheck
import uz.tayanch.app.data.security.CryptoTransit

data class PasswordResetUiState(
    val phone: String = "+998",
    val code: String = "",
    val newPassword: String = "",
    val codeSent: Boolean = false,
    val done: Boolean = false,
    val loading: Boolean = false,
    val resendIn: Int = 0,
    val info: String? = null,
    val error: String? = null,
)

/**
 * Pillar 24 — password reset by SMS one-time code.
 *
 * Step 1 asks the server to text a 6-digit code (the server answers the same way
 * whether or not the number is registered). Step 2 sends the code with the new
 * password, RSA-OAEP sealed exactly like login (Pillar 7). The client checks the
 * password strength and breach status only as a preview; the server re-checks,
 * limits guesses and code sends, and revokes all sessions on success.
 */
class PasswordResetViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
) : ViewModel() {

    var state by mutableStateOf(PasswordResetUiState())
        private set

    private var countdown: Job? = null

    fun onPhone(v: String) { state = state.copy(phone = v.filter { it.isDigit() || it == '+' }.take(13), error = null) }
    fun onCode(v: String) { state = state.copy(code = v.filter(Char::isDigit).take(6), error = null) }
    fun onPassword(v: String) { state = state.copy(newPassword = v.take(64), error = null) }

    val canSend: Boolean get() = state.phone.count(Char::isDigit) >= 12 && !state.loading && state.resendIn == 0
    val canConfirm: Boolean
        get() = state.code.length == 6 && estimatePassword(state.newPassword).score >= 3 && !state.loading

    fun sendCode() {
        if (!canSend) return
        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repo.requestPasswordReset(state.phone) }.fold(
                onSuccess = { r ->
                    state = state.copy(loading = false, codeSent = true, info = r.message)
                    startCountdown()
                },
                onFailure = { e -> state = state.copy(loading = false, error = e.message ?: res.string(R.string.error_request_failed)) },
            )
        }
    }

    fun confirm() {
        if (!canConfirm) return
        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            val s = state
            val pwChars = s.newPassword.toCharArray()
            val result = runCatching {
                if (BreachCheck.isBreached(s.newPassword)) {
                    throw IllegalStateException(res.string(R.string.error_password_breached))
                }
                val (password, enc) = seal(pwChars)
                repo.confirmPasswordReset(PasswordResetConfirm(s.phone, s.code, password, enc))
            }
            pwChars.fill(' ')
            result.fold(
                onSuccess = { r -> state = PasswordResetUiState(done = true, info = r.message) },
                onFailure = { e -> state = state.copy(loading = false, error = e.message ?: res.string(R.string.error_request_failed)) },
            )
        }
    }

    /** Pillar 7 — same sealing as AuthViewModel; the offline mock has no key. */
    private suspend fun seal(pw: CharArray): Pair<String, String?> =
        if (BuildConfig.USE_REAL_BACKEND) {
            val key = repo.getPublicKey()
            CryptoTransit.seal(pw, key.public_key, key.key_id) to CryptoTransit.ALG
        } else {
            String(pw) to null
        }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            for (s in RESEND_SECONDS downTo 0) {
                state = state.copy(resendIn = s)
                if (s > 0) delay(1_000)
            }
        }
    }

    private companion object { const val RESEND_SECONDS = 60 }
}
