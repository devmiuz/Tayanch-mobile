package uz.tayanch.app.ui.auth

import uz.tayanch.app.ui.theme.TayanchControl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import org.koin.androidx.compose.koinViewModel
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import uz.tayanch.app.R
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OtpScreen(onBack: () -> Unit, onDone: () -> Unit, vm: PasswordResetViewModel = koinViewModel()) {
    val s = vm.state
    OtpContent(
        state = s,
        canSend = vm.canSend,
        canConfirm = vm.canConfirm,
        onPhone = vm::onPhone,
        onCode = vm::onCode,
        onPassword = vm::onPassword,
        onSend = vm::sendCode,
        onConfirm = vm::confirm,
        onBack = onBack,
        onDone = onDone,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OtpContent(
    state: PasswordResetUiState,
    canSend: Boolean,
    canConfirm: Boolean,
    onPhone: (String) -> Unit,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSend: () -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.otp_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().imePadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.done) {
                Text(stringResource(R.string.otp_done), style = MaterialTheme.typography.titleMedium, color = SuccessGreen, fontWeight = FontWeight.Bold)
                state.info?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                Button(shape = TayanchControl.Shape, onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.otp_back_to_login))
                }
                return@Column
            }

            Text(stringResource(R.string.otp_subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

            OutlinedTextField(
                value = state.phone,
                onValueChange = onPhone,
                label = { Text(stringResource(R.string.field_phone)) },
                singleLine = true,
                enabled = !state.codeSent,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )

            if (!state.codeSent) {
                Button(shape = TayanchControl.Shape, onClick = onSend, enabled = canSend, modifier = Modifier.fillMaxWidth()) {
                    if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.otp_send_code))
                }
            } else {
                Text(stringResource(R.string.otp_sent, state.phone), style = MaterialTheme.typography.labelMedium, color = SuccessGreen, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = state.code,
                    onValueChange = onCode,
                    label = { Text(stringResource(R.string.otp_code)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.newPassword,
                    onValueChange = onPassword,
                    label = { Text(stringResource(R.string.otp_new_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Button(shape = TayanchControl.Shape, onClick = onConfirm, enabled = canConfirm, modifier = Modifier.fillMaxWidth()) {
                    if (state.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.otp_reset))
                }
                TextButton(onClick = onSend, enabled = canSend, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (state.resendIn > 0) stringResource(R.string.otp_resend_in, state.resendIn)
                        else stringResource(R.string.otp_resend),
                    )
                }
            }

            state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun OtpScreenPreview() {
    TayanchTheme {
        OtpContent(
            state = PasswordResetUiState(phone = "+998901234567", codeSent = true, resendIn = 42),
            canSend = false, canConfirm = false,
            onPhone = {}, onCode = {}, onPassword = {}, onSend = {}, onConfirm = {}, onBack = {}, onDone = {},
        )
    }
}
