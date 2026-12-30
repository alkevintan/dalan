package com.aktivesolutions.dalan.util

/** Finds the times and web addresses in descriptions and comments. */
object TextLinks {
    sealed class Target {
        data class Time(val seconds: Int) : Target()
        data class Web(val url: String) : Target()
    }

    data class Link(val start: Int, val end: Int, val target: Target)

    // Explicit letters: \w also covers other scripts on Android, where a time can follow a word without a space.
    private val TIME = Regex("""(?<![A-Za-z0-9_:.,/])(\d{1,3}):([0-5]\d)(?::([0-5]\d))?(?![A-Za-z0-9_:]|[.,]\d)""")
    private val URL = Regex("""(?i)(?<![a-z0-9_@./-])(?:https?://|www\.|(?:m\.)?youtube\.com/|youtu\.be/)[^\s<>"“”\u3000-\u303F\uFF00-\uFFEF]+""")
    // Their addresses are plain letters: what follows without a space, as in Japanese, is the text going on. Names (@…) can have others.
    private val PLAIN = Regex("""(?i)^(?:https?://)?(?:(?:www\.|m\.)?youtube\.com/(?!@|c/|user/)|youtu\.be/)[\x21-\x7E]*""")

    /** Times are links only when the video, [lengthSec] long (0: unknown, or live), has them. */
    fun find(text: String, lengthSec: Int): List<Link> {
        val out = ArrayList<Link>()
        for (m in URL.findAll(text)) {
            val shown = trim(PLAIN.find(m.value)?.value ?: m.value)
            if ('.' !in shown || cutOff(m.value)) continue
            out.add(Link(m.range.first, m.range.first + shown.length, Target.Web(if (shown.startsWith("http", true)) shown.substringBefore(":").lowercase() + ":" + shown.substringAfter(":") else "https://$shown")))
        }
        val urls = out.size
        if (lengthSec > 0) for (m in TIME.findAll(text)) {
            val (a, b, c) = m.destructured
            val sec = if (c.isEmpty()) a.toInt() * 60 + b.toInt() else a.toInt() * 3600 + b.toInt() * 60 + c.toInt()
            val at = m.range.first
            if (sec < lengthSec && (0 until urls).none { at >= out[it].start && at < out[it].end }) out.add(Link(at, m.range.last + 1, Target.Time(sec)))
        }
        return out.sortedBy { it.start }
    }

    /** YouTube shortens long addresses in some texts: those lead nowhere. */
    private fun cutOff(url: String) = url.endsWith("...") || url.endsWith("…")

    /** Without the punctuation of the sentence around it. A closing bracket stays when the address opened it. */
    private fun trim(url: String): String {
        var s = url
        while (s.isNotEmpty()) {
            val c = s.last()
            val drop = when (c) {
                '.', ',', ';', ':', '!', '?', '\'', '*' -> true
                ')' -> s.count { it == ')' } > s.count { it == '(' }
                ']' -> s.count { it == ']' } > s.count { it == '[' }
                '}' -> true
                else -> false
            }
            if (!drop) break
            s = s.dropLast(1)
        }
        return s
    }
}
