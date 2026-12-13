package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.ChatMessageMerge
import com.duoplay.app.core.util.ChatUnread
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatUiState(
    val loading: Boolean = true,
    val messages: List<ChatMessage> = emptyList(),
    val pairId: String? = null,
    val myId: String = "",
    val error: String? = null,
    /** Text of the last message whose send failed, kept so it can be retried (see [ChatViewModel.retryFailedMessage]). */
    val failedMessage: String? = null,
    /** True when Supabase is configured (online chat needs a pair). */
    val onlineConfigured: Boolean = false,
    /**
     * True when online and there is no pair yet: chat cannot be sent
     * to Supabase without a real pair id, so the screen shows a
     * pairing prompt instead of the composer. Offline this is always
     * false — the local chat works with the "local" bucket.
     */
    val needsPairing: Boolean = false,
    /**
     * True while the partner's user id is in the pair's Realtime
     * presence channel (v1.19 Fix 1). False by default — online is
     * only ever claimed on real presence data, never assumed.
     */
    val partnerOnline: Boolean = false,
)

/**
 * Live chat (Phase 2 workstream 4): the screen collects
 * [ChatRepository.observeMessages], which emits the stored messages
 * first and then every new message as it arrives — so the partner's
 * messages appear with no manual refresh, on both devices. The list is
 * merged with [ChatMessageMerge], which dedupes by message id: a message
 * sent on this device arrives twice (once when sent, once as the
 * Realtime echo), and must appear exactly once. [sendMessage] therefore
 * no longer re-reads the whole list after sending; the echo comes
 * through the live stream.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    /** The live subscription; cancelled and restarted by [refresh]. */
    private var observeJob: Job? = null

    /** The live presence subscription; restarted by [refresh]. */
    private var presenceJob: Job? = null

    /**
     * Whether the Chat screen is currently in the foreground (set by
     * the screen's ON_RESUME / ON_PAUSE). Read marking only happens
     * while this is true: the ViewModel outlives the visible screen
     * when the user navigates to Pairing from here, and a message
     * arriving then must NOT be marked read — the user never saw it.
     */
    private var chatVisible: Boolean = false

    /**
     * The watermark already stored for this pair (see
     * [markReadUpToCurrent]): kept so a DataStore write only happens
     * when a newer message actually arrived, not on every emission.
     */
    private var lastMarkedReadEpochMs: Long = 0L

    init {
        refresh()
    }

    /**
     * Marks the Chat screen visible or hidden (v1.19 Fix 1). Becoming
     * visible marks everything currently loaded as read — the user
     * just opened (or returned to) the chat, so the Home bell dot
     * must clear.
     */
    fun setChatVisible(visible: Boolean) {
        val wasVisible = chatVisible
        chatVisible = visible
        if (visible && !wasVisible) {
            viewModelScope.launch { markReadUpToCurrent() }
        }
    }

    /**
     * Advances the per-pair chat-read watermark to the newest loaded
     * message (v1.19 Fix 1, [ChatUnread.latestReadWatermark]). The
     * watermark only moves forward, and a write only happens when it
     * actually advances. A failed write is swallowed: the dot may
     * show once more, but chat itself must never break over a
     * bookkeeping write.
     */
    private suspend fun markReadUpToCurrent() {
        val pairId = _state.value.pairId ?: return
        val watermark = ChatUnread.latestReadWatermark(
            _state.value.messages,
            lastMarkedReadEpochMs,
        )
        if (watermark > lastMarkedReadEpochMs) {
            lastMarkedReadEpochMs = watermark
            runCatching { preferencesStore.setChatLastRead(pairId, watermark) }
        }
    }

    /**
     * (Re)starts the live subscription for the current pair. Called
     * once at startup and again whenever the pair may have changed
     * (for example after pairing): the old subscription is cancelled,
     * which unsubscribes its Realtime channel, and a fresh one is
     * opened for the new pair id.
     */
    fun refresh() {
        observeJob?.cancel()
        presenceJob?.cancel()
        observeJob = viewModelScope.launch {
            // A fresh subscription supersedes any earlier send
            // failure: clear both together so the error and the kept
            // failed text never disagree.
            _state.update { it.copy(loading = true, error = null, failedMessage = null) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val profile = authRepository.currentProfile()
            val onlineConfigured = authRepository.isConfigured()
            _state.update {
                it.copy(
                    pairId = pairId,
                    myId = profile?.id.orEmpty(),
                    onlineConfigured = onlineConfigured,
                    // An archived pair counts as unpaired for NEW
                    // messages: the composer is hidden, but the pair id
                    // above still loads this pair's message history.
                    needsPairing = onlineConfigured &&
                        (pair == null || pair.archivedAtEpochMs != null),
                )
            }
            // The watermark already stored for this pair, so the first
            // mark after opening only writes when something newer
            // arrived. (Re)starts from the stored value on every
            // refresh: a new pair id means a fresh watermark.
            lastMarkedReadEpochMs = preferencesStore.getChatLastRead(pairId)
            startPresence(pair?.takeIf { it.archivedAtEpochMs == null }?.id)
            try {
                chatRepository.observeMessages(pairId).collect { message ->
                    _state.update { current ->
                        current.copy(
                            loading = false,
                            messages = ChatMessageMerge.merge(current.messages, message),
                        )
                    }
                    // Live arrival while the user is looking at the
                    // chat: it is read the moment it lands, so the
                    // Home bell dot never lights for a message
                    // already seen here. Gated on visibility (see
                    // [setChatVisible]).
                    if (chatVisible) markReadUpToCurrent()
                }
                // The live feed ended without an error. When there is
                // no pair yet (needsPairing) that is expected — there is
                // nothing to subscribe to — so just stop loading.
                // Otherwise live updates stopped, so say so instead of
                // silently going quiet.
                _state.update { current ->
                    if (current.needsPairing) {
                        current.copy(loading = false)
                    } else {
                        current.copy(
                            loading = false,
                            error = "Live chat disconnected. Reopen the chat to reconnect.",
                        )
                    }
                }
            } catch (e: CancellationException) {
                // The subscription was restarted (refresh) or the
                // ViewModel was cleared: not an error.
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = "Live chat is unavailable right now. Your sent messages are saved.",
                    )
                }
            }
        }
    }

    /**
     * (Re)starts the live partner-presence subscription for [pairId]
     * (v1.19 Fix 1; same shape as HomeViewModel). Only for a live
     * pair: an archived pair has no partner to be online. A presence
     * failure never fails the screen — the header just reads
     * offline.
     */
    private fun startPresence(pairId: String?) {
        val job = viewModelScope.launch {
            if (pairId == null) {
                _state.update { it.copy(partnerOnline = false) }
                return@launch
            }
            runCatching {
                pairingRepository.observePartnerOnline(pairId).collect { online ->
                    _state.update { it.copy(partnerOnline = online) }
                }
            }.onFailure {
                _state.update { it.copy(partnerOnline = false) }
            }
        }
        presenceJob?.cancel()
        presenceJob = job
    }

    /**
     * Sends [text] as a chat message. A failed send is never dropped
     * silently (Phase 4): the error is shown in [ChatUiState.error]
     * and the text is kept in [ChatUiState.failedMessage], so the
     * user can retry it with [retryFailedMessage] instead of losing
     * what they typed. On success any earlier send failure is
     * cleared. The message appears through the live stream (Realtime
     * echo online, shared flow offline) and is merged by id, so it
     * appears exactly once — no refresh() here.
     */
    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        // No pair online: there is no real pair id to send to, so do
        // not attempt the call (the Supabase guard would reject it).
        if (_state.value.needsPairing) return
        viewModelScope.launch {
            val pairId = _state.value.pairId ?: "local"
            val message = ChatMessage(
                id = UUID.randomUUID().toString(),
                pairId = pairId,
                senderId = _state.value.myId,
                text = trimmed,
                reaction = null,
                sentAtEpochMs = System.currentTimeMillis(),
            )
            val result = chatRepository.sendMessage(message)
            result.onSuccess {
                _state.update { it.copy(error = null, failedMessage = null) }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        error = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Couldn't send your message. Check your connection and try again.",
                        failedMessage = trimmed,
                    )
                }
            }
        }
    }

    /**
     * Re-sends the message kept by a failed [sendMessage]. A second
     * failure keeps the text and updates the error, so the user can
     * keep retrying; a success clears both.
     */
    fun retryFailedMessage() {
        val failed = _state.value.failedMessage ?: return
        sendMessage(failed)
    }

    /** Clears a send / live-feed error (and any kept failed text). */
    fun clearError() {
        _state.update { it.copy(error = null, failedMessage = null) }
    }

    /** Quick reactions are sent as short text messages from the fixed set. */
    fun sendQuickReaction(label: String) {
        sendMessage(label)
    }
}
