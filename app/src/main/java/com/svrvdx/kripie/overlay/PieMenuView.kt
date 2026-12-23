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
        val ry = if (style.nodeShape == "RECT" && items.size > 1) {
            val minSafeRy = (dp(style.rectHeightDp) + dp(8f)) * (items.size - 1) / 2.35f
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
        val halfW = dp(125f)
        val bottomY = (centerY + dp(style.radiusYDp) + dp(style.nodeRadiusDp) + dp(38f))
            .coerceAtMost((height - dp(44f)).coerceAtLeast(dp(180f)))
        val cx = getArcPivotX().coerceIn(halfW + dp(24f), (width - halfW - dp(24f)).coerceAtLeast(halfW + dp(24f)))
        return RectF(cx - halfW, bottomY - dp(8f), cx + halfW, bottomY + dp(8f))
    }

    // 4. Кнопки «+ Кнопка», «Правша/Левша» и «Готово» наверху над меню
    private fun getTopShapeBtnCenter(): PointF {
        val d = getTopDoneButtonCenter()
        return PointF(d.x + dp(100f), d.y)
    }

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
        val topMenuY = (centerY - dp(style.radiusYDp) - dp(style.nodeRadiusDp) - dp(54f))
            .coerceIn(dp(34f), (height - dp(160f)).coerceAtLeast(dp(34f)))
        val cx = getArcPivotX().coerceIn(dp(165f), (width - dp(165f)).coerceAtLeast(dp(165f)))
        return PointF(cx - dp(104f), topMenuY)
    }

    private fun getTopFlipButtonCenter(): PointF {
        val addPt = getTopAddButtonCenter()
        return PointF(addPt.x + dp(104f), addPt.y)
    }

    private fun getTopDoneButtonCenter(): PointF {
        val addPt = getTopAddButtonCenter()
        return PointF(addPt.x + dp(208f), addPt.y)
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
        val half = dp(20f)
        val rect = RectF(pt.x - half, pt.y - half, pt.x + half, pt.y + half)
        canvas.drawRoundRect(rect, dp(9f), dp(9f), if (active) handleActivePaint else handleBoxPaint)
        canvas.drawRoundRect(rect, dp(9f), dp(9f), handleBorderPaint)
        drawFittedText(canvas, icon, pt.x, pt.y, half * 1.6f, 15f)

        val pillW = dp(64f)
        val pillH = dp(17f)
        val py = rect.bottom + dp(13f)
        canvas.drawRoundRect(pt.x - pillW / 2f, py - pillH / 2f, pt.x + pillW / 2f, py + pillH / 2f, dp(6f), dp(6f), sliderLabelBgPaint)
        drawFittedText(canvas, label, pt.x, py, pillW * 0.9f, 10f)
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

        val items = currentItems()
        if (items.isEmpty()) return

        if (style.shape == SectorShape.HALF_OVAL) {
            drawHalfOval(canvas, items)
        } else {
            drawCircular(canvas, items)
        }

        val gp = getGearAnchorCenter()
        if (isEditModeActive) {
            // Кнопки «+ Кнопка», «Правша/Левша» и «Готово» сверху
            val btnW = dp(94f)
            val btnH = dp(34f)
            val addPt = getTopAddButtonCenter()
            canvas.drawRoundRect(addPt.x - btnW / 2f, addPt.y - btnH / 2f, addPt.x + btnW / 2f, addPt.y + btnH / 2f, dp(17f), dp(17f), addBtnPaint)
            drawFittedText(canvas, "+ Кнопка", addPt.x, addPt.y, btnW * 0.9f, 12.5f)

            val flipPt = getTopFlipButtonCenter()
            val flipLabel = if (style.flipLeft) "◀ Правша" else "Левша ▶"
            canvas.drawRoundRect(flipPt.x - btnW / 2f, flipPt.y - btnH / 2f, flipPt.x + btnW / 2f, flipPt.y + btnH / 2f, dp(17f), dp(17f), gearPaint)
            canvas.drawRoundRect(flipPt.x - btnW / 2f, flipPt.y - btnH / 2f, flipPt.x + btnW / 2f, flipPt.y + btnH / 2f, dp(17f), dp(17f), handleBorderPaint)
            drawFittedText(canvas, flipLabel, flipPt.x, flipPt.y, btnW * 0.9f, 12.5f)

            val shapePt = getTopShapeBtnCenter()
            val shapeTxt = if (style.nodeShape == "RECT") "Прямоуг." else "Круглые"
            canvas.drawRoundRect(shapePt.x - btnW / 2f, shapePt.y - btnH / 2f, shapePt.x + btnW / 2f, shapePt.y + btnH / 2f, dp(17f), dp(17f), gearPaint)
            canvas.drawRoundRect(shapePt.x - btnW / 2f, shapePt.y - btnH / 2f, shapePt.x + btnW / 2f, shapePt.y + btnH / 2f, dp(17f), dp(17f), handleBorderPaint)
            drawFittedText(canvas, shapeTxt, shapePt.x, shapePt.y, btnW * 0.9f, 12.5f)
            
            val donePt = getTopDoneButtonCenter()
            canvas.drawRoundRect(donePt.x - btnW / 2f, donePt.y - btnH / 2f, donePt.x + btnW / 2f, donePt.y + btnH / 2f, dp(17f), dp(17f), donePaint)
            drawFittedText(canvas, "Готово", donePt.x, donePt.y, btnW * 0.9f, 12.5f)

            // 1. Квадратик размера (вверху слева, тянется вверх/вниз и влево/вправо, следует за меню)
            val sizePt = getSizeHandleCenter()
            val topNodePt = if (items.isNotEmpty()) getItemCenter(0, items.size) else PointF(getArcPivotX(), centerY)
            canvas.drawLine(sizePt.x, sizePt.y, topNodePt.x, topNodePt.y, guideLinePaint)
            drawSquareHandle(
                canvas,
                sizePt,
                "⤢",
                "${style.radiusXDp.toInt()}×${style.radiusYDp.toInt()}",
                activeHandle == ActiveHandle.SIZE_BOX
            )

            // 2. Квадратик положения по горизонтали (слева, следует за краем меню)
            val offPt = getOffsetHandleCenter()
            canvas.drawLine(offPt.x, offPt.y, gp.x, gp.y, guideLinePaint)
            drawSquareHandle(
                canvas,
                offPt,
                "⇄",
                "X: ${style.menuOffsetXDp.toInt()}",
                activeHandle == ActiveHandle.OFFSET_BOX
            )

            // 3. Снизу — один ползунок размера иконок (кнопок)
            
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

                    val pad = dp(18f)
                    val rRect = getNodeSizeSliderRect()
                    if (RectF(rRect.left - pad, rRect.top - pad, rRect.right + pad, rRect.bottom + pad).contains(event.x, event.y)) {
                        activeHandle = ActiveHandle.NODE_SLIDER
                        handleInteractiveDrag(event.x, event.y)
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
