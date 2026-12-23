package com.vibecomics.app.ui.stats

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.vibecomics.app.core.StatsDay
import kotlin.math.max

/** Lightweight 7-day bar chart drawn without external dependencies. */
class BarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    var data: List<StatsDay> = emptyList()
        set(v) { field = v; invalidate() }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(
            0f, 0f, 0f, 400f,
            Color.parseColor("#8B7CF6"), Color.parseColor("#4FD1C5"),
            android.graphics.Shader.TileMode.CLAMP
        )
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22FFFFFF")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A6ADC8")
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val labelSpace = 34f * resources.displayMetrics.density
        val valueSpace = 22f * resources.displayMetrics.density
        val chartH = h - labelSpace - valueSpace
        val n = data.size.coerceAtLeast(1)
        val slot = w / n
        val barW = slot * 0.52f
        val maxVal = max(1, data.maxOfOrNull { it.pages } ?: 1)

        labelPaint.textSize = 11f * resources.displayMetrics.density
        valuePaint.textSize = 11f * resources.displayMetrics.density

        for (i in data.indices) {
            val d = data[i]
            val cx = slot * i + slot / 2f
            val barH = chartH * (d.pages.toFloat() / maxVal)
            val top = valueSpace + (chartH - barH)

            // track
            rect.set(cx - barW / 2, valueSpace, cx + barW / 2, valueSpace + chartH)
            canvas.drawRoundRect(rect, 8f, 8f, trackPaint)
            // value bar
            if (barH > 2) {
                rect.set(cx - barW / 2, top, cx + barW / 2, valueSpace + chartH)
                canvas.drawRoundRect(rect, 8f, 8f, barPaint)
                canvas.drawText("${d.pages}", cx, top - 6f, valuePaint)
            } else {
                canvas.drawText("0", cx, valueSpace + chartH - 6f, valuePaint)
            }
            // day label (yyyy-MM-dd → MM-dd)
            val label = d.date.takeLast(5)
            canvas.drawText(label, cx, h - 8f, labelPaint)
        }

        if (data.isEmpty()) {
            labelPaint.textSize = 13f * resources.displayMetrics.density
            canvas.drawText("هنوز داده‌ای ثبت نشده", w / 2f, h / 2f, labelPaint)
        }
    }
}
