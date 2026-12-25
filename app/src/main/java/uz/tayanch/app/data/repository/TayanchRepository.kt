package uz.tayanch.app.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.call.body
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uz.tayanch.app.data.dto.AssignmentSubmitRequest
import uz.tayanch.app.data.dto.PasswordResetConfirm
import uz.tayanch.app.data.dto.PasswordResetRequest
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.data.dto.AuthResponse
import uz.tayanch.app.data.dto.CareerHubDto
import uz.tayanch.app.data.dto.ContentDetailDto
import uz.tayanch.app.data.dto.InterestsResponse
import uz.tayanch.app.data.dto.InterviewSessionDto
import uz.tayanch.app.data.dto.LeaderboardResponse
import uz.tayanch.app.data.dto.LoginRequest
import uz.tayanch.app.data.dto.MajorsResponse
import uz.tayanch.app.data.dto.OnboardingRequest
import uz.tayanch.app.data.dto.OpponentDto
import uz.tayanch.app.data.dto.PublicKeyResponse
import uz.tayanch.app.data.dto.QuizGradeResponse
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.dto.QuizSubmitRequest
import uz.tayanch.app.data.dto.RefreshRequest
import uz.tayanch.app.data.dto.RegisterRequest
import uz.tayanch.app.data.dto.RoadmapResponse
import uz.tayanch.app.data.dto.SimpleStatusResponse
import uz.tayanch.app.data.dto.UserProfileDto
import uz.tayanch.app.data.dto.VacancyDto
import uz.tayanch.app.data.dto.VacancyListResponse
import uz.tayanch.app.data.network.ApiRoutes
import uz.tayanch.app.data.network.NetworkModule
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
    private val client: HttpClient = NetworkModule.mockClient(),
) {

    private fun interestCsv(): String = store.interestIds().joinToString(",")

    /** Pillar 7 — fetch the RSA public key used to seal the password field. */
    suspend fun getPublicKey(): PublicKeyResponse =
        client.get(ApiRoutes.publicKey).body()

    suspend fun register(req: RegisterRequest): AuthResponse =
        client.post(ApiRoutes.register) { setBody(req) }.body()

    suspend fun login(req: LoginRequest): AuthResponse =
        client.post(ApiRoutes.login) { setBody(req) }.body()

    /** Pillar 16 — manual refresh (the OkHttp Auth plugin also rotates on 401). */
    suspend fun refresh(req: RefreshRequest): AuthResponse =
        client.post(ApiRoutes.refresh) { setBody(req) }.body()

    suspend fun submitOnboarding(req: OnboardingRequest): SimpleStatusResponse =
        client.post(ApiRoutes.onboarding) { setBody(req) }.body()

    suspend fun getMajors(): MajorsResponse =
        client.get(ApiRoutes.majors).body()

    suspend fun getInterests(page: Int): InterestsResponse =
        client.get(ApiRoutes.interests) { parameter("page", page) }.body()

    suspend fun getProfile(): UserProfileDto =
        client.get(ApiRoutes.profile).body()

    suspend fun getLeaderboard(scope: String): LeaderboardResponse =
        client.get(ApiRoutes.leaderboard) { parameter("scope", scope) }.body()

    /** Roadmap for a single chosen interest (Home switches between selected ones). */
    suspend fun getRoadmap(interestId: String): RoadmapResponse =
        client.get(ApiRoutes.roadmap) { parameter("interest", interestId) }.body()

    suspend fun getCareerHub(): CareerHubDto =
        client.get(ApiRoutes.careerHub).body()

    suspend fun getContent(contentId: String): ContentDetailDto =
        client.get(ApiRoutes.content + contentId).body()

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

    suspend fun submitAssignment(req: AssignmentSubmitRequest): SimpleStatusResponse =
        client.post(ApiRoutes.assignmentSubmit) { setBody(req) }.body()

    suspend fun requestMockInterview(): SimpleStatusResponse =
        client.post(ApiRoutes.mockRequest).body()

    /** Status of the candidate's interview; carries the video token once accepted. */
    suspend fun getInterviewSession(): InterviewSessionDto =
        client.get(ApiRoutes.mockSession).body()

    /** Search and category filter run on the server. */
    suspend fun getVacancies(query: String, category: String): VacancyListResponse =
        client.get(ApiRoutes.vacancies) {
            if (query.isNotEmpty()) parameter("q", query)
            parameter("category", category)
        }.okBody()

    suspend fun getVacancy(id: String): VacancyDto =
        client.get(ApiRoutes.vacancy + id).body()

    /** The server attaches the stored resume; without one it refuses (409). */
    suspend fun applyVacancy(id: String): SimpleStatusResponse =
        client.post(ApiRoutes.vacancyApply) { setBody(mapOf("vacancy_id" to id)) }.okBody()

    // ------------------- Pillar 24: password reset by SMS -------------------

    suspend fun requestPasswordReset(phone: String): SimpleStatusResponse =
        client.post(ApiRoutes.passwordResetRequest) { setBody(PasswordResetRequest(phone)) }.okBody()

    suspend fun confirmPasswordReset(req: PasswordResetConfirm): SimpleStatusResponse =
        client.post(ApiRoutes.passwordResetConfirm) { setBody(req) }.okBody()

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
