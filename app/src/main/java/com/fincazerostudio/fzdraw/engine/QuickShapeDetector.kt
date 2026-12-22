package com.fincazerostudio.fzdraw.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class StrokeSample(
    val x: Float,
    val y: Float,
    val pressure: Float,
    val tilt: Float,
    val orientation: Float,
    val timestampMs: Long
)

sealed class DetectedShape {
    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val avgPressure: Float
    ) : DetectedShape()

    data class Ellipse(
        val cx: Float,
        val cy: Float,
        val rx: Float,
        val ry: Float,
        val isCircle: Boolean,
        val avgPressure: Float
    ) : DetectedShape()
}

/**
 * Classifies a hand-drawn stroke into a clean geometric QuickShape (Line, Circle, or Ellipse)
 * when the artist pauses/holds the stylus at the end of a stroke.
 */
object QuickShapeDetector {

    fun detect(points: List<StrokeSample>): DetectedShape? {
        if (points.size < 6) return null

        val first = points.first()
        val last = points.last()

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var totalLen = 0f
        var pressureSum = 0f

        for (i in points.indices) {
            val p = points[i]
            minX = min(minX, p.x)
            maxX = max(maxX, p.x)
            minY = min(minY, p.y)
            maxY = max(maxY, p.y)
            pressureSum += p.pressure
            if (i > 0) {
                totalLen += hypot(p.x - points[i - 1].x, p.y - points[i - 1].y)
            }
        }

        val avgPressure = (pressureSum / points.size).coerceIn(0.25f, 1f)
        val diag = hypot(maxX - minX, maxY - minY)
        if (diag < 35f || totalLen < 45f) return null

        // 1. Check Straight Line: distance from start to end vs total path length & max perpendicular deviation
        val endDist = hypot(last.x - first.x, last.y - first.y)
        if (endDist > 35f && endDist / totalLen > 0.78f) {
            var maxPerp = 0f
            val dx = last.x - first.x
            val dy = last.y - first.y
            for (p in points) {
                val perp = abs(dy * p.x - dx * p.y + last.x * first.y - last.y * first.x) / endDist
                if (perp > maxPerp) maxPerp = perp
            }
            if (maxPerp < max(24f, endDist * 0.14f)) {
                return DetectedShape.Line(first.x, first.y, last.x, last.y, avgPressure)
            }
        }

        // 2. Check Closed Circle / Ellipse
        val closeDist = hypot(last.x - first.x, last.y - first.y)
        val bboxW = maxX - minX
        val bboxH = maxY - minY
        if (bboxW > 30f && bboxH > 30f && closeDist < diag * 0.36f) {
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val rx = bboxW * 0.5f
            val ry = bboxH * 0.5f

            var errSum = 0f
            for (p in points) {
                val nx = (p.x - cx) / rx
                val ny = (p.y - cy) / ry
                val r = sqrt(nx * nx + ny * ny)
                errSum += abs(r - 1f)
            }
            val meanErr = errSum / points.size
            if (meanErr < 0.24f) {
                val ratio = min(rx, ry) / max(rx, ry)
                val isCircle = ratio > 0.84f
                val finalRx = if (isCircle) (rx + ry) * 0.5f else rx
                val finalRy = if (isCircle) finalRx else ry
                return DetectedShape.Ellipse(cx, cy, finalRx, finalRy, isCircle, avgPressure)
            }
        }

        return null
    }

    fun generateSamples(shape: DetectedShape): List<StrokeSample> {
        val out = mutableListOf<StrokeSample>()
        when (shape) {
            is DetectedShape.Line -> {
                val dist = hypot(shape.x2 - shape.x1, shape.y2 - shape.y1)
                val steps = max(8, (dist / 6f).toInt())
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    out.add(
                        StrokeSample(
                            x = shape.x1 + (shape.x2 - shape.x1) * t,
                            y = shape.y1 + (shape.y2 - shape.y1) * t,
                            pressure = shape.avgPressure,
                            tilt = 0f,
                            orientation = 0f,
                            timestampMs = i.toLong()
                        )
                    )
                }
            }
            is DetectedShape.Ellipse -> {
                val circumference = (PI * (3 * (shape.rx + shape.ry) - sqrt((3 * shape.rx + shape.ry) * (shape.rx + 3 * shape.ry)))).toFloat()
                val steps = max(48, (circumference / 6f).toInt())
                for (i in 0..steps) {
                    val angle = (2.0 * PI * i / steps).toFloat()
                    out.add(
                        StrokeSample(
                            x = shape.cx + shape.rx * cos(angle),
                            y = shape.cy + shape.ry * sin(angle),
                            pressure = shape.avgPressure,
                            tilt = 0f,
                            orientation = 0f,
                            timestampMs = i.toLong()
                        )
                    )
                }
            }
        }
        return out
    }
}
