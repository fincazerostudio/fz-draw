package com.fincazerostudio.fzdraw.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Deblur
import androidx.compose.material.icons.rounded.Details
import androidx.compose.material.icons.rounded.FilterTiltShift
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PanoramaFishEye
import androidx.compose.material.icons.rounded.Pentagon
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.PhotoshopToolSlot
import com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots
import com.fincazerostudio.fzdraw.ui.theme.FzColors

fun iconForPhotoshopTool(tool: DrawingTool): ImageVector = when (tool) {
    DrawingTool.MOVE -> Icons.Rounded.OpenWith
    DrawingTool.MARQUEE_RECT -> Icons.Rounded.CropFree
    DrawingTool.MARQUEE_ELLIPSE -> Icons.Rounded.PanoramaFishEye
    DrawingTool.LASSO -> Icons.Rounded.Gesture
    DrawingTool.POLY_LASSO -> Icons.Rounded.Pentagon
    DrawingTool.MAGIC_WAND -> Icons.Rounded.AutoAwesome
    DrawingTool.CROP -> Icons.Rounded.Crop
    DrawingTool.EYEDROPPER -> Icons.Rounded.Colorize
    DrawingTool.SPOT_HEAL -> Icons.Rounded.Healing
    DrawingTool.CLONE_STAMP -> Icons.Rounded.AutoFixHigh
    DrawingTool.BRUSH -> Icons.Rounded.Brush
    DrawingTool.ERASER -> Icons.Rounded.CleaningServices
    DrawingTool.GRADIENT -> Icons.Rounded.Gradient
    DrawingTool.FILL_BUCKET -> Icons.Rounded.FormatColorFill
    DrawingTool.BLUR_BRUSH -> Icons.Rounded.BlurOn
    DrawingTool.SHARPEN_BRUSH -> Icons.Rounded.Details
    DrawingTool.SMUDGE -> Icons.Rounded.WaterDrop
    DrawingTool.DODGE -> Icons.Rounded.WbSunny
    DrawingTool.BURN -> Icons.Rounded.Contrast
    DrawingTool.SPONGE -> Icons.Rounded.Deblur
    DrawingTool.TEXT -> Icons.Rounded.Title
    DrawingTool.SHAPE -> Icons.Rounded.Category
    DrawingTool.HAND -> Icons.Rounded.PanTool
    DrawingTool.ZOOM -> Icons.Rounded.Search
}

/**
 * Authentic Adobe Photoshop Left Toolbar:
 * - Double-chevron (>> / <<) 2-column / 1-column toggle at top
 * - Exact Adobe vertical tool order (Move, Marquee, Lasso, Wand, Crop, Eyedropper, Heal/Clone,
 *   Brush, Eraser, Gradient/Bucket, Blur/Sharpen/Smudge, Dodge/Burn/Sponge, Type, Shape, Hand, Zoom)
 * - Tiny bottom-right corner triangles (◢) for nested tool flyout menus (tap active or long-press)
 * - Quick Brush Preset flyout right on the Brush (B) button
 * - Classic overlapping Foreground / Background color squares (X swap, D default B/W, drag for ColorDrop)
 * - Classic Quick Mask Mode (Q) toggle right underneath FG/BG
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoshopLeftToolbar(
    viewModel: StudioViewModel,
    onFgOriginChanged: (Offset) -> Unit,
    onColorDropStart: (Offset) -> Unit,
    onColorDropDrag: (Offset) -> Unit,
    onColorDropEnd: () -> Unit,
    onQuickMaskToggled: () -> Unit
) {
    val twoCol = viewModel.isTwoColumnToolbar
    val dockWidth = if (twoCol) 78.dp else 46.dp
    var openFlyoutSlotId by remember { mutableStateOf<String?>(null) }
    var fgCenterInRoot by remember { mutableStateOf(Offset.Zero) }

    Column(
        modifier = Modifier
            .width(dockWidth)
            .fillMaxHeight()
            .background(FzColors.ToolbarBg)
            .border(width = 1.dp, color = FzColors.Hairline)
            .padding(vertical = 4.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Adobe's signature >> / << 1-col / 2-col collapse toggle at top of left toolbar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF232323))
                .clickable { viewModel.isTwoColumnToolbar = !twoCol },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (twoCol) Icons.Rounded.KeyboardDoubleArrowLeft else Icons.Rounded.KeyboardDoubleArrowRight,
                contentDescription = "Toggle 1 or 2 Column Toolbar",
                tint = FzColors.TextSecondary,
                modifier = Modifier.size(15.dp)
            )
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Tool Grid (2-column compact or 1-column slim)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val slots = PhotoshopToolbarSlots.all
            if (twoCol) {
                slots.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        pair.forEach { slot ->
                            PhotoshopToolSlotButton(
                                slot = slot,
                                viewModel = viewModel,
                                flyoutOpen = openFlyoutSlotId == slot.id,
                                onRequestFlyout = { openFlyoutSlotId = slot.id },
                                onDismissFlyout = { openFlyoutSlotId = null },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            } else {
                slots.forEach { slot ->
                    PhotoshopToolSlotButton(
                        slot = slot,
                        viewModel = viewModel,
                        flyoutOpen = openFlyoutSlotId == slot.id,
                        onRequestFlyout = { openFlyoutSlotId = slot.id },
                        onDismissFlyout = { openFlyoutSlotId = null },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        HorizontalDivider(color = FzColors.Hairline, modifier = Modifier.padding(vertical = 5.dp))

        // Classic Adobe Foreground / Background Color Squares + Swap (X) + Default B/W (D)
        Box(
            modifier = Modifier.size(if (twoCol) 54.dp else 38.dp)
        ) {
            // Tiny Default Black/White icon (bottom-left)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(14.dp)
                    .clickable { viewModel.resetDefaultBwColors() }
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(9.dp)
                        .background(Color.White)
                        .border(0.8.dp, Color.Black)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(9.dp)
                        .background(Color.Black)
                        .border(0.8.dp, Color.White)
                )
            }

            // Tiny Swap Arrow icon (top-right)
            Icon(
                imageVector = Icons.Rounded.SwapHoriz,
                contentDescription = "Swap FG/BG (X)",
                tint = FzColors.TextSecondary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(15.dp)
                    .clickable { viewModel.swapFgBgColors() }
            )

            // Background Color Square (lower-right)
            val swatchSize = if (twoCol) 28.dp else 20.dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(swatchSize)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(viewModel.secondaryColor))
                    .border(1.5.dp, Color(0xFF707070), RoundedCornerShape(3.dp))
                    .clickable { viewModel.swapFgBgColors() }
            )

            // Foreground Color Square (upper-left) — tap opens Color panel; drag onto canvas for ColorDrop!
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 3.dp, start = 3.dp)
                    .size(swatchSize)
                    .onGloballyPositioned { coords ->
                        val p = coords.positionInRoot()
                        fgCenterInRoot = Offset(p.x + coords.size.width * 0.5f, p.y + coords.size.height * 0.5f)
                        onFgOriginChanged(fgCenterInRoot)
                    }
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(viewModel.activeColor))
                    .border(1.8.dp, Color.White, RoundedCornerShape(3.dp))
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

        Spacer(modifier = Modifier.height(6.dp))

        // Classic Adobe Quick Mask Mode (Q) button right below FG/BG
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(
                    if (viewModel.quickMaskMode) FzColors.QuickMaskRed.copy(alpha = 0.28f)
                    else Color(0xFF232323)
                )
                .border(
                    1.dp,
                    if (viewModel.quickMaskMode) FzColors.QuickMaskRed else FzColors.PanelBorder,
                    RoundedCornerShape(5.dp)
                )
                .clickable(onClick = onQuickMaskToggled),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FilterTiltShift,
                    contentDescription = "Quick Mask Mode (Q)",
                    tint = if (viewModel.quickMaskMode) FzColors.QuickMaskRed else FzColors.TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
                if (twoCol) {
                    Text(
                        text = if (viewModel.quickMaskMode) "MASK" else "Q",
                        color = if (viewModel.quickMaskMode) FzColors.QuickMaskRed else FzColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoshopToolSlotButton(
    slot: PhotoshopToolSlot,
    viewModel: StudioViewModel,
    flyoutOpen: Boolean,
    onRequestFlyout: () -> Unit,
    onDismissFlyout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val displayedTool = viewModel.slotActiveTools[slot.id] ?: slot.tools.first()
    val isActive = viewModel.activeTool in slot.tools
    val hasSubTools = slot.tools.size > 1 || slot.id == "brush"

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (isActive) FzColors.ToolActiveBg else Color.Transparent)
                .border(
                    width = if (isActive) 1.dp else 0.dp,
                    color = if (isActive) FzColors.AccentSky else Color.Transparent,
                    shape = RoundedCornerShape(5.dp)
                )
                .combinedClickable(
                    onClick = {
                        if (isActive && hasSubTools) {
                            onRequestFlyout()
                        } else {
                            viewModel.selectTool(displayedTool)
                        }
                    },
                    onLongClick = {
                        if (hasSubTools) onRequestFlyout()
                        else viewModel.selectTool(displayedTool)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconForPhotoshopTool(displayedTool),
                contentDescription = displayedTool.label,
                tint = if (isActive) Color.White else FzColors.TextSecondary,
                modifier = Modifier.size(19.dp)
            )

            // Adobe's iconic tiny bottom-right corner flyout triangle (◢)
            if (hasSubTools) {
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(5.dp)
                ) {
                    val tri = Path().apply {
                        moveTo(size.width, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(tri, color = if (isActive) FzColors.AccentSky else FzColors.TextMuted)
                }
            }
        }

        // Sub-Tool Flyout Menu (or Quick Brush Preset Flyout when tapping active Brush B!)
        DropdownMenu(
            expanded = flyoutOpen,
            onDismissRequest = onDismissFlyout,
            modifier = Modifier.background(FzColors.PanelSurfaceElevated)
        ) {
            if (slot.id == "brush") {
                Text(
                    text = "BRUSH PRESETS (B)",
                    color = FzColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
                BuiltInBrushes.all.forEach { preset ->
                    val chosen = viewModel.brushConfig.preset.id == preset.id
                    DropdownMenuItem(
                        text = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = preset.name,
                                    color = if (chosen) FzColors.AccentSky else FzColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = preset.category,
                                    color = FzColors.TextMuted,
                                    fontSize = 10.sp
                                )
                            }
                        },
                        onClick = {
                            viewModel.selectBrushPreset(preset)
                            onDismissFlyout()
                        }
                    )
                }
            } else {
                slot.tools.forEach { subTool ->
                    val chosen = viewModel.activeTool == subTool
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                iconForPhotoshopTool(subTool),
                                contentDescription = null,
                                tint = if (chosen) FzColors.AccentSky else FzColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        text = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = subTool.label,
                                    color = if (chosen) FzColors.AccentSky else FzColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = subTool.shortcut,
                                    color = FzColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        },
                        onClick = {
                            viewModel.selectTool(subTool)
                            onDismissFlyout()
                        }
                    )
                }
            }
        }
    }
}
