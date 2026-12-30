package com.aktivesolutions.dalan.data

/**
 * Pure LRU map of videoId -> (positionMs, durationMs), capped at [cap] entries.
 * Serialises to a compact string so it can live in a single SharedPreferences value.
 */
class ResumePositions(private val cap: Int = CAP) {
    data class Entry(val positionMs: Long, val durationMs: Long)

    private val map = LinkedHashMap<String, Entry>() // insertion order == recency (oldest first)

    val size: Int get() = map.size

    fun get(videoId: String): Entry? = map[videoId]

    /** Position to resume from, or 0 if nothing is stored or fewer than [minRemainingMs] remain. */
    fun resumeFor(videoId: String, minRemainingMs: Long = 30_000): Long {
        val e = map[videoId] ?: return 0
        if (e.durationMs > 0 && e.durationMs - e.positionMs < minRemainingMs) return 0
        return e.positionMs
    }

    /** How much of the video has been watched, 0 to 1. Null if that isn't known. */
    fun watched(videoId: String): Float? = map[videoId]?.takeIf { it.durationMs > 0 }?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }

    /** Stores a position, also of a finished video: [resumeFor] starts that over. At the very start there is nothing to keep. */
    fun put(videoId: String, positionMs: Long, durationMs: Long) {
        map.remove(videoId)
        if (positionMs < 5_000) return
        map[videoId] = Entry(positionMs, durationMs)
        while (map.size > cap) {
            val eldest = map.entries.iterator()
            eldest.next()
            eldest.remove()
        }
    }

    fun remove(videoId: String) { map.remove(videoId) }

    fun keysOldestFirst(): List<String> = map.keys.toList()

    fun serialize(): String = map.entries.joinToString(",") { "${it.key}:${it.value.positionMs}:${it.value.durationMs}" }

    companion object {
        const val CAP = 500

        fun parse(s: String?, cap: Int = CAP): ResumePositions {
            val r = ResumePositions(cap)
            if (s.isNullOrEmpty()) return r
            for (part in s.split(',')) {
                val f = part.split(':')
                if (f.size != 3) continue
                val p = f[1].toLongOrNull() ?: continue
                val d = f[2].toLongOrNull() ?: continue
                r.map[f[0]] = Entry(p, d)
                if (r.map.size > cap) {
                    val it = r.map.entries.iterator(); it.next(); it.remove()
                }
            }
            return r
        }
    }
}
