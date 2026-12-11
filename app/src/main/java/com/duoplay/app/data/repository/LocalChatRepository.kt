package com.duoplay.app.data.repository

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.ChatRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first chat. Messages live in an in-memory list and are mirrored
 * into Room ([AppDatabase]) so they survive an app restart with no
 * Supabase keys. Messages are returned oldest first, capped at [limit]
 * most recent.
 */
@Singleton
class LocalChatRepository @Inject constructor(
    private val db: AppDatabase,
) : ChatRepository {

    private val messages = mutableListOf<ChatMessage>()
    private val loadedPairs = mutableSetOf<String>()

    private suspend fun ensureLoaded(pairId: String) {
        if (!loadedPairs.add(pairId)) return
        runCatching {
            val fromDb = db.chatDao().byPair(pairId).map { it.toDomain() }
            for (message in fromDb) {
                if (messages.none { it.id == message.id }) messages.add(message)
            }
        }
    }

    override suspend fun messages(pairId: String, limit: Int): List<ChatMessage> {
        ensureLoaded(pairId)
        return messages.filter { it.pairId == pairId }
            .sortedBy { it.sentAtEpochMs }
            .takeLast(limit)
    }

    override suspend fun sendMessage(message: ChatMessage): Result<Unit> {
        messages.removeAll { it.id == message.id }
        messages.add(message)
        runCatching { db.chatDao().insert(message.toEntity()) }
        return Result.success(Unit)
    }
}
