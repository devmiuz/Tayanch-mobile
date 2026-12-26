package uz.tayanch.app.ui.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.data.dto.LoginEventDto
import uz.tayanch.app.data.dto.SecurityAlertDto
import uz.tayanch.app.ui.components.StateContent
import uz.tayanch.app.ui.components.UiState
import uz.tayanch.app.ui.mvi.CollectEffects
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun SignInsScreen(onBack: () -> Unit, vm: SignInsViewModel = koinViewModel()) {
    SignInsContent(vm.collectState(), vm::onIntent, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignInsContent(state: SignInsState, onIntent: (SignInsIntent) -> Unit, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.signins_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
            )
        },
    ) { inner ->
        StateContent(state.events, Modifier.padding(inner).fillMaxSize(), onRetry = { onIntent(SignInsIntent.Retry) }) { events ->
            LazyColumn(
                Modifier.padding(inner).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.signins_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(events) { SignInRow(it) }
            }
        }
    }
}

@Composable
private fun SignInRow(event: LoginEventDto) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(event.titleRes()),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (event.success || event.channel != "app") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                if (event.this_device) {
                    Text(
                        stringResource(R.string.signins_this_device),
                        style = MaterialTheme.typography.labelMedium,
                        color = SuccessGreen,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(deviceName(event.user_agent), style = MaterialTheme.typography.bodyMedium)
            Text(
                localTime(event.created_at) + " · " + event.ip,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun LoginEventDto.titleRes(): Int = when {
    channel == "register" -> if (success) R.string.signins_registered else R.string.signins_code
    channel == "delete" -> R.string.signins_code
    channel == "reset" -> if (success) R.string.signins_reset else R.string.signins_code
    success -> R.string.signins_ok
    else -> R.string.signins_failed
}

/** Pillar 30 — "was this you?". Has no way to dismiss it: the answer matters. */
@Composable
fun DeviceAlert(onResetPassword: () -> Unit, vm: DeviceAlertViewModel = koinViewModel()) {
    val state = vm.collectState()
    vm.CollectEffects { effect ->
        when (effect) {
            DeviceAlertEffect.ResetPassword -> onResetPassword()
        }
    }
    state.alerts.firstOrNull()?.let { DeviceAlertDialog(it, state, vm::onIntent) }
}

@Composable
private fun DeviceAlertDialog(alert: SecurityAlertDto, state: DeviceAlertState, onIntent: (DeviceAlertIntent) -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.alert_device_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(deviceName(alert.device), fontWeight = FontWeight.Bold)
                Text(localTime(alert.created_at) + " · " + alert.ip)
                Text(stringResource(R.string.alert_device_body))
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onIntent(DeviceAlertIntent.Answer(mine = true)) }, enabled = !state.sending) {
                Text(stringResource(R.string.alert_device_mine))
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DeviceAlertIntent.Answer(mine = false)) }, enabled = !state.sending) {
                Text(stringResource(R.string.alert_device_not_mine), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

/** "Tayanch/1.0 (Samsung SM-A546E; Android 16)" → "Samsung SM-A546E; Android 16" */
private fun deviceName(userAgent: String): String =
    userAgent.substringAfter('(', userAgent).substringBefore(')').ifBlank { "—" }

/** The server sends UTC. */
private fun localTime(utc: String): String = runCatching {
    val parsed = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(utc)!!
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(parsed)
}.getOrDefault(utc)

@Preview(showBackground = true)
@Composable
private fun SignInsScreenPreview() {
    TayanchTheme {
        SignInsContent(
            SignInsState(UiState.Success(listOf(
                LoginEventDto("213.230.1.7", "app", true, "Tayanch/1.0 (Samsung SM-A546E; Android 16)", true, "2026-12-26 09:00"),
                LoginEventDto("95.214.3.1", "app", false, "Tayanch/1.0 (Xiaomi 14; Android 15)", false, "2026-12-25 21:14"),
            ))),
            onIntent = {}, onBack = {},
        )
    }
}
