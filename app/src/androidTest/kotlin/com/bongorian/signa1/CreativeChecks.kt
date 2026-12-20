package com.bongorian.signa1

import android.app.AlertDialog
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.TextView

/** Exercises the public controls without taking a picture or replacing a user's preset. */
internal object CreativeChecks {
    fun run(test: DeviceChecks): String {
        val a = requireNotNull(test.activity)
        val id = Effects.PIXEL_DAMAGE
        val start = Look(EffectState.defaults().single(id), RandomLocks.NONE)
        val first = "DEV " + SystemClock.elapsedRealtime()
        val second = "テスト " + SystemClock.elapsedRealtime()
        val prefs = a.getSharedPreferences(PresetStore.FILE, 0)
        val library = PresetStore(prefs)
        check(!library.exists(first) && !library.exists(second))
        fun ui(block: () -> Unit) {
            var outcome = Result.success(Unit)
            test.runOnMainSync { outcome = runCatching(block) }
            outcome.getOrThrow()
            test.waitForIdleSync()
        }
        fun View.click(tag: String) {
            val item = requireNotNull(findViewWithTag<View>(tag)) { "Missing $tag" }
            check(item.isEnabled && item.performClick()) { "Disabled $tag" }
        }
        fun camera(tag: String) = a.cameraRoot.click(tag)
        fun editor() = a.effectEditorOwner as EffectDialog
        fun draft(tag: String) = editor().sheet!!.window!!.decorView.click(tag)
        fun panel(tag: String) = a.creative.panel!!.sheet.window!!.decorView.click(tag)
        fun child() = requireNotNull(a.creative.panel!!.child)
        fun confirm() = child().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        fun name(value: String) {
            child().nameInput().setText(value)
            check(confirm())
        }
        fun manage(value: String, index: Int) {
            ui { panel("manage:$value") }
            ui {
                val menu = child().listView
                check(menu.performItemClick(menu.getChildAt(index), index, menu.getItemIdAtPosition(index)))
            }
        }
        val oldExpanded = a.faultDeckExpanded
        val oldAdvanced = a.advancedMode
        try {
            ui {
                if (a.rawOriginal()) a.applySettings(CaptureSettings(a.settings).apply { photoFormat = 0; rawVideo = false })
                a.advancedMode = false
                a.faultDeckExpanded = true
                a.commitEffects(start.effects, start.locks)
            }
            test.await("preview ready", { a.ready && !a.rawOriginal() }, 20000)
            var down = 0L
            fun touch(view: View, action: Int, x: Float) {
                val now = SystemClock.uptimeMillis()
                if (action == MotionEvent.ACTION_DOWN) down = now
                val event = MotionEvent.obtain(down, now, action, view.width*x, view.height*.5f, 0)
                try { check(view.onTouchEvent(event)) } finally { event.recycle() }
            }
            ui {
                touch(a.strength, MotionEvent.ACTION_DOWN, .2f)
                touch(a.strength, MotionEvent.ACTION_MOVE, .4f)
                touch(a.strength, MotionEvent.ACTION_MOVE, .8f)
                touch(a.strength, MotionEvent.ACTION_UP, .8f)
                val moved = a.creative.current
                check(!start.same(moved))
                camera("edit-undo")
                check(start.same(a.creative.current))
                camera("edit-redo")
                check(moved.same(a.creative.current))
                camera("edit-undo")
                a.showEffect(id)
            }
            ui {
                val slider = editor().body!!.findViewWithTag<View>("density")
                touch(slider, MotionEvent.ACTION_DOWN, .15f)
                touch(slider, MotionEvent.ACTION_MOVE, .35f)
                touch(slider, MotionEvent.ACTION_MOVE, .85f)
                touch(slider, MotionEvent.ACTION_UP, .85f)
                check(editor().draft.get(id, "density") > .7f)
                draft("edit-undo")
                check(editor().draft.sameStage(id, start.effects.parameters()))
                draft("lock:density")
                draft("lock:#seed")
                check(!editor().body!!.findViewWithTag<View>("reseed").isEnabled)
                draft("edit-undo")
                check(editor().locks.count == 1)
                draft("edit-redo")
                draft("random-chain")
                check(editor().state().enabled(id))
                check(editor().draft.get(id, "density") == start.effects.parameters().get(id, "density"))
                draft("chain-close")
            }
            ui {
                check(start.same(a.creative.current))
                check(a.cameraRoot.findViewWithTag<View>("edit-redo").isEnabled)
                a.showEffect(id)
            }
            ui {
                draft("lock:*")
                draft("random-chain")
                check(editor().draft.sameStage(id, start.effects.parameters()))
                draft("apply")
            }
            ui {
                val edited = a.creative.current
                check(edited.locks.has(id, RandomLocks.ALL))
                camera("edit-undo")
                check(start.same(a.creative.current))
                camera("edit-redo")
                check(edited.same(a.creative.current))
                camera("lock:level")
                camera("presets")
            }
            val saved = a.creative.current
            ui { panel("preset-new") }
            ui { name("  $first  ") }
            check(prefs.getString(first,null) == saved.encode())
            ui { panel("preset-new") }
            ui {
                name(first)
                check(child().isShowing && child().nameInput().error != null)
                child().dismiss()
            }
            manage(first, 0)
            ui { name(second) }
            check(!library.exists(first) && library.exists(second))
            ui { panel("locks-clear"); check(a.creative.locks.count == 0) }
            ui { panel("load:$second") }
            ui {
                check(a.creative.current.same(saved))
                camera("edit-undo")
                check(a.creative.locks.count == 0)
                camera("presets")
            }
            manage(second, 1)
            ui { check(confirm()) }
            check(prefs.getString(second,null) == a.creative.current.encode())
            manage(second, 2)
            ui { check(confirm()) }
            ui { check(!library.exists(second)); a.creative.panel!!.sheet.dismiss() }
            ui { a.commitEffects(start.effects, start.locks) }
            test.await("camera focus", { a.preview.hasWindowFocus() && a.ready }, 5000)
            for (end in intArrayOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) {
                ui { touch(a.preview, MotionEvent.ACTION_DOWN, .5f) }
                test.await("compare", { a.engine.compareOriginal }, 3000)
                val count = a.engine.renderedFrames
                test.await("source presented", { a.engine.renderedFrames > count }, 5000)
                ui {
                    check(a.viewfinder.findViewWithTag<TextView>("fx").text == a.getString(R.string.compare_original))
                    touch(a.preview, end, .5f)
                    check(!a.engine.compareOriginal && a.creative.current.same(start))
                }
            }
            return "PASS LEVEL drag grouping, draft undo/redo, cancel/apply, locks, shuffle, preset CRUD and duplicates, compare release/cancel"
        } finally {
            library.delete(first)
            library.delete(second)
            ui {
                a.compareOriginal(false)
                a.creative.panel?.sheet?.dismiss()
                (a.effectEditorOwner as? EffectDialog)?.sheet?.dismiss()
                a.advancedMode = oldAdvanced
                a.faultDeckExpanded = oldExpanded
            }
        }
    }

    private fun AlertDialog.nameInput() = window!!.decorView.findViewWithTag<EditText>("preset-name")
}
