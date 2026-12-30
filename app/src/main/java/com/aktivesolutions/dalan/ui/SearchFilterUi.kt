package com.aktivesolutions.dalan.ui

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.children
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.SearchFilters
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions as O

/** The search filters: a bottom sheet on phones, a dialog elsewhere. */
internal object SearchFilterUi {
    private val DATE = listOf(0 to R.string.filter_any, O.UPLOAD_DATE_TODAY to R.string.filter_today, O.UPLOAD_DATE_THIS_WEEK to R.string.filter_week,
        O.UPLOAD_DATE_THIS_MONTH to R.string.filter_month, O.UPLOAD_DATE_THIS_YEAR to R.string.filter_year)
    private val LENGTH = listOf(0 to R.string.filter_any, O.DURATION_UNDER_4 to R.string.filter_short, O.DURATION_BETWEEN_4_20 to R.string.filter_medium, O.DURATION_OVER_20 to R.string.filter_long)
    private val TYPE = listOf(0 to R.string.filter_all, O.TYPE_VIDEO to R.string.filter_videos, O.TYPE_CHANNEL to R.string.filter_channels, O.TYPE_PLAYLIST to R.string.filter_playlists)
    private val FEATURES = listOf(O.FEATURE_LIVE to R.string.filter_live, O.FEATURE_4K to R.string.filter_4k, O.FEATURE_HDR to R.string.filter_hdr)
    private val SORT = listOf(0 to R.string.sort_relevance, O.SORT_BY_VIEW_COUNT to R.string.sort_views)

    fun show(c: Context, now: SearchFilters, onDone: (SearchFilters) -> Unit) {
        var f = now
        lateinit var dialog: Dialog
        val videosOnly = ArrayList<ChipGroup>()
        val col = column(c)
        fun update() { for (g in videosOnly) g.children.forEach { it.isEnabled = f.onlyVideos } }

        fun section(title: Int, choices: List<Pair<Int, Int>>, current: Int, many: Boolean = false, videos: Boolean = false, onPick: (Int) -> Unit) {
            col.addView(text(c, 14f, c.themeColor(R.attr.dalanTextSecondary), medium = true).apply { setText(title); setPadding(0, dp(c, 12), 0, dp(c, 4)) })
            val group = ChipGroup(c).apply { chipSpacingHorizontal = dp(c, 8); chipSpacingVertical = 0; isSingleSelection = !many; isSelectionRequired = !many }
            for ((flag, label) in choices) {
                val chip = (LayoutInflater.from(c).inflate(R.layout.chip_filter, group, false) as Chip).apply {
                    id = View.generateViewId()
                    setText(label)
                    tag = flag
                }
                group.addView(chip)
                chip.isChecked = if (many) current and flag != 0 else current == flag
            }
            group.setOnCheckedStateChangeListener { g, ids -> onPick(ids.fold(0) { all, id -> all or (g.findViewById<View>(id).tag as Int) }); update() }
            if (videos) videosOnly.add(group)
            col.addView(group, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        section(R.string.filter_type, TYPE, f.type) { f = f.copy(type = it) }
        section(R.string.filter_date, DATE, f.date, videos = true) { f = f.copy(date = it) }
        section(R.string.filter_length, LENGTH, f.length, videos = true) { f = f.copy(length = it) }
        section(R.string.filter_features, FEATURES, f.features, many = true, videos = true) { f = f.copy(features = it) }
        section(R.string.filter_sort, SORT, f.sort) { f = f.copy(sort = it) }
        update()

        val done = { v: SearchFilters -> dialog.dismiss(); if (v.options != now.options) onDone(v) }
        if (Sheets.useSheet(c)) {
            col.setPadding(dp(c, 24), 0, dp(c, 24), 0)
            col.addView(text(c, 22f).apply { setText(R.string.search_filters) }, 0)
            val buttons = row(c).apply { gravity = Gravity.END }
            buttons.addView(textButton(c, c.getString(R.string.filter_reset)) { done(SearchFilters()) }, LinearLayout.LayoutParams(WRAP, dp(c, 48)))
            buttons.addView(tonalButton(c, c.getString(R.string.filter_apply)) { done(f) }, LinearLayout.LayoutParams(WRAP, dp(c, 48)).apply { leftMargin = dp(c, 8) })
            col.addView(buttons, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(c, 16) })
            dialog = Sheets.bottomSheet(c, col).also { it.show() }
        } else {
            col.setPadding(dp(c, 24), 0, dp(c, 24), dp(c, 8))
            dialog = MaterialAlertDialogBuilder(c).setTitle(R.string.search_filters).setView(ScrollView(c).apply { addView(col) })
                .setNeutralButton(R.string.filter_reset) { _, _ -> done(SearchFilters()) }
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.filter_apply) { _, _ -> done(f) }.showSized()
        }
    }
}
