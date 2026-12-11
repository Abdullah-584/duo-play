package com.duoplay.app.data.repository

import com.duoplay.app.core.util.InviteCodeGenerator
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.PairingRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Supabase pairing, backed by the public.pairs table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured every method fails gracefully with
 * [Result.failure] (or returns null from [myPair]) instead of crashing.
 *
 * A pair row is created by [createInviteCode] with the creator as
 * player one and player two empty (null in the database). [joinWithCode]
 * finds the row by invite code and sets the joiner as player two. The
 * Row Level Security policies in supabase/schema.sql allow exactly that:
 * a user may update a pair whose second player is still null.
 */
@Singleton
class SupabasePairingRepository @Inject constructor() : PairingRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Database view of a pair row. player_two_id is null in the database
     * until the second player joins; the domain [Pair] uses an empty
     * string for that case.
     */
    @Serializable
    private data class PairRow(
        @SerialName("id") val id: String,
        @SerialName("player_one_id") val playerOneId: String,
        @SerialName("player_two_id") val playerTwoId: String? = null,
        @SerialName("invite_code") val inviteCode: String,
        @SerialName("created_at_epoch_ms") val createdAtEpochMs: Long = 0L,
        @SerialName("streak_days") val streakDays: Int = 0,
        @SerialName("last_played_date") val lastPlayedDate: String? = null,
    ) {
        fun toPair(): Pair = Pair(
            id = id,
            playerOneId = playerOneId,
            playerTwoId = playerTwoId ?: "",
            inviteCode = inviteCode,
            createdAtEpochMs = createdAtEpochMs,
            streakDays = streakDays,
            lastPlayedDate = lastPlayedDate,
        )
    }

    override suspend fun myPair(): Pair? {
        val supabase = client() ?: return null
        val userId = supabase.auth.currentUserOrNull()?.id ?: return null
        return runCatching {
            val asOne = supabase.from("pairs").select {
                filter { eq("player_one_id", userId) }
            }.decodeSingleOrNull<PairRow>()?.toPair()
            asOne ?: supabase.from("pairs").select {
                filter { eq("player_two_id", userId) }
            }.decodeSingleOrNull<PairRow>()?.toPair()
        }.getOrNull()
    }

    override suspend fun createInviteCode(): Result<String> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before creating an invite code.")
            val existing = myPair()
            if (existing != null) return@runCatching existing.inviteCode
            val code = generateInviteCode()
            val pairId = UUID.randomUUID().toString()
            supabase.from("pairs").insert(
                buildJsonObject {
                    put("id", pairId)
                    put("player_one_id", userId)
                    put("player_two_id", JsonNull)
                    put("invite_code", code)
                    put("created_at_epoch_ms", System.currentTimeMillis())
                    put("streak_days", 0)
                    put("last_played_date", JsonNull)
                },
            )
            code
        }

    override suspend fun joinWithCode(code: String): Result<Pair> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before joining with a code.")
            val normalized = code.trim().uppercase()
            if (normalized.isEmpty()) {
                throw IllegalArgumentException("Enter an invite code.")
            }
            val row = supabase.from("pairs").select {
                filter { eq("invite_code", normalized) }
            }.decodeSingleOrNull<PairRow>()
                ?: throw IllegalArgumentException("Invite code not found. Check the code and try again.")
            if (row.playerTwoId != null && row.playerTwoId != userId) {
                throw IllegalStateException("This invite code has already been used by another player.")
            }
            if (row.playerOneId == userId) {
                return@runCatching row.toPair()
            }
            supabase.from("pairs").update(
                { set("player_two_id", userId) },
            ) {
                filter { eq("id", row.id) }
            }
            supabase.from("pairs").select {
                filter { eq("id", row.id) }
            }.decodeSingle<PairRow>().toPair()
        }

    override suspend fun unpair(): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before unpairing.")
            supabase.from("pairs").delete {
                filter { eq("player_one_id", userId) }
            }
            supabase.from("pairs").delete {
                filter { eq("player_two_id", userId) }
            }
            Unit
        }

    override fun generateInviteCode(random: Random): String =
        InviteCodeGenerator.generate(random)
}
