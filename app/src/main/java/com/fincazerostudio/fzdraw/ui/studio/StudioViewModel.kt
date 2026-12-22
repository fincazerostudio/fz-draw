package com.fincazerostudio.fzdraw.ui.studio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fincazerostudio.fzdraw.engine.BrushEngine
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.engine.ProjectStorage
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.BrushPreset
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.ColorPalette
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerState
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.StudioPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    // Reactive UI mirror of layer list & undo state (incremented whenever canvas mutates)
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

    // Tool & Brush State
    var activeTool by mutableStateOf(DrawingTool.BRUSH)
        private set
    var brushConfig by mutableStateOf(ActiveBrushConfig())
        private set
    var eraserConfig by mutableStateOf(
        ActiveBrushConfig(
            preset = BuiltInBrushes.all[3], // Soft Airbrush / round eraser feel
            size = 56f,
            opacity = 1.0f
        )
    )
        private set
    var smudgeConfig by mutableStateOf(
        ActiveBrushConfig(
            preset = BuiltInBrushes.all[4],
            size = 48f,
            opacity = 0.72f
        )
    )
        private set

    // Color State
    var activeColor by mutableIntStateOf(0xFF14151A.toInt())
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

    // Studio UI state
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
    var showColorDropOverlay by mutableStateOf(false)

    // Pre-rendered brush stroke preview bitmaps for Brush Library
    val brushPreviews: Map<String, Bitmap> by lazy {
        BuiltInBrushes.all.associate { preset ->
            preset.id to brushEngine.renderBrushPreview(preset, 360, 76, 0xFFF3F4F6.toInt())
        }
    }

    private var hudJob: Job? = null
    private var autosaveJob: Job? = null

    init {
        preferences = storage.loadPreferences()
        palettes = storage.loadPalettes()
        refreshProjects()
    }

    val currentToolBrushConfig: ActiveBrushConfig
        get() = when (activeTool) {
            DrawingTool.ERASER -> eraserConfig
            DrawingTool.SMUDGE -> smudgeConfig
            else -> brushConfig
        }

    fun refreshProjects() {
        viewModelScope.launch {
            projects = storage.listProjects()
        }
    }

    fun createNewProject(title: String, width: Int, height: Int, bgColor: Int = Color.WHITE) {
        viewModelScope.launch {
            isLoadingDocument = true
            saveCurrentDocumentNow()
            document?.recycle()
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

    fun openProject(projectId: String) {
        viewModelScope.launch {
            isLoadingDocument = true
            saveCurrentDocumentNow()
            document?.recycle()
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

    fun selectTool(tool: DrawingTool) {
        if (tool == DrawingTool.BRUSH && activeTool == DrawingTool.BRUSH) {
            togglePopover(ActivePopover.BRUSHES)
        } else {
            activeTool = tool
            if (tool != DrawingTool.BRUSH) {
                activePopover = ActivePopover.NONE
            }
        }
    }

    fun selectBrushPreset(preset: BrushPreset) {
        when (activeTool) {
            DrawingTool.ERASER -> {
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
                activeTool = DrawingTool.BRUSH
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
            DrawingTool.ERASER -> {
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
            DrawingTool.ERASER -> eraserConfig = eraserConfig.copy(opacity = clamped)
            DrawingTool.SMUDGE -> smudgeConfig = smudgeConfig.copy(opacity = clamped)
            else -> brushConfig = brushConfig.copy(opacity = clamped)
        }
    }

    fun updateBrushStreamline(streamline: Float) {
        brushConfig = brushConfig.copy(streamlineOverride = streamline.coerceIn(0f, 0.9f))
    }

    fun updateBrushTiltEnabled(enabled: Boolean) {
        brushConfig = brushConfig.copy(tiltEnabled = enabled)
    }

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

    fun addColorToPalette(paletteId: String, color: Int) {
        val opaque = color or 0xFF000000.toInt()
        palettes = palettes.map { p ->
            if (p.id == paletteId && opaque !in p.colors) {
                p.copy(colors = p.colors + opaque)
            } else p
        }
        storage.savePalettes(palettes)
        showHud("Added color to palette")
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
        val clean = name.trim().ifEmpty { "My Palette ${palettes.size + 1}" }
        palettes = listOf(ColorPalette(name = clean, colors = listOf(activeColor))) + palettes
        storage.savePalettes(palettes)
        showHud("Created palette \"$clean\"")
    }

    fun togglePopover(popover: ActivePopover) {
        activePopover = if (activePopover == popover) ActivePopover.NONE else popover
    }

    fun dismissPopover() {
        if (activePopover != ActivePopover.NONE) {
            activePopover = ActivePopover.NONE
        }
    }

    fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (isFullscreen) activePopover = ActivePopover.NONE
        showHud(if (isFullscreen) "Fullscreen (4-finger tap to exit)" else "Studio Controls Shown")
    }

    fun setDrawingGuide(mode: DrawingGuideMode) {
        guideMode = mode
        showHud("Guide: ${mode.label}")
    }

    fun updatePreferences(transform: (StudioPreferences) -> StudioPreferences) {
        preferences = transform(preferences)
        storage.savePreferences(preferences)
    }

    // --- Layer Actions ---

    fun selectLayer(index: Int) {
        document?.setActiveLayer(index)
        syncDocumentState()
    }

    fun addLayer() {
        document?.addLayer()
        syncDocumentState()
        scheduleAutosave()
        showHud("Added Layer")
    }

    fun duplicateLayer(index: Int) {
        document?.duplicateLayer(index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Layer Duplicated")
    }

    fun deleteLayer(index: Int) {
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
        val locked = document?.layers?.getOrNull(index)?.state?.alphaLock == true
        showHud(if (locked) "Alpha Lock On" else "Alpha Lock Off")
        scheduleAutosave()
    }

    fun toggleLayerClippingMask(index: Int) {
        if (index <= 0) {
            showHud("Clipping Mask needs a base layer below")
            return
        }
        document?.updateLayerState(index) { it.copy(clippingMask = !it.clippingMask) }
        syncDocumentState()
        val masked = document?.layers?.getOrNull(index)?.state?.clippingMask == true
        showHud(if (masked) "Clipping Mask On" else "Clipping Mask Off")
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

    fun clearLayer(index: Int) {
        document?.clearLayer(index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Layer Cleared")
    }

    fun fillLayerWithActiveColor(index: Int) {
        document?.fillLayer(activeColor, index)
        syncDocumentState()
        scheduleAutosave()
        showHud("Layer Filled")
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

    // --- Undo / Redo & Stroke Commit ---

    fun onStrokeCommitted() {
        syncDocumentState()
        scheduleAutosave()
    }

    fun undo() {
        if (document?.undo() == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Undo")
        }
    }

    fun redo() {
        if (document?.redo() == true) {
            syncDocumentState()
            scheduleAutosave()
            showHud("Redo")
        }
    }

    fun exportArtwork(asPng: Boolean, transparentBg: Boolean = false) {
        val doc = document ?: return
        viewModelScope.launch {
            showHud("Exporting...")
            val res = storage.exportToDeviceGallery(doc, asPng = asPng, transparentBg = transparentBg)
            res.onSuccess { filename ->
                showHud("Saved to Pictures/FZ Draw/$filename")
            }.onFailure { err ->
                showHud("Export failed: ${err.localizedMessage ?: "error"}")
            }
        }
    }

    fun showHud(message: String) {
        hudMessage = message
        hudJob?.cancel()
        hudJob = viewModelScope.launch {
            delay(1700L)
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
