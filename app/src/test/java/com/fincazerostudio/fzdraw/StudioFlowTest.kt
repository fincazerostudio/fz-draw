package com.fincazerostudio.fzdraw

import android.app.Application
import android.graphics.Color
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.ui.canvas.DrawingCanvasView
import com.fincazerostudio.fzdraw.ui.studio.AppScreen
import com.fincazerostudio.fzdraw.ui.studio.StudioViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the app the way the buttons, keyboard and fingers do. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioFlowTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < end) { "Timed out: $what" }
            Thread.sleep(5)
        }
    }

    private fun StudioViewModel.settle() = waitFor("busy work") { !isLoadingDocument }

    private fun studio(): StudioViewModel = StudioViewModel(app).apply {
        settle()
        createNewProject("Test", 400, 300)
        settle()
    }

    @Test fun cropRotateAndFlattenCanBeUndone() {
        val vm = studio()
        vm.document!!.fillLayer(Color.RED)
        vm.applyCrop(Rect(0, 0, 100, 200)); vm.settle()
        assertEquals(100, vm.document!!.width)
        vm.undo()
        assertEquals(400, vm.document!!.width)
        assertEquals(Color.RED, vm.document!!.activeLayer.bitmap.getPixel(300, 250))
        vm.redo()
        assertEquals(100, vm.document!!.width)
        vm.undo()

        vm.rotateCanvas90(true); vm.settle()
        assertEquals(300, vm.document!!.width)
        vm.undo()
        assertEquals(400, vm.document!!.width)

        vm.document!!.addLayer()
        vm.flattenImage(); vm.settle()
        assertEquals(1, vm.document!!.layers.size)
        vm.undo()
        assertEquals(2, vm.document!!.layers.size)
        // The crop/rotate/flatten copies are gone or linked, and the step before them is still undoable
        vm.undo(); vm.undo()
        assertEquals(0, vm.document!!.activeLayer.bitmap.getPixel(300, 250))
    }

    @Test fun leavingAndReopeningKeepsArtwork() {
        val vm = studio()
        val id = vm.document!!.id
        vm.document!!.fillLayer(Color.BLUE)
        vm.returnToGallery(); vm.settle()
        assertEquals(AppScreen.GALLERY, vm.currentScreen)
        vm.createNewProject("Other", 300, 300); vm.settle()
        vm.openProject(id)
        vm.saveInBackground() // leaving the app in the middle of opening
        vm.settle()
        assertEquals(id, vm.document!!.id)
        assertEquals(Color.BLUE, vm.document!!.activeLayer.bitmap.getPixel(5, 5))
    }

    @Test fun quickFilterRespectsLock() {
        val vm = studio()
        val doc = vm.document!!
        doc.fillLayer(Color.RED)
        vm.applyQuickInvert(); vm.settle()
        assertEquals(Color.CYAN, doc.activeLayer.bitmap.getPixel(5, 5))
        doc.updateLayerState(doc.activeLayerIndex) { it.copy(locked = true) }
        vm.applyQuickInvert(); vm.settle()
        assertEquals(Color.CYAN, doc.activeLayer.bitmap.getPixel(5, 5))
    }

    @Test fun keyboardShortcuts() {
        val vm = studio()
        val fg = vm.activeColor; val bg = vm.secondaryColor
        assertTrue(vm.handleShortcut(KeyEvent.KEYCODE_X, ctrl = false, shift = false))
        assertEquals(bg to fg, vm.activeColor to vm.secondaryColor)
        assertTrue(vm.handleShortcut(KeyEvent.KEYCODE_V, ctrl = false, shift = false))
        assertEquals(DrawingTool.MOVE, vm.activeTool)
        vm.handleShortcut(KeyEvent.KEYCODE_E, ctrl = false, shift = false)
        vm.handleShortcut(KeyEvent.KEYCODE_E, ctrl = false, shift = false)
        assertEquals(DrawingTool.BACKGROUND_ERASER, vm.activeTool)
        assertTrue(vm.handleShortcut(KeyEvent.KEYCODE_F5, ctrl = false, shift = false))
        vm.document!!.fillLayer(Color.RED)
        assertTrue(vm.handleShortcut(KeyEvent.KEYCODE_Z, ctrl = true, shift = false))
        assertEquals(0, vm.document!!.activeLayer.bitmap.getPixel(5, 5))
        assertFalse(vm.handleShortcut(KeyEvent.KEYCODE_VOLUME_UP, ctrl = false, shift = false))
    }

    private fun event(action: Int, down: Long, vararg pts: Pair<Float, Float>): MotionEvent {
        val props = Array(pts.size) { i ->
            MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        val coords = Array(pts.size) { i ->
            MotionEvent.PointerCoords().apply { x = pts[i].first; y = pts[i].second; pressure = 1f; size = 1f }
        }
        return MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test fun tapFillsButPinchDoesNot() {
        val doc = CanvasDocument(width = 300, height = 300)
        val view = DrawingCanvasView(app)
        view.layout(0, 0, 600, 600)
        view.document = doc
        view.activeTool = DrawingTool.FILL_BUCKET
        view.activeColor = Color.RED
        val t = SystemClock.uptimeMillis()
        val a = 300f to 300f; val b = 400f to 400f
        val secondFinger = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        view.onTouchEvent(event(MotionEvent.ACTION_DOWN, t, a))
        view.onTouchEvent(event(MotionEvent.ACTION_POINTER_DOWN or secondFinger, t, a, b))
        view.onTouchEvent(event(MotionEvent.ACTION_POINTER_UP or secondFinger, t, a, b))
        view.onTouchEvent(event(MotionEvent.ACTION_UP, t, a))
        assertEquals(0, doc.activeLayer.bitmap.getPixel(150, 150))
        view.onTouchEvent(event(MotionEvent.ACTION_DOWN, t, a))
        view.onTouchEvent(event(MotionEvent.ACTION_UP, t, a))
        assertEquals(Color.RED, doc.activeLayer.bitmap.getPixel(150, 150))
    }
}
