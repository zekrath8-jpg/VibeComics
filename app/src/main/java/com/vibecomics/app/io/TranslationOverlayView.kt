package com.vibecomics.app.io

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.vibecomics.app.core.Bubble
import kotlin.math.max
import kotlin.math.min

/**
 * Draws translated text bubbles over the reader pages, mapped through each
 * page's zoom/pan matrix. Tapping a bubble toggles original ↔ translation.
 */
class TranslationOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    data class Entry(val page: ZoomableImageView, val bubbles: List<Bubble>)

    /** Currently visible pages with their bubbles. */
    val entries = mutableListOf<Entry>()

    /** Bubble keys currently showing the original text. */
    private val showOriginal = HashSet<String>()

    /** Monotonic id per bubble for stable keys across rebinds. */
    var keyProvider: (Bubble) -> String = { it.block.text }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E610131C")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8B7CF6")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }

    private val tmpRect = RectF()
    private val laid = ArrayList<LaidBubble>()

    private class LaidBubble(
        val key: String, val bubble: Bubble, val rect: RectF, val lines: List<String>, val textSize: Float
    )

    private var onTouch: ((MotionEvent) -> Boolean)? = null

    fun setTouchHandler(h: ((MotionEvent) -> Boolean)?) { onTouch = h }

    fun clear() {
        entries.clear()
        showOriginal.clear()
        invalidate()
    }

    fun toggleKey(key: String) {
        if (!showOriginal.add(key)) showOriginal.remove(key)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        laid.clear()
        if (entries.isEmpty()) return

        val pad = 6f * resources.displayMetrics.density
        for (entry in entries) {
            val iv = entry.page
            if (iv.width == 0 || iv.drawable == null) continue
            for (b in entry.bubbles) {
                tmpRect.set(b.block.left, b.block.top, b.block.right, b.block.bottom)
                val mapped = iv.mapBitmapToView(tmpRect)
                if (mapped.bottom < -50 || mapped.top > height + 50 ||
                    mapped.right < -50 || mapped.left > width + 50
                ) continue

                val showingOriginal = showOriginal.contains(keyProvider(b))
                val text = if (showingOriginal) b.block.text else b.translated
                if (text.isBlank()) continue

                val rect = RectF(mapped)
                rect.left -= pad; rect.top -= pad
                rect.right += pad; rect.bottom += pad
                rect.left = max(0f, rect.left)
                rect.top = max(0f, rect.top)
                rect.right = min(width.toFloat(), rect.right)
                rect.bottom = min(height.toFloat(), rect.bottom)
                if (rect.width() < 12 || rect.height() < 12) continue

                // choose a text size that fits the wrapped lines inside the rect
                val density = resources.displayMetrics.density
                var textSize = min(16f * density, max(10f * density, rect.height() * 0.42f))
                var lines: List<String>
                while (true) {
                    textPaint.textSize = textSize
                    lines = wrap(text, rect.width() - 10 * density)
                    val lineH = textPaint.textSize * 1.25f
                    if (lines.size * lineH <= rect.height() - 6 * density || textSize <= 9f * density) break
                    textSize -= 1f * density
                }

                canvas.drawRoundRect(rect, 10 * density, 10 * density, bgPaint)
                canvas.drawRoundRect(rect, 10 * density, 10 * density, borderPaint)

                val lineH = textPaint.textSize * 1.25f
                val totalH = lines.size * lineH
                var ty = rect.top + (rect.height() - totalH) / 2f + textPaint.textSize
                val tx = rect.left + 5 * density
                for (line in lines) {
                    canvas.drawText(line, tx, ty, textPaint)
                    ty += lineH
                }
                laid.add(LaidBubble(keyProvider(b), b, RectF(rect), lines, textSize))
            }
        }
    }

    private fun wrap(text: String, maxWidth: Float): List<String> {
        val out = ArrayList<String>()
        val words = text.split(Regex("\\s+"))
        var line = StringBuilder()
        for (w in words) {
            val candidate = if (line.isEmpty()) w else "$line $w"
            if (textPaint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                out.add(line.toString())
                line = StringBuilder(w)
            } else {
                line = StringBuilder(candidate)
            }
        }
        if (line.isNotEmpty()) out.add(line.toString())
        if (out.isEmpty()) out.add(text)
        return out
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x; val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // claim the gesture only when the finger lands on a bubble,
                // otherwise let the reader underneath handle everything
                return hitTest(x, y) != null
            }
            MotionEvent.ACTION_MOVE -> return true
            MotionEvent.ACTION_UP -> {
                val hit = hitTest(x, y)
                if (hit != null) {
                    toggleKey(hit.key)
                    performClick()
                }
                onTouch?.invoke(event)
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun hitTest(x: Float, y: Float): LaidBubble? {
        for (i in laid.indices.reversed()) {
            val l = laid[i]
            if (l.rect.contains(x, y)) return l
        }
        return null
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
