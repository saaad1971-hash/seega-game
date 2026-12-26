package com.seega.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SeegaEngineTest {

    @Test
    fun placementTransitionsToMovementWhenSixPiecesPlaced() {
        val engine = SeegaEngine(GameRules(allowWinDuringPlacement = true))
        // Non-winning alternating placements
        assertTrue(engine.applyMove(Move(-1, 0))) // H
        assertTrue(engine.applyMove(Move(-1, 1))) // A
        assertTrue(engine.applyMove(Move(-1, 4))) // H
        assertTrue(engine.applyMove(Move(-1, 8))) // A
        assertTrue(engine.applyMove(Move(-1, 3))) // H
        assertTrue(engine.applyMove(Move(-1, 6))) // A

        assertEquals(Phase.MOVEMENT, engine.phase)
        assertEquals(Player.HUMAN, engine.currentPlayer)
        assertEquals(0, engine.remainingToPlace(Player.HUMAN))
        assertEquals(0, engine.remainingToPlace(Player.AI))
    }

    @Test
    fun detectsWinDuringPlacement() {
        val engine = SeegaEngine(GameRules(allowWinDuringPlacement = true))
        assertTrue(engine.applyMove(Move(-1, 0))) // H
        assertTrue(engine.applyMove(Move(-1, 3))) // A
        assertTrue(engine.applyMove(Move(-1, 1))) // H
        assertTrue(engine.applyMove(Move(-1, 4))) // A
        assertTrue(engine.applyMove(Move(-1, 2))) // H wins top row

        assertEquals(Phase.GAME_OVER, engine.phase)
        assertEquals(GameResult.HUMAN_WIN, engine.result)
        assertNotNull(engine.winningLine)
    }

    @Test
    fun orthogonalVsDiagonalAdjacency() {
        assertTrue(SeegaEngine.isAdjacent(0, 1, allowDiagonal = false))
        assertFalse(SeegaEngine.isAdjacent(0, 4, allowDiagonal = false))
        assertTrue(SeegaEngine.isAdjacent(0, 4, allowDiagonal = true))
        assertFalse(SeegaEngine.isAdjacent(1, 3, allowDiagonal = true)) // edge-to-edge diagonal not through center
    }

    @Test
    fun hardAiBlocksImmediateHumanWin() {
        val engine = SeegaEngine(GameRules(allowWinDuringPlacement = true))
        assertTrue(engine.applyMove(Move(-1, 0))) // H
        assertTrue(engine.applyMove(Move(-1, 4))) // A
        assertTrue(engine.applyMove(Move(-1, 2))) // H threatens cell 1!

        val ai = SeegaAI(Random(42))
        val move = ai.chooseMove(engine, Difficulty.HARD)
        assertNotNull(move)
        assertEquals(1, move!!.to)
    }

    @Test
    fun disallowWinDuringPlacementFiltersWinningMoves() {
        val engine = SeegaEngine(GameRules(allowWinDuringPlacement = false))
        assertTrue(engine.applyMove(Move(-1, 0))) // H
        assertTrue(engine.applyMove(Move(-1, 3))) // A
        assertTrue(engine.applyMove(Move(-1, 1))) // H
        assertTrue(engine.applyMove(Move(-1, 4))) // A

        val moves = engine.getLegalMoves(Player.HUMAN)
        assertFalse(moves.any { it.to == 2 })
    }

    @Test
    fun undoRestoresPreviousTurn() {
        val engine = SeegaEngine()
        engine.pushUndoCheckpoint()
        assertTrue(engine.applyMove(Move(-1, 4)))
        assertEquals(1, engine.humanPlaced)
        assertTrue(engine.undoLastHumanTurn())
        assertEquals(0, engine.humanPlaced)
        assertEquals(Player.EMPTY.value, engine.board[4])
    }
}
