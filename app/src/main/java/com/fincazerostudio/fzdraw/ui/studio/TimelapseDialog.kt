package com.fincazerostudio.fzdraw.ui.studio

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.engine.Timelapse
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun TimelapseDialog(viewModel: StudioViewModel, frames: List<File>) {
    var index by remember(frames) { mutableIntStateOf(0) }
    var playing by remember(frames) { mutableStateOf(frames.isNotEmpty()) }
    var picture by remember(frames) { mutableStateOf<ImageBitmap?>(null) }
    var confirmErase by remember { mutableStateOf(false) }

    LaunchedEffect(frames, index) {
        val file = frames.getOrNull(index) ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.absolutePath) }?.let { picture = it.asImageBitmap() }
    }
    LaunchedEffect(frames, playing) {
        while (playing && index < frames.lastIndex) {
            delay(1000L / Timelapse.framesPerSecond(frames.size))
            index = (index + 1).coerceAtMost(frames.lastIndex)
        }
        playing = false
    }

    AlertDialog(
        onDismissRequest = { viewModel.closeTimelapse() },
        containerColor = FzColors.PanelSurfaceElevated,
        title = { Text("Time-lapse", color = FzColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(300.dp).background(FzColors.CanvasBackdrop),
                    contentAlignment = Alignment.Center
                ) {
                    val current = picture
                    if (current != null) {
                        Image(current, "Time-lapse frame", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    } else if (frames.isEmpty()) {
                        Text("Nothing recorded yet. Draw something first!", color = FzColors.TextMuted, fontSize = 13.sp)
                    }
                }
                if (frames.size > 1) {
                    Slider(
                        value = index.toFloat(),
                        onValueChange = { playing = false; index = it.roundToInt() },
                        valueRange = 0f..frames.lastIndex.toFloat()
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Record while I draw", color = FzColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = viewModel.preferences.recordTimelapse,
                        onCheckedChange = { on -> viewModel.updatePreferences { it.copy(recordTimelapse = on) } }
                    )
                }
                if (frames.isNotEmpty()) {
                    Row {
                        TextButton(onClick = {
                            if (!playing && index >= frames.lastIndex) index = 0
                            playing = !playing
                        }) { Text(if (playing) "Pause" else "Play", color = FzColors.AccentSky) }
                        TextButton(onClick = {
                            if (confirmErase) viewModel.eraseTimelapse() else confirmErase = true
                        }) { Text(if (confirmErase) "Tap again to erase" else "Erase recording", color = FzColors.Danger) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.exportTimelapse() }, enabled = frames.size > 1) {
                Text("Save video", color = if (frames.size > 1) FzColors.AccentSky else FzColors.TextMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.closeTimelapse() }) { Text("Close", color = FzColors.TextSecondary) }
        }
    )
}
