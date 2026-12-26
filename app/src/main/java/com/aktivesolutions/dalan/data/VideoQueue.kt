package com.aktivesolutions.dalan.data

import org.json.JSONArray
import org.json.JSONObject

/** One video waiting in the queue: just enough to show its row and open it. */
data class QueuedVideo(val id: String, val title: String, val author: String, val durationMs: Long)

/** The videos to play next, in order. A video is in it at most once: adding it again moves it. Pure Kotlin, not thread-safe. */
class VideoQueue(private val max: Int = 500) {
    private val list = ArrayList<QueuedVideo>()
    val items: List<QueuedVideo> get() = list.toList()
    val size: Int get() = list.size
    val first: QueuedVideo? get() = list.firstOrNull()

    fun find(id: String): QueuedVideo? = list.firstOrNull { it.id == id }

    /**
     * Adds [videos] at the front ([next]) or at the end, in the order given. What doesn't fit is left out.
     * @return how many of them are in the queue now
     */
    fun add(videos: List<QueuedVideo>, next: Boolean): Int {
        val fresh = videos.distinctBy { it.id }
        val ids = fresh.mapTo(HashSet()) { it.id }
        list.removeAll { it.id in ids }
        val fit = fresh.take((max - list.size).coerceAtLeast(0))
        list.addAll(if (next) 0 else list.size, fit)
        return fit.size
    }

    fun remove(id: String): Boolean = list.removeAll { it.id == id }

    /** Puts the videos in the order of [ids]. Videos that aren't in [ids] (added meanwhile) go last; unknown ids are ignored. */
    fun reorder(ids: List<String>) {
        val rank = ids.withIndex().associate { it.value to it.index }
        list.sortBy { rank[it.id] ?: Int.MAX_VALUE } // stable
    }

    fun clear() = list.clear()

    fun serialize(): String = JSONArray().also { a ->
        for (v in list) a.put(JSONObject().put("id", v.id).put("title", v.title).put("author", v.author).put("ms", v.durationMs))
    }.toString()

    fun restore(s: String?) {
        list.clear()
        val a = try { JSONArray(s ?: return) } catch (_: Exception) { return }
        val saved = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .map { QueuedVideo(it.optString("id"), it.optString("title"), it.optString("author"), it.optLong("ms")) }
        add(saved.filter { it.id.isNotEmpty() }, next = false)
    }
}
