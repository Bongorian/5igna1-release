package com.bongorian.signa1

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.Space
import android.widget.TextView
import android.widget.ToggleButton
import com.bongorian.signa1.MainActivity.Companion.BG
import com.bongorian.signa1.MainActivity.Companion.LIME
import com.bongorian.signa1.MainActivity.Companion.MODES
import com.bongorian.signa1.MainActivity.Companion.MUTED
import com.bongorian.signa1.MainActivity.Companion.PANEL
import kotlin.math.abs
import kotlin.math.min

/** Constructs the camera screen and binds its user actions. */
internal fun MainActivity.buildUi() {
    val root = CameraWorkspace(this)
    cameraRoot = root
    root.setOrientation(LinearLayout.VERTICAL)
    root.setBackgroundColor(BG)
    root.setPadding(dp(18f), dp(8f), dp(18f), dp(4f))
    setContentView(root)
    root.setOnApplyWindowInsetsListener(
        OnApplyWindowInsetsListener@{ view: View?, insets: WindowInsets? ->
            val safe =
                insets!!.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
            root.applySafeInsets(safe)
            insets
        }
    )
    root.requestApplyInsets()
    val previewColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val controlsColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val controlBody = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(5f))
    }
    val controlScroll = android.widget.ScrollView(this).apply {
        isFillViewport = false
        isVerticalScrollBarEnabled = true
        addView(controlBody)
    }
    root.previewColumn = previewColumn
    root.controlsColumn = controlsColumn
    root.controlsScroll = controlScroll
    root.addView(previewColumn)
    root.addView(controlsColumn)
    controlsColumn.addView(controlScroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val utility = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.utilityBlock = utility
    previewColumn.addView(utility, LinearLayout.LayoutParams(-1, -2))
    val header = row()
    header.background = bg(PANEL, 0)
    utility.addView(header, LinearLayout.LayoutParams(-1, dp(ControlSize.TOOLBAR)))
    formatButton = button("")
    formatButton.background = android.graphics.drawable.InsetDrawable(detailBg(BG, 0), 0, dp(2f), 0, dp(2f))
    formatButton.setTextSize(12f)
    formatButton.setSingleLine(true)
    formatButton.setAutoSizeTextTypeUniformWithConfiguration(10, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    formatButton.setPadding(dp(4f), 0, dp(4f), 0)
    formatButton.setOnClickListener(OnClickListener@{ v: View? -> cycleFormat() })
    torchButton = iconButton(R.drawable.ic_flash, getString(R.string.ui_light_off))
    header.addView(torchButton, LinearLayout.LayoutParams(dp(ControlSize.TOOLBAR), dp(ControlSize.TOOLBAR)))
    header.addView(formatButton, LinearLayout.LayoutParams(dp(44f), dp(ControlSize.TOOLBAR)))
    count = text("—", 12, MainActivity.WHITE).apply {
        pressFeedback(this)
        gravity = Gravity.CENTER
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.END
        contentDescription = getString(R.string.pro_output_size)
        setOnClickListener { ResolutionPicker.show(this@buildUi, videoMode) }
    }
    studioLooks = button(getString(R.string.studio_looks)).apply {
        tag = "studio-looks"
        setTextColor(LIME)
        visibility = View.GONE
        setOnClickListener { if (creative.editable) LookDeck(this@buildUi).show() }
    }
    header.addView(studioLooks, LinearLayout.LayoutParams(-2, dp(ControlSize.TOOLBAR)))
    header.addView(count, LinearLayout.LayoutParams(0, dp(ControlSize.TOOLBAR), 1f))
    renderTorch()
    torchButton.setOnClickListener(
        OnClickListener@{ v: View? ->
            engine.torch()
            handler.postDelayed(Runnable@{ this.renderTorch() }, 200)
        }
    )
    geoButton = iconButton(R.drawable.ic_location, getString(R.string.ui_capture_location_settings))
    geoButton.setOnClickListener(OnClickListener@{ v: View? -> showLocation() })
    renderGeo()
    micButton = iconButton(R.drawable.ic_mic, getString(R.string.ui_audio_on))
    renderAudio()
    micButton.setOnClickListener(
        OnClickListener@{ v: View? ->
            if (!recording) {
                sound = !sound
                renderAudio()
                savePrefs()
            }
        }
    )
    val settingsButton =
        iconButton(R.drawable.ic_settings, getString(R.string.ui_capture_and_language_settings))
    settingsButton.tag = "guide-settings"
    header.addView(settingsButton, LinearLayout.LayoutParams(dp(ControlSize.TOOLBAR), dp(ControlSize.TOOLBAR)))
    settingsButton.setOnClickListener(OnClickListener@{ v: View? -> showSettings() })
    header.addView(geoButton, 1, LinearLayout.LayoutParams(dp(ControlSize.TOOLBAR), dp(ControlSize.TOOLBAR)))
    header.addView(micButton, 2, LinearLayout.LayoutParams(dp(ControlSize.TOOLBAR), dp(ControlSize.TOOLBAR)))
    for (icon in listOf(torchButton, geoButton, micButton, settingsButton)) icon.setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
    status = text(getString(R.string.ui_preparing_the_camera), 11, MUTED)
    status.setTypeface(Typeface.MONOSPACE)
    status.setSingleLine(true)
    status.setEllipsize(TextUtils.TruncateAt.END)
    status.setPadding(dp(8f), 0, dp(8f), 0)
    status.gravity = Gravity.CENTER_VERTICAL or Gravity.START
    utility.addView(status, LinearLayout.LayoutParams(-1, dp(24f)))
    // Fit the actual signal aspect without cropping or stretching.
    previewArea = FrameLayout(this)
    previewColumn.addView(previewArea, LinearLayout.LayoutParams(-1, 0, 1f))
    viewfinder = FrameLayout(this)
    viewfinder.setBackground(bg(Color.BLACK, 0))
    viewfinder.setClipToOutline(true)
    previewArea.addView(viewfinder, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    previewArea.addOnLayoutChangeListener(
        OnLayoutChangeListener@{
            v: View?,
            l: Int,
            t: Int,
            r: Int,
            b: Int,
            ol: Int,
            ot: Int,
            or: Int,
            ob: Int ->
            val availableW = r - l
            val availableH = b - t
            if (availableW <= 0 || availableH <= 0) return@OnLayoutChangeListener
            val w = min(availableW, (availableH * displayAspect).toInt())
            val h = (w / displayAspect).toInt()
            val p = viewfinder.layoutParams as FrameLayout.LayoutParams
            if (p.width != w || p.height != h) {
                p.width = w
                p.height = h
                p.gravity = Gravity.CENTER
                viewfinder.setLayoutParams(p)
            }
        }
    )
    preview = CapturePreview(this).apply {
        onModeSwipe = { if (!studioMode) setVideo(it) }
        onCompare = { compareOriginal(it) }
    }
    preview.setContentDescription(getString(R.string.ui_camera_preview_tap_to_focus))
    val hideFocus = Runnable {
        overlay.focusX = -1f
        overlay.invalidate()
    }
    preview.setOnClickListener {
        if (!ready) {
            engine.retryPreview()
            return@setOnClickListener
        }
        engine.focus()
        overlay.focusX = if (tapMode || engine.proEffective.manualFocus) -1f else preview.width / 2f
        overlay.focusY = preview.height / 2f
        overlay.invalidate()
        handler.removeCallbacks(hideFocus)
        handler.postDelayed(hideFocus, 900)
    }
    preview.setSurfaceTextureListener(this)
    viewfinder.addView(preview, FrameLayout.LayoutParams(-1, -1))
    overlay = Overlay()
    viewfinder.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    tapControls = row()
    tapControls.visibility = View.GONE
    tapControls.setPadding(dp(8f), dp(4f), dp(8f), dp(8f))
    tapPlay = button(getString(R.string.tap_play))
    tapPlay.tag = "tap-play"
    tapPlay.setOnClickListener { engine.toggleTapPlayback() }
    tapControls.addView(tapPlay, LinearLayout.LayoutParams(0, dp(ControlSize.TOOLBAR), 1f))
    tapChoose = button(getString(R.string.tap_choose))
    tapChoose.tag = "tap-choose"
    tapChoose.setOnClickListener { chooseTap() }
    tapControls.addView(tapChoose, LinearLayout.LayoutParams(0, dp(ControlSize.TOOLBAR), 1f).apply { leftMargin = dp(8f) })
    viewfinder.addView(tapControls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

    val liveTag = text("  FX / " + MODES[effectState.selected()] + "  ", 11, LIME)
    liveTag.setTypeface(Typeface.MONOSPACE)
    liveTag.maxLines = 1
    liveTag.ellipsize = TextUtils.TruncateAt.END
    liveTag.setBackground(detailBg(0xDB101513.toInt(), 0))
    val tagP = FrameLayout.LayoutParams(-2, dp(26f), Gravity.TOP or Gravity.START)
    tagP.setMargins(dp(12f), dp(12f), 0, 0)
    viewfinder.addView(liveTag, tagP)
    liveTag.setTag("fx")
    liveTag.setPadding(dp(8f), 0, dp(8f), 0)
    liveTag.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    lensRail = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    lensScroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(lensRail)
    }
    viewfinder.addView(lensScroll, FrameLayout.LayoutParams(-2, dp(ControlSize.COMPACT), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
        bottomMargin = dp(12f); leftMargin = dp(12f); rightMargin = dp(12f)
    })
    proStrip = buildProStrip()
    controlBody.addView(proStrip, LinearLayout.LayoutParams(-1, -2))
    val faultBar = row().apply { background = bg(PANEL, 0) }
    controlBody.addView(faultBar, LinearLayout.LayoutParams(-1, dp(ControlSize.STANDARD)).apply { topMargin = dp(4f) })
    val add = iconButton(R.drawable.ic_add, getString(R.string.fault_direct)).apply {
        tag = "guide-add"
        setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        setColorFilter(BG)
        background = detailBg(LIME, 0)
        setOnClickListener { showChain() }
    }
    faultBar.addView(add, LinearLayout.LayoutParams(dp(ControlSize.STANDARD), -1))
    faultDeckButton = button("").apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        maxLines = 2
        setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        setPadding(dp(4f), 0, dp(2f), 0)
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { faultDeckExpanded = !faultDeckExpanded; renderFaultDeck() }
    }
    faultBar.addView(faultDeckButton, LinearLayout.LayoutParams(0, -1, 1f))
    faultDeck = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    controlBody.addView(faultDeck, LinearLayout.LayoutParams(-1, -2))
    val effects = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2f), dp(10f), dp(2f), dp(2f))
        setBackgroundColor(BG)
    }
    faultDeck.addView(effects, LinearLayout.LayoutParams(-1, -2))
    val chainRow = row()
    effects.addView(chainRow, LinearLayout.LayoutParams(-1, dp(ControlSize.STANDARD)))
    val scroll = HorizontalScrollView(this)
    scroll.setHorizontalScrollBarEnabled(false)
    chainRow.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
    selectedRoute = row()
    scroll.addView(selectedRoute)
    val random =
        iconButton(
            R.drawable.ic_shuffle,
            getString(R.string.ui_tap_to_randomize_an_effect_hold_to_randomize),
        )
    random.tag = "guide-random"
    random.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
    random.background = detailBg(PANEL, 0)
    chainRow.addView(random, LinearLayout.LayoutParams(dp(ControlSize.STANDARD), dp(ControlSize.STANDARD)).apply { leftMargin = dp(6f) })
    random.setOnClickListener(OnClickListener@{ v: View? -> randomChain() })
    random.setOnLongClickListener(
        OnLongClickListener@{ v: View? ->
            reseed()
            true
        }
    )
    liveChainStatus = text("", 10, LIME)
    liveChainStatus.setSingleLine(true)
    liveChainStatus.setEllipsize(TextUtils.TruncateAt.END)
    liveChainStatus.setVisibility(View.GONE)
    effects.addView(liveChainStatus, LinearLayout.LayoutParams(-1, dp(25f)))
    liveChainStatus.setOnClickListener(
        OnClickListener@{ v: View? ->
            if (shownLiveFrame != null) {
                faultStatePanel = FaultStateDialog(this)
                liveChainDialog = faultStatePanel!!.show(shownLiveFrame!!)
            }
        }
    )
    val power = row()
    effects.addView(power, LinearLayout.LayoutParams(-1, dp(39f)))
    val strengthLabel = text(getString(R.string.ui_strength), 12, MUTED)
    power.addView(strengthLabel, LinearLayout.LayoutParams(dp(48f), -1))
    strength = SeekBar(this)
    strength.setContentDescription(getString(R.string.ui_strength))
    strength.setMax(100)
    strength.setProgress(Math.round(effectState.amount * 100))
    strength.setProgressTintList(ColorStateList.valueOf(LIME))
    strength.setThumbTintList(ColorStateList.valueOf(LIME))
    power.addView(strength, LinearLayout.LayoutParams(0, dp(36f), 1f))
    strengthValue = text(getString(R.string.level_value, strength.progress), 12, LIME)
    strengthValue.setTypeface(Typeface.MONOSPACE)
    strengthValue.setGravity(Gravity.END or Gravity.CENTER_VERTICAL)
    power.addView(strengthValue, LinearLayout.LayoutParams(dp(43f), -1))
    creative.attach(faultBar, chainRow, power)
    strength.setOnSeekBarChangeListener(
        object : OnSeekBarChangeListener {

            override fun onProgressChanged(s: SeekBar?, p: Int, from: Boolean) {
                strengthValue.text = getString(R.string.level_value, p)
                if (!from) return
                // LEVEL cannot change the route. Keep chip identity, focus and scroll position.
                cancelEffectPreview()
                creative.changeLevel(p / 100f)
            }

            override fun onStartTrackingTouch(s: SeekBar?) = creative.beginLevel()

            override fun onStopTrackingTouch(s: SeekBar?) = creative.endLevel()
        }
    )
    val modes = CaptureToolbar(this)
    controlsColumn.addView(modes, LinearLayout.LayoutParams(-1, dp(ControlSize.TOOLBAR)))
    photoTab = CaptureModeButton(this, getString(R.string.capture_label_photo))
    videoTab = CaptureModeButton(this, getString(R.string.capture_label_video))
    studioTab = CaptureModeButton(this, getString(R.string.studio_label)).apply {
        tag = "studio"
        contentDescription = getString(R.string.studio_open)
        tooltipText = contentDescription
        visibility = if (externalCapture == null) View.VISIBLE else View.GONE
        setOnClickListener { chooseStudio() }
    }
    tapTab = CaptureModeButton(this, getString(R.string.capture_label_tap))
    tapTab.visibility = if (externalCapture == null && settings.experimentalSignals) View.VISIBLE else View.GONE
    for (mode in listOf(photoTab, videoTab, studioTab, tapTab)) {
        mode.setPadding(dp(4f), 0, dp(4f), 0)
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(mode, 10, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        modes.addView(mode, LinearLayout.LayoutParams(dp(96f), dp(ControlSize.TOOLBAR)))
    }
    tapTab.setOnClickListener {
        if (studioMode || tapInput == null) chooseTap()
        else if (!tapMode) enterTap(requireNotNull(tapInput))
    }
    photoTab.setOnClickListener { setVideo(false) }
    videoTab.setOnClickListener { setVideo(true) }
    photoTab.setOnLongClickListener { ResolutionPicker.show(this, false); true }
    videoTab.setOnLongClickListener { ResolutionPicker.show(this, true); true }
    photoTab.tooltipText = getString(R.string.ui_photo) + " · " + getString(R.string.resolution_hold)
    videoTab.tooltipText = getString(R.string.ui_video) + " · " + getString(R.string.resolution_hold)
    val live = row()
    live.setBackgroundColor(Color.TRANSPARENT)
    faultBar.addView(live, LinearLayout.LayoutParams(-2, -1).apply { leftMargin = dp(8f) })
    faultSwitch = ToggleButton(this)
    faultSwitch.setTextOn("LIVE ON")
    faultSwitch.setTextOff("LIVE OFF")
    typography(faultSwitch, 12, true)
    faultSwitch.setAllCaps(false)
    faultSwitch.setAutoSizeTextTypeUniformWithConfiguration(10, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    faultSwitch.background = android.graphics.drawable.InsetDrawable(detailBg(BG, 0), 0, dp(3f), 0, dp(3f))
    pressFeedback(faultSwitch)
    faultSwitch.setPadding(0, 0, 0, 0)
    faultSwitch.setChecked(faultConfig.enabled)
    faultSwitch.setTextColor(if (faultConfig.enabled) LIME else MUTED)
    faultSwitch.setContentDescription(getString(R.string.ui_toggle_live_fault))
    live.addView(faultSwitch, LinearLayout.LayoutParams(dp(68f), -1))
    val reactions = iconButton(R.drawable.ic_tune, getString(R.string.ui_live_fault_settings))
    reactions.setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
    live.addView(reactions, LinearLayout.LayoutParams(dp(32f), -1))
    reactions.setOnClickListener(OnClickListener@{ v: View? -> FaultDialog.show(this) })
    faultSwitch.setOnCheckedChangeListener(
        OnCheckedChangeListener@{ view: CompoundButton?, checked: Boolean ->
            if (checked != faultConfig.enabled) requestFaultConfig(faultConfig.enabled(checked))
        }
    )
    liveTransport = row()
    val timeRow = LinearLayout.LayoutParams(-1, dp(ControlSize.TOOLBAR))
    timeRow.topMargin = dp(8f)
    timeRow.bottomMargin = dp(4f)
    faultDeck.addView(liveTransport, timeRow)
    liveHold = button(getString(R.string.live_pause))
    val hit = button(getString(R.string.live_trigger))
    val rewind = button(getString(R.string.live_reset))
    liveHold.setContentDescription(getString(R.string.live_hold_hint))
    hit.setContentDescription(getString(R.string.live_hit_hint))
    rewind.setContentDescription(getString(R.string.live_reset_hint))
    FaultDialog.timeButtons(this, liveTransport, liveHold, hit, rewind)
    liveHold.setOnClickListener(
        OnClickListener@{ v: View? ->
            applyFaultConfig(
                faultConfig.performance(faultConfig.performance.held(!faultConfig.performance.hold))
            )
        }
    )
    hit.setOnClickListener(
        OnClickListener@{ v: View? ->
            engine.hitFaults()
            confirmHaptic(v!!, HapticFeedbackConstants.CONFIRM)
        }
    )
    rewind.setOnClickListener(OnClickListener@{ v: View? -> engine.rewindFaults() })
    echoButton = button(getString(R.string.echo_trigger))
    echoButton.contentDescription = getString(R.string.echo_hint)
    echoButton.setOnClickListener { engine.triggerEcho() }
    faultDeck.addView(echoButton, LinearLayout.LayoutParams(-1, dp(ControlSize.COMPACT)))
    val controls = row()
    controls.setGravity(Gravity.CENTER)
    controlsColumn.addView(controls, LinearLayout.LayoutParams(-1, dp(88f)))
    galleryButton = MediaThumbnail(this)
    pressFeedback(galleryButton)
    val gallerySlot = FrameLayout(this)
    gallerySlot.addView(galleryButton, FrameLayout.LayoutParams(dp(ControlSize.STANDARD), dp(ControlSize.STANDARD), Gravity.CENTER))
    controls.addView(gallerySlot, LinearLayout.LayoutParams(dp(ControlSize.STANDARD), dp(ControlSize.STANDARD)))
    galleryButton.setOnClickListener(OnClickListener@{ v: View? -> openGallery() })
    galleryButton.load(latest, latestVideo)
    val spacer = Space(this)
    controls.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
    capture = CaptureButton()
    root.captureHome = FrameLayout(this)
    root.captureHome.addView(capture, FrameLayout.LayoutParams(dp(80f), dp(80f), Gravity.CENTER))
    controls.addView(root.captureHome, LinearLayout.LayoutParams(dp(80f), dp(80f)))
    capture.setContentDescription(getString(R.string.ui_take_a_photo))
    capture.setOnClickListener(OnClickListener@{ v: View? -> shoot() })
    controls.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
    flipButton =
        iconButton(
            R.drawable.ic_camera_flip,
            getString(R.string.camera_flip_facing),
        )
    flipButton.background = bg(PANEL, 0)
    flipButton.setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
    controls.addView(flipButton, LinearLayout.LayoutParams(dp(ControlSize.STANDARD), dp(ControlSize.STANDARD)))
    flipButton.setOnClickListener {
        if (studioMode) { chooseStudio(); return@setOnClickListener }
        if (!recording && !engine.photoBusy && !tapMode) {
            cancelEffectPreview()
            engine.switchCamera()
        }
    }
    root.buildFoldRail(this)
    renderEffects()
    renderCaptureMode()
    renderFaultDeck()
    savePrefs()
}

/** Only a deliberate single-finger horizontal gesture may switch capture modes. */
private class CapturePreview(context: Context) : TextureView(context) {
    var onModeSwipe: (Boolean) -> Unit = {}
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val swipeDistance = 60f * resources.displayMetrics.density
    private var startX = 0f
    private var startY = 0f
    private var tracking = false
    private var moved = false
    var onCompare: (Boolean) -> Boolean = { false }
    private var comparing = false
    private val hold = Runnable {
        if (tracking && !moved && isShown && hasWindowFocus()) performLongClick()
    }
    private val restore = Runnable { endGesture() }

    init { isLongClickable = true }

    override fun performLongClick(): Boolean {
        if (!onCompare(true)) return false
        comparing = true
        // Keyboard and accessibility long-clicks have no matching touch-up.
        if (!tracking) {
            removeCallbacks(restore)
            postDelayed(restore, 2000)
        }
        return true
    }

    private fun endGesture() {
        removeCallbacks(hold)
        removeCallbacks(restore)
        if (comparing) onCompare(false)
        comparing = false
        tracking = false
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) endGesture()
    }

    override fun onDetachedFromWindow() {
        endGesture()
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean {
        // A keyboard or accessibility click also ends any pending swipe.
        endGesture()
        return super.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x - startX
        val dy = event.y - startY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endGesture()
                startX = event.x
                startY = event.y
                tracking = true
                moved = false
                postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> endGesture()
            MotionEvent.ACTION_MOVE -> if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                moved = true
                removeCallbacks(hold)
            }
            MotionEvent.ACTION_UP -> if (tracking) {
                val held = comparing
                endGesture()
                if (held) return true
                if (abs(dx) > swipeDistance && abs(dx) > abs(dy) * 1.2f) onModeSwipe(dx < 0)
                else if (!moved && abs(dx) <= slop && abs(dy) <= slop) performClick()
            }
        }
        return true
    }
}
