package com.aktivesolutions.dalan.player

import android.os.Looper
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.ui.TestApp
import com.google.android.exoplayer2.ExoPlayerFactory
import com.google.android.exoplayer2.Player
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import io.reactivex.Observable
import io.reactivex.plugins.RxJavaPlugins
import io.reactivex.schedulers.Schedulers
import io.reactivex.schedulers.TestScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** What reaches the account's watch history when a video is left for another. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class HistoryTest {
    private lateinit var c: PlaybackController
    private val sent = ArrayList<List<Any?>>()
    private var fails = false
    private val prefs get() = Settings.get(RuntimeEnvironment.getApplication()).prefs

    @Before fun setUp() {
        val never = TestScheduler()
        RxJavaPlugins.setIoSchedulerHandler { Schedulers.trampoline() }
        RxJavaPlugins.setComputationSchedulerHandler { never }
        RxJavaPlugins.setSingleSchedulerHandler { Schedulers.trampoline() }
        Repo.signedInForTest = true
        Repo.itemsForTest = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemService::class.java)) { _, m, a ->
            if (m.name == "updateHistoryPosition") {
                if (fails) throw IllegalStateException("offline")
                sent.add(listOf((a[0] as MediaItemFormatInfo).videoId, (a[0] as MediaItemFormatInfo).playbackNonce, a[1]))
            }
            if (m.name == "getFormatInfoObserve") Observable.just(info(a[0] as String))
            else if (m.returnType == Observable::class.java) Observable.never<Any>() else null
        } as MediaItemService
        val app = RuntimeEnvironment.getApplication()
        val selector = DalanTrackSelector()
        c = PlaybackController(app, ExoPlayerFactory.newSimpleInstance(app, selector), selector)
    }

    @After fun tearDown() {
        c.release(); c.player.release(); RxJavaPlugins.reset()
        Repo.signedInForTest = null; Repo.itemsForTest = null
        prefs.edit().remove("save_history").commit()
    }

    /** Has no streams: the controller loads it, but the player stays idle. */
    private fun info(id: String) = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MediaItemFormatInfo::class.java)) { _, m, _ ->
        when {
            m.name == "getVideoId" -> id
            m.name == "getLengthSeconds" -> "600"
            m.name == "getPlaybackNonce" -> "nonce-$id"
            m.returnType == Boolean::class.java -> false
            m.returnType == Float::class.java -> 0f
            m.returnType == Int::class.java -> 0
            m.returnType == Long::class.java -> 0L
            else -> null
        }
    } as MediaItemFormatInfo

    /** Opens [id] and lets [seconds] of it pass. The player can't play here, so only its clock is made up. */
    private fun watch(id: String, seconds: Int) {
        c.open(id); shadowOf(Looper.getMainLooper()).idle()
        for (s in 1..seconds) c.onPlayed(s * 1000L)
    }

    @Test fun leavingAVideoReportsIt() {
        watch("a", 30); c.open("b")
        assertEquals(listOf(listOf("a", "nonce-a", 5f), listOf("a", "nonce-a", 30f)), sent)
    }

    @Test fun theEndIsReported() {
        watch("a", 30); c.onPlayerStateChanged(true, Player.STATE_ENDED)
        assertEquals(listOf("a", "nonce-a", 600f), sent.last())
    }

    @Test fun closingThePlayerReportsIt() {
        watch("a", 30); c.onPlayerStateChanged(false, Player.STATE_IDLE)
        assertEquals(listOf("a", "nonce-a", 30f), sent.last())
    }

    @Test fun aPauseIsReported() {
        watch("a", 30); c.onPlayerStateChanged(false, Player.STATE_READY)
        assertEquals(2, sent.size); assertEquals("a", sent.last()[0])
    }

    @Test fun releasingThePlayerReportsIt() {
        watch("a", 30); c.release()
        assertEquals(listOf("a", "nonce-a", 30f), sent.last())
    }

    @Test fun nothingWhenSwitchedOffOrSignedOut() {
        prefs.edit().putBoolean("save_history", false).commit()
        watch("a", 30); c.open("b")
        prefs.edit().putBoolean("save_history", true).commit()
        Repo.signedInForTest = false
        watch("c", 30); c.open("d")
        assertEquals(emptyList<Any>(), sent)
    }

    @Test fun aFailureLeavesPlaybackAlone() {
        fails = true
        watch("a", 30); c.open("b")
        assertEquals("b", c.videoId)
    }
}
