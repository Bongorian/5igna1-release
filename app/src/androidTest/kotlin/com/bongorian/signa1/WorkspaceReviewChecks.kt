package com.bongorian.signa1

import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.TextView

/** Emulator review captures plus regressions for status placement and the shared shutter. */
internal object WorkspaceReviewChecks {
    fun run(test: DeviceChecks): String {
        val locale = test.args?.getString("language") ?: "ja"
        test.changeLanguage(locale)
        fun host() = requireNotNull(test.activity)
        fun settle() {
            test.await("review camera", { host().ready && host().engine.frameSeen && !host().isDestroyed }, 30000)
            test.waitForIdleSync()
            SystemClock.sleep(800)
        }
        fun orient(landscape: Boolean) {
            val monitor = test.addMonitor(MainActivity::class.java.name, null, false)
            test.runOnMainSync { host().requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            val end = SystemClock.elapsedRealtime() + 30000
            while (SystemClock.elapsedRealtime() < end) {
                (monitor.waitForActivityWithTimeout(250) as? MainActivity)?.let { test.activity = it }
                if (!host().isDestroyed && host().resumed && host().ready && host().cameraRoot.wide == landscape) break
            }
            test.removeMonitor(monitor)
            settle()
            check(host().cameraRoot.wide == landscape)
        }
        fun snapshot(name: String) {
            settle()
            test.runOnMainSync {
                val a = host()
                a.window.decorView.findViewWithTag<View>("deviceCheckOverlay")?.visibility = View.GONE
                check(a.formatButton.lineCount == 1) { "Format label wrapped" }
                check(a.status.parent === a.cameraRoot.utilityBlock) { "Status overlays preview" }
                check(a.capture.width == a.dp(80f) && a.capture.height == a.dp(80f)) { "Shutter resized" }
                if (a.engine.proMode && a.proStrip.visibility == View.VISIBLE) {
                    for (key in listOf("exposure", "wb", "focus", "lens")) {
                        val field = a.proStrip.findViewWithTag<TextView>("pro-field:" + key)
                        if (field.visibility != View.VISIBLE) continue
                        val fieldRect = Rect()
                        check(field.getGlobalVisibleRect(fieldRect) && fieldRect.width() == field.width) { "PRO field clipped: $key" }
                    }
                }
                val visible = Rect()
                check(a.capture.getGlobalVisibleRect(visible) && visible.width() == a.capture.width && visible.height() == a.capture.height) { "Shutter clipped" }
                if (a.cameraRoot.wide) {
                    check(a.lensScroll.parent !== a.viewfinder)
                    check(a.viewfinder.findViewWithTag<View>("fx").visibility == View.GONE)
                }
            }
            test.waitForIdleSync()
            test.languageScreenshot("workspace-$locale-$name")
        }
        try {
            if (test.args?.getString("proSheets") == "true") {
                for (wide in listOf(false, true)) {
                    orient(wide)
                    test.runOnMainSync { host().engine.setProMode(true) }
                    settle()
                    for (group in listOf("exposure", "wb", "focus", "lens")) {
                        test.runOnMainSync {
                            host().window.decorView.findViewWithTag<View>("deviceCheckOverlay")?.visibility = View.GONE
                            host().showProCamera(group)
                        }
                        settle()
                        test.runOnMainSync {
                            val a = host()
                            val root = requireNotNull(a.proCameraDialog?.dialog?.window?.decorView)
                            val close = root.findViewWithTag<android.widget.ImageView>("sheet-close")
                            val visible = Rect()
                            check(close.width == a.dp(40f) && close.height == a.dp(40f))
                            check(close.width - close.paddingLeft - close.paddingRight == a.dp(20f))
                            check(close.getGlobalVisibleRect(visible) && visible.width() == close.width && visible.height() == close.height)
                            val heading = (close.parent as android.view.ViewGroup).getChildAt(0) as TextView
                            val headingBounds = Rect()
                            heading.getGlobalVisibleRect(headingBounds)
                            check(headingBounds.right < visible.left) { "PRO heading overlaps close" }
                        }
                        test.languageScreenshot("pro-sheet-$locale-${if (wide) "landscape" else "portrait"}-$group")
                        test.runOnMainSync {
                            host().proCameraDialog!!.dialog!!.window!!.decorView.findViewWithTag<View>("sheet-close").performClick()
                        }
                        test.await("PRO sheet dismissed", { host().proCameraDialog == null }, 3000)
                    }
                }
                return "PASS PRO sheets: 8 captures, 20 dp vector, 40 dp unclipped target, separate headings and working close"
            }
            orient(false)
            test.runOnMainSync {
                val a = host()
                a.applySettings(CaptureSettings(a.settings).apply { experimentalSignals = true })
                a.renderCaptureMode()
                a.chooseEffect(Effects.ROW_ERROR)
                a.faultDeckExpanded = false
                a.renderFaultDeck()
                a.engine.setProMode(false)
            }
            snapshot("01-portrait-auto")
            test.runOnMainSync {
                val a = host()
                val add = a.cameraRoot.findViewWithTag<View>("guide-add")
                check(add.isShown && !a.faultDeckExpanded && add.performClick())
                val editor = a.effectEditorOwner as EffectDialog
                check(!editor.tuning && editor.sheet!!.isShowing)
                editor.sheet!!.dismiss()
            }
            settle()
            test.runOnMainSync {
                check(!host().faultDeckExpanded)
                host().faultDeckButton.performClick()
            }
            snapshot("02-portrait-fault")
            test.runOnMainSync {
                val a = host()
                val bar = a.strength
                val chip = a.selectedRoute.getChildAt(0)
                val prefs = a.getSharedPreferences("signal", 0)
                val initial = a.effectState
                val down = SystemClock.uptimeMillis()
                fun drag(action: Int, fraction: Float) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        bar.width * fraction, bar.height * .5f, 0)
                    try { check(bar.onTouchEvent(event)) } finally { event.recycle() }
                }
                drag(MotionEvent.ACTION_DOWN, .2f)
                drag(MotionEvent.ACTION_MOVE, .72f)
                check(a.effectState.amount == bar.progress / 100f && a.effectState.amount != initial.amount)
                check(EffectStateStore.load(prefs).amount == initial.amount)
                drag(MotionEvent.ACTION_UP, .72f)
                check(EffectStateStore.load(prefs).amount == a.effectState.amount)
                val previous = bar.progress
                val key = KeyEvent.KEYCODE_DPAD_LEFT
                check(bar.onKeyDown(key, KeyEvent(KeyEvent.ACTION_DOWN, key)))
                check(bar.progress < previous && EffectStateStore.load(prefs).amount == bar.progress / 100f)
                check(a.selectedRoute.getChildAt(0) === chip) { "LEVEL replaced the active route" }
                a.commitEffects(initial)
            }
            test.runOnMainSync { host().faultDeckButton.performClick(); host().engine.setProMode(true) }
            snapshot("03-portrait-pro")
            test.runOnMainSync { host().showProCamera("exposure") }
            SystemClock.sleep(800)
            test.languageScreenshot("workspace-$locale-04-pro-exposure")
            test.runOnMainSync { host().proCameraDialog?.dialog?.dismiss(); host().engine.setProMode(false) }
            orient(true)
            test.runOnMainSync { host().settings.experimentalSignals = true; host().renderCaptureMode() }
            snapshot("05-landscape")
            val shutter = host().capture
            test.runOnMainSync { host().cameraRoot.findViewWithTag<TextView>("workspace-toggle").performClick() }
            snapshot("06-landscape-collapsed")
            check(host().capture === shutter)
            test.runOnMainSync {
                val a = host()
                a.cameraRoot.findViewWithTag<TextView>("workspace-toggle").performClick()
                val down = SystemClock.uptimeMillis()
                fun touch(action: Int, x: Float, y: Float) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        a.dp(x).toFloat(), a.dp(y).toFloat(), 0)
                    try { a.preview.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                touch(MotionEvent.ACTION_DOWN, 120f, 20f)
                touch(MotionEvent.ACTION_UP, 45f, 120f)
                check(!a.videoMode) { "Vertical drag changed mode" }
                touch(MotionEvent.ACTION_DOWN, 120f, 20f)
                touch(MotionEvent.ACTION_CANCEL, 45f, 20f)
                check(!a.videoMode) { "Cancelled swipe changed mode" }
                touch(MotionEvent.ACTION_DOWN, 120f, 20f)
                touch(MotionEvent.ACTION_UP, 45f, 20f)
                check(a.videoMode) { "Horizontal swipe did not select VIDEO" }
            }
            snapshot("07-landscape-video")
            test.runOnMainSync { host().capture.performClick() }
            test.await("recording", { host().recording }, 15000)
            test.runOnMainSync { host().cameraRoot.findViewWithTag<TextView>("workspace-toggle").performClick() }
            SystemClock.sleep(1400)
            snapshot("08-landscape-recording-collapsed")
            check(host().capture === shutter)
            test.runOnMainSync {
                val clock = host().cameraRoot.findViewWithTag<TextView>("workspace-recording-clock")
                check(clock.visibility == View.VISIBLE && clock.text.contains(":"))
            }
            test.runOnMainSync { host().onBackPressedDispatcher.onBackPressed() }
            test.await("recording stopped", { !host().recording && !host().engine.recording }, 20000)
            test.runOnMainSync { host().cameraRoot.findViewWithTag<TextView>("workspace-toggle").performClick() }
            settle()
            test.runOnMainSync { host().setVideo(false) }
            settle()
            orient(false)
            lateinit var settings: QualityDialog
            test.runOnMainSync { settings = QualityDialog(host()).also { it.show() } }
            SystemClock.sleep(1000)
            test.languageScreenshot("workspace-$locale-09-settings")
            for (tab in listOf("photo", "video", "app")) {
                test.runOnMainSync {
                    val button = settings.sheet!!.window!!.decorView.findViewWithTag<View>("settings-tab-$tab")
                    check(button.isShown && button.performClick() && button.isSelected)
                }
                test.waitForIdleSync()
                test.languageScreenshot("workspace-$locale-settings-$tab")
            }
            test.runOnMainSync { settings.sheet!!.dismiss() }
            return "PASS $locale: 12 screenshots; direct effects, all settings tabs, Back stops recording; status outside preview, 80 dp unclipped shutter, same capture instance across landscape collapse and recording/stop"
        } finally {
            test.runOnMainSync {
                host().proCameraDialog?.dialog?.dismiss()
                host().workspaceCollapsed = false
                host().cameraRoot.requestLayout()
                if (host().recording) host().capture.performClick()
            }
        }
    }
}
