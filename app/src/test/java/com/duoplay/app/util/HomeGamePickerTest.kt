package com.duoplay.app.util

import com.duoplay.app.core.util.HomeGameGroup
import com.duoplay.app.core.util.homeGameGroup
import com.duoplay.app.core.util.homeLibraryGroups
import com.duoplay.app.core.util.selectFeaturedGame
import com.duoplay.app.core.util.selectQuickDuels
import com.duoplay.app.core.util.totalGames
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home game picker (Phase 6, Workstream C): the featured tile, the two
 * quick-duel tiles and the grouped library are data-driven, and every
 * game appears exactly once across them.
 */
class HomeGamePickerTest {

    @Test
    fun everyGameHasExactlyOneGroup() {
        val groups = GameType.all().groupBy(::homeGameGroup)
        assertEquals(3, groups[HomeGameGroup.QUICK]?.size)
        assertEquals(7, groups[HomeGameGroup.THINKERS]?.size)
        assertEquals(6, groups[HomeGameGroup.WORD_AND_QUIZ]?.size)
        assertEquals(16, groups.values.sumOf { it.size })
    }

    @Test
    fun featuredIsMostPlayedGame() {
        val perGame = mapOf(
            GameType.TIC_TAC_TOE to GameStats(winsOne = 3, winsTwo = 2, draws = 1),
            GameType.GOMOKU to GameStats(winsOne = 1),
        )
        assertEquals(GameType.TIC_TAC_TOE, selectFeaturedGame(perGame, 100))
    }

    @Test
    fun featuredTieGoesToEarliestGameInCatalogue() {
        val perGame = mapOf(
            GameType.GOMOKU to GameStats(winsOne = 2),
            GameType.TIC_TAC_TOE to GameStats(winsOne = 2),
        )
        assertEquals(GameType.TIC_TAC_TOE, selectFeaturedGame(perGame, 100))
    }

    @Test
    fun featuredWithNoGamesIsDailyPickByDayOfYear() {
        // Day 1 picks the first game; the pick rotates one game per day.
        assertEquals(GameType.TIC_TAC_TOE, selectFeaturedGame(emptyMap(), 1))
        assertEquals(GameType.CONNECT_FOUR, selectFeaturedGame(emptyMap(), 2))
        assertEquals(GameType.TIC_TAC_TOE, selectFeaturedGame(emptyMap(), 17))
    }

    @Test
    fun dailyPickWrapsOutOfRangeDays() {
        // Day 0 wraps to the last game's pick (day 16), day 32 to day 16's.
        assertEquals(selectFeaturedGame(emptyMap(), 16), selectFeaturedGame(emptyMap(), 0))
        assertEquals(selectFeaturedGame(emptyMap(), 16), selectFeaturedGame(emptyMap(), 32))
    }

    @Test
    fun quickDuelsAreTheFastGamesExcludingFeatured() {
        val duels = selectQuickDuels(GameType.TIC_TAC_TOE)
        assertEquals(
            listOf(GameType.ROCK_PAPER_SCISSORS, GameType.REACTION_RACE),
            duels,
        )
        assertFalse(duels.contains(GameType.TIC_TAC_TOE))
    }

    @Test
    fun quickDuelsExcludeFeaturedWhenItIsAQuickGame() {
        val duels = selectQuickDuels(GameType.REACTION_RACE)
        assertEquals(
            listOf(GameType.TIC_TAC_TOE, GameType.ROCK_PAPER_SCISSORS),
            duels,
        )
    }

    @Test
    fun libraryGroupsCoverEveryRemainingGameExactlyOnce() {
        val featured = GameType.TIC_TAC_TOE
        val duels = selectQuickDuels(featured)
        val groups = homeLibraryGroups(featured, duels)
        val rows = groups.values.flatten()
        assertEquals(13, rows.size)
        assertEquals(13, rows.toSet().size)
        assertFalse(rows.contains(featured))
        assertTrue(duels.none { it in rows })
        // Thinkers and word & quiz are the only library groups: the
        // quick games are all shown above the library.
        assertFalse(groups.containsKey(HomeGameGroup.QUICK))
        assertEquals(7, groups[HomeGameGroup.THINKERS]?.size)
        assertEquals(6, groups[HomeGameGroup.WORD_AND_QUIZ]?.size)
    }

    @Test
    fun totalGamesCountsWinsAndDraws() {
        assertEquals(6, totalGames(GameStats(winsOne = 3, winsTwo = 2, draws = 1)))
        assertEquals(0, totalGames(GameStats()))
    }
}
