package com.fincazerostudio.fzdraw

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Path
import android.net.Uri
import android.os.Looper
import com.fincazerostudio.fzdraw.engine.BackupArchive
import com.fincazerostudio.fzdraw.engine.BrushEngine
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.engine.LiquifyEngine
import com.fincazerostudio.fzdraw.engine.ProjectStorage
import com.fincazerostudio.fzdraw.engine.StrokeSample
import com.fincazerostudio.fzdraw.engine.Timelapse
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.LiquifyMode
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.TextToolConfig
import com.fincazerostudio.fzdraw.ui.canvas.DrawingCanvasView
import com.fincazerostudio.fzdraw.ui.gallery.GallerySort
import com.fincazerostudio.fzdraw.ui.studio.StudioViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Backup, sharing, folders, editable text, liquify, perspective, gallery sorting, simple mode, time-lapse. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioUpgradesTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val files: File get() = app.filesDir

    private fun newDoc(size: Int = 200) = CanvasDocument(width = size, height = size)
    private fun save(doc: CanvasDocument) = runBlocking { ProjectStorage(app).saveDocument(doc) }
    private fun load(id: String) = runBlocking { ProjectStorage(app).loadDocument(id) }

    private fun studio(): StudioViewModel = StudioViewModel(app).apply {
        settle()
        createNewProject("Test", 400, 300)
        settle()
    }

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

    // --- Backup ---

    private fun backup() = ByteArrayOutputStream().also { BackupArchive(files).write(it) }.toByteArray()
    private fun restore(zip: ByteArray) = BackupArchive(files).restore(ByteArrayInputStream(zip))

    private fun zipOf(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test fun backupBringsEverythingBackOnAnotherTablet() {
        val doc = newDoc().apply { fillLayer(Color.RED) }
        save(doc)
        File(files, "brush_tips").mkdirs()
        File(files, "brush_tips/tip1.png").writeText("tip")
        File(files, "custom_brushes.json").writeText("""[{"id":"b1","customTipPath":"/old/tablet/brush_tips/tip1.png"}]""")
        val zip = backup()

        files.listFiles()!!.forEach { it.deleteRecursively() }
        val result = restore(zip)
        assertEquals(1, result.added)
        assertEquals(Color.RED, load(doc.id)!!.activeLayer.bitmap.getPixel(5, 5))
        val path = JSONArray(File(files, "custom_brushes.json").readText()).getJSONObject(0).getString("customTipPath")
        assertEquals("tip", File(path).readText())
        assertTrue(path.startsWith(files.absolutePath))
        assertFalse(File(files, "restore_tmp").exists())
    }

    @Test fun restoreNeverReplacesNewerWork() {
        val doc = newDoc().apply { fillLayer(Color.RED) }
        save(doc)
        val zip = backup()
        assertEquals(1, restore(zip).alreadyHere)

        Thread.sleep(5)
        doc.fillLayer(Color.BLUE)
        save(doc)
        assertEquals(1, restore(zip).added)
        assertEquals(Color.BLUE, load(doc.id)!!.activeLayer.bitmap.getPixel(5, 5))
        val all = runBlocking { ProjectStorage(app).listProjects() }
        val copy = all.single { it.id != doc.id }
        assertTrue(copy.title.endsWith("(restored)"))
        assertEquals(Color.RED, load(copy.id)!!.activeLayer.bitmap.getPixel(5, 5))
    }

    @Test fun tamperedBackupsCannotEscape() {
        val good = """{"id":"../../evil","title":"x","updatedAt":1,"layers":[{"id":"a"}]}"""
        val badLayer = """{"id":"p2","updatedAt":1,"layers":[{"id":"../../../preferences"}]}"""
        val result = restore(zipOf(
            BackupArchive.MARKER to "{}",
            "../evil.txt" to "x", "projects/../../evil.txt" to "x", "/evil.txt" to "x",
            "projects/p1/../../evil.txt" to "x", "preferences.json" to "x",
            "projects/p1/manifest.json" to good, "projects/p2/manifest.json" to badLayer
        ))
        assertEquals(1, result.added)
        assertEquals(1, result.damaged)
        assertEquals("p1", JSONObject(File(files, "projects/p1/manifest.json").readText()).getString("id"))
        assertFalse(File(files, "projects/p2").exists())
        assertFalse(File(files, "preferences.json").exists())
        assertTrue(files.parentFile!!.walkTopDown().none { it.name == "evil.txt" })
        assertThrows(IOException::class.java) { restore(zipOf("projects/p3/manifest.json" to good)) }
        assertThrows(IOException::class.java) { restore("not a zip".toByteArray()) }
    }

    // --- Folders ---

    private fun CanvasDocument.names() = layers.map { it.state.name }

    @Test fun foldersMoveUndoAndSave() {
        val doc = newDoc()
        while (doc.layers.size < 4) doc.addLayer()
        doc.layers.forEachIndexed { i, l -> l.state = l.state.copy(name = "L$i") }
        doc.setActiveLayer(1)
        assertTrue(doc.createGroup())
        assertFalse(doc.createGroup())
        val folder = doc.groups.single().id
        fun inFolder() = doc.layers.filter { it.state.groupId == folder }.map { it.state.name }

        assertTrue(doc.moveLayerStep(2, up = false)) // steps into the folder, order unchanged
        assertEquals(listOf("L1", "L2"), inFolder())
        assertEquals(listOf("L0", "L1", "L2", "L3"), doc.names())
        doc.updateGroup(folder) { it.copy(collapsed = true) }
        assertTrue(doc.moveLayerStep(0, up = true)) // jumps over the closed folder
        assertEquals(listOf("L1", "L2", "L0", "L3"), doc.names())
        assertEquals("L1", doc.activeLayer.state.name)
        doc.undo(); doc.undo()
        assertEquals(listOf("L1"), inFolder())
        doc.redo(); doc.redo()
        assertEquals(listOf("L1", "L2", "L0", "L3"), doc.names())

        doc.setActiveLayer(0)
        doc.addLayer() // new layers join the folder and open it
        assertEquals(3, inFolder().size)
        assertFalse(doc.groups.single().collapsed)
        assertFalse(doc.mergeLayerDown(3)) // not across the folder's edge

        doc.updateGroup(folder) { it.copy(name = "Sky", opacity = 0.5f) }
        save(doc)
        val back = load(doc.id)!!
        assertEquals("Sky", back.groups.single().name)
        assertEquals(doc.layers.map { it.state.groupId }, back.layers.map { it.state.groupId })

        assertTrue(doc.ungroup(folder))
        assertTrue(inFolder().isEmpty())
        doc.undo()
        assertEquals(3, inFolder().size)
    }

    @Test fun folderVisibilityAndOpacityShowInPicture() {
        val doc = newDoc()
        doc.fillLayer(Color.BLACK)
        doc.createGroup()
        val folder = doc.groups.single().id
        doc.updateGroup(folder) { it.copy(opacity = 0.5f) }
        assertTrue(Color.red(doc.compositeBitmap.getPixel(5, 5)) in 120..135)
        doc.updateGroup(folder) { it.copy(visible = false) }
        assertEquals(Color.WHITE, doc.compositeBitmap.getPixel(5, 5))
        assertFalse(doc.isShown(doc.activeLayer))
    }

    // --- Text ---

    private fun Bitmap.ink(): Int {
        val px = IntArray(width * height)
        getPixels(px, 0, width, 0, 0, width, height)
        return px.count { it ushr 24 > 100 }
    }

    @Test fun textStaysEditableUntilPaintedOn() {
        val doc = newDoc(400)
        doc.addTextLayer("Hi", 50f, 200f, Color.RED, TextToolConfig(sizePx = 60f))
        val id = doc.activeLayer.state.id
        val small = doc.activeLayer.bitmap.ink()
        assertTrue(small > 0)
        assertEquals(doc.activeLayerIndex, doc.findTextLayerAt(60f, 190f))
        assertEquals(-1, doc.findTextLayerAt(350f, 20f))

        // Move it: still text, found in its new place
        doc.applyLayerTransform(Matrix().apply { setTranslate(100f, 100f) }, null)
        assertEquals(-1, doc.findTextLayerAt(60f, 190f))
        assertEquals(doc.activeLayerIndex, doc.findTextLayerAt(160f, 290f))

        assertTrue(doc.editTextLayer(id, "Hello", Color.BLUE, TextToolConfig(sizePx = 60f)))
        assertTrue(doc.activeLayer.bitmap.ink() > small)
        assertEquals("T: Hello", doc.activeLayer.state.name)
        doc.undo()
        assertEquals("Hi", doc.activeLayer.state.text!!.text)
        assertEquals("T: Hi", doc.activeLayer.state.name)
        assertEquals(small, doc.activeLayer.bitmap.ink())
        doc.redo()

        save(doc)
        assertEquals(doc.activeLayer.state.text, load(doc.id)!!.activeLayer.state.text)

        doc.fillLayer(Color.GREEN)
        assertNull(doc.activeLayer.state.text)
        assertFalse(doc.editTextLayer(id, "x", Color.RED, TextToolConfig()))
        doc.undo()
        assertEquals("Hello", doc.activeLayer.state.text!!.text)
    }

    // --- Liquify ---

    @Test fun liquifyBendsOnlyInsideTheCircle() {
        val w = 100
        val src = IntArray(w * w) { if (it % w < 50) Color.RED else 0 }
        assertArrayEquals(src, LiquifyEngine.warp(src, w, w, 50f, 50f, 30f, 0f, 0f, LiquifyMode.PUSH, 1f))
        val pushed = LiquifyEngine.warp(src, w, w, 50f, 50f, 30f, 10f, 0f, LiquifyMode.PUSH, 1f)
        assertEquals(Color.RED, pushed[50 * w + 55]) // red was dragged right
        assertEquals(0, pushed[50 * w + 85])
        assertEquals(src[10 * w + 49], pushed[10 * w + 49])
        // Soft edges keep their color instead of going dark
        assertTrue(pushed.filter { it ushr 24 != 0 }.all { Color.red(it) >= 254 })
        for (mode in LiquifyMode.entries) {
            LiquifyEngine.warp(src, w, w, 1f, 99f, 30f, 5f, 5f, mode, 1f) // corners don't crash
        }
    }

    @Test fun liquifyStrokeWorksAndUndoes() {
        val doc = newDoc(300)
        doc.fillLayer(Color.RED, selectionPath = Path().apply { addRect(0f, 0f, 150f, 300f, Path.Direction.CW) })
        val engine = BrushEngine()
        val cfg = ActiveBrushConfig(preset = BuiltInBrushes.all[1], size = 100f, opacity = 1f)
        val samples = (0..20).map { StrokeSample(120f + it * 4f, 150f, 1f, 0f, 0f, it * 8L) }
        doc.beginStrokeUndoCapture()
        engine.beginStroke(samples[0], doc.activeLayer, 300, 300, DrawingTool.LIQUIFY, cfg, 0, DrawingGuideMode.NONE)
        for (s in samples.drop(1)) {
            engine.continueStroke(s, doc.activeLayer, 300, 300, DrawingTool.LIQUIFY, cfg, 0, DrawingGuideMode.NONE)
        }
        val dirty = engine.endStroke()
        doc.commitStrokeUndoCapture(dirty, "Liquify")
        assertEquals(255, Color.alpha(doc.activeLayer.bitmap.getPixel(165, 150)))
        assertEquals(0, doc.activeLayer.bitmap.getPixel(165, 20))
        doc.undo()
        assertEquals(0, doc.activeLayer.bitmap.getPixel(165, 150))
    }

    // --- Guides, gallery, simple mode ---

    @Test fun perspectiveGuidesDraw() {
        for (mode in listOf(DrawingGuideMode.PERSPECTIVE_1, DrawingGuideMode.PERSPECTIVE_2)) {
            fun picture(guide: DrawingGuideMode): Bitmap {
                val view = DrawingCanvasView(app)
                view.layout(0, 0, 500, 500)
                view.document = newDoc(300)
                view.guideMode = guide
                return Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
            }
            assertFalse(picture(DrawingGuideMode.NONE).sameAs(picture(mode)))
        }
    }

    @Test fun gallerySearchAndSort() {
        fun p(title: String, updated: Long, w: Int) =
            ProjectSummary(id = title, title = title, width = w, height = 10, updatedAt = updated, layerCount = 1, thumbnailPath = null)
        val all = listOf(p("beach", 1, 30), p("Apple", 3, 10), p("Cat on beach", 2, 20))
        assertEquals(listOf("Apple", "Cat on beach", "beach"), GallerySort.NEWEST.apply(all, "").map { it.title })
        assertEquals(listOf("Apple", "beach", "Cat on beach"), GallerySort.NAME.apply(all, "").map { it.title })
        assertEquals(listOf("beach", "Cat on beach"), GallerySort.OLDEST.apply(all, " BEACH ").map { it.title })
    }

    @Test fun simpleModeLeavesAHiddenTool() {
        val vm = studio()
        vm.selectTool(DrawingTool.CLONE_STAMP)
        vm.setSimpleMode(true)
        assertEquals(DrawingTool.BRUSH, vm.activeTool)
        waitFor("saving") { runBlocking { ProjectStorage(app).loadPreferences() }.simpleMode }
        vm.selectTool(DrawingTool.LIQUIFY)
        vm.updateBrushSize(300f)
        assertEquals(300f, vm.liquifyConfig.size, 0f)
    }

    // --- Sharing, reference photo, time-lapse ---

    @Test fun shareMakesAReadablePicture() {
        val vm = studio()
        vm.document!!.fillLayer(Color.RED)
        // The provider needs the real app's setup, so check the file it would hand over
        vm.shareCurrent(asPsd = false); vm.settle()
        val png = File(app.cacheDir, "shared").listFiles()!!.single()
        assertEquals("Test.png", png.name)
        assertEquals(Color.RED, android.graphics.BitmapFactory.decodeFile(png.path).getPixel(5, 5))
        assertEquals(Uri.parse("content://${app.packageName}.files/shared/Test.png"), vm.shareRequest?.uri)
    }

    @Test fun referencePhotoStaysWithItsDrawing() = runBlocking {
        val doc = newDoc()
        save(doc)
        val storage = ProjectStorage(app)
        storage.saveReference(doc.id, Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888))
        save(doc)
        assertEquals(20, storage.loadReference(doc.id)!!.width)
        storage.saveReference(doc.id, null)
        assertNull(storage.loadReference(doc.id))
        // Deleted drawings don't come back as empty folders
        storage.saveReference("gone", Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        assertFalse(File(files, "projects/gone").exists())
    }

    @Test fun timelapseStaysSmallAndEven() {
        val dir = File(files, "tl").apply { mkdirs() }
        val frame = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        repeat(100) { Timelapse.addFrame(dir, frame, maxFrames = 10) }
        val numbers = Timelapse.frames(dir).map { it.nameWithoutExtension.toInt() }
        assertTrue(numbers.size in 5..10)
        assertEquals(0, numbers.first())
        assertEquals(1, numbers.zipWithNext { a, b -> b - a }.toSet().size)
        assertTrue(numbers.last() > 80)
    }

    @Test fun drawingRecordsTimelapse() {
        val vm = studio()
        val id = vm.document!!.id
        vm.fillSelectionOrLayer()
        waitFor("a frame") { runBlocking { ProjectStorage(app).timelapseFrames(id) }.isNotEmpty() }
        vm.openTimelapse(); vm.settle()
        assertNotNull(vm.timelapseFrames)
        vm.eraseTimelapse(); vm.settle()
        assertTrue(runBlocking { ProjectStorage(app).timelapseFrames(id) }.isEmpty())
    }

    @Test fun videoColorsAreRight() {
        fun yuv(c: Int) = Timelapse.argbToYuv420(IntArray(4) { c }, 2, 2).map { it.toInt() and 0xFF }
        assertEquals(listOf(235, 235, 235, 235, 128, 128), yuv(Color.WHITE))
        assertEquals(listOf(16, 16, 16, 16, 128, 128), yuv(Color.BLACK))
        assertEquals(listOf(82, 82, 82, 82, 90, 240), yuv(Color.RED))
    }
}
