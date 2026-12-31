package com.aktivesolutions.dalan.data

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class FeedMixTest {
    private inline fun <reified T> fake(values: Map<String, Any?>): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { p, m, args ->
        when {
            m.name == "equals" -> p === args[0]
            m.name == "hashCode" -> System.identityHashCode(p)
            m.name in values -> values[m.name]
            else -> when (m.returnType) { Boolean::class.java -> false; Int::class.java -> 0; Long::class.java -> 0L; Float::class.java -> 0f; else -> null }
        }
    } as T

    private fun video(id: String?): MediaItem = fake(mapOf("getType" to MediaItem.TYPE_VIDEO, "getVideoId" to id))
    private fun row(ids: String): MediaGroup = fake(mapOf("getMediaItems" to ArrayList(ids.map { video(it.toString()) })))
    private fun mix(vararg pages: List<String>) = FeedMix.mix(pages.map { p -> p.map { row(it) } }).joinToString("") { it.videoId }

    @Test fun rowsTakeTurns() {
        assertEquals("adgbehcfi", mix(listOf("abc", "def", "ghi")))
        assertEquals("a long row ends the page", "axbcd", mix(listOf("abcd", "x")))
        assertEquals("four at a time", "ABCDabcdE", mix(listOf("Aa", "Bb", "Cc", "Dd", "E")))
    }

    @Test fun eachVideoOnce() {
        assertEquals("abcd", mix(listOf("abc", "bcd")).toList().sorted().joinToString(""))
        assertEquals("the first place counts, over pages too", "abc", mix(listOf("ab"), listOf("bca")))
    }

    @Test fun laterPagesOnlyAdd() {
        val first = mix(listOf("abc", "de"))
        assertEquals(first, mix(listOf("abc", "de"), listOf("fgh", "ax")).take(first.length))
    }

    @Test fun keys() {
        assertEquals(FeedMix.key(video("a")), FeedMix.key(video("a")))
        val list: MediaItem = fake(mapOf("getType" to MediaItem.TYPE_PLAYLIST, "getVideoId" to "a", "getPlaylistId" to "PL"))
        assertNotEquals("a playlist isn't its first video", FeedMix.key(video("a")), FeedMix.key(list))
        assertNull(FeedMix.key(video(null)))
        val unknown: MediaGroup = fake(mapOf("getMediaItems" to arrayListOf(video(null), video(null))))
        assertEquals("cards that don't say what they are all stay", 2, FeedMix.mix(listOf(listOf(unknown))).size)
    }
}
