package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.selectFeaturedGame
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.components.ChipRow
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.navigation.DuoPlayRoute
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.time.LocalDate

/**
 * Library categories for the Games / Home chip rows (spec §4.3/§4.17).
 * Reuses the Home library grouping: THINKERS → Strategy, WORD_AND_QUIZ
 * splits into Words and Quiz, QUICK → Quick.
 */
enum class GameLibraryCategory {
    STRATEGY,
    WORDS,
    QUIZ,
    QUICK,
}

fun gameLibraryCategory(game: GameType): GameLibraryCategory = when (game) {
    GameType.TIC_TAC_TOE,
    GameType.CONNECT_FOUR,
    GameType.MEMORY_MATCH,
    GameType.DOTS_AND_BOXES,
    GameType.GOMOKU,
    GameType.BATTLESHIP,
    GameType.CHECKERS,
    GameType.REVERSI -> GameLibraryCategory.STRATEGY

    GameType.WORD_DUEL,
    GameType.HANGMAN_DUEL -> GameLibraryCategory.WORDS

    GameType.QUIZ_DUEL,
    GameType.COUPLE_QUIZ -> GameLibraryCategory.QUIZ

    GameType.ROCK_PAPER_SCISSORS,
    GameType.BINGO_DUEL,
    GameType.DRAW_AND_GUESS,
    GameType.REACTION_RACE -> GameLibraryCategory.QUICK
}

@Composable
fun gameLibraryCategoryLabel(category: GameLibraryCategory): String = when (category) {
    GameLibraryCategory.STRATEGY -> stringResource(R.string.duo_redesign_category_strategy)
    GameLibraryCategory.WORDS -> stringResource(R.string.duo_redesign_category_words)
    GameLibraryCategory.QUIZ -> stringResource(R.string.duo_redesign_category_quiz)
    GameLibraryCategory.QUICK -> stringResource(R.string.duo_redesign_category_quick)
}

/**
 * Category colour, as shown in the reference: Strategy / Words in coral,
 * Quiz / Quick in gold. Gold text on the dark plum surface is high
 * contrast (gold is never used as text on a light surface).
 */
@Composable
fun gameLibraryCategoryColor(category: GameLibraryCategory): Color {
    val colors = DuoPlayThemeTokens.colors
    return when (category) {
        GameLibraryCategory.STRATEGY,
        GameLibraryCategory.WORDS -> colors.playerOne

        GameLibraryCategory.QUIZ,
        GameLibraryCategory.QUICK -> colors.reward
    }
}

/** GameType.id -> its vector icon (ids from GameType, drawables ic_game_<id>). */
fun gameIconRes(game: GameType): Int = when (game) {
    GameType.TIC_TAC_TOE -> R.drawable.ic_game_tic_tac_toe
    GameType.CONNECT_FOUR -> R.drawable.ic_game_connect_four
    GameType.MEMORY_MATCH -> R.drawable.ic_game_memory_match
    GameType.ROCK_PAPER_SCISSORS -> R.drawable.ic_game_rock_paper_scissors
    GameType.QUIZ_DUEL -> R.drawable.ic_game_quiz_duel
    GameType.WORD_DUEL -> R.drawable.ic_game_word_duel
    GameType.DOTS_AND_BOXES -> R.drawable.ic_game_dots_and_boxes
    GameType.GOMOKU -> R.drawable.ic_game_gomoku
    GameType.BATTLESHIP -> R.drawable.ic_game_battleship
    GameType.CHECKERS -> R.drawable.ic_game_checkers
    GameType.REVERSI -> R.drawable.ic_game_reversi
    GameType.HANGMAN_DUEL -> R.drawable.ic_game_hangman_duel
    GameType.BINGO_DUEL -> R.drawable.ic_game_bingo_duel
    GameType.DRAW_AND_GUESS -> R.drawable.ic_game_draw_and_guess
    GameType.REACTION_RACE -> R.drawable.ic_game_reaction_race
    GameType.COUPLE_QUIZ -> R.drawable.ic_game_couple_quiz
}

/**
 * The tinted tile behind a game icon — the token tint matching the
 * tint the drawable itself bakes, so the box and the icon blend.
 */
@Composable
fun gameTileTint(game: GameType): Color {
    val colors = DuoPlayThemeTokens.colors
    return when (game) {
        GameType.TIC_TAC_TOE,
        GameType.ROCK_PAPER_SCISSORS,
        GameType.DOTS_AND_BOXES,
        GameType.DRAW_AND_GUESS,
        GameType.REVERSI -> colors.coralTint

        GameType.CONNECT_FOUR,
        GameType.GOMOKU,
        GameType.BATTLESHIP,
        GameType.HANGMAN_DUEL,
        GameType.QUIZ_DUEL,
        GameType.COUPLE_QUIZ -> colors.tealTint

        GameType.MEMORY_MATCH,
        GameType.WORD_DUEL,
        GameType.CHECKERS,
        GameType.BINGO_DUEL,
        GameType.REACTION_RACE -> colors.goldTint
    }
}

/** A game icon, drawn untinted (the drawable carries its own colours). */
@Composable
fun GameIcon(game: GameType, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(id = gameIconRes(game)),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = modifier,
    )
}

/**
 * One game tile in the two-column library grid (spec §4.3): dark card,
 * tinted icon chip, bold title, category label in the category colour
 * (uppercase), muted description. The whole tile is the touch target.
 */
@Composable
fun GameLibraryTile(
    game: GameType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    val category = gameLibraryCategory(game)
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 168.dp),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(DuoPlaySpacing.md),
            verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(gameTileTint(game), DuoPlayShapes.avatarSquare),
                contentAlignment = Alignment.Center,
            ) {
                GameIcon(game, Modifier.size(32.dp))
            }
            Text(
                text = game.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = gameLibraryCategoryLabel(category).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = gameLibraryCategoryColor(category),
            )
            Text(
                text = game.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = colors.bodyText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Games library (spec §4.3, pg-03): header with hearts pill + avatar,
 * search, category chips, teal featured card (the existing Home
 * featured-game pick), then the two-column grid of all 16 games.
 * The bottom nav lives in MainActivity; this screen only reserves
 * clearance for it at the bottom. Every count comes from the real
 * catalogue / view models.
 */
@Composable
fun GamesLibraryScreen(
    viewModel: HomeViewModel,
    onGameClick: (GameType) -> Unit,
    onNavigate: (String) -> Unit,
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        heartsViewModel.refresh()
    }

    val colors = DuoPlayThemeTokens.colors
    val totalGames = GameType.all().size
    val dayOfYear = LocalDate.parse(DateUtils.todayString()).dayOfYear
    val featured = selectFeaturedGame(state.perGame, dayOfYear)
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<GameLibraryCategory?>(null) }

    val categoryOptions = listOf(
        stringResource(R.string.duo_redesign_category_all),
        stringResource(R.string.duo_redesign_category_strategy),
        stringResource(R.string.duo_redesign_category_words),
        stringResource(R.string.duo_redesign_category_quiz),
        stringResource(R.string.duo_redesign_category_quick),
    )
    val strategyLabel = categoryOptions[1]
    val wordsLabel = categoryOptions[2]
    val quizLabel = categoryOptions[3]
    val quickLabel = categoryOptions[4]
    val selectedOption = when (selectedCategory) {
        null -> categoryOptions[0]
        GameLibraryCategory.STRATEGY -> strategyLabel
        GameLibraryCategory.WORDS -> wordsLabel
        GameLibraryCategory.QUIZ -> quizLabel
        GameLibraryCategory.QUICK -> quickLabel
    }
    val filtered = GameType.all().filter { game ->
        val matchesQuery = query.isBlank() ||
            game.title.contains(query, ignoreCase = true)
        val matchesCategory = selectedCategory == null ||
            gameLibraryCategory(game) == selectedCategory
        matchesQuery && matchesCategory
    }
    val filtering = query.isNotBlank() || selectedCategory != null
    val nameOne = state.displayName.ifBlank { stringResource(R.string.games_player_one_name) }
    val openHeartsLabel = stringResource(R.string.duo_redesign_open_hearts)
    val openProfileLabel = stringResource(R.string.duo_redesign_open_profile)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(
                start = DuoPlaySpacing.xl,
                end = DuoPlaySpacing.xl,
                top = DuoPlaySpacing.sm,
                bottom = 104.dp,
            ),
    ) {
        RefHeader(
            eyebrow = stringResource(R.string.duo_redesign_library),
            title = stringResource(R.string.duo_redesign_games),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = openHeartsLabel }
                            .clickable(
                                onClickLabel = openHeartsLabel,
                                role = Role.Button,
                            ) { onNavigate(DuoPlayRoute.Hearts.route) },
                    ) {
                        HeartsPill(balance = heartsState.balance)
                    }
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = openProfileLabel
                            }
                            .clickable(
                                onClickLabel = openProfileLabel,
                                role = Role.Button,
                            ) { onNavigate(DuoPlayRoute.Profile.route) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(colors.playerOne, DuoPlayShapes.avatarSquare),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = nameOne.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                style = MaterialTheme.typography.titleLarge,
                                color = DuoInk,
                            )
                        }
                    }
                }
            },
        )
        // Featured pick + hearts pill come from Home/Hearts loads:
        // a failure banners instead of showing a zero balance and a
        // fallback featured game as if they were real.
        if (state.loadError || heartsState.loadError) {
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            LoadErrorBanner(onRetry = {
                viewModel.refresh()
                heartsViewModel.refresh()
            })
        }
        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        TextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            placeholder = {
                Text(
                    text = stringResource(R.string.duo_redesign_search_games, totalGames),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            },
            leadingIcon = {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.bodyText,
                    modifier = Modifier.size(20.dp),
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            shape = DuoPlayShapes.chip,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surface,
                unfocusedContainerColor = colors.surface,
                disabledContainerColor = colors.surface,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                focusedTextColor = colors.ink,
                unfocusedTextColor = colors.ink,
                cursorColor = colors.playerOne,
            ),
        )
        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        ChipRow(
            options = categoryOptions,
            selected = selectedOption,
            onSelected = { option ->
                selectedCategory = when (option) {
                    strategyLabel -> GameLibraryCategory.STRATEGY
                    wordsLabel -> GameLibraryCategory.WORDS
                    quizLabel -> GameLibraryCategory.QUIZ
                    quickLabel -> GameLibraryCategory.QUICK
                    else -> null
                }
            },
        )

        if (!filtering) {
            Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
            // Featured card: teal hero, plum text on teal (5.29:1, the
            // same pairing as the teal PlayerChip mark).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.playerTwo, DuoPlayShapes.card)
                    .padding(DuoPlaySpacing.lg),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .background(Color.White, DuoPlayShapes.chip)
                                .padding(
                                    horizontal = DuoPlaySpacing.sm,
                                    vertical = DuoPlaySpacing.xxs,
                                ),
                        ) {
                            Text(
                                text = stringResource(R.string.duo_redesign_featured_this_week),
                                style = MaterialTheme.typography.labelMedium,
                                color = DuoInk,
                            )
                        }
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                        Text(
                            text = featured.title,
                            style = MaterialTheme.typography.headlineLarge,
                            color = DuoInk,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                        Text(
                            text = featured.tagline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = DuoInk.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                        Box(
                            modifier = Modifier
                                .background(Color.White, DuoPlayShapes.chip)
                                .padding(
                                    horizontal = DuoPlaySpacing.lg,
                                    vertical = DuoPlaySpacing.sm,
                                )
                                .heightIn(min = 48.dp)
                                .clickable(
                                    onClickLabel = stringResource(R.string.duo_redesign_play),
                                    role = Role.Button,
                                ) { onGameClick(featured) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.duo_redesign_play),
                                style = MaterialTheme.typography.titleMedium,
                                color = DuoInk,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.md))
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .background(Color.White.copy(alpha = 0.18f), DuoPlayShapes.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        GameIcon(featured, Modifier.size(56.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.duo_redesign_all_games),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
            Text(
                text = stringResource(R.string.duo_redesign_games_count, filtered.size),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
        if (filtered.isEmpty()) {
            Column(modifier = Modifier.padding(vertical = DuoPlaySpacing.lg)) {
                Text(
                    text = stringResource(R.string.duo_redesign_no_games_match),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                Text(
                    text = stringResource(R.string.duo_redesign_try_a_different_search),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        } else {
            filtered.chunked(2).forEach { rowGames ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    rowGames.forEach { game ->
                        GameLibraryTile(
                            game = game,
                            onClick = { onGameClick(game) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowGames.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            }
        }
    }
}
