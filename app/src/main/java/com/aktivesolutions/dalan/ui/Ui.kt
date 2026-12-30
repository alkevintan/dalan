package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Subscriptions
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.R as MR
import java.lang.ref.WeakReference

/** Material 3 window size classes. They go by the window's width, not by orientation. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

internal fun widthClassOf(widthDp: Int) = when {
    widthDp < 600 -> WidthClass.COMPACT
    widthDp < 840 -> WidthClass.MEDIUM
    else -> WidthClass.EXPANDED
}

val Context.widthClass: WidthClass get() = widthClassOf(resources.configuration.screenWidthDp)

/** Space between the window edge (or the navigation rail) and the content. */
val Context.edgeMargin: Int get() = dp(this, if (widthClass == WidthClass.COMPACT) 16 else 24)

val Context.isLandscape: Boolean get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
internal fun row(c: Context) = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }

/** A TextView in one of the design's text styles. */
internal fun text(c: Context, sp: Float, color: Int = c.themeColor(R.attr.dalanTextPrimary), medium: Boolean = false) = TextView(c).apply {
    textSize = sp
    setTextColor(color)
    if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

internal fun TextView.oneLine() { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

private fun focusOutline(b: MaterialButton) {
    b.strokeWidth = dp(b.context, 3)
    b.strokeColor = ContextCompat.getColorStateList(b.context, R.color.focus_stroke)
}

/** 48dp icon button. Pass null for [tint] to keep the theme's icon colour. */
internal fun iconButton(c: Context, icon: Int, desc: Int, tint: Int? = null, onClick: (View) -> Unit) =
    MaterialButton(c, null, MR.attr.materialIconButtonStyle).apply {
        setIconResource(icon)
        iconSize = dp(c, 24)
        iconTint = ColorStateList.valueOf(tint ?: c.themeColor(R.attr.dalanTextSecondary))
        contentDescription = c.getString(desc)
        focusOutline(this)
        setOnClickListener(onClick)
    }

internal fun textButton(c: Context, label: CharSequence, onClick: (View) -> Unit) =
    MaterialButton(c, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply { text = label; focusOutline(this); setOnClickListener(onClick) }

internal fun tonalButton(c: Context, label: CharSequence, icon: Int = 0, onClick: (View) -> Unit) =
    MaterialButton(c, null, MR.attr.materialButtonTonalStyle).apply {
        text = label
        if (icon != 0) { setIconResource(icon); iconSize = dp(c, 18) }
        focusOutline(this)
        setOnClickListener(onClick)
    }

/** Subscribe, or Subscribed for a channel the account follows. Gone while signed out, or while the state isn't known. See [bindSubscribe]. */
internal fun subscribeButton(c: Context) = (tonalButton(c, "") {} as MaterialButton).apply { visibility = View.GONE }

internal fun bindSubscribe(b: MaterialButton, channelId: String?, name: String) {
    val c = b.context
    val on = Subscriptions[channelId]
    b.visibility = if (channelId != null && on != null && Repo.isSignedIn()) View.VISIBLE else View.GONE
    if (channelId == null || on == null) return
    b.setText(if (on) R.string.subscribed else R.string.subscribe)
    b.icon = if (on) ContextCompat.getDrawable(c, R.drawable.ic_check) else null
    b.iconSize = dp(c, 18)
    b.isSelected = on
    val fg = ColorStateList.valueOf(c.themeColor(if (on) MR.attr.colorOnSecondaryContainer else MR.attr.colorOnPrimary))
    b.backgroundTintList = ColorStateList.valueOf(c.themeColor(if (on) MR.attr.colorSecondaryContainer else androidx.appcompat.R.attr.colorPrimary))
    b.setTextColor(fg)
    b.iconTint = fg
    b.isEnabled = !Subscriptions.isBusy(channelId)
    b.alpha = if (b.isEnabled) 1f else 0.38f
    val app = c.applicationContext
    fun set(to: Boolean) = Subscriptions.set(channelId, to) { Toast.makeText(app, if (to) R.string.subscribe_failed else R.string.unsubscribe_failed, Toast.LENGTH_SHORT).show() }
    b.setOnClickListener {
        if (!on) set(true)
        else MaterialAlertDialogBuilder(c).setTitle(c.getString(R.string.unsubscribe_title, name)).setMessage(R.string.unsubscribe_sum)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.unsubscribe) { _, _ -> set(false) }.showSized(400)
    }
}

/** Material switch with a check mark on the handle when on. */
internal fun switchView(c: Context) = com.google.android.material.materialswitch.MaterialSwitch(c).apply {
    thumbIconDrawable = ContextCompat.getDrawable(c, R.drawable.switch_thumb)
}

/** 64dp bar with a Back button and a title. Extra views (avatar, actions) can be added to it. */
internal class TopBar(c: Context, icon: Int = R.drawable.ic_arrow_back, desc: Int = R.string.back, onBack: () -> Unit) : LinearLayout(c) {
    val title = text(c, 22f).apply { oneLine() }

    init {
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        val m = context.edgeMargin - dp(c, 12) // the 48dp button has 12dp of air around its icon
        setPadding(m, dp(c, 8), context.edgeMargin, dp(c, 8))
        addView(iconButton(c, icon, desc) { onBack() }, LayoutParams(dp(c, 48), dp(c, 48)))
        addView(title, LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(c, 4) })
        if (android.os.Build.VERSION.SDK_INT >= 28) title.isAccessibilityHeading = true
    }
}

/** The title of what takes the place of the info in the player, with a Close button. */
internal fun panelTitle(c: Context, title: Int, close: Int, onClose: () -> Unit) = row(c).apply {
    setPadding(dp(c, 8), dp(c, 4), 0, dp(c, 4))
    addView(text(c, 22f).apply {
        setText(title)
        if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }, LinearLayout.LayoutParams(0, WRAP, 1f))
    addView(iconButton(c, R.drawable.ic_close, close) { onClose() }, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
}

/** A round picture, or the first letters of [name] when there is none. */
internal fun avatar(c: Context, url: String?, name: String?, sizeDp: Int): View {
    val size = dp(c, sizeDp)
    val box = FrameLayout(c)
    box.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    val initial = name?.trim()?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString().orEmpty()
    val letter = text(c, sizeDp * 0.4f, c.themeColor(MR.attr.colorOnSecondaryContainer), medium = true)
    letter.text = initial
    letter.gravity = Gravity.CENTER
    letter.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.themeColor(MR.attr.colorSecondaryContainer)) }
    box.addView(letter, FrameLayout.LayoutParams(size, size))
    if (!url.isNullOrEmpty()) {
        val pic = ThumbView(c).apply { ratio = 1f; circle = true; placeholder = false }
        box.addView(pic, FrameLayout.LayoutParams(size, size))
        ImageLoader.load(pic, url, size, size)
    }
    box.minimumWidth = size
    return box
}

/** Tells screen readers that a custom row acts as a button. */
internal fun View.actAsButton() {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }
}

/** A row for menus and sheets: icon, label, at least 56dp high. */
internal fun menuRow(c: Context, icon: Int, label: CharSequence, onClick: () -> Unit): View = row(c).apply {
    minimumHeight = dp(c, 56)
    setPadding(dp(c, 24), dp(c, 8), dp(c, 24), dp(c, 8))
    setBackgroundResource(c.selectableRes())
    isFocusable = true
    addView(ImageView(c).apply { setImageDrawable(c.glyph(icon, c.themeColor(R.attr.dalanTextSecondary))) }, LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)))
    addView(text(c, 16f).apply { text = label }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(c, 16) })
    actAsButton()
    setOnClickListener { onClick() }
}

object Sheets {
    private var open: WeakReference<android.app.Dialog>? = null

    internal fun opened(d: android.app.Dialog) { open = WeakReference(d) }

    /** Closes the sheet or dialog on the screen. */
    fun dismissOpen() { open?.get()?.let { if (it.isShowing) it.dismiss() }; open = null }

    /** Phones get bottom sheets, larger windows get dialogs. */
    fun useSheet(c: Context) = c.widthClass == WidthClass.COMPACT

    fun bottomSheet(c: Context, content: View): BottomSheetDialog {
        val d = BottomSheetDialog(c)
        opened(d)
        val box = column(c)
        box.addView(View(c).apply { // drag handle
            background = GradientDrawable().apply { cornerRadius = dp(c, 2).toFloat(); setColor(c.themeColor(MR.attr.colorOnSurfaceVariant)) }
        }, LinearLayout.LayoutParams(dp(c, 32), dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(c, 14); bottomMargin = dp(c, 14) })
        box.addView(content)
        val scroll = androidx.core.widget.NestedScrollView(c)
        scroll.addView(box)
        scroll.setPadding(0, 0, 0, dp(c, 16))
        d.setContentView(scroll)
        d.behavior.skipCollapsed = true
        d.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        return d
    }

    /** A list of actions: a bottom sheet on phones, a dialog elsewhere. */
    fun menu(c: Context, title: Int, rows: List<Triple<Int, String, () -> Unit>>) {
        lateinit var dialog: android.app.Dialog
        val col = column(c)
        for ((icon, label, action) in rows) col.addView(menuRow(c, icon, label) { dialog.dismiss(); action() })
        if (useSheet(c)) {
            col.addView(text(c, 22f).apply { setText(title); setPadding(dp(c, 24), 0, dp(c, 24), dp(c, 8)) }, 0)
            dialog = bottomSheet(c, col).also { it.show() }
        } else dialog = MaterialAlertDialogBuilder(c).setTitle(title).setView(col).setNegativeButton(R.string.cancel, null).showSized(400)
    }

    /** One choice from a list: a bottom sheet on phones, a dialog elsewhere. */
    fun choose(c: Context, title: Int, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
        if (!useSheet(c)) { chooseDialog(c, title, labels, checked, onPick); return }
        lateinit var dialog: BottomSheetDialog
        val col = column(c)
        col.addView(text(c, 22f).apply { setText(title); setPadding(dp(c, 16), 0, dp(c, 16), dp(c, 8)) })
        col.addView(radioList(c, labels, checked, dp(c, 8)) { dialog.dismiss(); onPick(it) })
        dialog = bottomSheet(c, col)
        dialog.show()
    }

    fun chooseDialog(c: Context, title: Int, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
        lateinit var dialog: AlertDialog
        val list = radioList(c, labels, checked, dp(c, 16)) { dialog.dismiss(); onPick(it) }
        val scroll = ScrollView(c)
        scroll.addView(list)
        dialog = MaterialAlertDialogBuilder(c).setTitle(title).setView(scroll).setNegativeButton(R.string.cancel, null).showSized(400)
        // Long lists (languages) open at the current choice.
        list.getChildAt(checked)?.let { v -> scroll.post { scroll.scrollTo(0, (v.top - scroll.height / 2).coerceAtLeast(0)) } }
    }

    // Built here: the library's own single / multi choice lists only show their marks inside an AppCompatActivity.
    private fun radioList(c: Context, labels: List<String>, checked: Int, side: Int, onPick: (Int) -> Unit) = column(c).apply {
        setPadding(side, 0, side, 0)
        labels.forEachIndexed { i, label ->
            val b = MaterialRadioButton(c)
            b.isChecked = i == checked
            choiceRow(b, label)
            b.setOnClickListener { onPick(i) }
            addView(b, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    /** Check boxes for [checked], which is kept up to date. */
    fun checkList(c: Context, labels: List<String>, checked: BooleanArray): View = ScrollView(c).apply {
        addView(column(c).apply {
            setPadding(dp(c, 16), 0, dp(c, 16), 0)
            labels.forEachIndexed { i, label ->
                val b = MaterialCheckBox(c)
                choiceRow(b, label)
                b.isChecked = checked[i]
                b.setOnCheckedChangeListener { _, on -> checked[i] = on }
                addView(b, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        })
    }

    private fun choiceRow(b: CompoundButton, label: String) {
        b.text = label
        b.textSize = 16f
        b.minHeight = dp(b.context, 56)
        b.setPadding(dp(b.context, 8), 0, dp(b.context, 8), 0)
    }
}

/** Shows the dialog no wider than [maxDp] (plus the margin around it), so it does not stretch across a tablet. */
internal fun MaterialAlertDialogBuilder.showSized(maxDp: Int = 560): AlertDialog = create().also { it.showSized(maxDp) }

internal fun AlertDialog.showSized(maxDp: Int = 560) {
    show()
    Sheets.opened(this)
    val screen = context.resources.displayMetrics.widthPixels
    window?.setLayout(minOf(dp(context, maxDp + 48), screen), WRAP)
}

/** Shows or hides a loading indicator, waiting a moment first so quick loads do not flash. */
internal class DelayedLoader(private val view: View, private val delayMs: Long = 200) {
    private val show = Runnable { view.visibility = View.VISIBLE }
    var active = false
        private set

    init { view.visibility = View.GONE }

    fun set(on: Boolean) {
        if (on == active) return
        active = on
        view.removeCallbacks(show)
        if (on) view.postDelayed(show, delayMs) else view.visibility = View.GONE
    }
}

internal fun inflate(c: Context, layout: Int, parent: ViewGroup? = null): View = LayoutInflater.from(c).inflate(layout, parent, false)

internal fun Activity.alive() = !isFinishing && !isDestroyed
