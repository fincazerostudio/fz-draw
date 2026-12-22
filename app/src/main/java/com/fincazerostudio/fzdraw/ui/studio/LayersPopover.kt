package com.fincazerostudio.fzdraw.ui.studio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

@Composable
fun LayersPopover(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val doc = viewModel.document ?: return
    val layers = viewModel.layerStates
    val revision = viewModel.canvasRevision

    var expandedLayerId by remember { mutableStateOf<String?>(null) }
    var renamingLayerIndex by remember { mutableStateOf<Int?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showBgPicker by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(356.dp)
            .heightIn(max = 600.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Layers (${layers.size})",
                color = FzColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(FzColors.AccentSky.copy(alpha = 0.18f))
                    .clickable { viewModel.addLayer() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add Layer",
                    tint = FzColors.AccentSky,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Top-to-bottom layer list (index reversed from storage bottom-to-top)
        val reversedIndices = (layers.lastIndex downTo 0).toList()

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(reversedIndices, key = { _, idx -> layers[idx].id }) { _, layerIdx ->
                val state = layers[layerIdx]
                val isSelected = layerIdx == viewModel.activeLayerIndex
                val isExpanded = expandedLayerId == state.id
                val layerBitmap = doc.layers.getOrNull(layerIdx)?.bitmap
                val thumbImage = remember(revision, state.id, layerBitmap) {
                    layerBitmap?.takeIf { !it.isRecycled }?.let { bmp ->
                        val tw = 96
                        val th = (96f * bmp.height / bmp.width.coerceAtLeast(1)).roundToInt().coerceIn(48, 96)
                        android.graphics.Bitmap.createScaledBitmap(bmp, tw, th, true).asImageBitmap()
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) FzColors.AccentSky.copy(alpha = 0.16f)
                            else FzColors.PanelSurfaceElevated
                        )
                        .border(
                            1.dp,
                            if (isSelected) FzColors.AccentSky else FzColors.Hairline,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { viewModel.selectLayer(layerIdx) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.clippingMask) {
                            Icon(
                                imageVector = Icons.Rounded.SubdirectoryArrowRight,
                                contentDescription = "Clipping Mask",
                                tint = FzColors.AccentAmber,
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .size(16.dp)
                            )
                        }

                        // Layer thumbnail
                        Box(
                            modifier = Modifier
                                .size(width = 48.dp, height = 34.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFF2B2C35))
                                .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbImage != null) {
                                Image(
                                    bitmap = thumbImage,
                                    contentDescription = state.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.name,
                                color = FzColors.TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${state.blendMode.label} · ${(state.opacity * 100f).roundToInt()}%",
                                    color = FzColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                                if (state.alphaLock) {
                                    Text(
                                        text = "α",
                                        color = FzColors.AccentSky,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (state.locked) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Locked",
                                        tint = FzColors.AccentAmber,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        // Expand options
                        IconButton(
                            onClick = {
                                viewModel.selectLayer(layerIdx)
                                expandedLayerId = if (isExpanded) null else state.id
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Layer Options",
                                tint = FzColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Visibility toggle
                        IconButton(
                            onClick = { viewModel.toggleLayerVisibility(layerIdx) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (state.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle Visibility",
                                tint = if (state.visible) FzColors.TextPrimary else FzColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Expanded layer controls: Opacity, Blend Modes, Alpha Lock, Clipping Mask, Actions
                    if (isExpanded) {
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = FzColors.Hairline)
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Opacity", color = FzColors.TextSecondary, fontSize = 11.sp)
                            Text(
                                "${(state.opacity * 100f).roundToInt()}%",
                                color = FzColors.TextPrimary,
                                fontSize = 11.sp
                            )
                        }
                        Slider(
                            value = state.opacity,
                            onValueChange = { viewModel.setLayerOpacity(layerIdx, it) },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = FzColors.AccentSky,
                                activeTrackColor = FzColors.AccentSky,
                                inactiveTrackColor = FzColors.Hairline
                            ),
                            modifier = Modifier.height(28.dp)
                        )

                        // Blend Mode horizontal pills
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LayerBlendMode.entries.forEach { mode ->
                                val selectedMode = state.blendMode == mode
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selectedMode) FzColors.AccentSky
                                            else FzColors.CanvasBackdrop
                                        )
                                        .clickable { viewModel.setLayerBlendMode(layerIdx, mode) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = mode.label,
                                        color = if (selectedMode) Color(0xFF0A141A) else FzColors.TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = if (selectedMode) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Feature toggles: Alpha Lock, Clipping Mask, Lock, Rename
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LayerTogglePill(
                                label = "Alpha Lock",
                                active = state.alphaLock,
                                onClick = { viewModel.toggleLayerAlphaLock(layerIdx) },
                                modifier = Modifier.weight(1f)
                            )
                            LayerTogglePill(
                                label = "Clipping Mask",
                                active = state.clippingMask,
                                onClick = { viewModel.toggleLayerClippingMask(layerIdx) },
                                modifier = Modifier.weight(1f)
                            )
                            LayerTogglePill(
                                label = "Rename",
                                active = false,
                                onClick = {
                                    renamingLayerIndex = layerIdx
                                    renameText = state.name
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Action icons row: Reorder Up/Down, Duplicate, Merge Down, Fill, Clear, Lock, Delete
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MiniLayerAction(Icons.Rounded.ArrowUpward, "Move Up", enabled = layerIdx < layers.lastIndex) {
                                viewModel.moveLayerUp(layerIdx)
                            }
                            MiniLayerAction(Icons.Rounded.ArrowDownward, "Move Down", enabled = layerIdx > 0) {
                                viewModel.moveLayerDown(layerIdx)
                            }
                            MiniLayerAction(Icons.Rounded.ContentCopy, "Duplicate") {
                                viewModel.duplicateLayer(layerIdx)
                            }
                            MiniLayerAction(Icons.AutoMirrored.Rounded.MergeType, "Merge Down", enabled = layerIdx > 0) {
                                viewModel.mergeLayerDown(layerIdx)
                            }
                            MiniLayerAction(Icons.Rounded.FormatColorFill, "Fill Layer") {
                                viewModel.fillLayerWithActiveColor(layerIdx)
                            }
                            MiniLayerAction(Icons.Rounded.LayersClear, "Clear") {
                                viewModel.clearLayer(layerIdx)
                            }
                            MiniLayerAction(
                                if (state.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                "Lock"
                            ) {
                                viewModel.toggleLayerLock(layerIdx)
                            }
                            MiniLayerAction(
                                Icons.Rounded.DeleteOutline,
                                "Delete",
                                enabled = layers.size > 1,
                                tint = FzColors.Danger
                            ) {
                                viewModel.deleteLayer(layerIdx)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(8.dp))

        // Background Color Row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FzColors.PanelSurfaceElevated)
                .clickable { showBgPicker = !showBgPicker }
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (viewModel.backgroundVisible) Color(viewModel.backgroundColor)
                            else Color(0xFF2B2C35)
                        )
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(6.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Background Color",
                        color = FzColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (viewModel.backgroundVisible) "Tap to change paper tone" else "Transparent PNG",
                        color = FzColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                IconButton(
                    onClick = { viewModel.toggleBackgroundVisible() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (viewModel.backgroundVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = "Toggle Background",
                        tint = if (viewModel.backgroundVisible) FzColors.TextPrimary else FzColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (showBgPicker) {
                Spacer(modifier = Modifier.height(8.dp))
                val bgSwatches = listOf(
                    0xFFFFFFFF.toInt(),
                    0xFFF8F4EC.toInt(), // Warm Paper
                    0xFFEAE6DF.toInt(), // Sketch Grey
                    0xFF22242A.toInt(), // Dark Slate
                    0xFF111216.toInt(), // Deep Ink
                    0xFF0F2938.toInt(), // Blueprint
                    viewModel.activeColor
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    bgSwatches.forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(swatch))
                                .border(
                                    width = if (viewModel.backgroundColor == swatch && viewModel.backgroundVisible) 2.dp else 1.dp,
                                    color = if (viewModel.backgroundColor == swatch) FzColors.AccentSky else FzColors.PanelBorder,
                                    shape = CircleShape
                                )
                                .clickable { viewModel.updateBackgroundColor(swatch) }
                        )
                    }
                }
            }
        }
    }

    // Rename dialog
    val idxToRename = renamingLayerIndex
    if (idxToRename != null) {
        AlertDialog(
            onDismissRequest = { renamingLayerIndex = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Rename Layer", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Layer name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameLayer(idxToRename, renameText)
                    renamingLayerIndex = null
                }) {
                    Text("Save", color = FzColors.AccentSky)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingLayerIndex = null }) {
                    Text("Cancel", color = FzColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun LayerTogglePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) FzColors.AccentAmber.copy(alpha = 0.22f) else FzColors.CanvasBackdrop)
            .border(
                1.dp,
                if (active) FzColors.AccentAmber else FzColors.Hairline,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) FzColors.AccentAmber else FzColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun MiniLayerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean = true,
    tint: Color = FzColors.TextSecondary,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(32.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else FzColors.TextMuted.copy(alpha = 0.35f),
            modifier = Modifier.size(18.dp)
        )
    }
}
