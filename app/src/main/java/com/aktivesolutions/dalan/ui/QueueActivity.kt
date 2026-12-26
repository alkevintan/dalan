package com.aktivesolutions.dalan.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.PlayQueue
import com.aktivesolutions.dalan.data.QueuedVideo
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The queue: tap a video to play it now, drag to reorder, or take videos out. */
class QueueActivity : ThemedActivity() {
    private lateinit var list: RecyclerView
    private lateinit var empty: View
    private lateinit var clear: View
    private val adapter = Rows()
    private var dragging = false
    private val queueListener: () -> Unit = { refresh() }

    private val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun isLongPressDragEnabled() = false

        override fun onSelectedChanged(h: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(h, state)
            if (state == ItemTouchHelper.ACTION_STATE_DRAG) dragging = true
        }

        override fun onMove(rv: RecyclerView, h: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            adapter.move(h.adapterPosition, target.adapterPosition)
            return true
        }

        override fun onSwiped(h: RecyclerView.ViewHolder, direction: Int) {}

        override fun clearView(rv: RecyclerView, h: RecyclerView.ViewHolder) {
            super.clearView(rv, h)
            dragging = false
            // After the layout pass this may run in: the list redraws from what the queue holds now.
            rv.post { PlayQueue.reorder(adapter.rows.map { it.id }) }
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.queue)
        val root = column(this)
        val top = TopBar(this) { finish() }
        top.title.setText(R.string.queue)
        clear = textButton(this, getString(R.string.queue_clear)) { confirmClear(this) }
        top.addView(clear, LinearLayout.LayoutParams(WRAP, dp(this, 48)))
        root.addView(top)

        val body = FrameLayout(this)
        list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(edgeMargin - dp(this, 8), 0, edgeMargin - dp(this, 8), dp(this, 8))
        touch.attachToRecyclerView(list)
        body.addView(list, FrameLayout.LayoutParams(listWidth(), MATCH, Gravity.CENTER_HORIZONTAL))

        val box = column(this)
        box.gravity = Gravity.CENTER
        box.setPadding(dp(this, 32), 0, dp(this, 32), dp(this, 64))
        val secondary = themeColor(R.attr.dalanTextSecondary)
        box.addView(ImageView(this).apply { setImageDrawable(glyph(R.drawable.ic_queue, secondary)) }, LinearLayout.LayoutParams(dp(this, 40), dp(this, 40)))
        box.addView(text(this, 16f, secondary).apply {
            setText(R.string.queue_empty); gravity = Gravity.CENTER; maxWidth = dp(context, 560); setPadding(0, dp(context, 16), 0, 0)
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        empty = box
        body.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        setContentView(root)
    }

    private fun listWidth() = if (widthClass == WidthClass.EXPANDED) minOf(dp(this, 840), resources.displayMetrics.widthPixels) else MATCH

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        list.layoutParams = list.layoutParams.apply { width = listWidth() }
    }

    override fun onStart() { super.onStart(); PlayQueue.addListener(queueListener); refresh() }

    override fun onStop() { PlayQueue.removeListener(queueListener); super.onStop() }

    private fun refresh() {
        if (dragging) return // clearView catches up
        adapter.rows = ArrayList(PlayQueue.items)
        adapter.notifyDataSetChanged()
        empty.visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
        clear.visibility = if (adapter.rows.isEmpty()) View.GONE else View.VISIBLE
    }

    private class Holder(val card: CardHolder, val handle: View, val remove: View) : RecyclerView.ViewHolder(card.itemView)

    private inner class Rows : RecyclerView.Adapter<Holder>() {
        var rows = ArrayList<QueuedVideo>()
        private val thumbDp get() = if (widthClass == WidthClass.COMPACT) 112 else 144

        fun move(from: Int, to: Int) {
            if (from !in rows.indices || to !in rows.indices) return
            rows.add(to, rows.removeAt(from))
            notifyItemMoved(from, to)
        }

        override fun getItemCount() = rows.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val c = this@QueueActivity
            val card = rowHolder(parent, thumbDp, 8)
            val handle = iconButton(c, R.drawable.ic_drag_handle, R.string.queue_move_up) {}
            val remove = iconButton(c, R.drawable.ic_close, R.string.queue_remove) {}
            (card.itemView as LinearLayout).apply {
                addView(handle, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { gravity = Gravity.CENTER_VERTICAL })
                addView(remove, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)).apply { gravity = Gravity.CENTER_VERTICAL })
            }
            return Holder(card, handle, remove)
        }

        @SuppressLint("ClickableViewAccessibility") // a click (remote, screen reader) moves the row up instead
        override fun onBindViewHolder(h: Holder, position: Int) {
            val v = rows[position]
            h.card.bind(v, dp(this@QueueActivity, thumbDp))
            h.itemView.setOnClickListener {
                Nav.openVideo(this@QueueActivity, v.id, v.title, v.author)
                finish()
            }
            h.remove.setOnClickListener { PlayQueue.remove(v.id) }
            h.handle.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) touch.startDrag(h); false }
            h.handle.setOnClickListener {
                val i = rows.indexOfFirst { it.id == v.id }
                if (i > 0) PlayQueue.reorder(rows.map { it.id }.toMutableList().apply { add(i - 1, removeAt(i)) })
            }
        }

        override fun onViewRecycled(h: Holder) { ImageLoader.cancel(h.card.thumb) }
    }

    companion object {
        fun confirmClear(c: Context) {
            MaterialAlertDialogBuilder(c)
                .setTitle(R.string.queue_clear_title)
                .setPositiveButton(R.string.queue_clear) { _, _ -> PlayQueue.clear() }
                .setNegativeButton(R.string.cancel, null)
                .showSized(400)
        }
    }
}
