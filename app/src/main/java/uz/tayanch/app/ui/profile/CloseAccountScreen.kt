package uz.tayanch.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun CloseAccountScreen(onBack: () -> Unit, onClosed: () -> Unit, vm: CloseAccountViewModel = koinViewModel()) {
    val state = vm.collectState()
    // Nothing to go back to: the session is over.
    BackHandler(enabled = state.done || state.sending) { if (state.done) onClosed() }
    CloseAccountContent(state, vm::onIntent, onBack, onClosed)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloseAccountContent(
    state: CloseAccountState,
    onIntent: (CloseAccountIntent) -> Unit,
    onBack: () -> Unit,
    onClosed: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.close_account_title)) },
                navigationIcon = {
                    if (!state.done) {
                        IconButton(onClick = onBack, enabled = !state.sending) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    }
                },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.done) {
                Text(stringResource(R.string.close_account_done), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.close_account_done_body), style = MaterialTheme.typography.bodyMedium)
                Button(shape = TayanchControl.Shape, onClick = onClosed, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.otp_back_to_login))
                }
                return@Column
            }

            Text(stringResource(R.string.close_account_warning), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            for (text in listOf(R.string.close_account_now, R.string.close_account_later, R.string.close_account_kept)) {
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = state.password,
                onValueChange = { onIntent(CloseAccountIntent.Password(it)) },
                label = { Text(stringResource(R.string.close_account_password)) },
                singleLine = true,
                enabled = !state.sending,
                isError = state.error != null,
                supportingText = state.error?.let { { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                shape = TayanchControl.Shape,
                onClick = { onIntent(CloseAccountIntent.Confirm) },
                enabled = state.canSend,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.close_account_confirm))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CloseAccountPreview() {
    TayanchTheme { CloseAccountContent(CloseAccountState(password = "parol"), {}, {}, {}) }
}
