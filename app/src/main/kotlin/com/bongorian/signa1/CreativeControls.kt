package com.bongorian.signa1

import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

internal class CameraHistory : ViewModel() {
    val edits = LookHistory()
    var studioEdits = LookHistory()
}

internal class HistoryButtons(a: MainActivity, row: LinearLayout, onStep: (Boolean) -> Unit) {
    private fun action(a: MainActivity, row: LinearLayout, redo: Boolean, onStep: (Boolean) -> Unit) =
        a.iconButton(if (redo) R.drawable.ic_redo else R.drawable.ic_undo,
            a.getString(if (redo) R.string.edit_redo else R.string.edit_undo)).apply {
            tag = if (redo) "edit-redo" else "edit-undo"
            setPadding(a.dp(9f), a.dp(9f), a.dp(9f), a.dp(9f))
            row.addView(this, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), -1))
            setOnClickListener { onStep(redo) }
        }

    private val undo = action(a, row, false, onStep)
    private val redo = action(a, row, true, onStep)

    fun refresh(history: LookHistory, enabled: Boolean = true) {
        undo.isEnabled = enabled && history.canUndo
        redo.isEnabled = enabled && history.canRedo
        undo.alpha = if (undo.isEnabled) 1f else .32f
        redo.alpha = if (redo.isEnabled) 1f else .32f
    }
}

internal fun MainActivity.lockButton(label: String, key: String) =
    iconButton(R.drawable.ic_unlocked, label).apply {
        tag = "lock:$key"
        setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        tooltipText = getString(R.string.lock_hint)
    }

internal fun ImageView.markLock(locked: Boolean) {
    if (stateDescription != null && isSelected == locked) return
    isSelected = locked
    stateDescription = context.getString(if (locked) R.string.lock_on else R.string.lock_off)
    setImageResource(if (locked) R.drawable.ic_locked else R.drawable.ic_unlocked)
    setColorFilter(if (locked) MainActivity.LIME else MainActivity.MUTED)
    background = if (locked) (context as MainActivity).detailBg(MainActivity.ACTIVE, 0) else null
}

internal class CreativeControls(private val a: MainActivity) {
    private val session = ViewModelProvider(a)[CameraHistory::class.java]
    private val history get() = if (a.studioMode) session.studioEdits else session.edits
    private var camera: Look? = null
    val persisted get() = camera ?: current

    fun enterStudio(restored: Look? = null) {
        if (camera != null) return
        camera = current
        if (restored == null) session.studioEdits = LookHistory()
        else {
            a.effectState = restored.effects
            locks = restored.locks
        }
    }

    fun leaveStudio() {
        val saved = camera ?: return
        a.effectState = saved.effects
        locks = saved.locks
        camera = null
        session.studioEdits = LookHistory()
    }

    var locks = if (a.externalCapture != null) RandomLocks.NONE else runCatching {
        RandomLocks.decode(a.getSharedPreferences("signal", 0).getString(LOCKS, "").orEmpty())
    }.getOrDefault(RandomLocks.NONE)
        private set
    private var dragStart: Look? = null
    private lateinit var actions: HistoryButtons
    private lateinit var presets: ImageView
    private lateinit var level: ImageView
    var panel: PresetPanel? = null
        private set

    val current get() = Look(a.effectState, locks)
    val editable get() = !a.recording && !a.engine.recording && !a.engine.photoBusy && dragStart == null

    fun attach(bar: LinearLayout, chainRow: LinearLayout, power: LinearLayout) {
        presets = a.iconButton(R.drawable.ic_presets, a.getString(R.string.presets)).apply {
            tag = "presets"
            setPadding(a.dp(9f), a.dp(9f), a.dp(9f), a.dp(9f))
            background = a.detailBg(MainActivity.ACTIVE, 0)
            setColorFilter(MainActivity.LIME)
            visibility = if (a.externalCapture == null) View.VISIBLE else View.GONE
            setOnClickListener {
                if (editable && panel == null) panel = PresetPanel(a) { panel = null }.also { it.show() }
            }
        }
        actions = HistoryButtons(a, chainRow) { redo ->
            if (editable) history.step(current, redo)?.let {
                a.commitEffects(it.effects, it.locks, remember = false)
                a.confirmHaptic(bar, android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        bar.addView(presets, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), -1))
        level = a.lockButton(a.getString(R.string.lock_control, a.getString(R.string.ui_strength)), "level")
        level.setOnClickListener { if (editable) a.commitEffects(a.effectState, locks.toggleLevel()) }
        power.addView(level, LinearLayout.LayoutParams(a.dp(ControlSize.STANDARD), -1))
    }

    fun refresh() {
        if (!::actions.isInitialized) return
        actions.refresh(history, editable)
        presets.isEnabled = editable
        presets.alpha = if (editable) 1f else .4f
        level.isEnabled = editable
        level.markLock(locks.level)
    }

    fun beginLevel() {
        if (dragStart == null) dragStart = current
        refresh()
    }

    fun changeLevel(amount: Float) {
        val before = dragStart ?: current
        a.effectState = a.effectState.amount(amount)
        a.engine.setEffects(a.effectState)
        a.renderFaultDeck()
        if (dragStart == null) {
            history.record(before, current)
            refresh()
            a.savePrefs()
        }
    }

    fun endLevel() {
        val before = dragStart ?: return
        dragStart = null
        history.record(before, current)
        refresh()
        a.savePrefs()
    }

    fun accept(next: EffectState, nextLocks: RandomLocks, remember: Boolean) {
        endLevel()
        if (remember) history.record(current, Look(next, nextLocks))
        locks = nextLocks
    }

    companion object { const val LOCKS = "creative.locks.v1" }
}

internal fun android.widget.TextView.showLockMarker(a: MainActivity, tint: Int = MainActivity.LIME) {
    val lock = requireNotNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(a, R.drawable.ic_locked)).mutate()
    lock.setBounds(0,0,a.dp(14f),a.dp(14f))
    lock.setTint(tint)
    setCompoundDrawablesRelative(lock, null, null, null)
    compoundDrawablePadding = a.dp(4f)
    stateDescription = a.getString(R.string.lock_on)
}
