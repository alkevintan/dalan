package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.loadingindicator.LoadingIndicator
import com.liskovsoft.mediaserviceinterfaces.data.ChatItem
import io.reactivex.Observable
import io.reactivex.disposables.Disposable

/**
 * The chat of a live stream (read only): a title with a Close button, then the messages with the newest at the top, so the
 * list stays still while it is read further down. Runs between [start] and [stop].
 */
internal class ChatAdapter(
    private val activity: Activity,
    private val key: String,
    private val load: (String) -> Observable<List<ChatItem>> = Repo::liveChat,
    /** The user is at the top of the list, and wants to see what comes in. */
    private val atTop: () -> Boolean,
    private val toTop: () -> Unit,
    private val onClose: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val messages = ArrayDeque<ChatItem>() // newest first
    private val ids = HashSet<String>()
    private var action: Disposable? = null
    private var ended = false

    val isRunning get() = action?.isDisposed == false

    fun start() {
        if (isRunning || ended) return
        action = load(key).subscribe({ add(it) }, { end() }, { end() })
    }

    fun stop() { action?.dispose(); action = null }

    private fun end() { ended = true; notifyItemChanged(STATE_ROW) }

    private fun add(batch: List<ChatItem>) {
        // Starting again repeats the latest messages. Some entries are no messages: joins, banners, gifts.
        val fresh = batch.filter { !it.message.isNullOrBlank() && ids.add(it.id ?: return@filter false) }.takeLast(MAX)
        if (fresh.isEmpty()) return
        val follow = atTop()
        if (messages.isEmpty()) notifyItemRemoved(STATE_ROW)
        for (m in fresh) messages.addFirst(m)
        notifyItemRangeInserted(1, fresh.size)
        val over = messages.size - MAX
        if (over > 0) {
            repeat(over) { ids.remove(messages.removeLast().id) }
            notifyItemRangeRemoved(1 + messages.size, over)
        }
        if (follow) toTop()
    }

    // Row 0 is the title. Without messages, row 1 says what is going on.
    override fun getItemCount() = 1 + messages.size.coerceAtLeast(1)

    override fun getItemViewType(position: Int) = if (position == 0) TITLE else if (messages.isEmpty()) STATE else MESSAGE

    private class Plain(v: android.view.View) : RecyclerView.ViewHolder(v)
    private class StateHolder(v: android.view.View, val loader: android.view.View, val text: TextView) : RecyclerView.ViewHolder(v)
    private class MessageHolder(v: android.view.View, val avatar: FrameLayout, val text: TextView) : RecyclerView.ViewHolder(v) { var face: String? = null }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = activity
        val full = RecyclerView.LayoutParams(MATCH, WRAP)
        return when (viewType) {
            TITLE -> Plain(panelTitle(c, R.string.live_chat, R.string.live_chat_close, onClose).apply { layoutParams = full })
            STATE -> {
                val box = FrameLayout(c)
                val loader = LoadingIndicator(c)
                val t = text(c, 16f, c.themeColor(R.attr.dalanTextSecondary)).apply { setText(R.string.live_chat_ended) }
                box.addView(loader, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                box.addView(t, FrameLayout.LayoutParams(MATCH, WRAP).apply { leftMargin = dp(c, 8); topMargin = dp(c, 16) })
                box.layoutParams = full
                StateHolder(box, loader, t)
            }
            else -> {
                val box = row(c)
                box.gravity = Gravity.TOP
                box.setPadding(dp(c, 8), dp(c, 6), dp(c, 8), dp(c, 6))
                val face = FrameLayout(c)
                box.addView(face, LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)))
                val t = text(c, 14f)
                box.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(c, 12) })
                box.layoutParams = full
                MessageHolder(box, face, t)
            }
        }
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        if (h is StateHolder) {
            h.loader.visibility = if (ended) android.view.View.GONE else android.view.View.VISIBLE
            h.text.visibility = if (ended) android.view.View.VISIBLE else android.view.View.GONE
        }
        if (h !is MessageHolder) return
        val m = messages[position - 1]
        val name = m.authorName.orEmpty()
        h.text.text = SpannableStringBuilder(name).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(activity.themeColor(R.attr.dalanTextSecondary)), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("  ").append(m.message)
        }
        val face = "$name|${m.authorPhoto}"
        if (h.face != face) {
            h.face = face
            h.avatar.removeAllViews()
            h.avatar.addView(avatar(activity, m.authorPhoto, name, 24))
        }
    }

    internal companion object {
        /** Messages kept. */
        const val MAX = 200
        private const val STATE_ROW = 1
        private const val TITLE = 200
        private const val STATE = 201
        private const val MESSAGE = 202
    }
}
