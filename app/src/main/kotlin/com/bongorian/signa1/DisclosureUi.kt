package com.bongorian.signa1

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.TextView

/** Consistent disclosure styling: explicit action text and a drawn directional chevron. */
internal object DisclosureUi {
    fun bind(a: MainActivity, view: TextView, expanded: Boolean, horizontal: Boolean, label: String) {
        view.isFocusable = true
        if (view.text.toString() != label) view.text = label
        view.stateDescription = a.getString(if (expanded) R.string.disclosure_expanded else R.string.disclosure_collapsed)
        val direction = if (horizontal) { if (expanded) 0 else 1 } else { if (expanded) 2 else 3 }
        val existing = view.compoundDrawablesRelative[if (label.isEmpty()) 1 else 0] as? Chevron
        if (existing?.direction != direction) {
            val icon = Chevron(direction).apply { setBounds(0, 0, a.dp(if (horizontal) 24f else 14f), a.dp(if (horizontal) 24f else 14f)) }
            if (label.isEmpty()) view.setCompoundDrawablesRelative(null, icon, null, null)
            else view.setCompoundDrawablesRelative(icon, null, null, null)
            view.compoundDrawablePadding = a.dp(4f)
        }
    }
    private class Chevron(val direction: Int) : Drawable() {
        private val path = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MainActivity.MUTED; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat(); val h = bounds.height().toFloat()
            paint.strokeWidth = w / 12f
            path.rewind()
            if (direction <= 1) {
                canvas.drawRoundRect(w*.08f,h*.18f,w*.92f,h*.82f,w*.08f,w*.08f,paint)
                canvas.drawLine(w*.66f,h*.2f,w*.66f,h*.8f,paint)
                if (direction == 0) { path.moveTo(w*.3f,h*.36f);path.lineTo(w*.46f,h*.5f);path.lineTo(w*.3f,h*.64f) }
                else { path.moveTo(w*.46f,h*.36f);path.lineTo(w*.3f,h*.5f);path.lineTo(w*.46f,h*.64f) }
                canvas.drawPath(path,paint)
                return
            }
            val y = if (direction == 2) h * .65f else h * .35f
            path.moveTo(w * .2f, y)
            path.lineTo(w * .5f, h - y)
            path.lineTo(w * .8f, y)
            canvas.drawPath(path, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
