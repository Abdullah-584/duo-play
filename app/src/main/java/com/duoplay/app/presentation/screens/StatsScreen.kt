package com.duoplay.app.presentation.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.engine.LevelCurve
import com.duoplay.app.domain.model.Achievements
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MATCH_STATUS_FINISHED
import com.duoplay.app.domain.model.winnerSlot
import com.duoplay.app.presentation.components.CrownBadge
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.components.SegmentedControl
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import com.duoplay.app.presentation.viewmodel.StatsViewModel

/**
 * Statistics (v1.18, pg-16). All data comes from [StatsViewModel],
 * [HeartsViewModel] (hearts balance + this month's earned hearts) and
 * [HomeViewModel] (level / XP) — no new data is invented.
 *
 * The Week / Month / All time switch filters the recent matches (as
 * the old FilterChips did) and every card that derives from them:
 * total games, win rate, head-to-head, last 10 and per-game. The
 * level card is all-time (level and XP are not period values).
 *
 * The win-rate chart has no weekly series in [StatsViewModel], so it
 * is derived from the recent matches the ViewModel already exposes,
 * grouped by week over the last 6 weeks. Weeks with no matches have
 * no point — they are never plotted as zero.
 *
 * [onBack] is kept for the call site; the screen is a Profile-tab
 * screen (pg-16 shows the bottom nav, no back button), so the tab
 * bar is the way out — the nav agent owns that wiring.
 */
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    onBack: () -> Unit,
    heartsViewModel: HeartsViewModel = hiltViewModel(),
    homeViewModel: HomeViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val homeState by homeViewModel.state.collectAsState()
    val colors = DuoPlayThemeTokens.colors
    val headToHead = state.headToHead
    var periodDays by rememberSaveable { mutableStateOf<Int?>(null) }

    // Refresh on return (Phase 4 item 10): stats go stale the moment a
    // game is recorded elsewhere, so returning here re-reads them.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        heartsViewModel.refresh()
        homeViewModel.refresh()
    }

    // Period filter applies to the recent list (via ScoreboardEngine) and to
    // the per-game counts, which are re-derived from the filtered recent
    // matches because the full match history is not exposed here.
    val filteredRecent = periodDays?.let { days ->
        ScoreboardEngine.inPeriod(state.recent, System.currentTimeMillis(), days)
    } ?: state.recent
    val pair = heartsState.pair
    val periodPerGame: Map<GameType, GameStats> = filteredRecent
        .groupBy { it.gameType }
        .mapValues { (_, matches) ->
            GameStats(
                winsOne = matches.count {
                    it.winnerId == "ONE" || (pair != null && it.winnerId == pair.playerOneId)
                },
                winsTwo = matches.count {
                    it.winnerId == "TWO" ||
                        (pair != null && pair.playerTwoId.isNotEmpty() && it.winnerId == pair.playerTwoId)
                },
                draws = matches.count { it.winnerId == null },
            )
        }
    val perGameToShow = if (periodDays == null) state.perGame else periodPerGame

    // Period head-to-head, counted the same way headToHeadFrom counts
    // (finished matches only, bot wins credit nobody — see winnerSlot).
    val finishedFiltered = remember(filteredRecent) {
        filteredRecent.filter { it.status == MATCH_STATUS_FINISHED }
    }
    val periodWinsOne = finishedFiltered.count { winnerSlot(it, state.pair) == 1 }
    val periodWinsTwo = finishedFiltered.count { winnerSlot(it, state.pair) == 2 }
    val periodDraws = finishedFiltered.count { winnerSlot(it, state.pair) == 0 }
    val periodTotal = finishedFiltered.size

    val isAllTime = periodDays == null
    val totalGames = if (isAllTime) headToHead?.totalGames ?: 0 else periodTotal
    val winsOne = if (isAllTime) headToHead?.winsOne ?: 0 else periodWinsOne
    val winsTwo = if (isAllTime) headToHead?.winsTwo ?: 0 else periodWinsTwo
    val draws = if (isAllTime) headToHead?.draws ?: 0 else periodDraws
    val winRate = if (isAllTime) {
        ((headToHead?.winRateOne ?: 0f) * 100).toInt()
    } else if (periodTotal == 0) {
        0
    } else {
        periodWinsOne * 100 / periodTotal
    }
    val distinctGames = if (isAllTime) state.perGame.keys.size else periodPerGame.keys.size
    // The stored leader id is a profile id (or a legacy "ONE" / "TWO"
    // slot label); show the name, never the raw id.
    val leaderName: String? = if (isAllTime) {
        when (val leaderId = headToHead?.leaderId) {
            null -> null
            state.pair?.playerOneId -> state.playerOneName
            state.pair?.playerTwoId -> state.playerTwoName
            "ONE" -> state.playerOneName
            "TWO" -> state.playerTwoName
            else -> null
        }
    } else {
        when {
            periodWinsOne > periodWinsTwo -> state.playerOneName
            periodWinsTwo > periodWinsOne -> state.playerTwoName
            else -> null
        }
    }
    val periodLabelRes = when (periodDays) {
        7 -> R.string.redesign_stats_win_rate_week
        30 -> R.string.redesign_stats_win_rate_month
        else -> R.string.redesign_stats_win_rate_all
    }

    // Weekly win rate for player one, last 6 weeks (W1 oldest, W6
    // current week), from the recent matches. Null = no matches that
    // week, so the chart never invents a zero.
    val weekMs = 7L * 24 * 60 * 60 * 1000
    val nowMs = System.currentTimeMillis()
    val weeklyRates: List<Float?> = remember(state.recent, state.pair) {
        (5 downTo 0).map { weeksAgo ->
            val start = nowMs - (weeksAgo + 1) * weekMs
            val end = nowMs - weeksAgo * weekMs
            val inWeek = state.recent.filter {
                it.status == MATCH_STATUS_FINISHED && it.playedAtEpochMs in start until end
            }
            if (inWeek.isEmpty()) {
                null
            } else {
                inWeek.count { winnerSlot(it, state.pair) == 1 }.toFloat() / inWeek.size
            }
        }
    }

    // Level / XP (all-time) and hearts earned this month. Level and XP
    // are the real stored profiles.level / profiles.xp; the "X / Y XP"
    // denominator and the bar use the one XP curve (LevelCurve, Fix 2,
    // FIXES_UXPILOT_GAPS.md §2: 25 * (L-1) * (L+2)), so X is the XP
    // earned inside the current level and Y is what the level spans.
    val profile = homeState.profile
    val level = profile?.level ?: 1
    val xp = profile?.xp ?: 0
    val xpIntoLevel = LevelCurve.xpIntoLevel(xp)
    val xpForLevel = xpIntoLevel + LevelCurve.xpToNextLevel(xp)
    val monthStartMs = remember {
        java.time.LocalDate.now(java.time.ZoneOffset.UTC).withDayOfMonth(1)
            .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val heartsThisMonth = heartsState.transactions
        .filter { it.createdAtEpochMs >= monthStartMs && it.amount > 0 }
        .sumOf { it.amount }

    val weekLabel = stringResource(R.string.redesign_stats_week)
    val monthLabel = stringResource(R.string.redesign_stats_month)
    val allTimeLabel = stringResource(R.string.stats_all_time)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(16.dp))
            RefHeader(
                eyebrow = stringResource(R.string.redesign_stats_your_record),
                title = stringResource(R.string.redesign_stats_title),
                trailing = { HeartsPill(balance = heartsState.balance) },
            )
        }
        if (state.loadError || heartsState.loadError || homeState.loadError) {
            item {
                LoadErrorBanner(onRetry = {
                    viewModel.refresh()
                    heartsViewModel.refresh()
                    homeViewModel.refresh()
                })
            }
        }
        item {
            SegmentedControl(
                options = listOf(weekLabel, monthLabel, allTimeLabel),
                selected = when (periodDays) {
                    7 -> weekLabel
                    30 -> monthLabel
                    else -> allTimeLabel
                },
                onSelected = { option ->
                    periodDays = when (option) {
                        weekLabel -> 7
                        monthLabel -> 30
                        else -> null
                    }
                },
            )
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                DarkCard(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.redesign_stats_total_games),
                        style = MaterialTheme.typography.labelMedium.copy(
                            letterSpacing = 1.2.sp,
                        ),
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$totalGames",
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.redesign_stats_across_games,
                            distinctGames,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Card(
                    modifier = Modifier.weight(1f),
                    shape = DuoPlayShapes.card,
                    colors = CardDefaults.cardColors(containerColor = colors.playerOne),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.redesign_stats_win_rate),
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.2.sp,
                            ),
                            color = DuoInk,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$winRate%",
                            style = MaterialTheme.typography.headlineLarge,
                            color = DuoInk,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(periodLabelRes, state.playerOneName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = DuoInk,
                        )
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.redesign_stats_head_to_head),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (leaderName != null) {
                        CrownBadge()
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                R.string.redesign_stats_leads,
                                leaderName,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.reward,
                        )
                    } else if (totalGames > 0) {
                        Text(
                            text = stringResource(R.string.redesign_stats_tied),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.bodyText,
                        )
                    }
                }
                if (totalGames == 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.stats_no_matches_recorded_yet_play_a_game_and,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        HeadToHeadNumber(
                            value = winsOne,
                            label = stringResource(
                                R.string.redesign_stats_wins_label,
                                state.playerOneName,
                            ),
                            color = colors.playerOne,
                        )
                        HeadToHeadNumber(
                            value = draws,
                            label = stringResource(R.string.redesign_stats_draws_label),
                            color = colors.ink,
                        )
                        HeadToHeadNumber(
                            value = winsTwo,
                            label = stringResource(
                                R.string.redesign_stats_wins_label,
                                state.playerTwoName,
                            ),
                            color = colors.playerTwo,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    SplitBar(
                        segments = listOf(
                            winsOne to colors.playerOne,
                            draws to colors.line,
                            winsTwo to colors.playerTwo,
                        ),
                    )
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            R.string.redesign_stats_win_rate_chart,
                            state.playerOneName,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.redesign_stats_last_6_weeks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (weeklyRates.all { it == null }) {
                    Text(
                        text = stringResource(R.string.redesign_stats_no_weekly_data),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    WeeklyWinRateChart(rates = weeklyRates)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        (1..6).forEach { week ->
                            Text(
                                text = context.getString(R.string.stats_w, week),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.bodyText,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.redesign_stats_last_10),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                if (filteredRecent.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.stats_no_results_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        filteredRecent.take(10).forEach { match ->
                            val slot = winnerSlot(match, state.pair)
                            val letter = when (slot) {
                                1 -> "W"
                                2, -1 -> "L"
                                else -> "D"
                            }
                            val chipColor = when (slot) {
                                1 -> colors.playerOne
                                2, -1 -> colors.playerTwo
                                else -> colors.surfaceElevated
                            }
                            val chipTextColor = when (slot) {
                                0 -> colors.bodyText
                                else -> DuoInk
                            }
                            val chipDescription = stringResource(
                                R.string.stats_chip_description,
                                match.gameType.title,
                                when (slot) {
                                    1 -> stringResource(
                                        R.string.redesign_stats_you_win,
                                        state.playerOneName,
                                    )
                                    2, -1 -> stringResource(
                                        R.string.redesign_stats_partner_win,
                                        state.playerTwoName,
                                    )
                                    else -> stringResource(R.string.redesign_stats_draw)
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .background(chipColor, DuoPlayShapes.avatarSquare)
                                    .semantics {
                                        contentDescription = chipDescription
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = letter,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = chipTextColor,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LegendDot(
                            color = colors.playerOne,
                            text = stringResource(
                                R.string.redesign_stats_you_win,
                                state.playerOneName,
                            ),
                        )
                        LegendDot(
                            color = colors.playerTwo,
                            text = stringResource(
                                R.string.redesign_stats_partner_win,
                                state.playerTwoName,
                            ),
                        )
                        LegendDot(
                            color = colors.bodyText,
                            text = stringResource(R.string.redesign_stats_draw),
                        )
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.redesign_stats_per_game),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                if (perGameToShow.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.stats_no_per_game_stats_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    perGameToShow.entries.sortedBy { it.key.title }.forEach { (game, stats) ->
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = game.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = "${stats.winsOne} – ${stats.winsTwo}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (stats.winsOne == 0 && stats.winsTwo == 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(colors.line, DuoPlayShapes.chip),
                            )
                        } else {
                            SplitBar(
                                segments = listOf(
                                    stats.winsOne to colors.playerOne,
                                    stats.winsTwo to colors.playerTwo,
                                ),
                            )
                        }
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.redesign_stats_level, level),
                        style = MaterialTheme.typography.labelMedium.copy(
                            letterSpacing = 1.2.sp,
                        ),
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .background(colors.reward, DuoPlayShapes.chip)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = colors.rewardText,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                R.string.redesign_stats_hearts_this_month,
                                heartsThisMonth,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.rewardText,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.redesign_stats_xp,
                        xpIntoLevel,
                        xpForLevel,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                val xpProgressLabel = stringResource(
                    R.string.redesign_stats_xp,
                    xpIntoLevel,
                    xpForLevel,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(colors.line, DuoPlayShapes.chip)
                        .semantics {
                            contentDescription = xpProgressLabel
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(LevelCurve.progressFraction(xp))
                            .fillMaxHeight()
                            .background(colors.reward, DuoPlayShapes.chip),
                    )
                }
                if (state.achievements.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.achievements) { achievement ->
                            AchievementChip(achievement = achievement)
                        }
                    }
                }
            }
        }
        item {
            // Clearance for the floating bottom nav (wired by the nav agent).
            Spacer(modifier = Modifier.height(96.dp))
        }
    }
}

@Composable
private fun HeadToHeadNumber(value: Int, label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$value",
            style = MaterialTheme.typography.displayLarge,
            color = color,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = DuoPlayThemeTokens.colors.bodyText,
        )
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, DuoPlayShapes.chip),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = DuoPlayThemeTokens.colors.bodyText,
        )
    }
}

/** Proportional split bar; every segment gets at least weight 1 so a shutout still shows. */
@Composable
private fun SplitBar(
    segments: List<Pair<Int, Color>>,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(DuoPlayShapes.chip)
            .background(colors.line),
    ) {
        segments.forEach { (weight, color) ->
            Box(
                modifier = Modifier
                    .weight(weight.coerceAtLeast(1).toFloat())
                    .fillMaxHeight()
                    .background(color),
            )
        }
    }
}

/** Coral line chart of player-one win rate per week; null weeks have no point. */
@Composable
private fun WeeklyWinRateChart(
    rates: List<Float?>,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp),
    ) {
        val width = size.width
        val height = size.height
        val topPad = 12.dp.toPx()
        val bottomPad = 8.dp.toPx()
        val plotHeight = height - topPad - bottomPad
        // Grid lines at 0 / 50 / 100%.
        listOf(0f, 0.5f, 1f).forEach { fraction ->
            val y = topPad + plotHeight * (1f - fraction)
            drawLine(
                color = colors.line,
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1.dp.toPx(),
            )
        }
        val points = rates.mapIndexedNotNull { index, rate ->
            rate?.let {
                val x = width * (index + 0.5f) / rates.size
                val y = topPad + plotHeight * (1f - it.coerceIn(0f, 1f))
                Offset(x, y)
            }
        }
        if (points.size >= 2) {
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = path,
                color = colors.playerOne,
                style = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
        points.forEachIndexed { index, point ->
            drawCircle(
                color = colors.playerOne,
                radius = if (index == points.lastIndex) 5.dp.toPx() else 3.5.dp.toPx(),
                center = point,
            )
        }
    }
}

/** Icon per achievement id (same mapping as ProfileScreen's tiles). */
private fun achievementIcon(id: String): ImageVector = when {
    id.startsWith("quiz_") -> Icons.Filled.Star
    id.startsWith("tried_") -> Icons.Filled.SportsEsports
    id.startsWith("streak_") -> Icons.Filled.LocalFireDepartment
    id.startsWith("hearts_") -> Icons.Filled.Favorite
    id.startsWith("tasks_") || id.startsWith("challenge_") -> Icons.Filled.CheckCircle
    id == "treat_1" -> Icons.Filled.CardGiftcard
    id == "dare_1" -> Icons.Filled.Bolt
    else -> Icons.Filled.EmojiEvents
}

@Composable
private fun AchievementChip(achievement: Achievements.Achievement) {
    val colors = DuoPlayThemeTokens.colors
    val achievementDescription = if (achievement.achieved) {
        stringResource(
            R.string.duo_achievement_achieved_description,
            achievement.title, achievement.progressText,
        )
    } else {
        stringResource(
            R.string.duo_achievement_locked_description,
            achievement.title, achievement.progressText,
        )
    }
    val tint = when {
        !achievement.achieved -> colors.bodyText
        achievement.id.startsWith("quiz_") -> colors.playerTwo
        achievement.id.startsWith("tried_") -> colors.playerOne
        else -> colors.reward
    }
    Row(
        modifier = Modifier
            .background(colors.surfaceElevated, DuoPlayShapes.chip)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { contentDescription = achievementDescription },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = achievementIcon(achievement.id),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = achievement.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (achievement.achieved) colors.ink else colors.bodyText,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = achievement.progressText,
            style = MaterialTheme.typography.labelMedium,
            color = colors.bodyText,
        )
    }
}
