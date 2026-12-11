package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.presentation.viewmodel.AuthMode
import com.duoplay.app.presentation.viewmodel.AuthViewModel

/**
 * Sign in / sign up. Email + password only — there is no Google
 * sign-in (removed in Phase 2).
 *
 * When sign-up needs email confirmation the screen switches to a
 * "check your email" state with a resend button instead of showing an
 * error. Navigation out of here happens when the session becomes
 * SignedIn ([onAuthenticated]); the caller pops this route off the
 * back stack so back never returns to it.
 */
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    onAuthenticated: () -> Unit,
    onForgotPassword: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val sessionState by viewModel.sessionState.collectAsState()

    LaunchedEffect(sessionState) {
        if (sessionState is AuthSessionState.SignedIn) onAuthenticated()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(32.dp))
        Text(stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Sign in to sync games, notes and chat with your partner. " +
                "Local games on this phone work without signing in.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))

        val confirmationEmail = state.confirmationEmail
        if (confirmationEmail != null) {
            ConfirmationState(
                email = confirmationEmail,
                resending = state.resending,
                resent = state.confirmationResent,
                onResend = { viewModel.resendConfirmation() },
                onUseDifferentEmail = { viewModel.dismissConfirmation() },
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth()) {
                AuthMode.entries.forEach { mode ->
                    val label = if (mode == AuthMode.SIGN_IN) "Sign in" else "Sign up"
                    OutlinedButton(
                        onClick = { viewModel.setMode(mode) },
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        Text(if (state.mode == mode) "$label (on)" else label)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = state.email,
                onValueChange = { viewModel.setEmail(it) },
                label = { Text(stringResource(R.string.auth_email)) },
                placeholder = { Text(stringResource(R.string.auth_you_example_com)) },
                singleLine = true,
                isError = state.emailError != null,
                supportingText = state.emailError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = state.password,
                onValueChange = { viewModel.setPassword(it) },
                label = { Text(stringResource(R.string.auth_password)) },
                placeholder = { Text(stringResource(R.string.auth_at_least_6_characters)) },
                singleLine = true,
                isError = state.passwordError != null,
                supportingText = state.passwordError?.let { { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.mode == AuthMode.SIGN_UP) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.displayName,
                    onValueChange = { viewModel.setDisplayName(it) },
                    label = { Text(stringResource(R.string.auth_display_name)) },
                    placeholder = { Text(stringResource(R.string.auth_how_your_partner_sees_you)) },
                    singleLine = true,
                    isError = state.displayNameError != null,
                    supportingText = state.displayNameError?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { viewModel.submit() },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.submitting,
            ) {
                if (state.submitting) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else Text(if (state.mode == AuthMode.SIGN_IN) "Sign in" else "Create account")
            }
            if (state.mode == AuthMode.SIGN_IN) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onForgotPassword) {
                    Text(stringResource(R.string.auth_forgot_password))
                }
            }
        }

        state.error?.let { error ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ConfirmationState(
    email: String,
    resending: Boolean,
    resent: Boolean,
    onResend: () -> Unit,
    onUseDifferentEmail: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(stringResource(R.string.auth_check_your_email), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Your account was created. We sent a confirmation link to $email. " +
                    "Tap it, then sign in here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onResend,
                modifier = Modifier.fillMaxWidth(),
                enabled = !resending,
            ) {
                if (resending) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else Text(stringResource(R.string.auth_resend_confirmation_email))
            }
            if (resent) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.auth_confirmation_email_sent),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onUseDifferentEmail, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.auth_use_a_different_email))
            }
        }
    }
}
