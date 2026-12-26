package com.seega.game

import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class SeegaAI(private val random: Random = Random.Default) {

    companion object {
        private const val WIN_SCORE = 10_000
        private const val MAX_DEPTH_HARD = 7
        private const val MAX_DEPTH_MEDIUM = 2
    }

    fun chooseMove(engine: SeegaEngine, difficulty: Difficulty): Move? {
        val legal = engine.getLegalMoves(Player.AI)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal[0]

        return when (difficulty) {
            Difficulty.EASY -> chooseEasy(engine, legal)
            Difficulty.MEDIUM -> chooseMedium(engine, legal)
            Difficulty.HARD -> chooseHard(engine, legal)
        }
    }

    private fun chooseEasy(engine: SeegaEngine, legal: List<Move>): Move {
        // Occasionally take an immediate win (30%) so easy mode feels natural, not broken.
        if (random.nextFloat() < 0.30f) {
            val winMove = findImmediateWin(engine, Player.AI, legal)
            if (winMove != null) return winMove
        }
        return legal[random.nextInt(legal.size)]
    }

    private fun chooseMedium(engine: SeegaEngine, legal: List<Move>): Move {
        // 1. Win immediately if allowed.
        val winMove = findImmediateWin(engine, Player.AI, legal)
        if (winMove != null) return winMove

        // 2. Block human immediate win if possible (85% chance).
        if (random.nextFloat() < 0.85f) {
            val block = findBestBlockingMove(engine, legal)
            if (block != null) return block
        }

        // 3. Shallow heuristic search with small noise for variety.
        val stateCounts = engine.getStateCountsCopy()
        var bestScore = Int.MIN_VALUE
        var bestMoves = ArrayList<Move>()
        for (move in legal) {
            val score = evaluateAfterMove(engine, move, stateCounts, MAX_DEPTH_MEDIUM) +
                random.nextInt(-18, 19)
            if (score > bestScore) {
                bestScore = score
                bestMoves = arrayListOf(move)
            } else if (score == bestScore) {
                bestMoves.add(move)
            }
        }
        return bestMoves[random.nextInt(bestMoves.size)]
    }

    private fun chooseHard(engine: SeegaEngine, legal: List<Move>): Move {
        // Immediate win check
        val winMove = findImmediateWin(engine, Player.AI, legal)
        if (winMove != null) return winMove

        val stateCounts = engine.getStateCountsCopy()
        var bestScore = Int.MIN_VALUE
        var bestMoves = ArrayList<Move>()

        // Order moves for faster alpha-beta pruning (prefer center & threats)
        val ordered = legal.sortedByDescending { moveOrderingHint(it) }

        for (move in ordered) {
            val score = evaluateAfterMove(engine, move, stateCounts, MAX_DEPTH_HARD)
            if (score > bestScore) {
                bestScore = score
                bestMoves = arrayListOf(move)
            } else if (score == bestScore) {
                bestMoves.add(move)
            }
        }
        return bestMoves[random.nextInt(bestMoves.size)]
    }

    private fun findImmediateWin(engine: SeegaEngine, player: Player, legal: List<Move>): Move? {
        val board = engine.board.copyOf()
        val isPlacement = engine.phase == Phase.PLACEMENT
        if (isPlacement && !engine.rules.allowWinDuringPlacement) return null

        for (m in legal) {
            val prevFrom = if (!m.isPlacement) board[m.from] else 0
            if (!m.isPlacement) board[m.from] = Player.EMPTY.value
            board[m.to] = player.value
            val won = SeegaEngine.findWinningLine(board, player) != null
            board[m.to] = Player.EMPTY.value
            if (!m.isPlacement) board[m.from] = prevFrom
            if (won) return m
        }
        return null
    }

    private fun findBestBlockingMove(engine: SeegaEngine, legal: List<Move>): Move? {
        val baseBoard = engine.board.copyOf()
        val aiPlaced = engine.aiPlaced
        val humanPlaced = engine.humanPlaced
        val rules = engine.rules

        // If human has no immediate winning move right now, no need to block.
        val humanNow = SeegaEngine.getLegalMovesForState(
            baseBoard, Player.HUMAN, humanPlaced, aiPlaced, rules
        )
        val humanHasThreat = humanNow.any { hm ->
            val canWin = (humanPlaced == SeegaEngine.PIECES_PER_PLAYER) || rules.allowWinDuringPlacement
            if (!canWin) return@any false
            val copy = baseBoard.copyOf()
            if (!hm.isPlacement) copy[hm.from] = Player.EMPTY.value
            copy[hm.to] = Player.HUMAN.value
            SeegaEngine.findWinningLine(copy, Player.HUMAN) != null
        }
        if (!humanHasThreat) return null

        // Return a move that removes all immediate human wins.
        for (m in legal) {
            val copy = baseBoard.copyOf()
            var nextAiPlaced = aiPlaced
            if (m.isPlacement) {
                copy[m.to] = Player.AI.value
                nextAiPlaced++
            } else {
                copy[m.from] = Player.EMPTY.value
                copy[m.to] = Player.AI.value
            }
            val humanReplies = SeegaEngine.getLegalMovesForState(
                copy, Player.HUMAN, humanPlaced, nextAiPlaced, rules
            )
            val stillWins = humanReplies.any { hm ->
                val canWin = (humanPlaced == SeegaEngine.PIECES_PER_PLAYER) || rules.allowWinDuringPlacement
                if (!canWin) return@any false
                val b2 = copy.copyOf()
                if (!hm.isPlacement) b2[hm.from] = Player.EMPTY.value
                b2[hm.to] = Player.HUMAN.value
                SeegaEngine.findWinningLine(b2, Player.HUMAN) != null
            }
            if (!stillWins) return m
        }
        return null
    }

    private fun evaluateAfterMove(
        engine: SeegaEngine,
        move: Move,
        baseStateCounts: Map<String, Int>,
        maxDepth: Int
    ): Int {
        val board = engine.board.copyOf()
        var humanPlaced = engine.humanPlaced
        var aiPlaced = engine.aiPlaced
        val rules = engine.rules
        val wasPlacement = aiPlaced < SeegaEngine.PIECES_PER_PLAYER

        if (move.isPlacement) {
            board[move.to] = Player.AI.value
            aiPlaced++
        } else {
            board[move.from] = Player.EMPTY.value
            board[move.to] = Player.AI.value
        }

        if ((!wasPlacement || rules.allowWinDuringPlacement) &&
            SeegaEngine.findWinningLine(board, Player.AI) != null
        ) {
            return WIN_SCORE
        }

        val counts = HashMap(baseStateCounts)
        if (humanPlaced == SeegaEngine.PIECES_PER_PLAYER && aiPlaced == SeegaEngine.PIECES_PER_PLAYER) {
            val key = SeegaEngine.stateKey(board, Player.HUMAN)
            val nextCount = (counts[key] ?: 0) + 1
            if (nextCount >= 3) {
                return -25 // slight penalty for repeating into a draw when AI can press
            }
            counts[key] = nextCount
        }

        return minimax(
            board = board,
            turn = Player.HUMAN,
            humanPlaced = humanPlaced,
            aiPlaced = aiPlaced,
            rules = rules,
            depth = maxDepth - 1,
            alpha = Int.MIN_VALUE / 2,
            beta = Int.MAX_VALUE / 2,
            ply = 1,
            stateCounts = counts
        )
    }

    private fun minimax(
        board: IntArray,
        turn: Player,
        humanPlaced: Int,
        aiPlaced: Int,
        rules: GameRules,
        depth: Int,
        alpha: Int,
        beta: Int,
        ply: Int,
        stateCounts: HashMap<String, Int>
    ): Int {
        if (depth <= 0) {
            return evaluateBoard(board, humanPlaced, aiPlaced, rules)
        }

        val legal = SeegaEngine.getLegalMovesForState(board, turn, humanPlaced, aiPlaced, rules)
        if (legal.isEmpty()) {
            return 0 // Draw (blocked)
        }

        val isMaximizing = turn == Player.AI
        var a = alpha
        var b = beta
        var best = if (isMaximizing) Int.MIN_VALUE / 2 else Int.MAX_VALUE / 2

        val ordered = if (depth >= 3) legal.sortedByDescending { moveOrderingHint(it) } else legal

        for (move in ordered) {
            val prevFrom = if (!move.isPlacement) board[move.from] else 0
            val wasPlacement = if (turn == Player.HUMAN) {
                humanPlaced < SeegaEngine.PIECES_PER_PLAYER
            } else {
                aiPlaced < SeegaEngine.PIECES_PER_PLAYER
            }

            var nextH = humanPlaced
            var nextA = aiPlaced
            if (move.isPlacement) {
                board[move.to] = turn.value
                if (turn == Player.HUMAN) nextH++ else nextA++
            } else {
                board[move.from] = Player.EMPTY.value
                board[move.to] = turn.value
            }

            val score: Int
            val canWin = !wasPlacement || rules.allowWinDuringPlacement
            if (canWin && SeegaEngine.findWinningLine(board, turn) != null) {
                score = if (isMaximizing) WIN_SCORE - ply * 10 else -WIN_SCORE + ply * 10
            } else {
                val nextTurn = turn.opponent()
                val trackRepetition = nextH == SeegaEngine.PIECES_PER_PLAYER &&
                    nextA == SeegaEngine.PIECES_PER_PLAYER
                var addedKey: String? = null
                var drawRep = false

                if (trackRepetition) {
                    val key = SeegaEngine.stateKey(board, nextTurn)
                    val c = (stateCounts[key] ?: 0) + 1
                    stateCounts[key] = c
                    addedKey = key
                    if (c >= 3) drawRep = true
                }

                score = if (drawRep) {
                    0
                } else {
                    minimax(
                        board = board,
                        turn = nextTurn,
                        humanPlaced = nextH,
                        aiPlaced = nextA,
                        rules = rules,
                        depth = depth - 1,
                        alpha = a,
                        beta = b,
                        ply = ply + 1,
                        stateCounts = stateCounts
                    )
                }

                if (addedKey != null) {
                    val prev = (stateCounts[addedKey] ?: 1) - 1
                    if (prev <= 0) stateCounts.remove(addedKey) else stateCounts[addedKey] = prev
                }
            }

            // Undo move in-place
            board[move.to] = Player.EMPTY.value
            if (!move.isPlacement) board[move.from] = prevFrom

            if (isMaximizing) {
                best = max(best, score)
                a = max(a, best)
            } else {
                best = min(best, score)
                b = min(b, best)
            }
            if (b <= a) break
        }
        return best
    }

    private fun evaluateBoard(
        board: IntArray,
        humanPlaced: Int,
        aiPlaced: Int,
        rules: GameRules
    ): Int {
        var score = 0

        // Line potential: 2-in-a-row with 1 empty is strong
        for (line in SeegaEngine.WIN_LINES) {
            var aiCount = 0
            var humanCount = 0
            for (idx in line) {
                when (board[idx]) {
                    Player.AI.value -> aiCount++
                    Player.HUMAN.value -> humanCount++
                }
            }
            if (aiCount > 0 && humanCount == 0) {
                score += when (aiCount) {
                    2 -> 70
                    1 -> 10
                    else -> 0
                }
            } else if (humanCount > 0 && aiCount == 0) {
                score -= when (humanCount) {
                    2 -> 75
                    1 -> 10
                    else -> 0
                }
            }
        }

        // Center control bonus
        if (board[4] == Player.AI.value) score += if (rules.allowDiagonalMoves) 45 else 28
        if (board[4] == Player.HUMAN.value) score -= if (rules.allowDiagonalMoves) 45 else 28

        // Mobility bonus during movement phase
        if (humanPlaced == SeegaEngine.PIECES_PER_PLAYER && aiPlaced == SeegaEngine.PIECES_PER_PLAYER) {
            val aiMob = SeegaEngine.getLegalMovesForState(board, Player.AI, humanPlaced, aiPlaced, rules).size
            val humanMob = SeegaEngine.getLegalMovesForState(board, Player.HUMAN, humanPlaced, aiPlaced, rules).size
            score += (aiMob - humanMob) * 6
        }

        return score
    }

    private fun moveOrderingHint(move: Move): Int {
        return when (move.to) {
            4 -> 30
            0, 2, 6, 8 -> 15
            else -> 8
        }
    }
}
