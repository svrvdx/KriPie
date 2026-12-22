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
    private val onRequestEdit: () -> Unit = {},
    private val onEditItemDirectly: (item: PieItem, screenX: Float, screenY: Float) -> Unit = { _, _, _ -> },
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
    var isEditModeActive: Boolean = false
    var editingItemId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private val menuStack = ArrayDeque<List<PieItem>>()
    private var rootItemsCache: List<PieItem> = emptyList()
    private var centerX = 0f
    private var centerY = 0f
    private var hoveredIndex = -1
    private var hoveredEditBadge = false
    private var waitingForStylus = false

    private enum class DragMode { NONE, SIZE, OPACITY }
    private var dragMode = DragMode.NONE
    private var anchorX = 0f
    private var anchorY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var currentBrushSize = 20f
    private var currentBrushOpacity = 100
    private var lastSentSize = -1f
    private var lastSentOpacity = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xE62B2B36.toInt() }
    private val editStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xFFFFB74D.toInt()
    }
    private val selectedEditStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = 0xFF4CC9FF.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE616161C.toInt() }
    private val hudAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4A90E2.toInt() }
    private val hudOpacityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4CC9FF.toInt() }
    private val brushPreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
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
        bgPaint.color = runCatching { Color.parseColor(style.bgColorHex) }.getOrDefault(0xE01E1E24.toInt())
        activePaint.color = runCatching { Color.parseColor(style.activeColorHex) }.getOrDefault(0xF04A90E2.toInt())
        centerPaint.color = 0xCC121216.toInt()
        textPaint.color = runCatching { Color.parseColor(style.textColorHex) }.getOrDefault(Color.WHITE)
        textPaint.textSize = sp(style.fontSizeSp)
    }

    fun prepareForStylus(rootItems: List<PieItem>, brushSize: Float, brushOpacity: Int) {
        rootItemsCache = rootItems
        baseBrushSize = brushSize.coerceIn(1f, 1000f)
        baseBrushOpacity = brushOpacity.coerceIn(0, 100)
        currentBrushSize = baseBrushSize
        currentBrushOpacity = baseBrushOpacity
        lastSentSize = baseBrushSize
        lastSentOpacity = baseBrushOpacity
        dragMode = DragMode.NONE
        menuStack.clear()
        hoveredIndex = -1
        hoveredEditBadge = false
        waitingForStylus = true
        invalidate()
    }

    fun showImmediatelyAt(x: Float, y: Float, rootItems: List<PieItem>, brushSize: Float = 20f, brushOpacity: Int = 100) {
        prepareForStylus(rootItems, brushSize, brushOpacity)
        anchorAt(x, y)
    }

    fun showPinnedAt(x: Float, y: Float, rootItems: List<PieItem>) {
        rootItemsCache = rootItems
        isEditModeActive = true
        waitingForStylus = false
        dragMode = DragMode.NONE
        menuStack.clear()
        menuStack.addLast(rootItemsCache)
        hoveredIndex = -1
        hoveredEditBadge = false
        centerX = x
        centerY = y
        anchorX = x
        anchorY = y
        invalidate()
    }

    fun refreshItems(rootItems: List<PieItem>) {
        rootItemsCache = rootItems
        if (isEditModeActive) {
            val depth = menuStack.size
            if (depth <= 1) {
                menuStack.clear()
                menuStack.addLast(rootItemsCache)
            }
            invalidate()
        }
    }

    private fun anchorAt(x: Float, y: Float) {
        waitingForStylus = false
        menuStack.clear()
        menuStack.addLast(rootItemsCache)
        hoveredIndex = -1
        hoveredEditBadge = false
        anchorX = x
        anchorY = y
        lastX = x
        lastY = y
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

    private fun getGearBadgeCenter(): PointF {
        val offset = dp(34f)
        val gx = if (isLeftSide()) centerX + offset else centerX - offset
        return PointF(gx, centerY)
    }

    private fun getItemCenter(idx: Int, count: Int): PointF {
        if (style.shape == SectorShape.HALF_OVAL) {
            return getHalfOvalNodePos(idx, count)
        }
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)
        val midR = (innerR + outerR) / 2f
        val stepDeg = 360f / count
        val gap = if (count > 1) style.gapDegrees else 0f
        val startDeg = -90f - stepDeg / 2f + idx * stepDeg + gap / 2f
        val sweepDeg = (stepDeg - gap).coerceAtLeast(1f)
        val midRad = Math.toRadians((startDeg + sweepDeg / 2f).toDouble())
        return PointF(centerX + (midR * cos(midRad)).toFloat(), centerY + (midR * sin(midRad)).toFloat())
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

        if (!isEditModeActive) {
            val gp = getGearBadgeCenter()
            val gr = dp(18f)
            canvas.drawCircle(gp.x, gp.y, gr, if (hoveredEditBadge) activePaint else gearPaint)
            drawFittedText(canvas, "⚙", gp.x, gp.y, gr * 1.5f)
        }
    }

    private fun drawSizeHud(canvas: Canvas) {
        val r = (currentBrushSize / 2f).coerceIn(dp(4f), dp(260f))
        canvas.drawCircle(anchorX, anchorY, r, brushPreviewPaint)
        val label = String.format(Locale.US, "Размер: %.1f px", currentBrushSize)
        drawHudPill(canvas, anchorX, anchorY - r - dp(28f), label, (currentBrushSize / 1000f).coerceIn(0f, 1f), hudAccentPaint)
    }

    private fun drawOpacityHud(canvas: Canvas) {
        val label = "Непрозрачность: $currentBrushOpacity%"
        drawHudPill(canvas, anchorX, anchorY - dp(40f), label, currentBrushOpacity / 100f, hudOpacityPaint)
    }

    private fun drawHudPill(canvas: Canvas, cx: Float, cy: Float, text: String, progress: Float, barPaint: Paint) {
        val safeCy = cy.coerceAtLeast(dp(32f))
        val w = dp(185f)
        val h = dp(38f)
        val rect = RectF(cx - w / 2f, safeCy - h / 2f, cx + w / 2f, safeCy + h / 2f)
        canvas.drawRoundRect(rect, dp(12f), dp(12f), hudBgPaint)
        val barRect = RectF(rect.left + dp(8f), rect.bottom - dp(6f), rect.left + dp(8f) + (w - dp(16f)) * progress, rect.bottom - dp(3f))
        canvas.drawRoundRect(barRect, dp(2f), dp(2f), barPaint)
        textPaint.textSize = sp(13f)
        val ty = safeCy - dp(2f) - (textPaint.descent() + textPaint.ascent()) / 2f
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
        items.forEachIndexed { idx, item ->
            val pt = getHalfOvalNodePos(idx, items.size)
            val paint = if (idx == hoveredIndex) activePaint else {
                item.colorHex?.let { hex ->
                    Paint(bgPaint).apply { color = runCatching { Color.parseColor(hex) }.getOrDefault(bgPaint.color) }
                } ?: bgPaint
            }
            canvas.drawCircle(pt.x, pt.y, nodeR, paint)
            if (isEditModeActive) {
                val stroke = if (item.id == editingItemId) selectedEditStrokePaint else editStrokePaint
                canvas.drawCircle(pt.x, pt.y, nodeR, stroke)
            }
            drawFittedText(canvas, item.label, pt.x, pt.y, nodeR * 1.75f)
        }

        if (style.showCenterButton || menuStack.size > 1) {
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
            val cx = centerX + (midR * cos(midRad)).toFloat()
            val cy = centerY + (midR * sin(midRad)).toFloat()

            when (style.shape) {
                SectorShape.WEDGE -> {
                    sectorPath.reset()
                    sectorPath.arcTo(outerRect, startDeg, sweepDeg, true)
                    sectorPath.arcTo(innerRect, startDeg + sweepDeg, -sweepDeg, false)
                    sectorPath.close()
                    canvas.drawPath(sectorPath, paint)
                }
                SectorShape.CIRCLE -> {
                    val btnR = ((outerR - innerR) * 0.48f).coerceAtLeast(dp(24f))
                    canvas.drawCircle(cx, cy, btnR, paint)
                }
                SectorShape.CAPSULE, SectorShape.HALF_OVAL -> {
                    val w = dp(82f)
                    val h = dp(38f)
                    val cr = dp(style.cornerRadiusDp)
                    canvas.drawRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, cr, cr, paint)
                }
            }
            if (isEditModeActive && item.id == editingItemId) {
                canvas.drawCircle(cx, cy, dp(26f), selectedEditStrokePaint)
            }
            drawFittedText(canvas, item.label, cx, cy, dp(72f))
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

    private fun processPointerMove(x: Float, y: Float) {
        if (isEditModeActive) {
            updateHover(x, y)
            return
        }
        val stepDx = x - lastX
        val stepDy = y - lastY
        lastX = x
        lastY = y

        val totalDx = x - anchorX
        val totalDy = y - anchorY
        val slop = dp(20f)

        if (enableDragGestures && hypot(totalDx, totalDy) > slop && hoveredIndex == -1 && !hoveredEditBadge) {
            val moveAngleCheckDx = if (hypot(stepDx, stepDy) > dp(2f)) stepDx else totalDx
            val moveAngleCheckDy = if (hypot(stepDx, stepDy) > dp(2f)) stepDy else totalDy

            val nextMode = if (abs(moveAngleCheckDy) > abs(moveAngleCheckDx) * 1.15f) {
                DragMode.SIZE
            } else if (abs(moveAngleCheckDx) > abs(moveAngleCheckDy) * 1.15f) {
                DragMode.OPACITY
            } else {
                dragMode
            }

            if (nextMode != DragMode.NONE && nextMode != dragMode) {
                dragMode = nextMode
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }

        when (dragMode) {
            DragMode.SIZE -> {
                val speedFactor = when {
                    currentBrushSize < 50f -> 0.35f
                    currentBrushSize < 200f -> 1.0f
                    else -> 2.5f
                }
                val deltaSize = (-stepDy / dp(1f)) * speedFactor
                currentBrushSize = (currentBrushSize + deltaSize).coerceIn(1f, 1000f)
                if (abs(currentBrushSize - lastSentSize) >= 0.5f) {
                    lastSentSize = currentBrushSize
                    onAdjustBrush("brush_size", String.format(Locale.US, "%.1f", currentBrushSize))
                }
                invalidate()
            }
            DragMode.OPACITY -> {
                val deltaOp = (stepDx / dp(2.2f))
                val nextOp = (currentBrushOpacity + deltaOp).roundToInt().coerceIn(0, 100)
                if (nextOp != currentBrushOpacity) {
                    currentBrushOpacity = nextOp
                    if (currentBrushOpacity != lastSentOpacity) {
                        lastSentOpacity = currentBrushOpacity
                        onAdjustBrush("brush_opacity", currentBrushOpacity.toString())
                    }
                }
                invalidate()
            }
            DragMode.NONE -> updateHover(x, y)
        }
    }

    private fun finishInteraction(x: Float, y: Float) {
        if (dragMode != DragMode.NONE) {
            dragMode = DragMode.NONE
            onDismiss()
            return
        }
        if (hoveredEditBadge && !isEditModeActive) {
            hoveredEditBadge = false
            onRequestEdit()
            return
        }
        val items = currentItems()
        val dist = hypot(x - centerX, y - centerY)
        val centerR = if (style.shape == SectorShape.HALF_OVAL) dp(24f) else dp(style.innerRadiusDp)

        if (hoveredIndex in items.indices) {
            val chosen = items[hoveredIndex]
            if (isEditModeActive) {
                val pt = getItemCenter(hoveredIndex, items.size)
                if (chosen.cmd == "submenu" && chosen.children.isNotEmpty()) {
                    menuStack.addLast(chosen.children)
                    hoveredIndex = -1
                    invalidate()
                }
                onEditItemDirectly(chosen, pt.x, pt.y)
            } else {
                if (chosen.cmd == "submenu" && chosen.children.isNotEmpty()) {
                    menuStack.addLast(chosen.children)
                    hoveredIndex = -1
                    invalidate()
                } else {
                    onSelectItem(chosen)
                }
            }
        } else if ((style.showCenterButton || menuStack.size > 1) && dist < centerR) {
            if (menuStack.size > 1) {
                menuStack.removeLast()
                hoveredIndex = -1
                invalidate()
            } else if (!isEditModeActive) {
                onDismiss()
            }
        } else if (!isEditModeActive) {
            onDismiss()
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val stylusBtnDown = (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) ||
                (event.buttonState and MotionEvent.BUTTON_TERTIARY != 0)

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                if (waitingForStylus) {
                    anchorAt(event.x, event.y)
                    return true
                }
                if (stylusBtnDown && !isEditModeActive) {
                    processPointerMove(event.x, event.y)
                } else if (dragMode != DragMode.NONE) {
                    finishInteraction(event.x, event.y)
                } else {
                    updateHover(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (!isEditModeActive && (dragMode != DragMode.NONE || hoveredIndex != -1 || hoveredEditBadge)) {
                    finishInteraction(event.x, event.y)
                    return true
                }
            }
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
                anchorX = event.x
                anchorY = event.y
                lastX = event.x
                lastY = event.y
                updateHover(event.x, event.y)
                return if (isEditModeActive) {
                    hoveredIndex != -1 || hypot(event.x - centerX, event.y - centerY) < dp(24f)
                } else true
            }
            MotionEvent.ACTION_MOVE -> {
                processPointerMove(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                finishInteraction(event.x, event.y)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateHover(x: Float, y: Float) {
        val items = currentItems()
        if (items.isEmpty()) return

        val gp = getGearBadgeCenter()
        val nextGear = !isEditModeActive && hypot(x - gp.x, y - gp.y) <= dp(24f)

        val nextHover = if (nextGear) -1 else if (style.shape == SectorShape.HALF_OVAL) {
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

        if (nextHover != hoveredIndex || nextGear != hoveredEditBadge) {
            hoveredIndex = nextHover
            hoveredEditBadge = nextGear
            if (hoveredIndex != -1 || hoveredEditBadge) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            invalidate()
        }
    }
}
