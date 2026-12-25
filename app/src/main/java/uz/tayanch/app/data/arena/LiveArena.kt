package uz.tayanch.app.data.arena

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.network.ApiRoutes
import uz.tayanch.app.data.network.NetworkModule.json
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.data.security.AppSignature

/**
 * The real battle over WebSocket (server: services/battle.py).
 *
 * The first message is a plain `hello` with this connection's session id. After it
 * every message, both ways, is an [ArenaFrame] whose HMAC covers the session id and
 * a strictly increasing seq, so forged, replayed or reordered frames are rejected.
 */
class LiveArena(
    private val client: HttpClient,
    private val repo: TayanchRepository,
) : Arena {

    override fun play(answers: ReceiveChannel<ArenaAnswer>): Flow<ArenaEvent> = channelFlow {
        // Explains a refusal in plain words and, through the 401 flow, makes sure the
        // access token presented in the handshake is fresh.
        repo.checkArenaEntry()

        client.webSocket(BuildConfig.API_BASE_URL.replaceFirst("http", "ws") + ApiRoutes.arenaSocket) {
            val hello = json.decodeFromString<ArenaMessage>((incoming.receive() as Frame.Text).readText())
            val session = checkNotNull(hello.session)

            val order = Mutex()   // seq must reach the server in the order it was taken
            var seq = 0
            suspend fun push(reply: ArenaReply) = order.withLock {
                val payload = json.encodeToString(reply)
                seq++
                send(json.encodeToString(ArenaFrame(seq, payload, AppSignature.signFrame(session, seq, payload))))
            }
            val sender = launch {
                launch { for (a in answers) push(ArenaReply("answer", a.round, a.optionId)) }
                // The server drops a player it has not heard from for 8 s.
                while (true) { delay(2000); push(ArenaReply("alive")) }
            }

            var seen = 0
            for (raw in incoming) {
                val frame = json.decodeFromString<ArenaFrame>((raw as? Frame.Text ?: continue).readText())
                check(frame.seq > seen && frame.sig == AppSignature.signFrame(session, frame.seq, frame.payload)) {
                    "Arena frame rejected"
                }
                seen = frame.seq
                val event = json.decodeFromString<ArenaMessage>(frame.payload).toEvent() ?: continue
                this@channelFlow.send(event)
                if (event is ArenaEvent.End || event is ArenaEvent.NoOpponent) break
            }
            sender.cancel()
        }
    }

    private fun ArenaMessage.toEvent(): ArenaEvent? = when (type) {
        "waiting" -> ArenaEvent.Waiting
        "no_opponent" -> ArenaEvent.NoOpponent
        "matched" -> ArenaEvent.Matched(checkNotNull(opponent), total)
        "round" -> ArenaEvent.Round(index, checkNotNull(question))
        "round_result" -> ArenaEvent.RoundResult(you_correct, opponent_correct, your_score, opponent_score)
        "end" -> ArenaEvent.End(
            winner = ArenaEvent.Winner.valueOf(winner),
            reason = ArenaEvent.Reason.valueOf(reason.uppercase()),
            myScore = your_score,
            opponentScore = opponent_score,
            timeDiffSec = time_diff_sec,
        )
        else -> null
    }
}

@Serializable
private data class ArenaFrame(val seq: Int, val payload: String, val sig: String)

@Serializable
private data class ArenaReply(val type: String, val round: Int? = null, val option: String? = null)

@Serializable
private data class ArenaMessage(
    val type: String,
    val session: String? = null,
    val opponent: OpponentDto? = null,
    val total: Int = 0,
    val index: Int = 0,
    val question: QuizQuestionDto? = null,
    val you_correct: Boolean = false,
    val opponent_correct: Boolean = false,
    val your_score: Int = 0,
    val opponent_score: Int = 0,
    val winner: String = "DRAW",
    val reason: String = "score",
    val time_diff_sec: Double = 0.0,
)
