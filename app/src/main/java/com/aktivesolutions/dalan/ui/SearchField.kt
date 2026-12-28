package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.google.android.material.R as MR
import com.google.android.material.search.SearchBar
import io.reactivex.disposables.Disposable

/**
 * The always visible Material search bar and the editor it opens: a panel over the bar with up to eight suggestions, or the
 * whole screen on phones. (The library's own SearchView is always full screen, so it isn't used.)
 */
class SearchField(
    private val activity: Activity,
    private val hint: String = activity.getString(R.string.search_hint),
    private val suggests: Boolean = true,
    private val onSubmit: (String) -> Unit,
) {
    val bar = (inflate(activity, R.layout.search_bar) as SearchBar).also { it.hint = hint }

    /** The user left the editor without searching. */
    var onCancel: () -> Unit = {}

    /** What the bar shows and the editor starts with. */
    var query: String = ""
        set(v) { field = v; bar.setText(v) }

    val isOpen: Boolean get() = overlay != null

    private var overlay: FrameLayout? = null
    private var input: EditText? = null
    private var suggestions: LinearLayout? = null
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var action: Disposable? = null

    init {
        bar.setOnClickListener { open() }
    }

    fun open() {
        if (isOpen) return
        val c: Context = activity
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val full = c.widthClass == WidthClass.COMPACT
        val o = FrameLayout(c)
        o.isClickable = true // nothing below may be tapped
        val panel = column(c)
        panel.background = GradientDrawable().apply {
            setColor(c.themeColor(MR.attr.colorSurfaceContainerHigh))
            if (!full) cornerRadius = dp(c, 28).toFloat()
        }
        panel.isClickable = true

        val head = row(c)
        head.setPadding(dp(c, 4), 0, dp(c, 4), 0)
        head.addView(iconButton(c, R.drawable.ic_arrow_back, R.string.back) { cancel() }, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
        val e = EditText(c)
        e.background = null
        e.hint = hint
        e.setTextColor(c.themeColor(R.attr.dalanTextPrimary))
        e.setHintTextColor(c.themeColor(R.attr.dalanTextSecondary))
        e.textSize = 16f
        e.setSingleLine()
        e.inputType = InputType.TYPE_CLASS_TEXT
        e.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        e.setPadding(dp(c, 8), 0, dp(c, 8), 0)
        head.addView(e, LinearLayout.LayoutParams(0, MATCH, 1f))
        val clear = iconButton(c, R.drawable.ic_close, R.string.clear) { e.setText("") }
        head.addView(clear, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
        panel.addView(head, LinearLayout.LayoutParams(MATCH, dp(c, 56)))
        // Without suggestions the panel is just this row, and a line would cut across its round corners.
        if (full || suggests) panel.addView(View(c).apply { setBackgroundColor(c.themeColor(MR.attr.colorOutline)) }, LinearLayout.LayoutParams(MATCH, 1.coerceAtLeast(dp(c, 1))))
        val list = column(c)
        val scroll = ScrollView(c)
        scroll.addView(list)
        panel.addView(scroll, LinearLayout.LayoutParams(MATCH, if (full) 0 else WRAP, if (full) 1f else 0f))

        if (full) o.addView(panel, FrameLayout.LayoutParams(MATCH, MATCH))
        else {
            o.setBackgroundColor(0x52000000)
            o.setOnClickListener { cancel() }
            // Over the bar it was opened from.
            val at = IntArray(2); val origin = IntArray(2)
            bar.getLocationInWindow(at); root.getLocationInWindow(origin)
            o.addView(panel, FrameLayout.LayoutParams(bar.width.coerceAtLeast(dp(c, 360)), WRAP, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = at[0] - origin[0]
                topMargin = (at[1] - origin[1]).coerceAtLeast(0)
                bottomMargin = dp(c, 8)
            })
        }
        root.addView(o, FrameLayout.LayoutParams(MATCH, MATCH))
        overlay = o; input = e; suggestions = list

        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                clear.visibility = if (s.isEmpty()) View.INVISIBLE else View.VISIBLE
                suggest(s.toString())
            }
        })
        e.setOnEditorActionListener { _, _, event ->
            // The Enter key of a hardware keyboard reports both down and up here.
            if (event == null || event.action == android.view.KeyEvent.ACTION_DOWN) submit(e.text.toString())
            true
        }
        e.setText(query)
        if (query.isEmpty()) clear.visibility = View.INVISIBLE
        e.setSelection(e.text.length)
        e.requestFocus()
        e.post { imm()?.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT) }
    }

    /** @return false when the editor was not open (so Back should do its usual thing) */
    fun close(): Boolean {
        val o = overlay ?: return false
        cancelSuggest()
        imm()?.hideSoftInputFromWindow(o.windowToken, 0)
        (o.parent as? ViewGroup)?.removeView(o)
        overlay = null; input = null; suggestions = null
        return true
    }

    /** Closes the editor for the user. @return false when it was not open */
    fun cancel(): Boolean = close().also { if (it) onCancel() }

    fun dispose() = cancelSuggest()

    private fun imm() = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private fun submit(q: String) {
        val s = q.trim()
        if (s.isEmpty()) return
        close()
        onSubmit(s)
    }

    private fun cancelSuggest() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        action?.dispose()
    }

    private fun suggest(text: String) {
        cancelSuggest()
        if (!suggests) return
        if (text.trim().length < 2) { suggestions?.removeAllViews(); return }
        val r = Runnable { action = Repo.suggest(text).subscribe({ showSuggestions(it) }, { }) }
        pending = r
        handler.postDelayed(r, 250)
    }

    internal fun showSuggestions(tags: List<String>) {
        val list = suggestions ?: return
        list.removeAllViews()
        for (t in tags.take(8)) list.addView(menuRow(activity, R.drawable.ic_search, t) { submit(t) }.apply {
            setPadding(dp(activity, 16), 0, dp(activity, 16), 0)
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}
