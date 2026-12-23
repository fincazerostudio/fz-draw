package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import kotlin.math.abs

/**
 * Photoshop-style selection manager supporting Rectangle Marquee, Ellipse Marquee,
 * Freehand Lasso, Magic Wand (tolerance-based contiguous selection), Add/Subtract/Replace,
 * Invert, Select All, and Deselect.
 */
class SelectionManager {

    private var _path: Path? = null

    val hasSelection: Boolean
        get() = _path != null && !(_path!!.isEmpty)

    val selectionPath: Path?
        get() = if (hasSelection) _path else null

    fun getBounds(): RectF? {
        val p = selectionPath ?: return null
        val r = RectF()
        p.computeBounds(r, true)
        return if (r.isEmpty) null else r
    }

    fun selectAll(docWidth: Int, docHeight: Int) {
        _path = Path().apply {
            addRect(0f, 0f, docWidth.toFloat(), docHeight.toFloat(), Path.Direction.CW)
        }
    }

    fun deselect() {
        _path = null
    }

    fun invert(docWidth: Int, docHeight: Int) {
        val current = _path
        val full = Path().apply {
            addRect(0f, 0f, docWidth.toFloat(), docHeight.toFloat(), Path.Direction.CW)
        }
        if (current == null || current.isEmpty) {
            _path = full
        } else {
            val inverted = Path()
            inverted.op(full, current, Path.Op.DIFFERENCE)
            _path = if (inverted.isEmpty) null else inverted
        }
    }

    fun applyRect(rect: RectF, mode: SelectionCombineMode, docWidth: Int, docHeight: Int) {
        val clamped = clampRect(rect, docWidth, docHeight)
        if (clamped.width() < 2f || clamped.height() < 2f) {
            if (mode == SelectionCombineMode.REPLACE) deselect()
            return
        }
        val shape = Path().apply { addRect(clamped, Path.Direction.CW) }
        combinePath(shape, mode, docWidth, docHeight)
    }

    fun applyEllipse(rect: RectF, mode: SelectionCombineMode, docWidth: Int, docHeight: Int) {
        val clamped = clampRect(rect, docWidth, docHeight)
        if (clamped.width() < 2f || clamped.height() < 2f) {
            if (mode == SelectionCombineMode.REPLACE) deselect()
            return
        }
        val shape = Path().apply { addOval(clamped, Path.Direction.CW) }
        combinePath(shape, mode, docWidth, docHeight)
    }

    fun applyLasso(points: List<Pair<Float, Float>>, mode: SelectionCombineMode, docWidth: Int, docHeight: Int) {
        if (points.size < 3) {
            if (mode == SelectionCombineMode.REPLACE) deselect()
            return
        }
        val shape = Path().apply {
            moveTo(points[0].first, points[0].second)
            for (i in 1 until points.size) {
                lineTo(points[i].first, points[i].second)
            }
            close()
        }
        combinePath(shape, mode, docWidth, docHeight)
    }

    /**
     * Magic Wand: non-recursive scanline contiguous color match that builds an exact boundary Path.
     * Operates on a downsampled proxy if the bitmap is huge so Magic Wand responds in <35ms.
     */
    fun applyMagicWand(
        bitmap: Bitmap,
        startX: Int,
        startY: Int,
        tolerance: Float,
        mode: SelectionCombineMode
    ): Boolean {
        val origW = bitmap.width
        val origH = bitmap.height
        if (startX !in 0 until origW || startY !in 0 until origH) return false

        // Downsample to <= 640px wide for instant interactive Region construction, then scale Path back
        val scale = if (origW > 640) 640f / origW else 1f
        val w = (origW * scale).toInt().coerceAtLeast(1)
        val h = (origH * scale).toInt().coerceAtLeast(1)
        val sx = (startX * scale).toInt().coerceIn(0, w - 1)
        val sy = (startY * scale).toInt().coerceIn(0, h - 1)

        val workBmp = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, w, h, false) else bitmap
        val pixels = IntArray(w * h)
        workBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        if (workBmp !== bitmap) workBmp.recycle()

        val target = pixels[sy * w + sx]
        val tA = Color.alpha(target)
        val tR = Color.red(target)
        val tG = Color.green(target)
        val tB = Color.blue(target)
        val maxDiff = (tolerance.coerceIn(0.01f, 0.85f) * 255f).toInt()

        fun matches(c: Int): Boolean {
            val a = Color.alpha(c)
            if (abs(a - tA) > maxDiff) return false
            if (tA < 12 && a < 12) return true
            return abs(Color.red(c) - tR) <= maxDiff &&
                abs(Color.green(c) - tG) <= maxDiff &&
                abs(Color.blue(c) - tB) <= maxDiff
        }

        val visited = BooleanArray(w * h)
        val stackX = IntArray(w * h / 3 + 512)
        val stackY = IntArray(w * h / 3 + 512)
        var sp = 0
        fun push(x: Int, y: Int) {
            if (sp < stackX.size) {
                stackX[sp] = x
                stackY[sp] = y
                sp++
            }
        }

        val region = Region()
        val spanRect = Rect()
        push(sx, sy)

        while (sp > 0) {
            sp--
            val cx = stackX[sp]
            val cy = stackY[sp]
            val row = cy * w
            if (visited[row + cx] || !matches(pixels[row + cx])) continue

            var left = cx
            while (left > 0 && !visited[row + left - 1] && matches(pixels[row + left - 1])) left--
            var right = cx
            while (right < w - 1 && !visited[row + right + 1] && matches(pixels[row + right + 1])) right++

            spanRect.set(left, cy, right + 1, cy + 1)
            region.op(spanRect, Region.Op.UNION)

            var upOpen = false
            var downOpen = false
            for (x in left..right) {
                visited[row + x] = true
                if (cy > 0) {
                    val m = !visited[row - w + x] && matches(pixels[row - w + x])
                    if (!upOpen && m) {
                        push(x, cy - 1); upOpen = true
                    } else if (upOpen && !m) upOpen = false
                }
                if (cy < h - 1) {
                    val m = !visited[row + w + x] && matches(pixels[row + w + x])
                    if (!downOpen && m) {
                        push(x, cy + 1); downOpen = true
                    } else if (downOpen && !m) downOpen = false
                }
            }
        }

        val path = region.boundaryPath
        if (path.isEmpty) return false

        if (scale < 1f) {
            val m = android.graphics.Matrix()
            m.setScale(origW.toFloat() / w, origH.toFloat() / h)
            path.transform(m)
        }
        combinePath(path, mode, origW, origH)
        return true
    }

    /**
     * Converts a painted Photoshop Quick Mask bitmap into a crisp Marching Ants selection path.
     */
    fun applyFromQuickMaskBitmap(maskBmp: Bitmap) {
        val origW = maskBmp.width
        val origH = maskBmp.height
        val scale = if (origW > 512) 512f / origW else 1f
        val w = (origW * scale).toInt().coerceAtLeast(1)
        val h = (origH * scale).toInt().coerceAtLeast(1)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(maskBmp, w, h, false) else maskBmp
        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        if (work !== maskBmp) work.recycle()

        val region = Region()
        val span = Rect()
        for (y in 0 until h) {
            val row = y * w
            var x = 0
            while (x < w) {
                if (((pixels[row + x] ushr 24) and 0xFF) > 32) {
                    val start = x
                    while (x < w && ((pixels[row + x] ushr 24) and 0xFF) > 32) x++
                    span.set(start, y, x, y + 1)
                    region.op(span, Region.Op.UNION)
                } else {
                    x++
                }
            }
        }
        val path = region.boundaryPath
        if (path.isEmpty) {
            deselect()
            return
        }
        if (scale < 1f) {
            val m = android.graphics.Matrix()
            m.setScale(origW.toFloat() / w, origH.toFloat() / h)
            path.transform(m)
        }
        _path = path
    }

    /**
     * Converts a painted Selection Brush stroke bitmap into a selection path combined via [mode].
     */
    fun applyFromBrushMaskBitmap(maskBmp: Bitmap, mode: SelectionCombineMode) {
        val origW = maskBmp.width
        val origH = maskBmp.height
        val scale = if (origW > 512) 512f / origW else 1f
        val w = (origW * scale).toInt().coerceAtLeast(1)
        val h = (origH * scale).toInt().coerceAtLeast(1)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(maskBmp, w, h, false) else maskBmp
        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        if (work !== maskBmp) work.recycle()

        val region = Region()
        val span = Rect()
        for (y in 0 until h) {
            val row = y * w
            var x = 0
            while (x < w) {
                if (((pixels[row + x] ushr 24) and 0xFF) > 32) {
                    val start = x
                    while (x < w && ((pixels[row + x] ushr 24) and 0xFF) > 32) x++
                    span.set(start, y, x, y + 1)
                    region.op(span, Region.Op.UNION)
                } else {
                    x++
                }
            }
        }
        val path = region.boundaryPath
        if (path.isEmpty) return
        if (scale < 1f) {
            val m = android.graphics.Matrix()
            m.setScale(origW.toFloat() / w, origH.toFloat() / h)
            path.transform(m)
        }
        combinePath(path, mode, origW, origH)
    }

    /**
     * Converts an arbitrary closed vector Path (such as from the Pen Tool) into a selection.
     */
    fun applyPath(shapePath: Path, mode: SelectionCombineMode, docWidth: Int, docHeight: Int) {
        if (shapePath.isEmpty) return
        combinePath(shapePath, mode, docWidth, docHeight)
    }

    private fun combinePath(shape: Path, mode: SelectionCombineMode, docWidth: Int, docHeight: Int) {
        val docClip = Path().apply {
            addRect(0f, 0f, docWidth.toFloat(), docHeight.toFloat(), Path.Direction.CW)
        }
        val clippedShape = Path().apply { op(shape, docClip, Path.Op.INTERSECT) }
        val existing = _path

        val result = when (mode) {
            SelectionCombineMode.REPLACE -> clippedShape
            SelectionCombineMode.ADD -> {
                if (existing == null || existing.isEmpty) clippedShape
                else Path().apply { op(existing, clippedShape, Path.Op.UNION) }
            }
            SelectionCombineMode.SUBTRACT -> {
                if (existing == null || existing.isEmpty) Path()
                else Path().apply { op(existing, clippedShape, Path.Op.DIFFERENCE) }
            }
        }
        _path = if (result.isEmpty) null else result
    }

    private fun clampRect(r: RectF, w: Int, h: Int): RectF {
        val left = minOf(r.left, r.right).coerceIn(0f, w.toFloat())
        val right = maxOf(r.left, r.right).coerceIn(0f, w.toFloat())
        val top = minOf(r.top, r.bottom).coerceIn(0f, h.toFloat())
        val bottom = maxOf(r.top, r.bottom).coerceIn(0f, h.toFloat())
        return RectF(left, top, right, bottom)
    }
}
