package com.seega.game

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class SeegaBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onCellClick: ((cellIndex: Int) -> Unit)? = null

    private var boardState = IntArray(9)
    private var selectedCell = -1
    private var highlightedDestinations: Set<Int> = emptySet()
    private var winningLine: IntArray? = null
    private var lastMove: Move? = null
    private var allowDiagonal = false
    private var interactionEnabled = true

    // Move / placement animation state
    private var animFromCell = -1
    private var animToCell = -1
    private var animPlayer = Player.EMPTY
    private var animProgress = 1f
    private var moveAnimator: ValueAnimator? = null

    // Pulse animation for legal target hints & selection glow
    private var pulsePhase = 0f
    private val pulseAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            pulsePhase = it.animatedValue as Float
            if (selectedCell != -1 || highlightedDestinations.isNotEmpty() || winningLine != null) {
                invalidate()
            }
        }
    }

    // Geometry cached on layout
    private val frameRect = RectF()
    private val innerRect = RectF()
    private val cellRects = Array(9) { RectF() }
    private var stoneRadius = 0f
    private var boardSide = 0f

    // Paints
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val motifPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val stonePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stoneRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val stoneEngravePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val selectGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val winLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!pulseAnimator.isStarted) pulseAnimator.start()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        moveAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = if (h > 0 && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            min(w, h)
        } else {
            w
        }
        setMeasuredDimension(size, size)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        boardSide = min(w, h).toFloat()
        val outerPad = boardSide * 0.03f
        frameRect.set(outerPad, outerPad, boardSide - outerPad, boardSide - outerPad)

        val frameThickness = boardSide * 0.058f
        innerRect.set(
            frameRect.left + frameThickness,
            frameRect.top + frameThickness,
            frameRect.right - frameThickness,
            frameRect.bottom - frameThickness
        )

        val gap = boardSide * 0.024f
        val tileSide = (innerRect.width() - gap * 4f) / 3f
        for (i in 0 until 9) {
            val row = i / 3
            val col = i % 3
            val left = innerRect.left + gap + col * (tileSide + gap)
            val top = innerRect.top + gap + row * (tileSide + gap)
            cellRects[i].set(left, top, left + tileSide, top + tileSide)
        }
        stoneRadius = tileSide * 0.34f
    }

    fun updateState(
        board: IntArray,
        selectedCell: Int,
        destinations: Collection<Int>,
        winningLine: IntArray?,
        lastMove: Move?,
        allowDiagonal: Boolean,
        interactionEnabled: Boolean,
        animateMove: Move? = null,
        animatePlayer: Player = Player.EMPTY
    ) {
        this.boardState = board.copyOf()
        this.selectedCell = selectedCell
        this.highlightedDestinations = destinations.toSet()
        this.winningLine = winningLine?.copyOf()
        this.lastMove = lastMove
        this.allowDiagonal = allowDiagonal
        this.interactionEnabled = interactionEnabled

        if (animateMove != null && animatePlayer != Player.EMPTY) {
            startMoveAnimation(animateMove, animatePlayer)
        }
        invalidate()
    }

    private fun startMoveAnimation(move: Move, player: Player) {
        moveAnimator?.cancel()
        animFromCell = move.from
        animToCell = move.to
        animPlayer = player
        animProgress = 0f

        moveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (move.isPlacement) 210L else 260L
            interpolator = DecelerateInterpolator(2.1f)
            addUpdateListener {
                animProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (boardSide <= 0f) return

        drawBoardFrame(canvas)
        drawTiles(canvas)
        if (allowDiagonal) {
            drawDiagonalGuides(canvas)
        }
        drawLastMoveHighlight(canvas)
        drawDestinationHints(canvas)
        drawStaticStones(canvas)
        drawAnimatedStone(canvas)
        drawWinningBeam(canvas)
    }

    private fun drawBoardFrame(canvas: Canvas) {
        val corner = boardSide * 0.065f

        // Soft outer drop shadow
        shadowPaint.color = Color.argb(135, 8, 4, 2)
        val shadowRect = RectF(frameRect).apply { offset(0f, boardSide * 0.014f) }
        canvas.drawRoundRect(shadowRect, corner, corner, shadowPaint)

        // Carved dark walnut gradient
        framePaint.shader = LinearGradient(
            frameRect.left, frameRect.top, frameRect.right, frameRect.bottom,
            intArrayOf(
                Color.parseColor("#5C3D28"),
                Color.parseColor("#3E271A"),
                Color.parseColor("#2A1910")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(frameRect, corner, corner, framePaint)
        framePaint.shader = null

        // Outer antique brass rim
        frameStrokePaint.color = Color.parseColor("#C7913A")
        frameStrokePaint.strokeWidth = boardSide * 0.008f
        canvas.drawRoundRect(frameRect, corner, corner, frameStrokePaint)

        // Brass corner studs
        val studInset = boardSide * 0.029f
        val studR = boardSide * 0.011f
        val corners = arrayOf(
            frameRect.left + studInset to frameRect.top + studInset,
            frameRect.right - studInset to frameRect.top + studInset,
            frameRect.left + studInset to frameRect.bottom - studInset,
            frameRect.right - studInset to frameRect.bottom - studInset
        )
        for ((cx, cy) in corners) {
            stonePaint.shader = RadialGradient(
                cx - studR * 0.3f, cy - studR * 0.3f, studR * 1.4f,
                Color.parseColor("#F5D38A"),
                Color.parseColor("#8F611E"),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, studR, stonePaint)
        }
        stonePaint.shader = null

        // Inner recessed bed behind tiles
        val innerCorner = boardSide * 0.036f
        framePaint.color = Color.parseColor("#26170F")
        canvas.drawRoundRect(innerRect, innerCorner, innerCorner, framePaint)
    }

    private fun drawTiles(canvas: Canvas) {
        val tileCorner = boardSide * 0.028f
        val winSet = winningLine?.toSet() ?: emptySet()

        for (i in 0 until 9) {
            val rect = cellRects[i]
            val isCenter = i == 4
            val isEven = (i % 2 == 0)
            val isWinTile = winSet.contains(i)
            val isSelected = i == selectedCell

            // Carved sandstone tile gradient
            val topColor = when {
                isWinTile -> Color.parseColor("#F2D99A")
                isSelected -> Color.parseColor("#EDD29C")
                isCenter -> Color.parseColor("#E9D0A5")
                isEven -> Color.parseColor("#E3C89A")
                else -> Color.parseColor("#D4B483")
            }
            val bottomColor = when {
                isWinTile -> Color.parseColor("#D8B058")
                isSelected -> Color.parseColor("#D3B06F")
                isCenter -> Color.parseColor("#CEAD78")
                isEven -> Color.parseColor("#CCA975")
                else -> Color.parseColor("#BC9764")
            }

            cellPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                topColor, bottomColor, Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, tileCorner, tileCorner, cellPaint)
            cellPaint.shader = null

            // Subtle inner bevel border
            cellBorderPaint.color = when {
                isWinTile -> Color.parseColor("#E6A93B")
                isSelected -> Color.parseColor("#C78A29")
                else -> Color.argb(95, 112, 74, 34)
            }
            cellBorderPaint.strokeWidth = boardSide * (if (isWinTile || isSelected) 0.008f else 0.004f)
            canvas.drawRoundRect(rect, tileCorner, tileCorner, cellBorderPaint)

            // Center square etched 8-point Arabesque star motif
            if (isCenter) {
                drawCenterStar(canvas, rect.centerX(), rect.centerY(), rect.width() * 0.28f)
            } else if (boardState[i] == Player.EMPTY.value) {
                // Delicate dot inlay in empty squares
                cellPaint.color = Color.argb(55, 92, 60, 28)
                canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() * 0.045f, cellPaint)
            }
        }
    }

    private fun drawCenterStar(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        motifPaint.color = Color.argb(72, 130, 86, 36)
        motifPaint.strokeWidth = boardSide * 0.0045f
        val path = Path()
        val points = 8
        val innerR = radius * 0.56f
        for (k in 0 until points * 2) {
            val angle = Math.toRadians((k * 180.0 / points) - 90.0)
            val r = if (k % 2 == 0) radius else innerR
            val px = cx + (cos(angle) * r).toFloat()
            val py = cy + (sin(angle) * r).toFloat()
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, motifPaint)
        canvas.drawCircle(cx, cy, radius * 0.22f, motifPaint)
    }

    private fun drawDiagonalGuides(canvas: Canvas) {
        guidePaint.color = Color.argb(75, 118, 76, 30)
        guidePaint.strokeWidth = boardSide * 0.007f
        val c0 = cellRects[0]
        val c8 = cellRects[8]
        val c2 = cellRects[2]
        val c6 = cellRects[6]
        canvas.drawLine(c0.centerX(), c0.centerY(), c8.centerX(), c8.centerY(), guidePaint)
        canvas.drawLine(c2.centerX(), c2.centerY(), c6.centerX(), c6.centerY(), guidePaint)
    }

    private fun drawLastMoveHighlight(canvas: Canvas) {
        val m = lastMove ?: return
        if (winningLine != null) return
        val rect = cellRects[m.to]
        val tileCorner = boardSide * 0.028f
        cellBorderPaint.color = Color.argb(120, 212, 154, 58)
        cellBorderPaint.strokeWidth = boardSide * 0.007f
        canvas.drawRoundRect(rect, tileCorner, tileCorner, cellBorderPaint)
    }

    private fun drawDestinationHints(canvas: Canvas) {
        if (highlightedDestinations.isEmpty()) return
        val pulse = (sin(pulsePhase) + 1f) * 0.5f
        val baseR = stoneRadius * 0.42f
        val ringR = stoneRadius * (0.58f + pulse * 0.14f)

        for (idx in highlightedDestinations) {
            val rect = cellRects[idx]
            val cx = rect.centerX()
            val cy = rect.centerY()

            hintPaint.style = Paint.Style.FILL
            hintPaint.color = Color.argb((125 + pulse * 55).toInt(), 38, 148, 120)
            canvas.drawCircle(cx, cy, baseR, hintPaint)

            hintPaint.style = Paint.Style.STROKE
            hintPaint.strokeWidth = boardSide * 0.008f
            hintPaint.color = Color.argb((150 - pulse * 60).toInt(), 30, 128, 102)
            canvas.drawCircle(cx, cy, ringR, hintPaint)
        }
        hintPaint.style = Paint.Style.FILL
    }

    private fun drawStaticStones(canvas: Canvas) {
        val isAnimating = animProgress < 1f && animToCell in 0 until 9
        for (i in 0 until 9) {
            if (isAnimating && i == animToCell) continue
            val v = boardState[i]
            if (v == Player.EMPTY.value) continue
            val player = if (v == Player.HUMAN.value) Player.HUMAN else Player.AI
            val rect = cellRects[i]
            val isSelected = i == selectedCell
            val lift = if (isSelected) -boardSide * 0.015f else 0f
            val scale = if (isSelected) 1.07f else 1f
            drawStone(canvas, rect.centerX(), rect.centerY() + lift, stoneRadius * scale, player, isSelected)
        }
    }

    private fun drawAnimatedStone(canvas: Canvas) {
        if (animProgress >= 1f || animToCell !in 0 until 9 || animPlayer == Player.EMPTY) return
        val toRect = cellRects[animToCell]
        if (animFromCell == -1) {
            // Drop-in placement animation
            val scale = 0.45f + 0.55f * animProgress
            val lift = (1f - animProgress) * -boardSide * 0.045f
            drawStone(canvas, toRect.centerX(), toRect.centerY() + lift, stoneRadius * scale, animPlayer, false)
        } else {
            val fromRect = cellRects[animFromCell]
            val cx = fromRect.centerX() + (toRect.centerX() - fromRect.centerX()) * animProgress
            val cy = fromRect.centerY() + (toRect.centerY() - fromRect.centerY()) * animProgress
            val arc = sin(animProgress * Math.PI).toFloat() * -boardSide * 0.025f
            drawStone(canvas, cx, cy + arc, stoneRadius * (1f + 0.05f * sin(animProgress * Math.PI).toFloat()), animPlayer, false)
        }
    }

    private fun drawStone(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        player: Player,
        isSelected: Boolean
    ) {
        // Golden glowing halo when selected
        if (isSelected) {
            val pulse = (sin(pulsePhase) + 1f) * 0.5f
            selectGlowPaint.color = Color.argb((170 + pulse * 70).toInt(), 240, 184, 76)
            selectGlowPaint.strokeWidth = boardSide * 0.012f
            canvas.drawCircle(cx, cy, radius * 1.18f, selectGlowPaint)
        }

        // Contact drop shadow
        val shadowOffset = if (isSelected) radius * 0.24f else radius * 0.13f
        shadowPaint.color = Color.argb(if (isSelected) 120 else 95, 22, 12, 6)
        canvas.drawCircle(cx, cy + shadowOffset, radius * 0.99f, shadowPaint)

        if (player == Player.HUMAN) {
            // Carved warm ivory stone
            stonePaint.shader = RadialGradient(
                cx - radius * 0.30f, cy - radius * 0.32f, radius * 1.35f,
                intArrayOf(
                    Color.parseColor("#FFFDF7"),
                    Color.parseColor("#F1E1C2"),
                    Color.parseColor("#CBB184")
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, stonePaint)
            stonePaint.shader = null

            // Gold engraved outer rim
            stoneRimPaint.color = Color.parseColor("#B9842E")
            stoneRimPaint.strokeWidth = radius * 0.09f
            canvas.drawCircle(cx, cy, radius * 0.94f, stoneRimPaint)

            // Inner decorative ring
            stoneEngravePaint.color = Color.argb(120, 165, 118, 42)
            stoneEngravePaint.strokeWidth = radius * 0.045f
            canvas.drawCircle(cx, cy, radius * 0.62f, stoneEngravePaint)

            // Delicate center diamond emblem
            val d = radius * 0.24f
            val diamond = Path().apply {
                moveTo(cx, cy - d)
                lineTo(cx + d, cy)
                lineTo(cx, cy + d)
                lineTo(cx - d, cy)
                close()
            }
            canvas.drawPath(diamond, stoneEngravePaint)
        } else {
            // Deep obsidian carved stone
            stonePaint.shader = RadialGradient(
                cx - radius * 0.30f, cy - radius * 0.32f, radius * 1.35f,
                intArrayOf(
                    Color.parseColor("#5B534E"),
                    Color.parseColor("#2A2421"),
                    Color.parseColor("#120F0E")
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, stonePaint)
            stonePaint.shader = null

            // Brushed bronze-silver rim
            stoneRimPaint.color = Color.parseColor("#9C8365")
            stoneRimPaint.strokeWidth = radius * 0.09f
            canvas.drawCircle(cx, cy, radius * 0.94f, stoneRimPaint)

            // Inner concentric carved circle
            stoneEngravePaint.color = Color.argb(135, 196, 166, 126)
            stoneEngravePaint.strokeWidth = radius * 0.045f
            canvas.drawCircle(cx, cy, radius * 0.62f, stoneEngravePaint)
            canvas.drawCircle(cx, cy, radius * 0.22f, stoneEngravePaint)
        }
    }

    private fun drawWinningBeam(canvas: Canvas) {
        val line = winningLine ?: return
        val start = cellRects[line[0]]
        val end = cellRects[line[2]]
        val pulse = (sin(pulsePhase * 1.5f) + 1f) * 0.5f

        winLinePaint.color = Color.argb((120 + pulse * 80).toInt(), 245, 190, 72)
        winLinePaint.strokeWidth = boardSide * 0.036f
        canvas.drawLine(start.centerX(), start.centerY(), end.centerX(), end.centerY(), winLinePaint)

        winLinePaint.color = Color.parseColor("#FFF4CC")
        winLinePaint.strokeWidth = boardSide * 0.012f
        canvas.drawLine(start.centerX(), start.centerY(), end.centerX(), end.centerY(), winLinePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactionEnabled) return false
        if (event.action == MotionEvent.ACTION_UP) {
            val x = event.x
            val y = event.y
            for (i in 0 until 9) {
                if (cellRects[i].contains(x, y)) {
                    performClick()
                    onCellClick?.invoke(i)
                    return true
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
