package com.duoplay.app.data.repository

import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7

import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.local.toDomain
import com.duoplay.app.data.local.toEntity
import com.duoplay.app.domain.engine.DareEngine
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
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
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

    private suspend fun ensureTransactionsLoaded(profileId: String) {
        if (!loadedProfiles.add(profileId)) return
        runCatching {
            db.heartTransactionDao().byProfile(profileId).map { it.toDomain() }.forEach { tx ->
                if (transactions.none { it.id == tx.id }) transactions.add(tx)
            }
        }
    }

    private suspend fun ensurePairLoaded(pairId: String) {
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

    override suspend fun balance(profileId: String): Int = prefs.getHeartsBalanceFor(profileId)

    override suspend fun transactions(profileId: String, limit: Int): List<HeartTransaction> {
        ensureTransactionsLoaded(profileId)
        return transactions.filter { it.profileId == profileId }
            .sortedByDescending { it.createdAtEpochMs }
            .take(limit)
    }

    override suspend fun award(
        profileId: String,
        pairId: String,
        amount: Int,
        reason: String,
        matchId: String?,
    ): Result<Int> {
        val newBalance = HeartsEngine.applyEarn(prefs.getHeartsBalanceFor(profileId), amount)
        prefs.setHeartsBalanceFor(profileId, newBalance)
        recordTransaction(newTransaction(profileId, pairId, amount, reason, matchId))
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
        val result = HeartsEngine.applySpend(prefs.getHeartsBalanceFor(profileId), amount)
        if (result.isFailure) return result
        val newBalance = result.getOrThrow()
        prefs.setHeartsBalanceFor(profileId, newBalance)
        recordTransaction(newTransaction(profileId, pairId, -amount, reason))
        return Result.success(newBalance)
    }

    override suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int> {
        val claimKey = "$date:$kind"
        val claimed = prefs.getClaimedDaily()
        if (claimKey in claimed) {
            return Result.failure(IllegalStateException("Daily reward already claimed: $kind on $date"))
        }
        val isChallenge = kind == "challenge"
        val amount = if (isChallenge) HeartsEngine.DAILY_CHALLENGE else HeartsEngine.DAILY_TASK
        val reason = if (isChallenge) REASON_DAILY_CHALLENGE else REASON_DAILY_TASK
        val awarded = award(profileId, pairId, amount, reason)
        if (awarded.isFailure) return awarded
        prefs.setClaimedDaily(claimed + claimKey)
        return awarded
    }

    /**
     * Per-match XP offline (v1.19, Fix 2). Offline XP is device-level
     * (PreferencesStore keeps one XP total, not one per profile), so
     * the banked value is the device user's XP. Idempotent per match
     * id for the process lifetime, mirroring the server's
     * one-award-per-match rule; a second call pays 0. (Restarting the
     * app clears the in-memory set, so a rematch after a restart could
     * re-bank the same match id offline — online the server is the
     * backstop and never pays twice.)
     */
    private val awardedMatchXp = mutableSetOf<String>()

    override suspend fun awardMatchXp(profileId: String, pairId: String, matchId: String, xp: Int): Result<HeartsRepository.XpAward> {
        if (!awardedMatchXp.add(matchId)) {
            val total = prefs.getXp()
            return Result.success(HeartsRepository.XpAward(0, total, LevelCurve.levelForXp(total)))
        }
        val total = prefs.getXp() + xp
        prefs.setXp(total)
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
        val hearts = claimDaily(profileId, pairId, date, kind)
        if (hearts.isFailure) {
            return Result.failure(hearts.exceptionOrNull() ?: IllegalStateException("Could not claim the daily reward."))
        }
        val xpKey = "$date:$kind:xp"
        val claimed = prefs.getClaimedDaily()
        val (gained, total) = if (xpKey in claimed) {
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
        val claimKey = "$date:all_tasks_bonus"
        val claimed = prefs.getClaimedDaily()
        if (claimKey in claimed) {
            return Result.failure(IllegalStateException("All-tasks bonus already claimed on $date"))
        }
        val awarded = award(profileId, pairId, ALL_TASKS_BONUS_HEARTS, REASON_DAILY_ALL_TASKS_BONUS)
        if (awarded.isFailure) {
            return Result.failure(awarded.exceptionOrNull() ?: IllegalStateException("Could not claim the bonus."))
        }
        val newXp = prefs.getXp() + ALL_TASKS_BONUS_XP
        prefs.setXp(newXp)
        prefs.setClaimedDaily(claimed + claimKey)
        return Result.success(AllTasksBonusResult(heartsBalance = awarded.getOrThrow(), xp = newXp))
    }

    override suspend fun ownedThemes(profileId: String): Set<String> = prefs.getOwnedThemes()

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

    override suspend fun treats(pairId: String): List<TreatRequest> {
        ensurePairLoaded(pairId)
        return treats.filter { it.pairId == pairId }
            .sortedByDescending { it.createdAtEpochMs }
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

    override suspend fun dares(pairId: String): List<DareRequest> {
        ensurePairLoaded(pairId)
        return dares.filter { it.pairId == pairId }
            .sortedByDescending { it.createdAtEpochMs }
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

    override suspend fun restoresThisMonth(pairId: String, monthKey: String): List<StreakRestoreRecord> {
        runCatching {
            db.streakRestoreDao().byPairAndMonth(pairId, monthKey).map { it.toDomain() }.forEach { record ->
                if (restores.none { it.id == record.id }) restores.add(record)
            }
        }
        return restores.filter { it.pairId == pairId && it.monthKey == monthKey }
            .sortedByDescending { it.createdAtEpochMs }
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
