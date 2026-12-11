package com.duoplay.app.util

import com.duoplay.app.core.util.WinOutcome
import com.duoplay.app.core.util.mapWinResult
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Win-result mapping (Phase 6, Workstream C): every outcome — win,
 * draw and loss — gets a proper full-screen result state, with the
 * hearts the result actually earned (see HeartsEngine).
 */
class WinResultMapperTest {

    @Test
    fun partnerWinNamesWinnerAndAwardsTenHearts() {
        val state = mapWinResult(PlayerId.ONE, GameMode.LOCAL, "Muhammad", "Partner")
        assertEquals(WinOutcome.PLAYER_ONE_WIN, state.outcome)
        assertEquals("Muhammad", state.headlineName)
        assertEquals("wins!", state.headlineAccent)
        assertEquals(PlayerId.ONE, state.winner)
        assertTrue(state.showConfetti)
        assertTrue(state.showTrophy)
        assertEquals(HeartsEngine.WIN_VS_PARTNER, state.heartsEarned)
        assertEquals(10, state.heartsEarned)
    }

    @Test
    fun partnerTwoWinNamesSecondPlayer() {
        val state = mapWinResult(PlayerId.TWO, GameMode.ONLINE, "Muhammad", "Partner")
        assertEquals(WinOutcome.PLAYER_TWO_WIN, state.outcome)
        assertEquals("Partner", state.headlineName)
        assertEquals(PlayerId.TWO, state.winner)
        assertTrue(state.showConfetti)
        assertTrue(state.showTrophy)
        assertEquals(10, state.heartsEarned)
    }

    @Test
    fun humanWinVsBotAwardsFiveHearts() {
        val state = mapWinResult(PlayerId.ONE, GameMode.BOT, "Muhammad", "Partner")
        assertEquals(WinOutcome.PLAYER_ONE_WIN, state.outcome)
        assertEquals("Muhammad", state.headlineName)
        assertTrue(state.showConfetti)
        assertEquals(HeartsEngine.WIN_VS_BOT, state.heartsEarned)
        assertEquals(5, state.heartsEarned)
    }

    @Test
    fun botWinIsALossStateNotAPartnerWin() {
        // The bot plays seat two: a seat-two win in BOT mode is the
        // bot's win, never the partner's name, with no celebration —
        // and the human still earned one heart for playing.
        val state = mapWinResult(PlayerId.TWO, GameMode.BOT, "Muhammad", "Partner")
        assertEquals(WinOutcome.BOT_WIN, state.outcome)
        assertEquals("Bot", state.headlineName)
        assertEquals("wins!", state.headlineAccent)
        assertEquals(PlayerId.TWO, state.winner)
        assertFalse(state.showConfetti)
        assertFalse(state.showTrophy)
        assertEquals(HeartsEngine.LOSS, state.heartsEarned)
        assertEquals(1, state.heartsEarned)
    }

    @Test
    fun drawIsCalmStateWithThreeHearts() {
        val state = mapWinResult(null, GameMode.LOCAL, "Muhammad", "Partner")
        assertEquals(WinOutcome.DRAW, state.outcome)
        assertEquals("It's a draw", state.headlineName)
        assertEquals("", state.headlineAccent)
        assertNull(state.winner)
        assertFalse(state.showConfetti)
        assertFalse(state.showTrophy)
        assertEquals(HeartsEngine.DRAW, state.heartsEarned)
        assertEquals(3, state.heartsEarned)
    }

    @Test
    fun drawInBotModeIsStillADraw() {
        val state = mapWinResult(null, GameMode.BOT, "Muhammad", "Partner")
        assertEquals(WinOutcome.DRAW, state.outcome)
        assertEquals(3, state.heartsEarned)
    }
}
