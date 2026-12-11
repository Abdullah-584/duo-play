package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** One card on the board. Two cards share a [pairId]; [id] is unique per card. */
data class MemoryCard(
    val id: Int,
    val pairId: Int,
    val isFaceUp: Boolean = false,
    val isMatched: Boolean = false,
)

/** A move flips the card at [cardIndex]. */
data class MemoryMove(val cardIndex: Int)

/** Immutable board state. Scores count matched pairs per player. */
data class MemoryMatchState(
    val cards: List<MemoryCard>,
    val currentPlayer: PlayerId = PlayerId.ONE,
    val scoreOne: Int = 0,
    val scoreTwo: Int = 0,
)

/**
 * Memory Match engine.
 *
 * Flip rules: flipping a card that matches the other face-up card scores a pair
 * for the current player, who keeps the turn. Two face-up non-matching cards stay
 * visible until the next move, which flips them back down before flipping the
 * newly chosen card; the turn already passed to the other player when the
 * mismatch was revealed.
 */
class MemoryMatchEngine {

    /** The bot remembers card positions it has seen, keyed by pair id. Reset by [newGame]. */
    private val seen = mutableMapOf<Int, MutableList<Int>>()

    fun newGame(pairCount: Int = 8, seed: Long? = null): MemoryMatchState {
        require(pairCount > 0) { "pairCount must be positive" }
        seen.clear()
        val random = if (seed != null) Random(seed) else Random.Default
        val cards = (0 until pairCount).flatMap { pairId ->
            listOf(MemoryCard(id = pairId * 2, pairId = pairId), MemoryCard(id = pairId * 2 + 1, pairId = pairId))
        }.shuffled(random)
        return MemoryMatchState(cards = cards)
    }

    /** Winner is the player with the most pairs once every card is matched; null on a tie or while playing. */
    fun winner(state: MemoryMatchState): PlayerId? {
        if (!state.cards.all { it.isMatched }) return null
        return when {
            state.scoreOne > state.scoreTwo -> PlayerId.ONE
            state.scoreTwo > state.scoreOne -> PlayerId.TWO
            else -> null
        }
    }

    fun isDraw(state: MemoryMatchState): Boolean =
        state.cards.all { it.isMatched } && state.scoreOne == state.scoreTwo

    fun validMoves(state: MemoryMatchState): List<MemoryMove> {
        if (state.cards.all { it.isMatched }) return emptyList()
        return state.cards.mapIndexedNotNull { index, card ->
            if (!card.isFaceUp && !card.isMatched) MemoryMove(index) else null
        }
    }

    /** Illegal move (out of range, matched or already face-up card, finished game) returns state unchanged. */
    fun applyMove(state: MemoryMatchState, move: MemoryMove): MemoryMatchState {
        if (move.cardIndex !in state.cards.indices) return state
        val chosen = state.cards[move.cardIndex]
        if (chosen.isMatched || chosen.isFaceUp) return state
        if (state.cards.all { it.isMatched }) return state

        // Flip back the previous mismatched pair before revealing the new card.
        var cards = state.cards
        val faceUpUnmatched = cards.filter { it.isFaceUp && !it.isMatched }
        if (faceUpUnmatched.size == 2) {
            cards = cards.map { if (it.isFaceUp && !it.isMatched) it.copy(isFaceUp = false) else it }
        }
        cards = cards.mapIndexed { index, card ->
            if (index == move.cardIndex) card.copy(isFaceUp = true) else card
        }

        val up = cards.filter { it.isFaceUp && !it.isMatched }
        var scoreOne = state.scoreOne
        var scoreTwo = state.scoreTwo
        var nextPlayer = state.currentPlayer
        if (up.size == 2 && up[0].pairId == up[1].pairId) {
            val matchedIds = setOf(up[0].id, up[1].id)
            cards = cards.map { if (it.id in matchedIds) it.copy(isMatched = true) else it }
            if (state.currentPlayer == PlayerId.ONE) scoreOne++ else scoreTwo++
            // Matching player keeps the turn.
        } else if (up.size == 2) {
            nextPlayer = state.currentPlayer.other()
        }
        return state.copy(
            cards = cards,
            currentPlayer = nextPlayer,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
        )
    }

    /**
     * Encodes a flip as the LiveMove payload for online play, for
     * example `{"type":"flip","index":5}`. The transport never
     * interprets this JSON.
     */
    fun moveToJson(move: MemoryMove): String =
        """{"type":"flip","index":${move.cardIndex}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-"flip" type, or a missing,
     * non-numeric or out-of-range index, so a corrupt payload can never
     * crash a game. Setup envelopes are not moves and return null here;
     * use [setupFromJson] for those.
     */
    fun moveFromJson(moveJson: String): MemoryMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.contentOrNull()
        if (type != "flip") return null
        val index = obj["index"]?.jsonPrimitive?.asInt() ?: return null
        if (index !in 0..15) return null
        return MemoryMove(index)
    }

    /**
     * Builds the setup move the host sends as sequence 0 of an online
     * match, for example `{"type":"setup","seed":123,"pairs":8}`. Both
     * devices build the board with [newGame] from the same seed, so the
     * shuffled board is identical on both sides.
     */
    fun setupToJson(seed: Long, pairCount: Int = 8): String =
        OnlineSetup.buildSetupJson(seed, """{"pairs":$pairCount}""")

    /**
     * Decodes a setup move produced by [setupToJson], returning the
     * seed and pair count, or null for malformed JSON, a non-setup
     * payload, or a missing, non-numeric or out-of-range pair count.
     */
    fun setupFromJson(moveJson: String): Pair<Long, Int>? {
        val envelope = OnlineSetup.parseSetupJson(moveJson) ?: return null
        val extraJson = envelope.extraJson ?: return null
        val pairs = runCatching {
            Json.parseToJsonElement(extraJson).jsonObject["pairs"]
                ?.jsonPrimitive?.asInt()
        }.getOrNull() ?: return null
        if (pairs !in 1..32) return null
        return envelope.seed to pairs
    }

    private fun JsonPrimitive.contentOrNull(): String? =
        if (isString) content else null

    /** Strict JSON number parsing: a quoted string such as `"0"` is not a number. */
    private fun JsonPrimitive.asInt(): Int? =
        if (isString) null else intOrNull

    /**
     * Bot move. EASY flips a random face-down card. MEDIUM and HARD use the bot's
     * memory of cards revealed in earlier calls: if one card of a known pair is
     * face up, flip its partner; if both cards of a known pair are face down,
     * flip one of them. Otherwise they flip a random card that has never been
     * seen. The bot only knows what it has observed through [botMove] calls and
     * the cards currently face up, so it cannot cheat by reading the deck.
     */
    fun botMove(
        state: MemoryMatchState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): MemoryMove {
        val moves = validMoves(state)
        require(moves.isNotEmpty()) { "No legal moves available" }
        rememberVisibleCards(state)
        if (difficulty == BotDifficulty.EASY) return moves.random(random)

        val faceUp = state.cards.filter { it.isFaceUp && !it.isMatched }
        if (faceUp.size == 1) {
            val faceUpIndex = state.cards.indexOf(faceUp[0])
            val partner = seen[faceUp[0].pairId]
                ?.firstOrNull { it != faceUpIndex && !state.cards[it].isMatched && !state.cards[it].isFaceUp }
            if (partner != null) return MemoryMove(partner)
        }
        for ((_, indices) in seen) {
            val available = indices.filter { !state.cards[it].isMatched && !state.cards[it].isFaceUp }
            if (available.size >= 2) return MemoryMove(available.first())
        }
        val unseen = moves.filter { move -> seen.values.none { move.cardIndex in it } }
        return if (unseen.isNotEmpty()) unseen.random(random) else moves.random(random)
    }

    private fun rememberVisibleCards(state: MemoryMatchState) {
        state.cards.forEachIndexed { index, card ->
            if (card.isFaceUp && !card.isMatched) {
                val known = seen.getOrPut(card.pairId) { mutableListOf() }
                if (index !in known) known.add(index)
            }
        }
    }
}
