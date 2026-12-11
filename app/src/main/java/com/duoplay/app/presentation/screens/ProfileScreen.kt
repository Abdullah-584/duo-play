package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import com.duoplay.app.presentation.viewmodel.SettingsViewModel
import com.duoplay.app.presentation.viewmodel.StatsViewModel

/**
 * Achievements are derived from real recorded stats only. The display name is
 * edited locally because AuthRepository has no profile-update method; the
 * override is stored in PreferencesStore and used across the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    statsViewModel: StatsViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val homeState by homeViewModel.state.collectAsState()
    val statsState by statsViewModel.state.collectAsState()
    var editingName by rememberSaveable { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf("") }

    // Refresh on return (Phase 4 item 10): level, XP and milestones
    // move when games are recorded elsewhere.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeViewModel.refresh()
        statsViewModel.refresh()
    }

    val profile = homeState.profile
    val displayName = homeState.displayName.ifBlank { "Player One" }
    val initials = profile?.avatarInitials?.ifBlank { displayName.take(2).uppercase() } ?: displayName.take(2).uppercase()
    val level = profile?.level ?: 1
    val xp = profile?.xp ?: 0
    val coins = profile?.coins ?: 0
    val xpForNextLevel = level * 100

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Card(
                            colors = androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier.size(88.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = initials,
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = displayName, style = MaterialTheme.typography.headlineMedium)
                        IconButton(onClick = {
                            nameDraft = displayName
                            editingName = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.profile_edit_display_name))
                        }
                    }
                    Text(
                        text = "Level $level  |  $xp / $xpForNextLevel XP  |  $coins coins",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Text(stringResource(R.string.achievements), style = MaterialTheme.typography.titleLarge)
            }
            val achieved = statsState.milestones.filter { it.achieved }
            if (achieved.isEmpty()) {
                item {
                    Text(stringResource(R.string.profile_no_achievements_yet_play_matches_to_earn),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(achieved) { milestone ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(16.dp)) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.padding(start = 12.dp)) {
                                Text(text = milestone.title, style = MaterialTheme.typography.titleMedium)
                                Text(text = milestone.description, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingName) {
        AlertDialog(
            onDismissRequest = { editingName = false },
            title = { Text(stringResource(R.string.profile_edit_display_name)) },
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
                Button(
                    onClick = {
                        if (nameDraft.isNotBlank()) {
                            settingsViewModel.setDisplayName(nameDraft.trim())
                            homeViewModel.refresh()
                        }
                        editingName = false
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingName = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
