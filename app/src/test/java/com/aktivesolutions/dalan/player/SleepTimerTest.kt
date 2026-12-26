package com.aktivesolutions.dalan.player

import android.os.Looper
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.ui.TestApp
import com.google.android.exoplayer2.ExoPlaybackException
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.ConcatenatingMediaSource
import com.google.android.exoplayer2.source.SilenceMediaSource
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.TestScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Duration

/** The sleep timer on a real player that has nothing to load (the I/O scheduler never runs). */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class SleepTimerTest {
    private lateinit var c: PlaybackController

    @Before fun setUp() {
        val never = TestScheduler()
        RxJavaPlugins.setIoSchedulerHandler { never }
        RxJavaPlugins.setComputationSchedulerHandler { never }
        val app = RuntimeEnvironment.getApplication()
        Settings.get(app).prefs.edit().putBoolean("autoplay_next", true).commit()
        val selector = DalanTrackSelector()
        c = PlaybackController(app, ExoPlayerFactory.newSimpleInstance(app, selector), selector)
        c.open("a"); play()
    }

    @After fun tearDown() { PlayQueue.clear(); c.release(); c.player.release(); RxJavaPlugins.reset() }

    private fun play() { c.player.playWhenReady = true; idle(0) }
    private fun pause() { c.player.playWhenReady = false; idle(0) }
    private fun idle(minutes: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(minutes))
    private val playing get() = c.player.playWhenReady
    private fun ended() { c.onPlayerStateChanged(c.player.playWhenReady, Player.STATE_ENDED); idle(0) }

    private fun queue(id: String) {
        val item = Proxy.newProxyInstance(MediaItem::class.java.classLoader, arrayOf(MediaItem::class.java)) { _, m, _ ->
            when {
                m.name == "getVideoId" || m.name == "getTitle" -> id
                m.returnType == Boolean::class.java -> false
                m.returnType == Int::class.java -> 0
                m.returnType == Long::class.java -> 0L
                else -> null
            }
        } as MediaItem
        PlayQueue.add(listOf(item), next = false)
    }

    @Test fun pausesWhenTheTimeIsUp() {
        c.sleepTimer.set(15)
        idle(14); assertTrue(playing); assertEquals(1, c.sleepTimer.minutesLeft)
        idle(1); assertFalse(playing); assertFalse(c.sleepTimer.isOn)
        play(); idle(60); assertTrue("only once", playing)
    }

    @Test fun offCancelsAndANewChoiceReplaces() {
        c.sleepTimer.set(10); c.sleepTimer.set(SleepTimer.OFF)
        idle(20); assertTrue(playing)
        c.sleepTimer.set(10); idle(5); c.sleepTimer.set(30)
        idle(29); assertTrue(playing)
        idle(1); assertFalse(playing)
    }

    @Test fun timePassedWhilePausedDoesNotStopALaterPlay() {
        c.sleepTimer.set(10); pause()
        idle(12); assertFalse(c.sleepTimer.isOn)
        play(); idle(60); assertTrue(playing)
    }

    @Test fun keepsCountingThroughAShortPauseAndTheNextVideo() {
        c.sleepTimer.set(15); idle(5); pause(); idle(2); play()
        queue("q"); ended(); assertEquals("q", c.videoId)
        idle(7); assertTrue(playing)
        idle(1); assertFalse(playing)
    }

    @Test fun endOfVideoStopsBeforeTheQueue() {
        queue("q"); c.sleepTimer.set(SleepTimer.END_OF_VIDEO)
        idle(90); assertTrue(playing)
        ended()
        assertFalse(playing); assertEquals("a", c.videoId); assertFalse(c.sleepTimer.isOn); assertEquals(1, PlayQueue.size)
        ended(); assertEquals("a late signal changes nothing", "a", c.videoId)
    }

    private fun waitFor(what: String, f: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!f()) { check(System.nanoTime() < end) { "no $what" }; shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
    }

    /** The player itself reports the end here: an empty source is over at once. */
    @Test fun playAfterTheEndStartsTheSameVideoOver() {
        queue("q"); c.sleepTimer.set(SleepTimer.END_OF_VIDEO)
        c.player.prepare(ConcatenatingMediaSource())
        waitFor("end") { c.player.playbackState == Player.STATE_ENDED && !playing }
        c.togglePlay(); idle(0)
        assertTrue(playing); assertEquals("a", c.videoId); assertEquals(1, PlayQueue.size)
    }

    /** The last seconds don't load. Awake that means the next video; asleep nothing may start. */
    @Test fun anErrorNearTheEndStartsNothingWhileAsleep() {
        fun failNearTheEnd() {
            c.player.prepare(SilenceMediaSource(60_000_000))
            waitFor("duration") { c.player.duration == 60_000L }
            c.player.seekTo(59_000)
            c.onPlayerError(ExoPlaybackException.createForSource(java.io.IOException("gone")))
            idle(1)
        }
        queue("q"); c.sleepTimer.set(10); idle(10); assertFalse(playing)
        failNearTheEnd()
        assertFalse(playing); assertEquals("a", c.videoId)
        c.open("b"); play(); failNearTheEnd()
        assertEquals("q", c.videoId)
    }

    @Test fun closingTheSessionClearsIt() {
        val s = org.robolectric.Robolectric.buildService(PlaybackService::class.java).create()
        s.get().controller.sleepTimer.set(30)
        s.get().close()
        assertFalse(s.get().controller.sleepTimer.isOn)
        s.destroy()
    }

    /** The time is up between two videos, while the next one still loads: it must not start by itself. */
    @Test fun aVideoThatIsLoadingStaysPaused() {
        c.sleepTimer.set(10); idle(9)
        queue("q"); ended(); idle(1)
        assertFalse(playing)
        PlaybackController::class.java.declaredMethods.first { it.name == "start" }.apply { isAccessible = true }
            .invoke(c, ConcatenatingMediaSource(), 0L, format(), SourceKind.HLS_URL)
        assertFalse(playing)
        c.open("b"); PlaybackController::class.java.declaredMethods.first { it.name == "start" }.apply { isAccessible = true }
            .invoke(c, ConcatenatingMediaSource(), 0L, format(), SourceKind.HLS_URL)
        assertTrue("the user's own choice plays", playing)
    }

    private fun format() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo::class.java)) { _, m, _ ->
        when (m.returnType) { Boolean::class.java -> false; Int::class.java -> 0; Long::class.java -> 0L; Float::class.java -> 0f; else -> null }
    } as com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
}
