package com.vibecomics.app.io

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Gesture-driven image view for the reader:
 * pinch zoom (1x–8x), double-tap zoom, drag with clamping,
 * edge over-scroll for page turning, single-tap callback.
 */
class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : AppCompatImageView(context, attrs, defStyle) {

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 8f
    }

    private val baseMatrix = Matrix()
    private val userMatrix = Matrix()
    private val displayMatrix = Matrix()
    private val tmpMatrix = Matrix()
    private val displayRect = RectF()

    private var baseScale = 1f
    private var minScale = 1f
    private var maxScale = MAX_SCALE

    var onTap: (() -> Unit)? = null
    var onOverScroll: ((Float) -> Unit)? = null
    var onScaleChanged: ((Float) -> Unit)? = null

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private val viewTouchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var overScrollAccum = 0f

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val cur = currentScale()
                var s = cur * detector.scaleFactor
                s = s.coerceIn(minScale, maxScale)
                // zoom around the focus point (view space)
                val focusX = detector.focusX
                val focusY = detector.focusY
                userMatrix.postScale(s / cur, s / cur, focusX, focusY)
                applyMatrix()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                fixTranslation()
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap?.invoke()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val cur = currentScale()
                val target = if (cur > minScale * 1.5f) minScale else minScale * 2.5f
                val factor = target / cur
                userMatrix.postScale(factor, factor, e.x, e.y)
                applyMatrix()
                fixTranslation()
                return true
            }
        })

    init {
        scaleType = ScaleType.MATRIX
        isClickable = true
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        if (width > 0 && height > 0) configureBase()
    }

    override fun setImageBitmap(bm: android.graphics.Bitmap?) {
        super.setImageBitmap(bm)
        if (width > 0 && height > 0) configureBase()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        configureBase()
    }

    /** Reset zoom/pan (used when a new page arrives). */
    fun resetTransform() {
        userMatrix.reset()
        configureBase()
    }

    fun currentScale(): Float {
        val m = FloatArray(9)
        tmpMatrix.set(baseMatrix); tmpMatrix.postConcat(userMatrix)
        tmpMatrix.getValues(m)
        val sx = m[Matrix.MSCALE_X]
        val sy = m[Matrix.MSKEW_Y]
        return (sx + sy) / 2f
    }

    fun isZoomed() = currentScale() > minScale * 1.05f

    private fun configureBase() {
        val d = drawable ?: return
        if (width == 0 || height == 0) return
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f) return

        baseMatrix.reset()
        val vw = width.toFloat(); val vh = height.toFloat()
        val scale = min(vw / dw, vh / dh)
        baseScale = scale
        minScale = scale
        maxScale = scale * MAX_SCALE
        val dx = (vw - dw * scale) / 2f
        val dy = (vh - dh * scale) / 2f
        baseMatrix.setScale(scale, scale)
        baseMatrix.postTranslate(dx, dy)
        applyMatrix()
    }

    private fun applyMatrix() {
        displayMatrix.set(baseMatrix)
        displayMatrix.postConcat(userMatrix)
        imageMatrix = displayMatrix
        onScaleChanged?.invoke(currentScale())
    }

    private fun displayMatrixRect(): RectF {
        val d = drawable ?: return displayRect
        displayRect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        displayMatrix.set(baseMatrix)
        displayMatrix.postConcat(userMatrix)
        displayMatrix.mapRect(displayRect)
        return displayRect
    }

    /** Clamp pan so the image never leaves the view at current zoom. */
    private fun fixTranslation() {
        val rect = displayMatrixRect()
        val vw = width.toFloat(); val vh = height.toFloat()
        var dx = 0f; var dy = 0f

        if (rect.width() <= vw) {
            dx = vw / 2f - rect.centerX()
        } else {
            if (rect.left > 0) dx = -rect.left
            else if (rect.right < vw) dx = vw - rect.right
        }
        if (rect.height() <= vh) {
            dy = vh / 2f - rect.centerY()
        } else {
            if (rect.top > 0) dy = -rect.top
            else if (rect.bottom < vh) dy = vh - rect.bottom
        }
        if (dx != 0f || dy != 0f) {
            userMatrix.postTranslate(dx, dy)
            applyMatrix()
        }
    }

    /** Map a rect from bitmap coordinates into view coordinates (for overlays). */
    fun mapBitmapToView(src: RectF): RectF {
        val out = RectF(src)
        displayMatrix.set(baseMatrix)
        displayMatrix.postConcat(userMatrix)
        displayMatrix.mapRect(out)
        return out
    }

    fun displayMatrixCopy(): Matrix {
        val m = Matrix()
        m.set(baseMatrix)
        m.postConcat(userMatrix)
        return m
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                activePointerId = event.getPointerId(0)
                isDragging = false
                overScrollAccum = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                val x = event.getX(idx); val y = event.getY(idx)
                val dx = x - lastTouchX; val dy = y - lastTouchY
                if (!isDragging && (abs(dx) > viewTouchSlop || abs(dy) > viewTouchSlop)) {
                    isDragging = true
                }
                if (isDragging && !scaleDetector.isInProgress) {
                    val rect = displayMatrixRect()
                    val vw = width.toFloat()
                    val vh = height.toFloat()
                    val canPanX = rect.width() > vw
                    val canPanY = rect.height() > vh

                    var useDx = dx
                    var useDy = dy
                    // over-scroll at horizontal edges when not zoomed → page turn
                    if (!canPanX) {
                        val atStart = rect.left >= -1f
                        val atEnd = rect.right <= vw + 1f
                        if ((atStart && dx > 0) || (atEnd && dx < 0)) {
                            overScrollAccum += dx
                            onOverScroll?.invoke(dx)
                            useDx = 0f
                            if (abs(overScrollAccum) > vw * 0.35f) overScrollAccum = 0f
                        } else {
                            overScrollAccum = 0f
                        }
                    }
                    if (!canPanY) useDy = 0f

                    if (useDx != 0f || useDy != 0f) {
                        userMatrix.postTranslate(useDx, useDy)
                        applyMatrix()
                        fixTranslation()
                    }
                    lastTouchX = x
                    lastTouchY = y
                } else {
                    lastTouchX = x
                    lastTouchY = y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) fixTranslation()
                isDragging = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(event.actionIndex)
                if (pid == activePointerId) {
                    val newIndex = if (event.actionIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        lastTouchX = event.getX(newIndex)
                        lastTouchY = event.getY(newIndex)
                        activePointerId = event.getPointerId(newIndex)
                    }
                }
            }
        }
        return true
    }
}
