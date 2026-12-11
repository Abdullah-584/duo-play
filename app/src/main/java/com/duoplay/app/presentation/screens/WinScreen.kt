package com.duoplay.app.presentation.screens

import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.Icon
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
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.WinOutcome
import com.duoplay.app.core.util.mapWinResult
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.ScoreCard
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.WinViewModel
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Full-screen result (Phase 6, Workstream C). Replaces the old
 * EndGameDialog AlertDialog: the winner celebration, the score card
 * with a crown, the hearts earned in marigold, the streak, and the
 * Rematch / Home actions — without cramping them into a dialog.
 *
 * Every outcome gets a proper result state, not just wins: a draw is
 * a calm state with both players' hearts, and a bot win is a loss
 * state for the human (no trophy, no confetti, one heart for playing).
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
    val nameOne by (gameViewModel?.playerOneName ?: remember {
        MutableStateFlow("Player One")
    }).collectAsState()
    val nameTwo by (gameViewModel?.playerTwoName ?: remember {
        MutableStateFlow("Player Two")
    }).collectAsState()
    val streakDays by winViewModel.streakDays.collectAsState()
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
    val accentColor = when (result.winner) {
        PlayerId.ONE -> colors.playerOne
        PlayerId.TWO -> colors.playerTwo
        null -> colors.ink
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
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxl))
                // Hero badge: trophy for a human win, both marks for a
                // draw, the bot's ring for a bot win.
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .background(
                            if (result.showTrophy) colors.goldTint else colors.paper,
                            CircleShape,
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
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                Text(
                    text = result.headlineName,
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                )
                if (result.headlineAccent.isNotEmpty()) {
                    Text(
                        text = result.headlineAccent,
                        style = MaterialTheme.typography.displayLarge,
                        color = accentColor,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                Text(
                    text = "${game.title} · $detail",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xl))
                ScoreCard(
                    playerOneName = nameOne,
                    playerTwoName = nameTwo,
                    scoreOne = scoreOne,
                    scoreTwo = scoreTwo,
                    leadingPlayer = winnerSide,
                    crownedPlayer = winnerSide,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Text(
                    text = if (bestOf > 1) "Match complete · Best of $bestOf" else "Match complete",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.sectionLabel,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
                ) {
                    // Hearts earned, marigold with plum text.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(colors.reward, DuoPlayShapes.card)
                            .padding(DuoPlaySpacing.md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = colors.rewardText,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                            Text(
                                text = "+${result.heartsEarned} " +
                                    if (result.heartsEarned == 1) "heart" else "hearts",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.rewardText,
                            )
                        }
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                        Text(
                            text = result.heartsNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.rewardText.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center,
                        )
                    }
                    // Streak: the current streak, or the no-streak state
                    // when there is no active pair.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .background(colors.paper, DuoPlayShapes.card)
                            .padding(DuoPlaySpacing.md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.LocalFireDepartment,
                                contentDescription = null,
                                tint = colors.reward,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                            Text(
                                text = if (streakDays != null) {
                                    "$streakDays " + if (streakDays == 1) "day" else "days"
                                } else {
                                    "No streak yet"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.ink,
                            )
                        }
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                        Text(
                            text = if (streakDays != null) {
                                "Your streak grows — one more day played"
                            } else {
                                "Pair up to grow a streak"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.bodyText,
                            textAlign = TextAlign.Center,
                        )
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
                    text = "Rematch",
                    onClick = onRematch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                DuoButton(
                    text = "Home",
                    onClick = onHome,
                    primary = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                Text(stringResource(R.string.win_view_head_to_head_stats),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.buttonFill,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onStats() }
                        .padding(vertical = DuoPlaySpacing.sm),
                )
            }
        }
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
