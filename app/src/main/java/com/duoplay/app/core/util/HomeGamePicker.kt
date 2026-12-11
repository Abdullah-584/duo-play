package com.duoplay.app.core.util

import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType

/**
 * Home game picker (Phase 6, Workstream C). Pure Kotlin, no Android
 * imports, so the standalone unit-test suite can assert the selection.
 *
 * Home mixes one wide featured tile, two medium duel tiles and list
 * rows grouped by type — never a grid of identical rounded cards
 * (DESIGN_NOTE.md). Every slot is data-driven, not a fixed ad:
 *
 * - Featured: the most-played game when any game has been played
 *   (ties go to the earliest game in the catalogue, so the pick is
 *   stable); otherwise a daily pick that rotates with the day of year.
 * - Quick duels: the fastest games (the 2-minute games) other than
 *   the featured one.
 * - Library: the remaining games, grouped by type as list rows.
 */

/** Library groups on Home. */
enum class HomeGameGroup {
    QUICK,
    THINKERS,
    WORD_AND_QUIZ,
}

/** Which Home group a game belongs to. */
fun homeGameGroup(game: GameType): HomeGameGroup = when (game) {
    GameType.TIC_TAC_TOE,
    GameType.ROCK_PAPER_SCISSORS,
    GameType.REACTION_RACE -> HomeGameGroup.QUICK

    GameType.CONNECT_FOUR,
    GameType.MEMORY_MATCH,
    GameType.DOTS_AND_BOXES,
    GameType.GOMOKU,
    GameType.BATTLESHIP,
    GameType.CHECKERS,
    GameType.REVERSI -> HomeGameGroup.THINKERS

    GameType.QUIZ_DUEL,
    GameType.WORD_DUEL,
    GameType.HANGMAN_DUEL,
    GameType.BINGO_DUEL,
    GameType.DRAW_AND_GUESS,
    GameType.COUPLE_QUIZ -> HomeGameGroup.WORD_AND_QUIZ
}

/** Total finished games in one game's stats (wins + draws). */
fun totalGames(stats: GameStats): Int = stats.winsOne + stats.winsTwo + stats.draws

/**
 * The featured game: the most-played game when [perGame] holds any
 * finished game, otherwise the daily pick for [dayOfYear] (1-based;
 * out-of-range values wrap, so the pick never crashes).
 */
fun selectFeaturedGame(perGame: Map<GameType, GameStats>, dayOfYear: Int): GameType {
    val mostPlayed = GameType.all()
        .map { it to (perGame[it]?.let(::totalGames) ?: 0) }
        .filter { it.second > 0 }
        .maxByOrNull { it.second }
    if (mostPlayed != null) return mostPlayed.first
    val all = GameType.all()
    val index = ((dayOfYear - 1) % all.size + all.size) % all.size
    return all[index]
}

/** The two quick-duel tiles: the fastest games other than the featured one. */
fun selectQuickDuels(featured: GameType): List<GameType> =
    GameType.all()
        .filter { it != featured && homeGameGroup(it) == HomeGameGroup.QUICK }
        .take(2)

/**
 * Library rows, grouped by type, excluding the featured game and the
 * quick-duel tiles. Every game appears exactly once across the
 * featured tile, the duels and these groups.
 */
fun homeLibraryGroups(
    featured: GameType,
    quickDuels: List<GameType>,
): Map<HomeGameGroup, List<GameType>> {
    val shown = setOf(featured) + quickDuels
    return GameType.all()
        .filter { it !in shown }
        .groupBy(::homeGameGroup)
        .filterValues { it.isNotEmpty() }
}
