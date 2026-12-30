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

    /** Where chapters start, in ms: a mark on the track for each. */
    var marks: List<Long> = emptyList()
        set(v) { if (v != field) { field = v; invalidate() } }
    private val markPaint = Paint().apply { color = 0xCC000000.toInt() }

    /** What the time bubble says after the time, such as the chapter there. */
    var labelFor: (Long) -> String? = { null }

    init {
        setLabelFormatter { v -> formatDuration(v.toLong()).ifEmpty { "0:00" } + labelFor(v.toLong())?.let { " · $it" }.orEmpty() }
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

    /** Where the handle is in this view. */
    fun thumbX() = trackSidePadding + trackWidth * (value / valueTo)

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
        if (hasDuration && marks.isNotEmpty()) {
            val left = trackSidePadding.toFloat()
            val thumb = left + trackWidth * (value / valueTo)
            val clear = thumbTrackGapSize + thumbWidth / 2f + dp(context, 1)
            for (m in marks) {
                if (m <= 0 || m >= valueTo) continue
                val x = left + trackWidth * (m / valueTo)
                if (x > thumb - clear && x < thumb + clear) continue // under the handle
                canvas.drawRect(x - dp(context, 1), (height - trackHeight) / 2f, x + dp(context, 1), (height + trackHeight) / 2f, markPaint)
            }
        }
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
