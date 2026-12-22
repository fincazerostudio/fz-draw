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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.ColorUtils
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ColorTab(val label: String) {
    DISC("Disc"),
    SLIDERS("Value"),
    PALETTES("Palettes")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ColorStudioPopover(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(ColorTab.DISC) }
    val initHsv = remember(viewModel.activeColor) { ColorUtils.argbToHsv(viewModel.activeColor) }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2]) }

    LaunchedEffect(viewModel.activeColor) {
        val hsv = ColorUtils.argbToHsv(viewModel.activeColor)
        if (hsv[1] > 0.01f && hsv[2] > 0.01f) {
            hue = hsv[0]
        }
        sat = hsv[1]
        value = hsv[2]
    }

    var showNewPaletteDialog by remember { mutableStateOf(false) }
    var newPaletteName by remember { mutableStateOf("") }
    var showHexDialog by remember { mutableStateOf(false) }
    var hexInput by remember { mutableStateOf(ColorUtils.toHex(viewModel.activeColor)) }

    Column(
        modifier = modifier
            .width(340.dp)
            .heightIn(max = 580.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        // Header: Color title + Active/Previous split swatch + Hex pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Color",
                color = FzColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = ColorUtils.toHex(viewModel.activeColor),
                    color = FzColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(FzColors.PanelSurfaceElevated)
                        .clickable {
                            hexInput = ColorUtils.toHex(viewModel.activeColor)
                            showHexDialog = true
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )

                // Current vs Previous split pill (tap previous to swap back!)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 30.dp, height = 24.dp)
                            .background(Color(viewModel.previousColor))
                            .clickable { viewModel.setColor(viewModel.previousColor) }
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 34.dp, height = 24.dp)
                            .background(Color(viewModel.activeColor))
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Tab switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(FzColors.CanvasBackdrop)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ColorTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) FzColors.PanelSurfaceElevated else Color.Transparent)
                        .clickable { selectedTab = tab }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (isSelected) FzColors.TextPrimary else FzColors.TextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (selectedTab) {
            ColorTab.DISC -> {
                ProcreateColorDisc(
                    hue = hue,
                    sat = sat,
                    value = value,
                    onChange = { h, s, v ->
                        hue = h
                        sat = s
                        value = v
                        viewModel.setColor(ColorUtils.hsvToArgb(h, s, v), recordRecent = false)
                    },
                    onCommit = {
                        viewModel.setColor(ColorUtils.hsvToArgb(hue, sat, value), recordRecent = true)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .aspectRatio(1f)
                )
            }

            ColorTab.SLIDERS -> {
                val r = android.graphics.Color.red(viewModel.activeColor)
                val g = android.graphics.Color.green(viewModel.activeColor)
                val b = android.graphics.Color.blue(viewModel.activeColor)

                ColorSliderRow("Hue", hue, 0f..360f, "${hue.roundToInt()}°", Color.hsv(hue, 0.9f, 1f)) {
                    hue = it
                    viewModel.setColor(ColorUtils.hsvToArgb(hue, sat, value), recordRecent = false)
                }
                ColorSliderRow("Saturation", sat, 0f..1f, "${(sat * 100).roundToInt()}%", Color.hsv(hue, sat, 1f)) {
                    sat = it
                    viewModel.setColor(ColorUtils.hsvToArgb(hue, sat, value), recordRecent = false)
                }
                ColorSliderRow("Brightness", value, 0f..1f, "${(value * 100).roundToInt()}%", Color(viewModel.activeColor)) {
                    value = it
                    viewModel.setColor(ColorUtils.hsvToArgb(hue, sat, value), recordRecent = false)
                }
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = FzColors.Hairline)
                Spacer(modifier = Modifier.height(6.dp))
                ColorSliderRow("Red", r.toFloat(), 0f..255f, "$r", Color(0xFFEF4444)) {
                    viewModel.setColor(android.graphics.Color.rgb(it.roundToInt(), g, b), recordRecent = false)
                }
                ColorSliderRow("Green", g.toFloat(), 0f..255f, "$g", Color(0xFF22C55E)) {
                    viewModel.setColor(android.graphics.Color.rgb(r, it.roundToInt(), b), recordRecent = false)
                }
                ColorSliderRow("Blue", b.toFloat(), 0f..255f, "$b", Color(0xFF3B82F6)) {
                    viewModel.setColor(android.graphics.Color.rgb(r, g, it.roundToInt()), recordRecent = false)
                }
            }

            ColorTab.PALETTES -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Saved Palettes", color = FzColors.TextSecondary, fontSize = 12.sp)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(FzColors.AccentSky.copy(alpha = 0.16f))
                            .clickable {
                                newPaletteName = ""
                                showNewPaletteDialog = true
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = FzColors.AccentSky, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("New", color = FzColors.AccentSky, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 310.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(viewModel.palettes, key = { it.id }) { palette ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FzColors.PanelSurfaceElevated)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = palette.name,
                                    color = FzColors.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "+ Save Current",
                                    color = FzColors.AccentSky,
                                    fontSize = 11.sp,
                                    modifier = Modifier.clickable {
                                        viewModel.addColorToPalette(palette.id, viewModel.activeColor)
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))

                            // Clean 5-column swatch grid
                            val rows = palette.colors.chunked(5)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                rows.forEachIndexed { rowIdx, rowColors ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        rowColors.forEachIndexed { colIdx, cInt ->
                                            val absIdx = rowIdx * 5 + colIdx
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(28.dp)
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(Color(cInt))
                                                    .border(
                                                        width = if (viewModel.activeColor == cInt) 2.dp else 1.dp,
                                                        color = if (viewModel.activeColor == cInt) Color.White else FzColors.Hairline,
                                                        shape = RoundedCornerShape(7.dp)
                                                    )
                                                    .combinedClickable(
                                                        onClick = { viewModel.setColor(cInt) },
                                                        onLongClick = {
                                                            viewModel.removeColorFromPalette(palette.id, absIdx)
                                                        }
                                                    )
                                            )
                                        }
                                        repeat(5 - rowColors.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Colors Strip
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = FzColors.Hairline)
        Spacer(modifier = Modifier.height(8.dp))
        Text("Recent", color = FzColors.TextMuted, fontSize = 11.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            viewModel.recentColors.take(9).forEach { c ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(c))
                        .border(
                            1.dp,
                            if (viewModel.activeColor == c) Color.White else FzColors.PanelBorder,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { viewModel.setColor(c) }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Tip: Drag the top-right color circle onto the canvas to ColorDrop fill.",
            color = FzColors.TextMuted,
            fontSize = 11.sp
        )
    }

    if (showHexDialog) {
        AlertDialog(
            onDismissRequest = { showHexDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Enter Hex Color", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { hexInput = it },
                    singleLine = true,
                    label = { Text("#RRGGBB") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ColorUtils.parseHexOrNull(hexInput)?.let { viewModel.setColor(it) }
                    showHexDialog = false
                }) { Text("Apply", color = FzColors.AccentSky) }
            },
            dismissButton = {
                TextButton(onClick = { showHexDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }

    if (showNewPaletteDialog) {
        AlertDialog(
            onDismissRequest = { showNewPaletteDialog = false },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("New Palette", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newPaletteName,
                    onValueChange = { newPaletteName = it },
                    singleLine = true,
                    label = { Text("Palette name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.createPalette(newPaletteName)
                    showNewPaletteDialog = false
                }) { Text("Create", color = FzColors.AccentSky) }
            },
            dismissButton = {
                TextButton(onClick = { showNewPaletteDialog = false }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun ColorSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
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
            modifier = Modifier.height(28.dp)
        )
    }
}

/**
 * Interactive Procreate-style HSV Color Disc:
 * Outer 360° Hue Ring + Inner Saturation/Brightness Square.
 */
@Composable
private fun ProcreateColorDisc(
    hue: Float,
    sat: Float,
    value: Float,
    onChange: (Float, Float, Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    var dragTarget by remember { mutableStateOf(0) } // 1 = ring, 2 = sv square
    val hueColors = remember {
        listOf(
            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
        )
    }

    fun handlePoint(pos: Offset, size: Size, isStart: Boolean) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val outerR = minOf(cx, cy) - 6f
        val ringThickness = outerR * 0.21f
        val innerR = outerR - ringThickness
        val svHalf = innerR * 0.68f

        val dx = pos.x - cx
        val dy = pos.y - cy
        val dist = hypot(dx, dy)

        if (isStart) {
            dragTarget = if (dist >= innerR - 6f) 1 else 2
        }

        if (dragTarget == 1) {
            var angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            if (angleDeg < 0f) angleDeg += 360f
            onChange(angleDeg, sat, value)
        } else if (dragTarget == 2) {
            val s = ((pos.x - (cx - svHalf)) / (svHalf * 2f)).coerceIn(0f, 1f)
            val v = (1f - (pos.y - (cy - svHalf)) / (svHalf * 2f)).coerceIn(0f, 1f)
            onChange(hue, s, v)
        }
    }

    Canvas(
        modifier = modifier
            .pointerInput(hue, sat, value) {
                detectTapGestures { offset ->
                    handlePoint(offset, Size(size.width.toFloat(), size.height.toFloat()), true)
                    onCommit()
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        handlePoint(offset, Size(size.width.toFloat(), size.height.toFloat()), true)
                    },
                    onDragEnd = {
                        dragTarget = 0
                        onCommit()
                    },
                    onDragCancel = { dragTarget = 0 },
                    onDrag = { change, _ ->
                        change.consume()
                        handlePoint(change.position, Size(size.width.toFloat(), size.height.toFloat()), false)
                    }
                )
            }
    ) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val outerR = minOf(cx, cy) - 6f
        val ringThickness = outerR * 0.21f
        val midRingR = outerR - ringThickness * 0.5f
        val innerR = outerR - ringThickness
        val svHalf = innerR * 0.68f

        // Outer Hue Ring
        drawCircle(
            brush = Brush.sweepGradient(hueColors, center = Offset(cx, cy)),
            radius = midRingR,
            center = Offset(cx, cy),
            style = Stroke(width = ringThickness)
        )

        // Hue indicator knob
        val hueRad = Math.toRadians(hue.toDouble())
        val hx = cx + midRingR * cos(hueRad).toFloat()
        val hy = cy + midRingR * sin(hueRad).toFloat()
        drawCircle(Color.Black.copy(alpha = 0.45f), radius = ringThickness * 0.46f, center = Offset(hx, hy))
        drawCircle(Color.hsv(hue, 1f, 1f), radius = ringThickness * 0.38f, center = Offset(hx, hy))
        drawCircle(Color.White, radius = ringThickness * 0.40f, center = Offset(hx, hy), style = Stroke(width = 3f))

        // Inner SV Square
        val svLeft = cx - svHalf
        val svTop = cy - svHalf
        val svSize = svHalf * 2f
        val pureHueColor = Color.hsv(hue, 1f, 1f)

        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.White, pureHueColor),
                startX = svLeft,
                endX = svLeft + svSize
            ),
            topLeft = Offset(svLeft, svTop),
            size = Size(svSize, svSize),
            cornerRadius = CornerRadius(12f, 12f)
        )
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startY = svTop,
                endY = svTop + svSize
            ),
            topLeft = Offset(svLeft, svTop),
            size = Size(svSize, svSize),
            cornerRadius = CornerRadius(12f, 12f)
        )
        drawRoundRect(
            color = FzColors.PanelBorder,
            topLeft = Offset(svLeft, svTop),
            size = Size(svSize, svSize),
            cornerRadius = CornerRadius(12f, 12f),
            style = Stroke(width = 1.5f)
        )

        // SV picker reticle
        val sx = svLeft + sat * svSize
        val sy = svTop + (1f - value) * svSize
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = 12f, center = Offset(sx, sy), style = Stroke(width = 4f))
        drawCircle(Color.White, radius = 10f, center = Offset(sx, sy), style = Stroke(width = 2.5f))
    }
}
