package com.fincazerostudio.fzdraw.ui.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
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
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

private enum class BrushPanelMode { PRESETS, STUDIO }

/**
 * Full Photoshop / PhotoCraft Brush Library + Custom Brush Studio (F5):
 * - Presets tab: 18 built-in brushes + unlimited Custom/Imported brushes, category filters,
 *   live stroke previews, "+ From Canvas" (Define Brush Preset), "Image Tip", and ".ABR Import".
 * - Studio (F5) tab: Live real-time stroke preview + full sliders for Tip Shape (Hardness,
 *   Spacing, Roundness, Angle, Flip X/Y), Shape Dynamics (Size/Angle/Roundness Jitter,
 *   Follow Direction, Pressure Size, Tilt), Scattering (Scatter + Count 1–6),
 *   Color Dynamics (FG/BG Mix, Hue/Sat/Brightness Jitter), and Transfer (Flow, Pressure Opacity, StreamLine).
 */
@Composable
fun BrushLibraryPopover(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    var mode by remember { mutableStateOf(BrushPanelMode.PRESETS) }
    var selectedCategory by remember { mutableStateOf("All") }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showDefineCanvasDialog by remember { mutableStateOf(false) }
    var brushNameInput by remember { mutableStateOf("") }

    val imageTipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importImageAsBrushTip(uri)
    }
    val abrLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAbrBrushes(uri)
    }

    val activeConfig = viewModel.currentToolBrushConfig
    val allBrushes = viewModel.allBrushes
    val previewRev = viewModel.brushPreviewRevision

    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(6.dp)
    ) {
        // Presets vs Brush Studio (F5) Segmented Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(FzColors.MenuBarBg)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            listOf(BrushPanelMode.PRESETS to "Presets (${allBrushes.size})", BrushPanelMode.STUDIO to "Brush Studio").forEach { (m, label) ->
                val sel = mode == m
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (sel) FzColors.AccentSky else Color.Transparent)
                        .clickable { mode = m }
                        .padding(vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (sel) Color.White else FzColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (mode == BrushPanelMode.PRESETS) {
            // Custom Brush Creation & Import Strip (Define from Canvas, PNG/JPG Tip, Photoshop .ABR!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BrushActionChip(
                    icon = Icons.Rounded.Add,
                    label = "Canvas Tip",
                    modifier = Modifier.weight(1f)
                ) {
                    brushNameInput = "Canvas Brush ${viewModel.customBrushes.size + 1}"
                    showDefineCanvasDialog = true
                }
                BrushActionChip(
                    icon = Icons.Rounded.Image,
                    label = "Image",
                    modifier = Modifier.weight(0.85f)
                ) {
                    imageTipLauncher.launch(arrayOf("image/*"))
                }
                BrushActionChip(
                    icon = Icons.Rounded.FileOpen,
                    label = ".ABR",
                    accent = FzColors.AccentAmber,
                    modifier = Modifier.weight(0.75f)
                ) {
                    abrLauncher.launch(arrayOf("*/*"))
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Category Filter Chips
            val categories = remember(viewModel.customBrushes.size) {
                val base = listOf("All", "General", "Dry Media", "Inking", "Airbrushing", "Wet Media", "Texture & FX", "Special")
                if (viewModel.customBrushes.isNotEmpty()) listOf("All", "Custom") + base.drop(1) else base
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                categories.forEach { cat ->
                    val sel = selectedCategory == cat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (sel) FzColors.AccentSky.copy(alpha = 0.25f) else FzColors.PanelSurfaceElevated)
                            .border(1.dp, if (sel) FzColors.AccentSky else FzColors.Hairline, RoundedCornerShape(6.dp))
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = cat,
                            color = if (sel) Color.White else FzColors.TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val filtered = remember(allBrushes, selectedCategory) {
                if (selectedCategory == "All") allBrushes
                else allBrushes.filter { it.category == selectedCategory }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filtered, key = { it.id }) { preset ->
                    val isSelected = activeConfig.preset.id == preset.id
                    val previewBmp = remember(preset.id, previewRev) {
                        viewModel.getBrushPreview(preset).asImageBitmap()
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) FzColors.AccentSky.copy(alpha = 0.16f)
                                else FzColors.PanelSurfaceElevated
                            )
                            .border(
                                width = 1.dp,
                                color = if (isSelected) FzColors.AccentSky else FzColors.Hairline,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { viewModel.selectBrushPreset(preset) }
                            .padding(horizontal = 9.dp, vertical = 7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset.name,
                                color = FzColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = preset.category,
                                color = if (preset.isCustom) FzColors.AccentAmber else FzColors.TextMuted,
                                fontSize = 10.sp
                            )
                            if (preset.isCustom) {
                                IconButton(
                                    onClick = { viewModel.deleteCustomBrush(preset.id) },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete custom brush",
                                        tint = FzColors.Danger,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(3.dp))
                        Image(
                            bitmap = previewBmp,
                            contentDescription = preset.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                        )
                        Text(
                            text = preset.description,
                            color = FzColors.TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else {
            // --- CUSTOM BRUSH STUDIO (F5) ---
            val preset = viewModel.brushConfig.preset
            val livePreview = remember(preset, viewModel.secondaryColor) {
                viewModel.renderLiveBrushStudioPreview(preset).asImageBitmap()
            }

            // Live Real-Time Stroke Preview Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1A1A1A))
                    .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = preset.name,
                        color = FzColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "LIVE PREVIEW",
                        color = FzColors.AccentSky,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Image(
                    bitmap = livePreview,
                    contentDescription = "Live brush preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Save Custom Preset & Reset buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        brushNameInput = "${preset.name} Custom"
                        showSaveDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FzColors.AccentSky,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.weight(1.4f).height(32.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Rounded.Save, null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Save Custom", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                if (!preset.isCustom) {
                    Box(
                        modifier = Modifier
                            .weight(0.75f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(FzColors.PanelSurfaceElevated)
                            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(8.dp))
                            .clickable { viewModel.resetActiveBrushPreset() },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.RestartAlt, null, tint = FzColors.TextSecondary, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Reset", color = FzColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = FzColors.Hairline)

            // Full Editable Dynamics Sliders
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StudioSectionHeader("Brush Tip Shape")
                StudioSlider("Hardness", preset.hardness, 0.05f..1f, "${(preset.hardness * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(hardness = v) }
                }
                StudioSlider("Spacing", preset.spacing, 0.03f..0.85f, "${(preset.spacing * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(spacing = v) }
                }
                StudioSlider("Roundness", preset.nibAspectRatio, 0.15f..1f, "${(preset.nibAspectRatio * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(nibAspectRatio = v) }
                }
                StudioSlider("Angle", preset.fixedNibAngleDeg, -180f..180f, "${preset.fixedNibAngleDeg.roundToInt()}°") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(fixedNibAngleDeg = v) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StudioToggleChip("Follow Stroke", preset.followStrokeDirection, Modifier.weight(1.3f)) {
                        viewModel.updateActiveBrushPreset { it.copy(followStrokeDirection = !it.followStrokeDirection) }
                    }
                    StudioToggleChip("Flip X", preset.flipX, Modifier.weight(0.75f)) {
                        viewModel.updateActiveBrushPreset { it.copy(flipX = !it.flipX) }
                    }
                    StudioToggleChip("Flip Y", preset.flipY, Modifier.weight(0.75f)) {
                        viewModel.updateActiveBrushPreset { it.copy(flipY = !it.flipY) }
                    }
                }

                StudioSectionHeader("Shape Dynamics")
                StudioSlider("Pressure Size", preset.pressureSizeStrength, 0f..1f, "${(preset.pressureSizeStrength * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(pressureSizeStrength = v) }
                }
                StudioSlider("Size Jitter", preset.sizeJitter, 0f..0.95f, "${(preset.sizeJitter * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(sizeJitter = v) }
                }
                StudioSlider("Angle Jitter", preset.angleJitter, 0f..1f, "${(preset.angleJitter * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(angleJitter = v) }
                }
                StudioSlider("Roundness Jitter", preset.roundnessJitter, 0f..0.85f, "${(preset.roundnessJitter * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(roundnessJitter = v) }
                }

                StudioSectionHeader("Scattering")
                StudioSlider("Scatter", preset.scatter, 0f..1.5f, "${(preset.scatter * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(scatter = v) }
                }
                StudioSlider("Dab Count", preset.scatterCount.toFloat(), 1f..6f, "${preset.scatterCount}x") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(scatterCount = v.roundToInt().coerceIn(1, 6)) }
                }

                StudioSectionHeader("Color Dynamics")
                StudioSlider("FG / BG Mix", preset.fgBgMixJitter, 0f..1f, "${(preset.fgBgMixJitter * 100).roundToInt()}%", FzColors.AccentAmber) { v ->
                    viewModel.updateActiveBrushPreset { it.copy(fgBgMixJitter = v) }
                }
                StudioSlider("Hue Jitter", preset.hueJitter, 0f..120f, "±${preset.hueJitter.roundToInt()}°", FzColors.AccentAmber) { v ->
                    viewModel.updateActiveBrushPreset { it.copy(hueJitter = v) }
                }
                StudioSlider("Sat Jitter", preset.saturationJitter, 0f..0.8f, "${(preset.saturationJitter * 100).roundToInt()}%", FzColors.AccentAmber) { v ->
                    viewModel.updateActiveBrushPreset { it.copy(saturationJitter = v) }
                }
                StudioSlider("Bright Jitter", preset.brightnessJitter, 0f..0.8f, "${(preset.brightnessJitter * 100).roundToInt()}%", FzColors.AccentAmber) { v ->
                    viewModel.updateActiveBrushPreset { it.copy(brightnessJitter = v) }
                }

                StudioSectionHeader("Transfer & Stylus")
                StudioSlider("Flow", preset.flow, 0.05f..1f, "${(preset.flow * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(flow = v) }
                }
                StudioSlider("Pressure Opacity", preset.pressureOpacityStrength, 0f..1f, "${(preset.pressureOpacityStrength * 100).roundToInt()}%") { v ->
                    viewModel.updateActiveBrushPreset { it.copy(pressureOpacityStrength = v) }
                }
                StudioSlider("StreamLine", viewModel.brushConfig.effectiveStreamline, 0f..0.9f, "${(viewModel.brushConfig.effectiveStreamline * 100).roundToInt()}%") { v ->
                    viewModel.updateBrushStreamline(v)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pen Tilt Shading", color = FzColors.TextPrimary, fontSize = 11.sp)
                    Switch(
                        checked = viewModel.brushConfig.tiltEnabled,
                        onCheckedChange = { viewModel.updateBrushTiltEnabled(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FzColors.AccentSky)
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Save Custom Brush", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = brushNameInput,
                    onValueChange = { brushNameInput = it },
                    label = { Text("Brush Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentAsCustomBrush(brushNameInput)
                        showSaveDialog = false
                        mode = BrushPanelMode.PRESETS
                        selectedCategory = "Custom"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color.White)
                ) { Text("Save Brush") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }

    if (showDefineCanvasDialog) {
        AlertDialog(
            onDismissRequest = { showDefineCanvasDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Define Brush Preset", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Captures your active layer (or active selection) as a custom brush tip stamp — just like Photoshop!",
                        color = FzColors.TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = brushNameInput,
                        onValueChange = { brushNameInput = it },
                        label = { Text("New Brush Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.defineBrushFromCanvas(brushNameInput)
                        showDefineCanvasDialog = false
                        selectedCategory = "Custom"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color.White)
                ) { Text("Create Brush") }
            },
            dismissButton = {
                TextButton(onClick = { showDefineCanvasDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun BrushActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color = FzColors.AccentSky,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(13.dp))
        Spacer(modifier = Modifier.width(3.dp))
        Text(label, color = FzColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun StudioSectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = FzColors.TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun StudioSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    accent: Color = FzColors.AccentSky,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = FzColors.TextSecondary, fontSize = 11.sp)
            Text(valueLabel, color = accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = FzColors.Hairline
            ),
            modifier = Modifier.height(24.dp)
        )
    }
}

@Composable
private fun StudioToggleChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) FzColors.AccentSky.copy(alpha = 0.25f) else FzColors.PanelSurfaceElevated)
            .border(1.dp, if (active) FzColors.AccentSky else FzColors.Hairline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) Color.White else FzColors.TextSecondary,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}
