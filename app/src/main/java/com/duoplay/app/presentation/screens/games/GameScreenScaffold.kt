package com.duoplay.app.presentation.screens.games

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.fill
import com.duoplay.app.presentation.components.mark
import com.duoplay.app.presentation.components.text
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState

/**
 * Shared scaffold for all 16 game screens (v1.18 UX Pilot redesign,
 * spec §4.5): identical layout for every game — top bar (X close
 * circle, title + "Round X · Best of Y" subtitle, refresh circle that
 * restarts the current round), live pill, the two [GameScoreCard]s
 * side by side, the board, a [GameHintBar] with the game's real
 * hint/status text, and a bottom row (Exit match + Rematch).
 *
 * No timer is shown unless the game already has a real one: only
 * Draw and Guess passes [hintTrailing] (its real per-round countdown).
 * The §2 shared components (ScoreCard(player, score, isActive),
 * HintBar(text, subtext), PrimaryButton, GhostButton) do not exist in
 * DuoPlayComponents.kt yet and the spec gives no full signatures for
 * them, so the visuals are built here in this file ([GameScoreCard],
 * [GameHintBar]) with the same layout, and the call sites to swap are
 * the two composables below. Behaviour is unchanged from before the
 * restyle: the record-error Retry/Dismiss actions, the haptics-gated
 * feedback and the SavedStateHandle state all work exactly as before.
 *
 * Phase 2 (realtime reliability): the scaffold owns the shared
 * online chrome so the 16 screens stay thin — it collects the
 * connection state, the outbox pending count, partner presence and
 * the resume offer from [GameViewModel], shows the
 * Connecting/Reconnecting/presence pill, the "Not sent yet…"
 * indicator, the resume dialog, and the lifecycle + network hooks
 * that tell the view model to backfill/flush. Screens still gate
 * their own input on READY + turn and pass [onRetryOnline] (their
 * existing start-online mechanism) for the ERROR retry button.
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
    /**
     * Retained for call-site compatibility: every screen passes its
     * exit action here as well as in [onBack]. "Exit match" uses
     * [onBack]; both are the screen's exit action today.
     */
    onHome: () -> Unit,
    /** Display names for the two slots; role labels when unknown. */
    playerOneName: String? = null,
    playerTwoName: String? = null,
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
     * The player to move, for the active [GameScoreCard] (stated in
     * words, never by colour alone). Null when no single player is to
     * move — simultaneous rounds, or a finished game — and then neither
     * card shows a turn line.
     */
    turnPlayer: PlayerSide? = null,
    /** Display name of [turnPlayer]. Retained for call-site compatibility: the active card states the turn in words ("Your turn") rather than naming the player. */
    turnPlayerName: String? = null,
    /**
     * Whether the content column scrolls. True for every game except
     * Draw and Guess, whose canvas needs vertical drag gestures —
     * a scrolling parent would steal them. Without scrolling, tall
     * content (Bingo's two cards, Hangman's alphabet) clips on small
     * phones; the bottom bar and top bar stay fixed either way.
     */
    contentScrollable: Boolean = true,
    /** Best-of length of the series, for the "Best of Y" subtitle. */
    bestOf: Int = 3,
    /** Current round number (1-based), for the "Round X" subtitle. Null hides the round. */
    round: Int? = null,
    /**
     * Full subtitle override (games whose subtitle is not
     * "Round X · Best of Y" — Memory Match's pairs-left line, the
     * question/round progress of the simultaneous duels). Null uses
     * the round/best-of subtitle.
     */
    subtitle: String? = null,
    /**
     * The game view model: source of the live connection state,
     * pending-move count, partner presence and resume offer shown
     * by this scaffold, and target of the lifecycle/network hooks.
     */
    viewModel: GameViewModel,
    /**
     * Retries starting the online match after an ERROR (the screen's
     * existing start-online mechanism). Null hides the retry button.
     */
    onRetryOnline: (() -> Unit)? = null,
    /**
     * Restarts the current round (the screens' existing reset action).
     * Null hides the refresh circle — no dead buttons.
     */
    onRefresh: (() -> Unit)? = null,
    /**
     * Whether Rematch is enabled. The reference shows it greyed out
     * mid-game; screens pass true once the game/series is over.
     */
    rematchEnabled: Boolean = true,
    /** Secondary line under the hint text; null shows the hint alone. */
    hintSubtext: String? = null,
    /**
     * Trailing value in the hint bar — only a game's real timer
     * (Draw and Guess's per-round countdown). Null shows no trailing.
     */
    hintTrailing: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    // Role-label fallbacks when a caller does not pass display names.
    val resolvedPlayerOneName = playerOneName ?: stringResource(R.string.games_player_one_name)
    val resolvedPlayerTwoName = playerTwoName ?: stringResource(R.string.games_player_two_name)
    val scrollState = rememberScrollState()
    val subtitleText = subtitle ?: if (round != null) {
        stringResource(R.string.games_round_best_of, round, bestOf)
    } else {
        stringResource(R.string.games_best_of, bestOf)
    }
    // Phase 2 shared online state, collected here so screens do not
    // each re-wire the same pill/dialog/hooks.
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    val pendingMoveCount by viewModel.pendingMoveCount.collectAsState()
    val partnerInGame by viewModel.partnerInGame.collectAsState()
    val resumeOffer by viewModel.resumeOffer.collectAsState()
    OnlineLifecycleHooks(viewModel = viewModel, mode = mode)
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
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.games_close),
                            tint = colors.ink,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.bodyText,
                        textAlign = TextAlign.Center,
                    )
                }
                if (onRefresh != null) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.surface, CircleShape)
                            .border(1.dp, colors.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClick = onRefresh) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.games_refresh_round),
                                tint = colors.ink,
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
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
                    text = stringResource(R.string.games_exit_match),
                    onClick = onBack,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                DuoButton(
                    text = stringResource(R.string.games_rematch),
                    onClick = onRematch,
                    primary = false,
                    enabled = rematchEnabled,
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
            // Live pill: online only, from the real connection state.
            // Local/bot games show no pill.
            if (mode == GameMode.ONLINE) {
                // Phase 2 pill: CONNECTING/RECONNECTING mean input is
                // blocked (screens gate on READY); READY shows whether
                // the partner is actually in the game (per-match
                // presence), never an assumed "connected". Presence
                // only exists with Supabase configured, so the READY
                // pill is hidden on one shared phone.
                when (onlineConnection) {
                    OnlineConnectionState.CONNECTING -> LivePill(
                        dotColor = colors.reward,
                        text = stringResource(R.string.games_connecting),
                    )
                    OnlineConnectionState.READY -> if (onlineConfigured) LivePill(
                        dotColor = if (partnerInGame) colors.playerTwo else colors.reward,
                        text = stringResource(
                            if (partnerInGame) {
                                R.string.games_partner_here
                            } else {
                                R.string.games_partner_away
                            },
                        ),
                    )
                    OnlineConnectionState.RECONNECTING -> LivePill(
                        dotColor = colors.reward,
                        text = stringResource(R.string.games_reconnecting, resolvedPlayerTwoName),
                    )
                    OnlineConnectionState.ERROR -> LivePill(
                        dotColor = colors.reward,
                        text = stringResource(R.string.games_connection_error),
                    )
                    OnlineConnectionState.OFFLINE -> Unit
                }
                if (pendingMoveCount > 0) {
                    // Outbox: a move was drawn on this device but has
                    // not reached the server yet. It is queued and
                    // retried by the view model, never dropped.
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                    LivePill(
                        dotColor = colors.reward,
                        text = stringResource(R.string.games_move_not_sent),
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
            ) {
                GameScoreCard(
                    player = PlayerSide.ONE,
                    name = resolvedPlayerOneName,
                    score = scoreOne,
                    isActive = turnPlayer == PlayerSide.ONE,
                    showWaiting = turnPlayer != null,
                    isBot = false,
                    modifier = Modifier.weight(1f),
                )
                GameScoreCard(
                    player = PlayerSide.TWO,
                    name = resolvedPlayerTwoName,
                    score = scoreTwo,
                    isActive = turnPlayer == PlayerSide.TWO,
                    showWaiting = turnPlayer != null,
                    isBot = mode == GameMode.BOT,
                    modifier = Modifier.weight(1f),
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
                        DuoButton(text = stringResource(R.string.play_locally_instead), onClick = onPlayLocalInstead)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs)) {
                            if (onRetryOnline != null) {
                                DuoButton(
                                    text = stringResource(R.string.games_retry_connection),
                                    onClick = onRetryOnline,
                                )
                            }
                            DuoButton(
                                text = stringResource(R.string.play_locally_instead),
                                onClick = onPlayLocalInstead,
                                primary = false,
                            )
                        }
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
                                DuoButton(text = stringResource(R.string.notes_retry_save), onClick = onRetryRecord)
                            }
                            if (onDismissRecordError != null) {
                                DuoButton(
                                    text = stringResource(R.string.chat_dismiss),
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
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            // Hint bar: the game's real hint/status text. The
            // partner-turn subtext comes from the existing string;
            // a caller-supplied subtext wins when one is passed.
            val effectiveSubtext = hintSubtext ?: if (mode == GameMode.ONLINE && isPartnerTurn && onlineConfigured) {
                stringResource(R.string.game_your_partner_is_thinking_the_board_updat)
            } else {
                null
            }
            GameHintBar(
                text = turnText,
                subtext = effectiveSubtext,
                trailing = hintTrailing,
            )
        }
    }
    // Phase 2 resume offer: the server rejoined an in-progress match
    // with moves already played. Resume keeps it; Start new abandons
    // it server-side and begins fresh. Dismissing (back/outside)
    // counts as Resume — the safe choice that loses nothing.
    val offer = resumeOffer
    if (mode == GameMode.ONLINE && offer != null) {
        AlertDialog(
            onDismissRequest = { viewModel.acceptResume() },
            title = { Text(stringResource(R.string.games_resume_title)) },
            text = {
                Text(
                    stringResource(R.string.games_resume_moves, offer.moveCount),
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.acceptResume() }) {
                    Text(stringResource(R.string.games_resume))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.startNewFromResume() }) {
                    Text(stringResource(R.string.games_start_new))
                }
            },
        )
    }
}

/**
 * Phase 2 item 7 hooks, shared by every game screen: foreground
 * changes and network return tell the view model to backfill missed
 * moves and flush the outbox immediately instead of waiting for the
 * next poll. Only registered in ONLINE mode; both registrations are
 * removed on dispose (leaving the game, switching to local/bot).
 * ACCESS_NETWORK_STATE is already in the manifest; no other
 * permission is needed for the default-network callback.
 */
@Composable
private fun OnlineLifecycleHooks(viewModel: GameViewModel, mode: GameMode) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    DisposableEffect(viewModel, mode, lifecycleOwner, context) {
        if (mode != GameMode.ONLINE) {
            return@DisposableEffect onDispose { }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME ->
                    viewModel.setForeground(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP ->
                    viewModel.setForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.setForeground(true)
        }
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                viewModel.onNetworkAvailable()
            }
        }
        // Registration can refuse (no permission / too many callbacks);
        // the poll loop still covers recovery, so never crash a game
        // screen over the fast path.
        val registered = runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        }.isSuccess && connectivityManager != null
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setForeground(false)
            if (registered) {
                runCatching {
                    connectivityManager?.unregisterNetworkCallback(networkCallback)
                }
            }
        }
    }
}

/** Small centred status pill under the top bar (live / reconnecting / waiting). */
@Composable
private fun LivePill(
    dotColor: Color,
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .background(colors.surface, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.md, vertical = DuoPlaySpacing.xs)
            .heightIn(min = 32.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
        )
    }
}

/**
 * One player's score card (spec §2 ScoreCard(player, score,
 * isActive) — same layout, built here until that component lands in
 * DuoPlayComponents.kt): avatar + big score on the top row, name and
 * mark below, "● Your turn" in the player's text colour when active,
 * "Waiting" muted when not. The active card gets a border in the
 * player's fill; the inactive card has none. The mark (X/O) and the
 * avatar shape (square/circle) travel with the colour, never colour
 * alone.
 */
@Composable
fun GameScoreCard(
    player: PlayerSide,
    name: String,
    score: Int,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    /**
     * True when a turn is in play (the scaffold tracks a current
     * player): an inactive card then shows "Waiting". False for
     * simultaneous rounds and finished games, where neither card
     * shows a status line.
     */
    showWaiting: Boolean = false,
    isBot: Boolean = false,
) {
    val colors = DuoPlayThemeTokens.colors
    val fill = player.fill(colors)
    Card(
        modifier = modifier,
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = if (isActive) BorderStroke(2.dp, fill) else null,
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            fill,
                            if (player == PlayerSide.ONE) DuoPlayShapes.avatarSquare else DuoPlayShapes.avatarCircle,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = player.mark,
                        style = MaterialTheme.typography.titleLarge,
                        color = DuoInk,
                    )
                }
                Text(
                    text = score.toString(),
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.ink,
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            Text(
                text = "$name · ${player.mark}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (isActive) {
                Text(
                    text = "● " + if (isBot) {
                        stringResource(R.string.games_bots_turn)
                    } else {
                        stringResource(R.string.games_your_turn)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = player.text(colors),
                )
            } else if (showWaiting) {
                // Inactive card while a turn is in play.
                Text(
                    text = stringResource(R.string.games_waiting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
    }
}

/**
 * Dark pill with a bold hint and an optional muted subtext (spec §2
 * HintBar(text, subtext) — same layout, built here until that
 * component lands in DuoPlayComponents.kt). [trailing] is only ever a
 * game's real timer, never an invented countdown.
 */
@Composable
fun GameHintBar(
    text: String,
    subtext: String?,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.md, vertical = DuoPlaySpacing.sm)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (subtext != null) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.titleLarge,
                color = if (colors.isDark) colors.reward else colors.playerOneText,
            )
        }
    }
}
