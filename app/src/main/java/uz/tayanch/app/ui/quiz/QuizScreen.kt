package uz.tayanch.app.ui.quiz

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.dto.QuestionType
import uz.tayanch.app.data.dto.QuizQuestionDto
import uz.tayanch.app.data.security.InputSanitizer
import uz.tayanch.app.ui.components.CodeBlock
import uz.tayanch.app.ui.components.SecurityNote
import uz.tayanch.app.ui.components.StateContent
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.exam.ExamEnded
import uz.tayanch.app.ui.exam.ExamGate
import uz.tayanch.app.ui.exam.ExamGuard
import uz.tayanch.app.ui.exam.ExamWindow
import uz.tayanch.app.ui.exam.QuitTestDialog
import uz.tayanch.app.ui.mvi.CollectEffects
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.preview.PreviewSamples
import uz.tayanch.app.ui.security.SecureScreenEffect
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun QuizScreen(
    contentId: String,
    onFinish: () -> Unit,
    vm: QuizViewModel = koinViewModel(),
) {
    // Pillar 2 + 20: block screenshots and overlay/auto-clicker attacks here.
    SecureScreenEffect()
    ExamGate(onBack = onFinish) { QuizTest(contentId, onFinish, vm) }
}

@Composable
private fun QuizTest(contentId: String, onFinish: () -> Unit, vm: QuizViewModel) {
    val state = vm.collectState()
    val load = { vm.onIntent(QuizIntent.Load(contentId)) }
    LaunchedEffect(contentId) { load() }
    vm.CollectEffects { if (it == QuizEffect.Closed) onFinish() }

    // Without a question on the screen (no connection) the user may open the settings.
    ExamGuard(active = state.running && state.load !is UiState.Error) { vm.onIntent(QuizIntent.Broken(it)) }
    BackHandler(enabled = state.running) { vm.onIntent(QuizIntent.Back) }

    state.ended?.let { return ExamEnded(it, onFinish) }
    StateContent(state.load, onRetry = load, longWaitText = stringResource(R.string.ai_writing_topic)) {
        if (state.isComplete) QuizComplete(state, onFinish)
        else QuizQuestionContent(state, vm::onIntent, onBack = { vm.onIntent(QuizIntent.Back) })
    }
    state.report?.let { ReportSheet(it, vm::onIntent) }
    if (state.askQuit) QuitTestDialog(onQuit = { vm.onIntent(QuizIntent.Quit) }, onStay = { vm.onIntent(QuizIntent.Stay) })
}

@Composable
private fun QuizQuestionContent(
    state: QuizState,
    onIntent: (QuizIntent) -> Unit,
    onBack: () -> Unit,
) {
    val question = state.question ?: return
    val reviewing = state.phase as? QuizPhase.Reviewing
    Column(Modifier.fillMaxSize()) {
        Surface(shadowElevation = 2.dp) {
            Column(Modifier.statusBarsPadding().padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
                    Text(state.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("${state.index + 1}/${state.total}", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.size(10.dp))
                    Text(
                        if (reviewing != null) "—" else "⏱ ${state.remaining}s",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (state.remaining <= 5 && reviewing == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                LinearProgressIndicator(
                    progress = { (state.index + 1f) / state.total },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            SecurityNote(stringResource(R.string.quiz_security_note))
            Spacer(Modifier.height(12.dp))
            Text(question.text, style = MaterialTheme.typography.titleMedium)
            if (question.code != null) {
                Spacer(Modifier.height(10.dp))
                CodeBlock(code = question.code, language = question.language)
            }
            Spacer(Modifier.height(16.dp))

            when (question.type) {
                QuestionType.INPUT -> InputAnswer(state.inputAnswer, reviewing != null || state.grading) { onIntent(QuizIntent.Input(it)) }
                else -> OptionList(question, state.selectedOptions, reviewing) { onIntent(QuizIntent.ToggleOption(it)) }
            }

            if (reviewing != null) {
                Spacer(Modifier.height(16.dp))
                ReviewBanner(reviewing)
            } else if (state.waitingForNetwork) {
                Spacer(Modifier.height(16.dp))
                Banner(
                    stringResource(if (state.remaining > 0) R.string.quiz_waiting_network else R.string.quiz_waiting_late),
                    MaterialTheme.colorScheme.tertiary,
                )
            }
        }

        Surface(shadowElevation = 8.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
                if (reviewing == null) {
                    Button(shape = TayanchControl.Shape, 
                        onClick = { onIntent(QuizIntent.Submit) },
                        enabled = state.canSubmit && !state.grading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.grading) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                        else Text(stringResource(R.string.btn_submit_answer))
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = { onIntent(QuizIntent.OpenReport) }) {
                            Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + stringResource(R.string.btn_report))
                        }
                        Button(shape = TayanchControl.Shape, onClick = { onIntent(QuizIntent.Next) }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(if (state.isLast) R.string.btn_finish else R.string.btn_next))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionList(q: QuizQuestionDto, selectedOptions: Set<String>, reviewing: QuizPhase.Reviewing?, onToggle: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        q.options.forEach { option ->
            val selected = option.id in selectedOptions
            val correctIds = reviewing?.grade?.correct_option_ids.orEmpty()
            val bg = when {
                reviewing == null -> if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                option.id in correctIds -> Color(0xFFC6F6D5)
                selected -> Color(0xFFFED7D7)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            Surface(
                color = bg,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = reviewing == null) { onToggle(option.id) },
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (selected || option.id in (reviewing?.grade?.correct_option_ids.orEmpty())) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(10.dp))
                    Text(option.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (q.type == QuestionType.MULTI) {
            Text(stringResource(R.string.quiz_select_all), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InputAnswer(inputAnswer: String, reviewing: Boolean, onSetInput: (String) -> Unit) {
    OutlinedTextField(
        value = inputAnswer,
        onValueChange = onSetInput,
        label = { Text(stringResource(R.string.quiz_input_label)) },
        enabled = !reviewing,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (InputSanitizer.looksMalicious(inputAnswer)) {
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.quiz_injection_warning),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ReviewBanner(reviewing: QuizPhase.Reviewing) {
    val grade = reviewing.grade
    val (label, color) = when {
        reviewing.error != null -> reviewing.error to MaterialTheme.colorScheme.error
        grade?.timed_out == true -> stringResource(R.string.quiz_timed_out) to MaterialTheme.colorScheme.error
        grade?.is_correct == true -> stringResource(R.string.quiz_correct, grade.xp_earned) to SuccessGreen
        else -> stringResource(R.string.quiz_incorrect) to MaterialTheme.colorScheme.error
    }
    Banner(label, color, grade?.explanation)
}

@Composable
private fun Banner(label: String, color: Color, body: String? = null) {
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(label, color = color, fontWeight = FontWeight.Bold)
            if (body != null) {
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportSheet(step: ReportStep, onIntent: (QuizIntent) -> Unit) {
    val close = { onIntent(QuizIntent.CloseReport) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState()) {
        ExamWindow()
        ReportForm(step, onSend = { onIntent(QuizIntent.SendReport(it)) }, onClose = close)
    }
}

@Composable
private fun ReportForm(step: ReportStep, onSend: (String) -> Unit, onClose: () -> Unit) {
    val flags = listOf(
        stringResource(R.string.report_flag_wrong_key),
        stringResource(R.string.report_flag_poorly_worded),
        stringResource(R.string.report_flag_typo),
    )

    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp)) {
        Text(stringResource(R.string.report_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.report_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            flags.forEach { flag ->
                AssistChip(onClick = { onSend(flag) }, enabled = step == ReportStep.CHOOSING || step == ReportStep.FAILED, label = { Text(flag) })
            }
        }
        Spacer(Modifier.height(16.dp))
        when (step) {
            ReportStep.CHOOSING -> Unit
            ReportStep.UPLOADING -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp))
                Spacer(Modifier.size(10.dp))
                Text(stringResource(R.string.report_uploading))
            }
            ReportStep.SENT -> Text(stringResource(R.string.report_sent), color = SuccessGreen)
            ReportStep.FAILED -> Text(stringResource(R.string.error_request_failed), color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(16.dp))
        Button(shape = TayanchControl.Shape, onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.close)) }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun QuizComplete(state: QuizState, onFinish: () -> Unit) {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("🏁", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.quiz_complete), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.quiz_score, state.correctCount, state.total), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.xp_plus, state.totalXpEarned), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
        Button(shape = TayanchControl.Shape, onClick = onFinish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_done)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun QuizScreenPreview() {
    TayanchTheme {
        QuizQuestionContent(
            state = QuizState(
                question = PreviewSamples.quizQuestion, title = "Autentifikatsiya testi",
                total = 4, remaining = 18, selectedOptions = setOf("C"),
            ),
            onIntent = {},
            onBack = {},
        )
    }
}
