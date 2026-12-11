package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.repository.NotesRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase notes, backed by the public.notes table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty lists instead of crashing.
 * Pinned notes sort first, then most recently updated.
 *
 * Id guards (see [SupabaseIdGuard]): a note whose pair or author id
 * is a placeholder is never saved, and reads with a placeholder pair
 * id return empty results instead of querying.
 */
@Singleton
class SupabaseNotesRepository @Inject constructor() : NotesRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    override suspend fun notes(pairId: String): List<Note> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return emptyList()
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("notes").select {
                filter { eq("pair_id", pairId) }
                order("updated_at_epoch_ms", Order.DESCENDING)
            }.decodeList<Note>()
                .sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAtEpochMs })
        }.getOrDefault(emptyList())
    }

    override suspend fun saveNote(note: Note): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(note.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(note.authorId, "authorId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("notes").upsert(note)
            Unit
        }

    override suspend fun deleteNote(id: String): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(id, "noteId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("notes").delete {
                filter { eq("id", id) }
            }
            Unit
        }

    override suspend fun togglePin(id: String): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(id, "noteId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("notes").select {
                filter { eq("id", id) }
            }.decodeSingleOrNull<Note>()
                ?: throw IllegalArgumentException("Note not found: $id")
            val updated = existing.copy(
                isPinned = !existing.isPinned,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            supabase.from("notes").upsert(updated)
            Unit
        }
}
