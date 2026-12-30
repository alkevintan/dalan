package com.aktivesolutions.dalan.util

/** A YouTube video reference extracted from a URL or shared text. */
data class ParsedVideo(val videoId: String, val startSeconds: Int = 0)

/** What a YouTube link leads to. */
sealed class YouTubeLink {
    data class Video(val video: ParsedVideo) : YouTubeLink()
    data class Channel(val id: String) : YouTubeLink()
    /** A channel's address without its id: [path] is "@handle", "c/name" or "user/name". */
    data class NamedChannel(val path: String) : YouTubeLink() {
        val name get() = path.substringAfter('/')
        val url get() = "https://www.youtube.com/$path"
    }
    data class Playlist(val id: String) : YouTubeLink()
}

/** Pure-Kotlin YouTube URL parser (no android.net.Uri, so it is unit-testable on the JVM). */
object VideoUrlParser {
    private val ID = Regex("^[A-Za-z0-9_-]{11}$")
    private val CHANNEL = Regex("^UC[A-Za-z0-9_-]{22}$")
    private val LIST = Regex("^[A-Za-z0-9_-]{2,}$")
    private val URL_IN_TEXT = Regex("""(?i)(?<![a-z0-9.-])(?:https?://)?(?:[a-z0-9-]+\.)*(?:youtube\.com|youtu\.be)/[^\s<>"']*""")
    private val HOST_PATH = Regex("""(?i)^(?:https?://)?([^/?#\s]+)(/[^?#\s]*)?(?:\?([^#\s]*))?(?:#(\S*))?$""")
    private val TIME_HMS = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s?)?$""", RegexOption.IGNORE_CASE)

    /** Parses a single URL. Returns null if it isn't a recognised YouTube video URL. */
    fun parse(url: String?): ParsedVideo? = (parseLink(url) as? YouTubeLink.Video)?.video

    /** Parses a link to a video, channel or playlist. A video that is opened from a playlist is a video. */
    fun parseLink(url: String?): YouTubeLink? {
        if (url.isNullOrBlank()) return null
        val m = HOST_PATH.matchEntire(url.trim()) ?: return null
        val host = m.groupValues[1].lowercase().substringBefore(':')
        val path = m.groupValues[2]
        val query = parseQuery(m.groupValues[3])
        val fragment = parseQuery(m.groupValues[4])

        val id: String? = when {
            host == "youtu.be" -> path.trim('/').substringBefore('/')
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") -> {
                val segs = path.split('/').filter { it.isNotEmpty() }
                page(segs, query["list"])?.let { return it }
                when {
                    segs.isEmpty() -> null
                    segs[0] == "watch" -> query["v"]
                    segs[0] in setOf("shorts", "embed", "live", "v", "e") && segs.size >= 2 -> segs[1]
                    else -> null
                }
            }
            else -> null
        }
        if (id == null || !ID.matches(id)) return null
        val t = query["t"] ?: query["start"] ?: query["time_continue"] ?: fragment["t"]
        return YouTubeLink.Video(ParsedVideo(id, parseTimestamp(t)))
    }

    /** The channel or playlist a path leads to, if it is one of those. */
    private fun page(segs: List<String>, list: String?): YouTubeLink? {
        val first = segs.firstOrNull()?.let { if (it.startsWith("%40")) "@" + it.drop(3) else it } ?: return null
        val second = segs.getOrNull(1)
        return when {
            first == "playlist" -> list?.takeIf { LIST.matches(it) }?.let { YouTubeLink.Playlist(it) }
            first == "channel" -> second?.takeIf { CHANNEL.matches(it) }?.let { YouTubeLink.Channel(it) }
            first.startsWith("@") && first.length > 1 -> YouTubeLink.NamedChannel(first)
            (first == "c" || first == "user") && second != null -> YouTubeLink.NamedChannel("$first/$second")
            else -> null
        }
    }

    /** Finds the first YouTube link in free text (e.g. a share intent) that leads somewhere. */
    fun parseLinkFromText(text: String?): YouTubeLink? {
        if (text.isNullOrBlank()) return null
        parseLink(text)?.let { return it }
        for (match in URL_IN_TEXT.findAll(text)) {
            parseLink(match.value.trimEnd { !endsLink(it) })?.let { return it }
        }
        return null
    }

    /** Whether a link in a text can end with [c]. If not, it belongs to the sentence. A handle can have letters of any language. */
    private fun endsLink(c: Char) = c.isLetterOrDigit() || c in "/=%_-" ||
        c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.COMBINING_SPACING_MARK

    /** Accepts "90", "90s", "1m30s", "1h2m3s". Returns 0 for anything else. */
    fun parseTimestamp(t: String?): Int {
        if (t.isNullOrBlank()) return 0
        val m = TIME_HMS.matchEntire(t.trim()) ?: return 0
        if (m.groupValues.drop(1).all { it.isEmpty() }) return 0
        val h = m.groupValues[1].toLongOrNull() ?: 0
        val mi = m.groupValues[2].toLongOrNull() ?: 0
        val s = m.groupValues[3].toLongOrNull() ?: 0
        val total = h * 3600 + mi * 60 + s
        return if (total in 0..Int.MAX_VALUE) total.toInt() else 0
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        for (part in q.split('&')) {
            if (part.isEmpty()) continue
            val k = part.substringBefore('=')
            val v = part.substringAfter('=', "")
            if (k !in out) out[k] = v
        }
        return out
    }
}
