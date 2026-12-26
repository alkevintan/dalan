package com.aktivesolutions.dalan.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.util.ShareLinks
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

object ShareUi {
    /** Null when there is nothing public to share. */
    fun link(item: MediaItem): String? = when (item.type) {
        MediaItem.TYPE_CHANNEL -> ShareLinks.channel(item.channelId)
        MediaItem.TYPE_PLAYLIST -> ShareLinks.playlist(item.playlistId) ?: ShareLinks.playlist(item.channelId)
        else -> ShareLinks.video(item.videoId)
    }

    /** Hands [link] to the app the user picks. */
    fun send(c: Context, link: String, title: String?) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        if (!title.isNullOrBlank()) send.putExtra(Intent.EXTRA_SUBJECT, title)
        val chooser = Intent.createChooser(send, c.getString(R.string.share))
        // Dalan opens shared links itself: no use in the list.
        if (Build.VERSION.SDK_INT >= 24) chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(c, PlayerActivity::class.java)))
        c.startActivity(chooser)
    }
}
