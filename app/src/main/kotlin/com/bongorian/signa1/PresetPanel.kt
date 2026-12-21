package com.bongorian.signa1

import android.app.AlertDialog
import android.app.Dialog
import android.content.SharedPreferences
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.edit

/** A separate file keeps the preset library out of high-frequency camera preference writes. */
internal class PresetStore(private val prefs: SharedPreferences) {
    fun entries() = prefs.all.entries.mapNotNull { (name, value) ->
        (value as? String)?.let { name to it }
    }.sortedBy { it.first.lowercase() }

    fun save(name: String, look: Look) = prefs.edit { putString(name, look.encode()) }
    fun rename(name: String, next: String) {
        val stored = prefs.getString(name, null) ?: return
        prefs.edit { remove(name); putString(next, stored) }
    }
    fun delete(name: String) = prefs.edit { remove(name) }
    fun exists(name: String) = prefs.contains(name)

    companion object { const val FILE = "creative.presets.v1" }
}

internal class PresetPanel(private val a: MainActivity, private val closed: () -> Unit) {
    private val store = PresetStore(a.getSharedPreferences(PresetStore.FILE, 0))
    private val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    lateinit var sheet: Dialog
    var child: AlertDialog? = null
        private set

    fun show() {
        val save = a.button(a.getString(R.string.preset_new)).apply {
            tag = "preset-new"
            setTextColor(MainActivity.BG)
            background = a.detailBg(MainActivity.LIME, 0)
            setOnClickListener { nameDialog(null) }
        }
        render()
        sheet = SignalSheet.content(a, a.getString(R.string.presets), body, 0, null, .78f, save)
        sheet.setOnDismissListener { child?.dismiss(); closed() }
    }

    private fun render() {
        body.removeAllViews()
        val look = a.creative.current
        val current = look.effects.ids().joinToString(" → ") { Effects.label(it) }.ifEmpty { Effects.label(0) }
        body.addView(a.section(a.getString(R.string.preset_current, Math.round(look.effects.amount * 100))))
        body.addView(a.text(current, 15, MainActivity.WHITE).apply { setPadding(0,a.dp(6f),0,a.dp(8f)) })
        if (look.locks.count > 0) {
            val unlock = a.button(a.getString(R.string.unlock_all, look.locks.count)).apply {
                tag = "locks-clear"
                setOnClickListener {
                    if (a.creative.editable) {
                        a.commitEffects(a.effectState, RandomLocks.NONE)
                        render()
                    }
                }
            }
            body.addView(unlock, LinearLayout.LayoutParams(-1, a.dp(44f)))
        }
        if (!a.rawOriginal() && (a.videoMode || a.capturePhotoFormat == 0)) {
            body.addView(a.button(a.getString(R.string.looks_preview)).apply {
                tag = "preview-looks"
                setTextColor(MainActivity.LIME)
                setOnClickListener {
                    sheet.dismiss()
                    LookDeck(a).show()
                }
            }, LinearLayout.LayoutParams(-1, a.dp(46f)))
        }
        val entries = store.entries()
        body.addView(a.text(a.getString(if (entries.isEmpty()) R.string.preset_empty else R.string.preset_hint),
            13, MainActivity.MUTED).apply { setPadding(0,a.dp(10f),0,a.dp(14f)) })
        val encoded = if (entries.isEmpty()) null else look.encode()
        for ((name, value) in entries) {
            val selected = value == encoded
            val row = a.row().apply { background = a.bg(if (selected) MainActivity.ACTIVE else MainActivity.PANEL, 0) }
            val apply = a.button(name).apply {
                tag = "load:$name"
                background = null
                isSelected = selected
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(if (selected) MainActivity.LIME else MainActivity.WHITE)
                contentDescription = a.getString(R.string.preset_load, name)
                setOnClickListener {
                    if (!a.creative.editable) return@setOnClickListener
                    val saved = runCatching { Look.decode(value) }.getOrNull()
                    if (saved == null) {
                        Toast.makeText(a, R.string.preset_invalid, Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    a.commitEffects(saved.effects, saved.locks)
                    sheet.dismiss()
                    val inactive = saved.effects.ids().count { !a.effectAvailable(it) }
                    if (inactive > 0) Toast.makeText(a, a.getString(R.string.preset_bypass, inactive), Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(apply, LinearLayout.LayoutParams(0, -1, 1f))
            val more = a.iconButton(R.drawable.ic_more, a.getString(R.string.preset_manage, name)).apply {
                tag = "manage:$name"
                setPadding(a.dp(12f),a.dp(12f),a.dp(12f),a.dp(12f))
                setOnClickListener { manage(name) }
            }
            row.addView(more, LinearLayout.LayoutParams(a.dp(48f), -1))
            body.addView(row, LinearLayout.LayoutParams(-1, a.dp(56f)).apply { bottomMargin = a.dp(8f) })
        }
        body.addView(a.text(a.getString(R.string.creative_hint), 13, MainActivity.MUTED).apply {
            setPadding(0,a.dp(10f),0,a.dp(14f))
        })
    }

    private fun manage(name: String) {
        val labels = intArrayOf(R.string.preset_rename, R.string.preset_update, R.string.preset_delete)
        child = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(name)
            .setItems(labels.map { a.getString(it) }.toTypedArray()) { _, index ->
                if (index == 0) nameDialog(name) else {
                    val delete = index == 2
                    child = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(name)
                        .setMessage(if (delete) R.string.preset_confirm_delete else R.string.preset_confirm_update)
                        .setNegativeButton(R.string.ui_cancel, null)
                        .setPositiveButton(labels[index]) { _, _ ->
                            if (delete) store.delete(name) else store.save(name, a.creative.current)
                            render()
                        }.show()
                }
            }.show()
    }

    private fun nameDialog(old: String?) {
        val input = EditText(a).apply {
            tag = "preset-name"
            hint = a.getString(R.string.preset_name)
            setTextColor(MainActivity.WHITE)
            setHintTextColor(MainActivity.MUTED)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(48))
            setText(old.orEmpty())
            selectAll()
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val dialog = AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (old == null) R.string.preset_new else R.string.preset_rename)
            .setView(android.widget.FrameLayout(a).apply {
                setPadding(a.dp(20f), a.dp(8f), a.dp(20f), 0)
                addView(input)
            })
            .setNegativeButton(R.string.ui_cancel, null)
            .setPositiveButton(R.string.preset_save, null).show()
        child = dialog
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        save.setOnClickListener {
            val name = input.text.toString().trim()
            when {
                name.isBlank() || name.any { it.isISOControl() } -> input.error = a.getString(R.string.preset_name)
                name != old && store.exists(name) -> input.error = a.getString(R.string.preset_duplicate)
                else -> {
                    if (old == null) store.save(name, a.creative.current) else store.rename(old, name)
                    dialog.dismiss()
                    render()
                }
            }
        }
        input.setOnEditorActionListener { _, action, _ -> action == EditorInfo.IME_ACTION_DONE && save.performClick() }
        input.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }
}
