package com.aktivesolutions.dalan.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlaylistCard
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.loadingindicator.LoadingIndicator
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.reactivex.disposables.Disposable
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Shared feed widget: a grid (4 columns, 3 on medium windows, a list on phones) with infinite scroll through
 * `continueGroup`, or a vertical list of titled horizontal rows, plus loading/error/empty states.
 */
class FeedView(context: Context) : FrameLayout(context) {
    private val recycler = RecyclerView(context)
    private val loaderView = LoadingIndicator(context)
    private val loader = DelayedLoader(loaderView)
    private val moreLoader = LoadingIndicator(context)
    private val stateIcon = ImageView(context)
    private val message = text(context, 16f)
    private val retry = tonalButton(context, context.getString(R.string.retry), R.drawable.ic_refresh) { onRetry?.invoke() }
    private val errorBox = column(context)

    /** Every card is a playlist, whatever it says (see [PlaylistCard]). */
    var holdsPlaylists = false

    /** Playlists among the videos open their page. (A mix has none.) */
    var playlistPages = false

    /** The feed is a list of channels, shown as compact rows. Set it before loading: the current content goes away. */
    var holdsChannels = false
        set(v) {
            if (field == v) return
            field = v
            gridAdapter.setItems(emptyList())
            gridAdapter.channelRows = v
            applyWidth()
        }

    private fun target(item: MediaItem) = when {
        holdsPlaylists -> PlaylistCard.of(item)
        playlistPages && item.type == MediaItem.TYPE_PLAYLIST && item.playlistId?.startsWith("RD") != true -> PlaylistCard.of(item)
        else -> item
    }

    private val cardClick: (MediaItem) -> Unit = { Nav.open(context, target(it)) }
    private val cardLongClick: (MediaItem) -> Unit = { item ->
        FilterUi.showItemMenu(context, target(item), { reapplyFilters() }, { dismissed.add(item); reapplyFilters() }, filterEnabled, viewChannel = !titleOnlyFilters)
    }
    private val gridAdapter = CardAdapter(0, cardClick, cardLongClick)
    private val grid = GridLayoutManager(context, columns())
    private val list = LinearLayoutManager(context)
    private val sectionsAdapter = SectionsAdapter(context, cardClick, cardLongClick)

    private var lastGroup: MediaGroup? = null
    private var loadingMore = false
    private var loadFailed = false // last loadMore failed: retried on the next user scroll
    private var endReached = false
    private var hasContent = false
    private var moreAction: Disposable? = null
    private var onRetry: (() -> Unit)? = null
    private var flat = true

    // What the source delivered, before content filtering: kept so filters can be re-applied without the network.
    private var rawGroups: List<MediaGroup> = emptyList()
    private var rawSections = true
    private val extraPages = ArrayList<MediaGroup>() // flat mode: pages added by loadMore
    private val dismissed: MutableSet<MediaItem> = Collections.newSetFromMap(IdentityHashMap()) // "Not interested" this session
    private var emptyPages = 0 // consecutive loadMore pages that were entirely filtered out

    /** False for feeds that must show everything (History). */
    var filterEnabled = true

    /** Ignore channel blocks / channel-name rules (a channel's own page); title rules still apply. */
    var titleOnlyFilters = false
    private val loadMoreBtn = tonalButton(context, context.getString(R.string.filter_load_more)) {
        setPaused(false); emptyPages = 0; loadFailed = false; maybeLoadMore()
    }

    init {
        recycler.setHasFixedSize(false)
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                // SETTLING == fling in progress: don't start new downloads until it stops.
                ImageLoader.setPaused(newState == RecyclerView.SCROLL_STATE_SETTLING)
            }

            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0) { loadFailed = false; emptyPages = 0; setPaused(false) } // the user scrolled: allow a retry after a failure
                maybeLoadMore()
            }
        })
        recycler.clipToPadding = false
        addView(recycler, LayoutParams(MATCH, MATCH))
        addView(loaderView, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        moreLoader.visibility = View.GONE
        addView(moreLoader, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(context, 8) })

        loadMoreBtn.visibility = View.GONE
        addView(loadMoreBtn, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(context, 16) })

        message.gravity = Gravity.CENTER
        errorBox.gravity = Gravity.CENTER_HORIZONTAL
        errorBox.setPadding(dp(context, 24), 0, dp(context, 24), 0)
        errorBox.addView(stateIcon, LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)))
        errorBox.addView(message, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(context, 16) })
        errorBox.addView(retry, LinearLayout.LayoutParams(WRAP, dp(context, 48)).apply { topMargin = dp(context, 16) })
        addView(errorBox, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        applyWidth()
        showLoading()
    }

    private fun columns() = when (context.widthClass) {
        WidthClass.COMPACT -> 1
        WidthClass.MEDIUM -> if (holdsChannels) 2 else 3
        WidthClass.EXPANDED -> if (holdsChannels) 3 else 4
    }

    /** Columns and margins for the current window width. */
    private fun applyWidth() {
        grid.spanCount = columns()
        gridAdapter.listRows = columns() == 1
        // Cards have 8dp of padding of their own. Section rows scroll edge to edge and bring their own margin.
        val side = if (flat) context.edgeMargin - dp(context, 8) else 0
        recycler.setPadding(side, 0, side, dp(context, 8))
        if (width > 0) setCellWidth(width) // else onSizeChanged does it
    }

    private fun setCellWidth(w: Int) {
        gridAdapter.cellWidthPx = ((w - 2 * context.edgeMargin + dp(context, 16)) / columns() - dp(context, 16)).coerceAtLeast(1)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        setCellWidth(w)
    }

    /** Call from Activity.onConfigurationChanged. */
    fun updateSpan() {
        applyWidth()
        sectionsAdapter.notifyDataSetChanged()
    }

    fun showLoading() {
        hasContent = false
        rawGroups = emptyList(); extraPages.clear(); dismissed.clear(); emptyPages = 0; setPaused(false)
        moreAction?.dispose(); loadingMore = false
        errorBox.visibility = View.GONE
        moreLoader.visibility = View.GONE
        recycler.visibility = View.INVISIBLE // a stale list must not stay live (touch / accessibility) while loading
        loader.set(true)
    }

    private fun showState(icon: Int, text: CharSequence, canRetry: Boolean) {
        loader.set(false)
        stateIcon.setImageDrawable(context.glyph(icon, context.themeColor(R.attr.dalanTextSecondary)))
        message.text = text
        retry.visibility = if (canRetry) View.VISIBLE else View.GONE
        errorBox.visibility = View.VISIBLE
    }

    fun showError(text: String?, retryAction: () -> Unit) {
        onRetry = retryAction
        showState(R.drawable.ic_wifi_off, if (text.isNullOrBlank()) context.getString(R.string.error_generic) else text, true)
    }

    fun showEmpty() = showState(R.drawable.ic_inbox, context.getString(R.string.empty), false)

    fun scrollToTop() { recycler.scrollToPosition(0) }

    /**
     * @param sections true to show one titled row per group when there are several groups;
     *                 false to flatten everything into one grid.
     */
    fun showGroups(groups: List<MediaGroup>, sections: Boolean) {
        val nonEmpty = groups.filter { !it.mediaItems.isNullOrEmpty() }
        if (nonEmpty.isEmpty()) { if (!hasContent) showEmpty(); return }
        if (!hasContent) { moreAction?.dispose(); loadingMore = false; moreLoader.visibility = View.GONE; loadFailed = false; endReached = false }
        hasContent = true
        rawGroups = nonEmpty
        rawSections = sections
        extraPages.clear()
        emptyPages = 0
        // Continue the main results group (the first one that can page), not just whichever came last.
        if (!sections) lastGroup = nonEmpty.firstOrNull { it.nextPageKey != null } ?: nonEmpty.first()
        render()
    }

    // A background change (AI slop list loaded, a channel lookup found a listed channel): re-filter while shown.
    private val filtersChanged: () -> Unit = { if (filterEnabled) reapplyFilters() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Filters.addListener(filtersChanged)
    }

    override fun onDetachedFromWindow() {
        Filters.removeListener(filtersChanged)
        super.onDetachedFromWindow()
    }

    /** Re-runs the content filters over what is already loaded (no network). */
    fun reapplyFilters() {
        if (!hasContent) return
        emptyPages = 0
        loadFailed = false
        setPaused(false)
        render()
    }

    private fun visible(items: List<MediaItem>?): List<MediaItem> {
        var l = items ?: return emptyList()
        // Defensive: ads / unknown renderers that parsed to an empty item would show as a blank, unopenable card.
        if (l.any { it.isBlankCard() }) l = l.filterNot { it.isBlankCard() }
        if (filterEnabled) l = Filters.filter(l, titleOnlyFilters)
        if (dismissed.isNotEmpty()) l = l.filter { it !in dismissed }
        return l
    }

    private fun render() {
        recycler.visibility = View.VISIBLE
        loader.set(false)
        errorBox.visibility = View.GONE
        if (rawSections) {
            // Titled rows (one per group). Partial updates only add / refresh rows: no new LayoutManager or adapter.
            if (flat || recycler.adapter !== sectionsAdapter) {
                flat = false
                applyWidth()
                recycler.layoutManager = list
                recycler.adapter = sectionsAdapter
            }
            val rows = rawGroups.map { it to visible(it.mediaItems) }.filter { it.second.isNotEmpty() }
            sectionsAdapter.update(rows)
            if (rows.isEmpty()) showAllHidden()
        } else {
            if (!flat || recycler.adapter !== gridAdapter) {
                flat = true
                applyWidth()
                recycler.layoutManager = grid
                recycler.adapter = gridAdapter
            }
            val items = (rawGroups.asSequence() + extraPages.asSequence()).flatMap { visible(it.mediaItems) }.toList()
            gridAdapter.update(items)
            if (items.isEmpty()) showAllHidden()
            recycler.post { maybeLoadMore() } // the first page may not fill the screen: no scroll event would come
        }
    }

    /** Content exists but every item is filtered: say so (paging, if any, carries on behind the message). */
    private fun showAllHidden() {
        showState(R.drawable.ic_filter, context.getString(R.string.filters_all_hidden), false)
    }

    /** Auto-paging stopped after several fully filtered pages: offer a button, since a scroll may be impossible. */
    private fun setPaused(on: Boolean) {
        loadMoreBtn.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun maybeLoadMore() {
        if (flat && !loadingMore && !loadFailed && !endReached &&
            grid.findLastVisibleItemPosition() >= gridAdapter.itemCount - 8) loadMore()
    }

    private fun loadMore() {
        val g = lastGroup ?: return
        if (g.nextPageKey == null) { endReached = true; return }
        loadingMore = true
        moreLoader.visibility = View.VISIBLE
        var got = false
        moreAction = Repo.continueGroup(g).subscribe({ next ->
            got = true
            val items = next.mediaItems
            if (!items.isNullOrEmpty()) {
                extraPages.add(next)
                val shown = visible(items)
                if (shown.isNotEmpty()) { gridAdapter.append(shown); errorBox.visibility = View.GONE; emptyPages = 0 } else emptyPages++
                lastGroup = next // paging follows the raw page, whatever the filters hid
            } else {
                endReached = true // end of feed (judged on the raw page)
            }
            loadingMore = false
            moreLoader.visibility = View.GONE
            if (emptyPages >= MAX_EMPTY_PAGES) { loadFailed = true; emptyPages = 0; if (!endReached) setPaused(true) } // wait for a scroll or the button
            else recycler.post { maybeLoadMore() }
        }, {
            loadingMore = false
            moreLoader.visibility = View.GONE
            loadFailed = true // keep lastGroup: scrolling again retries
        }, {
            if (!got) { loadingMore = false; moreLoader.visibility = View.GONE; endReached = true }
        })
    }

    fun dispose() { moreAction?.dispose() }

    private companion object { const val MAX_EMPTY_PAGES = 5 }
}

/** Vertical list of rows: section title + horizontal card row. */
class SectionsAdapter(
    private val context: Context,
    private val onClick: (MediaItem) -> Unit,
    private val onLongClick: ((MediaItem) -> Unit)? = null,
) : RecyclerView.Adapter<SectionsAdapter.RowHolder>() {

    private class Row(val group: MediaGroup, val items: List<MediaItem>)

    private val rows = ArrayList<Row>()
    private val pool = RecyclerView.RecycledViewPool()
    private val cardWidth = dp(context, 220 + 16) // card padding included

    private fun sameItems(a: List<MediaItem>, b: List<MediaItem>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i] !== b[i]) return false
        return true
    }

    /** Incremental: rows that already exist (same group, same visible items) are kept, new rows are inserted at the end. */
    fun update(g: List<Pair<MediaGroup, List<MediaItem>>>) {
        val n = rows.size
        val prefixSame = g.size >= n && (0 until n).all { g[it].first === rows[it].group && sameItems(g[it].second, rows[it].items) }
        if (!prefixSame) {
            rows.clear(); g.mapTo(rows) { Row(it.first, it.second) }; notifyDataSetChanged()
            return
        }
        if (g.size > n) {
            for (i in n until g.size) rows.add(Row(g[i].first, g[i].second))
            notifyItemRangeInserted(n, g.size - n)
        }
    }

    class RowHolder(v: LinearLayout, val title: TextView, val row: RecyclerView, val adapter: CardAdapter) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
        val root = LinearLayout(context)
        root.orientation = LinearLayout.VERTICAL
        root.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        val title = text(context, 16f, medium = true)
        if (android.os.Build.VERSION.SDK_INT >= 28) title.isAccessibilityHeading = true
        val row = RecyclerView(context)
        row.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        row.setRecycledViewPool(pool)
        row.clipToPadding = false
        row.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                ImageLoader.setPaused(newState == RecyclerView.SCROLL_STATE_SETTLING)
            }
        })
        val adapter = CardAdapter(cardWidth, onClick, onLongClick)
        row.adapter = adapter
        root.addView(title)
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return RowHolder(root, title, row, adapter)
    }

    override fun onBindViewHolder(h: RowHolder, position: Int) {
        val r = rows[position]
        val m = context.edgeMargin
        h.title.setPadding(m, dp(context, 12), m, dp(context, 4))
        h.row.setPadding(m - dp(context, 8), 0, m - dp(context, 8), 0)
        h.title.text = r.group.title ?: ""
        h.title.visibility = if (r.group.title.isNullOrBlank()) View.GONE else View.VISIBLE
        h.adapter.setItems(r.items)
    }
}

private fun MediaItem.isBlankCard() =
    type == MediaItem.TYPE_UNDEFINED && videoId.isNullOrEmpty() && title.isNullOrEmpty()
