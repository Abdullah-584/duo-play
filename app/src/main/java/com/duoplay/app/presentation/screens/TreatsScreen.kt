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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.TreatCatalog
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Treats and Dares: send a treat from the catalogue (or a custom one),
 * answer incoming treats, and answer dares. Only the receiver sees the
 * action buttons; the sender only sees the status.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TreatsScreen(
    viewModel: HeartsViewModel = hiltViewModel(),
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var customName by rememberSaveable { mutableStateOf("") }
    var customCostText by rememberSaveable { mutableStateOf("") }
    val customCost = customCostText.toIntOrNull() ?: 0
    val customValid = TreatCatalog.validateCustom(customName.trim(), customCost)

    // Refresh on return (Phase 4 item 10): a treat answered or a dare
    // completed on the partner's phone changes balances and statuses.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.treats_treats_and_dares)) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = stringResource(R.string.cd_hearts),
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${state.balance} hearts",
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
            }
            state.message?.let { message ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = { viewModel.clearMessage() }) {
                                Text(stringResource(R.string.chat_dismiss))
                            }
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.treats_send_a_treat), style = MaterialTheme.typography.titleLarge)
            }
            items(TreatCatalog.TREATS) { treat ->
                val canAfford = state.balance >= treat.cost
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = treat.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = treat.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${treat.cost} hearts",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(
                                onClick = { viewModel.requestTreat(treat.id) },
                                enabled = canAfford,
                            ) {
                                Text(if (canAfford) "Request" else "Need ${treat.cost} hearts")
                            }
                        }
                    }
                }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.treats_custom_treat), style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customName,
                            onValueChange = { customName = it },
                            label = { Text(stringResource(R.string.treats_treat_name)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customCostText,
                            onValueChange = { customCostText = it.filter { char -> char.isDigit() } },
                            label = { Text(stringResource(R.string.treats_cost_in_hearts)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!customValid) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(stringResource(R.string.treats_custom_treats_cost_30_to_300_hearts),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                viewModel.requestTreat("custom", customName.trim(), customCost)
                                customName = ""
                                customCostText = ""
                            },
                            enabled = customValid,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.treats_request_custom_treat))
                        }
                    }
                }
            }

            item {
                Text(stringResource(R.string.treats_treats), style = MaterialTheme.typography.titleLarge)
            }
            if (state.treats.isEmpty()) {
                item {
                    Text(stringResource(R.string.treats_no_treats_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.treats) { treat ->
                    TreatCard(
                        treat = treat,
                        isReceiver = state.myId.isNotEmpty() && treat.toProfileId == state.myId,
                        isSender = state.myId.isNotEmpty() && treat.fromProfileId == state.myId,
                        onUpdate = { status -> viewModel.updateTreat(treat.id, status) },
                    )
                }
            }

            item {
                Text(stringResource(R.string.treats_dares), style = MaterialTheme.typography.titleLarge)
            }
            item {
                Text(
                    text = "Completing a dare earns ${DareEngine.COMPLETE_REWARD} hearts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.dares.isEmpty()) {
                item {
                    Text(stringResource(R.string.treats_no_dares_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(state.dares) { dare ->
                    DareCard(
                        dare = dare,
                        isReceiver = state.myId.isNotEmpty() && dare.toProfileId == state.myId,
                        isSender = state.myId.isNotEmpty() && dare.fromProfileId == state.myId,
                        onUpdate = { status -> viewModel.updateDare(dare.id, status) },
                    )
                }
            }
        }
    }
}

private fun formatDate(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm"))

@Composable
private fun TreatCard(
    treat: TreatRequest,
    isReceiver: Boolean,
    isSender: Boolean,
    onUpdate: (TreatStatus) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = treat.treatName, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${treat.cost} hearts  |  ${formatDate(treat.createdAtEpochMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when {
                    isSender -> "You sent this  |  Status: ${treat.status.name}"
                    isReceiver -> "Sent to you  |  Status: ${treat.status.name}"
                    else -> "Status: ${treat.status.name}"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (isReceiver && treat.status == TreatStatus.REQUESTED) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onUpdate(TreatStatus.ACCEPTED) },
                        enabled = TreatFlow.canTransition(treat.status, TreatStatus.ACCEPTED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_accept))
                    }
                    OutlinedButton(
                        onClick = { onUpdate(TreatStatus.DECLINED) },
                        enabled = TreatFlow.canTransition(treat.status, TreatStatus.DECLINED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_decline))
                    }
                }
            }
            if (isReceiver && treat.status == TreatStatus.ACCEPTED) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onUpdate(TreatStatus.DONE) },
                        enabled = TreatFlow.canTransition(treat.status, TreatStatus.DONE),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_mark_done))
                    }
                    OutlinedButton(
                        onClick = { onUpdate(TreatStatus.DECLINED) },
                        enabled = TreatFlow.canTransition(treat.status, TreatStatus.DECLINED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_decline))
                    }
                }
            }
        }
    }
}

@Composable
private fun DareCard(
    dare: DareRequest,
    isReceiver: Boolean,
    isSender: Boolean,
    onUpdate: (DareStatus) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = dare.dareText, style = MaterialTheme.typography.titleMedium)
            Text(
                text = formatDate(dare.createdAtEpochMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when {
                    isSender -> "You sent this  |  Status: ${dare.status.name}"
                    isReceiver -> "Sent to you  |  Status: ${dare.status.name}"
                    else -> "Status: ${dare.status.name}"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (isReceiver && dare.status == DareStatus.SENT) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onUpdate(DareStatus.ACCEPTED) },
                        enabled = DareEngine.canTransition(dare.status, DareStatus.ACCEPTED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_accept))
                    }
                    OutlinedButton(
                        onClick = { onUpdate(DareStatus.DECLINED) },
                        enabled = DareEngine.canTransition(dare.status, DareStatus.DECLINED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_decline))
                    }
                }
            }
            if (isReceiver && dare.status == DareStatus.ACCEPTED) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onUpdate(DareStatus.COMPLETED) },
                        enabled = DareEngine.canTransition(dare.status, DareStatus.COMPLETED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_mark_complete))
                    }
                    OutlinedButton(
                        onClick = { onUpdate(DareStatus.DECLINED) },
                        enabled = DareEngine.canTransition(dare.status, DareStatus.DECLINED),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.treats_decline))
                    }
                }
            }
        }
    }
}
