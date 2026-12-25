package com.aktivesolutions.dalan.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

class SlopListTest {
    private val sample = """
        ! AI Block Community Blocklist (High Confidence)
        ! Format: One channel per line
        !
        @SlopFactory
        @slopfactory
          @Another_One  
        UCxxxxxxxxxxxxxxxxxxxxxx
        not a handle

        @Pokémon_AI
    """.trimIndent()

    private fun parse(text: String) = HandleSet.parse(text.reader().buffered())

    @Test fun parsesHandlesSkippingCommentsBlanksAndIds() {
        val s = parse(sample)
        assertEquals(3, s.size) // duplicate (case-insensitive) collapsed, UC id and junk skipped
        assertTrue(s.contains("@SlopFactory"))
        assertTrue(s.contains("slopfactory"))
        assertTrue(s.contains("@ANOTHER_ONE"))
        assertTrue(s.contains("@pokémon_ai"))
        assertFalse(s.contains("@pokemon_ai")) // handles are exact, not accent-folded
        assertFalse(s.contains("UCxxxxxxxxxxxxxxxxxxxxxx"))
        assertFalse(s.contains(null))
        assertFalse(s.contains(""))
    }

    @Test fun emptyInputGivesEmptySet() {
        assertEquals(0, parse("! only comments\n\n").size)
        assertFalse(HandleSet.EMPTY.contains("@x"))
    }

    @Test fun binaryRoundTrip() {
        val s = parse(sample)
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).use { o -> s.write(o) } }.toByteArray()
        val back = HandleSet.read(DataInputStream(ByteArrayInputStream(bytes)))
        assertEquals(s.size, back.size)
        assertTrue(back.contains("@slopfactory"))
        assertTrue(back.contains("@another_one"))
    }

    @Test fun truncatedOrForeignFileIsRejected() {
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).use { o -> parse(sample).write(o) } }.toByteArray()
        try { HandleSet.read(DataInputStream(ByteArrayInputStream(bytes.copyOf(bytes.size - 3)))); fail() } catch (_: IOException) { }
        try { HandleSet.read(DataInputStream(ByteArrayInputStream("hello world, not a set".toByteArray()))); fail() } catch (_: IOException) { }
    }

    @Test fun largeListHasNoFalsePositivesOnOtherHandles() {
        val sb = StringBuilder()
        for (i in 0 until 80_000) sb.append("@listed").append(i).append('\n')
        val s = parse(sb.toString())
        assertEquals(80_000, s.size)
        for (i in 0 until 80_000 step 997) assertTrue(s.contains("@listed$i"))
        for (i in 0 until 200_000) assertFalse(s.contains("@other$i"))
    }

    @Test fun handleFromOEmbedAuthorUrl() {
        assertEquals("familyfriendly", Handles.fromUrl("https://www.youtube.com/@FamilyFriendly"))
        assertEquals("foo", Handles.fromUrl("http://youtube.com/@Foo/videos"))
        assertEquals("foo", Handles.fromUrl("/@foo"))
        assertEquals("pokémon", Handles.fromUrl("https://www.youtube.com/@Pok%C3%A9mon"))
        assertNull(Handles.fromUrl("https://www.youtube.com/channel/UCRkuUgtDAL4XSU5jB40J_wA"))
        assertNull(Handles.fromUrl("https://example.com/@foo"))
        assertNull(Handles.fromUrl(""))
        assertNull(Handles.fromUrl(null))
    }

    @Test fun normalize() {
        assertEquals("abc", Handles.normalize(" @ABC "))
        assertNull(Handles.normalize("@"))
        assertNull(Handles.normalize("two words"))
    }

    @Test fun lruDropsLeastRecentlyUsed() {
        val m = LruMap<String, String>(2)
        m["a"] = "1"; m["b"] = "2"
        m["a"] // touch a
        m["c"] = "3"
        assertTrue(m.containsKey("a")); assertFalse(m.containsKey("b")); assertTrue(m.containsKey("c"))
    }

    @Test fun defaultTitleTermsDoNotHideOrdinaryAiNews() {
        val terms = parseTerms(SlopTerms.DEFAULT)
        val m = FilterMatcher(listOf(FilterRule("t", "", terms, Scope.TITLE)), 0)
        assertTrue(m.isHidden("Cute cat dance #aigenerated", null, null, titleOnly = true))
        assertTrue(m.isHidden("Frank Sinatra - Smells Like Teen Spirit (AI Cover)", null, null, titleOnly = true))
        assertTrue(m.isHidden("Made with Veo 3: a dragon city", null, null, titleOnly = true))
        assertFalse(m.isHidden("How AI is changing the job market | BBC News", null, null, titleOnly = true))
        assertFalse(m.isHidden("Kingdom Hearts: Sora vs Riku", null, null, titleOnly = true))
        assertFalse(m.isHidden("Suno na Sangemarmar (lyrics)", null, null, titleOnly = true))
    }
}
