package com.duoplay.app.domain.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Serializes a [GameType] as its lowercase snake-case [GameType.id], so the
 * value stored in Supabase and in Room matches the catalogue id.
 * Defined here (rather than annotating GameTypes.kt, which is coordinator
 * owned) so the domain models stay serializable without touching that file.
 */
object GameTypeAsIdSerializer : KSerializer<GameType> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("GameType", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: GameType) {
        encoder.encodeString(value.id)
    }

    override fun deserialize(decoder: Decoder): GameType {
        val id = decoder.decodeString()
        return GameType.fromId(id)
            ?: throw SerializationException("Unknown GameType id: $id")
    }
}

/** Serializes a [GameMode] as its enum name (LOCAL, ONLINE, BOT). */
object GameModeAsNameSerializer : KSerializer<GameMode> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("GameMode", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: GameMode) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): GameMode {
        val name = decoder.decodeString()
        return try {
            GameMode.valueOf(name)
        } catch (e: IllegalArgumentException) {
            throw SerializationException("Unknown GameMode name: $name")
        }
    }
}

/**
 * Lifecycle of a match row (public.matches.status, Phase 2). 'active'
 * while an online game is being played — created by
 * get_or_create_active_match, at most one active match per pair+game.
 * 'finished' once a result is recorded; 'abandoned' when it ends
 * without one (quit mid-game, rematch, mode switch). Stats and history
 * count ONLY 'finished' rows: an active row has no result yet (it
 * would count as a 0-0 draw) and an abandoned row never got one.
 * LOCAL and BOT games are inserted finished; the Room cache only ever
 * stores finished rows (see AppDatabase — the status is not persisted
 * there, it defaults to finished on load).
 */
const val MATCH_STATUS_ACTIVE = "active"
const val MATCH_STATUS_FINISHED = "finished"
const val MATCH_STATUS_ABANDONED = "abandoned"

/**
 * One finished game between the two players of a pair. A null [winnerId]
 * means the game was a draw. [winnerId] holds the winning player's profile
 * id (or "ONE" / "TWO" in local demo play where no profile ids exist).
 * [status] is the match lifecycle (see the constants above); rows read
 * back from Supabase carry the server status, rows built by the app
 * default to finished.
 */
@Serializable
data class MatchRecord(
    @SerialName("id")
    val id: String,
    @SerialName("pair_id")
    val pairId: String,
    @SerialName("game_type")
    @Serializable(with = GameTypeAsIdSerializer::class)
    val gameType: GameType,
    @SerialName("winner_id")
    val winnerId: String? = null,
    @SerialName("score_one")
    val scoreOne: Int = 0,
    @SerialName("score_two")
    val scoreTwo: Int = 0,
    @SerialName("played_at_epoch_ms")
    val playedAtEpochMs: Long = 0L,
    @SerialName("mode")
    @Serializable(with = GameModeAsNameSerializer::class)
    val mode: GameMode = GameMode.LOCAL,
    @SerialName("status")
    val status: String = MATCH_STATUS_FINISHED,
)

/** Head-to-head summary for a pair, across all games. */
@Serializable
data class HeadToHeadStats(
    @SerialName("wins_one")
    val winsOne: Int = 0,
    @SerialName("wins_two")
    val winsTwo: Int = 0,
    @SerialName("draws")
    val draws: Int = 0,
    @SerialName("total_games")
    val totalGames: Int = 0,
    @SerialName("win_rate_one")
    val winRateOne: Float = 0f,
    /** Profile id of the leading player, or null when tied / no games yet. */
    @SerialName("leader_id")
    val leaderId: String? = null,
)

/** Per-game win/draw counts for one [GameType]. */
@Serializable
data class GameStats(
    @SerialName("wins_one")
    val winsOne: Int = 0,
    @SerialName("wins_two")
    val winsTwo: Int = 0,
    @SerialName("draws")
    val draws: Int = 0,
)

/**
 * Resolves a [MatchRecord.winnerId] to player one / player two.
 * Returns 1 when the winner is player one, 2 for player two, 0 for a draw
 * (or a winner that cannot be matched to either player of the pair), and
 * -1 when the BOT won a [GameMode.BOT] game: the bot plays the player-two
 * seat, so a bot win is a loss for the human and must never be credited
 * to the partner (Phase 4 item 3). Callers count -1 in total games but
 * credit it to neither player.
 */
internal fun winnerSlot(record: MatchRecord, pair: Pair?): Int {
    if (record.winnerId == null) return 0
    val slot = if (pair != null) {
        if (record.winnerId == pair.playerOneId) 1
        else if (pair.playerTwoId.isNotEmpty() && record.winnerId == pair.playerTwoId) 2
        else when (record.winnerId) {
            "ONE" -> 1
            "TWO" -> 2
            else -> 0
        }
    } else {
        when (record.winnerId) {
            "ONE" -> 1
            "TWO" -> 2
            else -> 0
        }
    }
    if (record.mode == GameMode.BOT && slot == 2) return -1
    return slot
}

/**
 * Builds a [HeadToHeadStats] from a pair's match records. Only
 * [MATCH_STATUS_FINISHED] rows count: an active row has no result yet
 * (it would count as a 0-0 draw) and an abandoned row never got one.
 * Repositories also filter status = 'finished' in their queries; this
 * filter is the second layer, so a caller handed unfiltered rows still
 * gets correct stats.
 */
internal fun headToHeadFrom(records: List<MatchRecord>, pair: Pair?): HeadToHeadStats {
    val finished = records.filter { it.status == MATCH_STATUS_FINISHED }
    var winsOne = 0
    var winsTwo = 0
    var draws = 0
    for (record in finished) {
        when (winnerSlot(record, pair)) {
            1 -> winsOne++
            2 -> winsTwo++
            0 -> draws++
            // -1: the bot won a BOT-mode game. It still counts in
            // totalGames (the human played and lost) but credits
            // neither player and is not a draw.
            else -> Unit
        }
    }
    val total = finished.size
    val leaderId = when {
        total == 0 -> null
        winsOne > winsTwo -> pair?.playerOneId?.takeIf { it.isNotEmpty() } ?: "ONE"
        winsTwo > winsOne -> pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
        else -> null
    }
    return HeadToHeadStats(
        winsOne = winsOne,
        winsTwo = winsTwo,
        draws = draws,
        totalGames = total,
        winRateOne = if (total == 0) 0f else winsOne.toFloat() / total.toFloat(),
        leaderId = leaderId,
    )
}

/**
 * Builds per-[GameType] stats from a pair's match records. Only
 * [MATCH_STATUS_FINISHED] rows count (see [headToHeadFrom]).
 */
internal fun perGameStatsFrom(records: List<MatchRecord>, pair: Pair?): Map<GameType, GameStats> {
    val result = mutableMapOf<GameType, GameStats>()
    for (record in records.filter { it.status == MATCH_STATUS_FINISHED }) {
        val current = result[record.gameType] ?: GameStats()
        result[record.gameType] = when (winnerSlot(record, pair)) {
            1 -> current.copy(winsOne = current.winsOne + 1)
            2 -> current.copy(winsTwo = current.winsTwo + 1)
            0 -> current.copy(draws = current.draws + 1)
            // -1: the bot won a BOT-mode game — no credit to either player.
            else -> current
        }
    }
    return result
}
