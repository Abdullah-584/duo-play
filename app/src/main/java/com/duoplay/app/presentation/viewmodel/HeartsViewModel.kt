package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.StreakRestoreEngine
import com.duoplay.app.domain.engine.TreatCatalog
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_HEARTS
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_XP
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.REASON_DAILY_ALL_TASKS_BONUS
import com.duoplay.app.domain.model.REASON_DAILY_TASK
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import javax.inject.Inject

data class HeartsUiState(
    val balance: Int = 0,
    val transactions: List<HeartTransaction> = emptyList(),
    val ownedThemes: Set<String> = setOf("midnight_navy"),
    val equippedTheme: String = "midnight_navy",
    val treats: List<TreatRequest> = emptyList(),
    val dares: List<DareRequest> = emptyList(),
    val message: String? = null,
    val loading: Boolean = true,
    /**
     * True when any hearts read failed (Phase 2 item 12): balance /
     * history / treats / dares on screen may be stale, so screens
     * show "Couldn't load — Retry" instead of presenting a zero or
     * empty list as real. Retry is [HeartsViewModel.refresh].
     */
    val loadError: Boolean = false,
    /** Restores used this calendar month, for streak-restore pricing. */
    val restoresUsed: Int = 0,
    /** Current profile id; empty when not signed in. */
    val myId: String = "",
    val pairId: String? = null,
    val partnerId: String = "",
    val pair: Pair? = null,
)

/**
 * Hearts economy: balance, theme shop, treats, dares, daily reward claims
 * and streak restores. All money movement goes through [HeartsRepository];
 * this view model only resolves who the sender/receiver are, builds the
 * requests and surfaces success/error messages.
 *
 * Streak restore: the length the streak had before the missed day is
 * retained as [com.duoplay.app.domain.model.StreakInfo.lastStreakDays],
 * and a restore brings that length back (see [restoreStreak]) — it no
 * longer restarts the streak at 1.
 */
@HiltViewModel
class HeartsViewModel @Inject constructor(
    private val heartsRepository: HeartsRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val streakRepository: StreakRepository,
    private val chatRepository: ChatRepository,
    private val dailyRepository: DailyRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HeartsUiState())
    val state: StateFlow<HeartsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun setMessage(message: String) {
        _state.update { it.copy(message = message) }
    }

    /**
     * Loads the current profile and pair. Returns null when there is no
     * signed-in profile; the partner id is blank when the user is unpaired.
     * The pair may be ARCHIVED (see [isActivePair]): history (treats,
     * dares, transactions) still loads for it, but new economy actions
     * must refuse it — see the gates in the action methods below.
     */
    private suspend fun loadIdentity(): Triple<Profile, Pair?, String>? {
        val profile = authRepository.currentProfile() ?: return null
        val pair = pairingRepository.myPair()
        val partnerId = when {
            pair == null -> ""
            profile.id == pair.playerOneId -> pair.playerTwoId
            else -> pair.playerOneId
        }
        return Triple(profile, pair, partnerId)
    }

    /**
     * True only for a live pairing. An archived pair (unpaired, history
     * kept) counts as unpaired for every new action: buying, treats,
     * dares, daily claims and streak restores all need a current pair.
     */
    private fun isActivePair(pair: Pair?): Boolean =
        pair != null && pair.archivedAtEpochMs == null

    /** Message for an action refused because there is no live pairing. */
    private fun noPairMessage(pair: Pair?): String =
        if (pair?.archivedAtEpochMs != null) {
            "You are no longer paired. Pair again to do that."
        } else {
            "Pair with your partner first."
        }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = false) }
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    _state.update { it.copy(loading = false, myId = "", pairId = null, partnerId = "", pair = null) }
                    return@launch
                }
                val (profile, pair, partnerId) = identity
                val pairId = pair?.id
                // Result reads (Phase 2 item 12): each part that
                // fails keeps the value already on screen (a failed
                // balance read must not show 0 hearts) and flags
                // loadError for the "Couldn't load — Retry" banner.
                val previous = _state.value
                val balanceResult = heartsRepository.balance(profile.id)
                val transactionsResult = heartsRepository.transactions(profile.id)
                val ownedResult = heartsRepository.ownedThemes(profile.id)
                val equipped = heartsRepository.equippedTheme(profile.id)
                val treatsResult = if (pairId != null) {
                    heartsRepository.treats(pairId)
                } else {
                    Result.success(emptyList())
                }
                val daresResult = if (pairId != null) {
                    heartsRepository.dares(pairId)
                } else {
                    Result.success(emptyList())
                }
                val restoresResult = if (pairId != null) {
                    heartsRepository.restoresThisMonth(
                        pairId,
                        StreakRestoreEngine.monthKey(DateUtils.todayString()),
                    )
                } else {
                    Result.success(emptyList())
                }
                _state.update {
                    it.copy(
                        loading = false,
                        loadError = balanceResult.isFailure ||
                            transactionsResult.isFailure ||
                            ownedResult.isFailure ||
                            treatsResult.isFailure ||
                            daresResult.isFailure ||
                            restoresResult.isFailure,
                        balance = balanceResult.getOrElse { previous.balance },
                        transactions = transactionsResult.getOrElse { previous.transactions },
                        ownedThemes = ownedResult.getOrElse { previous.ownedThemes },
                        equippedTheme = equipped,
                        treats = treatsResult.getOrElse { previous.treats },
                        dares = daresResult.getOrElse { previous.dares },
                        restoresUsed = restoresResult.getOrNull()?.size ?: previous.restoresUsed,
                        myId = profile.id,
                        pairId = pairId,
                        partnerId = partnerId,
                        pair = pair,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, message = e.message) }
            }
        }
    }

    fun buyTheme(themeId: String) {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, _) = identity
                // A theme purchase writes a transaction row under the
                // pair id; online without a live pair there is no real
                // pair id to write under, so do not attempt the call (the
                // Supabase guard would reject the "local" bucket id).
                // An archived pair is not a live pair either.
                if (authRepository.isConfigured() && !isActivePair(pair)) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val result = heartsRepository.buyTheme(profile.id, pair?.id ?: "local", themeId)
                result.onSuccess {
                    setMessage("Theme unlocked.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Not enough hearts.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Not enough hearts.")
            }
        }
    }

    fun equipTheme(themeId: String) {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, _, _) = identity
                val result = heartsRepository.equipTheme(profile.id, themeId)
                result.onSuccess {
                    setMessage("Theme equipped.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Could not equip the theme.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not equip the theme.")
            }
        }
    }

    /**
     * Sends a treat request. [treatId] is a [TreatCatalog] id; when it is not
     * a catalogue id, [customName]/[customCost] are used instead and must pass
     * [TreatCatalog.validateCustom].
     */
    fun requestTreat(treatId: String, customName: String? = null, customCost: Int? = null) {
        viewModelScope.launch {
            try {
                val def = TreatCatalog.TREATS.firstOrNull { it.id == treatId }
                val name: String
                val cost: Int
                if (def != null) {
                    name = def.name
                    cost = def.cost
                } else {
                    val customTreatName = customName?.trim().orEmpty()
                    val customTreatCost = customCost ?: 0
                    if (!TreatCatalog.validateCustom(customTreatName, customTreatCost)) {
                        setMessage("Custom treats cost 30 to 300 hearts.")
                        return@launch
                    }
                    name = customTreatName
                    cost = customTreatCost
                }
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, partnerId) = identity
                if (pair == null || partnerId.isBlank()) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val request = TreatRequest(
                    id = UUID.randomUUID().toString(),
                    pairId = pair.id,
                    fromProfileId = profile.id,
                    toProfileId = partnerId,
                    treatId = def?.id ?: "custom",
                    treatName = name,
                    cost = cost,
                    customName = if (def == null) name else null,
                    status = TreatStatus.REQUESTED,
                    createdAtEpochMs = System.currentTimeMillis(),
                )
                val result = heartsRepository.requestTreat(request)
                result.onSuccess {
                    sendChatMessage(pair.id, profile.id, "I sent you a treat: $name.")
                    setMessage("Treat request sent.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Could not send the treat.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not send the treat.")
            }
        }
    }

    fun updateTreat(id: String, status: TreatStatus) {
        viewModelScope.launch {
            try {
                val result = heartsRepository.updateTreatStatus(id, status)
                result.onSuccess { refresh() }
                    .onFailure { error ->
                        setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Could not update the treat.")
                    }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not update the treat.")
            }
        }
    }

    /** Sends a dare to the partner. The 20-heart cost is deducted by the repository. */
    fun sendDare(dareText: String, sourceCardId: Int? = null) {
        viewModelScope.launch {
            try {
                val text = dareText.trim()
                if (text.isBlank()) {
                    setMessage("Write a dare first.")
                    return@launch
                }
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, partnerId) = identity
                if (pair == null || partnerId.isBlank()) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val dare = DareRequest(
                    id = UUID.randomUUID().toString(),
                    pairId = pair.id,
                    fromProfileId = profile.id,
                    toProfileId = partnerId,
                    dareText = text,
                    sourceCardId = sourceCardId,
                    status = DareStatus.SENT,
                    createdAtEpochMs = System.currentTimeMillis(),
                )
                val result = heartsRepository.sendDare(dare)
                result.onSuccess {
                    sendChatMessage(pair.id, profile.id, "I sent you a dare.")
                    setMessage("Dare sent.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Not enough hearts.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Not enough hearts.")
            }
        }
    }

    fun updateDare(id: String, status: DareStatus) {
        viewModelScope.launch {
            try {
                // On COMPLETED the repository awards 10 hearts to the
                // recipient — server-side, in the same transaction as
                // the status change (respond_dare).
                val result = heartsRepository.updateDareStatus(id, status)
                result.onSuccess { refresh() }
                    .onFailure { error ->
                        setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Could not update the dare.")
                    }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not update the dare.")
            }
        }
    }

    /**
     * Claims the daily-challenge reward (15 hearts) for [date] (yyyy-MM-dd).
     * The claim is only honest when the challenge is actually done: until
     * Phase 4 item 6 this paid out even at 0 progress, because nothing
     * ever updated progress. [GameViewModel.recordMatch] now advances
     * progress on every finished game, and this gate refuses the claim
     * until the challenge is complete. The server still enforces
     * once-per-day (claim_daily) as the backstop.
     */
    fun claimChallengeReward(date: String) {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, _) = identity
                if (pair == null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val challenge = dailyRepository.todayChallenge(date)
                if (!challenge.isDone) {
                    setMessage("Finish the daily challenge first.")
                    return@launch
                }
                // v1.19: the claim banks the hearts AND the engine's
                // xpReward atomically (claim_daily 4-arg overload), so
                // the XP can never land without its hearts or vice
                // versa. The message shows the real banked amounts.
                val result = heartsRepository.claimDailyWithXp(
                    profile.id, pair.id, date, "challenge", challenge.xpReward,
                )
                result.onSuccess { claim ->
                    setMessage("Challenge reward claimed: ${HeartsEngine.DAILY_CHALLENGE} hearts, +${claim.xpGained} XP.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Reward already claimed.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not claim the reward.")
            }
        }
    }

    /**
     * Claims a daily-task reward (5 hearts) for [taskId] on [date] (yyyy-MM-dd).
     * Same completion gate as [claimChallengeReward]: the task must be
     * done before the hearts pay out.
     */
    fun claimTaskReward(taskId: String, date: String) {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, _) = identity
                if (pair == null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val task = dailyRepository.todayTasks(date).firstOrNull { it.id == taskId }
                if (task == null || !task.isDone) {
                    setMessage("Finish the task first.")
                    return@launch
                }
                // v1.19: the claim banks the hearts AND the engine's
                // xpReward atomically (claim_daily 4-arg overload).
                val result = heartsRepository.claimDailyWithXp(
                    profile.id, pair.id, date, "task:$taskId", task.xpReward,
                )
                result.onSuccess { claim ->
                    setMessage("Task reward claimed: ${HeartsEngine.DAILY_TASK} hearts, +${claim.xpGained} XP.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Reward already claimed.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not claim the reward.")
            }
        }
    }

    /**
     * Claims the all-tasks bonus (+30 Hearts, +50 XP) for [date]
     * (yyyy-MM-dd) — Fix 3, v1.19. The bonus is only honest when all
     * three daily tasks are really claimed: this gates on the same
     * ledger derivation the Challenges screen uses (an exact
     * "daily_task:<id>:<date>" row per task, with the bare
     * "daily_task" fallback for old offline rows), and the server
     * function claim_all_tasks_bonus re-verifies the three claims
     * from its own ledger before paying, once per day per pair.
     * The payout shown on success is the real one: the server pays
     * exactly +30 Hearts and +50 XP in one transaction.
     */
    fun claimAllTasksBonus(date: String) {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, _) = identity
                if (pair == null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                val tasks = dailyRepository.todayTasks(date)
                if (tasks.size < 3) {
                    setMessage("Claim all three tasks first.")
                    return@launch
                }
                // Claimed state comes from the real hearts ledger, as
                // on the Challenges screen: server rows carry
                // "daily_task:<id>:<date>"; offline/local rows carry
                // the bare reason with the claim time, matched by
                // their UTC date. A bare row can only be attributed
                // when every done task was claimed.
                val transactions = heartsRepository.transactions(profile.id).getOrElse {
                    // The claimed-state gate needs the real ledger;
                    // without it, do not guess (the server would
                    // re-verify, but the message would mislead).
                    setMessage("Couldn't load your hearts history. Check your connection and try again.")
                    return@launch
                }
                val bareTaskClaimsToday = transactions.count { tx ->
                    tx.reason == REASON_DAILY_TASK && utcDateOf(tx.createdAtEpochMs) == date
                }
                val doneTasks = tasks.filter { it.isDone }
                fun isTaskClaimed(task: DailyTask): Boolean {
                    val exact = transactions.any { tx ->
                        tx.reason == "$REASON_DAILY_TASK:${task.id}:$date"
                    }
                    if (exact) return true
                    return bareTaskClaimsToday > 0 &&
                        bareTaskClaimsToday >= doneTasks.size &&
                        task.isDone
                }
                if (tasks.count { isTaskClaimed(it) } < 3) {
                    setMessage("Claim all three tasks first.")
                    return@launch
                }
                // Already claimed today (by either member — the bonus
                // is once per day per pair): say so instead of
                // calling the server again.
                val bonusClaimed = transactions.any { tx ->
                    (tx.reason == REASON_DAILY_ALL_TASKS_BONUS ||
                        tx.reason == "$REASON_DAILY_ALL_TASKS_BONUS:$date") &&
                        utcDateOf(tx.createdAtEpochMs) == date
                }
                if (bonusClaimed) {
                    setMessage("Reward already claimed.")
                    return@launch
                }
                val result = heartsRepository.claimAllTasksBonus(profile.id, pair.id, date)
                result.onSuccess {
                    setMessage(
                        "All-tasks bonus claimed: +$ALL_TASKS_BONUS_HEARTS hearts " +
                            "and +$ALL_TASKS_BONUS_XP XP.",
                    )
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Reward already claimed.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not claim the bonus.")
            }
        }
    }

    /**
     * Restores a broken streak from the missed day. Eligibility and price
     * come from [StreakRestoreEngine]; [HeartsRepository.recordRestore]
     * is the single paid step — it charges the hearts and records the
     * restore atomically (online: the server's restore_streak function;
     * offline: the local repository charges first, then records). The
     * local streak is only restored after that succeeds, so a failed
     * charge never restores a streak.
     *
     * The restore brings back the PREVIOUS streak length: the length
     * the streak had before the missed day ([StreakInfo.lastStreakDays])
     * is passed as the previous length to both the paid record and the
     * local restore, so playing the next day continues from that
     * length instead of restarting at 1.
     */
    fun restoreStreak() {
        viewModelScope.launch {
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    setMessage("No profile yet.")
                    return@launch
                }
                val (profile, pair, _) = identity
                if (pair == null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                if (pair.archivedAtEpochMs != null) {
                    setMessage(noPairMessage(pair))
                    return@launch
                }
                // A streak/daily day is a UTC calendar date (Phase 4
                // date rule).
                val today = DateUtils.todayString()
                val streak = streakRepository.streak(pair.id).getOrElse {
                    setMessage("Couldn't load your streak. Check your connection and try again.")
                    return@launch
                }
                // Nothing to bring back when there was no streak before
                // the missed day.
                val previousDays = streak.lastStreakDays
                if (previousDays <= 0) {
                    setMessage("No streak to restore.")
                    return@launch
                }
                val restoresUsed = heartsRepository.restoresThisMonth(
                    pair.id,
                    StreakRestoreEngine.monthKey(today),
                ).getOrElse {
                    // Pricing depends on the real monthly count; a
                    // failed read must not price it as the first
                    // restore.
                    setMessage("Couldn't load your streak restores. Check your connection and try again.")
                    return@launch
                }.size
                val check = StreakRestoreEngine.eligibility(
                    streak.lastPlayedDate,
                    today,
                    streak.currentDays,
                    restoresUsed,
                )
                if (!check.eligible) {
                    setMessage(check.reason ?: "Your streak cannot be restored.")
                    return@launch
                }
                val cost = check.cost ?: StreakRestoreEngine.costForRestore(restoresUsed)
                if (cost == null) {
                    setMessage("No streak restore left this month.")
                    return@launch
                }
                val lastPlayed = streak.lastPlayedDate
                if (lastPlayed == null) {
                    setMessage("No streak to restore.")
                    return@launch
                }
                val missedDate = StreakRestoreEngine.restoredDate(lastPlayed, today)
                if (missedDate == null) {
                    setMessage("No streak to restore.")
                    return@launch
                }
                // The single paid step: charge + record atomically.
                // Only after it succeeds is the local streak restored,
                // so a failed charge (not enough hearts, monthly limit
                // reached, already restored) never restores a streak.
                // The previous length is the streak length before the
                // missed day, so the restore brings that length back.
                val restoreResult = heartsRepository.recordRestore(
                    StreakRestoreRecord(
                        id = UUID.randomUUID().toString(),
                        pairId = pair.id,
                        profileId = profile.id,
                        restoredDate = missedDate,
                        previousStreakDays = previousDays,
                        cost = cost,
                        monthKey = StreakRestoreEngine.monthKey(today),
                        createdAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                if (restoreResult.isFailure) {
                    val error = restoreResult.exceptionOrNull()
                    setMessage(error?.message?.takeIf { it.isNotBlank() } ?: "Not enough hearts.")
                    return@launch
                }
                streakRepository.restoreStreak(pair.id, missedDate, previousDays)
                setMessage("Streak restored from $missedDate.")
                refresh()
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not restore the streak.")
            }
        }
    }

    /** UTC calendar date (yyyy-MM-dd) of a ledger timestamp, or "" when unset. */
    private fun utcDateOf(epochMs: Long): String {
        if (epochMs <= 0L) return ""
        return Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()
    }

    private suspend fun sendChatMessage(pairId: String, senderId: String, text: String) {
        runCatching {
            chatRepository.sendMessage(
                ChatMessage(
                    id = UUID.randomUUID().toString(),
                    pairId = pairId,
                    senderId = senderId,
                    text = text,
                    reaction = null,
                    sentAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }
}
