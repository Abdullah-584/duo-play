package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.ScoreCard
import com.duoplay.app.presentation.components.TurnPill

/**
 * Shared scaffold for all 16 game screens (Phase 6, Workstream C):
 * token top bar, [ScoreCard] header, [TurnPill] stating the player to
 * move in words, online state banners, and a bottom action row.
 * Online mode shows a real state: when Supabase is not configured it
 * says so and offers local play; when it is configured it shows a
 * waiting state on the partner's turn.
 *
 * Behaviour is unchanged from before the restyle: the record-error
 * Retry/Dismiss actions, the haptics-gated feedback and the
 * SavedStateHandle state all work exactly as before.
 */
@Composable
fun GameScreenScaffold(
    title: String,
    scoreOne: Int,
    scoreTwo: Int,
    turnText: String,
    mode: GameMode,
    onlineConfigured: Boolean,
    isPartnerTurn: Boolean,
    onPlayLocalInstead: () -> Unit,
    onBack: () -> Unit,
    onRematch: () -> Unit,
    onHome: () -> Unit,
    /** Display names for the two slots; role labels when unknown. */
    playerOneName: String = "Player One",
    playerTwoName: String = "Player Two",
    /** True when the online match failed to start (no pair / no profile / Supabase error). */
    onlineError: Boolean = false,
    /**
     * Error from saving the last finished game's result, if that write
     * failed (Phase 4 item 1). Shown with Retry/Dismiss actions; null
     * when the last write succeeded or no game has been recorded yet.
     */
    recordError: String? = null,
    /** Retries the failed match-result write; ignored when null. */
    onRetryRecord: (() -> Unit)? = null,
    /** Dismisses the match-result error without retrying. */
    onDismissRecordError: (() -> Unit)? = null,
    /**
     * The player to move, for the [TurnPill] (stated in words, never by
     * colour alone). Null keeps the plain [turnText] line — games with
     * no single current player (simultaneous rounds) use that.
     */
    turnPlayer: PlayerSide? = null,
    /** Display name of [turnPlayer]; ignored when [turnPlayer] is null. */
    turnPlayerName: String? = null,
    /**
     * Whether the content column scrolls. True for every game except
     * Draw and Guess, whose canvas needs vertical drag gestures —
     * a scrolling parent would steal them. Without scrolling, tall
     * content (Bingo's two cards, Hangman's alphabet) clips on small
     * phones; the bottom bar and top bar stay fixed either way.
     */
    contentScrollable: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    val scrollState = rememberScrollState()
    Scaffold(
        containerColor = colors.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = DuoPlaySpacing.md,
                        vertical = DuoPlaySpacing.xs,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(colors.surface, CircleShape)
                        .border(1.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = colors.ink,
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = DuoPlaySpacing.sm),
                )
            }
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(DuoPlaySpacing.md),
                horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
            ) {
                DuoButton(
                    text = "Rematch",
                    onClick = onRematch,
                    modifier = Modifier.weight(1f),
                )
                DuoButton(
                    text = "Home",
                    onClick = onHome,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(DuoPlaySpacing.md)
                .then(if (contentScrollable) Modifier.verticalScroll(scrollState) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScoreCard(
                playerOneName = playerOneName,
                playerTwoName = playerTwoName,
                scoreOne = scoreOne,
                scoreTwo = scoreTwo,
                leadingPlayer = when {
                    scoreOne > scoreTwo -> PlayerSide.ONE
                    scoreTwo > scoreOne -> PlayerSide.TWO
                    else -> null
                },
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            if (turnPlayer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TurnPill(
                        playerName = turnPlayerName
                            ?: if (turnPlayer == PlayerSide.ONE) playerOneName else playerTwoName,
                        player = turnPlayer,
                    )
                }
            } else {
                Text(
                    text = turnText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.bodyText,
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            if (mode == GameMode.ONLINE && !onlineConfigured) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.paper),
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Text(stringResource(R.string.online_not_configured),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(stringResource(R.string.game_supabase_is_not_set_up_so_your_partner_c),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                        DuoButton(text = "Play locally instead", onClick = onPlayLocalInstead)
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            } else if (mode == GameMode.ONLINE && onlineError) {
                // The online match never started (no pair, no profile,
                // or Supabase refused it): say so and point at pairing
                // instead of leaving the board in a waiting state.
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.paper),
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Text(stringResource(R.string.game_couldn_t_start_the_online_match),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(stringResource(R.string.game_check_you_re_paired_with_your_partner_an),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                        DuoButton(text = "Play locally instead", onClick = onPlayLocalInstead)
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            } else if (mode == GameMode.ONLINE && isPartnerTurn) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.paper),
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Text(stringResource(R.string.game_waiting_for_your_partner_s_move),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(stringResource(R.string.game_your_partner_is_thinking_the_board_updat),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            }
            if (recordError != null) {
                // The finished game's result could not be saved (see
                // GameViewModel.recordError): the game is missing from
                // history and stats until the write succeeds, so say so
                // and offer a retry instead of silently dropping it.
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.paper),
                    border = BorderStroke(1.dp, colors.line),
                ) {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Text(
                            text = recordError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.buttonFill,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs)) {
                            if (onRetryRecord != null) {
                                DuoButton(text = "Retry save", onClick = onRetryRecord)
                            }
                            if (onDismissRecordError != null) {
                                DuoButton(
                                    text = "Dismiss",
                                    onClick = onDismissRecordError,
                                    primary = false,
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            }
            content()
        }
    }
}
