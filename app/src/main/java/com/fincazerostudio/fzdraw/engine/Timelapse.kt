package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Small pictures of an artwork as it grows, kept in its project folder and played back as a time-lapse. */
object Timelapse {
    const val MAX_FRAMES = 600
    private const val MAX_DIM = 960
    private const val DIR = "timelapse"

    /** Takes a small picture of the artwork. Call on the main thread, because that's where drawing happens. */
    fun snapshot(doc: CanvasDocument): Bitmap {
        val scale = min(1f, MAX_DIM.toFloat() / max(doc.width, doc.height))
        val w = max(1, (doc.width * scale).roundToInt())
        val h = max(1, (doc.height * scale).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(doc.compositeBitmap, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun frames(projectDir: File): List<File> =
        File(projectDir, DIR).listFiles { f -> f.name.endsWith(".jpg") }?.sortedBy { it.name } ?: emptyList()

    /**
     * Adds a frame. When there are [maxFrames], every second one is dropped and from then on only every
     * second new one is kept, so the whole story stays, evenly spaced, in a fixed amount of storage.
     */
    fun addFrame(projectDir: File, frame: Bitmap, maxFrames: Int = MAX_FRAMES) {
        val dir = File(projectDir, DIR).apply { mkdirs() }
        val counter = File(dir, "counter.txt")
        val saved = counter.takeIf { it.exists() }?.readText()?.split(" ")?.mapNotNull { it.toIntOrNull() }
        var stride = saved?.getOrNull(1)?.coerceAtLeast(1) ?: 1
        val number = saved?.getOrNull(0) ?: ((frames(projectDir).lastOrNull()?.nameWithoutExtension?.toIntOrNull() ?: -1) + 1)
        if (number % stride == 0) {
            val tmp = File(dir, "frame.tmp")
            val ok = FileOutputStream(tmp).use { frame.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (!ok || !tmp.renameTo(File(dir, "%08d.jpg".format(java.util.Locale.US, number)))) {
                tmp.delete()
                throw IOException("Could not save time-lapse frame")
            }
            val all = frames(projectDir)
            if (all.size >= maxFrames) {
                stride *= 2
                all.filter { (it.nameWithoutExtension.toIntOrNull() ?: 0) % stride != 0 }.forEach { it.delete() }
            }
        }
        counter.writeText("${number + 1} $stride")
    }

    fun erase(projectDir: File) {
        File(projectDir, DIR).deleteRecursively()
    }

    fun framesPerSecond(frameCount: Int): Int = (frameCount / 20).coerceIn(6, 30)

    /** Encodes [frames] as an H.264 MP4 with the tablet's built-in video encoder. */
    fun encodeVideo(frames: List<File>, out: File, onProgress: (Float) -> Unit = {}) {
        val last = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(frames.lastOrNull()?.absolutePath ?: throw IOException("Nothing recorded yet"), last)
        if (last.outWidth <= 0) throw IOException("Could not read the recording")
        // Video encoders want sizes in steps of 16
        val w = max(16, last.outWidth / 16 * 16)
        val h = max(16, last.outHeight / 16 * 16)
        val fps = framesPerSecond(frames.size)
        val total = frames.size + fps * 2 // hold the finished picture for 2 seconds

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, max(1_500_000, w * h * 6))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        var muxing = false
        val canvasBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val info = MediaCodec.BufferInfo()
            var track = -1
            var next = 0
            var inputDone = false
            var idleRounds = 0
            while (true) {
                var progressed = false
                if (!inputDone) {
                    val input = codec.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        progressed = true
                        val timeUs = next * 1_000_000L / fps
                        if (next >= total) {
                            codec.queueInputBuffer(input, 0, 0, timeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if (next < frames.size) {
                                BitmapFactory.decodeFile(frames[next].absolutePath)?.let {
                                    drawFitted(it, canvasBmp)
                                    it.recycle()
                                    canvasBmp.getPixels(pixels, 0, w, 0, 0, w, h)
                                }
                            }
                            val image = codec.getInputImage(input) ?: throw IOException("This tablet's video encoder isn't supported")
                            fillYuv(image, pixels, w, h)
                            codec.queueInputBuffer(input, 0, w * h * 3 / 2, timeUs, 0)
                            next++
                            onProgress(next.toFloat() / total)
                        }
                    }
                }
                val output = codec.dequeueOutputBuffer(info, 10_000)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(codec.outputFormat)
                    mux.start()
                    muxing = true
                    progressed = true
                } else if (output >= 0) {
                    progressed = true
                    val data = codec.getOutputBuffer(output)
                    val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (data != null && info.size > 0 && muxing && !isConfig) {
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        mux.writeSampleData(track, data, info)
                    }
                    codec.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                idleRounds = if (progressed) 0 else idleRounds + 1
                if (idleRounds > 500) throw IOException("The video encoder stopped responding")
            }
            if (!muxing) throw IOException("The video encoder produced nothing")
            mux.stop()
            muxing = false
        } finally {
            canvasBmp.recycle()
            runCatching { codec.stop() }
            codec.release()
            if (muxing) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun drawFitted(src: Bitmap, target: Bitmap) {
        val scale = min(target.width.toFloat() / src.width, target.height.toFloat() / src.height)
        val w = src.width * scale
        val h = src.height * scale
        val l = (target.width - w) / 2f
        val t = (target.height - h) / 2f
        Canvas(target).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun fillYuv(image: Image, argb: IntArray, w: Int, h: Int) {
        val yuv = argbToYuv420(argb, w, h)
        val sources = listOf(Triple(0, w, h), Triple(w * h, w / 2, h / 2), Triple(w * h * 5 / 4, w / 2, h / 2))
        sources.forEachIndexed { p, (start, pw, ph) ->
            val plane = image.planes[p]
            val buffer = plane.buffer
            for (y in 0 until ph) for (x in 0 until pw) {
                buffer.put(y * plane.rowStride + x * plane.pixelStride, yuv[start + y * pw + x])
            }
        }
    }

    /** Converts screen colors (red, green, blue) to video colors (brightness, then two half-size color layers). */
    fun argbToYuv420(argb: IntArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(w * h * 3 / 2)
        var u = w * h
        var v = w * h * 5 / 4
        for (y in 0 until h) for (x in 0 until w) {
            val c = argb[y * w + x]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            out[y * w + x] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
            if (y % 2 == 0 && x % 2 == 0) {
                out[u++] = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte()
                out[v++] = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte()
            }
        }
        return out
    }
}
