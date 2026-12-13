package com.duoplay.app.data.repository

import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.core.util.readResult
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.engine.ThemeShop
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.AllTasksBonusResult
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.ThemeOwnership
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.domain.repository.HeartsRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.postgrest.rpc
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Supabase hearts economy, backed by the hearts tables in
 * supabase/schema.sql (hearts_transactions, themes_owned, treat_requests,
 * dare_requests, streak_restores) and profiles.hearts_balance.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * Writes fail gracefully with [Result.failure]; the list/balance
 * reads are Result reads (Phase 2 item 12) — unconfigured,
 * placeholder id, or a network/RLS error is [Result.failure], never
 * 0 or an empty list. ([equippedTheme] is device-local preferences
 * and stays a plain read.)
 *
 * Phase 3 — every write goes through a SECURITY DEFINER server
 * function (supabase/migration_phase3.sql) via PostgREST rpc. The
 * client never writes profiles.hearts_balance, hearts_transactions,
 * themes_owned, treat_requests, dare_requests or streak_restores
 * directly: those writes are revoked / blocked server-side, and the
 * functions compute the amounts from the stored rows, check pair
 * membership, and pay each reward at most once (match id / unique
 * reason key). The balance is therefore never a client-side
 * read-then-write; the function returns the new balance after
 * updating it in the same transaction as the ledger row.
 *
 *   award()            -> award_match_hearts(match id) for a game,
 *                         award_milestone(7 / 30) for a streak bonus.
 *                         The [amount] argument is ignored online:
 *                         the server pays the documented amount
 *                         (win 10 / bot win 5 / draw 3 / loss 1).
 *   claimDaily()       -> claim_daily (challenge 15, task 5, once a day).
 *   awardMatchXp()     -> award_match_xp (v1.19, Fix 2): pays both
 *                         members from the stored match row (win 40 /
 *                         draw 20 / loss 10 / bot win 20) and returns
 *                         the caller's gain + new total + level.
 *                         Idempotent per match.
 *   claimDailyWithXp() -> claim_daily 4-argument overload (v1.19,
 *                         Fix 2): banks the hearts AND the engine's
 *                         xpReward atomically (challenge 50-150, task
 *                         50-100, steps of 10 — validated server-side).
 *                         Milestone XP (7-day 50, 30-day 100) is banked
 *                         by award_milestone itself, so award() needs
 *                         no change for it.
 *   claimAllTasksBonus() -> claim_all_tasks_bonus (+30 hearts, +50 xp,
 *                         once a day per pair, only when all three
 *                         daily tasks are claimed).
 *   spend()            -> spend_hearts (caller's own balance only).
 *   buyTheme()         -> buy_theme (server-side price list).
 *   requestTreat()     -> request_treat (server validates the
 *                         catalogue price; the recipient is derived
 *                         server-side; the id is server-generated —
 *                         the caller reloads treats afterwards).
 *   updateTreatStatus()-> respond_treat (recipient only, legal
 *                         transitions only).
 *   sendDare()         -> send_dare (charges 20; id server-generated).
 *   updateDareStatus() -> respond_dare (recipient only; completing
 *                         pays the recipient 10 hearts server-side).
 *   recordRestore()    -> restore_streak (charge + record atomically;
 *                         the server re-checks the monthly count and
 *                         the price, and rejects a repeat restore of
 *                         the same missed day).
 *
 * The equipped theme has no server column, so it stays local-only in
 * Supabase mode: it is kept in [PreferencesStore] on this device and
 * noted as such. Owned themes live in the themes_owned table.
 *
 * Server errors are mapped to user-facing messages by
 * [mapEconomyError] (the raw PostgREST error carries the function
 * code, e.g. "award_match_hearts: not_pair_member").
 *
 * Id guards (see [SupabaseIdGuard]): every method rejects placeholder
 * profile / pair ids ("local", "player_one", ...) before touching
 * Supabase — the hearts tables use uuid foreign keys. Reads with a
 * placeholder id fail instead of querying (callers gate on pairing /
 * sign-in).
 */
@Singleton
class SupabaseHeartsRepository @Inject constructor(
    private val prefs: PreferencesStore,
) : HeartsRepository {

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /** Read-only: the server balance for one profile (0 when the row is missing). */
    private suspend fun profileBalance(supabase: SupabaseClient, profileId: String): Int {
        val profile = supabase.from("profiles").select {
            filter { eq("id", profileId) }
        }.decodeSingleOrNull<Profile>()
        return profile?.heartsBalance ?: 0
    }

    /**
     * Translates a server-function error code into a message the user
     * can act on. Unknown errors pass through unchanged so the real
     * cause is never hidden.
     */
    private fun mapEconomyError(e: Exception): Exception {
        val message = e.message ?: return e
        val friendly = when {
            "insufficient_hearts" in message -> "Not enough hearts."
            "already_claimed" in message -> "Reward already claimed."
            "already_owned" in message -> "Theme already owned."
            "already_restored" in message -> "This streak was already restored."
            "limit_reached" in message -> "You have already used 2 restores this month."
            "wrong_cost" in message -> "The restore price changed. Please try again."
            "not_reached" in message -> "That milestone has not been reached yet."
            "not_all_tasks_claimed" in message -> "Claim all three tasks first."
            "no_streak_to_restore" in message -> "There is no streak to restore."
            "not_eligible" in message -> "That streak cannot be restored."
            "pair_archived" in message -> "This pair is no longer active."
            "not_pair_member" in message || "not_paired" in message ->
                "Pair with your partner first."
            "not_recipient" in message -> "Only your partner can do that."
            "invalid_transition" in message -> "That change is not allowed."
            "match_not_finished" in message -> "This game has not finished yet."
            "match_not_found" in message -> "That game could not be found."
            "not_found" in message -> "That item could not be found."
            "not_authenticated" in message || "profile_not_found" in message ->
                "Sign in again to continue."
            "unknown_theme" in message || "unknown_treat" in message ->
                "That item is no longer available."
            "invalid_kind" in message || "invalid_days" in message ||
                "invalid_date" in message || "invalid_amount" in message ||
                "invalid_reason" in message || "invalid_treat" in message ||
                "invalid_cost" in message || "invalid_dare" in message ||
                "invalid_status" in message ->
                "That request is not valid. Please try again."
            else -> return e
        }
        return IllegalStateException(friendly, e)
    }

    /** Runs one economy rpc call, mapping a server error to a friendly message. */
    private suspend fun <T> callEconomy(block: suspend () -> T): T =
        try {
            block()
        } catch (e: Exception) {
            throw mapEconomyError(e)
        }

    private fun placeholderId(what: String): IllegalStateException =
        IllegalStateException("$what is a placeholder id; pair or sign in first instead of reading hearts for it.")

    /**
     * Phase 3 (programme v2): a daily claim must name a real item
     * for a claimable date (today/yesterday UTC, real task ids
     * only — see [EconomyServerRules.isClaimableDailyDate] and
     * [EconomyServerRules.isValidDailyKindForDate]). The server
     * historically accepted any non-future date and any task id,
     * each a fresh once-per-day key; this stops an honest/buggy
     * client from sending those, and migration_phase8 must enforce
     * the same window server-side.
     */
    private fun requireClaimableDaily(kind: String, date: String) {
        requireClaimableDailyDate(date)
        if (!EconomyServerRules.isValidDailyKindForDate(kind, date)) {
            throw IllegalArgumentException("Invalid daily kind: $kind")
        }
    }

    private fun requireClaimableDailyDate(date: String) {
        if (!EconomyServerRules.isClaimableDailyDate(date, DateUtils.todayString())) {
            throw IllegalArgumentException("That daily reward is no longer claimable.")
        }
    }

    override suspend fun balance(profileId: String): Result<Int> {
        if (SupabaseIdGuard.isPlaceholder(profileId)) {
            return Result.failure(placeholderId("profileId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult { profileBalance(supabase, profileId) }
    }

    override suspend fun transactions(profileId: String, limit: Int): Result<List<HeartTransaction>> {
        if (SupabaseIdGuard.isPlaceholder(profileId)) {
            return Result.failure(placeholderId("profileId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("hearts_transactions").select {
                filter { eq("profile_id", profileId) }
                order("created_at_epoch_ms", Order.DESCENDING)
                limit(limit.toLong())
            }.decodeList<HeartTransaction>()
        }
    }

    override suspend fun award(
        profileId: String,
        pairId: String,
        amount: Int,
        reason: String,
        matchId: String?,
    ): Result<Int> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            if (matchId != null) {
                SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
                // The server pays both members of the pair from the
                // stored match row (win 10 / bot win 5 / draw 3 /
                // loss 1) and returns the caller's balance. A second
                // call for the same match is a no-op, so the
                // GameViewModel loop that awards each player in turn
                // pays nobody twice. The [amount] argument is ignored.
                callEconomy {
                    supabase.postgrest.rpc(
                        "award_match_hearts",
                        MatchAwardParams(matchId),
                    ).decodeSingle<Int>()
                }
            } else when (reason) {
                REASON_STREAK_7 -> callEconomy {
                    supabase.postgrest.rpc(
                        "award_milestone",
                        AwardMilestoneParams(pairId, 7),
                    ).decodeSingle<Int>()
                }
                REASON_STREAK_30 -> callEconomy {
                    supabase.postgrest.rpc(
                        "award_milestone",
                        AwardMilestoneParams(pairId, 30),
                    ).decodeSingle<Int>()
                }
                else -> throw IllegalArgumentException(
                    "award() without a match id is only supported for streak milestones " +
                        "($REASON_STREAK_7 / $REASON_STREAK_30), got reason: $reason",
                )
            }
        }

    override suspend fun spend(profileId: String, pairId: String, amount: Int, reason: String): Result<Int> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "spend_hearts",
                    SpendHeartsParams(pairId, amount, reason),
                ).decodeSingle<Int>()
            }
        }

    override suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            requireClaimableDaily(kind, date)
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "claim_daily",
                    ClaimDailyParams(pairId, kind, date),
                ).decodeSingle<Int>()
            }
        }

    /**
     * Per-match XP (v1.19, Fix 2): award_match_xp pays both members
     * from the stored match row (win 40 / draw 20 / loss 10 / bot win
     * 20) and returns the caller's gain + new total + level. The [xp]
     * argument is the caller's expected amount and is ignored — the
     * server computes it. A second call for the same match returns
     * xpGained 0 with the current total and level.
     */
    override suspend fun awardMatchXp(profileId: String, pairId: String, matchId: String, xp: Int): Result<HeartsRepository.XpAward> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "award_match_xp",
                    MatchAwardParams(matchId),
                ).decodeSingle<XpAwardRow>()
            }.let { row ->
                HeartsRepository.XpAward(
                    xpGained = row.xpGained,
                    totalXp = row.totalXp,
                    level = row.level,
                )
            }
        }

    /**
     * Daily claim with XP (v1.19, Fix 2): the 4-argument claim_daily
     * overload banks the hearts and the XP atomically. The [xp]
     * argument is DailyChallengeEngine's xpReward for the kind; it is
     * range/step-checked client-side first (challenge 50-150, task
     * 50-100, steps of 10) and re-checked server-side, so an amount
     * outside the engine's range never reaches the server.
     */
    override suspend fun claimDailyWithXp(profileId: String, pairId: String, date: String, kind: String, xp: Int): Result<HeartsRepository.DailyClaimResult> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            requireClaimableDaily(kind, date)
            if (!EconomyServerRules.isValidDailyXp(kind, xp)) {
                throw IllegalArgumentException("Invalid daily XP: $xp for kind $kind")
            }
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "claim_daily",
                    ClaimDailyXpParams(pairId, kind, date, xp),
                ).decodeSingle<DailyClaimRow>()
            }.let { row ->
                HeartsRepository.DailyClaimResult(
                    heartsBalance = row.heartsBalance,
                    xpGained = row.xpGained,
                    totalXp = row.totalXp,
                    level = row.level,
                )
            }
        }

    /**
     * Claims the all-tasks bonus (+30 Hearts, +50 XP, once per day
     * per pair). The server function claim_all_tasks_bonus verifies
     * all three task claims from its own ledger before paying and
     * refuses a second claim for the pair on the same date; it
     * returns the caller's new hearts balance and xp in one row.
     * The caller (HeartsViewModel) gates on the three tasks being
     * claimed first — the server re-checks.
     */
    override suspend fun claimAllTasksBonus(profileId: String, pairId: String, date: String): Result<AllTasksBonusResult> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            requireClaimableDailyDate(date)
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "claim_all_tasks_bonus",
                    ClaimAllTasksBonusParams(pairId, date),
                ).decodeList<AllTasksBonusResult>().firstOrNull()
                    ?: throw IllegalStateException("Bonus claim returned no result.")
            }
        }

    override suspend fun ownedThemes(profileId: String): Result<Set<String>> {
        if (SupabaseIdGuard.isPlaceholder(profileId)) {
            return Result.failure(placeholderId("profileId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("themes_owned").select {
                filter { eq("profile_id", profileId) }
            }.decodeList<ThemeOwnership>().map { it.themeId }.toSet()
        }
    }

    override suspend fun equippedTheme(profileId: String): String = prefs.getEquippedThemeId()

    override suspend fun buyTheme(profileId: String, pairId: String, themeId: String): Result<String> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            SupabaseIdGuard.requireReal(pairId, "pairId").getOrThrow()
            // Fast local error for an unknown id; the price itself is
            // enforced server-side (buy_theme has its own price list).
            ThemeShop.themeById(themeId)
                ?: throw IllegalArgumentException("Unknown theme: $themeId")
            val supabase = client() ?: throw notConfigured()
            callEconomy {
                supabase.postgrest.rpc(
                    "buy_theme",
                    BuyThemeParams(pairId, themeId),
                ).decodeSingle<String>()
            }.also { prefs.setEquippedThemeId(themeId) }
        }

    override suspend fun equipTheme(profileId: String, themeId: String): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(profileId, "profileId").getOrThrow()
            // A failed ownership read fails the equip with the real
            // error instead of masquerading as "theme not owned".
            if (!ThemeShop.isOwned(themeId, ownedThemes(profileId).getOrThrow())) {
                throw IllegalStateException("Theme not owned: $themeId")
            }
            prefs.setEquippedThemeId(themeId)
            Unit
        }

    override suspend fun requestTreat(treat: TreatRequest): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(treat.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(treat.fromProfileId, "fromProfileId").getOrThrow()
            SupabaseIdGuard.requireReal(treat.toProfileId, "toProfileId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            // request_treat charges the sender and creates the row in
            // one transaction, validating the catalogue price
            // server-side. The row id is server-generated; the caller
            // reloads treats afterwards.
            callEconomy {
                supabase.postgrest.rpc(
                    "request_treat",
                    RequestTreatParams(
                        treat.pairId,
                        treat.treatId,
                        treat.treatName,
                        treat.cost,
                        treat.customName,
                    ),
                ).decodeList<RequestIdRow>()
            }
            Unit
        }

    override suspend fun treats(pairId: String): Result<List<TreatRequest>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) {
            return Result.failure(placeholderId("pairId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("treat_requests").select {
                filter { eq("pair_id", pairId) }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<TreatRequest>()
        }
    }

    override suspend fun updateTreatStatus(id: String, status: TreatStatus): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(id, "treatId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("treat_requests").select {
                filter { eq("id", id) }
            }.decodeSingleOrNull<TreatRequest>()
                ?: throw IllegalArgumentException("Treat not found: $id")
            if (!TreatFlow.canTransition(existing.status, status)) {
                throw IllegalStateException("Cannot move treat from ${existing.status} to $status")
            }
            // respond_treat re-checks the transition and the recipient
            // server-side; the trigger is the backstop.
            callEconomy {
                supabase.postgrest.rpc(
                    "respond_treat",
                    RespondTreatParams(id, status.name),
                ).decodeSingle<String>()
            }
            Unit
        }

    override suspend fun sendDare(dare: DareRequest): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(dare.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(dare.fromProfileId, "fromProfileId").getOrThrow()
            SupabaseIdGuard.requireReal(dare.toProfileId, "toProfileId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            // send_dare charges the sender 20 hearts and creates the
            // row in one transaction. The row id is server-generated;
            // the caller reloads dares afterwards.
            callEconomy {
                supabase.postgrest.rpc(
                    "send_dare",
                    SendDareParams(dare.pairId, dare.dareText, dare.sourceCardId),
                ).decodeList<RequestIdRow>()
            }
            Unit
        }

    override suspend fun dares(pairId: String): Result<List<DareRequest>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) {
            return Result.failure(placeholderId("pairId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("dare_requests").select {
                filter { eq("pair_id", pairId) }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<DareRequest>()
        }
    }

    override suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(id, "dareId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val existing = supabase.from("dare_requests").select {
                filter { eq("id", id) }
            }.decodeSingleOrNull<DareRequest>()
                ?: throw IllegalArgumentException("Dare not found: $id")
            if (!DareEngine.canTransition(existing.status, status)) {
                throw IllegalStateException("Cannot move dare from ${existing.status} to $status")
            }
            // respond_dare re-checks the transition and the recipient
            // server-side, and pays the 10-heart completion reward to
            // the recipient in the same transaction when the status
            // becomes COMPLETED.
            callEconomy {
                supabase.postgrest.rpc(
                    "respond_dare",
                    RespondDareParams(id, status.name),
                ).decodeSingle<String>()
            }
            Unit
        }

    override suspend fun restoresThisMonth(pairId: String, monthKey: String): Result<List<StreakRestoreRecord>> {
        if (SupabaseIdGuard.isPlaceholder(pairId)) {
            return Result.failure(placeholderId("pairId"))
        }
        val supabase = client() ?: return Result.failure(notConfigured())
        return readResult {
            supabase.from("streak_restores").select {
                filter {
                    eq("pair_id", pairId)
                    eq("month_key", monthKey)
                }
                order("created_at_epoch_ms", Order.DESCENDING)
            }.decodeList<StreakRestoreRecord>()
        }
    }

    override suspend fun recordRestore(record: StreakRestoreRecord): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(record.profileId, "profileId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            // restore_streak is the single paid step: it charges the
            // caller, records the restore and updates the server
            // streak row in one transaction, re-checking the monthly
            // count (max 2) and the price (50 first, 100 second)
            // server-side. Phase 4: the server also derives the
            // restored length from the stored last_streak_days and
            // enforces the exactly-one-day-missed eligibility itself,
            // so the client-reported previous length is only a
            // cross-check — the restored length comes from the server.
            callEconomy {
                supabase.postgrest.rpc(
                    "restore_streak",
                    RestoreStreakParams(
                        record.pairId,
                        record.restoredDate,
                        record.previousStreakDays,
                        record.cost,
                    ),
                ).decodeSingle<Int>()
            }
            Unit
        }
}

/** Parameters for the Phase 3 economy rpc calls (names must match the SQL function arguments). */
@Serializable
private data class MatchAwardParams(
    @SerialName("p_match_id") val matchId: String,
)

@Serializable
private data class ClaimDailyParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_kind") val kind: String,
    @SerialName("p_date") val date: String,
)

/** Parameters for the Phase 6 4-argument claim_daily overload (names must match the SQL function arguments). */
@Serializable
private data class ClaimDailyXpParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_kind") val kind: String,
    @SerialName("p_date") val date: String,
    @SerialName("p_xp") val xp: Int,
)

/** One row of award_match_xp's TABLE (xp_gained, total_xp, level). */
@Serializable
private data class XpAwardRow(
    @SerialName("xp_gained") val xpGained: Int,
    @SerialName("total_xp") val totalXp: Int,
    @SerialName("level") val level: Int,
)

/** One row of the 4-argument claim_daily's TABLE (hearts_balance, xp_gained, total_xp, level). */
@Serializable
private data class DailyClaimRow(
    @SerialName("hearts_balance") val heartsBalance: Int,
    @SerialName("xp_gained") val xpGained: Int,
    @SerialName("total_xp") val totalXp: Int,
    @SerialName("level") val level: Int,
)

/** Parameters for claim_all_tasks_bonus (names must match the SQL function arguments). */
@Serializable
private data class ClaimAllTasksBonusParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_date") val date: String,
)

@Serializable
private data class AwardMilestoneParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_days") val days: Int,
)

@Serializable
private data class SpendHeartsParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_amount") val amount: Int,
    @SerialName("p_reason") val reason: String,
)

@Serializable
private data class BuyThemeParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_theme_id") val themeId: String,
)

@Serializable
private data class RequestTreatParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_treat_id") val treatId: String,
    @SerialName("p_treat_name") val treatName: String,
    @SerialName("p_cost") val cost: Int,
    @SerialName("p_custom_name") val customName: String?,
)

@Serializable
private data class RespondTreatParams(
    @SerialName("p_treat_id") val treatId: String,
    @SerialName("p_status") val status: String,
)

@Serializable
private data class SendDareParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_dare_text") val dareText: String,
    @SerialName("p_source_card_id") val sourceCardId: Int?,
)

@Serializable
private data class RespondDareParams(
    @SerialName("p_dare_id") val dareId: String,
    @SerialName("p_status") val status: String,
)

@Serializable
private data class RestoreStreakParams(
    @SerialName("p_pair_id") val pairId: String,
    @SerialName("p_missed_date") val missedDate: String,
    @SerialName("p_previous_days") val previousDays: Int,
    @SerialName("p_cost") val cost: Int,
)

/** One row of a function that returns TABLE (request_id uuid). */
@Serializable
private data class RequestIdRow(
    @SerialName("request_id") val requestId: String,
)
