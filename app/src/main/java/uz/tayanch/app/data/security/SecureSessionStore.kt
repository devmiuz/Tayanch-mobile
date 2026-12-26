package uz.tayanch.app.data.security

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import uz.tayanch.app.data.Interests
import uz.tayanch.app.data.OfflineCache
import uz.tayanch.app.data.dto.InterestDto

/**
 * Pillar 8 — Secure token storage. Access/refresh/session tokens are encrypted
 * with a Keystore-held key ([KeystoreCrypto]) before they touch disk, so the
 * on-disk SharedPreferences file holds only ciphertext.
 */
class SecureSessionStore(context: Context, private val cache: OfflineCache) {

    private val prefs = context.getSharedPreferences("tayanch_secure_session", Context.MODE_PRIVATE)

    var isLoggedIn: Boolean
        get() = prefs.contains(KEY_ACCESS)
        private set(_) {}

    var isOnboarded: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDED, false)
        set(value) = prefs.edit { putBoolean(KEY_ONBOARDED, value) }

    /** True once any session has ever been created — gates the biometric unlock. */
    val hasEnrolledSession: Boolean
        get() = prefs.contains(KEY_ACCESS)

    fun saveSession(access: String, refresh: String, sessionId: String, onboarded: Boolean, deviceKey: String?) {
        prefs.edit {
            putString(KEY_ACCESS, KeystoreCrypto.encrypt(access))
            putString(KEY_REFRESH, KeystoreCrypto.encrypt(refresh))
            putString(KEY_SESSION, KeystoreCrypto.encrypt(sessionId))
            putString(KEY_DEVICE_KEY, deviceKey)
            putBoolean(KEY_ONBOARDED, onboarded)
        }
    }

    /**
     * Pillar 16 — refresh rotation: after /auth/refresh mints a new pair, replace
     * the access + refresh tokens in place (the session id is unchanged).
     */
    fun updateTokens(access: String, refresh: String) {
        prefs.edit {
            putString(KEY_ACCESS, KeystoreCrypto.encrypt(access))
            putString(KEY_REFRESH, KeystoreCrypto.encrypt(refresh))
        }
    }

    fun accessToken(): String? = prefs.getString(KEY_ACCESS, null)?.let(KeystoreCrypto::decrypt)
    fun refreshToken(): String? = prefs.getString(KEY_REFRESH, null)?.let(KeystoreCrypto::decrypt)
    fun sessionId(): String? = prefs.getString(KEY_SESSION, null)?.let(KeystoreCrypto::decrypt)

    /** Alias of the [DeviceKey] this session was opened with. */
    val deviceKey: String? get() = prefs.getString(KEY_DEVICE_KEY, null)

    /** Whether the server tied this session to [DeviceKey] (Pillar 26). */
    fun isTiedToDevice(): Boolean = runCatching {
        val claims = accessToken()!!.split('.')[1]
        "\"cnf\"" in String(Base64.decode(claims, Base64.URL_SAFE or Base64.NO_PADDING))
    }.getOrDefault(false)

    /** The learning interests picked at onboarding; drive the roadmap, quiz & Arena. */
    fun saveInterests(picked: List<InterestDto>) {
        prefs.edit {
            putString(KEY_INTERESTS, KeystoreCrypto.encrypt(picked.joinToString(",") { it.id }))
            putString(KEY_INTEREST_NAMES, KeystoreCrypto.encrypt(Json.encodeToString(picked)))
        }
    }

    /** The picked interests with the names the server gave them; empty when unknown. */
    fun pickedInterests(): List<InterestDto> = runCatching {
        prefs.getString(KEY_INTEREST_NAMES, null)
            ?.let { Json.decodeFromString<List<InterestDto>>(KeystoreCrypto.decrypt(it)) }
    }.getOrNull().orEmpty()

    /** Stored interests, or all four as a sensible default (returning/seed users). */
    fun interestIds(): List<String> {
        val stored = prefs.getString(KEY_INTERESTS, null)
            ?.let(KeystoreCrypto::decrypt)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            .orEmpty()
        return stored.ifEmpty { Interests.defaultIds }
    }

    /** PII captured at sign-up — stored encrypted, shown on the Profile screen. */
    fun saveFullName(name: String) {
        if (name.isNotBlank()) prefs.edit { putString(KEY_FULL_NAME, KeystoreCrypto.encrypt(name)) }
    }

    fun fullName(): String? = prefs.getString(KEY_FULL_NAME, null)?.let(KeystoreCrypto::decrypt)

    fun saveExpectedSalary(salary: Int) {
        if (salary > 0) prefs.edit { putString(KEY_SALARY, KeystoreCrypto.encrypt(salary.toString())) }
    }

    fun expectedSalary(): Int? = prefs.getString(KEY_SALARY, null)?.let(KeystoreCrypto::decrypt)?.toIntOrNull()

    /** Ends the session on this device: tokens, personal data and the offline cache. */
    fun clear() {
        prefs.edit { clear() }
        cache.clear()
    }

    private companion object {
        const val KEY_ACCESS = "access"
        const val KEY_REFRESH = "refresh"
        const val KEY_SESSION = "session"
        const val KEY_DEVICE_KEY = "device_key"
        const val KEY_ONBOARDED = "onboarded"
        const val KEY_INTERESTS = "interests"
        const val KEY_INTEREST_NAMES = "interest_names"
        const val KEY_FULL_NAME = "full_name"
        const val KEY_SALARY = "expected_salary"
    }
}
