package com.aktivesolutions.dalan.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import com.google.android.material.slider.Slider

/**
 * The Material 3 slider as a video seek bar, in milliseconds. The library has no buffered range, so this draws one under the
 * inactive track. A time bubble shows while dragging, and Left / Right on a remote or keyboard step by [onStep].
 */
class SeekSlider(context: Context) : Slider(context) {
    private var bufferedMs = 0f
    private val bufferPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    /** Remote / keyboard steps: -1 for back, 1 for forward. */
    var onStep: ((Int) -> Unit)? = null

    /** True while the length is known, which is when seeking makes sense. */
    var hasDuration = false
        private set

    init {
        setLabelFormatter { formatDuration(it.toLong()).ifEmpty { "0:00" } }
        clearRange()
    }

    fun setBufferColor(color: Int) { bufferPaint.color = color; invalidate() }

    /** Unknown length (still loading, or a live stream without a window): an empty, disabled bar. */
    fun clearRange() {
        hasDuration = false
        bufferedMs = 0f
        value = 0f
        valueTo = 1f
        isEnabled = false
    }

    fun setTimes(position: Long, buffered: Long, duration: Long) {
        if (duration <= 0) { if (hasDuration) clearRange(); return }
        val to = duration.toFloat()
        if (!hasDuration || valueTo != to) {
            value = 0f // never outside the range, whichever way it changes
            valueTo = to
            hasDuration = true
            isEnabled = true
        }
        value = position.toFloat().coerceIn(0f, to)
        val b = buffered.toFloat().coerceIn(0f, to)
        if (b != bufferedMs) { bufferedMs = b; invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        if (hasDuration && bufferedMs > value) {
            val left = trackSidePadding.toFloat()
            val w = trackWidth.toFloat()
            // Same gap next to the handle as the track itself.
            val start = left + w * (value / valueTo) + thumbTrackGapSize + thumbWidth / 2f
            val end = left + w * (bufferedMs / valueTo)
            // The track is centred in the view: the label floats above it and takes no space here.
            val cy = height / 2f
            val half = trackHeight / 2f
            if (end > start) {
                val inner = trackInsideCornerSize.toFloat()
                val outer = if (bufferedMs >= valueTo) half else 0f
                rect.set(start, cy - half, if (outer > 0) end + half else end, cy + half)
                path.reset()
                path.addRoundRect(rect, floatArrayOf(inner, inner, outer, outer, outer, outer, inner, inner), Path.Direction.CW)
                canvas.drawPath(path, bufferPaint)
            }
        }
        super.onDraw(canvas)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val step = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MINUS -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PLUS -> 1
            else -> return super.onKeyDown(keyCode, event)
        }
        if (hasDuration) onStep?.invoke(step)
        return true
    }
}
