package com.aktivesolutions.dalan.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.player.MixQueue
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

object Nav {
    fun open(context: Context, item: MediaItem) {
        when (item.type) {
            MediaItem.TYPE_CHANNEL -> {
                val i = Intent(context, ChannelActivity::class.java)
                    .putExtra(ChannelActivity.EXTRA_CHANNEL_ID, item.channelId)
                    .putExtra(ChannelActivity.EXTRA_NAME, item.title)
                    .putExtra(ChannelActivity.EXTRA_AVATAR, item.cardImageUrl)
                if (item.channelId.isNullOrEmpty()) i.putExtra(ChannelActivity.EXTRA_RELOAD_KEY, item.reloadPageKey) // a subscription
                context.startActivity(i)
            }
            MediaItem.TYPE_PLAYLIST -> {
                // One of the user's playlists can come with a first video too, but it has a page.
                val hasPage = item.playlistId?.startsWith("RD") != true && (item.channelId?.startsWith("VL") == true || item.reloadPageKey != null)
                // A mix has no page to browse (YouTube answers 400): it opens in the player, which fetches its list.
                val first = item.videoId?.takeIf { it.isNotEmpty() } ?: MixQueue.seedVideoId(item.playlistId)
                if (first != null && !hasPage) { openVideo(context, first, item.title, item.author, item.playlistId); return }
                openPlaylistPage(context, item)
            }
            else -> {
                val id = item.videoId
                if (id.isNullOrEmpty() && !item.playlistId.isNullOrEmpty()) openPlaylistPage(context, item) // a playlist kept on this device
                else if (id.isNullOrEmpty()) {
                    Toast.makeText(context, R.string.unsupported_item, Toast.LENGTH_SHORT).show()
                } else {
                    openVideo(context, id, item.title, item.author)
                }
            }
        }
    }

    /** Whether [item] is a video whose channel can be opened. */
    fun hasChannel(item: MediaItem) = item.type != MediaItem.TYPE_CHANNEL && item.type != MediaItem.TYPE_PLAYLIST &&
        (item.uploader() != null || !item.videoId.isNullOrEmpty())

    /** Opens the channel of a video. Search results and related videos come without its id: the page then looks it up. */
    fun openChannelOf(context: Context, item: MediaItem) {
        val id = item.uploader()
        // "Name • 84K views • 4 days ago". The author can be "Name • @handle", but also a badge like "4K".
        val name = sequenceOf(item.secondTitle?.toString(), item.author).firstOrNull { !it.isNullOrBlank() }?.substringBefore(" • ")
        val i = Intent(context, ChannelActivity::class.java).putExtra(ChannelActivity.EXTRA_NAME, name)
        if (id != null) i.putExtra(ChannelActivity.EXTRA_CHANNEL_ID, id) else i.putExtra(ChannelActivity.EXTRA_VIDEO_ID, item.videoId)
        context.startActivity(i)
    }

    private fun MediaItem.uploader() = channelId?.takeIf { it.startsWith("UC") }

    private fun openPlaylistPage(context: Context, item: MediaItem) {
        Repo.pendingItem = item
        context.startActivity(
            Intent(context, ChannelActivity::class.java)
                .putExtra(ChannelActivity.EXTRA_NAME, item.title)
                .putExtra(ChannelActivity.EXTRA_PLAYLIST, true)
                .putExtra(ChannelActivity.EXTRA_SHARE_LINK, ShareUi.link(item))
        )
    }

    /**
     * [title] and [author] come from the tapped card, so the player can show them before the video has loaded.
     * [mixId]: playlist id of the mix the video is played from.
     */
    fun openVideo(context: Context, videoId: String, title: String? = null, author: String? = null, mixId: String? = null) {
        context.startActivity(
            Intent(context, PlayerActivity::class.java)
                // Reuse the running player (singleTop) instead of stacking a second one on the same service.
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(PlayerActivity.EXTRA_VIDEO_ID, videoId)
                .putExtra(PlayerActivity.EXTRA_TITLE, title)
                .putExtra(PlayerActivity.EXTRA_AUTHOR, author)
                .putExtra(PlayerActivity.EXTRA_MIX_ID, mixId)
        )
    }
}
