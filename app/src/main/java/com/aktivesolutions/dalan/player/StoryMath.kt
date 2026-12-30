package com.aktivesolutions.dalan.player

/** Where a moment is in YouTube's storyboard: small frames at a fixed interval, laid out in rows on numbered sheets. */
internal class StoryMath(private val eachMs: Int, private val cols: Int, private val rows: Int, private val lengthMs: Long) {
    data class Cell(val sheet: Int, val row: Int, val col: Int)

    val isValid get() = eachMs > 0 && cols > 0 && rows > 0 && lengthMs > 0

    fun at(ms: Long): Cell {
        val last = ((lengthMs - 1) / eachMs).coerceAtLeast(0)
        val frame = (ms.coerceAtLeast(0) / eachMs).coerceAtMost(last)
        val perSheet = cols * rows
        val i = (frame % perSheet).toInt()
        return Cell((frame / perSheet).toInt(), i / cols, i % cols)
    }
}
