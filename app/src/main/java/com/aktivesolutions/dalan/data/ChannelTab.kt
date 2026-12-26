package com.aktivesolutions.dalan.data

import com.aktivesolutions.dalan.R
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/** The tabs of a channel page that Dalan shows, in their order. [key] is YouTube's own name for the tab. */
enum class ChannelTab(val key: String, val label: Int, val hasPlaylists: Boolean = false) {
    VIDEOS("videos", R.string.tab_videos),
    SHORTS("shorts", R.string.tab_shorts),
    LIVE("streams", R.string.tab_live),
    PLAYLISTS("playlists", R.string.tab_playlists, true),
    RELEASES("releases", R.string.tab_releases, true),
    PODCASTS("podcasts", R.string.tab_podcasts, true),
}

/**
 * A card from a tab that only holds playlists. YouTube describes it by the playlist's first video, and a podcast even as a video, so
 * opening the card as it is would play that video. This is the playlist itself, with its page.
 */
class PlaylistCard private constructor(item: MediaItem, private val id: String) : MediaItem by item {
    override fun getType() = MediaItem.TYPE_PLAYLIST
    override fun getVideoId(): String? = null
    override fun getPlaylistId() = id
    override fun getChannelId() = "VL$id"

    companion object {
        fun of(item: MediaItem): MediaItem = item.playlistId?.takeIf { it.isNotEmpty() }?.let { PlaylistCard(item, it) } ?: item
    }
}
