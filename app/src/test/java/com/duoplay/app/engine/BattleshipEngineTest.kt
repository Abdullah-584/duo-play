package com.duoplay.app.engine

import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipMove
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.engine.ShotResult
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BattleshipEngineTest {

    private val engine = BattleshipEngine()

    /** Every cell occupied by TWO's fleet when placed by [placeAllShipsForTwo]. */
    private val fleetCells: List<Pair<Int, Int>> = listOf(
        0 to 0, 0 to 1, 0 to 2, 0 to 3, 0 to 4,
        1 to 0, 1 to 1, 1 to 2, 1 to 3,
        2 to 0, 2 to 1, 2 to 2,
        3 to 0, 3 to 1, 3 to 2,
        4 to 0, 4 to 1,
    )

    /** ONE fires at every fleet cell. All are hits, so ONE keeps the turn throughout. */
    private fun sinkFleet(state: com.duoplay.app.domain.engine.BattleshipState): com.duoplay.app.domain.engine.BattleshipState {
        var current = state
        for ((row, col) in fleetCells) {
            val (next, _) = engine.shoot(current, BattleshipMove(row, col))
            current = next
        }
        return current
    }

    private fun placeAllShipsForTwo(state: com.duoplay.app.domain.engine.BattleshipState) {
        assertTrue(engine.placeShip(state, PlayerId.TWO, ShipType.CARRIER, 0, 0, true))
        assertTrue(engine.placeShip(state, PlayerId.TWO, ShipType.BATTLESHIP, 1, 0, true))
        assertTrue(engine.placeShip(state, PlayerId.TWO, ShipType.CRUISER, 2, 0, true))
        assertTrue(engine.placeShip(state, PlayerId.TWO, ShipType.SUBMARINE, 3, 0, true))
        assertTrue(engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 4, 0, true))
    }

    @Test
    fun placeShipSucceedsInsideBoard() {
        val state = engine.newGame()
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.CARRIER, 0, 0, true))
        assertEquals(1, state.shipsOne.size)
        assertEquals(ShipType.CARRIER, state.shipsOne[0].type)
        assertEquals(listOf(0 to 0, 0 to 1, 0 to 2, 0 to 3, 0 to 4), state.shipsOne[0].cells())
    }

    @Test
    fun placeShipVerticalSucceeds() {
        val state = engine.newGame()
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, 8, 9, false))
        assertEquals(listOf(8 to 9, 9 to 9), state.shipsOne[0].cells())
    }

    @Test
    fun placeShipOutOfBoundsRejected() {
        val state = engine.newGame()
        assertFalse(engine.placeShip(state, PlayerId.ONE, ShipType.CARRIER, 0, 6, true))
        assertFalse(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, 9, 9, false))
        assertFalse(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, -1, 0, true))
        assertEquals(0, state.shipsOne.size)
    }

    @Test
    fun placeShipOverlapRejected() {
        val state = engine.newGame()
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.CARRIER, 0, 0, true))
        assertFalse(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, 0, 4, false))
        assertEquals(1, state.shipsOne.size)
    }

    @Test
    fun placeShipDuplicateTypeRejected() {
        val state = engine.newGame()
        assertTrue(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, 0, 0, true))
        assertFalse(engine.placeShip(state, PlayerId.ONE, ShipType.DESTROYER, 5, 5, true))
        assertEquals(1, state.shipsOne.size)
    }

    @Test
    fun missPassesTurn() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val (after, result) = engine.shoot(state, BattleshipMove(0, 0))
        assertEquals(ShotResult.MISS, result)
        assertEquals(PlayerId.TWO, after.currentPlayer)
        assertTrue(0 to 0 in after.shotsOne)
    }

    @Test
    fun hitGrantsAnotherShot() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val (after, result) = engine.shoot(state, BattleshipMove(5, 5))
        assertEquals(ShotResult.HIT, result)
        assertEquals(PlayerId.ONE, after.currentPlayer)
    }

    @Test
    fun sinkingShipReturnsSunk() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val (first, firstResult) = engine.shoot(state, BattleshipMove(5, 5))
        assertEquals(ShotResult.HIT, firstResult)
        val (_, secondResult) = engine.shoot(first, BattleshipMove(5, 6))
        assertEquals(ShotResult.SUNK, secondResult)
    }

    @Test
    fun repeatedShotRejected() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val (after, _) = engine.shoot(state, BattleshipMove(0, 0))
        // It is now TWO's turn; use applyMove on a state where ONE shoots again.
        val replay = engine.shoot(state, BattleshipMove(0, 0))
        assertEquals(ShotResult.MISS, replay.second)
        val (again, againResult) = engine.shoot(replay.first.copy(currentPlayer = PlayerId.ONE), BattleshipMove(0, 0))
        assertEquals(ShotResult.ALREADY, againResult)
        assertEquals(replay.first.shotsOne, again.shotsOne)
        assertEquals(after, replay.first)
    }

    @Test
    fun applyMoveOnRepeatedShotLeavesStateUnchanged() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val afterFirst = engine.applyMove(state, BattleshipMove(0, 0))
        val backToOne = afterFirst.copy(currentPlayer = PlayerId.ONE)
        assertEquals(backToOne, engine.applyMove(backToOne, BattleshipMove(0, 0)))
    }

    @Test
    fun allShipsSunkAfterWholeFleetHit() {
        val state = engine.newGame()
        placeAllShipsForTwo(state)
        assertFalse(engine.allShipsSunk(state, PlayerId.TWO))
        val current = sinkFleet(state)
        assertTrue(engine.allShipsSunk(current, PlayerId.TWO))
        assertFalse(engine.allShipsSunk(current, PlayerId.ONE))
    }

    @Test
    fun winnerWhenFleetSunk() {
        val state = engine.newGame()
        placeAllShipsForTwo(state)
        val current = sinkFleet(state)
        assertEquals(PlayerId.ONE, engine.winner(current))
        assertEquals(PlayerId.ONE, current.winner)
        assertFalse(engine.isDraw(current))
    }

    @Test
    fun noWinnerBeforeFleetSunk() {
        val state = engine.newGame()
        placeAllShipsForTwo(state)
        assertNull(engine.winner(state))
    }

    @Test
    fun botMoveIsLegalAndUnshot() {
        for (difficulty in BotDifficulty.entries) {
            val state = engine.newGame()
            engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
            val move = engine.botMove(state, difficulty, Random(9))
            assertTrue(engine.validMoves(state).contains(move))
            assertFalse(move.row to move.col in state.shotsOne)
        }
    }

    @Test
    fun botHuntsAdjacentToHit() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val (afterHit, _) = engine.shoot(state, BattleshipMove(5, 5))
        val move = engine.botMove(afterHit, BotDifficulty.HARD, Random(9))
        val neighbours = setOf(4 to 5, 6 to 5, 5 to 4, 5 to 6)
        assertTrue("${move.row} to ${move.col}", move.row to move.col in neighbours)
    }

    @Test
    fun newGameResetsState() {
        val state = engine.newGame()
        engine.placeShip(state, PlayerId.ONE, ShipType.CARRIER, 0, 0, true)
        engine.placeShip(state, PlayerId.TWO, ShipType.DESTROYER, 5, 5, true)
        val after = engine.applyMove(state, BattleshipMove(5, 5))
        assertTrue(after.shotsOne.isNotEmpty())
        val fresh = engine.newGame()
        assertTrue(fresh.shotsOne.isEmpty())
        assertTrue(fresh.shotsTwo.isEmpty())
        assertTrue(fresh.shipsOne.isEmpty())
        assertTrue(fresh.shipsTwo.isEmpty())
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertNull(fresh.winner)
        assertEquals(100, engine.validMoves(fresh).size)
    }
}
