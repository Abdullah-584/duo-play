package com.duoplay.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.screens.ChatScreen
import com.duoplay.app.presentation.screens.GameLobbyScreen
import com.duoplay.app.presentation.screens.HomeScreen
import com.duoplay.app.presentation.screens.NotesScreen
import com.duoplay.app.presentation.screens.OnboardingScreen
import com.duoplay.app.presentation.screens.PairingScreen
import com.duoplay.app.presentation.screens.ProfileScreen
import com.duoplay.app.presentation.screens.SettingsScreen
import com.duoplay.app.presentation.screens.ShopScreen
import com.duoplay.app.presentation.screens.StatsScreen
import com.duoplay.app.presentation.screens.StreakScreen
import com.duoplay.app.presentation.screens.TreatsScreen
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

sealed class DuoPlayRoute(val route: String) {
    data object Onboarding : DuoPlayRoute("onboarding")
    data object Pairing : DuoPlayRoute("pairing")
    data object Home : DuoPlayRoute("home")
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
    data object Notes : DuoPlayRoute("notes")
    data object Chat : DuoPlayRoute("chat")
    data object Stats : DuoPlayRoute("stats")
    data object Profile : DuoPlayRoute("profile")
    data object Settings : DuoPlayRoute("settings")
    data object Shop : DuoPlayRoute("shop")
    data object Treats : DuoPlayRoute("treats")
}

@Composable
fun DuoPlayNavHost(
    navController: NavHostController,
    startDestination: String,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
    ) {
        composable(DuoPlayRoute.Onboarding.route) {
            OnboardingScreen(
                onGetStarted = {
                    navController.navigate(DuoPlayRoute.Pairing.route) {
                        popUpTo(DuoPlayRoute.Onboarding.route) { inclusive = true }
                    }
                },
            )
        }
        composable(DuoPlayRoute.Pairing.route) {
            PairingScreen(
                viewModel = hiltViewModel(),
                onPaired = {
                    navController.navigate(DuoPlayRoute.Home.route) {
                        popUpTo(DuoPlayRoute.Pairing.route) { inclusive = true }
                    }
                },
                onSkip = {
                    navController.navigate(DuoPlayRoute.Home.route) {
                        popUpTo(DuoPlayRoute.Pairing.route) { inclusive = true }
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
            val onExit: () -> Unit = {
                navController.navigate(DuoPlayRoute.Home.route) {
                    popUpTo(DuoPlayRoute.Home.route) { inclusive = false }
                }
            }
            when (game) {
                GameType.TIC_TAC_TOE -> TicTacToeScreen(mode = mode, onExit = onExit)
                GameType.CONNECT_FOUR -> ConnectFourScreen(mode = mode, onExit = onExit)
                GameType.MEMORY_MATCH -> MemoryMatchScreen(mode = mode, onExit = onExit)
                GameType.ROCK_PAPER_SCISSORS -> RockPaperScissorsScreen(mode = mode, onExit = onExit)
                GameType.QUIZ_DUEL -> QuizDuelScreen(mode = mode, onExit = onExit)
                GameType.WORD_DUEL -> WordDuelScreen(mode = mode, onExit = onExit)
                GameType.DOTS_AND_BOXES -> DotsAndBoxesScreen(mode = mode, onExit = onExit)
                GameType.GOMOKU -> GomokuScreen(mode = mode, onExit = onExit)
                GameType.BATTLESHIP -> BattleshipScreen(mode = mode, onExit = onExit)
                GameType.CHECKERS -> CheckersScreen(mode = mode, onExit = onExit)
                GameType.REVERSI -> ReversiScreen(mode = mode, onExit = onExit)
                GameType.HANGMAN_DUEL -> HangmanScreen(mode = mode, onExit = onExit)
                GameType.BINGO_DUEL -> BingoScreen(mode = mode, onExit = onExit)
                GameType.DRAW_AND_GUESS -> DrawAndGuessScreen(mode = mode, onExit = onExit)
                GameType.REACTION_RACE -> ReactionScreen(mode = mode, onExit = onExit)
                GameType.COUPLE_QUIZ -> CoupleQuizScreen(mode = mode, onExit = onExit)
            }
        }
        composable(DuoPlayRoute.Streak.route) {
            StreakScreen(onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Notes.route) {
            NotesScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Chat.route) {
            ChatScreen(viewModel = hiltViewModel(), onBack = { navController.popBackStack() })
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
            ProfileScreen(onBack = { navController.popBackStack() })
        }
        composable(DuoPlayRoute.Settings.route) {
            SettingsScreen(
                viewModel = hiltViewModel(),
                onBack = { navController.popBackStack() },
                onSignedOut = {
                    navController.navigate(DuoPlayRoute.Onboarding.route) {
                        popUpTo(DuoPlayRoute.Home.route) { inclusive = true }
                    }
                },
            )
        }
    }
}
