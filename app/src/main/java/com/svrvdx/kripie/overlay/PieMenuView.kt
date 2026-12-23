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
    private var holdingStylusButton = false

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

    private enum class ActiveHandle { NONE, SIZE_BOX, OFFSET_BOX, NODE_SLIDER, CORNER_SLIDER, RECT_W_SLIDER, RECT_H_SLIDER }
    private var activeHandle = ActiveHandle.NONE
    private var handleStartX = 0f
    private var handleStartY = 0f
    private var startRadiusX = 115f
    private var startRadiusY = 215f
    private var startOffsetX = 0f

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

    private val handleBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xF01C2536.toInt() }
    private val handleActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF0288D1.toInt() }
    private val handleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFF4CC9FF.toInt() }
    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x554CC9FF
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }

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
        holdingStylusButton = false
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
        holdingStylusButton = false
        dragMode = DragMode.NONE
        activeHandle = ActiveHandle.NONE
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
            if (activeFolderChildren != null) {
                if (menuStack.size > 1) {
                    menuStack.removeLast()
                }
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

    private fun getGearAnchorCenter(): PointF {
        return PointF(centerX, centerY)
    }

    // 1. Вверху слева — квадратик размера (ширина + высота), следует за меню!
    private fun getSizeHandleCenter(): PointF {
        val pivotX = getArcPivotX()
        val rx = dp(style.radiusXDp)
        val baseRy = dp(style.radiusYDp)
        val ry = if (style.nodeShape == "RECT" && currentItems().size > 1) {
            val minSafeRy = (dp(style.rectHeightDp) + dp(8f)) * (currentItems().size - 1) / 2.35f
            maxOf(baseRy, minSafeRy)
        } else {
            baseRy
        }
        val nodeR = dp(style.nodeRadiusDp)
        val hx = if (isLeftSide()) {
            pivotX - rx - nodeR - dp(26f)
        } else {
            pivotX + rx + nodeR + dp(26f)
        }
        val hy = centerY - ry - nodeR - dp(16f)
        return PointF(
            hx.coerceIn(dp(28f), (width - dp(28f)).coerceAtLeast(dp(28f))),
            hy.coerceIn(dp(64f), (height - dp(110f)).coerceAtLeast(dp(64f)))
        )
    }

    // 2. Слева от дуги — квадратик сдвига по горизонтали, следует за краем меню!
    private fun getOffsetHandleCenter(): PointF {
        val pivotX = getArcPivotX()
        val rx = dp(style.radiusXDp)
        val nodeR = dp(style.nodeRadiusDp)
        val ox = if (isLeftSide()) {
            pivotX - rx - nodeR - dp(32f)
        } else {
            pivotX - nodeR - dp(32f)
        }
        return PointF(
            ox.coerceIn(dp(28f), (width - dp(28f)).coerceAtLeast(dp(28f))),
            centerY
        )
    }

    // 3. Снизу под меню — один компактный ползунок размера кнопок (иконок)
    private fun getNodeSizeSliderRect(): RectF {
        val halfW = dp(112f)
        val bottomY = (centerY + dp(style.radiusYDp) + dp(style.nodeRadiusDp) + dp(38f))
            .coerceAtMost((height - dp(44f)).coerceAtLeast(dp(180f)))
        val menuCenterX = if (currentItems().isNotEmpty()) {
            getHalfOvalNodePos(0, currentItems().size).x
        } else {
            getArcPivotX() - dp(36f)
        }
        val cx = menuCenterX.coerceIn(halfW + dp(16f), (width - halfW - dp(16f)).coerceAtLeast(halfW + dp(16f)))
        return RectF(cx - halfW, bottomY - dp(8f), cx + halfW, bottomY + dp(8f))
    }

    // 4. Кнопки «+ Кнопка», «Правша/Левша» и «Готово» наверху над меню
    private fun getRectWidthSliderRect(): RectF = getNodeSizeSliderRect()

    private fun getRectHeightSliderRect(): RectF {
        val r = getNodeSizeSliderRect()
        return RectF(r.left, r.bottom + dp(54f), r.right, r.bottom + dp(70f))
    }

    private fun getCustomCornerRect(): RectF {
        val r = getNodeSizeSliderRect()
        return RectF(r.left, r.bottom + dp(108f), r.right, r.bottom + dp(124f))
    }

    private fun getTopAddButtonCenter(): PointF {
        val items = currentItems()
        return if (items.isNotEmpty()) {
            val topNode = getHalfOvalNodePos(0, items.size)
            val nodeHalfW = if (style.nodeShape == "RECT") dp(style.rectWidthDp) / 2f else dp(style.nodeRadiusDp)
            val dirToCenter = if (isLeftSide()) 1f else -1f
            val px = (topNode.x + dirToCenter * (nodeHalfW + dp(28f))).coerceIn(dp(26f), (width - dp(26f)).coerceAtLeast(dp(26f)))
            PointF(px, topNode.y)
        } else {
            PointF(centerX, centerY - dp(56f))
        }
    }

    private fun getTopFlipButtonCenter(): PointF {
        val topMenuY = (centerY - dp(style.radiusYDp) - dp(style.nodeRadiusDp) - dp(52f))
            .coerceIn(dp(30f), (height - dp(160f)).coerceAtLeast(dp(30f)))
        val menuCenterX = if (currentItems().isNotEmpty()) {
            getHalfOvalNodePos(0, currentItems().size).x
        } else {
            getArcPivotX() - dp(36f)
        }
        val cx = menuCenterX.coerceIn(dp(72f), (width - dp(72f)).coerceAtLeast(dp(72f)))
        return PointF(cx - dp(48f), topMenuY)
    }

    private fun getTopShapeBtnCenter(): PointF {
        val flipPt = getTopFlipButtonCenter()
        return PointF(flipPt.x + dp(48f), flipPt.y)
    }

    private fun getTopDoneButtonCenter(): PointF {
        val flipPt = getTopFlipButtonCenter()
        return PointF(flipPt.x + dp(96f), flipPt.y)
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

    private fun drawSquareHandle(canvas: Canvas, pt: PointF, icon: String, label: String, active: Boolean) {
        val half = dp(13f)
        val rect = RectF(pt.x - half, pt.y - half, pt.x + half, pt.y + half)
        canvas.drawRoundRect(rect, dp(7f), dp(7f), if (active) handleActivePaint else handleBoxPaint)
        canvas.drawRoundRect(rect, dp(7f), dp(7f), handleBorderPaint)
        drawFittedText(canvas, icon, pt.x, pt.y, half * 1.65f, 12f)
    }

    private fun drawNodeSizeSlider(canvas: Canvas, rect: RectF, norm: Float, label: String) {
        canvas.drawRoundRect(rect, dp(8f), dp(8f), sliderTrackPaint)
        canvas.drawRoundRect(rect, dp(8f), dp(8f), sliderBorderPaint)
        val knobX = rect.left + norm * rect.width()
        canvas.drawRoundRect(RectF(rect.left, rect.top, knobX, rect.bottom), dp(8f), dp(8f), sliderFillPaint)
        canvas.drawCircle(knobX, rect.centerY(), dp(12f), sliderFillPaint)
        val pillW = dp(92f)
        val pillH = dp(19f)
        val py = rect.bottom + dp(16f)
        canvas.drawRoundRect(rect.centerX() - pillW / 2f, py - pillH / 2f, rect.centerX() + pillW / 2f, py + pillH / 2f, dp(6f), dp(6f), sliderLabelBgPaint)
        drawFittedText(canvas, label, rect.centerX(), py, pillW * 0.9f, 11f)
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
        if (holdingStylusButton && !isEditModeActive) {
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
            val iconR = dp(18f)
            val addPt = getTopAddButtonCenter()
            canvas.drawCircle(addPt.x, addPt.y, iconR, addBtnPaint)
            canvas.drawCircle(addPt.x, addPt.y, iconR, handleBorderPaint)
            drawFittedText(canvas, "+", addPt.x, addPt.y, iconR * 1.4f, 18f)

            val flipPt = getTopFlipButtonCenter()
            canvas.drawCircle(flipPt.x, flipPt.y, iconR, gearPaint)
            canvas.drawCircle(flipPt.x, flipPt.y, iconR, handleBorderPaint)
            drawFittedText(canvas, "⇄", flipPt.x, flipPt.y, iconR * 1.4f, 15f)

            val shapePt = getTopShapeBtnCenter()
            val shapeIcon = if (style.nodeShape == "RECT") "◯" else "▢"
            canvas.drawCircle(shapePt.x, shapePt.y, iconR, gearPaint)
            canvas.drawCircle(shapePt.x, shapePt.y, iconR, handleBorderPaint)
            drawFittedText(canvas, shapeIcon, shapePt.x, shapePt.y, iconR * 1.4f, 15f)

            val donePt = getTopDoneButtonCenter()
            if (hypot(x - donePt.x, y - donePt.y) <= dp(24f)) {
                onFinishEdit()
                return
            }
            val shapePt = getTopShapeBtnCenter()
            if (hypot(x - shapePt.x, y - shapePt.y) <= dp(24f)) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val nextShape = if (style.nodeShape == "RECT") "CIRCLE" else "RECT"
                style = style.copy(nodeShape = nextShape)
                onUpdateStyle(style)
                invalidate()
                return
            }
            val flipPt = getTopFlipButtonCenter()
            if (hypot(x - flipPt.x, y - flipPt.y) <= dp(24f)) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onUpdateStyle(style.copy(flipLeft = !style.flipLeft, autoFlipEdge = false, menuOffsetXDp = -style.menuOffsetXDp))
                return
            }
            val addPt = getTopAddButtonCenter()
            if (hypot(x - addPt.x, y - addPt.y) <= dp(24f)) {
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
                    holdingStylusButton = stylusBtnDown && !isEditModeActive
                    invalidate()
                    return true
                }
                if (stylusBtnDown && !isEditModeActive) {
                    if (!holdingStylusButton && dragMode == DragMode.NONE && hoveredIndex == -1 && !hoveredActionBadge) {
                        holdingStylusButton = true
                        anchorX = event.x
                        anchorY = event.y
                        lastX = event.x
                        lastY = event.y
                    }
                    processPointerMove(event.x, event.y)
                } else if (holdingStylusButton) {
                    val wasAdjusting = (dragMode != DragMode.NONE)
                    holdingStylusButton = false
                    dragMode = DragMode.NONE
                    if (wasAdjusting) {
                        onDismiss()
                    } else {
                        centerX = event.x
                        centerY = event.y
                        anchorX = event.x
                        anchorY = event.y
                        hoveredIndex = -1
                        hoveredActionBadge = false
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                    }
                } else if (dragMode != DragMode.NONE) {
                    finishInteraction(event.x, event.y)
                } else {
                    updateHover(event.x, event.y)
                }
                return true
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> {
                if (!isEditModeActive && holdingStylusButton) {
                    val wasAdjusting = (dragMode != DragMode.NONE)
                    holdingStylusButton = false
                    dragMode = DragMode.NONE
                    if (wasAdjusting) {
                        onDismiss()
                    } else {
                        centerX = event.x
                        centerY = event.y
                        anchorX = event.x
                        anchorY = event.y
                        hoveredIndex = -1
                        hoveredActionBadge = false
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                    }
                    return true
                }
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
                    val sizePt = getSizeHandleCenter()
                    if (hypot(event.x - sizePt.x, event.y - sizePt.y) <= dp(32f)) {
                        activeHandle = ActiveHandle.SIZE_BOX
                        handleStartX = event.x
                        handleStartY = event.y
                        startRadiusX = style.radiusXDp
                        startRadiusY = style.radiusYDp
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                        return true
                    }

                    val offPt = getOffsetHandleCenter()
                    if (hypot(event.x - offPt.x, event.y - offPt.y) <= dp(32f)) {
                        activeHandle = ActiveHandle.OFFSET_BOX
                        handleStartX = event.x
                        handleStartY = event.y
                        startOffsetX = style.menuOffsetXDp
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                        return true
                    }

        val padX = dp(20f)
        val padY = dp(17f)
        if (style.nodeShape == "RECT") {
            val wRect = getRectWidthSliderRect()
            if (event.x in (wRect.left - padX)..(wRect.right + padX) && abs(event.y - wRect.centerY()) <= padY) {
                activeHandle = ActiveHandle.RECT_W_SLIDER
                handleInteractiveDrag(event.x, event.y)
                return true
            }
            val hRect = getRectHeightSliderRect()
            if (event.x in (hRect.left - padX)..(hRect.right + padX) && abs(event.y - hRect.centerY()) <= padY) {
                activeHandle = ActiveHandle.RECT_H_SLIDER
                handleInteractiveDrag(event.x, event.y)
                return true
            }
            val crRect = getCustomCornerRect()
            if (event.x in (crRect.left - padX)..(crRect.right + padX) && abs(event.y - crRect.centerY()) <= padY) {
                activeHandle = ActiveHandle.CORNER_SLIDER
                handleInteractiveDrag(event.x, event.y)
                return true
            }
        } else {
            val rRect = getNodeSizeSliderRect()
            if (RectF(rRect.left - padX, rRect.top - padY, rRect.right + padX, rRect.bottom + padY).contains(event.x, event.y)) {
                activeHandle = ActiveHandle.NODE_SLIDER
                handleInteractiveDrag(event.x, event.y)
                return true
            }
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
                if (isEditModeActive || draggingItemIdx != -1) {
                    processPointerMove(event.x, event.y)
                } else {
                    updateHover(event.x, event.y)
                }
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
