package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.resolvePlayerNames
import com.duoplay.app.domain.model.Achievements
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.TreatStatus
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StatsUiState(
    val loading: Boolean = true,
    val headToHead: HeadToHeadStats? = null,
    val perGame: Map<GameType, GameStats> = emptyMap(),
    val recent: List<MatchRecord> = emptyList(),
    /** All 24 achievements, evaluated from real recorded stats (see [Achievements]). */
    val achievements: List<Achievements.Achievement> = emptyList(),
    val pairId: String? = null,
    val pair: Pair? = null,
    /**
     * True when any stats read failed (Phase 2 item 12): numbers on
     * screen may be stale or understated, so the screen shows
     * "Couldn't load — Retry" instead of presenting them as real.
     * Retry is [StatsViewModel.refresh].
     */
    val loadError: Boolean = false,
    /** Display names for the two slots (see resolvePlayerNames). */
    val playerOneName: String = "Player One",
    val playerTwoName: String = "Player Two",
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val streakRepository: StreakRepository,
    private val heartsRepository: HeartsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(StatsUiState())
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = false) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            // Online with no pair there is no history to read (the
            // placeholder id would fail the Result reads); offline
            // the "local" bucket reads as before. An archived pair's
            // real id still loads its history.
            val canReadHistory = pair != null || !authRepository.isConfigured()
            val headToHeadResult = if (canReadHistory) {
                matchRepository.headToHead(pairId)
            } else {
                Result.success(HeadToHeadStats())
            }
            val perGameResult = if (canReadHistory) {
                matchRepository.perGameStats(pairId)
            } else {
                Result.success(emptyMap())
            }
            val recentResult = if (canReadHistory) {
                matchRepository.recentMatches(pairId, 10)
            } else {
                Result.success(emptyList())
            }
            val previous = _state.value
            val headToHead = headToHeadResult.getOrElse { previous.headToHead ?: HeadToHeadStats() }
            val perGame = perGameResult.getOrElse { previous.perGame }
            val recent = recentResult.getOrElse { previous.recent }
            val profile = authRepository.currentProfile()
            val names = resolvePlayerNames(profile, pair)
            val (achievements, achievementsLoadFailed) =
                buildAchievements(pair, profile, headToHead, perGame)
            _state.update {
                it.copy(
                    loading = false,
                    headToHead = headToHead,
                    perGame = perGame,
                    recent = recent,
                    achievements = achievements,
                    loadError = headToHeadResult.isFailure ||
                        perGameResult.isFailure ||
                        recentResult.isFailure ||
                        achievementsLoadFailed,
                    pairId = pairId,
                    pair = pair,
                    playerOneName = names.playerOne,
                    playerTwoName = names.playerTwo,
                )
            }
        }
    }

    /**
     * Achievements are derived only from real recorded data. Match and
     * per-game numbers come from [headToHead]/[perGame]; the streak
     * from [StreakRepository] (longest streak, so an unlocked streak
     * achievement never re-locks); hearts earned and daily
     * claim counts from both pair members' [HeartTransaction] rows;
     * treats/dares from the pair's request lists. A failing extra
     * load degrades that input to "no progress yet" so the screen
     * still renders, but it is reported in the second return value:
     * achievements may be understated, so the screen shows
     * "Couldn't load — Retry" (Phase 2 item 12) instead of
     * presenting them as exact.
     */
    private suspend fun buildAchievements(
        pair: Pair?,
        profile: Profile?,
        headToHead: HeadToHeadStats,
        perGame: Map<GameType, GameStats>,
    ): kotlin.Pair<List<Achievements.Achievement>, Boolean> {
        var loadFailed = false
        val quizWins = (perGame[GameType.QUIZ_DUEL]?.winsOne ?: 0) +
            (perGame[GameType.QUIZ_DUEL]?.winsTwo ?: 0)
        // A streak is a live-pair concern (same rule as HomeViewModel):
        // an archived pair keeps its match history but no live streak.
        val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
        val streakResult = activePair?.let { streakRepository.streak(it.id) }
        if (streakResult?.isFailure == true) loadFailed = true
        val longestStreakDays = streakResult?.getOrNull()?.longestDays ?: 0
        // Hearts stats are pair totals: both members' transactions.
        // Unpaired, only the current profile has any (the pair's
        // player ids are the source when paired, so the partner's rows
        // count even when the partner plays on the other phone).
        val profileIds = if (pair != null) {
            listOf(pair.playerOneId, pair.playerTwoId)
                .filter { it.isNotBlank() }.distinct()
        } else {
            listOfNotNull(profile?.id)
        }
        val transactions = profileIds.flatMap { profileId ->
            val result = heartsRepository.transactions(
                profileId,
                Achievements.TRANSACTION_HISTORY_LIMIT,
            )
            if (result.isFailure) loadFailed = true
            result.getOrDefault(emptyList())
        }
        val heartsEarned = transactions.filter { it.amount > 0 }.sumOf { it.amount }
        // Server ledger reasons carry id/date suffixes
        // ("daily_task:<id>:<date>"); bare-reason matching counted 0
        // online. Achievements owns the reason shapes.
        val reasons = transactions.map { it.reason }
        val dailyTasksClaimed = Achievements.countDailyTaskClaims(reasons)
        val dailyChallengesClaimed = Achievements.countDailyChallengeClaims(reasons)
        val treatsResult = pair?.let { heartsRepository.treats(it.id) }
        if (treatsResult?.isFailure == true) loadFailed = true
        val treats = treatsResult?.getOrDefault(emptyList()) ?: emptyList()
        val daresResult = pair?.let { heartsRepository.dares(it.id) }
        if (daresResult?.isFailure == true) loadFailed = true
        val dares = daresResult?.getOrDefault(emptyList()) ?: emptyList()
        return Achievements.evaluate(
            Achievements.Stats(
                totalGames = headToHead.totalGames,
                winsOne = headToHead.winsOne,
                winsTwo = headToHead.winsTwo,
                draws = headToHead.draws,
                quizWins = quizWins,
                distinctGames = perGame.keys.size,
                longestStreakDays = longestStreakDays,
                heartsEarned = heartsEarned,
                dailyTasksClaimed = dailyTasksClaimed,
                dailyChallengesClaimed = dailyChallengesClaimed,
                treatsCompleted = treats.count { it.status == TreatStatus.DONE },
                daresCompleted = dares.count { it.status == DareStatus.COMPLETED },
            ),
        ) to loadFailed
    }
}
