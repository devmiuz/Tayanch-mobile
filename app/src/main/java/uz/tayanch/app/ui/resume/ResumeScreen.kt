package uz.tayanch.app.ui.resume

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.dto.ResumeInfoDto
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeScreen(onBack: () -> Unit, vm: ResumeViewModel = koinViewModel()) {
    val state = vm.collectState()
    val onIntent = vm::onIntent
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onIntent(ResumeIntent.Upload(it)) }
    }
    val form = state.form
    val edit = { changed: ResumeForm -> onIntent(ResumeIntent.Edit(changed)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.resume_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    Button(shape = TayanchControl.Shape, onClick = { onIntent(ResumeIntent.Save) }, modifier = Modifier.fillMaxWidth()) {
                        if (state.saved) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  " + stringResource(R.string.resume_saved))
                        } else {
                            Text(stringResource(R.string.resume_save))
                        }
                    }
                }
            }
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PdfResumeCard(
                state = state,
                onPick = { picker.launch(arrayOf("application/pdf")) },
                onDelete = { onIntent(ResumeIntent.Delete) },
            )
            Field(stringResource(R.string.resume_full_name), form.fullName) { edit(form.copy(fullName = it)) }
            Field(stringResource(R.string.resume_headline), form.headline) { edit(form.copy(headline = it)) }
            Field(stringResource(R.string.resume_skills), form.skills) { edit(form.copy(skills = it)) }
            Field(stringResource(R.string.resume_experience), form.experience, single = false) { edit(form.copy(experience = it)) }
            Field(stringResource(R.string.resume_education), form.education, single = false) { edit(form.copy(education = it)) }
            Field(stringResource(R.string.resume_links), form.links) { edit(form.copy(links = it)) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Pillar 22 — upload / replace / delete the PDF that the server stores encrypted. */
@Composable
private fun PdfResumeCard(state: ResumeState, onPick: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.resume_pdf_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.resume_pdf_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val info = state.info
            if (info == null) {
                Text(stringResource(R.string.resume_pdf_none), style = MaterialTheme.typography.bodyMedium)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(info.filename, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.resume_pdf_info, formatSize(info.size), info.uploaded_at),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(shape = TayanchControl.Shape, onClick = onPick, enabled = !state.loading) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  " + stringResource(if (info == null) R.string.resume_pdf_upload else R.string.resume_pdf_replace))
                }
                if (info != null) {
                    TextButton(onClick = onDelete, enabled = !state.loading) {
                        Text(stringResource(R.string.resume_pdf_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (state.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = SuccessGreen, fontWeight = FontWeight.Bold) }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun formatSize(bytes: Int): String =
    if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1024f / 1024f) else "${(bytes + 1023) / 1024} KB"

@Composable
private fun Field(label: String, value: String, single: Boolean = true, onChange: (String) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(value = value, onValueChange = onChange, singleLine = single, modifier = Modifier.fillMaxWidth())
    }
}

@Preview(showBackground = true)
@Composable
private fun ResumeScreenPreview() {
    TayanchTheme { PdfResumeCard(ResumeState(info = ResumeInfoDto("Jasur_CV.pdf", "application/pdf", 245_000, "", "2026-12-13 18:40")), {}, {}) }
}
