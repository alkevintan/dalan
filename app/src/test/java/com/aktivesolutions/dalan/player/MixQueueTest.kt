package com.aktivesolutions.dalan.player

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class MixQueueTest {
    private fun item(videoId: String?, playlistId: String? = "RDa"): MediaItem =
        Proxy.newProxyInstance(MediaItem::class.java.classLoader, arrayOf(MediaItem::class.java)) { _, m, _ ->
            when (m.name) { "getVideoId" -> videoId; "getPlaylistId" -> playlistId; else -> null }
        } as MediaItem

    private fun MixQueue.next(vararg l: MediaItem) = next(l.toList()) { false }

    @Test fun neverRepeatsWhenTheListIsReshuffled() {
        val q = MixQueue()
        q.onOpened("a", "RDa")
        assertEquals("b", q.next(item("a"), item("b"), item("c")))
        q.onOpened("b", "RDa")
        assertEquals("c", q.next(item("b"), item("a"), item("c")))
        q.onOpened("c", "RDa")
        assertNull(q.next(item("c"), item("b"), item("a")))
    }

    @Test fun onlySongsOfTheMixAndNotSkipped() {
        val q = MixQueue()
        q.onOpened("a", "RDa")
        assertEquals("d", q.next(listOf(item(null), item("x", "RDx"), item("y", null), item("c"), item("d"))) { it.videoId == "c" })
    }

    @Test fun aPlainVideoEndsTheMix() {
        val q = MixQueue()
        q.onOpened("a", "RDa")
        q.onOpened("z", null)
        assertNull(q.id)
        assertNull(q.next(item("b")))
        q.onOpened("b", "RDa")
        assertEquals("a", q.next(item("b"), item("a"))) // started afresh
    }

    @Test fun seedVideo() {
        assertEquals("j440-D5JhjI", MixQueue.seedVideoId("RDj440-D5JhjI"))
        assertEquals("j440-D5JhjI", MixQueue.seedVideoId("RDMMj440-D5JhjI"))
        for (id in listOf(null, "RDMM", "PL718D16542AE44430", "RDTMAK5uy_lr0LWzGrq6FU9GIxWvFHTRPQD2LHMqlFA")) assertNull(MixQueue.seedVideoId(id))
    }
}
