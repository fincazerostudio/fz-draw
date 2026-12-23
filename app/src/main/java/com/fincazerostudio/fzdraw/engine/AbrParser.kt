package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

data class AbrBrushSample(
    val name: String,
    val width: Int,
    val height: Int,
    val alphaBytes: ByteArray
)

/**
 * Pure-Kotlin offline Adobe Photoshop `.ABR` brush file parser.
 * Supports:
 *  - ABR v1 & v2 (classic Photoshop brush files with sampled tips, raw & PackBits RLE)
 *  - ABR v6–v10 (modern Photoshop `8BIMsamp` sampled brush sections with raw & PackBits RLE)
 * Zero external dependencies and zero network access.
 */
object AbrParser {

    fun parseAbrStream(input: InputStream, maxBrushes: Int = 24): List<AbrBrushSample> {
        val bytes = readAllBytesCapped(input, maxBytes = 28 * 1024 * 1024)
        return parseAbrBytes(bytes, maxBrushes)
    }

    fun parseAbrBytes(data: ByteArray, maxBrushes: Int = 24): List<AbrBrushSample> {
        if (data.size < 8) return emptyList()
        val version = readU16(data, 0)
        return when (version) {
            1, 2 -> parseV12(data, version, maxBrushes)
            6, 7, 8, 9, 10 -> parseV6Plus(data, maxBrushes)
            else -> {
                // Fallback: scan for 8BIMsamp section even on exotic header versions
                parseV6Plus(data, maxBrushes)
            }
        }
    }

    /**
     * Converts a parsed grayscale alpha ABR sample into a centered square white-with-alpha Bitmap tip.
     */
    fun toTipBitmap(sample: AbrBrushSample, targetSize: Int = 160): Bitmap {
        val w = sample.width.coerceAtLeast(1)
        val h = sample.height.coerceAtLeast(1)
        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val count = min(pixels.size, sample.alphaBytes.size)
        for (i in 0 until count) {
            val a = sample.alphaBytes[i].toInt() and 0xFF
            pixels[i] = (a shl 24) or 0x00FFFFFF
        }
        raw.setPixels(pixels, 0, w, 0, 0, w, h)

        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val pad = targetSize * 0.06f
        val avail = targetSize - pad * 2f
        val scale = min(avail / w, avail / h)
        val dw = w * scale
        val dh = h * scale
        val left = (targetSize - dw) * 0.5f
        val top = (targetSize - dh) * 0.5f
        c.drawBitmap(raw, null, RectF(left, top, left + dw, top + dh), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        raw.recycle()
        return out
    }

    // --- ABR v1 / v2 Parser ---

    private fun parseV12(data: ByteArray, version: Int, maxBrushes: Int): List<AbrBrushSample> {
        val count = readU16(data, 2)
        val results = mutableListOf<AbrBrushSample>()
        var pos = 4

        for (i in 0 until count) {
            if (results.size >= maxBrushes || pos + 6 > data.size) break
            val brushType = readU16(data, pos); pos += 2
            val brushSize = readS32(data, pos); pos += 4
            if (brushSize <= 0 || pos + brushSize > data.size) break
            val brushEnd = pos + brushSize

            if (brushType == 2) { // Sampled brush
                try {
                    var p = pos
                    p += 4 // misc
                    p += 2 // spacing
                    var name = "ABR Brush ${results.size + 1}"
                    if (version == 2 && p + 4 <= brushEnd) {
                        val nameChars = readS32(data, p); p += 4
                        if (nameChars in 1..256 && p + nameChars * 2 <= brushEnd) {
                            val sb = StringBuilder()
                            for (cIdx in 0 until nameChars) {
                                val ch = readU16(data, p + cIdx * 2)
                                if (ch != 0) sb.append(ch.toChar())
                            }
                            if (sb.isNotBlank()) name = sb.toString().trim()
                            p += nameChars * 2
                        }
                    }
                    p += 1 // antialias
                    p += 8 // short bounds (4 * 2)
                    if (p + 19 <= brushEnd) {
                        val top = readS32(data, p); p += 4
                        val left = readS32(data, p); p += 4
                        val bottom = readS32(data, p); p += 4
                        val right = readS32(data, p); p += 4
                        val depth = readU16(data, p); p += 2
                        val compression = data[p].toInt() and 0xFF; p += 1

                        val bw = right - left
                        val bh = bottom - top
                        if (bw in 2..2048 && bh in 2..2048 && (depth == 8 || depth == 16)) {
                            val alpha = decodeGrayscaleImage(data, p, brushEnd, bw, bh, depth, compression)
                            if (alpha != null) {
                                results.add(AbrBrushSample(name, bw, bh, alpha))
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
            pos = brushEnd
        }
        return results
    }

    // --- ABR v6 - v10 Parser (`8BIM` + `samp` section) ---

    private fun parseV6Plus(data: ByteArray, maxBrushes: Int): List<AbrBrushSample> {
        val subVersion = if (data.size >= 4) readU16(data, 2) else 2
        val sampOffset = findAscii(data, "8BIMsamp", startFrom = 0)
        if (sampOffset < 0 || sampOffset + 12 > data.size) return emptyList()

        val sectionSize = readS32(data, sampOffset + 8)
        if (sectionSize <= 0) return emptyList()
        var pos = sampOffset + 12
        val sectionEnd = min(data.size, pos + sectionSize)
        val results = mutableListOf<AbrBrushSample>()

        while (pos + 4 < sectionEnd && results.size < maxBrushes) {
            val brushLen = readS32(data, pos); pos += 4
            if (brushLen <= 0 || pos + brushLen > data.size) break
            val brushStart = pos
            val brushEnd = min(sectionEnd, pos + brushLen)
            val paddedLen = (brushLen + 3) and 3.inv()

            try {
                val sample = parseV6SampledBrush(data, brushStart, brushEnd, subVersion, results.size + 1)
                if (sample != null) {
                    results.add(sample)
                }
            } catch (_: Exception) {
            }
            pos = brushStart + paddedLen
        }
        return results
    }

    private fun parseV6SampledBrush(
        data: ByteArray,
        start: Int,
        end: Int,
        subVersion: Int,
        index: Int
    ): AbrBrushSample? {
        if (end - start < 48) return null
        // Brush starts with Pascal/length-prefixed UUID string (typically 1 byte len + ~36 ascii chars)
        val tagLen = data[start].toInt() and 0xFF
        val headerBase = start + 1 + tagLen
        // Try known v6.1 (skip 0) and v6.2 (skip 264) offsets, plus a short bounded probe for bounds+depth+comp
        val candidateOffsets = if (subVersion == 1) {
            intArrayOf(headerBase, start + 47, start + 37, headerBase + 264)
        } else {
            intArrayOf(headerBase + 264, start + 301, headerBase + 263, headerBase + 265, headerBase)
        }

        for (off in candidateOffsets) {
            val decoded = tryDecodeAtBoundsOffset(data, off, end, index)
            if (decoded != null) return decoded
        }

        // Gentle scan within first 360 bytes in case of variant Photoshop metadata padding
        val scanLimit = min(end - 24, start + 360)
        var off = max(start + 16, headerBase)
        while (off <= scanLimit) {
            val decoded = tryDecodeAtBoundsOffset(data, off, end, index)
            if (decoded != null) return decoded
            off++
        }
        return null
    }

    private fun tryDecodeAtBoundsOffset(
        data: ByteArray,
        off: Int,
        end: Int,
        index: Int
    ): AbrBrushSample? {
        if (off < 0 || off + 19 > end) return null
        val top = readS32(data, off)
        val left = readS32(data, off + 4)
        val bottom = readS32(data, off + 8)
        val right = readS32(data, off + 12)
        val depth = readU16(data, off + 16)
        val compression = data[off + 18].toInt() and 0xFF

        if (top !in 0..2048 || left !in 0..2048) return null
        val bw = right - left
        val bh = bottom - top
        if (bw !in 4..2048 || bh !in 4..2048) return null
        if (depth != 8 && depth != 16) return null
        if (compression != 0 && compression != 1) return null

        val dataStart = off + 19
        val remain = end - dataStart
        if (compression == 0) {
            val expected = bw * bh * (depth / 8)
            if (remain < expected || remain > expected + 128) return null
        } else {
            // RLE row byte-count table has 2 bytes per row
            if (remain < bh * 2 + 4) return null
            var sumRowLens = 0
            for (r in 0 until bh) {
                val rl = readU16(data, dataStart + r * 2)
                if (rl == 0 || rl > bw * 4) return null
                sumRowLens += rl
            }
            if (dataStart + bh * 2 + sumRowLens > end + 4) return null
        }

        val alpha = decodeGrayscaleImage(data, dataStart, end, bw, bh, depth, compression) ?: return null
        // Sanity check that tip isn't completely empty
        var nonZero = 0
        for (b in alpha) if ((b.toInt() and 0xFF) > 8) { nonZero++; if (nonZero > 4) break }
        if (nonZero <= 4) return null

        return AbrBrushSample("ABR Tip $index", bw, bh, alpha)
    }

    private fun decodeGrayscaleImage(
        data: ByteArray,
        start: Int,
        end: Int,
        width: Int,
        height: Int,
        depth: Int,
        compression: Int
    ): ByteArray? {
        val bytesPerSample = if (depth == 16) 2 else 1
        val rowBytes = width * bytesPerSample
        val out = ByteArray(width * height)

        if (compression == 0) {
            val needed = rowBytes * height
            if (start + needed > end) return null
            var src = start
            for (i in 0 until width * height) {
                out[i] = data[src] // MSB for 16-bit, or direct byte for 8-bit
                src += bytesPerSample
            }
            return out
        }

        if (compression == 1) {
            val tableSize = height * 2
            if (start + tableSize > end) return null
            val rowLengths = IntArray(height) { r -> readU16(data, start + r * 2) }
            var src = start + tableSize
            val rowBuf = ByteArray(rowBytes)
            for (y in 0 until height) {
                val rLen = rowLengths[y]
                if (src + rLen > end) return null
                decodePackBitsRow(data, src, rLen, rowBuf)
                src += rLen
                val dstOff = y * width
                for (x in 0 until width) {
                    out[dstOff + x] = rowBuf[x * bytesPerSample]
                }
            }
            return out
        }
        return null
    }

    private fun decodePackBitsRow(src: ByteArray, offset: Int, length: Int, dst: ByteArray) {
        var si = offset
        val sEnd = offset + length
        var di = 0
        while (si < sEnd && di < dst.size) {
            val n = src[si++].toInt() // signed byte -128..127
            when {
                n >= 0 -> {
                    val count = min(n + 1, min(sEnd - si, dst.size - di))
                    System.arraycopy(src, si, dst, di, count)
                    si += count
                    di += count
                }
                n != -128 -> {
                    val count = min(-n + 1, dst.size - di)
                    if (si >= sEnd) break
                    val v = src[si++]
                    for (k in 0 until count) dst[di++] = v
                }
            }
        }
    }

    private fun findAscii(data: ByteArray, needle: String, startFrom: Int): Int {
        val n = needle.toByteArray(Charsets.US_ASCII)
        val limit = data.size - n.size
        outer@ for (i in startFrom..limit) {
            for (j in n.indices) {
                if (data[i + j] != n[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readS32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readAllBytesCapped(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0
        while (true) {
            val r = input.read(buf)
            if (r <= 0) break
            val take = min(r, maxBytes - total)
            if (take <= 0) break
            out.write(buf, 0, take)
            total += take
        }
        return out.toByteArray()
    }
}
