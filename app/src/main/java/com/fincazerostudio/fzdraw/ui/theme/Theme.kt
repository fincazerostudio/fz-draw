package com.fincazerostudio.fzdraw.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object FzColors {
    val CanvasBackdrop = Color(0xFF121215)
    val PanelSurface = Color(0xF01B1C21)
    val PanelSurfaceElevated = Color(0xFF23252C)
    val PanelBorder = Color(0xFF32343E)
    val Hairline = Color(0xFF282A33)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFFA1A6B5)
    val TextMuted = Color(0xFF6B7180)
    val AccentSky = Color(0xFF38BDF8)
    val AccentAmber = Color(0xFFF59E0B)
    val Danger = Color(0xFFEF4444)
    val Success = Color(0xFF22C55E)
}

private val DarkStudioColorScheme = darkColorScheme(
    primary = FzColors.AccentSky,
    onPrimary = Color(0xFF0A141A),
    secondary = FzColors.AccentAmber,
    onSecondary = Color(0xFF1A1205),
    background = FzColors.CanvasBackdrop,
    onBackground = FzColors.TextPrimary,
    surface = FzColors.PanelSurface,
    onSurface = FzColors.TextPrimary,
    surfaceVariant = FzColors.PanelSurfaceElevated,
    onSurfaceVariant = FzColors.TextSecondary,
    outline = FzColors.PanelBorder,
    error = FzColors.Danger
)

@Composable
fun FzDrawTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkStudioColorScheme,
        content = content
    )
}
