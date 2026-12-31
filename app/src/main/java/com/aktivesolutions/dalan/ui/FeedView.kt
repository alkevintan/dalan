package com.aktivesolutions.dalan.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.FeedMix
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.PlaylistCard
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.ResumeStore
import com.google.android.material.loadingindicator.LoadingIndicator
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.SectionList
import io.reactivex.disposables.Disposable
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Shared feed widget: a grid (4 columns, 3 on medium windows, a list on phones) with infinite scroll, plus loading/error/empty
 * states. It shows the videos of one group, which grows through `continueGroup`, or the titled rows that YouTube sends for Home and
 * the topics: below each other, or [mixed]. More rows load at the bottom.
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
        set(v) { field = v; gridAdapter.progress = !v }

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

    /** Rows become one feed without titles. Set it before loading. */
    var mixed = false

    private fun target(item: MediaItem) = when {
        holdsPlaylists -> PlaylistCard.of(item)
        playlistPages && item.type == MediaItem.TYPE_PLAYLIST && item.playlistId?.startsWith("RD") != true -> PlaylistCard.of(item)
        else -> item
    }

    private val cardClick: (MediaItem) -> Unit = { Nav.open(context, target(it)) }
    private val cardLongClick: (MediaItem) -> Unit = { item ->
        FilterUi.showItemMenu(context, target(item), { reapplyFilters() }, { dismiss(item); reapplyFilters() }, filterEnabled, viewChannel = !titleOnlyFilters)
    }
    private val gridAdapter = CardAdapter(cardClick, cardLongClick)
    private val grid = GridLayoutManager(context, columns())
    private val sectionsAdapter = SectionsAdapter(context, cardClick, cardLongClick) { loadMoreInRow(it) }

    private var lastGroup: MediaGroup? = null
    private var loadingMore = false
    private var loadFailed = false // last loadMore failed: retried on the next user scroll
    private var endReached = false
    private var hasContent = false
    private var moreAction: Disposable? = null
    private var onRetry: (() -> Unit)? = null
    /** What shows: groups with a title, or just cards. */
    private val titled get() = rawSections && !mixed

    // What the source delivered, before content filtering: kept so filters can be re-applied without the network.
    private var rawGroups: List<MediaGroup> = emptyList()
    private var rawSections = true // these are rows, not the pages of one group
    private val extraPages = ArrayList<MediaGroup>() // flat mode: pages added by loadMore
    private var nextSections: SectionList? = null // sections mode: leads to the next page of rows
    private val rowPages = IdentityHashMap<MediaGroup, RowPages>() // titled: what loadMoreInRow added to a row
    private val mixPages = ArrayList<List<MediaGroup>>() // mixed: the rows by the page they came with
    private val mixTails = ArrayDeque<MediaGroup>() // mixed: rows that go on, for when there are no more rows
    private var sectionItems = 0 // sections mode: videos loaded so far, see MAX_SECTION_ITEMS
    private val dismissed: MutableSet<MediaItem> = Collections.newSetFromMap(IdentityHashMap()) // "Not interested" this session
    private val dismissedKeys = HashSet<String>() // the same video in another row
    private var emptyPages = 0 // consecutive loadMore pages that were entirely filtered out

    private class RowPages(var last: MediaGroup) {
        val pages = ArrayList<MediaGroup>()
        var loading = false
        var ended = false
        var emptyPages = 0
        var action: Disposable? = null
    }

    /** False for feeds that must show everything (History). */
    var filterEnabled = true

    /** Ignore channel blocks / channel-name rules (a channel's own page); title rules still apply. */
    var titleOnlyFilters = false
    private val loadMoreBtn = tonalButton(context, context.getString(R.string.filter_load_more)) {
        setPaused(false); emptyPages = 0; loadFailed = false; maybeLoadMore()
    }

    init {
        recycler.setHasFixedSize(false)
        recycler.layoutManager = grid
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

    private var progressSeen = ResumeStore.get(context).version

    /** Back from the player: the bars on the thumbnails can have changed. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        val now = ResumeStore.get(context).version
        if (visibility != View.VISIBLE || now == progressSeen) return
        progressSeen = now
        if (titled) sectionsAdapter.refreshProgress() else gridAdapter.refreshProgress()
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
        val side = context.edgeMargin - dp(context, 8) // cards have 8dp of padding of their own
        recycler.setPadding(side, 0, side, dp(context, 8))
        if (width > 0) setCellWidth(width) // else onSizeChanged does it
    }

    private fun setCellWidth(w: Int) {
        gridAdapter.cellWidthPx = ((w - 2 * context.edgeMargin + dp(context, 16)) / columns() - dp(context, 16)).coerceAtLeast(1)
        sectionsAdapter.setLayout(columns(), gridAdapter.cellWidthPx)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        setCellWidth(w)
    }

    /** Call from Activity.onConfigurationChanged. */
    fun updateSpan() {
        applyWidth()
    }

    fun showLoading() {
        hasContent = false
        rawGroups = emptyList(); extraPages.clear(); dismissed.clear(); dismissedKeys.clear(); emptyPages = 0; setPaused(false)
        moreAction?.dispose(); loadingMore = false
        resetRows()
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
     * @param sections true if these are rows: they get their titles, or are [mixed];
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
        resetRows()
        if (sections) { sectionItems = nonEmpty.sumOf { it.mediaItems.orEmpty().size }; mixRows(nonEmpty) }
        emptyPages = 0
        // Continue the main results group (the first one that can page), not just whichever came last.
        if (!sections) lastGroup = nonEmpty.firstOrNull { it.nextPageKey != null } ?: nonEmpty.first()
        render()
    }

    /** Adds rows below the current ones: a part of the first page of a feed of rows. Further pages load as the user scrolls. */
    fun addSections(part: SectionList) {
        val first = !hasContent
        val added = addRows(part)
        if (first && (added || nextSections != null)) { loadFailed = false; endReached = false; hasContent = true }
        if (hasContent) render() else showEmpty()
    }

    /** True if it has rows (the filters may still hide them). */
    private fun addRows(part: SectionList): Boolean {
        val rows = part.groups.filter { !it?.mediaItems.isNullOrEmpty() }
        rawSections = true
        rawGroups = rawGroups + rows
        mixRows(rows)
        sectionItems += rows.sumOf { it.mediaItems.orEmpty().size }
        nextSections = part.takeIf { it.hasNextPage() }
        return rows.isNotEmpty()
    }

    private fun mixRows(rows: List<MediaGroup>) {
        if (!mixed || rows.isEmpty()) return
        mixPages.add(rows)
        rows.filterTo(mixTails) { it.nextPageKey != null }
    }

    private fun resetRows() {
        mixPages.clear(); mixTails.clear()
        rowPages.values.forEach { it.action?.dispose() }
        rowPages.clear()
        nextSections = null
        sectionItems = 0
        sectionsAdapter.closeAll()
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

    private fun dismiss(item: MediaItem) {
        dismissed.add(item)
        FeedMix.key(item)?.let { dismissedKeys.add(it) }
    }

    private fun visible(items: List<MediaItem>?): List<MediaItem> {
        var l = items ?: return emptyList()
        // Defensive: ads / unknown renderers that parsed to an empty item would show as a blank, unopenable card.
        if (l.any { it.isBlankCard() }) l = l.filterNot { it.isBlankCard() }
        if (filterEnabled) l = Filters.filter(l, titleOnlyFilters)
        if (dismissed.isNotEmpty()) l = l.filter { it !in dismissed && FeedMix.key(it) !in dismissedKeys }
        return l
    }

    private fun render() {
        recycler.visibility = View.VISIBLE
        loader.set(false)
        errorBox.visibility = View.GONE
        val adapter = if (titled) sectionsAdapter else gridAdapter
        if (recycler.adapter !== adapter) {
            grid.spanSizeLookup = if (titled) titleSpans else GridLayoutManager.DefaultSpanSizeLookup()
            recycler.adapter = adapter
        }
        // Partial updates only add / refresh cards: the list stays where it is.
        if (titled) {
            sectionsAdapter.update(rawGroups.map { g ->
                val p = rowPages[g]
                SectionsAdapter.Section(g, rowItems(g), p?.ended != true && (p?.last ?: g).nextPageKey != null && sectionItems < MAX_SECTION_ITEMS, p?.loading == true)
            }.filter { it.items.isNotEmpty() })
        } else if (rawSections) gridAdapter.update(visible(FeedMix.mix(mixPages))) // filtered last: hiding a video moves no others around
        else gridAdapter.update((rawGroups.asSequence() + extraPages.asSequence()).flatMap { visible(it.mediaItems) }.toList())
        if (adapter.itemCount == 0) showAllHidden()
        recycler.post { maybeLoadMore() } // the first page may not fill the screen: no scroll event would come
    }

    /** Titles and buttons take the whole width. */
    private val titleSpans = object : GridLayoutManager.SpanSizeLookup() {
        init { isSpanIndexCacheEnabled = true; isSpanGroupIndexCacheEnabled = true }
        override fun getSpanSize(position: Int) = if (sectionsAdapter.isFullWidth(position)) grid.spanCount else 1
    }

    /** What a row shows: the videos it came with and those loaded since. */
    private fun rowItems(g: MediaGroup): List<MediaItem> {
        val first = visible(g.mediaItems)
        val more = rowPages[g]?.pages ?: return first
        return first + more.flatMap { visible(it.mediaItems) }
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
        if (!hasContent || loadingMore || loadFailed || endReached) return
        if (grid.findLastVisibleItemPosition() < (recycler.adapter?.itemCount ?: 0) - 8) return
        if (!rawSections) loadMore() else if (nextSections == null && mixTails.isNotEmpty()) loadMoreOfMix() else loadMoreRows()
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
            var added = false
            if (!items.isNullOrEmpty()) {
                extraPages.add(next)
                val shown = visible(items)
                if (shown.isNotEmpty()) { gridAdapter.append(shown); errorBox.visibility = View.GONE; added = true }
                lastGroup = next // paging follows the raw page, whatever the filters hid
            } else {
                endReached = true // end of feed (judged on the raw page)
            }
            pageLoaded(added)
        }, {
            loadingMore = false
            moreLoader.visibility = View.GONE
            loadFailed = true // keep lastGroup: scrolling again retries
        }, {
            if (!got) { loadingMore = false; moreLoader.visibility = View.GONE; endReached = true }
        })
    }

    /** The next page of rows. */
    private fun loadMoreRows() {
        val page = nextSections
        if (page == null || sectionItems >= MAX_SECTION_ITEMS) return
        loadingMore = true
        moreLoader.visibility = View.VISIBLE
        val before = shownCards()
        var got = false
        moreAction = Repo.moreSections(page).subscribe({ part ->
            got = true
            if (addRows(part)) render()
        }, {
            loadingMore = false
            moreLoader.visibility = View.GONE
            loadFailed = true // nextSections is still this page: scrolling again retries
        }, {
            if (!got) nextSections = null
            if (nextSections == null && mixTails.isEmpty()) endReached = true
            pageLoaded(shownCards() > before)
        })
    }

    private fun shownCards() = recycler.adapter?.itemCount ?: 0

    /** Mixed, and there are no more rows: the rows themselves go on, one after the other. */
    private fun loadMoreOfMix() {
        if (sectionItems >= MAX_SECTION_ITEMS) return
        val row = mixTails.first()
        loadingMore = true
        moreLoader.visibility = View.VISIBLE
        val before = shownCards()
        var next: MediaGroup? = null
        moreAction = Repo.continueGroup(row).subscribe({ next = it }, {
            loadingMore = false
            moreLoader.visibility = View.GONE
            loadFailed = true // the row is still the first one: scrolling again retries
        }, {
            mixTails.removeFirst()
            next?.takeIf { !it.mediaItems.isNullOrEmpty() }?.let { sectionItems += it.mediaItems.orEmpty().size; mixRows(listOf(it)); render() }
            endReached = mixTails.isEmpty()
            pageLoaded(shownCards() > before)
        })
    }

    /** @param added false if the filters hid the whole page */
    private fun pageLoaded(added: Boolean) {
        if (added) emptyPages = 0 else if (!endReached) emptyPages++
        loadingMore = false
        moreLoader.visibility = View.GONE
        if (emptyPages >= MAX_EMPTY_PAGES) { loadFailed = true; emptyPages = 0; setPaused(true) } // wait for a scroll or the button
        else recycler.post { maybeLoadMore() }
    }

    /** Adds the next page of a titled row. It goes on by itself while the filters hide everything. */
    private fun loadMoreInRow(g: MediaGroup) {
        if (!hasContent) return // an old row, still laid out while another feed loads
        val row = rowPages.getOrPut(g) { RowPages(g) }
        if (row.loading || row.ended) return
        row.loading = true
        var next: MediaGroup? = null
        render() // the button waits
        row.action = Repo.continueGroup(row.last).subscribe({ next = it }, {
            row.loading = false
            render()
            Toast.makeText(context, R.string.error_generic, Toast.LENGTH_SHORT).show()
        }, {
            row.loading = false
            val items = next?.mediaItems.orEmpty()
            if (items.isEmpty()) row.ended = true
            else { row.pages.add(next!!); row.last = next!!; sectionItems += items.size }
            val again = !row.ended && row.last.nextPageKey != null && visible(items).isEmpty() && ++row.emptyPages < MAX_EMPTY_PAGES
            if (again) loadMoreInRow(g) else { row.emptyPages = 0; render() }
        })
    }

    fun dispose() { moreAction?.dispose(); rowPages.values.forEach { it.action?.dispose() } }

    private companion object {
        const val MAX_EMPTY_PAGES = 5
        /** Home never ends, and what is loaded stays in memory: stop here. */
        const val MAX_SECTION_ITEMS = 2000
    }
}

private fun MediaItem.isBlankCard() =
    type == MediaItem.TYPE_UNDEFINED && videoId.isNullOrEmpty() && title.isNullOrEmpty()
