package com.svrvdx.kripie.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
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
    private var centerX = 0f
    private var centerY = 0f
    private var hoveredIndex = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
        bgPaint.color = runCatching { Color.parseColor(style.bgColorHex) }.getOrDefault(0xD91E1E24.toInt())
        activePaint.color = runCatching { Color.parseColor(style.activeColorHex) }.getOrDefault(0xE64A90E2.toInt())
        centerPaint.color = 0xCC121216.toInt()
        textPaint.color = runCatching { Color.parseColor(style.textColorHex) }.getOrDefault(Color.WHITE)
        textPaint.textSize = sp(style.fontSizeSp)
    }

    fun showAt(x: Float, y: Float, rootItems: List<PieItem>) {
        menuStack.clear()
        menuStack.addLast(rootItems)
        hoveredIndex = -1

        val margin = dp(style.outerRadiusDp + 16f)
        centerX = x.coerceIn(margin, (width - margin).coerceAtLeast(margin))
        centerY = y.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        invalidate()
    }

    private fun currentItems(): List<PieItem> = menuStack.lastOrNull().orEmpty()

    override fun onDraw(canvas: Canvas) {
        val items = currentItems()
        if (items.isEmpty()) return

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
                SectorShape.CAPSULE -> {
                    val cx = centerX + (midR * cos(midRad)).toFloat()
                    val cy = centerY + (midR * sin(midRad)).toFloat()
                    val w = dp(78f)
                    val h = dp(36f)
                    val cr = dp(style.cornerRadiusDp)
                    canvas.drawRoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, cr, cr, paint)
                }
            }

            val tx = centerX + (midR * cos(midRad)).toFloat()
            val ty = centerY + (midR * sin(midRad)).toFloat() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(item.label, tx, ty, textPaint)
        }

        canvas.drawCircle(centerX, centerY, innerR - dp(4f), centerPaint)
        val centerLabel = if (menuStack.size > 1) "◂ Назад" else "✕"
        val cty = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(centerLabel, centerX, cty, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val items = currentItems()
        if (items.isEmpty()) return false

        val dx = event.x - centerX
        val dy = event.y - centerY
        val dist = hypot(dx, dy)
        val innerR = dp(style.innerRadiusDp)
        val outerR = dp(style.outerRadiusDp)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                hoveredIndex = if (dist in innerR..(outerR * 1.45f)) {
                    val stepDeg = 360f / items.size
                    var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    deg = (deg + 90f + stepDeg / 2f + 360f) % 360f
                    (deg / stepDeg).toInt().coerceIn(0, items.lastIndex)
                } else {
                    -1
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (hoveredIndex in items.indices) {
                    val chosen = items[hoveredIndex]
                    if (chosen.cmd == "submenu" && chosen.children.isNotEmpty()) {
                        menuStack.addLast(chosen.children)
                        hoveredIndex = -1
                        invalidate()
                    } else {
                        onSelectItem(chosen)
                    }
                } else if (dist < innerR) {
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
}
