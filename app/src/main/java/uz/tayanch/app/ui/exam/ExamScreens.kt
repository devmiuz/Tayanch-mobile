package uz.tayanch.app.ui.exam

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import uz.tayanch.app.R
import uz.tayanch.app.ui.security.findActivity
import uz.tayanch.app.ui.theme.TayanchControl

/** The rules come before the test: nobody loses XP for a rule they were not told. */
@Composable
fun ExamGate(onBack: () -> Unit, content: @Composable () -> Unit) {
    val activity = LocalView.current.context.findActivity()
    var started by rememberSaveable { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    var obstacle by remember { mutableStateOf<Breach?>(null) }

    DisposableEffect(Unit) {
        onDispose { activity?.takeIf { !it.isChangingConfigurations }?.let(ExamWatch::unpin) }
    }
    if (started) return content()

    if (asked && activity != null) {
        LaunchedEffect(Unit) {
            while (!ExamWatch.isPinned(activity)) delay(200)
            delay(500)                                   // Android's own animation
            started = true
        }
    }

    Page {
        Text(stringResource(R.string.exam_rules_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        listOf(R.string.exam_rule_leave, R.string.exam_rule_call, R.string.exam_rule_end, R.string.exam_rule_pin).forEach {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("•  ", style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
            }
        }
        obstacle?.let {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.exam_cannot_start, stringResource(it.text)),
                color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(
            shape = TayanchControl.Shape,
            onClick = {
                if (activity == null) return@Button
                obstacle = ExamWatch.breach(activity)
                when {
                    obstacle != null -> Unit
                    ExamWatch.askToPin(activity) -> asked = true      // declined? the button asks again
                    else -> started = true                            // cannot pin: only watched
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.exam_start)) }
        TextButton(onClick = onBack) { Text(stringResource(R.string.exam_later)) }
    }
}

@Composable
fun ExamEnded(breach: Breach, onFinish: () -> Unit) {
    Page {
        Text("⛔", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.exam_ended_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.exam_ended_reason, stringResource(breach.text)),
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.exam_ended_xp),
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(shape = TayanchControl.Shape, onClick = onFinish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_done)) }
    }
}

/** Quitting closes the questions that are left, so an answer cannot be looked up meanwhile. */
@Composable
fun QuitTestDialog(onQuit: () -> Unit, onStay: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        confirmButton = { TextButton(onClick = onStay) { Text(stringResource(R.string.exam_quit_stay)) } },
        dismissButton = { TextButton(onClick = onQuit) { Text(stringResource(R.string.btn_leave)) } },
        title = { Text(stringResource(R.string.exam_quit_title)) },
        text = {
            ExamWindow()
            Text(stringResource(R.string.exam_quit_body))
        },
    )
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(48.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}
