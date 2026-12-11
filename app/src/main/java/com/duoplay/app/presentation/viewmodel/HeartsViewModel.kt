package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.StreakRestoreEngine
import com.duoplay.app.domain.engine.TreatCatalog
import com.duoplay.app.domain.model.ChatMessage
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
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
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
 * Streak restore honesty note: when a streak breaks, the length of the
 * broken streak is not retained anywhere, so a restore continues the streak
 * from the missed day with a fresh count of 1 (playing the next day makes
 * it 2). The restore card text says exactly that; the restored count is
 * never presented as the old streak length.
 */
@HiltViewModel
class HeartsViewModel @Inject constructor(
    private val heartsRepository: HeartsRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val streakRepository: StreakRepository,
    private val chatRepository: ChatRepository,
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

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val identity = loadIdentity()
                if (identity == null) {
                    _state.update { it.copy(loading = false, myId = "", pairId = null, partnerId = "", pair = null) }
                    return@launch
                }
                val (profile, pair, partnerId) = identity
                val pairId = pair?.id
                val balance = heartsRepository.balance(profile.id)
                val transactions = heartsRepository.transactions(profile.id)
                val owned = heartsRepository.ownedThemes(profile.id)
                val equipped = heartsRepository.equippedTheme(profile.id)
                val treats = if (pairId != null) heartsRepository.treats(pairId) else emptyList()
                val dares = if (pairId != null) heartsRepository.dares(pairId) else emptyList()
                val restoresUsed = if (pairId != null) {
                    heartsRepository.restoresThisMonth(pairId, StreakRestoreEngine.monthKey(LocalDate.now().toString())).size
                } else {
                    0
                }
                _state.update {
                    it.copy(
                        loading = false,
                        balance = balance,
                        transactions = transactions,
                        ownedThemes = owned,
                        equippedTheme = equipped,
                        treats = treats,
                        dares = dares,
                        restoresUsed = restoresUsed,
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
                    setMessage("Pair with your partner first.")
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
                    setMessage("Pair with your partner first.")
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
                // On COMPLETED the repository awards 10 hearts to the recipient.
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

    /** Claims the daily-challenge reward (15 hearts) for [date] (yyyy-MM-dd). */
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
                    setMessage("Pair with your partner first.")
                    return@launch
                }
                val result = heartsRepository.claimDaily(profile.id, pair.id, date, "challenge")
                result.onSuccess {
                    setMessage("Challenge reward claimed: ${HeartsEngine.DAILY_CHALLENGE} hearts.")
                    refresh()
                }.onFailure { error ->
                    setMessage(error.message?.takeIf { it.isNotBlank() } ?: "Reward already claimed.")
                }
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not claim the reward.")
            }
        }
    }

    /** Claims a daily-task reward (5 hearts) for [taskId] on [date] (yyyy-MM-dd). */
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
                    setMessage("Pair with your partner first.")
                    return@launch
                }
                val result = heartsRepository.claimDaily(profile.id, pair.id, date, "task:$taskId")
                result.onSuccess {
                    setMessage("Task reward claimed: ${HeartsEngine.DAILY_TASK} hearts.")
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
     * Restores a broken streak from the missed day. Eligibility and price
     * come from [StreakRestoreEngine]; the spend is recorded first, then the
     * streak is restored to a fresh count of 1 from the missed day (the
     * broken streak length is not retained anywhere, so it is never
     * presented as restored), and the restore is recorded.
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
                    setMessage("Pair with your partner first.")
                    return@launch
                }
                val today = LocalDate.now().toString()
                val streak = streakRepository.streak(pair.id)
                val restoresUsed = heartsRepository.restoresThisMonth(
                    pair.id,
                    StreakRestoreEngine.monthKey(today),
                ).size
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
                val spendResult = heartsRepository.spend(profile.id, pair.id, cost, "streak_restore")
                if (spendResult.isFailure) {
                    val error = spendResult.exceptionOrNull()
                    setMessage(error?.message?.takeIf { it.isNotBlank() } ?: "Not enough hearts.")
                    return@launch
                }
                streakRepository.restoreStreak(pair.id, missedDate, 1)
                heartsRepository.recordRestore(
                    StreakRestoreRecord(
                        id = UUID.randomUUID().toString(),
                        pairId = pair.id,
                        profileId = profile.id,
                        restoredDate = missedDate,
                        previousStreakDays = 1,
                        cost = cost,
                        monthKey = StreakRestoreEngine.monthKey(today),
                        createdAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                setMessage("Streak restored from $missedDate.")
                refresh()
            } catch (e: Exception) {
                setMessage(e.message ?: "Could not restore the streak.")
            }
        }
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
