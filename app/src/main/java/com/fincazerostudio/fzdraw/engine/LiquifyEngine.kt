package com.fincazerostudio.fzdraw.engine

import com.fincazerostudio.fzdraw.model.LiquifyMode
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Bends pixels inside a circle. Works on plain color arrays, so it can be tested without a tablet. */
object LiquifyEngine {

    /**
     * Returns a warped copy of [src] ([w] × [h]). For every pixel we work out where its color should come
     * from and copy that, so there are never holes. [dx]/[dy] is how far the pen moved (Push only).
     */
    fun warp(
        src: IntArray, w: Int, h: Int,
        cx: Float, cy: Float, radius: Float,
        dx: Float, dy: Float,
        mode: LiquifyMode, strength: Float, keepAlpha: Boolean = false
    ): IntArray {
        val out = src.copyOf()
        val r2 = radius * radius
        for (y in max(0, floor(cy - radius).toInt())..min(h - 1, (cy + radius).toInt())) {
            for (x in max(0, floor(cx - radius).toInt())..min(w - 1, (cx + radius).toInt())) {
                val ox = x - cx
                val oy = y - cy
                val d2 = ox * ox + oy * oy
                if (d2 >= r2) continue
                val u = 1f - d2 / r2
                val f = u * u * strength // strongest in the middle, nothing at the rim
                val sx: Float
                val sy: Float
                when (mode) {
                    LiquifyMode.PUSH -> { sx = x - dx * f; sy = y - dy * f }
                    LiquifyMode.BLOAT -> { val k = 1f - 0.12f * f; sx = cx + ox * k; sy = cy + oy * k }
                    LiquifyMode.PINCH -> { val k = 1f + 0.12f * f; sx = cx + ox * k; sy = cy + oy * k }
                    LiquifyMode.TWIRL -> {
                        val a = -0.16f * f
                        sx = cx + ox * cos(a) - oy * sin(a)
                        sy = cy + ox * sin(a) + oy * cos(a)
                    }
                }
                val c = sample(src, w, h, sx, sy)
                val i = y * w + x
                out[i] = if (!keepAlpha) c else if (c ushr 24 == 0) src[i] else (src[i] and 0xFF000000.toInt()) or (c and 0xFFFFFF)
            }
        }
        return out
    }

    /** Smoothly mixes the 4 nearest pixels, weighted by opacity so transparent ones don't darken edges. */
    private fun sample(src: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        var a = 0f; var r = 0f; var g = 0f; var b = 0f
        for (j in 0..1) for (i in 0..1) {
            val c = src[(y0 + j).coerceIn(0, h - 1) * w + (x0 + i).coerceIn(0, w - 1)]
            val weight = (if (i == 0) 1f - fx else fx) * (if (j == 0) 1f - fy else fy) * (c ushr 24)
            a += weight
            r += weight * ((c ushr 16) and 0xFF)
            g += weight * ((c ushr 8) and 0xFF)
            b += weight * (c and 0xFF)
        }
        val alpha = a.roundToInt().coerceIn(0, 255)
        if (alpha == 0) return 0
        fun ch(v: Float) = (v / a).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    fun length(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)
}
