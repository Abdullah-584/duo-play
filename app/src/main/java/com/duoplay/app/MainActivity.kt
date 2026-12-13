package com.duoplay.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.duoplay.app.core.theme.DuoPlayTheme
import com.duoplay.app.core.util.AuthRouting
import com.duoplay.app.core.util.PendingDeepLink
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.presentation.components.DuoBottomNav
import com.duoplay.app.presentation.components.DuoBottomNavTabs
import com.duoplay.app.presentation.navigation.DuoPlayNavHost
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var preferencesStore: PreferencesStore

    @Inject
    lateinit var pendingDeepLink: PendingDeepLink

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phase 5: a duoplay://join/CODE link opened the app (cold
        // start). Keep the code; the navigation layer decides whether
        // to join now or sign in first.
        pendingDeepLink.setFromUri(intent?.data?.toString())
        enableEdgeToEdge()
        setContent {
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val themeMode by settingsViewModel.themeMode.collectAsState()
            val equippedThemeId by settingsViewModel.equippedThemeId.collectAsState()
            // The session stream starts with Loading and only then emits
            // SignedIn / SignedOut, once the saved session has finished
            // loading from storage (Supabase) or DataStore (offline).
            val sessionState by authRepository.sessionState.collectAsState(
                initial = AuthSessionState.Loading,
            )
            // Nullable initial on purpose: null means "not read yet",
            // which is different from a stored false. Routing waits
            // for the real value so a returning user is never briefly
            // sent to onboarding.
            val onboardingDone: Boolean? by preferencesStore.onboardingDone.collectAsState(initial = null)
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            // Phase 1 edge-to-edge fix: the window theme defaults
            // windowLightStatusBar to false (dark-first, v1.18), which
            // would draw light (invisible) status and navigation icons
            // over the light Compose theme. Drive the system-bar icon
            // appearance from the active theme instead, so light mode
            // gets dark icons and dark mode gets light icons.
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(
                    (view.context as Activity).window, view
                ).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
            DuoPlayTheme(themeId = equippedThemeId, darkTheme = darkTheme) {
                DuoPlayApp(
                    sessionState = sessionState,
                    onboardingDone = onboardingDone,
                    pendingDeepLink = pendingDeepLink,
                    onOnboardingComplete = { settingsViewModel.setOnboardingDone(true) },
                )
            }
        }
    }

    /**
     * Phase 5: a duoplay://join/CODE link tapped while the app is
     * already running (launchMode singleTop, so this instance gets
     * the link instead of a new activity). Same handling as a cold
     * start: keep the code for the navigation layer.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.setFromUri(intent.data?.toString())
    }
}

@Composable
private fun DuoPlayApp(
    sessionState: AuthSessionState,
    onboardingDone: Boolean?,
    pendingDeepLink: PendingDeepLink,
    onOnboardingComplete: () -> Unit,
) {
    val navController = rememberNavController()
    // v1.18 redesign (spec §3): the floating pill bottom nav lives in
    // this shell, not in the screens. It is shown ONLY on tab screens;
    // auth, onboarding, pairing, lobby, game and result hide it. The
    // route is the destination pattern (e.g. "lobby/{gameId}"), so
    // the base segment before any "/" or "?" identifies the screen.
    // "games" / "challenges" / "hearts" are new routes added by the
    // navigation workstream; until they are registered the nav simply
    // never lands on them, so no tab is active there.
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val baseRoute = navBackStackEntry?.destination?.route
        ?.substringBefore("?")
        ?.substringBefore("/")
    val currentTab: String? = when (baseRoute) {
        "home" -> DuoBottomNavTabs.HOME
        "games" -> DuoBottomNavTabs.GAMES
        "notes", "chat", "treats" -> DuoBottomNavTabs.TOGETHER
        "challenges", "streak", "hearts", "shop" -> DuoBottomNavTabs.REWARDS
        "profile", "stats", "settings" -> DuoBottomNavTabs.PROFILE
        else -> null
    }
    val onTabSelected: (String) -> Unit = { tab ->
        val route = when (tab) {
            DuoBottomNavTabs.HOME -> "home"
            DuoBottomNavTabs.GAMES -> "games"
            DuoBottomNavTabs.TOGETHER -> "notes"
            DuoBottomNavTabs.REWARDS -> "challenges"
            DuoBottomNavTabs.PROFILE -> "profile"
            else -> "home"
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }
    // Null while the session is still loading or the onboarding flag
    // has not been read yet: show a loading screen instead of picking
    // a start destination we would have to take back.
    val startDestination = AuthRouting.resolveStartDestination(sessionState, onboardingDone)

    if (startDestination == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (currentTab != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    DuoBottomNav(
                        currentTab = currentTab,
                        onTabSelected = onTabSelected,
                    )
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            DuoPlayNavHost(
                navController = navController,
                startDestination = startDestination,
                onboardingDone = onboardingDone == true,
                sessionState = sessionState,
                pendingDeepLink = pendingDeepLink,
                onOnboardingComplete = onOnboardingComplete,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
