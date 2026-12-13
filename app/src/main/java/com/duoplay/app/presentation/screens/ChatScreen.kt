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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BackHand
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.viewmodel.ChatViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The fixed quick-reaction texts. The first four are the existing
 * quick messages (also [ChatMessage.REACTIONS]); the fifth is a new
 * short message for the gamepad circle, because the reference shows
 * five circles and the app only had four texts.
 */
val QUICK_REACTIONS = listOf("Love it", "Nice move", "Rematch?", "Good game", "Your move!")

private sealed interface ChatListEntry {
    data class DateHeader(val label: String, val date: LocalDate) : ChatListEntry
    data class MessageEntry(val message: ChatMessage) : ChatListEntry
}

private data class QuickReaction(
    val icon: ImageVector,
    val label: String,
    val tint: Color,
    val iconTint: Color,
)

/**
 * Chat (redesign v1.18, spec §4.9).
 *
 * Back circle, partner avatar (teal circle "O" — the Player Two mark),
 * partner name + "Private space", date pills, partner bubbles left
 * with avatar + time, own bubbles coral right with time. All live
 * message / send / retry wiring is the existing [ChatViewModel]
 * wiring, unchanged.
 *
 * Honest omissions, all deliberate (see report):
 * - No "…" overflow button: no overflow actions exist in the
 *   ViewModel, so there is nothing real for it to open.
 * - No attach icon: no attach flow exists, so the input has no dead
 *   button.
 * - The subtitle (v1.19 Fix 1) reads the partner's real Realtime
 *   presence: "Online · Private space" in teal while tracked,
 *   "Offline" muted otherwise. Online is never claimed without
 *   presence data.
 * - No "Read" receipt: [ChatMessage] has no read state, so own
 *   bubbles show the time only.
 * - No challenge card: no challenge-message type exists in the chat
 *   model, so there is nothing to render one from.
 * - The reaction chip ("♥ 1") appears only when
 *   [ChatMessage.reaction] is non-null — exactly one reaction is
 *   stored, so the count is honestly 1.
 *
 * [partnerName] is the partner's display name when the caller knows
 * it; it falls back to the generic "Partner" label — no ViewModel
 * this screen may use exposes the partner's name.
 */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onBack: () -> Unit,
    onPair: () -> Unit,
    partnerName: String? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    val state by viewModel.state.collectAsState()
    var draft by rememberSaveable { mutableStateOf("") }

    val partnerDisplay = partnerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.together_partner)
    val todayLabel = stringResource(R.string.together_today)
    val yesterdayLabel = stringResource(R.string.together_yesterday)

    // If the pair changed while this screen was in the back stack (the
    // user paired from here), coming back re-opens the subscription
    // for the new pair id. Same pattern as PairingScreen. The
    // visibility flag is set first: it gates read marking (see
    // ChatViewModel.setChatVisible), so a message arriving while the
    // user is on Pairing is never marked read.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.setChatVisible(true)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.setChatVisible(false)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val sorted = remember(state.messages) { state.messages.sortedBy { it.sentAtEpochMs } }
    val entries: List<ChatListEntry> = remember(sorted, todayLabel, yesterdayLabel) {
        buildList {
            var lastDate: LocalDate? = null
            sorted.forEach { message ->
                val date = Instant.ofEpochMilli(message.sentAtEpochMs)
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                if (date != lastDate) {
                    val label = when (date) {
                        LocalDate.now() -> todayLabel.uppercase()
                        LocalDate.now().minusDays(1) -> yesterdayLabel
                        else -> date.format(
                            DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()),
                        )
                    }
                    add(ChatListEntry.DateHeader(label, date))
                    lastDate = date
                }
                add(ChatListEntry.MessageEntry(message))
            }
        }
    }
    val listState = rememberLazyListState()
    // New messages land at the bottom; keep the latest visible.
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.scrollToItem(entries.size - 1)
    }

    // The five quick reactions: the four existing quick-message texts
    // plus the new fifth ("Your move!"), each sent as a real message
    // through the existing sendMessage path.
    val quickReactions = listOf(
        QuickReaction(
            Icons.Filled.Favorite,
            stringResource(R.string.quick_love_it),
            colors.coralTint,
            colors.playerOne,
        ),
        QuickReaction(
            Icons.Filled.Whatshot,
            stringResource(R.string.quick_nice_move),
            colors.goldTint,
            colors.reward,
        ),
        QuickReaction(
            Icons.Filled.EmojiEmotions,
            stringResource(R.string.quick_good_game),
            colors.tealTint,
            colors.playerTwo,
        ),
        QuickReaction(
            Icons.Filled.BackHand,
            stringResource(R.string.quick_rematch),
            colors.surfaceElevated,
            colors.ink,
        ),
        QuickReaction(
            Icons.Filled.SportsEsports,
            stringResource(R.string.together_quick_your_move),
            colors.surfaceElevated,
            colors.ink,
        ),
    )

    Scaffold(containerColor = colors.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Top bar: back circle, partner avatar, name + subtitle.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .border(1.dp, colors.line, CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = colors.ink,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(colors.playerTwo, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "O",
                        style = MaterialTheme.typography.titleLarge,
                        color = DuoInk,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = partnerDisplay,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink,
                    )
                    // Presence subtitle (v1.19 Fix 1): "Online ·
                    // Private space" in teal while the partner is
                    // tracked on the pair's presence channel,
                    // "Offline" muted otherwise.
                    Text(
                        text = if (state.partnerOnline) {
                            stringResource(R.string.chat_partner_online)
                        } else {
                            stringResource(R.string.home_partner_offline)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.partnerOnline) colors.playerTwoText else colors.bodyText,
                    )
                }
            }

            if (state.messages.isEmpty() && !state.loading) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Online without a pair, chat has nowhere to sync
                    // to: prompt to pair instead of showing a composer
                    // whose messages would go nowhere.
                    if (state.needsPairing) {
                        Text(
                            stringResource(R.string.chat_pair_with_your_partner_to_chat),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.chat_chat_is_shared_with_your_pair_you_re_sig),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        PrimaryButton(
                            text = stringResource(R.string.pair_now),
                            onClick = onPair,
                        )
                    } else {
                        Text(
                            stringResource(R.string.no_messages_yet),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.chat_say_hello_to_your_partner_messages_here),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = entries,
                        key = { entry ->
                            when (entry) {
                                is ChatListEntry.DateHeader -> "date-${entry.date}"
                                is ChatListEntry.MessageEntry -> entry.message.id
                            }
                        },
                        contentType = { entry ->
                            when (entry) {
                                is ChatListEntry.DateHeader -> "date"
                                is ChatListEntry.MessageEntry -> "message"
                            }
                        },
                    ) { entry ->
                        when (entry) {
                            is ChatListEntry.DateHeader -> {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .background(colors.surface, DuoPlayShapes.chip)
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = entry.label,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                letterSpacing = 2.sp,
                                            ),
                                            color = colors.bodyText,
                                        )
                                    }
                                }
                            }
                            is ChatListEntry.MessageEntry -> {
                                val mine = entry.message.senderId == state.myId
                                if (mine) {
                                    OwnMessageRow(entry.message)
                                } else {
                                    PartnerMessageRow(entry.message)
                                }
                            }
                        }
                    }
                }
            }
            if (state.error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = state.error!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                // The failed text is kept in state.failedMessage (the
                // draft was already cleared on send), so offer a retry
                // here instead of making the user retype it (Phase 4
                // item 1). Dismiss just clears the error.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.failedMessage != null) {
                        Button(onClick = { viewModel.retryFailedMessage() }) {
                            Text(stringResource(R.string.chat_retry_send))
                        }
                    }
                    TextButton(onClick = { viewModel.clearError() }) {
                        Text(stringResource(R.string.chat_dismiss))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (!state.needsPairing) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    quickReactions.forEach { reaction ->
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(reaction.tint, CircleShape)
                                .clickable { viewModel.sendQuickReaction(reaction.label) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                reaction.icon,
                                contentDescription = reaction.label,
                                tint = reaction.iconTint,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = {
                            Text(
                                stringResource(
                                    R.string.together_message_partner,
                                    partnerDisplay,
                                ),
                            )
                        },
                        singleLine = true,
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
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            viewModel.sendMessage(draft)
                            draft = ""
                        },
                        enabled = draft.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                if (draft.isNotBlank()) colors.buttonFill else colors.surfaceElevated,
                                CircleShape,
                            ),
                    ) {
                        Icon(
                            Icons.Filled.Send,
                            contentDescription = stringResource(R.string.send_message),
                            tint = if (draft.isNotBlank()) colors.buttonFillText else colors.bodyText,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

/** Partner bubble: dark surface, left, avatar below-left + time. */
@Composable
private fun PartnerMessageRow(message: ChatMessage) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.paper),
            shape = DuoPlayShapes.card,
            modifier = Modifier.fillMaxWidth(0.82f),
        ) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.ink,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(colors.playerTwo, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "O",
                    style = MaterialTheme.typography.labelMedium,
                    color = DuoInk,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = messageTime(message.sentAtEpochMs),
                style = MaterialTheme.typography.labelMedium,
                color = colors.bodyText,
            )
        }
        message.reaction?.let { reaction ->
            Spacer(modifier = Modifier.height(4.dp))
            ReactionChip(reaction)
        }
    }
}

/** Own bubble: coral, right, time below. (No "Read": no read state exists.) */
@Composable
private fun OwnMessageRow(message: ChatMessage) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.buttonFill),
            shape = DuoPlayShapes.card,
            modifier = Modifier.fillMaxWidth(0.82f),
        ) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.buttonFillText,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = messageTime(message.sentAtEpochMs),
            style = MaterialTheme.typography.labelMedium,
            color = colors.bodyText,
        )
        message.reaction?.let { reaction ->
            Spacer(modifier = Modifier.height(4.dp))
            ReactionChip(reaction)
        }
    }
}

/**
 * Reaction chip, shown only when the message really has a reaction.
 * [ChatMessage.reaction] holds exactly one reaction label, so the
 * count shown is honestly 1.
 */
@Composable
private fun ReactionChip(reaction: String) {
    val colors = DuoPlayThemeTokens.colors
    val reactionDescription = stringResource(R.string.together_reaction, reaction)
    Row(
        modifier = Modifier
            .background(colors.surface, DuoPlayShapes.chip)
            .border(1.dp, colors.line, DuoPlayShapes.chip)
            .semantics(mergeDescendants = true) {
                contentDescription = reactionDescription
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Favorite,
            contentDescription = null,
            tint = colors.playerOne,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "1",
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
        )
    }
}

private fun messageTime(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
