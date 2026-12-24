package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerState
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.min

/**
 * Pure-Kotlin, zero-dependency Adobe Photoshop (.PSD) layered reader & writer.
 * Compatible with Photoshop, PhotoCraft, GIMP, and Krita:
 * - Writes 8-bit RGB/RGBA layered PSDs with PackBits RLE compression, blend modes, opacity,
 *   visibility, clipping flags, layer names, and a merged composite preview.
 * - Reads standard 8-bit RGB/RGBA PSDs (both raw and PackBits RLE) back into CanvasDocument.
 */
object PsdCodec {

    private const val MAX_DIMENSION = 4096
    private const val MAX_LAYER_PIXELS = 64L * 1024 * 1024
    private const val MAX_TOTAL_LAYER_BYTES = 1024L * 1024 * 1024

    fun writePsd(doc: CanvasDocument, out: OutputStream) {
        val dos = DataOutputStream(BufferedOutputStream(out))
        val w = doc.width
        val h = doc.height

        // 1. File Header (26 bytes)
        dos.writeBytes("8BPS")
        dos.writeShort(1) // Version 1 (PSD)
        dos.write(ByteArray(6)) // Reserved
        dos.writeShort(4) // Channels: R, G, B, A
        dos.writeInt(h)
        dos.writeInt(w)
        dos.writeShort(8) // 8 bits per channel
        dos.writeShort(3) // Color Mode: RGB

        // 2. Color Mode Data (empty)
        dos.writeInt(0)

        // 3. Image Resources (empty)
        dos.writeInt(0)

        // 4. Layer and Mask Information Section
        data class EncodedLayer(
            val name: String,
            val blendKey: String,
            val opacity: Int,
            val clipping: Boolean,
            val visible: Boolean,
            val channels: List<Pair<Int, ByteArray>> // channelId -> complete channel block (2B comp + data)
        )

        val encodedLayers = mutableListOf<EncodedLayer>()
        if (doc.backgroundVisible) {
            val bgPixels = IntArray(w * h) { doc.backgroundColor or 0xFF000000.toInt() }
            encodedLayers.add(
                EncodedLayer(
                    name = "Background",
                    blendKey = LayerBlendMode.NORMAL.psdKey,
                    opacity = 255,
                    clipping = false,
                    visible = true,
                    channels = encodeRgbaChannelsRle(bgPixels, w, h)
                )
            )
        }

        for (layer in doc.layers) {
            val rendered = doc.renderLayerFlattenedForExport(layer)
            val pixels = IntArray(w * h)
            rendered.getPixels(pixels, 0, w, 0, 0, w, h)
            if (rendered !== layer.bitmap) rendered.recycle()
            encodedLayers.add(
                EncodedLayer(
                    name = layer.state.name.take(60),
                    blendKey = layer.state.blendMode.psdKey,
                    opacity = (layer.state.opacity.coerceIn(0f, 1f) * (doc.groupOf(layer)?.opacity ?: 1f) * 255f).toInt(),
                    clipping = layer.state.clippingMask,
                    visible = doc.isShown(layer),
                    channels = encodeRgbaChannelsRle(pixels, w, h)
                )
            )
        }

        val layerInfoBaos = ByteArrayOutputStream()
        val ldos = DataOutputStream(layerInfoBaos)
        // Negative layer count tells Photoshop/PhotoCraft the first alpha channel holds merged transparency
        ldos.writeShort(-encodedLayers.size)

        // Layer records
        for (el in encodedLayers) {
            ldos.writeInt(0) // top
            ldos.writeInt(0) // left
            ldos.writeInt(h) // bottom
            ldos.writeInt(w) // right
            ldos.writeShort(el.channels.size)
            for ((chId, bytes) in el.channels) {
                ldos.writeShort(chId)
                ldos.writeInt(bytes.size)
            }
            ldos.writeBytes("8BIM")
            ldos.writeBytes(el.blendKey.padEnd(4, ' ').take(4))
            ldos.writeByte(el.opacity)
            ldos.writeByte(if (el.clipping) 1 else 0)
            val flags = if (el.visible) 0 else 2 // bit 1 = hidden
            ldos.writeByte(flags)
            ldos.writeByte(0) // filler

            val nameBytes = el.name.toByteArray(Charsets.ISO_8859_1)
            val nameLen = min(255, nameBytes.size)
            val paddedNameTotal = ((1 + nameLen + 3) / 4) * 4
            val extraLen = 4 + 4 + paddedNameTotal
            ldos.writeInt(extraLen)
            ldos.writeInt(0) // layer mask data length
            ldos.writeInt(0) // blending ranges length
            ldos.writeByte(nameLen)
            ldos.write(nameBytes, 0, nameLen)
            repeat(paddedNameTotal - (1 + nameLen)) { ldos.writeByte(0) }
        }

        // Channel image data for each layer
        for (el in encodedLayers) {
            for ((_, bytes) in el.channels) {
                ldos.write(bytes)
            }
        }
        ldos.flush()
        var layerInfoBytes = layerInfoBaos.toByteArray()
        if (layerInfoBytes.size % 2 != 0) {
            layerInfoBytes += 0.toByte()
        }

        val totalLayerMaskSectionLen = 4 + layerInfoBytes.size + 4
        dos.writeInt(totalLayerMaskSectionLen)
        dos.writeInt(layerInfoBytes.size)
        dos.write(layerInfoBytes)
        dos.writeInt(0) // Global layer mask info length

        // 5. Merged Image Data Section (PackBits RLE planar R, G, B, A)
        val flatBmp = doc.exportFlattenedBitmap(includeBackground = doc.backgroundVisible)
        val flatPixels = IntArray(w * h)
        flatBmp.getPixels(flatPixels, 0, w, 0, 0, w, h)
        flatBmp.recycle()

        val mergedRows = ArrayList<ByteArray>(h * 4)
        val channelOrder = intArrayOf(16, 8, 0, 24) // R, G, B, A shifts
        val rowBuf = ByteArray(w)
        for (shift in channelOrder) {
            for (y in 0 until h) {
                val off = y * w
                for (x in 0 until w) {
                    rowBuf[x] = ((flatPixels[off + x] ushr shift) and 0xFF).toByte()
                }
                mergedRows.add(packBitsEncode(rowBuf))
            }
        }
        dos.writeShort(1) // PackBits RLE
        for (r in mergedRows) {
            dos.writeShort(r.size)
        }
        for (r in mergedRows) {
            dos.write(r)
        }
        dos.flush()
    }

    fun readPsd(input: InputStream, fallbackTitle: String = "Imported PSD"): CanvasDocument {
        val dis = DataInputStream(BufferedInputStream(input))
        val sig = ByteArray(4)
        dis.readFully(sig)
        require(String(sig, Charsets.US_ASCII) == "8BPS") { "Not a valid PSD file" }
        val version = dis.readUnsignedShort()
        require(version == 1) { "Unsupported PSD version $version (PSB not supported yet)" }
        dis.skipBytes(6)
        val numChannels = dis.readUnsignedShort()
        val height = dis.readInt()
        val width = dis.readInt()
        require(numChannels in 1..56 && width >= 1 && height >= 1) { "Damaged PSD header" }
        require(width <= MAX_DIMENSION && height <= MAX_DIMENSION) {
            "$width × $height is too big (limit is $MAX_DIMENSION × $MAX_DIMENSION)"
        }
        val depth = dis.readUnsignedShort()
        val colorMode = dis.readUnsignedShort()
        require(depth == 8 && colorMode == 3) { "Only 8-bit RGB PSD files are supported" }

        // Skip Color Mode Data
        val colorModeLen = dis.readInt()
        require(colorModeLen >= 0) { "Damaged PSD file" }
        skipFully(dis, colorModeLen.toLong())

        // Skip Image Resources
        val resourcesLen = dis.readInt()
        require(resourcesLen >= 0) { "Damaged PSD file" }
        skipFully(dis, resourcesLen.toLong())

        // Layer and Mask Information Section
        val layerMaskSectionLen = dis.readInt()
        val loadedLayers = mutableListOf<DrawingLayer>()

        if (layerMaskSectionLen > 0) {
            val sectionBytes = readExactly(dis, layerMaskSectionLen)
            val ldis = DataInputStream(sectionBytes.inputStream())
            val layerInfoLen = ldis.readInt()
            if (layerInfoLen > 0) {
                val rawCount = ldis.readShort().toInt()
                val layerCount = kotlin.math.abs(rawCount)
                val canvasBytes = width.toLong() * height * 4

                data class ParsedRecord(
                    val top: Int,
                    val left: Int,
                    val bottom: Int,
                    val right: Int,
                    val channelInfos: List<Pair<Int, Int>>, // id -> dataLength
                    val blendMode: LayerBlendMode,
                    val opacity: Float,
                    val clipping: Boolean,
                    val visible: Boolean,
                    val name: String
                )

                val records = ArrayList<ParsedRecord>(layerCount)
                for (i in 0 until layerCount) {
                    val top = ldis.readInt()
                    val left = ldis.readInt()
                    val bottom = ldis.readInt()
                    val right = ldis.readInt()
                    val chCount = ldis.readUnsignedShort()
                    val chInfos = ArrayList<Pair<Int, Int>>(chCount)
                    for (c in 0 until chCount) {
                        val chId = ldis.readShort().toInt()
                        val chLen = ldis.readInt()
                        require(chLen >= 0) { "Damaged PSD layer" }
                        chInfos.add(chId to chLen)
                    }
                    val bim = ByteArray(4)
                    ldis.readFully(bim)
                    val blendBytes = ByteArray(4)
                    ldis.readFully(blendBytes)
                    val blendMode = LayerBlendMode.fromPsdKey(String(blendBytes, Charsets.US_ASCII))
                    val opacity = ldis.readUnsignedByte() / 255f
                    val clipping = ldis.readUnsignedByte() != 0
                    val flags = ldis.readUnsignedByte()
                    val visible = (flags and 2) == 0
                    ldis.readUnsignedByte() // filler

                    val extraLen = ldis.readInt()
                    require(extraLen in 0..ldis.available()) { "Damaged PSD layer" }
                    val extraBytes = ByteArray(extraLen)
                    ldis.readFully(extraBytes)
                    val layerName = parseLayerNameFromExtra(extraBytes) ?: "Layer ${i + 1}"

                    records.add(
                        ParsedRecord(top, left, bottom, right, chInfos, blendMode, opacity, clipping, visible, layerName)
                    )
                }

                for (rec in records) {
                    val layerW = (rec.right.toLong() - rec.left).coerceAtLeast(0)
                    val layerH = (rec.bottom.toLong() - rec.top).coerceAtLeast(0)
                    require(layerW <= 300_000 && layerH <= 300_000 && layerW * layerH <= MAX_LAYER_PIXELS) {
                        "A layer in this PSD is too big"
                    }
                    val lw = layerW.toInt()
                    val lh = layerH.toInt()
                    val channelData = HashMap<Int, ByteArray>()
                    for ((chId, chLen) in rec.channelInfos) {
                        if (chLen < 2) {
                            skipFully(ldis, chLen.toLong())
                            continue
                        }
                        require(chLen <= ldis.available()) { "Damaged PSD layer" }
                        val block = ByteArray(chLen)
                        ldis.readFully(block)
                        if (lw > 0 && lh > 0 && chId in -1..2) {
                            channelData[chId] = decodeChannelBlock(block, lw, lh)
                        }
                    }

                    // Folder markers and adjustment layers hold no pixels, so don't spend memory on them
                    if (lw == 0 || lh == 0) continue
                    require((loadedLayers.size + 1) * canvasBytes <= MAX_TOTAL_LAYER_BYTES) {
                        "This PSD has too many layers for a tablet"
                    }
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    run {
                        val rCh = channelData[0]
                        val gCh = channelData[1]
                        val bCh = channelData[2]
                        val aCh = channelData[-1]
                        val pixels = IntArray(lw * lh)
                        for (idx in pixels.indices) {
                            val rv = rCh?.get(idx)?.toInt()?.and(0xFF) ?: 0
                            val gv = gCh?.get(idx)?.toInt()?.and(0xFF) ?: 0
                            val bv = bCh?.get(idx)?.toInt()?.and(0xFF) ?: 0
                            val av = aCh?.get(idx)?.toInt()?.and(0xFF) ?: 255
                            pixels[idx] = (av shl 24) or (rv shl 16) or (gv shl 8) or bv
                        }
                        val layerCrop = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888)
                        layerCrop.setPixels(pixels, 0, lw, 0, 0, lw, lh)
                        android.graphics.Canvas(bmp).drawBitmap(layerCrop, rec.left.toFloat(), rec.top.toFloat(), null)
                        layerCrop.recycle()
                    }
                    loadedLayers.add(
                        DrawingLayer(
                            state = LayerState(
                                name = rec.name,
                                visible = rec.visible,
                                opacity = rec.opacity,
                                blendMode = rec.blendMode,
                                clippingMask = rec.clipping
                            ),
                            bitmap = bmp
                        )
                    )
                }
            }
        }

        // If PSD had no separate layers, decode the merged Image Data section as Layer 1
        if (loadedLayers.isEmpty()) {
            val comp = dis.readUnsignedShort()
            val planeSize = width * height
            val planes = Array(min(4, numChannels)) { ByteArray(planeSize) }
            if (comp == 0) {
                for (c in planes.indices) dis.readFully(planes[c])
            } else if (comp == 1) {
                val rowCounts = IntArray(numChannels * height) { dis.readUnsignedShort() }
                for (c in 0 until numChannels) {
                    var offset = 0
                    for (y in 0 until height) {
                        val rowData = ByteArray(rowCounts[c * height + y])
                        dis.readFully(rowData)
                        if (c < planes.size) {
                            val decoded = packBitsDecode(rowData, width)
                            System.arraycopy(decoded, 0, planes[c], offset, width)
                            offset += width
                        }
                    }
                }
            } else {
                throw IllegalArgumentException("This PSD uses unsupported compression")
            }
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(planeSize)
            for (i in 0 until planeSize) {
                val r = planes.getOrNull(0)?.get(i)?.toInt()?.and(0xFF) ?: 0
                val g = planes.getOrNull(1)?.get(i)?.toInt()?.and(0xFF) ?: 0
                val b = planes.getOrNull(2)?.get(i)?.toInt()?.and(0xFF) ?: 0
                val a = if (planes.size >= 4) planes[3][i].toInt() and 0xFF else 255
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            bmp.setPixels(pixels, 0, width, 0, 0, width, height)
            loadedLayers.add(DrawingLayer(LayerState(name = "Layer 1"), bmp))
        }

        return CanvasDocument(
            title = fallbackTitle,
            width = width,
            height = height,
            backgroundColor = Color.WHITE,
            backgroundVisible = false,
            initialLayers = loadedLayers
        )
    }

    private fun parseLayerNameFromExtra(extra: ByteArray): String? {
        return try {
            val dis = DataInputStream(extra.inputStream())
            val maskLen = dis.readInt()
            skipFully(dis, maskLen.toLong())
            val blendRangesLen = dis.readInt()
            skipFully(dis, blendRangesLen.toLong())
            val nameLen = dis.readUnsignedByte()
            val nameBytes = ByteArray(nameLen)
            dis.readFully(nameBytes)
            String(nameBytes, Charsets.ISO_8859_1).trim().ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeChannelBlock(block: ByteArray, w: Int, h: Int): ByteArray {
        val dis = DataInputStream(block.inputStream())
        val comp = dis.readUnsignedShort()
        val out = ByteArray(w * h)
        if (comp == 0) {
            val avail = min(out.size, block.size - 2)
            System.arraycopy(block, 2, out, 0, avail)
        } else if (comp == 1) {
            val rowLens = IntArray(h) { dis.readUnsignedShort() }
            var offset = 0
            for (y in 0 until h) {
                val rowData = ByteArray(rowLens[y])
                dis.readFully(rowData)
                val dec = packBitsDecode(rowData, w)
                System.arraycopy(dec, 0, out, offset, min(w, out.size - offset))
                offset += w
            }
        } else {
            throw IllegalArgumentException("This PSD uses unsupported compression")
        }
        return out
    }

    private fun encodeRgbaChannelsRle(pixels: IntArray, w: Int, h: Int): List<Pair<Int, ByteArray>> {
        // Channel order: -1 (Alpha), 0 (Red), 1 (Green), 2 (Blue)
        val specs = listOf(-1 to 24, 0 to 16, 1 to 8, 2 to 0)
        val rowBuf = ByteArray(w)
        return specs.map { (chId, shift) ->
            val rows = ArrayList<ByteArray>(h)
            for (y in 0 until h) {
                val off = y * w
                for (x in 0 until w) {
                    rowBuf[x] = ((pixels[off + x] ushr shift) and 0xFF).toByte()
                }
                rows.add(packBitsEncode(rowBuf))
            }
            val baos = ByteArrayOutputStream()
            val dos = DataOutputStream(baos)
            dos.writeShort(1) // PackBits RLE
            for (r in rows) dos.writeShort(r.size)
            for (r in rows) dos.write(r)
            dos.flush()
            chId to baos.toByteArray()
        }
    }

    internal fun packBitsEncode(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(input.size)
        var i = 0
        val n = input.size
        while (i < n) {
            var runLen = 1
            while (i + runLen < n && runLen < 128 && input[i + runLen] == input[i]) {
                runLen++
            }
            if (runLen >= 3) {
                out.write((257 - runLen) and 0xFF)
                out.write(input[i].toInt() and 0xFF)
                i += runLen
            } else {
                val litStart = i
                var litLen = 0
                while (i < n && litLen < 128) {
                    if (i + 2 < n && input[i] == input[i + 1] && input[i] == input[i + 2]) break
                    i++
                    litLen++
                }
                out.write((litLen - 1) and 0xFF)
                out.write(input, litStart, litLen)
            }
        }
        return out.toByteArray()
    }

    internal fun packBitsDecode(input: ByteArray, expectedLen: Int): ByteArray {
        val out = ByteArray(expectedLen)
        var inPos = 0
        var outPos = 0
        while (inPos < input.size && outPos < expectedLen) {
            val header = input[inPos++].toInt() // signed byte -128..127
            when {
                header in 0..127 -> {
                    val count = header + 1
                    val toCopy = min(count, min(input.size - inPos, expectedLen - outPos))
                    System.arraycopy(input, inPos, out, outPos, toCopy)
                    inPos += count
                    outPos += toCopy
                }
                header in -127..-1 -> {
                    val count = 1 - header
                    if (inPos >= input.size) break
                    val value = input[inPos++]
                    val toFill = min(count, expectedLen - outPos)
                    for (k in 0 until toFill) out[outPos + k] = value
                    outPos += toFill
                }
                else -> Unit // -128 is no-op
            }
        }
        return out
    }

    /**
     * Reads [length] bytes in small pieces. The length comes from the file, so it can't be trusted:
     * reserving it all up front would let a tiny fake file use up the tablet's memory.
     */
    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val out = ByteArrayOutputStream(min(length, 64 * 1024))
        val buffer = ByteArray(64 * 1024)
        var remaining = length
        while (remaining > 0) {
            val n = input.read(buffer, 0, min(buffer.size, remaining))
            if (n < 0) throw EOFException("PSD file is cut short")
            out.write(buffer, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun skipFully(dis: DataInputStream, bytes: Long) {
        var remaining = bytes
        while (remaining > 0) {
            val skipped = dis.skip(remaining)
            if (skipped <= 0) {
                if (dis.read() == -1) break
                remaining -= 1
            } else {
                remaining -= skipped
            }
        }
    }
}
