package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.util.AttributeSet
import android.widget.ImageView
import com.aktivesolutions.dalan.R

/**
 * 16:9 (or [ratio]) thumbnail for the width it is given. The bitmap is drawn centre-cropped with rounded corners through a
 * shader: one draw call, no clipping layer, and the bitmap can stay RGB_565.
 */
@SuppressLint("AppCompatCustomView") // nothing AppCompat adds is used here
class ThumbView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ImageView(context, attrs) {
    var ratio: Float = 9f / 16f
        set(v) { if (field != v) { field = v; requestLayout() } }

    /** Corner radius in dp. */
    var cornerDp = 12
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Channel avatar: a circle in the middle instead of a rounded rectangle. */
    var circle = false
        set(v) { if (field != v) { field = v; shaderFor = null; invalidate() } }

    /** Fill the shape until the picture is there. */
    var placeholder = true

    /** Part of the video that has been watched, 0 to 1: a bar along the bottom. */
    var watched = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    private val track = Paint().apply { color = 0x66FFFFFF }
    private val bar = Paint().apply { color = context.resources.getColor(R.color.dark_primary) } // over a picture: the same in both themes
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.themeColor(R.attr.dalanThumbBg) }
    private val box = RectF()
    private val shaderMatrix = Matrix()
    private var shaderFor: Bitmap? = null
    private var shaderW = 0
    private var shaderH = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, (w * ratio).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w == 0 || h == 0) return
        if (circle) {
            // In a 16:9 slot the avatar leaves some air; a square view is filled.
            val r = if (w == h) w / 2f else h * 0.4f
            box.set(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r)
        } else box.set(0f, 0f, w.toFloat(), h.toFloat())
        val radius = if (circle) box.width() / 2 else dp(context, cornerDp).toFloat()

        val bmp = (drawable as? BitmapDrawable)?.bitmap
        if (bmp == null || bmp.isRecycled) {
            if (placeholder) canvas.drawRoundRect(box, radius, radius, fill)
            drawWatched(canvas, radius)
            return
        }
        if (bmp !== shaderFor || shaderW != w || shaderH != h) {
            val s = maxOf(box.width() / bmp.width, box.height() / bmp.height)
            shaderMatrix.setScale(s, s)
            shaderMatrix.postTranslate(box.centerX() - bmp.width * s / 2, box.centerY() - bmp.height * s / 2)
            paint.shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(shaderMatrix) }
            shaderFor = bmp; shaderW = w; shaderH = h
        }
        canvas.drawRoundRect(box, radius, radius, paint)
        drawWatched(canvas, radius)
    }

    /** Draws the whole shape again, clipped to the strip: so the bar follows the rounded corners. */
    private fun drawWatched(canvas: Canvas, radius: Float) {
        if (watched <= 0f || circle) return
        val top = box.bottom - dp(context, BAR_DP)
        val x = box.left + box.width() * watched.coerceIn(0.03f, 1f)
        strip(canvas, x, top, box.right, radius, track)
        strip(canvas, box.left, top, x, radius, bar)
    }

    private fun strip(canvas: Canvas, left: Float, top: Float, right: Float, radius: Float, p: Paint) {
        canvas.save()
        canvas.clipRect(left, top, right, box.bottom)
        canvas.drawRoundRect(box, radius, radius, p)
        canvas.restore()
    }

    override fun setImageDrawable(drawable: android.graphics.drawable.Drawable?) {
        if (drawable == null) { shaderFor = null; paint?.shader = null } // do not keep a recycled row's bitmap alive
        super.setImageDrawable(drawable)
    }

    companion object { const val BAR_DP = 4 }
}
