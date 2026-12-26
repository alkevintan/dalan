package com.aktivesolutions.dalan.util

/** Public YouTube links. Null for anything that isn't a public id: private lists (Watch later, Liked), mixes and playlists kept on the device. */
object ShareLinks {
    private val VIDEO = Regex("[A-Za-z0-9_-]{11}")
    private val CHANNEL = Regex("UC[A-Za-z0-9_-]{22}")
    /** User playlists, a channel's uploads, albums and YouTube Music's curated lists. */
    private val PLAYLIST = Regex("(PL|UU|OLAK5uy_|RDCLAK5uy_)[A-Za-z0-9_-]{10,}")

    fun video(id: String?, startSeconds: Int = 0): String? =
        id?.takeIf { VIDEO.matches(it) }?.let { "https://youtu.be/$it" + if (startSeconds > 0) "?t=$startSeconds" else "" }

    fun channel(id: String?): String? = id?.takeIf { CHANNEL.matches(it) }?.let { "https://www.youtube.com/channel/$it" }

    /** [id] can be the playlist's id or its page's (VL...). */
    fun playlist(id: String?): String? = id?.removePrefix("VL")?.takeIf { PLAYLIST.matches(it) }?.let { "https://www.youtube.com/playlist?list=$it" }
}
