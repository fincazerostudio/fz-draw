package com.fincazerostudio.fzdraw.model

import android.graphics.BlendMode
import android.graphics.Color
import java.util.UUID

enum class LayerBlendMode(val label: String, val psdKey: String, val androidBlendMode: BlendMode) {
    NORMAL("Normal", "norm", BlendMode.SRC_OVER),
    MULTIPLY("Multiply", "mul ", BlendMode.MULTIPLY),
    SCREEN("Screen", "scrn", BlendMode.SCREEN),
    OVERLAY("Overlay", "over", BlendMode.OVERLAY),
    SOFT_LIGHT("Soft Light", "sLit", BlendMode.SOFT_LIGHT),
    HARD_LIGHT("Hard Light", "hLit", BlendMode.HARD_LIGHT),
    DARKEN("Darken", "dark", BlendMode.DARKEN),
    LIGHTEN("Lighten", "lite", BlendMode.LIGHTEN),
    ADD("Linear Dodge (Add)", "lddg", BlendMode.PLUS),
    COLOR_BURN("Color Burn", "idiv", BlendMode.COLOR_BURN),
    COLOR_DODGE("Color Dodge", "div ", BlendMode.COLOR_DODGE),
    DIFFERENCE("Difference", "diff", BlendMode.DIFFERENCE),
    EXCLUSION("Exclusion", "smud", BlendMode.EXCLUSION),
    HUE("Hue", "hue ", BlendMode.HUE),
    COLOR("Color", "colr", BlendMode.COLOR),
    LUMINOSITY("Luminosity", "lum ", BlendMode.LUMINOSITY);

    companion object {
        fun fromName(name: String): LayerBlendMode =
            entries.firstOrNull { it.name == name } ?: NORMAL

        fun fromPsdKey(key: String): LayerBlendMode =
            entries.firstOrNull { it.psdKey == key } ?: NORMAL
    }
}

data class LayerState(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Layer 1",
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val blendMode: LayerBlendMode = LayerBlendMode.NORMAL,
    val alphaLock: Boolean = false,
    val clippingMask: Boolean = false,
    val locked: Boolean = false,
    val hasMask: Boolean = false,
    val maskEnabled: Boolean = true,
    val editingMask: Boolean = false,
    val style: LayerStyle = LayerStyle(),
    val groupId: String? = null,
    /** Set while this layer is still editable text. Painting on it turns it into normal pixels. */
    val text: TextLayerData? = null
)

/** A folder in the layer list. Its layers always sit next to each other in the stack. */
data class LayerGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Folder",
    val visible: Boolean = true,
    val opacity: Float = 1f,
    val collapsed: Boolean = false
)

/** What a text layer says, and how it's placed: [matrix] is the 9 numbers of an Android Matrix. */
data class TextLayerData(
    val text: String,
    val color: Int,
    val config: TextToolConfig,
    val matrix: List<Float>
) {
    val layerName: String get() = "T: ${text.replace('\n', ' ').take(18)}"
}

data class CanvasPreset(
    val name: String,
    val subtitle: String,
    val width: Int,
    val height: Int
)

object CanvasPresets {
    val all = listOf(
        CanvasPreset("Idea Tab Screen", "2560 × 1600 · Native 2.5K", 2560, 1600),
        CanvasPreset("Square Studio", "2048 × 2048 · Social & Icons", 2048, 2048),
        CanvasPreset("Portrait 2.5K", "1600 × 2560 · Character Art", 1600, 2560),
        CanvasPreset("HD Photo", "1920 × 1200 · Fast & Light", 1920, 1200),
        CanvasPreset("Print Poster", "2100 × 2970 · A4 Ratio", 2100, 2970),
        CanvasPreset("4K Widescreen", "3840 × 2160 · Ultra Detail", 3840, 2160)
    )
}

data class ProjectSummary(
    val id: String,
    val title: String,
    val width: Int,
    val height: Int,
    val layerCount: Int,
    val updatedAt: Long,
    val thumbnailPath: String? = null,
    val backgroundColor: Int = Color.WHITE
)
