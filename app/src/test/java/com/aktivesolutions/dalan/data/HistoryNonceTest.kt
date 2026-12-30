package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.ui.TestApp
import com.liskovsoft.youtubeapi.track.TrackingApi
import com.liskovsoft.youtubeapi.track.TrackingService
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** A position is sent with the nonce of its own playback, not that of the video loaded last (patch 13 in THIRD_PARTY.md). */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class HistoryNonceTest {
    private val s = TrackingService.instance()
    private val field = TrackingService::class.java.getDeclaredField("mTrackingApi").apply { isAccessible = true }
    private val real = field.get(s)
    private val sent = ArrayList<String>()

    @Before fun setUp() {
        s.clearCache()
        field.set(s, Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TrackingApi::class.java)) { _, m, args ->
            fun arg(name: String) = m.parameterAnnotations.indexOfFirst { a -> a.any { "\"$name\"" in it.toString() } }.takeIf { it >= 0 }?.let { args[it] }
            sent.add(if (m.name.startsWith("create")) "record ${arg("cpn")}" else "time ${arg("cpn")} ${arg("st")}-${arg("et") ?: arg("cmt")}")
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(m.returnType)) { _, _, _ -> null }
        })
    }

    @After fun tearDown() { field.set(s, real); s.clearCache() }

    private fun at(sec: Float, nonce: String) = s.updateWatchTime("a", sec, 600f, nonce, "ei", "vm", "of")

    @Test fun usesTheGivenNonce() {
        at(30f, "n1"); at(90f, "n1")
        assertEquals(listOf("record n1", "time n1 0.0-30.0", "time n1 30.0-90.0"), sent)
        sent.clear(); at(600f, "n1")
        assertEquals("record n1", sent[0]); assertEquals(2, sent.size)
    }

    /** The same video again, after another one or an error: YouTube takes no positions of a playback without a record. */
    @Test fun everyPlaybackHasItsRecord() {
        at(30f, "n1"); at(40f, "n2"); at(50f, "n2")
        assertEquals(listOf("record n1", "time n1 0.0-30.0", "record n2", "time n2 0.0-40.0", "time n2 40.0-50.0"), sent)
    }

    @Test fun goingBackDoesNotEndBeforeItStarts() {
        at(300f, "n1"); at(20f, "n1")
        assertEquals("time n1 20.0-20.0", sent.last())
    }
}
