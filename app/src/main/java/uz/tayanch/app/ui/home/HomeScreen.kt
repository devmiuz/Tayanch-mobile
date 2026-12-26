package uz.tayanch.app.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.Interests
import uz.tayanch.app.data.dto.ContentNodeDto
import uz.tayanch.app.data.dto.ContentType
import uz.tayanch.app.data.dto.LevelDto
import uz.tayanch.app.data.dto.RoadmapResponse
import uz.tayanch.app.data.dto.TopicDto
import uz.tayanch.app.ui.components.SecurityNote
import uz.tayanch.app.ui.components.StateContent
import uz.tayanch.app.ui.mvi.CollectEffects
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.preview.PreviewSamples
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenContent: (String) -> Unit,
    onOpenFlashcard: (String) -> Unit,
    onOpenQuiz: (String) -> Unit,
    vm: HomeViewModel = koinViewModel(),
) {
    val state = vm.collectState()
    val context = LocalContext.current
    val shareSheet = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onIntent(HomeIntent.AssignmentShared)
    }
    vm.CollectEffects { effect ->
        when (effect) {
            is HomeEffect.OpenShareSheet -> shareSheet.launch(AssignmentShare.chooser(context, effect.pdf))
        }
    }

    StateContent(
        state.roadmap,
        Modifier
            .padding(contentPadding)
            .fillMaxSize(),
        onRetry = { vm.onIntent(HomeIntent.Retry) },
        longWaitText = stringResource(R.string.ai_building_roadmap),
    ) { roadmap ->
        HomeContent(state, roadmap, vm::onIntent, contentPadding, onOpenContent, onOpenFlashcard, onOpenQuiz)
    }
    if (state.showNextSteps) NextStepsDialog(onDismiss = { vm.onIntent(HomeIntent.DismissNextSteps) })
}

@Composable
private fun HomeContent(
    state: HomeState,
    roadmap: RoadmapResponse,
    onIntent: (HomeIntent) -> Unit,
    contentPadding: PaddingValues,
    onOpenContent: (String) -> Unit,
    onOpenFlashcard: (String) -> Unit,
    onOpenQuiz: (String) -> Unit,
) {
    val openNode: (ContentNodeDto) -> Unit = { node ->
        if (!node.is_locked) {
            when (node.type) {
                ContentType.FLASHCARD -> onOpenFlashcard(node.content_id)
                ContentType.QUIZ -> onOpenQuiz(node.content_id)
                else -> onOpenContent(node.content_id)
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .padding(contentPadding)
            .fillMaxSize()
    ) {
        // Interest switcher — only when the user picked more than one (each shows
        // its own roadmap). Pillar: shared screens follow the selected interests.
        if (state.interests.size > 1) {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    state.interests.forEach { interest ->
                        FilterChip(
                            selected = interest.id == state.activeInterestId,
                            onClick = { onIntent(HomeIntent.SelectInterest(interest.id)) },
                            label = { Text("${interest.emoji} ${interest.name}".trim()) },
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(
                                    alpha = 0.16f
                                ),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
            }
        }

        item {
            Column {
                Text(
                    stringResource(R.string.home_roadmap_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val origin = when (roadmap.source) {
                    RoadmapResponse.AI -> R.string.roadmap_by_ai
                    RoadmapResponse.SAMPLE -> R.string.roadmap_sample
                    else -> null
                }
                if (origin != null) {
                    Text(
                        stringResource(origin),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                SecurityNote(stringResource(R.string.home_security_note))
            }
        }

        roadmap.levels.forEach { level ->
            item { LevelHeader(level) }
            items(level.topics) { topic -> TopicCard(topic, allTypes = roadmap.source != RoadmapResponse.AI, onNode = openNode) }
            item {
                LevelAssignmentCard(
                    level = level,
                    loading = state.preparingLevelId == level.level_id,
                    onShare = { onIntent(HomeIntent.ShareAssignment(level)) },
                )
            }
        }

        item { Spacer(Modifier.height(88.dp)) } // clearance for the FAB
    }
}

@Composable
private fun LevelHeader(level: LevelDto) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            color = if (level.is_unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(
                alpha = 0.08f
            ),
            shape = RoundedCornerShape(6.dp),
        ) {
            Text(
                level.rank_label.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = if (level.is_unlocked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(level.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (!level.is_unlocked) {
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Filled.Lock,
                contentDescription = stringResource(R.string.locked),
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TopicCard(topic: TopicDto, allTypes: Boolean, onNode: (ContentNodeDto) -> Unit) {
    // Flat, borderless, shadowless container: it only groups the nodes via a
    // soft fill — no outline, no elevation — so it never out-weights them.
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(topic.title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            // Always show the full 5-type row, even for topics the user hasn't
            // reached: any type the topic doesn't (yet) include renders as a
            // locked placeholder so every row reads consistently. An AI-made topic
            // never has a link or a video, so nothing is held back there.
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NODE_TYPE_ORDER.forEach { type ->
                    val found = topic.contents.firstOrNull { it.type == type }
                    if (found == null && !allTypes) return@forEach
                    val node = found
                        ?: ContentNodeDto(
                            content_id = "",
                            type = type,
                            title = "",
                            reward_xp = 0,
                            is_completed = false,
                            is_locked = true,
                        )
                    ContentNode(node, onNode)
                }
            }
        }
    }
}

@Composable
private fun ContentNode(node: ContentNodeDto, onNode: (ContentNodeDto) -> Unit) {
    val icon = iconFor(node.type)
    // Emphasis goes to what to learn NEXT: available = inviting green, completed
    // recedes to neutral (+ a green check), locked is faded.
    val circleColor = when {
        node.is_locked -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
        node.is_completed -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    }
    val tint = when {
        node.is_locked -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        node.is_completed -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
    val labelColor = when {
        node.is_locked -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        node.is_completed -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
        Box(contentAlignment = Alignment.TopEnd) {
            Surface(
                shape = CircleShape,
                color = circleColor,
                modifier = Modifier
                    .size(48.dp)
                    .clickable(enabled = !node.is_locked) { onNode(node) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // Locked slots still show their content-type icon (greyed via
                    // `tint`) so users can preview what the topic will contain.
                    Icon(
                        icon,
                        contentDescription = node.type,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (node.is_completed) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = SuccessGreen,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            stringResource(labelResFor(node.type)),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = labelColor,
        )
    }
}

@Composable
private fun LevelAssignmentCard(level: LevelDto, loading: Boolean, onShare: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.level_assignment_boss),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                level.assignment.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(12.dp))
            if (!level.is_unlocked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.level_unlock_xp, level.required_xp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                OutlinedButton(
                    enabled = !loading,
                    shape = TayanchControl.Shape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TayanchControl.Height),
                    onClick = onShare,
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("  " + stringResource(R.string.btn_get_task_pdf))
                    }
                }
            }
        }
    }
}

@Composable
private fun NextStepsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.got_it)) } },
        title = { Text(stringResource(R.string.dialog_next_steps_title)) },
        text = { Text(stringResource(R.string.dialog_next_steps_body)) },
    )
}

/** Canonical content-type order every topic row renders (read · web · video · cards · test). */
private val NODE_TYPE_ORDER = listOf(
    ContentType.MARKDOWN,
    ContentType.WEBLINK,
    ContentType.VIDEO,
    ContentType.FLASHCARD,
    ContentType.QUIZ,
)

private fun iconFor(type: String): ImageVector = when (type) {
    ContentType.MARKDOWN -> Icons.Filled.Article
    ContentType.WEBLINK -> Icons.Filled.Language
    ContentType.VIDEO -> Icons.Filled.PlayCircle
    ContentType.FLASHCARD -> Icons.Filled.Style
    else -> Icons.Filled.Quiz
}

@StringRes
private fun labelResFor(type: String): Int = when (type) {
    ContentType.MARKDOWN -> R.string.node_read
    ContentType.WEBLINK -> R.string.node_web
    ContentType.VIDEO -> R.string.node_video
    ContentType.FLASHCARD -> R.string.node_cards
    else -> R.string.node_quiz
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    TayanchTheme {
        HomeContent(
            state = HomeState(Interests.resolve(emptyList())),
            roadmap = PreviewSamples.roadmap,
            onIntent = {},
            contentPadding = PaddingValues(0.dp),
            onOpenContent = {},
            onOpenFlashcard = {},
            onOpenQuiz = {},
        )
    }
}
