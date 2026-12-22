package com.fincazerostudio.fzdraw.model

enum class DrawingTool {
    BRUSH,
    SMUDGE,
    ERASER,
    EYEDROPPER
}

enum class BrushKind {
    PENCIL_6B,
    STUDIO_INK,
    TECHNICAL_PEN,
    SOFT_AIRBRUSH,
    ROUND_PAINT,
    WATERCOLOR_WASH,
    CALLIGRAPHY_NIB,
    CHISEL_MARKER
}

data class BrushPreset(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val kind: BrushKind,
    val defaultSize: Float,
    val minSize: Float,
    val maxSize: Float,
    val defaultOpacity: Float,
    val spacing: Float,            // Fraction of brush diameter between stamps (0.04..0.5)
    val streamline: Float,         // 0f = raw, 0.85f = strong stroke smoothing
    val pressureSizeStrength: Float,    // 0..1 how strongly pressure scales radius
    val pressureOpacityStrength: Float, // 0..1 how strongly pressure scales alpha
    val tiltWidthMultiplier: Float,     // Extra width multiplier when stylus tilts
    val tiltSoftensOpacity: Float,      // Opacity attenuation on heavy tilt (pencil shading)
    val hardness: Float,           // 0 = ultra-soft radial, 1 = crisp edge
    val grainAmount: Float,        // 0..1 procedural paper/bristle texture
    val nibAspectRatio: Float = 1f,     // < 1f for flat/chisel calligraphy nibs
    val fixedNibAngleDeg: Float = 35f,  // Base nib angle for calligraphy/marker
    val scatter: Float = 0f        // Subtle organic jitter for pencil/watercolor
)

object BuiltInBrushes {
    val all: List<BrushPreset> = listOf(
        BrushPreset(
            id = "pencil_6b",
            name = "6B Pencil",
            category = "Sketching",
            description = "Textured graphite that widens and shades softly when tilted",
            kind = BrushKind.PENCIL_6B,
            defaultSize = 18f,
            minSize = 2f,
            maxSize = 140f,
            defaultOpacity = 0.88f,
            spacing = 0.08f,
            streamline = 0.22f,
            pressureSizeStrength = 0.55f,
            pressureOpacityStrength = 0.72f,
            tiltWidthMultiplier = 2.8f,
            tiltSoftensOpacity = 0.45f,
            hardness = 0.75f,
            grainAmount = 0.72f,
            scatter = 0.08f
        ),
        BrushPreset(
            id = "studio_ink",
            name = "Studio Ink",
            category = "Inking",
            description = "Crisp pressure-tapered ink pen with StreamLine smoothing",
            kind = BrushKind.STUDIO_INK,
            defaultSize = 22f,
            minSize = 1.5f,
            maxSize = 180f,
            defaultOpacity = 1.0f,
            spacing = 0.05f,
            streamline = 0.58f,
            pressureSizeStrength = 0.92f,
            pressureOpacityStrength = 0.08f,
            tiltWidthMultiplier = 1.15f,
            tiltSoftensOpacity = 0f,
            hardness = 0.96f,
            grainAmount = 0f
        ),
        BrushPreset(
            id = "technical_pen",
            name = "Technical Fineliner",
            category = "Inking",
            description = "Clean, consistent precision liner for linework and comics",
            kind = BrushKind.TECHNICAL_PEN,
            defaultSize = 8f,
            minSize = 1f,
            maxSize = 90f,
            defaultOpacity = 1.0f,
            spacing = 0.05f,
            streamline = 0.45f,
            pressureSizeStrength = 0.35f,
            pressureOpacityStrength = 0.05f,
            tiltWidthMultiplier = 1.0f,
            tiltSoftensOpacity = 0f,
            hardness = 0.98f,
            grainAmount = 0f
        ),
        BrushPreset(
            id = "soft_airbrush",
            name = "Soft Airbrush",
            category = "Airbrushing",
            description = "Silky radial falloff for smooth shading, glow, and gradients",
            kind = BrushKind.SOFT_AIRBRUSH,
            defaultSize = 95f,
            minSize = 8f,
            maxSize = 360f,
            defaultOpacity = 0.55f,
            spacing = 0.10f,
            streamline = 0.25f,
            pressureSizeStrength = 0.25f,
            pressureOpacityStrength = 0.90f,
            tiltWidthMultiplier = 1.4f,
            tiltSoftensOpacity = 0.2f,
            hardness = 0.05f,
            grainAmount = 0f
        ),
        BrushPreset(
            id = "round_paint",
            name = "Round Acrylic",
            category = "Painting",
            description = "Dense painterly brush with subtle bristle texture and buildup",
            kind = BrushKind.ROUND_PAINT,
            defaultSize = 48f,
            minSize = 4f,
            maxSize = 260f,
            defaultOpacity = 0.92f,
            spacing = 0.07f,
            streamline = 0.32f,
            pressureSizeStrength = 0.72f,
            pressureOpacityStrength = 0.45f,
            tiltWidthMultiplier = 1.55f,
            tiltSoftensOpacity = 0.15f,
            hardness = 0.78f,
            grainAmount = 0.32f
        ),
        BrushPreset(
            id = "watercolor_wash",
            name = "Watercolor Wash",
            category = "Painting",
            description = "Translucent layered pigment with soft wet-edge ring feel",
            kind = BrushKind.WATERCOLOR_WASH,
            defaultSize = 72f,
            minSize = 10f,
            maxSize = 320f,
            defaultOpacity = 0.38f,
            spacing = 0.11f,
            streamline = 0.28f,
            pressureSizeStrength = 0.65f,
            pressureOpacityStrength = 0.62f,
            tiltWidthMultiplier = 1.75f,
            tiltSoftensOpacity = 0.25f,
            hardness = 0.32f,
            grainAmount = 0.48f,
            scatter = 0.05f
        ),
        BrushPreset(
            id = "calligraphy_nib",
            name = "Calligraphy Nib",
            category = "Calligraphy",
            description = "Angled chisel nib with thick downstrokes and hairline upstrokes",
            kind = BrushKind.CALLIGRAPHY_NIB,
            defaultSize = 36f,
            minSize = 4f,
            maxSize = 200f,
            defaultOpacity = 1.0f,
            spacing = 0.04f,
            streamline = 0.62f,
            pressureSizeStrength = 0.68f,
            pressureOpacityStrength = 0.08f,
            tiltWidthMultiplier = 1.25f,
            tiltSoftensOpacity = 0f,
            hardness = 0.95f,
            grainAmount = 0f,
            nibAspectRatio = 0.24f,
            fixedNibAngleDeg = 35f
        ),
        BrushPreset(
            id = "chisel_marker",
            name = "Chisel Marker",
            category = "Inking",
            description = "Translucent alcohol-style marker that deepens on overlap",
            kind = BrushKind.CHISEL_MARKER,
            defaultSize = 54f,
            minSize = 8f,
            maxSize = 240f,
            defaultOpacity = 0.42f,
            spacing = 0.05f,
            streamline = 0.35f,
            pressureSizeStrength = 0.25f,
            pressureOpacityStrength = 0.30f,
            tiltWidthMultiplier = 1.35f,
            tiltSoftensOpacity = 0f,
            hardness = 0.90f,
            grainAmount = 0.08f,
            nibAspectRatio = 0.35f,
            fixedNibAngleDeg = 42f
        )
    )

    fun byId(id: String): BrushPreset = all.firstOrNull { it.id == id } ?: all[1]
}

data class ActiveBrushConfig(
    val preset: BrushPreset = BuiltInBrushes.all[1], // Studio Ink default
    val size: Float = BuiltInBrushes.all[1].defaultSize,
    val opacity: Float = BuiltInBrushes.all[1].defaultOpacity,
    val streamlineOverride: Float? = null,
    val pressureCurve: Float = 1.0f, // 0.5 = lighter touch needed, 1.0 = linear, 1.8 = firmer press
    val tiltEnabled: Boolean = true
) {
    val effectiveStreamline: Float
        get() = (streamlineOverride ?: preset.streamline).coerceIn(0f, 0.92f)
}
