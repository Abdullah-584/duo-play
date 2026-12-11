package com.duoplay.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.duoplay.app.core.theme.DuoPlayTheme
import com.duoplay.app.monetization.AdsManager
import com.duoplay.app.presentation.navigation.DuoPlayNavHost
import com.duoplay.app.presentation.navigation.DuoPlayRoute
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var adsManager: AdsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        adsManager.loadInterstitial()
        adsManager.loadRewarded()
        setContent {
            val settingsViewModel: SettingsViewModel = hiltViewModel()
            val themeMode by settingsViewModel.themeMode.collectAsState()
            val equippedThemeId by settingsViewModel.equippedThemeId.collectAsState()
            val onboardingDone by settingsViewModel.onboardingDone.collectAsState()
            val darkTheme = when (themeMode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            DuoPlayTheme(themeId = equippedThemeId, darkTheme = darkTheme) {
                DuoPlayApp(adsManager = adsManager, onboardingDone = onboardingDone)
            }
        }
    }
}

@Composable
private fun DuoPlayApp(adsManager: AdsManager, onboardingDone: Boolean) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBanner = currentRoute == DuoPlayRoute.Home.route
    val startDestination = if (onboardingDone) DuoPlayRoute.Home.route else DuoPlayRoute.Onboarding.route

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBanner) {
                adsManager.BannerAd()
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
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
