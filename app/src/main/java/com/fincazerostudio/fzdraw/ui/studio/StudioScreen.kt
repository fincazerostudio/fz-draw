package com.fincazerostudio.fzdraw.ui.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Create
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.ui.canvas.DrawingCanvasView
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

@Composable
fun StudioScreen(
    viewModel: StudioViewModel
) {
    var canvasViewRef by remember { mutableStateOf<DrawingCanvasView?>(null) }
    var canvasRootOffset by remember { mutableStateOf(Offset.Zero) }

    // Live dragging feedback for Size/Opacity sliders & ColorDrop
    var isAdjustingSize by remember { mutableStateOf(false) }
    var isAdjustingOpacity by remember { mutableStateOf(false) }
    var colorDropActive by remember { mutableStateOf(false) }
    var colorDropRootPos by remember { mutableStateOf(Offset.Zero) }
    var colorDotOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    val revision = viewModel.canvasRevision
    val activeConfig = viewModel.currentToolBrushConfig
    val isLeftHanded = viewModel.preferences.handedness == Handedness.LEFT_HANDED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FzColors.CanvasBackdrop)
    ) {
        // 1. Hardware-accelerated 90Hz Drawing Surface
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    canvasRootOffset = coords.positionInRoot()
                },
            factory = { ctx ->
                DrawingCanvasView(ctx).apply {
                    brushEngine = viewModel.brushEngine
                    document = viewModel.document
                    onStrokeCommitted = { viewModel.onStrokeCommitted() }
                    onCanvasInteractionStarted = { viewModel.dismissPopover() }
                    onTwoFingerUndo = { viewModel.undo() }
                    onThreeFingerRedo = { viewModel.redo() }
                    onFourFingerFullscreen = { viewModel.toggleFullscreen() }
                    onColorSampled = { sampled ->
                        viewModel.setColor(sampled)
                        viewModel.showHud("Picked Color")
                    }
                    onHudMessage = { msg -> viewModel.showHud(msg) }
                    canvasViewRef = this
                }
            },
            update = { view ->
                // Trigger redraw whenever document or tool parameters change
                val _rev = revision
                if (view.document !== viewModel.document) {
                    view.document = viewModel.document
                }
                view.activeTool = viewModel.activeTool
                view.brushConfig = activeConfig
                view.activeColor = viewModel.activeColor
                view.guideMode = viewModel.guideMode
                view.preferences = viewModel.preferences
                view.invalidate()
            }
        )

        // 2. Top Studio Bar (Procreate layout)
        AnimatedVisibility(
            visible = !viewModel.isFullscreen,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left cluster: Gallery, Actions, Guides, Palm Rejection toggle
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(FzColors.PanelSurface)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.returnToGallery() }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Gallery",
                            color = FzColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    TopToolIcon(
                        icon = Icons.Rounded.Tune,
                        label = "Actions",
                        active = viewModel.activePopover == ActivePopover.ACTIONS,
                        onClick = { viewModel.togglePopover(ActivePopover.ACTIONS) }
                    )

                    TopToolIcon(
                        icon = Icons.Rounded.GridOn,
                        label = "Guides",
                        active = viewModel.activePopover == ActivePopover.GUIDES ||
                            viewModel.guideMode != DrawingGuideMode.NONE,
                        accent = if (viewModel.guideMode != DrawingGuideMode.NONE) FzColors.AccentAmber else FzColors.AccentSky,
                        onClick = { viewModel.togglePopover(ActivePopover.GUIDES) }
                    )

                    // Quick Stylus-Only Palm Rejection indicator/toggle
                    TopToolIcon(
                        icon = if (viewModel.preferences.stylusOnlyDrawing) Icons.Rounded.Create else Icons.Rounded.TouchApp,
                        label = "Palm Rejection",
                        active = viewModel.preferences.stylusOnlyDrawing,
                        accent = FzColors.Success,
                        onClick = {
                            val next = !viewModel.preferences.stylusOnlyDrawing
                            viewModel.updatePreferences { it.copy(stylusOnlyDrawing = next) }
                            viewModel.showHud(
                                if (next) "Stylus-Only Palm Rejection ON"
                                else "Touch + Stylus Drawing ON"
                            )
                        }
                    )
                }

                // Right cluster: Brush, Smudge, Eraser, Layers, Draggable Color Circle (ColorDrop!)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(FzColors.PanelSurface)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TopToolIcon(
                        icon = Icons.Rounded.Brush,
                        label = "Brush",
                        active = viewModel.activeTool == DrawingTool.BRUSH,
                        onClick = { viewModel.selectTool(DrawingTool.BRUSH) }
                    )
                    TopToolIcon(
                        icon = Icons.Rounded.Gesture,
                        label = "Smudge",
                        active = viewModel.activeTool == DrawingTool.SMUDGE,
                        onClick = {
                            if (viewModel.activeTool == DrawingTool.SMUDGE) {
                                viewModel.togglePopover(ActivePopover.BRUSHES)
                            } else {
                                viewModel.selectTool(DrawingTool.SMUDGE)
                            }
                        }
                    )
                    TopToolIcon(
                        icon = Icons.Rounded.CleaningServices,
                        label = "Eraser",
                        active = viewModel.activeTool == DrawingTool.ERASER,
                        onClick = {
                            if (viewModel.activeTool == DrawingTool.ERASER) {
                                viewModel.togglePopover(ActivePopover.BRUSHES)
                            } else {
                                viewModel.selectTool(DrawingTool.ERASER)
                            }
                        }
                    )

                    // Layers icon with subtle count badge
                    Box(contentAlignment = Alignment.TopEnd) {
                        TopToolIcon(
                            icon = Icons.Rounded.Layers,
                            label = "Layers",
                            active = viewModel.activePopover == ActivePopover.LAYERS,
                            onClick = { viewModel.togglePopover(ActivePopover.LAYERS) }
                        )
                        if (viewModel.layerStates.size > 1) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp, end = 2.dp)
                                    .clip(CircleShape)
                                    .background(FzColors.AccentSky)
                                    .padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = "${viewModel.layerStates.size}",
                                    color = Color(0xFF0A141A),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    // Procreate Color Circle — tap for Color Studio, DRAG onto canvas for ColorDrop fill!
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                colorDotOriginInRoot = Offset(
                                    pos.x + coords.size.width * 0.5f,
                                    pos.y + coords.size.height * 0.5f
                                )
                            }
                            .clip(CircleShape)
                            .background(Color(viewModel.activeColor))
                            .border(
                                width = if (viewModel.activePopover == ActivePopover.COLOR) 2.5.dp else 2.dp,
                                color = if (viewModel.activePopover == ActivePopover.COLOR) FzColors.AccentSky else Color.White,
                                shape = CircleShape
                            )
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    viewModel.togglePopover(ActivePopover.COLOR)
                                }
                            }
                            .pointerInput(viewModel.activeColor) {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        viewModel.dismissPopover()
                                        colorDropActive = true
                                        colorDropRootPos = Offset(
                                            colorDotOriginInRoot.x - size.width * 0.5f + startOffset.x,
                                            colorDotOriginInRoot.y - size.height * 0.5f + startOffset.y
                                        )
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        colorDropRootPos += dragAmount
                                    },
                                    onDragEnd = {
                                        colorDropActive = false
                                        val localX = colorDropRootPos.x - canvasRootOffset.x
                                        val localY = colorDropRootPos.y - canvasRootOffset.y
                                        canvasViewRef?.performColorDropAtScreenPos(
                                            localX,
                                            localY,
                                            viewModel.activeColor
                                        )
                                    },
                                    onDragCancel = { colorDropActive = false }
                                )
                            }
                    )
                }
            }
        }

        // 3. Procreate Side Rail (Vertical Size Slider, Eyedropper, Vertical Opacity Slider, Undo/Redo)
        AnimatedVisibility(
            visible = !viewModel.isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isLeftHanded) Alignment.CenterEnd else Alignment.CenterStart)
                .safeDrawingPadding()
                .padding(horizontal = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(FzColors.PanelSurface)
                    .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Vertical Brush Size Slider
                VerticalStudioSlider(
                    valueFraction = ((activeConfig.size - activeConfig.preset.minSize) /
                        (activeConfig.preset.maxSize - activeConfig.preset.minSize).coerceAtLeast(1f))
                        .coerceIn(0f, 1f),
                    label = "${activeConfig.size.roundToInt()}",
                    accentColor = FzColors.AccentSky,
                    onValueFractionChange = { frac ->
                        val p = activeConfig.preset
                        viewModel.updateBrushSize(p.minSize + frac * (p.maxSize - p.minSize))
                    },
                    onDragStateChange = { isAdjustingSize = it }
                )

                // Eyedropper quick button
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (viewModel.activeTool == DrawingTool.EYEDROPPER) FzColors.AccentAmber.copy(alpha = 0.25f)
                            else FzColors.PanelSurfaceElevated
                        )
                        .border(
                            1.dp,
                            if (viewModel.activeTool == DrawingTool.EYEDROPPER) FzColors.AccentAmber else FzColors.Hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            val next = if (viewModel.activeTool == DrawingTool.EYEDROPPER) DrawingTool.BRUSH else DrawingTool.EYEDROPPER
                            viewModel.selectTool(next)
                            if (next == DrawingTool.EYEDROPPER) viewModel.showHud("Tap & drag to pick color")
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Colorize,
                        contentDescription = "Eyedropper",
                        tint = if (viewModel.activeTool == DrawingTool.EYEDROPPER) FzColors.AccentAmber else FzColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Vertical Brush Opacity Slider
                VerticalStudioSlider(
                    valueFraction = activeConfig.opacity.coerceIn(0f, 1f),
                    label = "${(activeConfig.opacity * 100f).roundToInt()}%",
                    accentColor = FzColors.AccentAmber,
                    onValueFractionChange = { frac ->
                        viewModel.updateBrushOpacity(frac.coerceIn(0.02f, 1f))
                    },
                    onDragStateChange = { isAdjustingOpacity = it }
                )

                Spacer(modifier = Modifier.height(2.dp))

                // Quick Undo / Redo Buttons
                SideRailIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    description = "Undo",
                    enabled = viewModel.canUndo,
                    onClick = { viewModel.undo() }
                )
                SideRailIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    description = "Redo",
                    enabled = viewModel.canRedo,
                    onClick = { viewModel.redo() }
                )
            }
        }

        // 4. Anchored Studio Popovers (Brush Library, Layers, Color Studio, Actions, Guides)
        if (!viewModel.isFullscreen && viewModel.activePopover != ActivePopover.NONE) {
            val alignment = when (viewModel.activePopover) {
                ActivePopover.ACTIONS, ActivePopover.GUIDES -> Alignment.TopStart
                else -> Alignment.TopEnd
            }
            Box(
                modifier = Modifier
                    .align(alignment)
                    .safeDrawingPadding()
                    .padding(top = 66.dp, start = 14.dp, end = 14.dp)
            ) {
                when (viewModel.activePopover) {
                    ActivePopover.BRUSHES -> BrushLibraryPopover(viewModel)
                    ActivePopover.LAYERS -> LayersPopover(viewModel)
                    ActivePopover.COLOR -> ColorStudioPopover(viewModel)
                    ActivePopover.ACTIONS -> ActionsPopover(
                        viewModel = viewModel,
                        onFitToScreen = { canvasViewRef?.resetRotationAndFit() }
                    )
                    ActivePopover.GUIDES -> GuidesPopover(viewModel)
                    ActivePopover.NONE -> Unit
                }
            }
        }

        // 5. Center Live Brush Size / Opacity Preview Ring while dragging side sliders
        if (isAdjustingSize || isAdjustingOpacity) {
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                val scale = canvasViewRef?.getCurrentScale() ?: 1f
                val previewRadiusPx = (activeConfig.size * 0.5f * scale).coerceIn(8f, 240f)
                Canvas(modifier = Modifier.size(260.dp)) {
                    drawCircle(
                        color = Color(viewModel.activeColor).copy(alpha = activeConfig.opacity * 0.55f),
                        radius = previewRadiusPx
                    )
                    drawCircle(
                        color = Color.White,
                        radius = previewRadiusPx,
                        style = Stroke(width = 2.5f)
                    )
                }
                Box(
                    modifier = Modifier
                        .offset(y = 110.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(FzColors.PanelSurface)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isAdjustingSize) {
                            "${activeConfig.preset.name} · ${activeConfig.size.roundToInt()} px"
                        } else {
                            "Opacity · ${(activeConfig.opacity * 100f).roundToInt()}%"
                        },
                        color = FzColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 6. Floating ColorDrop Droplet while dragging Color Circle onto Canvas
        if (colorDropActive) {
            val localPos = colorDropRootPos - canvasRootOffset
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (localPos.x - 28.dp.toPx()).roundToInt(),
                            (localPos.y - 28.dp.toPx()).roundToInt()
                        )
                    }
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(viewModel.activeColor))
                    .border(3.dp, Color.White, CircleShape)
            )
        }

        // 7. Subtle Floating HUD Pill (Undo / QuickShape / ColorDrop / Export)
        AnimatedVisibility(
            visible = viewModel.hudMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(top = 68.dp)
        ) {
            viewModel.hudMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(FzColors.PanelSurface)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = msg,
                        color = FzColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 8. Exit Fullscreen Pill
        if (viewModel.isFullscreen) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(14.dp)
                    .clip(CircleShape)
                    .background(FzColors.PanelSurface.copy(alpha = 0.75f))
                    .border(1.dp, FzColors.PanelBorder, CircleShape)
                    .clickable { viewModel.toggleFullscreen() }
                    .padding(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FullscreenExit,
                    contentDescription = "Exit Fullscreen",
                    tint = FzColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TopToolIcon(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color = FzColors.AccentSky,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) accent else FzColors.TextPrimary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SideRailIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(FzColors.PanelSurfaceElevated)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) FzColors.TextPrimary else FzColors.TextMuted.copy(alpha = 0.35f),
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun VerticalStudioSlider(
    valueFraction: Float,
    label: String,
    accentColor: Color,
    onValueFractionChange: (Float) -> Unit,
    onDragStateChange: (Boolean) -> Unit
) {
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var currentFrac by remember { mutableFloatStateOf(valueFraction) }
    currentFrac = valueFraction

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = FzColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(118.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(FzColors.CanvasBackdrop)
                .border(1.dp, FzColors.Hairline, RoundedCornerShape(12.dp))
                .onGloballyPositioned { coords ->
                    trackHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val frac = (1f - offset.y / trackHeightPx).coerceIn(0f, 1f)
                        onValueFractionChange(frac)
                    }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            onDragStateChange(true)
                            val frac = (1f - offset.y / trackHeightPx).coerceIn(0f, 1f)
                            onValueFractionChange(frac)
                        },
                        onDragEnd = { onDragStateChange(false) },
                        onDragCancel = { onDragStateChange(false) },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val frac = (1f - change.position.y / trackHeightPx).coerceIn(0f, 1f)
                            onValueFractionChange(frac)
                        }
                    )
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            // Active fill bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((118f * currentFrac.coerceIn(0.04f, 1f)).dp)
                    .background(accentColor.copy(alpha = 0.35f))
            )
            // Crisp horizontal thumb line
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = -(104f * currentFrac.coerceIn(0f, 1f) + 4f).dp)
                    .width(24.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accentColor)
            )
        }
    }
}
