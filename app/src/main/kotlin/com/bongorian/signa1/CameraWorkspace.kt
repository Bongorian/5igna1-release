package com.bongorian.signa1

import android.content.Context
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView

/** Measures against the current window, including split-screen and freeform resizing. */
internal class CameraWorkspace(context: Context) : LinearLayout(context) {
    private lateinit var a: MainActivity
    lateinit var utilityBlock: LinearLayout
    lateinit var previewColumn: LinearLayout
    lateinit var controlsColumn: LinearLayout
    lateinit var controlsScroll: ScrollView
    private val previewTools = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val foldRail = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private lateinit var foldButton: TextView
    private var lastCollapsed: Boolean? = null
    lateinit var captureHome: FrameLayout
    private val foldedCaptureHost = FrameLayout(context)
    private lateinit var foldedClock: TextView

    fun recordingClock(seconds: Long) {
        foldedClock.text = String.format(java.util.Locale.US, "● %02d:%02d", seconds / 60, seconds % 60)
    }

    fun buildFoldRail(activity: MainActivity) {
        a = activity
        foldedClock = a.text("", 11, MainActivity.RED).apply {
            gravity = Gravity.CENTER
            isSingleLine = true
            tag = "workspace-recording-clock"
        }
        foldButton = a.button("").apply {
            tag = "workspace-toggle"
            textSize = 11f
            setPadding(a.dp(4f), 0, a.dp(4f), 0)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setOnClickListener {
                a.workspaceCollapsed = !a.workspaceCollapsed
                requestLayout()
            }
        }
        foldRail.addView(foldButton, LayoutParams(-1, a.dp(48f)))
        foldRail.addView(foldedClock, LayoutParams(-1, a.dp(24f)))
        foldRail.addView(android.widget.Space(a), LayoutParams(1, 0, 1f))
        foldRail.addView(foldedCaptureHost, LayoutParams(-1, a.dp(88f)))
        foldRail.addView(android.widget.Space(a), LayoutParams(1, 0, 1f))
        addView(foldRail, LayoutParams(a.dp(32f), -1))
    }

    private fun arrangePreviewTools() {
        val target = if (wide) previewTools else a.viewfinder
        val view = a.lensScroll
        if (view.parent !== target) {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            if (wide) previewTools.addView(view, LayoutParams(-1, a.dp(ControlSize.COMPACT)).apply {
                bottomMargin = a.dp(6f)
            })
            else a.viewfinder.addView(view, FrameLayout.LayoutParams(-2,
                a.dp(ControlSize.COMPACT), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = a.dp(12f)
                leftMargin = a.dp(12f); rightMargin = a.dp(12f)
            })
        }
        if (wide && previewTools.parent == null) controlsColumn.addView(previewTools,
            controlsColumn.indexOfChild(controlsScroll) + 1, LayoutParams(-1, -2))
        previewTools.visibility = if (wide) VISIBLE else GONE
        a.viewfinder.findViewWithTag<View>("fx").visibility = if (wide && !a.engine.compareOriginal) GONE else VISIBLE
    }

    private var safe = android.graphics.Insets.NONE

    fun applySafeInsets(value: android.graphics.Insets) {
        if (safe == value) return
        safe = value
        requestLayout()
    }

    var wide = false
        private set

    private fun size(view: View, width: Int, height: Int, weight: Float = 0f, left: Int = 0) {
        val params = view.layoutParams as LayoutParams
        if (params.width == width && params.height == height &&
            params.weight == weight && params.leftMargin == left) return
        params.width = width
        params.height = height
        params.weight = weight
        params.leftMargin = left
        view.layoutParams = params
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!::a.isInitialized) return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val fullWidth = MeasureSpec.getSize(widthMeasureSpec)
        val margin = a.dp(if (fullWidth - safe.left - safe.right < a.dp(400f)) 12f else 18f)
        if (paddingLeft != margin + safe.left || paddingRight != margin + safe.right ||
            paddingTop != a.dp(8f) + safe.top || paddingBottom != a.dp(4f) + safe.bottom)
            setPadding(margin + safe.left, a.dp(8f) + safe.top, margin + safe.right, a.dp(4f) + safe.bottom)
        val w = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(1)
        val h = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom).coerceAtLeast(1)
        // Short landscape windows can lose most of their preview to stacked controls.
        // At 480 dp the minimum controls, rail and gutter still leave 168 dp for the image.
        val splitAt = if (h <= a.dp(400f)) a.dp(480f) else a.dp(600f)
        wide = w >= splitAt && w > h
        val liveLines = if (wide) 2 else 1
        if (a.faultSwitch.maxLines != liveLines) a.faultSwitch.maxLines = liveLines
        arrangePreviewTools()
        val collapsed = wide && a.workspaceCollapsed
        controlsColumn.visibility = when {
            a.effectEditorSpace != null -> if (wide) INVISIBLE else GONE
            collapsed -> GONE
            else -> VISIBLE
        }
        // Keep the rail width reserved while editing so the dialog and preview keep their bounds.
        foldRail.visibility = if (!wide) GONE else if (a.effectEditorSpace != null) INVISIBLE else VISIBLE
        if (lastCollapsed != collapsed) {
            DisclosureUi.bind(a, foldButton, !collapsed, true, "")
            foldButton.contentDescription = a.getString(if (collapsed) R.string.workspace_expand else R.string.workspace_collapse)
            foldButton.tooltipText = foldButton.contentDescription
            lastCollapsed = collapsed
        }
        foldedCaptureHost.visibility = if (collapsed) VISIBLE else GONE
        foldedClock.visibility = if (collapsed && a.recording) VISIBLE else GONE
        val captureParent = if (collapsed) foldedCaptureHost else captureHome
        if (a.capture.parent !== captureParent) {
            (a.capture.parent as? android.view.ViewGroup)?.removeView(a.capture)
            captureParent.addView(a.capture)
        }
        size(foldRail, a.dp(if (collapsed) 88f else 36f), -1)
        val utilityParent = if (wide) controlsColumn else previewColumn
        if (utilityBlock.parent !== utilityParent) {
            (utilityBlock.parent as? LinearLayout)?.removeView(utilityBlock)
            utilityParent.addView(utilityBlock, 0)
        }
        orientation = if (wide) HORIZONTAL else VERTICAL
        if (wide) {
            val controlW = (w * .32f).toInt().coerceIn(a.dp(264f), a.dp(320f))
            size(previewColumn, 0, -1, 1f)
            size(controlsColumn, controlW, -1, left = a.dp(12f))
        } else {
            val content = controlsScroll.getChildAt(0)
            content.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val controlH = (content.measuredHeight + a.dp(88f + ControlSize.TOOLBAR)).coerceAtMost((h * .55f).toInt())
            size(previewColumn, -1, 0, 1f)
            size(controlsColumn, -1, controlH)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
