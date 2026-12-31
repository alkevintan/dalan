package com.aktivesolutions.dalan.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.QueuedVideo
import com.aktivesolutions.dalan.data.ResumeStore
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import java.util.Locale

internal fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/** Holder for item_card.xml and item_row.xml, which use the same ids. */
class CardHolder(v: View) : RecyclerView.ViewHolder(v) {
    val thumbBox: View = v.findViewById(R.id.thumb_box)
    val thumb: ThumbView = v.findViewById(R.id.thumb)
    val badge: TextView = v.findViewById(R.id.badge)
    val texts: LinearLayout = v.findViewById(R.id.texts)
    val title: TextView = v.findViewById(R.id.title)
    val subtitle: TextView = v.findViewById(R.id.subtitle)

    /** @param thumbW width the thumbnail is shown at, in pixels: the size it is decoded to */
    fun bind(item: MediaItem, thumbW: Int, progress: Boolean = true) {
        val c = itemView.context
        val isChannel = item.type == MediaItem.TYPE_CHANNEL
        title.text = item.title ?: ""
        subtitle.text = if (isChannel && item.hasNewContent()) c.getString(R.string.channel_new_videos)
            else item.secondTitle?.toString().takeUnless { it.isNullOrBlank() } ?: item.author ?: ""
        subtitle.visibility = if (row && isChannel && subtitle.text.isEmpty()) View.GONE else View.VISIBLE // the name alone is centred
        val label = when {
            item.isLive -> c.getString(R.string.live_badge)
            !item.badgeText.isNullOrBlank() -> item.badgeText
            else -> formatDuration(item.durationMs)
        }
        badge.text = label
        badge.visibility = if (label.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (item.isLive != badgeLive) {
            badgeLive = item.isLive
            badge.setBackgroundResource(if (item.isLive) R.drawable.badge_live_bg else R.drawable.badge_bg)
            val icon = if (item.isLive) c.glyph(R.drawable.ic_nav_live_off, Color.WHITE).apply { setBounds(0, 0, dp(c, 14), dp(c, 14)) } else null
            badge.setCompoundDrawablesRelative(icon, null, null, null)
        }
        thumb.circle = isChannel
        bindWatched(item, progress)
        if (row) texts.layoutParams = (texts.layoutParams as LinearLayout.LayoutParams).apply { gravity = if (isChannel) Gravity.CENTER_VERTICAL else Gravity.TOP }
        ImageLoader.load(thumb, item.cardImageUrl, thumbW, (thumbW * thumb.ratio).toInt())
    }

    fun bind(v: QueuedVideo, thumbW: Int) {
        title.text = v.title
        subtitle.text = v.author
        badge.text = formatDuration(v.durationMs)
        badge.setBackgroundResource(R.drawable.badge_bg)
        badge.visibility = if (badge.text.isEmpty()) View.GONE else View.VISIBLE
        showWatched(ResumeStore.get(itemView.context).watched(v.id))
        ImageLoader.load(thumb, videoThumbUrl(v.id), thumbW, thumbW * 9 / 16)
    }

    fun bindWatched(item: MediaItem, progress: Boolean) = showWatched(if (progress) ResumeStore.get(itemView.context).watched(item) else 0f)

    private fun showWatched(part: Float) {
        val c = itemView.context
        thumb.watched = part
        thumb.contentDescription = if (part > 0) c.getString(R.string.percent_watched, (part * 100).toInt().coerceAtLeast(1)) else null
        val m = dp(c, if (part > 0) 6 + ThumbView.BAR_DP else 6)
        val lp = badge.layoutParams as ViewGroup.MarginLayoutParams
        if (lp.bottomMargin != m) { lp.bottomMargin = m; badge.layoutParams = lp }
    }

    private val row = (v as LinearLayout).orientation == LinearLayout.HORIZONTAL
    private var badgeLive: Boolean? = null
}

internal fun videoThumbUrl(videoId: String) = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

/** Inflates a list row ([thumbDp] wide thumbnail, text next to it). */
internal fun rowHolder(parent: ViewGroup, thumbDp: Int, cornerDp: Int): CardHolder {
    val c = parent.context
    val h = CardHolder(LayoutInflater.from(c).inflate(R.layout.item_row, parent, false))
    h.thumbBox.layoutParams = h.thumbBox.layoutParams.apply { width = dp(c, thumbDp) }
    h.thumb.cornerDp = cornerDp
    h.itemView.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
    return h
}

private const val ROW_THUMB_DP = 160

/** A card for a grid cell, or a list row. */
internal fun cardHolder(parent: ViewGroup, listRow: Boolean): CardHolder =
    if (listRow) rowHolder(parent, ROW_THUMB_DP, 12)
    else CardHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_card, parent, false)).apply { itemView.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }

/** Fills a card made by [cardHolder]. */
internal fun CardHolder.bindCard(item: MediaItem, listRow: Boolean, cellWidthPx: Int, progress: Boolean, onClick: (MediaItem) -> Unit, onLongClick: ((MediaItem) -> Unit)?) {
    bind(item, if (listRow) dp(itemView.context, ROW_THUMB_DP) else cellWidthPx, progress)
    onTap(item, onClick, onLongClick)
}

private fun CardHolder.onTap(item: MediaItem, onClick: (MediaItem) -> Unit, onLongClick: ((MediaItem) -> Unit)?) {
    itemView.setOnClickListener { onClick(item) }
    if (onLongClick != null) itemView.setOnLongClickListener { onLongClick(item); true } else itemView.setOnLongClickListener(null)
}

/** Cards for videos / channels / playlists in a grid, or as a list while [listRows] is on. */
class CardAdapter(
    private val onClick: (MediaItem) -> Unit,
    private val onLongClick: ((MediaItem) -> Unit)? = null,
) : RecyclerView.Adapter<CardHolder>() {

    /** Phones show flat feeds as a list. */
    var listRows = false
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    /** A list of channels: rows with a small round picture. */
    var channelRows = false
        set(v) { if (field != v) { field = v; notifyDataSetChanged() } }

    /** False for playlists: YouTube describes some as their first video, which isn't what has been watched. */
    var progress = true

    /** Width of a grid cell's thumbnail in pixels. */
    var cellWidthPx = 256

    private val items = ArrayList<MediaItem>()

    fun setItems(newItems: List<MediaItem>) {
        items.clear(); items.addAll(newItems); notifyDataSetChanged()
    }

    /**
     * Replaces the content; when [newItems] merely extends the current list (every current item is still there, same
     * order; the usual partial-feed update)
     * only the new tail is inserted so the list does not jump.
     */
    fun update(newItems: List<MediaItem>) {
        val n = items.size
        if (n > 0 && newItems.size >= n && (0 until n).all { newItems[it] === items[it] }) {
            append(newItems.subList(n, newItems.size))
        } else setItems(newItems)
    }

    fun append(more: List<MediaItem>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    override fun getItemCount() = items.size

    override fun getItemViewType(position: Int) = if (channelRows) 2 else if (listRows) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
        if (viewType == 2) return rowHolder(parent, CHANNEL_THUMB_DP, 12).apply { thumb.ratio = 1f }
        return cardHolder(parent, viewType == 1)
    }

    override fun onBindViewHolder(h: CardHolder, position: Int) {
        val item = items[position]
        if (!channelRows) { h.bindCard(item, listRows, cellWidthPx, progress, onClick, onLongClick); return }
        h.bind(item, dp(h.itemView.context, CHANNEL_THUMB_DP), progress)
        h.onTap(item, onClick, onLongClick)
    }

    override fun onBindViewHolder(h: CardHolder, position: Int, payloads: List<Any>) {
        if (payloads.isEmpty()) onBindViewHolder(h, position) else h.bindWatched(items[position], progress)
    }

    /** Only the bars on the thumbnails: keeps the cards, their pictures and the focus. */
    fun refreshProgress() = notifyItemRangeChanged(0, items.size, PROGRESS)

    override fun onViewRecycled(h: CardHolder) { ImageLoader.cancel(h.thumb) }

    private companion object { val PROGRESS = Any(); const val CHANNEL_THUMB_DP = 56 }
}

internal fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density + 0.5f).toInt()
