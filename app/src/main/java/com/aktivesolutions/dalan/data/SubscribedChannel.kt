package com.aktivesolutions.dalan.data

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/**
 * A channel from the list of subscriptions. The library gives these cards a group's type instead of a channel's. YouTube sends them
 * without a channel id, only with a key that loads the channel's videos (see [Repo.subscribedChannel]).
 */
class SubscribedChannel private constructor(item: MediaItem) : MediaItem by item {
    override fun getType() = MediaItem.TYPE_CHANNEL

    private class Group(group: MediaGroup, private val channels: List<MediaItem>) : MediaGroup by group {
        override fun getMediaItems() = channels
    }

    companion object {
        /** [group] with its channels as cards that open; anything that leads nowhere is left out. */
        fun group(group: MediaGroup): MediaGroup = Group(group, group.mediaItems.orEmpty().filterNotNull()
            .filter { !it.channelId.isNullOrEmpty() || !it.reloadPageKey.isNullOrEmpty() }.map { SubscribedChannel(it) })
    }
}
