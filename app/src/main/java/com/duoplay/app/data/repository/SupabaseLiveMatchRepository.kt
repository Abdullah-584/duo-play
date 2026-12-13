package com.duoplay.app.data.repository

import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.ActiveMatchInvite
import com.duoplay.app.domain.model.FinishResult
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.OnlineMatchInfo
import com.duoplay.app.domain.repository.LiveMatchRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.presenceDataFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Supabase live moves, backed by the public.moves table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured writes fail gracefully with
 * [Result.failure] and reads return empty results instead of crashing.
 *
 * Match identity is owned by the server (Phase 2):
 * [createOnlineMatch] calls public.get_or_create_active_match through
 * PostgREST rpc (supabase-kt 3.8.0: `supabase.postgrest.rpc(name,
 * params)` with a @Serializable params value, decoded with
 * decodeSingle — the same decode shape the select calls below use),
 * so both phones get the SAME match id for one pair+game. The old
 * select-then-insert let each phone create its own row with its own
 * client UUID, so the two devices played in two different matches and
 * never saw each other's moves. [endOnlineMatch] calls public.end_match
 * to flip the match to 'abandoned' (only from 'active').
 *
 * Phase 2 realtime reliability (migration_phase7, ships with this
 * client): creation also reports resumed/moveCount, [startNewOnlineMatch]
 * abandons + recreates, [finishOnlineMatch] is the idempotent
 * finish_match both phones call, [sendMove] goes through submit_move
 * (the only moves write path — direct inserts are denied by RLS) and
 * treats the server's 'duplicate' answer as success, [movesSince] is
 * the range backfill, [serverTimeMs] feeds the ServerClock, and
 * [observeMoves] decodes the realtime payload itself, re-reading only
 * the missing range on a gap or a decode failure instead of the whole
 * match on every insert. [observeMatchPresence] is per-match presence;
 * [observeActiveMatchInvite] powers the Home "partner started a game"
 * banner.
 *
 * Id guards (see [SupabaseIdGuard]): a move or match whose match,
 * pair or player id is a placeholder is never sent to Supabase, and
 * reads with a placeholder match id return empty results / emit
 * nothing. [GameViewModel] refuses to start an online match without
 * a real pair and profile, so the guards are a backstop, not the
 * normal path.
 */
@Singleton
class SupabaseLiveMatchRepository @Inject constructor() : LiveMatchRepository {

    companion object {
        /**
         * How long the channel join may take before it is a failure
         * (the client's own join timeout is 10 seconds). A refused or
         * stalled join must surface as an error, not hang in CONNECTING.
         */
        private const val SUBSCRIBE_TIMEOUT_MS = 15_000L

        /** Invite window: last activity within 10 minutes (design item 8). */
        private const val INVITE_WINDOW_MS = 10L * 60L * 1_000L
    }

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Parameters for the public.get_or_create_active_match /
     * start_new_match rpcs (see supabase/migration_phase7.sql).
     */
    @Serializable
    private data class GetOrCreateMatchParams(
        @SerialName("p_pair_id") val pairId: String,
        @SerialName("p_game_type") val gameType: String,
    )

    /** One row of the TABLE(match_id, resumed, move_count) both return. */
    @Serializable
    private data class MatchInfoRow(
        @SerialName("match_id") val matchId: String,
        @SerialName("resumed") val resumed: Boolean,
        @SerialName("move_count") val moveCount: Int,
    )

    /** Parameters for the public.finish_match rpc. */
    @Serializable
    private data class FinishMatchParams(
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_winner_id") val winnerId: String?,
        @SerialName("p_score_one") val scoreOne: Int,
        @SerialName("p_score_two") val scoreTwo: Int,
    )

    /** One row of the TABLE(status, winner_id, score_one, score_two,
     * already_finished) finish_match returns. */
    @Serializable
    private data class FinishRow(
        @SerialName("status") val status: String,
        @SerialName("winner_id") val winnerId: String? = null,
        @SerialName("score_one") val scoreOne: Int,
        @SerialName("score_two") val scoreTwo: Int,
        @SerialName("already_finished") val alreadyFinished: Boolean,
    )

    /** Parameters for the public.submit_move rpc. p_move_json is the
     * parsed JSON value (object), matching the jsonb column. */
    @Serializable
    private data class SubmitMoveParams(
        @SerialName("p_id") val id: String,
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_pair_id") val pairId: String,
        @SerialName("p_move_json") val moveJson: JsonElement,
        @SerialName("p_sequence") val sequence: Int,
        @SerialName("p_created_at_epoch_ms") val createdAtEpochMs: Long,
    )

    /** Parameters for the public.end_match rpc. */
    @Serializable
    private data class EndMatchParams(
        @SerialName("p_match_id") val matchId: String,
        @SerialName("p_status") val status: String,
    )

    /**
     * One moves row as read back. move_json is a JsonElement, not a
     * String: rows written by submit_move hold a JSON object, rows
     * written by the old direct insert hold a JSON string, and
     * decoding either into [LiveMove.moveJson] (a JSON string) needs
     * the element first. See [moveJsonToString].
     */
    @Serializable
    private data class MoveRow(
        @SerialName("id") val id: String,
        @SerialName("match_id") val matchId: String,
        @SerialName("pair_id") val pairId: String,
        @SerialName("player_id") val playerId: String? = null,
        @SerialName("move_json") val moveJson: JsonElement,
        @SerialName("sequence") val sequence: Int,
        @SerialName("created_at_epoch_ms") val createdAtEpochMs: Long = 0L,
    ) {
        fun toLiveMove(): LiveMove = LiveMove(
            id = id,
            matchId = matchId,
            pairId = pairId,
            playerId = playerId.orEmpty(),
            moveJson = moveJsonToString(moveJson),
            sequence = sequence,
            createdAtEpochMs = createdAtEpochMs,
        )
    }

    /** One matches row for the invite query. last_activity is the
     * migration_phase7 timestamptz (ISO string); played_at_epoch_ms is
     * the fallback for rows read before that column existed. */
    @Serializable
    private data class InviteRow(
        @SerialName("id") val id: String,
        @SerialName("game_type") val gameType: String,
        @SerialName("status") val status: String,
        @SerialName("played_at_epoch_ms") val playedAtEpochMs: Long = 0L,
        @SerialName("last_activity") val lastActivity: String? = null,
        @SerialName("started_by") val startedBy: String? = null,
    )

    /**
     * Returns the server match for ([record.pairId], [record.gameType]):
     * the active match for that pair+game, created when there is none
     * (or when the active one has been idle over 6 hours). The
     * client-generated id in [record] is only a template and is
     * ignored — both phones get the same server id, so their moves
     * land in one match. resumed/moveCount tell the caller whether an
     * in-progress game was rejoined.
     */
    override suspend fun createOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> =
        matchInfoRpc("get_or_create_active_match", record)

    override suspend fun startNewOnlineMatch(record: MatchRecord): Result<OnlineMatchInfo> =
        matchInfoRpc("start_new_match", record)

    private suspend fun matchInfoRpc(name: String, record: MatchRecord): Result<OnlineMatchInfo> =
        runCatching {
            SupabaseIdGuard.requireReal(record.pairId, "pairId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val row = supabase.postgrest.rpc(
                name,
                GetOrCreateMatchParams(record.pairId, record.gameType.id),
            ).decodeSingle<MatchInfoRow>()
            OnlineMatchInfo(row.matchId, row.resumed, row.moveCount)
        }

    override suspend fun finishOnlineMatch(
        matchId: String,
        winnerId: String?,
        scoreOne: Int,
        scoreTwo: Int,
    ): Result<FinishResult> =
        runCatching {
            SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
            if (winnerId != null) {
                SupabaseIdGuard.requireReal(winnerId, "winnerId").getOrThrow()
            }
            val supabase = client() ?: throw notConfigured()
            val row = supabase.postgrest.rpc(
                "finish_match",
                FinishMatchParams(matchId, winnerId, scoreOne, scoreTwo),
            ).decodeSingle<FinishRow>()
            FinishResult(row.status, row.winnerId, row.scoreOne, row.scoreTwo, row.alreadyFinished)
        }

    /**
     * Stores one move through submit_move (migration_phase7): the
     * server checks pair membership + active match, forces player_id
     * to the caller, and answers 'inserted' or 'duplicate'. Both are
     * success here — a duplicate means an earlier send (whose response
     * was lost) already landed, which is exactly what the outbox
     * retry needs to hear. Anything else is a failure the outbox
     * retries with backoff.
     */
    override suspend fun sendMove(move: LiveMove): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(move.id, "moveId").getOrThrow()
            SupabaseIdGuard.requireReal(move.matchId, "matchId").getOrThrow()
            SupabaseIdGuard.requireReal(move.pairId, "pairId").getOrThrow()
            SupabaseIdGuard.requireReal(move.playerId, "playerId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            val answer = supabase.postgrest.rpc(
                "submit_move",
                SubmitMoveParams(
                    id = move.id,
                    matchId = move.matchId,
                    pairId = move.pairId,
                    moveJson = parseMoveJson(move.moveJson),
                    sequence = move.sequence,
                    createdAtEpochMs = move.createdAtEpochMs,
                ),
            ).decodeSingle<String>()
            check(answer == "inserted" || answer == "duplicate") {
                "submit_move answered '$answer'"
            }
            Unit
        }

    override suspend fun movesFor(matchId: String): List<LiveMove> =
        movesSince(matchId, afterSequence = -1).getOrDefault(emptyList())

    override suspend fun movesSince(matchId: String, afterSequence: Int): Result<List<LiveMove>> =
        runCatching {
            SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.from("moves").select {
                filter {
                    eq("match_id", matchId)
                    gt("sequence", afterSequence)
                }
                order("sequence", Order.ASCENDING)
            }.decodeList<MoveRow>().map { it.toLiveMove() }
        }

    override suspend fun serverTimeMs(): Result<Long> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val text = supabase.postgrest.rpc("server_time").decodeSingle<String>()
            parseTimestampMs(text)
                ?: throw IllegalStateException("server_time answered '$text'")
        }

    /**
     * Live stream of moves for [matchId] via Realtime. Emits the stored
     * moves first, then each new move decoded from the insert payload
     * itself — no whole-table re-read per move.
     *
     * Realtime contract (Phase 2 realtime reliability):
     * - Filtered server-side (`match_id = <this match>`), one channel
     *   per match ("duoplay-moves-<matchId>").
     * - Seen ids + lastSeenSequence are tracked here: a payload move
     *   that is the next sequence (or a same-sequence twin from a
     *   simultaneous game) emits directly; a gap
     *   (sequence > lastSeen + 1) or an undecodable payload triggers a
     *   [movesSince] range re-read and emits the missing moves in
     *   order, deduped by id. The receiving side still orders moves
     *   with OnlineMatchSync, so a move that arrives out of order is
     *   held, not applied early.
     * - [onSubscribed] fires after the initial moves are emitted and
     *   the channel join + catch-up range read are done (the READY
     *   signal), and again after every reconnect catch-up.
     *   [onDisconnected] fires when a subscribed channel drops or a
     *   catch-up/gap re-read fails (the RECONNECTING signal); the
     *   stream itself stays open so a reconnect resumes it, and the
     *   view model's poll repairs anything missed meanwhile.
     * - Subscribe failures are NOT swallowed: the join is awaited
     *   (with a timeout, so a refused or stalled join fails instead of
     *   hanging in CONNECTING forever) and any failure before the
     *   first [onSubscribed] propagates to the collector, which
     *   surfaces it as connection ERROR (see GameViewModel).
     * - The channel is unsubscribed when collection ends (try/finally
     *   with [NonCancellable], because a cancelled collector cannot
     *   run suspending cleanup otherwise).
     */
    override fun observeMoves(
        matchId: String,
        onSubscribed: () -> Unit,
        onDisconnected: () -> Unit,
    ): Flow<LiveMove> = flow {
        if (SupabaseIdGuard.isPlaceholder(matchId)) return@flow
        val supabase = client() ?: return@flow
        val seenIds = mutableSetOf<String>()
        var lastSeenSequence = -1

        suspend fun emitMove(move: LiveMove) {
            if (seenIds.add(move.id)) {
                if (move.sequence > lastSeenSequence) lastSeenSequence = move.sequence
                emit(move)
            }
        }

        /** Range re-read: emit everything after [afterSequence] not seen. */
        suspend fun emitRange(afterSequence: Int) {
            for (move in movesSince(matchId, afterSequence).getOrThrow()) {
                emitMove(move)
            }
        }

        // Initial load: the whole match, once. A failure here
        // propagates (CONNECTING -> ERROR) rather than pretending the
        // match is empty.
        emitRange(-1)
        val channel = supabase.channel("duoplay-moves-$matchId")
        // Payloads queue in order (not conflated): each insert is
        // decoded and emitted itself, so collapsing signals would lose
        // moves. Only this loop emits, so emission is never concurrent.
        val signals = Channel<MoveSignal>(Channel.UNLIMITED)
        try {
            val changes = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                table = "moves"
                filter { eq("match_id", matchId) }
            }
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the live match channel", e)
            }
            // Catch-up: a move stored between the first read and the join.
            emitRange(lastSeenSequence)
            onSubscribed()
            coroutineScope {
                launch {
                    var subscribedBefore = true
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            // A re-SUBSCRIBE is a reconnect: catch up on
                            // anything stored while disconnected, then
                            // signal READY again.
                            if (!subscribedBefore) signals.trySend(MoveSignal.CatchUp)
                            subscribedBefore = true
                        } else if (subscribedBefore) {
                            subscribedBefore = false
                            onDisconnected()
                        }
                    }
                }
                launch {
                    changes.collect { action -> signals.trySend(MoveSignal.Insert(action)) }
                }
                try {
                    for (signal in signals) {
                        when (signal) {
                            MoveSignal.CatchUp -> {
                                val caughtUp = runCatching { emitRange(lastSeenSequence) }
                                if (caughtUp.isSuccess) onSubscribed() else onDisconnected()
                            }
                            is MoveSignal.Insert -> {
                                val move = decodeMove(signal.action.record)
                                when {
                                    move == null -> {
                                        // Undecodable payload: repair from
                                        // the range instead of dropping it.
                                        val repaired = runCatching { emitRange(lastSeenSequence) }
                                        if (repaired.isFailure) onDisconnected()
                                    }
                                    move.id in seenIds -> Unit
                                    move.sequence > lastSeenSequence + 1 -> {
                                        // Gap: re-read the missing range in
                                        // order. The payload move itself is
                                        // emitted after the range if the
                                        // re-read did not include it yet.
                                        val repaired = runCatching { emitRange(lastSeenSequence) }
                                        if (repaired.isFailure) onDisconnected()
                                        emitMove(move)
                                    }
                                    else -> emitMove(move)
                                }
                            }
                        }
                    }
                } finally {
                    signals.close()
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { channel.unsubscribe() }
            }
        }
    }

    /** One queued realtime event for [observeMoves]. */
    private sealed interface MoveSignal {
        data object CatchUp : MoveSignal
        data class Insert(val action: PostgresAction.Insert) : MoveSignal
    }

    /**
     * Per-match presence (design item 8): same pattern as
     * SupabasePairingRepository.observePartnerOnline, on the
     * "duoplay-match-presence-<matchId>" channel, tracking
     * {user_id} and reporting true only while [partnerId] is in the
     * presence list the server sent. Emits false first; re-tracks on
     * every SUBSCRIBED (a rejoin drops the old track); untracks +
     * unsubscribes when collection ends. Emits nothing when
     * unconfigured, when [matchId] is a placeholder, or when there is
     * no signed-in user; a blank [partnerId] emits false once.
     */
    override fun observeMatchPresence(matchId: String, partnerId: String): Flow<Boolean> = flow {
        if (SupabaseIdGuard.isPlaceholder(matchId)) return@flow
        val supabase = client() ?: return@flow
        val myId = supabase.auth.currentUserOrNull()?.id ?: return@flow
        if (partnerId.isBlank()) {
            emit(false)
            return@flow
        }
        val channel = supabase.channel("duoplay-match-presence-$matchId")
        // One conflated signal per presence change: the list itself is
        // the state, and only this loop emits.
        val signals = Channel<Unit>(Channel.CONFLATED)
        var latestPresent = false
        try {
            val presences = channel.presenceDataFlow<JsonObject>()
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the match presence channel", e)
            }
            coroutineScope {
                launch {
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            runCatching {
                                channel.track(
                                    buildJsonObject {
                                        put("user_id", myId)
                                        put("online_at_epoch_ms", System.currentTimeMillis())
                                    },
                                )
                            }
                        }
                    }
                }
                launch {
                    presences.collect { list ->
                        val now = list.any {
                            it["user_id"]?.jsonPrimitive?.contentOrNull == partnerId
                        }
                        if (now != latestPresent) {
                            latestPresent = now
                            signals.trySend(Unit)
                        }
                    }
                }
                try {
                    emit(false)
                    for (ignored in signals) emit(latestPresent)
                } finally {
                    signals.close()
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { channel.untrack() }
                runCatching { channel.unsubscribe() }
            }
        }
    }

    /**
     * Home invite stream (design item 8): the latest active match for
     * [pairId] whose last activity is within 10 minutes, or null.
     * Emits the initial query result first, then re-queries on every
     * matches INSERT/UPDATE for the pair (a partner starting a game is
     * an insert; a move bumps last_activity via trigger, an update; a
     * finish is an update that clears the invite). A once-a-minute
     * tick re-checks the 10-minute window so a stale invite expires
     * even when nothing changes. The matches table is already in the
     * supabase_realtime publication. Emits nothing when unconfigured
     * or when [pairId] is a placeholder.
     */
    override fun observeActiveMatchInvite(pairId: String): Flow<ActiveMatchInvite?> = flow {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return@flow
        val supabase = client() ?: return@flow

        suspend fun currentInvite(): ActiveMatchInvite? {
            val cutoff = System.currentTimeMillis() - INVITE_WINDOW_MS
            // Never banner my own game back at me: matches.started_by
            // (migration_phase7) is who created the match. Null (old
            // rows) still shows — better a rare self-banner than a
            // missed partner invite.
            val myId = supabase.auth.currentUserOrNull()?.id
            return runCatching {
                supabase.from("matches").select {
                    filter {
                        eq("pair_id", pairId)
                        eq("status", "active")
                    }
                }.decodeList<InviteRow>()
            }.getOrDefault(emptyList())
                .mapNotNull { row ->
                    val gameType = GameType.fromId(row.gameType) ?: return@mapNotNull null
                    val lastActivityMs = row.lastActivity?.let { parseTimestampMs(it) }
                        ?: row.playedAtEpochMs
                    if (lastActivityMs < cutoff || (myId != null && row.startedBy == myId)) null
                    else ActiveMatchInvite(row.id, gameType, lastActivityMs)
                }
                .maxByOrNull { it.lastActivityEpochMs }
        }

        var last: ActiveMatchInvite? = currentInvite()
        emit(last)
        val channel = supabase.channel("duoplay-match-invite-$pairId")
        // One conflated signal per event: several changes at once
        // collapse into a single re-query, and only this loop emits.
        val signals = Channel<Unit>(Channel.CONFLATED)
        try {
            val inserts = channel.postgresChangeFlow<PostgresAction.Insert>(schema = "public") {
                table = "matches"
                filter { eq("pair_id", pairId) }
            }
            val updates = channel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
                table = "matches"
                filter { eq("pair_id", pairId) }
            }
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the match invite channel", e)
            }
            // Catch-up: a match started between the first query and the join.
            val current = currentInvite()
            if (current != last) {
                last = current
                emit(current)
            }
            coroutineScope {
                launch {
                    var subscribedBefore = false
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            if (subscribedBefore) signals.trySend(Unit)
                            subscribedBefore = true
                        }
                    }
                }
                launch { inserts.collect { signals.trySend(Unit) } }
                launch { updates.collect { signals.trySend(Unit) } }
                launch {
                    // Expire a stale invite even with no table change.
                    while (true) {
                        delay(60_000L)
                        signals.trySend(Unit)
                    }
                }
                try {
                    for (ignored in signals) {
                        val now = currentInvite()
                        if (now != last) {
                            last = now
                            emit(now)
                        }
                    }
                } finally {
                    signals.close()
                }
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { channel.unsubscribe() }
            }
        }
    }

    /**
     * Ends the match through public.end_match ('abandoned'): the
     * server flips the status only from 'active', so ending a match
     * that is already finished (its result was recorded) is a harmless
     * no-op and can never un-finish it. Leaving a game no longer calls
     * this (see GameViewModel.stopOnlineMatch). Fails when
     * unconfigured.
     */
    override suspend fun endOnlineMatch(matchId: String): Result<Unit> =
        runCatching {
            SupabaseIdGuard.requireReal(matchId, "matchId").getOrThrow()
            val supabase = client() ?: throw notConfigured()
            supabase.postgrest.rpc("end_match", EndMatchParams(matchId, "abandoned"))
            Unit
        }

    /**
     * Decodes one realtime insert payload (the row as a JsonObject)
     * into a [LiveMove], or null when a required field is missing or
     * malformed — the caller then repairs via a range re-read instead
     * of dropping the move. move_json may be a JsonObject (submit_move
     * rows) or a JSON string (legacy direct-insert rows); both become
     * the JSON string the engines parse.
     */
    private fun decodeMove(record: JsonObject): LiveMove? {
        val id = record.stringField("id") ?: return null
        val matchId = record.stringField("match_id") ?: return null
        val pairId = record.stringField("pair_id") ?: return null
        val playerId = record.stringField("player_id") ?: return null
        val moveJsonElement = record["move_json"] ?: return null
        val sequence = record.intField("sequence") ?: return null
        val createdAt = record.longField("created_at_epoch_ms") ?: 0L
        return LiveMove(
            id = id,
            matchId = matchId,
            pairId = pairId,
            playerId = playerId,
            moveJson = moveJsonToString(moveJsonElement),
            sequence = sequence,
            createdAtEpochMs = createdAt,
        )
    }

    private fun JsonObject.stringField(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intField(name: String): Int? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull()
    }

    private fun JsonObject.longField(name: String): Long? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        return primitive.longOrNull ?: primitive.contentOrNull?.toLongOrNull()
    }
}

/**
 * move_json element -> the JSON string engines parse: a JSON string
 * unwraps to its content (the legacy stored form), an object/array
 * re-serializes to its JSON text.
 */
private fun moveJsonToString(element: JsonElement): String =
    if (element is JsonPrimitive && element.isString) {
        element.contentOrNull ?: element.toString()
    } else {
        element.toString()
    }

/** Parses a move payload for the jsonb rpc parameter; a payload that
 * is not valid JSON is sent as a JSON string instead of failing. */
private fun parseMoveJson(moveJson: String): JsonElement =
    runCatching { Json.parseToJsonElement(moveJson) }
        .getOrElse { JsonPrimitive(moveJson) }

/** ISO timestamptz text -> epoch ms, or null when unparseable. */
private fun parseTimestampMs(text: String): Long? =
    runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        .recoverCatching { Instant.parse(text).toEpochMilli() }
        .getOrNull()
