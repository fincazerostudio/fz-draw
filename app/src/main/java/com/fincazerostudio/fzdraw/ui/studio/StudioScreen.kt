package com.fincazerostudio.fzdraw.ui.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.fincazerostudio.fzdraw.engine.ExportImageFormat
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.GradientKind
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.model.LiquifyMode
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.ShapeKind
import com.fincazerostudio.fzdraw.model.SpongeMode
import com.fincazerostudio.fzdraw.model.TextFontStyle
import com.fincazerostudio.fzdraw.ui.canvas.DrawingCanvasView
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

private enum class TopMenu {
    NONE, FILE, EDIT, IMAGE, LAYER, SELECT, FILTER, VIEW, WINDOW
}

/**
 * Authentic Adobe Photoshop Tablet Workstation UI:
 * - Top Adobe Menu Bar: Gallery | File | Edit | Image | Layer | Select | Filter | View | Window
 * - Dynamic Tool Options Bar
 * - Authentic 2-column / 1-column Adobe Left Toolbar (all 16 Photoshop tool slots, flyouts, FG/BG, Quick Mask)
 * - Center 90Hz Stylus Canvas
 * - Docked Right Inspector Panels (Layers, Adjust, Color, Brushes, History)
 * - Bottom Adobe Status Bar (Live Zoom %, Canvas Dimensions, Active Layer & Mode)
 */
@Composable
fun StudioScreen(viewModel: StudioViewModel) {
    var canvasViewRef by remember { mutableStateOf<DrawingCanvasView?>(null) }
    var canvasRootOffset by remember { mutableStateOf(Offset.Zero) }

    var openMenu by remember { mutableStateOf(TopMenu.NONE) }
    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textInputValue by remember { mutableStateOf("") }
    var showDefineBrushDialog by remember { mutableStateOf(false) }
    var defineBrushName by remember { mutableStateOf("") }

    // ColorDrop drag from FG color square
    var colorDropActive by remember { mutableStateOf(false) }
    var colorDropRootPos by remember { mutableStateOf(Offset.Zero) }

    val openPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openPhotoAsNewDocument(uri)
    }
    val placePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.placePhotoAsNewLayer(uri)
    }
    val openPsdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importPsdDocument(uri)
    }
    val importAbrLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAbrBrushes(uri)
    }
    val importBrushImgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importImageAsBrushTip(uri)
    }

    val referenceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.setReferencePhoto(uri)
    }
    var editingTextId by remember { mutableStateOf<String?>(null) }
    var editingTextColor by remember { mutableStateOf<Int?>(null) }
    fun startTextEdit(index: Int) {
        val state = viewModel.layerStates.getOrNull(index) ?: return
        val data = state.text ?: return
        viewModel.selectLayer(index)
        viewModel.textConfig = data.config
        textInputValue = data.text
        editingTextColor = data.color
        editingTextId = state.id
        pendingTextPos = 0f to 0f
    }

    val revision = viewModel.canvasRevision
    val activeConfig = viewModel.currentToolBrushConfig
    val isLeftHanded = viewModel.preferences.handedness == Handedness.LEFT_HANDED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FzColors.CanvasBackdrop)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            // 1. Adobe Photoshop Top Menu Bar
            if (!viewModel.isFullscreen) {
                Column(modifier = Modifier.fillMaxWidth().zIndex(3f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(FzColors.MenuBarBg)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        MenuBarButton("FZ", accent = true) { viewModel.returnToGallery() }

                        // FILE
                        Box {
                            MenuBarButton("File", active = openMenu == TopMenu.FILE) { openMenu = TopMenu.FILE }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.FILE,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Back to Gallery / New...") { openMenu = TopMenu.NONE; viewModel.returnToGallery() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Open Photo...") { openMenu = TopMenu.NONE; openPhotoLauncher.launch(arrayOf("image/*")) }
                                PsMenuItem("Place Embedded Photo...") { openMenu = TopMenu.NONE; placePhotoLauncher.launch(arrayOf("image/*")) }
                                PsMenuItem("Open Layered .PSD...") { openMenu = TopMenu.NONE; openPsdLauncher.launch(arrayOf("*/*")) }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Import Photoshop .ABR Brushes...") { openMenu = TopMenu.NONE; importAbrLauncher.launch(arrayOf("*/*")) }
                                PsMenuItem("Import Image as Brush Tip...") { openMenu = TopMenu.NONE; importBrushImgLauncher.launch(arrayOf("image/*")) }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Share Picture...") { openMenu = TopMenu.NONE; viewModel.shareCurrent(asPsd = false) }
                                PsMenuItem("Share Layered .PSD...") { openMenu = TopMenu.NONE; viewModel.shareCurrent(asPsd = true) }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Export As PNG") { openMenu = TopMenu.NONE; viewModel.exportImage(ExportImageFormat.PNG) }
                                PsMenuItem("Export Transparent PNG") { openMenu = TopMenu.NONE; viewModel.exportImage(ExportImageFormat.PNG_TRANSPARENT) }
                                PsMenuItem("Export As JPG") { openMenu = TopMenu.NONE; viewModel.exportImage(ExportImageFormat.JPG) }
                                PsMenuItem("Export As WebP") { openMenu = TopMenu.NONE; viewModel.exportImage(ExportImageFormat.WEBP) }
                                PsMenuItem("Save Layered .PSD") { openMenu = TopMenu.NONE; viewModel.exportPsd() }
                            }
                        }

                        // EDIT
                        Box {
                            MenuBarButton("Edit", active = openMenu == TopMenu.EDIT) { openMenu = TopMenu.EDIT }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.EDIT,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Undo", "2-Tap") { openMenu = TopMenu.NONE; viewModel.undo() }
                                PsMenuItem("Redo", "3-Tap") { openMenu = TopMenu.NONE; viewModel.redo() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Free Transform", "V") { openMenu = TopMenu.NONE; viewModel.selectTool(DrawingTool.MOVE) }
                                PsMenuItem("Fill...", "") { openMenu = TopMenu.NONE; viewModel.fillSelectionOrLayer() }
                                PsMenuItem("Clear", "") { openMenu = TopMenu.NONE; viewModel.clearSelectionOrLayer() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Define Brush Preset...", "Custom") {
                                    openMenu = TopMenu.NONE
                                    defineBrushName = "Canvas Brush ${viewModel.customBrushes.size + 1}"
                                    showDefineBrushDialog = true
                                }
                                PsMenuItem("Set History Brush Snapshot", "Y") {
                                    openMenu = TopMenu.NONE
                                    viewModel.captureHistorySnapshot()
                                }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Preferences...") { openMenu = TopMenu.NONE; viewModel.togglePopover(ActivePopover.ACTIONS) }
                            }
                        }

                        // IMAGE
                        if (!viewModel.preferences.simpleMode) Box {
                            MenuBarButton("Image", active = openMenu == TopMenu.IMAGE) { openMenu = TopMenu.IMAGE }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.IMAGE,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Adjustments (Levels / HSL / Posterize)...") {
                                    openMenu = TopMenu.NONE
                                    viewModel.isRightInspectorOpen = true
                                    viewModel.inspectorTab = InspectorTab.ADJUST
                                }
                                PsMenuItem("Auto Tone / Contrast") { openMenu = TopMenu.NONE; viewModel.applyQuickAutoContrast() }
                                PsMenuItem("Black & White (Desaturate)") { openMenu = TopMenu.NONE; viewModel.applyQuickDesaturate() }
                                PsMenuItem("Sepia Tone") { openMenu = TopMenu.NONE; viewModel.applyQuickSepia() }
                                PsMenuItem("Gradient Map (FG → BG)") { openMenu = TopMenu.NONE; viewModel.applyQuickGradientMap() }
                                PsMenuItem("Invert Colors") { openMenu = TopMenu.NONE; viewModel.applyQuickInvert() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Crop Canvas", "C") { openMenu = TopMenu.NONE; viewModel.selectTool(DrawingTool.CROP) }
                                PsMenuItem("Rotate 90° Clockwise") { openMenu = TopMenu.NONE; viewModel.rotateCanvas90(true) }
                                PsMenuItem("Rotate 90° Counter-CW") { openMenu = TopMenu.NONE; viewModel.rotateCanvas90(false) }
                                PsMenuItem("Flip Canvas Horizontal") { openMenu = TopMenu.NONE; viewModel.flipCanvas(true) }
                                PsMenuItem("Flip Canvas Vertical") { openMenu = TopMenu.NONE; viewModel.flipCanvas(false) }
                            }
                        }

                        // LAYER
                        if (!viewModel.preferences.simpleMode) Box {
                            MenuBarButton("Layer", active = openMenu == TopMenu.LAYER) { openMenu = TopMenu.LAYER }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.LAYER,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("New Layer") { openMenu = TopMenu.NONE; viewModel.addLayer() }
                                PsMenuItem("Duplicate Layer") { openMenu = TopMenu.NONE; viewModel.duplicateLayer(viewModel.activeLayerIndex) }
                                PsMenuItem("Layer via Copy (Selection)", "⌘J") { openMenu = TopMenu.NONE; viewModel.duplicateSelectionToNewLayer() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Add Layer Mask") { openMenu = TopMenu.NONE; viewModel.addLayerMask() }
                                PsMenuItem("Toggle Clipping Mask") { openMenu = TopMenu.NONE; viewModel.toggleLayerClippingMask(viewModel.activeLayerIndex) }
                                PsMenuItem("New Folder from Layer") { openMenu = TopMenu.NONE; viewModel.createFolder() }
                                if (viewModel.layerStates.getOrNull(viewModel.activeLayerIndex)?.text != null) {
                                    PsMenuItem("Edit Text...") {
                                        openMenu = TopMenu.NONE
                                        startTextEdit(viewModel.activeLayerIndex)
                                    }
                                }
                                PsMenuItem("Merge Down") { openMenu = TopMenu.NONE; viewModel.mergeLayerDown(viewModel.activeLayerIndex) }
                                PsMenuItem("Flatten Image") { openMenu = TopMenu.NONE; viewModel.flattenImage() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem("Delete Layer") { openMenu = TopMenu.NONE; viewModel.deleteLayer(viewModel.activeLayerIndex) }
                            }
                        }

                        // SELECT
                        if (!viewModel.preferences.simpleMode) Box {
                            MenuBarButton("Select", active = openMenu == TopMenu.SELECT) { openMenu = TopMenu.SELECT }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.SELECT,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("All", "⌘A") {
                                    openMenu = TopMenu.NONE; viewModel.selectAll(); canvasViewRef?.ensureAntsTicker()
                                }
                                PsMenuItem("Deselect", "⌘D") { openMenu = TopMenu.NONE; viewModel.deselect() }
                                PsMenuItem("Inverse", "⇧⌘I") {
                                    openMenu = TopMenu.NONE; viewModel.invertSelection(); canvasViewRef?.ensureAntsTicker()
                                }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem(if (viewModel.quickMaskMode) "Exit Quick Mask" else "Edit in Quick Mask Mode", "Q") {
                                    openMenu = TopMenu.NONE
                                    viewModel.toggleQuickMaskMode()
                                    canvasViewRef?.ensureAntsTicker()
                                }
                            }
                        }

                        // FILTER
                        if (!viewModel.preferences.simpleMode) Box {
                            MenuBarButton("Filter", active = openMenu == TopMenu.FILTER) { openMenu = TopMenu.FILTER }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.FILTER,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Blur → Gaussian Blur...") {
                                    openMenu = TopMenu.NONE
                                    viewModel.isRightInspectorOpen = true
                                    viewModel.inspectorTab = InspectorTab.ADJUST
                                }
                                PsMenuItem("Sharpen → Unsharp Mask...") {
                                    openMenu = TopMenu.NONE
                                    viewModel.isRightInspectorOpen = true
                                    viewModel.inspectorTab = InspectorTab.ADJUST
                                }
                                PsMenuItem("Noise → Film Grain & Vignette...") {
                                    openMenu = TopMenu.NONE
                                    viewModel.isRightInspectorOpen = true
                                    viewModel.inspectorTab = InspectorTab.ADJUST
                                }
                            }
                        }

                        // VIEW
                        Box {
                            MenuBarButton("View", active = openMenu == TopMenu.VIEW) { openMenu = TopMenu.VIEW }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.VIEW,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Zoom In") { openMenu = TopMenu.NONE; canvasViewRef?.zoomByStep(1.35f) }
                                PsMenuItem("Zoom Out") { openMenu = TopMenu.NONE; canvasViewRef?.zoomByStep(0.74f) }
                                PsMenuItem("Fit on Screen", "⌘0") { openMenu = TopMenu.NONE; canvasViewRef?.resetRotationAndFit() }
                                PsMenuItem("100% Actual Pixels", "⌘1") { openMenu = TopMenu.NONE; canvasViewRef?.zoomTo100Percent() }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem(if (viewModel.referencePhoto == null) "Reference Photo..." else "Change Reference Photo...") {
                                    openMenu = TopMenu.NONE; referenceLauncher.launch(arrayOf("image/*"))
                                }
                                PsMenuItem("Time-lapse...") { openMenu = TopMenu.NONE; viewModel.openTimelapse() }
                                PsMenuItem("Grid, Symmetry & Perspective Guides...") { openMenu = TopMenu.NONE; viewModel.togglePopover(ActivePopover.GUIDES) }
                                PsMenuItem("Full Screen Mode", "4-Tap") { openMenu = TopMenu.NONE; viewModel.toggleFullscreen() }
                            }
                        }

                        // WINDOW
                        if (!viewModel.preferences.simpleMode) Box {
                            MenuBarButton("Window", active = openMenu == TopMenu.WINDOW) { openMenu = TopMenu.WINDOW }
                            DropdownMenu(
                                expanded = openMenu == TopMenu.WINDOW,
                                onDismissRequest = { openMenu = TopMenu.NONE },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                PsMenuItem("Layers") { openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = true; viewModel.inspectorTab = InspectorTab.LAYERS }
                                PsMenuItem("Adjustments & Filters") { openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = true; viewModel.inspectorTab = InspectorTab.ADJUST }
                                PsMenuItem("Color & Swatches") { openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = true; viewModel.inspectorTab = InspectorTab.COLOR }
                                PsMenuItem("Brushes") { openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = true; viewModel.inspectorTab = InspectorTab.BRUSHES }
                                PsMenuItem("History") { openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = true; viewModel.inspectorTab = InspectorTab.HISTORY }
                                HorizontalDivider(color = FzColors.Hairline)
                                PsMenuItem(if (viewModel.isRightInspectorOpen) "Hide Right Panels" else "Show Right Panels") {
                                    openMenu = TopMenu.NONE; viewModel.isRightInspectorOpen = !viewModel.isRightInspectorOpen
                                }
                                PsMenuItem(if (viewModel.isTwoColumnToolbar) "1-Column Left Toolbar" else "2-Column Left Toolbar") {
                                    openMenu = TopMenu.NONE; viewModel.isTwoColumnToolbar = !viewModel.isTwoColumnToolbar
                                }
                            }
                        }
                    }

                    MenuBarButton(
                        if (viewModel.preferences.simpleMode) "Show all tools" else "Simple mode",
                        accent = true
                    ) { viewModel.setSimpleMode(!viewModel.preferences.simpleMode) }

                    // Right quick icons: Palm Rejection, Undo, Redo, Panels
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val next = !viewModel.preferences.stylusOnlyDrawing
                                viewModel.updatePreferences { it.copy(stylusOnlyDrawing = next) }
                                viewModel.showHud(if (next) "Stylus-Only Palm Rejection ON" else "Touch + Stylus ON")
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (viewModel.preferences.stylusOnlyDrawing) Icons.Rounded.Create else Icons.Rounded.TouchApp,
                                contentDescription = "Palm Rejection",
                                tint = if (viewModel.preferences.stylusOnlyDrawing) FzColors.Success else FzColors.TextSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.shareCurrent(asPsd = false) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Share, "Share picture", tint = FzColors.TextPrimary, modifier = Modifier.size(17.dp))
                        }
                        IconButton(onClick = { viewModel.undo() }, enabled = viewModel.canUndo, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Undo,
                                "Undo",
                                tint = if (viewModel.canUndo) FzColors.TextPrimary else FzColors.TextMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.redo() }, enabled = viewModel.canRedo, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Redo,
                                "Redo",
                                tint = if (viewModel.canRedo) FzColors.TextPrimary else FzColors.TextMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { viewModel.isRightInspectorOpen = !viewModel.isRightInspectorOpen }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ViewSidebar,
                                "Toggle Panels",
                                tint = if (viewModel.isRightInspectorOpen) FzColors.AccentSky else FzColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = FzColors.Hairline)

                // 2. Authentic Adobe Contextual Tool Options Bar
                ToolOptionsBar(viewModel = viewModel, canvasViewRef = canvasViewRef)
                HorizontalDivider(color = FzColors.Hairline)
                }
            }

            // 3. Main Photoshop Workspace Row: Left Toolbar | Center Canvas | Docked Right Panels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (!viewModel.isFullscreen && !isLeftHanded) {
                    Box(modifier = Modifier.fillMaxHeight().zIndex(2f)) {
                        PhotoshopLeftToolbar(
                            viewModel = viewModel,
                            onFgOriginChanged = { },
                            onColorDropStart = { pos ->
                                viewModel.dismissPopover()
                                colorDropActive = true
                                colorDropRootPos = pos
                            },
                            onColorDropDrag = { delta -> colorDropRootPos += delta },
                            onColorDropEnd = {
                                colorDropActive = false
                                val lx = colorDropRootPos.x - canvasRootOffset.x
                                val ly = colorDropRootPos.y - canvasRootOffset.y
                                canvasViewRef?.performColorDropAtScreenPos(lx, ly, viewModel.activeColor)
                            },
                            onQuickMaskToggled = {
                                viewModel.toggleQuickMaskMode()
                                canvasViewRef?.ensureAntsTicker()
                            }
                        )
                    }
                }

                // Center 90Hz Canvas Pasteboard (strictly clipped to bounds so AndroidView never overdraws toolbars)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(androidx.compose.ui.graphics.RectangleShape)
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(androidx.compose.ui.graphics.RectangleShape)
                            .onGloballyPositioned { coords -> canvasRootOffset = coords.positionInRoot() },
                        factory = { ctx ->
                            DrawingCanvasView(ctx).apply {
                                clipToOutline = true
                                brushEngine = viewModel.brushEngine
                                selectionManager = viewModel.selectionManager
                                document = viewModel.document
                                onDocumentMutated = { viewModel.onDocumentMutated() }
                                onSelectionChanged = { viewModel.notifySelectionChanged() }
                                onTransformStateChanged = { viewModel.isTransformPending = it }
                                onViewportZoomChanged = { pct -> viewModel.viewportZoomPercent = pct }
                                onCloneSourcePicked = { viewModel.isPickingCloneSource = false }
                                onCanvasInteractionStarted = { viewModel.dismissPopover() }
                                onTwoFingerUndo = { viewModel.undo() }
                                onThreeFingerRedo = { viewModel.redo() }
                                onFourFingerFullscreen = { viewModel.toggleFullscreen() }
                                onColorSampled = { sampled ->
                                    viewModel.setColor(sampled)
                                    viewModel.showHud("Sampled Color")
                                }
                                onTextPlacementRequested = { cx, cy ->
                                    // Tapping existing text edits it, tapping anywhere else adds new text
                                    val existing = viewModel.document?.findTextLayerAt(cx, cy) ?: -1
                                    if (existing >= 0) {
                                        startTextEdit(existing)
                                    } else {
                                        textInputValue = ""
                                        editingTextId = null
                                        pendingTextPos = cx to cy
                                    }
                                }
                                onHudMessage = { msg -> viewModel.showHud(msg) }
                                onPenPathCountChanged = { cnt -> viewModel.penPathCount = cnt }
                                onRulerMeasured = { rm -> viewModel.rulerMeasurement = rm }
                                canvasViewRef = this
                            }
                        },
                        update = { view ->
                            val _rev = revision
                            if (view.document !== viewModel.document) view.document = viewModel.document
                            view.activeTool = viewModel.activeTool
                            view.selectionCombineMode = viewModel.selectionCombineMode
                            view.brushConfig = activeConfig
                            view.shapeConfig = viewModel.shapeConfig
                            view.gradientConfig = viewModel.gradientConfig
                            view.activeColor = viewModel.activeColor
                            view.secondaryColor = viewModel.secondaryColor
                            view.guideMode = viewModel.guideMode
                            view.preferences = viewModel.preferences
                            view.isPickingCloneSource = viewModel.isPickingCloneSource
                            view.zoomOutMode = viewModel.zoomOutMode
                            view.quickMaskBitmap = viewModel.quickMaskBitmap
                            view.invalidate()
                        }
                    )

                    viewModel.referencePhoto?.let { photo ->
                        ReferenceWindow(photo = photo, onClose = { viewModel.clearReferencePhoto() })
                    }

                    if (!viewModel.isFullscreen && viewModel.activePopover != ActivePopover.NONE) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            when (viewModel.activePopover) {
                                ActivePopover.ACTIONS -> ActionsPopover(
                                    viewModel = viewModel,
                                    onFitToScreen = { canvasViewRef?.resetRotationAndFit() }
                                )
                                ActivePopover.GUIDES -> GuidesPopover(viewModel)
                                else -> Unit
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = viewModel.hudMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                    ) {
                        viewModel.hudMessage?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(FzColors.MenuBarBg.copy(alpha = 0.94f))
                                    .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(msg, color = FzColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (viewModel.isFullscreen) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(14.dp)
                                .clip(CircleShape)
                                .background(FzColors.MenuBarBg.copy(alpha = 0.85f))
                                .border(1.dp, FzColors.PanelBorder, CircleShape)
                                .clickable { viewModel.toggleFullscreen() }
                                .padding(10.dp)
                        ) {
                            Icon(Icons.Rounded.FullscreenExit, "Exit Fullscreen", tint = FzColors.TextPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // Right Docked Panels
                if (!viewModel.isFullscreen && viewModel.isRightInspectorOpen) {
                    RightInspectorPanel(viewModel = viewModel)
                }

                // Left-handed option puts Photoshop Toolbar on the far right edge
                if (!viewModel.isFullscreen && isLeftHanded) {
                    PhotoshopLeftToolbar(
                        viewModel = viewModel,
                        onFgOriginChanged = { },
                        onColorDropStart = { pos ->
                            viewModel.dismissPopover()
                            colorDropActive = true
                            colorDropRootPos = pos
                        },
                        onColorDropDrag = { delta -> colorDropRootPos += delta },
                        onColorDropEnd = {
                            colorDropActive = false
                            val lx = colorDropRootPos.x - canvasRootOffset.x
                            val ly = colorDropRootPos.y - canvasRootOffset.y
                            canvasViewRef?.performColorDropAtScreenPos(lx, ly, viewModel.activeColor)
                        },
                        onQuickMaskToggled = {
                            viewModel.toggleQuickMaskMode()
                            canvasViewRef?.ensureAntsTicker()
                        }
                    )
                }
            }

            // 4. Classic Adobe Photoshop Bottom Status Bar
            if (!viewModel.isFullscreen) {
                HorizontalDivider(color = FzColors.Hairline)
                val doc = viewModel.document
                val activeLayer = viewModel.layerStates.getOrNull(viewModel.activeLayerIndex)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(FzColors.MenuBarBg)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${viewModel.viewportZoomPercent}%",
                            color = FzColors.TextPrimary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(FzColors.PanelSurfaceElevated)
                                .clickable { canvasViewRef?.resetRotationAndFit() }
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                        if (doc != null) {
                            Text(
                                text = "Doc: ${doc.width} × ${doc.height} px (RGB/8)",
                                color = FzColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        if (activeLayer != null) {
                            val modeNote = when {
                                viewModel.quickMaskMode -> " · QUICK MASK (Q)"
                                activeLayer.editingMask -> " · LAYER MASK"
                                else -> ""
                            }
                            Text(
                                text = "Layer: ${activeLayer.name}$modeNote",
                                color = if (viewModel.quickMaskMode) FzColors.QuickMaskRed
                                else if (activeLayer.editingMask) FzColors.AccentAmber
                                else FzColors.TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Text(
                        text = "${viewModel.activeTool.label} (${viewModel.activeTool.shortcut}) · v${com.fincazerostudio.fzdraw.BuildConfig.VERSION_NAME} Offline",
                        color = FzColors.TextMuted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        // ColorDrop Drag Droplet
        if (colorDropActive) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (colorDropRootPos.x - 24.dp.toPx()).roundToInt(),
                            (colorDropRootPos.y - 24.dp.toPx()).roundToInt()
                        )
                    }
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(viewModel.activeColor))
                    .border(2.5.dp, Color.White, CircleShape)
            )
        }
    }

    viewModel.timelapseFrames?.let { TimelapseDialog(viewModel, it) }

    // Type / Text Layer Dialog
    val textCoords = pendingTextPos
    if (textCoords != null) {
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text(if (editingTextId != null) "Edit Text" else "Add Text", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = textInputValue,
                        onValueChange = { textInputValue = it },
                        label = { Text("Enter text") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        TextFontStyle.entries.forEach { fs ->
                            OptionPill(fs.label, selected = viewModel.textConfig.fontStyle == fs) {
                                viewModel.textConfig = viewModel.textConfig.copy(fontStyle = fs)
                            }
                        }
                        OptionPill("Bold", selected = viewModel.textConfig.bold) {
                            viewModel.textConfig = viewModel.textConfig.copy(bold = !viewModel.textConfig.bold)
                        }
                        OptionPill("Italic", selected = viewModel.textConfig.italic) {
                            viewModel.textConfig = viewModel.textConfig.copy(italic = !viewModel.textConfig.italic)
                        }
                    }
                    CompactOptionSlider(
                        label = "Size ${viewModel.textConfig.sizePx.roundToInt()}px",
                        value = viewModel.textConfig.sizePx,
                        range = 24f..260f,
                        onValueChange = { s -> viewModel.textConfig = viewModel.textConfig.copy(sizePx = s) }
                    )
                    if (editingTextId != null) {
                        OptionPill("Use my current color", selected = editingTextColor == viewModel.activeColor) {
                            editingTextColor = viewModel.activeColor
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = editingTextId
                        if (id != null) viewModel.editText(id, textInputValue, editingTextColor ?: viewModel.activeColor)
                        else viewModel.addTextAt(textInputValue, textCoords.first, textCoords.second)
                        pendingTextPos = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color.White)
                ) { Text(if (editingTextId != null) "Save" else "Add", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }

    // Define Brush Preset Dialog (Edit -> Define Brush Preset...)
    if (showDefineBrushDialog) {
        AlertDialog(
            onDismissRequest = { showDefineBrushDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Define Brush Preset", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Captures your active layer (or active selection) as a new custom brush tip!",
                        color = FzColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = defineBrushName,
                        onValueChange = { defineBrushName = it },
                        label = { Text("Brush Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.defineBrushFromCanvas(defineBrushName)
                        showDefineBrushDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color.White)
                ) { Text("Create Brush", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showDefineBrushDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun ToolOptionsBar(
    viewModel: StudioViewModel,
    canvasViewRef: DrawingCanvasView?
) {
    val activeConfig = viewModel.currentToolBrushConfig
    var brushDropdownOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(FzColors.OptionsBarBg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Active Tool icon & name badge (exact Adobe top-left of Options Bar!)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(FzColors.MenuBarBg)
                .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(5.dp))
                .padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = iconForPhotoshopTool(viewModel.activeTool),
                contentDescription = null,
                tint = FzColors.AccentSky,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = viewModel.activeTool.label,
                color = FzColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        when (viewModel.activeTool) {
            DrawingTool.BRUSH, DrawingTool.PIXEL_PENCIL, DrawingTool.COLOR_REPLACEMENT,
            DrawingTool.MIXER_BRUSH, DrawingTool.HISTORY_BRUSH,
            DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER, DrawingTool.SMUDGE,
            DrawingTool.CLONE_STAMP, DrawingTool.SPOT_HEAL,
            DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE,
            DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH, DrawingTool.LIQUIFY -> {
                // Quick Brush Tip dropdown right in the Options Bar (includes all custom + 18 built-in brushes!)
                if (viewModel.activeTool == DrawingTool.BRUSH || viewModel.activeTool == DrawingTool.ERASER ||
                    viewModel.activeTool == DrawingTool.MIXER_BRUSH
                ) {
                    Box {
                        OptionPill("${activeConfig.preset.name} ▾") { brushDropdownOpen = true }
                        DropdownMenu(
                            expanded = brushDropdownOpen,
                            onDismissRequest = { brushDropdownOpen = false },
                            modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                        ) {
                            viewModel.allBrushes.forEach { preset ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                preset.name,
                                                color = if (activeConfig.preset.id == preset.id) FzColors.AccentSky else FzColors.TextPrimary,
                                                fontSize = 12.sp
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                preset.category,
                                                color = if (preset.isCustom) FzColors.AccentAmber else FzColors.TextMuted,
                                                fontSize = 10.sp
                                            )
                                        }
                                    },
                                    onClick = {
                                        viewModel.selectBrushPreset(preset)
                                        brushDropdownOpen = false
                                    }
                                )
                            }
                        }
                    }
                    OptionPill("F5 Studio", accent = FzColors.AccentAmber) {
                        viewModel.isRightInspectorOpen = true
                        viewModel.inspectorTab = InspectorTab.BRUSHES
                    }
                }

                if (viewModel.activeTool == DrawingTool.CLONE_STAMP) {
                    OptionPill(
                        label = if (viewModel.isPickingCloneSource) "Tap Source on Canvas..." else "Set Source (Alt)",
                        selected = viewModel.isPickingCloneSource,
                        accent = FzColors.AccentAmber
                    ) {
                        viewModel.isPickingCloneSource = !viewModel.isPickingCloneSource
                    }
                }

                if (viewModel.activeTool == DrawingTool.HISTORY_BRUSH) {
                    OptionPill("Set Snapshot", selected = true, accent = FzColors.AccentAmber) {
                        viewModel.captureHistorySnapshot()
                    }
                }

                if (viewModel.activeTool == DrawingTool.MIXER_BRUSH) {
                    CompactOptionSlider(
                        label = "Wet ${(viewModel.mixerWetness * 100f).roundToInt()}%",
                        value = viewModel.mixerWetness,
                        range = 0.15f..0.95f,
                        onValueChange = { viewModel.updateMixerWetness(it) }
                    )
                }

                if (viewModel.activeTool == DrawingTool.BACKGROUND_ERASER) {
                    CompactOptionSlider(
                        label = "Tol ${(viewModel.preferences.colorDropThreshold * 100f).roundToInt()}%",
                        value = viewModel.preferences.colorDropThreshold,
                        range = 0.03f..0.65f,
                        onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } }
                    )
                }

                if (viewModel.activeTool == DrawingTool.LIQUIFY) {
                    LiquifyMode.entries.forEach { mode ->
                        OptionPill(mode.label, selected = viewModel.liquifyMode == mode) { viewModel.updateLiquifyMode(mode) }
                    }
                }

                if (viewModel.activeTool == DrawingTool.SPONGE) {
                    SpongeMode.entries.forEach { sm ->
                        OptionPill(sm.label, selected = viewModel.spongeMode == sm) {
                            viewModel.updateSpongeMode(sm)
                        }
                    }
                }

                CompactOptionSlider(
                    label = "Size ${activeConfig.size.roundToInt()}px",
                    value = activeConfig.size,
                    range = activeConfig.preset.minSize..activeConfig.preset.maxSize,
                    onValueChange = { viewModel.updateBrushSize(it) }
                )

                val strengthLabel = when (viewModel.activeTool) {
                    DrawingTool.DODGE, DrawingTool.BURN -> "Exposure"
                    DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH, DrawingTool.SMUDGE, DrawingTool.LIQUIFY -> "Strength"
                    DrawingTool.SPONGE -> "Flow"
                    else -> "Opacity"
                }
                CompactOptionSlider(
                    label = "$strengthLabel ${(activeConfig.opacity * 100f).roundToInt()}%",
                    value = activeConfig.opacity,
                    range = 0.04f..1f,
                    onValueChange = { viewModel.updateBrushOpacity(it) }
                )

                if (viewModel.activeTool == DrawingTool.BRUSH) {
                    CompactOptionSlider(
                        label = "Smooth ${(viewModel.brushConfig.effectiveStreamline * 100f).roundToInt()}%",
                        value = viewModel.brushConfig.effectiveStreamline,
                        range = 0f..0.9f,
                        onValueChange = { viewModel.updateBrushStreamline(it) }
                    )
                }
            }

            DrawingTool.MARQUEE_RECT, DrawingTool.MARQUEE_ELLIPSE, DrawingTool.LASSO,
            DrawingTool.POLY_LASSO, DrawingTool.SELECTION_BRUSH, DrawingTool.MAGIC_WAND -> {
                SelectionCombineMode.entries.forEach { m ->
                    OptionPill(m.label, selected = viewModel.selectionCombineMode == m) {
                        viewModel.selectionCombineMode = m
                    }
                }
                if (viewModel.activeTool == DrawingTool.SELECTION_BRUSH) {
                    CompactOptionSlider(
                        label = "Size ${activeConfig.size.roundToInt()}px",
                        value = activeConfig.size,
                        range = 8f..280f,
                        onValueChange = { viewModel.updateBrushSize(it) }
                    )
                }
                if (viewModel.activeTool == DrawingTool.POLY_LASSO) {
                    OptionPill("Close Polygon", selected = true, accent = FzColors.Success) {
                        canvasViewRef?.closePolygonalLasso()
                    }
                }
                if (viewModel.activeTool == DrawingTool.MAGIC_WAND) {
                    CompactOptionSlider(
                        label = "Tolerance ${(viewModel.preferences.colorDropThreshold * 100f).roundToInt()}%",
                        value = viewModel.preferences.colorDropThreshold,
                        range = 0.02f..0.65f,
                        onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } }
                    )
                }
                if (viewModel.hasSelection) {
                    OptionPill("Inverse") { viewModel.invertSelection(); canvasViewRef?.ensureAntsTicker() }
                    OptionPill("Layer via Copy") { viewModel.duplicateSelectionToNewLayer() }
                    OptionPill("Add Mask") { viewModel.addLayerMask() }
                    OptionPill("Clear") { viewModel.clearSelectionOrLayer() }
                    OptionPill("Deselect", accent = FzColors.AccentAmber) { viewModel.deselect() }
                }
            }

            DrawingTool.MAGIC_ERASER -> {
                CompactOptionSlider(
                    label = "Tolerance ${(viewModel.preferences.colorDropThreshold * 100f).roundToInt()}%",
                    value = viewModel.preferences.colorDropThreshold,
                    range = 0.02f..0.70f,
                    onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } }
                )
                Text("Tap any region to erase matching pixels to transparent", color = FzColors.TextMuted, fontSize = 11.sp)
            }

            DrawingTool.PEN -> {
                Text(
                    if (viewModel.penPathCount == 0) "Tap for corners · Drag for Bezier curves"
                    else "${viewModel.penPathCount} points",
                    color = FzColors.TextSecondary,
                    fontSize = 11.sp
                )
                OptionPill("Make Selection", selected = viewModel.penPathCount >= 3, accent = FzColors.AccentSky) {
                    canvasViewRef?.makeSelectionFromPenPath()
                }
                OptionPill("Stroke Path", selected = viewModel.penPathCount >= 2) {
                    canvasViewRef?.strokePenPath(viewModel.brushConfig.size)
                }
                OptionPill("Fill Shape", selected = viewModel.penPathCount >= 3) {
                    canvasViewRef?.fillPenPath()
                }
                OptionPill("Undo Pt") { canvasViewRef?.undoLastPenPoint() }
                OptionPill("Clear", accent = FzColors.Danger) { canvasViewRef?.clearPenPath() }
            }

            DrawingTool.RULER -> {
                val rm = viewModel.rulerMeasurement
                if (rm != null) {
                    Text(
                        text = String.format("L: %.0f px   Angle: %.1f°", rm.distancePx, rm.angleDeg),
                        color = FzColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    OptionPill("Straighten Layer", selected = true, accent = FzColors.Success) {
                        viewModel.straightenLayerFromRuler()
                    }
                    OptionPill("Clear") { canvasViewRef?.clearRuler() }
                } else {
                    Text("Drag along any horizon or edge to measure & straighten", color = FzColors.TextMuted, fontSize = 11.sp)
                }
            }

            DrawingTool.MOVE -> {
                Text("Drag to move · Corners scale · Top knob rotates", color = FzColors.TextMuted, fontSize = 11.sp)
                IconButton(onClick = { canvasViewRef?.rotatePendingTransform(-15f) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.RotateLeft, "Rotate -15°", tint = FzColors.TextPrimary, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = { canvasViewRef?.rotatePendingTransform(15f) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.RotateRight, "Rotate +15°", tint = FzColors.TextPrimary, modifier = Modifier.size(17.dp))
                }
                OptionPill("-10%") { canvasViewRef?.scalePendingTransform(0.9f) }
                OptionPill("+10%") { canvasViewRef?.scalePendingTransform(1.1f) }
                if (viewModel.isTransformPending) {
                    OptionPill("Apply", selected = true, accent = FzColors.Success) { canvasViewRef?.commitInteractiveTransform() }
                    OptionPill("Cancel", accent = FzColors.Danger) { canvasViewRef?.cancelInteractiveTransform() }
                }
            }

            DrawingTool.FILL_BUCKET -> {
                CompactOptionSlider(
                    label = "Tolerance ${(viewModel.preferences.colorDropThreshold * 100f).roundToInt()}%",
                    value = viewModel.preferences.colorDropThreshold,
                    range = 0.02f..0.70f,
                    onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } }
                )
                Text("Tap region to flood-fill with Foreground color", color = FzColors.TextMuted, fontSize = 11.sp)
            }

            DrawingTool.GRADIENT -> {
                GradientKind.entries.forEach { kind ->
                    OptionPill(kind.label, selected = viewModel.gradientConfig.kind == kind) {
                        viewModel.gradientConfig = viewModel.gradientConfig.copy(kind = kind)
                    }
                }
                OptionPill(
                    label = if (viewModel.gradientConfig.toTransparent) "FG → Transparent" else "FG → BG",
                    selected = viewModel.gradientConfig.toTransparent
                ) {
                    viewModel.gradientConfig = viewModel.gradientConfig.copy(toTransparent = !viewModel.gradientConfig.toTransparent)
                }
            }

            DrawingTool.SHAPE -> {
                ShapeKind.entries.forEach { k ->
                    OptionPill(k.label, selected = viewModel.shapeConfig.kind == k) {
                        viewModel.shapeConfig = viewModel.shapeConfig.copy(kind = k)
                    }
                }
                if (viewModel.shapeConfig.kind == ShapeKind.POLYGON || viewModel.shapeConfig.kind == ShapeKind.STAR) {
                    CompactOptionSlider(
                        label = "Sides ${viewModel.shapeConfig.polygonSides}",
                        value = viewModel.shapeConfig.polygonSides.toFloat(),
                        range = 3f..12f,
                        onValueChange = { s -> viewModel.shapeConfig = viewModel.shapeConfig.copy(polygonSides = s.roundToInt().coerceIn(3, 12)) }
                    )
                }
                OptionPill("Fill", selected = viewModel.shapeConfig.fillEnabled) {
                    viewModel.shapeConfig = viewModel.shapeConfig.copy(fillEnabled = !viewModel.shapeConfig.fillEnabled)
                }
                OptionPill("Stroke", selected = viewModel.shapeConfig.strokeEnabled) {
                    viewModel.shapeConfig = viewModel.shapeConfig.copy(strokeEnabled = !viewModel.shapeConfig.strokeEnabled)
                }
                CompactOptionSlider(
                    label = "Stroke ${viewModel.shapeConfig.strokeWidth.roundToInt()}px",
                    value = viewModel.shapeConfig.strokeWidth,
                    range = 1f..48f,
                    onValueChange = { w -> viewModel.shapeConfig = viewModel.shapeConfig.copy(strokeWidth = w) }
                )
            }

            DrawingTool.TEXT -> {
                TextFontStyle.entries.forEach { fs ->
                    OptionPill(fs.label, selected = viewModel.textConfig.fontStyle == fs) {
                        viewModel.textConfig = viewModel.textConfig.copy(fontStyle = fs)
                    }
                }
                OptionPill("Bold", selected = viewModel.textConfig.bold) {
                    viewModel.textConfig = viewModel.textConfig.copy(bold = !viewModel.textConfig.bold)
                }
                OptionPill("Italic", selected = viewModel.textConfig.italic) {
                    viewModel.textConfig = viewModel.textConfig.copy(italic = !viewModel.textConfig.italic)
                }
                CompactOptionSlider(
                    label = "Size ${viewModel.textConfig.sizePx.roundToInt()}px",
                    value = viewModel.textConfig.sizePx,
                    range = 24f..260f,
                    onValueChange = { s -> viewModel.textConfig = viewModel.textConfig.copy(sizePx = s) }
                )
            }

            DrawingTool.CROP -> {
                listOf("Free" to null, "1:1" to 1f, "16:10" to 1.6f, "16:9" to (16f / 9f), "4:3" to (4f / 3f)).forEach { (lbl, r) ->
                    OptionPill(lbl, selected = canvasViewRef?.cropAspectRatio == r) {
                        canvasViewRef?.setCropAspectRatioPreset(r)
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(FzColors.Success)
                        .clickable { canvasViewRef?.getCurrentCropRect()?.let { viewModel.applyCrop(it) } }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Commit Crop", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(FzColors.PanelSurfaceElevated)
                        .clickable { viewModel.selectTool(DrawingTool.BRUSH) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Close, null, tint = FzColors.TextSecondary, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Cancel", color = FzColors.TextSecondary, fontSize = 11.sp)
                }
            }

            DrawingTool.HAND -> {
                Text("Drag canvas to pan", color = FzColors.TextMuted, fontSize = 11.sp)
                OptionPill("Fit Screen") { canvasViewRef?.resetRotationAndFit() }
                OptionPill("100%") { canvasViewRef?.zoomTo100Percent() }
            }

            DrawingTool.ROTATE_VIEW -> {
                Text("Drag around canvas to smoothly rotate view", color = FzColors.TextMuted, fontSize = 11.sp)
                OptionPill("Reset 0° / Fit") { canvasViewRef?.resetRotationAndFit() }
            }

            DrawingTool.ZOOM -> {
                OptionPill("Zoom In (+)", selected = !viewModel.zoomOutMode) { viewModel.zoomOutMode = false }
                OptionPill("Zoom Out (−)", selected = viewModel.zoomOutMode) { viewModel.zoomOutMode = true }
                OptionPill("100%") { canvasViewRef?.zoomTo100Percent() }
                OptionPill("Fit Screen") { canvasViewRef?.resetRotationAndFit() }
                Text("Drag left/right for Scrubby Zoom", color = FzColors.TextMuted, fontSize = 11.sp)
            }

            DrawingTool.EYEDROPPER -> {
                Text("Touch & drag anywhere on canvas to sample into Foreground color", color = FzColors.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MenuBarButton(label: String, active: Boolean = false, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) FzColors.ToolActiveBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = when {
                accent -> FzColors.AccentSky
                active -> Color.White
                else -> FzColors.TextPrimary
            },
            fontSize = 12.sp,
            fontWeight = if (accent || active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun PsMenuItem(label: String, shortcut: String = "", onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = FzColors.TextPrimary, fontSize = 12.sp)
                if (shortcut.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(shortcut, color = FzColors.TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        },
        onClick = onClick
    )
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean = false,
    accent: Color = FzColors.AccentSky,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) accent.copy(alpha = 0.26f) else FzColors.PanelSurfaceElevated)
            .border(1.dp, if (selected) accent else FzColors.PanelBorder, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else FzColors.TextPrimary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactOptionSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = FzColors.TextSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Spacer(modifier = Modifier.width(4.dp))
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FzColors.AccentSky,
                activeTrackColor = FzColors.AccentSky,
                inactiveTrackColor = FzColors.MenuBarBg
            ),
            modifier = Modifier.width(102.dp)
        )
    }
}
