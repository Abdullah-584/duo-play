package com.duoplay.app.domain.repository

import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.StreakInfo
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    suspend fun currentProfile(): Profile?
    suspend fun signInWithEmail(email: String, password: String): Result<Profile>
    suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<Profile>
    suspend fun signInWithGoogle(idToken: String): Result<Profile>
    suspend fun signOut()
    fun isConfigured(): Boolean
}

interface PairingRepository {
    suspend fun myPair(): Pair?
    suspend fun createInviteCode(): Result<String>
    suspend fun joinWithCode(code: String): Result<Pair>
    suspend fun unpair(): Result<Unit>
    fun generateInviteCode(random: kotlin.random.Random = kotlin.random.Random.Default): String
}

interface MatchRepository {
    suspend fun recordMatch(record: MatchRecord): Result<Unit>

    /**
     * Writes the finished result into the matches row with [record.id]:
     * winner, scores and played time. When the row already exists (the
     * start row [LiveMatchRepository.createOnlineMatch] inserted for an
     * online game) it is updated in place, so one online game is one
     * row; when it does not exist the row is inserted, so a result is
     * never lost. [recordMatch] keeps its insert behaviour for LOCAL
     * and BOT games, which have no start row.
     */
    suspend fun updateMatchResult(record: MatchRecord): Result<Unit>

    suspend fun recentMatches(pairId: String, limit: Int = 10): List<MatchRecord>
    suspend fun headToHead(pairId: String): HeadToHeadStats
    suspend fun perGameStats(pairId: String): Map<GameType, GameStats>
}

/**
 * Live online play: exchanges one match's moves between two devices.
 *
 * The transport never interprets [LiveMove.moveJson]; each game defines
 * its own payload shape. Moves are ordered by [LiveMove.sequence] and
 * the receiving side enforces that order with OnlineMatchSync, so a move
 * that arrives early is held, never applied out of order, and a move
 * that arrives twice is applied once. Implementations never crash when
 * Supabase is unconfigured: writes fail with [Result.failure] and reads
 * return empty results.
 */
interface LiveMatchRepository {
    /**
     * Inserts the matches row for an online match, so the moves that
     * follow have a foreign-key target. Idempotent for the same match
     * id: a second call with the same id is a no-op success, so a
     * rematch or a reconnect cannot create a duplicate row. The
     * finished result is written into this same row by
     * [MatchRepository.updateMatchResult] when the game ends, so one
     * online game is one matches row.
     */
    suspend fun createOnlineMatch(record: MatchRecord): Result<Unit>

    /** Stores one move. The caller assigns [LiveMove.sequence]. */
    suspend fun sendMove(move: LiveMove): Result<Unit>

    /** All moves stored for [matchId], oldest sequence first. */
    suspend fun movesFor(matchId: String): List<LiveMove>

    /**
     * Live stream of moves for [matchId]. Emits the stored moves first,
     * then each new move as it arrives. Emits nothing when Supabase is
     * unconfigured (or, for the local implementation, only moves sent
     * through this repository on this device).
     */
    fun observeMoves(matchId: String): Flow<LiveMove>

    /**
     * Ends an online match. Best-effort only: the matches table has no
     * status column, so there is nothing to update server-side; the
     * finished result is written into the same matches row by
     * [MatchRepository.updateMatchResult].
     * Always succeeds for the local implementation.
     */
    suspend fun endOnlineMatch(matchId: String): Result<Unit>
}

interface NotesRepository {
    suspend fun notes(pairId: String): List<Note>
    suspend fun saveNote(note: Note): Result<Unit>
    suspend fun deleteNote(id: String): Result<Unit>
    suspend fun togglePin(id: String): Result<Unit>
}

interface ChatRepository {
    suspend fun messages(pairId: String, limit: Int = 50): List<ChatMessage>
    suspend fun sendMessage(message: ChatMessage): Result<Unit>
}

interface StreakRepository {
    suspend fun streak(pairId: String): StreakInfo
    suspend fun recordPlayedToday(pairId: String, today: String): StreakInfo

    /**
     * Restores a streak after a missed day (paid restore). Sets the last
     * played date to [missedDate] and the current streak back to
     * [previousDays], keeping the longest streak at the max of the two.
     */
    suspend fun restoreStreak(pairId: String, missedDate: String, previousDays: Int): StreakInfo
}

interface DailyRepository {
    suspend fun todayChallenge(date: String): DailyChallenge
    suspend fun todayTasks(date: String): List<DailyTask>
    suspend fun updateProgress(id: String, progress: Int): Result<Unit>
}

interface HeartsRepository {
    suspend fun balance(profileId: String): Int
    suspend fun transactions(profileId: String, limit: Int = 50): List<HeartTransaction>
    suspend fun award(profileId: String, pairId: String, amount: Int, reason: String, matchId: String? = null): Result<Int>
    suspend fun spend(profileId: String, pairId: String, amount: Int, reason: String): Result<Int>

    /**
     * Claims a daily hearts reward once per (profile, date, kind).
     * kind "challenge" awards 15 hearts, "task:<id>" awards 5 hearts.
     * Fails when the same kind was already claimed on that date.
     */
    suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int>

    suspend fun ownedThemes(profileId: String): Set<String>
    suspend fun equippedTheme(profileId: String): String
    suspend fun buyTheme(profileId: String, pairId: String, themeId: String): Result<String>
    suspend fun equipTheme(profileId: String, themeId: String): Result<Unit>

    suspend fun requestTreat(treat: TreatRequest): Result<Unit>
    suspend fun treats(pairId: String): List<TreatRequest>
    suspend fun updateTreatStatus(id: String, status: TreatStatus): Result<Unit>

    suspend fun sendDare(dare: DareRequest): Result<Unit>
    suspend fun dares(pairId: String): List<DareRequest>
    suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit>

    suspend fun restoresThisMonth(pairId: String, monthKey: String): List<StreakRestoreRecord>
    suspend fun recordRestore(record: StreakRestoreRecord): Result<Unit>
}
