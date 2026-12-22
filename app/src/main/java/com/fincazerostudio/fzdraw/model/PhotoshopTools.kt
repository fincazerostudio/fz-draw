package com.fincazerostudio.fzdraw.model

import android.graphics.Color

enum class DrawingTool(val label: String, val shortcut: String) {
    MOVE("Move / Transform", "V"),
    MARQUEE_RECT("Rect Marquee", "M"),
    MARQUEE_ELLIPSE("Ellipse Marquee", "M"),
    LASSO("Lasso Select", "L"),
    MAGIC_WAND("Magic Wand", "W"),
    CROP("Crop Canvas", "C"),
    BRUSH("Brush", "B"),
    ERASER("Eraser", "E"),
    SMUDGE("Smudge", "S"),
    FILL_BUCKET("Paint Bucket", "G"),
    GRADIENT("Gradient", "G"),
    SHAPE("Shape", "U"),
    TEXT("Type", "T"),
    EYEDROPPER("Eyedropper", "I")
}

enum class SelectionCombineMode(val label: String) {
    REPLACE("New"),
    ADD("Add"),
    SUBTRACT("Sub")
}

enum class ShapeKind(val label: String) {
    RECTANGLE("Rect"),
    ROUNDED_RECT("Rounded"),
    ELLIPSE("Ellipse"),
    LINE("Line"),
    ARROW("Arrow")
}

enum class GradientKind(val label: String) {
    LINEAR("Linear"),
    RADIAL("Radial")
}

enum class TextFontStyle(val label: String) {
    SANS("Sans"),
    SERIF("Serif"),
    MONO("Mono")
}

data class ShapeToolConfig(
    val kind: ShapeKind = ShapeKind.RECTANGLE,
    val fillEnabled: Boolean = true,
    val strokeEnabled: Boolean = true,
    val strokeWidth: Float = 8f,
    val cornerRadius: Float = 28f
)

data class GradientToolConfig(
    val kind: GradientKind = GradientKind.LINEAR,
    val toTransparent: Boolean = false
)

data class TextToolConfig(
    val fontStyle: TextFontStyle = TextFontStyle.SANS,
    val sizePx: Float = 96f,
    val bold: Boolean = true,
    val italic: Boolean = false
)

data class LayerStyle(
    val dropShadowEnabled: Boolean = false,
    val dropShadowColor: Int = Color.BLACK,
    val dropShadowOpacity: Float = 0.55f,
    val dropShadowBlur: Float = 18f,
    val dropShadowOffsetX: Float = 10f,
    val dropShadowOffsetY: Float = 14f,
    val strokeEnabled: Boolean = false,
    val strokeColor: Int = Color.WHITE,
    val strokeWidth: Float = 8f,
    val outerGlowEnabled: Boolean = false,
    val outerGlowColor: Int = 0xFF38BDF8.toInt(),
    val outerGlowRadius: Float = 22f,
    val outerGlowOpacity: Float = 0.75f
) {
    val hasAnyEffect: Boolean
        get() = dropShadowEnabled || strokeEnabled || outerGlowEnabled
}

data class ImageAdjustments(
    val brightness: Float = 0f,     // -1f..1f
    val contrast: Float = 0f,       // -1f..1f
    val exposure: Float = 0f,       // -2f..2f (EV stops)
    val hueShift: Float = 0f,       // -180f..180f deg
    val saturation: Float = 0f,     // -1f..1f
    val lightness: Float = 0f,      // -1f..1f
    val warmth: Float = 0f,         // -1f..1f
    val tint: Float = 0f,           // -1f..1f
    val blackPoint: Float = 0f,     // 0f..0.45f
    val whitePoint: Float = 1f,     // 0.55f..1f
    val gamma: Float = 1f,          // 0.3f..2.5f
    val blurRadius: Int = 0,        // 0..45 px (StackBlur)
    val sharpenAmount: Float = 0f,  // 0f..2f
    val vignette: Float = 0f,       // 0f..1f
    val grain: Float = 0f           // 0f..0.5f
) {
    val isIdentity: Boolean
        get() = brightness == 0f && contrast == 0f && exposure == 0f &&
            hueShift == 0f && saturation == 0f && lightness == 0f &&
            warmth == 0f && tint == 0f && blackPoint == 0f &&
            whitePoint == 1f && gamma == 1f && blurRadius == 0 &&
            sharpenAmount == 0f && vignette == 0f && grain == 0f
}
