package com.svrvdx.kripie.overlay

import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.svrvdx.kripie.model.PieItem
import com.svrvdx.kripie.model.PieStyle
import com.svrvdx.kripie.model.SectorShape
import java.util.Locale
import kotlin.math.*

class PieMenuView(
    context: Context,
    private val onSelectItem: (PieItem) -> Unit,
    private val onAdjustBrush: (cmd: String, value: String) -> Unit,
    private val onDismiss: () -> Unit
) : View(context) {

    var style: PieStyle = PieStyle()
        set(value) {
            field = value
            updatePaints()
            invalidate()
        }

    var baseBrushSize: Float = 20f
    var baseBrushOpacity: Int = 100
    var enableDragGestures: Boolean = true

    private val menuStack = ArrayDeque<List<PieItem>>()
    private var rootItemsCache: List<PieItem> = emptyList()
    private var centerX = 0f
    private var centerY = 0f
    private var hoveredIndex = -1
    private var waitingForStylus = false

    private enum class DragMode { NONE, SIZE, OPACITY }
    private var dragMode = DragMode.NONE
    private var startDragX = 0f
    private var startDragY = 0f
    private var currentBrushSize = 20f
    private var currentBrushOpacity = 100
    private var lastSentSize = -1f
    private var lastSentOpacity = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val spokeDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val spokeLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val spokeActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE016161C.toInt() }
    private val hudAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4A90E2.toInt() }
    private val brushPreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = 0xFF4A90E2.toInt()
    }

    private val sectorPath = Path()
    private val outerRect = RectF()
    private val innerRect = RectF()

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        updatePaints()
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity

    private fun updatePaints() {
        bgPaint.color = runCatching { Color.parseColor(style.bgColorHex) }.getOrDefault(0xD91E1E24.toInt())
        activePaint.color = runCatching { Color.parseColor(style.activeColorHex) }.getOrDefault(0xE64A90E2.toInt())
        centerPaint.color = 0xCC121216.toInt()
        textPaint.color = runCatching { Color.parseColor(style.textColorHex) }.getOrDefault(Color.WHITE)
        textPaint.textSize = sp(style.fontSizeSp)

        val sw = dp(style.spokeWidthDp)
        spokeDarkPaint.color = 0x77000000
        spokeDarkPaint.strokeWidth = sw + dp(1.5f)
        spokeLightPaint.color = 0xCCFFFFFF.toInt()
        spokeLightPaint.strokeWidth = sw
        spokeActivePaint.color = activePaint.color
        spokeActivePaint.strokeWidth = sw + dp(1.5f)
    }

    fun prepareForStylus(rootItems: List<PieItem>, brushSize: Float, brushOpacity: Int) {
        rootItemsCache = rootItems
        baseBrushSize = brushSize
        baseBrushOpacity = brushOpacity
        currentBrushSize = brushSize
        currentBrushOpacity = brushOpacity
        lastSentSize = brushSize
        lastSentOpacity = brushOpacity
        dragMode = DragMode.NONE
        menuStack.clear()
        hoveredIndex = -1
        waitingForStylus = true
        invalidate()
    }

    fun showImmediatelyAt(x: Float, y: Float, rootItems: List<PieItem>, brushSize: Float, brushOpacity: Int) {
        prepareForStylus(rootItems, brushSize, brushOpacity)
        anchorAt(x, y)
    }

    private fun anchorAt(x: Float, y: Float) {
        waitingForStylus = false
        menuStack.clear()
        menuStack.addLast(rootItemsCache)
        hoveredIndex = -1
        startDragX = x
        startDragY = y
        centerX = x
        centerY = y
        invalidate()
    }

    private fun currentItems(): List<PieItem> = if (waitingForStylus) emptyList() else menuStack.lastOrNull().orEmpty()

    private fun isLeftSide(): Boolean {
        return if (style.autoFlipEdge && width > 0) {
            val needSpace = dp(style.radiusXDp + style.nodeRadiusDp + 12f)
            if (style.flipLeft) centerX >= needSpace else (width - centerX) < needSpace
        } else {
            style.flipLeft
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (dragMode == DragMode.SIZE) {
            drawSizeHud(canvas)
            return
        }
        if (dragMode == DragMode.OPACITY) {
            drawOpacityHud(canvas)
            return
        }

        val items = currentItems()
        if (items.isEmpty()) return

        if (style.shape == SectorShape.HALF_OVAL) {
            drawHalfOval(canvas, items)
        } else {
            drawCircular(canvas, items)
        }
    }

    private fun drawSizeHud(canvas: Canvas) {
        val r = (currentBrushSize / 2f).coerceIn(dp(4f), dp(180f))
        canvas.drawCircle(startDragX, startDragY, r, brushPreviewPaint)
        val label = String.format(Locale.US, "Размер: %.1f px", currentBrushSize)
        drawHudPill(canvas, startDragX, startDragY - r - dp(28f), label, (currentBrushSize / 200f).coerceIn(0f, 1f))
    }

    private fun drawOpacityHud(canvas: Canvas) {
        val label = "Непрозрачность: $currentBrushOpacity%"
        drawHudPill(canvas, startDragX, startDragY - dp(40f), label, currentBrushOpacity / 100f)
    }

    private fun drawHudPill(canvas: Canvas, cx: Float, cy: Float, text: String, progress: Float) {
        val w = dp(170f)
        val h = dp(36f)
        val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        canvas.drawRoundRect(rect, dp(12f), dp(12f), hudBgPaint)
        val barRect = RectF(rect.left + dp(8f), rect.bottom - dp(6f), rect.left + dp(8f) + (w - dp(16f)) * progress, rect.bottom - dp(3f))
        canvas.drawRoundRect(barRect, dp(2f), dp(2f), hudAccentPaint)
        textPaint.textSize = sp(13f)
        val ty = cy - dp(2f) - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, ty, textPaint)
    }

    private fun getHalfOvalNodePos(idx: Int, count: Int): PointF {
        val rx = dp(style.radiusXDp)
        val ry = dp(style.radiusYDp)
        val halfSpan = style.arcSpanDegrees / 2f
        val baseAngle = if (isLeftSide()) 180f else 0f
        val dir = if (isLeftSide()) -1f else 1f
        val t = if (count == 1) 0f else (idx.toFloat() / (count - 1)) * 2f - 1f
        val deg = baseAngle + dir * t * halfSpan
        val rad = Math.toRadians(deg.toDouble())
        return PointF(centerX + (rx * cos(rad)).toFloat(), centerY + (ry * sin(rad)).toFloat())
    }

    private fun drawHalfOval(canvas: Canvas, items: List<PieItem>) {
        val nodeR = dp(style.nodeRadiusDp)
        val positions = items.indices.map { getHalfOvalNodePos(it, items.size) }

        if (style.showSpokes) {
            positions.forEachIndexed { idx, pt ->
                if (idx == hoveredIndex) {
                    canvas.drawLine(centerX, centerY, pt.x, pt.y, spokeActivePaint)
                } else {
                    canvas.drawLine(centerX, centerY, pt.x, pt.y, spokeDarkPaint)
                    canvas.drawLine(centerX, centerY, pt.x, pt.y, spokeLightPaint)
                }
            }
        }

        positions.forEachIndexed { idx, pt ->
            val item = items[idx]
            val paint = if (idx == hoveredIndex) activePaint else {
                item.colorHex?.let { hex ->
                    Paint(bgPaint).apply { color = runCatching { Color.parseColor(hex) }.getOrDefault(bgPaint.color) }
                } ?: bgPaint
            }
            canvas.drawCircle(pt.x, pt.y, nodeR, paint)
            drawFittedText(canvas, item.label, pt.x, pt.y, nodeR * 1.75f)
        }

        val showCenter = style.showCenterButton || menuStack.size > 1
        if (showCenter) {
            val cr = dp(22f)
            canvas.drawCircle(centerX, centerY, cr, centerPaint)
            val centerLabel = if (menuStack.size > 1) "◂" else "✕"
            drawFittedText(canvas, centerLabel, centerX, centerY, cr * 1.6f)
        }
    }

    private fun drawCircular(canvas: Canvas, items: List<PieItem>) {
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)
        val midR = (innerR + outerR) / 2f
        val stepDeg = 360f / items.size
        val gap = if (items.size > 1) style.gapDegrees else 0f

        outerRect.set(centerX - outerR, centerY - outerR, centerX + outerR, centerY + outerR)
        innerRect.set(centerX - innerR, centerY - innerR, centerX + innerR, centerY + innerR)

        items.forEachIndexed { idx, item ->
            val startDeg = -90f - stepDeg / 2f + idx * stepDeg + gap / 2f
            val sweepDeg = (stepDeg - gap).coerceAtLeast(1f)
            val midRad = Math.toRadians((startDeg + sweepDeg / 2f).toDouble())
            val paint = if (idx == hoveredIndex) activePaint else bgPaint

            when (style.shape) {
                SectorShape.WEDGE -> {
                    sectorPath.reset()
                    sectorPath.arcTo(outerRect, startDeg, sweepDeg, true)
                    sectorPath.arcTo(innerRect, startDeg + sweepDeg, -sweepDeg, false)
                    sectorPath.close()
                    canvas.drawPath(sectorPath, paint)
                }
                SectorShape.CIRCLE -> {
                    val cx = centerX + (midR * cos(midRad)).toFloat()
                    val cy = centerY + (midR * sin(midRad)).toFloat()
                    val btnR = ((outerR - innerR) * 0.48f).coerceAtLeast(dp(24f))
                    canvas.drawCircle(cx, cy, btnR, paint)
                }
                SectorShape.CAPSULE, SectorShape.HALF_OVAL -> {
                    val cx = centerX + (midR * cos(midRad)).toFloat()
                    val cy = centerY + (midR * sin(midRad)).toFloat()
                    val w = dp(82f)
                    val h = dp(38f)
                    val cr = dp(style.cornerRadiusDp)
                    canvas.drawRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, cr, cr, paint)
                }
            }

            val tx = centerX + (midR * cos(midRad)).toFloat()
            val ty = centerY + (midR * sin(midRad)).toFloat()
            drawFittedText(canvas, item.label, tx, ty, dp(72f))
        }

        if (style.showCenterButton || menuStack.size > 1) {
            canvas.drawCircle(centerX, centerY, innerR - dp(4f), centerPaint)
            val centerLabel = if (menuStack.size > 1) "◂" else "✕"
            drawFittedText(canvas, centerLabel, centerX, centerY, innerR * 1.5f)
        }
    }

    private fun drawFittedText(canvas: Canvas, text: String, cx: Float, cy: Float, maxWidth: Float) {
        val baseSize = sp(style.fontSizeSp)
        textPaint.textSize = baseSize
        val measured = textPaint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            textPaint.textSize = (baseSize * (maxWidth / measured)).coerceAtLeast(sp(9f))
        }
        val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, ty, textPaint)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE || event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) {
            if (waitingForStylus) {
                anchorAt(event.x, event.y)
                return true
            }
            updateHover(event.x, event.y)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (waitingForStylus && (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE)) {
            anchorAt(event.x, event.y)
            return true
        }

        val items = currentItems()
        if (items.isEmpty() && dragMode == DragMode.NONE) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startDragX = event.x
                startDragY = event.y
                updateHover(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - startDragX
                val dy = event.y - startDragY
                val slop = dp(22f)

                if (enableDragGestures && dragMode == DragMode.NONE && hypot(dx, dy) > slop && hoveredIndex == -1) {
                    dragMode = if (abs(dy) > abs(dx)) DragMode.SIZE else DragMode.OPACITY
                }

                when (dragMode) {
                    DragMode.SIZE -> {
                        val deltaSize = (-dy / dp(4f))
                        currentBrushSize = (baseBrushSize + deltaSize).coerceIn(1f, 300f)
                        if (abs(currentBrushSize - lastSentSize) >= 0.5f) {
                            lastSentSize = currentBrushSize
                            onAdjustBrush("brush_size", String.format(Locale.US, "%.1f", currentBrushSize))
                        }
                        invalidate()
                        return true
                    }
                    DragMode.OPACITY -> {
                        val deltaOp = (dx / dp(2.5f)).toInt()
                        currentBrushOpacity = (baseBrushOpacity + deltaOp).coerceIn(0, 100)
                        if (currentBrushOpacity != lastSentOpacity) {
                            lastSentOpacity = currentBrushOpacity
                            onAdjustBrush("brush_opacity", currentBrushOpacity.toString())
                        }
                        invalidate()
                        return true
                    }
                    DragMode.NONE -> {
                        updateHover(event.x, event.y)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragMode != DragMode.NONE) {
                    dragMode = DragMode.NONE
                    onDismiss()
                    return true
                }
                val dist = hypot(event.x - centerX, event.y - centerY)
                val centerR = if (style.shape == SectorShape.HALF_OVAL) dp(24f) else dp(style.innerRadiusDp)
                if (hoveredIndex in items.indices) {
                    val chosen = items[hoveredIndex]
                    if (chosen.cmd == "submenu" && chosen.children.isNotEmpty()) {
                        menuStack.addLast(chosen.children)
                        hoveredIndex = -1
                        invalidate()
                    } else {
                        onSelectItem(chosen)
                    }
                } else if ((style.showCenterButton || menuStack.size > 1) && dist < centerR) {
                    if (menuStack.size > 1) {
                        menuStack.removeLast()
                        hoveredIndex = -1
                        invalidate()
                    } else {
                        onDismiss()
                    }
                } else {
                    onDismiss()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateHover(x: Float, y: Float) {
        val items = currentItems()
        if (items.isEmpty()) return

        val nextHover = if (style.shape == SectorShape.HALF_OVAL) {
            val hitRadius = dp(style.nodeRadiusDp * 1.45f)
            var bestIdx = -1
            var bestDist = Float.MAX_VALUE
            items.indices.forEach { idx ->
                val pt = getHalfOvalNodePos(idx, items.size)
                val d = hypot(x - pt.x, y - pt.y)
                if (d <= hitRadius && d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
            bestIdx
        } else {
            val dx = x - centerX
            val dy = y - centerY
            val dist = hypot(dx, dy)
            val innerR = dp(style.innerRadiusDp)
            val outerR = dp(style.outerRadiusDp)
            if (dist in innerR..(outerR * 1.45f)) {
                val stepDeg = 360f / items.size
                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                deg = (deg + 90f + stepDeg / 2f + 360f) % 360f
                (deg / stepDeg).toInt().coerceIn(0, items.lastIndex)
            } else -1
        }

        if (nextHover != hoveredIndex) {
            hoveredIndex = nextHover
            if (hoveredIndex != -1) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            invalidate()
        }
    }
}
