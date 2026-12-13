package com.duoplay.app.presentation.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import com.duoplay.app.core.util.totalGames
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.components.ChipRow
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.GoldHeroCard
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.navigation.DuoPlayRoute
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Light text on the plum lid, in both modes (dark ink is the same value). */
private val LidText = Color(0xFFF6F4FB)

/**
 * Home (spec §4.17, pg-19): top bar (logo, hearts pill, bell, avatar),
 * head-to-head hero, three stat tiles, weekly activity, horizontal
 * featured cards, and the library grid. The floating bottom nav lives
 * in MainActivity; this screen only reserves clearance for it.
 *
 * All data is real, from HomeViewModel / HeartsViewModel:
 * - The bell dot (v1.19 Fix 1) shows only when a partner message
 *   was sent after the last time Chat was open (a per-pair
 *   last-read watermark in PreferencesStore, see ChatUnread); the
 *   bell still opens Chat.
 * - The hero presence pill (v1.19 Fix 1) reads the partner's real
 *   Realtime presence on the pair's presence channel: teal
 *   "{partner} is online" while tracked, muted "Offline" otherwise.
 *   Online is never claimed without presence data.
 * - Weekly activity bars come from `recentMatches` (the ViewModel
 *   loads the 5 most recent matches), so a week with more than 5
 *   matches is capped at 5 bars' worth — the count shown is the real
 *   count within that list, never a made-up total.
 * - Daily challenge / task claiming moved to the Challenges screen
 *   (Rewards tab); Home keeps the tile that links there.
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
    // without a manual pull.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        heartsViewModel.refresh()
    }

    val colors = DuoPlayThemeTokens.colors
    // The daily pick rotates with the UTC day (the same UTC-date rule
    // the streak uses), so both phones agree on the featured game.
    val dayOfYear = LocalDate.parse(DateUtils.todayString()).dayOfYear
    val featured = selectFeaturedGame(state.perGame, dayOfYear)
    val secondFeatured = GameType.all()
        .filter { it != featured }
        .sortedByDescending { totalGames(state.perGame[it] ?: GameStats()) }
        .firstOrNull { totalGames(state.perGame[it] ?: GameStats()) > 0 }
        ?: GameType.all()[(GameType.all().indexOf(featured) + 1) % GameType.all().size]

    val pair = state.pair
    val isPaired = pair != null && pair.archivedAtEpochMs == null
    val nameOne = state.displayName.ifBlank { stringResource(R.string.games_player_one_name) }
    val nameTwo = state.partnerDisplayName ?: stringResource(R.string.games_player_two_name)
    val headToHead = state.headToHead
    val totalMatches = headToHead?.totalGames ?: 0
    val leaderId = headToHead?.leaderId
    val leaderName: String? = when (leaderId) {
        null -> null
        "ONE" -> nameOne
        "TWO" -> nameTwo
        else -> when (leaderId) {
            pair?.playerOneId -> nameOne
            pair?.playerTwoId -> nameTwo
            else -> null
        }
    }
    // Margin from the leader id, not the leader name: the two players
    // can share a display name, and a name comparison would credit
    // the wrong side.
    val leadMargin = when (leaderId) {
        "ONE" -> (headToHead?.winsOne ?: 0) - (headToHead?.winsTwo ?: 0)
        "TWO" -> (headToHead?.winsTwo ?: 0) - (headToHead?.winsOne ?: 0)
        else -> when (leaderId) {
            pair?.playerOneId -> (headToHead?.winsOne ?: 0) - (headToHead?.winsTwo ?: 0)
            pair?.playerTwoId -> (headToHead?.winsTwo ?: 0) - (headToHead?.winsOne ?: 0)
            else -> 0
        }
    }

    // Hearts earned in the last 7 days, from the real ledger.
    val weekAgoMs = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
    val heartsThisWeek = heartsState.transactions
        .filter { it.createdAtEpochMs >= weekAgoMs && it.amount > 0 }
        .sumOf { it.amount }
    val tasksDone = state.tasks.count { it.isDone }
    val tasksTotal = state.tasks.size
    val heartsLeft = (tasksTotal - tasksDone) * HeartsEngine.DAILY_TASK

    // Weekly activity (Mon–Sun) from the recent matches the ViewModel
    // loads. See the file header: capped at the 5 most recent matches.
    val today = LocalDate.now()
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val weekDays = (0..6).map { monday.plusDays(it.toLong()) }
    val zone = ZoneId.systemDefault()
    val weekCounts = weekDays.map { day ->
        state.recentMatches.count { record ->
            Instant.ofEpochMilli(record.playedAtEpochMs).atZone(zone).toLocalDate() == day
        }
    }
    val weekTotal = weekCounts.sum()
    val maxWeekCount = (weekCounts.maxOrNull() ?: 0).coerceAtLeast(1)

    var selectedCategory by rememberSaveable { mutableStateOf<GameLibraryCategory?>(null) }
    val strategyLabel = stringResource(R.string.duo_redesign_category_strategy)
    val wordsLabel = stringResource(R.string.duo_redesign_category_words)
    val quizLabel = stringResource(R.string.duo_redesign_category_quiz)
    val quickLabel = stringResource(R.string.duo_redesign_category_quick)
    val allLabel = stringResource(R.string.duo_redesign_category_all)
    val categoryOptions = listOf(allLabel, strategyLabel, wordsLabel, quizLabel, quickLabel)
    val selectedOption = when (selectedCategory) {
        null -> allLabel
        GameLibraryCategory.STRATEGY -> strategyLabel
        GameLibraryCategory.WORDS -> wordsLabel
        GameLibraryCategory.QUIZ -> quizLabel
        GameLibraryCategory.QUICK -> quickLabel
    }
    val libraryGames = GameType.all().filter { game ->
        selectedCategory == null || gameLibraryCategory(game) == selectedCategory
    }

    val openChatLabel = stringResource(R.string.duo_redesign_open_chat)
    val openProfileLabel = stringResource(R.string.duo_redesign_open_profile)
    val openHeartsLabel = stringResource(R.string.duo_redesign_open_hearts)
    val unreadLabel = stringResource(R.string.home_unread_messages)

    if (state.loading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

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
        // ---- Top bar ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark()
            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                        onClickLabel = openHeartsLabel,
                        role = Role.Button,
                    ) { onNavigate(DuoPlayRoute.Hearts.route) },
                contentAlignment = Alignment.Center,
            ) {
                HeartsPill(balance = heartsState.balance)
            }
            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
            // Bell → Chat. The dot shows ONLY when a partner message
            // arrived since Chat was last open (see the file header):
            // no unread state, no dot.
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.surface, CircleShape)
                    .clickable(onClickLabel = openChatLabel, role = Role.Button) {
                        onNavigate(DuoPlayRoute.Chat.route)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Notifications,
                    contentDescription = openChatLabel,
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp),
                )
                if (state.hasUnreadChat) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(12.dp)
                            .background(colors.playerOne, CircleShape)
                            .semantics { contentDescription = unreadLabel },
                    )
                }
            }
            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(onClickLabel = openProfileLabel, role = Role.Button) {
                        onNavigate(DuoPlayRoute.Profile.route)
                    },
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

        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        // Load failure (Phase 3 item 5): Home's error used to be set
        // but never rendered, so a failed load showed zero/empty
        // values and a pairing prompt as if they were real.
        if (state.loadError || heartsState.loadError) {
            LoadErrorBanner(onRetry = {
                viewModel.refresh()
                heartsViewModel.refresh()
            })
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        }
        // Phase 2 Home invite: the partner started an online game
        // recently — offer to join it directly. Only for a live
        // pair (the ViewModel only subscribes then); Join navigates
        // straight into that game in ONLINE mode, Dismiss hides the
        // banner for that match for this session.
        val activeInvite = state.activeMatchInvite
        if (isPaired && activeInvite != null) {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                    Text(
                        text = stringResource(
                            R.string.home_partner_started_game,
                            activeInvite.gameType.title,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                        PrimaryButton(
                            text = stringResource(R.string.home_invite_join),
                            onClick = {
                                onNavigate(
                                    DuoPlayRoute.Game.create(
                                        activeInvite.gameType.id,
                                        GameMode.ONLINE,
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                        GhostButton(
                            text = stringResource(R.string.home_invite_dismiss),
                            onClick = { viewModel.dismissActiveMatchInvite() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        }
        if (!isPaired) {
            // ---- Pairing prompt (unpaired / archived pair) ----
            // An archived pair is not a live pairing: the card offers
            // pairing again instead of claiming to be paired, while
            // history still shows below.
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                    if (pair != null) {
                        Text(
                            text = stringResource(R.string.home_you_unpaired),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                        Text(
                            text = stringResource(R.string.home_your_shared_matches_notes_and_chat_are_s),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.no_partner_yet),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                        Text(
                            text = stringResource(R.string.home_pair_with_your_partner_to_share_games_st),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    PrimaryButton(
                        text = stringResource(
                            if (pair != null) {
                                R.string.duo_redesign_pair_again
                            } else {
                                R.string.duo_redesign_pair_now
                            },
                        ),
                        onClick = { onNavigate(DuoPlayRoute.Pairing.route) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            // ---- Hero card: head-to-head ----
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                    Text(
                        text = stringResource(
                            R.string.duo_redesign_greeting_name,
                            viewModel.greeting(hour),
                            nameOne,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                    // Presence pill (v1.19 Fix 1): real Realtime
                    // presence only — teal "{partner} is online"
                    // while the partner is tracked on the pair's
                    // presence channel, muted "Offline" otherwise.
                    // Online is never claimed without presence data.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.partnerOnline) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(colors.playerTwoText, CircleShape),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
                            Text(
                                text = stringResource(
                                    R.string.duo_redesign_partner_online,
                                    nameTwo,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.playerTwoText,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.home_partner_offline),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            PlayerAvatar(
                                initial = nameOne.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                playerOne = true,
                            )
                            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                            Text(
                                text = nameOne,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.duo_redesign_player_one_mark),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.bodyText,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = "${headToHead?.winsOne ?: 0}—${headToHead?.winsTwo ?: 0}",
                                style = MaterialTheme.typography.displayLarge,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.duo_redesign_head_to_head),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.bodyText,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f),
                        ) {
                            PlayerAvatar(
                                initial = nameTwo.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                playerOne = false,
                            )
                            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                            Text(
                                text = nameTwo,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.duo_redesign_player_two_mark),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.bodyText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
                        PrimaryButton(
                            text = stringResource(R.string.duo_redesign_rematch_partner, nameTwo),
                            onClick = { onGameClick(featured) },
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(colors.surfaceElevated, DuoPlayShapes.card)
                                .clickable(
                                    onClickLabel = openChatLabel,
                                    role = Role.Button,
                                ) { onNavigate(DuoPlayRoute.Chat.route) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Chat,
                                contentDescription = openChatLabel,
                                tint = colors.ink,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    val leaderLine = when {
                        leaderName != null -> stringResource(
                            R.string.duo_redesign_leads_by,
                            leaderName,
                            leadMargin,
                            totalMatches,
                        )
                        totalMatches > 0 -> stringResource(
                            R.string.duo_redesign_tied_across,
                            totalMatches,
                        )
                        else -> stringResource(R.string.duo_redesign_no_matches_yet)
                    }
                    Text(
                        text = leaderLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (leaderName != null) colors.reward else colors.bodyText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // ---- Three stat tiles ----
        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = stringResource(R.string.streak),
                        role = Role.Button,
                    ) { onNavigate(DuoPlayRoute.Streak.route) },
            ) {
                GoldHeroCard(modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(DuoPlaySpacing.md),
                    ) {
                        Icon(
                            Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
                            tint = DuoInk,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "${state.streak?.currentDays ?: 0}",
                            style = MaterialTheme.typography.headlineLarge,
                            color = DuoInk,
                        )
                        Text(
                            text = stringResource(R.string.duo_redesign_day_streak),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DuoInk,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = openHeartsLabel,
                        role = Role.Button,
                    ) { onNavigate(DuoPlayRoute.Hearts.route) },
            ) {
                DarkCard(modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(DuoPlaySpacing.md),
                    ) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = colors.playerOne,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "+$heartsThisWeek",
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.ink,
                        )
                        Text(
                            text = stringResource(R.string.duo_redesign_hearts_this_week),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        onClickLabel = stringResource(R.string.duo_redesign_daily_tasks),
                        role = Role.Button,
                    ) { onNavigate(DuoPlayRoute.Challenges.route) },
            ) {
                DarkCard(modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(DuoPlaySpacing.md),
                    ) {
                        DailyTasksRing(done = tasksDone, total = tasksTotal)
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = if (tasksTotal > 0) {
                                stringResource(
                                    R.string.duo_redesign_daily_tasks_count,
                                    tasksDone,
                                    tasksTotal,
                                )
                            } else {
                                stringResource(R.string.duo_redesign_daily_tasks)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = if (tasksTotal > 0) {
                                stringResource(R.string.duo_redesign_hearts_left, heartsLeft)
                            } else {
                                stringResource(R.string.duo_redesign_no_tasks_yet)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            }
        }

        // ---- Weekly activity ----
        Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
        DarkCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.duo_redesign_weekly_activity),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.duo_redesign_matches_count, weekTotal),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    weekDays.forEachIndexed { index, day ->
                        val count = weekCounts[index]
                        val isToday = day == today
                        val isFuture = day.isAfter(today)
                        val barHeight = when {
                            isFuture -> 4.dp
                            isToday -> maxOf(36.dp, 6.dp + 30.dp * count / maxWeekCount)
                            else -> 6.dp + 30.dp * count / maxWeekCount
                        }
                        val barColor = when {
                            isFuture -> colors.line
                            isToday -> colors.reward
                            else -> colors.playerTwo
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(barHeight)
                                    .background(barColor, DuoPlayShapes.chip),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekDays.forEach { day ->
                        Text(
                            text = day.dayOfWeek.getDisplayName(
                                TextStyle.NARROW,
                                Locale.getDefault(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.bodyText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // ---- Featured ----
        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.duo_redesign_featured),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
            Text(
                text = stringResource(
                    R.string.duo_redesign_all_games_link,
                    GameType.all().size,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = colors.playerOne,
                modifier = Modifier
                    .clickable(
                        onClickLabel = stringResource(R.string.duo_redesign_all_games_link, GameType.all().size),
                        role = Role.Button,
                    ) { onNavigate(DuoPlayRoute.Games.route) }
                    .heightIn(min = 48.dp),
            )
        }
        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
        ) {
            FeaturedGameCard(
                game = featured,
                background = colors.playerOne,
                isFeatured = true,
                partnerName = if (isPaired) nameTwo else null,
                onPlay = { onGameClick(featured) },
            )
            FeaturedGameCard(
                game = secondFeatured,
                background = colors.playerTwo,
                isFeatured = false,
                partnerName = if (isPaired) nameTwo else null,
                onPlay = { onGameClick(secondFeatured) },
            )
        }

        // ---- Library ----
        Spacer(modifier = Modifier.height(DuoPlaySpacing.lg))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.duo_redesign_library_heading),
                style = MaterialTheme.typography.titleLarge,
                color = colors.ink,
            )
            Text(
                text = stringResource(R.string.duo_redesign_games_count, libraryGames.size),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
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
        Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
        libraryGames.chunked(2).forEach { rowGames ->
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

/** The DuoPlay logo mark: coral rounded-square X overlapping a teal circle O. */
@Composable
private fun LogoMark() {
    val colors = DuoPlayThemeTokens.colors
    Box(modifier = Modifier.size(40.dp)) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(colors.playerOne, DuoPlayShapes.avatarSquare),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "X",
                style = MaterialTheme.typography.titleMedium,
                color = DuoInk,
            )
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .offset(x = 14.dp, y = 12.dp)
                .background(colors.playerTwo, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "O",
                style = MaterialTheme.typography.titleSmall,
                color = DuoInk,
            )
        }
    }
}

/**
 * A player's hero avatar: rounded square + X for player one, circle + O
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
                .background(LidText, CircleShape),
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

/** Teal progress ring for the daily-tasks tile, with N/M in the middle. */
@Composable
private fun DailyTasksRing(done: Int, total: Int) {
    val colors = DuoPlayThemeTokens.colors
    val progress = if (total > 0) done.toFloat() / total.toFloat() else 0f
    Box(
        modifier = Modifier.size(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(56.dp)) {
            val stroke = 5.dp.toPx()
            drawArc(
                color = colors.line,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(stroke),
            )
            if (progress > 0f) {
                drawArc(
                    color = colors.playerTwo,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    style = Stroke(stroke),
                )
            }
        }
        Text(
            text = "$done/$total",
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
        )
    }
}

/** Mini white board preview on a featured card. */
@Composable
private fun MiniBoardPreview(game: GameType, modifier: Modifier = Modifier) {
    val colors = DuoPlayThemeTokens.colors
    Box(
        modifier = modifier
            .size(96.dp)
            .background(Color.White, DuoPlayShapes.card),
        contentAlignment = Alignment.Center,
    ) {
        if (game == GameType.TIC_TAC_TOE) {
            // A static Tic Tac Toe board illustration (X/O marks, not data).
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf(
                    listOf("X", "O", ""),
                    listOf("", "X", ""),
                    listOf("", "", "X"),
                ).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { mark ->
                            Box(
                                modifier = Modifier.size(26.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = mark.ifBlank { "·" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = when (mark) {
                                        "X" -> colors.playerOne
                                        "O" -> colors.playerTwo
                                        else -> Color(0xFFB9B4C4)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            GameIcon(game, Modifier.size(56.dp))
        }
    }
}

/** One horizontal featured card: coloured fill, plum text, white preview. */
@Composable
private fun FeaturedGameCard(
    game: GameType,
    background: Color,
    isFeatured: Boolean,
    partnerName: String?,
    onPlay: () -> Unit,
) {
    val category = gameLibraryCategory(game)
    val playLabel = if (partnerName != null) {
        stringResource(R.string.duo_redesign_play_with_partner, partnerName)
    } else {
        stringResource(R.string.duo_redesign_play_game)
    }
    Box(
        modifier = Modifier
            .width(280.dp)
            .background(background, DuoPlayShapes.card)
            .clickable(onClickLabel = playLabel, role = Role.Button) { onPlay() }
            .padding(DuoPlaySpacing.lg),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                if (isFeatured) {
                    Box(
                        modifier = Modifier
                            .background(DuoInk, DuoPlayShapes.chip)
                            .padding(
                                horizontal = DuoPlaySpacing.sm,
                                vertical = DuoPlaySpacing.xxs,
                            ),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.duo_redesign_featured_pill,
                                gameLibraryCategoryLabel(category),
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(1.dp))
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(DuoInk, DuoPlayShapes.avatarSquare),
                    contentAlignment = Alignment.Center,
                ) {
                    GameIcon(game, Modifier.size(32.dp))
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            Text(
                text = game.title,
                style = MaterialTheme.typography.headlineMedium,
                color = DuoInk,
                maxLines = 2,
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
            Text(
                text = game.tagline,
                style = MaterialTheme.typography.bodyMedium,
                color = DuoInk.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                MiniBoardPreview(game)
                Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                Text(
                    text = stringResource(R.string.duo_redesign_minutes, game.minutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = DuoInk.copy(alpha = 0.85f),
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DuoInk, DuoPlayShapes.chip)
                    .padding(vertical = DuoPlaySpacing.sm)
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = playLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
        }
    }
}
