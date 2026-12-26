package uz.tayanch.app.data

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.dto.TestEndRequest
import uz.tayanch.app.data.dto.TestEndResponse
import uz.tayanch.app.data.repository.ApiException
import uz.tayanch.app.data.repository.TayanchRepository

/**
 * Pillar 5 — messages that must not be lost with the connection, the page or the app.
 *
 * Each is written to the encrypted [OfflineCache] first and then sent until the server
 * takes it; whatever is left when the app closes goes out at the next start. The server
 * recognises a repeated message, so sending twice changes nothing. Signing out drops
 * what was not sent.
 */
abstract class Outbox<T : Any, R>(
    private val cache: OfflineCache,
    private val file: String,
    item: KSerializer<T>,
) {
    protected abstract fun idOf(message: T): String
    protected abstract suspend fun post(message: T): R

    private val format = MapSerializer(String.serializer(), item)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileLock = Mutex()

    /** Keyed by session too, so the next account never waits for this one's message. */
    private val sending = ConcurrentHashMap<Pair<Int, String>, Deferred<R>>()

    private val _waiting = MutableStateFlow<Set<String>>(emptySet())
    /** Ids of the messages that cannot get through right now. */
    val waiting: StateFlow<Set<String>> = _waiting.asStateFlow()

    /** A message already on its way stays the one that counts. */
    fun send(message: T): Deferred<R> {
        val session = cache.session
        val id = idOf(message)
        val key = session to id
        val job = sending.computeIfAbsent(key) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    deliver(message, id, session)
                } finally {
                    _waiting.update { it - id }
                    sending.remove(key)
                }
            }
        }
        job.start()
        return job
    }

    /** Sends what the last run of the app could not. */
    fun resume() {
        scope.launch { fileLock.withLock { saved() }.values.forEach { send(it) } }
    }

    private suspend fun deliver(message: T, id: String, session: Int): R {
        edit(session) { it + (id to message) }
        var tries = 0
        while (true) {
            if (session != cache.session) throw CancellationException("signed out")
            try {
                return post(message).also { edit(session) { it - id } }
            } catch (e: IOException) {
                if (e is SSLException) throw e      // a forged certificate is not "offline"
            } catch (e: ApiException) {
                if (e.status != 429 && e.status < 500) {
                    edit(session) { it - id }
                    throw e
                }
            }
            _waiting.update { it + id }
            delay(if (tries++ < FAST_TRIES) FAST_MS else SLOW_MS)
        }
    }

    private suspend fun edit(session: Int, change: (Map<String, T>) -> Map<String, T>) =
        fileLock.withLock { cache.save(file, Json.encodeToString(format, change(saved())), session) }

    private suspend fun saved(): Map<String, T> =
        cache.read(file)?.let { runCatching { Json.decodeFromString(format, it.body) }.getOrNull() }.orEmpty()

    private companion object {
        /** Often while the question may still be open, rarely after that. */
        const val FAST_MS = 1_500L
        const val FAST_TRIES = 60
        const val SLOW_MS = 15_000L
    }
}

/** Quiz answers. A late one earns nothing; a repeated one gets the verdict of the first. */
class AnswerSender(private val repo: TayanchRepository, cache: OfflineCache) :
    Outbox<QuizSubmitRequest, QuizGradeResponse>(cache, "unsent_answers", QuizSubmitRequest.serializer()) {
    override fun idOf(message: QuizSubmitRequest) = message.question_id
    override suspend fun post(message: QuizSubmitRequest) = repo.gradeQuestion(message)
}

/** Pillar 9 — tests that were broken off. Going offline first does not save their XP. */
class TestEndSender(private val repo: TayanchRepository, cache: OfflineCache) :
    Outbox<TestEndRequest, TestEndResponse>(cache, "unsent_test_ends", TestEndRequest.serializer()) {
    override fun idOf(message: TestEndRequest) = message.id
    override suspend fun post(message: TestEndRequest) = repo.endTest(message)
}
