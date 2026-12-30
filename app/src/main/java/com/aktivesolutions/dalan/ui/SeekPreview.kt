package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import com.aktivesolutions.dalan.player.StoryMath
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard

/** The frame at the finger while the seek bar is dragged, with the time and chapter below it. */
@SuppressLint("ViewConstructor")
internal class SeekPreview(
    c: Context,
    private val load: (String, (Bitmap?) -> Unit) -> Unit = ImageLoader::sheet,
) : LinearLayout(c) {
    private val picture = Picture(c)
    private val label = text(c, 14f, Color.WHITE, medium = true).apply { gravity = Gravity.CENTER; oneLine(); setShadowLayer(dp(c, 2).toFloat(), 0f, 0f, Color.BLACK); fontFeatureSettings = "tnum" }

    private var story: MediaItemStoryboard? = null
    private var math: StoryMath? = null
    private var sheets: LruCache<Int, Bitmap> = LruCache(SHEETS)
    private val failed = HashSet<Int>()
    private var loading = -1
    private var wanted: StoryMath.Cell? = null
    private var generation = 0

    /** Whether the video has frames to show. */
    val isReady get() = math != null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(picture)
        addView(label, LayoutParams(WRAP, WRAP).apply { topMargin = dp(c, 2) })
    }

    fun set(s: MediaItemStoryboard?, lengthMs: Long) {
        clear()
        val size = s?.groupSize ?: return
        val m = StoryMath(size.durationEachMS, size.colCount, size.rowCount, lengthMs)
        if (!m.isValid || size.width <= 0 || size.height <= 0) return
        story = s
        math = m
        picture.aspect = size.width / size.height.toFloat()
    }

    fun clear() {
        hide()
        story = null; math = null
        generation++; loading = -1
        failed.clear()
        trim()
    }

    /** Gives the memory back. */
    fun trim() { sheets.evictAll(); picture.show(null, 0, 0, 0, 0) }

    fun hide() { visibility = View.GONE; wanted = null; failed.clear() } // the next drag tries again

    /** Shows the frame at [ms]. [room]: the height there is for the picture. */
    fun show(ms: Long, text: String, room: Int) {
        val m = math ?: return
        picture.setHeight(room.coerceAtMost(dp(context, 90)).coerceAtLeast(dp(context, 36)))
        label.text = text
        visibility = View.VISIBLE
        wanted = m.at(ms)
        update()
    }

    private fun update() {
        val cell = wanted ?: return
        val size = story?.groupSize ?: return
        val sheet = sheets.get(cell.sheet)
        if (sheet != null) { picture.show(sheet, cell.col, cell.row, size.colCount, size.rowCount, size.height); return }
        // Another sheet: rather the wrong moment gone than shown. One download at a time, always the latest that is wanted.
        picture.show(null, 0, 0, 0, 0)
        if (loading >= 0 || cell.sheet in failed) return
        val url = story?.getGroupUrl(cell.sheet) ?: return
        val g = generation
        loading = cell.sheet
        load(url) { b ->
            if (g != generation) return@load
            loading = -1
            if (b != null) sheets.put(cell.sheet, b) else failed.add(cell.sheet)
            update()
        }
    }

    private class Picture(c: Context) : View(c) {
        var aspect = 16 / 9f
        private var sheet: Bitmap? = null
        private val from = Rect()
        private val to = Rect()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        init {
            setBackgroundColor(0xFF202020.toInt())
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(v.context, 8).toFloat())
            }
        }

        fun setHeight(h: Int) {
            val w = (h * aspect).toInt()
            if (layoutParams.width != w || layoutParams.height != h) layoutParams = layoutParams.apply { width = w; height = h }
        }

        /** [cellH]: a frame's height in the original. The last sheet can have fewer rows than the others. */
        fun show(b: Bitmap?, col: Int, row: Int, cols: Int, rows: Int, cellH: Int = 0) {
            sheet = b
            if (b != null) {
                val w = b.width / cols
                val h = if (b.height >= rows * cellH || cellH <= 0) b.height / rows else cellH
                from.set(col * w, row * h, (col + 1) * w, (row + 1) * h)
                if (from.bottom > b.height) sheet = null
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val b = sheet ?: return
            to.set(0, 0, width, height)
            canvas.drawBitmap(b, from, to, paint)
        }
    }

    private companion object {
        /** 25 frames of 160 x 90 at two bytes a pixel: 0.7 MB each. */
        const val SHEETS = 3
    }
}
