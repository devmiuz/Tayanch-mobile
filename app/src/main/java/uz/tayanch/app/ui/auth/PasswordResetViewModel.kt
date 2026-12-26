package uz.tayanch.app.ui.auth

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
import uz.tayanch.app.ui.mvi.MviViewModel

data class PasswordResetState(
    val phone: String = "+998",
    val code: String = "",
    val newPassword: String = "",
    val codeSent: Boolean = false,
    val done: Boolean = false,
    val loading: Boolean = false,
    val resendIn: Int = 0,
    val info: String? = null,
    val error: String? = null,
) {
    val canSend: Boolean get() = phone.count(Char::isDigit) >= 12 && !loading && resendIn == 0
    val canConfirm: Boolean get() = code.length == 6 && estimatePassword(newPassword).score >= 3 && !loading
}

sealed interface PasswordResetIntent {
    data class Phone(val value: String) : PasswordResetIntent
    data class Code(val value: String) : PasswordResetIntent
    data class NewPassword(val value: String) : PasswordResetIntent
    data object SendCode : PasswordResetIntent
    data object Confirm : PasswordResetIntent
}

/**
 * Pillar 24 — password reset by a one-time code sent to Telegram.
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
) : MviViewModel<PasswordResetState, PasswordResetIntent, Nothing>(PasswordResetState()) {

    private var countdown: Job? = null

    override fun onIntent(intent: PasswordResetIntent) {
        when (intent) {
            is PasswordResetIntent.Phone ->
                reduce { copy(phone = intent.value.filter { it.isDigit() || it == '+' }.take(13), error = null) }
            is PasswordResetIntent.Code -> reduce { copy(code = intent.value.filter(Char::isDigit).take(6), error = null) }
            is PasswordResetIntent.NewPassword -> reduce { copy(newPassword = intent.value.take(64), error = null) }
            PasswordResetIntent.SendCode -> sendCode()
            PasswordResetIntent.Confirm -> confirm()
        }
    }

    private fun sendCode() {
        if (!current.canSend) return
        reduce { copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching { repo.requestPasswordReset(current.phone) }.fold(
                onSuccess = { r ->
                    reduce { copy(loading = false, codeSent = true, info = r.message) }
                    startCountdown()
                },
                onFailure = { e -> reduce { copy(loading = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }

    private fun confirm() {
        val s = current
        if (!s.canConfirm) return
        reduce { copy(loading = true, error = null) }
        viewModelScope.launch {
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
                onSuccess = { r -> reduce { PasswordResetState(done = true, info = r.message) } },
                onFailure = { e -> reduce { copy(loading = false, error = res.error(e, R.string.error_request_failed)) } },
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
                reduce { copy(resendIn = s) }
                if (s > 0) delay(1_000)
            }
        }
    }

    private companion object { const val RESEND_SECONDS = 60 }
}
