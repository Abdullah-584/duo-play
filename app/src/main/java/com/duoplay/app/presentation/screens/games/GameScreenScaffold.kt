package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.duoplay.app.domain.model.GameMode

/**
 * Shared scaffold for all 16 game screens: top bar, score header, online
 * state banner, and a bottom action row. Online mode shows a real state:
 * when Supabase is not configured it says so and offers local play; when it
 * is configured it shows a waiting state on the partner's turn.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = onRematch, modifier = Modifier.weight(1f)) {
                    Text("Rematch")
                }
                Button(onClick = onHome, modifier = Modifier.weight(1f)) {
                    Text("Home")
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "Player One: $scoreOne", style = MaterialTheme.typography.titleMedium)
                Text(text = "Player Two: $scoreTwo", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = turnText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (mode == GameMode.ONLINE && !onlineConfigured) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Online play is not configured on this device.",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Supabase is not set up, so your partner cannot connect. You can play locally on this phone instead.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = onPlayLocalInstead) {
                            Text("Play locally instead")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            } else if (mode == GameMode.ONLINE && isPartnerTurn) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Waiting for your partner's move",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Your partner is thinking. The board updates when their move arrives.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            content()
        }
    }
}

@Composable
fun EndGameDialog(
    title: String,
    subtitle: String,
    onRematch: () -> Unit,
    onHome: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = { Text(subtitle) },
        confirmButton = {
            Button(onClick = onRematch) { Text("Rematch") }
        },
        dismissButton = {
            OutlinedButton(onClick = onHome) { Text("Home") }
        },
    )
}
