package com.seega.game

import kotlin.math.abs

enum class Player(val value: Int) {
    EMPTY(0),
    HUMAN(1),
    AI(2);

    fun opponent(): Player = when (this) {
        HUMAN -> AI
        AI -> HUMAN
        EMPTY -> EMPTY
    }
}

enum class Phase {
    PLACEMENT,
    MOVEMENT,
    GAME_OVER
}

enum class Difficulty {
    EASY,
    MEDIUM,
    HARD
}

enum class GameResult {
    NONE,
    HUMAN_WIN,
    AI_WIN,
    DRAW_REPETITION,
    DRAW_BLOCKED,
    DRAW_LIMIT
}

data class GameRules(
    val allowDiagonalMoves: Boolean = false,
    val allowWinDuringPlacement: Boolean = true,
    val aiStarts: Boolean = false
)

data class Move(val from: Int, val to: Int) {
    val isPlacement: Boolean get() = from == -1
}

data class GameSnapshot(
    val board: IntArray,
    val humanPlaced: Int,
    val aiPlaced: Int,
    val currentPlayer: Player,
    val phase: Phase,
    val result: GameResult,
    val winningLine: IntArray?,
    val movementPlies: Int,
    val stateCounts: Map<String, Int>,
    val lastMove: Move?
)

class SeegaEngine(var rules: GameRules = GameRules()) {

    companion object {
        const val BOARD_SIZE = 9
        const val PIECES_PER_PLAYER = 3
        const val MAX_MOVEMENT_PLIES = 60

        val WIN_LINES = arrayOf(
            intArrayOf(0, 1, 2),
            intArrayOf(3, 4, 5),
            intArrayOf(6, 7, 8),
            intArrayOf(0, 3, 6),
            intArrayOf(1, 4, 7),
            intArrayOf(2, 5, 8),
            intArrayOf(0, 4, 8),
            intArrayOf(2, 4, 6)
        )

        fun isAdjacent(from: Int, to: Int, allowDiagonal: Boolean): Boolean {
            if (from == to || from !in 0 until BOARD_SIZE || to !in 0 until BOARD_SIZE) return false
            val r1 = from / 3
            val c1 = from % 3
            val r2 = to / 3
            val c2 = to % 3
            val dr = abs(r1 - r2)
            val dc = abs(c1 - c2)
            if (dr + dc == 1) return true
            if (allowDiagonal && dr == 1 && dc == 1 && (from == 4 || to == 4)) {
                return true
            }
            return false
        }

        fun findWinningLine(board: IntArray, player: Player): IntArray? {
            val target = player.value
            for (line in WIN_LINES) {
                if (board[line[0]] == target &&
                    board[line[1]] == target &&
                    board[line[2]] == target
                ) {
                    return line
                }
            }
            return null
        }

        fun stateKey(board: IntArray, turn: Player): String {
            val sb = StringBuilder(11)
            for (v in board) sb.append(v)
            sb.append(':').append(turn.value)
            return sb.toString()
        }

        fun getLegalMovesForState(
            board: IntArray,
            player: Player,
            humanPlaced: Int,
            aiPlaced: Int,
            rules: GameRules
        ): List<Move> {
            val placedCount = if (player == Player.HUMAN) humanPlaced else aiPlaced
            val isPlacement = placedCount < PIECES_PER_PLAYER

            if (isPlacement) {
                val allEmpty = ArrayList<Move>(9)
                val nonWinning = ArrayList<Move>(9)
                for (i in 0 until BOARD_SIZE) {
                    if (board[i] == Player.EMPTY.value) {
                        val m = Move(-1, i)
                        allEmpty.add(m)
                        if (!rules.allowWinDuringPlacement) {
                            board[i] = player.value
                            val winsNow = findWinningLine(board, player) != null
                            board[i] = Player.EMPTY.value
                            if (!winsNow) nonWinning.add(m)
                        }
                    }
                }
                return if (!rules.allowWinDuringPlacement && nonWinning.isNotEmpty()) {
                    nonWinning
                } else {
                    allEmpty
                }
            }

            val moves = ArrayList<Move>(12)
            for (from in 0 until BOARD_SIZE) {
                if (board[from] != player.value) continue
                for (to in 0 until BOARD_SIZE) {
                    if (board[to] == Player.EMPTY.value &&
                        isAdjacent(from, to, rules.allowDiagonalMoves)
                    ) {
                        moves.add(Move(from, to))
                    }
                }
            }
            return moves
        }
    }

    var board: IntArray = IntArray(BOARD_SIZE)
        private set
    var humanPlaced: Int = 0
        private set
    var aiPlaced: Int = 0
        private set
    var currentPlayer: Player = Player.HUMAN
        private set
    var phase: Phase = Phase.PLACEMENT
        private set
    var result: GameResult = GameResult.NONE
        private set
    var winningLine: IntArray? = null
        private set
    var movementPlies: Int = 0
        private set
    var lastMove: Move? = null
        private set

    private val stateCounts = HashMap<String, Int>()
    private val undoStack = ArrayDeque<GameSnapshot>()

    init {
        reset()
    }

    fun reset(newRules: GameRules = rules) {
        rules = newRules
        board = IntArray(BOARD_SIZE)
        humanPlaced = 0
        aiPlaced = 0
        currentPlayer = if (rules.aiStarts) Player.AI else Player.HUMAN
        phase = Phase.PLACEMENT
        result = GameResult.NONE
        winningLine = null
        movementPlies = 0
        lastMove = null
        stateCounts.clear()
        undoStack.clear()
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun undoLastHumanTurn(): Boolean {
        if (undoStack.isEmpty()) return false
        val snap = undoStack.removeLast()
        restore(snap)
        return true
    }

    fun pushUndoCheckpoint() {
        undoStack.addLast(snapshot())
        if (undoStack.size > 30) {
            undoStack.removeFirst()
        }
    }

    fun snapshot(): GameSnapshot = GameSnapshot(
        board = board.copyOf(),
        humanPlaced = humanPlaced,
        aiPlaced = aiPlaced,
        currentPlayer = currentPlayer,
        phase = phase,
        result = result,
        winningLine = winningLine?.copyOf(),
        movementPlies = movementPlies,
        stateCounts = HashMap(stateCounts),
        lastMove = lastMove
    )

    fun restore(snap: GameSnapshot) {
        board = snap.board.copyOf()
        humanPlaced = snap.humanPlaced
        aiPlaced = snap.aiPlaced
        currentPlayer = snap.currentPlayer
        phase = snap.phase
        result = snap.result
        winningLine = snap.winningLine?.copyOf()
        movementPlies = snap.movementPlies
        stateCounts.clear()
        stateCounts.putAll(snap.stateCounts)
        lastMove = snap.lastMove
    }

    fun remainingToPlace(player: Player): Int = when (player) {
        Player.HUMAN -> (PIECES_PER_PLAYER - humanPlaced).coerceAtLeast(0)
        Player.AI -> (PIECES_PER_PLAYER - aiPlaced).coerceAtLeast(0)
        Player.EMPTY -> 0
    }

    fun getLegalMoves(player: Player = currentPlayer): List<Move> {
        if (phase == Phase.GAME_OVER) return emptyList()
        return getLegalMovesForState(board, player, humanPlaced, aiPlaced, rules)
    }

    fun getDestinationsFor(from: Int): List<Int> {
        if (phase != Phase.MOVEMENT || currentPlayer != Player.HUMAN) return emptyList()
        if (from !in 0 until BOARD_SIZE || board[from] != Player.HUMAN.value) return emptyList()
        return (0 until BOARD_SIZE).filter { to ->
            board[to] == Player.EMPTY.value && isAdjacent(from, to, rules.allowDiagonalMoves)
        }
    }

    fun isMoveLegal(move: Move): Boolean {
        if (phase == Phase.GAME_OVER) return false
        return getLegalMoves(currentPlayer).contains(move)
    }

    fun applyMove(move: Move): Boolean {
        if (!isMoveLegal(move)) return false

        val mover = currentPlayer
        val wasPlacement = phase == Phase.PLACEMENT

        if (move.isPlacement) {
            board[move.to] = mover.value
            if (mover == Player.HUMAN) humanPlaced++ else aiPlaced++
        } else {
            board[move.from] = Player.EMPTY.value
            board[move.to] = mover.value
            movementPlies++
        }
        lastMove = move

        // Check win
        val canWinNow = !wasPlacement || rules.allowWinDuringPlacement
        if (canWinNow) {
            val win = findWinningLine(board, mover)
            if (win != null) {
                winningLine = win
                phase = Phase.GAME_OVER
                result = if (mover == Player.HUMAN) GameResult.HUMAN_WIN else GameResult.AI_WIN
                return true
            }
        }

        // Switch turn
        currentPlayer = mover.opponent()

        // Update phase when all 6 pieces are placed
        if (humanPlaced == PIECES_PER_PLAYER && aiPlaced == PIECES_PER_PLAYER) {
            phase = Phase.MOVEMENT
            val key = stateKey(board, currentPlayer)
            val count = (stateCounts[key] ?: 0) + 1
            stateCounts[key] = count
            if (count >= 3) {
                phase = Phase.GAME_OVER
                result = GameResult.DRAW_REPETITION
                return true
            }
            if (movementPlies >= MAX_MOVEMENT_PLIES) {
                phase = Phase.GAME_OVER
                result = GameResult.DRAW_LIMIT
                return true
            }
        }

        // Check if next player is blocked with no legal moves
        val nextMoves = getLegalMoves(currentPlayer)
        if (nextMoves.isEmpty()) {
            phase = Phase.GAME_OVER
            result = GameResult.DRAW_BLOCKED
        }

        return true
    }

    fun getStateCountsCopy(): Map<String, Int> = HashMap(stateCounts)
}
