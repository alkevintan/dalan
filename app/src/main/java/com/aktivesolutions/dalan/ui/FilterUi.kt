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
    ) {
        val icons = ArrayList<Int>()
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        val channelId = item.channelId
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
        val token = item.feedbackToken
        if (!token.isNullOrEmpty() && Repo.isSignedIn()) {
            icons.add(R.drawable.ic_thumb_down); labels.add(context.getString(R.string.filter_not_interested))
            actions.add { Repo.notInterested(token); onRemoved(item) }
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
}
