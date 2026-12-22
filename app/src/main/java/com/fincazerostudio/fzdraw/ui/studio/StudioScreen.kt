package com.fincazerostudio.fzdraw.ui.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PanoramaFishEye
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewSidebar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fincazerostudio.fzdraw.engine.ExportImageFormat
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.GradientKind
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.ShapeKind
import com.fincazerostudio.fzdraw.model.TextFontStyle
import com.fincazerostudio.fzdraw.ui.canvas.DrawingCanvasView
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

/**
 * Full Photoshop / PhotoCraft Tablet Workstation UI tailored for the 11" 2.5K Lenovo Idea Tab:
 * - Slim Top Menu Bar (File, Edit, Image, Guides, Preferences, Undo/Redo, Inspector toggle)
 * - Contextual Tool Options Bar (dynamically updates per active tool)
 * - Left Vertical Tool Dock (14 Photoshop tools + FG/BG Color Swatches + ColorDrop drag)
 * - Center 90Hz Hardware-Accelerated Canvas
 * - Collapsible Docked Right Inspector Panel (Layers/Masks/fx, Adjustments, Color, Brushes, History)
 */
@Composable
fun StudioScreen(viewModel: StudioViewModel) {
    var canvasViewRef by remember { mutableStateOf<DrawingCanvasView?>(null) }
    var canvasRootOffset by remember { mutableStateOf(Offset.Zero) }

    // Menus & Dialogs
    var openFileMenu by remember { mutableStateOf(false) }
    var openEditMenu by remember { mutableStateOf(false) }
    var openImageMenu by remember { mutableStateOf(false) }
    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textInputValue by remember { mutableStateOf("") }

    // ColorDrop drag from FG swatch
    var colorDropActive by remember { mutableStateOf(false) }
    var colorDropRootPos by remember { mutableStateOf(Offset.Zero) }
    var fgSwatchOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    // Zero-permission Android document pickers for Photo & PSD import
    val openPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openPhotoAsNewDocument(uri)
    }
    val placePhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.placePhotoAsNewLayer(uri)
    }
    val openPsdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importPsdDocument(uri)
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
            // 1. Slim Photoshop / PhotoCraft Top Menu Bar + Contextual Tool Options Bar
            if (!viewModel.isFullscreen) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(Color(0xFF141519))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Left Menu Items
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        MenuBarButton("Gallery", accent = true) { viewModel.returnToGallery() }

                        // File Menu
                        Box {
                            MenuBarButton("File") { openFileMenu = true }
                            DropdownMenu(
                                expanded = openFileMenu,
                                onDismissRequest = { openFileMenu = false },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                StudioMenuItem("Open Photo as New Canvas...") {
                                    openFileMenu = false
                                    openPhotoLauncher.launch(arrayOf("image/*"))
                                }
                                StudioMenuItem("Place Photo as New Layer...") {
                                    openFileMenu = false
                                    placePhotoLauncher.launch(arrayOf("image/*"))
                                }
                                StudioMenuItem("Open Layered .PSD...") {
                                    openFileMenu = false
                                    openPsdLauncher.launch(arrayOf("*/*"))
                                }
                                HorizontalDivider(color = FzColors.Hairline)
                                StudioMenuItem("Export PNG (Pictures/FZ Draw)") {
                                    openFileMenu = false
                                    viewModel.exportImage(ExportImageFormat.PNG)
                                }
                                StudioMenuItem("Export Transparent PNG") {
                                    openFileMenu = false
                                    viewModel.exportImage(ExportImageFormat.PNG_TRANSPARENT)
                                }
                                StudioMenuItem("Export JPG") {
                                    openFileMenu = false
                                    viewModel.exportImage(ExportImageFormat.JPG)
                                }
                                StudioMenuItem("Export WebP") {
                                    openFileMenu = false
                                    viewModel.exportImage(ExportImageFormat.WEBP)
                                }
                                StudioMenuItem("Export Layered .PSD (Downloads/FZ Draw)") {
                                    openFileMenu = false
                                    viewModel.exportPsd()
                                }
                            }
                        }

                        // Edit Menu
                        Box {
                            MenuBarButton("Edit") { openEditMenu = true }
                            DropdownMenu(
                                expanded = openEditMenu,
                                onDismissRequest = { openEditMenu = false },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                StudioMenuItem("Undo") { openEditMenu = false; viewModel.undo() }
                                StudioMenuItem("Redo") { openEditMenu = false; viewModel.redo() }
                                HorizontalDivider(color = FzColors.Hairline)
                                StudioMenuItem("Layer via Copy (Duplicate Selection)") {
                                    openEditMenu = false
                                    viewModel.duplicateSelectionToNewLayer()
                                }
                                StudioMenuItem("Fill Selection / Layer") {
                                    openEditMenu = false
                                    viewModel.fillSelectionOrLayer()
                                }
                                StudioMenuItem("Clear Selection / Layer") {
                                    openEditMenu = false
                                    viewModel.clearSelectionOrLayer()
                                }
                                HorizontalDivider(color = FzColors.Hairline)
                                StudioMenuItem("Select All") {
                                    openEditMenu = false
                                    viewModel.selectAll()
                                    canvasViewRef?.ensureAntsTicker()
                                }
                                StudioMenuItem("Invert Selection") {
                                    openEditMenu = false
                                    viewModel.invertSelection()
                                    canvasViewRef?.ensureAntsTicker()
                                }
                                StudioMenuItem("Deselect") {
                                    openEditMenu = false
                                    viewModel.deselect()
                                }
                            }
                        }

                        // Image Menu
                        Box {
                            MenuBarButton("Image") { openImageMenu = true }
                            DropdownMenu(
                                expanded = openImageMenu,
                                onDismissRequest = { openImageMenu = false },
                                modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                            ) {
                                StudioMenuItem("Flip Canvas Horizontal") { openImageMenu = false; viewModel.flipCanvas(true) }
                                StudioMenuItem("Flip Canvas Vertical") { openImageMenu = false; viewModel.flipCanvas(false) }
                                StudioMenuItem("Rotate Canvas 90° CW") { openImageMenu = false; viewModel.rotateCanvas90(true) }
                                StudioMenuItem("Rotate Canvas 90° CCW") { openImageMenu = false; viewModel.rotateCanvas90(false) }
                                HorizontalDivider(color = FzColors.Hairline)
                                StudioMenuItem("Fit Canvas to Screen") { openImageMenu = false; canvasViewRef?.resetRotationAndFit() }
                                StudioMenuItem("Zoom 100%") { openImageMenu = false; canvasViewRef?.zoomTo100Percent() }
                                StudioMenuItem("Fullscreen (4-Finger Tap)") { openImageMenu = false; viewModel.toggleFullscreen() }
                            }
                        }

                        MenuBarButton(
                            label = if (viewModel.guideMode == DrawingGuideMode.NONE) "Guides" else "Guides ●",
                            accent = viewModel.guideMode != DrawingGuideMode.NONE
                        ) { viewModel.togglePopover(ActivePopover.GUIDES) }

                        MenuBarButton("Prefs") { viewModel.togglePopover(ActivePopover.ACTIONS) }
                    }

                    // Center Document Badge
                    val doc = viewModel.document
                    if (doc != null) {
                        val activeLayer = viewModel.layerStates.getOrNull(viewModel.activeLayerIndex)
                        val maskTag = if (activeLayer?.editingMask == true) " · MASK" else ""
                        Text(
                            text = "${viewModel.documentTitle} (${doc.width}×${doc.height}$maskTag)",
                            color = if (activeLayer?.editingMask == true) FzColors.AccentAmber else FzColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(horizontal = 8.dp)
                        )
                    }

                    // Right quick controls: Palm Rejection, Undo, Redo, Right Panel Toggle
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val next = !viewModel.preferences.stylusOnlyDrawing
                                viewModel.updatePreferences { it.copy(stylusOnlyDrawing = next) }
                                viewModel.showHud(if (next) "Stylus-Only Palm Rejection ON" else "Touch + Stylus Drawing ON")
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (viewModel.preferences.stylusOnlyDrawing) Icons.Rounded.Create else Icons.Rounded.TouchApp,
                                contentDescription = "Palm Rejection",
                                tint = if (viewModel.preferences.stylusOnlyDrawing) FzColors.Success else FzColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.undo() },
                            enabled = viewModel.canUndo,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo",
                                tint = if (viewModel.canUndo) FzColors.TextPrimary else FzColors.TextMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.redo() },
                            enabled = viewModel.canRedo,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Redo",
                                tint = if (viewModel.canRedo) FzColors.TextPrimary else FzColors.TextMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.isRightInspectorOpen = !viewModel.isRightInspectorOpen },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ViewSidebar,
                                contentDescription = "Toggle Inspector Panel",
                                tint = if (viewModel.isRightInspectorOpen) FzColors.AccentSky else FzColors.TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = FzColors.Hairline)

                // 2. Contextual Tool Options Bar (Photoshop / PhotoCraft signature!)
                ToolOptionsBar(
                    viewModel = viewModel,
                    canvasViewRef = canvasViewRef
                )
                HorizontalDivider(color = FzColors.Hairline)
            }

            // 3. Main Workstation Row: Left Tool Dock | Center 90Hz Canvas | Docked Right Inspector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (!viewModel.isFullscreen && !isLeftHanded) {
                    LeftToolDock(
                        viewModel = viewModel,
                        onFgOriginChanged = { fgSwatchOriginInRoot = it },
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
                        }
                    )
                }

                // Center Canvas Container
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .onGloballyPositioned { coords ->
                                canvasRootOffset = coords.positionInRoot()
                            },
                        factory = { ctx ->
                            DrawingCanvasView(ctx).apply {
                                brushEngine = viewModel.brushEngine
                                selectionManager = viewModel.selectionManager
                                document = viewModel.document
                                onDocumentMutated = { viewModel.onDocumentMutated() }
                                onSelectionChanged = { viewModel.notifySelectionChanged() }
                                onTransformStateChanged = { viewModel.isTransformPending = it }
                                onCanvasInteractionStarted = { viewModel.dismissPopover() }
                                onTwoFingerUndo = { viewModel.undo() }
                                onThreeFingerRedo = { viewModel.redo() }
                                onFourFingerFullscreen = { viewModel.toggleFullscreen() }
                                onColorSampled = { sampled ->
                                    viewModel.setColor(sampled)
                                    viewModel.showHud("Picked Color")
                                }
                                onTextPlacementRequested = { cx, cy ->
                                    textInputValue = ""
                                    pendingTextPos = cx to cy
                                }
                                onHudMessage = { msg -> viewModel.showHud(msg) }
                                canvasViewRef = this
                            }
                        },
                        update = { view ->
                            val _rev = revision
                            if (view.document !== viewModel.document) {
                                view.document = viewModel.document
                            }
                            view.activeTool = viewModel.activeTool
                            view.selectionCombineMode = viewModel.selectionCombineMode
                            view.brushConfig = activeConfig
                            view.shapeConfig = viewModel.shapeConfig
                            view.gradientConfig = viewModel.gradientConfig
                            view.activeColor = viewModel.activeColor
                            view.secondaryColor = viewModel.secondaryColor
                            view.guideMode = viewModel.guideMode
                            view.preferences = viewModel.preferences
                            view.invalidate()
                        }
                    )

                    // Floating Guides / Preferences Popovers
                    if (!viewModel.isFullscreen && viewModel.activePopover != ActivePopover.NONE) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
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

                    // Floating HUD Pill
                    androidx.compose.animation.AnimatedVisibility(
                        visible = viewModel.hudMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    ) {
                        viewModel.hudMessage?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(FzColors.PanelSurface)
                                    .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(msg, color = FzColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    // Exit Fullscreen Button
                    if (viewModel.isFullscreen) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(14.dp)
                                .clip(CircleShape)
                                .background(FzColors.PanelSurface.copy(alpha = 0.78f))
                                .border(1.dp, FzColors.PanelBorder, CircleShape)
                                .clickable { viewModel.toggleFullscreen() }
                                .padding(10.dp)
                        ) {
                            Icon(Icons.Rounded.FullscreenExit, "Exit Fullscreen", tint = FzColors.TextPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // Docked Right Inspector Panel
                if (!viewModel.isFullscreen && viewModel.isRightInspectorOpen) {
                    RightInspectorPanel(viewModel = viewModel)
                }

                // Left-handed mode puts the vertical Tool Dock on the far right edge
                if (!viewModel.isFullscreen && isLeftHanded) {
                    LeftToolDock(
                        viewModel = viewModel,
                        onFgOriginChanged = { fgSwatchOriginInRoot = it },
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
                        }
                    )
                }
            }
        }

        // Floating ColorDrop droplet while dragging FG swatch onto canvas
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

    // Type / Text Layer Dialog
    val textCoords = pendingTextPos
    if (textCoords != null) {
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Add Text Layer", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = textInputValue,
                        onValueChange = { textInputValue = it },
                        label = { Text("Enter text") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "${viewModel.textConfig.fontStyle.label} · ${viewModel.textConfig.sizePx.roundToInt()} px",
                        color = FzColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addTextAt(textInputValue, textCoords.first, textCoords.second)
                        pendingTextPos = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color(0xFF0A141A))
                ) { Text("Place Text", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun LeftToolDock(
    viewModel: StudioViewModel,
    onFgOriginChanged: (Offset) -> Unit,
    onColorDropStart: (Offset) -> Unit,
    onColorDropDrag: (Offset) -> Unit,
    onColorDropEnd: () -> Unit
) {
    val tools: List<Pair<DrawingTool, ImageVector>> = listOf(
        DrawingTool.MOVE to Icons.Rounded.OpenWith,
        DrawingTool.MARQUEE_RECT to Icons.Rounded.CropFree,
        DrawingTool.MARQUEE_ELLIPSE to Icons.Rounded.PanoramaFishEye,
        DrawingTool.LASSO to Icons.Rounded.Gesture,
        DrawingTool.MAGIC_WAND to Icons.Rounded.AutoAwesome,
        DrawingTool.CROP to Icons.Rounded.Crop,
        DrawingTool.BRUSH to Icons.Rounded.Brush,
        DrawingTool.ERASER to Icons.Rounded.CleaningServices,
        DrawingTool.SMUDGE to Icons.Rounded.Tune,
        DrawingTool.FILL_BUCKET to Icons.Rounded.FormatColorFill,
        DrawingTool.GRADIENT to Icons.Rounded.Gradient,
        DrawingTool.SHAPE to Icons.Rounded.Category,
        DrawingTool.TEXT to Icons.Rounded.Title,
        DrawingTool.EYEDROPPER to Icons.Rounded.Colorize
    )

    var fgCenterInRoot by remember { mutableStateOf(Offset.Zero) }

    Column(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .background(Color(0xFF16171C))
            .border(width = 1.dp, color = FzColors.Hairline)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tools.forEach { (tool, icon) ->
                val active = viewModel.activeTool == tool
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) FzColors.AccentSky.copy(alpha = 0.22f) else Color.Transparent)
                        .border(
                            width = if (active) 1.dp else 0.dp,
                            color = if (active) FzColors.AccentSky else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { viewModel.selectTool(tool) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tool.label,
                        tint = if (active) FzColors.AccentSky else FzColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = FzColors.Hairline, modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp))

        // Classic Photoshop Overlapping FG / BG Color Swatches
        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center
        ) {
            // Background color square (bottom-right)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(viewModel.secondaryColor))
                    .border(1.5.dp, FzColors.PanelBorder, RoundedCornerShape(6.dp))
                    .clickable { viewModel.swapFgBgColors() }
            )
            // Foreground color square (top-left) — tap opens Color tab; DRAG onto canvas for ColorDrop fill!
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(28.dp)
                    .onGloballyPositioned { coords ->
                        val p = coords.positionInRoot()
                        fgCenterInRoot = Offset(p.x + coords.size.width * 0.5f, p.y + coords.size.height * 0.5f)
                        onFgOriginChanged(fgCenterInRoot)
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(viewModel.activeColor))
                    .border(2.dp, Color.White, RoundedCornerShape(6.dp))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            viewModel.isRightInspectorOpen = true
                            viewModel.inspectorTab = InspectorTab.COLOR
                        }
                    }
                    .pointerInput(viewModel.activeColor) {
                        detectDragGestures(
                            onDragStart = { start ->
                                onColorDropStart(
                                    Offset(
                                        fgCenterInRoot.x - size.width * 0.5f + start.x,
                                        fgCenterInRoot.y - size.height * 0.5f + start.y
                                    )
                                )
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                onColorDropDrag(drag)
                            },
                            onDragEnd = { onColorDropEnd() },
                            onDragCancel = { onColorDropEnd() }
                        )
                    }
            )
        }

        // Swap FG/BG & Reset B/W mini row
        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.SwapHoriz,
                contentDescription = "Swap FG/BG",
                tint = FzColors.TextSecondary,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { viewModel.swapFgBgColors() }
            )
            Text(
                text = "D",
                color = FzColors.TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(FzColors.PanelSurfaceElevated)
                    .clickable { viewModel.resetDefaultBwColors() }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun ToolOptionsBar(
    viewModel: StudioViewModel,
    canvasViewRef: DrawingCanvasView?
) {
    val activeConfig = viewModel.currentToolBrushConfig

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .background(Color(0xFF1A1B21))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Active Tool pill
        Text(
            text = viewModel.activeTool.label,
            color = FzColors.AccentSky,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(FzColors.AccentSky.copy(alpha = 0.14f))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )

        when (viewModel.activeTool) {
            DrawingTool.BRUSH, DrawingTool.ERASER, DrawingTool.SMUDGE -> {
                OptionPill(activeConfig.preset.name) {
                    viewModel.isRightInspectorOpen = true
                    viewModel.inspectorTab = InspectorTab.BRUSHES
                }
                CompactOptionSlider(
                    label = "Size ${activeConfig.size.roundToInt()}px",
                    value = activeConfig.size,
                    range = activeConfig.preset.minSize..activeConfig.preset.maxSize,
                    onValueChange = { viewModel.updateBrushSize(it) }
                )
                CompactOptionSlider(
                    label = "Opacity ${(activeConfig.opacity * 100f).roundToInt()}%",
                    value = activeConfig.opacity,
                    range = 0.02f..1f,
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

            DrawingTool.MARQUEE_RECT, DrawingTool.MARQUEE_ELLIPSE, DrawingTool.LASSO, DrawingTool.MAGIC_WAND -> {
                SelectionCombineMode.entries.forEach { m ->
                    OptionPill(m.label, selected = viewModel.selectionCombineMode == m) {
                        viewModel.selectionCombineMode = m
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
                    OptionPill("Invert") {
                        viewModel.invertSelection()
                        canvasViewRef?.ensureAntsTicker()
                    }
                    OptionPill("Copy Layer") { viewModel.duplicateSelectionToNewLayer() }
                    OptionPill("Mask") { viewModel.addLayerMask() }
                    OptionPill("Clear") { viewModel.clearSelectionOrLayer() }
                    OptionPill("Deselect", accent = FzColors.AccentAmber) { viewModel.deselect() }
                }
            }

            DrawingTool.MOVE -> {
                Text("Drag layer · Pull corners to scale · Top knob to rotate", color = FzColors.TextMuted, fontSize = 11.sp)
                IconButton(onClick = { canvasViewRef?.rotatePendingTransform(-15f) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.RotateLeft, "Rotate -15°", tint = FzColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { canvasViewRef?.rotatePendingTransform(15f) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.RotateRight, "Rotate +15°", tint = FzColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
                OptionPill("-10%") { canvasViewRef?.scalePendingTransform(0.9f) }
                OptionPill("+10%") { canvasViewRef?.scalePendingTransform(1.1f) }
                if (viewModel.isTransformPending) {
                    OptionPill("Apply", selected = true, accent = FzColors.Success) {
                        canvasViewRef?.commitInteractiveTransform()
                    }
                    OptionPill("Cancel", accent = FzColors.Danger) {
                        canvasViewRef?.cancelInteractiveTransform()
                    }
                }
            }

            DrawingTool.FILL_BUCKET -> {
                CompactOptionSlider(
                    label = "Tolerance ${(viewModel.preferences.colorDropThreshold * 100f).roundToInt()}%",
                    value = viewModel.preferences.colorDropThreshold,
                    range = 0.02f..0.70f,
                    onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } }
                )
                Text("Tap any region to flood-fill", color = FzColors.TextMuted, fontSize = 11.sp)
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
                Text("Drag on canvas to apply gradient", color = FzColors.TextMuted, fontSize = 11.sp)
            }

            DrawingTool.SHAPE -> {
                ShapeKind.entries.forEach { k ->
                    OptionPill(k.label, selected = viewModel.shapeConfig.kind == k) {
                        viewModel.shapeConfig = viewModel.shapeConfig.copy(kind = k)
                    }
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
                Text("Tap canvas to place text", color = FzColors.TextMuted, fontSize = 11.sp)
            }

            DrawingTool.CROP -> {
                val ratios: List<Pair<String, Float?>> = listOf(
                    "Free" to null,
                    "1:1" to 1f,
                    "16:10" to 1.6f,
                    "16:9" to (16f / 9f),
                    "4:3" to (4f / 3f)
                )
                ratios.forEach { (lbl, r) ->
                    OptionPill(lbl, selected = canvasViewRef?.cropAspectRatio == r) {
                        canvasViewRef?.setCropAspectRatioPreset(r)
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(FzColors.Success)
                        .clickable {
                            canvasViewRef?.getCurrentCropRect()?.let { viewModel.applyCrop(it) }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Check, null, tint = Color(0xFF0A141A), modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Apply Crop", color = Color(0xFF0A141A), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(FzColors.PanelSurfaceElevated)
                        .clickable { viewModel.selectTool(DrawingTool.BRUSH) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Close, null, tint = FzColors.TextSecondary, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("Cancel", color = FzColors.TextSecondary, fontSize = 11.sp)
                }
            }

            DrawingTool.EYEDROPPER -> {
                Text("Touch & drag anywhere on canvas to sample into Foreground color", color = FzColors.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MenuBarButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (accent) FzColors.AccentSky else FzColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun StudioMenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = FzColors.TextPrimary, fontSize = 13.sp) },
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
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else FzColors.PanelSurfaceElevated)
            .border(1.dp, if (selected) accent else FzColors.Hairline, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accent else FzColors.TextPrimary,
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
                inactiveTrackColor = FzColors.Hairline
            ),
            modifier = Modifier.width(108.dp)
        )
    }
}
