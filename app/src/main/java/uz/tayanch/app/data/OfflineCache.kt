package uz.tayanch.app.data

import android.content.Context
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import uz.tayanch.app.data.security.KeystoreCrypto

/**
 * The last good server answers, kept for when the connection is lost.
 *
 * Every entry is one file of AES-256-GCM ciphertext (Keystore key, never leaves
 * the device); its name is a hash, so the directory listing says nothing either.
 * Logging out deletes all of it. Quizzes, applications and other actions are
 * never cached: they need the server's own answer. An [Outbox] keeps what it
 * has not delivered yet here as well.
 */
class OfflineCache(context: Context) {

    @Serializable
    private data class Entry(val key: String, val savedAt: Long, val body: String)

    class Saved(val body: String, val savedAt: Long)

    private val dir = File(context.noBackupFilesDir, "offline_cache")

    /** What is on screen from the cache right now: key -> when it was saved. */
    private val _stale = MutableStateFlow<Map<String, Long>>(emptyMap())
    val stale: StateFlow<Map<String, Long>> = _stale.asStateFlow()

    private val _refresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The user asked to load fresh data; screens that are open reload. */
    val refresh: SharedFlow<Unit> = _refresh.asSharedFlow()

    /** Changes on logout, so a late answer is not saved for the next account. */
    @Volatile
    var session = 0
        private set

    suspend fun save(key: String, body: String, session: Int) = withContext(Dispatchers.IO) {
        _stale.update { it - key }
        runCatching {
            val sealed = KeystoreCrypto.encrypt(
                Json.encodeToString(Entry(key, System.currentTimeMillis(), body)), KeystoreCrypto.CACHE_KEY,
            )
            synchronized(this@OfflineCache) {
                if (session != this@OfflineCache.session) return@withContext
                dir.mkdirs()
                val tmp = File(dir, "tmp")
                tmp.writeText(sealed)
                tmp.renameTo(file(key))
                dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_FILES).forEach { it.delete() }
            }
        }
        Unit   // a full disk or a lost key must not break an answer that did arrive
    }

    /** A saved answer to show instead of a fresh one; the offline strip appears with it. */
    suspend fun load(key: String): Saved? =
        read(key)?.also { saved -> _stale.update { it + (key to saved.savedAt) } }

    /** Null when there is nothing usable (never saved, damaged, or not ours). */
    suspend fun read(key: String): Saved? = withContext(Dispatchers.IO) {
        runCatching {
            Json.decodeFromString<Entry>(KeystoreCrypto.decrypt(file(key).readText(), KeystoreCrypto.CACHE_KEY))
        }.getOrNull()?.takeIf { it.key == key }?.let { Saved(it.body, it.savedAt) }
    }

    fun requestRefresh() {
        _stale.value = emptyMap()
        _refresh.tryEmit(Unit)
    }

    @Synchronized
    fun clear() {
        session++
        dir.deleteRecursively()
        _stale.value = emptyMap()
    }

    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(dir, hash.joinToString("") { "%02x".format(it) })
    }

    private companion object { const val MAX_FILES = 150 }
}
