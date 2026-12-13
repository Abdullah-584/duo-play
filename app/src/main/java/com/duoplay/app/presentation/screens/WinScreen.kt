package com.duoplay.app.presentation.screens

import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.util.WinOutcome
import com.duoplay.app.core.util.mapWinResult
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.components.CrownBadge
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.fill
import com.duoplay.app.presentation.components.mark
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.WinViewModel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Full-screen result (v1.18 UX Pilot redesign, spec §4.6 / pg-08):
 * "Match complete" gold pill top-center, X close top-left, gold
 * trophy badge with static confetti dots, "{Winner} wins!" headline,
 * the final-score card with a crown on the winner's avatar, the
 * hearts and streak mini-cards, the rewards breakdown, coral Rematch
 * and dark Return home buttons, and the head-to-head statistics link.
 *
 * Every outcome gets a proper result state, not just wins: a draw is
 * a calm state with both players' hearts, and a bot win is a loss
 * state for the human (no trophy, no confetti, one heart for playing).
 *
 * The amounts shown are the real economy values from [mapWinResult]
 * (win vs partner 10, win vs bot 5, draw 3, loss 1). The reference
 * shows a 20 + 5 Hearts split; that split does not exist in the app,
 * so the breakdown rows carry the real outcome amount and the real
 * total, never invented numbers. Per-match XP (v1.19, Fix 2) IS real
 * now: award_match_xp banks it server-side (win 40, draw 20, loss
 * 10, bot win 20) and the teal star card shows the banked value the
 * function returned — hidden until it lands, never a guess.
 *
 * The [gameViewModel] is the game screen's own instance (scoped to
 * the game back-stack entry), so the player names are the same ones
 * the game used. Back is consumed (as the old dialog was
 * non-dismissible): Rematch and Home are the exits.
 */
@Composable
fun WinScreen(
    game: GameType,
    winner: PlayerId?,
    scoreOne: Int,
    scoreTwo: Int,
    /** Detail line from the game screen; kept for call-site compatibility (the subtitle now carries game + best-of + partner). */
    detail: String,
    mode: GameMode,
    bestOf: Int,
    gameViewModel: GameViewModel?,
    onRematch: () -> Unit,
    onHome: () -> Unit,
    onStats: () -> Unit,
    winViewModel: WinViewModel = hiltViewModel(),
) {
    val colors = DuoPlayThemeTokens.colors
    // The game screen's names (its view model is scoped to the game
    // back-stack entry); role labels when there is no game view model.
    val fallbackNameOne = stringResource(R.string.games_player_one_name)
    val fallbackNameTwo = stringResource(R.string.games_player_two_name)
    val nameOne by (gameViewModel?.playerOneName ?: remember {
        MutableStateFlow(fallbackNameOne)
    }).collectAsState()
    val nameTwo by (gameViewModel?.playerTwoName ?: remember {
        MutableStateFlow(fallbackNameTwo)
    }).collectAsState()
    val streakDays by winViewModel.streakDays.collectAsState()
    val streakLoadError by winViewModel.loadError.collectAsState()
    // XP this match banked for this device's user (v1.19, Fix 2):
    // the real value award_match_xp returned. Null until the award
    // lands or when it failed — the card is then hidden rather than
    // showing an invented number.
    val xpGained by (gameViewModel?.lastMatchXpGained ?: remember {
        MutableStateFlow<Int?>(null)
    }).collectAsState()
    val result = remember(winner, mode, nameOne, nameTwo) {
        mapWinResult(winner, mode, nameOne, nameTwo)
    }
    // One win buzz as the result appears (Phase 5): the helper itself
    // no-ops when the Haptics setting is off.
    val haptics = gameViewModel?.let { rememberGatedHaptics(it.hapticsEnabled) }
    LaunchedEffect(Unit) { haptics?.win() }

    // One short confetti burst (~900 ms, plays once) for a human win,
    // gated on the system animation setting. After the burst the field
    // is hidden, never looped.
    val animationsEnabled = rememberAnimationsEnabled()
    val confettiProgress = remember { Animatable(0f) }
    var confettiVisible by remember {
        mutableStateOf(result.showConfetti && animationsEnabled)
    }
    LaunchedEffect(Unit) {
        if (result.showConfetti && animationsEnabled) {
            confettiProgress.animateTo(1f, tween(900))
            confettiVisible = false
        }
    }

    // The old dialog could not be dismissed: back does nothing here,
    // Rematch and Home are the exits.
    BackHandler(enabled = true) { }

    val winnerSide = when (result.winner) {
        PlayerId.ONE -> PlayerSide.ONE
        PlayerId.TWO -> PlayerSide.TWO
        null -> null
    }
    // Seat two is the bot in bot mode, never the partner's name.
    val nameTwoDisplay = if (mode == GameMode.BOT) stringResource(R.string.bot) else nameTwo
    val subtitle = if (mode == GameMode.BOT) {
        stringResource(R.string.games_win_subtitle_bot, game.title, bestOf)
    } else {
        stringResource(R.string.games_win_subtitle_with, game.title, bestOf, nameTwo)
    }
    val headline = if (result.outcome == WinOutcome.DRAW) {
        result.headlineName
    } else {
        "${result.headlineName} ${result.headlineAccent}"
    }
    val breakdownLabel = when (result.outcome) {
        WinOutcome.DRAW -> stringResource(R.string.games_win_match_draw)
        WinOutcome.BOT_WIN -> stringResource(R.string.games_win_match_participation)
        WinOutcome.PLAYER_ONE_WIN, WinOutcome.PLAYER_TWO_WIN ->
            stringResource(R.string.games_win_match_win)
    }
    val heartsText = if (result.heartsEarned == 1) {
        stringResource(R.string.games_win_heart_amount, result.heartsEarned)
    } else {
        stringResource(R.string.games_win_hearts_amount, result.heartsEarned)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        if (confettiVisible) {
            ConfettiBurst(
                progress = confettiProgress.value,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .align(Alignment.TopCenter),
            )
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = DuoPlaySpacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.surface, CircleShape)
                            .border(1.dp, colors.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClick = onHome) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.games_close),
                                tint = colors.ink,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Gold pill: marigold fill, always plum text.
                        Box(
                            modifier = Modifier
                                .background(colors.reward, DuoPlayShapes.chip)
                                .padding(
                                    horizontal = DuoPlaySpacing.md,
                                    vertical = DuoPlaySpacing.xs,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.games_match_complete),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.rewardText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.size(48.dp))
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                // Trophy badge: dark gold ring circle with a gold
                // trophy icon, small static confetti dots (coral /
                // teal / gold) around it. Draws and bot losses keep
                // their existing marks instead of the trophy.
                Box(
                    modifier = Modifier.size(208.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (result.showTrophy) {
                        val dots = listOf(
                            Triple(-88.dp, -72.dp, 8.dp) to colors.playerOne,
                            Triple(80.dp, -80.dp, 10.dp) to colors.reward,
                            Triple(-92.dp, 8.dp, 8.dp) to colors.playerTwo,
                            Triple(88.dp, 16.dp, 8.dp) to colors.reward,
                            Triple(-72.dp, 76.dp, 10.dp) to colors.playerTwo,
                            Triple(72.dp, 80.dp, 8.dp) to colors.playerOne,
                            Triple(8.dp, -92.dp, 8.dp) to colors.playerTwo,
                            Triple(-8.dp, 92.dp, 8.dp) to colors.reward,
                        )
                        for ((offset, dotColor) in dots) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .offset(x = offset.first, y = offset.second)
                                    .size(offset.third)
                                    .background(dotColor, CircleShape),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .background(
                                if (result.showTrophy) colors.goldTint else colors.paper,
                                CircleShape,
                            )
                            .then(
                                if (result.showTrophy) {
                                    Modifier.border(2.dp, colors.reward, CircleShape)
                                } else {
                                    Modifier
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            result.showTrophy -> Icon(
                                painter = painterResource(id = R.drawable.ic_achievement_5_wins),
                                contentDescription = stringResource(R.string.cd_trophy),
                                tint = Color.Unspecified,
                                modifier = Modifier.size(56.dp),
                            )
                            result.outcome == WinOutcome.DRAW -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "X",
                                    style = MaterialTheme.typography.displayLarge,
                                    color = colors.playerOne,
                                )
                                Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
                                Text(
                                    text = "O",
                                    style = MaterialTheme.typography.displayLarge,
                                    color = colors.playerTwo,
                                )
                            }
                            else -> Text(
                                text = "O",
                                style = MaterialTheme.typography.displayLarge,
                                color = colors.playerTwo,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                Text(
                    text = headline,
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xl))
                // Final-score card: winner avatar with a gold crown
                // badge, "N—M" huge, "FINAL SCORE" letterspaced,
                // loser avatar.
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(DuoPlaySpacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WinAvatarColumn(
                            side = PlayerSide.ONE,
                            name = nameOne,
                            isWinner = winnerSide == PlayerSide.ONE,
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$scoreOne—$scoreTwo",
                                style = MaterialTheme.typography.headlineLarge,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.games_win_final_score),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 2.sp,
                                ),
                                color = colors.sectionLabel,
                            )
                        }
                        WinAvatarColumn(
                            side = PlayerSide.TWO,
                            name = nameTwoDisplay,
                            isWinner = winnerSide == PlayerSide.TWO,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
                ) {
                    // Hearts earned, from the real economy value.
                    WinStatCard(
                        icon = {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = colors.playerOne,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        value = "+${result.heartsEarned}",
                        label = stringResource(R.string.games_win_hearts_earned),
                        modifier = Modifier.weight(1f),
                    )
                    // Day streak, from the real WinViewModel value;
                    // no streak yet when there is no active pair.
                    WinStatCard(
                        icon = {
                            Icon(
                                Icons.Filled.LocalFireDepartment,
                                contentDescription = null,
                                tint = colors.reward,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        value = streakDays?.toString()
                            ?: stringResource(R.string.games_win_no_streak),
                        label = stringResource(R.string.games_win_day_streak),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (streakLoadError) {
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    LoadErrorBanner(onRetry = { winViewModel.refresh() })
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                // XP gained (v1.19, Fix 2): the REAL banked value from
                // award_match_xp, shown only once it has landed. A
                // teal star card: teal tint background, teal star,
                // plum/ink text. Hidden while null — never a guess.
                if (xpGained != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = DuoPlayShapes.card,
                        colors = CardDefaults.cardColors(containerColor = colors.tealTint),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(DuoPlaySpacing.md),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = null,
                                tint = colors.playerTwo,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
                            Text(
                                text = stringResource(R.string.games_win_xp_amount, xpGained ?: 0),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.playerTwoText,
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
                            Text(
                                text = stringResource(R.string.games_win_xp_gained),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.playerTwoText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                }
                // Rewards breakdown: the real outcome amount and the
                // real total, in gold pills (marigold fill, plum text).
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                ) {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = breakdownLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            GoldAmountPill(text = heartsText)
                        }
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.games_win_total_earned),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            GoldAmountPill(text = heartsText)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = DuoPlaySpacing.xl,
                        vertical = DuoPlaySpacing.sm,
                    ),
            ) {
                DuoButton(
                    text = stringResource(R.string.games_win_rematch, nameTwoDisplay),
                    onClick = onRematch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                DuoButton(
                    text = stringResource(R.string.games_win_return_home),
                    onClick = onHome,
                    primary = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                Text(
                    text = stringResource(R.string.games_win_head_to_head),
                    style = MaterialTheme.typography.titleMedium,
                    // Gold on the dark background; the deepened coral
                    // in light mode, where marigold as text fails AA.
                    color = if (colors.isDark) colors.reward else colors.playerOneText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onStats() }
                        .heightIn(min = 48.dp)
                        .padding(vertical = DuoPlaySpacing.sm),
                )
            }
        }
    }
}

/** One avatar + name in the final-score card, crowned when the winner. */
@Composable
private fun WinAvatarColumn(
    side: PlayerSide,
    name: String,
    isWinner: Boolean,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(
                        side.fill(colors),
                        if (side == PlayerSide.ONE) DuoPlayShapes.avatarSquare else DuoPlayShapes.avatarCircle,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = side.mark,
                    style = MaterialTheme.typography.headlineMedium,
                    color = DuoInk,
                )
            }
            if (isWinner) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-6).dp),
                ) {
                    CrownBadge()
                }
            }
        }
        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
        Text(
            text = "$name · ${side.mark}",
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink,
        )
    }
}

/** One dark stat mini-card: small icon, big value, small label. */
@Composable
private fun WinStatCard(
    icon: @Composable () -> Unit,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = modifier
            .background(colors.surface, DuoPlayShapes.card)
            .padding(DuoPlaySpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.bodyText,
            textAlign = TextAlign.Center,
        )
    }
}

/** A gold pill with plum text (marigold is never used as text). */
@Composable
private fun GoldAmountPill(text: String) {
    val colors = DuoPlayThemeTokens.colors
    Box(
        modifier = Modifier
            .background(colors.reward, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.sm, vertical = DuoPlaySpacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = colors.rewardText,
        )
    }
}

private enum class ConfettiShape { CIRCLE, RECT, TRIANGLE }

private data class ConfettiPiece(
    val x: Float,
    val y: Float,
    val size: Float,
    val rotation: Float,
    val colorIndex: Int,
    val shape: ConfettiShape,
)

/**
 * One short confetti burst: flat geometric pieces in the player and
 * reward colours, falling slightly and fading out over [progress]
 * (0 = start, 1 = gone). The pieces are fixed — no randomness — so
 * the burst looks the same every time.
 */
@Composable
private fun ConfettiBurst(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    val palette = listOf(colors.playerOne, colors.playerTwo, colors.reward)
    val pieces = remember {
        listOf(
            ConfettiPiece(0.09f, 0.17f, 0.026f, 0f, 0, ConfettiShape.CIRCLE),
            ConfettiPiece(0.91f, 0.13f, 0.022f, 0f, 1, ConfettiShape.CIRCLE),
            ConfettiPiece(0.83f, 0.40f, 0.030f, 0f, 2, ConfettiShape.CIRCLE),
            ConfettiPiece(0.18f, 0.50f, 0.020f, 0f, 1, ConfettiShape.CIRCLE),
            ConfettiPiece(0.50f, 0.06f, 0.020f, 0f, 0, ConfettiShape.CIRCLE),
            ConfettiPiece(0.33f, 0.08f, 0.030f, 18f, 2, ConfettiShape.RECT),
            ConfettiPiece(0.61f, 0.21f, 0.026f, -14f, 0, ConfettiShape.RECT),
            ConfettiPiece(0.06f, 0.70f, 0.026f, 24f, 2, ConfettiShape.RECT),
            ConfettiPiece(0.92f, 0.65f, 0.030f, -20f, 0, ConfettiShape.RECT),
            ConfettiPiece(0.46f, 0.30f, 0.032f, 0f, 1, ConfettiShape.TRIANGLE),
            ConfettiPiece(0.72f, 0.55f, 0.028f, 0f, 0, ConfettiShape.TRIANGLE),
        )
    }
    Canvas(modifier = modifier) {
        val alpha = (1f - progress).coerceIn(0f, 1f)
        for (piece in pieces) {
            val cx = piece.x * size.width
            val cy = (piece.y + progress * 0.45f) * size.height
            val s = piece.size * size.width
            val color = palette[piece.colorIndex]
            withTransform({
                translate(cx, cy)
                rotate(piece.rotation + progress * 160f, Offset.Zero)
            }) {
                when (piece.shape) {
                    ConfettiShape.CIRCLE -> drawCircle(color, radius = s / 2, alpha = alpha)
                    ConfettiShape.RECT -> drawRoundRect(
                        color = color,
                        topLeft = Offset(-s / 2, -s / 2),
                        size = Size(s, s),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.25f, s * 0.25f),
                        alpha = alpha,
                    )
                    ConfettiShape.TRIANGLE -> drawPath(
                        path = Path().apply {
                            moveTo(0f, -s / 2)
                            lineTo(s / 2, s / 2)
                            lineTo(-s / 2, s / 2)
                            close()
                        },
                        color = color,
                        alpha = alpha,
                    )
                }
            }
        }
    }
}
