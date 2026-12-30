package com.aktivesolutions.dalan.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aktivesolutions.dalan.BuildConfig
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.ContentLanguage
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.Updater
import com.aktivesolutions.dalan.player.Codecs
import com.google.android.material.R as MR
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import io.reactivex.disposables.Disposable
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/**
 * Settings, written straight to the default shared preferences that [Settings], [AiSlop] and [Filters] read. One list with
 * headings, or from 840dp a category list on the left and that category's settings on the right.
 */
class SettingsActivity : ThemedActivity() {
    private class Category(val key: String, val title: Int, val icon: Int, val summary: () -> String?, val build: LinearLayout.() -> Unit)

    private val prefs by lazy { Settings.get(this).prefs }
    private val categories by lazy {
        listOf(
            Category("account", R.string.pref_account, R.drawable.ic_person, { if (Repo.isSignedIn()) accountName() ?: getString(R.string.signin_done_generic) else getString(R.string.pref_not_signed_in) }) { account() },
            Category("appearance", R.string.pref_appearance, R.drawable.ic_palette, { choiceLabel("theme", "system", R.array.theme_entries, R.array.theme_values) }) { appearance() },
            Category("content", R.string.pref_content, R.drawable.ic_language, { languageLabel() }) { content() },
            Category("playback", R.string.pref_playback, R.drawable.ic_play_circle, { choiceLabel("max_quality", "720", R.array.quality_entries, R.array.quality_values) }) { playback() },
            Category("filters", R.string.pref_filters_cat, R.drawable.ic_filter, { filterSummary() }) { filters() },
            Category("updates", R.string.pref_updates_cat, R.drawable.ic_update, { getString(R.string.pref_current_version, BuildConfig.VERSION_NAME) }) { updates() },
        )
    }
    private var selected = "playback"
    private var twoPane = false
    private lateinit var listPane: LinearLayout
    private var detailPane: LinearLayout? = null
    /** Bring the rows' summaries, switches and enabled states up to date. */
    private val listRefreshers = ArrayList<() -> Unit>()
    private val detailRefreshers = ArrayList<() -> Unit>()
    private var refreshers = listRefreshers // where new rows register
    private var updateAction: Disposable? = null
    private var checking: android.app.Dialog? = null
    private var signOutAction: Disposable? = null
    private val slopStatus: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings)
        savedInstanceState?.getString("category")?.let { selected = it }
        twoPane = widthClass == WidthClass.EXPANDED

        val left = column(this)
        left.addView(TopBar(this) { finish() }.apply { title.setText(R.string.settings) })
        listPane = column(this)
        listPane.setPadding(0, 0, 0, dp(this, 16))
        left.addView(ScrollView(this).apply { id = R.id.settings_list; addView(listPane) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        if (twoPane) {
            val root = LinearLayout(this)
            val right = ScrollView(this)
            right.id = R.id.settings_detail
            right.setBackgroundColor(themeColor(MR.attr.colorSurfaceContainerLow))
            right.isFillViewport = true
            detailPane = column(this).also { right.addView(it); it.setPadding(0, 0, 0, dp(this, 16)) }
            root.addView(left, LinearLayout.LayoutParams(dp(this, 360), MATCH))
            root.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f))
            setContentView(root)
            buildCategoryList()
            showCategory(selected)
        } else {
            setContentView(left)
            for (c in categories) {
                listPane.addView(text(this, 14f, themeColor(R.attr.dalanAccent), medium = true).apply {
                    setText(c.title)
                    setPadding(edgeMargin, dp(context, 20), edgeMargin, dp(context, 4))
                    if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                })
                c.build(listPane)
            }
            listPane.divider()
            listPane.row(R.string.pref_clear_cache) { clearCache() }
            listPane.row(R.string.about) { showAbout() }
        }
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("category", selected)
    }

    override fun onStart() { super.onStart(); AiSlop.statusListener = slopStatus }

    override fun onStop() {
        if (AiSlop.statusListener === slopStatus) AiSlop.statusListener = null
        super.onStop()
    }

    override fun onResume() { super.onResume(); if (!recreating) refresh() }

    override fun onDestroy() {
        signOutAction?.dispose()
        updateAction?.dispose()
        checking?.dismiss()
        super.onDestroy()
    }

    private fun refresh() {
        listRefreshers.forEach { it() }
        detailRefreshers.forEach { it() }
    }

    // ------------------------------------------------------------------ two-pane category list

    private fun buildCategoryList() {
        for (c in categories) categoryRow(c.icon, c.title, c.summary, { selected == c.key }) { showCategory(c.key); refresh() }
        listPane.divider()
        categoryRow(R.drawable.ic_delete, R.string.pref_clear_cache, { null }, { false }) { clearCache() }
        categoryRow(R.drawable.ic_info, R.string.about, { null }, { false }) { showAbout() }
    }

    private fun categoryRow(icon: Int, label: Int, summary: () -> String?, isSelected: () -> Boolean, onClick: () -> Unit) {
        val row = row(this)
        row.isFocusable = true
        row.setPadding(dp(this, 16), dp(this, 8), dp(this, 16), dp(this, 8))
        val shape = GradientDrawable().apply { cornerRadius = dp(this@SettingsActivity, 16).toFloat() }
        val ripple = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.card_bg)!!
        row.background = LayerDrawable(arrayOf(shape, ripple))
        val glyph = ImageView(this)
        row.addView(glyph, LinearLayout.LayoutParams(dp(this, 24), dp(this, 24)))
        val texts = column(this)
        val t = text(this, 16f).apply { setText(label) }
        val s = text(this, 14f).apply { oneLine() }
        texts.addView(t); texts.addView(s)
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(this@SettingsActivity, 16) })
        row.setOnClickListener { onClick() }
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.isSelected = isSelected()
            }
        }
        listPane.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { leftMargin = dp(this@SettingsActivity, 12); rightMargin = leftMargin })
        listRefreshers.add {
            val on = isSelected()
            val sum = summary()
            row.minimumHeight = dp(this, if (sum == null) 56 else 72)
            shape.setColor(if (on) themeColor(MR.attr.colorSecondaryContainer) else 0)
            val fg = themeColor(if (on) MR.attr.colorOnSecondaryContainer else R.attr.dalanTextPrimary)
            val fg2 = themeColor(if (on) MR.attr.colorOnSecondaryContainer else R.attr.dalanTextSecondary)
            t.setTextColor(fg); s.setTextColor(fg2)
            glyph.setImageDrawable(glyph(icon, fg2))
            s.text = sum
            s.visibility = if (sum == null) View.GONE else View.VISIBLE
        }
    }

    private fun showCategory(key: String) {
        val pane = detailPane ?: return
        val c = categories.firstOrNull { it.key == key } ?: categories.first()
        selected = c.key
        pane.removeAllViews()
        detailRefreshers.clear()
        pane.addView(text(this, 22f).apply {
            setText(c.title)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(context, 64)
            setPadding(edgeMargin, dp(context, 8), edgeMargin, dp(context, 8))
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        refreshers = detailRefreshers
        c.build(pane)
        (pane.parent as ScrollView).scrollTo(0, 0)
    }

    // ------------------------------------------------------------------ rows

    private fun LinearLayout.divider() {
        addView(View(context).apply { setBackgroundColor(themeColor(MR.attr.colorOutlineVariant)) }, LinearLayout.LayoutParams(MATCH, dp(context, 1)).apply {
            leftMargin = edgeMargin; rightMargin = edgeMargin; topMargin = dp(context, 8); bottomMargin = dp(context, 8)
        })
    }

    /** Title, optional summary, optional trailing view. A row without [onClick] is plain text. */
    private fun LinearLayout.row(
        label: Int, summary: () -> CharSequence? = { null }, enabled: () -> Boolean = { true }, trailing: View? = null,
        title: () -> CharSequence = { getString(label) }, onClick: (() -> Unit)? = null,
    ): View {
        val c = this@SettingsActivity
        val r = row(c)
        r.minimumHeight = dp(c, 56)
        r.setPadding(edgeMargin, dp(c, 10), edgeMargin, dp(c, 10))
        val texts = column(c)
        val t = text(c, 16f)
        val s = text(c, 14f, themeColor(R.attr.dalanTextSecondary))
        texts.addView(t); texts.addView(s)
        r.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (trailing != null) r.addView(trailing, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(c, 16) })
        if (onClick != null) {
            r.setBackgroundResource(selectableRes())
            r.isFocusable = true
            r.setOnClickListener { onClick() }
            if (trailing !is MaterialSwitch) r.actAsButton()
        }
        addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
        refreshers.add {
            t.text = title()
            val sum = summary()
            s.text = sum
            s.visibility = if (sum.isNullOrEmpty()) View.GONE else View.VISIBLE
            val on = enabled()
            r.isEnabled = on
            r.alpha = if (on) 1f else 0.38f
        }
        return r
    }

    /** [before] can veto a change (and make it itself later). */
    private fun LinearLayout.switch(key: String, default: Boolean, label: Int, summary: Int = 0, enabled: () -> Boolean = { true }, before: (Boolean) -> Boolean = { true }) {
        val sw = switchView(this@SettingsActivity)
        sw.isClickable = false; sw.isFocusable = false // the whole row is the target
        sw.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val value = { prefs.getBoolean(key, default) }
        val r = row(label, { if (summary == 0) null else getString(summary) }, enabled, trailing = sw) {
            val now = !value()
            if (before(now)) { prefs.edit().putBoolean(key, now).apply(); refresh() }
        }
        r.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                info.isChecked = value()
            }
        }
        refreshers.add { sw.isChecked = value() }
    }

    private fun LinearLayout.choice(key: String, default: String, label: Int, entries: Int, values: Int, enabled: () -> Boolean = { true }, onChanged: () -> Unit = {}) {
        row(label, { choiceLabel(key, default, entries, values) }, enabled) {
            pick(label, resources.getStringArray(entries).asList(), resources.getStringArray(values).asList(), key, default, onChanged)
        }
    }

    private fun pick(title: Int, labels: List<String>, values: List<String>, key: String, default: String, onChanged: () -> Unit) {
        Sheets.chooseDialog(this, title, labels, values.indexOf(prefs.getString(key, default) ?: default)) { i ->
            prefs.edit().putString(key, values[i]).apply()
            refresh()
            onChanged()
        }
    }

    private fun choiceLabel(key: String, default: String, entries: Int, values: Int): String? =
        resources.getStringArray(entries).getOrNull(resources.getStringArray(values).indexOf(prefs.getString(key, default) ?: default))

    // ------------------------------------------------------------------ categories

    private fun accountName(): String? = Repo.account()?.let { a -> a.name?.takeIf { it.isNotBlank() } ?: a.email?.takeIf { it.isNotBlank() } }

    private fun LinearLayout.account() {
        row(R.string.pref_sign_in, {
            if (!Repo.isSignedIn()) getString(R.string.pref_sign_in_sum)
            else Repo.account()?.email?.takeIf { it.isNotBlank() && it != accountName() } ?: getString(R.string.pref_sign_out)
        }, title = {
            if (!Repo.isSignedIn()) getString(R.string.pref_sign_in)
            else accountName()?.let { getString(R.string.pref_signed_in_as, it) } ?: getString(R.string.signin_done_generic)
        }) { if (Repo.isSignedIn()) confirmSignOut() else startActivity(Intent(context, SignInActivity::class.java)) }
        switch("save_history", true, R.string.pref_history, R.string.pref_history_sum, enabled = { Repo.isSignedIn() })
    }

    private fun LinearLayout.appearance() =
        choice("theme", "system", R.string.pref_theme, R.array.theme_entries, R.array.theme_values) { checkTheme() }

    private fun languageLabel(): String {
        val tag = Settings.get(this).contentLanguage
        return ContentLanguage.labelled().firstOrNull { it.first == tag }?.second ?: getString(R.string.language_auto)
    }

    private fun countryLabel(): String {
        val code = Settings.get(this).contentCountry
        return ContentLanguage.labelledCountries().firstOrNull { it.first == code }?.second ?: getString(R.string.language_auto)
    }

    private fun applyLocale() = Settings.get(this).let { ContentLanguage.apply(it.contentLanguage, it.contentCountry) }

    private fun LinearLayout.content() {
        row(R.string.pref_content_language, { languageLabel() }) {
            val langs = ContentLanguage.labelled()
            pick(R.string.pref_content_language, listOf(getString(R.string.language_auto)) + langs.map { it.second }, listOf("") + langs.map { it.first },
                "content_language", "") { applyLocale() }
        }
        row(R.string.pref_country, { countryLabel() }) {
            val countries = ContentLanguage.labelledCountries()
            pick(R.string.pref_country, listOf(getString(R.string.language_auto)) + countries.map { it.second }, listOf("") + countries.map { it.first },
                "content_country", "") { applyLocale() }
        }
        addView(text(this@SettingsActivity, 14f, themeColor(R.attr.dalanTextSecondary)).apply {
            setText(R.string.pref_country_note)
            setPadding(edgeMargin, dp(context, 4), edgeMargin, dp(context, 8))
        })
    }

    private fun LinearLayout.playback() {
        choice("max_quality", "720", R.string.pref_max_quality, R.array.quality_entries, R.array.quality_values)
        switch("allow_60fps", false, R.string.pref_allow_60, R.string.pref_allow_60_sum)
        if (Codecs.hasHardwareVp9) switch("prefer_vp9", false, R.string.pref_prefer_vp9, R.string.pref_prefer_vp9_sum)
        switch("background_play", true, R.string.pref_bg, R.string.pref_bg_sum)
        if (PipUi.isSupported(this@SettingsActivity)) switch("pip", true, R.string.pref_pip, R.string.pref_pip_sum)
        switch("autoplay_next", true, R.string.pref_autoplay)
        choice("caption_lang", "off", R.string.pref_caption_lang, R.array.caption_entries, R.array.caption_values)
    }

    private fun filterSummary() = resources.getQuantityString(R.plurals.pref_filters_summary, Filters.activeCount(), Filters.activeCount())

    private fun LinearLayout.filters() {
        val c = this@SettingsActivity
        switch("filters_enabled", true, R.string.pref_filters_enabled, R.string.pref_filters_enabled_sum)
        row(R.string.pref_filters_manage, { filterSummary() }, trailing = ImageView(c).apply {
            setImageDrawable(glyph(R.drawable.ic_chevron_right, themeColor(R.attr.dalanTextSecondary)))
        }) { startActivity(Intent(c, FiltersActivity::class.java)) }
        divider()
        val slopOn = { AiSlop.enabled }
        switch(AiSlop.KEY_ENABLED, false, R.string.pref_slop, R.string.pref_slop_sum) { on ->
            if (on) confirmSlop()
            !on
        }
        choice(AiSlop.KEY_LEVEL, AiSlop.LEVEL_LIST, R.string.pref_slop_level, R.array.slop_level_entries, R.array.slop_level_values, slopOn)
        row(R.string.pref_slop_status, { slopSummary() }, slopOn) { AiSlop.sync(force = true); refresh() }
        row(R.string.pref_slop_terms, { getString(R.string.pref_slop_terms_sum) }, slopOn) { editSlopTerms() }
        row(R.string.pref_slop_manage, enabled = slopOn) { showSlopChoices() }
    }

    private fun LinearLayout.updates() {
        row(R.string.pref_check_update, { getString(R.string.pref_current_version, BuildConfig.VERSION_NAME) }) { checkForUpdate() }
        switch("auto_update_check", true, R.string.pref_auto_update)
    }

    // ------------------------------------------------------------------ actions

    private fun clearCache() {
        ImageLoader.clearCaches()
        Toast.makeText(this, R.string.pref_cache_cleared, Toast.LENGTH_SHORT).show()
    }

    /** Opt-in: say what gets downloaded before anything is. */
    private fun confirmSlop() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pref_slop_confirm_title)
            .setMessage(R.string.pref_slop_confirm_msg)
            .setPositiveButton(R.string.pref_slop_confirm_ok) { _, _ -> prefs.edit().putBoolean(AiSlop.KEY_ENABLED, true).apply(); refresh() }
            .setNegativeButton(R.string.cancel, null)
            .showSized()
    }

    private fun slopSummary(): String {
        val err = AiSlop.lastError
        return when {
            AiSlop.syncing -> getString(R.string.slop_status_syncing)
            err != null -> getString(R.string.slop_status_error, err)
            AiSlop.listSize == 0 -> getString(R.string.slop_status_none)
            else -> getString(R.string.slop_status_ok, NumberFormat.getIntegerInstance().format(AiSlop.listSize + AiSlop.warnSize),
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(AiSlop.lastSyncMs)))
        }
    }

    private fun editSlopTerms() {
        val til = TextInputLayout(this)
        til.helperText = getString(R.string.filter_terms_hint)
        val edit = TextInputEditText(til.context)
        edit.setText(prefs.getString(AiSlop.KEY_TERMS, null) ?: AiSlop.DEFAULT_TERMS)
        edit.minLines = 4
        edit.maxLines = 10
        edit.gravity = Gravity.TOP or Gravity.START
        til.addView(edit)
        val box = column(this)
        box.setPadding(dp(this, 24), dp(this, 8), dp(this, 24), 0)
        box.addView(til)
        MaterialAlertDialogBuilder(this).setTitle(R.string.pref_slop_terms).setView(box)
            .setPositiveButton(R.string.filter_save) { _, _ -> prefs.edit().putString(AiSlop.KEY_TERMS, edit.text.toString()).apply() }
            .setNegativeButton(R.string.cancel, null)
            .showSized()
    }

    private fun showSlopChoices() {
        val ids = ArrayList<String>()
        val labels = ArrayList<String>()
        for ((id, name) in AiSlop.reportedChannels()) { ids.add(id); labels.add(getString(R.string.slop_manage_reported, name)) }
        for ((id, name) in AiSlop.allowedChannels()) { ids.add(id); labels.add(getString(R.string.slop_manage_allowed, name)) }
        val b = MaterialAlertDialogBuilder(this).setTitle(R.string.pref_slop_manage)
            .setNeutralButton(R.string.slop_manage_suggest) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Override92/AiSList/issues/new?template=report-ai-channel.md")))
                } catch (_: Exception) { }
            }
        if (ids.isEmpty()) {
            b.setMessage(R.string.slop_manage_empty).setPositiveButton(android.R.string.ok, null).showSized()
            return
        }
        val checked = BooleanArray(ids.size)
        b.setView(Sheets.checkList(this, labels, checked))
            .setPositiveButton(R.string.slop_manage_remove) { _, _ -> AiSlop.forget(ids.filterIndexed { i, _ -> checked[i] }) }
            .setNegativeButton(R.string.cancel, null)
            .showSized()
    }

    private fun checkForUpdate() {
        checking?.dismiss()
        val d = UpdateUi.busyDialog(this, R.string.update_checking)
        checking = d
        updateAction?.dispose()
        updateAction = Updater.check(this).subscribe({ r ->
            d.dismiss()
            UpdateUi.showAvailable(this, r)
        }, {
            d.dismiss()
            Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_LONG).show()
        }, {
            d.dismiss()
            Toast.makeText(this, R.string.update_latest, Toast.LENGTH_SHORT).show()
        })
        d.setOnCancelListener { updateAction?.dispose() }
    }

    private fun confirmSignOut() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pref_sign_out_title)
            .setMessage(R.string.pref_sign_out_msg)
            .setPositiveButton(R.string.pref_sign_out) { _, _ ->
                signOutAction?.dispose()
                signOutAction = Repo.signOut().subscribe({ refresh() }, { refresh() })
            }
            .setNegativeButton(R.string.cancel, null)
            .showSized()
    }

    private fun showAbout() {
        val sb = StringBuilder()
        fun append(title: String, path: String) {
            try {
                val t = assets.open(path).bufferedReader().use { it.readText() }
                sb.append("\n\n==== ").append(title).append(" ====\n\n").append(t)
            } catch (_: Exception) { }
        }
        append("Dalan (LICENSE)", "LICENSE")
        append("THIRD_PARTY.md", "THIRD_PARTY.md")
        // Every bundled licence text (assets/licenses/*): MIT texts, EPL-1.0, Apache-2.0, commons-io, ...
        val names = try { assets.list("licenses")?.sorted() ?: emptyList() } catch (_: Exception) { emptyList() }
        for (n in names) append(n, "licenses/$n")
        val tv = text(this, 12f)
        tv.text = if (sb.isEmpty()) "Dalan is MIT. See THIRD_PARTY.md in the source tree." else sb.toString().trimStart()
        tv.setPadding(dp(this, 24), dp(this, 8), dp(this, 24), dp(this, 8))
        val sv = ScrollView(this)
        sv.addView(tv)
        MaterialAlertDialogBuilder(this).setTitle(R.string.about).setView(sv).setPositiveButton(android.R.string.ok, null).showSized()
    }
}
