package com.duoplay.app.domain.repository

import com.duoplay.app.domain.model.AuthSessionState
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

    /**
     * The saved session, as a stream. Emits [AuthSessionState.Loading]
     * first, then [AuthSessionState.SignedIn] or
     * [AuthSessionState.SignedOut] once the saved session has finished
     * loading, and again whenever the session changes (sign-in,
     * sign-up, sign-out, expiry). The app waits for the first
     * non-[AuthSessionState.Loading] value before choosing the start
     * destination.
     */
    val sessionState: Flow<AuthSessionState>

    suspend fun signInWithEmail(email: String, password: String): Result<Profile>

    /**
     * Creates the account. When the project requires email
     * confirmation and the address is not confirmed yet, the Result
     * fails with
     * [com.duoplay.app.domain.model.EmailConfirmationRequired] — the
     * account exists, there is just no session yet. That failure is a
     * "check your email" state, not an error.
     */
    suspend fun signUpWithEmail(email: String, password: String, displayName: String): Result<Profile>

    /**
     * Creates the profile when none exists yet, or updates the display
     * name of the existing profile. Onboarding calls this so the app
     * always has a real profile id and name from the start — including
     * in offline mode, where there is no server account to create one
     * from. The local implementation creates a uuid profile (or
     * renames the stored one) in PreferencesStore; the Supabase
     * implementation creates or updates the profiles row for the
     * signed-in user (and fails when there is no session yet).
     */
    suspend fun ensureProfile(displayName: String): Result<Profile>

    /** Sends a password-reset email. Succeeds even when no account exists for the address. */
    suspend fun resetPassword(email: String): Result<Unit>

    /** Resends the sign-up confirmation email for an unconfirmed account. */
    suspend fun resendConfirmation(email: String): Result<Unit>

    /**
     * Deletes the account permanently (Phase 7). Online: the server
     * function `delete_my_account` removes the caller's rows from
     * every table (profiles, hearts, themes, treats, dares, restores,
     * notes, messages, streaks, moves) and then deletes the auth
     * user; see supabase/migration_phase5.sql. The pair itself is
     * kept when a partner remains (the partner becomes player one,
     * so shared match history survives) and deleted only when the
     * caller was the sole member. Offline: clears the local profile,
     * pairing and Room cache on this device. Callers sign the user
     * out after this succeeds.
     */
    suspend fun deleteAccount(): Result<Unit>

    suspend fun signOut()
    fun isConfigured(): Boolean
}

interface PairingRepository {
    suspend fun myPair(): Pair?
    suspend fun createInviteCode(): Result<String>
    suspend fun joinWithCode(code: String): Result<Pair>
    suspend fun unpair(): Result<Unit>
    fun generateInviteCode(random: kotlin.random.Random = kotlin.random.Random.Default): String

    /**
     * Live stream of the caller's pair, for the inviter's screen: emits
     * the current pair first, then again whenever it changes — so the
     * inviter learns the moment the partner joins, with no manual pull.
     * The Supabase implementation subscribes to Realtime updates on
     * public.pairs (see supabase/migration_phase2.sql) and re-reads
     * [myPair] on each one; the local implementation emits the stored
     * pair once (offline the partner is added on this same phone, so
     * the ViewModel already knows from the addLocalPartner result).
     * Emits nothing when Supabase is unconfigured. The collector
     * cancels the subscription when its scope ends.
     */
    fun observeMyPair(): Flow<Pair?>

    /**
     * Adds the second player BY NAME on this same phone (offline mode
     * only): creates a local pair whose player two is a stable
     * generated uuid with [displayName], stored in PreferencesStore.
     * This replaces the old offline invite-code flow (create a code on
     * this device, type it back on the same device), which no longer
     * exists offline. The Supabase implementation fails: online, the
     * partner is a real account that joins with an invite code.
     * Fails when there is no signed-in profile yet, when the name is
     * blank, or when a local partner is already stored (unpair first).
     */
    suspend fun addLocalPartner(displayName: String): Result<Pair>
}

interface MatchRepository {
    suspend fun recordMatch(record: MatchRecord): Result<Unit>

    /**
     * Writes the finished result into the matches row with [record.id]:
     * winner, scores and played time — and flips the row's status to
     * 'finished' (Phase 2), so the game counts in stats and history.
     * The status flip goes through the server function end_match,
     * which only transitions an 'active' row: a result recorded twice
     * (both devices finishing the same game) does not re-finish the
     * row, and a result for a match already abandoned stays out of
     * stats. When the row does not exist it is inserted finished, so a
     * result is never lost. [recordMatch] keeps its insert behaviour
     * for LOCAL and BOT games, which have no start row.
     */
    suspend fun updateMatchResult(record: MatchRecord): Result<Unit>

    /**
     * Finished matches only (status = 'finished'): an active match has
     * no result yet and an abandoned match never got one, so neither
     * belongs in the history shown as finished games. Newest first.
     */
    suspend fun recentMatches(pairId: String, limit: Int = 10): List<MatchRecord>
    /** Head-to-head across finished matches only (see [recentMatches]). */
    suspend fun headToHead(pairId: String): HeadToHeadStats
    /** Per-game stats across finished matches only (see [recentMatches]). */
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
     * Returns the SERVER match id for an online match — the single
     * active match for ([record.pairId], [record.gameType]) — creating
     * it when there is none. Both phones calling this for the same
     * pair+game get the SAME id back, so their moves land in one
     * match; the client-generated id in [record] is only a template
     * (pair + game) and is never used for moves, the seed, or the
     * result. The server enforces at most one active match per
     * pair+game (partial unique index), so a rematch or reconnect
     * rejoins the in-progress match instead of creating a duplicate
     * row; end the old match first (see [endOnlineMatch]) to start a
     * fresh one. The finished result is written into this same row by
     * [MatchRepository.updateMatchResult] when the game ends, so one
     * online game is one matches row.
     */
    suspend fun createOnlineMatch(record: MatchRecord): Result<String>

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
     * Ends an online match without a result: the server flips its
     * status to 'abandoned' (only from 'active' — a finished match
     * stays finished, so ending twice is a harmless no-op). The
     * finished result is written into the same matches row by
     * [MatchRepository.updateMatchResult] when the game ends; ending
     * here is what a rematch does to the old match before creating
     * the new one. Always succeeds for the local implementation.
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

    /**
     * Live stream of messages for [pairId]. Emits the stored messages
     * first (oldest first), then each new message as it arrives, never
     * emitting the same id twice. The collector cancels the
     * subscription when its scope ends; a subscribe or collect failure
     * propagates to the collector instead of being swallowed. Emits
     * nothing when Supabase is unconfigured (or, for the local
     * implementation, only messages sent through this repository on
     * this device).
     */
    fun observeMessages(pairId: String): Flow<ChatMessage>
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

    /**
     * Awards hearts for a finished match ([matchId] set) or a streak
     * milestone ([matchId] null and [reason] "streak_7" / "streak_30").
     * Online the Supabase implementation calls the server functions
     * (award_match_hearts / award_milestone), which compute the amount
     * from the stored match row and pay each player at most once per
     * match; the [amount] argument is ignored online. Any other
     * match-less award fails online. Offline the local implementation
     * credits [amount] as given.
     */
    suspend fun award(profileId: String, pairId: String, amount: Int, reason: String, matchId: String? = null): Result<Int>

    /**
     * Spends [amount] hearts from the caller's own balance. Online
     * this calls the spend_hearts server function; the balance is
     * checked and updated server-side in one transaction.
     */
    suspend fun spend(profileId: String, pairId: String, amount: Int, reason: String): Result<Int>

    /**
     * Claims a daily hearts reward once per (profile, date, kind).
     * kind "challenge" awards 15 hearts, "task:<id>" awards 5 hearts.
     * Fails when the same kind was already claimed on that date.
     * Online this calls the claim_daily server function.
     */
    suspend fun claimDaily(profileId: String, pairId: String, date: String, kind: String): Result<Int>

    suspend fun ownedThemes(profileId: String): Set<String>
    suspend fun equippedTheme(profileId: String): String

    /**
     * Buys a theme at the documented price. Online this calls the
     * buy_theme server function, which enforces the price list
     * server-side and records ownership atomically with the charge.
     * Buying also equips the theme on this device.
     */
    suspend fun buyTheme(profileId: String, pairId: String, themeId: String): Result<String>
    suspend fun equipTheme(profileId: String, themeId: String): Result<Unit>

    /**
     * Sends a treat request to the partner. Online this calls the
     * request_treat server function, which charges the sender and
     * creates the request in one transaction at the server-validated
     * price; the row id is server-generated.
     */
    suspend fun requestTreat(treat: TreatRequest): Result<Unit>
    suspend fun treats(pairId: String): List<TreatRequest>

    /**
     * Changes a treat's status. Only the recipient may do this, and
     * only along REQUESTED -> ACCEPTED / DECLINED and
     * ACCEPTED -> DONE / DECLINED. Online this calls the respond_treat
     * server function.
     */
    suspend fun updateTreatStatus(id: String, status: TreatStatus): Result<Unit>

    /**
     * Sends a dare to the partner (20 hearts, not refunded if
     * declined). Online this calls the send_dare server function,
     * which charges the sender and creates the dare in one
     * transaction; the row id is server-generated.
     */
    suspend fun sendDare(dare: DareRequest): Result<Unit>
    suspend fun dares(pairId: String): List<DareRequest>

    /**
     * Changes a dare's status. Only the recipient may do this, and
     * only along SENT -> ACCEPTED / DECLINED and
     * ACCEPTED -> COMPLETED / DECLINED. Completing a dare pays the
     * recipient 10 hearts — online that happens server-side in the
     * respond_dare function, in the same transaction as the status
     * change, so it can never pay twice.
     */
    suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit>

    suspend fun restoresThisMonth(pairId: String, monthKey: String): List<StreakRestoreRecord>

    /**
     * The single paid step of a streak restore: charge the hearts
     * ([record.cost]) AND record the restore. Online this calls the
     * restore_streak server function, which re-checks the monthly
     * count (max 2) and the price (50 first, 100 second) server-side
     * and rejects a repeat restore of the same missed day. Offline
     * the local implementation charges first, then records. The
     * caller must only restore the local streak after this succeeds.
     */
    suspend fun recordRestore(record: StreakRestoreRecord): Result<Unit>
}
