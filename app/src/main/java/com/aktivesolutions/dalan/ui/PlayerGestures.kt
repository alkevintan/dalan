package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

/**
 * Taps on the video. One tap is a click on [view]. Two on the left or right third seek, and every further tap there seeks
 * again. Holding a finger down calls [onHold] until it is lifted.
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
) : GestureDetector.SimpleOnGestureListener(), View.OnTouchListener {
    private val detector = GestureDetector(view.context, this)
    private var side = 0 // of the last seek
    private var seekAt = 0L
    private var tapDone = false
    private var holding = false

    init { view.setOnTouchListener(this) }

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        detector.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) release()
        return true
    }

    /** Ends a hold. */
    fun release() { if (holding) { holding = false; onHold(false) } }

    private fun sideOf(e: MotionEvent) = if (e.x < view.width / 3f) -1 else if (e.x > view.width * 2 / 3f) 1 else 0

    private fun seek(s: Int, e: MotionEvent) { side = s; seekAt = e.eventTime; onSeek(s) }

    override fun onDown(e: MotionEvent) = true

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
