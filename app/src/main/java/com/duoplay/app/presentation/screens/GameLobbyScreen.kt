package com.duoplay.app.presentation.screens

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.components.ChipRow
import com.duoplay.app.presentation.components.ModeRow
import com.duoplay.app.presentation.components.PrimaryButton

// Only Rock Paper Scissors takes a best-of length: its engine builds the
// series from it. Reaction Race is always first to 4 (best of 7) and the
// other series games have fixed round counts (5 rounds), so no picker.
private val bestOfGames = setOf(GameType.ROCK_PAPER_SCISSORS)

/**
 * Game details (spec §4.4, pg-04) — the restyled lobby, same route
 * `lobby/{gameId}` and the same `onPlay(mode, difficulty, bestOf)`
 * wiring. No behaviour change: mode defaults to Local, difficulty to
 * Medium, best-of only for Rock Paper Scissors.
 *
 * Turn style is derived from the game's known mechanics (there is no
 * per-game turn-style field): Reaction Race is real-time, Rock Paper
 * Scissors is simultaneous, every other game is strict turns.
 * Duration comes from the game's real `minutes` metadata.
 */
@Composable
fun GameLobbyScreen(
    game: GameType,
    onBack: () -> Unit,
    onPlay: (GameMode, BotDifficulty, Int) -> Unit,
) {
    var mode by remember { mutableStateOf(GameMode.LOCAL) }
    var difficulty by remember { mutableStateOf(BotDifficulty.MEDIUM) }
    var bestOf by rememberSaveable { mutableStateOf(3) }

    val colors = DuoPlayThemeTokens.colors
    val context = LocalContext.current
    val shareText = stringResource(
        R.string.duo_redesign_share_game_text,
        game.title,
        game.tagline,
    )
    val shareChooserTitle = stringResource(R.string.duo_redesign_share_game_chooser)
    val backLabel = stringResource(R.string.back)
    val shareLabel = stringResource(R.string.duo_redesign_share_game)
    val category = gameLibraryCategory(game)
    val categoryLabel = gameLibraryCategoryLabel(category)
    // Hero fill: the game's existing accent family (the same family
    // gameTileTint uses) as a full fill — coral / teal / gold.
    // Plum text on each fill meets the contrast bar (4.65:1 on coral,
    // 5.29:1 on teal, higher on gold), the same pairing as PlayerChip.
    val heroFill = when (game) {
        GameType.TIC_TAC_TOE,
        GameType.ROCK_PAPER_SCISSORS,
        GameType.DOTS_AND_BOXES,
        GameType.DRAW_AND_GUESS,
        GameType.REVERSI -> colors.playerOne

        GameType.CONNECT_FOUR,
        GameType.GOMOKU,
        GameType.BATTLESHIP,
        GameType.HANGMAN_DUEL,
        GameType.QUIZ_DUEL,
        GameType.COUPLE_QUIZ -> colors.playerTwo

        GameType.MEMORY_MATCH,
        GameType.WORD_DUEL,
        GameType.CHECKERS,
        GameType.BINGO_DUEL,
        GameType.REACTION_RACE -> colors.reward
    }
    val turnStyle = when (game) {
        GameType.REACTION_RACE -> stringResource(R.string.duo_redesign_real_time)
        GameType.ROCK_PAPER_SCISSORS -> stringResource(R.string.duo_redesign_simultaneous_picks)
        else -> stringResource(R.string.duo_redesign_strict_turns)
    }
    val startLabel = when (mode) {
        GameMode.ONLINE -> stringResource(R.string.duo_redesign_start_online_match)
        GameMode.LOCAL -> stringResource(R.string.duo_redesign_start_local_match)
        GameMode.BOT -> stringResource(R.string.duo_redesign_start_practice_match)
    }
    val bestOfOptions = listOf(1, 3, 5, 7).map { value ->
        stringResource(R.string.duo_redesign_best_of_value, value)
    }
    val bestOfSelected = stringResource(R.string.duo_redesign_best_of_value, bestOf)
    val easyLabel = stringResource(R.string.duo_redesign_easy)
    val mediumLabel = stringResource(R.string.duo_redesign_medium)
    val hardLabel = stringResource(R.string.duo_redesign_hard)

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
        // ---- Top bar: back circle, centered title, share circle ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.surface, CircleShape)
                    .clickable(onClickLabel = backLabel, role = Role.Button) { onBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.ArrowBack,
                    contentDescription = backLabel,
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.duo_redesign_game_details),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.surface, CircleShape)
                    .clickable(onClickLabel = shareLabel, role = Role.Button) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(
                            Intent.createChooser(intent, shareChooserTitle),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = shareLabel,
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        // ---- Hero card in the game's accent colour ----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroFill, DuoPlayShapes.card)
                .padding(DuoPlaySpacing.lg),
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .background(DuoInk, DuoPlayShapes.chip)
                            .padding(
                                horizontal = DuoPlaySpacing.sm,
                                vertical = DuoPlaySpacing.xxs,
                            ),
                    ) {
                        Text(
                            text = categoryLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(DuoInk, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                    ) {
                        GameIcon(game, Modifier.size(36.dp))
                    }
                }
                Spacer(modifier = Modifier.height(48.dp))
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = DuoInk,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                Text(
                    text = game.tagline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = DuoInk.copy(alpha = 0.85f),
                )
            }
        }

        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        // ---- Three stat mini-cards ----
        Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
            LobbyStatCard(
                icon = Icons.Filled.People,
                iconTint = colors.playerOne,
                value = stringResource(R.string.duo_redesign_two_players),
                modifier = Modifier.weight(1f),
            )
            LobbyStatCard(
                icon = Icons.Filled.Sync,
                iconTint = colors.playerTwo,
                value = turnStyle,
                modifier = Modifier.weight(1f),
            )
            LobbyStatCard(
                icon = Icons.Filled.AccessTime,
                iconTint = colors.reward,
                value = stringResource(R.string.duo_redesign_duration_minutes, game.minutes),
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        // Description paragraph: the model has no longer per-game
        // description than the tagline (already the hero subtitle),
        // so this reuses the old lobby's duration line instead of
        // repeating the tagline verbatim.
        Text(
            text = stringResource(R.string.duo_redesign_about_minutes, game.minutes),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.bodyText,
        )

        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        Text(
            text = stringResource(R.string.duo_redesign_choose_a_mode),
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
        Column(verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
            if (game.supportsOnline) {
                ModeRow(
                    icon = Icons.Filled.Wifi,
                    title = stringResource(R.string.duo_redesign_online_with_your_partner),
                    // No presence source exists in the app (no
                    // partner-online state in any ViewModel), so the
                    // subtitle never claims the partner is online:
                    // it uses the spec's own offline copy.
                    subtitle = stringResource(R.string.duo_redesign_invite_your_partner),
                    selected = mode == GameMode.ONLINE,
                    onClick = { mode = GameMode.ONLINE },
                    tint = colors.tealTint,
                )
            }
            ModeRow(
                icon = Icons.Filled.PhoneAndroid,
                title = stringResource(R.string.duo_redesign_local_on_this_phone),
                subtitle = stringResource(R.string.duo_redesign_pass_the_phone),
                selected = mode == GameMode.LOCAL,
                onClick = { mode = GameMode.LOCAL },
                tint = colors.coralTint,
            )
            if (game.supportsBot) {
                ModeRow(
                    icon = Icons.Filled.SmartToy,
                    title = stringResource(R.string.duo_redesign_practice_vs_bot),
                    subtitle = stringResource(R.string.duo_redesign_choose_a_difficulty),
                    selected = mode == GameMode.BOT,
                    onClick = { mode = GameMode.BOT },
                    tint = colors.goldTint,
                ) {
                    // Difficulty pills inside the bot row, shown when
                    // it is selected. Easy selected = gold filled;
                    // Medium / Hard selected = white pill.
                    Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                        DifficultyPill(
                            label = easyLabel,
                            selected = difficulty == BotDifficulty.EASY,
                            goldWhenSelected = true,
                            onClick = { difficulty = BotDifficulty.EASY },
                            modifier = Modifier.weight(1f),
                        )
                        DifficultyPill(
                            label = mediumLabel,
                            selected = difficulty == BotDifficulty.MEDIUM,
                            goldWhenSelected = false,
                            onClick = { difficulty = BotDifficulty.MEDIUM },
                            modifier = Modifier.weight(1f),
                        )
                        DifficultyPill(
                            label = hardLabel,
                            selected = difficulty == BotDifficulty.HARD,
                            goldWhenSelected = false,
                            onClick = { difficulty = BotDifficulty.HARD },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        if (game in bestOfGames) {
            Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
            Text(
                text = stringResource(R.string.best_of),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            ChipRow(
                options = bestOfOptions,
                selected = bestOfSelected,
                onSelected = { option ->
                    val index = bestOfOptions.indexOf(option)
                    if (index >= 0) {
                        bestOf = listOf(1, 3, 5, 7)[index]
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(DuoPlaySpacing.xl))
        PrimaryButton(
            text = startLabel,
            onClick = { onPlay(mode, difficulty, bestOf) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** One of the three stat mini-cards under the hero: icon + value. */
@Composable
private fun LobbyStatCard(
    icon: ImageVector,
    iconTint: Color,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = modifier
            .background(colors.surface, DuoPlayShapes.card)
            .padding(
                horizontal = DuoPlaySpacing.sm,
                vertical = DuoPlaySpacing.md,
            )
            .heightIn(min = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
            textAlign = TextAlign.Center,
        )
    }
}

/** Difficulty pill inside the bot mode row. */
@Composable
private fun DifficultyPill(
    label: String,
    selected: Boolean,
    goldWhenSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    val background = when {
        selected && goldWhenSelected -> colors.reward
        selected -> Color.White
        else -> colors.surfaceElevated
    }
    val textColor = when {
        selected -> DuoInk
        else -> colors.ink
    }
    Box(
        modifier = modifier
            .background(background, DuoPlayShapes.chip)
            .then(
                if (!selected) {
                    Modifier.border(1.dp, colors.line, DuoPlayShapes.chip)
                } else {
                    Modifier
                },
            )
            .padding(vertical = DuoPlaySpacing.sm)
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = label, role = Role.Button) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = textColor,
            textAlign = TextAlign.Center,
        )
    }
}
