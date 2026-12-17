package com.bongorian.signa1

import android.content.Context
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable
import android.widget.RadioButton
import androidx.appcompat.widget.AppCompatTextView

/** Labeled shooting modes share one centered rail above the shutter. */
internal class CaptureModeButton(context: Context) : AppCompatTextView(context), Checkable {
    constructor(a: MainActivity, label: String) : this(a) {
        text = label
        a.typography(this, 12, true)
        gravity = Gravity.CENTER
        setSingleLine(true)
        setPadding(a.dp(12f), 0, a.dp(12f), 0)
        contentDescription = label
        tooltipText = label
        isClickable = true
        isFocusable = true
        letterSpacing = .065f
        a.pressFeedback(this)
        setChecked(false)
    }
    override fun isChecked() = isSelected
    override fun toggle() { performClick() }
    override fun setChecked(checked: Boolean) {
        if (background != null && isSelected == checked) return
        isSelected = checked
        val a = context as? MainActivity ?: return
        background = android.graphics.drawable.InsetDrawable(
            a.bg(if (checked) MainActivity.LIME else android.graphics.Color.TRANSPARENT, 0),
            a.dp(4f), a.dp(3f), a.dp(4f), a.dp(3f))
        setTextColor(if (checked) MainActivity.BG else MainActivity.MUTED)
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = RadioButton::class.java.name
        info.isCheckable = true
        androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(info).isChecked = isChecked()
    }
}
