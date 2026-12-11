package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase 4 item 3: [HeartsEngine] must never credit the partner for a
 * bot game. In BOT mode the bot plays the player-two seat, so only the
 * human (player one) earns hearts — the partner earns 0 however the
 * bot game ends. (The live award call sites already restrict BOT
 * awards to the human; this guards direct callers too.)
 */
class HeartsEngineBotPartnerTest {

    private val pair = Pair(id = "pair1", playerOneId = "p1", playerTwoId = "p2", inviteCode = "CODE")

    private fun record(winnerId: String?, mode: GameMode = GameMode.BOT): MatchRecord =
        MatchRecord(
            id = "m1",
            pairId = "pair1",
            gameType = GameType.TIC_TAC_TOE,
            winnerId = winnerId,
            playedAtEpochMs = 1000L,
            mode = mode,
        )

    @Test
    fun partnerEarnsZeroWhenBotWins() {
        assertEquals(0, HeartsEngine.heartsForMatch(record("p2"), "p2", pair))
    }

    @Test
    fun partnerEarnsZeroWhenHumanWinsVsBot() {
        assertEquals(0, HeartsEngine.heartsForMatch(record("p1"), "p2", pair))
    }

    @Test
    fun partnerEarnsZeroOnDrawVsBot() {
        assertEquals(0, HeartsEngine.heartsForMatch(record(null), "p2", pair))
    }

    @Test
    fun partnerEarnsZeroInDemoPlay() {
        // No pair row: slot "TWO" is the bot, not a partner.
        assertEquals(0, HeartsEngine.heartsForMatch(record("TWO"), "TWO", null))
        assertEquals(0, HeartsEngine.heartsForMatch(record("TWO"), "p2", null))
    }

    @Test
    fun humanStillEarnsVsBot() {
        assertEquals(5, HeartsEngine.heartsForMatch(record("p1"), "p1", pair))
        assertEquals("bot_win", HeartsEngine.reasonForMatch(record("p1"), "p1", pair))
        assertEquals(1, HeartsEngine.heartsForMatch(record("p2"), "p1", pair))
        assertEquals("match_loss", HeartsEngine.reasonForMatch(record("p2"), "p1", pair))
        assertEquals(3, HeartsEngine.heartsForMatch(record(null), "p1", pair))
    }

    @Test
    fun humanWinBySlotInDemoPlayStillEarns() {
        assertEquals(5, HeartsEngine.heartsForMatch(record("ONE"), "ONE", null))
    }

    @Test
    fun partnerGamesUnaffected() {
        // Regression guard: LOCAL/ONLINE awards are unchanged.
        assertEquals(10, HeartsEngine.heartsForMatch(record("p2", GameMode.LOCAL), "p2", pair))
        assertEquals(1, HeartsEngine.heartsForMatch(record("p1", GameMode.LOCAL), "p2", pair))
        assertEquals(3, HeartsEngine.heartsForMatch(record(null, GameMode.LOCAL), "p2", pair))
    }
}
