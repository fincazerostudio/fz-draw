package com.fincazerostudio.fzdraw.ui.studio

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerGroup
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

/**
 * Docked Photoshop / PhotoCraft Right Inspector Panel for tablet landscape ergonomics.
 * Tabs: Layers (with Layer Masks & fx Styles), Adjustments & Filters, Color, Brushes, History.
 */
@Composable
fun RightInspectorPanel(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(272.dp)
            .fillMaxHeight()
            .background(FzColors.PanelSurface)
            .border(width = 1.dp, color = FzColors.Hairline)
    ) {
        // Tab bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FzColors.MenuBarBg)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabIcons = listOf(
                InspectorTab.LAYERS to Icons.Rounded.Layers,
                InspectorTab.ADJUST to Icons.Rounded.Tune,
                InspectorTab.COLOR to Icons.Rounded.Palette,
                InspectorTab.BRUSHES to Icons.Rounded.Brush,
                InspectorTab.HISTORY to Icons.Rounded.History
            )
            tabIcons.forEach { (tab, icon) ->
                val selected = viewModel.inspectorTab == tab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) FzColors.AccentSky.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { viewModel.inspectorTab = tab }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = tab.label,
                        tint = if (selected) FzColors.AccentSky else FzColors.TextSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) FzColors.TextPrimary else FzColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = FzColors.Hairline)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            when (viewModel.inspectorTab) {
                InspectorTab.LAYERS -> DockedLayersTab(viewModel)
                InspectorTab.ADJUST -> DockedAdjustmentsTab(viewModel)
                InspectorTab.COLOR -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp)
                ) {
                    ColorStudioPopover(viewModel = viewModel, modifier = Modifier.fillMaxWidth())
                }
                InspectorTab.BRUSHES -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp)
                ) {
                    BrushLibraryPopover(viewModel = viewModel, modifier = Modifier.fillMaxWidth())
                }
                InspectorTab.HISTORY -> DockedHistoryTab(viewModel)
            }
        }
    }
}

@Composable
private fun DockedLayersTab(viewModel: StudioViewModel) {
    val doc = viewModel.document ?: return
    val layers = viewModel.layerStates
    val activeIdx = viewModel.activeLayerIndex.coerceIn(0, layers.lastIndex)
    val activeState = layers.getOrNull(activeIdx)
    val revision = viewModel.canvasRevision

    var showFxPanel by remember { mutableStateOf(false) }
    var renamingIdx by remember { mutableStateOf<Int?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showBgSwatches by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(10.dp)
    ) {
        // Active Layer Blend Mode & Opacity header (classic Photoshop Layers panel top!)
        if (activeState != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeState.name,
                    color = FzColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            renamingIdx = activeIdx
                            renameText = activeState.name
                        }
                )
                Text(
                    text = "${(activeState.opacity * 100f).roundToInt()}%",
                    color = FzColors.AccentSky,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Slider(
                value = activeState.opacity,
                onValueChange = { viewModel.setLayerOpacity(activeIdx, it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = FzColors.AccentSky,
                    activeTrackColor = FzColors.AccentSky,
                    inactiveTrackColor = FzColors.Hairline
                ),
                modifier = Modifier.height(26.dp)
            )

            // Horizontal Blend Mode chips (all 16 PSD blend modes!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                LayerBlendMode.entries.forEach { mode ->
                    val sel = activeState.blendMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) FzColors.AccentSky else FzColors.PanelSurfaceElevated)
                            .clickable { viewModel.setLayerBlendMode(activeIdx, mode) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = mode.label,
                            color = if (sel) Color(0xFF0A141A) else FzColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick flags: Alpha Lock, Clipping Mask, Layer Mask, fx Styles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SmallToggleChip(
                    label = "α Lock",
                    active = activeState.alphaLock,
                    onClick = { viewModel.toggleLayerAlphaLock(activeIdx) },
                    modifier = Modifier.weight(1f)
                )
                SmallToggleChip(
                    label = "Clip",
                    active = activeState.clippingMask,
                    onClick = { viewModel.toggleLayerClippingMask(activeIdx) },
                    modifier = Modifier.weight(1f)
                )
                SmallToggleChip(
                    label = if (activeState.hasMask) "Mask" else "+Mask",
                    active = activeState.hasMask,
                    onClick = {
                        if (!activeState.hasMask) viewModel.addLayerMask(activeIdx)
                        else viewModel.selectLayer(activeIdx, editingMask = !activeState.editingMask)
                    },
                    modifier = Modifier.weight(1f)
                )
                SmallToggleChip(
                    label = "fx",
                    active = activeState.style.hasAnyEffect || showFxPanel,
                    accent = FzColors.AccentAmber,
                    onClick = { showFxPanel = !showFxPanel },
                    modifier = Modifier.weight(0.8f)
                )
            }

            // Mask controls row when active layer has a Layer Mask
            if (activeState.hasMask) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FzColors.CanvasBackdrop)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (activeState.editingMask) "Painting MASK" else "Mask Ready",
                        color = if (activeState.editingMask) FzColors.AccentAmber else FzColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (activeState.maskEnabled) "Disable" else "Enable",
                            color = FzColors.AccentSky,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable { viewModel.toggleLayerMaskEnabled(activeIdx) }
                        )
                        Text(
                            text = "Invert",
                            color = FzColors.TextPrimary,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable { viewModel.invertLayerMask(activeIdx) }
                        )
                        Text(
                            text = "Delete",
                            color = FzColors.Danger,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable { viewModel.deleteLayerMask(activeIdx) }
                        )
                    }
                }
            }

            // Collapsible Live fx Layer Styles editor (Drop Shadow, Stroke, Outer Glow)
            if (showFxPanel) {
                Spacer(modifier = Modifier.height(6.dp))
                val st = activeState.style
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(FzColors.PanelSurfaceElevated)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Layer Styles (fx)", color = FzColors.AccentAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

                    FxToggleSlider(
                        label = "Drop Shadow",
                        enabled = st.dropShadowEnabled,
                        value = st.dropShadowBlur,
                        range = 2f..48f,
                        onToggle = { on -> viewModel.updateLayerStyle(activeIdx) { it.copy(dropShadowEnabled = on) } },
                        onValue = { v -> viewModel.updateLayerStyle(activeIdx) { it.copy(dropShadowBlur = v) } }
                    )
                    FxToggleSlider(
                        label = "Stroke Outline",
                        enabled = st.strokeEnabled,
                        value = st.strokeWidth,
                        range = 1f..28f,
                        onToggle = { on ->
                            viewModel.updateLayerStyle(activeIdx) {
                                it.copy(strokeEnabled = on, strokeColor = viewModel.activeColor)
                            }
                        },
                        onValue = { v -> viewModel.updateLayerStyle(activeIdx) { it.copy(strokeWidth = v) } }
                    )
                    FxToggleSlider(
                        label = "Outer Glow",
                        enabled = st.outerGlowEnabled,
                        value = st.outerGlowRadius,
                        range = 4f..48f,
                        onToggle = { on ->
                            viewModel.updateLayerStyle(activeIdx) {
                                it.copy(outerGlowEnabled = on, outerGlowColor = viewModel.activeColor)
                            }
                        },
                        onValue = { v -> viewModel.updateLayerStyle(activeIdx) { it.copy(outerGlowRadius = v) } }
                    )
                    FxToggleSlider(
                        label = "Inner Shadow",
                        enabled = st.innerShadowEnabled,
                        value = st.innerShadowRadius,
                        range = 2f..44f,
                        onToggle = { on ->
                            viewModel.updateLayerStyle(activeIdx) { it.copy(innerShadowEnabled = on) }
                        },
                        onValue = { v -> viewModel.updateLayerStyle(activeIdx) { it.copy(innerShadowRadius = v) } }
                    )
                    FxToggleSlider(
                        label = "Color Overlay",
                        enabled = st.colorOverlayEnabled,
                        value = st.colorOverlayOpacity * 100f,
                        range = 10f..100f,
                        onToggle = { on ->
                            viewModel.updateLayerStyle(activeIdx) {
                                it.copy(colorOverlayEnabled = on, colorOverlayColor = viewModel.activeColor)
                            }
                        },
                        onValue = { v -> viewModel.updateLayerStyle(activeIdx) { it.copy(colorOverlayOpacity = v / 100f) } }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(6.dp))

        // Layer stack list (top to bottom)
        val groups = viewModel.layerGroups
        val rows = remember(layers, groups) {
            buildList {
                var previous: String? = null
                for (idx in layers.lastIndex downTo 0) {
                    val group = groups.firstOrNull { it.id == layers[idx].groupId }
                    if (group != null && group.id != previous) add(LayerRow(null, group))
                    previous = group?.id
                    if (group?.collapsed != true) add(LayerRow(idx, group))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${layers.size} layers", color = FzColors.TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(
                "+ Folder",
                color = FzColors.AccentSky,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { viewModel.createFolder() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(rows, key = { _, row -> row.index?.let { layers[it].id } ?: "folder_${row.group?.id}" }) { _, row ->
                val layerIdx = row.index
                if (layerIdx == null) {
                    row.group?.let { FolderRow(it, viewModel) }
                    return@itemsIndexed
                }
                val state = layers[layerIdx]
                val isSelected = layerIdx == activeIdx
                val layerObj = doc.layers.getOrNull(layerIdx)

                val thumbBmp = remember(revision, state.id, layerObj?.bitmap) {
                    layerObj?.bitmap?.takeIf { !it.isRecycled }?.let { bmp ->
                        val tw = 76
                        val th = (76f * bmp.height / bmp.width.coerceAtLeast(1)).roundToInt().coerceIn(40, 76)
                        Bitmap.createScaledBitmap(bmp, tw, th, true).asImageBitmap()
                    }
                }
                val maskThumbBmp = remember(revision, state.id, state.hasMask, layerObj?.maskBitmap) {
                    layerObj?.maskBitmap?.takeIf { state.hasMask && !it.isRecycled }?.let { mb ->
                        val tw = 60
                        val th = (60f * mb.height / mb.width.coerceAtLeast(1)).roundToInt().coerceIn(36, 60)
                        Bitmap.createScaledBitmap(mb, tw, th, true).asImageBitmap()
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (row.group != null) 14.dp else 0.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) FzColors.AccentSky.copy(alpha = 0.16f)
                            else FzColors.PanelSurfaceElevated
                        )
                        .border(
                            1.dp,
                            if (isSelected) FzColors.AccentSky else FzColors.Hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { viewModel.selectLayer(layerIdx, editingMask = false) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.clippingMask) {
                        Icon(
                            Icons.Rounded.SubdirectoryArrowRight,
                            contentDescription = "Clipped",
                            tint = FzColors.AccentAmber,
                            modifier = Modifier.size(14.dp).padding(end = 2.dp)
                        )
                    }

                    // Layer pixel thumbnail
                    Box(
                        modifier = Modifier
                            .size(width = 42.dp, height = 30.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFF2B2C35))
                            .border(
                                width = if (isSelected && !state.editingMask) 2.dp else 1.dp,
                                color = if (isSelected && !state.editingMask) FzColors.AccentSky else FzColors.PanelBorder,
                                shape = RoundedCornerShape(5.dp)
                            )
                            .clickable { viewModel.selectLayer(layerIdx, editingMask = false) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (thumbBmp != null) {
                            Image(
                                bitmap = thumbBmp,
                                contentDescription = state.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }

                    // Layer Mask thumbnail (Photoshop/PhotoCraft signature!)
                    if (state.hasMask && maskThumbBmp != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 30.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.Black)
                                .border(
                                    width = if (isSelected && state.editingMask) 2.dp else 1.dp,
                                    color = if (isSelected && state.editingMask) FzColors.AccentAmber else FzColors.PanelBorder,
                                    shape = RoundedCornerShape(5.dp)
                                )
                                .clickable { viewModel.selectLayer(layerIdx, editingMask = true) },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = maskThumbBmp,
                                contentDescription = "Layer Mask",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.name,
                            color = FzColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = "${state.blendMode.label} · ${(state.opacity * 100f).roundToInt()}%",
                                color = FzColors.TextMuted,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                            if (state.text != null) {
                                Text("Text", color = FzColors.AccentSky, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            if (state.style.hasAnyEffect) {
                                Text("fx", color = FzColors.AccentAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    IconButton(
                        onClick = { viewModel.toggleLayerVisibility(layerIdx) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = if (state.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle visibility",
                            tint = if (state.visible) FzColors.TextPrimary else FzColors.TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Background Color Row
        Spacer(modifier = Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FzColors.PanelSurfaceElevated)
                .clickable { showBgSwatches = !showBgSwatches }
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 28.dp, height = 20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (viewModel.backgroundVisible) Color(viewModel.backgroundColor) else Color(0xFF2B2C35))
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (viewModel.backgroundVisible) "Background" else "Transparent",
                    color = FzColors.TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { viewModel.toggleBackgroundVisible() },
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        if (viewModel.backgroundVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = "Toggle Background",
                        tint = if (viewModel.backgroundVisible) FzColors.TextPrimary else FzColors.TextMuted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            if (showBgSwatches) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf(0xFFFFFFFF.toInt(), 0xFFF7F2E7.toInt(), 0xFFE5E2DC.toInt(), 0xFF23252C.toInt(), 0xFF111216.toInt(), viewModel.activeColor).forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(1.dp, FzColors.PanelBorder, CircleShape)
                                .clickable { viewModel.updateBackgroundColor(c) }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = FzColors.Hairline)

        // Classic Photoshop bottom layer action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BottomLayerIcon(Icons.Rounded.Add, "New Layer", true, FzColors.AccentSky) { viewModel.addLayer() }
            BottomLayerIcon(Icons.Rounded.ArrowUpward, "Move Up", activeIdx < layers.lastIndex || activeState?.groupId != null) { viewModel.moveLayerUp(activeIdx) }
            BottomLayerIcon(Icons.Rounded.ArrowDownward, "Move Down", activeIdx > 0 || activeState?.groupId != null) { viewModel.moveLayerDown(activeIdx) }
            BottomLayerIcon(Icons.Rounded.ContentCopy, "Duplicate", true) { viewModel.duplicateLayer(activeIdx) }
            BottomLayerIcon(Icons.AutoMirrored.Rounded.MergeType, "Merge Down", activeIdx > 0) { viewModel.mergeLayerDown(activeIdx) }
            BottomLayerIcon(Icons.Rounded.FormatColorFill, "Fill", true) { viewModel.fillLayerWithActiveColor(activeIdx) }
            BottomLayerIcon(Icons.Rounded.LayersClear, "Clear", true) { viewModel.clearLayer(activeIdx) }
            BottomLayerIcon(
                if (activeState?.locked == true) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                "Lock",
                true
            ) { viewModel.toggleLayerLock(activeIdx) }
            BottomLayerIcon(Icons.Rounded.DeleteOutline, "Delete", layers.size > 1, FzColors.Danger) { viewModel.deleteLayer(activeIdx) }
        }
    }

    val rIdx = renamingIdx
    if (rIdx != null) {
        AlertDialog(
            onDismissRequest = { renamingIdx = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Rename Layer", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameLayer(rIdx, renameText)
                    renamingIdx = null
                }) { Text("Save", color = FzColors.AccentSky) }
            },
            dismissButton = {
                TextButton(onClick = { renamingIdx = null }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

private data class LayerRow(val index: Int?, val group: LayerGroup?)

@Composable
private fun FolderRow(group: LayerGroup, viewModel: StudioViewModel) {
    var editing by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FzColors.PanelSurfaceElevated)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
            .clickable { viewModel.updateFolder(group.id) { it.copy(collapsed = !it.collapsed) } }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (group.collapsed) Icons.Rounded.Folder else Icons.Rounded.FolderOpen,
            contentDescription = if (group.collapsed) "Open folder" else "Close folder",
            tint = FzColors.AccentAmber,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            if (group.opacity < 1f) "${group.name} · ${(group.opacity * 100f).roundToInt()}%" else group.name,
            color = FzColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            "Edit",
            color = FzColors.AccentSky,
            fontSize = 11.sp,
            modifier = Modifier.clickable { editing = true }.padding(6.dp)
        )
        IconButton(
            onClick = { viewModel.updateFolder(group.id) { it.copy(visible = !it.visible) } },
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                if (group.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                contentDescription = "Show or hide folder",
                tint = if (group.visible) FzColors.TextPrimary else FzColors.TextMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }

    if (editing) {
        var name by remember { mutableStateOf(group.name) }
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Folder", color = FzColors.TextPrimary) },
            text = {
                Column {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Opacity ${(group.opacity * 100f).roundToInt()}%", color = FzColors.TextSecondary, fontSize = 12.sp)
                    Slider(
                        value = group.opacity,
                        onValueChange = { v -> viewModel.updateFolder(group.id) { it.copy(opacity = v) } }
                    )
                    TextButton(onClick = { editing = false; viewModel.ungroupFolder(group.id) }) {
                        Text("Remove folder, keep layers", color = FzColors.AccentAmber)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateFolder(group.id) { it.copy(name = name.trim().ifEmpty { it.name }) }
                    editing = false
                }) { Text("Done", color = FzColors.AccentSky) }
            }
        )
    }
}

@Composable
private fun DockedAdjustmentsTab(viewModel: StudioViewModel) {
    val adj = viewModel.pendingAdjustments
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(10.dp)
    ) {
        // Quick 1-tap photo adjustments
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            QuickFilterChip("Auto Tone", Modifier.weight(1f)) { viewModel.applyQuickAutoContrast() }
            QuickFilterChip("B&W", Modifier.weight(0.75f)) { viewModel.applyQuickDesaturate() }
            QuickFilterChip("Invert", Modifier.weight(0.85f)) { viewModel.applyQuickInvert() }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            QuickFilterChip("Sepia", Modifier.weight(1f)) { viewModel.applyQuickSepia() }
            QuickFilterChip("Gradient Map (FG→BG)", Modifier.weight(1.6f)) { viewModel.applyQuickGradientMap() }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = FzColors.Hairline)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AdjSectionTitle("Tone & Exposure")
            AdjSlider("Brightness", adj.brightness, -1f..1f, "${(adj.brightness * 100).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(brightness = v) }
            }
            AdjSlider("Contrast", adj.contrast, -1f..1f, "${(adj.contrast * 100).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(contrast = v) }
            }
            AdjSlider("Exposure", adj.exposure, -2f..2f, String.format("%+.1f EV", adj.exposure)) { v ->
                viewModel.updatePendingAdjustments { it.copy(exposure = v) }
            }

            AdjSectionTitle("Levels")
            AdjSlider("Black Point", adj.blackPoint, 0f..0.45f, "${(adj.blackPoint * 255).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(blackPoint = v) }
            }
            AdjSlider("White Point", adj.whitePoint, 0.55f..1f, "${(adj.whitePoint * 255).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(whitePoint = v) }
            }
            AdjSlider("Gamma", adj.gamma, 0.4f..2.2f, String.format("%.2f", adj.gamma)) { v ->
                viewModel.updatePendingAdjustments { it.copy(gamma = v) }
            }

            AdjSectionTitle("Hue / Saturation / Color")
            AdjSlider("Hue Shift", adj.hueShift, -180f..180f, "${adj.hueShift.roundToInt()}°") { v ->
                viewModel.updatePendingAdjustments { it.copy(hueShift = v) }
            }
            AdjSlider("Saturation", adj.saturation, -1f..1f, "${(adj.saturation * 100).roundToInt()}%") { v ->
                viewModel.updatePendingAdjustments { it.copy(saturation = v) }
            }
            AdjSlider("Lightness", adj.lightness, -1f..1f, "${(adj.lightness * 100).roundToInt()}%") { v ->
                viewModel.updatePendingAdjustments { it.copy(lightness = v) }
            }
            AdjSlider("Warmth", adj.warmth, -1f..1f, "${(adj.warmth * 100).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(warmth = v) }
            }
            AdjSlider("Tint", adj.tint, -1f..1f, "${(adj.tint * 100).roundToInt()}") { v ->
                viewModel.updatePendingAdjustments { it.copy(tint = v) }
            }

            AdjSectionTitle("Filters & Effects")
            AdjSlider("Gaussian Blur", adj.blurRadius.toFloat(), 0f..40f, "${adj.blurRadius} px", FzColors.AccentAmber) { v ->
                viewModel.updatePendingAdjustments { it.copy(blurRadius = v.roundToInt()) }
            }
            AdjSlider("Sharpen", adj.sharpenAmount, 0f..2f, "${(adj.sharpenAmount * 100).roundToInt()}%", FzColors.AccentAmber) { v ->
                viewModel.updatePendingAdjustments { it.copy(sharpenAmount = v) }
            }
            AdjSlider("Vignette", adj.vignette, 0f..1f, "${(adj.vignette * 100).roundToInt()}%", FzColors.AccentAmber) { v ->
                viewModel.updatePendingAdjustments { it.copy(vignette = v) }
            }
            AdjSlider("Film Grain", adj.grain, 0f..0.5f, "${(adj.grain * 200).roundToInt()}%", FzColors.AccentAmber) { v ->
                viewModel.updatePendingAdjustments { it.copy(grain = v) }
            }
            AdjSlider(
                label = "Posterize",
                value = adj.posterizeLevels.toFloat(),
                range = 0f..16f,
                readout = if (adj.posterizeLevels < 2) "Off" else "${adj.posterizeLevels} lvls",
                accent = FzColors.AccentAmber
            ) { v ->
                val lv = v.roundToInt()
                viewModel.updatePendingAdjustments { it.copy(posterizeLevels = if (lv < 2) 0 else lv) }
            }
        }

        // Apply / Reset Sticky Bar
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(
                onClick = { viewModel.clearPendingAdjustmentsPreview() },
                enabled = !adj.isIdentity,
                modifier = Modifier.weight(1f)
            ) {
                Text("Reset", color = if (!adj.isIdentity) FzColors.TextPrimary else FzColors.TextMuted)
            }
            Button(
                onClick = { viewModel.applyPendingAdjustments() },
                enabled = !adj.isIdentity && !viewModel.isComputingFilter,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FzColors.AccentSky,
                    contentColor = Color(0xFF0A141A)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1.4f)
            ) {
                Text(if (viewModel.isComputingFilter) "Working..." else "Apply to Layer", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DockedHistoryTab(viewModel: StudioViewModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("History", color = FzColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { viewModel.undo() }, enabled = viewModel.canUndo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, "Undo", tint = if (viewModel.canUndo) FzColors.AccentSky else FzColors.TextMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { viewModel.redo() }, enabled = viewModel.canRedo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, "Redo", tint = if (viewModel.canRedo) FzColors.AccentSky else FzColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        QuickFilterChip("Set History Brush Snapshot (Y)", Modifier.fillMaxWidth()) {
            viewModel.captureHistorySnapshot()
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            item {
                HistoryStepRow("Document Opened", active = viewModel.undoHistoryLabels.isEmpty(), isFuture = false)
            }
            itemsIndexed(viewModel.undoHistoryLabels) { idx, label ->
                val isCurrent = idx == viewModel.undoHistoryLabels.lastIndex
                HistoryStepRow("${idx + 1}. $label", active = isCurrent, isFuture = false)
            }
            itemsIndexed(viewModel.redoHistoryLabels) { idx, label ->
                HistoryStepRow("↳ $label", active = false, isFuture = true)
            }
        }
    }
}

@Composable
private fun HistoryStepRow(label: String, active: Boolean, isFuture: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) FzColors.AccentSky.copy(alpha = 0.18f) else FzColors.PanelSurfaceElevated)
            .border(1.dp, if (active) FzColors.AccentSky else FzColors.Hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = when {
                active -> FzColors.TextPrimary
                isFuture -> FzColors.TextMuted
                else -> FzColors.TextSecondary
            },
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun SmallToggleChip(
    label: String,
    active: Boolean,
    accent: Color = FzColors.AccentSky,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else FzColors.PanelSurfaceElevated)
            .border(1.dp, if (active) accent else FzColors.Hairline, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) accent else FzColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun FxToggleSlider(
    label: String,
    enabled: Boolean,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onToggle: (Boolean) -> Unit,
    onValue: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = FzColors.TextPrimary, fontSize = 11.sp)
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FzColors.AccentAmber)
            )
        }
        if (enabled) {
            Slider(
                value = value,
                onValueChange = onValue,
                valueRange = range,
                colors = SliderDefaults.colors(
                    thumbColor = FzColors.AccentAmber,
                    activeTrackColor = FzColors.AccentAmber,
                    inactiveTrackColor = FzColors.Hairline
                ),
                modifier = Modifier.height(24.dp)
            )
        }
    }
}

@Composable
private fun BottomLayerIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    tint: Color = FzColors.TextSecondary,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(27.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else FzColors.TextMuted.copy(alpha = 0.35f),
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun QuickFilterChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(FzColors.PanelSurfaceElevated)
            .border(1.dp, FzColors.Hairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.AutoFixHigh, null, tint = FzColors.AccentAmber, modifier = Modifier.size(13.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, color = FzColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun AdjSectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        color = FzColors.TextMuted,
        fontSize = 10.sp,
        letterSpacing = 0.8.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun AdjSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    accent: Color = FzColors.AccentSky,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = FzColors.TextSecondary, fontSize = 11.sp)
            Text(readout, color = FzColors.TextPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = FzColors.Hairline
            ),
            modifier = Modifier.height(26.dp)
        )
    }
}
