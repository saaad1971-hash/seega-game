package com.seega.game

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var engine: SeegaEngine
    private val ai = SeegaAI()
    private lateinit var soundManager: SoundManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val aiExecutor = Executors.newSingleThreadExecutor()

    private var difficulty = Difficulty.MEDIUM
    private var soundEnabled = true
    private var hapticsEnabled = true
    private var aiThinking = false
    private var roundGeneration = 0

    private var humanWins = 0
    private var aiWins = 0
    private var draws = 0
    private var selectedCell = -1

    // Views
    private lateinit var boardView: SeegaBoardView
    private lateinit var tvScoreHuman: TextView
    private lateinit var tvScoreAi: TextView
    private lateinit var tvScoreDraws: TextView
    private lateinit var cardHuman: LinearLayout
    private lateinit var cardAi: LinearLayout
    private lateinit var pipsHuman: LinearLayout
    private lateinit var pipsAi: LinearLayout
    private lateinit var tvPhaseBadge: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnSound: ImageButton
    private lateinit var btnUndo: Button
    private lateinit var btnDiffEasy: Button
    private lateinit var btnDiffMedium: Button
    private lateinit var btnDiffHard: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("seega_3x3_prefs", Context.MODE_PRIVATE)
        loadPreferences()

        soundManager = SoundManager(enabled = soundEnabled)
        engine = SeegaEngine(loadRules())

        bindViews()
        setupListeners()
        updateDifficultyUI()
        updateSoundIcon()
        startNewRound()
    }

    private fun loadPreferences() {
        soundEnabled = prefs.getBoolean("sound", true)
        hapticsEnabled = prefs.getBoolean("haptics", true)
        humanWins = prefs.getInt("wins_human", 0)
        aiWins = prefs.getInt("wins_ai", 0)
        draws = prefs.getInt("wins_draw", 0)
        difficulty = when (prefs.getString("difficulty", "MEDIUM")) {
            "EASY" -> Difficulty.EASY
            "HARD" -> Difficulty.HARD
            else -> Difficulty.MEDIUM
        }
    }

    private fun loadRules(): GameRules = GameRules(
        allowDiagonalMoves = prefs.getBoolean("rule_diagonal", false),
        allowWinDuringPlacement = prefs.getBoolean("rule_win_placement", true),
        aiStarts = prefs.getBoolean("rule_ai_starts", false)
    )

    private fun saveScores() {
        prefs.edit()
            .putInt("wins_human", humanWins)
            .putInt("wins_ai", aiWins)
            .putInt("wins_draw", draws)
            .apply()
    }

    private fun bindViews() {
        boardView = findViewById(R.id.boardView)
        tvScoreHuman = findViewById(R.id.tvScoreHuman)
        tvScoreAi = findViewById(R.id.tvScoreAi)
        tvScoreDraws = findViewById(R.id.tvScoreDraws)
        cardHuman = findViewById(R.id.cardHuman)
        cardAi = findViewById(R.id.cardAi)
        pipsHuman = findViewById(R.id.pipsHuman)
        pipsAi = findViewById(R.id.pipsAi)
        tvPhaseBadge = findViewById(R.id.tvPhaseBadge)
        tvStatus = findViewById(R.id.tvStatus)
        btnSound = findViewById(R.id.btnSound)
        btnUndo = findViewById(R.id.btnUndo)
        btnDiffEasy = findViewById(R.id.btnDiffEasy)
        btnDiffMedium = findViewById(R.id.btnDiffMedium)
        btnDiffHard = findViewById(R.id.btnDiffHard)
    }

    private fun setupListeners() {
        boardView.onCellClick = { cell -> handleCellTap(cell) }

        btnSound.setOnClickListener {
            soundEnabled = !soundEnabled
            soundManager.enabled = soundEnabled
            prefs.edit().putBoolean("sound", soundEnabled).apply()
            updateSoundIcon()
            if (soundEnabled) soundManager.playSelect()
        }

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            showSettingsDialog()
        }

        findViewById<ImageButton>(R.id.btnRestartTop).setOnClickListener {
            startNewRound()
        }

        findViewById<Button>(R.id.btnNewGame).setOnClickListener {
            startNewRound()
        }

        btnUndo.setOnClickListener {
            if (aiThinking) return@setOnClickListener
            if (engine.undoLastHumanTurn()) {
                selectedCell = -1
                soundManager.playSelect()
                triggerHaptic()
                renderUI(animateMove = null)
            }
        }

        btnDiffEasy.setOnClickListener { setDifficulty(Difficulty.EASY) }
        btnDiffMedium.setOnClickListener { setDifficulty(Difficulty.MEDIUM) }
        btnDiffHard.setOnClickListener { setDifficulty(Difficulty.HARD) }
    }

    private fun setDifficulty(diff: Difficulty) {
        if (difficulty == diff) return
        difficulty = diff
        prefs.edit().putString("difficulty", diff.name).apply()
        updateDifficultyUI()
        soundManager.playSelect()
    }

    private fun updateDifficultyUI() {
        val pairs = listOf(
            btnDiffEasy to Difficulty.EASY,
            btnDiffMedium to Difficulty.MEDIUM,
            btnDiffHard to Difficulty.HARD
        )
        for ((btn, d) in pairs) {
            if (d == difficulty) {
                btn.setBackgroundResource(R.drawable.bg_diff_active)
                btn.setTextColor(getColor(R.color.text_on_gold))
            } else {
                btn.setBackgroundColor(Color.TRANSPARENT)
                btn.setTextColor(getColor(R.color.text_secondary))
            }
        }
    }

    private fun updateSoundIcon() {
        btnSound.setImageResource(if (soundEnabled) R.drawable.ic_sound_on else R.drawable.ic_sound_off)
    }

    private fun startNewRound() {
        roundGeneration++
        aiThinking = false
        selectedCell = -1
        engine.reset(loadRules())
        renderUI(animateMove = null)
        if (engine.currentPlayer == Player.AI && engine.phase != Phase.GAME_OVER) {
            scheduleAiMove()
        }
    }

    private fun handleCellTap(cell: Int) {
        if (aiThinking || engine.phase == Phase.GAME_OVER || engine.currentPlayer != Player.HUMAN) {
            return
        }

        if (engine.phase == Phase.PLACEMENT) {
            val move = Move(-1, cell)
            if (engine.isMoveLegal(move)) {
                engine.pushUndoCheckpoint()
                engine.applyMove(move)
                soundManager.playPlace(isHuman = true)
                triggerHaptic()
                selectedCell = -1
                onAfterMove(move, Player.HUMAN)
            }
            return
        }

        // MOVEMENT phase
        val cellOwner = engine.board[cell]
        if (cellOwner == Player.HUMAN.value) {
            val destinations = engine.getDestinationsFor(cell)
            if (destinations.isNotEmpty()) {
                selectedCell = if (selectedCell == cell) -1 else cell
                soundManager.playSelect()
                triggerHaptic()
                renderUI(animateMove = null)
            }
            return
        }

        if (selectedCell != -1 && cellOwner == Player.EMPTY.value) {
            val move = Move(selectedCell, cell)
            if (engine.isMoveLegal(move)) {
                engine.pushUndoCheckpoint()
                engine.applyMove(move)
                soundManager.playSlide()
                triggerHaptic()
                selectedCell = -1
                onAfterMove(move, Player.HUMAN)
            }
        }
    }

    private fun onAfterMove(move: Move, mover: Player) {
        if (engine.phase == Phase.GAME_OVER) {
            handleRoundEnd()
            renderUI(animateMove = move, animatePlayer = mover)
            return
        }
        renderUI(animateMove = move, animatePlayer = mover)
        if (engine.currentPlayer == Player.AI) {
            scheduleAiMove()
        }
    }

    private fun scheduleAiMove() {
        val gen = roundGeneration
        aiThinking = true
        renderUI(animateMove = null)

        val snap = engine.snapshot()
        val currentRules = engine.rules
        val currentDiff = difficulty

        aiExecutor.execute {
            val mirror = SeegaEngine(currentRules)
            mirror.restore(snap)
            val aiMove = ai.chooseMove(mirror, currentDiff)
            mainHandler.postDelayed({
                if (gen != roundGeneration || isFinishing || isDestroyed) return@postDelayed
                aiThinking = false
                if (aiMove != null && engine.isMoveLegal(aiMove)) {
                    engine.applyMove(aiMove)
                    if (aiMove.isPlacement) {
                        soundManager.playPlace(isHuman = false)
                    } else {
                        soundManager.playSlide()
                    }
                    onAfterMove(aiMove, Player.AI)
                } else {
                    renderUI(animateMove = null)
                }
            }, 430L)
        }
    }

    private fun handleRoundEnd() {
        when (engine.result) {
            GameResult.HUMAN_WIN -> {
                humanWins++
                soundManager.playWin()
            }
            GameResult.AI_WIN -> {
                aiWins++
                soundManager.playLose()
            }
            GameResult.DRAW_REPETITION,
            GameResult.DRAW_BLOCKED,
            GameResult.DRAW_LIMIT -> {
                draws++
                soundManager.playDraw()
            }
            GameResult.NONE -> Unit
        }
        saveScores()
    }

    private fun renderUI(animateMove: Move?, animatePlayer: Player = Player.EMPTY) {
        // Scores
        tvScoreHuman.text = humanWins.toString()
        tvScoreAi.text = aiWins.toString()
        tvScoreDraws.text = draws.toString()

        // Active turn border highlight
        val humanActive = engine.phase != Phase.GAME_OVER && engine.currentPlayer == Player.HUMAN
        val aiActive = engine.phase != Phase.GAME_OVER && engine.currentPlayer == Player.AI
        cardHuman.setBackgroundResource(if (humanActive) R.drawable.bg_card_active else R.drawable.bg_card)
        cardAi.setBackgroundResource(if (aiActive) R.drawable.bg_card_active else R.drawable.bg_card)

        // Remaining placement pips
        renderPips(pipsHuman, engine.remainingToPlace(Player.HUMAN), isIvory = true)
        renderPips(pipsAi, engine.remainingToPlace(Player.AI), isIvory = false)

        // Phase badge & status text
        when (engine.phase) {
            Phase.PLACEMENT -> {
                tvPhaseBadge.text = getString(R.string.phase_placement)
                tvPhaseBadge.setTextColor(getColor(R.color.accent_gold))
                tvStatus.text = when {
                    aiThinking || engine.currentPlayer == Player.AI -> getString(R.string.status_ai_thinking)
                    !engine.rules.allowWinDuringPlacement -> getString(R.string.status_place_no_win_hint)
                    else -> getString(R.string.status_place_you)
                }
            }
            Phase.MOVEMENT -> {
                tvPhaseBadge.text = getString(R.string.phase_movement)
                tvPhaseBadge.setTextColor(getColor(R.color.accent_teal))
                tvStatus.text = when {
                    aiThinking || engine.currentPlayer == Player.AI -> getString(R.string.status_ai_thinking)
                    selectedCell != -1 -> getString(R.string.status_select_dest)
                    else -> getString(R.string.status_select_piece)
                }
            }
            Phase.GAME_OVER -> {
                tvPhaseBadge.text = getString(R.string.phase_over)
                tvPhaseBadge.setTextColor(getColor(R.color.accent_gold))
                tvStatus.text = when (engine.result) {
                    GameResult.HUMAN_WIN -> getString(R.string.status_you_win)
                    GameResult.AI_WIN -> getString(R.string.status_ai_win)
                    GameResult.DRAW_REPETITION -> getString(R.string.status_draw_repeat)
                    GameResult.DRAW_BLOCKED -> getString(R.string.status_draw_blocked)
                    GameResult.DRAW_LIMIT -> getString(R.string.status_draw_limit)
                    GameResult.NONE -> ""
                }
            }
        }

        val destinations = if (selectedCell != -1 && engine.phase == Phase.MOVEMENT && engine.currentPlayer == Player.HUMAN) {
            engine.getDestinationsFor(selectedCell)
        } else {
            emptyList()
        }

        boardView.updateState(
            board = engine.board,
            selectedCell = selectedCell,
            destinations = destinations,
            winningLine = engine.winningLine,
            lastMove = engine.lastMove,
            allowDiagonal = engine.rules.allowDiagonalMoves,
            interactionEnabled = !aiThinking && engine.phase != Phase.GAME_OVER && engine.currentPlayer == Player.HUMAN,
            animateMove = animateMove,
            animatePlayer = animatePlayer
        )

        val undoEnabled = engine.canUndo() && !aiThinking
        btnUndo.isEnabled = undoEnabled
        btnUndo.alpha = if (undoEnabled) 1f else 0.45f
    }

    private fun renderPips(container: LinearLayout, remaining: Int, isIvory: Boolean) {
        container.removeAllViews()
        val sizePx = dp(8)
        val marginPx = dp(3)
        for (i in 0 until SeegaEngine.PIECES_PER_PLAYER) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginStart = marginPx
                    marginEnd = marginPx
                }
                setBackgroundResource(if (isIvory) R.drawable.stone_dot_ivory else R.drawable.stone_dot_obsidian)
                alpha = if (i < remaining) 1f else 0.16f
            }
            container.addView(dot)
        }
    }

    private fun showSettingsDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_settings)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val swDiagonal = dialog.findViewById<Switch>(R.id.swDiagonal)
        val swWinPlacement = dialog.findViewById<Switch>(R.id.swWinPlacement)
        val swAiStarts = dialog.findViewById<Switch>(R.id.swAiStarts)
        val swSound = dialog.findViewById<Switch>(R.id.swSound)
        val swHaptics = dialog.findViewById<Switch>(R.id.swHaptics)

        val rulesBefore = loadRules()
        swDiagonal.isChecked = rulesBefore.allowDiagonalMoves
        swWinPlacement.isChecked = rulesBefore.allowWinDuringPlacement
        swAiStarts.isChecked = rulesBefore.aiStarts
        swSound.isChecked = soundEnabled
        swHaptics.isChecked = hapticsEnabled

        var rulesChanged = false

        swDiagonal.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("rule_diagonal", checked).apply()
            rulesChanged = true
        }
        swWinPlacement.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("rule_win_placement", checked).apply()
            rulesChanged = true
        }
        swAiStarts.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("rule_ai_starts", checked).apply()
            rulesChanged = true
        }
        swSound.setOnCheckedChangeListener { _, checked ->
            soundEnabled = checked
            soundManager.enabled = checked
            prefs.edit().putBoolean("sound", checked).apply()
            updateSoundIcon()
        }
        swHaptics.setOnCheckedChangeListener { _, checked ->
            hapticsEnabled = checked
            prefs.edit().putBoolean("haptics", checked).apply()
        }

        dialog.findViewById<Button>(R.id.btnResetScores).setOnClickListener {
            humanWins = 0
            aiWins = 0
            draws = 0
            saveScores()
            renderUI(animateMove = null)
            Toast.makeText(this, R.string.scores_reset_toast, Toast.LENGTH_SHORT).show()
        }

        dialog.findViewById<Button>(R.id.btnCloseDialog).setOnClickListener {
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            if (rulesChanged) {
                startNewRound()
            }
        }

        dialog.show()
    }

    private fun triggerHaptic() {
        if (hapticsEnabled) {
            boardView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        roundGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        aiExecutor.shutdownNow()
        soundManager.release()
        super.onDestroy()
    }
}
