package uz.tayanch.app.ui.resume

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.tayanch.app.R
import uz.tayanch.app.core.ResourceProvider
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.data.repository.TayanchRepository

data class ResumeUiState(
    val info: ResumeInfoDto? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val error: String? = null,
)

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
) : ViewModel() {

    var state by mutableStateOf(ResumeUiState(loading = true))
        private set

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            state = runCatching { repo.getResumeInfo() }.fold(
                onSuccess = { ResumeUiState(info = it) },
                onFailure = { ResumeUiState(error = it.message ?: res.string(R.string.error_request_failed)) },
            )
        }
    }

    fun upload(uri: Uri) {
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        viewModelScope.launch {
            val result = runCatching {
                val (name, bytes) = withContext(Dispatchers.IO) { read(uri) }
                if (bytes.size > MAX_BYTES) throw IllegalArgumentException(res.string(R.string.resume_pdf_too_big))
                if (!bytes.startsWith(PDF_MAGIC)) throw IllegalArgumentException(res.string(R.string.resume_pdf_not_pdf))
                repo.uploadResume(name, bytes)
            }
            state = result.fold(
                onSuccess = { ResumeUiState(info = it, message = res.string(R.string.resume_pdf_uploaded)) },
                onFailure = { state.copy(loading = false, error = it.message ?: res.string(R.string.error_request_failed)) },
            )
        }
    }

    fun delete() {
        if (state.loading) return
        state = state.copy(loading = true, error = null, message = null)
        viewModelScope.launch {
            state = runCatching { repo.deleteResume() }.fold(
                onSuccess = { ResumeUiState(info = null, message = it.message) },
                onFailure = { state.copy(loading = false, error = it.message ?: res.string(R.string.error_request_failed)) },
            )
        }
    }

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
