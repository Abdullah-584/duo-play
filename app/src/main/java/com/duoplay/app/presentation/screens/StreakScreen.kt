package com.duoplay.app.presentation.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.domain.engine.StreakRestoreEngine
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GoldHeroCard
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Streak — restyled to the UX Pilot reference (spec §4.8, pg-10).
 * Layout and colours only: all data and wiring are the existing ones
 * (streak from [HomeViewModel], balance/restore from [HeartsViewModel],
 * 8pm reminder from [SettingsViewModel]).
 *
 * Calendar month view drawn in code. Played days are derived from the
 * real streak data: the current streak counts back from the last played
 * date. A past day that was not played is shown as missed; the month
 * navigation only changes which month is shown, never the data.
 *
 * Assumed §2 component signatures (built by the components agent, see
 * REDESIGN_UXPILOT.md §2): HeartsPill(balance: Int);
 * RefHeader(eyebrow: String, title: String, trailing: @Composable (() -> Unit)?);
 * IconChip(icon: ImageVector, tint: Color);
 * GoldHeroCard / DarkCard as containers with a content lambda;
 * PrimaryButton(text: String, onClick: () -> Unit).
 */
@Composable
fun StreakScreen(
    onBack: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val colors = DuoPlayThemeTokens.colors
    val homeState by homeViewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val reminder8pm by settingsViewModel.reminder8pm.collectAsState()
    val streak = homeState.streak
    // Phase 5: turning the 8pm reminder on asks for the system
    // POST_NOTIFICATIONS permission (Android 13+, targetSdk 36).
    val context = LocalContext.current
    val notificationPermission = rememberNotificationPermissionState()

    // Refresh on return (Phase 4 item 10): the streak and the restore
    // state change when games are played or restored elsewhere.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeViewModel.refresh()
        heartsViewModel.refresh()
    }
    // A streak/daily day is a UTC calendar date (Phase 4 date rule):
    // the month shown is the UTC month, matching the streak dates.
    val today = LocalDate.parse(DateUtils.todayString())
    var shownMonth by remember { mutableStateOf(YearMonth.from(today)) }
    val currentMonth = YearMonth.from(today)
    val firstDay = shownMonth.atDay(1)
    // Monday-first offset: DayOfWeek value 1 (Mon) .. 7 (Sun)
    val offset = firstDay.dayOfWeek.value - 1
    val daysInMonth = shownMonth.lengthOfMonth()
    val lastPlayed = streak?.lastPlayedDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val playedDays = mutableSetOf<LocalDate>()
    if (lastPlayed != null && streak != null && streak.currentDays > 0) {
        for (i in 0 until streak.currentDays) {
            playedDays.add(lastPlayed.minusDays(i.toLong()))
        }
    }
    val currentDays = streak?.currentDays ?: 0
    val longestDays = streak?.longestDays ?: 0

    // "This week": the Monday-to-Sunday week containing today (UTC).
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val playedThisWeek = (0 until 7).count { weekStart.plusDays(it.toLong()) in playedDays }

    val restoreCheck = StreakRestoreEngine.eligibility(
        streak?.lastPlayedDate,
        today.toString(),
        currentDays,
        heartsState.restoresUsed,
    )
    val missedDate = StreakRestoreEngine.restoredDate(streak?.lastPlayedDate, today.toString())
    val missedLabel = missedDate?.let {
        runCatching {
            LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        }.getOrNull() ?: it
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DuoPlaySpacing.xl)
            .padding(top = DuoPlaySpacing.md, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.md),
    ) {
        // Back circle (this screen is reached from the Rewards switcher).
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(colors.surfaceElevated)
                .clickable(
                    onClickLabel = stringResource(R.string.back),
                    role = Role.Button,
                    onClick = onBack,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = colors.ink,
                modifier = Modifier.size(24.dp),
            )
        }
        RefHeader(
            stringResource(R.string.rewards_streak_eyebrow),
            stringResource(R.string.streak),
        ) {
            HeartsPill(heartsState.balance)
        }
        // The streak itself comes from HomeViewModel: its failure
        // banners at the top, not just the hearts ledger's, so a
        // zero streak is never presented as real after a failed load.
        if (heartsState.loadError || homeState.loadError) {
            LoadErrorBanner(onRetry = {
                heartsViewModel.refresh()
                homeViewModel.refresh()
            })
        }
        // Gold hero card: giant streak, best pill, next-day line.
        GoldHeroCard {
            Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Dark flame chip on the gold card.
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.rewardText, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.LocalFireDepartment,
                            contentDescription = null,
                            tint = colors.reward,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(
                                Color.Black.copy(alpha = 0.08f),
                                DuoPlayShapes.chip,
                            )
                            .padding(
                                horizontal = DuoPlaySpacing.sm,
                                vertical = DuoPlaySpacing.xs,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.rewards_streak_best, longestDays),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.rewardText,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                Text(
                    text = "$currentDays",
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.rewardText,
                )
                Text(
                    text = stringResource(R.string.rewards_streak_day_streak),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.rewardText,
                )
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                Text(
                    text = when {
                        currentDays <= 0 -> stringResource(R.string.rewards_streak_start_today)
                        lastPlayed == today -> stringResource(R.string.rewards_streak_played_today)
                        else -> stringResource(
                            R.string.rewards_streak_complete_today,
                            currentDays + 1,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.rewardText,
                )
            }
        }
        // Calendar card with month navigation.
        DarkCard {
            Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                            .clickable(
                                onClickLabel = stringResource(R.string.rewards_streak_previous_month),
                                role = Role.Button,
                            ) { shownMonth = shownMonth.minusMonths(1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.ChevronLeft,
                            contentDescription = stringResource(R.string.rewards_streak_previous_month),
                            tint = colors.ink,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = "${shownMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${shownMonth.year}",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                            .clickable(
                                enabled = shownMonth < currentMonth,
                                onClickLabel = stringResource(R.string.rewards_streak_next_month),
                                role = Role.Button,
                            ) { shownMonth = shownMonth.plusMonths(1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.ChevronRight,
                            contentDescription = stringResource(R.string.rewards_streak_next_month),
                            tint = if (shownMonth < currentMonth) colors.ink else colors.bodyText,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Row(modifier = Modifier.fillMaxWidth()) {
                    (1..7).forEach { dayValue ->
                        Text(
                            text = DayOfWeek.of(dayValue)
                                .getDisplayName(TextStyle.SHORT, Locale.getDefault())
                                .uppercase(Locale.getDefault()),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.bodyText,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
                val cells = mutableListOf<LocalDate?>()
                repeat(offset) { cells.add(null) }
                for (day in 1..daysInMonth) cells.add(shownMonth.atDay(day))
                val rows = (cells.size + 6) / 7
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((rows * 44).dp),
                    userScrollEnabled = false,
                ) {
                    items(cells) { date ->
                        Box(
                            modifier = Modifier
                                .padding(2.dp)
                                .size(40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (date != null) {
                                val played = date in playedDays
                                val isToday = date == today
                                val isPast = date < today
                                val cellShape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(cellShape)
                                        .then(
                                            if (played) {
                                                Modifier.background(colors.reward)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .then(
                                            when {
                                                isToday -> Modifier.border(
                                                    2.dp,
                                                    colors.playerOne,
                                                    cellShape,
                                                )
                                                isPast && !played -> Modifier.border(
                                                    1.dp,
                                                    colors.line,
                                                    cellShape,
                                                )
                                                else -> Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = date.dayOfMonth.toString(),
                                        color = when {
                                            played -> colors.rewardText
                                            isToday -> colors.ink
                                            else -> colors.bodyText
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendItem(
                        label = stringResource(R.string.rewards_streak_legend_completed),
                        dotColor = colors.reward,
                        ringColor = null,
                    )
                    LegendItem(
                        label = stringResource(R.string.rewards_streak_legend_missed),
                        dotColor = null,
                        ringColor = colors.line,
                    )
                    LegendItem(
                        label = stringResource(R.string.rewards_streak_legend_today),
                        dotColor = null,
                        ringColor = colors.playerOne,
                    )
                }
            }
        }
        // "This week" row card.
        DarkCard {
            Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.rewards_streak_this_week),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.rewards_streak_of_7, playedThisWeek),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .background(colors.line, RoundedCornerShape(50)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((playedThisWeek / 7f).coerceIn(0f, 1f))
                            .height(8.dp)
                            .background(colors.reward, RoundedCornerShape(50)),
                    )
                }
            }
        }
        // Freezes banked (existing data, kept from the old screen).
        Text(
            text = stringResource(R.string.rewards_streak_freezes, streak?.freezesLeft ?: 0),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
        )
        Text(
            text = stringResource(R.string.streak_a_freeze_saves_your_streak_if_you_miss_a),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
        )
        // Milestones.
        Text(
            text = stringResource(R.string.rewards_streak_milestones),
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
        ) {
            val nextUnearned = listOf(3, 7, 30).firstOrNull { longestDays < it }
            listOf(3, 7, 30).forEach { milestone ->
                val earned = longestDays >= milestone
                val inProgress = !earned && milestone == nextUnearned
                Box(modifier = Modifier.weight(1f)) {
                    MilestoneCard(
                        milestone = milestone,
                        earned = earned,
                        inProgress = inProgress,
                        currentDays = currentDays,
                    )
                }
            }
        }
        // Restore card, wired to the existing restore flow.
        DarkCard {
            Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconChip(Icons.Filled.Restore, colors.coralTint)
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.streak_restore_your_streak),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = when {
                                restoreCheck.eligible && missedLabel != null && restoreCheck.cost != null ->
                                    stringResource(
                                        R.string.rewards_streak_restore_missed,
                                        missedLabel,
                                        restoreCheck.cost,
                                    )
                                restoreCheck.reason != null -> restoreCheck.reason
                                else -> stringResource(R.string.streak_restore_your_streak_from_the_missed_day)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
                if (restoreCheck.eligible) {
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.rewards_streak_restore_eligible,
                                heartsState.balance,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        PrimaryButton(
                            text = stringResource(R.string.rewards_streak_restore_button),
                            onClick = { heartsViewModel.restoreStreak() },
                        )
                    }
                }
                heartsState.message?.let { message ->
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = message,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                        )
                        TextButton(onClick = { heartsViewModel.clearMessage() }) {
                            Text(stringResource(R.string.chat_dismiss))
                        }
                    }
                }
            }
        }
        // 8pm reminder (existing wiring, kept).
        DarkCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(DuoPlaySpacing.md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.reminder_8pm_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.streak_get_reminded_at_8pm_if_you_have_not_play),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Switch(
                    checked = reminder8pm,
                    onCheckedChange = {
                        if (it) notificationPermission.request(context)
                        settingsViewModel.setReminder8pm(it)
                    },
                )
            }
        }
    }

    NotificationPermissionDialogs(notificationPermission)
}

/** Calendar legend entry: gold dot, ring, or coral ring + label. */
@Composable
private fun LegendItem(label: String, dotColor: Color?, ringColor: Color?) {
    val colors = DuoPlayThemeTokens.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .then(
                    when {
                        dotColor != null -> Modifier.background(dotColor, CircleShape)
                        ringColor != null -> Modifier.border(1.5.dp, ringColor, CircleShape)
                        else -> Modifier
                    },
                ),
        )
        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
        )
    }
}

/**
 * One milestone card (3 / 7 / 30 days). Earned = gold medal icon +
 * "EARNED" in gold + gold border. In progress = the next unearned
 * milestone, showing "N OF M". Locked = lock icon + "LOCKED".
 */
@Composable
private fun MilestoneCard(
    milestone: Int,
    earned: Boolean,
    inProgress: Boolean,
    currentDays: Int,
) {
    val colors = DuoPlayThemeTokens.colors
    DarkCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (earned) {
                        Modifier.border(1.dp, colors.reward, DuoPlayShapes.card)
                    } else {
                        Modifier
                    },
                )
                .padding(DuoPlaySpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        if (earned) colors.reward else colors.surfaceElevated,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (earned || inProgress) Icons.Filled.EmojiEvents else Icons.Filled.Lock,
                    contentDescription = null,
                    tint = if (earned) colors.rewardText else colors.bodyText,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            Text(
                text = stringResource(R.string.rewards_streak_milestone_days, milestone),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = when {
                    earned -> stringResource(R.string.rewards_streak_earned)
                    inProgress -> stringResource(
                        R.string.rewards_streak_milestone_progress,
                        currentDays,
                        milestone,
                    )
                    else -> stringResource(R.string.rewards_streak_locked)
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (earned) colors.reward else colors.bodyText,
            )
        }
    }
}
