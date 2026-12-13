package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.ChatOptimisticMerge
import com.duoplay.app.core.util.ChatSendStatus
import com.duoplay.app.core.util.ChatUiMessage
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
    /** Shown messages, oldest first, each with its delivery state. */
    val messages: List<ChatUiMessage> = emptyList(),
    val pairId: String? = null,
    val myId: String = "",
    /** Live-feed failure (disconnect / subscribe), shown with Dismiss. */
    val error: String? = null,
    /**
     * True when the initial history page could not be loaded
     * (Phase 2 item 12): the screen shows "Couldn't load — Retry"
     * instead of an empty chat. Retry is [ChatViewModel.refresh].
     */
    val loadError: Boolean = false,
    /**
     * True when an older-history page failed to load; the loaded
     * messages stay, and Retry re-runs [ChatViewModel.loadOlder].
     */
    val olderLoadError: Boolean = false,
    /** True while an older-history page is loading. */
    val loadingOlder: Boolean = false,
    /**
     * True when older history may exist beyond the oldest loaded
     * message. Starts true; a short or fully-overlapping page (or an
     * empty chat) turns it false.
     */
    val hasMoreOlder: Boolean = true,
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
 * Live chat (Phase 2 item 11): the screen collects
 * [ChatRepository.observeMessages], which emits the latest page first
 * and then every new message as it arrives — so the partner's
 * messages appear with no manual refresh, on both devices.
 *
 * Sending is optimistic: the bubble appears immediately as
 * [ChatSendStatus.Pending], flips to Sent when the send succeeds or
 * the Realtime echo arrives (merged by id through
 * [ChatOptimisticMerge], so it appears exactly once), and to Failed
 * when the send fails — tap-to-retry resends the same id, which the
 * server treats as a duplicate-is-success if the first attempt
 * actually landed. Older history pages in with [loadOlder].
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

    /** The in-flight older-page load, so scroll triggers cannot stack. */
    private var loadOlderJob: Job? = null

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
     * message (v1.19 Fix 1, [ChatUnread.latestReadWatermark]). Only
     * server-known (Sent) messages count: an own Pending/Failed
     * bubble must not push the watermark past a partner message that
     * was sent earlier but arrives later. The watermark only moves
     * forward, and a write only happens when it actually advances. A
     * failed write is swallowed: the dot may show once more, but chat
     * itself must never break over a bookkeeping write.
     */
    private suspend fun markReadUpToCurrent() {
        val pairId = _state.value.pairId ?: return
        val sentMessages = _state.value.messages
            .filter { it.status == ChatSendStatus.Sent }
            .map { it.message }
        val watermark = ChatUnread.latestReadWatermark(
            sentMessages,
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
     * opened for the new pair id. Loaded messages (including paged-in
     * history and Pending/Failed bubbles) survive a same-pair
     * refresh and merge with the re-emitted latest page by id; a
     * different pair starts from an empty list.
     */
    fun refresh() {
        observeJob?.cancel()
        presenceJob?.cancel()
        loadOlderJob?.cancel()
        observeJob = viewModelScope.launch {
            _state.update {
                it.copy(loading = true, error = null, loadError = false, olderLoadError = false)
            }
            // The pair/profile/watermark reads sit outside the
            // collect try below; a failure here used to escape the
            // launch (crash) or leave loading=true forever. Contain
            // it as the initial load failure it is.
            val pair: com.duoplay.app.domain.model.Pair?
            val profile: com.duoplay.app.domain.model.Profile?
            try {
                pair = pairingRepository.myPair()
                profile = authRepository.currentProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, loadError = true) }
                return@launch
            }
            val pairId = pair?.id ?: "local"
            val onlineConfigured = authRepository.isConfigured()
            _state.update { current ->
                val samePair = current.pairId == pairId
                current.copy(
                    pairId = pairId,
                    myId = profile?.id.orEmpty(),
                    onlineConfigured = onlineConfigured,
                    // An archived pair counts as unpaired for NEW
                    // messages: the composer is hidden, but the pair id
                    // above still loads this pair's message history.
                    // Online with no readable profile, "no pair"
                    // cannot be trusted (myPair also returns null
                    // when its read fails): that is a load error
                    // with Retry, not a pairing prompt. Offline a
                    // null pair/profile is legitimate local state.
                    loadError = onlineConfigured && profile == null,
                    needsPairing = onlineConfigured && profile != null &&
                        (pair == null || pair.archivedAtEpochMs != null),
                    messages = if (samePair) current.messages else emptyList(),
                    hasMoreOlder = if (samePair) current.hasMoreOlder else true,
                    loadingOlder = false,
                )
            }
            // The watermark already stored for this pair, so the first
            // mark after opening only writes when something newer
            // arrived. (Re)starts from the stored value on every
            // refresh: a new pair id means a fresh watermark.
            lastMarkedReadEpochMs = runCatching {
                preferencesStore.getChatLastRead(pairId)
            }.getOrDefault(0L)
            if (onlineConfigured && profile == null) {
                _state.update { it.copy(loading = false) }
                return@launch
            }
            startPresence(pair?.takeIf { it.archivedAtEpochMs == null }?.id)
            var sawAnyMessage = false
            try {
                chatRepository.observeMessages(pairId).collect { message ->
                    sawAnyMessage = true
                    _state.update { current ->
                        current.copy(
                            loading = false,
                            loadError = false,
                            messages = ChatOptimisticMerge.applyServer(current.messages, message),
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
                        current.copy(loading = false, hasMoreOlder = false)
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
                // Nothing ever loaded: this is the initial-page load
                // failure — "Couldn't load — Retry", not an empty
                // chat (Phase 2 item 12). Messages already on screen
                // stay; that is a live-feed failure instead.
                _state.update { current ->
                    if (!sawAnyMessage && current.messages.none { it.status == ChatSendStatus.Sent }) {
                        current.copy(loading = false, loadError = true)
                    } else {
                        current.copy(
                            loading = false,
                            error = "Live chat is unavailable right now. Your sent messages are saved.",
                        )
                    }
                }
            }
        }
    }

    /**
     * Loads the next older page of history and prepends it (merged by
     * id, so the boundary overlap dedupes). Triggered by the screen
     * when the list nears the top; safe to call repeatedly — an
     * in-flight load, no pair, or no more history makes it a no-op.
     * A failure keeps the loaded messages and sets
     * [ChatUiState.olderLoadError] for the Retry banner.
     */
    fun loadOlder() {
        val current = _state.value
        if (current.loadingOlder || !current.hasMoreOlder || current.needsPairing) return
        val pairId = current.pairId ?: return
        val oldest = ChatOptimisticMerge.oldestSentEpochMs(current.messages) ?: run {
            _state.update { it.copy(hasMoreOlder = false) }
            return
        }
        loadOlderJob?.cancel()
        loadOlderJob = viewModelScope.launch {
            _state.update { it.copy(loadingOlder = true, olderLoadError = false) }
            // Strictly-before cursor, plus the boundary millisecond:
            // messages sharing the oldest loaded millisecond are
            // re-read and deduped by id instead of skipped forever.
            val result = chatRepository.messagesPage(pairId, oldest + 1, PAGE_SIZE)
            result.onSuccess { page ->
                _state.update { state ->
                    val merged = ChatOptimisticMerge.applyServerAll(state.messages, page)
                    state.copy(
                        loadingOlder = false,
                        messages = merged,
                        // A short page is the start of history; a full
                        // page that added nothing is all boundary
                        // overlap, so paging further cannot progress.
                        hasMoreOlder = page.size >= PAGE_SIZE &&
                            merged.size > state.messages.size,
                    )
                }
            }.onFailure {
                _state.update { it.copy(loadingOlder = false, olderLoadError = true) }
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
            try {
                pairingRepository.observePartnerOnline(pairId).collect { online ->
                    _state.update { it.copy(partnerOnline = online) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(partnerOnline = false) }
            }
        }
        presenceJob?.cancel()
        presenceJob = job
    }

    /**
     * Sends [text] optimistically: the Pending bubble is inserted
     * immediately, then the send runs. Success flips it to Sent (the
     * Realtime echo, whenever it arrives, dedupes by id); failure
     * flips it to Failed in place — the text is never lost and
     * [retryMessage] resends the same id.
     */
    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        // No pair online: there is no real pair id to send to, so do
        // not attempt the call (the Supabase guard would reject it).
        if (_state.value.needsPairing) return
        // Online with no readable profile (load-error state) there
        // is no sender id to send as; Retry reloads first.
        if (_state.value.onlineConfigured && _state.value.myId.isBlank()) return
        val message = ChatMessage(
            id = UUID.randomUUID().toString(),
            pairId = _state.value.pairId ?: "local",
            senderId = _state.value.myId,
            text = trimmed,
            reaction = null,
            sentAtEpochMs = System.currentTimeMillis(),
        )
        _state.update { current ->
            current.copy(messages = ChatOptimisticMerge.addPending(current.messages, message))
        }
        deliver(message)
    }

    /**
     * Retries a Failed bubble: flips it back to Pending and resends
     * the SAME message id, so if the first attempt actually landed
     * the server duplicate is success and the message still appears
     * exactly once on both phones.
     */
    fun retryMessage(id: String) {
        val failed = _state.value.messages
            .firstOrNull { it.id == id && it.status == ChatSendStatus.Failed }
            ?: return
        _state.update { current ->
            current.copy(messages = ChatOptimisticMerge.markPending(current.messages, id))
        }
        deliver(failed.message)
    }

    private fun deliver(message: ChatMessage) {
        viewModelScope.launch {
            val result = chatRepository.sendMessage(message)
            result.onSuccess {
                _state.update { current ->
                    current.copy(
                        messages = ChatOptimisticMerge.markSent(current.messages, message.id),
                    )
                }
            }.onFailure {
                _state.update { current ->
                    current.copy(
                        messages = ChatOptimisticMerge.markFailed(current.messages, message.id),
                    )
                }
            }
        }
    }

    /** Clears a live-feed error. Failed bubbles keep their own retry. */
    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /** Quick reactions are sent as short text messages from the fixed set. */
    fun sendQuickReaction(label: String) {
        sendMessage(label)
    }

    companion object {
        /** History page size; matches the repository default. */
        const val PAGE_SIZE = 50
    }
}
