package com.aktivesolutions.dalan.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.preference.ListPreference
import com.aktivesolutions.dalan.BuildConfig
import com.aktivesolutions.dalan.data.ContentLanguage
import com.aktivesolutions.dalan.data.Settings
import com.aktivesolutions.dalan.data.Updater
import android.content.Intent
import android.os.Bundle
import android.preference.Preference
import android.preference.PreferenceCategory
import android.preference.PreferenceFragment
import android.view.MenuItem
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.AiSlop
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Repo
import com.aktivesolutions.dalan.player.Codecs

class SettingsActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            fragmentManager.beginTransaction().replace(android.R.id.content, Frag()).commit()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    @Suppress("DEPRECATION")
    class Frag : PreferenceFragment() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            addPreferencesFromResource(R.xml.preferences)
            if (!Codecs.hasHardwareVp9) {
                val vp9 = findPreference("prefer_vp9")
                (findPreference("cat_playback") as? PreferenceCategory)?.removePreference(vp9)
            }
            setupContentLanguage()
            setupUpdates()
            setupAiSlop()
            findPreference("theme").setOnPreferenceChangeListener { _, _ ->
                // The new value is saved after this returns; restyle this screen once it has been.
                activity.window.decorView.post { (activity as? ThemedActivity)?.checkTheme() }
                true
            }
            findPreference("clear_cache").setOnPreferenceClickListener {
                ImageLoader.clearCaches()
                Toast.makeText(activity, R.string.pref_cache_cleared, Toast.LENGTH_SHORT).show()
                true
            }
            findPreference("account").setOnPreferenceClickListener {
                if (Repo.isSignedIn()) confirmSignOut() else startActivity(Intent(activity, SignInActivity::class.java))
                true
            }
            findPreference("filters").setOnPreferenceClickListener { startActivity(Intent(activity, FiltersActivity::class.java)); true }
            findPreference("about").setOnPreferenceClickListener { showAbout(); true }
        }

        private fun setupContentLanguage() {
            val lp = findPreference("content_language") as ListPreference
            val langs = ContentLanguage.labelled()
            lp.entries = (listOf(getString(R.string.language_auto)) + langs.map { it.second }).toTypedArray()
            lp.entryValues = (listOf("") + langs.map { it.first }).toTypedArray()
            lp.value = Settings.get(activity).contentLanguage // re-sync the selection now that the real list is set
            lp.setOnPreferenceChangeListener { _, v -> ContentLanguage.apply(v as String); true }
        }

        // ---- AI slop (opt-in) ----

        private fun setupAiSlop() {
            findPreference(AiSlop.KEY_ENABLED).setOnPreferenceChangeListener { pref, v ->
                if (v != true) return@setOnPreferenceChangeListener true
                // Opt-in: say what gets downloaded before anything is.
                AlertDialog.Builder(activity)
                    .setTitle(R.string.pref_slop_confirm_title)
                    .setMessage(R.string.pref_slop_confirm_msg)
                    .setPositiveButton(R.string.pref_slop_confirm_ok) { _, _ -> (pref as android.preference.CheckBoxPreference).isChecked = true }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
                false
            }
            (findPreference(AiSlop.KEY_TERMS) as android.preference.EditTextPreference).let { p ->
                if (p.text == null) p.text = AiSlop.DEFAULT_TERMS
                p.editText.setSingleLine(false)
                p.editText.minLines = 4
            }
            findPreference("ai_slop_status").setOnPreferenceClickListener { AiSlop.sync(force = true); refreshAiSlop(); true }
            findPreference("ai_slop_manage").setOnPreferenceClickListener { showSlopChoices(); true }
        }

        private val slopStatus: () -> Unit = { if (isAdded) refreshAiSlop() }

        private fun refreshAiSlop() {
            val p: Preference = findPreference("ai_slop_status") ?: return
            val err = AiSlop.lastError
            p.summary = when {
                AiSlop.syncing -> getString(R.string.slop_status_syncing)
                err != null -> getString(R.string.slop_status_error, err)
                AiSlop.listSize == 0 -> getString(R.string.slop_status_none)
                else -> getString(R.string.slop_status_ok,
                    java.text.NumberFormat.getIntegerInstance().format(AiSlop.listSize + AiSlop.warnSize),
                    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(AiSlop.lastSyncMs)))
            }
        }

        private fun showSlopChoices() {
            val ids = ArrayList<String>()
            val labels = ArrayList<String>()
            for ((id, name) in AiSlop.reportedChannels()) { ids.add(id); labels.add(getString(R.string.slop_manage_reported, name)) }
            for ((id, name) in AiSlop.allowedChannels()) { ids.add(id); labels.add(getString(R.string.slop_manage_allowed, name)) }
            val b = AlertDialog.Builder(activity).setTitle(R.string.pref_slop_manage)
                .setNeutralButton(R.string.slop_manage_suggest) { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/Override92/AiSList/issues/new?template=report-ai-channel.md")))
                    } catch (_: Exception) { }
                }
            if (ids.isEmpty()) {
                b.setMessage(R.string.slop_manage_empty).setPositiveButton(android.R.string.ok, null).show()
                return
            }
            val checked = BooleanArray(ids.size)
            b.setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                .setPositiveButton(R.string.slop_manage_remove) { _, _ -> AiSlop.forget(ids.filterIndexed { i, _ -> checked[i] }) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        override fun onStart() {
            super.onStart()
            AiSlop.statusListener = slopStatus
        }

        override fun onStop() {
            if (AiSlop.statusListener === slopStatus) AiSlop.statusListener = null
            super.onStop()
        }

        private var updateAction: io.reactivex.disposables.Disposable? = null
        private var checking: ProgressDialog? = null

        private fun setupUpdates() {
            findPreference("check_update").summary = getString(R.string.pref_current_version, BuildConfig.VERSION_NAME)
            findPreference("check_update").setOnPreferenceClickListener {
                checking?.dismiss()
                val d = ProgressDialog(activity).apply { setMessage(getString(R.string.update_checking)); setCancelable(true) }
                checking = d
                d.show()
                updateAction?.dispose()
                updateAction = Updater.check(activity).subscribe({ r ->
                    d.dismiss()
                    UpdateUi.showAvailable(activity, r, manual = true)
                }, {
                    d.dismiss()
                    Toast.makeText(activity, R.string.update_check_failed, Toast.LENGTH_LONG).show()
                }, {
                    d.dismiss()
                    Toast.makeText(activity, R.string.update_latest, Toast.LENGTH_SHORT).show()
                })
                d.setOnCancelListener { updateAction?.dispose() }
                true
            }
        }

        private var signOutAction: io.reactivex.disposables.Disposable? = null

        override fun onDestroy() {
            signOutAction?.dispose()
            updateAction?.dispose()
            checking?.dismiss()
            super.onDestroy()
        }

        override fun onResume() {
            super.onResume()
            refreshAccount()
            refreshFilters()
            refreshAiSlop()
        }

        private fun refreshFilters() {
            val p: Preference = findPreference("filters") ?: return
            p.summary = resources.getQuantityString(R.plurals.pref_filters_summary, Filters.activeCount(), Filters.activeCount())
        }

        private fun refreshAccount() {
            val p: Preference = findPreference("account") ?: return
            val acc = if (Repo.isSignedIn()) Repo.account() else null
            if (acc != null || Repo.isSignedIn()) {
                val name = acc?.name?.takeIf { it.isNotBlank() } ?: acc?.email?.takeIf { it.isNotBlank() } ?: ""
                p.title = if (name.isNotEmpty()) getString(R.string.pref_signed_in_as, name) else getString(R.string.signin_done_generic)
                p.summary = acc?.email?.takeIf { it.isNotBlank() && it != name } ?: getString(R.string.pref_sign_out)
            } else {
                p.setTitle(R.string.pref_sign_in)
                p.setSummary(R.string.pref_sign_in_sum)
            }
        }

        private fun confirmSignOut() {
            AlertDialog.Builder(activity)
                .setTitle(R.string.pref_sign_out_title)
                .setMessage(R.string.pref_sign_out_msg)
                .setPositiveButton(R.string.pref_sign_out) { _, _ ->
                    signOutAction?.dispose()
                    signOutAction = Repo.signOut().subscribe({ refreshAccount() }, { refreshAccount() })
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        private fun showAbout() {
            val sb = StringBuilder()
            fun append(title: String, path: String) {
                try {
                    val t = activity.assets.open(path).bufferedReader().use { it.readText() }
                    sb.append("\n\n==== ").append(title).append(" ====\n\n").append(t)
                } catch (_: Exception) { }
            }
            append("Dalan (LICENSE)", "LICENSE")
            append("THIRD_PARTY.md", "THIRD_PARTY.md")
            // Every bundled licence text (assets/licenses/*): MIT texts, EPL-1.0, Apache-2.0, commons-io, ...
            val names = try { activity.assets.list("licenses")?.sorted() ?: emptyList() } catch (_: Exception) { emptyList() }
            for (n in names) append(n, "licenses/$n")
            val text = if (sb.isEmpty()) "Dalan is MIT. See THIRD_PARTY.md in the source tree." else sb.toString().trimStart()
            val tv = TextView(activity)
            tv.text = text
            tv.textSize = 12f
            tv.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 8))
            val sv = ScrollView(activity)
            sv.addView(tv)
            AlertDialog.Builder(activity).setTitle(R.string.about).setView(sv).setPositiveButton(android.R.string.ok, null).show()
        }
    }
}
