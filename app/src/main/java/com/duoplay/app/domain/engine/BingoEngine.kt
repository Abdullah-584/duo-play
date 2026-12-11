package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.random.Random

/**
 * Bingo Duel. Each player gets a 5x5 card. Columns use the classic
 * ranges B 1-15, I 16-30, N 31-45, G 46-60, O 61-75. The centre
 * square (index 12) is free and counts as marked from the start.
 * Numbers are stored row-major: index = row * 5 + col.
 */
data class BingoCard(
    val numbers: List<Int>,
    val marked: Set<Int> = setOf(0),
) {
    init {
        require(numbers.size == 25) { "A Bingo card must have exactly 25 numbers" }
    }

    /** `marked` holds drawn numbers; the free centre (number 0) is marked by default. */
    fun isMarkedAt(index: Int): Boolean = numbers[index] in marked
}

class BingoEngine {

    fun newCard(seed: Long? = null): BingoCard {
        val random = if (seed != null) Random(seed) else Random.Default
        val numbers = MutableList(25) { 0 }
        for (col in 0 until 5) {
            val start = col * 15 + 1
            val columnNumbers = (start until start + 15).shuffled(random).take(5)
            for (row in 0 until 5) {
                numbers[row * 5 + col] = columnNumbers[row]
            }
        }
        numbers[12] = 0 // Free centre.
        return BingoCard(numbers = numbers, marked = setOf(0))
    }

    fun reset(seed: Long? = null): BingoCard = newCard(seed)

    fun mark(card: BingoCard, number: Int): BingoCard {
        val index = card.numbers.indexOf(number)
        if (index == -1) return card
        return card.copy(marked = card.marked + number)
    }

    fun hasLine(card: BingoCard): Boolean {
        // Rows.
        for (row in 0 until 5) {
            if ((0 until 5).all { col -> card.isMarkedAt(row * 5 + col) }) return true
        }
        // Columns.
        for (col in 0 until 5) {
            if ((0 until 5).all { row -> card.isMarkedAt(row * 5 + col) }) return true
        }
        // Diagonals.
        if ((0 until 5).all { i -> card.isMarkedAt(i * 5 + i) }) return true
        if ((0 until 5).all { i -> card.isMarkedAt(i * 5 + (4 - i)) }) return true
        return false
    }

    fun hasFullHouse(card: BingoCard): Boolean =
        (0 until 25).all { card.isMarkedAt(it) }

    fun markedCount(card: BingoCard): Int = (0 until 25).count { card.isMarkedAt(it) }

    /** Draws a number in 1..75 that has not been drawn yet. */
    fun drawNumber(drawn: Set<Int>, random: Random = Random.Default): Int {
        val remaining = (1..75).filter { it !in drawn }
        require(remaining.isNotEmpty()) { "All 75 Bingo numbers have been drawn" }
        return remaining.random(random)
    }

    // ---- Live online play -------------------------------------------------
    //
    // Bingo Duel is a simultaneous / shared-state game: there is no turn.
    // The host (player ONE) sends the setup envelope as sequence 0, then
    // draws numbers; both devices mark the same numbers on their own
    // cards. A player who completes a line or a full house sends a claim;
    // the first valid claim in sequence order wins the game.
    //
    // Payloads (the "type" field tells them apart; extra fields are
    // ignored by the parsers):
    //   setup  {"type":"setup","seed":123}
    //   draw   {"type":"draw","number":42}
    //   claim  {"type":"claim","kind":"line","player":1}
    //          kind is "line" or "fullhouse"; "player" is the slot (1 or 2)
    //          of the player whose card completed, because a LiveMove's
    //          playerId is a profile id the screen cannot map to a slot,
    //          so the claim stamps the claimant's slot explicitly.
    //
    // Shared derivation (identical on both devices, so both agree):
    //   cardOne = newCard(seed), cardTwo = newCard(seed + 1).
    //   The draw order is the sequence produced by calling drawNumber
    //   repeatedly with a single Random(seed); the host draws the next
    //   number in that order with nextDraw(seed, drawn).

    /** A claim kind: a completed row, column or diagonal, or a full card. */
    enum class BingoClaimKind { LINE, FULL_HOUSE }

    /** One online Bingo payload. */
    sealed interface BingoOnlineMove {
        data class Setup(val seed: Long) : BingoOnlineMove
        data class Draw(val number: Int) : BingoOnlineMove
        data class Claim(val kind: BingoClaimKind, val player: PlayerId) : BingoOnlineMove
    }

    /**
     * Encodes an online payload as the LiveMove JSON, following
     * [TicTacToeEngine.moveToJson].
     */
    fun moveToJson(move: BingoOnlineMove): String = when (move) {
        is BingoOnlineMove.Setup -> """{"type":"setup","seed":${move.seed}}"""
        is BingoOnlineMove.Draw -> """{"type":"draw","number":${move.number}}"""
        is BingoOnlineMove.Claim -> {
            val kind = if (move.kind == BingoClaimKind.LINE) "line" else "fullhouse"
            val player = if (move.player == PlayerId.ONE) 1 else 2
            """{"type":"claim","kind":"$kind","player":$player}"""
        }
    }

    /** Builds the setup envelope for [seed]. */
    fun setupJson(seed: Long): String = moveToJson(BingoOnlineMove.Setup(seed))

    /** Builds a draw payload for [number]. */
    fun drawJson(number: Int): String = moveToJson(BingoOnlineMove.Draw(number))

    /** Builds a claim payload for [player] with [kind]. */
    fun claimJson(kind: BingoClaimKind, player: PlayerId): String =
        moveToJson(BingoOnlineMove.Claim(kind, player))

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or unknown type, a missing or
     * non-numeric seed, a draw number outside 1..75, an unknown claim
     * kind, or a player slot other than 1 or 2, so a corrupt payload
     * can never crash a game.
     */
    fun moveFromJson(moveJson: String): BingoOnlineMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.contentOrNull() ?: return null
        return when (type) {
            "setup" -> {
                val seed = obj["seed"]?.jsonPrimitive?.longOrNull ?: return null
                BingoOnlineMove.Setup(seed)
            }
            "draw" -> {
                val number = obj["number"]?.jsonPrimitive?.intOrNull ?: return null
                if (number !in 1..75) return null
                BingoOnlineMove.Draw(number)
            }
            "claim" -> {
                val kind = when (obj["kind"]?.jsonPrimitive?.contentOrNull()) {
                    "line" -> BingoClaimKind.LINE
                    "fullhouse" -> BingoClaimKind.FULL_HOUSE
                    else -> return null
                }
                val player = when (obj["player"]?.jsonPrimitive?.intOrNull) {
                    1 -> PlayerId.ONE
                    2 -> PlayerId.TWO
                    else -> return null
                }
                BingoOnlineMove.Claim(kind, player)
            }
            else -> null
        }
    }

    /** The two cards for an online game: cardOne from [seed], cardTwo from seed + 1. */
    fun cardsForSeed(seed: Long): Pair<BingoCard, BingoCard> =
        newCard(seed) to newCard(seed + 1)

    /**
     * The full deterministic draw order for [seed]: the 75 numbers in
     * the order repeated [drawNumber] calls with a single Random(seed)
     * produce them. The host draws the next number in this order, so
     * both devices can reproduce the same draws from the seed alone.
     */
    fun drawOrder(seed: Long): List<Int> {
        val random = Random(seed)
        val drawn = mutableSetOf<Int>()
        val order = mutableListOf<Int>()
        while (drawn.size < 75) {
            val number = drawNumber(drawn, random)
            drawn += number
            order += number
        }
        return order
    }

    /** The next number the host draws: the first in [drawOrder] not yet drawn, or null. */
    fun nextDraw(seed: Long, drawn: Set<Int>): Int? =
        drawOrder(seed).firstOrNull { it !in drawn }

    /** Points for a winning claim: a line scores 1, a full house scores 2. */
    fun pointsForClaim(kind: BingoClaimKind): Int =
        if (kind == BingoClaimKind.FULL_HOUSE) 2 else 1

    /**
     * The shared online state, rebuilt by folding the ordered move list
     * from the start. [claimWinner] is the first player whose claim was
     * valid at the moment it arrived in sequence order; later claims are
     * ignored, so both devices agree on the winner from the move list
     * alone, never from local timing.
     */
    data class BingoOnlineState(
        val seed: Long? = null,
        val cardOne: BingoCard? = null,
        val cardTwo: BingoCard? = null,
        val drawn: Set<Int> = emptySet(),
        /** The last drawn number in draw order, or null before any draw. */
        val lastDrawn: Int? = null,
        val claimWinner: PlayerId? = null,
        val claimKind: BingoClaimKind? = null,
    ) {
        /** Points for the winner's claim (0 while nobody has won). */
        val winnerPoints: Int
            get() = if (claimWinner == null || claimKind == null) 0 else {
                if (claimKind == BingoClaimKind.FULL_HOUSE) 2 else 1
            }
        val scoreOne: Int get() = if (claimWinner == PlayerId.ONE) winnerPoints else 0
        val scoreTwo: Int get() = if (claimWinner == PlayerId.TWO) winnerPoints else 0
        val isOver: Boolean get() = claimWinner != null
    }

    /**
     * Folds the ordered LiveMove payloads of one online match into the
     * shared state. Setup must come first (later setups are ignored);
     * draws mark both cards; a claim only wins when the claimant's card
     * really has that line or full house with the numbers drawn so far.
     * Malformed payloads and draws of numbers already drawn are skipped.
     */
    fun foldOnlineMoves(moveJsons: List<String>): BingoOnlineState {
        var state = BingoOnlineState()
        for (json in moveJsons) {
            val move = moveFromJson(json) ?: continue
            when (move) {
                is BingoOnlineMove.Setup -> {
                    if (state.seed == null) {
                        val (one, two) = cardsForSeed(move.seed)
                        state = BingoOnlineState(seed = move.seed, cardOne = one, cardTwo = two)
                    }
                }
                is BingoOnlineMove.Draw -> {
                    val one = state.cardOne ?: continue
                    val two = state.cardTwo ?: continue
                    if (move.number in state.drawn) continue
                    state = state.copy(
                        cardOne = mark(one, move.number),
                        cardTwo = mark(two, move.number),
                        drawn = state.drawn + move.number,
                        lastDrawn = move.number,
                    )
                }
                is BingoOnlineMove.Claim -> {
                    if (state.claimWinner != null) continue
                    val card = if (move.player == PlayerId.ONE) state.cardOne else state.cardTwo
                    if (card == null) continue
                    val valid = when (move.kind) {
                        BingoClaimKind.LINE -> hasLine(card)
                        BingoClaimKind.FULL_HOUSE -> hasFullHouse(card)
                    }
                    if (valid) state = state.copy(claimWinner = move.player, claimKind = move.kind)
                }
            }
        }
        return state
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull(): String? =
        if (isString) content else null
}
