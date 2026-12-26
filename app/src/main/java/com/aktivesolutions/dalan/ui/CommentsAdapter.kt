package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.loadingindicator.LoadingIndicator
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import io.reactivex.Observable
import io.reactivex.disposables.CompositeDisposable

/**
 * The comments of one video (read only): a title with a Close button, then the comments, loaded page by page as the list
 * is scrolled. Replies open below their comment. Call [dispose] when it is no longer shown.
 */
internal class CommentsAdapter(
    private val activity: Activity,
    key: String,
    private val load: (String) -> Observable<CommentGroup> = Repo::comments,
    private val onClose: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** A list that grows page by page: the comments, or the replies to one of them. */
    private inner class Pages(var nextKey: String?) {
        val items = ArrayList<Thread>()
        var loading = false
        var failed = false

        fun loadMore() {
            val k = nextKey ?: return
            if (loading) return
            loading = true; failed = false
            actions.add(load(k).subscribe({ g ->
                // The first entry of a page of replies is an empty stand-in for the comment itself.
                val fresh = g.comments.orEmpty().filter { !it?.message.isNullOrBlank() }.map { Thread(it) }
                items.addAll(fresh)
                nextKey = g.nextCommentsKey?.takeIf { it != k && fresh.isNotEmpty() }
                loading = false
                changed()
            }, { loading = false; failed = true; changed() }))
        }
    }

    private inner class Thread(val c: CommentItem) {
        val replies = Pages(c.nestedCommentsKey)
        val hasReplies = !c.isEmpty
        var open = false
        var expanded = false
    }

    private sealed class Row {
        object Title : Row()
        object Empty : Row()
        class Comment(val t: Any, val reply: Boolean) : Row()
        /** "12 replies" / "Hide replies". */
        class Toggle(val t: Any) : Row()
        class More(val p: Any) : Row()
        class Loading(val p: Any, val reply: Boolean) : Row()
        class Failed(val p: Any, val reply: Boolean) : Row()
    }

    private val actions = CompositeDisposable()
    private val top = Pages(key)
    private var rows: List<Row> = emptyList()

    init { top.loadMore(); changed() }

    fun dispose() = actions.dispose()

    private fun changed() {
        val out = ArrayList<Row>()
        out.add(Row.Title)
        for (t in top.items) {
            out.add(Row.Comment(t, false))
            if (!t.hasReplies) continue
            out.add(Row.Toggle(t))
            if (!t.open) continue
            t.replies.items.mapTo(out) { Row.Comment(it, true) }
            when {
                t.replies.loading -> out.add(Row.Loading(t.replies, true))
                t.replies.failed -> out.add(Row.Failed(t.replies, true))
                t.replies.nextKey != null -> out.add(Row.More(t.replies))
            }
        }
        when {
            top.failed -> out.add(Row.Failed(top, false))
            top.nextKey != null -> out.add(Row.Loading(top, false)) // showing it loads the next page
            top.items.isEmpty() -> out.add(Row.Empty)
        }
        rows = out
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = when (rows[position]) {
        Row.Title -> TITLE
        Row.Empty -> EMPTY
        is Row.Comment -> COMMENT
        is Row.Toggle, is Row.More -> BUTTON
        is Row.Loading -> LOADING
        is Row.Failed -> FAILED
    }

    private class Plain(v: View) : RecyclerView.ViewHolder(v)
    private class ButtonHolder(box: View, val button: Button) : RecyclerView.ViewHolder(box)
    private class CommentHolder(box: View, val avatar: FrameLayout, val name: TextView, val message: TextView, val likes: TextView) : RecyclerView.ViewHolder(box)

    private fun full() = RecyclerView.LayoutParams(MATCH, WRAP)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = activity
        val secondary = c.themeColor(R.attr.dalanTextSecondary)
        return when (viewType) {
            TITLE -> {
                val bar = row(c)
                bar.setPadding(dp(c, 8), dp(c, 4), 0, dp(c, 4))
                bar.addView(text(c, 22f).apply {
                    setText(R.string.comments)
                    if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                bar.addView(iconButton(c, R.drawable.ic_close, R.string.comments_close) { onClose() }, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
                bar.layoutParams = full()
                Plain(bar)
            }
            EMPTY -> Plain(text(c, 16f, secondary).apply { setText(R.string.comments_none); setPadding(dp(c, 8), dp(c, 16), dp(c, 8), dp(c, 16)); layoutParams = full() })
            LOADING -> {
                val box = FrameLayout(c)
                box.addView(LoadingIndicator(c), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                box.layoutParams = full()
                Plain(box)
            }
            FAILED -> {
                val box = column(c)
                box.addView(text(c, 14f, secondary).apply { setText(R.string.comments_failed) })
                val b = tonalButton(c, c.getString(R.string.retry), R.drawable.ic_refresh) {}
                box.addView(b, LinearLayout.LayoutParams(WRAP, dp(c, 48)).apply { topMargin = dp(c, 8) })
                box.layoutParams = full()
                ButtonHolder(box, b)
            }
            BUTTON -> {
                val b = textButton(c, "") {}
                val box = FrameLayout(c)
                box.addView(b, FrameLayout.LayoutParams(WRAP, dp(c, 48)))
                box.layoutParams = full()
                ButtonHolder(box, b)
            }
            else -> {
                val box = row(c)
                box.gravity = Gravity.TOP
                box.setBackgroundResource(c.selectableRes())
                box.isFocusable = true
                val avatar = FrameLayout(c)
                box.addView(avatar, LinearLayout.LayoutParams(dp(c, 32), dp(c, 32)))
                val col = column(c)
                val name = text(c, 12f, secondary).apply { oneLine() }
                val message = text(c, 14f).apply { setLineSpacing(dp(c, 3).toFloat(), 1f); ellipsize = TextUtils.TruncateAt.END }
                val likes = text(c, 12f, secondary).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    compoundDrawablePadding = dp(c, 4)
                    setCompoundDrawablesRelative(c.glyph(R.drawable.ic_thumb_up, secondary).apply { setBounds(0, 0, dp(c, 14), dp(c, 14)) }, null, null, null)
                }
                col.addView(name)
                col.addView(message, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(c, 2) })
                col.addView(likes, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(c, 6) })
                box.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(c, 12) })
                box.layoutParams = full()
                CommentHolder(box, avatar, name, message, likes)
            }
        }
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val c = activity
        when (val r = rows[position]) {
            is Row.Comment -> bindComment(h as CommentHolder, r.t as Thread, r.reply)
            is Row.Toggle -> {
                val t = r.t as Thread
                h as ButtonHolder
                h.itemView.setPadding(dp(c, 40), 0, 0, 0)
                h.button.text = if (t.open) c.getString(R.string.comments_hide_replies) else t.c.replyCount
                h.button.setOnClickListener {
                    t.open = !t.open
                    if (t.open && t.replies.items.isEmpty()) t.replies.loadMore()
                    changed()
                }
            }
            is Row.More -> {
                h as ButtonHolder
                h.itemView.setPadding(dp(c, 84), 0, 0, 0)
                h.button.setText(R.string.comments_more_replies)
                h.button.setOnClickListener { (r.p as Pages).loadMore(); changed() }
            }
            is Row.Failed -> {
                h.itemView.setPadding(dp(c, if (r.reply) 96 else 8), dp(c, 8), dp(c, 8), dp(c, 8))
                (h as ButtonHolder).button.setOnClickListener { (r.p as Pages).loadMore(); changed() }
            }
            is Row.Loading -> (r.p as Pages).loadMore() // does nothing when it is loading already
            else -> {}
        }
    }

    private fun bindComment(h: CommentHolder, t: Thread, reply: Boolean) {
        val c = activity
        h.itemView.setPadding(dp(c, if (reply) 52 else 8), dp(c, 8), dp(c, 8), dp(c, if (t.hasReplies && !reply) 0 else 8))
        h.avatar.removeAllViews()
        h.avatar.addView(avatar(c, t.c.authorPhoto, t.c.authorName, 32))
        h.name.text = listOfNotNull(t.c.authorName, t.c.publishedDate).filter { it.isNotBlank() }.joinToString(" · ")
        h.message.text = t.c.message
        h.message.maxLines = if (t.expanded) Int.MAX_VALUE else COLLAPSED_LINES
        h.likes.text = t.c.likeCount
        h.likes.contentDescription = c.getString(R.string.comments_likes, t.c.likeCount)
        h.likes.visibility = if (t.c.likeCount.isNullOrBlank()) View.GONE else View.VISIBLE
        h.itemView.setOnClickListener { t.expanded = !t.expanded; h.message.maxLines = if (t.expanded) Int.MAX_VALUE else COLLAPSED_LINES }
    }

    private companion object {
        const val COLLAPSED_LINES = 6
        const val TITLE = 100
        const val EMPTY = 101
        const val COMMENT = 102
        const val BUTTON = 103
        const val LOADING = 104
        const val FAILED = 105
    }
}
