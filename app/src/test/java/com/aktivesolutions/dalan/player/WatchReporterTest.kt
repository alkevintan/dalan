package com.aktivesolutions.dalan.player

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class WatchReporterTest {
    private val sent = ArrayList<String>()
    private val r = WatchReporter { info, sec -> sent.add("${info.videoId}/${info.playbackNonce}@$sec") }

    private fun info(id: String, nonce: String? = "n", length: String? = "600", live: Boolean = false): MediaItemFormatInfo =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemFormatInfo::class.java)) { _, m, _ ->
            when (m.name) { "getVideoId" -> id; "getLengthSeconds" -> length; "isLive" -> live; "getPlaybackNonce" -> nonce; else -> null }
        } as MediaItemFormatInfo

    private fun play(seconds: IntRange) = seconds.forEach { r.onTick(it * 1000L) }

    @Test fun afterAFewSecondsThenOnceAMinute() {
        r.onLoaded(info("a"))
        play(1..4); assertEquals(emptyList<String>(), sent)
        play(5..130); assertEquals(listOf("a/n@5.0", "a/n@65.0", "a/n@125.0"), sent)
    }

    @Test fun whenPausedButNotTwiceInOnePlace() {
        r.onLoaded(info("a")); play(1..10)
        r.onPaused(10_500); r.onPaused(10_500); r.flush()
        assertEquals(listOf("a/n@5.0", "a/n@10.5"), sent)
    }

    @Test fun seekingWhilePausedReportsOnlyTheLastPlace() {
        r.onLoaded(info("a")); play(1..10); r.onPaused(10_500)
        for (s in 2..9) r.onPaused(s * 10_000L)
        assertEquals(listOf("a/n@5.0", "a/n@10.5"), sent)
        r.onLeft()
        assertEquals("a/n@90.0", sent.last()); assertEquals(3, sent.size)
    }

    @Test fun aVideoLeftAtOnceIsNotHistory() {
        r.onLoaded(info("a")); play(1..3); r.onPaused(3_000); r.onLeft()
        assertEquals(emptyList<String>(), sent)
    }

    @Test fun leavingReportsTheOldVideoWithItsOwnNonce() {
        r.onLoaded(info("a", "n1")); play(1..20); r.onLeft()
        r.onLoaded(info("b", "n2")); play(1..5)
        assertEquals(listOf("a/n1@5.0", "a/n1@20.0", "b/n2@5.0"), sent)
    }

    @Test fun theEndCountsAsTheWholeVideo() {
        r.onLoaded(info("short", length = "4")); play(1..3); r.onEnded(); r.onEnded(); r.onLeft()
        assertEquals(listOf("short/n@4.0"), sent)
    }

    @Test fun loadingAgainAfterAnErrorGoesOn() {
        r.onLoaded(info("a", "n1")); play(1..30)
        r.onLoaded(info("a", "n2")); play(31..65)
        assertEquals(listOf("a/n1@5.0", "a/n2@65.0"), sent)
    }

    @Test fun nothingForLiveOrWithoutALengthOrNonce() {
        for (f in listOf(info("live", live = true), info("x", length = null), info("y", length = "0"), info("z", null))) {
            r.onLoaded(f); play(1..70); r.onEnded(); r.onLeft()
        }
        assertEquals(emptyList<String>(), sent)
    }
}
