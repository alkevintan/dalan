package com.aktivesolutions.dalan.player

import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.ui.TestApp
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.exoplayer2.Player
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.TestScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** What plays next, with a queue, a mix and related videos. Nothing is loaded: the I/O scheduler never runs. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class QueuePlaybackTest {
    private lateinit var c: PlaybackController

    @Before fun setUp() {
        val never = TestScheduler()
        RxJavaPlugins.setIoSchedulerHandler { never }
        RxJavaPlugins.setComputationSchedulerHandler { never }
        val app = RuntimeEnvironment.getApplication()
        val selector = DalanTrackSelector()
        c = PlaybackController(app, ExoPlayerFactory.newSimpleInstance(app, selector), selector)
        autoplay(true)
    }

    @After fun tearDown() { PlayQueue.clear(); c.release(); c.player.release(); RxJavaPlugins.reset() }

    private fun autoplay(on: Boolean) = Settings.get(RuntimeEnvironment.getApplication()).prefs.edit().putBoolean("autoplay_next", on).commit()

    private inline fun <reified T> fake(values: Map<String, Any?>): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ ->
        values[m.name] ?: when (m.returnType) { Boolean::class.java -> false; Int::class.java -> 0; Long::class.java -> 0L; else -> null }
    } as T

    private fun item(id: String, mix: String? = null): MediaItem = fake(mapOf("getVideoId" to id, "getPlaylistId" to mix, "getTitle" to id))

    /** YouTube's answer for the current video. */
    private fun loaded(vararg related: MediaItem) {
        val m: MediaItemMetadata = fake(mapOf("getSuggestions" to listOf(fake<MediaGroup>(mapOf("getMediaItems" to related.toList())))))
        PlaybackController::class.java.getDeclaredField("metadata").apply { isAccessible = true }.set(c, m)
    }

    private fun ended() = c.onPlayerStateChanged(true, Player.STATE_ENDED)

    @Test fun queueThenRelated() {
        c.open("a"); loaded(item("r"))
        PlayQueue.add(listOf(item("q1"), item("q2")), next = false)
        ended(); assertEquals("q1", c.videoId)
        assertEquals(listOf("q2"), PlayQueue.items.map { it.id })
        ended(); assertEquals("q2", c.videoId)
        loaded(item("r")); ended(); assertEquals("r", c.videoId)
    }

    @Test fun theMixGoesOnAfterTheQueue() {
        c.open("a", mixId = "RDa"); loaded(item("a", "RDa"), item("b", "RDa"))
        PlayQueue.add(listOf(item("q1"), item("q2")), next = false)
        ended(); loaded(item("r")); assertNull(c.mixId)
        ended(); loaded(item("r")); assertEquals("q2", c.videoId)
        ended(); assertEquals("b", c.videoId); assertEquals("RDa", c.mixId)
    }

    @Test fun openingAVideoForgetsTheMix() {
        c.open("a", mixId = "RDa"); loaded(item("b", "RDa"))
        PlayQueue.add(listOf(item("q1")), next = false)
        ended(); c.open("z"); loaded(item("r"))
        ended(); assertEquals("r", c.videoId)
    }

    @Test fun withAutoplayOffOnlyTheQueuePlays() {
        autoplay(false)
        c.open("a"); loaded(item("r"))
        PlayQueue.add(listOf(item("q1")), next = false)
        ended(); assertEquals("q1", c.videoId)
        loaded(item("r")); ended(); assertEquals("q1", c.videoId)
        assertTrue("Next still works", c.playNext()); assertEquals("r", c.videoId)
    }

    @Test fun openedVideosLeaveTheQueue() {
        PlayQueue.add(listOf(item("q1"), item("q2")), next = false)
        c.open("q2")
        assertEquals(listOf("q1"), PlayQueue.items.map { it.id })
        assertTrue(c.canSkip)
    }

    @Test fun nothingNext() { assertFalse(c.canSkip); c.open("a"); assertFalse(c.canSkip); assertFalse(c.playNext()) }
}
