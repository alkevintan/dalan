package com.aktivesolutions.dalan.data

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/** SharedPreferences-backed [ResumePositions] (videoId -> positionMs, LRU). */
class ResumeStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("resume", Context.MODE_PRIVATE)
    private val positions = ResumePositions.parse(prefs.getString(KEY, null))
    private val savedNow = HashSet<String>() // since the app was started

    /** Goes up with every change, so lists can tell that their progress bars are out of date. */
    @Volatile var version = 0
        private set

    @Synchronized fun resumeFor(videoId: String): Long = positions.resumeFor(videoId)

    @Synchronized fun save(videoId: String, positionMs: Long, durationMs: Long) {
        positions.put(videoId, positionMs, durationMs)
        savedNow.add(videoId)
        version++
        prefs.edit().putString(KEY, positions.serialize()).apply()
    }

    /** How much of a video has been watched, 0 to 1. 0: nothing, or not a video with an end. */
    @Synchronized fun watched(item: MediaItem): Float {
        val id = item.videoId
        if (id.isNullOrEmpty() || item.isLive || item.type == MediaItem.TYPE_CHANNEL || item.type == MediaItem.TYPE_PLAYLIST) return 0f
        val here = positions.watched(id)
        // YouTube knows about the other devices, but a list loaded before the video was played here doesn't know about that.
        val there = item.percentWatched.takeIf { it > 0 }?.let { it.coerceAtMost(100) / 100f }
        return if (id in savedNow && here != null) here else maxOf(here ?: 0f, there ?: 0f)
    }

    @Synchronized fun watched(videoId: String): Float = positions.watched(videoId) ?: 0f

    companion object {
        private const val KEY = "positions"
        private var instance: ResumeStore? = null

        @Synchronized fun get(context: Context) = instance ?: ResumeStore(context).also { instance = it }

        /** Tests only: reads the preferences again, as after a restart. */
        @Synchronized internal fun forget() { instance = null }
    }
}
