package com.fincazerostudio.fzdraw.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Authentic Adobe Photoshop CC Dark Workspace palette.
 */
object FzColors {
    val CanvasBackdrop = Color(0xFF1E1E1E)      // Photoshop pasteboard surround
    val MenuBarBg = Color(0xFF2B2B2B)           // Photoshop top menu bar
    val OptionsBarBg = Color(0xFF323232)        // Photoshop contextual options bar
    val ToolbarBg = Color(0xFF2D2D2D)           // Photoshop left vertical tool dock
    val PanelSurface = Color(0xFF2C2C2C)        // Photoshop right docked panels
    val PanelSurfaceElevated = Color(0xFF383838)// Active rows / inputs / menus
    val ToolActiveBg = Color(0xFF474747)        // Selected tool bevel
    val PanelBorder = Color(0xFF454545)         // Crisp Adobe panel border
    val Hairline = Color(0xFF1A1A1A)            // Deep Adobe dark separator line
    val TextPrimary = Color(0xFFEBEBEB)
    val TextSecondary = Color(0xFFB5B5B5)
    val TextMuted = Color(0xFF828282)
    val AccentSky = Color(0xFF2680EB)           // Signature Adobe Blue
    val AccentAmber = Color(0xFFF59E0B)         // Quick Mask / fx / warning accent
    val QuickMaskRed = Color(0xFFE53935)
    val Danger = Color(0xFFE34850)
    val Success = Color(0xFF2D9D78)
}

private val DarkStudioColorScheme = darkColorScheme(
    primary = FzColors.AccentSky,
    onPrimary = Color.White,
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
