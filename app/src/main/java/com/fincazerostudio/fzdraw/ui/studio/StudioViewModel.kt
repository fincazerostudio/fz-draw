package com.fincazerostudio.fzdraw.ui.studio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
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
import com.fincazerostudio.fzdraw.model.LayerState
import com.fincazerostudio.fzdraw.model.LayerStyle
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.ShapeToolConfig
import com.fincazerostudio.fzdraw.model.StudioPreferences
import com.fincazerostudio.fzdraw.model.TextToolConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

enum class AppScreen {
    GALLERY,
    STUDIO
}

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
        preferences = storage.loadPreferences()
        palettes = storage.loadPalettes()
        customBrushes = storage.loadCustomBrushes()
        refreshProjects()
    }

    val currentToolBrushConfig: ActiveBrushConfig
        get() = when (activeTool) {
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER -> eraserConfig
            DrawingTool.SMUDGE -> smudgeConfig
            else -> brushConfig
        }

    // --- Project & File Operations ---

    fun refreshProjects() {
        viewModelScope.launch { projects = storage.listProjects() }
    }

    fun createNewProject(title: String, width: Int, height: Int, bgColor: Int = Color.WHITE) {
        viewModelScope.launch {
            isLoadingDocument = true
            clearPendingAdjustmentsPreview()
            saveCurrentDocumentNow()
            document?.recycle()
            selectionManager.deselect()
            val newDoc = CanvasDocument(
                title = title.trim().ifEmpty { "Artwork ${projects.size + 1}" },
                width = width.coerceIn(256, 4096),
                height = height.coerceIn(256, 4096),
                backgroundColor = bgColor,
                backgroundVisible = true
            )
            document = newDoc
            syncDocumentState()
            activePopover = ActivePopover.NONE
            isFullscreen = false
            currentScreen = AppScreen.STUDIO
            isLoadingDocument = false
            storage.saveDocument(newDoc)
            refreshProjects()
            showHud("Created ${newDoc.width} × ${newDoc.height}")
        }
    }

    fun openPhotoAsNewDocument(uri: Uri) {
        viewModelScope.launch {
            isLoadingDocument = true
            clearPendingAdjustmentsPreview()
            saveCurrentDocumentNow()
            val bmp = storage.decodeBitmapFromUri(uri, maxDim = 3072)
            if (bmp == null) {
                isLoadingDocument = false
                showHud("Could not decode image")
                return@launch
            }
            document?.recycle()
            selectionManager.deselect()
            val photoLayer = DrawingLayer(LayerState(name = "Photo"), bmp)
            val newDoc = CanvasDocument(
                title = "Photo Edit ${projects.size + 1}",
                width = bmp.width,
                height = bmp.height,
                backgroundColor = Color.WHITE,
                backgroundVisible = false,
                initialLayers = listOf(photoLayer)
            )
            document = newDoc
            syncDocumentState()
            activePopover = ActivePopover.NONE
            currentScreen = AppScreen.STUDIO
            isLoadingDocument = false
            storage.saveDocument(newDoc)
            refreshProjects()
            showHud("Opened Photo (${bmp.width} × ${bmp.height})")
        }
    }

    fun placePhotoAsNewLayer(uri: Uri) {
        val doc = document ?: return
        viewModelScope.launch {
            isLoadingDocument = true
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
            isLoadingDocument = false
        }
    }

    fun importPsdDocument(uri: Uri) {
        viewModelScope.launch {
            isLoadingDocument = true
            clearPendingAdjustmentsPreview()
            saveCurrentDocumentNow()
            val result = storage.importPsdFromUri(uri, "PSD ${projects.size + 1}")
            result.onSuccess { psdDoc ->
                document?.recycle()
                selectionManager.deselect()
                document = psdDoc
                syncDocumentState()
                activePopover = ActivePopover.NONE
                currentScreen = AppScreen.STUDIO
                storage.saveDocument(psdDoc)
                refreshProjects()
                showHud("Opened PSD (${psdDoc.layers.size} layers)")
            }.onFailure { err ->
                showHud("PSD import failed: ${err.localizedMessage ?: "unsupported"}")
            }
            isLoadingDocument = false
        }
    }

    fun openProject(projectId: String) {
        viewModelScope.launch {
            isLoadingDocument = true
            clearPendingAdjustmentsPreview()
            saveCurrentDocumentNow()
            document?.recycle()
            selectionManager.deselect()
            val loaded = storage.loadDocument(projectId)
            if (loaded != null) {
                document = loaded
                syncDocumentState()
                activePopover = ActivePopover.NONE
                isFullscreen = false
                currentScreen = AppScreen.STUDIO
            } else {
                showHud("Could not open artwork")
            }
            isLoadingDocument = false
        }
    }

    fun returnToGallery() {
        viewModelScope.launch {
            clearPendingAdjustmentsPreview()
            activePopover = ActivePopover.NONE
            isFullscreen = false
            saveCurrentDocumentNow()
            currentScreen = AppScreen.GALLERY
            refreshProjects()
        }
    }

    fun duplicateProject(projectId: String) {
        viewModelScope.launch {
            storage.duplicateProject(projectId)
            refreshProjects()
            showHud("Artwork duplicated")
        }
    }

    fun renameProject(projectId: String, newTitle: String) {
        viewModelScope.launch {
            storage.renameProject(projectId, newTitle)
            if (document?.id == projectId) {
                document?.title = newTitle.trim().ifEmpty { "Untitled Artwork" }
                documentTitle = document?.title ?: documentTitle
            }
            refreshProjects()
        }
    }

    fun renameCurrentDocument(newTitle: String) {
        val doc = document ?: return
        doc.title = newTitle.trim().ifEmpty { "Untitled Artwork" }
        documentTitle = doc.title
        scheduleAutosave()
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (document?.id == projectId) {
                document?.recycle()
                document = null
            }
            storage.deleteProject(projectId)
            refreshProjects()
            showHud("Artwork deleted")
        }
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
        doc.recycle()
        document = newDoc
        syncDocumentState()
        scheduleAutosave()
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
        selectionManager.deselect()
        doc.recycle()
        document = cropped
        activeTool = DrawingTool.BRUSH
        syncDocumentState()
        scheduleAutosave()
        showHud("Cropped to ${cropped.width} × ${cropped.height}")
    }

    fun rotateCanvas90(clockwise: Boolean) {
        val doc = document ?: return
        clearPendingAdjustmentsPreview()
        selectionManager.deselect()
        val rotated = doc.createRotated90Document(clockwise)
        doc.recycle()
        document = rotated
        syncDocumentState()
        scheduleAutosave()
        showHud(if (clockwise) "Rotated 90° CW" else "Rotated 90° CCW")
    }

    // --- Live Adjustments & Filters ---

    fun updatePendingAdjustments(transform: (ImageAdjustments) -> ImageAdjustments) {
        val next = transform(pendingAdjustments)
        pendingAdjustments = next
        val doc = document ?: return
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
        val doc = document ?: return
        val adj = pendingAdjustments
        if (adj.isIdentity) return
        filterPreviewJob?.cancel()
        viewModelScope.launch {
            isComputingFilter = true
            val srcCopy = doc.activeLayer.copyBitmap()
            val selCopy = selectionManager.selectionPath?.let { android.graphics.Path(it) }
            val result = withContext(Dispatchers.Default) {
                val res = ImageFiltersEngine.applyAdjustments(srcCopy, adj, selCopy)
                srcCopy.recycle()
                res
            }
            doc.commitActiveLayerReplacement(result, "Color/Filter Adjust")
            pendingAdjustments = ImageAdjustments()
            isComputingFilter = false
            syncDocumentState()
            scheduleAutosave()
            showHud("Adjustments Applied")
        }
    }

    fun clearPendingAdjustmentsPreview() {
        filterPreviewJob?.cancel()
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
        val doc = document ?: return
        clearPendingAdjustmentsPreview()
        viewModelScope.launch {
            isComputingFilter = true
            val srcCopy = doc.activeLayer.copyBitmap()
            val selCopy = selectionManager.selectionPath?.let { android.graphics.Path(it) }
            val result = withContext(Dispatchers.Default) {
                val out = op(srcCopy, selCopy)
                srcCopy.recycle()
                out
            }
            doc.commitActiveLayerReplacement(result, label)
            isComputingFilter = false
            syncDocumentState()
            scheduleAutosave()
            showHud("$label Applied")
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
        if (index < doc.layers.lastIndex) {
            doc.moveLayer(index, index + 1)
            syncDocumentState()
            scheduleAutosave()
        }
    }

    fun moveLayerDown(index: Int) {
        val doc = document ?: return
        if (index > 0) {
            doc.moveLayer(index, index - 1)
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
        clearPendingAdjustmentsPreview()
        if (document?.undo() == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Undo")
        }
    }

    fun redo() {
        clearPendingAdjustmentsPreview()
        if (document?.redo() == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Redo")
        }
    }

    fun exportImage(format: ExportImageFormat) {
        val doc = document ?: return
        viewModelScope.launch {
            showHud("Exporting ${format.label}...")
            val res = storage.exportImageToGallery(doc, format)
            res.onSuccess { name -> showHud("Saved to Pictures/FZ Draw/$name") }
                .onFailure { err -> showHud("Export failed: ${err.localizedMessage ?: "error"}") }
        }
    }

    fun exportPsd() {
        val doc = document ?: return
        viewModelScope.launch {
            showHud("Writing layered PSD...")
            val res = storage.exportPsdToDownloads(doc)
            res.onSuccess { name -> showHud("Saved PSD to Downloads/FZ Draw/$name") }
                .onFailure { err -> showHud("PSD export failed: ${err.localizedMessage ?: "error"}") }
        }
    }

    fun showHud(message: String) {
        hudMessage = message
        hudJob?.cancel()
        hudJob = viewModelScope.launch {
            delay(1800L)
            hudMessage = null
        }
    }

    private fun syncDocumentState() {
        val doc = document ?: return
        documentTitle = doc.title
        layerStates = doc.layers.map { it.state }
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
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(1800L)
            saveCurrentDocumentNow()
        }
    }

    suspend fun saveCurrentDocumentNow() {
        val doc = document ?: return
        storage.saveDocument(doc)
    }

    override fun onCleared() {
        super.onCleared()
        brushEngine.recycle()
        document?.recycle()
    }
}
