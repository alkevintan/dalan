package com.aktivesolutions.dalan.data

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale

/**
 * A set of YouTube channel handles (from the AiSList blocklist) kept as sorted 64-bit FNV-1a hashes: ~8 bytes per
 * channel instead of a String per channel (71k handles: ~570 KB vs ~8 MB), and a lookup is a binary search.
 * A hash collision could hide one unrelated channel in ~2^64 / n; acceptable for a filter with an allow list.
 *
 * Pure Kotlin (no android imports) so it runs in plain JVM unit tests.
 */
class HandleSet private constructor(private val hashes: LongArray) {
    val size: Int get() = hashes.size

    fun contains(handle: String?): Boolean {
        val n = Handles.normalize(handle) ?: return false
        return java.util.Arrays.binarySearch(hashes, Handles.hash(n)) >= 0
    }

    @Throws(IOException::class)
    fun write(out: DataOutputStream) {
        out.writeInt(MAGIC)
        out.writeInt(hashes.size)
        for (h in hashes) out.writeLong(h)
    }

    companion object {
        private const val MAGIC = 0x44534c31 // "DSL1"
        val EMPTY = HandleSet(LongArray(0))

        /**
         * Parses an AiSList-style list: one `@handle` per line, `!` comment lines, blank lines ignored. Lines that
         * are not a handle (e.g. `UC…` ids, which the list does not use today) are skipped. Streams, so the 1.2 MB
         * text never sits in memory as a whole.
         */
        fun parse(reader: BufferedReader): HandleSet {
            var buf = LongArray(4096)
            var n = 0
            while (true) {
                val line = reader.readLine() ?: break
                val t = line.trim()
                if (t.isEmpty() || t[0] == '!' || t[0] != '@') continue
                val h = Handles.normalize(t) ?: continue
                if (n == buf.size) buf = buf.copyOf(n * 2)
                buf[n++] = Handles.hash(h)
            }
            return fromHashes(buf, n)
        }

        fun of(vararg handles: String): HandleSet {
            val buf = LongArray(handles.size)
            var n = 0
            for (s in handles) Handles.normalize(s)?.let { buf[n++] = Handles.hash(it) }
            return fromHashes(buf, n)
        }

        private fun fromHashes(buf: LongArray, n: Int): HandleSet {
            if (n == 0) return EMPTY
            java.util.Arrays.sort(buf, 0, n)
            var w = 1
            for (i in 1 until n) if (buf[i] != buf[w - 1]) buf[w++] = buf[i]
            return HandleSet(if (w == buf.size) buf else buf.copyOf(w))
        }

        /** Reads what [write] wrote, or throws on a truncated / foreign file. */
        @Throws(IOException::class)
        fun read(input: DataInputStream): HandleSet {
            if (input.readInt() != MAGIC) throw IOException("not a handle set")
            val count = input.readInt()
            if (count < 0 || count > 10_000_000) throw IOException("bad count $count")
            val arr = LongArray(count)
            for (i in 0 until count) arr[i] = input.readLong()
            for (i in 1 until count) if (arr[i] <= arr[i - 1]) throw IOException("not sorted")
            return HandleSet(arr)
        }
    }
}

object Handles {
    private val AUTHOR_URL = Regex("^(?:https?://(?:www\\.|m\\.)?youtube\\.com)?/@([^/?#\\s]+)")

    /** "@Foo", "foo", " @FOO " -> "foo"; null when nothing usable is left. */
    fun normalize(handle: String?): String? {
        if (handle == null) return null
        var t = handle.trim()
        if (t.startsWith("@")) t = t.substring(1)
        if (t.isEmpty() || t.any { it.isWhitespace() || it == '/' }) return null
        return t.lowercase(Locale.ROOT)
    }

    /** The handle in an oEmbed `author_url` / a `canonicalBaseUrl` ("https://www.youtube.com/@Foo", "/@Foo"), or null. */
    fun fromUrl(url: String?): String? {
        if (url.isNullOrEmpty()) return null
        val raw = AUTHOR_URL.find(url.trim())?.groupValues?.get(1) ?: return null
        val decoded = try { URLDecoder.decode(raw, "UTF-8") } catch (_: Exception) { raw }
        return normalize(decoded)
    }

    /** 64-bit FNV-1a over the UTF-8 bytes of an already normalized handle. */
    fun hash(normalized: String): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (b in normalized.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xff)
            h *= 0x100000001b3L
        }
        return h
    }
}

/**
 * Default "AI words in titles" (strictest level only). Deliberately no bare "ai", "sora" (Kingdom Hearts) or
 * "suno" (Hindi "listen"), which would hide ordinary videos.
 */
object SlopTerms {
    val DEFAULT = listOf(
        "#ai", "#aiart", "#aigenerated", "#aivideo", "#aimusic", "#aicover", "#aianimation",
        "ai generated", "ai-generated", "made with ai", "ai cover", "ai song", "ai music", "ai voice",
        "ai animation", "ai art", "sora ai", "sora 2", "veo 3", "veo3", "midjourney", "suno ai", "udio", "kling ai",
    ).joinToString("\n")
}

/** Fixed-capacity, access-ordered map (least recently used entry dropped first). Not thread-safe on its own. */
class LruMap<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > capacity
}
