package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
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
import com.duoplay.app.core.util.HomeGameGroup
import com.duoplay.app.core.util.homeLibraryGroups
import com.duoplay.app.core.util.selectFeaturedGame
import com.duoplay.app.core.util.selectQuickDuels
import com.duoplay.app.core.util.totalGames
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.GameTile
import com.duoplay.app.presentation.components.GameTileVariant
import com.duoplay.app.presentation.navigation.DuoPlayRoute
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.time.LocalDate
import java.time.LocalTime

/** Light text on the plum lid, in both modes (dark ink is the same value). */
private val LidText = Color(0xFFF6F4FB)

/** GameType.id -> its vector icon (ids from GameType, drawables ic_game_<id>). */
private fun gameIconRes(game: GameType): Int = when (game) {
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
private fun gameTileTint(game: GameType): Color {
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
private fun GameIcon(game: GameType, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(id = gameIconRes(game)),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = modifier,
    )
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    val colors = DuoPlayThemeTokens.colors
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = colors.sectionLabel,
        modifier = modifier.padding(start = 2.dp),
    )
}

/**
 * Home (Phase 6, Workstream C): the plum game-box lid with the couple
 * and the score bar first, then one wide featured tile (data-driven:
 * most-played, or the daily pick), two medium duel tiles, and the
 * library grouped by type as list rows — never a grid of identical
 * rounded cards. All data is real: couple names, streak, hearts,
 * score and most-played game come from the view models.
 *
 * Kept from before: the ON_RESUME refresh, the offline/online pairing
 * prompts, the daily challenge / tasks claims, and every navigation
 * destination (bottom nav plus Stats / Shop / Treats / Settings).
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onGameClick: (GameType) -> Unit,
    onNavigate: (String) -> Unit,
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val hour = LocalTime.now().hour
    // Refresh on return (Phase 4 item 10): a game finished elsewhere,
    // a claim made on this screen, or a pairing change must be visible
    // without a manual pull. Home is the screen the user returns to
    // most, and its challenge/task progress only moves when games are
    // recorded, so a stale Home would hide real progress.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        heartsViewModel.refresh()
    }

    val colors = DuoPlayThemeTokens.colors
    // The daily pick rotates with the UTC day (the same UTC-date rule
    // the streak uses), so both phones agree on the featured game.
    val dayOfYear = LocalDate.parse(DateUtils.todayString()).dayOfYear
    val featured = selectFeaturedGame(state.perGame, dayOfYear)
    val hasHistory = state.perGame.values.any { totalGames(it) > 0 }
    val duels = selectQuickDuels(featured)
    val library = homeLibraryGroups(featured, duels)
    var libraryExpanded by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.background,
        bottomBar = {
            NavigationBar(containerColor = colors.surface) {
                val itemColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.buttonFill,
                    selectedTextColor = colors.buttonFill,
                    // Inactive nav labels use #6E6884 (4.84:1), not the
                    // old #8A84A0 (3.27:1, fails AA) — see DuoPlayPalette.
                    unselectedIconColor = colors.navigationInactiveLabel,
                    unselectedTextColor = colors.navigationInactiveLabel,
                    indicatorColor = colors.coralTint,
                )
                NavigationBarItem(
                    selected = true,
                    onClick = {},
                    icon = { Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.home)) },
                    label = { Text(stringResource(R.string.home)) },
                    colors = itemColors,
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Streak.route) },
                    icon = { Icon(Icons.Filled.LocalFireDepartment, contentDescription = stringResource(R.string.streak)) },
                    label = { Text(stringResource(R.string.streak)) },
                    colors = itemColors,
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Notes.route) },
                    icon = { Icon(Icons.Filled.Note, contentDescription = stringResource(R.string.notes)) },
                    label = { Text(stringResource(R.string.notes)) },
                    colors = itemColors,
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Chat.route) },
                    icon = { Icon(Icons.Filled.Chat, contentDescription = stringResource(R.string.chat)) },
                    label = { Text(stringResource(R.string.chat)) },
                    colors = itemColors,
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Profile.route) },
                    icon = { Icon(Icons.Filled.Person, contentDescription = stringResource(R.string.profile)) },
                    label = { Text(stringResource(R.string.profile)) },
                    colors = itemColors,
                )
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            // ---- Plum lid: the game-box lid ----
            val isPaired = state.pair?.archivedAtEpochMs == null && state.pair != null
            val nameOne = state.displayName.ifBlank { "Player One" }
            val nameTwo = state.partnerDisplayName ?: "Player Two"
            val headToHead = state.headToHead
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        // In dark mode the lid becomes the screen
                        // background (DESIGN_NOTE.md): a light text
                        // block on dark, with a marigold eyebrow.
                        if (colors.isDark) colors.background else colors.ink,
                        RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp),
                    )
                    .padding(
                        start = DuoPlaySpacing.xl,
                        end = DuoPlaySpacing.xl,
                        top = DuoPlaySpacing.sm,
                        bottom = DuoPlaySpacing.lg,
                    ),
            ) {
                Column {
                    Text(
                        text = "DuoPlay · ${viewModel.greeting(hour)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.reward,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                    Text(
                        text = buildAnnotatedString {
                            append("You two, ")
                            withStyle(SpanStyle(color = colors.reward)) {
                                append("game on.")
                            }
                        },
                        style = MaterialTheme.typography.headlineLarge,
                        color = LidText,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    if (isPaired) {
                        // Couple: square coral avatar + X for player
                        // one, circular teal avatar + O for player two.
                        // The shape and the mark identify the players
                        // alongside the colour (never colour alone).
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlayerAvatar(
                                initial = nameOne.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                playerOne = true,
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                            PlayerAvatar(
                                initial = nameTwo.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                playerOne = false,
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(SpanStyle(color = colors.playerOne)) {
                                            append(nameOne)
                                        }
                                        append(" vs ")
                                        withStyle(SpanStyle(color = colors.playerTwo)) {
                                            append(nameTwo)
                                        }
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = LidText,
                                )
                                Text(
                                    text = if (headToHead != null) {
                                        "${headToHead.winsOne} wins · ${headToHead.winsTwo} wins · ${headToHead.draws} draws"
                                    } else {
                                        "No games played yet"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LidText.copy(alpha = 0.72f),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                        // Proportional score bar.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .background(LidText.copy(alpha = 0.16f), DuoPlayShapes.chip),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight((headToHead?.winsOne ?: 0).coerceAtLeast(1).toFloat())
                                    .height(10.dp)
                                    .background(colors.playerOne, DuoPlayShapes.chip),
                            )
                            Box(
                                modifier = Modifier
                                    .weight((headToHead?.winsTwo ?: 0).coerceAtLeast(1).toFloat())
                                    .height(10.dp)
                                    .background(colors.playerTwo, DuoPlayShapes.chip),
                            )
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlayerAvatar(
                                initial = nameOne.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                playerOne = true,
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                            Text(stringResource(R.string.home_pair_with_your_partner_to_play_together),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LidText.copy(alpha = 0.72f),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                        // Streak chip (flame is decorative; the text
                        // carries the number).
                        Row(
                            modifier = Modifier
                                .background(
                                    LidText.copy(alpha = 0.12f),
                                    DuoPlayShapes.chip,
                                )
                                .border(1.dp, LidText.copy(alpha = 0.22f), DuoPlayShapes.chip)
                                .clickable { onNavigate(DuoPlayRoute.Streak.route) }
                                .padding(
                                    horizontal = DuoPlaySpacing.sm,
                                    vertical = DuoPlaySpacing.xs,
                                )
                                .heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.LocalFireDepartment,
                                contentDescription = null,
                                tint = colors.reward,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                            Text(
                                text = "${state.streak?.currentDays ?: 0}-day streak",
                                style = MaterialTheme.typography.titleSmall,
                                color = LidText,
                            )
                        }
                        // Hearts chip: marigold fill, always plum text.
                        Row(
                            modifier = Modifier
                                .background(colors.reward, DuoPlayShapes.chip)
                                .clickable { onNavigate(DuoPlayRoute.Shop.route) }
                                .padding(
                                    horizontal = DuoPlaySpacing.sm,
                                    vertical = DuoPlaySpacing.xs,
                                )
                                .heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = colors.rewardText,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                            Text(
                                text = "${heartsState.balance} hearts",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.rewardText,
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = DuoPlaySpacing.xl,
                        end = DuoPlaySpacing.xl,
                        top = DuoPlaySpacing.lg,
                        bottom = DuoPlaySpacing.md,
                    ),
            ) {
                // ---- Pairing prompt (unpaired / archived pair) ----
                // An archived pair is not a live pairing: the card
                // offers pairing again instead of claiming to be
                // paired, while history still shows below.
                if (state.pair == null || state.pair?.archivedAtEpochMs != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = DuoPlayShapes.card,
                        colors = CardDefaults.cardColors(containerColor = colors.paper),
                    ) {
                        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                            if (state.pair != null) {
                                Text(stringResource(R.string.home_you_unpaired),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                )
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                                Text(stringResource(R.string.home_your_shared_matches_notes_and_chat_are_s),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                                DuoButton(
                                    text = "Pair again",
                                    onClick = { onNavigate(DuoPlayRoute.Pairing.route) },
                                )
                            } else {
                                Text(stringResource(R.string.no_partner_yet),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.ink,
                                )
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                                Text(stringResource(R.string.home_pair_with_your_partner_to_share_games_st),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                                DuoButton(
                                    text = "Pair now",
                                    onClick = { onNavigate(DuoPlayRoute.Pairing.route) },
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                } else if (state.pair!!.inviteCode.isNotBlank() && state.partnerDisplayName == null) {
                    // An online pair shows its invite code (a local
                    // pair has no invite code to show).
                    Text(
                        text = "Playing together since day one. Invite code: ${state.pair!!.inviteCode}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                }

                // ---- Featured game ----
                SectionLabel("Featured tonight")
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                GameTile(
                    title = featured.title,
                    subtitle = "${featured.minutes} min · " +
                        if (hasHistory) "Your most-played duel." else "Today's pick.",
                    variant = GameTileVariant.Featured,
                    onClick = { onGameClick(featured) },
                    tint = gameTileTint(featured),
                    icon = { GameIcon(featured, Modifier.size(48.dp)) },
                )

                // ---- Quick duels ----
                Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                SectionLabel("Quick duels")
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                    duels.forEach { game ->
                        GameTile(
                            title = game.title,
                            subtitle = "${game.minutes} min",
                            variant = GameTileVariant.Medium,
                            onClick = { onGameClick(game) },
                            tint = gameTileTint(game),
                            modifier = Modifier.weight(1f),
                            icon = { GameIcon(game, Modifier.size(36.dp)) },
                        )
                    }
                }

                // ---- Library, grouped by type as list rows ----
                val groupsToShow = if (libraryExpanded) {
                    library
                } else {
                    library.entries.take(1)
                        .associate { it.key to it.value.take(2) }
                }
                groupsToShow.forEach { (group, games) ->
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                    SectionLabel(
                        when (group) {
                            HomeGameGroup.THINKERS -> "Thinkers"
                            HomeGameGroup.WORD_AND_QUIZ -> "Word & quiz"
                            HomeGameGroup.QUICK -> "Quick duels"
                        },
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                    Column(verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                        games.forEach { game ->
                            GameTile(
                                title = game.title,
                                subtitle = game.tagline,
                                variant = GameTileVariant.Row,
                                onClick = { onGameClick(game) },
                                tint = gameTileTint(game),
                                trailing = "${game.minutes} min",
                                icon = { GameIcon(game, Modifier.size(36.dp)) },
                            )
                        }
                    }
                }

                Text(
                    text = if (libraryExpanded) "Show less" else "See all 16 games ›",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.buttonFill,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { libraryExpanded = !libraryExpanded }
                        .padding(vertical = DuoPlaySpacing.sm),
                )

                // ---- Daily challenge + tasks (claims kept) ----
                state.challenge?.let { challenge ->
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = DuoPlayShapes.card,
                        colors = CardDefaults.cardColors(containerColor = colors.paper),
                    ) {
                        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                            Text(stringResource(R.string.daily_challenge),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.sectionLabel,
                            )
                            Text(
                                text = challenge.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = challenge.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                            Text(
                                text = "Progress ${challenge.progress}/${challenge.targetCount}  |  Reward ${challenge.xpReward} XP",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                            if (challenge.isDone) {
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                                DuoButton(
                                    text = "Claim ${HeartsEngine.DAILY_CHALLENGE} hearts",
                                    onClick = {
                                        heartsViewModel.claimChallengeReward(DateUtils.todayString())
                                    },
                                )
                            }
                        }
                    }
                }

                if (state.tasks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = DuoPlayShapes.card,
                        colors = CardDefaults.cardColors(containerColor = colors.paper),
                    ) {
                        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                            Text(stringResource(R.string.home_daily_tasks),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            state.tasks.forEach { task ->
                                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.ink,
                                )
                                Text(
                                    text = "Progress ${task.progress}/${task.targetCount}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                                if (task.isDone) {
                                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                                    DuoButton(
                                        text = "Claim ${HeartsEngine.DAILY_TASK} hearts",
                                        onClick = {
                                            heartsViewModel.claimTaskReward(
                                                task.id,
                                                DateUtils.todayString(),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // ---- Other destinations ----
                Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                    DuoButton(
                        text = "Stats",
                        onClick = { onNavigate(DuoPlayRoute.Stats.route) },
                        primary = false,
                        modifier = Modifier.weight(1f),
                    )
                    DuoButton(
                        text = "Settings",
                        onClick = { onNavigate(DuoPlayRoute.Settings.route) },
                        primary = false,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                    DuoButton(
                        text = "Themes Shop",
                        onClick = { onNavigate(DuoPlayRoute.Shop.route) },
                        primary = false,
                        modifier = Modifier.weight(1f),
                    )
                    DuoButton(
                        text = "Treats and Dares",
                        onClick = { onNavigate(DuoPlayRoute.Treats.route) },
                        primary = false,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/**
 * A player's lid avatar: rounded square + X for player one, circle + O
 * for player two. The shape and the mark identify the player alongside
 * the colour. The initial is plum on the player fill (4.65:1 on coral,
 * 5.29:1 on teal — better than white, which is only 3.49:1 / 3.07:1),
 * as in [PlayerChip].
 */
@Composable
private fun PlayerAvatar(initial: String, playerOne: Boolean, modifier: Modifier = Modifier) {
    val colors = DuoPlayThemeTokens.colors
    val fill = if (playerOne) colors.playerOne else colors.playerTwo
    val shape = if (playerOne) DuoPlayShapes.avatarSquare else DuoPlayShapes.avatarCircle
    Box(modifier = modifier.size(52.dp)) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(fill, shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.headlineMedium,
                color = DuoInk,
            )
        }
        Box(
            modifier = Modifier
                .size(22.dp)
                .offset(x = 4.dp, y = 4.dp)
                .align(Alignment.BottomEnd)
                .background(LidText, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (playerOne) "X" else "O",
                style = MaterialTheme.typography.labelMedium,
                color = fill,
            )
        }
    }
}
