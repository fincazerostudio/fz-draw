package com.fincazerostudio.fzdraw.model

import android.graphics.Color

enum class DrawingTool(val label: String, val shortcut: String) {
    MOVE("Move Tool", "V"),
    MARQUEE_RECT("Rectangular Marquee", "M"),
    MARQUEE_ELLIPSE("Elliptical Marquee", "M"),
    LASSO("Lasso Tool", "L"),
    POLY_LASSO("Polygonal Lasso", "L"),
    SELECTION_BRUSH("Selection Brush", "L"),
    MAGIC_WAND("Magic Wand", "W"),
    CROP("Crop Tool", "C"),
    EYEDROPPER("Eyedropper Tool", "I"),
    RULER("Ruler Tool", "I"),
    SPOT_HEAL("Spot Healing Brush", "J"),
    CLONE_STAMP("Clone Stamp", "S"),
    BRUSH("Brush Tool", "B"),
    PIXEL_PENCIL("Pixel Pencil", "B"),
    COLOR_REPLACEMENT("Color Replacement", "B"),
    MIXER_BRUSH("Mixer Brush", "B"),
    HISTORY_BRUSH("History Brush", "Y"),
    ERASER("Eraser Tool", "E"),
    BACKGROUND_ERASER("Background Eraser", "E"),
    MAGIC_ERASER("Magic Eraser", "E"),
    GRADIENT("Gradient Tool", "G"),
    FILL_BUCKET("Paint Bucket", "G"),
    BLUR_BRUSH("Blur Tool", "R"),
    SHARPEN_BRUSH("Sharpen Tool", "R"),
    SMUDGE("Smudge Tool", "R"),
    LIQUIFY("Liquify", "R"),
    DODGE("Dodge Tool", "O"),
    BURN("Burn Tool", "O"),
    SPONGE("Sponge Tool", "O"),
    PEN("Pen Tool", "P"),
    TEXT("Horizontal Type", "T"),
    SHAPE("Shape Tool", "U"),
    HAND("Hand Tool", "H"),
    ROTATE_VIEW("Rotate View Tool", "R"),
    ZOOM("Zoom Tool", "Z");

    val isPixelBrushTool: Boolean
        get() = this == BRUSH || this == PIXEL_PENCIL ||
            this == COLOR_REPLACEMENT || this == MIXER_BRUSH ||
            this == HISTORY_BRUSH ||
            this == ERASER || this == BACKGROUND_ERASER ||
            this == SELECTION_BRUSH ||
            this == SMUDGE || this == CLONE_STAMP || this == SPOT_HEAL ||
            this == DODGE || this == BURN || this == SPONGE ||
            this == BLUR_BRUSH || this == SHARPEN_BRUSH || this == LIQUIFY
}

enum class LiquifyMode(val label: String) {
    PUSH("Push"),
    BLOAT("Bloat"),
    PINCH("Pinch"),
    TWIRL("Twirl")
}

/**
 * Authentic Adobe Photoshop + PhotoCraft vertical toolbar slot grouping (18 slots = 9 clean 2-col rows).
 */
data class PhotoshopToolSlot(
    val id: String,
    val tools: List<DrawingTool>
)

object PhotoshopToolbarSlots {
    val all: List<PhotoshopToolSlot> = listOf(
        PhotoshopToolSlot("move", listOf(DrawingTool.MOVE)),
        PhotoshopToolSlot("marquee", listOf(DrawingTool.MARQUEE_RECT, DrawingTool.MARQUEE_ELLIPSE)),
        PhotoshopToolSlot("lasso", listOf(DrawingTool.LASSO, DrawingTool.POLY_LASSO, DrawingTool.SELECTION_BRUSH)),
        PhotoshopToolSlot("wand", listOf(DrawingTool.MAGIC_WAND)),
        PhotoshopToolSlot("crop", listOf(DrawingTool.CROP)),
        PhotoshopToolSlot("eyedropper", listOf(DrawingTool.EYEDROPPER, DrawingTool.RULER)),
        PhotoshopToolSlot("heal", listOf(DrawingTool.SPOT_HEAL, DrawingTool.CLONE_STAMP)),
        PhotoshopToolSlot("brush", listOf(DrawingTool.BRUSH, DrawingTool.PIXEL_PENCIL, DrawingTool.COLOR_REPLACEMENT, DrawingTool.MIXER_BRUSH)),
        PhotoshopToolSlot("history_brush", listOf(DrawingTool.HISTORY_BRUSH)),
        PhotoshopToolSlot("eraser", listOf(DrawingTool.ERASER, DrawingTool.BACKGROUND_ERASER, DrawingTool.MAGIC_ERASER)),
        PhotoshopToolSlot("fill", listOf(DrawingTool.GRADIENT, DrawingTool.FILL_BUCKET)),
        PhotoshopToolSlot("focus", listOf(DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH, DrawingTool.SMUDGE, DrawingTool.LIQUIFY)),
        PhotoshopToolSlot("toning", listOf(DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE)),
        PhotoshopToolSlot("pen", listOf(DrawingTool.PEN)),
        PhotoshopToolSlot("type", listOf(DrawingTool.TEXT)),
        PhotoshopToolSlot("shape", listOf(DrawingTool.SHAPE)),
        PhotoshopToolSlot("hand", listOf(DrawingTool.HAND, DrawingTool.ROTATE_VIEW)),
        PhotoshopToolSlot("zoom", listOf(DrawingTool.ZOOM))
    )

    /** The short list shown in Simple mode. */
    val simple: List<PhotoshopToolSlot> = listOf(
        DrawingTool.BRUSH, DrawingTool.ERASER, DrawingTool.SMUDGE, DrawingTool.FILL_BUCKET,
        DrawingTool.EYEDROPPER, DrawingTool.LASSO, DrawingTool.MOVE, DrawingTool.TEXT
    ).map { PhotoshopToolSlot("simple_${it.name}", listOf(it)) }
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
    TRIANGLE("Triangle"),
    POLYGON("Polygon"),
    STAR("Star"),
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

enum class SpongeMode(val label: String) {
    SATURATE("Saturate"),
    DESATURATE("Desaturate")
}

data class ShapeToolConfig(
    val kind: ShapeKind = ShapeKind.RECTANGLE,
    val fillEnabled: Boolean = true,
    val strokeEnabled: Boolean = true,
    val strokeWidth: Float = 8f,
    val cornerRadius: Float = 28f,
    val polygonSides: Int = 6,
    val starInnerRatio: Float = 0.45f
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

/**
 * Bezier anchor node for Photoshop-style Pen Tool (P).
 */
data class PenAnchorPoint(
    val x: Float,
    val y: Float,
    val inHandleX: Float = x,
    val inHandleY: Float = y,
    val outHandleX: Float = x,
    val outHandleY: Float = y
)

/**
 * Live Ruler measurement result for Ruler Tool (I).
 */
data class RulerMeasurement(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val distancePx: Float,
    val angleDeg: Float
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
    val outerGlowColor: Int = 0xFF2680EB.toInt(),
    val outerGlowRadius: Float = 22f,
    val outerGlowOpacity: Float = 0.75f,
    val innerShadowEnabled: Boolean = false,
    val innerShadowColor: Int = Color.BLACK,
    val innerShadowRadius: Float = 16f,
    val innerShadowOpacity: Float = 0.55f,
    val colorOverlayEnabled: Boolean = false,
    val colorOverlayColor: Int = 0xFF2680EB.toInt(),
    val colorOverlayOpacity: Float = 0.65f
) {
    val hasAnyEffect: Boolean
        get() = dropShadowEnabled || strokeEnabled || outerGlowEnabled || innerShadowEnabled || colorOverlayEnabled
}

data class ImageAdjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val exposure: Float = 0f,
    val hueShift: Float = 0f,
    val saturation: Float = 0f,
    val lightness: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val blackPoint: Float = 0f,
    val whitePoint: Float = 1f,
    val gamma: Float = 1f,
    val blurRadius: Int = 0,
    val sharpenAmount: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val posterizeLevels: Int = 0
) {
    val isIdentity: Boolean
        get() = brightness == 0f && contrast == 0f && exposure == 0f &&
            hueShift == 0f && saturation == 0f && lightness == 0f &&
            warmth == 0f && tint == 0f && blackPoint == 0f &&
            whitePoint == 1f && gamma == 1f && blurRadius == 0 &&
            sharpenAmount == 0f && vignette == 0f && grain == 0f &&
            posterizeLevels == 0
}
