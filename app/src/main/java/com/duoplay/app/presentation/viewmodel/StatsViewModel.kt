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
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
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
            _state.update { it.copy(loading = true) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val headToHead = matchRepository.headToHead(pairId)
            val perGame = matchRepository.perGameStats(pairId)
            val recent = matchRepository.recentMatches(pairId, 10)
            val profile = authRepository.currentProfile()
            val names = resolvePlayerNames(profile, pair)
            _state.update {
                it.copy(
                    loading = false,
                    headToHead = headToHead,
                    perGame = perGame,
                    recent = recent,
                    achievements = buildAchievements(pair, profile, headToHead, perGame),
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
     * treats/dares from the pair's request lists. Each extra load is
     * guarded so a failing one degrades to "no progress yet" instead
     * of breaking the whole stats screen (the streak repository
     * throws when Supabase is configured but unreachable).
     */
    private suspend fun buildAchievements(
        pair: Pair?,
        profile: Profile?,
        headToHead: HeadToHeadStats,
        perGame: Map<GameType, GameStats>,
    ): List<Achievements.Achievement> {
        val quizWins = (perGame[GameType.QUIZ_DUEL]?.winsOne ?: 0) +
            (perGame[GameType.QUIZ_DUEL]?.winsTwo ?: 0)
        // A streak is a live-pair concern (same rule as HomeViewModel):
        // an archived pair keeps its match history but no live streak.
        val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
        val longestStreakDays = activePair?.let {
            runCatching { streakRepository.streak(it.id) }.getOrNull()
        }?.longestDays ?: 0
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
            runCatching {
                heartsRepository.transactions(
                    profileId,
                    Achievements.TRANSACTION_HISTORY_LIMIT,
                )
            }.getOrDefault(emptyList())
        }
        val heartsEarned = transactions.filter { it.amount > 0 }.sumOf { it.amount }
        val dailyTasksClaimed = transactions.count { it.reason == REASON_DAILY_TASK }
        val dailyChallengesClaimed =
            transactions.count { it.reason == REASON_DAILY_CHALLENGE }
        val treats = pair?.let {
            runCatching { heartsRepository.treats(it.id) }.getOrDefault(emptyList())
        } ?: emptyList()
        val dares = pair?.let {
            runCatching { heartsRepository.dares(it.id) }.getOrDefault(emptyList())
        } ?: emptyList()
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
        )
    }
}
