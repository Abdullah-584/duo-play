package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.layout.heightIn
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.viewmodel.OnboardingViewModel

/**
 * Welcome / onboarding (v1.18, pg-01): dark bg, logo mark, "DuoPlay",
 * tagline, three feature pills, Create account / I already have an
 * account, terms line.
 *
 * The completion wiring is unchanged: both buttons persist the
 * profile through [OnboardingViewModel.finish] and then navigate.
 * [onCreateAccount] opens the auth screen in sign-up mode and
 * [onSignIn] in sign-in mode; when either is null the caller falls
 * back to [onGetStarted] (the pre-redesign behaviour), so the
 * existing call site keeps working.
 *
 * The old pager and its display-name field are gone, per pg-01.
 * The name is still collected where it belongs — the profile created
 * at sign-in / sign-up keeps its name, and it stays editable in
 * Profile ("Edit profile").
 */
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel = hiltViewModel(),
    onGetStarted: () -> Unit,
    onCreateAccount: (() -> Unit)? = null,
    onSignIn: (() -> Unit)? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    val onboardingState by viewModel.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.weight(1f))
        DuoPlayLogoMark(size = 120.dp)
        Spacer(modifier = Modifier.height(32.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.displayLarge,
            color = colors.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.redesign_onboarding_tagline),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.bodyText,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeaturePill(
                icon = Icons.Filled.SportsEsports,
                iconTint = colors.playerOne,
                text = stringResource(R.string.redesign_onboarding_games_pill),
            )
            FeaturePill(
                icon = Icons.Filled.LocalFireDepartment,
                iconTint = colors.reward,
                text = stringResource(R.string.redesign_onboarding_streaks_pill),
            )
            FeaturePill(
                icon = Icons.Filled.Favorite,
                iconTint = colors.playerOne,
                text = stringResource(R.string.redesign_onboarding_hearts_pill),
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        onboardingState.error?.let { error ->
            AuthErrorBanner(
                title = stringResource(R.string.redesign_onboarding_error_title),
                message = error,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        if (onboardingState.saving) {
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
                text = stringResource(R.string.redesign_onboarding_create_account),
                onClick = {
                    viewModel.finish { onCreateAccount?.invoke() ?: onGetStarted() }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
            GhostButton(
                text = stringResource(R.string.redesign_onboarding_have_account),
                onClick = {
                    viewModel.finish { onSignIn?.invoke() ?: onGetStarted() }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.redesign_onboarding_terms),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun FeaturePill(
    icon: ImageVector,
    iconTint: Color,
    text: String,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .background(colors.surface, DuoPlayShapes.chip)
            .border(1.dp, colors.line, DuoPlayShapes.chip)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
        )
    }
}
