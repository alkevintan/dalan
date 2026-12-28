package com.aktivesolutions.dalan.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.R as MR
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.Repo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/** The long-press menu on a video card, shared by the feeds and the player's related list. */
object FilterUi {
    /**
     * @param onChanged called after a filter was added, so the caller can re-filter what it shows
     * @param onRemoved called when the item should disappear from the list for this session ("Not interested")
     */
    fun showItemMenu(
        context: Context,
        item: MediaItem,
        onChanged: () -> Unit,
        onRemoved: (MediaItem) -> Unit,
        filtersApply: Boolean = true, // false on screens that never filter (History): offering "hide" there would do nothing visible
        viewChannel: Boolean = true, // false on the channel's own page
    ) {
        val icons = ArrayList<Int>()
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        val channelId = item.channelId?.takeUnless { it.startsWith("VL") } // VL...: a playlist's page, not a channel
        if (PlayQueue.accepts(item)) {
            icons.add(R.drawable.ic_queue_next); labels.add(context.getString(R.string.queue_play_next))
            actions.add { queued(context, PlayQueue.add(listOf(item), next = true) > 0) }
            icons.add(R.drawable.ic_queue); labels.add(context.getString(R.string.queue_add))
            actions.add { queued(context, PlayQueue.add(listOf(item), next = false) > 0) }
            if (Repo.isSignedIn()) {
                icons.add(R.drawable.ic_playlist_add); labels.add(context.getString(R.string.playlist_save_menu))
                actions.add { PlaylistUi.save(context, item.videoId) }
            }
        }
        if (viewChannel && Nav.hasChannel(item)) {
            icons.add(R.drawable.ic_person); labels.add(context.getString(R.string.view_channel))
            actions.add { Nav.openChannelOf(context, item) }
        }
        ShareUi.link(item)?.let { link ->
            icons.add(R.drawable.ic_share); labels.add(context.getString(R.string.share))
            actions.add { ShareUi.send(context, link, item.title) }
        }
        if (filtersApply && !channelId.isNullOrEmpty()) {
            val author = item.author?.takeIf { it.isNotBlank() } ?: item.title.orEmpty()
            icons.add(R.drawable.ic_block); labels.add(context.getString(R.string.filter_hide_channel, author))
            actions.add {
                val rule = Filters.blockChannel(channelId, author)
                val msg = if (Filters.enabled) R.string.filter_channel_hidden else R.string.filter_channel_hidden_paused
                Toast.makeText(context, context.getString(msg, rule), Toast.LENGTH_SHORT).show()
                onChanged()
            }
        }
        if (filtersApply && AiSlop.enabled && !channelId.isNullOrEmpty()) {
            val author = item.author?.takeIf { it.isNotBlank() } ?: channelId
            if (AiSlop.isListedChannel(item) && !AiSlop.isAllowed(channelId)) {
                // Shown where listed channels stay visible (a channel page): the community list can be wrong.
                icons.add(R.drawable.ic_check); labels.add(context.getString(R.string.slop_allow, author))
                actions.add {
                    AiSlop.allow(channelId, author)
                    Toast.makeText(context, context.getString(R.string.slop_allowed, author), Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            } else {
                icons.add(R.drawable.ic_smart_toy); labels.add(context.getString(R.string.slop_report, author))
                actions.add {
                    AiSlop.report(channelId, author)
                    Toast.makeText(context, context.getString(R.string.slop_reported, author), Toast.LENGTH_SHORT).show()
                    onChanged()
                }
            }
        }
        if (filtersApply) {
            icons.add(R.drawable.ic_filter); labels.add(context.getString(R.string.filter_hide_like))
            // Commas would split the title into separate (far too broad) terms.
            actions.add { FilterEditDialog.show(context, null, item.title.orEmpty().replace(',', ' '), onChanged) }
        }
        if (Repo.isSignedIn()) {
            fun feedback(kind: Repo.Feedback, icon: Int, label: Int) {
                icons.add(icon); labels.add(context.getString(label))
                actions.add {
                    onRemoved(item)
                    val app = context.applicationContext
                    Repo.sendFeedback(kind, item).subscribe({ }, { Toast.makeText(app, R.string.feedback_failed, Toast.LENGTH_SHORT).show() })
                }
            }
            if (!filtersApply) {
                // In History the card's feedback token takes the video out of the watch history.
                if (!item.feedbackToken.isNullOrEmpty()) feedback(Repo.Feedback.NOT_INTERESTED, R.drawable.ic_delete, R.string.history_remove)
            } else {
                if (Repo.canSend(Repo.Feedback.NOT_INTERESTED, item)) feedback(Repo.Feedback.NOT_INTERESTED, R.drawable.ic_thumb_down, R.string.filter_not_interested)
                if (Repo.canSend(Repo.Feedback.NOT_THIS_CHANNEL, item)) feedback(Repo.Feedback.NOT_THIS_CHANNEL, R.drawable.ic_person_off, R.string.feedback_not_channel)
            }
        }
        if (labels.isEmpty()) return
        lateinit var dialog: android.app.Dialog
        val menu = column(context)
        // What the menu is about: thumbnail, title and channel.
        val head = row(context)
        head.setPadding(dp(context, 24), 0, dp(context, 24), dp(context, 16))
        val thumbW = dp(context, 112)
        val thumb = ThumbView(context).apply { cornerDp = 8; circle = item.type == MediaItem.TYPE_CHANNEL }
        head.addView(thumb, LinearLayout.LayoutParams(thumbW, WRAP))
        ImageLoader.load(thumb, item.cardImageUrl, thumbW, thumbW * 9 / 16)
        val texts = column(context)
        texts.addView(text(context, 16f, medium = true).apply { text = item.title.orEmpty(); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        item.author?.takeIf { it.isNotBlank() }?.let { a -> texts.addView(text(context, 14f, context.themeColor(R.attr.dalanTextSecondary)).apply { text = a; oneLine() }) }
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(context, 16) })
        menu.addView(head)
        menu.addView(View(context).apply { setBackgroundColor(context.themeColor(MR.attr.colorOutlineVariant)) }, LinearLayout.LayoutParams(MATCH, dp(context, 1)).apply { bottomMargin = dp(context, 8) })
        for (i in labels.indices) menu.addView(menuRow(context, icons[i], labels[i]) { dialog.dismiss(); actions[i]() })
        if (Sheets.useSheet(context)) dialog = Sheets.bottomSheet(context, menu).also { it.show() }
        else {
            menu.setPadding(0, dp(context, 24), 0, dp(context, 16))
            dialog = MaterialAlertDialogBuilder(context).setView(android.widget.ScrollView(context).apply { addView(menu) }).showSized(440)
        }
    }

    private fun queued(context: Context, ok: Boolean) =
        Toast.makeText(context, if (ok) R.string.queue_added else R.string.queue_full, Toast.LENGTH_SHORT).show()
}
