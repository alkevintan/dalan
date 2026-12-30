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

    /** Watched to its end: the bar on its card is full, and it starts over next time. */
    @Test fun aFinishedVideo() {
        com.aktivesolutions.dalan.data.ResumeStore.forget()
        val store = com.aktivesolutions.dalan.data.ResumeStore.get(RuntimeEnvironment.getApplication())
        PlaybackController::class.java.getDeclaredField("resume").apply { isAccessible = true }.set(c, store)
        autoplay(false)
        c.open("done"); PlaybackController::class.java.getDeclaredField("formatInfo").apply { isAccessible = true }
            .set(c, fake<com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo>(mapOf("getLengthSeconds" to "600")))
        ended()
        assertEquals(1f, store.watched("done"), 0f); assertEquals(0L, store.resumeFor("done"))
        com.aktivesolutions.dalan.data.ResumeStore.forget()
    }

    @Test fun openingAnEndedVideoAgainStartsItOver() {
        autoplay(false)
        c.open("again")
        c.selector.setParameters(c.selector.buildUponParameters().apply { for (i in 0 until c.player.rendererCount) setRendererDisabled(i, true) }) // no sound card here
        c.player.prepare(com.google.android.exoplayer2.source.SilenceMediaSource(60_000_000), true, true)
        fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what() && System.currentTimeMillis() < end) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20)); Thread.sleep(5) }; assertTrue(what()) }
        until { c.player.duration == 60_000L }
        c.player.seekTo(60_000); until { c.player.playbackState == Player.STATE_ENDED }
        c.player.playWhenReady = false
        c.open("again")
        assertEquals(0L, c.player.currentPosition); assertTrue(c.player.playWhenReady)
    }

    @Test fun aTimePickedWhileLoadingIsKept() {
        autoplay(false)
        c.selector.setParameters(c.selector.buildUponParameters().apply { for (i in 0 until c.player.rendererCount) setRendererDisabled(i, true) }) // no sound card here
        val start = PlaybackController::class.java.declaredMethods.single { it.name == "start" }.apply { isAccessible = true }
        fun streamsArrive() { start.invoke(c, com.google.android.exoplayer2.source.SilenceMediaSource(600_000_000), 5_000L, fake<com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo>(emptyMap()), SourceKind.values().first()) }
        c.open("slow"); c.seekTo(460_000); streamsArrive()
        assertEquals("not where it would have started", 460_000L, c.player.currentPosition)
        c.open("slow", force = true); streamsArrive(); assertEquals("once", 5_000L, c.player.currentPosition)
        c.open("other"); c.seekTo(300_000); c.open("next"); streamsArrive(); assertEquals("not for the next video", 5_000L, c.player.currentPosition)
    }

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
