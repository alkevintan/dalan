package com.aktivesolutions.dalan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoQueueTest {
    private fun v(vararg ids: String) = ids.map { QueuedVideo(it, "Title $it", "Author", 1000) }
    private fun VideoQueue.ids() = items.joinToString("") { it.id }

    @Test fun nextGoesFirstInOrder() {
        val q = VideoQueue()
        q.add(v("a", "b"), next = false)
        q.add(v("c", "d"), next = true)
        assertEquals("cdab", q.ids())
    }

    @Test fun addingAgainMoves() {
        val q = VideoQueue()
        q.add(v("a", "b", "c"), next = false)
        q.add(v("c"), next = true)
        q.add(v("a", "a"), next = false)
        assertEquals("cba", q.ids())
    }

    @Test fun fullQueueKeepsWhatItHas() {
        val q = VideoQueue(max = 3)
        assertEquals(2, q.add(v("a", "b"), next = false))
        assertEquals(1, q.add(v("c", "d"), next = true))
        assertEquals("cab", q.ids())
        assertEquals(0, q.add(v("e"), next = false))
        assertEquals("moving a video needs no room", 1, q.add(v("b"), next = true))
        assertEquals("bca", q.ids())
    }

    @Test fun reorderWhileTheQueueChanged() {
        val q = VideoQueue()
        q.add(v("a", "b", "c", "x"), next = false)
        q.remove("b") // started playing during the drag
        q.reorder(listOf("c", "b", "a"))
        assertEquals("cax", q.ids())
    }

    @Test fun savesAndRestores() {
        val q = VideoQueue()
        q.add(listOf(QueuedVideo("a", "Quotes \" & émoji 🎵", "Someone", 61_000)), next = false)
        val r = VideoQueue().apply { restore(q.serialize()) }
        assertEquals(q.items, r.items)
        for (bad in listOf(null, "", "{", "[1,{}]")) { r.restore(bad); assertNull(r.first) }
    }
}
