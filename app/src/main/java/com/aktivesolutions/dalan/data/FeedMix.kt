package com.aktivesolutions.dalan.data

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/** Makes one feed of the titled rows that YouTube sends for Home. */
object FeedMix {
    /** So many rows take turns: a long one can't fill the top, and the first ones, which suit the user best, stay there. */
    private const val TURNS = 4

    /**
     * The videos of all rows, each once. What comes from a page stays in front of what later pages bring, so a feed that
     * grows never changes above the end.
     * @param pages the rows, by the page they came with
     */
    fun mix(pages: List<List<MediaGroup>>): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        val seen = HashSet<String>()
        for (page in pages) for (rows in page.chunked(TURNS)) {
            val lists = rows.map { it.mediaItems.orEmpty() }
            for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) for (l in lists) {
                val item = l.getOrNull(i) ?: continue
                val key = key(item)
                if (key == null || seen.add(key)) out.add(item)
            }
        }
        return out
    }

    /** The same for two cards of the same video, playlist or channel. Null if the card doesn't say what it is. */
    fun key(item: MediaItem): String? {
        val id = when (item.type) {
            MediaItem.TYPE_CHANNEL -> item.channelId
            MediaItem.TYPE_PLAYLIST -> item.playlistId ?: item.videoId // YouTube describes some by their first video
            else -> item.videoId ?: item.playlistId ?: item.channelId
        }
        return if (id.isNullOrEmpty()) null else "${item.type} $id"
    }
}
