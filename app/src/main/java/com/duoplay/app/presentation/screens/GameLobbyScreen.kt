package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType

// Only Rock Paper Scissors takes a best-of length: its engine builds the
// series from it. Reaction Race is always first to 4 (best of 7) and the
// other series games have fixed round counts (5 rounds), so no picker.
private val bestOfGames = setOf(GameType.ROCK_PAPER_SCISSORS)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameLobbyScreen(
    game: GameType,
    onBack: () -> Unit,
    onPlay: (GameMode, BotDifficulty, Int) -> Unit,
) {
    var mode by remember { mutableStateOf(GameMode.LOCAL) }
    var difficulty by remember { mutableStateOf(BotDifficulty.MEDIUM) }
    var bestOf by rememberSaveable { mutableStateOf(3) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(game.title) },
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
            Text(text = game.tagline, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "About ${game.minutes} minutes for two players.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))

            Text(stringResource(R.string.how_to_play), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == GameMode.LOCAL,
                    onClick = { mode = GameMode.LOCAL },
                    label = { Text(stringResource(R.string.local)) },
                )
                if (game.supportsOnline) {
                    FilterChip(
                        selected = mode == GameMode.ONLINE,
                        onClick = { mode = GameMode.ONLINE },
                        label = { Text(stringResource(R.string.online)) },
                    )
                }
                if (game.supportsBot) {
                    FilterChip(
                        selected = mode == GameMode.BOT,
                        onClick = { mode = GameMode.BOT },
                        label = { Text(stringResource(R.string.bot)) },
                    )
                }
            }
            Text(
                text = when (mode) {
                    GameMode.LOCAL -> "Both players share this phone and take turns."
                    GameMode.ONLINE -> "Play with your partner over the internet. You need to be paired and signed in."
                    GameMode.BOT -> "Play against the bot on this phone."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (mode == GameMode.BOT) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(stringResource(R.string.bot_difficulty), style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotDifficulty.entries.forEach { level ->
                        FilterChip(
                            selected = difficulty == level,
                            onClick = { difficulty = level },
                            label = { Text(level.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
            if (game in bestOfGames) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(stringResource(R.string.best_of), style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 5, 7).forEach { value ->
                        FilterChip(
                            selected = bestOf == value,
                            onClick = { bestOf = value },
                            label = { Text("Best of $value") },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = { onPlay(mode, difficulty, bestOf) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.play))
            }
        }
    }
}
