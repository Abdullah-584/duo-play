package com.duoplay.app.domain.repository

import com.duoplay.app.domain.model.ActiveMatchInvite
import com.duoplay.app.domain.model.AllTasksBonusResult
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.FinishResult
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.model.OnlineMatchInfo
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
     * Live stream of whether the partner of [pairId] is currently
     * online, from real presence data — never a guess.
     *
     * The Supabase implementation joins a per-pair Realtime presence
     * channel ("duoplay-presence-<pairId>"), tracks this device's own
     * presence on it, and reports true only while the partner's user
     * id is in the channel's presence list (see
     * supabase-kt 3.8.0 `RealtimeChannel.presenceDataFlow` /
     * `track`). It emits false first (no presence data yet), then
     * the live value on every join/leave; it emits nothing when
     * Supabase is unconfigured, when [pairId] is a placeholder, or
     * when the pair has no second player yet. The collector cancels
     * the subscription (untrack + unsubscribe) when its scope ends.
     * The local implementation emits false once: offline the partner
     * shares this phone, so there is no remote presence to report.
     */
    fun observePartnerOnline(pairId: String): Flow<Boolean>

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
     *
     * Result read (Phase 2 item 12): a failed read is
     * [Result.failure], never an empty history — the UI shows
     * "Couldn't load — Retry" instead of pretending no games were
     * played. The Supabase implementation also fails on a placeholder
     * pair id; callers gate on pairing (unpaired online there is no
     * history to read). The local implementation always succeeds.
     */
    suspend fun recentMatches(pairId: String, limit: Int = 10): Result<List<MatchRecord>>
    /** Head-to-head across finished matches only (see [recentMatches]). Result read, as above. */
    suspend fun headToHead(pairId: String): Result<HeadToHeadStats>
    /** Per-game stats across finished matches only (see [recentMatches]). Result read, as above. */
    suspend fun perGameStats(pairId: String): Result<Map<GameType, GameStats>>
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
 *
 * Phase 2 realtime reliability (migration_phase7): match creation
 * reports whether an in-progress match was resumed, moves are written
 * only through the submit_move server function (idempotent by move id —
 * a duplicate is success), finishing is idempotent on both phones, and
 * the stream decodes realtime payloads directly with range backfill on
 * gaps instead of re-reading the whole match on every insert.
 */
interface LiveMatchRepository {
    /**
     * Returns the SERVER match for an online game — the single active
     * match for ([record.pairId], [record.gameType]) — creating it when
     * there is none. Both phones calling this for the same pair+game get
     * the SAME match id back, so their moves land in one match; the
     * client-generated id in [record] is only a template (pair + game)
     * and is never used for moves, the seed, or the result. The server
     * enforces at most one active match per pair+game (partial unique
     * index), so a rematch or reconnect rejoins the in-progress match
     * instead of creating a duplicate row — [OnlineMatchInfo.resumed]
     * and [OnlineMatchInfo.moveCount] say so, and the caller offers
     * resume vs start-new. An active match idle for over 6 hours is
     * abandoned server-side and a fresh one created (resumed=false).
     * The finished result is written into this same row by
     * [finishOnlineMatch] when the game ends, so one online game is one
     * matches row.
     */
    suspend fun createOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo>

    /**
     * Abandons the current active match for ([record.pairId],
     * [record.gameType]) if any and creates a fresh one
     * (resumed=false, moveCount=0). This is the "Start new" half of the
     * resume offer and the unfinished-rematch path — leaving a game no
     * longer abandons the match for the partner.
     */
    suspend fun startNewOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo>

    /**
     * Records the finished result into the match row, idempotently:
     * BOTH phones call this. The first finisher writes the result
     * ([FinishResult.alreadyFinished] = false); the second gets the
     * stored row back unchanged (alreadyFinished = true), so the first
     * result wins and neither phone can overwrite it. An abandoned
     * match that has moves still accepts the result; abandoned with no
     * moves returns unchanged with alreadyFinished = true (nothing to
     * record). [winnerId] is null for a draw.
     */
    suspend fun finishOnlineMatch(
        matchId: String,
        winnerId: String?,
        scoreOne: Int,
        scoreTwo: Int,
    ): Result<FinishResult>

    /**
     * Stores one move through submit_move. The caller assigns
     * [LiveMove.sequence]. Idempotent by move id: re-sending a move the
     * server already has (same match + player) succeeds, so the outbox
     * retry loop can never double-store. The server forces player_id to
     * the caller and refuses moves into a non-active match.
     */
    suspend fun sendMove(move: LiveMove): Result<Unit>

    /** All moves stored for [matchId], oldest sequence first. */
    suspend fun movesFor(matchId: String): List<LiveMove>

    /**
     * Moves stored for [matchId] with sequence greater than
     * [afterSequence], oldest first — the range backfill for a gap, a
     * poll, or a foreground/network return. afterSequence = -1 reads
     * the whole match (the initial load). Failures are reported, not
     * swallowed into an empty list, so the caller can show RECONNECTING
     * instead of believing the partner simply has not moved.
     */
    suspend fun movesSince(matchId: String, afterSequence: Int): Result<List<LiveMove>>

    /** The server's current epoch ms, for [com.duoplay.app.domain.engine.ServerClock]. */
    suspend fun serverTimeMs(): Result<Long>

    /**
     * Live stream of moves for [matchId]. Emits the stored moves first,
     * then each new move as it arrives, never emitting the same id
     * twice. New moves are decoded from the realtime payload itself; a
     * sequence gap or an undecodable payload triggers a [movesSince]
     * range re-read so nothing is silently lost.
     *
     * [onSubscribed] fires once the initial moves have been emitted
     * AND the channel is subscribed (and again after a reconnect's
     * catch-up) — that is the READY signal. [onDisconnected] fires
     * when a previously-subscribed channel drops or a catch-up read
     * fails — the RECONNECTING signal. Emits nothing when Supabase is
     * unconfigured (or, for the local implementation, only moves sent
     * through this repository on this device; the local implementation
     * calls [onSubscribed] after the stored moves and never
     * [onDisconnected]).
     */
    fun observeMoves(
        matchId: String,
        onSubscribed: () -> Unit = {},
        onDisconnected: () -> Unit = {},
    ): Flow<LiveMove>

    /**
     * Live stream of whether [partnerId] is present in this match's
     * presence channel ("duoplay-match-presence-<matchId>") — the
     * partner is in the game screen, not just in the app. Emits false
     * first, then the live value. The local implementation emits true:
     * on one shared phone the partner is by definition here.
     */
    fun observeMatchPresence(matchId: String, partnerId: String): Flow<Boolean>

    /**
     * Live stream of the latest partner-started match this device
     * could join: status active, last activity within 10 minutes,
     * newest first, or null when there is none. Emits the current
     * value first, then on every matches change for the pair. The
     * local implementation mirrors it from its in-memory matches.
     */
    fun observeActiveMatchInvite(pairId: String): Flow<ActiveMatchInvite?>

    /**
     * Ends an online match without a result: the server flips its
     * status to 'abandoned' (only from 'active' — a finished match
     * stays finished, so ending twice is a harmless no-op). Leaving a
     * game does NOT call this any more (that abandoned the match for
     * both players); abandonment happens via the 6-hour rule,
     * [startNewOnlineMatch], or an explicit end. Always succeeds for
     * the local implementation.
     */
    suspend fun endOnlineMatch(matchId: String): Result<Unit>
}

interface NotesRepository {
    /**
     * The pair's notes, pinned first. Result read (Phase 2 item 12):
     * failure is [Result.failure], never an empty list; the Supabase
     * implementation also fails on a placeholder pair id (callers
     * gate on pairing). The local implementation always succeeds.
     */
    suspend fun notes(pairId: String): Result<List<Note>>
    suspend fun saveNote(note: Note): Result<Unit>
    suspend fun deleteNote(id: String): Result<Unit>
    suspend fun togglePin(id: String): Result<Unit>
}

interface ChatRepository {
    /**
     * One page of chat history, oldest first within the page
     * (Phase 2 item 11). With [beforeEpochMs] null this is the latest
     * page (the [limit] most recent messages); otherwise it is the
     * [limit] most recent messages sent strictly before
     * [beforeEpochMs] — the caller pages backwards by passing the
     * oldest loaded sent time (plus the boundary millisecond, so
     * same-millisecond neighbours are re-read and deduped by id
     * instead of skipped).
     *
     * Result read (Phase 2 item 12): failure is [Result.failure],
     * never an empty page; the Supabase implementation also fails on
     * a placeholder pair id (callers gate on pairing). The local
     * implementation always succeeds.
     */
    suspend fun messagesPage(
        pairId: String,
        beforeEpochMs: Long?,
        limit: Int = 50,
    ): Result<List<ChatMessage>>

    /**
     * Stores one message. The id is client-generated; sending the
     * same id twice (retry after an ambiguous failure) is success,
     * not an error — the row is already stored exactly once.
     */
    suspend fun sendMessage(message: ChatMessage): Result<Unit>

    /**
     * Live stream of messages for [pairId]. Emits the latest page
     * first (oldest first, see [messagesPage]), then each new message
     * as it arrives — decoded from the Realtime payload, with a
     * range backfill since the last seen sent time on reconnect or
     * decode failure — never emitting the same id twice. The
     * collector cancels the subscription when its scope ends; an
     * initial-page, subscribe or collect failure propagates to the
     * collector instead of being swallowed (the UI shows
     * "Couldn't load — Retry"). Emits nothing when Supabase is
     * unconfigured or [pairId] is a placeholder (or, for the local
     * implementation, only messages sent through this repository on
     * this device).
     */
    fun observeMessages(pairId: String): Flow<ChatMessage>
}

interface StreakRepository {
    /**
     * The pair's streak. Result read (Phase 2 item 12): a failed read
     * is [Result.failure], never a zero streak; "no streak row yet"
     * is a successful empty [StreakInfo]. The Supabase implementation
     * also fails on a placeholder pair id (callers gate on pairing).
     * The local implementation always succeeds. The write methods
     * below keep returning [StreakInfo] directly and throw on
     * failure, as before — they are writes, not list reads.
     */
    suspend fun streak(pairId: String): Result<StreakInfo>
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
    /**
     * Result reads (Phase 2 item 12): [balance], [transactions],
     * [ownedThemes], [treats], [dares] and [restoresThisMonth] fail
     * with [Result.failure] on a network/RLS error — never 0 or an
     * empty list masquerading as real data — and the Supabase
     * implementation also fails on placeholder ids (callers gate on
     * pairing / sign-in). The local implementation always succeeds.
     * [equippedTheme] stays a plain read: it is device-local
     * preferences in both implementations and cannot fail.
     */
    suspend fun balance(profileId: String): Result<Int>
    suspend fun transactions(profileId: String, limit: Int = 50): Result<List<HeartTransaction>>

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

    /**
     * Result of a server-banked XP award (v1.19, Fix 2): the XP this
     * call banked for the caller, their new total XP, and their level
     * recomputed from that total on the server.
     */
    data class XpAward(
        val xpGained: Int,
        val totalXp: Int,
        val level: Int,
    )

    /**
     * Banks per-match XP for a finished match (v1.19, Fix 2). Online
     * this calls the award_match_xp server function, which pays BOTH
     * members from the stored match row (win 40 / draw 20 / loss 10 /
     * bot win 20) and returns the caller's gain; the [xp] argument is
     * the caller's expected amount (see EconomyServerRules
     * .matchXpAmount) and is ignored online. A second call for the
     * same match pays 0. Offline the local implementation banks [xp]
     * into the device XP total (see PreferencesStore xp).
     */
    suspend fun awardMatchXp(profileId: String, pairId: String, matchId: String, xp: Int): Result<XpAward>

    /**
     * Result of a daily claim that banks hearts AND XP atomically
     * (v1.19, Fix 2): the new hearts balance plus the XP this claim
     * banked, the new total XP, and the level recomputed from it.
     */
    data class DailyClaimResult(
        val heartsBalance: Int,
        val xpGained: Int,
        val totalXp: Int,
        val level: Int,
    )

    /**
     * Claims a daily reward AND its XP atomically (v1.19, Fix 2).
     * Online this calls the 4-argument claim_daily overload, which
     * banks the hearts (challenge 15, task 5) and the XP in one
     * transaction; [xp] is the engine's xpReward for the kind
     * (challenge 50-150, task 50-100, steps of 10 — the server
     * validates the range and step and rejects anything else).
     * Fails when the same kind was already claimed on that date.
     * Offline the local implementation claims the hearts as
     * [claimDaily] does and banks [xp] into the device XP total.
     */
    suspend fun claimDailyWithXp(profileId: String, pairId: String, date: String, kind: String, xp: Int): Result<DailyClaimResult>

    /**
     * Claims the all-tasks bonus for [date] (yyyy-MM-dd): +30 Hearts
     * and +50 XP, once per day per pair (Fix 3, v1.19). The caller
     * must really have claimed all three daily tasks for that date —
     * the server verifies the three task claims from its own ledger
     * before paying, and refuses a second claim for the pair on the
     * same date. Online this calls the claim_all_tasks_bonus server
     * function and returns the caller's new hearts balance and xp.
     * Offline the local implementation credits the same amounts and
     * records the claim once per day. The caller must gate on the
     * three tasks being claimed (see
     * HeartsViewModel.claimAllTasksBonus); the server re-checks.
     */
    suspend fun claimAllTasksBonus(profileId: String, pairId: String, date: String): Result<AllTasksBonusResult>

    suspend fun ownedThemes(profileId: String): Result<Set<String>>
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
    suspend fun treats(pairId: String): Result<List<TreatRequest>>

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
    suspend fun dares(pairId: String): Result<List<DareRequest>>

    /**
     * Changes a dare's status. Only the recipient may do this, and
     * only along SENT -> ACCEPTED / DECLINED and
     * ACCEPTED -> COMPLETED / DECLINED. Completing a dare pays the
     * recipient 10 hearts — online that happens server-side in the
     * respond_dare function, in the same transaction as the status
     * change, so it can never pay twice.
     */
    suspend fun updateDareStatus(id: String, status: DareStatus): Result<Unit>

    suspend fun restoresThisMonth(pairId: String, monthKey: String): Result<List<StreakRestoreRecord>>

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
