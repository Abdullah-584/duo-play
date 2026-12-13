package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayColors
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.viewmodel.AuthMode
import com.duoplay.app.presentation.viewmodel.AuthViewModel

/**
 * Sign in / sign up (v1.18, pg-02). Email + password only — there is
 * no Google sign-in (removed in Phase 2).
 *
 * When sign-up needs email confirmation the screen switches to a
 * "check your email" state with a resend button instead of showing an
 * error. Navigation out of here happens when the session becomes
 * SignedIn ([onAuthenticated]); the caller pops this route off the
 * back stack so back never returns to it.
 *
 * [onBack] is shown as the back circle only when provided (the auth
 * route is the start destination when signed out, so there is usually
 * nowhere to go back to). [partnerName] personalises the subtitle
 * ("...with {partner}"); when it is null the generic subtitle is
 * used — never a made-up name. [initialMode] lets the caller open
 * straight into sign-up (from Onboarding "Create account"); it
 * defaults to sign-in, as before.
 */
@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    onAuthenticated: () -> Unit,
    onForgotPassword: () -> Unit,
    onBack: (() -> Unit)? = null,
    partnerName: String? = null,
    initialMode: AuthMode = AuthMode.SIGN_IN,
) {
    val state by viewModel.state.collectAsState()
    val sessionState by viewModel.sessionState.collectAsState()
    val colors = DuoPlayThemeTokens.colors
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sessionState) {
        if (sessionState is AuthSessionState.SignedIn) onAuthenticated()
    }
    // Runs once, on entry: opens the requested mode without touching
    // the mode the user picks afterwards.
    LaunchedEffect(Unit) {
        viewModel.setMode(initialMode)
    }

    val isSignIn = state.mode == AuthMode.SIGN_IN

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        AuthTopBar(onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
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
                Text(
                    text = if (isSignIn) {
                        stringResource(R.string.redesign_auth_welcome_back)
                    } else {
                        stringResource(R.string.redesign_auth_create_title)
                    },
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when {
                        isSignIn && partnerName != null ->
                            stringResource(R.string.redesign_auth_subtitle_with_partner, partnerName)
                        isSignIn -> stringResource(R.string.redesign_auth_subtitle_generic)
                        else -> stringResource(R.string.redesign_auth_subtitle_signup)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(24.dp))

                state.error?.let { error ->
                    AuthErrorBanner(
                        title = if (isSignIn) {
                            stringResource(R.string.redesign_auth_signin_failed_title)
                        } else {
                            stringResource(R.string.redesign_auth_signup_failed_title)
                        },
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
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                DuoAuthTextField(
                    value = state.password,
                    onValueChange = { viewModel.setPassword(it) },
                    label = stringResource(R.string.redesign_auth_password_label),
                    placeholder = stringResource(R.string.auth_at_least_6_characters),
                    leadingIcon = Icons.Filled.Lock,
                    leadingIconDescription = stringResource(R.string.auth_password),
                    isError = state.passwordError != null,
                    supportingText = state.passwordError,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    onDone = { viewModel.submit() },
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Filled.VisibilityOff
                                } else {
                                    Icons.Filled.Visibility
                                },
                                contentDescription = if (passwordVisible) {
                                    stringResource(R.string.redesign_auth_hide_password)
                                } else {
                                    stringResource(R.string.redesign_auth_show_password)
                                },
                                tint = colors.bodyText,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isSignIn) {
                    Spacer(modifier = Modifier.height(12.dp))
                    DuoAuthTextField(
                        value = state.displayName,
                        onValueChange = { viewModel.setDisplayName(it) },
                        label = stringResource(R.string.redesign_auth_name_label),
                        placeholder = stringResource(R.string.auth_how_your_partner_sees_you),
                        leadingIcon = Icons.Filled.AccountCircle,
                        leadingIconDescription = stringResource(R.string.auth_display_name),
                        isError = state.displayNameError != null,
                        supportingText = state.displayNameError,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onDone = { viewModel.submit() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (isSignIn) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = onForgotPassword,
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text(
                            text = stringResource(R.string.auth_forgot_password),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.playerOne,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                if (state.submitting) {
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
                        text = if (isSignIn) {
                            stringResource(R.string.redesign_auth_sign_in)
                        } else {
                            stringResource(R.string.redesign_onboarding_create_account)
                        },
                        onClick = { viewModel.submit() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
        // Bottom mode switch: the only way to change modes (the old
        // toggle row is gone, per pg-02).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = if (isSignIn) {
                    stringResource(R.string.redesign_auth_new_to_duoplay)
                } else {
                    stringResource(R.string.redesign_auth_have_account)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            TextButton(
                onClick = {
                    viewModel.setMode(
                        if (isSignIn) AuthMode.SIGN_UP else AuthMode.SIGN_IN,
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = if (isSignIn) {
                        stringResource(R.string.redesign_auth_create_account_link)
                    } else {
                        stringResource(R.string.redesign_auth_sign_in_link)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.reward,
                )
            }
            Spacer(modifier = Modifier.weight(1f))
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
    val colors = DuoPlayThemeTokens.colors
    DarkCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(
                text = stringResource(R.string.auth_check_your_email),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.redesign_auth_confirmation_body, email),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (resending) {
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
                    text = stringResource(R.string.auth_resend_confirmation_email),
                    onClick = onResend,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (resent) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.auth_confirmation_email_sent),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            GhostButton(
                text = stringResource(R.string.auth_use_a_different_email),
                onClick = onUseDifferentEmail,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Shared v1.18 auth-language pieces, used by Auth, Reset Password and
 * Pairing screens (same package, so `internal` is enough — no new
 * shared file, which would be outside this redesign slice's ownership).
 */

/** Back circle (when [onBack] is given) + small logo mark centred. */
@Composable
internal fun AuthTopBar(onBack: (() -> Unit)?) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.surface, CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.ink,
                )
            }
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DuoPlayLogoMark(size = 28.dp, showStar = false)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
        }
        Spacer(modifier = Modifier.size(48.dp))
    }
}

/**
 * The DuoPlay logo mark: coral rounded-square X overlapping a teal
 * circle O, with a small gold star badge top-right (pg-01). The X/O
 * letters are plum ([DuoInk]) on their fills, as in PlayerChip.
 */
@Composable
internal fun DuoPlayLogoMark(
    size: Dp,
    showStar: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    val mark = size * 0.62f
    val letterSize = (mark.value * 0.52f).sp
    val logoDescription = stringResource(R.string.redesign_cd_logo)
    Box(
        modifier = modifier
            .size(size)
            .semantics(mergeDescendants = true) {
                contentDescription = logoDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(mark)
                .align(Alignment.TopStart)
                .rotate(-8f)
                .background(colors.playerOne, DuoPlayShapes.avatarSquare),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "X",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = letterSize,
                    color = DuoInk,
                    fontWeight = FontWeight.ExtraBold,
                ),
            )
        }
        Box(
            modifier = Modifier
                .size(mark)
                .align(Alignment.BottomEnd)
                .background(colors.playerTwo, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "O",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = letterSize,
                    color = DuoInk,
                    fontWeight = FontWeight.ExtraBold,
                ),
            )
        }
        if (showStar) {
            val starSize = (size * 0.26f).coerceAtLeast(18.dp)
            Box(
                modifier = Modifier
                    .size(starSize)
                    .align(Alignment.TopEnd)
                    .background(colors.reward, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = colors.rewardText,
                    modifier = Modifier.size(starSize * 0.6f),
                )
            }
        }
    }
}

/** Error banner (pg-02): dark red-tint surface, coral border, red "!" icon. */
@Composable
internal fun AuthErrorBanner(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.coralTint, DuoPlayShapes.card)
            .border(1.dp, colors.playerOne, DuoPlayShapes.card)
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Filled.Error,
            contentDescription = null,
            tint = colors.playerOne,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
    }
}

/** Letterspaced muted field label above the field ("EMAIL", "PASSWORD"). */
@Composable
internal fun AuthFieldLabel(text: String, modifier: Modifier = Modifier) {
    val colors = DuoPlayThemeTokens.colors
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
        color = colors.bodyText,
        modifier = modifier,
    )
}

/** Dark-surface field colours shared by the auth, reset and pairing fields. */
@Composable
internal fun authFieldColors(colors: DuoPlayColors): TextFieldColors =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surface,
        unfocusedContainerColor = colors.surface,
        disabledContainerColor = colors.surface,
        errorContainerColor = colors.surface,
        focusedBorderColor = colors.bodyText,
        unfocusedBorderColor = colors.line,
        errorBorderColor = colors.playerOne,
        cursorColor = colors.ink,
        focusedTextColor = colors.ink,
        unfocusedTextColor = colors.ink,
        errorTextColor = colors.ink,
        focusedPlaceholderColor = colors.bodyText,
        unfocusedPlaceholderColor = colors.bodyText,
        focusedLeadingIconColor = colors.bodyText,
        unfocusedLeadingIconColor = colors.bodyText,
        errorLeadingIconColor = colors.bodyText,
        focusedTrailingIconColor = colors.bodyText,
        unfocusedTrailingIconColor = colors.bodyText,
        errorSupportingTextColor = colors.playerOne,
        focusedSupportingTextColor = colors.bodyText,
        unfocusedSupportingTextColor = colors.bodyText,
    )

/**
 * Auth-language text field: letterspaced label above a dark rounded
 * field with a leading icon. The error state draws the coral border
 * (pg-02) and the supporting text under the field.
 */
@Composable
internal fun DuoAuthTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: ImageVector? = null,
    leadingIconDescription: String? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(modifier = modifier) {
        AuthFieldLabel(text = label)
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder?.let {
                {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.bodyText,
                    )
                }
            },
            leadingIcon = leadingIcon?.let {
                {
                    Icon(
                        imageVector = it,
                        contentDescription = leadingIconDescription,
                        tint = colors.bodyText,
                    )
                }
            },
            trailingIcon = trailingIcon,
            singleLine = true,
            isError = isError,
            supportingText = supportingText?.let {
                {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Start,
                    )
                }
            },
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            enabled = enabled,
            shape = DuoPlayShapes.card,
            colors = authFieldColors(colors),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
        )
    }
}
