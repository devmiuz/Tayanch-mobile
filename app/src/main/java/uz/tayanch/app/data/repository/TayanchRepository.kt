package uz.tayanch.app.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.auth.AuthCircuitBreaker
import io.ktor.client.plugins.auth.authProviders
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import java.io.IOException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uz.tayanch.app.BuildConfig
import uz.tayanch.app.data.OfflineCache
import uz.tayanch.app.data.dto.AlertAnswer
import uz.tayanch.app.data.dto.AssignmentSubmitRequest
import uz.tayanch.app.data.dto.AuthResponse
import uz.tayanch.app.data.dto.CareerHubDto
import uz.tayanch.app.data.dto.CloseAccountRequest
import uz.tayanch.app.data.dto.ContentDetailDto
import uz.tayanch.app.data.dto.ContentType
import uz.tayanch.app.data.dto.InterestsResponse
import uz.tayanch.app.data.dto.InterviewSessionDto
import uz.tayanch.app.data.dto.LeaderboardResponse
import uz.tayanch.app.data.dto.LoginEventDto
import uz.tayanch.app.data.dto.LoginRequest
import uz.tayanch.app.data.dto.LogoutRequest
import uz.tayanch.app.data.dto.MajorsResponse
import uz.tayanch.app.data.dto.OnboardingRequest
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.PasswordResetConfirm
import uz.tayanch.app.data.dto.PhoneRequest
import uz.tayanch.app.data.dto.PublicKeyResponse
import uz.tayanch.app.data.dto.QuestionReportRequest
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.dto.ReadingSessionRequest
import uz.tayanch.app.data.dto.RefreshRequest
import uz.tayanch.app.data.dto.RegisterRequest
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.data.dto.RoadmapResponse
import uz.tayanch.app.data.dto.SecurityAlertDto
import uz.tayanch.app.data.dto.SimpleStatusResponse
import uz.tayanch.app.data.dto.TestEndRequest
import uz.tayanch.app.data.dto.TestEndResponse
import uz.tayanch.app.data.dto.UserProfileDto
import uz.tayanch.app.data.dto.VacancyDto
import uz.tayanch.app.data.dto.VacancyListResponse
import uz.tayanch.app.data.network.ApiRoutes
import uz.tayanch.app.data.network.NetworkModule
import uz.tayanch.app.data.security.CryptoTransit
import uz.tayanch.app.data.security.SecureSessionStore

/**
 * A non-2xx answer from the server. [message] carries the server's own
 * user-facing text (FastAPI `detail`) when it sent one.
 */
class ApiException(val status: Int, message: String?) : Exception(message)

/**
 * The single gateway between UI/view-models and the network. Every call is a
 * normal suspend function; callers wrap them in runCatching. Because the client
 * is injectable, this same class works untouched against MockEngine or a real
 * server.
 */
class TayanchRepository(
    private val store: SecureSessionStore,
    private val cache: OfflineCache,
    private val client: HttpClient = NetworkModule.mockClient(),
) {

    /** Emits when the user wants the screens to load fresh data (offline strip). */
    val refresh: SharedFlow<Unit> get() = cache.refresh

    /**
     * A read that survives a lost connection: the answer is saved, and when the
     * server cannot be reached the last saved one is returned instead. An answer
     * the server did give (401, 404, 503…) is never replaced, and neither is a TLS
     * failure: a forged certificate must not look like "offline" (Pillar 18).
     */
    private suspend inline fun <reified T> cached(key: String, keep: (T) -> Boolean = { true }, call: () -> T): T {
        val session = cache.session
        val fresh = try {
            call()
        } catch (e: IOException) {
            if (e is SSLException) throw e
            val saved = cache.load(key) ?: throw e
            return NetworkModule.json.decodeFromString(saved.body)
        }
        if (keep(fresh)) cache.save(key, NetworkModule.json.encodeToString(fresh), session)
        return fresh
    }

    /** For messages whose sender does not wait: the screen that sent them is already closing. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun sendAndForget(call: suspend () -> Unit) {
        background.launch { runCatching { call() } }
    }

    private fun interestCsv(): String = store.interestIds().joinToString(",")

    /** For requests made before signing in: no token, and a 401 means a wrong password,
     *  not an expired session. */
    private fun HttpRequestBuilder.withoutSession() = attributes.put(AuthCircuitBreaker, Unit)

    /** Ktor keeps the tokens in memory. Without this, requests after signing in to
     *  another account would still be sent in the name of the previous one. */
    fun forgetTokens() =
        client.authProviders.filterIsInstance<BearerAuthProvider>().forEach { it.clearToken() }

    /** Pillar 7 — fetch the RSA public key used to seal the password field. */
    suspend fun getPublicKey(): PublicKeyResponse =
        client.get(ApiRoutes.publicKey) { withoutSession() }.body()

    /** Step 1 of registration: the server texts a code to the number. */
    suspend fun requestRegisterCode(phone: String): SimpleStatusResponse =
        client.post(ApiRoutes.registerCode) { withoutSession(); setBody(PhoneRequest(phone)) }.okBody()

    suspend fun register(req: RegisterRequest): AuthResponse =
        client.post(ApiRoutes.register) { withoutSession(); setBody(req) }.okBody<AuthResponse>().also { forgetTokens() }

    suspend fun login(req: LoginRequest): AuthResponse =
        client.post(ApiRoutes.login) { withoutSession(); setBody(req) }.okBody<AuthResponse>().also { forgetTokens() }

    /** Pillar 16 — manual refresh (the OkHttp Auth plugin also rotates on 401). */
    suspend fun refresh(req: RefreshRequest): AuthResponse =
        client.post(ApiRoutes.refresh) { setBody(req) }.body()

    suspend fun submitOnboarding(req: OnboardingRequest): SimpleStatusResponse =
        client.post(ApiRoutes.onboarding) { setBody(req) }.body()

    suspend fun getMajors(): MajorsResponse =
        client.get(ApiRoutes.majors).body()

    /** Interests for the major being picked; a major new to the server gets an AI-made list. */
    suspend fun getInterests(page: Int, major: String): InterestsResponse =
        client.get(ApiRoutes.interests) {
            parameter("page", page)
            parameter("major", major)
        }.okBody()

    suspend fun getProfile(): UserProfileDto =
        cached("profile") { client.get(ApiRoutes.profile).okBody() }

    suspend fun getLeaderboard(scope: String): LeaderboardResponse =
        cached("leaderboard/$scope") { client.get(ApiRoutes.leaderboard) { parameter("scope", scope) }.okBody() }

    /** Roadmap for a single chosen interest (Home switches between selected ones). */
    suspend fun getRoadmap(interestId: String): RoadmapResponse =
        cached("roadmap/$interestId") { client.get(ApiRoutes.roadmap) { parameter("interest", interestId) }.okBody() }

    suspend fun getCareerHub(): CareerHubDto =
        cached("career") { client.get(ApiRoutes.careerHub).okBody() }

    /** Articles, videos and flashcards stay readable offline; a quiz needs the server's clock and key. */
    suspend fun getContent(contentId: String): ContentDetailDto =
        cached("content/$contentId", keep = { it.type != ContentType.QUIZ }) {
            client.get(ApiRoutes.content + contentId).okBody()
        }

    /** Global quiz assembled from the user's selected interests. */
    suspend fun getGlobalQuiz(): ContentDetailDto =
        client.get(ApiRoutes.content + "quiz-global") { parameter("interests", interestCsv()) }.body()

    /** Offline demo only: the real server sends questions one by one, inside the battle. */
    suspend fun getDemoBattleDeck(): ContentDetailDto =
        client.get(ApiRoutes.arenaDeck) { parameter("interests", interestCsv()) }.body()

    /** Offline demo only: the real server pairs live players over the WebSocket. */
    suspend fun findDemoOpponent(): OpponentDto =
        client.post(ApiRoutes.arenaFind).body()

    /** May I enter the Arena? Throws the server's own explanation when not. */
    suspend fun checkArenaEntry(): SimpleStatusResponse =
        client.post(ApiRoutes.arenaFind).okBody()

    /** Pillar 4 — reveals one question; the server's clock for it starts here. */
    suspend fun startQuestion(questionId: String): QuizQuestionDto =
        client.post(ApiRoutes.quizStart) { parameter("qid", questionId) }.okBody()

    /** Submits only the user's choice; the server grades it (Pillar 3). */
    suspend fun gradeQuestion(submit: QuizSubmitRequest): QuizGradeResponse =
        client.get(ApiRoutes.quizGrade) {
            parameter("qid", submit.question_id)
            parameter("opts", submit.selected_option_ids.joinToString(","))
            parameter("input", submit.input_answer ?: "")
        }.okBody()

    /** Pillar 9 — the test was broken off; the server closes it and takes the XP. */
    suspend fun endTest(end: TestEndRequest): TestEndResponse =
        client.post(ApiRoutes.quizEnd) { setBody(end) }.okBody()

    suspend fun submitAssignment(req: AssignmentSubmitRequest): SimpleStatusResponse =
        client.post(ApiRoutes.assignmentSubmit) { setBody(req) }.okBody()

    suspend fun requestMockInterview(): SimpleStatusResponse =
        client.post(ApiRoutes.mockRequest).body()

    /** Status of the candidate's interview; carries the video token once accepted. */
    suspend fun getInterviewSession(): InterviewSessionDto =
        client.get(ApiRoutes.mockSession).body()

    /** Search and category filter run on the server. */
    suspend fun getVacancies(query: String, category: String): VacancyListResponse =
        cached("vacancies/$category/$query", keep = { query.isEmpty() }) {
            client.get(ApiRoutes.vacancies) {
                if (query.isNotEmpty()) parameter("q", query)
                parameter("category", category)
            }.okBody()
        }

    suspend fun getVacancy(id: String): VacancyDto =
        cached("vacancy/$id") { client.get(ApiRoutes.vacancy + id).okBody() }

    /** The server attaches the stored resume; without one it refuses (409). */
    suspend fun applyVacancy(id: String): SimpleStatusResponse =
        client.post(ApiRoutes.vacancyApply) { setBody(mapOf("vacancy_id" to id)) }.okBody()

    // ------------------- Pillar 24: password reset by code -------------------

    suspend fun requestPasswordReset(phone: String): SimpleStatusResponse =
        client.post(ApiRoutes.passwordResetRequest) { withoutSession(); setBody(PhoneRequest(phone)) }.okBody()

    suspend fun confirmPasswordReset(req: PasswordResetConfirm): SimpleStatusResponse =
        client.post(ApiRoutes.passwordResetConfirm) { withoutSession(); setBody(req) }.okBody()

    /** Ends the session on the server: both of its tokens stop working. Called by [SignOutSender]. */
    suspend fun signOut(token: String): SimpleStatusResponse =
        client.post(ApiRoutes.logout) { withoutSession(); setBody(LogoutRequest(token)) }.okBody()

    /** Pillar 28 — closes the account; the server ends its session together with it. */
    suspend fun closeAccount(password: CharArray): SimpleStatusResponse {
        val (sealed, enc) = sealPassword(password)
        return client.post(ApiRoutes.closeAccount) { setBody(CloseAccountRequest(sealed, enc)) }.okBody()
    }

    /** Pillar 7 — the password as it goes on the wire, and how it is sealed; the offline mock has no key. */
    suspend fun sealPassword(pw: CharArray): Pair<String, String?> =
        if (BuildConfig.USE_REAL_BACKEND) {
            val key = getPublicKey()
            CryptoTransit.seal(pw, key.public_key, key.key_id) to CryptoTransit.ALG
        } else {
            String(pw) to null
        }

    /** Proof-of-Presence figures for the reader's own profile (Pillar 22). */
    fun reportReading(contentId: String, session: ReadingSessionRequest) = sendAndForget {
        client.post(ApiRoutes.content + contentId + ApiRoutes.readingSession) { setBody(session) }
    }

    // ------------------- Pillar 30: account security -------------------

    suspend fun getLogins(): List<LoginEventDto> = client.get(ApiRoutes.logins).okBody()

    /** Sign-ins from a new device. The server asks only a device used before them. */
    suspend fun getAlerts(): List<SecurityAlertDto> = client.get(ApiRoutes.alerts).okBody()

    suspend fun answerAlert(id: String, mine: Boolean): SimpleStatusResponse =
        client.post(ApiRoutes.alert + id) { setBody(AlertAnswer(mine)) }.okBody()

    suspend fun reportQuestion(questionId: String, reason: String): SimpleStatusResponse =
        client.post(ApiRoutes.quizReport) { setBody(QuestionReportRequest(questionId, reason)) }.okBody()

    // ------------------- Pillar 22: encrypted PDF resume -------------------

    /** Null when no resume has been uploaded yet (HTTP 404). */
    suspend fun getResumeInfo(): ResumeInfoDto? {
        val resp = client.get(ApiRoutes.resumeInfo)
        return if (resp.status == HttpStatusCode.NotFound) null else resp.okBody()
    }

    /** Multipart upload; the server re-validates and stores it AES-256-GCM encrypted. */
    suspend fun uploadResume(fileName: String, pdf: ByteArray): ResumeInfoDto =
        client.submitFormWithBinaryData(
            url = ApiRoutes.resume,
            formData = formData {
                append("file", pdf, Headers.build {
                    append(HttpHeaders.ContentType, "application/pdf")
                    append(HttpHeaders.ContentDisposition, "filename=\"${fileName.replace("\"", "")}\"")
                })
            },
        ).okBody()

    suspend fun deleteResume(): SimpleStatusResponse =
        client.delete(ApiRoutes.resume).okBody()

    /** Decode a 2xx body, or turn the server's `detail` into an [ApiException]. */
    private suspend inline fun <reified T> HttpResponse.okBody(): T {
        if (status.isSuccess()) return body()
        val detail = runCatching {
            NetworkModule.json.parseToJsonElement(bodyAsText()).jsonObject["detail"]?.jsonPrimitive?.content
        }.getOrNull()
        throw ApiException(status.value, detail)
    }
}
