package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.aktivesolutions.dalan.util.TextLinks

/** [text] with its times and web addresses as links in [color]. The view that shows it needs [tapLinks]. */
internal fun linkText(text: String, lengthSec: Int, color: Int, onClick: (TextLinks.Target) -> Unit): CharSequence {
    val links = TextLinks.find(text, lengthSec)
    if (links.isEmpty()) return text
    val out = SpannableString(text)
    for (l in links) out.setSpan(object : ClickableSpan() {
        override fun onClick(widget: View) = onClick(l.target)
        override fun updateDrawState(ds: TextPaint) { ds.color = color }
    }, l.start, l.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return out
}

/**
 * Makes the links in this view work, and nothing else: a tap beside a link goes to the view behind it. (Android's own
 * LinkMovementMethod takes every tap, and scrolls the text.)
 */
@SuppressLint("ClickableViewAccessibility") // screen readers find the links in the text by themselves
internal fun TextView.tapLinks() {
    ViewCompat.enableAccessibleClickableSpanSupport(this) // before Android 8 they don't
    var down: ClickableSpan? = null
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = linkAt(e.x, e.y); down != null }
            MotionEvent.ACTION_UP -> { val l = down; down = null; if (l != null && linkAt(e.x, e.y) === l) { l.onClick(this); true } else l != null }
            MotionEvent.ACTION_CANCEL -> { down = null; false }
            else -> down != null
        }
    }
}

private fun TextView.linkAt(vx: Float, vy: Float): ClickableSpan? {
    val s = text as? Spanned ?: return null
    val l = layout ?: return null
    val x = vx - totalPaddingLeft + scrollX
    val y = (vy - totalPaddingTop + scrollY).toInt()
    if (y < 0 || y >= l.height) return null
    val line = l.getLineForVertical(y)
    if (x < l.getLineLeft(line) || x > l.getLineRight(line)) return null
    val at = l.getOffsetForHorizontal(line, x)
    if (l.getEllipsisCount(line) > 0 && at >= l.getLineStart(line) + l.getEllipsisStart(line)) return null
    return s.getSpans(at, at, ClickableSpan::class.java).firstOrNull()
}
