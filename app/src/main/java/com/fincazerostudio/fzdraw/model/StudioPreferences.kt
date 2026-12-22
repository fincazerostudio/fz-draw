package com.fincazerostudio.fzdraw.model

enum class Handedness {
    RIGHT_HANDED, // Side sliders on the left edge (Procreate default)
    LEFT_HANDED   // Side sliders on the right edge
}

enum class DrawingGuideMode(val label: String) {
    NONE("Off"),
    GRID_2D("2D Grid"),
    SYMMETRY_VERTICAL("Vertical Symmetry"),
    SYMMETRY_HORIZONTAL("Horizontal Symmetry"),
    SYMMETRY_QUADRANT("Quadrant Symmetry"),
    SYMMETRY_RADIAL("Radial Symmetry (8x)")
}

data class StudioPreferences(
    val handedness: Handedness = Handedness.RIGHT_HANDED,
    val stylusOnlyDrawing: Boolean = true, // True hardware palm rejection for Lenovo Tab Pen
    val quickShapeEnabled: Boolean = true,
    val showHoverCursor: Boolean = true,
    val pressureCurve: Float = 1.0f, // 0.6 = soft touch, 1.0 = balanced, 1.6 = firm press
    val gridSpacingPx: Int = 128,
    val guideOpacity: Float = 0.35f,
    val colorDropThreshold: Float = 0.16f // 0..0.75 flood fill color tolerance
)
