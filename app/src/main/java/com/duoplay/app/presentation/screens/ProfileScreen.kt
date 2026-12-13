package com.duoplay.app.presentation.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.duoplay.app.domain.engine.ThemeShop
import com.duoplay.app.domain.model.Achievements
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.DarkPillButton
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.components.StatMiniCard
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import com.duoplay.app.presentation.viewmodel.StatsViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Profile (v1.18, pg-17). Achievements are derived from real recorded
 * stats only (the [StatsViewModel] achievements — 24 of them, v1.19).
 * The display name is edited locally because AuthRepository has no
 * profile-update method; the override is stored in PreferencesStore
 * and used across the app.
 *
 * [onSettings], [onPairing], [onThemes] and [onStats] are the navigation the
 * gear, "View", "Change" and "Statistics" buttons need. They are optional so the
 * existing call site keeps compiling until the nav agent wires them;
 * each control is only shown when its callback is provided, so no
 * button is ever dead. [onBack] is kept for the call site; the
 * screen is a Profile-tab screen (pg-17 shows the bottom nav, no
 * back button).
 *
 * No email is shown: no email address is stored anywhere in the app
 * (Profile has no email field and AuthRepository exposes none), so
 * the reference's "Player 1 · email" line is "Player 1" here rather
 * than a made-up address.
 */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    statsViewModel: StatsViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    onSettings: (() -> Unit)? = null,
    onPairing: (() -> Unit)? = null,
    onThemes: (() -> Unit)? = null,
    onStats: (() -> Unit)? = null,
) {
    val homeState by homeViewModel.state.collectAsState()
    val statsState by statsViewModel.state.collectAsState()
    val colors = DuoPlayThemeTokens.colors
    val equippedThemeId by settingsViewModel.equippedThemeId.collectAsState()
    var editingName by rememberSaveable { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf("") }

    // Refresh on return (Phase 4 item 10): level, XP and achievements
    // move when games are recorded elsewhere.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeViewModel.refresh()
        statsViewModel.refresh()
    }

    val profile = homeState.profile
    val displayName = homeState.displayName.ifBlank { stringResource(R.string.games_player_one_name) }
    val initials = profile?.avatarInitials?.ifBlank { displayName.take(2).uppercase() } ?: displayName.take(2).uppercase()
    val level = profile?.level ?: 1
    val xp = profile?.xp ?: 0

    val pair = homeState.pair
    val isPaired = pair != null && pair.archivedAtEpochMs == null
    val partnerName = if (isPaired) {
        homeState.partnerDisplayName?.takeIf { it.isNotBlank() }
            ?: statsState.playerTwoName
    } else {
        null
    }
    val connectedSince = if (isPaired && pair != null && pair.createdAtEpochMs > 0) {
        Instant.ofEpochMilli(pair.createdAtEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.US))
    } else {
        null
    }
    val streakDays = homeState.streak?.currentDays ?: pair?.streakDays ?: 0
    val headToHead = statsState.headToHead
    val winRate = ((headToHead?.winRateOne ?: 0f) * 100).toInt()
    val themeName = ThemeShop.themeById(equippedThemeId)?.name
        ?: ThemeShop.THEMES.first().name
    val achievements = statsState.achievements
    val achievedCount = achievements.count { it.achieved }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.profile),
                    style = MaterialTheme.typography.displayLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (onSettings != null) {
                    IconButton(
                        onClick = onSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.surface, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.settings),
                            tint = colors.ink,
                        )
                    }
                }
            }
        }
        // Profile/level/streak (Home) and achievements (Stats) are
        // loaded data: a failure banners instead of showing
        // "Player One", level 1 and 0 achievements as real.
        if (homeState.loadError || statsState.loadError) {
            item {
                LoadErrorBanner(onRetry = {
                    homeViewModel.refresh()
                    statsViewModel.refresh()
                })
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Avatar: initials in a coral rounded square,
                    // with a small coral X badge (Player 1).
                    Box(
                        modifier = Modifier.size(72.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .background(colors.playerOne, DuoPlayShapes.avatarSquare),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.headlineLarge,
                                color = DuoInk,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .align(Alignment.BottomEnd)
                                .background(colors.playerOne, CircleShape)
                                .border(2.dp, colors.background, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "X",
                                style = MaterialTheme.typography.titleMedium,
                                color = DuoInk,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.redesign_profile_player_one),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(
                                R.string.redesign_profile_level_xp,
                                level,
                                xp,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                DarkPillButton(
                    text = stringResource(R.string.redesign_profile_edit),
                    onClick = {
                        nameDraft = displayName
                        editingName = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            if (isPaired && partnerName != null) {
                DarkCard(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Partner avatar: initials in a teal circle,
                        // with a small teal O badge (Player 2).
                        val partnerInitials = partnerName.trim().split(Regex("\\s+"))
                            .filter { it.isNotEmpty() }
                            .let { parts ->
                                if (parts.size == 1) parts[0].take(2).uppercase()
                                else "${parts[0].first()}${parts[1].first()}".uppercase()
                            }
                        Box(
                            modifier = Modifier.size(56.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(colors.playerTwo, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = partnerInitials,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = DuoInk,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .align(Alignment.BottomEnd)
                                    .background(colors.playerTwo, CircleShape)
                                    .border(2.dp, colors.background, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "O",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DuoInk,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.redesign_profile_partner,
                                    partnerName,
                                ),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.ink,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(colors.playerTwo, CircleShape),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (connectedSince != null) {
                                        stringResource(
                                            R.string.redesign_profile_connected_since,
                                            connectedSince,
                                        )
                                    } else {
                                        stringResource(R.string.redesign_profile_connected)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.playerTwo,
                                )
                            }
                        }
                        if (onPairing != null) {
                            DarkPillButton(
                                text = stringResource(R.string.redesign_profile_view),
                                onClick = onPairing,
                            )
                        }
                    }
                }
            } else {
                DarkCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.redesign_profile_no_partner),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.redesign_profile_no_partner_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    if (onPairing != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PrimaryButton(
                            text = stringResource(R.string.redesign_profile_pair_now),
                            onClick = onPairing,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    StatMiniCard(
                        label = stringResource(R.string.redesign_profile_games),
                        value = "${headToHead?.totalGames ?: 0}",
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    // StatMiniCard has no value-colour slot, so the
                    // coral win-rate card mirrors its layout here
                    // (pg-17 shows the win rate in coral).
                    CoralStatMiniCard(
                        label = stringResource(R.string.redesign_profile_win_rate),
                        value = "$winRate%",
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    StatMiniCard(
                        label = stringResource(R.string.redesign_profile_day_streak),
                        value = "$streakDays",
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.achievements),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(
                        R.string.redesign_profile_achievements_of,
                        achievedCount,
                        achievements.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
        item {
            if (achievements.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.profile_no_achievements_yet_play_matches_to_earn,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(achievements) { achievement ->
                        AchievementTile(achievement = achievement)
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconChip(
                        icon = Icons.Filled.BarChart,
                        tint = colors.tealTint,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.redesign_profile_statistics),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.redesign_profile_statistics_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    if (onStats != null) {
                        DarkPillButton(
                            text = stringResource(R.string.redesign_profile_view),
                            onClick = onStats,
                        )
                    }
                }
            }
        }
        item {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Theme swatch: P1 square + P2 circle, as on the
                    // shop cards.
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.surfaceElevated, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .background(colors.playerOne, DuoPlayShapes.avatarSquare),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .background(colors.playerTwo, CircleShape),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.redesign_profile_current_theme),
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.2.sp,
                            ),
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = themeName,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    if (onThemes != null) {
                        PrimaryButton(
                            text = stringResource(R.string.redesign_profile_change),
                            onClick = onThemes,
                        )
                    }
                }
            }
        }
        item {
            // Clearance for the floating bottom nav (wired by the nav agent).
            Spacer(modifier = Modifier.height(96.dp))
        }
    }

    if (editingName) {
        AlertDialog(
            onDismissRequest = { editingName = false },
            title = {
                Text(
                    text = stringResource(R.string.profile_edit_display_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink,
                )
            },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text(stringResource(R.string.auth_display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                PrimaryButton(
                    text = stringResource(R.string.save),
                    onClick = {
                        if (nameDraft.isNotBlank()) {
                            settingsViewModel.setDisplayName(nameDraft.trim())
                            homeViewModel.refresh()
                        }
                        editingName = false
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = stringResource(R.string.cancel),
                    onClick = { editingName = false },
                )
            },
            containerColor = colors.paper,
            shape = DuoPlayShapes.card,
        )
    }
}

/** StatMiniCard's layout with a coral value (pg-17 win rate). */
@Composable
private fun CoralStatMiniCard(label: String, value: String) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.playerOne,
            )
        }
    }
}

/** Icon per achievement id (v1.19: 24 achievements, one icon family each). */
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
private fun AchievementTile(achievement: Achievements.Achievement) {
    val colors = DuoPlayThemeTokens.colors
    val tint = when {
        !achievement.achieved -> colors.bodyText
        achievement.id.startsWith("quiz_") -> colors.playerTwo
        achievement.id.startsWith("tried_") -> colors.playerOne
        else -> colors.reward
    }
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
    DarkCard(
        modifier = Modifier
            .width(112.dp)
            .semantics { contentDescription = achievementDescription },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        if (achievement.achieved) tint.copy(alpha = 0.2f) else colors.surfaceElevated,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = achievementIcon(achievement.id),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = achievement.title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (achievement.achieved) colors.ink else colors.bodyText,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = achievement.progressText,
                style = MaterialTheme.typography.labelMedium,
                color = colors.bodyText,
                textAlign = TextAlign.Center,
            )
        }
    }
}
