package com.bongorian.signa1

import android.view.Gravity
import android.widget.LinearLayout

/** The mode rail remains centered independently of capture tools and FAULT controls. */
internal class CaptureToolbar(private val a: MainActivity) : LinearLayout(a) {
    init { orientation = HORIZONTAL; gravity = Gravity.CENTER }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var visible = 0
        for (i in 0 until childCount) if (getChildAt(i).visibility != GONE) visible++
        val width = (MeasureSpec.getSize(widthMeasureSpec) / visible.coerceAtLeast(1)).coerceAtMost(a.dp(104f))
        val height = a.dp(ControlSize.TOOLBAR)
        for (i in 0 until childCount) {
            val button = getChildAt(i)
            if (button.visibility == GONE) continue
            val params = button.layoutParams as LayoutParams
            if (params.width != width || params.height != height) {
                params.width = width
                params.height = height
                button.layoutParams = params
            }
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}
