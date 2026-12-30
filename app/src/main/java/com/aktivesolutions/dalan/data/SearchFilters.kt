package com.aktivesolutions.dalan.data

import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions as O

/** What a search is narrowed down to. Each field holds flags of the library's SearchOptions; 0 is "any". */
data class SearchFilters(val date: Int = 0, val length: Int = 0, val type: Int = 0, val features: Int = 0, val sort: Int = 0) {
    /** Channels and playlists have no date, length or features to filter by. */
    val onlyVideos get() = type == 0 || type == O.TYPE_VIDEO

    /** For the request. */
    val options: Int get() = if (onlyVideos) date or length or type or features or sort else type or sort

    /** The number of filters in use. */
    val count: Int get() = Integer.bitCount(options)

    fun save() = intArrayOf(date, length, type, features, sort)

    companion object {
        fun restore(v: IntArray?) = if (v?.size == 5) SearchFilters(v[0], v[1], v[2], v[3], v[4]) else SearchFilters()
    }
}
