package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

/**
 * Taps on the video. One tap is a click on [view]. Two on the left or right third seek, and every further tap there seeks
 * again. Holding a finger down calls [onHold] until it is lifted. Sliding it up or down calls [onSlide], for the half of the
 * video where it started.
 *
 * In the middle a tap counts at once. At the sides it has to wait for a possible second one, unless seeking isn't possible.
 */
@SuppressLint("ClickableViewAccessibility")
internal class PlayerGestures(
    private val view: View,
    private val canSeek: () -> Boolean,
    /** -1 for back, 1 for forward. */
    private val onSeek: (Int) -> Unit,
    /** Returns whether it did something with the start of a hold. */
    private val onHold: (Boolean) -> Boolean,
    /** A finger starts to slide on the left (-1) or right (1) half. Returns whether to follow it. */
    private val onSlideStart: (Int) -> Boolean,
    /** How far it went since the last call: 1 is from the lowest to the highest level, and up is positive. */
    private val onSlide: (Float) -> Unit,
    private val onSlideEnd: () -> Unit,
) : GestureDetector.SimpleOnGestureListener(), View.OnTouchListener {
    private val detector = GestureDetector(view.context, this)
    private var side = 0 // of the last seek
    private var seekAt = 0L
    private var tapDone = false
    private var holding = false
    private var moved = false // since the finger came down. Only the start of a movement can begin a slide.
    private var sliding = false

    init { view.setOnTouchListener(this) }

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        detector.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) release()
        return true
    }

    /** Ends a hold or a slide. */
    fun release() {
        if (holding) { holding = false; onHold(false) }
        if (sliding) { sliding = false; onSlideEnd() }
    }

    private fun sideOf(e: MotionEvent) = if (e.x < view.width / 3f) -1 else if (e.x > view.width * 2 / 3f) 1 else 0

    private fun seek(s: Int, e: MotionEvent) { side = s; seekAt = e.eventTime; onSeek(s) }

    override fun onDown(e: MotionEvent): Boolean { moved = false; return true }

    override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
        if (sliding) { onSlide(distanceY / minOf(view.height * 0.8f, dp(view.context, 360).toFloat())); return true }
        if (moved || e1 == null) return false
        moved = true
        // Swipes from the top and bottom edge bring back the system bars in fullscreen.
        val edge = dp(view.context, 24)
        val upright = Math.abs(e2.y - e1.y) > Math.abs(e2.x - e1.x)
        if (upright && e2.pointerCount == 1 && e1.y >= edge && e1.y <= view.height - edge) sliding = onSlideStart(if (e1.x < view.width / 2f) -1 else 1)
        return sliding
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
        val s = sideOf(e)
        val more = s != 0 && s == side && e.eventTime - seekAt < MORE_MS && canSeek()
        tapDone = more || s == 0 || !canSeek()
        if (more) seek(s, e) else if (tapDone) view.performClick()
        return true
    }

    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        if (!tapDone) view.performClick()
        return true
    }

    override fun onDoubleTap(e: MotionEvent): Boolean {
        val s = sideOf(e)
        if (s != 0 && canSeek()) seek(s, e) else view.performClick()
        return true
    }

    override fun onLongPress(e: MotionEvent) { holding = onHold(true) }

    companion object {
        /** A tap this soon after a seek adds to it. */
        const val MORE_MS = 800L
    }
}
