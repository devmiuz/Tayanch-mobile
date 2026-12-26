package uz.tayanch.app.ui.auth

import android.util.Base64
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.SignOutSender
import uz.tayanch.app.data.dto.LoginRequest
import uz.tayanch.app.data.dto.RegisterRequest
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.BreachCheck
import uz.tayanch.app.data.security.CryptoTransit
import uz.tayanch.app.data.security.DeviceKey
import uz.tayanch.app.data.security.InputSanitizer
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.ui.mvi.MviViewModel

data class AuthState(
    val isRegister: Boolean = false,
    val phone: String = "+998",
    val fullName: String = "",
    val age: String = "",
    val password: String = "",
    /** Registration, step 2: the code is on its way to Telegram and the code can be typed in. */
    val codeSent: Boolean = false,
    val code: String = "",
    val resendIn: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    /** This device already holds a session that biometrics can unlock. */
    val hasEnrolledSession: Boolean = false,
) {
    val canSubmit: Boolean
        get() {
            val phoneOk = phone.count(Char::isDigit) >= 12
            if (!isRegister) return phoneOk && password.isNotBlank()
            val ageOk = age.toIntOrNull()?.let { it in 14..70 } == true
            return phoneOk && fullName.isNotBlank() && ageOk && estimatePassword(password).score >= 3 &&
                (!codeSent || code.length == 6)
        }
}

sealed interface AuthIntent {
    data class SetMode(val register: Boolean) : AuthIntent
    data class Phone(val value: String) : AuthIntent
    data class Name(val value: String) : AuthIntent
    data class Age(val value: String) : AuthIntent
    data class Password(val value: String) : AuthIntent
    data class Code(val value: String) : AuthIntent
    data object Submit : AuthIntent
    data object ResendCode : AuthIntent

    /** Returning user unlocked by biometrics — session already exists locally. */
    data object BiometricUnlocked : AuthIntent
}

sealed interface AuthEffect {
    data class Authenticated(val onboarded: Boolean) : AuthEffect
}

class AuthViewModel(
    private val repo: TayanchRepository,
    private val store: SecureSessionStore,
    private val signOut: SignOutSender,
    private val res: ResourceProvider,
) : MviViewModel<AuthState, AuthIntent, AuthEffect>(AuthState(hasEnrolledSession = store.hasEnrolledSession)) {

    private var countdown: Job? = null

    override fun onIntent(intent: AuthIntent) {
        when (intent) {
            is AuthIntent.SetMode -> reduce { copy(isRegister = intent.register, codeSent = false, code = "", error = null) }
            // Another number needs a code of its own.
            is AuthIntent.Phone -> reduce {
                copy(phone = intent.value.filter { it.isDigit() || it == '+' }.take(13), codeSent = false, code = "")
            }
            is AuthIntent.Name -> reduce { copy(fullName = intent.value.take(60)) }
            is AuthIntent.Age -> reduce { copy(age = intent.value.filter(Char::isDigit).take(2)) }
            is AuthIntent.Password -> reduce { copy(password = intent.value.take(64)) }
            is AuthIntent.Code -> reduce { copy(code = intent.value.filter(Char::isDigit).take(6), error = null) }
            AuthIntent.Submit -> if (current.isRegister && !current.codeSent) sendCode() else submit()
            AuthIntent.ResendCode -> if (current.resendIn == 0) sendCode()
            AuthIntent.BiometricUnlocked -> emit(AuthEffect.Authenticated(store.isOnboarded))
        }
    }

    private fun sendCode() {
        val s = current
        if (s.loading || (!s.codeSent && !s.canSubmit)) return
        reduce { copy(loading = true, error = null) }
        viewModelScope.launch {
            runCatching {
                // Pillar 21 — checked before a code is spent (server re-checks authoritatively).
                if (BreachCheck.isBreached(s.password)) throw IllegalStateException(res.string(R.string.error_password_breached))
                repo.requestRegisterCode(s.phone)
            }.fold(
                onSuccess = {
                    reduce { copy(loading = false, codeSent = true, code = "") }
                    startCountdown()
                },
                onFailure = { e -> reduce { copy(loading = false, error = res.error(e, R.string.error_request_failed)) } },
            )
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            for (left in RESEND_SECONDS downTo 0) {
                reduce { copy(resendIn = left) }
                if (left > 0) delay(1_000)
            }
        }
    }

    private fun submit() {
        val s = current
        if (!s.canSubmit || s.loading) return
        reduce { copy(loading = true, error = null) }
        viewModelScope.launch {
            // Pillar 3 — hold the plaintext in a CharArray we can zero, not just a String.
            val pwChars = s.password.toCharArray()
            val result = runCatching {
                val (password, enc, deviceKey) = prepare(pwChars)
                if (s.isRegister) {
                    repo.register(
                        RegisterRequest(
                            phone_number = s.phone,
                            full_name = InputSanitizer.clean(s.fullName),
                            age = s.age.toInt(),
                            password = password,
                            code = s.code,
                            enc = enc,
                            device_chain = deviceKey?.chain,
                        ),
                    ) to deviceKey
                } else {
                    repo.login(
                        LoginRequest(phone_number = s.phone, password = password, enc = enc, device_chain = deviceKey?.chain),
                    ) to deviceKey
                }
            }
            pwChars.fill('\u0000')  // Pillar 3 — wipe the plaintext copy
            result.fold(
                onSuccess = { (resp, deviceKey) ->
                    signOut.signOut()       // a session that was still open here ends, and its data goes with it
                    store.saveSession(
                        resp.access_token, resp.refresh_token, resp.session_id, resp.onboarded, deviceKey?.alias,
                    )
                    // Persist the registrant's full name (encrypted) for the Profile screen.
                    if (s.isRegister) store.saveFullName(InputSanitizer.clean(s.fullName))
                    // Pillar 3 — drop the PII held in UI state once it has been dispatched.
                    countdown?.cancel()
                    reduce { AuthState(hasEnrolledSession = store.hasEnrolledSession) }
                    emit(AuthEffect.Authenticated(resp.onboarded))
                },
                onFailure = { e ->
                    reduce { copy(loading = false, error = res.error(e, R.string.error_auth_failed)) }
                },
            )
        }
    }

    private data class Prepared(val password: String, val enc: String?, val deviceKey: DeviceKey.Fresh?)

    /**
     * Pillar 7 — against the real backend, seal the password with the server's RSA
     * public key (OAEP-SHA256) and tag it; the offline mock has no key, so it sends
     * plaintext (enc = null). The CharArray is never turned into a String here.
     * Pillars 26, 27 — the same answer brings the challenge for this sign-in's device key.
     */
    private suspend fun prepare(pw: CharArray): Prepared {
        if (!BuildConfig.USE_REAL_BACKEND) return Prepared(String(pw), null, null)
        val server = repo.getPublicKey()
        val deviceKey = withContext(Dispatchers.IO) {   // the secure hardware may take a second
            DeviceKey.create(store.deviceKey, Base64.decode(server.challenge, Base64.DEFAULT))
        }
        return Prepared(CryptoTransit.seal(pw, server.public_key, server.key_id), CryptoTransit.ALG, deviceKey)
    }

    private companion object { const val RESEND_SECONDS = 60 }
}
