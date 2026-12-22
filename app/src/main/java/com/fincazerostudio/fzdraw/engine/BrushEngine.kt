package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.BrushKind
import com.fincazerostudio.fzdraw.model.BrushPreset
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural pressure- and tilt-sensitive brush, smudge, eraser, and layer-mask engine.
 * Respects active Photoshop-style selections (clipPath) and Layer Mask painting (black hides / white reveals).
 */
class BrushEngine {

    private val stampCache = HashMap<BrushKind, Bitmap>()
    private val stampMatrix = Matrix()
    private val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Smudge scratch buffer
    private var smudgeSampleBitmap: Bitmap? = null
    private var smudgeSampleCanvas: Canvas? = null
    private val smudgeMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    // Active stroke interpolation state
    private var hasLastSample = false
    private var smoothX = 0f
    private var smoothY = 0f
    private var smoothPressure = 0.5f
    private var smoothTilt = 0f
    private var smoothOrientation = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var distanceCarry = 0f
    private var stampCounter = 0

    private val strokeDirtyRect = Rect()
    private var hasDirtyBounds = false

    fun beginStroke(
        sample: StrokeSample,
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path? = null
    ): Rect {
        hasLastSample = true
        smoothX = sample.x
        smoothY = sample.y
        smoothPressure = sample.pressure.coerceIn(0.02f, 1f)
        smoothTilt = sample.tilt.coerceIn(0f, 1.5f)
        smoothOrientation = sample.orientation
        lastMidX = sample.x
        lastMidY = sample.y
        distanceCarry = 0f
        stampCounter = 0
        hasDirtyBounds = false
        strokeDirtyRect.setEmpty()

        val segmentDirty = Rect()
        if (tool != DrawingTool.SMUDGE) {
            stampWithSymmetry(
                layer = layer,
                docWidth = docWidth,
                docHeight = docHeight,
                x = smoothX,
                y = smoothY,
                pressure = smoothPressure,
                tilt = smoothTilt,
                orientation = smoothOrientation,
                tool = tool,
                config = config,
                color = color,
                guideMode = guideMode,
                selectionClip = selectionClip,
                outDirty = segmentDirty
            )
        }
        unionStrokeDirty(segmentDirty)
        return segmentDirty
    }

    fun continueStroke(
        sample: StrokeSample,
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path? = null
    ): Rect {
        if (!hasLastSample) {
            return beginStroke(sample, layer, docWidth, docHeight, tool, config, color, guideMode, selectionClip)
        }

        val prevX = smoothX
        val prevY = smoothY
        val prevP = smoothPressure
        val prevTilt = smoothTilt

        val sl = config.effectiveStreamline
        val alphaPos = (1f - sl * 0.78f).coerceIn(0.14f, 1f)
        val alphaPressure = 0.45f

        smoothX = prevX + (sample.x - prevX) * alphaPos
        smoothY = prevY + (sample.y - prevY) * alphaPos
        smoothPressure = prevP + (sample.pressure.coerceIn(0.02f, 1f) - prevP) * alphaPressure
        smoothTilt = prevTilt + (sample.tilt.coerceIn(0f, 1.5f) - prevTilt) * 0.35f
        smoothOrientation = sample.orientation

        val midX = (prevX + smoothX) * 0.5f
        val midY = (prevY + smoothY) * 0.5f

        val segmentDirty = Rect()
        val approxLen = hypot(midX - lastMidX, midY - lastMidY) +
            hypot(prevX - lastMidX, prevY - lastMidY) * 0.15f

        if (approxLen < 0.25f) return segmentDirty

        val baseStep = max(1.2f, config.size * config.preset.spacing)
        val subSteps = max(1, ceil(approxLen / max(1f, baseStep * 0.5f)).toInt())

        var prevStepX = lastMidX
        var prevStepY = lastMidY
        var d = distanceCarry

        for (i in 1..subSteps) {
            val t = i.toFloat() / subSteps
            val inv = 1f - t
            val qx = inv * inv * lastMidX + 2f * inv * t * prevX + t * t * midX
            val qy = inv * inv * lastMidY + 2f * inv * t * prevY + t * t * midY
            val segDist = hypot(qx - prevStepX, qy - prevStepY)
            d += segDist

            val interpP = prevP + (smoothPressure - prevP) * t
            val interpTilt = prevTilt + (smoothTilt - prevTilt) * t
            val stepSpacing = max(
                1.0f,
                computeRadius(config, interpP, interpTilt) * 2f * config.preset.spacing
            )

            if (d >= stepSpacing) {
                if (tool == DrawingTool.SMUDGE && !layer.isEditingMaskActive) {
                    stampSmudgeWithSymmetry(
                        layer = layer,
                        docWidth = docWidth,
                        docHeight = docHeight,
                        fromX = prevStepX,
                        fromY = prevStepY,
                        toX = qx,
                        toY = qy,
                        pressure = interpP,
                        config = config,
                        guideMode = guideMode,
                        selectionClip = selectionClip,
                        outDirty = segmentDirty
                    )
                } else {
                    stampWithSymmetry(
                        layer = layer,
                        docWidth = docWidth,
                        docHeight = docHeight,
                        x = qx,
                        y = qy,
                        pressure = interpP,
                        tilt = interpTilt,
                        orientation = smoothOrientation,
                        tool = tool,
                        config = config,
                        color = color,
                        guideMode = guideMode,
                        selectionClip = selectionClip,
                        outDirty = segmentDirty
                    )
                }
                d %= stepSpacing
            }
            prevStepX = qx
            prevStepY = qy
        }

        distanceCarry = d
        lastMidX = midX
        lastMidY = midY

        unionStrokeDirty(segmentDirty)
        return segmentDirty
    }

    fun endStroke(): Rect? {
        hasLastSample = false
        return if (hasDirtyBounds && !strokeDirtyRect.isEmpty) Rect(strokeDirtyRect) else null
    }

    fun getCurrentStrokeDirtyRect(): Rect? =
        if (hasDirtyBounds && !strokeDirtyRect.isEmpty) Rect(strokeDirtyRect) else null

    fun replayStroke(
        samples: List<StrokeSample>,
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path? = null
    ): Rect {
        val totalDirty = Rect()
        if (samples.isEmpty()) return totalDirty
        val rawConfig = config.copy(streamlineOverride = 0.05f)
        totalDirty.union(beginStroke(samples.first(), layer, docWidth, docHeight, tool, rawConfig, color, guideMode, selectionClip))
        for (i in 1 until samples.size) {
            val seg = continueStroke(samples[i], layer, docWidth, docHeight, tool, rawConfig, color, guideMode, selectionClip)
            if (!seg.isEmpty) {
                if (totalDirty.isEmpty) totalDirty.set(seg) else totalDirty.union(seg)
            }
        }
        endStroke()
        return totalDirty
    }

    private fun computeRadius(config: ActiveBrushConfig, pressure: Float, tilt: Float): Float {
        val preset = config.preset
        val curvedP = pressure.coerceIn(0.02f, 1f).pow(config.pressureCurve)
        val minScale = (1f - preset.pressureSizeStrength * 0.88f).coerceIn(0.08f, 1f)
        val pScale = minScale + (1f - minScale) * curvedP
        val tiltBoost = if (config.tiltEnabled && tilt > 0.18f) {
            val tf = ((tilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
            1f + (preset.tiltWidthMultiplier - 1f) * tf * 0.45f
        } else 1f
        return max(0.75f, (config.size * 0.5f) * pScale * tiltBoost)
    }

    private fun stampWithSymmetry(
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        x: Float,
        y: Float,
        pressure: Float,
        tilt: Float,
        orientation: Float,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val cx = docWidth * 0.5f
        val cy = docHeight * 0.5f

        when (guideMode) {
            DrawingGuideMode.NONE, DrawingGuideMode.GRID_2D -> {
                stampSingle(layer, x, y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
            }
            DrawingGuideMode.SYMMETRY_VERTICAL -> {
                stampSingle(layer, x, y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
                stampSingle(layer, docWidth - x, y, pressure, tilt, -orientation, tool, config, color, selectionClip, outDirty)
            }
            DrawingGuideMode.SYMMETRY_HORIZONTAL -> {
                stampSingle(layer, x, y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
                stampSingle(layer, x, docHeight - y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
            }
            DrawingGuideMode.SYMMETRY_QUADRANT -> {
                stampSingle(layer, x, y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
                stampSingle(layer, docWidth - x, y, pressure, tilt, -orientation, tool, config, color, selectionClip, outDirty)
                stampSingle(layer, x, docHeight - y, pressure, tilt, orientation, tool, config, color, selectionClip, outDirty)
                stampSingle(layer, docWidth - x, docHeight - y, pressure, tilt, -orientation, tool, config, color, selectionClip, outDirty)
            }
            DrawingGuideMode.SYMMETRY_RADIAL -> {
                val dx = x - cx
                val dy = y - cy
                val sectors = 8
                for (k in 0 until sectors) {
                    val angle = (2.0 * PI * k / sectors).toFloat()
                    val ca = cos(angle)
                    val sa = sin(angle)
                    val rx = cx + dx * ca - dy * sa
                    val ry = cy + dx * sa + dy * ca
                    stampSingle(layer, rx, ry, pressure, tilt, orientation + angle, tool, config, color, selectionClip, outDirty)
                }
            }
        }
    }

    private fun stampSingle(
        layer: DrawingLayer,
        x: Float,
        y: Float,
        pressure: Float,
        tilt: Float,
        orientation: Float,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val preset = config.preset
        val curvedP = pressure.coerceIn(0.02f, 1f).pow(config.pressureCurve)

        val minSizeScale = (1f - preset.pressureSizeStrength * 0.88f).coerceIn(0.08f, 1f)
        val radius = max(0.75f, (config.size * 0.5f) * (minSizeScale + (1f - minSizeScale) * curvedP))

        val tiltFactor = if (config.tiltEnabled && tilt > 0.18f) {
            ((tilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
        } else 0f

        val scaleXFactor = 1f + (preset.tiltWidthMultiplier - 1f) * tiltFactor
        val scaleYFactor = preset.nibAspectRatio

        val minAlphaScale = (1f - preset.pressureOpacityStrength * 0.86f).coerceIn(0.06f, 1f)
        val pAlpha = minAlphaScale + (1f - minAlphaScale) * curvedP
        val tiltAlpha = 1f - preset.tiltSoftensOpacity * tiltFactor

        val flowBase = when (preset.kind) {
            BrushKind.SOFT_AIRBRUSH -> 0.16f
            BrushKind.WATERCOLOR_WASH -> 0.22f
            BrushKind.PENCIL_6B -> 0.52f
            BrushKind.CHISEL_MARKER -> 0.24f
            BrushKind.ROUND_PAINT -> 0.62f
            else -> 0.94f
        }
        val finalAlpha = (config.opacity * pAlpha * tiltAlpha * flowBase * 255f).toInt().coerceIn(2, 255)

        stampCounter++
        var drawX = x
        var drawY = y
        if (preset.scatter > 0f) {
            val h1 = hashFloat(stampCounter * 73856093) - 0.5f
            val h2 = hashFloat(stampCounter * 19349663) - 0.5f
            drawX += h1 * radius * preset.scatter * 2f
            drawY += h2 * radius * preset.scatter * 2f
        }

        val stamp = getOrCreateStamp(preset.kind)
        val halfStamp = stamp.width * 0.5f
        val sx = (radius * scaleXFactor) / halfStamp
        val sy = (radius * scaleYFactor) / halfStamp

        val angleDeg = when (preset.kind) {
            BrushKind.CALLIGRAPHY_NIB, BrushKind.CHISEL_MARKER -> {
                if (config.tiltEnabled && tilt > 0.25f) {
                    Math.toDegrees(orientation.toDouble()).toFloat()
                } else {
                    preset.fixedNibAngleDeg
                }
            }
            BrushKind.PENCIL_6B, BrushKind.ROUND_PAINT, BrushKind.WATERCOLOR_WASH -> {
                if (tiltFactor > 0.1f) {
                    Math.toDegrees(orientation.toDouble()).toFloat()
                } else {
                    (stampCounter * 47 % 360).toFloat()
                }
            }
            else -> 0f
        }

        stampMatrix.reset()
        stampMatrix.postTranslate(-halfStamp, -halfStamp)
        stampMatrix.postScale(sx, sy)
        if (angleDeg != 0f) {
            stampMatrix.postRotate(angleDeg)
        }
        stampMatrix.postTranslate(drawX, drawY)

        // Choose target canvas: Layer Mask (if editing mask) vs Layer Pixels
        val targetCanvas: Canvas
        if (layer.isEditingMaskActive && layer.maskCanvas != null) {
            targetCanvas = layer.maskCanvas!!
            // Photoshop Mask rule: Black conceals (erases mask alpha), White reveals (restores mask alpha)
            val lum = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
            val hideOnMask = tool == DrawingTool.ERASER || lum < 0.5f
            if (hideOnMask) {
                stampPaint.colorFilter = null
                stampPaint.blendMode = BlendMode.DST_OUT
                stampPaint.alpha = finalAlpha
            } else {
                stampPaint.colorFilter = BlendModeColorFilter(Color.WHITE, BlendMode.SRC_IN)
                stampPaint.blendMode = BlendMode.SRC_OVER
                stampPaint.alpha = finalAlpha
            }
        } else {
            targetCanvas = layer.canvas
            if (tool == DrawingTool.ERASER) {
                stampPaint.colorFilter = null
                stampPaint.blendMode = BlendMode.DST_OUT
                stampPaint.alpha = (config.opacity * pAlpha * 255f).toInt().coerceIn(4, 255)
            } else {
                stampPaint.colorFilter = BlendModeColorFilter(color or 0xFF000000.toInt(), BlendMode.SRC_IN)
                stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
                stampPaint.alpha = finalAlpha
            }
        }

        if (selectionClip != null && !selectionClip.isEmpty) {
            val sc = targetCanvas.save()
            targetCanvas.clipPath(selectionClip)
            targetCanvas.drawBitmap(stamp, stampMatrix, stampPaint)
            targetCanvas.restoreToCount(sc)
        } else {
            targetCanvas.drawBitmap(stamp, stampMatrix, stampPaint)
        }

        val maxR = ceil(radius * max(scaleXFactor, scaleYFactor) + 3f).toInt()
        val rect = Rect(
            floor(drawX - maxR).toInt(),
            floor(drawY - maxR).toInt(),
            ceil(drawX + maxR).toInt(),
            ceil(drawY + maxR).toInt()
        )
        if (outDirty.isEmpty) outDirty.set(rect) else outDirty.union(rect)
    }

    private fun stampSmudgeWithSymmetry(
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        guideMode: DrawingGuideMode,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        stampSmudgeSingle(layer, fromX, fromY, toX, toY, pressure, config, selectionClip, outDirty)
        if (guideMode == DrawingGuideMode.SYMMETRY_VERTICAL) {
            stampSmudgeSingle(layer, docWidth - fromX, fromY, docWidth - toX, toY, pressure, config, selectionClip, outDirty)
        }
    }

    private fun stampSmudgeSingle(
        layer: DrawingLayer,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val radius = max(6f, (config.size * 0.5f) * (0.45f + 0.55f * pressure))
        val diameter = max(12, ceil(radius * 2f).toInt()).coerceAtMost(256)
        val half = diameter / 2

        val sample = smudgeSampleBitmap
        if (sample == null || sample.isRecycled || sample.width != diameter) {
            sample?.recycle()
            val newBmp = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888)
            smudgeSampleBitmap = newBmp
            smudgeSampleCanvas = Canvas(newBmp)
        }
        val buf = smudgeSampleBitmap!!
        val bufCanvas = smudgeSampleCanvas!!
        bufCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val srcLeft = (fromX - half).toInt()
        val srcTop = (fromY - half).toInt()
        val srcRect = Rect(srcLeft, srcTop, srcLeft + diameter, srcTop + diameter)
        val dstRect = Rect(0, 0, diameter, diameter)
        bufCanvas.drawBitmap(layer.bitmap, srcRect, dstRect, null)

        smudgeMaskPaint.shader = RadialGradient(
            diameter * 0.5f,
            diameter * 0.5f,
            diameter * 0.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xAAFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        bufCanvas.drawRect(0f, 0f, diameter.toFloat(), diameter.toFloat(), smudgeMaskPaint)

        stampPaint.colorFilter = null
        stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        stampPaint.alpha = (config.opacity * (0.35f + 0.55f * pressure) * 255f).toInt().coerceIn(20, 235)

        if (selectionClip != null && !selectionClip.isEmpty) {
            val sc = layer.canvas.save()
            layer.canvas.clipPath(selectionClip)
            layer.canvas.drawBitmap(buf, toX - half, toY - half, stampPaint)
            layer.canvas.restoreToCount(sc)
        } else {
            layer.canvas.drawBitmap(buf, toX - half, toY - half, stampPaint)
        }

        val rect = Rect(
            floor(toX - half - 2).toInt(),
            floor(toY - half - 2).toInt(),
            ceil(toX + half + 2).toInt(),
            ceil(toY + half + 2).toInt()
        )
        if (outDirty.isEmpty) outDirty.set(rect) else outDirty.union(rect)
    }

    private fun unionStrokeDirty(rect: Rect) {
        if (rect.isEmpty) return
        if (!hasDirtyBounds) {
            strokeDirtyRect.set(rect)
            hasDirtyBounds = true
        } else {
            strokeDirtyRect.union(rect)
        }
    }

    private fun getOrCreateStamp(kind: BrushKind): Bitmap {
        return stampCache.getOrPut(kind) { generateStampBitmap(kind) }
    }

    private fun generateStampBitmap(kind: BrushKind): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val maxR = size * 0.48f
        val pixels = IntArray(size * size)

        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = (x - cx) / maxR
                val dy = (y - cy) / maxR
                val r = sqrt(dx * dx + dy * dy)

                val alphaF: Float = when (kind) {
                    BrushKind.STUDIO_INK, BrushKind.TECHNICAL_PEN -> ((1f - r) * 14f).coerceIn(0f, 1f)
                    BrushKind.SOFT_AIRBRUSH -> if (r >= 1f) 0f else exp(-3.8f * r * r) * (1f - r * r).coerceIn(0f, 1f)
                    BrushKind.PENCIL_6B -> {
                        if (r >= 1f) 0f else {
                            val edge = (1f - r.pow(2.2f)).coerceIn(0f, 1f)
                            val grain = valueNoise(x * 0.42f, y * 0.42f) * 0.65f +
                                valueNoise(x * 0.95f, y * 0.95f) * 0.35f
                            val tooth = ((grain - 0.22f) * 1.45f).coerceIn(0f, 1f)
                            (edge * tooth).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.ROUND_PAINT -> {
                        if (r >= 1f) 0f else {
                            val edge = ((1f - r) * 4.5f).coerceIn(0f, 1f)
                            val bristle = valueNoise(x * 0.28f, y * 0.85f)
                            (edge * (0.68f + 0.32f * bristle)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.WATERCOLOR_WASH -> {
                        if (r >= 1f) 0f else {
                            val wetRim = if (r < 0.78f) {
                                0.62f + 0.34f * (r / 0.78f).pow(2f)
                            } else {
                                ((1f - r) / 0.22f).coerceIn(0f, 1f) * 0.96f
                            }
                            val mottle = 0.72f + 0.28f * valueNoise(x * 0.18f, y * 0.18f)
                            (wetRim * mottle).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.CALLIGRAPHY_NIB -> ((1f - r) * 12f).coerceIn(0f, 1f)
                    BrushKind.CHISEL_MARKER -> {
                        val boxDist = max(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        val cornerSoft = ((1f - boxDist) * 10f).coerceIn(0f, 1f)
                        val tipEdge = ((1.18f - r) * 6f).coerceIn(0f, 1f)
                        min(cornerSoft, tipEdge)
                    }
                }

                val a = (alphaF * 255f).toInt().coerceIn(0, 255)
                pixels[y * size + x] = (a shl 24) or 0x00FFFFFF
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun hashFloat(seed: Int): Float {
        var x = seed
        x = (x shl 13) xor x
        val n = (x * (x * x * 15731 + 789221) + 1376312589) and 0x7fffffff
        return n / 2147483647f
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val u = fx * fx * (3f - 2f * fx)
        val v = fy * fy * (3f - 2f * fy)

        val n00 = hashFloat(ix * 374761393 + iy * 668265263)
        val n10 = hashFloat((ix + 1) * 374761393 + iy * 668265263)
        val n01 = hashFloat(ix * 374761393 + (iy + 1) * 668265263)
        val n11 = hashFloat((ix + 1) * 374761393 + (iy + 1) * 668265263)

        val nx0 = n00 + (n10 - n00) * u
        val nx1 = n01 + (n11 - n01) * u
        return nx0 + (nx1 - nx0) * v
    }

    fun renderBrushPreview(preset: BrushPreset, width: Int, height: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val layer = DrawingLayer(com.fincazerostudio.fzdraw.model.LayerState(name = "preview"), bmp)
        val previewSize = min(height * 0.42f, max(10f, preset.defaultSize * 0.55f))
        val cfg = ActiveBrushConfig(
            preset = preset,
            size = previewSize,
            opacity = preset.defaultOpacity,
            streamlineOverride = 0.1f,
            pressureCurve = 1.0f,
            tiltEnabled = false
        )
        val steps = 64
        val padX = width * 0.08f
        val samples = (0..steps).map { i ->
            val t = i.toFloat() / steps
            val x = padX + (width - padX * 2f) * t
            val y = height * 0.5f + sin(t * PI * 2.0).toFloat() * (height * 0.24f)
            val pressure = (0.12f + 0.88f * sin(t * PI).toFloat()).coerceIn(0.1f, 1f)
            StrokeSample(x, y, pressure, 0f, 0f, i.toLong())
        }
        replayStroke(samples, layer, width, height, DrawingTool.BRUSH, cfg, color, DrawingGuideMode.NONE)
        return bmp
    }

    fun recycle() {
        stampCache.values.forEach { if (!it.isRecycled) it.recycle() }
        stampCache.clear()
        smudgeSampleBitmap?.let { if (!it.isRecycled) it.recycle() }
        smudgeSampleBitmap = null
        smudgeSampleCanvas = null
    }
}
