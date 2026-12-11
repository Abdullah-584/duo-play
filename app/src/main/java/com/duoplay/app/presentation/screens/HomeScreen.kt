package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.navigation.DuoPlayRoute
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.time.LocalDate
import java.time.LocalTime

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

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = true,
                    onClick = {},
                    icon = { Icon(Icons.Filled.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Streak.route) },
                    icon = { Icon(Icons.Filled.LocalFireDepartment, contentDescription = "Streak") },
                    label = { Text("Streak") },
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Notes.route) },
                    icon = { Icon(Icons.Filled.Note, contentDescription = "Notes") },
                    label = { Text("Notes") },
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Chat.route) },
                    icon = { Icon(Icons.Filled.Chat, contentDescription = "Chat") },
                    label = { Text("Chat") },
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { onNavigate(DuoPlayRoute.Profile.route) },
                    icon = { Icon(Icons.Filled.Person, contentDescription = "Profile") },
                    label = { Text("Profile") },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (state.loading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                return@Column
            }
            val name = state.displayName.ifBlank { "Player One" }
            Text(
                text = "${viewModel.greeting(hour)}, $name",
                style = MaterialTheme.typography.headlineMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Pick a game and play together.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))

            // Partner card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (state.pair != null) {
                        Text(text = "Paired", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Playing together since day one. Invite code: ${state.pair!!.inviteCode}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = { onNavigate(DuoPlayRoute.Stats.route) }) {
                            Text("View head-to-head stats")
                        }
                    } else {
                        Text(text = "No partner yet", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Pair with your partner to share games, streaks, notes and chat.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = { onNavigate(DuoPlayRoute.Pairing.route) }) {
                            Text("Pair now")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Streak chip + daily challenge
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(DuoPlayRoute.Streak.route) },
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "${state.streak?.currentDays ?: 0} day streak", style = MaterialTheme.typography.titleMedium)
                        Text(text = "Longest: ${state.streak?.longestDays ?: 0} days", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Card(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(DuoPlayRoute.Stats.route) },
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Head to head", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${state.recentMatches.size} recent matches",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Hearts balance + treats and dares
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(DuoPlayRoute.Shop.route) },
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = "Hearts",
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${heartsState.balance} hearts",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = "Tap to open the Themes Shop",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Card(
                    modifier = Modifier.weight(1f),
                    onClick = { onNavigate(DuoPlayRoute.Treats.route) },
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Treats and Dares", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${heartsState.treats.size} treats  |  ${heartsState.dares.size} dares",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            state.challenge?.let { challenge ->
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Daily challenge", style = MaterialTheme.typography.labelLarge)
                        Text(text = challenge.title, style = MaterialTheme.typography.titleMedium)
                        Text(text = challenge.description, style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Progress ${challenge.progress}/${challenge.targetCount}  |  Reward ${challenge.xpReward} XP",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (challenge.isDone) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = { heartsViewModel.claimChallengeReward(LocalDate.now().toString()) }) {
                                Text("Claim ${HeartsEngine.DAILY_CHALLENGE} hearts")
                            }
                        }
                    }
                }
            }

            if (state.tasks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "Daily tasks", style = MaterialTheme.typography.titleMedium)
                        state.tasks.forEach { task ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = task.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Progress ${task.progress}/${task.targetCount}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (task.isDone) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(onClick = { heartsViewModel.claimTaskReward(task.id, LocalDate.now().toString()) }) {
                                    Text("Claim ${HeartsEngine.DAILY_TASK} hearts")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Text(text = "All games", style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(12.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1200.dp),
            ) {
                items(GameType.all()) { game ->
                    Card(
                        onClick = { onGameClick(game) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(text = game.title, style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = game.tagline,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "${game.minutes} min",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(onClick = { onNavigate(DuoPlayRoute.Stats.route) }, modifier = Modifier.weight(1f)) {
                    Text("Stats")
                }
                Button(onClick = { onNavigate(DuoPlayRoute.Settings.route) }, modifier = Modifier.weight(1f)) {
                    Text("Settings")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(onClick = { onNavigate(DuoPlayRoute.Shop.route) }, modifier = Modifier.weight(1f)) {
                    Text("Themes Shop")
                }
                Button(onClick = { onNavigate(DuoPlayRoute.Treats.route) }, modifier = Modifier.weight(1f)) {
                    Text("Treats and Dares")
                }
            }
        }
    }
}
