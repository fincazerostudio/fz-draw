package com.fincazerostudio.fzdraw

import com.fincazerostudio.fzdraw.engine.DetectedShape
import com.fincazerostudio.fzdraw.engine.PsdCodec
import com.fincazerostudio.fzdraw.engine.QuickShapeDetector
import com.fincazerostudio.fzdraw.engine.StrokeSample
import com.fincazerostudio.fzdraw.model.BuiltInBrushes
import com.fincazerostudio.fzdraw.model.ColorUtils
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class QuickShapeAndColorTest {

    @Test
    fun detectsStraightLine() {
        val pts = (0..25).map { i ->
            val t = i / 25f
            StrokeSample(
                x = 100f + 400f * t,
                y = 200f + 150f * t + if (i % 2 == 0) 2f else -2f,
                pressure = 0.7f,
                tilt = 0f,
                orientation = 0f,
                timestampMs = i * 10L
            )
        }
        val detected = QuickShapeDetector.detect(pts)
        assertTrue("Expected Line QuickShape, got $detected", detected is DetectedShape.Line)
        val line = detected as DetectedShape.Line
        assertEquals(100f, line.x1, 0.01f)
        assertEquals(500f, line.x2, 0.01f)
    }

    @Test
    fun detectsCircle() {
        val cx = 400f
        val cy = 400f
        val r = 140f
        val pts = (0..48).map { i ->
            val a = (2.0 * PI * i / 48.0).toFloat()
            val wobble = if (i % 3 == 0) 4f else -3f
            StrokeSample(
                x = cx + (r + wobble) * cos(a),
                y = cy + (r + wobble) * sin(a),
                pressure = 0.65f,
                tilt = 0f,
                orientation = 0f,
                timestampMs = i * 10L
            )
        }
        val detected = QuickShapeDetector.detect(pts)
        assertTrue("Expected Ellipse/Circle QuickShape, got $detected", detected is DetectedShape.Ellipse)
        val ellipse = detected as DetectedShape.Ellipse
        assertTrue("Expected isCircle=true", ellipse.isCircle)
        assertEquals(r, ellipse.rx, 12f)
    }

    @Test
    fun hexColorParsingWorks() {
        assertEquals(0xFF38BDF8.toInt(), ColorUtils.parseHexOrNull("#38BDF8"))
        assertEquals(0xFFF59E0B.toInt(), ColorUtils.parseHexOrNull("f59e0b"))
        assertEquals("#38BDF8", ColorUtils.toHex(0xFF38BDF8.toInt()))
        assertNull(ColorUtils.parseHexOrNull("not-a-color"))
    }

    @Test
    fun builtInBrushesAndToolsAreConfigured() {
        assertEquals(18, BuiltInBrushes.all.size)
        BuiltInBrushes.all.forEach { preset ->
            assertNotNull(preset.id)
            assertTrue(preset.defaultSize in preset.minSize..preset.maxSize)
            assertTrue(preset.spacing > 0f)
            assertTrue(preset.flow in 0.05f..1f)
            assertTrue(preset.scatterCount in 1..6)
        }
        val slots = com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots.all
        assertEquals(18, slots.size)
        val totalTools = slots.sumOf { it.tools.size }
        assertEquals(34, totalTools)
        assertEquals(com.fincazerostudio.fzdraw.model.DrawingTool.entries.size, totalTools)
    }

    @Test
    fun abrParserParsesSampledBrushV1() {
        // Synthesize a valid Photoshop ABR v1 sampled 4x4 uncompressed brush binary
        val baos = java.io.ByteArrayOutputStream()
        fun writeU16(v: Int) { baos.write((v ushr 8) and 0xFF); baos.write(v and 0xFF) }
        fun writeS32(v: Int) {
            baos.write((v ushr 24) and 0xFF); baos.write((v ushr 16) and 0xFF)
            baos.write((v ushr 8) and 0xFF); baos.write(v and 0xFF)
        }
        writeU16(1) // version = 1
        writeU16(1) // count = 1
        writeU16(2) // brushType = 2 (sampled)
        val w = 4; val h = 4
        val brushBody = java.io.ByteArrayOutputStream().apply {
            repeat(4) { write(0) } // misc
            write(0); write(25) // spacing
            write(1) // antialias
            repeat(8) { write(0) } // short bounds
            // int bounds: top=0, left=0, bottom=4, right=4
            write(0); write(0); write(0); write(0)
            write(0); write(0); write(0); write(0)
            write(0); write(0); write(0); write(h)
            write(0); write(0); write(0); write(w)
            write(0); write(8) // depth = 8
            write(0) // compression = 0 (raw)
            for (i in 0 until w * h) write(200)
        }.toByteArray()
        writeS32(brushBody.size)
        baos.write(brushBody)

        val parsed = com.fincazerostudio.fzdraw.engine.AbrParser.parseAbrBytes(baos.toByteArray())
        assertEquals(1, parsed.size)
        assertEquals(4, parsed[0].width)
        assertEquals(4, parsed[0].height)
        assertEquals(16, parsed[0].alphaBytes.size)
        assertEquals(200, parsed[0].alphaBytes[0].toInt() and 0xFF)
    }

    @Test
    fun psdPackBitsRoundTripAndBlendKeys() {
        val sample = ByteArray(256) { i ->
            when {
                i in 10..60 -> 0x7F.toByte()
                i in 100..220 -> 0x00.toByte()
                else -> (i * 37).toByte()
            }
        }
        val encoded = PsdCodec.packBitsEncode(sample)
        assertTrue("PackBits should compress repeated runs", encoded.size < sample.size)
        val decoded = PsdCodec.packBitsDecode(encoded, sample.size)
        assertArrayEquals(sample, decoded)

        LayerBlendMode.entries.forEach { mode ->
            assertEquals(mode, LayerBlendMode.fromPsdKey(mode.psdKey))
        }
    }
}
