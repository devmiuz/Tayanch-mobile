package uz.tayanch.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import okhttp3.Request
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.dto.ContentDetailDto
import uz.tayanch.app.data.dto.AuthResponse
import uz.tayanch.app.data.dto.DEV_AGORA_APP_ID
import uz.tayanch.app.data.dto.LoginEventDto
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.PublicKeyResponse
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.RefreshRequest
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.data.dto.SimpleStatusResponse
import uz.tayanch.app.data.dto.VacancyDto
import uz.tayanch.app.data.dto.VacancyListResponse
import uz.tayanch.app.data.mock.MockData
import uz.tayanch.app.data.security.AppSignature
import uz.tayanch.app.data.security.DeviceInfo
import uz.tayanch.app.data.security.DeviceKey
import uz.tayanch.app.data.security.SecureSessionStore
import uz.tayanch.app.data.security.SessionManager
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Builds the Ktor [HttpClient]. Two engines, one config shape:
 *
 *  - [mockClient]  — MockEngine serving the bundled JSON. The default
 *    (`USE_REAL_BACKEND=false`), so the app runs fully offline for a demo.
 *  - [realClient]  — OkHttp against the FastAPI backend, wired with every
 *    transport pillar: certificate pinning (18), the HMAC app-signature gate
 *    (13, secret from the NDK), and bearer auth with refresh-token rotation
 *    (16) that evicts the session on a single-session lock (15).
 *
 * [build] picks one based on BuildConfig. DTOs, repository and view-models are
 * identical for both.
 */
object NetworkModule {

    val json = Json {
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Longer than the server's own limit for the model (two attempts of 60 s). */
    private const val AI_WAIT_SEC = 130

    private val jsonHeaders =
        headersOf("Content-Type" to listOf(ContentType.Application.Json.toString()))

    /**
     * Server-side state authority (Pillar 9): the running XP total lives on the
     * "server", not the client. The client only submits proof-of-work.
     */
    private var serverTotalXp = 1180

    /** Mock "server" copy of the uploaded resume metadata (Pillar 22 demo). */
    private var mockResume: ResumeInfoDto? = null

    /** Vacancies applied to in this demo run. */
    private val mockApplied = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Mock "server" copy of the questions of the quizzes opened so far. */
    private val mockQuestions = java.util.concurrent.ConcurrentHashMap<String, QuizQuestionDto>()

    fun build(store: SecureSessionStore, sessions: SessionManager, device: DeviceInfo): HttpClient =
        if (BuildConfig.USE_REAL_BACKEND) realClient(store, sessions, device) else mockClient()

    // --------------------------- real backend --------------------------------

    private fun realClient(store: SecureSessionStore, sessions: SessionManager, device: DeviceInfo): HttpClient {
        // Pillar 18 — certificate pinning (+ Pillar 13 app-signature) live on the
        // OkHttp layer, where the request URL is fully resolved so the signed path
        // matches the server's `request.url.path` exactly.
        val pinner = CertificatePinner.Builder()
            .add(BuildConfig.PIN_HOST, BuildConfig.CERT_PIN_PRIMARY, BuildConfig.CERT_PIN_BACKUP)
            .build()
        val ok = OkHttpClient.Builder()
            .certificatePinner(pinner)
            .pingInterval(5, TimeUnit.SECONDS)   // Arena: notice a dead connection quickly
            .addInterceptor { chain ->
                // The first request for a roadmap or a topic waits while the AI writes it.
                val path = chain.request().url.encodedPath.removePrefix("/")
                val slow = path == ApiRoutes.roadmap || path == ApiRoutes.interests || path.startsWith(ApiRoutes.content)
                (if (slow) chain.withReadTimeout(AI_WAIT_SEC, TimeUnit.SECONDS) else chain).proceed(chain.request())
            }
            .addInterceptor { chain ->
                val req = chain.request()
                val resp = chain.proceed(signed(req, store, sessions, device))
                if (resp.header(AppSignature.HEADER_RETRY) == null || req.body?.isOneShot() == true) return@addInterceptor resp
                resp.headers.getDate("Date")?.let(AppSignature::syncClock)
                resp.close()
                chain.proceed(signed(req, store, sessions, device))
            }
            .build()

        return HttpClient(OkHttp) {
            engine { preconfigured = ok }
            install(ContentNegotiation) { json(json) }
            install(WebSockets)   // 1v1 Arena; the handshake goes through the same pinned OkHttp
            install(Auth) {
                bearer {
                    loadTokens {
                        val a = store.accessToken()
                        val r = store.refreshToken()
                        if (a != null && r != null) BearerTokens(a, r) else null
                    }
                    // Pillar 16 — on a 401, rotate via /auth/refresh. If the refresh
                    // itself is rejected (the session was replaced — Pillar 15), wipe
                    // the local session and signal the UI to bounce to the gateway.
                    refreshTokens {
                        // Null: the user signed out while this request was on its way.
                        val rt = store.refreshToken() ?: return@refreshTokens null
                        val resp = client.post(ApiRoutes.refresh) {
                            markAsRefreshTokenRequest()
                            contentType(ContentType.Application.Json)
                            setBody(RefreshRequest(rt))
                        }
                        if (store.refreshToken() != rt) {
                            null            // signed out, or into another account, in the meantime
                        } else if (resp.status.isSuccess()) {
                            val body = resp.body<AuthResponse>()
                            store.updateTokens(body.access_token, body.refresh_token)
                            BearerTokens(body.access_token, body.refresh_token)
                        } else {
                            sessions.invalidate(SessionManager.Reason.SESSION_REPLACED)
                            null
                        }
                    }
                    sendWithoutRequest { true }
                }
            }
            defaultRequest {
                url(BuildConfig.API_BASE_URL)
                contentType(ContentType.Application.Json)
            }
        }
    }

    /** Pillars 13 and 26 — signed by the app and by the key of this phone. */
    private fun signed(req: Request, store: SecureSessionStore, sessions: SessionManager, device: DeviceInfo): Request {
        val sig = AppSignature.sign(req.method, req.url.encodedPath)
        val target = req.url.encodedPath + (req.url.encodedQuery?.let { "?$it" } ?: "")
        val proof = try {
            store.deviceKey?.let { DeviceKey.sign(it, req.method, target, sig.timestamp, sig.nonce) }
        } catch (e: Exception) {
            // Never sent unsigned: the server would take the token for a stolen one.
            throw IOException("The device key is not available", e)
        }
        if (proof == null && store.isTiedToDevice()) {
            sessions.invalidate(SessionManager.Reason.REFRESH_FAILED)
            throw IOException("The device key is gone")
        }
        return req.newBuilder()
            .header(AppSignature.HEADER_TS, sig.timestamp)
            .header(AppSignature.HEADER_NONCE, sig.nonce)
            .header(AppSignature.HEADER_SIG, sig.signature)
            .header(DeviceInfo.HEADER_ID, device.id)
            .header("User-Agent", device.userAgent)
            .apply {
                if (proof != null) {
                    header(DeviceKey.HEADER_KEY, proof.key)
                    header(DeviceKey.HEADER_PROOF, proof.proof)
                }
            }
            .build()
    }

    // ------------------------------- mock ------------------------------------

    fun mockClient(): HttpClient = HttpClient(MockEngine) {
        install(ContentNegotiation) {
            json(json)
        }
        defaultRequest {
            url(ApiRoutes.base)
            contentType(ContentType.Application.Json)
        }
        engine {
            addHandler { request ->
                val path = request.url.encodedPath.removePrefix("/")
                val params = request.url.parameters
                when {
                    path == ApiRoutes.login ->
                        respond(authJson(onboarded = true), HttpStatusCode.OK, jsonHeaders)

                    // Offline demo: no code is sent, any code works except 000000.
                    path == ApiRoutes.registerCode ->
                        respond(statusJson("SENT", "Tasdiqlash kodi Telegramga yuborildi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.register ->
                        if (String(request.body.toByteArray()).contains("\"000000\"")) respond(detailJson("Kod noto'g'ri"), HttpStatusCode.BadRequest, jsonHeaders)
                        else respond(authJson(onboarded = false), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.logins ->
                        respond(json.encodeToString(listOf(LoginEventDto(
                            ip = "192.168.1.10", channel = "app", success = true, user_agent = "Tayanch (demo)", this_device = true,
                            created_at = "2026-12-26 09:00",
                        ))), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.logout ->
                        respond(statusJson("SIGNED_OUT", "Sessiya yopildi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.closeAccount ->
                        respond(statusJson("CLOSED", "Hisob o'chirildi"), HttpStatusCode.OK, jsonHeaders)

                    path.startsWith(ApiRoutes.content) && path.endsWith(ApiRoutes.readingSession) ->
                        respond(statusJson("SAVED", "Saqlandi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.alerts -> respond("[]", HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.quizReport ->
                        respond(statusJson("RECEIVED", "Shikoyat qabul qilindi. Rahmat!"), HttpStatusCode.OK, jsonHeaders)

                    // Pillar 7 — public key fetch (mock path uses plaintext, so this
                    // is a clearly-labelled placeholder never used to seal).
                    path == ApiRoutes.publicKey ->
                        respond(publicKeyJson(), HttpStatusCode.OK, jsonHeaders)

                    // Pillar 16 — refresh returns a fresh token pair on the same flow.
                    path == ApiRoutes.refresh ->
                        respond(authJson(onboarded = true), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.onboarding ->
                        respond(statusJson("OK", "Profil saqlandi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.majors ->
                        respond(MockData.majorsJson, HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.interests ->
                        respond(MockData.interestsCatalogJson, HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.profile ->
                        respond(MockData.userProfileJson, HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.leaderboard -> {
                        val global = params["scope"] == "global"
                        respond(
                            if (global) MockData.leaderboardGlobalJson else MockData.leaderboardJson,
                            HttpStatusCode.OK, jsonHeaders,
                        )
                    }

                    path == ApiRoutes.roadmap ->
                        respond(MockData.roadmapJson(params["interest"].orEmpty()), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.careerHub ->
                        respond(MockData.careerHubJson, HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.arenaDeck ->
                        respond(MockData.arenaDeckJson(interestList(params["interests"])), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.arenaFind ->
                        respond(opponentJson(), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.quizEnd ->        // the demo does not take the XP back
                        respond("""{"xp_lost":0,"new_total_xp":$serverTotalXp}""", HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.assignmentSubmit ->
                        respond(statusJson("PENDING", "Tekshiruv uchun yuborildi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.mockRequest ->
                        respond(statusJson("REQUESTED", "Tekshiruvchi vaqtingizni tasdiqlaydi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.mockSession ->   // no interviewer and no video service offline
                        respond("""{"status":"ACCEPTED","agora_app_id":"$DEV_AGORA_APP_ID"}""", HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.quizStart ->
                        mockQuestions[params["qid"].orEmpty()].let { q ->
                            if (q != null) respond(json.encodeToString(q), HttpStatusCode.OK, jsonHeaders)
                            else respond(detailJson("Savol topilmadi"), HttpStatusCode.NotFound, jsonHeaders)
                        }

                    path == ApiRoutes.quizGrade ->
                        respond(gradeJson(params["qid"], params["opts"], params["input"]), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.vacancyApply ->
                        if (mockResume == null) {
                            respond(detailJson("Ariza topshirish uchun avval rezyume yuklang"), HttpStatusCode.Conflict, jsonHeaders)
                        } else {
                            val sent = json.decodeFromString<Map<String, String>>(String(request.body.toByteArray()))
                            mockApplied += sent.getValue("vacancy_id")
                            respond(statusJson("APPLIED", "Arizangiz muvaffaqiyatli yuborildi"), HttpStatusCode.OK, jsonHeaders)
                        }

                    path == ApiRoutes.vacancies ->
                        respond(vacanciesJson(params["q"].orEmpty(), params["category"]), HttpStatusCode.OK, jsonHeaders)

                    path.startsWith(ApiRoutes.vacancy) -> {
                        val id = path.removePrefix(ApiRoutes.vacancy)
                        val body = MockData.vacancyDetails[id]
                        if (body != null) respond(json.encodeToString(withApplied(json.decodeFromString(body))), HttpStatusCode.OK, jsonHeaders)
                        else respond(statusJson("NOT_FOUND", "No vacancy $id"), HttpStatusCode.NotFound, jsonHeaders)
                    }

                    path.startsWith(ApiRoutes.content) -> {
                        val id = path.removePrefix(ApiRoutes.content)
                        // The global quiz is assembled from the selected interests.
                        if (id == "quiz-global") {
                            respond(withoutQuestions(MockData.globalQuizJson(interestList(params["interests"]))), HttpStatusCode.OK, jsonHeaders)
                        } else {
                            val body = MockData.contentDetails[id]
                            if (body != null) respond(withoutQuestions(body), HttpStatusCode.OK, jsonHeaders)
                            else respond(statusJson("NOT_FOUND", "No content for $id"), HttpStatusCode.NotFound, jsonHeaders)
                        }
                    }

                    // Pillar 24 — offline demo of the reset. No code is sent here;
                    // any 6-digit code is accepted except 000000 (shows the error path).
                    path == ApiRoutes.passwordResetRequest ->
                        respond(statusJson("SENT", "Agar raqam ro'yxatdan o'tgan bo'lsa, unga Telegram orqali tasdiqlash kodi yuborildi"), HttpStatusCode.OK, jsonHeaders)

                    path == ApiRoutes.passwordResetConfirm -> {
                        val body = String(request.body.toByteArray())
                        if (body.contains("\"000000\"")) respond(detailJson("Kod noto'g'ri"), HttpStatusCode.BadRequest, jsonHeaders)
                        else respond(statusJson("RESET", "Parol yangilandi. Yangi parol bilan kiring"), HttpStatusCode.OK, jsonHeaders)
                    }

                    // Pillar 22 — resume upload/info/delete against an in-memory copy.
                    path == ApiRoutes.resumeInfo -> {
                        val r = mockResume
                        if (r == null) respond(detailJson("Rezyume yuklanmagan"), HttpStatusCode.NotFound, jsonHeaders)
                        else respond(json.encodeToString(r), HttpStatusCode.OK, jsonHeaders)
                    }

                    path == ApiRoutes.resume && request.method == HttpMethod.Delete -> {
                        mockResume = null
                        respond(statusJson("DELETED", "Rezyume o'chirildi"), HttpStatusCode.OK, jsonHeaders)
                    }

                    path == ApiRoutes.resume && request.method == HttpMethod.Post -> {
                        val raw = request.body.toByteArray()
                        val text = String(raw, Charsets.ISO_8859_1)
                        val start = text.indexOf("%PDF-")
                        if (start < 0) {
                            respond(detailJson("Faqat PDF formatidagi rezyume qabul qilinadi"), HttpStatusCode.UnsupportedMediaType, jsonHeaders)
                        } else {
                            val name = Regex("filename=\"([^\"]*)\"").find(text)?.groupValues?.get(1) ?: "rezyume.pdf"
                            val info = ResumeInfoDto(
                                filename = name, content_type = "application/pdf",
                                size = raw.size - start, sha256 = "mock",
                                uploaded_at = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date()),
                            )
                            mockResume = info
                            respond(json.encodeToString(info), HttpStatusCode.OK, jsonHeaders)
                        }
                    }

                    else -> respond(
                        statusJson("NOT_FOUND", "Unhandled route: /$path"),
                        HttpStatusCode.NotFound, jsonHeaders,
                    )
                }
            }
        }
    }

    /** Like the server: a quiz goes out with ids only, its questions wait for quizStart. */
    private fun withoutQuestions(body: String): String {
        val content = json.decodeFromString<ContentDetailDto>(body)
        content.questions.associateByTo(mockQuestions) { it.id }
        return json.encodeToString(content.copy(question_ids = content.questions.map { it.id }, questions = emptyList()))
    }

    private fun withApplied(v: VacancyDto): VacancyDto =
        if (v.id in mockApplied) v.copy(is_applied = true, application_status = "PENDING") else v

    /** Same search rules as the server. */
    private fun vacanciesJson(query: String, category: String?): String {
        val all = json.decodeFromString<VacancyListResponse>(MockData.vacancyListJson)
        return json.encodeToString(all.copy(vacancies = all.vacancies.filter { v ->
            (category == null || category == all.categories.first() || v.category == category) &&
                (listOf(v.title, v.company) + v.tags).any { it.contains(query, ignoreCase = true) }
        }.map(::withApplied)))
    }

    /** Parse the `?interests=a,b` query param into a clean id list. */
    private fun interestList(csv: String?): List<String> =
        csv.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    private fun authJson(onboarded: Boolean): String = json.encodeToString(
        AuthResponse(
            access_token = "mock.access.${System.nanoTime()}",
            refresh_token = "mock.refresh.${System.nanoTime()}",
            session_id = "sess-${System.nanoTime()}",
            onboarded = onboarded,
        ),
    )

    private fun publicKeyJson(): String = json.encodeToString(
        PublicKeyResponse(public_key = "MOCK-NO-RSA", key_id = "mock"),
    )

    /** FastAPI-shaped error body: {"detail": "..."} */
    private fun detailJson(detail: String): String =
        json.encodeToString(kotlinx.serialization.json.JsonObject(mapOf("detail" to kotlinx.serialization.json.JsonPrimitive(detail))))

    private fun statusJson(status: String, message: String): String =
        json.encodeToString(SimpleStatusResponse(status, message))

    private fun opponentJson(): String =
        json.encodeToString(OpponentDto(name = "Timur B. (demo)", level = "Middle", rank = 2))

    /**
     * The grader. It reads ONLY the submitted answer + the hidden [MockData
     * .answerKey] (server-side); the client never received the key. This is the
     * crux of Zero-Trust grading (Pillar 3).
     */
    private fun gradeJson(qid: String?, opts: String?, input: String?): String {
        val spec = MockData.answerKey[qid]
            ?: return statusJson("BAD_REQUEST", "Unknown question")
        val chosen = opts.orEmpty().split(",").filter { it.isNotBlank() }.toSet()
        val typedAnswer = input.orEmpty().trim().lowercase()

        val correct = when {
            spec.correctInputs.isNotEmpty() -> typedAnswer in spec.correctInputs
            else -> chosen == spec.correctOptionIds
        }
        if (correct) serverTotalXp += spec.xp

        return json.encodeToString(
            QuizGradeResponse(
                question_id = qid!!,
                is_correct = correct,
                correct_option_ids = spec.correctOptionIds.toList(),
                explanation = spec.explanation,
                xp_earned = if (correct) spec.xp else 0,
                new_total_xp = serverTotalXp,
            ),
        )
    }
}
