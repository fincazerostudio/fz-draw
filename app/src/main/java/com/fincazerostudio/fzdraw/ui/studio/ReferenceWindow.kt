package com.fincazerostudio.fzdraw.ui.studio

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import kotlin.math.roundToInt

/** A small floating window with a photo to look at while drawing. Drag the title to move it, the corner to resize. */
@Composable
fun ReferenceWindow(photo: Bitmap, onClose: () -> Unit) {
    val image = remember(photo) { photo.asImageBitmap() }
    var position by remember { mutableStateOf(Offset(24f, 24f)) }
    var widthDp by remember { mutableFloatStateOf(260f) }
    var zoom by remember(photo) { mutableFloatStateOf(1f) }
    var pan by remember(photo) { mutableStateOf(Offset.Zero) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val areaW = constraints.maxWidth.toFloat()
        val areaH = constraints.maxHeight.toFloat()
        // Always leave part of the title bar reachable
        val x = position.x.coerceIn(0f, (areaW - 120f).coerceAtLeast(0f))
        val y = position.y.coerceIn(0f, (areaH - 80f).coerceAtLeast(0f))

        Column(
            modifier = Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .width(widthDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(FzColors.PanelSurface)
                .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(10.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .background(FzColors.MenuBarBg)
                    .pointerInput(areaW, areaH) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            position = Offset(
                                (position.x + drag.x).coerceIn(0f, (areaW - 120f).coerceAtLeast(0f)),
                                (position.y + drag.y).coerceIn(0f, (areaH - 80f).coerceAtLeast(0f))
                            )
                        }
                    }
                    .padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Reference", color = FzColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier.size(34.dp).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, "Close reference photo", tint = FzColors.TextPrimary, modifier = Modifier.size(17.dp))
                }
            }
            val ratio = photo.height.toFloat() / photo.width.coerceAtLeast(1)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((widthDp * ratio).coerceIn(80f, 560f).dp)
                    .clipToBounds()
                    .pointerInput(photo) {
                        detectTransformGestures { _, drag, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 8f)
                            val limitX = size.width * (zoom - 1f) / 2f
                            val limitY = size.height * (zoom - 1f) / 2f
                            pan = Offset(
                                (pan.x + drag.x).coerceIn(-limitX, limitX),
                                (pan.y + drag.y).coerceIn(-limitY, limitY)
                            )
                        }
                    }
            ) {
                Image(
                    bitmap = image,
                    contentDescription = "Reference photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(34.dp)
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                widthDp = (widthDp + drag.x / density).coerceIn(150f, 640f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull, "Resize",
                        tint = FzColors.TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(FzColors.MenuBarBg.copy(alpha = 0.7f))
                            .padding(3.dp)
                            .size(14.dp)
                    )
                }
            }
        }
    }
}
