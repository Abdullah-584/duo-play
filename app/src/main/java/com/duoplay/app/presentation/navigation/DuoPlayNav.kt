package com.duoplay.app.presentation.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.duoplay.app.core.util.PendingDeepLink
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.screens.AuthScreen
import com.duoplay.app.presentation.screens.ChallengesScreen
import com.duoplay.app.presentation.screens.ChatScreen
import com.duoplay.app.presentation.screens.GameLobbyScreen
import com.duoplay.app.presentation.screens.GamesLibraryScreen
import com.duoplay.app.presentation.screens.HeartsScreen
import com.duoplay.app.presentation.screens.HomeScreen
import com.duoplay.app.presentation.screens.NotesScreen
import com.duoplay.app.presentation.screens.OnboardingScreen
import com.duoplay.app.presentation.screens.PairingScreen
import com.duoplay.app.presentation.screens.ProfileScreen
import com.duoplay.app.presentation.screens.ResetPasswordScreen
import com.duoplay.app.presentation.screens.SettingsScreen
import com.duoplay.app.presentation.screens.ShopScreen
import com.duoplay.app.presentation.screens.StatsScreen
import com.duoplay.app.presentation.screens.StreakScreen
import com.duoplay.app.presentation.screens.TreatsScreen
import com.duoplay.app.presentation.screens.WinScreen
import com.duoplay.app.presentation.screens.games.BattleshipScreen
import com.duoplay.app.presentation.screens.games.BingoScreen
import com.duoplay.app.presentation.screens.games.CheckersScreen
import com.duoplay.app.presentation.screens.games.ConnectFourScreen
import com.duoplay.app.presentation.screens.games.CoupleQuizScreen
import com.duoplay.app.presentation.screens.games.DotsAndBoxesScreen
import com.duoplay.app.presentation.screens.games.DrawAndGuessScreen
import com.duoplay.app.presentation.screens.games.GomokuScreen
import com.duoplay.app.presentation.screens.games.HangmanScreen
import com.duoplay.app.presentation.screens.games.MemoryMatchScreen
import com.duoplay.app.presentation.screens.games.QuizDuelScreen
import com.duoplay.app.presentation.screens.games.ReactionScreen
import com.duoplay.app.presentation.screens.games.ReversiScreen
import com.duoplay.app.presentation.screens.games.RockPaperScissorsScreen
import com.duoplay.app.presentation.screens.games.TicTacToeScreen
import com.duoplay.app.presentation.screens.games.WordDuelScreen
import com.duoplay.app.presentation.viewmodel.AuthMode
import com.duoplay.app.presentation.viewmodel.GameViewModel

sealed class DuoPlayRoute(val route: String) {
    /**
     * Auth, with an optional `mode` query argument (v1.18 redesign:
     * the welcome screen's "Create account" opens sign-up, "I already
     * have an account" opens sign-in). The plain "auth" route still
     * matches (the argument has a default), so the start destination
     * and the sign-out navigation keep working unchanged.
     */
    data object Auth : DuoPlayRoute("auth") {
        const val PATTERN_WITH_MODE = "auth?mode={mode}"

        fun create(mode: String = "sign_in"): String = "auth?mode=$mode"
    }
    data object ResetPassword : DuoPlayRoute("reset-password")
    data object Onboarding : DuoPlayRoute("onboarding")
    data object Pairing : DuoPlayRoute("pairing") {
        /**
         * Full route pattern with the optional invite-code argument.
         * The NavHost registers this pattern, and popUpTo must use it
         * (the plain "pairing" route does not match the registered
         * destination). [create] builds the filled route for navigation.
         */
        const val PATTERN = "pairing?code={code}"

        fun create(code: String = ""): String =
            if (code.isBlank()) "pairing" else "pairing?code=$code"
    }
    data object Home : DuoPlayRoute("home")
    /** Games library (spec §4.3, NEW in v1.18). */
    data object Games : DuoPlayRoute("games")
    /** Daily challenges, the Rewards landing (spec §4.7, NEW in v1.18). */
    data object Challenges : DuoPlayRoute("challenges")
    /** Hearts balance + ledger (spec §4.11, NEW in v1.18). */
    data object Hearts : DuoPlayRoute("hearts")
    data object Lobby : DuoPlayRoute("lobby/{gameId}") {
        fun create(gameId: String): String = "lobby/$gameId"
    }
    data object Game : DuoPlayRoute("game/{gameId}/{mode}?difficulty={difficulty}&bestOf={bestOf}") {
        fun create(
            gameId: String,
            mode: GameMode,
            difficulty: com.duoplay.app.domain.model.BotDifficulty = com.duoplay.app.domain.model.BotDifficulty.MEDIUM,
            bestOf: Int = 3,
        ): String = "game/$gameId/${mode.name}?difficulty=${difficulty.name}&bestOf=$bestOf"
    }
    data object Streak : DuoPlayRoute("streak")
    /**
     * Full-screen result (Phase 6). The game screens navigate here
     * when a game ends, with the winner (ONE / TWO / DRAW), the two
     * scores, the detail line, the mode and the best-of — everything
     * the result needs. Rematch pops back to the game, which restarts
     * through the rematch flag on its view model.
     */
    data object Result : DuoPlayRoute("result/{gameId}?winner={winner}&scoreOne={scoreOne}&scoreTwo={scoreTwo}&detail={detail}&mode={mode}&bestOf={bestOf}") {
        fun create(
            gameId: String,
            winner: PlayerId?,
            scoreOne: Int,
            scoreTwo: Int,
            detail: String,
            mode: GameMode,
            bestOf: Int,
        ): String =
            "result/$gameId?winner=${winner?.name ?: "DRAW"}" +
                "&scoreOne=$scoreOne&scoreTwo=$scoreTwo" +
                "&detail=${Uri.encode(detail)}&mode=${mode.name}&bestOf=$bestOf"
    }
    data object Notes : DuoPlayRoute("notes")
    data object Chat : DuoPlayRoute("chat")
    data object Stats : DuoPlayRoute("stats")
    data object Profile : DuoPlayRoute("profile")
    data object Settings : DuoPlayRoute("settings")
    data object Shop : DuoPlayRoute("shop")
    data object Treats : DuoPlayRoute("treats")
}

/**
 * Five-tab mapping (spec §3), for the floating pill bottom nav wired in
 * MainActivity. [tabForRoute] maps a destination route — a registered
 * pattern such as "lobby/{gameId}" or a filled route such as
 * "lobby/tic_tac_toe" — to its tab id, or null when the bottom nav is
 * hidden there (auth / onboarding / pairing / game / result /
 * reset-password). The lobby maps to the Games tab.
 *
 * | Tab id | Landing route | Active on |
 * | home | `home` | Home |
 * | games | `games` | Games library, Game details (lobby) |
 * | together | `notes` | Notes, Chat, Treats |
 * | rewards | `challenges` | Challenges, Streak, Hearts, Themes (shop) |
 * | profile | `profile` | Profile, Stats, Settings |
 */
fun tabForRoute(route: String?): String? {
    val base = route
        ?.substringBefore("?")
        ?.substringBefore("/")
        ?.trim()
        .orEmpty()
    return when (base) {
        DuoPlayRoute.Home.route -> "home"
        DuoPlayRoute.Games.route,
        DuoPlayRoute.Lobby.route.substringBefore("/") -> "games"

        DuoPlayRoute.Notes.route,
        DuoPlayRoute.Chat.route,
        DuoPlayRoute.Treats.route -> "together"

        DuoPlayRoute.Challenges.route,
        DuoPlayRoute.Streak.route,
        DuoPlayRoute.Hearts.route,
        DuoPlayRoute.Shop.route -> "rewards"

        DuoPlayRoute.Profile.route,
        DuoPlayRoute.Stats.route,
        DuoPlayRoute.Settings.route -> "profile"

        else -> null
    }
}

/** Landing route for a tab id, or null for an unknown tab id. */
fun tabLandingRoute(tabId: String): String? = when (tabId) {
    "home" -> DuoPlayRoute.Home.route
    "games" -> DuoPlayRoute.Games.route
    "together" -> DuoPlayRoute.Notes.route
    "rewards" -> DuoPlayRoute.Challenges.route
    "profile" -> DuoPlayRoute.Profile.route
    else -> null
}

/**
 * Tab navigation: single-top, popping back to the graph start so the
 * back stack does not grow when switching tabs (spec §3). State is
 * saved/restored so returning to a tab resumes it.
 */
fun NavHostController.navigateToTab(landingRoute: String) {
    navigate(landingRoute) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun DuoPlayNavHost(
    navController: NavHostController,
    startDestination: String,
    onboardingDone: Boolean,
    sessionState: AuthSessionState,
    pendingDeepLink: PendingDeepLink,
    onOnboardingComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Phase 5: a duoplay://join/CODE link opened while already signed
    // in lands here. Links opened while signed out are handled by the
    // auth and onboarding callbacks below, so this effect only runs
    // once the session is SignedIn — and never while the user is
    // still on the auth/onboarding flow, where those callbacks own
    // the code. The code is taken (cleared) before navigating, so a
    // link is only ever acted on once.
    val pendingCode by pendingDeepLink.code.collectAsState()
    LaunchedEffect(pendingCode, sessionState) {
        val code = pendingCode ?: return@LaunchedEffect
        if (sessionState !is AuthSessionState.SignedIn) return@LaunchedEffect
        val current = navController.currentDestination?.route
        if (current == DuoPlayRoute.Auth.PATTERN_WITH_MODE ||
            current == DuoPlayRoute.Onboarding.route
        ) return@LaunchedEffect
        pendingDeepLink.take()
        navController.navigate(DuoPlayRoute.Pairing.create(code)) {
            launchSingleTop = true
        }
    }
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
    ) {
        composable(
            route = DuoPlayRoute.Auth.PATTERN_WITH_MODE,
            arguments = listOf(
                navArgument("mode") {
                    type = NavType.StringType
                    defaultValue = "sign_in"
                },
            ),
        ) { backStackEntry ->
            AuthScreen(
                viewModel = hiltViewModel(),
                initialMode = if (backStackEntry.arguments?.getString("mode") == "sign_up") {
                    AuthMode.SIGN_UP
                } else {
                    AuthMode.SIGN_IN
                },
                // Back only when there is somewhere to go back to: at
                // the start destination (signed-out launch) the back
                // circle is hidden instead of being a dead button.
                onBack = if (navController.previousBackStackEntry != null) {
                    { navController.popBackStack() }
                } else {
                    null
                },
                onAuthenticated = {
                    // Phase 5: a duoplay://join/CODE link opened while
                    // signed out waits here. The code is kept through
                    // sign-in and the join runs now instead of going
                    // home — unless onboarding is still pending, in
                    // which case the code stays pending and
                    // onGetStarted below runs the join after onboarding.
                    val pending = pendingDeepLink.peek()
                    val destination = when {
                        pending != null && onboardingDone -> {
                            pendingDeepLink.clear()
                            DuoPlayRoute.Pairing.create(pending)
                        }
                        onboardingDone -> DuoPlayRoute.Home.route
                        else -> DuoPlayRoute.Onboarding.route
                    }
                    // The auth route is popped so back never returns to it.
                    navController.navigate(destination) {
                        popUpTo(DuoPlayRoute.Auth.PATTERN_WITH_MODE) { inclusive = true }
                    }
                },
                onForgotPassword = {
                    navController.navigate(DuoPlayRoute.ResetPassword.route)
                },
            )
        }
        composable(DuoPlayRoute.ResetPassword.route) {
            ResetPasswordScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(DuoPlayRoute.Onboarding.route) {
            OnboardingScreen(
                viewModel = hiltViewModel(),
                // v1.18 redesign (pg-01): the welcome screen's two
                // buttons go to auth in the matching mode. Onboarding
                // is marked done here first (the buttons run through
                // viewModel.finish, which only ensures the profile),
                // so after sign-in/up the user lands on Home instead
                // of looping back to this screen; the pairing prompt
                // still waits on Home when unpaired.
                onCreateAccount = {
                    onOnboardingComplete()
                    navController.navigate(DuoPlayRoute.Auth.create("sign_up")) {
                        popUpTo(DuoPlayRoute.Onboarding.route) { inclusive = true }
                    }
                },
                onSignIn = {
                    onOnboardingComplete()
                    navController.navigate(DuoPlayRoute.Auth.create("sign_in")) {
                        popUpTo(DuoPlayRoute.Onboarding.route) { inclusive = true }
                    }
                },
                onGetStarted = {
                    // First and only place onboarding is marked done:
                    // nothing set this flag before Phase 2, so every
                    // launch showed onboarding again.
                    onOnboardingComplete()
                    // Phase 5: a pending invite code from a deep link
                    // is joined now instead of plain pairing.
                    val pending = pendingDeepLink.take()
                    val destination = if (pending != null) {
                        DuoPlayRoute.Pairing.create(pending)
                    } else {
                        DuoPlayRoute.Pairing.route
                    }
                    navController.navigate(destination) {
                        popUpTo(DuoPlayRoute.Onboarding.route) { inclusive = true }
                    }
                },
            )
        }
        composable(
            route = DuoPlayRoute.Pairing.PATTERN,
            arguments = listOf(
                navArgument("code") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            PairingScreen(
                viewModel = hiltViewModel(),
                initialCode = backStackEntry.arguments?.getString("code").orEmpty(),
                onPaired = {
                    navController.navigate(DuoPlayRoute.Home.route) {
                        popUpTo(DuoPlayRoute.Pairing.PATTERN) { inclusive = true }
                    }
                },
                onSkip = {
                    navController.navigate(DuoPlayRoute.Home.route) {
                        popUpTo(DuoPlayRoute.Pairing.PATTERN) { inclusive = true }
                    }
                },
            )
        }
        composable(DuoPlayRoute.Home.route) {
            HomeScreen(
                viewModel = hiltViewModel(),
                onGameClick = { game -> navController.navigate(DuoPlayRoute.Lobby.create(game.id)) },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable(DuoPlayRoute.Games.route) {
            GamesLibraryScreen(
                viewModel = hiltViewModel(),
                onGameClick = { game -> navController.navigate(DuoPlayRoute.Lobby.create(game.id)) },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable(DuoPlayRoute.Challenges.route) {
            ChallengesScreen(
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable(DuoPlayRoute.Hearts.route) {
            HeartsScreen(
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable(
            route = DuoPlayRoute.Lobby.route,
            arguments = listOf(navArgument("gameId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId").orEmpty()
            val game = GameType.fromId(gameId) ?: GameType.TIC_TAC_TOE
            GameLobbyScreen(
                game = game,
                onBack = { navController.popBackStack() },
                onPlay = { mode, difficulty, bestOf ->
                    navController.navigate(DuoPlayRoute.Game.create(game.id, mode, difficulty, bestOf))
                },
            )
        }
        composable(
            route = DuoPlayRoute.Game.route,
            arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
                navArgument("mode") { type = NavType.StringType },
                navArgument("difficulty") { type = NavType.StringType; defaultValue = "MEDIUM" },
                navArgument("bestOf") { type = NavType.IntType; defaultValue = 3 },
            ),
        ) { backStackEntry ->
            val gameId = backStackEntry.arguments?.getString("gameId").orEmpty()
            val modeArg = backStackEntry.arguments?.getString("mode").orEmpty()
            val game = GameType.fromId(gameId) ?: GameType.TIC_TAC_TOE
            val mode = runCatching { GameMode.valueOf(modeArg) }.getOrDefault(GameMode.LOCAL)
            val bestOf = backStackEntry.arguments?.getInt("bestOf") ?: 3
            val onExit: () -> Unit = {
                navController.navigate(DuoPlayRoute.Home.route) {
                    popUpTo(DuoPlayRoute.Home.route) { inclusive = false }
                }
            }
            // Phase 6: a finished game navigates to the full-screen
            // result instead of showing a dialog.
            val onGameOver: (PlayerId?, Int, Int, String) -> Unit =
                { winner, scoreOne, scoreTwo, detail ->
                    navController.navigate(
                        DuoPlayRoute.Result.create(
                            game.id, winner, scoreOne, scoreTwo, detail, mode, bestOf,
                        ),
                    ) {
                        launchSingleTop = true
                    }
                }
            when (game) {
                GameType.TIC_TAC_TOE -> TicTacToeScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.CONNECT_FOUR -> ConnectFourScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.MEMORY_MATCH -> MemoryMatchScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.ROCK_PAPER_SCISSORS -> RockPaperScissorsScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.QUIZ_DUEL -> QuizDuelScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.WORD_DUEL -> WordDuelScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.DOTS_AND_BOXES -> DotsAndBoxesScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.GOMOKU -> GomokuScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.BATTLESHIP -> BattleshipScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.CHECKERS -> CheckersScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.REVERSI -> ReversiScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.HANGMAN_DUEL -> HangmanScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.BINGO_DUEL -> BingoScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.DRAW_AND_GUESS -> DrawAndGuessScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.REACTION_RACE -> ReactionScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
                GameType.COUPLE_QUIZ -> CoupleQuizScreen(mode = mode, onExit = onExit, onGameOver = onGameOver)
            }
        }
        composable(
            route = DuoPlayRoute.Result.route,
            arguments = listOf(
                navArgument("gameId") { type = NavType.StringType },
                navArgument("winner") { type = NavType.StringType; defaultValue = "DRAW" },
                navArgument("scoreOne") { type = NavType.IntType; defaultValue = 0 },
                navArgument("scoreTwo") { type = NavType.IntType; defaultValue = 0 },
                navArgument("detail") { type = NavType.StringType; defaultValue = "" },
                navArgument("mode") { type = NavType.StringType; defaultValue = "LOCAL" },
                navArgument("bestOf") { type = NavType.IntType; defaultValue = 3 },
            ),
        ) { backStackEntry ->
            val args = backStackEntry.arguments
            val resultGameId = args?.getString("gameId").orEmpty()
            val resultGame = GameType.fromId(resultGameId) ?: GameType.TIC_TAC_TOE
            val resultWinner = when (args?.getString("winner").orEmpty()) {
                "ONE" -> PlayerId.ONE
                "TWO" -> PlayerId.TWO
                else -> null
            }
            val resultMode = runCatching {
                GameMode.valueOf(args?.getString("mode").orEmpty())
            }.getOrDefault(GameMode.LOCAL)
            // The result screen shares the game screen's view model
            // (scoped to the game back-stack entry), so the player
            // names are the same ones the game used. Null when there
            // is no game entry.
            val gameEntry = navController.previousBackStackEntry
            val resultGameViewModel: GameViewModel? =
                gameEntry?.let { hiltViewModel<GameViewModel>(it) }
            WinScreen(
                game = resultGame,
                winner = resultWinner,
                scoreOne = args?.getInt("scoreOne") ?: 0,
                scoreTwo = args?.getInt("scoreTwo") ?: 0,
                detail = args?.getString("detail").orEmpty(),
                mode = resultMode,
                bestOf = args?.getInt("bestOf") ?: 3,
                gameViewModel = resultGameViewModel,
                onRematch = {
                    resultGameViewModel?.requestRematch()
                    navController.popBackStack()
                },
                onHome = {
                    navController.navigate(DuoPlayRoute.Home.route) {
                        popUpTo(DuoPlayRoute.Home.route) { inclusive = false }
                    }
                },
                onStats = { navController.navigate(DuoPlayRoute.Stats.route) },
            )
        }
        composable(DuoPlayRoute.Streak.route) {
            StreakScreen(onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Notes.route) {
            NotesScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onPair = { navController.navigate(DuoPlayRoute.Pairing.route) },
                onNavigate = { route -> navController.navigate(route) },
            )
        }
        composable(DuoPlayRoute.Chat.route) {
            ChatScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onPair = { navController.navigate(DuoPlayRoute.Pairing.route) },
            )
        }
        composable(DuoPlayRoute.Stats.route) {
            StatsScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Shop.route) {
            ShopScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Treats.route) {
            TreatsScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Profile.route) {
            ProfileScreen(
                onBack = { navController.popBackStack() },
                onSettings = { navController.navigate(DuoPlayRoute.Settings.route) },
                onPairing = { navController.navigate(DuoPlayRoute.Pairing.route) },
                onThemes = { navController.navigate(DuoPlayRoute.Shop.route) },
                onStats = { navController.navigate(DuoPlayRoute.Stats.route) },
            )
        }
        composable(DuoPlayRoute.Settings.route) {
            SettingsScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onChangePassword = { navController.navigate(DuoPlayRoute.ResetPassword.route) },
                onSignedOut = {
                    // Back to the auth screen with the whole back stack
                    // cleared, so back cannot return into signed-in screens.
                    navController.navigate(DuoPlayRoute.Auth.route) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                    }
                    // Tab navigation saves each tab's back stack for
                    // restoreState (MainActivity): that saved state
                    // belongs to the signed-out user, so clear it or
                    // the next account's first tab tap could restore
                    // the previous user's screens (Phase 3 item 4).
                    for (tabRoute in listOf(
                        DuoPlayRoute.Home.route,
                        DuoPlayRoute.Games.route,
                        DuoPlayRoute.Notes.route,
                        DuoPlayRoute.Challenges.route,
                        DuoPlayRoute.Profile.route,
                    )) {
                        navController.clearBackStack(tabRoute)
                    }
                },
            )
        }
    }
}
