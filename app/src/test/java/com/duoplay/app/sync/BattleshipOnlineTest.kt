package com.duoplay.app.sync

import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipMove
import com.duoplay.app.domain.engine.PlacedShip
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleshipOnlineTest {

    private val engine = BattleshipEngine()

    private fun fleetOne(): List<PlacedShip> = listOf(
        PlacedShip(ShipType.CARRIER, 0, 0, true),
        PlacedShip(ShipType.BATTLESHIP, 2, 0, true),
        PlacedShip(ShipType.CRUISER, 4, 0, true),
        PlacedShip(ShipType.SUBMARINE, 6, 0, true),
        PlacedShip(ShipType.DESTROYER, 8, 0, true),
    )

    private fun fleetTwo(): List<PlacedShip> = listOf(
        PlacedShip(ShipType.CARRIER, 0, 5, false),
        PlacedShip(ShipType.BATTLESHIP, 0, 7, false),
        PlacedShip(ShipType.CRUISER, 5, 5, true),
        PlacedShip(ShipType.SUBMARINE, 7, 5, true),
        PlacedShip(ShipType.DESTROYER, 9, 0, true),
    )

    @Test
    fun moveToJsonFormat() {
        assertEquals("""{"type":"shot","row":3,"col":4}""", engine.moveToJson(BattleshipMove(3, 4)))
        assertEquals("""{"type":"shot","row":0,"col":0}""", engine.moveToJson(BattleshipMove(0, 0)))
    }

    @Test
    fun moveFromJsonRoundTripForEveryCell() {
        for (row in 0..9) {
            for (col in 0..9) {
                val move = BattleshipMove(row, col)
                assertEquals(move, engine.moveFromJson(engine.moveToJson(move)))
            }
        }
    }

    @Test
    fun moveFromJsonRejectsMalformedPayloads() {
        assertNull(engine.moveFromJson("not json"))
        assertNull(engine.moveFromJson(""))
        assertNull(engine.moveFromJson("{}"))
        assertNull(engine.moveFromJson("""{"type":"shot","row":3}"""))
        assertNull(engine.moveFromJson("""{"type":"shot","row":"3","col":4}"""))
        assertNull(engine.moveFromJson("""{"type":"shot","row":10,"col":4}"""))
        assertNull(engine.moveFromJson("""{"type":"shot","row":3,"col":-1}"""))
        assertNull(engine.moveFromJson("""{"type":"shot","row":3.5,"col":4}"""))
        assertNull(engine.moveFromJson("""{"row":3,"col":4}"""))
        assertNull(engine.moveFromJson(engine.placementToJson(PlayerId.ONE, fleetOne())))
    }

    @Test
    fun placementRoundTrip() {
        val json = engine.placementToJson(PlayerId.ONE, fleetOne())
        val parsed = engine.placementFromJson(json)
        assertEquals(PlayerId.ONE, parsed?.first)
        assertEquals(fleetOne(), parsed?.second)
        val jsonTwo = engine.placementToJson(PlayerId.TWO, fleetTwo())
        assertEquals(PlayerId.TWO to fleetTwo(), engine.placementFromJson(jsonTwo))
    }

    @Test
    fun placementFromJsonRejectsMalformedPlacements() {
        assertNull(engine.placementFromJson("not json"))
        assertNull(engine.placementFromJson(""))
        assertNull(engine.placementFromJson("""{"type":"place","player":"ONE","ships":[]}"""))
        assertNull(engine.placementFromJson("""{"type":"place","player":"THREE","ships":[]}"""))
        assertNull(engine.placementFromJson("""{"type":"place","player":"ONE"}"""))
        // Only four ships.
        val four = fleetOne().take(4)
        assertNull(engine.placementFromJson(engine.placementToJson(PlayerId.ONE, four)))
        // Duplicate ship type.
        val duplicated = fleetOne().toMutableList()
        duplicated[1] = PlacedShip(ShipType.CARRIER, 2, 0, true)
        assertNull(engine.placementFromJson(engine.placementToJson(PlayerId.ONE, duplicated)))
        // Overlapping ships.
        val overlapping = fleetOne().toMutableList()
        overlapping[1] = PlacedShip(ShipType.BATTLESHIP, 0, 2, true)
        assertNull(engine.placementFromJson(engine.placementToJson(PlayerId.ONE, overlapping)))
        // Ship running off the board.
        val offBoard = fleetOne().toMutableList()
        offBoard[0] = PlacedShip(ShipType.CARRIER, 0, 6, true)
        assertNull(engine.placementFromJson(engine.placementToJson(PlayerId.ONE, offBoard)))
        // Unknown ship type and unknown player, hand-written.
        assertNull(
            engine.placementFromJson(
                """{"type":"place","player":"ONE","ships":[{"type":"FRIGATE","row":0,"col":0,"horizontal":true}]}""",
            ),
        )
        assertNull(engine.placementFromJson("""{"type":"shot","row":1,"col":1}"""))
    }

    @Test
    fun applyPlacementValidatesAndLeavesTheOriginalUnchanged() {
        val state = engine.newGame()
        val placed = engine.applyPlacement(state, PlayerId.ONE, fleetOne())
        assertEquals(fleetOne(), placed?.shipsOne)
        assertTrue(state.shipsOne.isEmpty())
        assertNull(engine.applyPlacement(state, PlayerId.ONE, fleetOne().take(4)))
    }

    @Test
    fun hitGrantsAnotherShot() {
        var state = engine.newGame()
        state = engine.applyPlacement(state, PlayerId.ONE, fleetOne())!!
        state = engine.applyPlacement(state, PlayerId.TWO, fleetTwo())!!
        // Player ONE fires at TWO's carrier at (0,5): a hit, so ONE shoots again.
        val (afterHit, result) = engine.shoot(state, BattleshipMove(0, 5))
        assertEquals(com.duoplay.app.domain.engine.ShotResult.HIT, result)
        assertEquals(PlayerId.ONE, afterHit.currentPlayer)
        // A miss at an empty cell passes the turn to TWO.
        val (afterMiss, missResult) = engine.shoot(afterHit, BattleshipMove(9, 9))
        assertEquals(com.duoplay.app.domain.engine.ShotResult.MISS, missResult)
        assertEquals(PlayerId.TWO, afterMiss.currentPlayer)
    }

    @Test
    fun foldingPartnerMovesInOrderReachesTheSameStateOnBothSides() {
        val jsonMoves = listOf(
            engine.placementToJson(PlayerId.ONE, fleetOne()),
            engine.placementToJson(PlayerId.TWO, fleetTwo()),
            engine.moveToJson(BattleshipMove(0, 5)),
            engine.moveToJson(BattleshipMove(9, 9)),
            engine.moveToJson(BattleshipMove(0, 0)),
        )
        fun fold(): com.duoplay.app.domain.engine.BattleshipState {
            var next = engine.newGame()
            for (json in jsonMoves) {
                val placement = engine.placementFromJson(json)
                if (placement != null) {
                    next = engine.applyPlacement(next, placement.first, placement.second)!!
                    continue
                }
                next = engine.applyMove(next, engine.moveFromJson(json)!!)
            }
            return next
        }
        val sideA = fold()
        val sideB = fold()
        assertEquals(sideA, sideB)
        assertEquals(setOf(0 to 5, 9 to 9), sideA.shotsOne)
        assertEquals(setOf(0 to 0), sideA.shotsTwo)
        // ONE hit then missed, TWO hit and keeps the turn.
        assertEquals(PlayerId.TWO, sideA.currentPlayer)
    }

    @Test
    fun replayFromFreshReproducesTheIncrementalBoard() {
        val jsonMoves = listOf(
            engine.placementToJson(PlayerId.ONE, fleetOne()),
            engine.placementToJson(PlayerId.TWO, fleetTwo()),
            engine.moveToJson(BattleshipMove(0, 5)),
            engine.moveToJson(BattleshipMove(9, 9)),
            engine.moveToJson(BattleshipMove(0, 0)),
            engine.moveToJson(BattleshipMove(5, 5)),
        )
        // Incremental play: placements applied, then shots applied onto
        // the live board as they arrive.
        var incremental = engine.newGame()
        for (json in jsonMoves) {
            val placement = engine.placementFromJson(json)
            if (placement != null) {
                incremental = engine.applyPlacement(incremental, placement.first, placement.second)!!
                continue
            }
            incremental = engine.applyMove(incremental, engine.moveFromJson(json)!!)
        }
        // Replay of the whole ordered list from a fresh game.
        var replayed = engine.newGame()
        for (json in jsonMoves) {
            val placement = engine.placementFromJson(json)
            if (placement != null) {
                replayed = engine.applyPlacement(replayed, placement.first, placement.second)!!
                continue
            }
            replayed = engine.applyMove(replayed, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayed)
        assertEquals(setOf(0 to 5, 9 to 9), replayed.shotsOne)
        assertEquals(setOf(0 to 0, 5 to 5), replayed.shotsTwo)
        // Replaying the same list a second time from fresh gives the
        // identical board again.
        var replayedAgain = engine.newGame()
        for (json in jsonMoves) {
            val placement = engine.placementFromJson(json)
            if (placement != null) {
                replayedAgain = engine.applyPlacement(replayedAgain, placement.first, placement.second)!!
                continue
            }
            replayedAgain = engine.applyMove(replayedAgain, engine.moveFromJson(json)!!)
        }
        assertEquals(incremental, replayedAgain)
    }
}
