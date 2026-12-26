package com.aktivesolutions.dalan.ui

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.FilterRule
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Scope
import com.google.android.material.R as MR
import java.text.DateFormat
import java.util.Date

/** Lists the content filters: tap to edit (or delete), switch to enable / disable. Long-press deletes too. */
class FiltersActivity : ThemedActivity() {
    private lateinit var list: ListView
    private lateinit var empty: LinearLayout
    private val adapter = RuleAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.filters_title)
        val root = column(this)
        root.addView(TopBar(this) { finish() }.apply { title.setText(R.string.filters_title) })
        val body = FrameLayout(this)
        list = ListView(this)
        list.adapter = adapter
        list.divider = ColorDrawable(themeColor(MR.attr.colorOutlineVariant))
        list.dividerHeight = dp(this, 1)
        list.clipToPadding = false
        list.setPadding(0, 0, 0, dp(this, 96)) // the last row can scroll clear of the button
        list.setOnItemClickListener { _, _, pos, _ -> edit(adapter.getItem(pos)) }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            Filters.rules.firstOrNull { it.id == adapter.getItem(pos).id }?.let { FilterEditDialog.confirmDelete(this, it) { refresh() } }
            true
        }
        empty = column(this)
        empty.gravity = Gravity.CENTER
        empty.setPadding(dp(this, 32), 0, dp(this, 32), dp(this, 96))
        empty.addView(ImageView(this).apply { setImageDrawable(glyph(R.drawable.ic_filter, themeColor(R.attr.dalanTextSecondary))) }, LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)))
        empty.addView(text(this, 16f, themeColor(R.attr.dalanTextSecondary)).apply {
            setText(R.string.filters_empty); gravity = Gravity.CENTER; maxWidth = dp(context, 560); setPadding(0, dp(context, 16), 0, 0)
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        val narrow = minOf(dp(this, 840), resources.displayMetrics.widthPixels)
        body.addView(list, FrameLayout.LayoutParams(if (widthClass == WidthClass.EXPANDED) narrow else MATCH, MATCH, Gravity.CENTER_HORIZONTAL))
        body.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        val add = inflate(this, R.layout.fab_extended, body)
        add.setOnClickListener { FilterEditDialog.show(this, null) { refresh() } }
        body.addView(add)
        root.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!recreating) refresh()
    }

    private fun refresh() {
        adapter.rules = Filters.rules
        adapter.notifyDataSetChanged()
        empty.visibility = if (adapter.rules.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun edit(r: FilterRule) {
        val current = Filters.rules.firstOrNull { it.id == r.id } ?: return // the row may be stale (e.g. just toggled)
        FilterEditDialog.show(this, current) { refresh() }
    }

    private inner class RuleAdapter : BaseAdapter() {
        var rules: List<FilterRule> = emptyList()
        private val df = DateFormat.getDateInstance(DateFormat.MEDIUM)

        override fun getCount() = rules.size
        override fun getItem(position: Int) = rules[position]
        override fun getItemId(position: Int) = position.toLong()

        private fun summary(r: FilterRule): String {
            val parts = ArrayList<String>()
            if (r.terms.isNotEmpty()) parts.add(r.terms.take(5).joinToString(", ") + if (r.terms.size > 5) ", …" else "")
            if (r.channelIds.isNotEmpty()) parts.add(resources.getQuantityString(R.plurals.filter_channels_count, r.channelIds.size, r.channelIds.size))
            return parts.joinToString(" · ")
        }

        private fun detail(r: FilterRule): String {
            val parts = ArrayList<String>()
            if (r.terms.isNotEmpty()) parts.add(getString(when (r.scope) {
                Scope.BOTH -> R.string.filter_scope_both
                Scope.TITLE -> R.string.filter_scope_title
                Scope.CHANNEL -> R.string.filter_scope_channel
            }))
            val exp = r.expiresAt
            if (exp != null) parts.add(if (Filters.isExpired(r)) getString(R.string.filter_expired) else getString(R.string.filter_expires, df.format(Date(exp))))
            return parts.joinToString(" · ")
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val h: Row
            val v: View
            if (convertView == null) {
                h = Row(); v = h.root
                v.tag = h
            } else { v = convertView; h = v.tag as Row }
            val r = rules[position]
            h.name.text = FilterEditDialog.displayName(this@FiltersActivity, r)
            h.terms.text = summary(r)
            h.detail.text = detail(r)
            h.detail.visibility = if (h.detail.text.isEmpty()) View.GONE else View.VISIBLE
            h.name.alpha = if (r.enabled) 1f else 0.5f
            h.toggle.setOnCheckedChangeListener(null)
            h.toggle.isChecked = r.enabled
            h.toggle.contentDescription = h.name.text
            h.toggle.setOnCheckedChangeListener { _, on -> Filters.setEnabled(r.id, on); rules = Filters.rules; h.name.alpha = if (on) 1f else 0.5f }
            return v
        }
    }

    private inner class Row {
        private val c = this@FiltersActivity
        val name = text(c, 16f).apply { oneLine() }
        val terms = text(c, 14f, themeColor(R.attr.dalanTextSecondary)).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        val detail = text(c, 14f, themeColor(R.attr.dalanTextSecondary))
        val toggle = switchView(c)
        val root = row(c)

        init {
            val col = column(c)
            col.addView(name); col.addView(terms); col.addView(detail)
            toggle.isFocusable = false // a focusable child would swallow the row's tap / long-press
            root.minimumHeight = dp(c, 72)
            root.setPadding(edgeMargin, dp(c, 10), edgeMargin, dp(c, 10))
            root.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            root.addView(toggle, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(c, 16) })
            root.layoutParams = android.widget.AbsListView.LayoutParams(MATCH, WRAP)
        }
    }
}
