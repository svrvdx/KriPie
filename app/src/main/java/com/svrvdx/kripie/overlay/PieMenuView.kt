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

    private enum class ActiveHandle { NONE, SIZE_BOX, OFFSET_BOX, NODE_SLIDER, CORNER_SLIDER, RECT_W_SLIDER, RECT_H_SLIDER, CENTER_MOVE_BOX, TOP_SIZE_BOX, ROTATE_ARC_CIRCLE }
    private var activeHandle = ActiveHandle.NONE
    private var handleStartX = 0f
    private var handleStartY = 0f
    private var startRadiusX = 115f
    private var startRadiusY = 215f
    private var startOffsetX = 0f
    private var startCenterX = 0f
    private var startCenterY = 0f
    private var scrubStartVal = 0f
    private var startArcRotation = 0f
    private var startDragAngleDeg = 0f
    private var lastRotateTapTimeMs = 0L
    private val redCenterBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF3B30"); style = Paint.Style.STROKE; strokeWidth = dp(2.2f) }
    private val redCenterFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3B1618"); style = Paint.Style.FILL }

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
        strokeWidth = 3.5f
        color = 0xFFFF3B30.toInt()
        pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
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
    private fun getHandlesRailX(): Float {
        val pivotX = getArcPivotX()
        val rx = dp(style.radiusXDp)
        val nodeHalfW = if (true) dp(style.rectWidthDp) / 2f else dp(style.nodeRadiusDp)
        val hx = if (isLeftSide()) pivotX - rx - nodeHalfW - dp(24f) else pivotX + rx + nodeHalfW + dp(24f)
        return hx.coerceIn(dp(22f), (width - dp(22f)).coerceAtLeast(dp(22f)))
    }

    private fun getEffectiveArcRy(): Float {
        val baseRy = dp(style.radiusYDp)
        val count = currentItems().size
        if (count <= 1) return baseRy
        val rotRad = Math.toRadians(style.arcRotationDeg.toDouble())
        val cosRot = kotlin.math.abs(cos(rotRad)).toFloat().coerceAtLeast(0.42f)
        val rx = dp(style.radiusXDp)
        val sinRot = kotlin.math.abs(sin(rotRad)).toFloat()
        // Учитываем, что при наклоне овала горизонтальный радиус rx тоже влияет на вертикальный зазор
        val effectiveHeightPerItem = dp(style.rectHeightDp) + dp(8f)
        val totalNeededScreenY = effectiveHeightPerItem * (count - 1)
        val minSafeRy = ((totalNeededScreenY / 1.84f) - rx * sinRot * 0.35f) / cosRot
        return maxOf(baseRy, minSafeRy)
    }

    private fun getTopSizeHandleCenter(): PointF {
        val ry = getEffectiveArcRy()
        val nodeHalfH = if (style.nodeShape == "RECT") dp(style.rectHeightDp) / 2f else dp(style.nodeRadiusDp)
        val hy = (centerY - ry - nodeHalfH - dp(16f)).coerceIn(dp(24f), (height - dp(40f)).coerceAtLeast(dp(24f)))
        return rotateAroundCenter(getHandlesRailX(), hy)
    }

    private fun getSizeHandleCenter(): PointF {
        val ry = getEffectiveArcRy()
        val nodeHalfH = if (style.nodeShape == "RECT") dp(style.rectHeightDp) / 2f else dp(style.nodeRadiusDp)
        val hy = (centerY + ry + nodeHalfH + dp(16f)).coerceIn(dp(40f), (height - dp(24f)).coerceAtLeast(dp(40f)))
        return rotateAroundCenter(getHandlesRailX(), hy)
    }

    private fun getOffsetHandleCenter(): PointF = rotateAroundCenter(getHandlesRailX(), centerY)

    private fun getRotateCircleCenter(): PointF {
        val topPt = getTopSizeHandleCenter()
        val dir = if (isLeftSide()) -1f else 1f
        return PointF(
            (topPt.x + dir * dp(24f)).coerceIn(dp(18f), (width - dp(18f)).coerceAtLeast(dp(18f))),
            (topPt.y - dp(24f)).coerceIn(dp(18f), (height - dp(18f)).coerceAtLeast(dp(18f)))
        )
    }

    // 3. Снизу под меню — один компактный ползунок размера кнопок (иконок)
    private fun getBottomRowCenterY(): Float {
        val flipPt = getTopFlipButtonCenter()
        return (flipPt.y + dp(34f)).coerceIn(dp(56f), (height - dp(60f)).coerceAtLeast(dp(56f)))
    }

    private fun getBottomRowCenterX(): Float {
        val flipPt = getTopFlipButtonCenter()
        val donePt = getTopDoneButtonCenter()
        return ((flipPt.x + donePt.x) / 2f).coerceIn(dp(105f), (width - dp(105f)).coerceAtLeast(dp(105f)))
    }

    private fun getNodeSizeSliderRect(): RectF {
        val cx = getBottomRowCenterX()
        val cy = getBottomRowCenterY()
        return RectF(cx - dp(28f), cy - dp(15f), cx + dp(28f), cy + dp(15f))
    }

    // 4. Кнопки «+ Кнопка», «Правша/Левша» и «Готово» наверху над меню
    private fun getRectWidthSliderRect(): RectF {
        val cx = getBottomRowCenterX() - dp(66f)
        val cy = getBottomRowCenterY()
        return RectF(cx - dp(28f), cy - dp(15f), cx + dp(28f), cy + dp(15f))
    }

    private fun getRectHeightSliderRect(): RectF {
        val cx = getBottomRowCenterX()
        val cy = getBottomRowCenterY()
        return RectF(cx - dp(28f), cy - dp(15f), cx + dp(28f), cy + dp(15f))
    }

    private fun getCustomCornerRect(): RectF {
        val cx = getBottomRowCenterX() + dp(66f)
        val cy = getBottomRowCenterY()
        return RectF(cx - dp(28f), cy - dp(15f), cx + dp(28f), cy + dp(15f))
    }

    private fun getTopAddButtonCenter(): PointF {
        val items = currentItems()
        return if (items.isNotEmpty()) {
            val topNode = getHalfOvalNodePos(0, items.size)
            val nodeHalfW = if (true) dp(style.rectWidthDp) / 2f else dp(style.nodeRadiusDp)
            val dirToCenter = if (isLeftSide()) 1f else -1f
            val px = (topNode.x + dirToCenter * (nodeHalfW + dp(28f))).coerceIn(dp(26f), (width - dp(26f)).coerceAtLeast(dp(26f)))
            PointF(px, topNode.y)
        } else {
            PointF(centerX, centerY - dp(56f))
        }
    }

    private fun getTopFlipButtonCenter(): PointF {
        val topHandlePt = getTopSizeHandleCenter()
        val lineY = (topHandlePt.y - dp(68f)).coerceIn(dp(20f), (height - dp(160f)).coerceAtLeast(dp(20f)))
        val baseX = (topHandlePt.x + dp(116f)).coerceIn(dp(44f), (width - dp(110f)).coerceAtLeast(dp(44f)))
        return PointF(baseX, lineY)
    }

    private fun getTopDoneButtonCenter(): PointF {
        val flipPt = getTopFlipButtonCenter()
        return PointF(flipPt.x + dp(44f), flipPt.y)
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
        canvas.drawRoundRect(rect, dp(7f), dp(7f), if (active) handleActivePaint else redCenterFillPaint)
        canvas.drawRoundRect(rect, dp(7f), dp(7f), redCenterBoxPaint)
        drawFittedText(canvas, icon, pt.x, pt.y, half * 1.65f, 12f)
    }

    private fun drawNodeSizeSlider(canvas: Canvas, rect: RectF, norm: Float, label: String) {
        val parts = label.split(":")
        val title = parts.getOrElse(0) { label }.trim()
        val valStr = parts.getOrElse(1) { "" }.trim()
        canvas.drawRoundRect(rect, dp(7f), dp(7f), handleBoxPaint)
        canvas.drawRoundRect(rect, dp(7f), dp(7f), handleBorderPaint)
        drawFittedText(canvas, valStr, rect.centerX(), rect.centerY(), rect.width() * 0.85f, 13.5f)
        val pillW = dp(52f)
        val pillH = dp(15f)
        val py = rect.bottom + dp(11f)
        canvas.drawRoundRect(rect.centerX() - pillW / 2f, py - pillH / 2f, rect.centerX() + pillW / 2f, py + pillH / 2f, dp(5f), dp(5f), sliderLabelBgPaint)
        drawFittedText(canvas, title, rect.centerX(), py, pillW * 0.9f, 9.5f)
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

            val sqHalf = dp(13f)
            val flipPt = getTopFlipButtonCenter()
            canvas.drawRoundRect(flipPt.x - sqHalf, flipPt.y - sqHalf, flipPt.x + sqHalf, flipPt.y + sqHalf, dp(7f), dp(7f), handleBoxPaint)
            canvas.drawRoundRect(flipPt.x - sqHalf, flipPt.y - sqHalf, flipPt.x + sqHalf, flipPt.y + sqHalf, dp(7f), dp(7f), handleBorderPaint)
            drawFittedText(canvas, "⇄", flipPt.x, flipPt.y, sqHalf * 1.65f, 12f)

            val donePt = getTopDoneButtonCenter()
            canvas.drawRoundRect(donePt.x - sqHalf, donePt.y - sqHalf, donePt.x + sqHalf, donePt.y + sqHalf, dp(7f), dp(7f), donePaint)
            canvas.drawRoundRect(donePt.x - sqHalf, donePt.y - sqHalf, donePt.x + sqHalf, donePt.y + sqHalf, dp(7f), dp(7f), handleBorderPaint)
            drawFittedText(canvas, "✓", donePt.x, donePt.y, sqHalf * 1.65f, 13f)

            val topSizePt = getTopSizeHandleCenter()
            val sizePt = getSizeHandleCenter()
            val offPt = getOffsetHandleCenter()
            val hGap = dp(15f)
            val d1 = hypot(offPt.x - topSizePt.x, offPt.y - topSizePt.y)
            if (d1 > hGap * 2f) {
                val ux = (offPt.x - topSizePt.x) / d1
                val uy = (offPt.y - topSizePt.y) / d1
                canvas.drawLine(topSizePt.x + ux * hGap, topSizePt.y + uy * hGap, offPt.x - ux * hGap, offPt.y - uy * hGap, guideLinePaint)
            }
            val d2 = hypot(sizePt.x - offPt.x, sizePt.y - offPt.y)
            if (d2 > hGap * 2f) {
                val ux = (sizePt.x - offPt.x) / d2
                val uy = (sizePt.y - offPt.y) / d2
                canvas.drawLine(offPt.x + ux * hGap, offPt.y + uy * hGap, sizePt.x - ux * hGap, sizePt.y - uy * hGap, guideLinePaint)
            }

            val rotPt = getRotateCircleCenter()
            val rotR = dp(12f)
            canvas.drawCircle(rotPt.x, rotPt.y, rotR, if (activeHandle == ActiveHandle.ROTATE_ARC_CIRCLE) handleActivePaint else handleBoxPaint)
            canvas.drawCircle(rotPt.x, rotPt.y, rotR, handleBorderPaint)
            drawFittedText(canvas, "↻", rotPt.x, rotPt.y, rotR * 1.6f, 12f)
            drawSquareHandle(canvas, topSizePt, "↖", "", activeHandle == ActiveHandle.TOP_SIZE_BOX)
            drawSquareHandle(canvas, sizePt, "↙", "", activeHandle == ActiveHandle.SIZE_BOX)
            val cHalf = dp(13f)
            val cRect = RectF(centerX - cHalf, centerY - cHalf, centerX + cHalf, centerY + cHalf)
            canvas.drawRoundRect(cRect, dp(7f), dp(7f), if (activeHandle == ActiveHandle.CENTER_MOVE_BOX) handleActivePaint else redCenterFillPaint)
            canvas.drawRoundRect(cRect, dp(7f), dp(7f), redCenterBoxPaint)
            drawFittedText(canvas, "✥", centerX, centerY, cHalf * 1.65f, 13f)
            drawSquareHandle(canvas, offPt, "⇄", "", activeHandle == ActiveHandle.OFFSET_BOX)

            // 3. Снизу — один ползунок размера иконок (кнопок)
            if (true) {
                val wNorm = ((style.rectWidthDp - 44f) / (160f - 44f)).coerceIn(0f, 1f)
                val hNorm = ((style.rectHeightDp - 28f) / (110f - 28f)).coerceIn(0f, 1f)
                val cNorm = (style.cornerRadiusDp / 80f).coerceIn(0f, 1f)
                drawNodeSizeSlider(canvas, getRectWidthSliderRect(), wNorm, "Ширина: ${style.rectWidthDp.toInt()}")
                drawNodeSizeSlider(canvas, getRectHeightSliderRect(), hNorm, "Высота: ${style.rectHeightDp.toInt()}")
                drawNodeSizeSlider(canvas, getCustomCornerRect(), cNorm, "Углы: ${style.cornerRadiusDp.toInt()}")
            } else {
                val rNorm = ((style.nodeRadiusDp - 18f) / (56f - 18f)).coerceIn(0f, 1f)
                drawNodeSizeSlider(canvas, getNodeSizeSliderRect(), rNorm, "Размер: ${style.nodeRadiusDp.toInt()}")
            }

            // Кнопка удаления строго на месте шестерёнки при перетаскивании
            if (isDraggingItem) {
                val trR = if (isHoveringTrash) dp(32f) else dp(24f)
                canvas.drawCircle(gp.x, gp.y, trR, if (isHoveringTrash) trashActivePaint else trashPaint)
                canvas.drawCircle(gp.x, gp.y, trR, sliderBorderPaint)
                drawFittedText(canvas, "✕", gp.x, gp.y, trR * 1.4f, 16f)
            }
        } else {
            val gr = dp(18f)
            canvas.drawCircle(gp.x, gp.y, gr, if (hoveredActionBadge) activePaint else gearPaint)
            drawFittedText(canvas, if (menuStack.size > 1) "◀" else "⚙", gp.x, gp.y, gr * 1.5f)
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

        private fun rotateAroundCenter(px: Float, py: Float): PointF {
        val deg = style.arcRotationDeg
        if (abs(deg) < 0.05f) return PointF(px, py)
        val rad = Math.toRadians(deg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = px - centerX
        val dy = py - centerY
        return PointF(centerX + dx * c - dy * s, centerY + dx * s + dy * c)
    }

    private fun getHalfOvalNodePos(idx: Int, count: Int): PointF {
        val pivotX = getArcPivotX()
        val rx = dp(style.radiusXDp)
        val ry = getEffectiveArcRy()
        val halfSpan = style.arcSpanDegrees / 2f
        val baseAngle = if (isLeftSide()) 180f else 0f
        val dir = if (isLeftSide()) -1f else 1f
        val t = if (count == 1) 0f else (idx.toFloat() / (count - 1)) * 2f - 1f
        if (true && count > 1) {
            val yNorm = t * 0.92f
            val xNorm = kotlin.math.sqrt((1f - yNorm * yNorm).coerceAtLeast(0.06f))
            return rotateAroundCenter(pivotX + dir * rx * xNorm, centerY + ry * yNorm)
        }
        val deg = baseAngle + dir * t * halfSpan
        val rad = Math.toRadians(deg.toDouble())
        return PointF(pivotX + (rx * cos(rad)).toFloat(), centerY + (ry * sin(rad)).toFloat())
    }

    private fun drawHalfOval(canvas: Canvas, items: List<PieItem>) {
        val nodeR = dp(style.nodeRadiusDp)
        items.forEachIndexed { idx, item ->
            val isBeingDragged = isEditModeActive && isDraggingItem && idx == draggingItemIdx
            val pt = getHalfOvalNodePos(idx, currentItems().size)
            val paint = if (idx == hoveredIndex && !isBeingDragged) activePaint else {
                item.colorHex?.let { hex ->
                    Paint(bgPaint).apply {
                        color = runCatching { Color.parseColor(hex) }.getOrDefault(bgPaint.color)
                        if (isBeingDragged) alpha = 85
                    }
                } ?: Paint(bgPaint).apply { if (isBeingDragged) alpha = 85 }
            }
            if (true) {
                val hw = dp(style.rectWidthDp) / 2f
                val hh = dp(style.rectHeightDp) / 2f
                val cr = dp(style.cornerRadiusDp)
                canvas.drawRoundRect(pt.x - hw, pt.y - hh, pt.x + hw, pt.y + hh, cr, cr, paint)
            } else {
                canvas.drawCircle(pt.x, pt.y, nodeR, paint)
            }
            if (isEditModeActive && !isBeingDragged) {
                val stroke = if (item.id == editingItemId) selectedEditStrokePaint else editStrokePaint
                if (true) {
                val hw = dp(style.rectWidthDp) / 2f
                val hh = dp(style.rectHeightDp) / 2f
                val cr = dp(style.cornerRadiusDp)
                canvas.drawRoundRect(pt.x - hw, pt.y - hh, pt.x + hw, pt.y + hh, cr, cr, stroke)
            } else {
                canvas.drawCircle(pt.x, pt.y, nodeR, stroke)
            }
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
        val stepDeg = 360f / currentItems().size
        val gap = if (currentItems().size > 1) style.gapDegrees else 0f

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

    private fun handleInteractiveDrag(x: Float, y: Float) {
        val density = resources.displayMetrics.density
        when (activeHandle) {
            ActiveHandle.ROTATE_ARC_CIRCLE -> {
                val curDeg = Math.toDegrees(kotlin.math.atan2((y - centerY).toDouble(), (x - centerX).toDouble())).toFloat()
                var delta = curDeg - startDragAngleDeg
                while (delta > 180f) delta -= 360f
                while (delta < -180f) delta += 360f
                val nextRot = (startArcRotation + delta).coerceIn(-75f, 75f)
                style = style.copy(arcRotationDeg = nextRot)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.TOP_SIZE_BOX -> {
                val dir = if (isLeftSide()) -1f else 1f
                val dxDp = (x - handleStartX) / density * dir
                val dyDp = (handleStartY - y) / density
                val nextRx = (startRadiusX + dxDp).coerceIn(36f, 220f)
                val nextRy = (startRadiusY + dyDp).coerceIn(50f, 320f)
                onUpdateStyle(style.copy(radiusXDp = nextRx, radiusYDp = nextRy))
            }
            ActiveHandle.SIZE_BOX -> {
                val dyDp = (y - handleStartY) / density // Тянем вверх -> высота растёт
                val dxDp = (x - handleStartX) / density
                val widthDelta = if (isLeftSide()) -dxDp else dxDp // Тянем наружу -> ширина растёт
                val nextY = (startRadiusY + dyDp).coerceIn(80f, 360f)
                val nextX = (startRadiusX + widthDelta).coerceIn(40f, 280f)
                onUpdateStyle(style.copy(radiusXDp = nextX, radiusYDp = nextY))
            }
            ActiveHandle.CENTER_MOVE_BOX -> {
                val nx = (startCenterX + (x - handleStartX)).coerceIn(dp(40f), (width - dp(40f)).coerceAtLeast(dp(40f)))
                val ny = (startCenterY + (y - handleStartY)).coerceIn(dp(60f), (height - dp(120f)).coerceAtLeast(dp(60f)))
                centerX = nx
                centerY = ny
                anchorX = nx
                anchorY = ny
                val fx = if (width > 0) (nx / width.toFloat()).coerceIn(0.1f, 0.9f) else 0.5f
                val fy = if (height > 0) (ny / height.toFloat()).coerceIn(0.1f, 0.9f) else 0.5f
                style = style.copy(editCenterXFrac = fx, editCenterYFrac = fy)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.OFFSET_BOX -> {
                val dxDp = (x - handleStartX) / density
                val nextOff = (startOffsetX + dxDp).coerceIn(-220f, 220f)
                onUpdateStyle(style.copy(menuOffsetXDp = nextOff))
            }
            ActiveHandle.RECT_W_SLIDER -> {
                val delta = ((x - handleStartX) - (y - handleStartY)) / density * 0.65f
                val nextW = (scrubStartVal + delta).coerceIn(44f, 160f)
                style = style.copy(rectWidthDp = nextW)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.RECT_H_SLIDER -> {
                val delta = ((x - handleStartX) - (y - handleStartY)) / density * 0.55f
                val nextH = (scrubStartVal + delta).coerceIn(28f, 110f)
                style = style.copy(rectHeightDp = nextH)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.CORNER_SLIDER -> {
                val delta = ((x - handleStartX) - (y - handleStartY)) / density * 0.25f
                val nextC = (scrubStartVal + delta).coerceIn(0f, 80f)
                style = style.copy(cornerRadiusDp = nextC)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.NODE_SLIDER -> {
                val delta = ((x - handleStartX) - (y - handleStartY)) / density * 0.35f
                val nextR = (scrubStartVal + delta).coerceIn(18f, 56f)
                style = style.copy(nodeRadiusDp = nextR)
                onUpdateStyle(style)
                invalidate()
            }
            ActiveHandle.NONE -> Unit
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
                val pt = getHalfOvalNodePos(idx, currentItems().size)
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
                val stepDeg = 360f / currentItems().size
                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                deg = (deg + 90f + stepDeg / 2f + 360f) % 360f
                (deg / stepDeg).toInt().coerceIn(0, items.lastIndex)
            } else -1
        }
    }

    private fun processPointerMove(x: Float, y: Float) {
        if (isEditModeActive) {
            if (activeHandle != ActiveHandle.NONE) {
                handleInteractiveDrag(x, y)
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
                            val slotPt = getItemCenter(idx, currentItems().size)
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
            if (activeHandle != ActiveHandle.NONE) {
                activeHandle = ActiveHandle.NONE
                invalidate()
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
                    val pt = getItemCenter(idx, currentItems().size)
                    onEditItemDirectly(chosen, pt.x, pt.y)
                }
                return
            }

            val donePt = getTopDoneButtonCenter()
            if (hypot(x - donePt.x, y - donePt.y) <= dp(24f)) {
                onFinishEdit()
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
            if (menuStack.size > 1) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                menuStack.removeLast()
                hoveredIndex = -1
                onExitSubmenu()
                invalidate()
            } else {
                onRequestEdit()
            }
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
        val rotPt = getRotateCircleCenter()
        if (hypot(event.x - rotPt.x, event.y - rotPt.y) <= dp(24f)) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastRotateTapTimeMs <= 350L) {
                lastRotateTapTimeMs = 0L
                activeHandle = ActiveHandle.NONE
                style = style.copy(arcRotationDeg = 0f)
                onUpdateStyle(style)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                invalidate()
                return true
            }
            lastRotateTapTimeMs = now
            activeHandle = ActiveHandle.ROTATE_ARC_CIRCLE
            startArcRotation = style.arcRotationDeg
            startDragAngleDeg = Math.toDegrees(kotlin.math.atan2((event.y - centerY).toDouble(), (event.x - centerX).toDouble())).toFloat()
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
            return true
        }
        val topSizePt = getTopSizeHandleCenter()
        if (hypot(event.x - topSizePt.x, event.y - topSizePt.y) <= dp(28f)) {
            activeHandle = ActiveHandle.TOP_SIZE_BOX
            handleStartX = event.x
            handleStartY = event.y
            startRadiusX = style.radiusXDp
            startRadiusY = style.radiusYDp
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
            return true
        }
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

                    if (hypot(event.x - centerX, event.y - centerY) <= dp(24f)) {
            activeHandle = ActiveHandle.CENTER_MOVE_BOX
            handleStartX = event.x
            handleStartY = event.y
            startCenterX = centerX
            startCenterY = centerY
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

        val pad = dp(8f)
        if (true) {
            val wRect = getRectWidthSliderRect()
            if (RectF(wRect.left - pad, wRect.top - pad, wRect.right + pad, wRect.bottom + pad).contains(event.x, event.y)) {
                activeHandle = ActiveHandle.RECT_W_SLIDER
                handleStartX = event.x
                handleStartY = event.y
                scrubStartVal = style.rectWidthDp
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                return true
            }
            val hRect = getRectHeightSliderRect()
            if (RectF(hRect.left - pad, hRect.top - pad, hRect.right + pad, hRect.bottom + pad).contains(event.x, event.y)) {
                activeHandle = ActiveHandle.RECT_H_SLIDER
                handleStartX = event.x
                handleStartY = event.y
                scrubStartVal = style.rectHeightDp
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                return true
            }
            val crRect = getCustomCornerRect()
            if (RectF(crRect.left - pad, crRect.top - pad, crRect.right + pad, crRect.bottom + pad).contains(event.x, event.y)) {
                activeHandle = ActiveHandle.CORNER_SLIDER
                handleStartX = event.x
                handleStartY = event.y
                scrubStartVal = style.cornerRadiusDp
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                return true
            }
        } else {
            val rRect = getNodeSizeSliderRect()
            if (RectF(rRect.left - pad, rRect.top - pad, rRect.right + pad, rRect.bottom + pad).contains(event.x, event.y)) {
                activeHandle = ActiveHandle.NODE_SLIDER
                handleStartX = event.x
                handleStartY = event.y
                scrubStartVal = style.nodeRadiusDp
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
