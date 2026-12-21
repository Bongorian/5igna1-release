package com.bongorian.signa1

import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.net.toUri
import androidx.core.content.edit
import android.Manifest
import android.net.Uri
import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.appcompat.app.AppCompatActivity
import java.security.SecureRandom
import java.util.Locale
import java.util.function.Supplier
import kotlin.math.max
import kotlin.math.min

internal class MainActivity : AppCompatActivity(), GlitchEngine.Listener, SurfaceTextureListener {
    var externalCapture: ExternalCapture? = null
    lateinit var engine: GlitchEngine
    lateinit var preview: TextureView
    lateinit var viewfinder: FrameLayout
    lateinit var previewArea: FrameLayout
    var cameraOptions: CameraOptions? = null
    lateinit var settings: CaptureSettings
    lateinit var geo: GeoTags
    lateinit var geoButton: ImageView
    lateinit var torchButton: ImageView
    lateinit var micButton: ImageView
    var displayAspect: Float = .75f
    var measuredFps: Float = 0f
    lateinit var status: TextView
    lateinit var count: TextView
    lateinit var strengthValue: TextView
    lateinit var photoTab: CaptureModeButton
    lateinit var videoTab: CaptureModeButton
    lateinit var proReadingLabel: TextView
    lateinit var proStrip: LinearLayout
    var proCameraDialog: ProCameraDialog? = null
    lateinit var faultDeck: LinearLayout
    lateinit var faultDeckButton: TextView
    var faultDeckExpanded = false
    var workspaceCollapsed = false
    lateinit var tapControls: LinearLayout
    lateinit var studioTab: CaptureModeButton
    lateinit var studioLooks: TextView
    val studioMode get() = tapMode && tapInput?.studio == true
    lateinit var tapTab: CaptureModeButton
    lateinit var tapPlay: TextView
    lateinit var tapChoose: TextView
    var tapMode = false
    var tapInput: TapInput? = null
    private var cameraVideoBeforeTap = false
    val capturePhotoFormat: Int get() = if (tapMode) 0 else settings.photoFormat
    val captureRawVideo: Boolean get() = !tapMode && settings.rawVideo
    private val photoSettingsPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && externalCapture == null && !recording && !engine.recording && !engine.photoBusy)
            MediaPreview(this, uri, false, imported = true).show()
    }

    fun chooseSettingsPhoto() {
        if (externalCapture != null || recording || engine.recording || engine.photoBusy) return
        mediaPreview?.dialog?.dismiss()
        try { photoSettingsPicker.launch("image/*") }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.photo_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    private val studioPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) enterTap(TapInput(uri, video = false, studio = true))
    }

    fun chooseStudio() {
        if (externalCapture != null || !creative.editable) return
        try { studioPicker.launch("image/*") }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.photo_open_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun leaveStudio() {
        if (!studioMode) return
        creative.endLevel()
        creative.leaveStudio()
        tapMode = false
        tapInput = null
    }

    private val tapPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = if (result.resultCode == RESULT_OK) result.data?.data else null
        if (uri != null && settings.experimentalSignals && !recording) {
            val type = contentResolver.getType(uri) ?: ""
            if (type.startsWith("image/") || type.startsWith("video/")) enterTap(TapInput(uri, type.startsWith("video/")))
            else Toast.makeText(this, R.string.tap_failed, Toast.LENGTH_LONG).show()
        }
    }

    fun chooseTap() {
        if (externalCapture != null || !settings.experimentalSignals || recording || engine.photoBusy) return
        tapPicker.launch(Intent.createChooser(tapPickerIntent(), getString(R.string.tap_choose)))
    }

    internal fun tapPickerIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        addCategory(Intent.CATEGORY_OPENABLE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun tapBypasses(id: Int) = tapMode && id != Effects.CLEAN && Effects.point(id).ordinal <= Effects.Point.READOUT.ordinal

    fun enterTap(input: TapInput) {
        if (externalCapture != null || !creative.editable || (!input.studio && !settings.experimentalSignals)) return
        if (!tapMode) cameraVideoBeforeTap = videoMode
        cancelEffectPreview()
        if (!input.studio) leaveStudio()
        if (input.studio) creative.enterStudio()
        tapMode = true
        tapInput = input
        videoMode = input.video
        ready(false)
        engine.configure(settings, videoMode, effectState, input)
        if (input.studio && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            resumeCameraPreview()
        renderEffects()
        renderCaptureMode()
    }

    fun configureEngine() = engine.configure(settings, videoMode, effectState, if (tapMode) tapInput else null)

    lateinit var flipButton: ImageView
    lateinit var lensRail: LinearLayout
    lateinit var lensScroll: android.widget.HorizontalScrollView
    var lensDialog: android.app.Dialog? = null
    lateinit var galleryButton: MediaThumbnail
    lateinit var selectedRoute: LinearLayout
    lateinit var formatButton: TextView
    lateinit var strength: SeekBar
    lateinit var capture: CaptureButton
    lateinit var overlay: Overlay
    var resumed: Boolean = false
    var ready: Boolean = false
    var recording: Boolean = false
    var videoMode: Boolean = false
    var sound: Boolean = false
    var latestVideo: Boolean = false
    var advancedMode: Boolean = false
    var captureCount: Int = 0
    var tutorial: TutorialDialog? = null
    var tutorialPage: Int = -1
    lateinit var effectState: EffectState
    lateinit var creative: CreativeControls
    lateinit var liveChainStatus: TextView
    var liveChainDialog: Dialog? = null
    var faultStatePanel: FaultStateDialog? = null
    var shownLiveFrame: EffectState.Frame? = null
    var liveEditor: FaultDialog.Editor? = null
    lateinit var echoButton: TextView
    lateinit var liveTransport: LinearLayout
    lateinit var liveHold: TextView
    var faultConfig: FaultConfig = FaultConfig.defaults()
    var pendingFaultConfig: FaultConfig? = null
    lateinit var faultSwitch: ToggleButton

    internal class EffectPreview(val base: EffectState, val video: Boolean, val format: Int) {
        var dialog: Dialog? = null
    }

    private var effectPreview: EffectPreview? = null
    var start: Long = 0
    var latest: Uri? = null
    var mediaPreview: MediaPreview? = null
    val handler: Handler = Handler(Looper.getMainLooper())

    // Some devices consume a TextureView buffer during dialog/resize transitions without
    // delivering its update callback. Read only the UI-consumed timestamp to release the
    // bounded history; never acknowledge a merely submitted GL buffer.
    val previewAcknowledgement: Runnable =
        object : Runnable {
            override fun run() {
                if (!resumed || mediaPreview != null || tutorial != null || externalCapture?.blocked == true) return
                if (preview.isAvailable())
                    engine.previewPresented(preview.surfaceTexture!!.timestamp)
                handler.postDelayed(this, 100)
            }
        }
    val timer: Runnable =
        object : Runnable {
            override fun run() {
                if (recording) {
                    val sec = (SystemClock.elapsedRealtime() - start) / 1000
                    cameraRoot.recordingClock(sec)
                    status.setText(
                        if (captureRawVideo)
                            String.format(
                                Locale.US,
                                "● RAW %02d:%02d  ",
                                sec / 60,
                                sec % 60,
                            ) + engine.rawProgress()
                        else
                            String.format(
                                Locale.US,
                                "● REC %02d:%02d  %.0f fps",
                                sec / 60,
                                sec % 60,
                                measuredFps,
                            )
                    )
                    handler.postDelayed(this, 250)
                }
            }
        }

    fun dp(n: Float): Int {
        return (n * getResources().displayMetrics.density + .5f).toInt()
    }

    public override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false)
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (CameraIntents.returnsCapture(intent.action))
            externalCapture = ExternalCapture(this, b?.getBundle("external.capture"))
        captureBack.isEnabled = externalCapture != null
        onBackPressedDispatcher.addCallback(this, captureBack)
        val prefs = getSharedPreferences("signal", 0)
        faultDeckExpanded = b?.getBoolean("workspace.faultExpanded", false) ?: false
        workspaceCollapsed = b?.getBoolean("workspace.collapsed", false) ?: false
        sound = externalCapture?.model?.sound ?: prefs.getBoolean("sound", false)
        advancedMode = prefs.getBoolean("advancedMode", false)
        val last = prefs.getString("last", null)
        if (last != null) latest = last.toUri()
        latestVideo = prefs.getBoolean("lastVideo", false)
        if (b != null) {
            videoMode = b.getBoolean("session.video", false)
            captureCount = b.getInt("session.count", 0)
            b.getString("session.tap.uri")?.let { uri ->
                tapInput = TapInput(uri.toUri(), b.getBoolean("session.tap.video"), b.getBoolean("session.studio"))
                tapMode = b.getBoolean("session.tap", false)
                cameraVideoBeforeTap = b.getBoolean("session.cameraVideoBeforeTap", false)
            }
        }
        settings = externalCapture?.model?.captureSettings ?: CaptureSettings.load(prefs, DeviceProfile(this).constrained)
        if (externalCapture != null) {
            settings = externalCapture!!.model.request.constrain(settings)
            videoMode = externalCapture!!.model.request.video
            tapMode = false
            tapInput = null
        } else {
            settings.save(prefs)
            if (b == null) CameraIntents.launchVideo(intent.action)?.let { videoMode = it }
        }
        advancedMode = settings.advancedMode
        geo = GeoTags(this, Runnable { this.renderGeo() })
        geo.enabled = settings.location
        effectState = externalCapture?.model?.effects ?: EffectStateStore.load(prefs)
        creative = CreativeControls(this)
        if (studioMode) creative.enterStudio(b?.getString("session.studio.look")?.let {
            runCatching { Look.decode(it) }.getOrNull()
        })
        engine = GlitchEngine(this, this)
        engine.externalSession = externalCapture?.model?.session
        engine.externalRequest = externalCapture?.model?.request
        engine.position = Supplier { geo.snapshot() }
        configureEngine()
        if (b != null) {
            engine.front = b.getBoolean("session.front", false)
        }
        faultConfig = externalCapture?.model?.faults ?: FaultPreferences.load(prefs)
        if (b != null) faultConfig = faultConfig.enabled(b.getBoolean("session.live", false))
        engine.applyFaultConfig(faultConfig)
        buildUi()
        b?.getBundle("feedback.draft")?.let { draft ->
            cameraRoot.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    if (cameraRoot.width <= 0 || cameraRoot.height <= 0) return
                    cameraRoot.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    if (!isFinishing && !isDestroyed) FeedbackDialog.show(this@MainActivity, draft)
                }
            })
        }
        tutorialPage =
            if (externalCapture != null) -1
            else if (b != null && b.containsKey("tutorial.page")) b.getInt("tutorial.page")
            else
                (if (
                    prefs.getBoolean(
                        TutorialDialog.SEEN,
                        false,
                    )
                )
                    -1
                else 0)
    }

    override fun onNewIntent(next: Intent) {
        super.onNewIntent(next)
        // Shortcuts may reuse a foreground activity. Never interrupt an in-flight capture.
        if (externalCapture != null || CameraIntents.returnsCapture(next.action)) return
        val requestedVideo = CameraIntents.launchVideo(next.action) ?: return
        setIntent(next)
        if (recording || engine.photoBusy) return
        cancelEffectPreview()
        leaveStudio()
        tapMode = false
        tapInput = null
        videoMode = requestedVideo
        ready(false)
        configureEngine()
        renderEffects()
        renderCaptureMode()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("workspace.faultExpanded", faultDeckExpanded)
        out.putBoolean("workspace.collapsed", workspaceCollapsed)
        externalCapture?.let { it.remember(); out.putBundle("external.capture", it.model.snapshot()) }
        out.putBundle("feedback.draft", FeedbackDialog.save(this))
        out.putInt("tutorial.page", if (tutorial == null) tutorialPage else tutorial!!.page)
        savePrefs()
        out.putInt("session.count", captureCount)
        out.putBoolean("session.video", videoMode)
        out.putBoolean("session.front", engine.front)
        out.putBoolean("session.live", faultConfig.enabled)
        out.putBoolean("session.tap", tapMode)
        out.putBoolean("session.studio", studioMode)
        if (studioMode) out.putString("session.studio.look", creative.current.encode())
        out.putBoolean("session.cameraVideoBeforeTap", cameraVideoBeforeTap)
        out.putString("session.tap.uri", tapInput?.uri?.toString())
        out.putBoolean("session.tap.video", tapInput?.video == true)
    }

    fun bg(color: Int, border: Int): GradientDrawable {
        return roundedBackground(color, UI_RADIUS, border)
    }

    fun detailBg(color: Int, border: Int): GradientDrawable {
        return roundedBackground(color, DETAIL_RADIUS, border)
    }

    private fun roundedBackground(color: Int, radius: Int, border: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.setCornerRadius(dp(radius.toFloat()).toFloat())
        if (border != 0) d.setStroke(dp(1f), border)
        return d
    }

    fun typography(view: TextView, size: Int, medium: Boolean) {
        view.setTextSize(size.toFloat())
        view.setTypeface(
            Typeface.create(
                if (medium) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL,
            )
        )
        view.setLetterSpacing(0f)
        view.setFontFeatureSettings("kern,tnum")
        view.setIncludeFontPadding(false)
        view.setLineSpacing(dp(2f).toFloat(), 1f)
        view.setFallbackLineSpacing(true)
    }

    fun title(label: String?): TextView {
        val view = text(label, TEXT_TITLE, WHITE)
        typography(view, TEXT_TITLE, true)
        view.isAccessibilityHeading = true
        return view
    }

    fun text(label: String?, size: Int, color: Int): TextView {
        val t = TextView(this)
        t.setText(label)
        t.setTextColor(color)
        typography(t, size, false)
        t.setGravity(Gravity.CENTER_VERTICAL)
        return t
    }

    // A foreground survives the selected/disabled background changes in the editors.
    fun pressFeedback(view: View) {
        view.foreground = RippleDrawable(ColorStateList.valueOf(0x38B9C7B5), null, bg(Color.WHITE, 0))
    }

    fun section(label: String?): TextView = text(label, TEXT_LABEL, LIME).apply {
        typography(this, TEXT_LABEL, true)
        isAccessibilityHeading = true
        letterSpacing = .035f
    }

    fun button(label: String?): TextView {
        val t = text(label, 12, WHITE)
        t.setGravity(Gravity.CENTER)
        typography(t, TEXT_BODY, true)
        t.setBackground(bg(PANEL, 0))
        t.setPadding(dp(12f), 0, dp(12f), 0)
        pressFeedback(t)
        return t
    }

    fun iconButton(resource: Int, description: String?): ImageView {
        val icon = ImageView(this)
        icon.setImageResource(resource)
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE)
        icon.setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
        icon.setContentDescription(description)
        icon.setTooltipText(description)
        pressFeedback(icon)
        icon.setFocusable(true)
        icon.setClickable(true)
        return icon
    }

    fun row(): LinearLayout {
        val l = LinearLayout(this)
        l.setOrientation(LinearLayout.HORIZONTAL)
        l.setGravity(Gravity.CENTER_VERTICAL)
        return l
    }

    var feedbackDialog: android.app.Dialog? = null
    lateinit var cameraRoot: CameraWorkspace
    var effectEditorSpace: Space? = null
    var effectEditorOwner: Any? = null
    val editorHiddenViews: MutableMap<View?, Int?> = LinkedHashMap<View?, Int?>()

    fun reserveEffectEditor(owner: Any?, pixels: Int) {
        effectEditorOwner = owner
        if (effectEditorSpace == null) {
            editorHiddenViews[cameraRoot.controlsColumn] = cameraRoot.controlsColumn.visibility
            effectEditorSpace = Space(this)
            if (!cameraRoot.wide) cameraRoot.addView(effectEditorSpace)
            cameraRoot.requestLayout()
        }
        cameraRoot.controlsColumn.visibility = if (cameraRoot.wide) View.INVISIBLE else View.GONE
        effectEditorSpace!!.layoutParams = LinearLayout.LayoutParams(-1, if (cameraRoot.wide) 0 else pixels)
    }

    fun restoreEffectEditor(owner: Any?) {
        if (effectEditorOwner !== owner) return
        effectEditorOwner = null
        if (effectEditorSpace != null) {
            cameraRoot.removeView(effectEditorSpace)
            effectEditorSpace = null
        }
        editorHiddenViews.forEach { (obj: View?, visibility: Int?) ->
            obj!!.setVisibility(visibility!!)
        }
        editorHiddenViews.clear()
        cameraRoot.requestLayout()
    }

    fun rawOriginal(): Boolean {
        return if (videoMode) captureRawVideo else capturePhotoFormat == 1
    }

    fun availableEffects(): IntArray {
        return Effects.choices(videoMode, !videoMode && capturePhotoFormat == 2)
            .filter { (settings.experimentalSignals || !Effects.physical(it)) &&
                (!tapMode || it == Effects.CLEAN || Effects.point(it).ordinal > Effects.Point.READOUT.ordinal) }.toIntArray()
    }

    fun uiEffects(): IntArray {
        return if (rawOriginal()) IntArray(0)
        else
            effectState
                .snapshot(
                    videoMode,
                    capturePhotoFormat,
                )
                .ids().filter { (settings.experimentalSignals || !Effects.physical(it)) &&
                (!tapMode || it == Effects.CLEAN || Effects.point(it).ordinal > Effects.Point.READOUT.ordinal) }.toIntArray()
    }

    fun nextAvailable(delta: Int): Int {
        val ids = availableEffects()
        for (n in ids.indices) if (ids[n] == effectState.selected())
            return ids[
                Math.floorMod(
                    n + delta,
                    ids.size,
                )]
        return Effects.CLEAN
    }

    fun chooseEffect(id: Int) {
        commitEffects(effectState.single(id))
    }

    // Counting the active mask during LEVEL drags needs no frame snapshot or route copies.
    private fun activeEffectCount() = Effects.ORDER.count { effectState.enabled(it) && effectAvailable(it) }

    fun renderFaultDeck(applied: Int = activeEffectCount()) {
        faultDeck.visibility = if (faultDeckExpanded) View.VISIBLE else View.GONE
        val selected = Integer.bitCount(effectState.mask)
        val count = if (applied == selected) selected.toString() else "$selected/$applied"
        val summary = getString(R.string.fault_summary, count, Math.round(effectState.amount * 100))
        DisclosureUi.bind(this, faultDeckButton, faultDeckExpanded, false, summary)
        faultDeckButton.contentDescription = getString(R.string.pro_fault_panel) + " · " + getString(R.string.chain_counts, selected, applied)
    }

    fun confirmHaptic(view: View, kind: Int) {
        // Silence video controls even before the recorder's asynchronous start and
        // after a mode change while stop/finalization is still pending.
        if (videoMode || recording || engine.recording) return
        view.performHapticFeedback(kind)
    }

    fun commitEffects(next: EffectState, locks: RandomLocks = creative.locks, remember: Boolean = true) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "Effect edits require UI thread" }
        cancelEffectPreview()
        creative.accept(next, locks, remember)
        effectState = next
        engine.setEffects(effectState)
        renderEffects()
        savePrefs()
    }

    fun beginEffectPreview(): EffectPreview {
        if (liveEditor != null) liveEditor!!.dialog!!.dismiss()
        cancelEffectPreview()
        effectPreview = EffectPreview(effectState, videoMode, capturePhotoFormat)
        return effectPreview!!
    }

    fun validPreview(edit: EffectPreview): Boolean {
        return effectPreview == edit &&
            effectState == edit.base &&
            videoMode == edit.video &&
            capturePhotoFormat == edit.format
    }

    fun previewEffectEdit(edit: EffectPreview, draft: EffectState) {
        if (validPreview(edit)) {
            engine.previewEffects(draft.forContext(videoMode, capturePhotoFormat))
            val tag = viewfinder.findViewWithTag<TextView>("fx")
            tag.setText(getString(R.string.ui_preview_editing))
        }
    }

    fun finishEffectEdit(edit: EffectPreview, draft: EffectState, apply: Boolean, locks: RandomLocks = creative.locks) {
        if (effectPreview != edit) return
        val valid = validPreview(edit)
        effectPreview = null
        if (apply && valid) commitEffects(draft, locks)
        else {
            engine.clearEffectPreview()
            renderEffects()
            if (apply)
                Toast.makeText(
                        this,
                        getString(R.string.ui_edits_discarded_because_the_capture_mode_changed),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
        }
    }

    fun cancelEffectPreview() {
        val edit = effectPreview
        if (edit == null) return
        effectPreview = null
        engine.clearEffectPreview()
        if (edit.dialog != null) edit.dialog!!.dismiss()
    }

    fun compareOriginal(show: Boolean): Boolean {
        if (show && (!ready || !creative.editable || rawOriginal() || effectPreview != null ||
                liveEditor != null || !resumed || (activeEffectCount() == 0 && !(faultConfig.enabled && faultConfig.echo.enabled)))) return false
        if (engine.compareOriginal == show) return show
        engine.compareOriginal = show
        viewfinder.findViewWithTag<View>("fx").isVisible = show || !cameraRoot.wide
        renderFxTag()
        return show
    }

    private fun renderFxTag(count: Int = activeEffectCount()) {
        val tag = viewfinder.findViewWithTag<TextView>("fx")
        tag.text = when {
            engine.compareOriginal -> getString(R.string.compare_original)
            effectPreview != null -> getString(R.string.ui_preview_editing)
            rawOriginal() -> "  RAW / ORIGINAL  "
            else -> getString(R.string.compare_fx, count)
        }
        tag.setTextColor(if (engine.compareOriginal) BG else LIME)
        tag.background = detailBg(if (engine.compareOriginal) LIME else 0xDB101513.toInt(), 0)
    }

    fun renderEffects() {
        creative.refresh()
        tapTab.visibility = if (externalCapture == null && settings.experimentalSignals) View.VISIBLE else View.GONE
        echoButton.visibility = if (settings.experimentalSignals && faultConfig.enabled &&
            faultConfig.echo.enabled && !rawOriginal() && (videoMode && !captureRawVideo ||
            !videoMode && capturePhotoFormat == 0) && effectPreview == null && liveEditor == null)
            View.VISIBLE else View.GONE
        liveTransport.setVisibility(
            if (
                faultConfig.enabled && !rawOriginal() && effectPreview == null && liveEditor == null
            )
                View.VISIBLE
            else View.GONE
        )
        liveHold.setText(
            getString(
                if (faultConfig.performance.hold) R.string.live_resume else R.string.live_pause
            )
        )
        liveHold.setTextColor(if (faultConfig.performance.hold) LIME else MUTED)

        val original = rawOriginal()
        var applied = 0
        renderFormat()
        selectedRoute.removeAllViews()
        for (id in effectState.ids()) {
            val enabled = effectAvailable(id)
            if (enabled) applied++
            val chip =
                button(
                    Effects.label(id) +
                        (if (enabled) "" else " · " + (if (tapBypasses(id)) getString(R.string.tap_bypassed) else if (videoMode) "MP4" else "JPG"))
                )
            if (creative.locks.pins(id)) chip.showLockMarker(this)
            chip.setTextSize(12f)
            chip.setTextColor(if (enabled) LIME else MUTED)
            chip.background = detailBg(PANEL, 0)
            val cp = LinearLayout.LayoutParams(-2, dp(ControlSize.STANDARD))
            cp.rightMargin = dp(6f)
            selectedRoute.addView(chip, cp)
            chip.setOnClickListener(OnClickListener@{ v: View? -> showEffect(id) })
        }
        if (effectState.mask == 0) {
            val empty = button(getString(R.string.chain_empty_action))
            empty.setTextColor(MUTED)
            empty.background = detailBg(PANEL, 0)
            selectedRoute.addView(empty, LinearLayout.LayoutParams(-2, dp(ControlSize.STANDARD)))
            empty.setOnClickListener(OnClickListener@{ v: View? -> showChain() })
        }
        renderFaultDeck(applied)
        renderFxTag(applied)
        strength.setProgress(Math.round(effectState.amount * 100))
        strengthValue.text = getString(R.string.level_value, strength.progress)
        val processing = !original && applied > 0
        strength.setEnabled(processing)
        strength.setAlpha(if (processing) 1f else .35f)
    }

    fun liveChainDetails(frame: EffectState.Frame): String {
        val text = StringBuilder(frame.ids().joinToString(" → ") { Effects.label(it) })
        for (n in frame.nodes) text
            .append("\n")
            .append(Effects.label(n.id))
            .append(" · ")
            .append(getString(R.string.fault_incident))
            .append(" ")
            .append(Math.round(n.event.envelope * 100))
            .append("%")
        return text.toString()
    }

    private fun TextView.showLabel(id: Int) {
        val label = resources.getText(id)
        if (text != label) text = label
    }

    override fun liveFrame(frame: EffectState.Frame) {
        renderProCamera()
        proCameraDialog?.update()
        if (tapMode) {
            tapPlay.showLabel(if (engine.tapSource?.playing == true) R.string.tap_pause else R.string.tap_play)
            tapPlay.isEnabled = engine.tapSource?.ready == true
        }
        if (echoButton.isVisible) {
            val echo = engine.timeEcho
            echoButton.showLabel(if (echo.failed) R.string.echo_memory else if (echo.replaying)
                R.string.echo_playing else if (echo.ready) R.string.echo_trigger else R.string.echo_wait)
            echoButton.isEnabled = echo.ready && !echo.replaying && !echo.failed
            echoButton.setTextColor(if (echo.replaying) LIME else MUTED)
        }
        shownLiveFrame = frame
        if (effectEditorOwner is EffectDialog) {
            (effectEditorOwner as EffectDialog).updateNetwork(frame)
            val controls = (effectEditorOwner as EffectDialog).advancedControls
            if (controls != null) controls.update(frame)
        }
        if (faultStatePanel != null && liveChainDialog != null && liveChainDialog!!.isShowing())
            faultStatePanel!!.update(frame)
        val visible = faultConfig.enabled && !rawOriginal() && effectPreview == null
        liveChainStatus.setVisibility(if (visible) View.VISIBLE else View.GONE)
        if (!visible) return
        val label =
            getString(R.string.ui_live_fault_current_chain) +
                "  ·  " +
                frame.nodes.size +
                "  ·  " +
                FaultDialog.styles(this)[faultConfig.performance.style] +
                "   ›"
        if (!label.contentEquals(liveChainStatus.text)) {
            liveChainStatus.text = label
            liveChainStatus.contentDescription = label + getString(R.string.ui_tap_to_view_the_full_chain)
        }
        val tag = viewfinder.findViewWithTag<TextView>("fx")
        val summary = "LIVE / ${frame.nodes.size}/${frame.routeSize}"
        if (!engine.compareOriginal && tag.text != summary) tag.text = summary
    }

    fun showChain() {
        if (recording) {
            Toast.makeText(this, R.string.fault_edit_after_recording, Toast.LENGTH_SHORT).show()
            return
        }
        EffectDialog(this, false).show()
    }

    fun showParameters() {
        if (rawOriginal() || effectState.mask == 0) {
            showChain()
            return
        }
        if (recording) {
            Toast.makeText(this, R.string.fault_edit_after_recording, Toast.LENGTH_SHORT).show()
            return
        }
        EffectDialog(this, true).show()
    }

    fun effectAvailable(id: Int): Boolean {
        return !rawOriginal() && !tapBypasses(id) && (settings.experimentalSignals || !Effects.physical(id)) &&
            Effects.available(
                id,
                videoMode,
                !videoMode && capturePhotoFormat == 2,
            )
    }

    fun showEffect(id: Int) {
        if (recording) {
            Toast.makeText(this, R.string.fault_edit_after_recording, Toast.LENGTH_SHORT).show()
            return
        }
        val d = EffectDialog(this, true)
        d.focused = id
        d.tuning = true
        d.show()
    }

    fun canCycleFormat(): Boolean = externalCapture == null && !tapMode && if (videoMode)
        settings.rawVideoEnabled && cameraOptions?.rawVideoAvailable() == true
        else cameraOptions?.raws?.isNotEmpty() == true

    fun renderFormat() {
        val label = if (videoMode) (if (captureRawVideo) "RAW ZIP" else "MP4")
            else if (capturePhotoFormat == 0) "JPG" else "RAW"
        formatButton.text = label
        formatButton.isEnabled = canCycleFormat() && !recording && !engine.photoBusy
        formatButton.contentDescription = if (canCycleFormat())
            getString(R.string.format_cycle_hint, label.replace('\n', ' '))
            else getString(R.string.ui_save_format) + ": " + label.replace('\n', ' ')
        formatButton.tooltipText = formatButton.contentDescription
    }

    fun cycleFormat() {
        if (recording || engine.photoBusy || !canCycleFormat()) return
        val next = CaptureSettings(settings)
        if (videoMode) next.rawVideo = !captureRawVideo
        else {
            next.photoFormat = if (capturePhotoFormat == 0) 2 else 0
            next.photoSize = "recommended"
        }
        applySettings(next)
        confirmHaptic(formatButton, HapticFeedbackConstants.CONFIRM)
    }

    fun randomChain() {
        if (rawOriginal()) return
        if (recording) {
            Toast.makeText(this, R.string.fault_edit_after_recording, Toast.LENGTH_SHORT).show()
            return
        }
        if (!creative.editable) return
        commitEffects(EffectRandomizer.chain(effectState, availableEffects(), SecureRandom(), creative.locks))
        confirmHaptic(selectedRoute, HapticFeedbackConstants.CONFIRM)
    }

    fun reseed() {
        if (rawOriginal()) return
        if (recording || effectPreview != null || liveEditor != null) {
            Toast.makeText(this, R.string.fault_edit_after_recording, Toast.LENGTH_SHORT).show()
            return
        }
        if (!creative.editable) return
        val next = EffectRandomizer.reseed(effectState, uiEffects(), SecureRandom(), creative.locks)
        if (next.sameControls(effectState)) {
            Toast.makeText(this, R.string.seed_no_target, Toast.LENGTH_SHORT).show()
            return
        }
        commitEffects(next)
        Toast.makeText(this, R.string.seed_chain_done, Toast.LENGTH_SHORT).show()
        confirmHaptic(selectedRoute, HapticFeedbackConstants.CONFIRM)
    }

    fun renderCaptureMode() {
        renderProCamera()
        renderAudio()
        val value = videoMode
        tapTab.visibility = if (externalCapture == null && settings.experimentalSignals) View.VISIBLE else View.GONE
        studioTab.visibility = if (externalCapture == null) View.VISIBLE else View.GONE
        studioTab.setChecked(studioMode)
        overlay.invalidate()
        tapTab.setChecked(tapMode && !studioMode)
        captureBack.isEnabled = studioMode || recording || externalCapture != null
        renderGeo()
        studioLooks.visibility = if (studioMode) View.VISIBLE else View.GONE
        count.isEnabled = !tapMode
        tapPlay.visibility = if (settings.experimentalSignals && tapMode && tapInput?.video == true) View.VISIBLE else View.GONE
        tapControls.visibility = if (settings.experimentalSignals && tapMode && !studioMode) View.VISIBLE else View.GONE
        tapChoose.visibility = if (settings.experimentalSignals && tapMode && !studioMode) View.VISIBLE else View.GONE
        flipButton.visibility = if (tapMode && !studioMode) View.INVISIBLE else View.VISIBLE
        flipButton.setImageResource(if (studioMode) R.drawable.ic_gallery else R.drawable.ic_camera_flip)
        flipButton.contentDescription = getString(if (studioMode) R.string.studio_change else R.string.camera_flip_facing)
        flipButton.tooltipText = flipButton.contentDescription
        lensScroll.visibility = if (tapMode) View.GONE else View.VISIBLE
        torchButton.visibility = if (tapMode) View.GONE else View.VISIBLE
        photoTab.setChecked(!value && !tapMode)
        videoTab.setChecked(value && !tapMode)
        capture.setContentDescription(
            if (value) getString(R.string.ui_start_video_recording)
            else getString(if (studioMode) R.string.studio_save else R.string.ui_take_a_photo)
        )
        capture.invalidate()
        if (externalCapture != null) {
            photoTab.isEnabled = false
            videoTab.isEnabled = false
            geoButton.visibility = View.GONE
            galleryButton.visibility = View.GONE
            cameraRoot.findViewWithTag<View>("guide-settings")?.visibility = View.GONE
        }
    }

    fun setVideo(value: Boolean) {
        if (externalCapture != null) return
        if ((!ready && !tapMode) || recording || engine.photoBusy || !tapMode && videoMode == value) return
        if (
            value &&
                cameraOptions != null &&
                cameraOptions!!.videos.isEmpty() &&
                !(captureRawVideo && cameraOptions!!.rawVideoAvailable())
        ) {
            Toast.makeText(
                    this,
                    getString(R.string.ui_video_is_unavailable_on_this_camera),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        cancelEffectPreview()
        leaveStudio()
        tapMode = false
        videoMode = value
        ready(false)
        configureEngine()
        renderEffects()
        renderCaptureMode()
        savePrefs()
    }

    fun requestFaultConfig(value: FaultConfig) {
        if (
            value.enabled &&
                value.audio &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            pendingFaultConfig = value
            requestPermissions(arrayOf<String>(Manifest.permission.RECORD_AUDIO), 4)
            return
        }
        applyFaultConfig(value)
    }

    fun applyFaultConfig(value: FaultConfig) {
        faultConfig = value
        liveChainStatus.setVisibility(
            if (value.enabled && !rawOriginal()) View.VISIBLE else View.GONE
        )
        renderEffects()
        engine.applyFaultConfig(value)
        if (externalCapture == null) FaultPreferences.save(getSharedPreferences("signal", 0), value)
        faultSwitch.setChecked(value.enabled)
        faultSwitch.setTextColor(if (value.enabled) LIME else MUTED)
    }

    fun savePrefs() {
        if (externalCapture != null) return
        getSharedPreferences("signal", 0).edit {
            putBoolean("sound", sound)
            val saved = creative.persisted
            EffectStateStore.write(this, saved.effects)
            putString(CreativeControls.LOCKS, saved.locks.encode())
        }
    }

    fun shoot() {
        if (engine.compareOriginal) return
        if (externalCapture?.blocked == true || isFinishing) return
        if (liveEditor != null) {
            if (recording) liveEditor!!.dialog!!.dismiss()
            else {
                Toast.makeText(
                        this,
                        R.string.ui_apply_or_discard_your_edits_before_capturing,
                        Toast.LENGTH_SHORT,
                    )
                    .show()
                return
            }
        }
        if (effectPreview != null) {
            if (recording) cancelEffectPreview()
            else {
                Toast.makeText(
                        this,
                        getString(R.string.ui_apply_or_discard_your_edits_before_capturing),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
                return
            }
        }
        if (!ready) {
            if (
                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            )
                requestPermissions(
                    arrayOf<String>(Manifest.permission.CAMERA),
                    1,
                )
            else
                Toast.makeText(
                        this,
                        getString(R.string.ui_preparing_the_camera),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            return
        }
        confirmHaptic(capture, HapticFeedbackConstants.CONFIRM)
        if (videoMode) {
            if (
                !recording &&
                    sound && !(tapMode && engine.tapSource?.hasAudio == true) &&
                    !captureRawVideo &&
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                        PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf<String>(Manifest.permission.RECORD_AUDIO), 2)
                return
            }
            ready(false)
            engine.toggleVideo(sound && !captureRawVideo)
        } else {
            ready(false)
            engine.photo(
                if (preview.surfaceTexture == null) 0 else preview.surfaceTexture!!.timestamp
            )
            overlay.flash = true
            overlay.invalidate()
            handler.postDelayed(
                Runnable@{
                    overlay.flash = false
                    overlay.invalidate()
                },
                90,
            )
        }
    }

    fun openGallery() {
        if (externalCapture != null) return
        if (recording || engine.photoBusy || mediaPreview != null) return
        cancelEffectPreview()
        if (liveEditor != null) liveEditor!!.dialog!!.dismiss()
        if (liveChainDialog != null) liveChainDialog!!.dismiss()
        MediaPreview(this, latest, latestVideo).show()
    }

    fun openExternal(uri: Uri) {
        try {
            val intent =
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, getContentResolver().getType(uri))
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                            Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                    )
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                    this,
                    getString(R.string.ui_photos_are_in_pictures_videos_in_movies_and),
                    Toast.LENGTH_LONG,
                )
                .show()
        }
    }

    fun resumeCameraPreview() {
        if (!resumed || mediaPreview != null || tutorial != null || externalCapture?.blocked == true) return
        handler.removeCallbacks(previewAcknowledgement)
        handler.post(previewAcknowledgement)
        if (
            (studioMode || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) &&
                preview.isAvailable()
        )
            engine.attach(
                preview.surfaceTexture,
                preview.width,
                preview.height,
            )
    }

    override fun status(text: String) {
        if (!recording) status.setText(if (text.startsWith("LIVE ·")) cameraReadySummary() else text)
        if (
            text.contains(getString(R.string.ui_failed)) ||
                text.contains(getString(R.string.ui_could_not)) ||
                text.contains(getString(R.string.ui_error))
        )
            Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    override fun ready(value: Boolean) {
        if (!value) compareOriginal(false)
        creative.refresh()
        ready = value && resumed && mediaPreview == null && tutorial == null && externalCapture?.blocked != true
        capture.setAlpha(if (ready) 1f else .4f)
    }

    override fun recording(value: Boolean) {
        recording = value
        if (value) compareOriginal(false)
        creative.refresh()
        captureBack.isEnabled = value || studioMode || externalCapture != null
        cameraRoot.requestLayout()
        renderProCamera()
        renderFormat()
        for (mode in listOf(photoTab, videoTab, studioTab, tapTab)) {
            mode.isEnabled = !value && externalCapture == null
            mode.alpha = if (value) .5f else 1f
        }
        capture.invalidate()
        capture.setContentDescription(
            if (value) getString(R.string.ui_stop_recording)
            else if (videoMode) getString(R.string.ui_start_video_recording)
            else getString(if (studioMode) R.string.studio_save else R.string.ui_take_a_photo)
        )
        lensScroll.alpha = if (value) .3f else 1f
        for (i in 0 until lensRail.childCount) lensRail.getChildAt(i).isEnabled = !value
        flipButton.setEnabled(!value)
        flipButton.setAlpha(if (value) .3f else 1f)
        micButton.setAlpha(if (value) .3f else 1f)
        renderAudio()
        galleryButton.setEnabled(!value)
        if (value) {
            start = SystemClock.elapsedRealtime()
            status.setTextColor(RED)
            handler.post(timer)
        } else {
            handler.removeCallbacks(timer)
            status.setTextColor(LIME)
            status.setText(cameraReadySummary())
        }
    }

    override fun captureFailed() { externalCapture?.model?.fail() }

    override fun saved(uri: Uri, video: Boolean) {
        externalCapture?.let { it.model.saved(uri, video); return }
        val rawSequence = "application/zip" == getContentResolver().getType(uri)
        latest = uri
        latestVideo = video
        captureCount++
        getSharedPreferences("signal", 0).edit {
            putString("last", uri.toString())
            putBoolean("lastVideo", video)
        }
        Toast.makeText(
                this,
                if (rawSequence) getString(R.string.ui_raw_video_saved_to_download_5igna1, BuildConfig.APP_NAME)
                else if (video) getString(R.string.ui_video_saved_to_movies_5igna1, BuildConfig.APP_NAME)
                else getString(R.string.ui_photo_saved_to_pictures_5igna1, BuildConfig.APP_NAME),
                Toast.LENGTH_SHORT,
            )
            .show()
        galleryButton.load(uri, video)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        externalCapture?.attach()
        if (isFinishing) return
        engine.foreground = true
        engine.foregroundWork.resume()
        if (recording) handler.post(timer)
        handler.removeCallbacks(previewAcknowledgement)
        handler.post(previewAcknowledgement)
        if (tutorialPage < 0 && tutorial == null) geo.start()
        galleryButton.load(latest, latestVideo)
        if (tutorialPage >= 0 && tutorial == null) showTutorial()
        if (studioMode || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            resumeCameraPreview()
        else if (tutorial == null)
            requestPermissions(
                arrayOf<String>(Manifest.permission.CAMERA),
                1,
            )
    }

    override fun onPause() {
        resumed = false
        compareOriginal(false)
        creative.endLevel()
        creative.panel?.sheet?.dismiss()
        externalCapture?.let { it.remember(); it.pause() }
        galleryButton.pause()
        if (mediaPreview != null) mediaPreview!!.dismiss()
        if (liveChainDialog != null) liveChainDialog!!.dismiss()
        proCameraDialog?.dialog?.dismiss()
        if (liveEditor != null) liveEditor!!.dialog!!.dismiss()
        cancelEffectPreview()
        savePrefs()
        ready(false)
        resumed = false
        handler.removeCallbacks(previewAcknowledgement)
        geo.stop()
        engine.background()
        handler.removeCallbacks(timer)
        super.onPause()
    }

    fun showTutorial() = showTutorial(null)

    fun showTutorial(host: android.app.Dialog?) {
        if (tutorial != null || recording || engine.photoBusy) return
        tutorial = TutorialDialog(this, max(0, tutorialPage), host)
        ready(false)
        handler.removeCallbacks(previewAcknowledgement)
        geo.stop()
        engine.detach()
        tutorial!!.show()
    }

    fun tutorialClosed() {
        tutorial = null
        tutorialPage = -1
        if (resumed) {
            geo.start()
            resumeCameraPreview()
        }
        getSharedPreferences("signal", 0).edit { putBoolean(TutorialDialog.SEEN, true) }
        if (
            resumed &&
                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        )
            requestPermissions(
                arrayOf<String>(Manifest.permission.CAMERA),
                1,
            )
    }

    override fun onDestroy() {
        externalCapture?.destroy()
        lensDialog?.dismiss()
        lensDialog = null
        feedbackDialog?.dismiss()
        if (tutorial != null) tutorial!!.dispose()
        galleryButton.dispose()
        engine.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, p, results)
        if (code == 4 && pendingFaultConfig != null) {
            val requested = pendingFaultConfig
            pendingFaultConfig = null
            val allowed =
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            applyFaultConfig((if (allowed) requested else requested!!.audio(false))!!)
            if (!allowed)
                Toast.makeText(
                        this,
                        getString(R.string.ui_audio_reaction_is_off_live_fault_can_use),
                        Toast.LENGTH_LONG,
                    )
                    .show()
            return
        }
        if (code == 1) {
            if (externalCapture != null && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                externalCapture!!.cancel()
                return
            }
            if (tutorial != null) return
            if (
                checkSelfPermission(Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED &&
                    resumed &&
                    mediaPreview == null &&
                    preview.isAvailable()
            )
                engine.attach(
                    preview.surfaceTexture,
                    preview.width,
                    preview.height,
                )
            else {
                status.setText(getString(R.string.ui_tap_capture_to_allow_camera_access))
                SignalSheet.message(
                    this,
                    getString(R.string.ui_settings),
                    getString(R.string.ui_camera_access_is_required_to_capture_if_the),
                    R.string.ui_settings,
                    Runnable { openAppSettings() },
                )
            }
        }
        if (code == 3) {
            if (resumed && tutorial == null) geo.start()
            renderGeo()
            showLocation()
        }
        if (code == 2) {
            if (
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            )
                shoot()
            else
                Toast.makeText(
                        this,
                        getString(R.string.ui_turn_audio_off_to_record_a_silent_video),
                        Toast.LENGTH_LONG,
                    )
                    .show()
        }
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
        if (
            resumed &&
                mediaPreview == null &&
                tutorial == null &&
                externalCapture?.blocked != true &&
                (studioMode || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        )
            engine.attach(
                s,
                w,
                h,
            )
    }

    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {
        engine.resize(w, h)
    }

    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        engine.releaseSurface(s)
        return false
    }

    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
        engine.previewPresented(s.timestamp)
    }

    fun renderAudio() {
        micButton.visibility = if (studioMode) View.GONE else View.VISIBLE
        val silent = videoMode && captureRawVideo
        val sourceAudio = tapMode && engine.tapSource?.hasAudio == true
        val enabled = sourceAudio || sound && !silent
        micButton.setImageResource(if (enabled) R.drawable.ic_mic else R.drawable.ic_mic_off)
        micButton.setColorFilter(if (enabled) LIME else MUTED)
        micButton.setSelected(enabled)
        micButton.setEnabled(!recording && !silent && !sourceAudio)
        val label =
            if (sourceAudio) getString(R.string.tap_source_audio)
            else if (silent) getString(R.string.ui_raw_silent)
            else
                getString(R.string.capture_record_audio) +
                    " · " +
                    getString(if (sound) R.string.ui_audio_on else R.string.ui_audio_off)
        micButton.setContentDescription(label)
        micButton.setTooltipText(label)
    }

    fun renderTorch() {
        torchButton.setColorFilter(if (engine.torch) LIME else MUTED)
        torchButton.setSelected(engine.torch)
        val label = getString(if (engine.torch) R.string.ui_light_on else R.string.ui_light_off)
        torchButton.setContentDescription(label)
        torchButton.setTooltipText(label)
    }

    fun renderGeo() {
        geoButton.visibility = if (externalCapture == null && !studioMode) View.VISIBLE else View.GONE
        geoButton.setColorFilter(if (geo.enabled) LIME else MUTED)
        geoButton.setSelected(geo.enabled)
        val label = getString(R.string.ui_capture_location_settings) + " · " + geo.label()
        geoButton.setContentDescription(label)
        geoButton.setTooltipText(label)
    }

    fun setLocationEnabled(value: Boolean) {
        if (externalCapture != null) return
        settings.location = value
        settings.save(getSharedPreferences("signal", 0))
        geo.updateEnabled(value)
        engine.setLocationEnabled(value)
        renderGeo()
    }

    fun requestLocationAccess() {
        val prefs = getSharedPreferences("signal", 0)
        val asked = prefs.getBoolean("locationPermissionAsked", false)
        if (
            !geo.permitted() &&
                asked &&
                !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        ) {
            SignalSheet.message(
                this,
                getString(R.string.ui_check_location_permission),
                getString(R.string.ui_in_app_info_permissions_location_allow_access_while),
                R.string.ui_app_settings,
                Runnable { openAppSettings() },
            )
            return
        }
        prefs.edit { putBoolean("locationPermissionAsked", true) }
        requestPermissions(
            arrayOf<String>(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
            3,
        )
    }

    fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                ("package:" + getPackageName()).toUri(),
            )
        )
    }

    fun showLocation() {
        if (externalCapture != null) return
        if (recording) {
            Toast.makeText(
                    this,
                    getString(R.string.ui_change_location_settings_after_recording_stops),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        val body = LinearLayout(this)
        body.setOrientation(LinearLayout.VERTICAL)
        body.setPadding(dp(22f), dp(12f), dp(22f), 0)
        val details = text(geo.detail(), 13, WHITE)
        details.setLineSpacing(dp(4f).toFloat(), 1f)
        body.addView(details)
        val primary =
            if (!geo.enabled) getString(R.string.ui_enable_capture_location)
            else if (!geo.permitted()) getString(R.string.ui_allow_location)
            else if (!geo.servicesEnabled()) getString(R.string.ui_device_location_settings)
            else getString(R.string.ui_get_location_again)
        val enable = button(primary)
        val bp = LinearLayout.LayoutParams(-1, dp(48f))
        bp.topMargin = dp(16f)
        body.addView(enable, bp)
        val precise = button(getString(R.string.ui_allow_precise_location))
        if (geo.enabled && geo.permitted() && !geo.precise()) {
            val pp = LinearLayout.LayoutParams(-1, dp(48f))
            pp.topMargin = dp(8f)
            body.addView(precise, pp)
        }
        val permissions = button(getString(R.string.ui_app_permissions))
        val ap = LinearLayout.LayoutParams(-1, dp(44f))
        ap.topMargin = dp(8f)
        body.addView(permissions, ap)
        permissions.setOnClickListener(OnClickListener@{ v: View? -> openAppSettings() })
        val dialog =
            SignalSheet.content(
                this,
                getString(R.string.ui_capture_location_gps),
                body,
                if (geo.enabled) R.string.ui_do_not_save_location else 0,
                Runnable { setLocationEnabled(false) },
                .65f,
            )
        enable.setOnClickListener(
            OnClickListener@{ v: View? ->
                dialog.dismiss()
                setLocationEnabled(true)
                if (!geo.permitted()) requestLocationAccess()
                else if (!geo.servicesEnabled())
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                else {
                    geo.retry()
                    showLocation()
                }
            }
        )
        precise.setOnClickListener(
            OnClickListener@{ v: View? ->
                dialog.dismiss()
                requestLocationAccess()
            }
        )
        val update: Runnable =
            object : Runnable {
                override fun run() {
                    if (!dialog.isShowing()) return
                    details.setText(geo.detail())
                    handler.postDelayed(this, 1000)
                }
            }
        update.run()
        dialog.setOnDismissListener(
            OnDismissListener@{ d: DialogInterface? ->
                handler.removeCallbacks(update)
            }
        )
    }

    fun showSettings() {
        if (externalCapture != null) return
        if (recording || engine.photoBusy) {
            Toast.makeText(
                    this,
                    getString(R.string.ui_change_settings_after_capture_finishes),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        QualityDialog(this).show()
    }

    fun applySettings(value: CaptureSettings) {
        if (recording || engine.photoBusy) {
            Toast.makeText(
                    this,
                    getString(R.string.ui_change_settings_after_capture_finishes),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        cancelEffectPreview()
        settings = externalCapture?.model?.request?.constrain(value) ?: CaptureSettings(value)
        if (tapMode && !studioMode && !settings.experimentalSignals) {
            tapMode = false
            videoMode = cameraVideoBeforeTap
        }
        advancedMode = settings.advancedMode
        if (settings.photoFormat == 1) settings.photoFormat = 2
        if (externalCapture == null) settings.save(getSharedPreferences("signal", 0))
        // A previously revoked permission must not interrupt unrelated edits.
        if (geo.enabled != settings.location) {
            geo.updateEnabled(settings.location)
            if (settings.location && !geo.permitted()) requestLocationAccess()
        }
        ready(false)
        configureEngine()
        renderEffects()
        renderCaptureMode()
        savePrefs()
    }

    override fun configured(
        options: CameraOptions,
        settings: CaptureSettings,
        video: Boolean,
        width: Int,
        height: Int,
        detail: String,
    ) {
        if (video != videoMode || !resumed || isFinishing || isDestroyed) return
        if (settings.photoFormat != capturePhotoFormat) cancelEffectPreview()
        cameraOptions = options
        renderCameraLens()
        if (!tapMode) {
            // The GL thread may finish after this activity has closed. Only the current
            // UI callback can persist a camera fallback, never an external caller or TAP.
            val requested = this.settings
            val resolved = CaptureSettings(settings).apply { location = geo.enabled }
            this.settings = resolved
            if (externalCapture == null && resolved.outputDiffersFrom(requested))
                resolved.save(getSharedPreferences("signal", 0))
        }
        renderAudio()
        displayAspect = width / height.toFloat()
        val aw = previewArea.width
        val ah = previewArea.height
        measuredFps = 0f
        if (aw > 0 && ah > 0) {
            val vw = min(aw, (ah * displayAspect).toInt())
            val p = viewfinder.layoutParams as FrameLayout.LayoutParams
            p.width = vw
            p.height = (vw / displayAspect).toInt()
            p.gravity = Gravity.CENTER
            viewfinder.setLayoutParams(p)
        }
        count.setText(
            if (studioMode) "$width × $height"
            else if (videoMode)
                (if (captureRawVideo) "RAW · " else "") +
                    (if (captureRawVideo) this.settings.rawVideoFps else requireNotNull(engine.videoChoice).fps) +
                    " fps"
            else
                CameraOptions.photoSummary(width, height)
        )
        renderEffects()
        renderCaptureMode()
    }

    private fun cameraReadySummary(): String = if (studioMode) getString(R.string.studio_ready)
        else getString(R.string.pro_ready) + " · " + engine.description()

    override fun fps(fps: Float) {
        measuredFps = fps
        if (ready && !recording && !engine.cooling) {
            val message = if (engine.proError) getString(R.string.pro_rejected) else cameraReadySummary()
            if (status.text != message) status.text = message
        }
    }

    override fun onKeyDown(key: Int, event: KeyEvent): Boolean {
        if (key == KeyEvent.KEYCODE_VOLUME_DOWN || key == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.repeatCount == 0) shoot()
            return true
        }
        return super.onKeyDown(key, event)
    }

    private val captureBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (recording) engine.toggleVideo(sound && !captureRawVideo)
            else if (studioMode) setVideo(cameraVideoBeforeTap)
            else externalCapture?.cancel()
        }
    }

    internal inner class CaptureButton : View(this@MainActivity) {
        var p: Paint = Paint(3)

        init {
            setClickable(true)
        }

        override fun onDraw(c: Canvas) {
            val x = getWidth() / 2f
            val y = getHeight() / 2f
            val r = min(x, y) - dp(5f)
            p.setStyle(Paint.Style.STROKE)
            p.setStrokeWidth(dp(2f).toFloat())
            p.setColor(if (recording) RED else WHITE)
            c.drawCircle(x, y, r, p)
            p.setStyle(Paint.Style.FILL)
            p.setColor(if (videoMode) RED else LIME)
            if (recording)
                c.drawRoundRect(
                    x - dp(13f),
                    y - dp(13f),
                    x + dp(13f),
                    y + dp(13f),
                    dp(5f).toFloat(),
                    dp(5f).toFloat(),
                    p,
                )
            else c.drawCircle(x, y, r - dp(6f), p)
            if (studioMode) {
                p.color = BG
                p.strokeWidth = dp(3f).toFloat()
                p.strokeCap = Paint.Cap.ROUND
                c.drawLine(x, y - dp(10f), x, y + dp(4f), p)
                c.drawLine(x, y + dp(4f), x - dp(6f), y - dp(2f), p)
                c.drawLine(x, y + dp(4f), x + dp(6f), y - dp(2f), p)
                c.drawLine(x - dp(9f), y + dp(10f), x + dp(9f), y + dp(10f), p)
            } else if (!videoMode) {
                p.setColor(BG)
                c.drawRect(x - dp(8f), y - dp(2f), x + dp(8f), y + dp(2f), p)
                c.drawRect(x - dp(2f), y - dp(8f), x + dp(2f), y + dp(8f), p)
            }
        }
    }

    internal inner class Overlay : View(this@MainActivity) {
        var p: Paint = Paint(3)
        var flash: Boolean = false
        var focusX: Float = -1f
        var focusY: Float = 0f

        init {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO)
        }

        override fun onDraw(c: Canvas) {
            if (studioMode) {
                if (flash) c.drawColor(-0x55000001)
                return
            }
            val w = getWidth().toFloat()
            val h = getHeight().toFloat()
            p.setColor(0x228C9B83)
            p.setStrokeWidth(1f)
            for (i in 1..2) {
                c.drawLine(w * i / 3, 0f, w * i / 3, h, p)
                c.drawLine(0f, h * i / 3, w, h * i / 3, p)
            }
            p.setColor(-0x668000c0)
            p.setStrokeWidth(dp(1f).toFloat())
            val cx = w / 2
            val cy = h / 2
            c.drawLine(cx - dp(6f), cy, cx + dp(6f), cy, p)
            c.drawLine(cx, cy - dp(6f), cx, cy + dp(6f), p)
            if (focusX >= 0) {
                p.setStyle(Paint.Style.STROKE)
                p.setColor(LIME)
                c.drawRoundRect(
                    focusX - dp(25f),
                    focusY - dp(25f),
                    focusX + dp(25f),
                    focusY + dp(25f),
                    dp(6f).toFloat(),
                    dp(6f).toFloat(),
                    p,
                )
                p.setStyle(Paint.Style.FILL)
            }
            if (flash) c.drawColor(-0x55000001)
        }
    }

    companion object {
        val BG: Int = Color.rgb(11, 13, 15)
        val PANEL: Int = Color.rgb(32, 36, 39)
        val OUTLINE: Int = Color.rgb(55, 61, 64)
        val ACTIVE: Int = Color.rgb(38, 51, 35)
        val LIME: Int = Color.rgb(208, 242, 139)
        val WHITE: Int = Color.rgb(239, 242, 231)
        val MUTED: Int = Color.rgb(174, 184, 183)
        val RED: Int = Color.rgb(255, 74, 107)
        val MODES: Array<String> = Effects.NAMES

        // One radius for panels, fields and controls; small labels use a scaled detail radius.
        const val UI_RADIUS: Int = 12
        const val DETAIL_RADIUS: Int = 8
        const val TEXT_TITLE: Int = 18
        const val TEXT_LABEL: Int = 13
        const val TEXT_BODY: Int = 12
    }
}
