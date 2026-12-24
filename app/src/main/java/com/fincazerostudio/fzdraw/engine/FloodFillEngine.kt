package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * High-speed iterative scanline flood fill for ColorDrop.
 * Uses flat IntArray buffers (no recursion) so even 4K canvases fill safely without stack overflow.
 */
object FloodFillEngine {

    fun floodFill(
        bitmap: Bitmap,
        startX: Int,
        startY: Int,
        fillColor: Int,
        tolerance: Float = 0.16f,
        alphaLock: Boolean = false,
        erase: Boolean = false
    ): Rect? {
        val width = bitmap.width
        val height = bitmap.height
        if (startX !in 0 until width || startY !in 0 until height) return null

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val targetColor = pixels[startY * width + startX]
        if (alphaLock && Color.alpha(targetColor) == 0) return null

        val targetAlpha = Color.alpha(targetColor)
        val targetR = Color.red(targetColor)
        val targetG = Color.green(targetColor)
        val targetB = Color.blue(targetColor)

        val opaqueFill = (0xFF000000.toInt()) or (fillColor and 0x00FFFFFF)
        val maxDiff = (tolerance.coerceIn(0f, 0.85f) * 255f).toInt()

        // Erasing pixels that are already fully transparent changes nothing
        if (erase && targetAlpha == 0) return null
        if (!erase && targetAlpha == 255 &&
            abs(targetR - Color.red(opaqueFill)) <= 1 &&
            abs(targetG - Color.green(opaqueFill)) <= 1 &&
            abs(targetB - Color.blue(opaqueFill)) <= 1
        ) {
            return null
        }

        val visited = BooleanArray(width * height)
        val stackX = IntArray(width * height / 4 + 1024)
        val stackY = IntArray(width * height / 4 + 1024)
        var sp = 0

        fun push(x: Int, y: Int) {
            if (sp < stackX.size) {
                stackX[sp] = x
                stackY[sp] = y
                sp++
            }
        }

        fun matches(color: Int): Boolean {
            val a = Color.alpha(color)
            if (alphaLock && a == 0) return false
            if (abs(a - targetAlpha) > maxDiff) return false
            if (targetAlpha < 12 && a < 12) return true
            return abs(Color.red(color) - targetR) <= maxDiff &&
                abs(Color.green(color) - targetG) <= maxDiff &&
                abs(Color.blue(color) - targetB) <= maxDiff
        }

        push(startX, startY)

        var minX = startX
        var maxX = startX
        var minY = startY
        var maxY = startY
        var changed = false

        while (sp > 0) {
            sp--
            val cx = stackX[sp]
            val cy = stackY[sp]
            val rowOffset = cy * width

            if (visited[rowOffset + cx]) continue
            if (!matches(pixels[rowOffset + cx])) continue

            var left = cx
            while (left > 0 && !visited[rowOffset + left - 1] && matches(pixels[rowOffset + left - 1])) {
                left--
            }
            var right = cx
            while (right < width - 1 && !visited[rowOffset + right + 1] && matches(pixels[rowOffset + right + 1])) {
                right++
            }

            minX = min(minX, left)
            maxX = max(maxX, right)
            minY = min(minY, cy)
            maxY = max(maxY, cy)
            changed = true

            var spanAbove = false
            var spanBelow = false

            for (x in left..right) {
                val idx = rowOffset + x
                visited[idx] = true
                pixels[idx] = if (erase) {
                    Color.TRANSPARENT
                } else if (alphaLock) {
                    (Color.alpha(pixels[idx]) shl 24) or (opaqueFill and 0x00FFFFFF)
                } else {
                    opaqueFill
                }

                if (cy > 0) {
                    val upIdx = idx - width
                    val upMatch = !visited[upIdx] && matches(pixels[upIdx])
                    if (!spanAbove && upMatch) {
                        push(x, cy - 1)
                        spanAbove = true
                    } else if (spanAbove && !upMatch) {
                        spanAbove = false
                    }
                }

                if (cy < height - 1) {
                    val downIdx = idx + width
                    val downMatch = !visited[downIdx] && matches(pixels[downIdx])
                    if (!spanBelow && downMatch) {
                        push(x, cy + 1)
                        spanBelow = true
                    } else if (spanBelow && !downMatch) {
                        spanBelow = false
                    }
                }
            }
        }

        if (!changed) return null

        val dirty = Rect(minX, minY, maxX + 1, maxY + 1)
        bitmap.setPixels(
            pixels,
            dirty.top * width + dirty.left,
            width,
            dirty.left,
            dirty.top,
            dirty.width(),
            dirty.height()
        )
        return dirty
    }
}
