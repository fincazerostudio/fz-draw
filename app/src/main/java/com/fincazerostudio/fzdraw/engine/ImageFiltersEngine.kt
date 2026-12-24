package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.fincazerostudio.fzdraw.model.ImageAdjustments
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin Photoshop/PhotoCraft Adjustments & Filters Engine.
 * Supports fused color/tone adjustments (Brightness, Contrast, Exposure, Levels, Hue/Sat/Lightness,
 * Warmth/Tint, Vignette, Grain), fast O(N) StackBlur, Unsharp Mask Sharpen, and 1-tap photo ops.
 */
object ImageFiltersEngine {

    fun applyAdjustments(
        source: Bitmap,
        adj: ImageAdjustments,
        selectionPath: Path? = null
    ): Bitmap {
        if (adj.isIdentity) return source.copy(Bitmap.Config.ARGB_8888, true)

        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1. Optional StackBlur
        if (adj.blurRadius > 0) {
            stackBlurInPlace(pixels, w, h, adj.blurRadius.coerceIn(1, 50))
        }

        // 2. Optional Unsharp Mask Sharpen
        if (adj.sharpenAmount > 0.01f) {
            val blurred = pixels.copyOf()
            stackBlurInPlace(blurred, w, h, 2)
            val amt = adj.sharpenAmount * 1.4f
            for (i in pixels.indices) {
                val orig = pixels[i]
                val a = (orig ushr 24) and 0xFF
                if (a == 0) continue
                val b = blurred[i]
                val r = (((orig ushr 16) and 0xFF) + (((orig ushr 16) and 0xFF) - ((b ushr 16) and 0xFF)) * amt).roundToInt().coerceIn(0, 255)
                val g = (((orig ushr 8) and 0xFF) + (((orig ushr 8) and 0xFF) - ((b ushr 8) and 0xFF)) * amt).roundToInt().coerceIn(0, 255)
                val bl = ((orig and 0xFF) + ((orig and 0xFF) - (b and 0xFF)) * amt).roundToInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }

        // 3. Fused Tone, Levels, Exposure, Warmth/Tint, HSL, Vignette, Grain & Posterize pass
        val hasTonePass = adj.brightness != 0f || adj.contrast != 0f || adj.exposure != 0f ||
            adj.hueShift != 0f || adj.saturation != 0f || adj.lightness != 0f ||
            adj.warmth != 0f || adj.tint != 0f || adj.blackPoint != 0f ||
            adj.whitePoint != 1f || adj.gamma != 1f || adj.vignette > 0f || adj.grain > 0f ||
            adj.posterizeLevels >= 2

        if (hasTonePass) {
            val expMult = 2.0.pow(adj.exposure.toDouble()).toFloat()
            val contrastFactor = ((1f + adj.contrast * 0.95f) / (1f - adj.contrast * 0.85f).coerceAtLeast(0.15f))
            val bp = adj.blackPoint.coerceIn(0f, 0.45f)
            val wp = adj.whitePoint.coerceIn(bp + 0.05f, 1f)
            val invSpan = 1f / (wp - bp)
            val invGamma = 1f / adj.gamma.coerceIn(0.25f, 3f)
            val needHsl = adj.hueShift != 0f || adj.saturation != 0f || adj.lightness != 0f
            val hsl = FloatArray(3)
            val postSteps = if (adj.posterizeLevels >= 2) (adj.posterizeLevels - 1).toFloat() else 0f

            val halfW = w * 0.5f
            val halfH = h * 0.5f
            val maxDist = sqrt(halfW * halfW + halfH * halfH).coerceAtLeast(1f)

            for (y in 0 until h) {
                val rowOff = y * w
                val dy = (y - halfH) / maxDist
                val dy2 = dy * dy

                for (x in 0 until w) {
                    val idx = rowOff + x
                    val c = pixels[idx]
                    val a = (c ushr 24) and 0xFF
                    if (a == 0) continue

                    var r = ((c ushr 16) and 0xFF) / 255f
                    var g = ((c ushr 8) and 0xFF) / 255f
                    var b = (c and 0xFF) / 255f

                    if (adj.exposure != 0f) {
                        r *= expMult; g *= expMult; b *= expMult
                    }
                    if (adj.brightness != 0f) {
                        val br = adj.brightness * 0.65f
                        r += br; g += br; b += br
                    }

                    if (bp > 0f || wp < 1f) {
                        r = ((r - bp) * invSpan).coerceIn(0f, 1f)
                        g = ((g - bp) * invSpan).coerceIn(0f, 1f)
                        b = ((b - bp) * invSpan).coerceIn(0f, 1f)
                    } else {
                        r = r.coerceIn(0f, 1f); g = g.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)
                    }
                    if (adj.gamma != 1f) {
                        r = r.pow(invGamma); g = g.pow(invGamma); b = b.pow(invGamma)
                    }

                    if (adj.contrast != 0f) {
                        r = ((r - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                        g = ((g - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                        b = ((b - 0.5f) * contrastFactor + 0.5f).coerceIn(0f, 1f)
                    }

                    if (adj.warmth != 0f) {
                        r = (r + adj.warmth * 0.14f).coerceIn(0f, 1f)
                        b = (b - adj.warmth * 0.14f).coerceIn(0f, 1f)
                    }
                    if (adj.tint != 0f) {
                        g = (g + adj.tint * 0.12f).coerceIn(0f, 1f)
                    }

                    if (needHsl) {
                        rgbToHsl(r, g, b, hsl)
                        hsl[0] = ((hsl[0] + adj.hueShift) % 360f + 360f) % 360f
                        hsl[1] = (hsl[1] * (1f + adj.saturation)).coerceIn(0f, 1f)
                        hsl[2] = (hsl[2] + adj.lightness * 0.5f).coerceIn(0f, 1f)
                        hslToRgb(hsl[0], hsl[1], hsl[2], hsl)
                        r = hsl[0]; g = hsl[1]; b = hsl[2]
                    }

                    if (adj.vignette > 0f) {
                        val dx = (x - halfW) / maxDist
                        val d2 = dx * dx + dy2
                        val vig = (1f - d2 * adj.vignette * 1.45f).coerceIn(0.08f, 1f)
                        r *= vig; g *= vig; b *= vig
                    }

                    if (adj.grain > 0f) {
                        var hsh = idx * 374761393 + 668265263
                        hsh = (hsh xor (hsh ushr 13)) * 1274126177
                        val noise = (((hsh and 0xFFFF) / 32767.5f) - 1f) * adj.grain * 0.35f
                        r = (r + noise).coerceIn(0f, 1f)
                        g = (g + noise).coerceIn(0f, 1f)
                        b = (b + noise).coerceIn(0f, 1f)
                    }

                    if (postSteps > 0f) {
                        r = (r * postSteps).roundToInt() / postSteps
                        g = (g * postSteps).roundToInt() / postSteps
                        b = (b * postSteps).roundToInt() / postSteps
                    }

                    val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                    val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                    val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }

        val adjustedBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        adjustedBmp.setPixels(pixels, 0, w, 0, 0, w, h)

        // If a selection is active, composite adjusted pixels strictly inside selectionPath
        if (selectionPath != null && !selectionPath.isEmpty) {
            val result = source.copy(Bitmap.Config.ARGB_8888, true)
            val c = Canvas(result)
            c.save()
            c.clipPath(selectionPath)
            val srcPaint = android.graphics.Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
            }
            c.drawBitmap(adjustedBmp, 0f, 0f, srcPaint)
            c.restore()
            adjustedBmp.recycle()
            return result
        }
        return adjustedBmp
    }

    fun invertColors(source: Bitmap, selectionPath: Path? = null): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c and 0xFF000000.toInt()
            if (a == 0) continue
            val r = 255 - ((c ushr 16) and 0xFF)
            val g = 255 - ((c ushr 8) and 0xFF)
            val b = 255 - (c and 0xFF)
            pixels[i] = a or (r shl 16) or (g shl 8) or b
        }
        return wrapWithSelection(source, pixels, selectionPath)
    }

    fun desaturate(source: Bitmap, selectionPath: Path? = null): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c and 0xFF000000.toInt()
            if (a == 0) continue
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).roundToInt().coerceIn(0, 255)
            pixels[i] = a or (lum shl 16) or (lum shl 8) or lum
        }
        return wrapWithSelection(source, pixels, selectionPath)
    }

    fun autoContrast(source: Bitmap, selectionPath: Path? = null): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        var minL = 255
        var maxL = 0
        for (c in pixels) {
            if (((c ushr 24) and 0xFF) < 10) continue
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            minL = min(minL, min(r, min(g, b)))
            maxL = max(maxL, max(r, max(g, b)))
        }
        val span = (maxL - minL).coerceAtLeast(1)
        val scale = 255f / span
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c and 0xFF000000.toInt()
            if (a == 0) continue
            val r = (((c ushr 16) and 0xFF) - minL) * scale
            val g = (((c ushr 8) and 0xFF) - minL) * scale
            val b = ((c and 0xFF) - minL) * scale
            pixels[i] = a or
                (r.roundToInt().coerceIn(0, 255) shl 16) or
                (g.roundToInt().coerceIn(0, 255) shl 8) or
                b.roundToInt().coerceIn(0, 255)
        }
        return wrapWithSelection(source, pixels, selectionPath)
    }

    fun sepiaTone(source: Bitmap, selectionPath: Path? = null): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c and 0xFF000000.toInt()
            if (a == 0) continue
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val nr = (0.393f * r + 0.769f * g + 0.189f * b).roundToInt().coerceIn(0, 255)
            val ng = (0.349f * r + 0.686f * g + 0.168f * b).roundToInt().coerceIn(0, 255)
            val nb = (0.272f * r + 0.534f * g + 0.131f * b).roundToInt().coerceIn(0, 255)
            pixels[i] = a or (nr shl 16) or (ng shl 8) or nb
        }
        return wrapWithSelection(source, pixels, selectionPath)
    }

    fun gradientMap(source: Bitmap, shadowColor: Int, highlightColor: Int, selectionPath: Path? = null): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val sR = Color.red(shadowColor); val sG = Color.green(shadowColor); val sB = Color.blue(shadowColor)
        val hR = Color.red(highlightColor); val hG = Color.green(highlightColor); val hB = Color.blue(highlightColor)
        for (i in pixels.indices) {
            val c = pixels[i]
            val a = c and 0xFF000000.toInt()
            if (a == 0) continue
            val lum = (0.2126f * ((c ushr 16) and 0xFF) + 0.7152f * ((c ushr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f
            val nr = (sR + (hR - sR) * lum).roundToInt().coerceIn(0, 255)
            val ng = (sG + (hG - sG) * lum).roundToInt().coerceIn(0, 255)
            val nb = (sB + (hB - sB) * lum).roundToInt().coerceIn(0, 255)
            pixels[i] = a or (nr shl 16) or (ng shl 8) or nb
        }
        return wrapWithSelection(source, pixels, selectionPath)
    }

    /**
     * Fast separable O(N) StackBlur (Mario Klingemann algorithm) supporting alpha channel cleanly.
     */
    fun stackBlurInPlace(pix: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        // Blur premultiplied colors so invisible (transparent) pixels don't bleed black into edges
        premultiply(pix)
        stackBlurChannels(pix, w, h, radius)
        unpremultiply(pix)
    }

    private fun premultiply(pix: IntArray) {
        for (i in pix.indices) {
            val c = pix[i]
            val a = c ushr 24
            if (a == 255) continue
            val r = (((c ushr 16) and 0xFF) * a + 127) / 255
            val g = (((c ushr 8) and 0xFF) * a + 127) / 255
            val b = ((c and 0xFF) * a + 127) / 255
            pix[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun unpremultiply(pix: IntArray) {
        for (i in pix.indices) {
            val c = pix[i]
            val a = c ushr 24
            if (a == 255) continue
            if (a == 0) { pix[i] = 0; continue }
            val r = min(255, (((c ushr 16) and 0xFF) * 255 + a / 2) / a)
            val g = min(255, (((c ushr 8) and 0xFF) * 255 + a / 2) / a)
            val b = min(255, ((c and 0xFF) * 255 + a / 2) / a)
            pix[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun stackBlurChannels(pix: IntArray, w: Int, h: Int, radius: Int) {
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val a = IntArray(wh)
        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int; var gsum: Int; var bsum: Int; var asum: Int
        var x: Int; var y: Int; var i: Int; var p: Int; var yp: Int; var yi: Int; var yw: Int
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (k in dv.indices) dv[k] = k / divsum

        yw = 0; yi = 0
        val stack = Array(div) { IntArray(4) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int; var goutsum: Int; var boutsum: Int; var aoutsum: Int
        var rinsum: Int; var ginsum: Int; var binsum: Int; var ainsum: Int

        y = 0
        while (y < h) {
            ainsum = 0; rinsum = 0; ginsum = 0; binsum = 0
            aoutsum = 0; routsum = 0; goutsum = 0; boutsum = 0
            asum = 0; rsum = 0; gsum = 0; bsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p ushr 24) and 0xff
                sir[1] = (p ushr 16) and 0xff
                sir[2] = (p ushr 8) and 0xff
                sir[3] = p and 0xff
                rbs = r1 - abs(i)
                asum += sir[0] * rbs; rsum += sir[1] * rbs; gsum += sir[2] * rbs; bsum += sir[3] * rbs
                if (i > 0) {
                    ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                } else {
                    aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                }
                i++
            }
            stackpointer = radius
            x = 0
            while (x < w) {
                a[yi] = dv[asum]; r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                asum -= aoutsum; rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                aoutsum -= sir[0]; routsum -= sir[1]; goutsum -= sir[2]; boutsum -= sir[3]
                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p ushr 24) and 0xff; sir[1] = (p ushr 16) and 0xff
                sir[2] = (p ushr 8) and 0xff; sir[3] = p and 0xff
                ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                asum += ainsum; rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                ainsum -= sir[0]; rinsum -= sir[1]; ginsum -= sir[2]; binsum -= sir[3]
                yi++; x++
            }
            yw += w; y++
        }

        x = 0
        while (x < w) {
            ainsum = 0; rinsum = 0; ginsum = 0; binsum = 0
            aoutsum = 0; routsum = 0; goutsum = 0; boutsum = 0
            asum = 0; rsum = 0; gsum = 0; bsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = a[yi]; sir[1] = r[yi]; sir[2] = g[yi]; sir[3] = b[yi]
                rbs = r1 - abs(i)
                asum += a[yi] * rbs; rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                if (i > 0) {
                    ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                } else {
                    aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x; stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (dv[asum] shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                asum -= aoutsum; rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                aoutsum -= sir[0]; routsum -= sir[1]; goutsum -= sir[2]; boutsum -= sir[3]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = a[p]; sir[1] = r[p]; sir[2] = g[p]; sir[3] = b[p]
                ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                asum += ainsum; rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                ainsum -= sir[0]; rinsum -= sir[1]; ginsum -= sir[2]; binsum -= sir[3]
                yi += w; y++
            }
            x++
        }
    }

    private fun wrapWithSelection(source: Bitmap, pixels: IntArray, selectionPath: Path?): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        if (selectionPath == null || selectionPath.isEmpty) return out

        val finalBmp = source.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(finalBmp)
        c.save()
        c.clipPath(selectionPath)
        val p = android.graphics.Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        c.drawBitmap(out, 0f, 0f, p)
        c.restore()
        out.recycle()
        return finalBmp
    }

    private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) * 0.5f
        val d = mx - mn
        if (d < 1e-5f) {
            out[0] = 0f; out[1] = 0f; out[2] = l
            return
        }
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
            g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        out[0] = h; out[1] = s; out[2] = l
    }

    private fun hslToRgb(h: Float, s: Float, l: Float, out: FloatArray) {
        if (s < 1e-5f) {
            out[0] = l; out[1] = l; out[2] = l
            return
        }
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        val hk = h / 360f
        out[0] = hue2rgb(p, q, hk + 1f / 3f)
        out[1] = hue2rgb(p, q, hk)
        out[2] = hue2rgb(p, q, hk - 1f / 3f)
    }

    private fun hue2rgb(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
}
