package com.duoplay.app.data.repository

import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.ThemeShop
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
import com.duoplay.app.domain.model.REASON_DARE_REWARD
import com.duoplay.app.domain.model.REASON_DARE_SEND
import com.duoplay.app.domain.model.REASON_THEME_PURCHASE
import com.duoplay.app.domain.model.REASON_TREAT
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.ThemeOwnership
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.domain.repository.HeartsRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Supabase hearts economy, backed by the hearts tables in
 * supabase/schema.sql (hearts_transactions, themes_owned, treat_requests,
 * dare_requests, streak_restores) and profiles.hearts_balance.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty results instead of crashing.
 *
 * Balances are computed client-side with [HeartsEngine] from the stored
 * profiles.hearts_balance row, then written back; the matching
 * [HeartTransaction] row is the audit trail. Daily claims are de-duplicated
 * by encoding the date into the transaction reason
 * ("daily_challenge:YYYY-MM-DD" / "daily_task:<id>:YYYY-MM-DD"), so a
 * second claim for the same day finds the existing row and fails.
 *
 * The equipped theme has no server column, so it stays local-only in
 * Supabase mode: it is kept in [PreferencesStore] on this device and
 * noted as such. Owned themes live in the themes_owned table.
 */
@Singleton
class SupabaseHeartsRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : HeartsRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    private suspend fun profileBalance(supabase: SupabaseClient, profileId: String): Int {
        val profile = supabase.from("profiles").select {
            filter { eq("id", profileId) }
        }.decodeSingleOrNull<Profile>()
        return profile?.heartsBalance ?: 0
    }

    private suspend fun setProfileBalance(supabase: SupabaseClient, profileId: String, newBalance: Int) {
        supabase.from("profiles").update(buildJsonObject { put("hearts_balance", newBalance) }) {
            filter { eq("id", profileId) }
        }
    }

    private suspend fun insertTransaction(supabase: SupabaseClient, transaction: HeartTransaction) {
        supabase.from("hearts_transactions").insert(transaction)
    }

    private fun newTransaction(
        profileId: String,
        pairId: String,
        amount: Int,
        reason: String,
        matchId: String? = null,
    ): HeartTransaction = HeartTransaction(
        id = UUID.randomUUID().toString(),
        profileId = profileId,
        pairId = pairId,
        amount = amount,
        reason = reason,
        matchId = matchId,
        createdAtEpochMs = System.currentTimeMillis(),
    )

    override suspend fun balance(profileId: String): Int {
        val supabase = client() ?: return 0
        return runCatching { profileBalance(supabase, profileId) }.getOrDefault(0)
    }

    override suspend fun transactions(profileId: String, limit: Int): List<HeartTransaction> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("hearts_transactions").select {
                filter { eq("profile_id", profileId) }
                order("created_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<HeartTransaction>()
        }.getOrDefault(emptyList())
    }

    override suspend fun award(
        profileId: String,
        pairId: String,
        amount: Int,
        reason: String,
        matchId: String?,
    ): Result<Int> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val newBalance = HeartsEngine.applyEarn(profileBalance(supabase, profileId), amount)
            setProfileBalance(supabase, profileId, newBalance)
            insertTransaction(supabase, newTransaction(profileId, pairId, amount, reason, matchId))
            newBalance
        }

    override suspend fun spend(profileId: String, pairId: String, amount: Int, reason: String): Result<Int> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val newBalance = HeartsEngine.applySpend(profileBalance(supabase, profileId), amount).getOrThrow()
            setProfileBalance(supabase, profileId, newBalance)
            insertTransaction(supabase, newTransaction(profileId, pairId, -amount, reason))
            newBalance
        }

    override suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val isChallenge = kind == "challenge"
            val amount = if (isChallenge) HeartsEngine.DAILY_CHALLENGE else HeartsEngine.DAILY_TASK
            val encodedReason = if (isChallenge) "$REASON_DAILY_CHALLENGE:$date" else "$REASON_DAILY_TASK:$kind:$date"
            val existing = supabase.from("hearts_transactions").select {
                filter {
                    eq("profile_id", profileId)
                    eq("reason", encodedReason)
                }
            }.decodeList<HeartTransaction>()
            if (existing.isNotEmpty()) {
                throw IllegalStateException("Daily reward already claimed: $kind on $date")
            }
            val newBalance = HeartsEngine.applyEarn(profileBalance(supabase, profileId), amount)
            setProfileBalance(supabase, profileId, newBalance)
            insertTransaction(supabase, newTransaction(profileId, pairId, amount, encodedReason))
            newBalance
        }

    override suspend fun ownedThemes(profileId: String): Set<String> {
        val supabase = client() ?: return emptySet()
        return runCatching {
            supabase.from("themes_owned").select {
                filter { eq("profile_id", profileId) }
            }.decodeList<ThemeOwnership>().map { it.themeId }.toSet()
        }.getOrDefault(emptySet())
    }

    override suspend fun equippedTheme(profileId: String): String = prefs.getEquippedThemeId()

    override suspend fun buyTheme(profileId: String, pairId: String, themeId: String): Result<String> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val theme = ThemeShop.themeById(themeId)
                ?: throw IllegalArgumentException("Unknown theme: $themeId")
            val (newBalance, _) = ThemeShop.buy(profileBalance(supabase, profileId), themeId, ownedThemes(profileId))
                .getOrThrow()
            setProfileBalance(supabase, profileId, newBalance)
            supabase.from("themes_owned").insert(
                ThemeOwnership(
                    profileId = profileId,
                    themeId = themeId,
                    purchasedAtEpochMs = System.currentTimeMillis(),
                ),
            )
            insertTransaction(supabase, newTransaction(profileId, pairId, -theme.price, REASON_THEME_PURCHASE))
            prefs.setEquippedThemeId(themeId)
            themeId
        }

    override suspend fun equipTheme(profileId: String, themeId: String): Result<Unit> =
        runCatching {
            if (!ThemeShop.isOwned(themeId, ownedThemes(profileId))) {
                throw IllegalStateException("Theme not owned: $themeId")
            }
            prefs.setEquippedThemeId(themeId)
            Unit
        }

    override suspend fun requestTreat(treat: TreatRequest): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            spend(treat.fromProfileId, treat.pairId, treat.cost, REASON_TREAT).getOrThrow()
            supabase.from("treat_requests").insert(treat)
            Unit
        }

    override suspend fun treats(pairId: String): List<TreatRequest> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("treat_requests").select {
                filter { eq("pair_id", pairId) }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<TreatRequest>()
        }.getOrDefault(emptyList())
    }

    override suspend fun updateTreatStatus(id: String, status: TreatStatus): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("treat_requests").select {
                filter { eq("id", id) }
            }.decodeSingleOrNull<TreatRequest>()
                ?: throw IllegalArgumentException("Treat not found: $id")
            if (!TreatFlow.canTransition(existing.status, status)) {
                throw IllegalStateException("Cannot move treat from ${existing.status} to $status")
            }
            supabase.from("treat_requests").update(buildJsonObject {
                put("status", status.name)
                put("updated_at_epoch_ms", System.currentTimeMillis())
            }) {
                filter { eq("id", id) }
            }
            Unit
        }

    override suspend fun sendDare(dare: DareRequest): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            spend(dare.fromProfileId, dare.pairId, DareEngine.SEND_COST, REASON_DARE_SEND).getOrThrow()
            supabase.from("dare_requests").insert(dare)
            Unit
        }

    override suspend fun dares(pairId: String): List<DareRequest> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("dare_requests").select {
                filter { eq("pair_id", pairId) }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<DareRequest>()
        }.getOrDefault(emptyList())
    }

    override suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("dare_requests").select {
                filter { eq("id", id) }
            }.decodeSingleOrNull<DareRequest>()
                ?: throw IllegalArgumentException("Dare not found: $id")
            if (!DareEngine.canTransition(existing.status, status)) {
                throw IllegalStateException("Cannot move dare from ${existing.status} to $status")
            }
            supabase.from("dare_requests").update(buildJsonObject {
                put("status", status.name)
                put("updated_at_epoch_ms", System.currentTimeMillis())
            }) {
                filter { eq("id", id) }
            }
            if (status == DareStatus.COMPLETED) {
                award(existing.toProfileId, existing.pairId, DareEngine.COMPLETE_REWARD, REASON_DARE_REWARD).getOrThrow()
            }
            Unit
        }

    override suspend fun restoresThisMonth(pairId: String, monthKey: String): List<StreakRestoreRecord> {
        val supabase = client() ?: return emptyList()
        return runCatching {
            supabase.from("streak_restores").select {
                filter {
                    eq("pair_id", pairId)
                    eq("month_key", monthKey)
                }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<StreakRestoreRecord>()
        }.getOrDefault(emptyList())
    }

    override suspend fun recordRestore(record: StreakRestoreRecord): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.from("streak_restores").insert(record)
            Unit
        }
}
