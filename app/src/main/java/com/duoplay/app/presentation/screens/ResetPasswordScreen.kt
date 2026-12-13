package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.viewmodel.ResetPasswordViewModel

/**
 * Forgot-password flow, step 1: request the reset email (v1.18 auth
 * language, same as pg-02).
 *
 * Step 2 (opening the link and setting a new password) is deep-link
 * handling and belongs to Phase 5; this screen only sends the email
 * and tells the user to check their inbox. The reset email is sent
 * even when no account exists for the address — Supabase does not
 * reveal whether an account exists — so the confirmation text says
 * "if an account exists" rather than promising delivery.
 */
@Composable
fun ResetPasswordScreen(
    viewModel: ResetPasswordViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val colors = DuoPlayThemeTokens.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AuthTopBar(onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            if (state.sent) {
                Text(
                    text = stringResource(R.string.auth_check_your_email),
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.redesign_reset_sent_body, state.email),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else {
                Text(
                    text = stringResource(R.string.redesign_reset_title),
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.redesign_reset_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(24.dp))
                state.error?.let { error ->
                    AuthErrorBanner(
                        title = stringResource(R.string.redesign_reset_failed_title),
                        message = error,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
                DuoAuthTextField(
                    value = state.email,
                    onValueChange = { viewModel.setEmail(it) },
                    label = stringResource(R.string.redesign_auth_email_label),
                    placeholder = stringResource(R.string.auth_you_example_com),
                    leadingIcon = Icons.Filled.Email,
                    leadingIconDescription = stringResource(R.string.auth_email),
                    isError = state.emailError != null,
                    supportingText = state.emailError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                    ),
                    onDone = { viewModel.submit() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (state.sending) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = colors.playerOne)
                    }
                } else {
                    PrimaryButton(
                        text = stringResource(R.string.reset_password_send_reset_email),
                        onClick = { viewModel.submit() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
