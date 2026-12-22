package com.fincazerostudio.fzdraw.model

import android.graphics.Color
import java.util.UUID

data class ColorPalette(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colors: List<Int>
)

object DefaultPalettes {
    val all: List<ColorPalette> = listOf(
        ColorPalette(
            id = "studio_essentials",
            name = "Studio Essentials",
            colors = listOf(
                0xFF111114.toInt(), 0xFF3A3A44.toInt(), 0xFF7D7E8A.toInt(), 0xFFC5C6CE.toInt(), 0xFFFFFFFF.toInt(),
                0xFFEF4444.toInt(), 0xFFF97316.toInt(), 0xFFF59E0B.toInt(), 0xFFEAB308.toInt(), 0xFF84CC16.toInt(),
                0xFF22C55E.toInt(), 0xFF14B8A6.toInt(), 0xFF06B6D4.toInt(), 0xFF38BDF8.toInt(), 0xFF3B82F6.toInt(),
                0xFF6366F1.toInt(), 0xFFEC4899.toInt(), 0xFFF43F5E.toInt(), 0xFF92400E.toInt(), 0xFFFDE68A.toInt()
            )
        ),
        ColorPalette(
            id = "warm_sketch",
            name = "Warm Sketch & Ink",
            colors = listOf(
                0xFF1B1917.toInt(), 0xFF292524.toInt(), 0xFF44403C.toInt(), 0xFF78716C.toInt(), 0xFFD6D3D1.toInt(),
                0xFFF5F0E6.toInt(), 0xFF7C2D12.toInt(), 0xFFB45309.toInt(), 0xFFD97706.toInt(), 0xFFF59E0B.toInt(),
                0xFF991B1B.toInt(), 0xFFDC2626.toInt(), 0xFF1E3A5F.toInt(), 0xFF2563EB.toInt(), 0xFF0F766E.toInt()
            )
        ),
        ColorPalette(
            id = "skin_tones",
            name = "Portrait & Skin",
            colors = listOf(
                0xFFFFF1E6.toInt(), 0xFFFDE2CF.toInt(), 0xFFF7C9A9.toInt(), 0xFFE8A982.toInt(), 0xFFD48B62.toInt(),
                0xFFB56B45.toInt(), 0xFF8F4F32.toInt(), 0xFF6A3823.toInt(), 0xFF472315.toInt(), 0xFF2A140C.toInt(),
                0xFFE58A8A.toInt(), 0xFFC75B5B.toInt(), 0xFF9B3B45.toInt(), 0xFF5D6B82.toInt(), 0xFF3E4B5B.toInt()
            )
        ),
        ColorPalette(
            id = "watercolor_earth",
            name = "Watercolor Earth",
            colors = listOf(
                0xFF264653.toInt(), 0xFF2A9D8F.toInt(), 0xFF8AB17D.toInt(), 0xFFE9C46A.toInt(), 0xFFF4A261.toInt(),
                0xFFE76F51.toInt(), 0xFF6D597A.toInt(), 0xFFB56576.toInt(), 0xFFE56B6F.toInt(), 0xFFEAAC8B.toInt(),
                0xFF355070.toInt(), 0xFF457B9D.toInt(), 0xFFA8DADC.toInt(), 0xFFF1FAEE.toInt(), 0xFF1D3557.toInt()
            )
        )
    )
}

object ColorUtils {
    fun hsvToArgb(hue: Float, sat: Float, value: Float, alpha: Int = 255): Int {
        val hsv = floatArrayOf(
            ((hue % 360f) + 360f) % 360f,
            sat.coerceIn(0f, 1f),
            value.coerceIn(0f, 1f)
        )
        return Color.HSVToColor(alpha.coerceIn(0, 255), hsv)
    }

    fun argbToHsv(argb: Int): FloatArray {
        val hsv = FloatArray(3)
        Color.colorToHSV(argb, hsv)
        return hsv
    }

    fun toHex(argb: Int): String = String.format("#%06X", argb and 0xFFFFFF)

    fun parseHexOrNull(input: String): Int? {
        val clean = input.trim().removePrefix("#")
        if (clean.length != 6) return null
        return try {
            (0xFF000000.toInt()) or clean.toInt(16)
        } catch (_: NumberFormatException) {
            null
        }
    }
}
