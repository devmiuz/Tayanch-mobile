package uz.tayanch.app.data

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import uz.tayanch.app.data.repository.ApiException
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.KeystoreCrypto
import uz.tayanch.app.data.security.SecureSessionStore

/**
 * Pillar 16 — signing out ends the session on the server too, so its tokens are dead
 * and not merely forgotten.
 *
 * The user never waits for it. Without a connection the token is kept, encrypted, only
 * until the server has been told: WorkManager does that as soon as there is a network,
 * even when the app has been closed or the phone restarted since.
 */
class SignOutSender(
    private val context: Context,
    private val repo: TayanchRepository,
    private val store: SecureSessionStore,
) {
    private val prefs = context.getSharedPreferences("tayanch_signed_out", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /** Erases the session here and ends it on the server. Does nothing without a session. */
    fun signOut() {
        val token = runCatching { store.refreshToken() }.getOrNull()
        forget()
        if (token == null) return
        prefs.edit { putString(UUID.randomUUID().toString(), KeystoreCrypto.encrypt(token)) }
        WorkManager.getInstance(context).enqueueUniqueWork(
            "sign-out",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<SignOutWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
        scope.launch { deliver() }      // right now if possible; the work above is for when it is not
    }

    /** Only here: the server has ended the session already. */
    fun forget() {
        store.clear()
        repo.forgetTokens()
    }

    /** True when nothing is left to send. */
    suspend fun deliver(): Boolean = lock.withLock {
        prefs.all.map { (id, sealed) ->
            val done = try {
                repo.signOut(KeystoreCrypto.decrypt(sealed as String))
                true
            } catch (e: IOException) {
                false
            } catch (e: ApiException) {
                e.status != 429 && e.status < 500
            } catch (e: java.security.GeneralSecurityException) {
                true                    // the key is gone, and the token with it
            }
            if (done) prefs.edit { remove(id) }
            done
        }.all { it }
    }
}

class SignOutWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val sender: SignOutSender by inject()
    override suspend fun doWork(): Result = if (sender.deliver()) Result.success() else Result.retry()
}
