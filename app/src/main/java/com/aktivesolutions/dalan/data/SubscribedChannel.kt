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
        /** [group] with its channels as cards that open, each once; anything that leads nowhere is left out. */
        fun group(group: MediaGroup): MediaGroup {
            val seen = HashSet<Any>()
            return Group(group, group.mediaItems.orEmpty().filterNotNull()
                .filter { !it.channelId.isNullOrEmpty() || !it.reloadPageKey.isNullOrEmpty() }
                // The first of each stays: the list starts with the channels that have new videos.
                .filter { c -> marks(c).map { seen.add(it) }.all { it } }.map { SubscribedChannel(it) })
        }

        /**
         * What tells a channel from the others; one in common makes two cards the same channel. The keys of a channel listed twice may
         * differ, so its name and picture count too. Not the name alone: different channels can share one.
         */
        private fun marks(c: MediaItem): List<Any> = listOfNotNull(
            c.channelId?.takeIf { it.isNotEmpty() }?.let { "id" to it },
            c.reloadPageKey?.takeIf { it.isNotEmpty() }?.let { "key" to it },
            c.cardImageUrl?.substringBefore('=')?.takeIf { it.isNotEmpty() }?.let { Triple("name and picture", c.title, it) }, // after the = is only the size
        )
    }
}
