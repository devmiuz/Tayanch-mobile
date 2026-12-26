package uz.tayanch.app.ui.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.dto.ContentDetailDto
import uz.tayanch.app.data.dto.ContentType
import uz.tayanch.app.ui.components.MarkdownText
import uz.tayanch.app.ui.components.SecurityNote
import uz.tayanch.app.ui.components.StateContent
import uz.tayanch.app.ui.mvi.CollectEffects
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.preview.PreviewSamples
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme
import uz.tayanch.app.ui.theme.WarningAccent

private fun mmss(totalSec: Int): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
fun ContentScreen(
    contentId: String,
    onFinish: () -> Unit,
    vm: ContentViewModel = koinViewModel(),
) {
    val state = vm.collectState()
    val onIntent = vm::onIntent
    val load = { onIntent(ContentIntent.Load(contentId)) }
    LaunchedEffect(contentId) { load() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onIntent(ContentIntent.Visible(true)) }
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {      // turning the phone is not leaving the article
        if (activity?.isChangingConfigurations != true) onIntent(ContentIntent.Visible(false))
    }
    vm.CollectEffects { effect ->
        when (effect) {
            ContentEffect.Finish -> onFinish()
        }
    }

    StateContent(state.content, onRetry = load, longWaitText = stringResource(R.string.ai_writing_topic)) { content ->
        val close = { onIntent(ContentIntent.Close) }
        BackHandler(onBack = close)
        ContentScaffold(
            title = content.title,
            timerLabel = timerLabel(state),
            progress = state.progress,
            completed = state.completed,
            rewardXp = content.reward_xp,
            hint = if (state.isVideo) stringResource(R.string.content_watch_to_end)
            else stringResource(R.string.content_stay_focused, content.reward_xp),
            onBack = close,
            onFinish = close,
            onLeave = close,
        ) {
            if (state.isVideo) VideoBody(content, onIntent) else ReadingBody(content, onIntent)
        }
        if (state.showIdlePrompt) IdleDialog(onDismiss = { onIntent(ContentIntent.ImHere) })
        if (state.askLeave) {
            ForfeitDialog(
                onConfirm = { onIntent(ContentIntent.ConfirmLeave) },
                onDismiss = { onIntent(ContentIntent.Stay) },
            )
        }
    }
}

/** Reading counts down the focus time; a video shows the real clip's position and length. */
private fun timerLabel(state: ContentState): String = when {
    !state.isVideo -> "⏱ ${mmss(((state.targetMs - state.focusedMs).coerceAtLeast(0) / 1000).toInt())}"
    state.durationSec <= 0 -> "…"
    else -> "${mmss(state.positionSec.coerceAtMost(state.durationSec))} / ${mmss(state.durationSec)}"
}

/** Duration and position come from the YouTube player itself (HardenedWebView). */
@Composable
private fun VideoBody(content: ContentDetailDto, onIntent: (ContentIntent) -> Unit) {
    HardenedWebView(
        url = content.url.orEmpty(),
        modifier = Modifier.fillMaxSize(),
        onVideoProgress = { onIntent(ContentIntent.VideoProgress(it.positionSec, it.durationSec)) },
    )
}

/** A markdown article or an external page; every touch proves the reader is present (Pillar 22). */
@Composable
private fun ReadingBody(content: ContentDetailDto, onIntent: (ContentIntent) -> Unit) {
    val trackTouches = Modifier.pointerInput(onIntent) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial)
                onIntent(ContentIntent.Touched)
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(trackTouches)
    ) {
        if (content.type == ContentType.WEBLINK) {
            HardenedWebView(url = content.url.orEmpty(), modifier = Modifier.fillMaxSize())
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                SecurityNote(stringResource(R.string.content_presence_note))
                Spacer(Modifier.height(12.dp))
                MarkdownText(content.markdown.orEmpty())
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun IdleDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_im_here)) } },
        title = { Text(stringResource(R.string.dialog_still_there_title)) },
        text = { Text(stringResource(R.string.dialog_still_there_body)) },
    )
}

@Composable
private fun ForfeitDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    // Custom dialog (not AlertDialog): a plain surface with a yellowish warning
    // icon. Leaving forfeits XP, so the recommended "keep reading" is the primary
    // (filled) button and "exit" is the outlined secondary.
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = WarningAccent,
                    modifier = Modifier.size(40.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.dialog_forfeit_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.dialog_forfeit_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = onDismiss,
                    shape = TayanchControl.Shape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TayanchControl.Height),
                ) { Text(stringResource(R.string.btn_keep_reading)) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onConfirm,
                    shape = TayanchControl.Shape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TayanchControl.Height),
                ) { Text(stringResource(R.string.btn_leave)) }
            }
        }
    }
}

/** Shared chrome: header (title + timer + progress), a content slot, and the footer. */
@Composable
private fun ContentScaffold(
    modifier: Modifier = Modifier,
    title: String,
    timerLabel: String,
    progress: Float,
    completed: Boolean,
    rewardXp: Int,
    hint: String,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    onLeave: () -> Unit,
    body: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(top = 8.dp, bottom = 8.dp, end = 8.dp, start = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null
                        )
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (completed) "✓ done" else timerLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp)
                )
            }
        }

        Box(Modifier.weight(1f), content = body)

        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (completed) {
                    Button(
                        onClick = onFinish,
                        shape = TayanchControl.Shape,
                        modifier = Modifier.fillMaxWidth().height(TayanchControl.Height),
                    ) {
                        Text(stringResource(R.string.btn_finish_earn_xp, rewardXp))
                    }
                } else {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onLeave) { Text(stringResource(R.string.btn_leave_forfeit)) }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ContentScreenPreview() {
    TayanchTheme {
        ContentScaffold(
            title = PreviewSamples.markdownContent.title,
            timerLabel = "⏱ 12s",
            progress = 0.4f,
            completed = false,
            rewardXp = 20,
            hint = "Stay focused to earn XP",
            onBack = {}, onFinish = {}, onLeave = {},
        ) {
            MarkdownText(PreviewSamples.markdownContent.markdown.orEmpty())
        }
    }
}
