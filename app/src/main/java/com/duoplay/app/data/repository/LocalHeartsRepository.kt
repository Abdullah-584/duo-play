package com.duoplay.app.data.repository

import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7

import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.LocalDataEpoch
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.LevelCurve
import com.duoplay.app.domain.engine.ThemeShop
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_HEARTS
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_XP
import com.duoplay.app.domain.model.AllTasksBonusResult
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.REASON_DAILY_ALL_TASKS_BONUS
import com.duoplay.app.domain.model.REASON_DARE_REWARD
import com.duoplay.app.domain.model.REASON_DARE_SEND
import com.duoplay.app.domain.model.REASON_STREAK_RESTORE
import com.duoplay.app.domain.model.REASON_THEME_PURCHASE
import com.duoplay.app.domain.model.REASON_TREAT
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.domain.repository.HeartsRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first hearts economy. Transactions, treats, dares and streak
 * restores live in in-memory lists and are mirrored into Room
 * ([AppDatabase]) so they survive an app restart with no Supabase keys.
 *
 * The balance is stored per profile id in [PreferencesStore] (see
 * [PreferencesStore.getHeartsBalanceFor]), so awarding hearts to both
 * players of a local game credits each player's own balance. In Supabase
 * mode the balance lives in profiles.hearts_balance and
 * [SupabaseHeartsRepository] keeps one balance per profile on the server.
 * (Owned/equipped themes stay device-level in local mode; in Supabase
 * mode owned themes are per profile in the themes_owned table.)
 *
 * Spending is atomic inside a call: [requestTreat] and [sendDare] deduct
 * the hearts themselves (via [spend]) and fail without creating the
 * request when the balance is insufficient.
 */
@Singleton
class LocalHeartsRepository @Inject constructor(
    private val prefs: PreferencesStore,
    private val db: AppDatabase,
) : HeartsRepository {

    private val transactions = mutableListOf<HeartTransaction>()
    private val loadedProfiles = mutableSetOf<String>()
    private val treats = mutableListOf<TreatRequest>()
    private val dares = mutableListOf<DareRequest>()
    private val restores = mutableListOf<StreakRestoreRecord>()
    private val loadedPairs = mutableSetOf<String>()
    private var cacheEpoch: Long = LocalDataEpoch.generation

    // Phase 3: see LocalMatchRepository.dropCacheIfEpochChanged.
    private fun dropCacheIfEpochChanged() {
        if (cacheEpoch != LocalDataEpoch.generation) {
            transactions.clear()
            treats.clear()
            dares.clear()
            restores.clear()
            loadedProfiles.clear()
            loadedPairs.clear()
            cacheEpoch = LocalDataEpoch.generation
        }
    }

    private suspend fun ensureTransactionsLoaded(profileId: String) {
        dropCacheIfEpochChanged()
        if (!loadedProfiles.add(profileId)) return
        runCatching {
            db.heartTransactionDao().byProfile(profileId).map { it.toDomain() }.forEach { tx ->
                if (transactions.none { it.id == tx.id }) transactions.add(tx)
            }
        }
    }

    private suspend fun ensurePairLoaded(pairId: String) {
        dropCacheIfEpochChanged()
        if (!loadedPairs.add(pairId)) return
        runCatching {
            db.treatDao().byPair(pairId).map { it.toDomain() }.forEach { treat ->
                if (treats.none { it.id == treat.id }) treats.add(treat)
            }
            db.dareDao().byPair(pairId).map { it.toDomain() }.forEach { dare ->
                if (dares.none { it.id == dare.id }) dares.add(dare)
            }
        }
    }

    private suspend fun findTreat(id: String): TreatRequest? {
        treats.firstOrNull { it.id == id }?.let { return it }
        val fromDb = runCatching { db.treatDao().getById(id)?.toDomain() }.getOrNull() ?: return null
        treats.add(fromDb)
        return fromDb
    }

    private suspend fun findDare(id: String): DareRequest? {
        dares.firstOrNull { it.id == id }?.let { return it }
        val fromDb = runCatching { db.dareDao().getById(id)?.toDomain() }.getOrNull() ?: return null
        dares.add(fromDb)
        return fromDb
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

    private suspend fun recordTransaction(transaction: HeartTransaction) {
        transactions.add(transaction)
        runCatching { db.heartTransactionDao().insert(transaction.toEntity()) }
    }

    // Local reads always succeed (Phase 2 item 12).
    override suspend fun balance(profileId: String): Result<Int> =
        Result.success(prefs.getHeartsBalanceFor(profileId))

    override suspend fun transactions(profileId: String, limit: Int): Result<List<HeartTransaction>> {
        ensureTransactionsLoaded(profileId)
        return Result.success(
            transactions.filter { it.profileId == profileId }
                .sortedByDescending { it.createdAtEpochMs }
                .take(limit),
        )
    }

    override suspend fun award(
        profileId: String,
        pairId: String,
        amount: Int,
        reason: String,
        matchId: String?,
    ): Result<Int> {
        if (amount <= 0) {
            return Result.failure(IllegalArgumentException("Award amount must be positive: $amount"))
        }
        // Idempotency, mirroring the server functions (Phase 3,
        // programme v2): a match award pays a profile at most once
        // per match id, and a streak milestone at most once per UTC
        // day. Without this a retried recordMatch (or a second
        // recordPlayedToday on milestone day) credited hearts and
        // milestone XP again offline, where no server backstop
        // exists. The ledger is loaded first so the check survives
        // process death.
        ensureTransactionsLoaded(profileId)
        val today = DateUtils.todayString()
        val effectiveReason = if (reason == REASON_STREAK_7 || reason == REASON_STREAK_30) {
            "$reason:$today"
        } else {
            reason
        }
        val duplicate = transactions.any { tx ->
            tx.profileId == profileId && when {
                matchId != null -> tx.matchId == matchId
                effectiveReason != reason ->
                    tx.reason == effectiveReason ||
                        (tx.reason == reason &&
                            java.time.Instant.ofEpochMilli(tx.createdAtEpochMs)
                                .atZone(java.time.ZoneOffset.UTC).toLocalDate().toString() == today)
                else -> false
            }
        }
        if (duplicate) return Result.success(prefs.getHeartsBalanceFor(profileId))
        val newBalance = HeartsEngine.applyEarn(prefs.getHeartsBalanceFor(profileId), amount)
        prefs.setHeartsBalanceFor(profileId, newBalance)
        recordTransaction(newTransaction(profileId, pairId, amount, effectiveReason, matchId))
        // v1.19: milestone XP is banked by award_milestone server-side;
        // mirror it offline (7-day 50 XP, 30-day 100 XP). Match XP goes
        // through awardMatchXp, not here.
        val milestoneXp = when (reason) {
            REASON_STREAK_7 -> 50
            REASON_STREAK_30 -> 100
            else -> 0
        }
        if (milestoneXp > 0) {
            prefs.setXp(prefs.getXp() + milestoneXp)
        }
        return Result.success(newBalance)
    }

    override suspend fun spend(profileId: String, pairId: String, amount: Int, reason: String): Result<Int> {
        if (amount <= 0) {
            return Result.failure(IllegalArgumentException("Spend amount must be positive: $amount"))
        }
        val result = HeartsEngine.applySpend(prefs.getHeartsBalanceFor(profileId), amount)
        if (result.isFailure) return result
        val newBalance = result.getOrThrow()
        prefs.setHeartsBalanceFor(profileId, newBalance)
        recordTransaction(newTransaction(profileId, pairId, -amount, reason))
        return Result.success(newBalance)
    }

    override suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int> {
        // Same claim window and real-task-id rule as the server
        // path (Phase 3, programme v2): any non-challenge kind used
        // to pay the task amount, and any date/id pair was a fresh
        // claim key, so invented task ids farmed hearts offline.
        if (!EconomyServerRules.isClaimableDailyDate(date, DateUtils.todayString()) ||
            !EconomyServerRules.isValidDailyKindForDate(kind, date)
        ) {
            return Result.failure(IllegalArgumentException("That daily reward is not claimable: $kind on $date"))
        }
        // Per profile, like the server ledger; the pre-Phase-3 key
        // had no profile, so it is still honoured to stop a claim
        // made before the update paying again after it.
        val claimKey = "$profileId:$date:$kind"
        val claimed = prefs.getClaimedDaily()
        if (claimKey in claimed || "$date:$kind" in claimed) {
            return Result.failure(IllegalStateException("Daily reward already claimed: $kind on $date"))
        }
        val amount = EconomyServerRules.dailyAmount(kind)
            ?: return Result.failure(IllegalArgumentException("Invalid daily kind: $kind"))
        // Server-shaped reason ("daily_task:<id>:<date>") so the
        // Challenges/Stats ledger derivations see one shape.
        val reason = EconomyServerRules.dailyReason(kind, date)
            ?: return Result.failure(IllegalArgumentException("Invalid daily kind: $kind"))
        val awarded = award(profileId, pairId, amount, reason)
        if (awarded.isFailure) return awarded
        prefs.setClaimedDaily(claimed + claimKey)
        return awarded
    }

    /**
     * Per-match XP offline (v1.19, Fix 2). Offline XP is device-level
     * (PreferencesStore keeps one XP total, not one per profile), so
     * the banked value is the device user's XP. Idempotent per match
     * id, persisted in preferences, mirroring the server's
     * one-award-per-match rule; a second call pays 0, including
     * after a restart.
     */
    private val awardedMatchXp = mutableSetOf<String>()

    override suspend fun awardMatchXp(profileId: String, pairId: String, matchId: String, xp: Int): Result<HeartsRepository.XpAward> {
        if (!EconomyServerRules.isValidMatchXp(xp)) {
            return Result.failure(IllegalArgumentException("Invalid match XP: $xp"))
        }
        // Persisted claim key (Phase 3, programme v2): the in-memory
        // set alone forgot every award on process death, so the same
        // match could bank XP again after a restart. The claimed
        // set in preferences survives, mirroring the server's
        // one-award-per-match ledger.
        val claimKey = "matchxp:$matchId"
        val claimed = prefs.getClaimedDaily()
        if (matchId in awardedMatchXp || claimKey in claimed) {
            val total = prefs.getXp()
            return Result.success(HeartsRepository.XpAward(0, total, LevelCurve.levelForXp(total)))
        }
        awardedMatchXp.add(matchId)
        val total = prefs.getXp() + xp
        prefs.setXp(total)
        prefs.setClaimedDaily(claimed + claimKey)
        return Result.success(HeartsRepository.XpAward(xp, total, LevelCurve.levelForXp(total)))
    }

    /**
     * Daily claim with XP offline (v1.19, Fix 2): claims the hearts
     * exactly as [claimDaily] does, then banks [xp] into the device
     * XP total under its own claim key ("$date:$kind:xp"), so the XP
     * pays at most once per day per kind even if the hearts claim
     * somehow ran first.
     */
    override suspend fun claimDailyWithXp(profileId: String, pairId: String, date: String, kind: String, xp: Int): Result<HeartsRepository.DailyClaimResult> {
        // Validate XP before banking hearts (the server overload
        // validates before any write, so hearts never land without
        // their XP); any amount used to bank offline.
        if (!EconomyServerRules.isValidDailyXp(kind, xp)) {
            return Result.failure(IllegalArgumentException("Invalid daily XP: $xp for kind $kind"))
        }
        val hearts = claimDaily(profileId, pairId, date, kind)
        if (hearts.isFailure) {
            return Result.failure(hearts.exceptionOrNull() ?: IllegalStateException("Could not claim the daily reward."))
        }
        val xpKey = "$profileId:$date:$kind:xp"
        val claimed = prefs.getClaimedDaily()
        val (gained, total) = if (xpKey in claimed || "$date:$kind:xp" in claimed) {
            0 to prefs.getXp()
        } else {
            val newTotal = prefs.getXp() + xp
            prefs.setXp(newTotal)
            prefs.setClaimedDaily(claimed + xpKey)
            xp to newTotal
        }
        return Result.success(
            HeartsRepository.DailyClaimResult(
                heartsBalance = hearts.getOrThrow(),
                xpGained = gained,
                totalXp = total,
                level = LevelCurve.levelForXp(total),
            ),
        )
    }

    /**
     * Offline all-tasks bonus (Fix 3, v1.19): credits +30 Hearts and
     * +50 XP once per day, mirroring the server function
     * claim_all_tasks_bonus. The three-tasks-claimed gate lives in
     * the caller (HeartsViewModel), as with claimDaily — this method
     * only enforces once-per-day, via the same claimed-daily set.
     * The local profile level stays 1 (LocalAuthRepository hardcodes
     * it), as for all other local XP; the server recomputes the level
     * online.
     */
    override suspend fun claimAllTasksBonus(profileId: String, pairId: String, date: String): Result<AllTasksBonusResult> {
        if (!EconomyServerRules.isClaimableDailyDate(date, DateUtils.todayString())) {
            return Result.failure(IllegalArgumentException("That daily bonus is no longer claimable."))
        }
        // Once per day per pair, like the server; the legacy key had
        // no pair and is still honoured.
        val claimKey = "$pairId:$date:all_tasks_bonus"
        val claimed = prefs.getClaimedDaily()
        if (claimKey in claimed || "$date:all_tasks_bonus" in claimed) {
            return Result.failure(IllegalStateException("All-tasks bonus already claimed on $date"))
        }
        val awarded = award(profileId, pairId, ALL_TASKS_BONUS_HEARTS, "$REASON_DAILY_ALL_TASKS_BONUS:$date")
        if (awarded.isFailure) {
            return Result.failure(awarded.exceptionOrNull() ?: IllegalStateException("Could not claim the bonus."))
        }
        val newXp = prefs.getXp() + ALL_TASKS_BONUS_XP
        prefs.setXp(newXp)
        prefs.setClaimedDaily(claimed + claimKey)
        return Result.success(AllTasksBonusResult(heartsBalance = awarded.getOrThrow(), xp = newXp))
    }

    override suspend fun ownedThemes(profileId: String): Result<Set<String>> =
        Result.success(prefs.getOwnedThemes())

    override suspend fun equippedTheme(profileId: String): String = prefs.getEquippedThemeId()

    override suspend fun buyTheme(profileId: String, pairId: String, themeId: String): Result<String> {
        val theme = ThemeShop.themeById(themeId)
            ?: return Result.failure(IllegalArgumentException("Unknown theme: $themeId"))
        val result = ThemeShop.buy(prefs.getHeartsBalanceFor(profileId), themeId, prefs.getOwnedThemes())
        if (result.isFailure) {
            return Result.failure(result.exceptionOrNull() ?: IllegalStateException("Could not buy theme $themeId"))
        }
        val (newBalance, newOwned) = result.getOrThrow()
        prefs.setHeartsBalanceFor(profileId, newBalance)
        prefs.setOwnedThemes(newOwned)
        prefs.setEquippedThemeId(themeId)
        recordTransaction(newTransaction(profileId, pairId, -theme.price, REASON_THEME_PURCHASE))
        return Result.success(themeId)
    }

    override suspend fun equipTheme(profileId: String, themeId: String): Result<Unit> {
        if (!ThemeShop.isOwned(themeId, prefs.getOwnedThemes())) {
            return Result.failure(IllegalStateException("Theme not owned: $themeId"))
        }
        prefs.setEquippedThemeId(themeId)
        return Result.success(Unit)
    }

    override suspend fun requestTreat(treat: TreatRequest): Result<Unit> {
        val spent = spend(treat.fromProfileId, treat.pairId, treat.cost, REASON_TREAT)
        if (spent.isFailure) {
            return Result.failure(spent.exceptionOrNull() ?: IllegalStateException("Could not spend hearts for treat"))
        }
        treats.removeAll { it.id == treat.id }
        treats.add(treat)
        runCatching { db.treatDao().upsert(treat.toEntity()) }
        return Result.success(Unit)
    }

    override suspend fun treats(pairId: String): Result<List<TreatRequest>> {
        ensurePairLoaded(pairId)
        return Result.success(
            treats.filter { it.pairId == pairId }
                .sortedByDescending { it.createdAtEpochMs },
        )
    }

    override suspend fun updateTreatStatus(id: String, status: TreatStatus): Result<Unit> {
        val current = findTreat(id) ?: return Result.failure(IllegalArgumentException("Treat not found: $id"))
        if (!TreatFlow.canTransition(current.status, status)) {
            return Result.failure(IllegalStateException("Cannot move treat from ${current.status} to $status"))
        }
        val updated = current.copy(status = status, updatedAtEpochMs = System.currentTimeMillis())
        treats.removeAll { it.id == id }
        treats.add(updated)
        runCatching { db.treatDao().updateStatus(id, status.name, updated.updatedAtEpochMs) }
        return Result.success(Unit)
    }

    override suspend fun sendDare(dare: DareRequest): Result<Unit> {
        val spent = spend(dare.fromProfileId, dare.pairId, DareEngine.SEND_COST, REASON_DARE_SEND)
        if (spent.isFailure) {
            return Result.failure(spent.exceptionOrNull() ?: IllegalStateException("Could not spend hearts for dare"))
        }
        dares.removeAll { it.id == dare.id }
        dares.add(dare)
        runCatching { db.dareDao().upsert(dare.toEntity()) }
        return Result.success(Unit)
    }

    override suspend fun dares(pairId: String): Result<List<DareRequest>> {
        ensurePairLoaded(pairId)
        return Result.success(
            dares.filter { it.pairId == pairId }
                .sortedByDescending { it.createdAtEpochMs },
        )
    }

    override suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit> {
        val current = findDare(id) ?: return Result.failure(IllegalArgumentException("Dare not found: $id"))
        if (!DareEngine.canTransition(current.status, status)) {
            return Result.failure(IllegalStateException("Cannot move dare from ${current.status} to $status"))
        }
        val updated = current.copy(status = status, updatedAtEpochMs = System.currentTimeMillis())
        dares.removeAll { it.id == id }
        dares.add(updated)
        runCatching { db.dareDao().updateStatus(id, status.name, updated.updatedAtEpochMs) }
        if (status == DareStatus.COMPLETED) {
            award(current.toProfileId, current.pairId, DareEngine.COMPLETE_REWARD, REASON_DARE_REWARD)
        }
        return Result.success(Unit)
    }

    override suspend fun restoresThisMonth(pairId: String, monthKey: String): Result<List<StreakRestoreRecord>> {
        runCatching {
            db.streakRestoreDao().byPairAndMonth(pairId, monthKey).map { it.toDomain() }.forEach { record ->
                if (restores.none { it.id == record.id }) restores.add(record)
            }
        }
        return Result.success(
            restores.filter { it.pairId == pairId && it.monthKey == monthKey }
                .sortedByDescending { it.createdAtEpochMs },
        )
    }

    /**
     * The single paid step of a streak restore: charge first, then
     * record. Charging first means a failed spend (not enough hearts)
     * never records a restore, and the caller (HeartsViewModel) no
     * longer spends separately — the same one-step shape as the
     * server's restore_streak function.
     */
    override suspend fun recordRestore(record: StreakRestoreRecord): Result<Unit> {
        val charged = spend(record.profileId, record.pairId, record.cost, REASON_STREAK_RESTORE)
        if (charged.isFailure) {
            return Result.failure(
                charged.exceptionOrNull() ?: IllegalStateException("Could not charge for the streak restore."),
            )
        }
        restores.removeAll { it.id == record.id }
        restores.add(record)
        runCatching { db.streakRestoreDao().insert(record.toEntity()) }
        return Result.success(Unit)
    }
}
