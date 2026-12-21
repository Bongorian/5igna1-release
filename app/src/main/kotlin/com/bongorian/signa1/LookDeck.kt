package com.bongorian.signa1

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.core.graphics.drawable.toDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** Live auditions are a single transaction, including switches between different chains. */
internal class LookDeck(private val a: MainActivity) {
    private val dialog = Dialog(a)
    internal val content get() = requireNotNull(dialog.window).decorView
    private val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val level = SeekBar(a)
    private val value = a.text("", 13, MainActivity.LIME)
    private val compare = SignalSheet.tab(a, R.string.compare_original, "looks-original")
    private val selectedName = a.text("", 15, MainActivity.WHITE)
    private var selected: View? = null
    private var draft = a.creative.current
    private lateinit var edit: MainActivity.EffectPreview

    private fun params(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, a.dp(h.toFloat()), weight)
    private fun preview() {
        value.text = a.getString(R.string.level_value, level.progress)
        a.previewEffectEdit(edit, draft.effects)
    }

    private fun showOriginal(show: Boolean) {
        a.engine.compareOriginal = show
        SignalSheet.markTab(a, compare, show)
    }

    private fun add(name: String, tag: String, look: Look, current: Boolean = false) {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(a.dp(12f), a.dp(6f), a.dp(12f), a.dp(6f))
            this.tag = tag
            isFocusable = true
            background = a.detailBg(MainActivity.PANEL, 0)
        }
        val title = a.text(name, 15, MainActivity.WHITE)
        val route = look.effects.ids().filter { a.effectAvailable(it) }.joinToString("  ›  ") { Effects.label(it) }.ifEmpty { Effects.label(0) }
        row.addView(title)
        row.addView(a.text(route, 12, MainActivity.MUTED))
        row.minimumHeight = a.dp(58f)
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = a.dp(6f) })
        row.setOnClickListener {
            selected?.apply { isSelected = false; background = a.detailBg(MainActivity.PANEL, 0) }
            selected = row
            row.isSelected = true
            row.background = a.detailBg(MainActivity.ACTIVE, MainActivity.LIME)
            selectedName.text = name
            draft = look
            level.progress = Math.round(100 * look.effects.amount)
            showOriginal(false)
            a.engine.discardLookHistory()
            preview()
        }
        if (current) row.performClick()
    }

    fun show() {
        if (!a.creative.editable || a.externalCapture != null) return
        edit = a.beginEffectPreview()
        edit.dialog = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(12f), a.dp(8f), a.dp(12f), a.dp(8f))
            background = a.bg(MainActivity.BG, MainActivity.OUTLINE)
        }
        val header = a.row()
        val side = a.dp(ControlSize.STANDARD)
        header.addView(SignalSheet.editorIcon(a, R.drawable.ic_close, R.string.ui_cancel).apply {
            tag = "looks-close"
            setOnClickListener { dialog.dismiss() }
        }, params(side, 40))
        selectedName.apply {
            gravity = Gravity.CENTER
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        header.addView(selectedName, params(0, 40, 1f))
        header.addView(SignalSheet.editorIcon(a, R.drawable.ic_check, R.string.ui_apply, true).apply {
            tag = "looks-apply"
            setOnClickListener {
                showOriginal(false)
                a.finishEffectEdit(edit, draft.effects, true, draft.locks)
                dialog.dismiss()
            }
        }, params(side, 40))
        root.addView(header)
        val rail = a.row()
        compare.setOnClickListener { showOriginal(!compare.isSelected) }
        rail.addView(compare, params(a.dp(84f), 36))
        level.tag = "looks-level"
        level.contentDescription = a.getString(R.string.ui_strength)
        level.progressTintList = ColorStateList.valueOf(MainActivity.LIME)
        level.thumbTintList = level.progressTintList
        level.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, n: Int, user: Boolean) {
                if (!user) return
                showOriginal(false)
                draft = Look(draft.effects.amount(n / 100f), draft.locks)
                preview()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        rail.addView(level, params(0, 44, 1f))
        value.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        rail.addView(value, params(a.dp(54f), 44))
        root.addView(rail)
        root.addView(ScrollView(a).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        add(a.getString(R.string.looks_current), "looks-current", draft, true)
        list.addView(a.section(a.getString(R.string.studio_looks)))
        val names = intArrayOf(R.string.look_tape, R.string.look_neon, R.string.look_echo, R.string.look_drift,
            R.string.look_antenna, R.string.look_phosphor, R.string.look_prism, R.string.look_led)
        StudioLooks.collection.forEachIndexed { index, look ->
            add(a.getString(names[index]), "looks-$index", look)
        }
        val library = PresetStore(a.getSharedPreferences(PresetStore.FILE, 0))
        // Decode personal presets only as requested, keeping the main view bounded for large libraries.
        val entries = library.entries()
        if (entries.isNotEmpty()) list.addView(a.section(a.getString(R.string.presets)))
        var next = 0
        val more = a.button(a.getString(R.string.looks_more))
        fun batch() {
            list.removeView(more)
            repeat(minOf(8, entries.size - next)) {
                val (name, encoded) = entries[next++]
                val look = runCatching { Look.decode(encoded) }.getOrNull() ?: return@repeat
                if (look.effects.ids().all { a.effectAvailable(it) }) add(name, "audition:$name", look)
            }
            if (next < entries.size) list.addView(more, params(-1, 44))
        }
        more.setOnClickListener { batch() }
        batch()
        dialog.setContentView(root)
        requireNotNull(dialog.window).apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        dialog.setOnDismissListener {
            showOriginal(false)
            a.restoreEffectEditor(this)
            if (a.validPreview(edit)) a.engine.discardLookHistory()
            a.finishEffectEdit(edit, edit.base, false)
        }
        dialog.show()
        val usable = a.cameraRoot.height - a.cameraRoot.paddingTop - a.cameraRoot.paddingBottom
        val height = minOf(a.dp(342f), (usable * .48f).toInt())
        SignalSheet.placeEditor(a, dialog, height)
        a.reserveEffectEditor(this, height)
    }
}
