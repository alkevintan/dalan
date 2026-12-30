package com.aktivesolutions.dalan.player

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/**
 * The mix (or watch playlist) being played. YouTube makes up a mix's list again for every request, so its own "next"
 * soon circles back to the same few songs: remember what has played and take the first one that hasn't.
 */
class MixQueue {
    /** The mix's playlist id, or null when a plain video is playing. */
    var id: String? = null
        private set
    private val played = HashSet<String>()

    /** [videoId] was opened as part of [mixId] (null: not part of a mix). */
    fun onOpened(videoId: String, mixId: String?) {
        if (mixId != id) played.clear()
        id = mixId
        if (mixId != null) played.add(videoId)
    }

    /** The next song of the mix among [suggestions], or null when there is no mix or nothing new in it. */
    fun next(suggestions: List<MediaItem>, isSkipped: (MediaItem) -> Boolean): String? {
        val mix = id ?: return null
        return suggestions.firstOrNull { it.playlistId == mix && !it.videoId.isNullOrEmpty() && it.videoId !in played && !isSkipped(it) }?.videoId
    }

    companion object {
        private val VIDEO_MIX = Regex("^RD(?:MM|AMVM)?([A-Za-z0-9_-]{11})$")

        /** The video a mix starts from, when its id names one (RD + video id), else null. */
        fun seedVideoId(playlistId: String?): String? = playlistId?.let { VIDEO_MIX.find(it)?.groupValues?.get(1) }
    }
}
