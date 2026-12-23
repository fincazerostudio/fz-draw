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
    fun builtInBrushesAreConfigured() {
        assertEquals(10, BuiltInBrushes.all.size)
        BuiltInBrushes.all.forEach { preset ->
            assertNotNull(preset.id)
            assertTrue(preset.defaultSize in preset.minSize..preset.maxSize)
            assertTrue(preset.spacing > 0f)
        }
        assertEquals(16, com.fincazerostudio.fzdraw.model.PhotoshopToolbarSlots.all.size)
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
