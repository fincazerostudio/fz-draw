package com.fincazerostudio.fzdraw.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

@Composable
fun ActionsPopover(
    viewModel: StudioViewModel,
    onFitToScreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val doc = viewModel.document
    val prefs = viewModel.preferences
    var showRenameDialog by remember { mutableStateOf(false) }
    var titleInput by remember(viewModel.documentTitle) { mutableStateOf(viewModel.documentTitle) }

    Column(
        modifier = modifier
            .width(340.dp)
            .heightIn(max = 590.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        // Artwork header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = viewModel.documentTitle,
                    color = FzColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        titleInput = viewModel.documentTitle
                        showRenameDialog = true
                    }
                )
                if (doc != null) {
                    Text(
                        text = "${doc.width} × ${doc.height} px · ${doc.layers.size} layers · Tap title to rename",
                        color = FzColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        SectionHeader("Canvas")
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionTile("Flip H", Icons.Rounded.Flip, Modifier.weight(1f)) {
                viewModel.flipCanvas(horizontal = true)
            }
            ActionTile("Flip V", Icons.Rounded.Flip, Modifier.weight(1f)) {
                viewModel.flipCanvas(horizontal = false)
            }
            ActionTile("Fit View", Icons.Rounded.FitScreen, Modifier.weight(1f)) {
                onFitToScreen()
                viewModel.dismissPopover()
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        SectionHeader("Export Locally")
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ActionTile("PNG", Icons.Rounded.Image, Modifier.weight(1f)) {
                viewModel.exportImage(com.fincazerostudio.fzdraw.engine.ExportImageFormat.PNG)
                viewModel.dismissPopover()
            }
            ActionTile("PNG α", Icons.Rounded.Image, Modifier.weight(1f)) {
                viewModel.exportImage(com.fincazerostudio.fzdraw.engine.ExportImageFormat.PNG_TRANSPARENT)
                viewModel.dismissPopover()
            }
            ActionTile("JPG", Icons.Rounded.Image, Modifier.weight(1f)) {
                viewModel.exportImage(com.fincazerostudio.fzdraw.engine.ExportImageFormat.JPG)
                viewModel.dismissPopover()
            }
            ActionTile(".PSD", Icons.Rounded.Image, Modifier.weight(1f)) {
                viewModel.exportPsd()
                viewModel.dismissPopover()
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(10.dp))

        SectionHeader("Stylus & Tablet Preferences")
        Spacer(modifier = Modifier.height(6.dp))

        PrefSwitchRow(
            title = "Stylus-Only Drawing (Palm Rejection)",
            subtitle = "Rest your palm freely; fingers still zoom, rotate & undo",
            checked = prefs.stylusOnlyDrawing,
            onCheckedChange = { enabled ->
                viewModel.updatePreferences { it.copy(stylusOnlyDrawing = enabled) }
            }
        )
        PrefSwitchRow(
            title = "Simple Mode",
            subtitle = "Show only the 8 most-used tools",
            checked = prefs.simpleMode,
            onCheckedChange = { viewModel.setSimpleMode(it) }
        )
        PrefSwitchRow(
            title = "Record Time-lapse",
            subtitle = "Keep small pictures of each artwork as you draw it",
            checked = prefs.recordTimelapse,
            onCheckedChange = { on -> viewModel.updatePreferences { it.copy(recordTimelapse = on) } }
        )
        PrefSwitchRow(
            title = "Left-Handed Interface",
            subtitle = "Moves Size & Opacity rail to the right edge",
            checked = prefs.handedness == Handedness.LEFT_HANDED,
            onCheckedChange = { left ->
                viewModel.updatePreferences {
                    it.copy(handedness = if (left) Handedness.LEFT_HANDED else Handedness.RIGHT_HANDED)
                }
            }
        )
        PrefSwitchRow(
            title = "QuickShape Snap",
            subtitle = "Hold pen still at end of stroke to snap lines & circles",
            checked = prefs.quickShapeEnabled,
            onCheckedChange = { enabled ->
                viewModel.updatePreferences { it.copy(quickShapeEnabled = enabled) }
            }
        )
        PrefSwitchRow(
            title = "Stylus Hover Cursor",
            subtitle = "Preview exact brush ring when pen hovers above glass",
            checked = prefs.showHoverCursor,
            onCheckedChange = { enabled ->
                viewModel.updatePreferences { it.copy(showHoverCursor = enabled) }
            }
        )

        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Pen Pressure Curve", color = FzColors.TextSecondary, fontSize = 12.sp)
            Text(
                when {
                    prefs.pressureCurve < 0.85f -> "Light Touch"
                    prefs.pressureCurve > 1.2f -> "Firm Press"
                    else -> "Balanced"
                },
                color = FzColors.AccentSky,
                fontSize = 12.sp
            )
        }
        Slider(
            value = prefs.pressureCurve,
            onValueChange = { v -> viewModel.updatePreferences { it.copy(pressureCurve = v) } },
            valueRange = 0.55f..1.65f,
            colors = SliderDefaults.colors(
                thumbColor = FzColors.AccentSky,
                activeTrackColor = FzColors.AccentSky,
                inactiveTrackColor = FzColors.Hairline
            ),
            modifier = Modifier.height(28.dp)
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ColorDrop Fill Threshold", color = FzColors.TextSecondary, fontSize = 12.sp)
            Text("${(prefs.colorDropThreshold * 100f).roundToInt()}%", color = FzColors.TextPrimary, fontSize = 12.sp)
        }
        Slider(
            value = prefs.colorDropThreshold,
            onValueChange = { v -> viewModel.updatePreferences { it.copy(colorDropThreshold = v) } },
            valueRange = 0.03f..0.65f,
            colors = SliderDefaults.colors(
                thumbColor = FzColors.AccentAmber,
                activeTrackColor = FzColors.AccentAmber,
                inactiveTrackColor = FzColors.Hairline
            ),
            modifier = Modifier.height(28.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))
        // Offline & Privacy badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(FzColors.Success.copy(alpha = 0.12f))
                .border(1.dp, FzColors.Success.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "Offline Guarantee",
                tint = FzColors.Success,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "100% Offline · Zero Permissions",
                    color = FzColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "No INTERNET permission, no ads, no tracking, no paywalls.",
                    color = FzColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Rename Artwork", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    singleLine = true,
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameCurrentDocument(titleInput)
                    showRenameDialog = false
                }) { Text("Save", color = FzColors.AccentSky) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
fun GuidesPopover(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val prefs = viewModel.preferences
    Column(
        modifier = modifier
            .width(300.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
            .heightIn(max = 590.dp)
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        Text(
            text = "Drawing Guides & Symmetry",
            color = FzColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DrawingGuideMode.entries.forEach { mode ->
                val selected = viewModel.guideMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) FzColors.AccentSky.copy(alpha = 0.18f)
                            else FzColors.PanelSurfaceElevated
                        )
                        .border(
                            1.dp,
                            if (selected) FzColors.AccentSky else FzColors.Hairline,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable { viewModel.setDrawingGuide(mode) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = mode.label,
                        color = if (selected) FzColors.TextPrimary else FzColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (selected) {
                        Text("Active", color = FzColors.AccentSky, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        if (viewModel.guideMode == DrawingGuideMode.PERSPECTIVE_1 || viewModel.guideMode == DrawingGuideMode.PERSPECTIVE_2) {
            Spacer(modifier = Modifier.height(10.dp))
            GuideSlider("Horizon height", prefs.horizonY, 0f..1f) { v -> viewModel.updatePreferences { it.copy(horizonY = v) } }
            if (viewModel.guideMode == DrawingGuideMode.PERSPECTIVE_1) {
                GuideSlider("Vanishing point", prefs.vanishX, 0f..1f) { v -> viewModel.updatePreferences { it.copy(vanishX = v) } }
            } else {
                GuideSlider("Left vanishing point", prefs.vanishLeftX, -1f..0.5f) { v -> viewModel.updatePreferences { it.copy(vanishLeftX = v) } }
                GuideSlider("Right vanishing point", prefs.vanishRightX, 0.5f..2f) { v -> viewModel.updatePreferences { it.copy(vanishRightX = v) } }
            }
        }

        if (viewModel.guideMode == DrawingGuideMode.GRID_2D) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Grid Spacing", color = FzColors.TextSecondary, fontSize = 12.sp)
                Text("${prefs.gridSpacingPx} px", color = FzColors.TextPrimary, fontSize = 12.sp)
            }
            Slider(
                value = prefs.gridSpacingPx.toFloat(),
                onValueChange = { v -> viewModel.updatePreferences { it.copy(gridSpacingPx = v.roundToInt()) } },
                valueRange = 48f..320f,
                colors = SliderDefaults.colors(
                    thumbColor = FzColors.AccentSky,
                    activeTrackColor = FzColors.AccentSky,
                    inactiveTrackColor = FzColors.Hairline
                ),
                modifier = Modifier.height(28.dp)
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        color = FzColors.TextMuted,
        fontSize = 10.sp,
        letterSpacing = 1.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun ActionTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(FzColors.PanelSurfaceElevated)
            .border(1.dp, FzColors.Hairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = FzColors.TextPrimary, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, color = FzColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PrefSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = FzColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = FzColors.TextMuted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = FzColors.AccentSky
            )
        )
    }
}

@Composable
private fun GuideSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, color = FzColors.TextSecondary, fontSize = 12.sp)
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = FzColors.AccentSky,
            activeTrackColor = FzColors.AccentSky,
            inactiveTrackColor = FzColors.Hairline
        ),
        modifier = Modifier.height(28.dp)
    )
}
