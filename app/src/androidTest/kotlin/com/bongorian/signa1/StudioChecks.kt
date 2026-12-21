package com.bongorian.signa1

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.os.SystemClock
import android.view.View
import androidx.core.content.FileProvider
import java.io.File

internal object StudioChecks {
    fun run(t: DeviceChecks): String {
        val demo = t.args?.getString("demo") == "true"
        if (demo) t.args?.getString("language")?.let(t::changeLanguage)
        val a = requireNotNull(t.activity)
        val file = File(a.cacheDir, "camera-requests/studio-check.jpg").apply { parentFile!!.mkdirs() }
        val camera = Look(EffectState.defaults().single(Effects.ROW_ERROR), RandomLocks.NONE.toggleLevel())
        if (!demo) {
            val bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            android.graphics.Canvas(bitmap).drawRect(0f, 0f, 480f, 320f, android.graphics.Paint().apply { color = Color.RED })
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it) }
            bitmap.recycle()
            PhotoMetadata.write(file, null, null, 123L, 480, 640,
                android.location.Location("fixture").apply { latitude = 35.0; longitude = 139.0 }, "test")
        }
        val original = file.readBytes()
        val uri = FileProvider.getUriForFile(a, a.packageName + ".camera-files", file)
        fun ui(action: () -> Unit) {
            var checked = Result.success(Unit)
            t.runOnMainSync { checked = runCatching(action) }
            checked.getOrThrow()
        }
        fun deck(tag: String) = (a.effectEditorOwner as LookDeck).let {
            it.content.findViewWithTag<View>(tag).performClick()
        }
        ui {
            if (demo) a.window.decorView.findViewWithTag<View>("deviceCheckOverlay")?.visibility = View.GONE
            a.applySettings(CaptureSettings(a.settings).apply {
                experimentalSignals = false
                advancedMode = false
                lightMode = false
            })
            a.applyFaultConfig(FaultConfig.defaults().enabled(false))
            a.commitEffects(camera.effects, camera.locks)
        }
        val monitor = t.addMonitor(IntentFilter(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addDataType("image/*")
        }, Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri)), true)
        try {
            ui { check(a.studioTab.performClick()) }
            t.await("Studio picker", { a.ready && a.studioMode && a.engine.tapSource?.ready == true }, 20000)
        } finally { t.removeMonitor(monitor) }
        check(a.engine.camera == null && !a.videoMode && a.capturePhotoFormat == 0)
        check(a.tapTab.visibility == View.GONE && a.studioTab.isSelected && a.geoButton.visibility == View.GONE)
        val start = a.engine.renderedFrames
        SystemClock.sleep(1300)
        val idle = a.engine.renderedFrames - start
        check(idle in 1..5) { "Idle render count $idle" }
        if (!demo) {
            val before = a.latest
            ui { a.shoot() }
            t.await("Studio unfiltered copy", { a.latest != before && !a.engine.photoBusy && a.ready }, 15000)
            val image = a.contentResolver.openInputStream(requireNotNull(a.latest)).use { BitmapFactory.decodeStream(it)!! }
            check(image.width == 480 && image.height == 640)
            check(Color.red(image.getPixel(240, 100)) > 235 && Color.blue(image.getPixel(240, 500)) > 235)
            image.recycle()
        }
        if (demo) {
            fun capture(name: String) {
                t.waitForIdleSync()
                SystemClock.sleep(850)
                t.saveUi("example-$name.png")
            }
            ui { a.commitEffects(EffectState.defaults(), RandomLocks.NONE) }
            capture("clean")
            ui { a.studioLooks.performClick() }
            t.waitForIdleSync()
            ui { deck("looks-1") }
            capture("looks")
            ui { deck("looks-original") }
            capture("original")
            ui { deck("looks-1"); deck("looks-apply") }
            capture("neon")
            ui { a.faultDeckButton.performClick() }
            capture("level")
            ui {
                a.faultDeckButton.performClick()
                a.cameraRoot.findViewWithTag<View>("guide-add").performClick()
            }
            capture("catalog")
            ui { (a.effectEditorOwner as EffectDialog).sheet!!.dismiss() }
            t.waitForIdleSync()
            for (i in listOf(4, 6, 7)) {
                ui { a.studioLooks.performClick() }
                t.waitForIdleSync()
                ui { deck("looks-$i"); deck("looks-apply") }
                capture("look$i")
            }
            ui { a.commitEffects(camera.effects, camera.locks) }
        }
        ui { a.studioLooks.performClick() }
        t.waitForIdleSync()
        ui { deck("looks-2") }
        val active = a.engine.renderedFrames
        t.await("Animated preview", { a.engine.renderedFrames > active + 4 }, 5000)
        ui { deck("looks-original"); check(a.engine.compareOriginal); deck("looks-close") }
        t.waitForIdleSync()
        check(!a.engine.compareOriginal && a.creative.current.same(camera))
        ui { a.studioLooks.performClick() }
        t.waitForIdleSync()
        ui { deck("looks-0") }
        if (demo) { SystemClock.sleep(700); t.saveUi("studio-looks.png") }
        ui { deck("looks-apply") }
        t.waitForIdleSync()
        check(a.creative.current.same(StudioLooks.collection.first()))
        check(EffectStateStore.load(a.getSharedPreferences("signal", 0)).sameControls(camera.effects))
        ui { a.cameraRoot.findViewWithTag<View>("edit-undo").performClick() }
        check(a.creative.current.same(camera))
        ui { a.cameraRoot.findViewWithTag<View>("edit-redo").performClick() }
        check(a.creative.current.same(StudioLooks.collection.first()))
        SystemClock.sleep(650)
        if (demo) t.saveUi("studio.png")
        val before = a.latest
        ui { a.shoot() }
        t.await("Studio JPEG", { a.latest != before && a.ready && !a.engine.photoBusy }, 20000)
        check(file.readBytes().contentEquals(original) && uri != a.latest)
        a.contentResolver.openInputStream(requireNotNull(a.latest)).use {
            val exif = ExifInterface(requireNotNull(it))
            check(!exif.getLatLong(FloatArray(2)))
            val description = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)
            check(description?.contains("STUDIO JPEG copy") == true)
            check(SavedSignal.read(description)?.state?.sameControls(a.effectState) == true)
        }
        ui { a.onBackPressedDispatcher.onBackPressed() }
        t.await("Camera after Studio", { !a.tapMode && a.ready && a.engine.camera != null }, 15000)
        check(a.creative.current.same(camera))
        if (!demo) {
            ui { a.openGallery() }
            t.await("Gallery Studio action", { a.mediaPreview?.image?.drawable != null }, 10000)
            ui { check(a.mediaPreview!!.panel.findViewWithTag<View>("media-studio").performClick()) }
            t.await("Gallery to Studio", { a.ready && a.studioMode && a.engine.tapSource?.ready == true }, 15000)
            check(a.tapInput?.uri == a.latest)
            ui { a.photoTab.performClick() }
            t.await("Leave gallery copy", { a.ready && !a.studioMode && a.engine.camera != null }, 15000)
        }
        return "PASS image picker, Studio idle=$idle, live preview, compare, cancel, isolated undo, JPEG copy, EXIF, camera restore"
    }
}
