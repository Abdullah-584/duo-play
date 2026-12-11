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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.domain.engine.ScoreboardEngine
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.StatsViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    onBack: () -> Unit,
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val headToHead = state.headToHead
    var periodDays by rememberSaveable { mutableStateOf<Int?>(null) }

    // Refresh on return (Phase 4 item 10): stats go stale the moment a
    // game is recorded elsewhere, so returning here re-reads them.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
        heartsViewModel.refresh()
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
    val heartsEarned = heartsState.transactions.filter { it.amount > 0 }.sumOf { it.amount }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats)) },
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
                .padding(16.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = stringResource(R.string.cd_hearts),
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.stats_your_hearts),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Balance: ${heartsState.balance} hearts",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = "Hearts earned total: $heartsEarned",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = periodDays == null,
                        onClick = { periodDays = null },
                        label = { Text(stringResource(R.string.stats_all_time)) },
                    )
                    FilterChip(
                        selected = periodDays == 7,
                        onClick = { periodDays = 7 },
                        label = { Text(stringResource(R.string.stats_last_7_days)) },
                    )
                    FilterChip(
                        selected = periodDays == 30,
                        onClick = { periodDays = 30 },
                        label = { Text(stringResource(R.string.stats_last_30_days)) },
                    )
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.head_to_head), style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(8.dp))
                        if (headToHead == null || headToHead.totalGames == 0) {
                            Text(stringResource(R.string.stats_no_matches_recorded_yet_play_a_game_and),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(text = "${state.playerOneName} wins: ${headToHead.winsOne}", style = MaterialTheme.typography.bodyLarge)
                            Text(text = "${state.playerTwoName} wins: ${headToHead.winsTwo}", style = MaterialTheme.typography.bodyLarge)
                            Text(text = "Draws: ${headToHead.draws}", style = MaterialTheme.typography.bodyLarge)
                            Text(text = "Total games: ${headToHead.totalGames}", style = MaterialTheme.typography.bodyLarge)
                            val winRate = (headToHead.winRateOne * 100).toInt()
                            Text(text = "${state.playerOneName} win rate: $winRate%", style = MaterialTheme.typography.bodyLarge)
                            // The stored leader id is a profile id (or a
                            // legacy "ONE" / "TWO" slot label); show the
                            // name, never the raw id.
                            val leader = when (val leaderId = headToHead.leaderId) {
                                null -> "Tied"
                                state.pair?.playerOneId -> "Leader: ${state.playerOneName}"
                                state.pair?.playerTwoId -> "Leader: ${state.playerTwoName}"
                                "ONE" -> "Leader: ${state.playerOneName}"
                                "TWO" -> "Leader: ${state.playerTwoName}"
                                else -> "Leader: $leaderId"
                            }
                            Text(text = leader, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.stats_per_player_record), style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(8.dp))
                        if (headToHead == null || headToHead.totalGames == 0) {
                            Text(stringResource(R.string.stats_no_matches_recorded_yet),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val total = headToHead.totalGames
                            val winRateOne = (headToHead.winRateOne * 100).toInt()
                            val winRateTwo = if (total == 0) 0 else (headToHead.winsTwo * 100 / total)
                            Text(
                                text = "${state.playerOneName}: ${headToHead.winsOne} wins, ${headToHead.winsTwo} losses, ${headToHead.draws} draws, win rate $winRateOne%",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = "${state.playerTwoName}: ${headToHead.winsTwo} wins, ${headToHead.winsOne} losses, ${headToHead.draws} draws, win rate $winRateTwo%",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
            item {
                Text(stringResource(R.string.last_results), style = MaterialTheme.typography.titleLarge)
            }
            if (periodDays != null) {
                item {
                    Text(
                        text = "Showing matches from the last $periodDays days.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (filteredRecent.isEmpty()) {
                item {
                    Text(stringResource(R.string.stats_no_results_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(filteredRecent) { match ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(text = match.gameType.title, style = MaterialTheme.typography.titleMedium)
                                val date = Instant.ofEpochMilli(match.playedAtEpochMs)
                                    .atZone(ZoneId.systemDefault())
                                    .format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm"))
                                Text(text = date, style = MaterialTheme.typography.bodyMedium)
                                val heartsForMatch = heartsState.transactions
                                    .filter { it.matchId == match.id }
                                    .sumOf { it.amount }
                                if (heartsForMatch != 0) {
                                    Text(
                                        text = "Hearts: ${if (heartsForMatch > 0) "+" else ""}$heartsForMatch",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                text = "${match.scoreOne} - ${match.scoreTwo}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
            item {
                Text(stringResource(R.string.per_game_stats), style = MaterialTheme.typography.titleLarge)
            }
            if (periodDays != null) {
                item {
                    Text(stringResource(R.string.stats_from_the_recent_matches_in_this_period),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (perGameToShow.isEmpty()) {
                item {
                    Text(stringResource(R.string.stats_no_per_game_stats_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(perGameToShow.entries.sortedBy { it.key.title }) { (game, stats) ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(text = game.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${state.playerOneName} ${stats.winsOne}  |  ${state.playerTwoName} ${stats.winsTwo}  |  Draws ${stats.draws}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            item {
                Text(stringResource(R.string.milestones), style = MaterialTheme.typography.titleLarge)
            }
            items(state.milestones) { milestone ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(16.dp)) {
                        Icon(
                            imageVector = if (milestone.achieved) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (milestone.achieved) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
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
