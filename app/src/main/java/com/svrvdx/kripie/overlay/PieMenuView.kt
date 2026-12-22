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
    private val onFinishEdit: () -> Unit = {},
    private val onEditItemDirectly: (item: PieItem, screenX: Float, screenY: Float) -> Unit = { _, _, _ -> },
    private val onMoveItem: (index: Int, delta: Int) -> Unit = { _, _ -> },
    private val onDeleteItem: (index: Int) -> Unit = { _ -> },
    private val onAddItem: () -> Unit = {},
    private val onUpdateStyle: (PieStyle) -> Unit = {},
    private val onExitSubmenu: () -> Unit = {},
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
    private var hoveredActionBadge = false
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

    private enum class ActiveSlider { NONE, HEIGHT, WIDTH, NODE_SIZE, OFFSET_X }
    private var activeSlider = ActiveSlider.NONE

    private var draggingItemIdx = -1
    private var isDraggingItem = false
    private var isHoveringTrash = false
    private var dragPointerX = 0f
    private var dragPointerY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xE62B2B36.toInt() }
    private val donePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF2E7D32.toInt() }
    private val trashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xE6C62828.toInt() }
    private val trashActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFF1744.toInt() }
    private val addBtnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xEB1565C0.toInt() }
    private val sliderTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xD91E1E28.toInt() }
    private val sliderBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0x66FFFFFF }
    private val sliderFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF4CC9FF.toInt() }
    private val sliderLabelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xD914141A.toInt() }
    private val editStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = 0xFFFFB74D.toInt()
    }
    private val selectedEditStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = 0xFF4CC9FF.toInt()
    }
    private val draggingGhostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xF53B82F6.toInt()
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
        draggingItemIdx = -1
        isDraggingItem = false
        isHoveringTrash = false
        menuStack.clear()
        hoveredIndex = -1
        hoveredActionBadge = false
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
        draggingItemIdx = -1
        isDraggingItem = false
        isHoveringTrash = false
        menuStack.clear()
        menuStack.addLast(rootItemsCache)
        hoveredIndex = -1
        hoveredActionBadge = false
        centerX = x
        centerY = y
        anchorX = x
        anchorY = y
        invalidate()
    }

    fun enterFolderInEditMode(children: List<PieItem>) {
        if (isEditModeActive) {
            menuStack.addLast(children)
            hoveredIndex = -1
            invalidate()
        }
    }

    fun refreshItems(rootItems: List<PieItem>, activeFolderChildren: List<PieItem>? = null) {
        rootItemsCache = rootItems
        if (isEditModeActive) {
            if (activeFolderChildren != null && menuStack.size > 1) {
                menuStack.removeLast()
                menuStack.addLast(activeFolderChildren)
            } else {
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
        hoveredActionBadge = false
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

    private fun getArcPivotX(): Float = centerX + dp(style.menuOffsetXDp)

    // Место кнопки настройки (шестерёнки) — сюда же встаёт кружок удаления при перетаскивании!
    private fun getGearAnchorCenter(): PointF {
        val offset = dp(38f)
        val gx = if (isLeftSide()) centerX + offset else centerX - offset
        return PointF(gx, centerY)
    }

    // Ползунок размера кнопок сверху над меню
    private fun getNodeSizeSliderRect(): RectF {
        val halfW = dp(125f)
        val topY = (centerY - dp(style.radiusYDp) - dp(style.nodeRadiusDp) - dp(38f)).coerceAtLeast(dp(84f))
        val cx = centerX.coerceIn(halfW + dp(24f), (width - halfW - dp(24f)).coerceAtLeast(halfW + dp(24f)))
        return RectF(cx - halfW, topY - dp(8f), cx + halfW, topY + dp(8f))
    }

    // Кнопки «+ Кнопка» и «Готово» строго ВВЕРХУ выше меню и верхнего ползунка!
    private fun getTopAddButtonCenter(): PointF {
        val rRect = getNodeSizeSliderRect()
        val y = (rRect.top - dp(28f)).coerceAtLeast(dp(26f))
        return PointF(rRect.centerX() - dp(54f), y)
    }

    private fun getTopDoneButtonCenter(): PointF {
        val rRect = getNodeSizeSliderRect()
        val y = (rRect.top - dp(28f)).coerceAtLeast(dp(26f))
        return PointF(rRect.centerX() + dp(54f), y)
    }

    private fun getHeightSliderRect(): RectF {
        val maxSpan = dp(220f)
        val leftmostX = if (isLeftSide()) {
            getArcPivotX() - dp(style.radiusXDp) - dp(style.nodeRadiusDp) - dp(44f)
        } else {
            getArcPivotX() - dp(style.nodeRadiusDp) - dp(44f)
        }
        val trackX = leftmostX.coerceAtLeast(dp(26f))
        return RectF(trackX - dp(8f), centerY - maxSpan, trackX + dp(8f), centerY + maxSpan)
    }

    private fun getWidthSliderRect(): RectF {
        val halfW = dp(135f)
        val bottomY = (centerY + dp(style.radiusYDp) + dp(style.nodeRadiusDp) + dp(46f)).coerceAtMost(height - dp(92f))
        val cx = centerX.coerceIn(halfW + dp(24f), (width - halfW - dp(24f)).coerceAtLeast(halfW + dp(24f)))
        return RectF(cx - halfW, bottomY - dp(8f), cx + halfW, bottomY + dp(8f))
    }

    private fun getOffsetXSliderRect(): RectF {
        val wRect = getWidthSliderRect()
        val oy = (wRect.bottom + dp(38f)).coerceAtMost(height - dp(38f))
        return RectF(wRect.left, oy - dp(8f), wRect.right, oy + dp(8f))
    }

    private fun getItemCenter(idx: Int, count: Int): PointF {
        if (style.shape == SectorShape.HALF_OVAL) {
            return getHalfOvalNodePos(idx, count)
        }
        val pivotX = getArcPivotX()
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)
        val midR = (innerR + outerR) / 2f
        val stepDeg = 360f / count
        val gap = if (count > 1) style.gapDegrees else 0f
        val startDeg = -90f - stepDeg / 2f + idx * stepDeg + gap / 2f
        val sweepDeg = (stepDeg - gap).coerceAtLeast(1f)
        val midRad = Math.toRadians((startDeg + sweepDeg / 2f).toDouble())
        return PointF(pivotX + (midR * cos(midRad)).toFloat(), centerY + (midR * sin(midRad)).toFloat())
    }

    private fun drawCleanSlider(canvas: Canvas, rect: RectF, norm: Float, label: String, vertical: Boolean) {
        canvas.drawRoundRect(rect, dp(8f), dp(8f), sliderTrackPaint)
        canvas.drawRoundRect(rect, dp(8f), dp(8f), sliderBorderPaint)

        val knobR = dp(12f)
        if (vertical) {
            val knobY = rect.bottom - norm * rect.height()
            canvas.drawRoundRect(RectF(rect.left, knobY, rect.right, rect.bottom), dp(8f), dp(8f), sliderFillPaint)
            canvas.drawCircle(rect.centerX(), knobY, knobR, sliderFillPaint)
            val pillW = dp(64f)
            val pillH = dp(20f)
            val py = rect.top - dp(16f)
            canvas.drawRoundRect(rect.centerX() - pillW / 2f, py - pillH / 2f, rect.centerX() + pillW / 2f, py + pillH / 2f, dp(6f), dp(6f), sliderLabelBgPaint)
            drawFittedText(canvas, label, rect.centerX(), py, pillW * 0.9f, 11f)
        } else {
            val knobX = rect.left + norm * rect.width()
            canvas.drawRoundRect(RectF(rect.left, rect.top, knobX, rect.bottom), dp(8f), dp(8f), sliderFillPaint)
            canvas.drawCircle(knobX, rect.centerY(), knobR, sliderFillPaint)
            val pillW = dp(96f)
            val pillH = dp(19f)
            val py = rect.bottom + dp(16f)
            canvas.drawRoundRect(rect.centerX() - pillW / 2f, py - pillH / 2f, rect.centerX() + pillW / 2f, py + pillH / 2f, dp(6f), dp(6f), sliderLabelBgPaint)
            drawFittedText(canvas, label, rect.centerX(), py, pillW * 0.9f, 11f)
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

        val gp = getGearAnchorCenter()
        if (isEditModeActive) {
            val btnW = dp(96f)
            val btnH = dp(34f)
            val addPt = getTopAddButtonCenter()
            canvas.drawRoundRect(addPt.x - btnW / 2f, addPt.y - btnH / 2f, addPt.x + btnW / 2f, addPt.y + btnH / 2f, dp(17f), dp(17f), addBtnPaint)
            drawFittedText(canvas, "+ Кнопка", addPt.x, addPt.y, btnW * 0.9f, 13f)

            val donePt = getTopDoneButtonCenter()
            canvas.drawRoundRect(donePt.x - btnW / 2f, donePt.y - btnH / 2f, donePt.x + btnW / 2f, donePt.y + btnH / 2f, dp(17f), dp(17f), donePaint)
            drawFittedText(canvas, "Готово", donePt.x, donePt.y, btnW * 0.9f, 13f)

            val hNorm = ((style.radiusYDp - 80f) / (360f - 80f)).coerceIn(0f, 1f)
            drawCleanSlider(canvas, getHeightSliderRect(), hNorm, "Высота: ${style.radiusYDp.toInt()}", vertical = true)

            val rNorm = ((style.nodeRadiusDp - 18f) / (56f - 18f)).coerceIn(0f, 1f)
            drawCleanSlider(canvas, getNodeSizeSliderRect(), rNorm, "Размер: ${style.nodeRadiusDp.toInt()}", vertical = false)

            val wNormRaw = ((style.radiusXDp - 40f) / (280f - 40f)).coerceIn(0f, 1f)
            val wDisplayNorm = if (isLeftSide()) 1f - wNormRaw else wNormRaw
            drawCleanSlider(canvas, getWidthSliderRect(), wDisplayNorm, "Ширина: ${style.radiusXDp.toInt()}", vertical = false)

            val offNorm = ((style.menuOffsetXDp - (-180f)) / 360f).coerceIn(0f, 1f)
            drawCleanSlider(canvas, getOffsetXSliderRect(), offNorm, "Сдвиг X: ${style.menuOffsetXDp.toInt()}", vertical = false)

            // Кнопка удаления появляется СТРОГО на месте кнопки настройки (шестерёнки) при перетаскивании!
            if (isDraggingItem) {
                val trR = if (isHoveringTrash) dp(32f) else dp(24f)
                canvas.drawCircle(gp.x, gp.y, trR, if (isHoveringTrash) trashActivePaint else trashPaint)
                canvas.drawCircle(gp.x, gp.y, trR, sliderBorderPaint)
                drawFittedText(canvas, "✕", gp.x, gp.y, trR * 1.4f, 16f)
            }
        } else {
            val gr = dp(18f)
            canvas.drawCircle(gp.x, gp.y, gr, if (hoveredActionBadge) activePaint else gearPaint)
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
        val pivotX = getArcPivotX()
        val rx = dp(style.radiusXDp)
        val ry = dp(style.radiusYDp)
        val halfSpan = style.arcSpanDegrees / 2f
        val baseAngle = if (isLeftSide()) 180f else 0f
        val dir = if (isLeftSide()) -1f else 1f
        val t = if (count == 1) 0f else (idx.toFloat() / (count - 1)) * 2f - 1f
        val deg = baseAngle + dir * t * halfSpan
        val rad = Math.toRadians(deg.toDouble())
        return PointF(pivotX + (rx * cos(rad)).toFloat(), centerY + (ry * sin(rad)).toFloat())
    }

    private fun drawHalfOval(canvas: Canvas, items: List<PieItem>) {
        val nodeR = dp(style.nodeRadiusDp)
        items.forEachIndexed { idx, item ->
            val isBeingDragged = isEditModeActive && isDraggingItem && idx == draggingItemIdx
            val pt = getHalfOvalNodePos(idx, items.size)
            val paint = if (idx == hoveredIndex && !isBeingDragged) activePaint else {
                item.colorHex?.let { hex ->
                    Paint(bgPaint).apply {
                        color = runCatching { Color.parseColor(hex) }.getOrDefault(bgPaint.color)
                        if (isBeingDragged) alpha = 85
                    }
                } ?: Paint(bgPaint).apply { if (isBeingDragged) alpha = 85 }
            }
            canvas.drawCircle(pt.x, pt.y, nodeR, paint)
            if (isEditModeActive && !isBeingDragged) {
                val stroke = if (item.id == editingItemId) selectedEditStrokePaint else editStrokePaint
                canvas.drawCircle(pt.x, pt.y, nodeR, stroke)
            }
            if (!isBeingDragged) {
                drawFittedText(canvas, item.label, pt.x, pt.y, nodeR * 1.75f)
            }
        }

        if (isEditModeActive && isDraggingItem && draggingItemIdx in items.indices) {
            val dragged = items[draggingItemIdx]
            val ghostPaint = if (isHoveringTrash) trashActivePaint else draggingGhostPaint
            canvas.drawCircle(dragPointerX, dragPointerY, nodeR * 1.05f, ghostPaint)
            canvas.drawCircle(dragPointerX, dragPointerY, nodeR * 1.05f, selectedEditStrokePaint)
            drawFittedText(canvas, dragged.label, dragPointerX, dragPointerY, nodeR * 1.8f)
        }

        if (menuStack.size > 1) {
            val cr = dp(22f)
            canvas.drawCircle(centerX, centerY, cr, centerPaint)
            drawFittedText(canvas, "◂", centerX, centerY, cr * 1.6f)
        }
    }

    private fun drawCircular(canvas: Canvas, items: List<PieItem>) {
        val pivotX = getArcPivotX()
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)
        val midR = (innerR + outerR) / 2f
        val stepDeg = 360f / items.size
        val gap = if (items.size > 1) style.gapDegrees else 0f

        outerRect.set(pivotX - outerR, centerY - outerR, pivotX + outerR, centerY + outerR)
        innerRect.set(pivotX - innerR, centerY - innerR, pivotX + innerR, centerY + innerR)

        items.forEachIndexed { idx, item ->
            val startDeg = -90f - stepDeg / 2f + idx * stepDeg + gap / 2f
            val sweepDeg = (stepDeg - gap).coerceAtLeast(1f)
            val midRad = Math.toRadians((startDeg + sweepDeg / 2f).toDouble())
            val paint = if (idx == hoveredIndex) activePaint else bgPaint
            val cx = pivotX + (midR * cos(midRad)).toFloat()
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

        if (menuStack.size > 1) {
            canvas.drawCircle(centerX, centerY, innerR - dp(4f), centerPaint)
            drawFittedText(canvas, "◂", centerX, centerY, innerR * 1.5f)
        }
    }

    private fun drawFittedText(canvas: Canvas, text: String, cx: Float, cy: Float, maxWidth: Float, overrideSp: Float? = null) {
        val baseSize = sp(overrideSp ?: style.fontSizeSp)
        textPaint.textSize = baseSize
        val measured = textPaint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            textPaint.textSize = (baseSize * (maxWidth / measured)).coerceAtLeast(sp(8.5f))
        }
        val ty = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, ty, textPaint)
    }

    private fun handleSliderDrag(x: Float, y: Float) {
        when (activeSlider) {
            ActiveSlider.HEIGHT -> {
                val hRect = getHeightSliderRect()
                val norm = ((hRect.bottom - y) / hRect.height()).coerceIn(0f, 1f)
                val newY = 80f + norm * (360f - 80f)
                onUpdateStyle(style.copy(radiusYDp = newY))
            }
            ActiveSlider.NODE_SIZE -> {
                val rRect = getNodeSizeSliderRect()
                val norm = ((x - rRect.left) / rRect.width()).coerceIn(0f, 1f)
                val newR = 18f + norm * (56f - 18f)
                onUpdateStyle(style.copy(nodeRadiusDp = newR))
            }
            ActiveSlider.WIDTH -> {
                val wRect = getWidthSliderRect()
                val rawNorm = ((x - wRect.left) / wRect.width()).coerceIn(0f, 1f)
                val norm = if (isLeftSide()) 1f - rawNorm else rawNorm
                val newX = 40f + norm * (280f - 40f)
                onUpdateStyle(style.copy(radiusXDp = newX))
            }
            ActiveSlider.OFFSET_X -> {
                val oRect = getOffsetXSliderRect()
                val norm = ((x - oRect.left) / oRect.width()).coerceIn(0f, 1f)
                val newOff = -180f + norm * 360f
                onUpdateStyle(style.copy(menuOffsetXDp = newOff))
            }
            ActiveSlider.NONE -> Unit
        }
    }

    private fun findNodeAt(x: Float, y: Float): Int {
        val items = currentItems()
        if (items.isEmpty()) return -1
        return if (style.shape == SectorShape.HALF_OVAL) {
            val hitRadius = dp(style.nodeRadiusDp * 1.15f)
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
            val pivotX = getArcPivotX()
            val dx = x - pivotX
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
    }

    private fun processPointerMove(x: Float, y: Float) {
        if (isEditModeActive) {
            if (activeSlider != ActiveSlider.NONE) {
                handleSliderDrag(x, y)
                return
            }
            if (draggingItemIdx != -1) {
                val distFromStart = hypot(x - anchorX, y - anchorY)
                if (!isDraggingItem && distFromStart > dp(14f)) {
                    isDraggingItem = true
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                if (isDraggingItem) {
                    dragPointerX = x
                    dragPointerY = y
                    val gp = getGearAnchorCenter()
                    val overTrash = hypot(x - gp.x, y - gp.y) <= dp(38f)
                    if (overTrash != isHoveringTrash) {
                        isHoveringTrash = overTrash
                        if (isHoveringTrash) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }

                    if (!isHoveringTrash) {
                        val items = currentItems()
                        var closestSlot = draggingItemIdx
                        var minSlotDist = Float.MAX_VALUE
                        items.indices.forEach { idx ->
                            val slotPt = getItemCenter(idx, items.size)
                            val d = hypot(x - slotPt.x, y - slotPt.y)
                            if (d < minSlotDist) {
                                minSlotDist = d
                                closestSlot = idx
                            }
                        }
                        if (closestSlot != draggingItemIdx && closestSlot in items.indices) {
                            val delta = closestSlot - draggingItemIdx
                            onMoveItem(draggingItemIdx, delta)
                            draggingItemIdx = closestSlot
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                    invalidate()
                }
                return
            }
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

        if (enableDragGestures && hypot(totalDx, totalDy) > slop && hoveredIndex == -1 && !hoveredActionBadge) {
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
        if (isEditModeActive) {
            if (activeSlider != ActiveSlider.NONE) {
                activeSlider = ActiveSlider.NONE
                return
            }
            if (draggingItemIdx != -1) {
                val wasDragged = isDraggingItem
                val droppedOnTrash = isHoveringTrash
                val idx = draggingItemIdx
                draggingItemIdx = -1
                isDraggingItem = false
                isHoveringTrash = false
                invalidate()

                if (wasDragged) {
                    if (droppedOnTrash) {
                        onDeleteItem(idx)
                    }
                    return
                }

                val items = currentItems()
                if (idx in items.indices) {
                    val chosen = items[idx]
                    val pt = getItemCenter(idx, items.size)
                    onEditItemDirectly(chosen, pt.x, pt.y)
                }
                return
            }

            val donePt = getTopDoneButtonCenter()
            if (abs(x - donePt.x) <= dp(52f) && abs(y - donePt.y) <= dp(22f)) {
                onFinishEdit()
                return
            }
            val addPt = getTopAddButtonCenter()
            if (abs(x - addPt.x) <= dp(52f) && abs(y - addPt.y) <= dp(22f)) {
                onAddItem()
                return
            }
            if (menuStack.size > 1 && hypot(x - centerX, y - centerY) < dp(26f)) {
                menuStack.removeLast()
                hoveredIndex = -1
                onExitSubmenu()
                invalidate()
            }
            return
        }

        if (hoveredActionBadge) {
            hoveredActionBadge = false
            onRequestEdit()
            return
        }
        val items = currentItems()
        val dist = hypot(x - centerX, y - centerY)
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
        } else if (menuStack.size > 1 && dist < centerR) {
            menuStack.removeLast()
            hoveredIndex = -1
            invalidate()
        } else {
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
                if (!isEditModeActive && (dragMode != DragMode.NONE || hoveredIndex != -1 || hoveredActionBadge)) {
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
                if (isEditModeActive) {
                    val pad = dp(18f)
                    val hRect = getHeightSliderRect()
                    val rRect = getNodeSizeSliderRect()
                    val wRect = getWidthSliderRect()
                    val oRect = getOffsetXSliderRect()
                    if (RectF(hRect.left - pad, hRect.top - pad, hRect.right + pad, hRect.bottom + pad).contains(event.x, event.y)) {
                        activeSlider = ActiveSlider.HEIGHT
                        handleSliderDrag(event.x, event.y)
                        return true
                    }
                    if (RectF(rRect.left - pad, rRect.top - pad, rRect.right + pad, rRect.bottom + pad).contains(event.x, event.y)) {
                        activeSlider = ActiveSlider.NODE_SIZE
                        handleSliderDrag(event.x, event.y)
                        return true
                    }
                    if (RectF(wRect.left - pad, wRect.top - pad, wRect.right + pad, wRect.bottom + pad).contains(event.x, event.y)) {
                        activeSlider = ActiveSlider.WIDTH
                        handleSliderDrag(event.x, event.y)
                        return true
                    }
                    if (RectF(oRect.left - pad, oRect.top - pad, oRect.right + pad, oRect.bottom + pad).contains(event.x, event.y)) {
                        activeSlider = ActiveSlider.OFFSET_X
                        handleSliderDrag(event.x, event.y)
                        return true
                    }

                    val hitIdx = findNodeAt(event.x, event.y)
                    if (hitIdx != -1) {
                        draggingItemIdx = hitIdx
                        isDraggingItem = false
                        isHoveringTrash = false
                        dragPointerX = event.x
                        dragPointerY = event.y
                        return true
                    }
                }
                updateHover(event.x, event.y)
                return true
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

        val gp = getGearAnchorCenter()
        val nextGear = !isEditModeActive && hypot(x - gp.x, y - gp.y) <= dp(24f)
        val nextHover = if (nextGear) -1 else findNodeAt(x, y)

        if (nextHover != hoveredIndex || nextGear != hoveredActionBadge) {
            hoveredIndex = nextHover
            hoveredActionBadge = nextGear
            if (hoveredIndex != -1 || hoveredActionBadge) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            invalidate()
        }
    }
}
