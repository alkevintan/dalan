package com.aktivesolutions.dalan.util

import com.aktivesolutions.dalan.util.TextLinks.Target
import org.junit.Assert.assertEquals
import org.junit.Test

class TextLinksTest {
    private fun find(text: String, length: Int = 7200) = TextLinks.find(text, length).map { text.substring(it.start, it.end) to it.target }
    private fun times(text: String, length: Int = 7200) = find(text, length).mapNotNull { (it.second as? Target.Time)?.seconds }
    private fun webs(text: String) = find(text).mapNotNull { (it.second as? Target.Web)?.url }

    @Test fun times() {
        assertEquals(listOf("1:23" to Target.Time(83), "1:02:03" to Target.Time(3723)), find("Solo 1:23, then (1:02:03)."))
        assertEquals(listOf(0, 750, 945), times("0:00 Intro\n12:30-15:45 Talk"))
        assertEquals("minutes past the hour", listOf(4530), times("75:30"))
        assertEquals("after a word without a space", listOf(83), times("看1:23"))
    }

    @Test fun notTimes() {
        for (t in listOf("1:2", "1:60", "1:75:00", "v1:23", "1:23pm", "1:23:45:67", "10.5:30", "2:30.5", "https://x.com/1:23", "16:9", "a:12")) assertEquals(t, emptyList<Int>(), times(t))
    }

    @Test fun onlyTimesTheVideoHas() {
        assertEquals(listOf(83), times("1:23 and 1:24", 84))
        assertEquals("live, or not known yet", emptyList<Int>(), times("1:23", 0))
    }

    @Test fun addresses() {
        assertEquals(listOf("https://a.com/b?c=1&d=2#e"), webs("See https://a.com/b?c=1&d=2#e, or not"))
        assertEquals(listOf("https://en.wikipedia.org/wiki/A_(b)"), webs("(https://en.wikipedia.org/wiki/A_(b))."))
        assertEquals(listOf("https://www.a.com", "https://youtu.be/bbbbbbbbbbb", "https://youtube.com/@tin"), webs("www.a.com! youtu.be/bbbbbbbbbbb youtube.com/@tin"))
        assertEquals("cut off by YouTube", emptyList<String>(), webs("https://www.example.com/very/lo... http://b.com/x…"))
        assertEquals("Android wants the scheme in small letters", listOf("https://Example.com/A"), webs("Https://Example.com/A"))
        assertEquals("text that goes on without a space", listOf("https://youtu.be/dQw4w9WgXcQ", "https://example.com/a", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            webs("https://youtu.be/dQw4w9WgXcQをチェック https://example.com/a。次 https://www.youtube.com/watch?v=dQw4w9WgXcQ、"))
        assertEquals("names in other scripts", listOf("https://www.youtube.com/@音楽", "https://ja.wikipedia.org/wiki/音楽"), webs("https://www.youtube.com/@音楽 https://ja.wikipedia.org/wiki/音楽"))
        assertEquals(emptyList<String>(), webs("me@www.a.com http:// notyoutube.com/x"))
    }
}
