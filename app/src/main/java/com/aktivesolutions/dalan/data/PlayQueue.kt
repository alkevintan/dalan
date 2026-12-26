package com.aktivesolutions.dalan.data

import android.content.Context
import android.content.SharedPreferences
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The user's queue. It outlives the player and the process, and a video leaves it when it starts playing (from anywhere).
 * Main thread only.
 */
object PlayQueue {
    private const val KEY = "videos"
    private val queue = VideoQueue()
    private var prefs: SharedPreferences? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("queue", Context.MODE_PRIVATE).also { queue.restore(it.getString(KEY, null)) }
    }

    val items: List<QueuedVideo> get() = queue.items
    val size: Int get() = queue.size
    val first: QueuedVideo? get() = queue.first
    fun find(id: String): QueuedVideo? = queue.find(id)

    /** True for something that can be queued: a single video, not a channel or playlist. */
    fun accepts(item: MediaItem) = !item.videoId.isNullOrEmpty() && item.type != MediaItem.TYPE_CHANNEL && item.type != MediaItem.TYPE_PLAYLIST

    /** @return how many of [items] are in the queue now (less than asked for when it is full) */
    fun add(items: List<MediaItem>, next: Boolean): Int {
        val n = queue.add(items.filter { accepts(it) }.map {
            // Feeds often leave the author out and start the second line with it.
            val author = it.author?.takeIf { a -> a.isNotBlank() } ?: it.secondTitle?.toString().orEmpty()
            QueuedVideo(it.videoId, it.title.orEmpty(), author, if (it.isLive) 0 else it.durationMs.coerceAtLeast(0))
        }, next)
        changed()
        return n
    }

    fun remove(id: String) { if (queue.remove(id)) changed() }
    fun reorder(ids: List<String>) { queue.reorder(ids); changed() }
    fun clear() { if (queue.size > 0) { queue.clear(); changed() } }

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    private fun changed() {
        prefs?.edit()?.putString(KEY, queue.serialize())?.apply()
        for (l in listeners) l()
    }
}
