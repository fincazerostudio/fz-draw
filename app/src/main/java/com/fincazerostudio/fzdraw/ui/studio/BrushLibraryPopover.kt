package com.fincazerostudio.fzdraw.ui.studio

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

@Composable
fun BrushLibraryPopover(
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val activeConfig = viewModel.currentToolBrushConfig
    val title = when (viewModel.activeTool) {
        DrawingTool.ERASER -> "Eraser Tip Library"
        DrawingTool.SMUDGE -> "Smudge Brush Library"
        else -> "Brush Library"
    }

    Column(
        modifier = modifier
            .width(340.dp)
            .heightIn(max = 580.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = FzColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = activeConfig.preset.category,
                color = FzColors.AccentSky,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(BuiltInBrushes.all, key = { it.id }) { preset ->
                val isSelected = activeConfig.preset.id == preset.id
                val previewBmp = remember(preset.id) {
                    viewModel.brushPreviews[preset.id]?.asImageBitmap()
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
                            width = 1.dp,
                            color = if (isSelected) FzColors.AccentSky else FzColors.Hairline,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { viewModel.selectBrushPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = preset.name,
                            color = if (isSelected) FzColors.TextPrimary else FzColors.TextPrimary.copy(alpha = 0.9f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = preset.category,
                            color = FzColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }

                    if (previewBmp != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Image(
                            bitmap = previewBmp,
                            contentDescription = preset.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                        )
                    }

                    Text(
                        text = preset.description,
                        color = FzColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        }

        if (viewModel.activeTool == DrawingTool.BRUSH) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = FzColors.Hairline)
            Spacer(modifier = Modifier.height(10.dp))

            // StreamLine smoothing slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("StreamLine Stabilization", color = FzColors.TextSecondary, fontSize = 12.sp)
                Text(
                    "${(viewModel.brushConfig.effectiveStreamline * 100f).roundToInt()}%",
                    color = FzColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Slider(
                value = viewModel.brushConfig.effectiveStreamline,
                onValueChange = { viewModel.updateBrushStreamline(it) },
                valueRange = 0f..0.90f,
                colors = SliderDefaults.colors(
                    thumbColor = FzColors.AccentSky,
                    activeTrackColor = FzColors.AccentSky,
                    inactiveTrackColor = FzColors.Hairline
                ),
                modifier = Modifier.height(30.dp)
            )

            // Tilt response toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pen Tilt Shading", color = FzColors.TextPrimary, fontSize = 12.sp)
                    Text(
                        "Widen & shade when tilting Lenovo Tab Pen",
                        color = FzColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = viewModel.brushConfig.tiltEnabled,
                    onCheckedChange = { viewModel.updateBrushTiltEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = FzColors.AccentSky
                    )
                )
            }
        }
    }
}
