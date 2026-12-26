package com.aktivesolutions.dalan.ui

import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.aktivesolutions.dalan.R
import com.aktivesolutions.dalan.data.FilterRule
import com.aktivesolutions.dalan.data.Filters
import com.aktivesolutions.dalan.data.Scope
import com.aktivesolutions.dalan.data.parseTerms
import com.google.android.material.R as MR
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.UUID

/** Add / edit one [FilterRule]: a dialog, or the whole screen on phones. */
object FilterEditDialog {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    fun displayName(c: Context, r: FilterRule): String =
        if (r.id == Filters.BLOCKED_ID) c.getString(R.string.filter_blocked_channels) else r.name

    fun confirmDelete(context: Context, r: FilterRule, onDeleted: () -> Unit) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.filter_delete_title)
            .setMessage(context.getString(R.string.filter_delete_msg, displayName(context, r)))
            .setPositiveButton(R.string.delete) { _, _ -> Filters.delete(r.id); onDeleted() }
            .setNegativeButton(R.string.cancel, null)
            .showSized()
    }

    /**
     * @param existing the rule to edit, or null to create one
     * @param prefill text for the name and words of a new rule (e.g. a video title); selected so it can be trimmed
     * @param onSaved called after the rule was saved or deleted
     */
    fun show(context: Context, existing: FilterRule?, prefill: String? = null, onSaved: () -> Unit) {
        val form = Form(context, existing, prefill)
        val title = if (existing == null) R.string.filter_add else R.string.filter_edit
        val scroll = ScrollView(context)
        scroll.addView(form.view)
        val dialog: Dialog
        val delete = { d: Dialog -> confirmDelete(context, existing!!) { d.dismiss(); onSaved() } }
        val save = { d: Dialog -> if (form.save()) { d.dismiss(); onSaved() } }

        if (context.widthClass == WidthClass.COMPACT) {
            val d = Dialog(context, R.style.ThemeOverlay_Dalan_FullScreenDialog)
            val root = column(context)
            root.setBackgroundColor(context.themeColor(MR.attr.colorSurface))
            val bar = TopBar(context, R.drawable.ic_close, R.string.close) { d.dismiss() }
            bar.title.setText(title)
            bar.addView(textButton(context, context.getString(R.string.filter_save)) { save(d) }, LinearLayout.LayoutParams(WRAP, dp(context, 48)))
            root.addView(bar)
            root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
            if (existing != null) {
                val b = textButton(context, context.getString(R.string.delete)) { delete(d) }
                b.setTextColor(context.themeColor(androidx.appcompat.R.attr.colorError))
                form.view.addView(b, LinearLayout.LayoutParams(WRAP, dp(context, 48)).apply { topMargin = dp(context, 16); leftMargin = -b.paddingLeft })
            }
            d.setContentView(root)
            d.window?.setLayout(MATCH, MATCH)
            dialog = d
            d.show()
        } else {
            val b = MaterialAlertDialogBuilder(context).setTitle(title).setView(scroll)
                .setPositiveButton(R.string.filter_save, null) // wired below so a validation error keeps the dialog open
                .setNegativeButton(R.string.cancel, null)
            if (existing != null) b.setNeutralButton(R.string.delete, null)
            val d = b.create()
            d.setCanceledOnTouchOutside(false) // a stray tap must not lose what was typed
            d.showSized()
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(d) }
            d.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
                setTextColor(context.themeColor(androidx.appcompat.R.attr.colorError))
                setOnClickListener { delete(d) }
            }
            dialog = d
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            if (existing == null) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        if (existing == null) form.focusTerms(selectAll = !prefill.isNullOrEmpty())
    }

    private class Form(private val context: Context, private val existing: FilterRule?, prefill: String?) {
        val view = column(context)
        private val name: TextInputEditText
        private val terms: TextInputEditText
        private var scope = existing?.scope ?: Scope.BOTH
        private val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
        private val expiry = chips()
        /** Days from now, or [NEVER] / [ON_DATE]. */
        private var expiryDays = if (existing?.expiresAt != null) ON_DATE else NEVER
        private var date: Long? = existing?.expiresAt
        private val channels = LinkedHashMap<String, String>().apply { existing?.channelIds?.let { putAll(it) } }
        private val channelChips = chips()

        init {
            val m = if (context.widthClass == WidthClass.COMPACT) context.edgeMargin else dp(context, 24)
            view.setPadding(m, dp(context, 8), m, dp(context, 8))

            val nameBox = TextInputLayout(context)
            nameBox.hint = context.getString(R.string.filter_name_hint)
            name = TextInputEditText(nameBox.context)
            name.setSingleLine()
            name.setText(existing?.name ?: prefill ?: "")
            nameBox.addView(name)
            view.addView(nameBox)

            val termsBox = TextInputLayout(context)
            termsBox.hint = context.getString(R.string.filter_terms_label)
            termsBox.helperText = context.getString(R.string.filter_terms_hint)
            terms = TextInputEditText(termsBox.context)
            terms.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            terms.minLines = 3
            terms.gravity = Gravity.TOP or Gravity.START
            terms.setText(existing?.terms?.joinToString("\n") ?: prefill ?: "")
            termsBox.addView(terms)
            view.addView(termsBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(context, 12) })

            label(R.string.filter_scope_label)
            val scopes = chips()
            for ((s, res) in listOf(Scope.BOTH to R.string.filter_scope_both, Scope.TITLE to R.string.filter_scope_title, Scope.CHANNEL to R.string.filter_scope_channel))
                scopes.addView(chip(context.getString(res), scope == s) { scope = s })
            view.addView(scopes)

            label(R.string.filter_expiry_label)
            fillExpiry()
            view.addView(expiry)

            if (channels.isNotEmpty()) { // each blocked channel can be removed here
                label(R.string.filter_blocked_label)
                channelChips.isSingleSelection = false
                channelChips.isSelectionRequired = false
                for ((id, nm) in channels.entries.toList()) channelChips.addView((inflate(context, R.layout.chip_filter) as Chip).apply {
                    text = nm
                    isCheckable = false
                    isCloseIconVisible = true
                    closeIconContentDescription = "${context.getString(R.string.filter_remove_channel)}: $nm"
                    val remove = View.OnClickListener { channels.remove(id); channelChips.removeView(this) }
                    setOnCloseIconClickListener(remove)
                })
                view.addView(channelChips)
            }
        }

        fun focusTerms(selectAll: Boolean) { terms.requestFocus(); if (selectAll) terms.selectAll() }

        private fun chips() = ChipGroup(context).apply { isSingleSelection = true; isSelectionRequired = true }

        private fun label(res: Int) = view.addView(text(context, 14f, context.themeColor(R.attr.dalanTextSecondary), medium = true).apply {
            setText(res); setPadding(0, dp(context, 16), 0, dp(context, 4))
        })

        private fun chip(label: String, on: Boolean, onPick: () -> Unit) = (inflate(context, R.layout.chip_filter) as Chip).apply {
            id = View.generateViewId()
            text = label
            isCheckable = true
            isChecked = on
            setOnClickListener { onPick() }
        }

        private fun fillExpiry() {
            expiry.removeAllViews()
            for ((days, res) in listOf(NEVER to R.string.filter_expiry_never, 7 to R.string.filter_expiry_week, 30 to R.string.filter_expiry_month, 90 to R.string.filter_expiry_3months))
                expiry.addView(chip(context.getString(res), expiryDays == days) { expiryDays = days })
            // After cancelling the date picker the previous choice is selected again.
            expiry.addView(chip(context.getString(R.string.filter_expiry_pick), false) { pickDate() })
            date?.let {
                val res = if (it <= System.currentTimeMillis()) R.string.filter_expiry_expired_on else R.string.filter_expiry_until
                expiry.addView(chip(context.getString(res, df.format(Date(it))), expiryDays == ON_DATE) { expiryDays = ON_DATE })
            }
        }

        private fun pickDate() {
            val c = Calendar.getInstance().apply { timeInMillis = date ?: (System.currentTimeMillis() + 7 * DAY_MS) }
            val d = DatePickerDialog(context, { _, y, m, day ->
                val end = Calendar.getInstance().apply { set(y, m, day, 23, 59, 59); set(Calendar.MILLISECOND, 0) }
                date = end.timeInMillis
                expiryDays = ON_DATE
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
            d.datePicker.minDate = System.currentTimeMillis()
            d.setOnDismissListener { fillExpiry() }
            d.show()
            // The platform dialog does not pick up the theme's button colour.
            for (b in listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE)) d.getButton(b)?.setTextColor(context.themeColor(R.attr.dalanAccent))
        }

        /** @return false (with a message) when there is nothing to hide */
        fun save(): Boolean {
            val list = parseTerms(terms.text.toString())
            if (list.isEmpty() && channels.isEmpty()) {
                Toast.makeText(context, R.string.filter_need_something, Toast.LENGTH_SHORT).show()
                return false
            }
            val rule = FilterRule(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = name.text.toString().trim().ifEmpty { list.firstOrNull() ?: existing?.name ?: "" },
                terms = list,
                scope = scope,
                channelIds = channels.toMap(),
                enabled = existing?.enabled ?: true,
                expiresAt = when (expiryDays) {
                    NEVER -> null
                    ON_DATE -> date
                    else -> System.currentTimeMillis() + expiryDays * DAY_MS
                },
            )
            if (existing == null) Filters.add(rule) else Filters.update(rule)
            return true
        }
    }

    private const val NEVER = -1
    private const val ON_DATE = -2
}
