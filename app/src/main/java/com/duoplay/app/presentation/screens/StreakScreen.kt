package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.domain.engine.StreakRestoreEngine
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Calendar month view drawn in code. Played days are derived from the real
 * streak data: the current streak counts back from the last played date.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreakScreen(
    onBack: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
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
    val month = YearMonth.from(today)
    val firstDay = month.atDay(1)
    // Monday-first offset: DayOfWeek value 1 (Mon) .. 7 (Sun)
    val offset = firstDay.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val lastPlayed = streak?.lastPlayedDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val playedDays = mutableSetOf<LocalDate>()
    if (lastPlayed != null && streak != null && streak.currentDays > 0) {
        for (i in 0 until streak.currentDays) {
            playedDays.add(lastPlayed.minusDays(i.toLong()))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.streak)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Card(modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "${streak?.currentDays ?: 0}", style = MaterialTheme.typography.headlineLarge)
                        Text(stringResource(R.string.current_streak), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Card(modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "${streak?.longestDays ?: 0}", style = MaterialTheme.typography.headlineLarge)
                        Text(stringResource(R.string.longest_streak), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Streak freezes left: ${streak?.freezesLeft ?: 0}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.streak_a_freeze_saves_your_streak_if_you_miss_a),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            val restoreCheck = StreakRestoreEngine.eligibility(
                streak?.lastPlayedDate,
                today.toString(),
                streak?.currentDays ?: 0,
                heartsState.restoresUsed,
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.streak_restore_your_streak),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Your hearts: ${heartsState.balance}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (restoreCheck.eligible) {
                        Text(stringResource(R.string.streak_restore_your_streak_from_the_missed_day),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = { heartsViewModel.restoreStreak() }) {
                            Text("Restore for ${restoreCheck.cost ?: 0} hearts")
                        }
                    } else {
                        Text(
                            text = restoreCheck.reason ?: "Your streak cannot be restored.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    heartsState.message?.let { message ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = { heartsViewModel.clearMessage() }) {
                                Text(stringResource(R.string.chat_dismiss))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { day ->
                    Text(
                        text = day,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            val cells = mutableListOf<LocalDate?>()
            repeat(offset) { cells.add(null) }
            for (day in 1..daysInMonth) cells.add(month.atDay(day))
            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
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
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            played -> MaterialTheme.colorScheme.primary
                                            isToday -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = date.dayOfMonth.toString(),
                                    color = if (played) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.reminder_8pm_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.streak_get_reminded_at_8pm_if_you_have_not_play),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
