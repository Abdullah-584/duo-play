package com.duoplay.app.data.repository

import com.duoplay.app.core.util.InviteCodeGenerator
import com.duoplay.app.core.util.PairSelection
import com.duoplay.app.core.util.SupabaseIdGuard
import com.duoplay.app.data.remote.SupabaseClientProvider
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.PairingRepository
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Supabase pairing, backed by the public.pairs table.
 *
 * Used only when [SupabaseConfig.isConfigured] is true (see [AppModule]).
 * When Supabase is unconfigured every method fails gracefully with
 * [Result.failure] (or returns null from [myPair]) instead of crashing.
 *
 * A pair row is created by [createInviteCode] with the creator as
 * player one and player two empty (null in the database). [joinWithCode]
 * joins through the server function public.join_pair (see
 * supabase/migration_phase2.sql), which locks the pair row and rejects
 * a used code, a self-join, or a caller who is already paired — the old
 * client-side select-then-update was racy: two joiners could both pass
 * the check and both write player_two_id. The Row Level Security
 * policies in supabase/schema.sql still allow a plain update on a pair
 * whose second player is null, but the app no longer uses that path.
 */
@Singleton
class SupabasePairingRepository @Inject constructor() : PairingRepository {

    companion object {
        /**
         * How long the channel join may take before it is a failure
         * (the client's own join timeout is 10 seconds). A refused or
         * stalled join must surface as an error, not hang silently.
         */
        private const val SUBSCRIBE_TIMEOUT_MS = 15_000L
    }

    private fun client(): SupabaseClient? = SupabaseClientProvider.getClient()

    private fun notConfigured(): IllegalStateException =
        IllegalStateException("Supabase is not configured. Add supabase.url and supabase.anonKey to local.properties.")

    /**
     * Database view of a pair row. player_two_id is null in the database
     * until the second player joins; the domain [Pair] uses an empty
     * string for that case.
     */
    @Serializable
    private data class PairRow(
        @SerialName("id") val id: String,
        @SerialName("player_one_id") val playerOneId: String,
        @SerialName("player_two_id") val playerTwoId: String? = null,
        @SerialName("invite_code") val inviteCode: String,
        @SerialName("created_at_epoch_ms") val createdAtEpochMs: Long = 0L,
        @SerialName("streak_days") val streakDays: Int = 0,
        @SerialName("last_played_date") val lastPlayedDate: String? = null,
        @SerialName("archived_at_epoch_ms") val archivedAtEpochMs: Long? = null,
    ) {
        fun toPair(): Pair = Pair(
            id = id,
            playerOneId = playerOneId,
            playerTwoId = playerTwoId ?: "",
            inviteCode = inviteCode,
            createdAtEpochMs = createdAtEpochMs,
            streakDays = streakDays,
            lastPlayedDate = lastPlayedDate,
            archivedAtEpochMs = archivedAtEpochMs,
        )
    }

    /**
     * Returns the caller's pair, INCLUDING an archived one (with
     * [Pair.archivedAtEpochMs] set). Callers that need a LIVE pair
     * check the flag — an archived pair counts as unpaired for new
     * games — while history screens load matches, notes and chat by
     * this pair id, which is exactly why the archived row is returned
     * instead of null. The server's get_or_create_active_match rejects
     * archived pairs, so no new game can start under one.
     */
    override suspend fun myPair(): Pair? {
        val supabase = client() ?: return null
        val userId = supabase.auth.currentUserOrNull()?.id ?: return null
        return runCatching {
            // A user can belong to several pair rows (unpair
            // archives, re-pairing inserts a fresh row), so read
            // them ALL and let PairSelection pick: live beats
            // archived, latest wins within a class. The old
            // decodeSingleOrNull failed on the second row and the
            // failure was swallowed as "no pair", leaving a
            // re-paired user looking unpaired (Phase 3 item 5).
            // Still null on a genuine read failure: callers in
            // other workstreams treat null as unpaired and do not
            // catch, so throwing here would crash them — the owned
            // screens surface the failure via the profile check
            // instead (see HomeViewModel).
            val asOne = supabase.from("pairs").select {
                filter { eq("player_one_id", userId) }
            }.decodeList<PairRow>().map { it.toPair() }
            val asTwo = supabase.from("pairs").select {
                filter { eq("player_two_id", userId) }
            }.decodeList<PairRow>().map { it.toPair() }
            PairSelection.chooseMyPair(asOne + asTwo)
        }.getOrNull()
    }

    override suspend fun createInviteCode(): Result<String> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            val userId = supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before creating an invite code.")
            val existing = myPair()
            // Only a LIVE pair reuses its code: an archived pair is
            // unpaired, so creating a code must start a fresh pair.
            if (existing != null && existing.archivedAtEpochMs == null) {
                return@runCatching existing.inviteCode
            }
            val code = generateInviteCode()
            val pairId = UUID.randomUUID().toString()
            supabase.from("pairs").insert(
                buildJsonObject {
                    put("id", pairId)
                    put("player_one_id", userId)
                    put("player_two_id", JsonNull)
                    put("invite_code", code)
                    put("created_at_epoch_ms", System.currentTimeMillis())
                    put("streak_days", 0)
                    put("last_played_date", JsonNull)
                },
            )
            code
        }

    /**
     * Parameters for the public.join_pair rpc (see
     * supabase/migration_phase2.sql). The function returns SETOF
     * public.pairs, decoded as the single [PairRow] below.
     */
    @Serializable
    private data class JoinPairParams(
        @SerialName("p_code") val code: String,
    )

    /**
     * Joins through the server function public.join_pair, which locks
     * the pair row and performs every check atomically. The function's
     * RAISE messages carry a stable code after 'join_pair: ' (see the
     * migration); [mapJoinError] turns each into the message the user
     * sees. Behaviour change from the old client-side join: joining
     * your OWN code now fails (it used to return your own pair as a
     * success), and joining while already paired fails too.
     */
    override suspend fun joinWithCode(code: String): Result<Pair> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before joining with a code.")
            val normalized = code.trim().uppercase()
            if (normalized.isEmpty()) {
                throw IllegalArgumentException("Enter an invite code.")
            }
            val row = try {
                supabase.postgrest.rpc("join_pair", JoinPairParams(normalized))
                    .decodeSingle<PairRow>()
            } catch (e: Exception) {
                throw mapJoinError(e)
            }
            row.toPair()
        }

    /**
     * Maps a join_pair failure to the message the user sees. The
     * server's RAISE text surfaces inside the exception message as
     * 'join_pair: <code>'; anything unrecognised is rethrown as-is.
     * Note the codes are matched by substring because supabase-kt
     * surfaces the PostgREST error body inside the exception message.
     */
    private fun mapJoinError(e: Exception): Exception {
        val message = e.message.orEmpty()
        return when {
            "join_pair: code_not_found" in message ->
                IllegalArgumentException("Invite code not found. Check the code and try again.")
            "join_pair: code_already_used" in message ->
                IllegalStateException("This invite code has already been used by another player.")
            "join_pair: self_join" in message ->
                IllegalStateException("That is your own invite code. Your partner joins with it, not you.")
            "join_pair: already_paired" in message ->
                IllegalStateException("You are already paired. Unpair first to join a different pair.")
            "join_pair: not_authenticated" in message ->
                IllegalStateException("Sign in before joining with a code.")
            else -> e
        }
    }

    /**
     * Live stream of the caller's pair via Realtime postgres-changes on
     * public.pairs (added to the publication by migration_phase2.sql).
     * Emits the current pair first, then re-reads [myPair] on every
     * pairs UPDATE and emits when it changed — so the inviter's screen
     * learns the moment the partner joins. RLS applies to the feed:
     * the user only receives changes for pairs they can SELECT, i.e.
     * their own pair, so no filter is strictly needed — but when the
     * pair id is already known the subscription is filtered to it
     * server-side anyway, so unrelated pairs traffic never wakes the
     * re-read. Emits nothing when unconfigured.
     *
     * Realtime contract (Phase 2 workstream 4, same as
     * SupabaseLiveMatchRepository.observeMoves): the channel is
     * unsubscribed when collection ends (try/finally with
     * [NonCancellable]); subscribe failures and collect errors
     * propagate to the collector (PairingViewModel surfaces them)
     * instead of being swallowed; every re-SUBSCRIBE re-reads the pair
     * (reconnect catch-up), and a re-read also runs right after the
     * first subscribe.
     */
    override fun observeMyPair(): Flow<Pair?> = flow {
        val supabase = client() ?: return@flow
        var last: Pair? = myPair()
        emit(last)
        val channel = supabase.channel("duoplay-pair")
        // One conflated signal per event (see SupabaseLiveMatchRepository).
        val signals = Channel<Unit>(Channel.CONFLATED)
        try {
            val changes = channel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
                table = "pairs"
                val pairId = last?.id
                if (pairId != null) {
                    filter { eq("id", pairId) }
                }
            }
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the pair channel", e)
            }
            // Catch-up: the pair may have changed between the first read and the join.
            val current = myPair()
            if (current != last) {
                last = current
                emit(current)
            }
            coroutineScope {
                launch {
                    var subscribedBefore = false
                    channel.status.collect { status ->
                        if (status == RealtimeChannel.Status.SUBSCRIBED) {
                            // First SUBSCRIBED is the join above (already
                            // caught up); a later one is a reconnect.
                            if (subscribedBefore) signals.trySend(Unit)
                            subscribedBefore = true
                        }
                    }
                }
                launch {
                    changes.collect { signals.trySend(Unit) }
                }
                try {
                    for (ignored in signals) {
                        val now = myPair()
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
     * One client's presence on a per-pair channel (see
     * [observePartnerOnline]): the user id identifies whose presence
     * it is, so the reader can tell the partner's entry from its own
     * — the presence key itself is assigned by the Realtime client
     * and is not a stable user id. `onlineAtEpochMs` is when this
     * device started tracking (a reconnect re-tracks with a fresh
     * time); it is informational only, the online decision is
     * presence-or-not.
     */
    /**
     * Live partner-online state from Supabase Realtime presence
     * (supabase-kt 3.8.0 — verified against the official Kotlin
     * reference before writing: `RealtimeChannel.presenceDataFlow`
     * returns the current presences as a list and is updated on
     * every join/leave; `track` announces this client; `untrack`
     * withdraws it). One channel per pair
     * ("duoplay-presence-<pairId>"), so a device only ever sees its
     * own pair's presence.
     *
     * - Emits false first: no presence data has arrived yet, so
     *   "offline" is the honest default — online is only ever
     *   claimed when the partner's user id is actually in the list
     *   the server sent.
     * - Tracks on EVERY SUBSCRIBED status (initial join and every
     *   reconnect), because a rejoin drops the old track: the
     *   partner's device only sees this device while it is tracked.
     *   A failed track is best-effort (runCatching): the read side
     *   still works, and the next re-SUBSCRIBE re-tracks.
     * - The channel is untracked and unsubscribed when collection
     *   ends (try/finally with [NonCancellable]); subscribe
     *   failures propagate to the collector instead of being
     *   swallowed (same 15s-timeout contract as [observeMyPair]).
     * - Emits nothing when unconfigured, when [pairId] is a
     *   placeholder, when there is no signed-in user, or when the
     *   pair cannot be read. When the pair has no second player yet
     *   it emits false once: nobody is online to report.
     *
     * Known 3.8.0 limitation (fixed upstream in 3.9.0, #1451): the
     * client's held-presence cache is not fully replaced on a
     * presence_state message, so after a reconnect a stale entry
     * can briefly survive until the server's leave arrives. The
     * value is still only ever derived from server-sent presence
     * data, never invented — but a just-disconnected partner can
     * read online for a few seconds longer than the socket lived.
     * No migration is needed for this approach (presence is
     * transport state, not a table), and no new dependency: the app
     * already depends on realtime-kt.
     */
    override fun observePartnerOnline(pairId: String): Flow<Boolean> = flow {
        if (SupabaseIdGuard.isPlaceholder(pairId)) return@flow
        val supabase = client() ?: return@flow
        val myId = supabase.auth.currentUserOrNull()?.id ?: return@flow
        val pair = myPair() ?: return@flow
        // Presence is per pair: if the pair just read is not the one
        // asked about (archived since, or a newer pair replaced it),
        // report nobody online instead of tracking the wrong pair.
        if (pair.id != pairId || pair.archivedAtEpochMs != null) {
            emit(false)
            return@flow
        }
        val partnerId = if (pair.playerOneId == myId) pair.playerTwoId else pair.playerOneId
        if (partnerId.isBlank()) {
            emit(false)
            return@flow
        }
        val channel = supabase.realtime.channel("duoplay-presence-$pairId")
        // One conflated signal per presence change (see observeMyPair):
        // the list itself is the state, and only this loop emits.
        val signals = Channel<Unit>(Channel.CONFLATED)
        var latestOnline = false
        try {
            val presences = channel.presenceDataFlow<JsonObject>()
            try {
                withTimeout(SUBSCRIBE_TIMEOUT_MS) {
                    channel.subscribe(blockUntilSubscribed = true)
                }
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException("Timed out joining the presence channel", e)
            }
            coroutineScope {
                launch {
                    // Re-track on every SUBSCRIBED: the first is the
                    // join above, a later one is a reconnect whose
                    // old track is gone.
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
                        if (now != latestOnline) {
                            latestOnline = now
                            signals.trySend(Unit)
                        }
                    }
                }
                try {
                    emit(false)
                    for (ignored in signals) emit(latestOnline)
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
     * Parameters for the public.archive_pair rpc (see
     * supabase/migration_phase4.sql). The function sets
     * archived_at_epoch_ms to the server time for a pair the caller
     * belongs to, and returns whether it archived anything.
     */
    @Serializable
    private data class ArchivePairParams(
        @SerialName("p_pair_id") val pairId: String,
    )

    /**
     * Archives the pair instead of deleting it. The old implementation
     * deleted the pairs row, which cascade-destroyed every shared
     * match, message and note for that pair. Archiving only stamps
     * archived_at_epoch_ms: the row and all its history stay readable
     * (is_pair_member still returns true for archived pairs), while
     * get_or_create_active_match rejects archived pairs, so no new
     * game can start under one. When the server function is absent
     * (migration_phase4.sql not applied yet) the rpc fails and the
     * error is surfaced — unpairing never silently deletes anything.
     */
    override suspend fun unpair(): Result<Unit> =
        runCatching {
            val supabase = client() ?: throw notConfigured()
            supabase.auth.currentUserOrNull()?.id
                ?: throw IllegalStateException("Sign in before unpairing.")
            val pair = myPair()
                ?: throw IllegalStateException("You are not paired.")
            val archived = try {
                supabase.postgrest.rpc("archive_pair", ArchivePairParams(pair.id))
                    .decodeSingle<Boolean>()
            } catch (e: Exception) {
                if ("archive_pair" in (e.message.orEmpty())) {
                    throw IllegalStateException(
                        "Unpairing is not available yet: the server function archive_pair " +
                            "is not installed. Ask for the Phase 4 migration to be applied, " +
                            "then try again. Nothing was deleted.",
                        e,
                    )
                }
                throw e
            }
            if (!archived) {
                throw IllegalStateException(
                    "Could not unpair. Your pairing may already have ended.",
                )
            }
            Unit
        }

    /**
     * Not available online: the partner is a real account that joins
     * with an invite code (see [joinWithCode]). Adding a partner by
     * name only exists in the offline flow, where both players share
     * one phone (see [LocalPairingRepository.addLocalPartner]).
     */
    override suspend fun addLocalPartner(displayName: String): Result<Pair> =
        Result.failure(
            IllegalStateException(
                "Adding a partner by name is only available offline. " +
                    "Online, your partner joins with your invite code.",
            ),
        )

    override fun generateInviteCode(random: Random): String =
        InviteCodeGenerator.generate(random)
}
