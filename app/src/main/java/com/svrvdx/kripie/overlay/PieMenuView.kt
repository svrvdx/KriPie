package com.svrvdx.kripie.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.svrvdx.kripie.model.FanSide
import com.svrvdx.kripie.model.PieItem
import com.svrvdx.kripie.model.PieStyle
import com.svrvdx.kripie.model.SectorShape
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class PieMenuView(
    context: Context,
    private val onSelectItem: (PieItem) -> Unit,
    private val onDismiss: () -> Unit
) : View(context) {

    var style: PieStyle = PieStyle()
        set(value) {
            field = value
            updatePaints()
            invalidate()
        }

    private val menuStack = ArrayDeque<List<PieItem>>()
    private var pendingItems: List<PieItem> = emptyList()
    private var isAwaitingAnchor = false

    private var centerX = 0f
    private var centerY = 0f
    private var effectiveSide = FanSide.LEFT
    private var hoveredIndex = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val customNodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val spokeOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xAAFFFFFF.toInt()
    }
    private val activeSpokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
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
        bgPaint.color = runCatching { Color.parseColor(style.bgColorHex) }.getOrDefault(0xDF1E1E24.toInt())
        activePaint.color = runCatching { Color.parseColor(style.activeColorHex) }.getOrDefault(0xF04A90E2.toInt())
        centerPaint.color = 0xE6121216.toInt()
        strokePaint.color = 0x55FFFFFF
        strokePaint.strokeWidth = dp(1.5f)
        spokePaint.color = runCatching { Color.parseColor(style.spokeColorHex) }.getOrDefault(0xCC2A2A32.toInt())
        spokePaint.strokeWidth = dp(style.spokeWidthDp)
        spokeOutlinePaint.strokeWidth = dp(style.spokeWidthDp + 2f)
        activeSpokePaint.color = activePaint.color
        activeSpokePaint.strokeWidth = dp(style.spokeWidthDp + 2f)
        textPaint.color = runCatching { Color.parseColor(style.textColorHex) }.getOrDefault(Color.WHITE)
        textPaint.textSize = sp(style.fontSizeSp)
    }

    private fun resolveNodePaint(item: PieItem, isHovered: Boolean): Paint {
        if (isHovered) return activePaint
        val custom = item.colorHex?.takeIf { it.isNotBlank() }?.let {
            runCatching { Color.parseColor(it) }.getOrNull()
        }
        return if (custom != null) {
            customNodePaint.color = custom
            customNodePaint
        } else {
            bgPaint
        }
    }

    fun armForStylusAnchor(rootItems: List<PieItem>) {
        pendingItems = rootItems
        menuStack.clear()
        hoveredIndex = -1
        isAwaitingAnchor = true
        invalidate()
    }

    fun showAt(screenX: Float, screenY: Float, rootItems: List<PieItem>) {
        isAwaitingAnchor = false
        menuStack.clear()
        menuStack.addLast(rootItems)
        hoveredIndex = -1
        anchorAt(screenX, screenY)
        invalidate()
    }

    private fun anchorAt(screenX: Float, screenY: Float) {
        val x = screenX + dp(style.offsetXDp)
        val y = screenY + dp(style.offsetYDp)

        if (style.shape == SectorShape.HALF_OVAL) {
            val rx = dp(style.radiusXDp)
            val ry = dp(style.radiusYDp)
            val nodeR = dp(style.nodeRadiusDp)
            val pad = dp(16f)

            effectiveSide = style.fanSide
            if (style.autoFlipAtEdge) {
                if (effectiveSide == FanSide.LEFT && x - (rx + nodeR + pad) < 0f) {
                    effectiveSide = FanSide.RIGHT
                } else if (effectiveSide == FanSide.RIGHT && x + (rx + nodeR + pad) > width) {
                    effectiveSide = FanSide.LEFT
                }
            }

            centerX = if (effectiveSide == FanSide.LEFT) {
                x.coerceIn(rx + nodeR + pad, (width - nodeR - pad).coerceAtLeast(rx + nodeR + pad))
            } else {
                x.coerceIn(nodeR + pad, (width - rx - nodeR - pad).coerceAtLeast(nodeR + pad))
            }
            centerY = y.coerceIn(ry + nodeR + pad, (height - ry - nodeR - pad).coerceAtLeast(ry + nodeR + pad))
        } else {
            val margin = dp(style.outerRadiusDp + 16f)
            centerX = x.coerceIn(margin, (width - margin).coerceAtLeast(margin))
            centerY = y.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        }
    }

    private fun currentItems(): List<PieItem> = menuStack.lastOrNull().orEmpty()

    private fun computeHalfOvalNodes(count: Int): List<Pair<Float, Float>> {
        if (count <= 0) return emptyList()
        val rx = dp(style.radiusXDp)
        val ry = dp(style.radiusYDp)
        val span = style.fanSpanDegrees.coerceIn(40f, 180f)
        val baseAngle = if (effectiveSide == FanSide.LEFT) 180f else 0f

        return (0 until count).map { idx ->
            val t = if (count == 1) 0f else (idx.toFloat() / (count - 1) - 0.5f)
            val deg = if (effectiveSide == FanSide.LEFT) {
                baseAngle - t * span
            } else {
                baseAngle + t * span
            }
            val rad = Math.toRadians(deg.toDouble())
            val nx = centerX + (rx * cos(rad)).toFloat()
            val ny = centerY + (ry * sin(rad)).toFloat()
            nx to ny
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (isAwaitingAnchor) return
        val items = currentItems()
        if (items.isEmpty()) return

        if (style.shape == SectorShape.HALF_OVAL) {
            drawHalfOval(canvas, items)
        } else {
            drawClassicPie(canvas, items)
        }
    }

    private fun drawHalfOval(canvas: Canvas, items: List<PieItem>) {
        val nodes = computeHalfOvalNodes(items.size)
        val nodeR = dp(style.nodeRadiusDp)
        val showCenter = style.showCenterButton || menuStack.size > 1
        val centerR = if (showCenter) dp(24f) else 0f

        if (style.showSpokes) {
            nodes.forEachIndexed { idx, (nx, ny) ->
                val dx = nx - centerX
                val dy = ny - centerY
                val dist = hypot(dx, dy).coerceAtLeast(1f)
                val ux = dx / dist
                val uy = dy / dist
                val startOffset = if (showCenter) centerR + dp(4f) else 0f
                val startX = centerX + ux * startOffset
                val startY = centerY + uy * startOffset
                val endX = nx - ux * (nodeR + dp(4f))
                val endY = ny - uy * (nodeR + dp(4f))

                if (dist > startOffset + nodeR + dp(6f)) {
                    canvas.drawLine(startX, startY, endX, endY, spokeOutlinePaint)
                    val linePaint = if (idx == hoveredIndex) activeSpokePaint else spokePaint
                    canvas.drawLine(startX, startY, endX, endY, linePaint)
                }
            }
        }

        val maxTextWidth = nodeR * 1.75f
        val baseTextSize = sp(style.fontSizeSp)

        nodes.forEachIndexed { idx, (nx, ny) ->
            val isHovered = idx == hoveredIndex
            val paint = resolveNodePaint(items[idx], isHovered)
            val r = if (isHovered) nodeR * 1.12f else nodeR

            canvas.drawCircle(nx, ny, r, paint)
            canvas.drawCircle(nx, ny, r, strokePaint)

            val label = items[idx].label
            textPaint.textSize = baseTextSize
            val measured = textPaint.measureText(label)
            if (measured > maxTextWidth && measured > 0f) {
                textPaint.textSize = (baseTextSize * (maxTextWidth / measured)).coerceAtLeast(sp(9f))
            }

            val ty = ny - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, nx, ty, textPaint)
        }

        if (showCenter) {
            textPaint.textSize = baseTextSize
            canvas.drawCircle(centerX, centerY, centerR, centerPaint)
            canvas.drawCircle(centerX, centerY, centerR, strokePaint)
            val centerLabel = if (menuStack.size > 1) "◂" else "✕"
            val cty = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(centerLabel, centerX, cty, textPaint)
        }
    }

    private fun drawClassicPie(canvas: Canvas, items: List<PieItem>) {
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)
        val midR = (innerR + outerR) / 2f
        val stepDeg = 360f / items.size
        val gap = if (items.size > 1) style.gapDegrees else 0f
        val showCenter = style.showCenterButton || menuStack.size > 1

        outerRect.set(centerX - outerR, centerY - outerR, centerX + outerR, centerY + outerR)
        innerRect.set(centerX - innerR, centerY - innerR, centerX + innerR, centerY + innerR)

        items.forEachIndexed { idx, item ->
            val startDeg = -90f - stepDeg / 2f + idx * stepDeg + gap / 2f
            val sweepDeg = (stepDeg - gap).coerceAtLeast(1f)
            val midRad = Math.toRadians((startDeg + sweepDeg / 2f).toDouble())

            val paint = resolveNodePaint(item, idx == hoveredIndex)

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
                SectorShape.CAPSULE -> {
                    val cx = centerX + (midR * cos(midRad)).toFloat()
                    val cy = centerY + (midR * sin(midRad)).toFloat()
                    val w = dp(78f)
                    val h = dp(36f)
                    val cr = dp(style.cornerRadiusDp)
                    canvas.drawRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, cr, cr, paint)
                }
                SectorShape.HALF_OVAL -> Unit
            }

            val tx = centerX + (midR * cos(midRad)).toFloat()
            val ty = centerY + (midR * sin(midRad)).toFloat() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(item.label, tx, ty, textPaint)
        }

        if (showCenter) {
            canvas.drawCircle(centerX, centerY, innerR - dp(4f), centerPaint)
            val centerLabel = if (menuStack.size > 1) "◂ Назад" else "✕"
            val cty = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(centerLabel, centerX, cty, textPaint)
        }
    }

    private fun resolveHoveredIndex(x: Float, y: Float, items: List<PieItem>): Int {
        if (style.shape == SectorShape.HALF_OVAL) {
            val showCenter = style.showCenterButton || menuStack.size > 1
            if (showCenter && hypot(x - centerX, y - centerY) <= dp(24f)) return -1

            val nodes = computeHalfOvalNodes(items.size)
            val hitRadius = dp(style.nodeRadiusDp * 1.45f)
            var bestIdx = -1
            var bestDist = Float.MAX_VALUE
            nodes.forEachIndexed { idx, (nx, ny) ->
                val d = hypot(x - nx, y - ny)
                if (d <= hitRadius && d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
            return bestIdx
        } else {
            val dx = x - centerX
            val dy = y - centerY
            val dist = hypot(dx, dy)
            val innerR = dp(style.innerRadiusDp)
            val outerR = dp(style.outerRadiusDp)
            if (dist !in innerR..(outerR * 1.45f)) return -1
            val stepDeg = 360f / items.size
            var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            deg = (deg + 90f + stepDeg / 2f + 360f) % 360f
            return (deg / stepDeg).toInt().coerceIn(0, items.lastIndex)
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (isAwaitingAnchor) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    showAt(event.x, event.y, pendingItems)
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    return true
                }
            }
            return true
        }

        val items = currentItems()
        if (items.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val next = resolveHoveredIndex(event.x, event.y, items)
                if (next != hoveredIndex) {
                    hoveredIndex = next
                    if (next != -1) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                }
                return true
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isAwaitingAnchor) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                showAt(event.x, event.y, pendingItems)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            return true
        }

        val items = currentItems()
        if (items.isEmpty()) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val next = resolveHoveredIndex(event.x, event.y, items)
                if (next != hoveredIndex) {
                    hoveredIndex = next
                    if (next != -1) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val distCenter = hypot(event.x - centerX, event.y - centerY)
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
                } else if (distCenter <= centerR && menuStack.size > 1) {
                    menuStack.removeLast()
                    hoveredIndex = -1
                    invalidate()
                } else {
                    onDismiss()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
