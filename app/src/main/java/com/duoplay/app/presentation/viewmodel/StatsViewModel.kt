package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Milestone(
    val title: String,
    val description: String,
    val achieved: Boolean,
)

data class StatsUiState(
    val loading: Boolean = true,
    val headToHead: HeadToHeadStats? = null,
    val perGame: Map<GameType, GameStats> = emptyMap(),
    val recent: List<MatchRecord> = emptyList(),
    val milestones: List<Milestone> = emptyList(),
    val pairId: String? = null,
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val pairingRepository: PairingRepository,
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
            _state.update {
                it.copy(
                    loading = false,
                    headToHead = headToHead,
                    perGame = perGame,
                    recent = recent,
                    milestones = buildMilestones(headToHead, perGame),
                    pairId = pairId,
                )
            }
        }
    }

    /** Milestones are derived only from real recorded match data. */
    private fun buildMilestones(
        headToHead: HeadToHeadStats,
        perGame: Map<GameType, GameStats>,
    ): List<Milestone> {
        val totalWins = headToHead.winsOne + headToHead.winsTwo
        val quizWins = (perGame[GameType.QUIZ_DUEL]?.winsOne ?: 0) +
            (perGame[GameType.QUIZ_DUEL]?.winsTwo ?: 0)
        val gamesPlayed = perGame.keys.size
        return listOf(
            Milestone(
                title = "First game played",
                description = "Finish your first DuoPlay match together.",
                achieved = headToHead.totalGames >= 1,
            ),
            Milestone(
                title = "10 games played",
                description = "Finish 10 matches together.",
                achieved = headToHead.totalGames >= 10,
            ),
            Milestone(
                title = "50 games played",
                description = "Finish 50 matches together.",
                achieved = headToHead.totalGames >= 50,
            ),
            Milestone(
                title = "5 wins in a row by one player",
                description = "One player reaches 5 total wins.",
                achieved = maxOf(headToHead.winsOne, headToHead.winsTwo) >= 5,
            ),
            Milestone(
                title = "Quiz champions",
                description = "Win 3 Quiz Duel matches between you.",
                achieved = quizWins >= 3,
            ),
            Milestone(
                title = "Tried every game",
                description = "Play all 16 games at least once.",
                achieved = gamesPlayed >= 16,
            ),
            Milestone(
                title = "Evenly matched",
                description = "Play 10 games with at least 3 wins each.",
                achieved = headToHead.totalGames >= 10 &&
                    headToHead.winsOne >= 3 && headToHead.winsTwo >= 3,
            ),
        )
    }
}
