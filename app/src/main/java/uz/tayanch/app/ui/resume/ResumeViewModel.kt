package uz.tayanch.app.ui.resume

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.data.repository.TayanchRepository
import uz.tayanch.app.ui.mvi.MviViewModel

data class ResumeForm(
    val fullName: String = "Jasur Abdullaev",
    val headline: String = "Junior Android dasturchi · Kiberxavfsizlik",
    val skills: String = "Kotlin, Jetpack Compose, OWASP, Git",
    val experience: String = "Tayanch — Mobil dasturchi (amaliyot), 2025",
    val education: String = "Xalqaro Islom Akademiyasi — Kiberxavfsizlik, 2020–2024",
    val links: String = "github.com/jasur · linkedin.com/in/jasur",
)

data class ResumeState(
    val info: ResumeInfoDto? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val form: ResumeForm = ResumeForm(),
    val saved: Boolean = false,
)

sealed interface ResumeIntent {
    data class Upload(val uri: Uri) : ResumeIntent
    data object Delete : ResumeIntent
    data class Edit(val form: ResumeForm) : ResumeIntent
    data object Save : ResumeIntent
}

/**
 * Pillar 22 — the candidate's PDF resume.
 *
 * The file is picked with the system document picker (no storage permission),
 * checked on the device (size ceiling and the "%PDF-" magic number, so an obvious
 * wrong file never leaves the phone) and uploaded as multipart. The server checks
 * everything again, rejects PDFs with active content and stores the file
 * AES-256-GCM encrypted; the app only ever receives its metadata back.
 */
class ResumeViewModel(
    private val repo: TayanchRepository,
    private val res: ResourceProvider,
    private val context: Context,
) : MviViewModel<ResumeState, ResumeIntent, Nothing>(ResumeState(loading = true)) {

    init { refresh() }

    override fun onIntent(intent: ResumeIntent) {
        when (intent) {
            is ResumeIntent.Upload -> upload(intent.uri)
            ResumeIntent.Delete -> delete()
            is ResumeIntent.Edit -> reduce { copy(form = intent.form, saved = false) }
            ResumeIntent.Save -> reduce { copy(saved = true) }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            runCatching { repo.getResumeInfo() }.fold(
                onSuccess = { info -> reduce { copy(info = info, loading = false) } },
                onFailure = ::showError,
            )
        }
    }

    private fun upload(uri: Uri) {
        if (current.loading) return
        reduce { copy(loading = true, error = null, message = null) }
        viewModelScope.launch {
            val result = runCatching {
                val (name, bytes) = withContext(Dispatchers.IO) { read(uri) }
                if (bytes.size > MAX_BYTES) throw IllegalArgumentException(res.string(R.string.resume_pdf_too_big))
                if (!bytes.startsWith(PDF_MAGIC)) throw IllegalArgumentException(res.string(R.string.resume_pdf_not_pdf))
                repo.uploadResume(name, bytes)
            }
            result.fold(
                onSuccess = { info ->
                    reduce { copy(info = info, loading = false, message = res.string(R.string.resume_pdf_uploaded)) }
                },
                onFailure = ::showError,
            )
        }
    }

    private fun delete() {
        if (current.loading) return
        reduce { copy(loading = true, error = null, message = null) }
        viewModelScope.launch {
            runCatching { repo.deleteResume() }.fold(
                onSuccess = { reply -> reduce { copy(info = null, loading = false, message = reply.message) } },
                onFailure = ::showError,
            )
        }
    }

    private fun showError(e: Throwable) =
        reduce { copy(loading = false, error = res.error(e, R.string.error_request_failed)) }

    /** Reads at most MAX_BYTES + 1 bytes, so a huge file is rejected without loading it all. */
    private fun read(uri: Uri): Pair<String, ByteArray> {
        val cr = context.contentResolver
        val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "rezyume.pdf"
        val bytes = cr.openInputStream(uri)?.use { input ->
            val buf = ByteArray(MAX_BYTES + 1)
            var n = 0
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            buf.copyOf(n)
        } ?: throw IllegalStateException(res.string(R.string.error_request_failed))
        return name to bytes
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private companion object {
        const val MAX_BYTES = 5 * 1024 * 1024
        val PDF_MAGIC = "%PDF-".toByteArray()
    }
}
