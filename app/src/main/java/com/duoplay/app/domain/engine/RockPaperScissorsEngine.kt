package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** One of the three throws. */
enum class RpsChoice { ROCK, PAPER, SCISSORS }

/** A move is a single throw. */
data class RpsMove(val choice: RpsChoice)

/**
 * One player's throw in one round of an online series, sent as a
 * LiveMove payload.
 */
data class RpsThrow(
    val player: PlayerId,
    val round: Int,
    val choice: RpsChoice,
)

/** Series state: running scores, finished round winners, and the series length. */
data class RpsState(
    val scoreOne: Int = 0,
    val scoreTwo: Int = 0,
    val rounds: List<PlayerId?> = emptyList(),
    val bestOf: Int = 5,
    val lastChoiceOne: RpsChoice? = null,
)

/** Rock Paper Scissors engine: single rounds and best-of series. */
class RockPaperScissorsEngine {

    fun newGame(bestOf: Int = 5): RpsState {
        require(bestOf > 0 && bestOf % 2 == 1) { "bestOf must be a positive odd number" }
        return RpsState(bestOf = bestOf)
    }

    /** Winner of one round: the player whose throw beats the other's, or null on a tie. */
    fun roundWinner(a: RpsChoice, b: RpsChoice): PlayerId? {
        if (a == b) return null
        val aBeatsB = (a == RpsChoice.ROCK && b == RpsChoice.SCISSORS) ||
            (a == RpsChoice.PAPER && b == RpsChoice.ROCK) ||
            (a == RpsChoice.SCISSORS && b == RpsChoice.PAPER)
        return if (aBeatsB) PlayerId.ONE else PlayerId.TWO
    }

    /** Plays one round and returns the updated series state. */
    fun playRound(state: RpsState, one: RpsChoice, two: RpsChoice): RpsState {
        if (seriesWinner(state.rounds, state.bestOf) != null) return state
        val winner = roundWinner(one, two)
        return state.copy(
            scoreOne = state.scoreOne + if (winner == PlayerId.ONE) 1 else 0,
            scoreTwo = state.scoreTwo + if (winner == PlayerId.TWO) 1 else 0,
            rounds = state.rounds + winner,
            lastChoiceOne = one,
        )
    }

    /**
     * Series winner: the first player to reach a majority of [bestOf] rounds.
     * If all rounds are played without a majority, the player ahead on rounds wins;
     * null while the series is undecided or tied.
     */
    fun seriesWinner(rounds: List<PlayerId?>, bestOf: Int = 5): PlayerId? {
        val needed = bestOf / 2 + 1
        val winsOne = rounds.count { it == PlayerId.ONE }
        val winsTwo = rounds.count { it == PlayerId.TWO }
        if (winsOne >= needed) return PlayerId.ONE
        if (winsTwo >= needed) return PlayerId.TWO
        if (rounds.size >= bestOf) {
            return when {
                winsOne > winsTwo -> PlayerId.ONE
                winsTwo > winsOne -> PlayerId.TWO
                else -> null
            }
        }
        return null
    }

    fun winner(state: RpsState): PlayerId? = seriesWinner(state.rounds, state.bestOf)

    fun isDraw(state: RpsState): Boolean =
        state.rounds.size >= state.bestOf &&
            seriesWinner(state.rounds, state.bestOf) == null

    /**
     * Encodes one throw as the LiveMove payload for online play, for
     * example `{"type":"throw","player":"ONE","round":0,"choice":"ROCK"}`.
     * The `player` field carries the sender's slot because the
     * transport's player id is an opaque profile id the screen cannot
     * map to a slot.
     */
    fun throwToJson(throwMove: RpsThrow): String =
        """{"type":"throw","player":"${throwMove.player.name}","round":${throwMove.round},"choice":"${throwMove.choice.name}"}"""

    /** Alias following the TicTacToeEngine online naming. */
    fun moveToJson(throwMove: RpsThrow): String = throwToJson(throwMove)

    /**
     * Decodes a throw payload produced by [throwToJson]. Returns null
     * for malformed JSON, a missing or non-"throw" type, an unknown
     * player, a round outside 0..6 (rounds run 0 until bestOf, and the
     * lobby offers best of 1, 3, 5 or 7), or an unknown choice string,
     * so a corrupt payload can never crash a game.
     */
    fun throwFromJson(json: String): RpsThrow? {
        return runCatching {
            val obj = Json.parseToJsonElement(json).jsonObject
            val type = stringField(obj, "type")
            if (type != "throw") return@runCatching null
            val player = when (stringField(obj, "player")) {
                "ONE" -> PlayerId.ONE
                "TWO" -> PlayerId.TWO
                else -> return@runCatching null
            }
            val round = obj["round"]?.jsonPrimitive?.intOrNull ?: return@runCatching null
            if (round !in 0..6) return@runCatching null
            val choice = when (stringField(obj, "choice")) {
                "ROCK" -> RpsChoice.ROCK
                "PAPER" -> RpsChoice.PAPER
                "SCISSORS" -> RpsChoice.SCISSORS
                else -> return@runCatching null
            }
            RpsThrow(player = player, round = round, choice = choice)
        }.getOrNull()
    }

    /** Alias following the TicTacToeEngine online naming. */
    fun moveFromJson(json: String): RpsThrow? = throwFromJson(json)

    /**
     * Replays a whole online series from scratch. [throws] are the
     * parsed throw moves in sequence order. Each round's throws are
     * collected with [SimultaneousSync] keyed by round, so a round
     * resolves only when both players have thrown, in player order,
     * never arrival order; duplicates and late throws are ignored.
     * Resolved rounds are applied in round order with [playRound],
     * stopping at the first unresolved round or once the series is
     * decided. This is a pure function of its inputs: calling it again
     * on the same list returns the same state.
     */
    fun replayThrows(throws: List<RpsThrow>, bestOf: Int = 5): RpsState {
        var syncState = SimultaneousSyncState<RpsChoice>(playerOneId = "ONE", playerTwoId = "TWO")
        for (throwMove in throws) {
            if (throwMove.round !in 0 until bestOf) continue
            val playerId = throwMove.player.name
            syncState = SimultaneousSync.submit(syncState, throwMove.round, playerId, throwMove.choice).state
        }
        var state = newGame(bestOf = bestOf)
        for (round in 0 until bestOf) {
            val pair = SimultaneousSync.resolvedPair(syncState, round) ?: break
            state = playRound(state, pair.first, pair.second)
            if (seriesWinner(state.rounds, bestOf) != null) break
        }
        return state
    }

    /**
     * Reads a string field from a JSON object, or null when the field is
     * missing, is not a JSON string, or the element is not a primitive.
     * Never throws, so a corrupt payload can never crash a game.
     */
    private fun stringField(obj: JsonObject, key: String): String? {
        val primitive = runCatching { obj[key]?.jsonPrimitive }.getOrNull() ?: return null
        return if (primitive.isString) primitive.content else null
    }

    /**
     * Bot throw. EASY and MEDIUM pick uniformly at random. HARD is honest about
     * its limits: it cannot see the opponent's current throw, so it biases toward
     * the throw that beats the opponent's previous throw (60% of the time, random
     * otherwise). That only helps against an opponent who repeats a throw; against
     * random play HARD is no better than chance.
     */
    fun botMove(
        state: RpsState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): RpsMove {
        if (difficulty == BotDifficulty.HARD && state.lastChoiceOne != null) {
            val counter = when (state.lastChoiceOne) {
                RpsChoice.ROCK -> RpsChoice.PAPER
                RpsChoice.PAPER -> RpsChoice.SCISSORS
                RpsChoice.SCISSORS -> RpsChoice.ROCK
            }
            if (random.nextDouble() < 0.6) return RpsMove(counter)
        }
        return RpsMove(RpsChoice.entries.random(random))
    }
}
