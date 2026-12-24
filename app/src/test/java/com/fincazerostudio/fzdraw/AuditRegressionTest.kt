package com.fincazerostudio.fzdraw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import com.fincazerostudio.fzdraw.engine.BrushEngine
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.engine.ImageFiltersEngine
import com.fincazerostudio.fzdraw.engine.ProjectStorage
import com.fincazerostudio.fzdraw.engine.PsdCodec
import com.fincazerostudio.fzdraw.engine.StrokeSample
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.GradientToolConfig
import com.fincazerostudio.fzdraw.model.ImageAdjustments
import com.fincazerostudio.fzdraw.model.ShapeToolConfig
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One test per problem found in the audit, so none of them can quietly come back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuditRegressionTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val defaultHistoryBytes = CanvasDocument.maxHistoryBytes

    @After fun restoreHistoryLimit() { CanvasDocument.maxHistoryBytes = defaultHistoryBytes }

    private fun newDoc(size: Int = 300) = CanvasDocument(width = size, height = size)
    private fun projectDir(d: CanvasDocument) = File(ctx.filesDir, "projects/${d.id}")
    private fun CanvasDocument.px(layer: Int = activeLayerIndex, x: Int = 5, y: Int = 5) = layers[layer].bitmap.getPixel(x, y)
    private fun CanvasDocument.maskAlpha(x: Int = 5, y: Int = 5) = Color.alpha(activeLayer.maskBitmap!!.getPixel(x, y))

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 4) {
        for (shift in listOf(24, 16, 8, 0)) {
            val diff = abs(((expected ushr shift) and 0xFF) - ((actual ushr shift) and 0xFF))
            assertTrue("expected ${Integer.toHexString(expected)} but was ${Integer.toHexString(actual)}", diff <= tolerance)
        }
    }

    private fun stroke(doc: CanvasDocument, tool: DrawingTool, color: Int) {
        val engine = BrushEngine()
        val cfg = ActiveBrushConfig(preset = BuiltInBrushes.all[0], size = 40f, opacity = 1f)
        val samples = (0..30).map { StrokeSample(50f + it * 6f, 150f, 0.8f, 0f, 0f, it * 8L) }
        doc.beginStrokeUndoCapture()
        engine.beginStroke(samples[0], doc.activeLayer, doc.width, doc.height, tool, cfg, color, DrawingGuideMode.NONE)
        for (s in samples.drop(1)) {
            engine.continueStroke(s, doc.activeLayer, doc.width, doc.height, tool, cfg, color, DrawingGuideMode.NONE)
        }
        doc.commitStrokeUndoCapture(engine.endStroke())
    }

    // --- Losing artwork ---

    @Test fun saveAndReopenKeepsEverything() = runBlocking {
        val storage = ProjectStorage(ctx)
        val doc = newDoc()
        stroke(doc, DrawingTool.BRUSH, Color.RED)
        doc.addLayer(); doc.fillLayer(Color.BLUE); doc.addLayerMask()
        assertNotNull(storage.saveDocument(doc))
        val loaded = storage.loadDocument(doc.id)!!
        assertEquals(2, loaded.layers.size)
        assertEquals(Color.RED, loaded.px(0, 150, 150))
        assertEquals(Color.BLUE, loaded.px(1))
        assertTrue(loaded.layers[1].state.hasMask)
        assertTrue(loaded.damagedLayerNames.isEmpty())
        assertTrue(projectDir(doc).list()!!.none { it.endsWith(".tmp") })
    }

    @Test fun closedDocumentNeverOverwritesItsSavedFiles() = runBlocking {
        val storage = ProjectStorage(ctx)
        val doc = newDoc()
        doc.fillLayer(Color.RED); doc.addLayer()
        storage.saveDocument(doc)
        doc.recycle()
        assertNull(storage.saveDocument(doc))
        assertEquals(2, projectDir(doc).list()!!.count { it.startsWith("layer_") })
        assertEquals(Color.RED, storage.loadDocument(doc.id)!!.px(0))
    }

    @Test fun editingWhileSavingIsSafe() = runBlocking {
        val storage = ProjectStorage(ctx)
        val doc = newDoc(600)
        val editing = launch { repeat(60) { doc.addLayer(); delay(3); doc.deleteLayer(); delay(3) } }
        val saving = launch { while (editing.isActive) { storage.saveDocument(doc); delay(1) } }
        editing.join(); saving.join()
        doc.fillLayer(Color.GREEN)
        assertNotNull(storage.saveDocument(doc))
        val loaded = storage.loadDocument(doc.id)!!
        assertEquals(doc.layers.size, loaded.layers.size)
        assertEquals(Color.GREEN, loaded.px(doc.activeLayerIndex))
    }

    @Test fun damagedLayerIsReportedAndKept() = runBlocking {
        val storage = ProjectStorage(ctx)
        val doc = newDoc()
        storage.saveDocument(doc)
        projectDir(doc).listFiles()!!.first { it.name.startsWith("layer_") }.writeBytes(byteArrayOf(1, 2, 3))
        val loaded = storage.loadDocument(doc.id)!!
        assertEquals(1, loaded.damagedLayerNames.size)
        storage.saveDocument(loaded)
        val kept = projectDir(doc).listFiles()!!.single { it.name.startsWith("damaged_") }
        assertEquals(3L, kept.length())
    }

    @Test fun smallCropReopensAtTheSameSize() = runBlocking {
        val storage = ProjectStorage(ctx)
        val crop = newDoc(800).createCroppedDocument(Rect(0, 0, 100, 400))!!
        storage.saveDocument(crop)
        val loaded = storage.loadDocument(crop.id)!!
        assertEquals(100 to 400, loaded.width to loaded.height)
    }

    // --- Undo ---

    @Test fun cropLinksBackToTheOriginal() {
        val doc = newDoc()
        doc.fillLayer(Color.RED)
        val crop = doc.createCroppedDocument(Rect(0, 0, 100, 100))!!
        crop.linkPrevious(doc, "Crop")
        assertTrue(crop.canUndo && !crop.hasOwnUndo)
        assertEquals("Crop", crop.getHistoryTimeline().first.first())
        assertEquals(doc, crop.previousDocument)
        assertEquals(crop, doc.nextDocument)
        doc.fillLayer(Color.BLUE) // editing after undoing the crop discards the redo copy
        assertNull(doc.nextDocument)
        assertTrue(crop.isRecycled)
        assertEquals(Color.BLUE, doc.px())
    }

    @Test fun undoMemoryIsLimited() {
        CanvasDocument.maxHistoryBytes = 10L * 1024 * 1024
        val doc = CanvasDocument(width = 1024, height = 1024)
        repeat(12) { doc.fillLayer(if (it % 2 == 0) Color.RED else Color.BLUE) }
        // The newest 3 steps are always kept, at 8 MB each
        assertTrue("${doc.historyBytes}", doc.historyBytes <= 24L * 1024 * 1024)
        assertTrue(doc.undo())
        assertEquals(Color.RED, doc.px())
    }

    @Test fun smallEditsStoreOnlyTheChangedArea() {
        val doc = CanvasDocument(width = 1024, height = 1024)
        val sel = Path().apply { addRect(10f, 10f, 60f, 60f, Path.Direction.CW) }
        doc.fillLayer(Color.RED, selectionPath = sel)
        assertTrue("${doc.historyBytes}", doc.historyBytes < 40_000)
        doc.undo(); assertEquals(0, doc.px(x = 30, y = 30))
        doc.redo(); assertEquals(Color.RED, doc.px(x = 30, y = 30))
        assertEquals(0, doc.px(x = 100, y = 100))
    }

    // --- Tools ---

    @Test fun magicEraserErases() {
        val doc = newDoc()
        doc.fillLayer(Color.WHITE)
        assertTrue(doc.magicEraseAt(10, 10, 0.16f))
        assertEquals(0, doc.px())
        doc.undo()
        assertEquals(Color.WHITE, doc.px())
    }

    @Test fun bucketFillStaysInsideTheSelection() {
        val doc = newDoc()
        val sel = Path().apply { addRect(0f, 0f, 100f, 300f, Path.Direction.CW) }
        assertTrue(doc.floodFillActiveLayer(10, 10, Color.RED, 0.16f, sel))
        assertEquals(Color.RED, doc.px())
        assertEquals(0, doc.px(x = 200, y = 200))
    }

    @Test fun retouchingKeepsTransparency() {
        val tools = listOf(
            DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE, DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH,
            DrawingTool.SPOT_HEAL, DrawingTool.COLOR_REPLACEMENT, DrawingTool.SMUDGE
        )
        for (tool in tools) {
            val doc = newDoc()
            doc.fillLayer(Color.argb(80, 200, 40, 40))
            stroke(doc, tool, Color.GREEN)
            val alpha = Color.alpha(doc.px(x = 140, y = 150))
            assertTrue("$tool changed alpha 80 to $alpha", abs(alpha - 80) <= 8)
        }
    }

    @Test fun smudgeStillMovesPaint() {
        val doc = newDoc()
        doc.fillLayer(Color.RED, selectionPath = Path().apply { addRect(0f, 0f, 120f, 300f, Path.Direction.CW) })
        stroke(doc, DrawingTool.SMUDGE, Color.GREEN)
        assertTrue(Color.alpha(doc.px(x = 130, y = 150)) > 40)
    }

    @Test fun filterGoesToTheLayerItStartedOn() {
        val doc = newDoc()
        doc.fillLayer(Color.RED); doc.addLayer(); doc.fillLayer(Color.BLUE)
        val id = doc.layers[0].state.id
        val out = ImageFiltersEngine.invertColors(doc.layers[0].copyBitmap())
        assertTrue(doc.commitLayerReplacement(id, out, "Invert"))
        assertEquals(Color.CYAN, doc.px(0))
        assertEquals(Color.BLUE, doc.px(1))
        doc.undo()
        assertEquals(Color.RED, doc.px(0))
    }

    @Test fun lockedLayerRefusesFilters() {
        val doc = newDoc()
        doc.fillLayer(Color.RED)
        doc.updateLayerState(0) { it.copy(locked = true) }
        val out = ImageFiltersEngine.invertColors(doc.activeLayer.copyBitmap())
        assertFalse(doc.commitLayerReplacement(doc.activeLayer.state.id, out, "Invert"))
        assertEquals(Color.RED, doc.px())
    }

    @Test fun transformGoesToTheLayerItStartedOn() {
        val doc = newDoc()
        doc.fillLayer(Color.RED); doc.addLayer(); doc.fillLayer(Color.BLUE)
        doc.applyLayerTransform(Matrix().apply { setTranslate(100f, 0f) }, null, doc.layers[0].state.id)
        assertEquals(0, doc.px(0))
        assertEquals(Color.BLUE, doc.px(1))
    }

    @Test fun editsGoToTheMaskWhileEditingIt() {
        val doc = newDoc()
        doc.fillLayer(Color.RED); doc.addLayerMask()
        doc.fillLayer(Color.BLACK)
        assertEquals(0, doc.maskAlpha())
        doc.undo(); assertEquals(255, doc.maskAlpha())
        assertTrue(doc.floodFillActiveLayer(5, 5, Color.BLACK, 0.1f))
        assertEquals(0, doc.maskAlpha())
        doc.fillLayer(Color.WHITE); assertEquals(255, doc.maskAlpha())
        doc.drawGradient(0f, 0f, 300f, 0f, Color.BLACK, Color.WHITE, GradientToolConfig(toTransparent = false), null)
        assertTrue(doc.maskAlpha(x = 5) < 20 && doc.maskAlpha(x = 295) > 235)
        doc.fillLayer(Color.WHITE)
        doc.drawShape(50f, 50f, 250f, 250f, Color.BLACK, Color.BLACK, ShapeToolConfig(fillEnabled = true), null)
        assertEquals(0, doc.maskAlpha(150, 150))
        doc.fillLayer(Color.WHITE)
        stroke(doc, DrawingTool.PIXEL_PENCIL, Color.BLACK)
        assertEquals(0, doc.maskAlpha(140, 150))
        assertEquals("artwork must be untouched", Color.RED, doc.px(x = 140, y = 150))
    }

    @Test fun mergeDownLooksTheSame() {
        for (clip in listOf(false, true)) {
            val doc = newDoc()
            doc.fillLayer(Color.RED)
            doc.addLayerMask()
            doc.fillLayer(Color.BLACK, selectionPath = Path().apply { addRect(0f, 0f, 150f, 300f, Path.Direction.CW) })
            doc.updateLayerState(0) { it.copy(opacity = 0.4f, editingMask = false) }
            doc.addLayer(); doc.fillLayer(Color.BLUE)
            doc.updateLayerState(1) { it.copy(opacity = 0.5f, clippingMask = clip) }
            doc.rebuildComposite()
            val before = listOf(5, 250).map { doc.compositeBitmap.getPixel(it, 5) }
            assertTrue(doc.mergeLayerDown())
            assertEquals(1, doc.layers.size)
            listOf(5, 250).forEachIndexed { i, x -> assertNear(before[i], doc.compositeBitmap.getPixel(x, 5)) }
            doc.undo()
            assertEquals(2, doc.layers.size)
            assertEquals(0.4f, doc.layers[0].state.opacity, 0.001f)
            assertTrue(doc.layers[0].state.hasMask)
            listOf(5, 250).forEachIndexed { i, x -> assertNear(before[i], doc.compositeBitmap.getPixel(x, 5)) }
            doc.redo()
            listOf(5, 250).forEachIndexed { i, x -> assertNear(before[i], doc.compositeBitmap.getPixel(x, 5)) }
        }
    }

    @Test fun blurHasNoDarkEdge() {
        val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(b).drawRect(0f, 0f, 150f, 300f, Paint().apply { color = Color.WHITE })
        val edge = ImageFiltersEngine.applyAdjustments(b, ImageAdjustments(blurRadius = 20)).getPixel(152, 150)
        assertTrue(Color.alpha(edge) in 20..235)
        assertTrue(Integer.toHexString(edge), Color.red(edge) >= 250)
    }

    // --- PSD files ---

    private fun psd(w: Int, h: Int, tail: (DataOutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.writeBytes("8BPS"); d.writeShort(1); d.write(ByteArray(6)); d.writeShort(3); d.writeInt(h); d.writeInt(w)
        d.writeShort(8); d.writeShort(3); d.writeInt(0); d.writeInt(0)
        tail(d)
        return out.toByteArray()
    }

    @Test fun psdRoundTrip() {
        val doc = newDoc()
        doc.fillLayer(Color.RED); doc.addLayer(name = "Ink"); stroke(doc, DrawingTool.BRUSH, Color.BLUE)
        val out = ByteArrayOutputStream()
        PsdCodec.writePsd(doc, out)
        val back = PsdCodec.readPsd(out.toByteArray().inputStream())
        // The paper color is exported as its own bottom layer
        assertEquals(listOf("Background") + doc.layers.map { it.state.name }, back.layers.map { it.state.name })
        assertEquals(doc.px(1, 150, 150), back.px(2, 150, 150))
    }

    @Test fun oversizedPsdIsRefusedClearly() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            PsdCodec.readPsd(psd(5000, 300) { it.writeInt(0) }.inputStream())
        }
        assertTrue(e.message!!.contains("too big"))
    }

    @Test fun hostilePsdCannotExhaustMemory() {
        // Claims 2 GB of layer data but contains none
        assertThrows(Exception::class.java) {
            PsdCodec.readPsd(psd(300, 300) { it.writeInt(Int.MAX_VALUE) }.inputStream())
        }
    }
}
