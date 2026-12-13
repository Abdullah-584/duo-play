package com.duoplay.app.presentation.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayColors
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.TreatCatalog
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.presentation.components.DarkPillButton
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.components.SegmentedControl
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import kotlinx.coroutines.launch

/**
 * Treats and Dares (redesign v1.18, spec §4.13).
 *
 * Header + Treats/Dares segmented control, a gold-bordered incoming
 * request card (accept / decline wired to the existing respond flow),
 * a two-column grid of treat tiles (tap to send, real catalogue
 * costs; unaffordable tiles say so instead of silently doing
 * nothing), a dashed Custom Treat tile opening the existing
 * custom-treat flow as a dialog, and a Request history card with
 * "Mark done" wired to the existing flow. The Dares tab mirrors the
 * layout: incoming dare card, a dare composer (sending costs
 * [DareEngine.SEND_COST] Hearts, completing earns the partner
 * [DareEngine.COMPLETE_REWARD] — the real economy amounts), and dare
 * history. All state and wiring is the existing [HeartsViewModel]
 * wiring, unchanged.
 *
 * The history circle in the header scrolls to the Request history
 * section (no separate ledger screen exists).
 *
 * Notes on what is NOT here: there is no dare catalogue in the app —
 * dares are free text sent through the existing `sendDare` flow, so
 * the Dares tab has a composer instead of a fixed tile grid. The
 * balance card from the old screen is gone (the reference has none);
 * affordability is shown on each tile and in the dare composer.
 * Declining an already-accepted request is only possible while it is
 * still incoming (the featured card); history rows offer "Mark done"
 * only, as the reference shows.
 *
 * [partnerName] is the partner's display name when the caller knows
 * it; it falls back to the generic "Partner" label — no ViewModel
 * this screen may use exposes the partner's name.
 */
@Composable
fun TreatsScreen(
    viewModel: HeartsViewModel = hiltViewModel(),
    onBack: () -> Unit,
    partnerName: String? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val partnerDisplay = partnerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.together_partner)
    val treatsTabLabel = stringResource(R.string.treats_treats)
    val daresTabLabel = stringResource(R.string.treats_dares)
    var tab by rememberSaveable { mutableStateOf(treatsTabLabel) }
    var showCustomDialog by rememberSaveable { mutableStateOf(false) }
    var customName by rememberSaveable { mutableStateOf("") }
    var customCostText by rememberSaveable { mutableStateOf("") }
    val customCost = customCostText.toIntOrNull() ?: 0
    val customValid = TreatCatalog.validateCustom(customName.trim(), customCost)
    var dareText by rememberSaveable { mutableStateOf("") }

    // Refresh on return (Phase 4 item 10): a treat answered or a dare
    // completed on the partner's phone changes balances and statuses.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val isReceiverTreat: (TreatRequest) -> Boolean =
        { state.myId.isNotEmpty() && it.toProfileId == state.myId }
    val isReceiverDare: (DareRequest) -> Boolean =
        { state.myId.isNotEmpty() && it.toProfileId == state.myId }
    val incomingTreat = remember(state.treats, state.myId) {
        state.treats
            .filter { isReceiverTreat(it) && it.status == TreatStatus.REQUESTED }
            .maxByOrNull { it.createdAtEpochMs }
    }
    val incomingDare = remember(state.dares, state.myId) {
        state.dares
            .filter { isReceiverDare(it) && it.status == DareStatus.SENT }
            .maxByOrNull { it.createdAtEpochMs }
    }
    // The featured incoming request is shown in its own card above,
    // so history lists everything else (most recent first).
    val historyTreats = remember(state.treats, incomingTreat) {
        state.treats.filter { it.id != incomingTreat?.id }
            .sortedByDescending { it.createdAtEpochMs }
    }
    val historyDares = remember(state.dares, incomingDare) {
        state.dares.filter { it.id != incomingDare?.id }
            .sortedByDescending { it.createdAtEpochMs }
    }
    val showingTreats = tab == treatsTabLabel
    val incomingCount = (if (state.message != null) 1 else 0) +
        (if ((showingTreats && incomingTreat != null) || (!showingTreats && incomingDare != null)) 1 else 0)
    // LazyColumn order: [message?] [incoming?] send heading, send
    // grid/composer, history heading, history card — so the history
    // heading sits at this index.
    val historyIndex = incomingCount + 2

    Scaffold(containerColor = colors.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.dp, colors.line, CircleShape)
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
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f)) {
                    RefHeader(
                        eyebrow = stringResource(R.string.together_eyebrow),
                        title = stringResource(R.string.together_treats_dares_title),
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .border(1.dp, colors.line, CircleShape)
                                    .clickable(
                                        onClickLabel = stringResource(R.string.together_cd_history),
                                        role = Role.Button,
                                    ) {
                                        scope.launch {
                                            listState.animateScrollToItem(historyIndex)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.History,
                                    contentDescription = stringResource(R.string.together_cd_history),
                                    tint = colors.ink,
                                )
                            }
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            SegmentedControl(
                options = listOf(treatsTabLabel, daresTabLabel),
                selected = tab,
                onSelected = { tab = it },
            )
            Spacer(modifier = Modifier.height(16.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.loadError) {
                    item(key = "load-error") {
                        LoadErrorBanner(onRetry = { viewModel.refresh() })
                    }
                }
                state.message?.let { message ->
                    item(key = "message") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = colors.paper),
                            border = BorderStroke(1.dp, colors.line),
                            shape = DuoPlayShapes.card,
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = message,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink,
                                )
                                TextButton(onClick = { viewModel.clearMessage() }) {
                                    Text(stringResource(R.string.chat_dismiss))
                                }
                            }
                        }
                    }
                }
                if (showingTreats) {
                    incomingTreat?.let { treat ->
                        item(key = "incoming") {
                            IncomingTreatCard(
                                treat = treat,
                                partnerDisplay = partnerDisplay,
                                onAccept = { viewModel.updateTreat(treat.id, TreatStatus.ACCEPTED) },
                                onDecline = { viewModel.updateTreat(treat.id, TreatStatus.DECLINED) },
                            )
                        }
                    }
                    item(key = "sendHeading") {
                        Text(
                            stringResource(R.string.treats_send_a_treat),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    item(key = "sendGrid") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val tiles: List<TreatCatalog.TreatDef?> =
                                TreatCatalog.TREATS.map { it as TreatCatalog.TreatDef? } + null
                            tiles.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { treat ->
                                        if (treat == null) {
                                            CustomTreatTile(
                                                onClick = { showCustomDialog = true },
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            val canAfford = state.balance >= treat.cost
                                            TreatTile(
                                                treat = treat,
                                                canAfford = canAfford,
                                                onRequest = { viewModel.requestTreat(treat.id) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    if (row.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                    item(key = "historyHeading") {
                        Text(
                            stringResource(R.string.together_request_history),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    item(key = "historyCard") {
                        if (historyTreats.isEmpty()) {
                            Text(
                                stringResource(R.string.treats_no_treats_yet),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        } else {
                            TreatHistoryCard(
                                treats = historyTreats,
                                myId = state.myId,
                                partnerDisplay = partnerDisplay,
                                onMarkDone = { viewModel.updateTreat(it, TreatStatus.DONE) },
                            )
                        }
                    }
                } else {
                    incomingDare?.let { dare ->
                        item(key = "incoming") {
                            IncomingDareCard(
                                dare = dare,
                                partnerDisplay = partnerDisplay,
                                onAccept = { viewModel.updateDare(dare.id, DareStatus.ACCEPTED) },
                                onDecline = { viewModel.updateDare(dare.id, DareStatus.DECLINED) },
                            )
                        }
                    }
                    item(key = "sendHeading") {
                        Text(
                            stringResource(R.string.together_send_a_dare),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    item(key = "sendComposer") {
                        DareComposerCard(
                            text = dareText,
                            onTextChange = { dareText = it },
                            balance = state.balance,
                            onSend = {
                                viewModel.sendDare(dareText)
                                dareText = ""
                            },
                        )
                    }
                    item(key = "historyHeading") {
                        Text(
                            stringResource(R.string.together_request_history),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    item(key = "historyCard") {
                        if (historyDares.isEmpty()) {
                            Text(
                                stringResource(R.string.treats_no_dares_yet),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        } else {
                            DareHistoryCard(
                                dares = historyDares,
                                myId = state.myId,
                                partnerDisplay = partnerDisplay,
                                onMarkDone = { viewModel.updateDare(it, DareStatus.COMPLETED) },
                            )
                        }
                    }
                }
                // Room for the floating bottom nav.
                item { Spacer(modifier = Modifier.height(96.dp)) }
            }
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text(stringResource(R.string.treats_custom_treat)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text(stringResource(R.string.treats_treat_name)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customCostText,
                        onValueChange = { customCostText = it.filter { char -> char.isDigit() } },
                        label = { Text(stringResource(R.string.treats_cost_in_hearts)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!customValid) {
                        Text(
                            stringResource(R.string.treats_custom_treats_cost_30_to_300_hearts),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            },
            confirmButton = {
                PrimaryButton(
                    text = stringResource(R.string.treats_request_custom_treat),
                    onClick = {
                        viewModel.requestTreat("custom", customName.trim(), customCost)
                        customName = ""
                        customCostText = ""
                        showCustomDialog = false
                    },
                    enabled = customValid,
                )
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = colors.paper,
            shape = DuoPlayShapes.card,
        )
    }
}

/** Gold-bordered incoming treat request with Accept / Decline. */
@Composable
private fun IncomingTreatCard(
    treat: TreatRequest,
    partnerDisplay: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.reward),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(colors.reward, CircleShape),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.together_incoming_request).uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = colors.reward,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = relativeTimeLabel(treat.createdAtEpochMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.bodyText,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconChip(treatIcon(treat.treatId), colors.goldTint)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = treat.treatName,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = TreatCatalog.treatById(treat.treatId)?.description
                            ?: stringResource(
                                R.string.together_custom_treat_from,
                                partnerDisplay,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostButton(
                    text = stringResource(R.string.treats_decline),
                    onClick = onDecline,
                    enabled = TreatFlow.canTransition(treat.status, TreatStatus.DECLINED),
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    text = stringResource(R.string.treats_accept),
                    onClick = onAccept,
                    enabled = TreatFlow.canTransition(treat.status, TreatStatus.ACCEPTED),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Gold-bordered incoming dare with Accept / Decline. */
@Composable
private fun IncomingDareCard(
    dare: DareRequest,
    partnerDisplay: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.reward),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(colors.reward, CircleShape),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.together_incoming_request).uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = colors.reward,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = relativeTimeLabel(dare.createdAtEpochMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.bodyText,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconChip(Icons.Filled.Whatshot, colors.goldTint)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = dare.dareText,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.together_dare_from, partnerDisplay),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostButton(
                    text = stringResource(R.string.treats_decline),
                    onClick = onDecline,
                    enabled = DareEngine.canTransition(dare.status, DareStatus.DECLINED),
                    modifier = Modifier.weight(1f),
                )
                PrimaryButton(
                    text = stringResource(R.string.treats_accept),
                    onClick = onAccept,
                    enabled = DareEngine.canTransition(dare.status, DareStatus.ACCEPTED),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** One catalogue treat tile: icon chip, title, description, real cost. */
@Composable
private fun TreatTile(
    treat: TreatCatalog.TreatDef,
    canAfford: Boolean,
    onRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        onClick = onRequest,
        enabled = canAfford,
        modifier = modifier.heightIn(min = 148.dp),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconChip(treatIcon(treat.id), treatTint(treat.id, colors))
            Text(
                text = treat.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = treat.description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (canAfford) {
                    stringResource(R.string.together_cost_hearts, treat.cost)
                } else {
                    stringResource(R.string.together_need_hearts, treat.cost)
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (canAfford) colors.reward else colors.bodyText,
            )
        }
    }
}

/** Dashed-border tile opening the custom-treat flow. */
@Composable
private fun CustomTreatTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Box(
        modifier = modifier
            .heightIn(min = 148.dp)
            .background(colors.paper, DuoPlayShapes.card)
            .dashedBorder(colors.line, 24.dp)
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconChip(Icons.Filled.Edit, colors.surfaceElevated)
            Text(
                text = stringResource(R.string.treats_custom_treat),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = stringResource(R.string.together_write_your_own),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
    }
}

/** Free-text dare composer. Sending costs real Hearts; completion earns the partner real Hearts. */
@Composable
private fun DareComposerCard(
    text: String,
    onTextChange: (String) -> Unit,
    balance: Int,
    onSend: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    val canSend = DareEngine.canSend(balance)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                placeholder = { Text(stringResource(R.string.together_write_a_dare)) },
                shape = DuoPlayShapes.chip,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surface,
                    unfocusedContainerColor = colors.surface,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = colors.ink,
                    unfocusedTextColor = colors.ink,
                    cursorColor = colors.ink,
                    focusedPlaceholderColor = colors.bodyText,
                    unfocusedPlaceholderColor = colors.bodyText,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(
                    R.string.together_dare_cost,
                    DareEngine.SEND_COST,
                    DareEngine.COMPLETE_REWARD,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            if (!canSend) {
                Text(
                    text = stringResource(
                        R.string.together_need_hearts_dare,
                        DareEngine.SEND_COST,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.playerOneText,
                )
            }
            PrimaryButton(
                text = stringResource(R.string.together_send_dare),
                onClick = onSend,
                enabled = text.isNotBlank() && canSend,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Request history for treats: status icon, title line, status · time, "Mark done" when applicable. */
@Composable
private fun TreatHistoryCard(
    treats: List<TreatRequest>,
    myId: String,
    partnerDisplay: String,
    onMarkDone: (String) -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column {
            treats.forEachIndexed { index, treat ->
                val isReceiver = myId.isNotEmpty() && treat.toProfileId == myId
                val isSender = myId.isNotEmpty() && treat.fromProfileId == myId
                HistoryRow(
                    icon = when (treat.status) {
                        TreatStatus.DONE -> Icons.Filled.Check
                        TreatStatus.ACCEPTED -> Icons.Filled.Check
                        TreatStatus.DECLINED -> Icons.Filled.Close
                        TreatStatus.REQUESTED -> Icons.Filled.HourglassEmpty
                    },
                    iconTint = when (treat.status) {
                        TreatStatus.DONE, TreatStatus.ACCEPTED -> colors.tealTint
                        TreatStatus.DECLINED -> colors.coralTint
                        TreatStatus.REQUESTED -> colors.goldTint
                    },
                    title = when {
                        isSender -> stringResource(
                            R.string.together_history_sent_to,
                            treat.treatName,
                            partnerDisplay,
                        )
                        isReceiver -> stringResource(
                            R.string.together_history_from,
                            treat.treatName,
                            partnerDisplay,
                        )
                        else -> treat.treatName
                    },
                    subtitle = "${treatStatusLabel(treat.status)} · ${relativeTimeLabel(treat.createdAtEpochMs)}",
                    showMarkDone = isReceiver && treat.status == TreatStatus.ACCEPTED,
                    onMarkDone = { onMarkDone(treat.id) },
                )
                if (index < treats.lastIndex) {
                    HorizontalDivider(color = colors.line, thickness = 1.dp)
                }
            }
        }
    }
}

/** Request history for dares, same layout as treats. */
@Composable
private fun DareHistoryCard(
    dares: List<DareRequest>,
    myId: String,
    partnerDisplay: String,
    onMarkDone: (String) -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column {
            dares.forEachIndexed { index, dare ->
                val isReceiver = myId.isNotEmpty() && dare.toProfileId == myId
                val isSender = myId.isNotEmpty() && dare.fromProfileId == myId
                HistoryRow(
                    icon = when (dare.status) {
                        DareStatus.COMPLETED -> Icons.Filled.Check
                        DareStatus.ACCEPTED -> Icons.Filled.Check
                        DareStatus.DECLINED -> Icons.Filled.Close
                        DareStatus.SENT -> Icons.Filled.HourglassEmpty
                    },
                    iconTint = when (dare.status) {
                        DareStatus.COMPLETED, DareStatus.ACCEPTED -> colors.tealTint
                        DareStatus.DECLINED -> colors.coralTint
                        DareStatus.SENT -> colors.goldTint
                    },
                    title = when {
                        isSender -> stringResource(
                            R.string.together_history_sent_to,
                            dare.dareText,
                            partnerDisplay,
                        )
                        isReceiver -> stringResource(
                            R.string.together_history_from,
                            dare.dareText,
                            partnerDisplay,
                        )
                        else -> dare.dareText
                    },
                    subtitle = "${dareStatusLabel(dare.status)} · ${relativeTimeLabel(dare.createdAtEpochMs)}",
                    showMarkDone = isReceiver && dare.status == DareStatus.ACCEPTED,
                    onMarkDone = { onMarkDone(dare.id) },
                )
                if (index < dares.lastIndex) {
                    HorizontalDivider(color = colors.line, thickness = 1.dp)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    showMarkDone: Boolean,
    onMarkDone: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(iconTint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.ink,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        if (showMarkDone) {
            Spacer(modifier = Modifier.width(8.dp))
            DarkPillButton(
                text = stringResource(R.string.treats_mark_done),
                onClick = onMarkDone,
            )
        }
    }
}

private fun treatIcon(id: String): ImageVector = when (id) {
    "coffee_treat" -> Icons.Filled.Coffee
    "dessert_treat" -> Icons.Filled.Cake
    "movie_night" -> Icons.Filled.Movie
    "favourite_meal" -> Icons.Filled.Restaurant
    "relax_treat" -> Icons.Filled.Spa
    "surprise_date" -> Icons.Filled.Favorite
    else -> Icons.Filled.CardGiftcard
}

private fun treatTint(id: String, colors: DuoPlayColors): Color = when (id) {
    "coffee_treat" -> colors.goldTint
    "dessert_treat" -> colors.coralTint
    "movie_night" -> colors.tealTint
    "favourite_meal" -> colors.tealTint
    "relax_treat" -> colors.surfaceElevated
    "surprise_date" -> colors.coralTint
    else -> colors.surfaceElevated
}

/** Dashed rounded-rectangle border (the Custom Treat tile). */
private fun Modifier.dashedBorder(color: Color, cornerRadius: Dp): Modifier = drawBehind {
    val strokeWidth = 1.dp.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
        size = Size(size.width - strokeWidth, size.height - strokeWidth),
        cornerRadius = CornerRadius(cornerRadius.toPx()),
        style = Stroke(
            width = strokeWidth,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
        ),
    )
}

@Composable
private fun treatStatusLabel(status: TreatStatus): String = when (status) {
    TreatStatus.REQUESTED -> stringResource(R.string.together_status_pending)
    TreatStatus.ACCEPTED -> stringResource(R.string.together_status_accepted)
    TreatStatus.DONE -> stringResource(R.string.together_status_done)
    TreatStatus.DECLINED -> stringResource(R.string.together_status_declined)
}

@Composable
private fun dareStatusLabel(status: DareStatus): String = when (status) {
    DareStatus.SENT -> stringResource(R.string.together_status_pending)
    DareStatus.ACCEPTED -> stringResource(R.string.together_status_accepted)
    DareStatus.COMPLETED -> stringResource(R.string.together_status_done)
    DareStatus.DECLINED -> stringResource(R.string.together_status_declined)
}

/** "2h ago" style label from a real epoch-ms timestamp. */
@Composable
private fun relativeTimeLabel(epochMs: Long): String {
    val diffMinutes = ((System.currentTimeMillis() - epochMs).coerceAtLeast(0L) / 60_000L)
    return when {
        diffMinutes < 1 -> stringResource(R.string.together_time_just_now)
        diffMinutes < 60 -> stringResource(R.string.together_time_minutes_ago, diffMinutes.toInt())
        diffMinutes < 24 * 60 -> stringResource(
            R.string.together_time_hours_ago,
            (diffMinutes / 60).toInt(),
        )
        else -> stringResource(
            R.string.together_time_days_ago,
            (diffMinutes / (24 * 60)).toInt(),
        )
    }
}
