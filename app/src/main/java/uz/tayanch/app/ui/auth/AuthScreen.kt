package uz.tayanch.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import org.koin.androidx.compose.koinViewModel
import uz.tayanch.app.R
import uz.tayanch.app.ui.components.PrivacyLink
import uz.tayanch.app.ui.components.SecurityNote
import uz.tayanch.app.ui.mvi.CollectEffects
import uz.tayanch.app.ui.mvi.collectState
import uz.tayanch.app.ui.preview.PreviewSamples
import uz.tayanch.app.ui.security.SecureScreenEffect
import uz.tayanch.app.ui.security.findActivity
import uz.tayanch.app.ui.theme.SuccessGreen
import uz.tayanch.app.ui.theme.TayanchControl
import uz.tayanch.app.ui.theme.TayanchTheme

@Composable
fun AuthScreen(
    onAuthenticated: (onboarded: Boolean) -> Unit,
    onForgotPassword: () -> Unit = {},
    vm: AuthViewModel = koinViewModel(),
) {
    // Credentials on screen → block screenshots/recording.
    SecureScreenEffect(antiTapjacking = false)

    val context = LocalContext.current
    val activity = context.findActivity() as? FragmentActivity
    val state = vm.collectState()
    vm.CollectEffects { effect ->
        when (effect) {
            is AuthEffect.Authenticated -> onAuthenticated(effect.onboarded)
        }
    }
    val showBiometric = !state.isRegister && state.hasEnrolledSession &&
            activity != null && BiometricAuthenticator.isAvailable(context)

    AuthContent(
        state = state,
        showBiometric = showBiometric,
        onIntent = vm::onIntent,
        onForgotPassword = onForgotPassword,
        onBiometric = {
            activity?.let {
                BiometricAuthenticator.prompt(
                    activity = it,
                    onSuccess = { vm.onIntent(AuthIntent.BiometricUnlocked) },
                    onError = { },
                )
            }
        },
    )
}

@Composable
private fun AuthContent(
    state: AuthState,
    showBiometric: Boolean,
    onIntent: (AuthIntent) -> Unit,
    onForgotPassword: () -> Unit,
    onBiometric: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Text(
            "Tayanch",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.app_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(28.dp))

        val selectedTabIndex = if (state.isRegister) 1 else 0
        SecondaryTabRow(
            selectedTabIndex = selectedTabIndex,
            modifier = Modifier,
            containerColor = Color.Transparent,
            tabs = {
                Tab(
                    selected = !state.isRegister,
                    onClick = { onIntent(AuthIntent.SetMode(register = false)) },
                    text = { Text(stringResource(R.string.tab_login)) })
                Tab(
                    selected = state.isRegister,
                    onClick = { onIntent(AuthIntent.SetMode(register = true)) },
                    text = { Text(stringResource(R.string.tab_register)) })
            }
        )
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = state.phone,
            onValueChange = { onIntent(AuthIntent.Phone(it)) },
            label = { Text(stringResource(R.string.field_phone)) },
            singleLine = true,
            shape = TayanchControl.Shape,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.isRegister) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.fullName,
                onValueChange = { onIntent(AuthIntent.Name(it)) },
                label = { Text(stringResource(R.string.field_full_name)) },
                singleLine = true,
                shape = TayanchControl.Shape,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = state.age,
                onValueChange = { onIntent(AuthIntent.Age(it)) },
                label = { Text(stringResource(R.string.field_age)) },
                singleLine = true,
                shape = TayanchControl.Shape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.password,
            onValueChange = { onIntent(AuthIntent.Password(it)) },
            label = { Text(stringResource(R.string.field_password)) },
            singleLine = true,
            shape = TayanchControl.Shape,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.isRegister) {
            PasswordStrengthBar(password = state.password, modifier = Modifier.padding(top = 8.dp))
        }

        if (state.isRegister && !state.codeSent) {
            Text(
                stringResource(R.string.otp_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }

        if (state.isRegister && state.codeSent) {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.otp_sent, state.phone),
                style = MaterialTheme.typography.labelMedium,
                color = SuccessGreen,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.code,
                onValueChange = { onIntent(AuthIntent.Code(it)) },
                label = { Text(stringResource(R.string.otp_code)) },
                singleLine = true,
                shape = TayanchControl.Shape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { onIntent(AuthIntent.ResendCode) }, enabled = state.resendIn == 0 && !state.loading) {
                Text(
                    if (state.resendIn > 0) stringResource(R.string.otp_resend_in, state.resendIn)
                    else stringResource(R.string.otp_resend),
                )
            }
        }

        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                state.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { onIntent(AuthIntent.Submit) },
            enabled = state.canSubmit && !state.loading,
            shape = TayanchControl.Shape,
            modifier = Modifier
                .fillMaxWidth()
                .height(TayanchControl.Height),
        ) {
            if (state.loading) {
                CircularProgressIndicator(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text(
                    stringResource(
                        when {
                            !state.isRegister -> R.string.btn_login
                            state.codeSent -> R.string.btn_create_account
                            else -> R.string.btn_get_code
                        },
                    ),
                )
            }
        }

        if (!state.isRegister) {
            TextButton(onClick = onForgotPassword) { Text(stringResource(R.string.forgot_password)) }
        }
        PrivacyLink(stringResource(if (state.isRegister) R.string.privacy_consent else R.string.privacy_title))

        if (showBiometric) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onBiometric,
                shape = TayanchControl.Shape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TayanchControl.Height),
            ) {
                Icon(Icons.Filled.Fingerprint, contentDescription = null)
                Text("  " + stringResource(R.string.btn_biometric_unlock))
            }
        }

        Spacer(Modifier.height(24.dp))
        SecurityNote(stringResource(R.string.auth_security_note))
    }
}

@Composable
private fun PasswordStrengthBar(password: String, modifier: Modifier = Modifier) {
    val strength = estimatePassword(password)
    val labelRes = when (strength.score) {
        0 -> R.string.pw_too_weak
        1 -> R.string.pw_weak
        2 -> R.string.pw_fair
        3 -> R.string.pw_good
        else -> R.string.pw_strong
    }
    val labelText = stringResource(labelRes)
    Column(modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            repeat(4) { index ->
                val active = index < strength.score
                Surface(
                    color = if (active) strength.color else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp),
                ) {}
            }
        }
        Text(
            text = if (strength.score < 3 && password.isNotEmpty()) {
                stringResource(R.string.pw_strength_hint, labelText)
            } else {
                stringResource(R.string.pw_strength_label, labelText)
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (strength.score >= 3) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun AuthScreenPreview() {
    TayanchTheme {
        AuthContent(
            state = PreviewSamples.authState,
            showBiometric = false,
            onIntent = {},
            onForgotPassword = {},
            onBiometric = {},
        )
    }
}
