package com.duoplay.app.data.repository

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.LocalDataEpoch
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.repository.NotesRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first notes. Notes live in an in-memory list and are mirrored
 * into Room ([AppDatabase]) so they survive an app restart with no
 * Supabase keys. Pinned notes sort first, then most recently updated.
 */
@Singleton
class LocalNotesRepository @Inject constructor(
    private val db: AppDatabase,
) : NotesRepository {

    private val notes = mutableListOf<Note>()
    private val loadedPairs = mutableSetOf<String>()

    /** Epoch the in-memory cache belongs to; a bump clears it. */
    private var cacheEpoch: Long = LocalDataEpoch.generation

    /**
     * Sign-out/deletion wiped Room and bumped the epoch: drop the
     * in-memory copies too, or the previous user's notes (including
     * the shared offline "local" bucket) would show for the next
     * account (Phase 3 item 4).
     */
    private fun dropCacheIfEpochChanged() {
        if (cacheEpoch != LocalDataEpoch.generation) {
            notes.clear()
            loadedPairs.clear()
            cacheEpoch = LocalDataEpoch.generation
        }
    }

    private suspend fun ensureLoaded(pairId: String) {
        dropCacheIfEpochChanged()
        if (!loadedPairs.add(pairId)) return
        runCatching {
            val fromDb = db.noteDao().byPair(pairId).map { it.toDomain() }
            for (note in fromDb) {
                if (notes.none { it.id == note.id }) notes.add(note)
            }
        }
    }

    /** Local read: always succeeds (Phase 2 item 12). */
    override suspend fun notes(pairId: String): Result<List<Note>> {
        ensureLoaded(pairId)
        return Result.success(
            notes.filter { it.pairId == pairId }
                .sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAtEpochMs }),
        )
    }

    override suspend fun saveNote(note: Note): Result<Unit> {
        dropCacheIfEpochChanged()
        notes.removeAll { it.id == note.id }
        notes.add(note)
        runCatching { db.noteDao().upsert(note.toEntity()) }
        return Result.success(Unit)
    }

    override suspend fun deleteNote(id: String): Result<Unit> {
        dropCacheIfEpochChanged()
        notes.removeAll { it.id == id }
        runCatching { db.noteDao().deleteById(id) }
        return Result.success(Unit)
    }

    override suspend fun togglePin(id: String): Result<Unit> {
        dropCacheIfEpochChanged()
        val existing = notes.firstOrNull { it.id == id }
            ?: run {
                val pairId = notes.firstOrNull()?.pairId
                if (pairId != null) ensureLoaded(pairId)
                notes.firstOrNull { it.id == id }
            }
            ?: runCatching { db.noteDao().getById(id)?.toDomain() }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Note not found: $id"))
        val updated = existing.copy(
            isPinned = !existing.isPinned,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        return saveNote(updated)
    }
}
