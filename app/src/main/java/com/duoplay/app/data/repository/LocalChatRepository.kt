package com.duoplay.app.data.repository

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.LocalDataEpoch
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.ChatRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first chat. Messages live in an in-memory list and are mirrored
 * into Room ([AppDatabase]) so they survive an app restart with no
 * Supabase keys. Pages are oldest first within the page (Phase 2
 * item 11); local reads always succeed (Phase 2 item 12 — there is
 * no network or RLS to fail).
 */
@Singleton
class LocalChatRepository @Inject constructor(
    private val db: AppDatabase,
) : ChatRepository {

    private val messages = mutableListOf<ChatMessage>()
    private val loadedPairs = mutableSetOf<String>()

    /** Epoch the in-memory cache belongs to; a bump clears it. */
    private var cacheEpoch: Long = LocalDataEpoch.generation

    /**
     * Sign-out/deletion wiped Room and bumped the epoch: drop the
     * in-memory copies too, or the previous user's messages
     * (including the shared offline "local" bucket) would show for
     * the next account (Phase 3 item 4).
     */
    private fun dropCacheIfEpochChanged() {
        if (cacheEpoch != LocalDataEpoch.generation) {
            messages.clear()
            loadedPairs.clear()
            cacheEpoch = LocalDataEpoch.generation
        }
    }

    /** New messages sent through this repository, for [observeMessages]. */
    private val newMessages = MutableSharedFlow<ChatMessage>(extraBufferCapacity = 64)

    private suspend fun ensureLoaded(pairId: String) {
        dropCacheIfEpochChanged()
        if (!loadedPairs.add(pairId)) return
        runCatching {
            val fromDb = db.chatDao().byPair(pairId).map { it.toDomain() }
            for (message in fromDb) {
                if (messages.none { it.id == message.id }) messages.add(message)
            }
        }
    }

    override suspend fun messagesPage(
        pairId: String,
        beforeEpochMs: Long?,
        limit: Int,
    ): Result<List<ChatMessage>> {
        ensureLoaded(pairId)
        val page = messages.filter { it.pairId == pairId }
            .filter { beforeEpochMs == null || it.sentAtEpochMs < beforeEpochMs }
            .sortedWith(compareBy<ChatMessage> { it.sentAtEpochMs }.thenBy { it.id })
            .takeLast(limit)
        return Result.success(page)
    }

    /**
     * Idempotent by id: re-sending the same message (retry) replaces
     * the stored copy instead of duplicating it, mirroring the
     * Supabase duplicate-key-is-success rule.
     */
    override suspend fun sendMessage(message: ChatMessage): Result<Unit> {
        dropCacheIfEpochChanged()
        messages.removeAll { it.id == message.id }
        messages.add(message)
        runCatching { db.chatDao().insert(message.toEntity()) }
        newMessages.tryEmit(message)
        return Result.success(Unit)
    }

    /**
     * Emits the latest page for [pairId] first (oldest first, see
     * [messagesPage]), then every message sent afterwards. A message
     * sent between the snapshot and the subscription is emitted
     * twice at most; callers dedupe by id (see ChatOptimisticMerge),
     * mirroring LocalLiveMatchRepository.observeMoves. Older history
     * is paged in through [messagesPage], not emitted here.
     */
    override fun observeMessages(pairId: String): Flow<ChatMessage> = flow {
        for (message in messagesPage(pairId, beforeEpochMs = null).getOrThrow()) emit(message)
        newMessages.collect { message ->
            if (message.pairId == pairId) emit(message)
        }
    }
}
