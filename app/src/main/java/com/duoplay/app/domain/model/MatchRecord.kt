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
 * One finished game between the two players of a pair. A null [winnerId]
 * means the game was a draw. [winnerId] holds the winning player's profile
 * id (or "ONE" / "TWO" in local demo play where no profile ids exist).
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
 * (or a winner that cannot be matched to either player of the pair).
 */
internal fun winnerSlot(record: MatchRecord, pair: Pair?): Int {
    if (record.winnerId == null) return 0
    if (pair != null) {
        if (record.winnerId == pair.playerOneId) return 1
        if (pair.playerTwoId.isNotEmpty() && record.winnerId == pair.playerTwoId) return 2
    }
    return when (record.winnerId) {
        "ONE" -> 1
        "TWO" -> 2
        else -> 0
    }
}

/** Builds a [HeadToHeadStats] from a pair's match records. */
internal fun headToHeadFrom(records: List<MatchRecord>, pair: Pair?): HeadToHeadStats {
    var winsOne = 0
    var winsTwo = 0
    var draws = 0
    for (record in records) {
        when (winnerSlot(record, pair)) {
            1 -> winsOne++
            2 -> winsTwo++
            else -> draws++
        }
    }
    val total = records.size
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

/** Builds per-[GameType] stats from a pair's match records. */
internal fun perGameStatsFrom(records: List<MatchRecord>, pair: Pair?): Map<GameType, GameStats> {
    val result = mutableMapOf<GameType, GameStats>()
    for (record in records) {
        val current = result[record.gameType] ?: GameStats()
        result[record.gameType] = when (winnerSlot(record, pair)) {
            1 -> current.copy(winsOne = current.winsOne + 1)
            2 -> current.copy(winsTwo = current.winsTwo + 1)
            else -> current.copy(draws = current.draws + 1)
        }
    }
    return result
}
