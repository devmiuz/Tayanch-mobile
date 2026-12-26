package uz.tayanch.app.ui.battle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.arena.ArenaEvent.Winner
import uz.tayanch.app.ui.components.ErrorBox
import uz.tayanch.app.ui.components.SecurityNote
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.exam.ExamEnded
import uz.tayanch.app.ui.exam.ExamGate
import uz.tayanch.app.ui.exam.ExamGuard
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.preview.PreviewSamples
import uz.tayanch.app.ui.security.SecureScreenEffect
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun BattleScreen(
    onFinish: () -> Unit,
    vm: BattleViewModel = koinViewModel(),
) {
    SecureScreenEffect()
    ExamGate(onBack = onFinish) { Battle(onFinish, vm) }
}

@Composable
private fun Battle(onFinish: () -> Unit, vm: BattleViewModel) {
    val state = vm.collectState()
    LaunchedEffect(Unit) { vm.onIntent(BattleIntent.Search) }

    ExamGuard(active = state.load !is UiState.Error && !state.isComplete && state.ended == null) { vm.onIntent(BattleIntent.Broken(it)) }

    state.ended?.let { return ExamEnded(it, onFinish) }
    when (val load = state.load) {
        is UiState.Loading -> Searching()
        is UiState.Error -> ErrorBox(load.message, onRetry = { vm.onIntent(BattleIntent.Search) })
        is UiState.Success -> if (state.isComplete) BattleResult(state, onFinish) else BattleRound(state, vm::onIntent)
    }
}

@Composable
private fun Searching() {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.battle_searching), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.battle_handshake_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BattleRound(state: BattleState, onIntent: (BattleIntent) -> Unit) {
    val question = state.question ?: return
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
        ScoreHeader(state)
        Spacer(Modifier.height(10.dp))
        SecurityNote(stringResource(R.string.battle_security_note))

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
            Text(stringResource(R.string.battle_round, state.index + 1, state.total), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(question.text, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            question.options.forEach { option ->
                val isSelected = state.selected == option.id
                val bg = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable(enabled = !state.inResult && !state.answered) { onIntent(BattleIntent.Choose(option.id)) },
                ) {
                    Text(option.text, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (state.inResult) {
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResultChip(stringResource(R.string.battle_you), state.lastMyCorrect == true)
                    ResultChip(state.opponent?.name.orEmpty(), state.lastOppCorrect)
                }
            }
        }

        Surface(shadowElevation = 8.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                // The server moves both players on, so there is no "next" button.
                Button(shape = TayanchControl.Shape, onClick = { onIntent(BattleIntent.Submit) }, enabled = state.selected != null && !state.answered && !state.inResult, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(
                            when {
                                state.inResult -> R.string.battle_moving_on
                                state.answered -> R.string.battle_waiting_opponent
                                else -> R.string.btn_lock_answer
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreHeader(state: BattleState) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(stringResource(R.string.battle_you), style = MaterialTheme.typography.labelMedium)
                Text("${state.myScore}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (state.inResult) "—" else "⏱ ${state.remaining}s", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.battle_vs), style = MaterialTheme.typography.labelSmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(state.opponent?.name.orEmpty(), style = MaterialTheme.typography.labelMedium)
                Text("${state.oppScore}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResultChip(name: String, correct: Boolean) {
    val color = if (correct) SuccessGreen else MaterialTheme.colorScheme.error
    Surface(color = color.copy(alpha = 0.15f), shape = RoundedCornerShape(8.dp)) {
        Text(
            stringResource(if (correct) R.string.battle_correct else R.string.battle_wrong, name),
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun BattleResult(state: BattleState, onFinish: () -> Unit) {
    val title = when (state.winner) {
        Winner.YOU -> stringResource(R.string.battle_victory)
        Winner.OPPONENT -> stringResource(R.string.battle_defeat)
        else -> stringResource(R.string.battle_draw)
    }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("${state.myScore} – ${state.oppScore}", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(state.resultDetail, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(shape = TayanchControl.Shape, onClick = onFinish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_back_career)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun BattleScreenPreview() {
    TayanchTheme {
        BattleRound(
            state = BattleState(
                question = PreviewSamples.quizQuestion, opponent = PreviewSamples.opponent,
                index = 1, total = 5, myScore = 30, oppScore = 15, remaining = 12, selected = "C",
            ),
            onIntent = {},
        )
    }
}
