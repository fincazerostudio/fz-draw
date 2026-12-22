package com.fincazerostudio.fzdraw.model

import android.graphics.BlendMode
import android.graphics.Color
import java.util.UUID

enum class LayerBlendMode(val label: String, val androidBlendMode: BlendMode) {
    NORMAL("Normal", BlendMode.SRC_OVER),
    MULTIPLY("Multiply", BlendMode.MULTIPLY),
    SCREEN("Screen", BlendMode.SCREEN),
    OVERLAY("Overlay", BlendMode.OVERLAY),
    SOFT_LIGHT("Soft Light", BlendMode.SOFT_LIGHT),
    DARKEN("Darken", BlendMode.DARKEN),
    LIGHTEN("Lighten", BlendMode.LIGHTEN),
    ADD("Add", BlendMode.PLUS),
    COLOR_BURN("Color Burn", BlendMode.COLOR_BURN),
    COLOR_DODGE("Color Dodge", BlendMode.COLOR_DODGE),
    DIFFERENCE("Difference", BlendMode.DIFFERENCE);

    companion object {
        fun fromName(name: String): LayerBlendMode =
            entries.firstOrNull { it.name == name } ?: NORMAL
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
    val locked: Boolean = false
)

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
        CanvasPreset("HD Sketch", "1920 × 1200 · Fast & Light", 1920, 1200),
        CanvasPreset("Comic Page", "2100 × 2970 · A4 Ratio", 2100, 2970),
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
