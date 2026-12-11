package com.duoplay.app.presentation.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.background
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.presentation.viewmodel.OnboardingViewModel
import kotlinx.coroutines.launch

private data class OnboardingPage(
    val icon: ImageVector,
    val title: String,
    val body: String,
)

private val pages = listOf(
    OnboardingPage(
        icon = Icons.Filled.Group,
        title = "Play together",
        body = "DuoPlay is made for two. Pair with your partner using one invite code, then every game, note and chat is shared between the two of you.",
    ),
    OnboardingPage(
        icon = Icons.Filled.SportsEsports,
        title = "16 games, one app",
        body = "Tic Tac Toe, Four in a Row, Quiz Duel, Sea Battle, Checkers and more. Play side by side on one phone, against the bot, or online when you are apart.",
    ),
    OnboardingPage(
        icon = Icons.Filled.LocalFireDepartment,
        title = "Keep the streak alive",
        body = "Play at least one game a day to grow your streak. Earn freezes, finish daily challenges and climb the head-to-head leaderboard together.",
    ),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel = hiltViewModel(),
    onGetStarted: () -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val onboardingState by viewModel.state.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(32.dp))
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
        ) { index ->
            val page = pages[index]
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = page.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(56.dp),
                    )
                }
                Spacer(modifier = Modifier.height(32.dp))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.headlineLarge,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = page.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (index == pages.lastIndex) {
                    // Profile step (Phase 2, offline mode): the name
                    // collected here is persisted through
                    // AuthRepository.ensureProfile, so the app has a real
                    // profile id and name from the start. Prefilled with
                    // the name from sign-in / sign-up.
                    Spacer(modifier = Modifier.height(24.dp))
                    OutlinedTextField(
                        value = onboardingState.displayName,
                        onValueChange = { viewModel.setDisplayName(it) },
                        label = { Text(stringResource(R.string.onboarding_your_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            repeat(pages.size) { index ->
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .size(if (index == pagerState.currentPage) 24.dp else 8.dp, 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (index == pagerState.currentPage) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                        ),
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        onboardingState.error?.let { error ->
            Text(text = error, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(12.dp))
        }
        if (pagerState.currentPage < pages.lastIndex) {
            Button(
                onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.next))
            }
            TextButton(onClick = { viewModel.finish(onGetStarted) }) {
                Text(stringResource(R.string.skip))
            }
        } else {
            Button(
                onClick = { viewModel.finish(onGetStarted) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !onboardingState.saving,
            ) {
                if (onboardingState.saving) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else Text(stringResource(R.string.get_started))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
