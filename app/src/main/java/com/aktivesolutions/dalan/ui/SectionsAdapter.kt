package com.aktivesolutions.dalan.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.google.android.material.button.MaterialButton
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import java.util.Collections
import java.util.IdentityHashMap

/** Groups of cards below each other, for a grid: a title, the first few cards, and a button that shows the rest. */
class SectionsAdapter(
    private val context: Context,
    private val onClick: (MediaItem) -> Unit,
    private val onLongClick: (MediaItem) -> Unit,
    /** All loaded videos of the group show, and the user wants more. */
    private val onMore: (MediaGroup) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** @param more YouTube has more videos for the group */
    class Section(val group: MediaGroup, val items: List<MediaItem>, val more: Boolean, val loading: Boolean)

    /** A title, a card ([item]) or a button below [cards] cards. */
    private class Entry(val kind: Int, val group: MediaGroup, val item: MediaItem? = null, val cards: Int = 0, val loading: Boolean = false) {
        fun same(o: Entry) = kind == o.kind && group === o.group && item === o.item && cards == o.cards && loading == o.loading
    }

    private var sections: List<Section> = emptyList()
    private var entries: List<Entry> = emptyList()
    private val open: MutableSet<MediaGroup> = Collections.newSetFromMap(IdentityHashMap()) // the user asked for more of these

    /** Set these with [setLayout]. */
    private var columns = 1
    private var cellWidthPx = 256

    fun setLayout(columns: Int, cellWidthPx: Int) {
        if (this.columns == columns && this.cellWidthPx == cellWidthPx) return
        this.columns = columns; this.cellWidthPx = cellWidthPx
        entries = build()
        notifyDataSetChanged()
    }

    fun update(s: List<Section>) { sections = s; refresh() }

    /** Another feed comes: its groups start closed. */
    fun closeAll() { open.clear() }

    fun isFullWidth(position: Int) = entries[position].kind != CARD

    /** Only what changed is replaced, so the list doesn't jump. */
    private fun refresh() {
        val old = entries
        val new = build()
        var top = 0
        while (top < old.size && top < new.size && old[top].same(new[top])) top++
        var end = 0
        while (end < old.size - top && end < new.size - top && old[old.size - 1 - end].same(new[new.size - 1 - end])) end++
        entries = new
        val gone = old.size - top - end
        val come = new.size - top - end
        // The first new card takes the place of the button that was tapped. As an insertion above it, it would be off screen when
        // the button is at the top.
        val changed = minOf(gone, come)
        if (changed > 0) notifyItemRangeChanged(top, changed)
        if (gone > changed) notifyItemRangeRemoved(top + changed, gone - changed)
        if (come > changed) notifyItemRangeInserted(top + changed, come - changed)
    }

    private fun build(): List<Entry> {
        val out = ArrayList<Entry>()
        val few = if (columns == 1) 4 else 2 * columns
        for (s in sections) {
            if (!s.group.title.isNullOrBlank()) out.add(Entry(TITLE, s.group))
            // No button for just a few more.
            val all = s.group in open || !s.more && s.items.size <= few + few / 2
            val shown = if (all) s.items else s.items.take(few)
            shown.mapTo(out) { Entry(CARD, s.group, it) }
            if (s.more || !all) out.add(Entry(MORE, s.group, cards = shown.size, loading = s.loading))
        }
        return out
    }

    private fun showMore(g: MediaGroup) {
        val s = sections.firstOrNull { it.group === g } ?: return
        val shown = entries.count { it.kind == CARD && it.group === g }
        open.add(g)
        if (shown < s.items.size) refresh() else onMore(g)
    }

    override fun getItemCount() = entries.size

    override fun getItemViewType(position: Int) = entries[position].kind.let { if (it == CARD && columns == 1) CARD_ROW else it }

    private class TitleHolder(val title: TextView) : RecyclerView.ViewHolder(title)
    private class MoreHolder(box: View, val button: MaterialButton) : RecyclerView.ViewHolder(box)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
        TITLE -> TitleHolder(text(context, 16f, medium = true).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        })
        MORE -> {
            val button = tonalButton(context, context.getString(R.string.show_more)) { }
            val box = FrameLayout(context)
            box.setPadding(0, dp(context, 4), 0, dp(context, 4))
            box.addView(button, FrameLayout.LayoutParams(WRAP, dp(context, 48), Gravity.CENTER_HORIZONTAL))
            box.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            MoreHolder(box, button)
        }
        else -> cardHolder(parent, viewType == CARD_ROW)
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val e = entries[position]
        when (h) {
            is TitleHolder -> {
                h.title.setPadding(dp(context, 8), dp(context, if (position == 0) 8 else 20), dp(context, 8), dp(context, 4))
                h.title.text = e.group.title
            }
            is MoreHolder -> {
                h.button.isEnabled = !e.loading
                h.button.contentDescription = if (e.group.title.isNullOrBlank()) null else context.getString(R.string.show_more_of, e.group.title)
                h.button.setOnClickListener { showMore(e.group) }
            }
            is CardHolder -> h.bindCard(e.item!!, columns == 1, cellWidthPx, true, onClick, onLongClick)
        }
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int, payloads: List<Any>) {
        if (payloads.isEmpty()) onBindViewHolder(h, position) else if (h is CardHolder) h.bindWatched(entries[position].item!!, true)
    }

    /** The bars on the thumbnails can have changed. */
    fun refreshProgress() = notifyItemRangeChanged(0, entries.size, PROGRESS)

    override fun onViewRecycled(h: RecyclerView.ViewHolder) { if (h is CardHolder) ImageLoader.cancel(h.thumb) }

    private companion object { const val CARD = 0; const val CARD_ROW = 1; const val TITLE = 3; const val MORE = 4; val PROGRESS = Any() }
}
