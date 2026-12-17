package com.bongorian.signa1

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import androidx.appcompat.widget.AppCompatToggleButton

/** The whole labelled row remains a single, checkable accessibility target. */
internal class SignalToggle(context: Context) : AppCompatToggleButton(context) {
    // The platform constructor can call setChecked before our fields are initialized.
    private val host = context as? MainActivity

    constructor(activity: MainActivity, label: String, checked: Boolean) : this(activity) {
        isAllCaps = false
        activity.typography(this, MainActivity.TEXT_LABEL, true)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPaddingRelative(activity.dp(14f), 0, activity.dp(12f), 0)
        compoundDrawablePadding = activity.dp(8f)
        minHeight = activity.dp(ControlSize.STANDARD)
        textOn = label
        textOff = label
        text = label
        backgroundTintList = null
        activity.pressFeedback(this)
        isChecked = checked
    }

    override fun setChecked(checked: Boolean) {
        super.setChecked(checked)
        val a = host ?: return
        // A listener may have reverted this toggle to enforce mutually exclusive modes.
        val on = isChecked
        setTextColor(if (on) MainActivity.LIME else MainActivity.WHITE)
        background = a.bg(if (on) MainActivity.ACTIVE else MainActivity.PANEL, 0)
        val track = a.bg(if (on) MainActivity.LIME else MainActivity.OUTLINE, 0)
        val thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) MainActivity.BG else MainActivity.MUTED)
        }
        val indicator = LayerDrawable(arrayOf(track, thumb)).apply {
            setLayerSize(1, a.dp(14f), a.dp(14f))
            setLayerInset(1, a.dp(3f), 0, a.dp(3f), 0)
            setLayerGravity(1, Gravity.CENTER_VERTICAL or if (on) Gravity.END else Gravity.START)
            setBounds(0, 0, a.dp(36f), a.dp(20f))
        }
        setCompoundDrawablesRelative(null, null, indicator, null)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else .45f
    }
}
