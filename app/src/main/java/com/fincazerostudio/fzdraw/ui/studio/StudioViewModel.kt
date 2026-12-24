package com.fincazerostudio.fzdraw.ui.studio

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fincazerostudio.fzdraw.engine.BrushEngine
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.engine.DrawingLayer
import com.fincazerostudio.fzdraw.engine.ExportImageFormat
import com.fincazerostudio.fzdraw.engine.ImageFiltersEngine
import com.fincazerostudio.fzdraw.engine.ProjectStorage
import com.fincazerostudio.fzdraw.engine.SelectionManager
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.BrushPreset
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.ColorPalette
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.GradientToolConfig
import com.fincazerostudio.fzdraw.model.ImageAdjustments
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.engine.Timelapse
import com.fincazerostudio.fzdraw.model.LayerGroup
import com.fincazerostudio.fzdraw.model.LiquifyMode
import com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots
import com.fincazerostudio.fzdraw.model.LayerState
import java.io.File
import com.fincazerostudio.fzdraw.model.LayerStyle
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.ShapeToolConfig
import com.fincazerostudio.fzdraw.model.StudioPreferences
import com.fincazerostudio.fzdraw.model.TextToolConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class InspectorTab(val label: String) {
    LAYERS("Layers"),
    ADJUST("Adjust"),
    COLOR("Color"),
    BRUSHES("Brushes"),
    HISTORY("History")
}

enum class ActivePopover {
    NONE,
    BRUSHES,
    LAYERS,
    COLOR,
    ACTIONS,
    GUIDES
}

private const val FRAME_GAP_MS = 2000L

data class ShareRequest(val uri: Uri, val mime: String)

enum class AppScreen {
    GALLERY,
    STUDIO
}

// Outlives the screen, so a save that has started always finishes even if the app is being closed
private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    val storage = ProjectStorage(application.applicationContext)
    val brushEngine = BrushEngine()
    val selectionManager = SelectionManager()

    // Navigation & Gallery
    var currentScreen by mutableStateOf(AppScreen.GALLERY)
        private set
    var projects by mutableStateOf<List<ProjectSummary>>(emptyList())
        private set
    var isLoadingDocument by mutableStateOf(false)
        private set

    // Active Canvas Document
    var document by mutableStateOf<CanvasDocument?>(null)
        private set
    var documentTitle by mutableStateOf("Untitled Artwork")
        private set

    // Reactive UI mirror of document state
    var canvasRevision by mutableIntStateOf(0)
        private set
    var layerStates by mutableStateOf<List<LayerState>>(emptyList())
        private set
    var activeLayerIndex by mutableIntStateOf(0)
        private set
    var backgroundColor by mutableIntStateOf(Color.WHITE)
        private set
    var backgroundVisible by mutableStateOf(true)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var hasSelection by mutableStateOf(false)
        private set
    var isTransformPending by mutableStateOf(false)
    var undoHistoryLabels by mutableStateOf<List<String>>(emptyList())
        private set
    var redoHistoryLabels by mutableStateOf<List<String>>(emptyList())
        private set

    // Tool & Brush State
    var activeTool by mutableStateOf(DrawingTool.BRUSH)
        private set
    var selectionCombineMode by mutableStateOf(SelectionCombineMode.REPLACE)
    var shapeConfig by mutableStateOf(ShapeToolConfig())
    var gradientConfig by mutableStateOf(GradientToolConfig())
    var textConfig by mutableStateOf(TextToolConfig())
    var penPathCount by mutableIntStateOf(0)
    var rulerMeasurement by mutableStateOf<com.fincazerostudio.fzdraw.model.RulerMeasurement?>(null)
    var mixerWetness by mutableStateOf(0.65f)

    var customBrushes by mutableStateOf<List<BrushPreset>>(emptyList())
        private set
    val allBrushes: List<BrushPreset>
        get() = customBrushes + BuiltInBrushes.all

    var brushConfig by mutableStateOf(ActiveBrushConfig())
        private set
    var eraserConfig by mutableStateOf(
        ActiveBrushConfig(preset = BuiltInBrushes.all[0], size = 56f, opacity = 1.0f)
    )
        private set
    var smudgeConfig by mutableStateOf(
        ActiveBrushConfig(preset = BuiltInBrushes.all[1], size = 48f, opacity = 0.72f)
    )
        private set

    var liquifyConfig by mutableStateOf(
        ActiveBrushConfig(preset = BuiltInBrushes.all[1], size = 160f, opacity = 0.8f)
    )
        private set
    var liquifyMode by mutableStateOf(LiquifyMode.PUSH)
        private set
    var layerGroups by mutableStateOf<List<LayerGroup>>(emptyList())
        private set

    /** Set when a file is ready for Android's share sheet. */
    var shareRequest by mutableStateOf<ShareRequest?>(null)
        private set
    var referencePhoto by mutableStateOf<Bitmap?>(null)
        private set
    /** The recorded frames while the time-lapse player is open. */
    var timelapseFrames by mutableStateOf<List<File>?>(null)
        private set
    private var lastFrameAt = -FRAME_GAP_MS
    private var frameWaiting = false

    // Photoshop Foreground & Background Colors
    var activeColor by mutableIntStateOf(0xFF14151A.toInt())
        private set
    var secondaryColor by mutableIntStateOf(0xFFFFFFFF.toInt())
        private set
    var previousColor by mutableIntStateOf(0xFF38BDF8.toInt())
        private set
    var recentColors by mutableStateOf(
        listOf(
            0xFF14151A.toInt(),
            0xFFEF4444.toInt(),
            0xFFF59E0B.toInt(),
            0xFF22C55E.toInt(),
            0xFF38BDF8.toInt(),
            0xFF3B82F6.toInt(),
            0xFFFFFFFF.toInt()
        )
    )
        private set
    var palettes by mutableStateOf<List<ColorPalette>>(emptyList())
        private set

    // Docked Right Inspector, Photoshop Left Toolbar & Popovers
    var isTwoColumnToolbar by mutableStateOf(true)
    var slotActiveTools by mutableStateOf(
        com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots.all.associate { it.id to it.tools.first() }
    )
        private set
    var isPickingCloneSource by mutableStateOf(false)
    var zoomOutMode by mutableStateOf(false)
    var spongeMode by mutableStateOf(com.fincazerostudio.fzdraw.model.SpongeMode.SATURATE)
    var viewportZoomPercent by mutableIntStateOf(100)
    var quickMaskMode by mutableStateOf(false)
        private set
    var quickMaskBitmap by mutableStateOf<Bitmap?>(null)
        private set

    var isRightInspectorOpen by mutableStateOf(true)
    var inspectorTab by mutableStateOf(InspectorTab.LAYERS)
    var activePopover by mutableStateOf(ActivePopover.NONE)
        private set
    var isFullscreen by mutableStateOf(false)
        private set
    var guideMode by mutableStateOf(DrawingGuideMode.NONE)
        private set
    var preferences by mutableStateOf(StudioPreferences())
        private set
    var hudMessage by mutableStateOf<String?>(null)
        private set

    // Live Adjustments state
    var pendingAdjustments by mutableStateOf(ImageAdjustments())
        private set
    var isComputingFilter by mutableStateOf(false)
        private set
    private var filterPreviewJob: Job? = null

    private val previewCache = HashMap<String, Bitmap>()
    var brushPreviewRevision by mutableIntStateOf(0)
        private set

    fun getBrushPreview(preset: BrushPreset): Bitmap {
        return previewCache.getOrPut(preset.id) {
            brushEngine.renderBrushPreview(preset, 320, 68, 0xFFEBEBEB.toInt())
        }
    }

    fun renderLiveBrushStudioPreview(preset: BrushPreset): Bitmap {
        brushEngine.secondaryColor = secondaryColor
        return brushEngine.renderBrushPreview(preset, 440, 88, 0xFFF3F4F6.toInt())
    }

    private var hudJob: Job? = null
    private var autosaveJob: Job? = null

    init {
        val memory = ActivityManager.MemoryInfo()
        (application.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        CanvasDocument.maxHistoryBytes = (memory.totalMem / 20).coerceIn(96L * 1024 * 1024, 384L * 1024 * 1024)
        preferences = storage.loadPreferences()
        palettes = storage.loadPalettes()
        customBrushes = storage.loadCustomBrushes()
        refreshProjects()
    }

    val currentToolBrushConfig: ActiveBrushConfig
        get() = when (activeTool) {
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER -> eraserConfig
            DrawingTool.SMUDGE -> smudgeConfig
            DrawingTool.LIQUIFY -> liquifyConfig
            else -> brushConfig
        }

    // --- Project & File Operations ---

    /** Runs slow work behind the loading screen, and shows a message instead of crashing if it fails. */
    private fun launchBusy(errorMessage: String, block: suspend () -> Unit) {
        if (isLoadingDocument) return
        viewModelScope.launch {
            isLoadingDocument = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("FZDraw", errorMessage, e)
                showHud(errorMessage)
            } catch (e: OutOfMemoryError) {
                Log.e("FZDraw", errorMessage, e)
                showHud("Not enough memory: $errorMessage")
            } finally {
                isLoadingDocument = false
                isComputingFilter = false
            }
        }
    }

    /** Shows [doc] on the canvas and clears anything that belonged to the document shown before it. */
    private fun showDocument(doc: CanvasDocument) {
        selectionManager.deselect()
        quickMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
        quickMaskBitmap = null
        quickMaskMode = false
        brushEngine.historySnapshotBitmap = null
        document = doc
        syncDocumentState()
    }

    /** Swaps in the result of Crop / Rotate / Flatten, keeping the original so it can be undone. */
    private fun replaceDocument(old: CanvasDocument, new: CanvasDocument, label: String) {
        new.linkPrevious(old, label)
        showDocument(new)
        scheduleAutosave()
    }

    /** Saves and frees the open document. Returns false, leaving it open, if it could not be saved. */
    private suspend fun closeCurrentDocument(): Boolean {
        val doc = document ?: return true
        clearPendingAdjustmentsPreview()
        if (frameWaiting) recordFrame(evenIfRecent = true) // so the time-lapse ends on the finished picture
        if (!saveCurrentDocumentNow()) return false
        autosaveJob?.cancel()
        document = null
        referencePhoto = null
        doc.recycle()
        return true
    }

    fun refreshProjects() {
        viewModelScope.launch { projects = storage.listProjects() }
    }

    fun createNewProject(title: String, width: Int, height: Int, bgColor: Int = Color.WHITE) =
        launchBusy("Could not create artwork") {
            if (!closeCurrentDocument()) return@launchBusy
            val newDoc = CanvasDocument(
                title = title.trim().ifEmpty { "Artwork ${projects.size + 1}" },
                width = width.coerceIn(256, 4096),
                height = height.coerceIn(256, 4096),
                backgroundColor = bgColor,
                backgroundVisible = true
            )
            showDocument(newDoc)
            activePopover = ActivePopover.NONE
            isFullscreen = false
            currentScreen = AppScreen.STUDIO
            showHud("Created ${newDoc.width} × ${newDoc.height}")
            saveCurrentDocumentNow()
            refreshProjects()
        }

    fun openPhotoAsNewDocument(uri: Uri) = launchBusy("Could not open photo") {
        val bmp = storage.decodeBitmapFromUri(uri, maxDim = 3072)
        if (bmp == null) {
            showHud("Could not decode image")
            return@launchBusy
        }
        if (!closeCurrentDocument()) {
            bmp.recycle()
            return@launchBusy
        }
        showDocument(
            CanvasDocument(
                title = "Photo Edit ${projects.size + 1}",
                width = bmp.width,
                height = bmp.height,
                backgroundColor = Color.WHITE,
                backgroundVisible = false,
                initialLayers = listOf(DrawingLayer(LayerState(name = "Photo"), bmp))
            )
        )
        activePopover = ActivePopover.NONE
        currentScreen = AppScreen.STUDIO
        showHud("Opened Photo (${bmp.width} × ${bmp.height})")
        saveCurrentDocumentNow()
        refreshProjects()
    }

    fun placePhotoAsNewLayer(uri: Uri) {
        val doc = document ?: return
        launchBusy("Could not place photo") {
            val bmp = storage.decodeBitmapFromUri(uri, maxDim = 3072)
            if (bmp != null) {
                doc.placeBitmapAsNewLayer(bmp, "Placed Photo")
                bmp.recycle()
                syncDocumentState()
                scheduleAutosave()
                showHud("Placed Photo as Layer")
            } else {
                showHud("Could not read image")
            }
        }
    }

    fun importPsdDocument(uri: Uri) = launchBusy("Could not open PSD") {
        storage.importPsdFromUri(uri, "PSD ${projects.size + 1}").onSuccess { psdDoc ->
            if (!closeCurrentDocument()) {
                psdDoc.recycle()
                return@launchBusy
            }
            showDocument(psdDoc)
            activePopover = ActivePopover.NONE
            currentScreen = AppScreen.STUDIO
            showHud("Opened PSD (${psdDoc.layers.size} layers)")
            saveCurrentDocumentNow()
            refreshProjects()
        }.onFailure { err ->
            showHud("PSD import failed: ${err.localizedMessage ?: "unsupported"}", 5000L)
        }
    }

    fun openProject(projectId: String) = launchBusy("Could not open artwork") {
        if (!closeCurrentDocument()) return@launchBusy
        val loaded = storage.loadDocument(projectId)
        if (loaded == null) {
            showHud("Could not open artwork")
            return@launchBusy
        }
        showDocument(loaded)
        referencePhoto = storage.loadReference(projectId)
        activePopover = ActivePopover.NONE
        isFullscreen = false
        currentScreen = AppScreen.STUDIO
        if (loaded.damagedLayerNames.isNotEmpty()) {
            showHud("Could not fully read: ${loaded.damagedLayerNames.joinToString()}. The original files were kept.", 8000L)
        }
    }

    fun returnToGallery() = launchBusy("Could not return to gallery") {
        clearPendingAdjustmentsPreview()
        activePopover = ActivePopover.NONE
        isFullscreen = false
        // If saving failed, stay here so the artwork can still be exported
        if (saveCurrentDocumentNow()) {
            currentScreen = AppScreen.GALLERY
            refreshProjects()
        }
    }

    fun duplicateProject(projectId: String) = launchBusy("Could not duplicate artwork") {
        storage.duplicateProject(projectId)
        refreshProjects()
        showHud("Artwork duplicated")
    }

    fun renameProject(projectId: String, newTitle: String) = launchBusy("Could not rename artwork") {
        storage.renameProject(projectId, newTitle)
        if (document?.id == projectId) {
            document?.title = newTitle.trim().ifEmpty { "Untitled Artwork" }
            documentTitle = document?.title ?: documentTitle
        }
        refreshProjects()
    }

    fun renameCurrentDocument(newTitle: String) {
        val doc = document ?: return
        doc.title = newTitle.trim().ifEmpty { "Untitled Artwork" }
        documentTitle = doc.title
        scheduleAutosave()
    }

    fun deleteProject(projectId: String) = launchBusy("Could not delete artwork") {
        val doc = document
        if (doc?.id == projectId) {
            autosaveJob?.cancel()
            document = null
            doc.recycle()
        }
        storage.deleteProject(projectId)
        refreshProjects()
        showHud("Artwork deleted")
    }

    // --- Tools & Brushes ---

    fun selectTool(tool: DrawingTool) {
        activeTool = tool
        activePopover = ActivePopover.NONE
        // Remember chosen sub-tool in its Photoshop toolbar slot
        val slot = com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots.all.firstOrNull { tool in it.tools }
        if (slot != null && slotActiveTools[slot.id] != tool) {
            slotActiveTools = slotActiveTools + (slot.id to tool)
        }
        if (tool == DrawingTool.CLONE_STAMP && !brushEngine.hasCloneSource) {
            isPickingCloneSource = true
            showHud("Clone Stamp: Tap canvas to set source point")
        }
    }

    fun updateSpongeMode(mode: com.fincazerostudio.fzdraw.model.SpongeMode) {
        spongeMode = mode
        brushEngine.spongeMode = mode
    }

    fun toggleQuickMaskMode() {
        val doc = document ?: return
        if (!quickMaskMode) {
            val qm = Bitmap.createBitmap(doc.width, doc.height, Bitmap.Config.ARGB_8888)
            // Seed existing selection into Quick Mask if present
            selectionManager.selectionPath?.let { p ->
                val c = android.graphics.Canvas(qm)
                c.drawPath(p, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFE53935.toInt()
                })
            }
            quickMaskBitmap?.let { if (!it.isRecycled) it.recycle() }
            quickMaskBitmap = qm
            quickMaskMode = true
            if (!activeTool.isPixelBrushTool) selectTool(DrawingTool.BRUSH)
            showHud("Quick Mask ON — Paint selection in red, tap Q to finish")
        } else {
            val qm = quickMaskBitmap
            if (qm != null && !qm.isRecycled) {
                selectionManager.applyFromQuickMaskBitmap(qm)
                qm.recycle()
            }
            quickMaskBitmap = null
            quickMaskMode = false
            notifySelectionChanged()
            showHud(if (hasSelection) "Quick Mask → Selection" else "Quick Mask OFF")
        }
        canvasRevision++
    }

    fun flattenImage() {
        val doc = document ?: return
        if (doc.layers.size <= 1) return
        clearPendingAdjustmentsPreview()
        val flat = doc.exportFlattenedBitmap(includeBackground = doc.backgroundVisible)
        val newDoc = CanvasDocument(
            id = doc.id,
            title = doc.title,
            width = doc.width,
            height = doc.height,
            backgroundColor = doc.backgroundColor,
            backgroundVisible = doc.backgroundVisible,
            initialLayers = listOf(DrawingLayer(LayerState(name = "Background"), flat))
        )
        replaceDocument(doc, newDoc, "Flatten Image")
        showHud("Flattened Image")
    }

    fun selectBrushPreset(preset: BrushPreset) {
        when (activeTool) {
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER -> {
                eraserConfig = eraserConfig.copy(
                    preset = preset,
                    size = preset.defaultSize.coerceIn(preset.minSize, preset.maxSize)
                )
            }
            DrawingTool.SMUDGE -> {
                smudgeConfig = smudgeConfig.copy(
                    preset = preset,
                    size = preset.defaultSize.coerceIn(preset.minSize, preset.maxSize)
                )
            }
            else -> {
                if (activeTool != DrawingTool.MIXER_BRUSH && activeTool != DrawingTool.PIXEL_PENCIL &&
                    activeTool != DrawingTool.COLOR_REPLACEMENT && activeTool != DrawingTool.HISTORY_BRUSH
                ) {
                    selectTool(DrawingTool.BRUSH)
                }
                brushConfig = brushConfig.copy(
                    preset = preset,
                    size = preset.defaultSize,
                    opacity = preset.defaultOpacity,
                    streamlineOverride = null
                )
            }
        }
    }

    fun updateBrushSize(size: Float) {
        when (activeTool) {
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER -> {
                val p = eraserConfig.preset
                eraserConfig = eraserConfig.copy(size = size.coerceIn(p.minSize, p.maxSize))
            }
            DrawingTool.SMUDGE -> {
                val p = smudgeConfig.preset
                smudgeConfig = smudgeConfig.copy(size = size.coerceIn(p.minSize, p.maxSize))
            }
            DrawingTool.LIQUIFY -> liquifyConfig = liquifyConfig.copy(size = size.coerceIn(20f, 400f))
            else -> {
                val p = brushConfig.preset
                brushConfig = brushConfig.copy(size = size.coerceIn(p.minSize, p.maxSize))
            }
        }
    }

    fun updateBrushOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.02f, 1f)
        when (activeTool) {
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER -> eraserConfig = eraserConfig.copy(opacity = clamped)
            DrawingTool.SMUDGE -> smudgeConfig = smudgeConfig.copy(opacity = clamped)
            DrawingTool.LIQUIFY -> liquifyConfig = liquifyConfig.copy(opacity = clamped)
            else -> brushConfig = brushConfig.copy(opacity = clamped)
        }
    }

    fun updateBrushStreamline(streamline: Float) {
        val clamped = streamline.coerceIn(0f, 0.9f)
        brushConfig = brushConfig.copy(
            streamlineOverride = clamped,
            preset = brushConfig.preset.copy(streamline = clamped)
        )
    }

    fun updateBrushTiltEnabled(enabled: Boolean) {
        brushConfig = brushConfig.copy(tiltEnabled = enabled)
    }

    fun updateMixerWetness(wetness: Float) {
        mixerWetness = wetness.coerceIn(0.15f, 0.95f)
        brushEngine.mixerWetness = mixerWetness
    }

    fun captureHistorySnapshot() {
        val doc = document ?: return
        doc.captureHistorySnapshot()
        brushEngine.historySnapshotBitmap = doc.historySnapshotBitmap
        showHud("History Brush Snapshot Set")
    }

    fun straightenLayerFromRuler() {
        val doc = document ?: return
        val rm = rulerMeasurement ?: return
        // Snap angle to nearest horizontal or vertical axis to straighten naturally
        var deg = rm.angleDeg
        if (deg > 45f) deg -= 90f
        else if (deg < -45f) deg += 90f
        doc.straightenActiveLayer(deg)
        syncDocumentState()
        scheduleAutosave()
        showHud(String.format("Straightened Layer (%.1f°)", -deg))
    }

    // --- Custom Brush Studio (F5), Define Brush Preset, Image & .ABR Import ---

    fun updateActiveBrushPreset(transform: (BrushPreset) -> BrushPreset) {
        val updated = transform(brushConfig.preset)
        brushConfig = brushConfig.copy(preset = updated, streamlineOverride = null)
        // If editing an existing custom brush, persist live and invalidate its preview cache
        if (updated.isCustom) {
            customBrushes = customBrushes.map { if (it.id == updated.id) updated else it }
            previewCache.remove(updated.id)?.let { if (!it.isRecycled) it.recycle() }
            brushPreviewRevision++
            storage.saveCustomBrushes(customBrushes)
        }
    }

    fun resetActiveBrushPreset() {
        val id = brushConfig.preset.id
        val builtIn = BuiltInBrushes.all.firstOrNull { it.id == id }
        if (builtIn != null) {
            brushConfig = brushConfig.copy(
                preset = builtIn,
                size = builtIn.defaultSize,
                opacity = builtIn.defaultOpacity,
                streamlineOverride = null
            )
            showHud("Reset ${builtIn.name}")
        }
    }

    fun saveCurrentAsCustomBrush(name: String) {
        val cleanName = name.trim().ifEmpty { "Custom Brush ${customBrushes.size + 1}" }
        val base = brushConfig.preset
        val newId = "custom_${java.util.UUID.randomUUID().toString().take(8)}"
        val saved = base.copy(
            id = newId,
            name = cleanName,
            category = "Custom",
            description = "Custom preset based on ${base.name}",
            defaultSize = brushConfig.size,
            defaultOpacity = brushConfig.opacity,
            streamline = brushConfig.effectiveStreamline,
            isCustom = true
        )
        customBrushes = listOf(saved) + customBrushes
        storage.saveCustomBrushes(customBrushes)
        brushConfig = brushConfig.copy(preset = saved, streamlineOverride = null)
        brushPreviewRevision++
        showHud("Saved Custom Brush \"$cleanName\"")
    }

    fun deleteCustomBrush(presetId: String) {
        val target = customBrushes.firstOrNull { it.id == presetId } ?: return
        customBrushes = customBrushes.filterNot { it.id == presetId }
        storage.saveCustomBrushes(customBrushes)
        storage.deleteBrushTipFile(target.customTipPath)
        brushEngine.clearCustomTipCache(target.customTipPath)
        previewCache.remove(presetId)?.let { if (!it.isRecycled) it.recycle() }
        if (brushConfig.preset.id == presetId) {
            selectBrushPreset(BuiltInBrushes.all[0])
        }
        brushPreviewRevision++
        showHud("Deleted \"${target.name}\"")
    }

    fun defineBrushFromCanvas(name: String) {
        val doc = document ?: return
        viewModelScope.launch {
            val srcBmp = doc.activeLayer.copyBitmap()
            val selCopy = selectionManager.selectionPath?.let { android.graphics.Path(it) }
            val result = withContext(Dispatchers.Default) {
                val tip = BrushEngine.extractBrushTipBitmap(srcBmp, selCopy, targetSize = 160)
                srcBmp.recycle()
                tip
            }
            if (result == null) {
                showHud("Active layer is empty — paint something first!")
                return@launch
            }
            val cleanName = name.trim().ifEmpty { "Canvas Brush ${customBrushes.size + 1}" }
            val id = "tip_${java.util.UUID.randomUUID().toString().take(8)}"
            val tipPath = withContext(Dispatchers.IO) {
                val p = storage.saveBrushTipBitmap(id, result)
                result.recycle()
                p
            }
            val preset = BrushPreset(
                id = id,
                name = cleanName,
                category = "Custom",
                description = "Sampled from canvas via Define Brush Preset",
                kind = com.fincazerostudio.fzdraw.model.BrushKind.CUSTOM_SAMPLED,
                defaultSize = 72f,
                minSize = 4f,
                maxSize = 380f,
                defaultOpacity = 0.96f,
                flow = 0.90f,
                spacing = 0.16f,
                streamline = 0.22f,
                pressureSizeStrength = 0.72f,
                pressureOpacityStrength = 0.28f,
                customTipPath = tipPath,
                isCustom = true
            )
            customBrushes = listOf(preset) + customBrushes
            storage.saveCustomBrushes(customBrushes)
            selectBrushPreset(preset)
            brushPreviewRevision++
            isRightInspectorOpen = true
            inspectorTab = InspectorTab.BRUSHES
            showHud("Defined Brush Preset \"$cleanName\"")
        }
    }

    fun importImageAsBrushTip(uri: Uri) {
        viewModelScope.launch {
            showHud("Creating brush tip from image...")
            val bmp = storage.decodeBitmapFromUri(uri, maxDim = 1024)
            if (bmp == null) {
                showHud("Could not read image")
                return@launch
            }
            val tip = withContext(Dispatchers.Default) {
                val t = BrushEngine.extractBrushTipBitmap(bmp, null, targetSize = 160)
                bmp.recycle()
                t
            }
            if (tip == null) {
                showHud("Image had no detectable brush shape")
                return@launch
            }
            val id = "imgtip_${java.util.UUID.randomUUID().toString().take(8)}"
            val tipPath = withContext(Dispatchers.IO) {
                val p = storage.saveBrushTipBitmap(id, tip)
                tip.recycle()
                p
            }
            val name = "Image Brush ${customBrushes.size + 1}"
            val preset = BrushPreset(
                id = id,
                name = name,
                category = "Custom",
                description = "Imported custom image brush tip",
                kind = com.fincazerostudio.fzdraw.model.BrushKind.CUSTOM_SAMPLED,
                defaultSize = 80f,
                minSize = 4f,
                maxSize = 380f,
                defaultOpacity = 0.94f,
                flow = 0.88f,
                spacing = 0.18f,
                streamline = 0.20f,
                pressureSizeStrength = 0.70f,
                pressureOpacityStrength = 0.30f,
                customTipPath = tipPath,
                isCustom = true
            )
            customBrushes = listOf(preset) + customBrushes
            storage.saveCustomBrushes(customBrushes)
            selectBrushPreset(preset)
            brushPreviewRevision++
            showHud("Imported \"$name\"")
        }
    }

    fun importAbrBrushes(uri: Uri) {
        viewModelScope.launch {
            showHud("Parsing Photoshop .ABR file...")
            val res = storage.importAbrFromUri(uri)
            res.onSuccess { imported ->
                customBrushes = imported + customBrushes
                storage.saveCustomBrushes(customBrushes)
                imported.firstOrNull()?.let { selectBrushPreset(it) }
                brushPreviewRevision++
                isRightInspectorOpen = true
                inspectorTab = InspectorTab.BRUSHES
                showHud("Imported ${imported.size} brushes from .ABR!")
            }.onFailure { err ->
                showHud("ABR import: ${err.localizedMessage ?: "no sampled tips found"}")
            }
        }
    }

    // --- Foreground / Background Colors & Palettes ---

    fun setColor(color: Int, recordRecent: Boolean = true) {
        val opaque = color or 0xFF000000.toInt()
        if (opaque != activeColor) {
            previousColor = activeColor
            activeColor = opaque
            if (recordRecent) {
                recentColors = (listOf(opaque) + recentColors.filter { it != opaque }).take(14)
            }
        }
        if (activeTool == DrawingTool.EYEDROPPER) {
            activeTool = DrawingTool.BRUSH
        }
    }

    fun swapFgBgColors() {
        val tmp = activeColor
        activeColor = secondaryColor
        secondaryColor = tmp
        previousColor = tmp
        showHud("Swapped FG / BG")
    }

    fun resetDefaultBwColors() {
        previousColor = activeColor
        activeColor = Color.BLACK
        secondaryColor = Color.WHITE
        showHud("Default Black / White")
    }

    fun addColorToPalette(paletteId: String, color: Int) {
        val opaque = color or 0xFF000000.toInt()
        palettes = palettes.map { p ->
            if (p.id == paletteId && opaque !in p.colors) p.copy(colors = p.colors + opaque) else p
        }
        storage.savePalettes(palettes)
        showHud("Saved swatch to palette")
    }

    fun removeColorFromPalette(paletteId: String, index: Int) {
        palettes = palettes.map { p ->
            if (p.id == paletteId && index in p.colors.indices && p.colors.size > 1) {
                p.copy(colors = p.colors.toMutableList().apply { removeAt(index) })
            } else p
        }
        storage.savePalettes(palettes)
    }

    fun createPalette(name: String) {
        val clean = name.trim().ifEmpty { "Palette ${palettes.size + 1}" }
        palettes = listOf(ColorPalette(name = clean, colors = listOf(activeColor))) + palettes
        storage.savePalettes(palettes)
        showHud("Created \"$clean\"")
    }

    // --- Selection Operations ---

    fun notifySelectionChanged() {
        hasSelection = selectionManager.hasSelection
        canvasRevision++
    }

    fun selectAll() {
        val doc = document ?: return
        selectionManager.selectAll(doc.width, doc.height)
        notifySelectionChanged()
        showHud("Selected All")
    }

    fun deselect() {
        selectionManager.deselect()
        notifySelectionChanged()
        showHud("Deselected")
    }

    fun invertSelection() {
        val doc = document ?: return
        selectionManager.invert(doc.width, doc.height)
        notifySelectionChanged()
        showHud("Selection Inverted")
    }

    fun clearSelectionOrLayer() {
        document?.clearLayer(activeLayerIndex, selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud(if (selectionManager.hasSelection) "Cleared Selection" else "Layer Cleared")
    }

    fun fillSelectionOrLayer() {
        document?.fillLayer(activeColor, activeLayerIndex, selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud(if (selectionManager.hasSelection) "Filled Selection" else "Layer Filled")
    }

    fun duplicateSelectionToNewLayer() {
        document?.duplicateSelectionToNewLayer(selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud("Layer via Copy")
    }

    // --- Type, Crop & Rotate 90 ---

    fun addTextAt(text: String, x: Float, y: Float) {
        if (document?.addTextLayer(text, x, y, activeColor, textConfig) != null) {
            syncDocumentState()
            scheduleAutosave()
            activeTool = DrawingTool.MOVE
            showHud("Added Type Layer (drag to position)")
        }
    }

    fun applyCrop(cropRect: Rect) {
        val doc = document ?: return
        val cropped = doc.createCroppedDocument(cropRect) ?: run {
            showHud("Crop region too small")
            return
        }
        clearPendingAdjustmentsPreview()
        replaceDocument(doc, cropped, "Crop")
        activeTool = DrawingTool.BRUSH
        showHud("Cropped to ${cropped.width} × ${cropped.height}")
    }

    fun rotateCanvas90(clockwise: Boolean) {
        val doc = document ?: return
        clearPendingAdjustmentsPreview()
        replaceDocument(doc, doc.createRotated90Document(clockwise), "Rotate 90°")
        showHud(if (clockwise) "Rotated 90° CW" else "Rotated 90° CCW")
    }

    // --- Live Adjustments & Filters ---

    fun updatePendingAdjustments(transform: (ImageAdjustments) -> ImageAdjustments) {
        val doc = document ?: return
        if (doc.activeLayer.state.locked) {
            showHud("Layer is locked")
            return
        }
        val next = transform(pendingAdjustments)
        pendingAdjustments = next
        val layer = doc.activeLayer
        val layerId = layer.state.id

        filterPreviewJob?.cancel()
        if (next.isIdentity) {
            doc.setLayerPreviewBitmap(null, null)
            canvasRevision++
            return
        }

        filterPreviewJob = viewModelScope.launch {
            delay(55L) // Smooth responsive debounce during slider drag
            isComputingFilter = true
            val srcCopy = layer.copyBitmap()
            val selCopy = selectionManager.selectionPath?.let { android.graphics.Path(it) }
            val filtered = withContext(Dispatchers.Default) {
                val res = ImageFiltersEngine.applyAdjustments(srcCopy, next, selCopy)
                srcCopy.recycle()
                res
            }
            if (document === doc && doc.activeLayer.state.id == layerId) {
                doc.setLayerPreviewBitmap(layerId, filtered)
                canvasRevision++
            } else {
                filtered.recycle()
            }
            isComputingFilter = false
        }
    }

    fun applyPendingAdjustments() {
        val adj = pendingAdjustments
        if (adj.isIdentity) return
        filterPreviewJob?.cancel()
        runFilter("Color/Filter Adjust", "Adjustments Applied") { bmp, sel ->
            ImageFiltersEngine.applyAdjustments(bmp, adj, sel)
        }
    }

    fun clearPendingAdjustmentsPreview() {
        filterPreviewJob?.cancel()
        isComputingFilter = false
        pendingAdjustments = ImageAdjustments()
        document?.setLayerPreviewBitmap(null, null)
        canvasRevision++
    }

    fun applyQuickInvert() = runQuickFilter("Invert Colors") { bmp, sel ->
        ImageFiltersEngine.invertColors(bmp, sel)
    }

    fun applyQuickDesaturate() = runQuickFilter("Black & White") { bmp, sel ->
        ImageFiltersEngine.desaturate(bmp, sel)
    }

    fun applyQuickAutoContrast() = runQuickFilter("Auto Contrast") { bmp, sel ->
        ImageFiltersEngine.autoContrast(bmp, sel)
    }

    fun applyQuickSepia() = runQuickFilter("Sepia Tone") { bmp, sel ->
        ImageFiltersEngine.sepiaTone(bmp, sel)
    }

    fun applyQuickGradientMap() {
        val shadow = activeColor
        val highlight = secondaryColor
        runQuickFilter("Gradient Map") { bmp, sel ->
            ImageFiltersEngine.gradientMap(bmp, shadow, highlight, sel)
        }
    }

    private fun runQuickFilter(label: String, op: (Bitmap, android.graphics.Path?) -> Bitmap) {
        if (document == null) return
        clearPendingAdjustmentsPreview()
        runFilter(label, "$label Applied", op)
    }

    private fun runFilter(label: String, doneMessage: String, op: (Bitmap, android.graphics.Path?) -> Bitmap) {
        val doc = document ?: return
        val layer = doc.activeLayer
        if (layer.state.locked) {
            showHud("Layer is locked")
            return
        }
        val layerId = layer.state.id
        launchBusy("Could not apply filter") {
            isComputingFilter = true
            val srcCopy = layer.copyBitmap()
            val selCopy = selectionManager.selectionPath?.let { android.graphics.Path(it) }
            val result = withContext(Dispatchers.Default) {
                try { op(srcCopy, selCopy) } finally { srcCopy.recycle() }
            }
            val applied = doc.commitLayerReplacement(layerId, result, label)
            pendingAdjustments = ImageAdjustments()
            syncDocumentState()
            if (applied) {
                scheduleAutosave()
                showHud(doneMessage)
            }
        }
    }

    // --- Layer Stack, Masks & fx Styles ---

    fun selectLayer(index: Int, editingMask: Boolean = false) {
        clearPendingAdjustmentsPreview()
        document?.setActiveLayer(index)
        document?.updateLayerState(index) { st ->
            st.copy(editingMask = editingMask && st.hasMask)
        }
        syncDocumentState()
    }

    fun addLayer() {
        clearPendingAdjustmentsPreview()
        document?.addLayer()
        syncDocumentState()
        scheduleAutosave()
        showHud("New Layer")
    }

    fun duplicateLayer(index: Int) {
        clearPendingAdjustmentsPreview()
        document?.duplicateLayer(index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Layer Duplicated")
    }

    fun deleteLayer(index: Int) {
        clearPendingAdjustmentsPreview()
        if (document?.deleteLayer(index) == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Layer Deleted")
        } else {
            showHud("At least 1 layer is required")
        }
    }

    fun moveLayerUp(index: Int) {
        val doc = document ?: return
        if (doc.moveLayerStep(index, up = true)) {
            syncDocumentState()
            scheduleAutosave()
        }
    }

    fun moveLayerDown(index: Int) {
        val doc = document ?: return
        if (doc.moveLayerStep(index, up = false)) {
            syncDocumentState()
            scheduleAutosave()
        }
    }

    fun mergeLayerDown(index: Int) {
        clearPendingAdjustmentsPreview()
        if (document?.mergeLayerDown(index) == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Merged Down")
        } else if (index > 0) {
            showHud("Can't merge with a hidden or locked layer, or one in another folder")
        }
    }

    fun toggleLayerVisibility(index: Int) {
        document?.updateLayerState(index) { it.copy(visible = !it.visible) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun setLayerOpacity(index: Int, opacity: Float) {
        document?.updateLayerState(index) { it.copy(opacity = opacity.coerceIn(0f, 1f)) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun setLayerBlendMode(index: Int, mode: LayerBlendMode) {
        document?.updateLayerState(index) { it.copy(blendMode = mode) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun toggleLayerAlphaLock(index: Int) {
        document?.updateLayerState(index) { it.copy(alphaLock = !it.alphaLock) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun toggleLayerClippingMask(index: Int) {
        if (index <= 0) {
            showHud("Clipping Mask needs a base layer below")
            return
        }
        document?.updateLayerState(index) { it.copy(clippingMask = !it.clippingMask) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun toggleLayerLock(index: Int) {
        document?.updateLayerState(index) { it.copy(locked = !it.locked) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun renameLayer(index: Int, name: String) {
        document?.updateLayerState(index) { it.copy(name = name.trim().ifEmpty { it.name }) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun addLayerMask(index: Int = activeLayerIndex) {
        document?.addLayerMask(index, selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud("Added Layer Mask (paint Black to hide, White to reveal)")
    }

    fun invertLayerMask(index: Int = activeLayerIndex) {
        document?.invertLayerMask(index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Mask Inverted")
    }

    fun toggleLayerMaskEnabled(index: Int = activeLayerIndex) {
        document?.updateLayerState(index) { it.copy(maskEnabled = !it.maskEnabled) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun deleteLayerMask(index: Int = activeLayerIndex) {
        document?.deleteLayerMask(index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Mask Deleted")
    }

    fun updateLayerStyle(index: Int, transform: (LayerStyle) -> LayerStyle) {
        document?.updateLayerState(index) { it.copy(style = transform(it.style)) }
        syncDocumentState()
        scheduleAutosave()
    }

    fun clearLayer(index: Int) {
        document?.clearLayer(index, selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud("Cleared")
    }

    fun fillLayerWithActiveColor(index: Int) {
        document?.fillLayer(activeColor, index, selectionManager.selectionPath)
        syncDocumentState()
        scheduleAutosave()
        showHud("Filled")
    }

    fun updateBackgroundColor(color: Int) {
        document?.setBackground(color = color or 0xFF000000.toInt(), visible = true)
        syncDocumentState()
        scheduleAutosave()
    }

    fun toggleBackgroundVisible() {
        val doc = document ?: return
        doc.setBackground(color = doc.backgroundColor, visible = !doc.backgroundVisible)
        syncDocumentState()
        scheduleAutosave()
    }

    fun flipCanvas(horizontal: Boolean) {
        document?.flipCanvas(horizontal)
        syncDocumentState()
        scheduleAutosave()
        showHud(if (horizontal) "Flipped Horizontally" else "Flipped Vertically")
    }

    // --- UI Controls & History ---

    fun togglePopover(popover: ActivePopover) {
        activePopover = if (activePopover == popover) ActivePopover.NONE else popover
    }

    fun dismissPopover() {
        if (activePopover != ActivePopover.NONE) activePopover = ActivePopover.NONE
    }

    fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (isFullscreen) activePopover = ActivePopover.NONE
        showHud(if (isFullscreen) "Fullscreen (4-finger tap to exit)" else "Workspace Shown")
    }

    fun setDrawingGuide(mode: DrawingGuideMode) {
        guideMode = mode
        showHud("Guide: ${mode.label}")
    }

    fun updatePreferences(transform: (StudioPreferences) -> StudioPreferences) {
        preferences = transform(preferences)
        storage.savePreferences(preferences)
    }

    fun onDocumentMutated() {
        syncDocumentState()
        scheduleAutosave()
    }

    fun undo() {
        if (isLoadingDocument) return
        clearPendingAdjustmentsPreview()
        val doc = document ?: return
        val previous = doc.previousDocument
        if (doc.hasOwnUndo) {
            if (!doc.undo()) return
            syncDocumentState()
        } else if (previous != null) {
            previous.title = doc.title
            showDocument(previous)
        } else return
        scheduleAutosave()
        showHud("Undo")
    }

    fun redo() {
        if (isLoadingDocument) return
        clearPendingAdjustmentsPreview()
        val doc = document ?: return
        val next = doc.nextDocument
        if (doc.hasOwnRedo) {
            if (!doc.redo()) return
            syncDocumentState()
        } else if (next != null) {
            next.title = doc.title
            showDocument(next)
        } else return
        scheduleAutosave()
        showHud("Redo")
    }

    /** Android is running low on memory: let go of the biggest thing we can live without. */
    fun onLowMemory() {
        document?.dropPreviousDocument()
        syncDocumentState()
    }

    /** Keyboard shortcuts for tablets with a keyboard case. Returns true if the key was used. */
    fun handleShortcut(keyCode: Int, ctrl: Boolean, shift: Boolean): Boolean {
        if (currentScreen != AppScreen.STUDIO || isLoadingDocument) return false
        if (ctrl) {
            when (keyCode) {
                KeyEvent.KEYCODE_Z -> if (shift) redo() else undo()
                KeyEvent.KEYCODE_A -> selectAll()
                KeyEvent.KEYCODE_D -> deselect()
                KeyEvent.KEYCODE_J -> duplicateSelectionToNewLayer()
                else -> return false
            }
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_X -> swapFgBgColors()
            KeyEvent.KEYCODE_D -> resetDefaultBwColors()
            KeyEvent.KEYCODE_Q -> toggleQuickMaskMode()
            KeyEvent.KEYCODE_F5 -> {
                isRightInspectorOpen = true
                inspectorTab = InspectorTab.BRUSHES
            }
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                // Pressing the same letter again moves to the next tool that shares it
                val letter = ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
                val tools = DrawingTool.entries.filter { it.shortcut == letter }
                if (tools.isEmpty()) return false
                selectTool(tools[(tools.indexOf(activeTool) + 1) % tools.size])
            }
            else -> return false
        }
        return true
    }

    // --- Folders, Text Editing & Simple Mode ---

    fun createFolder() {
        if (document?.createGroup() == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("New folder. Use the arrows to move layers in and out", 3500L)
        } else {
            showHud("This layer is already in a folder")
        }
    }

    fun ungroupFolder(groupId: String) {
        if (document?.ungroup(groupId) != true) return
        syncDocumentState()
        scheduleAutosave()
    }

    fun updateFolder(groupId: String, transform: (LayerGroup) -> LayerGroup) {
        document?.updateGroup(groupId, transform)
        syncDocumentState()
        scheduleAutosave()
    }

    fun editText(layerId: String, text: String, color: Int) {
        if (document?.editTextLayer(layerId, text, color, textConfig) == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Text updated")
        } else {
            showHud("Couldn't change the text (is it empty, or the layer locked?)")
        }
    }

    fun setSimpleMode(on: Boolean) {
        updatePreferences { it.copy(simpleMode = on) }
        if (on && PhotoshopToolbarSlots.simple.none { activeTool in it.tools }) selectTool(DrawingTool.BRUSH)
        showHud(if (on) "Simple mode: just the essentials" else "All tools shown")
    }

    fun updateLiquifyMode(mode: LiquifyMode) {
        liquifyMode = mode
        brushEngine.liquifyMode = mode
    }

    // --- Backup & Share ---

    fun backUpEverything(target: Uri) = launchBusy("Backup failed") {
        if (!saveCurrentDocumentNow()) return@launchBusy
        val count = storage.backUpEverything(target)
        showHud("Backed up $count drawings. Keep a copy off this tablet too!", 5000L)
    }

    fun restoreBackup(source: Uri) = launchBusy("Couldn't restore. Is this an FZ Draw backup?") {
        val result = storage.restoreBackup(source)
        customBrushes = storage.loadCustomBrushes()
        palettes = storage.loadPalettes()
        refreshProjects()
        val notes = listOfNotNull(
            "${result.added} drawings restored",
            if (result.alreadyHere > 0) "${result.alreadyHere} already here" else null,
            if (result.damaged > 0) "${result.damaged} damaged and skipped" else null
        )
        showHud(notes.joinToString(", "), 6000L)
    }

    fun shareCurrent(asPsd: Boolean) = launchBusy("Could not share") {
        document?.let { share(it, asPsd) }
    }

    fun shareProject(projectId: String) = launchBusy("Could not share") {
        val open = document
        if (open?.id == projectId) {
            share(open, asPsd = false)
        } else {
            val doc = storage.loadDocument(projectId) ?: return@launchBusy showHud("Could not open artwork")
            try { share(doc, asPsd = false) } finally { doc.recycle() }
        }
    }

    private suspend fun share(doc: CanvasDocument, asPsd: Boolean) {
        val uri = storage.prepareShare(doc, asPsd)
        shareRequest = ShareRequest(uri, if (asPsd) "image/vnd.adobe.photoshop" else "image/png")
    }

    fun shareHandled() {
        shareRequest = null
    }

    // --- Reference Photo & Time-lapse ---

    fun setReferencePhoto(uri: Uri) {
        val doc = document ?: return
        launchBusy("Could not open photo") {
            val photo = storage.decodeBitmapFromUri(uri, maxDim = 1600)
            if (photo == null) {
                showHud("Could not read image")
                return@launchBusy
            }
            referencePhoto = photo
            storage.saveReference(doc.id, photo)
        }
    }

    fun clearReferencePhoto() {
        val doc = document ?: return
        referencePhoto = null
        saveScope.launch { runCatching { storage.saveReference(doc.id, null) } }
    }

    /** Records at most one frame every 2 seconds, so drawing stays smooth. */
    private fun recordFrame(evenIfRecent: Boolean = false) {
        val doc = document ?: return
        if (!preferences.recordTimelapse || doc.isRecycled) return
        val now = SystemClock.elapsedRealtime()
        if (!evenIfRecent && now - lastFrameAt < FRAME_GAP_MS) {
            frameWaiting = true
            return
        }
        lastFrameAt = now
        frameWaiting = false
        val frame = runCatching { Timelapse.snapshot(doc) }.getOrNull() ?: return
        saveScope.launch {
            runCatching { storage.addTimelapseFrame(doc.id, frame) }.onFailure { Log.w("FZDraw", "Time-lapse frame skipped", it) }
        }
    }

    fun openTimelapse() = launchBusy("Could not open the time-lapse") {
        val doc = document ?: return@launchBusy
        timelapseFrames = storage.timelapseFrames(doc.id)
    }

    fun closeTimelapse() {
        timelapseFrames = null
    }

    fun eraseTimelapse() = launchBusy("Could not erase the recording") {
        val doc = document ?: return@launchBusy
        storage.eraseTimelapse(doc.id)
        timelapseFrames = null
        showHud("Recording erased")
    }

    fun exportTimelapse() {
        val doc = document ?: return
        timelapseFrames = null
        launchBusy("Could not make the video") {
            showHud("Making your video...", 60_000L)
            val name = storage.exportTimelapse(doc.id, doc.title)
            showHud("Saved to Movies/FZ Draw/$name", 5000L)
        }
    }

    fun exportImage(format: ExportImageFormat) {
        val doc = document ?: return
        launchBusy("Export failed") {
            showHud("Exporting ${format.label}...")
            val res = storage.exportImageToGallery(doc, format)
            res.onSuccess { name -> showHud("Saved to Pictures/FZ Draw/$name") }
                .onFailure { err -> showHud("Export failed: ${err.localizedMessage ?: "error"}") }
        }
    }

    fun exportPsd() {
        val doc = document ?: return
        launchBusy("PSD export failed") {
            showHud("Writing layered PSD...")
            val res = storage.exportPsdToDownloads(doc)
            res.onSuccess { name -> showHud("Saved PSD to Downloads/FZ Draw/$name") }
                .onFailure { err -> showHud("PSD export failed: ${err.localizedMessage ?: "error"}") }
        }
    }

    fun showHud(message: String, durationMs: Long = 1800L) {
        hudMessage = message
        hudJob?.cancel()
        hudJob = viewModelScope.launch {
            delay(durationMs)
            hudMessage = null
        }
    }

    private fun syncDocumentState() {
        val doc = document ?: return
        documentTitle = doc.title
        layerStates = doc.layers.map { it.state }
        layerGroups = doc.groups.toList()
        activeLayerIndex = doc.activeLayerIndex
        backgroundColor = doc.backgroundColor
        backgroundVisible = doc.backgroundVisible
        canUndo = doc.canUndo
        canRedo = doc.canRedo
        hasSelection = selectionManager.hasSelection
        val (uLabels, rLabels) = doc.getHistoryTimeline()
        undoHistoryLabels = uLabels
        redoHistoryLabels = rLabels
        canvasRevision++
    }

    private fun scheduleAutosave() {
        recordFrame()
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(1800L)
            if (frameWaiting) recordFrame(evenIfRecent = true)
            saveInBackground()
        }
    }

    fun saveInBackground() {
        saveScope.launch { saveCurrentDocumentNow() }
    }

    /** Returns false, and tells the user, if the open artwork could not be saved. */
    private suspend fun saveCurrentDocumentNow(): Boolean {
        val doc = document ?: return true
        return try {
            val saved = storage.saveDocument(doc) != null || doc.isRecycled
            if (!saved) showHud("NOT SAVED: please try again", 6000L)
            saved
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("FZDraw", "Save failed", e)
            showHud("NOT SAVED: ${e.localizedMessage ?: "storage error"}", 6000L)
            false
        } catch (e: OutOfMemoryError) {
            Log.e("FZDraw", "Save failed", e)
            showHud("NOT SAVED: not enough memory", 6000L)
            false
        }
    }

    override fun onCleared() {
        super.onCleared()
        brushEngine.recycle()
        val doc = document ?: return
        saveScope.launch {
            saveCurrentDocumentNow()
            doc.recycle()
        }
    }
}
