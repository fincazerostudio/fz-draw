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
import com.fincazerostudio.fzdraw.model.SpongeMode
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Full Photoshop-grade procedural brush & retouching engine:
 * - 10 Brushes (Hard Round, Soft Round, 6B Pencil, Studio Ink, Fineliner, Airbrush, Acrylic, Watercolor, Calligraphy, Marker)
 * - Clone Stamp (S) with live moving source offset
 * - Spot Healing Brush (J) with perimeter-ring tone interpolation
 * - Dodge (O), Burn (O), Sponge (Saturate/Desaturate)
 * - Local Blur (R), Sharpen (R), and Smudge (R) brushes
 * - Layer Mask & Quick Mask painting + Selection clipping + Live Symmetry
 */
class BrushEngine {

    private val stampCache = HashMap<BrushKind, Bitmap>()
    private val stampMatrix = Matrix()
    private val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // Reusable scratch buffer for Smudge & Clone Stamp
    private var patchBufferBitmap: Bitmap? = null
    private var patchBufferCanvas: Canvas? = null
    private val radialMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    // Clone Stamp state
    var hasCloneSource: Boolean = false
        private set
    var cloneSourceX: Float = 0f
        private set
    var cloneSourceY: Float = 0f
        private set
    private var cloneOffsetX: Float = 0f
    private var cloneOffsetY: Float = 0f
    var liveCloneSampleX: Float = 0f
        private set
    var liveCloneSampleY: Float = 0f
        private set
    var spongeMode: SpongeMode = SpongeMode.SATURATE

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

    fun setCloneSource(x: Float, y: Float) {
        cloneSourceX = x
        cloneSourceY = y
        liveCloneSampleX = x
        liveCloneSampleY = y
        hasCloneSource = true
    }

    fun beginStroke(
        sample: StrokeSample,
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path? = null,
        quickMaskTarget: Bitmap? = null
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

        if (tool == DrawingTool.CLONE_STAMP && hasCloneSource) {
            cloneOffsetX = cloneSourceX - sample.x
            cloneOffsetY = cloneSourceY - sample.y
            liveCloneSampleX = cloneSourceX
            liveCloneSampleY = cloneSourceY
        }

        val segmentDirty = Rect()
        if (tool != DrawingTool.SMUDGE) {
            dispatchStamp(
                layer = layer,
                docWidth = docWidth,
                docHeight = docHeight,
                fromX = smoothX,
                fromY = smoothY,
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
                quickMaskTarget = quickMaskTarget,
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
        selectionClip: Path? = null,
        quickMaskTarget: Bitmap? = null
    ): Rect {
        if (!hasLastSample) {
            return beginStroke(sample, layer, docWidth, docHeight, tool, config, color, guideMode, selectionClip, quickMaskTarget)
        }

        val prevX = smoothX
        val prevY = smoothY
        val prevP = smoothPressure
        val prevTilt = smoothTilt

        val sl = config.effectiveStreamline
        val alphaPos = (1f - sl * 0.78f).coerceIn(0.14f, 1f)

        smoothX = prevX + (sample.x - prevX) * alphaPos
        smoothY = prevY + (sample.y - prevY) * alphaPos
        smoothPressure = prevP + (sample.pressure.coerceIn(0.02f, 1f) - prevP) * 0.45f
        smoothTilt = prevTilt + (sample.tilt.coerceIn(0f, 1.5f) - prevTilt) * 0.35f
        smoothOrientation = sample.orientation

        val midX = (prevX + smoothX) * 0.5f
        val midY = (prevY + smoothY) * 0.5f

        val segmentDirty = Rect()
        val approxLen = hypot(midX - lastMidX, midY - lastMidY) +
            hypot(prevX - lastMidX, prevY - lastMidY) * 0.15f

        if (approxLen < 0.25f) return segmentDirty

        // Retouching tools use slightly wider spacing (0.18-0.24) for 90 Hz responsiveness
        val effectiveSpacing = when (tool) {
            DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE,
            DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH, DrawingTool.SPOT_HEAL -> 0.22f
            DrawingTool.CLONE_STAMP -> 0.14f
            else -> config.preset.spacing
        }
        val baseStep = max(1.2f, config.size * effectiveSpacing)
        val subSteps = max(1, ceil(approxLen / max(1f, baseStep * 0.5f)).toInt())

        var prevStepX = lastMidX
        var prevStepY = lastMidY
        var d = distanceCarry

        for (i in 1..subSteps) {
            val t = i.toFloat() / subSteps
            val inv = 1f - t
            val qx = inv * inv * lastMidX + 2f * inv * t * prevX + t * t * midX
            val qy = inv * inv * lastMidY + 2f * inv * t * prevY + t * t * midY
            d += hypot(qx - prevStepX, qy - prevStepY)

            val interpP = prevP + (smoothPressure - prevP) * t
            val interpTilt = prevTilt + (smoothTilt - prevTilt) * t
            val stepSpacing = max(1.0f, computeRadius(config, interpP, interpTilt) * 2f * effectiveSpacing)

            if (d >= stepSpacing) {
                dispatchStamp(
                    layer = layer,
                    docWidth = docWidth,
                    docHeight = docHeight,
                    fromX = prevStepX,
                    fromY = prevStepY,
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
                    quickMaskTarget = quickMaskTarget,
                    outDirty = segmentDirty
                )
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

    private fun dispatchStamp(
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        fromX: Float,
        fromY: Float,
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
        quickMaskTarget: Bitmap?,
        outDirty: Rect
    ) {
        // Quick Mask mode overrides pixel tools to paint/erase the red selection mask
        if (quickMaskTarget != null) {
            stampQuickMask(quickMaskTarget, x, y, pressure, tool, config, color, outDirty)
            return
        }

        when (tool) {
            DrawingTool.SMUDGE -> {
                if (!layer.isEditingMaskActive) {
                    stampSmudgeSingle(layer, fromX, fromY, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.CLONE_STAMP -> {
                if (hasCloneSource && !layer.isEditingMaskActive) {
                    val srcX = x + cloneOffsetX
                    val srcY = y + cloneOffsetY
                    liveCloneSampleX = srcX
                    liveCloneSampleY = srcY
                    stampCloneSingle(layer, srcX, srcY, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.SPOT_HEAL -> {
                if (!layer.isEditingMaskActive) {
                    stampSpotHeal(layer, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE -> {
                if (!layer.isEditingMaskActive) {
                    stampToningBrush(layer, x, y, pressure, tool, config, selectionClip, outDirty)
                }
            }
            DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH -> {
                if (!layer.isEditingMaskActive) {
                    stampFocusBrush(layer, x, y, pressure, tool == DrawingTool.SHARPEN_BRUSH, config, selectionClip, outDirty)
                }
            }
            else -> {
                stampWithSymmetry(
                    layer, docWidth, docHeight, x, y, pressure, tilt, orientation,
                    tool, config, color, guideMode, selectionClip, outDirty
                )
            }
        }
    }

    private fun stampQuickMask(
        quickMaskBmp: Bitmap,
        x: Float,
        y: Float,
        pressure: Float,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        color: Int,
        outDirty: Rect
    ) {
        val radius = max(3f, computeRadius(config, pressure, 0f))
        val c = Canvas(quickMaskBmp)
        val lum = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
        val eraseMask = tool == DrawingTool.ERASER || lum > 0.65f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (eraseMask) {
                blendMode = BlendMode.DST_OUT
                alpha = (config.opacity * 255f).toInt().coerceIn(20, 255)
            } else {
                colorFilter = BlendModeColorFilter(0xFFE53935.toInt(), BlendMode.SRC_IN)
                blendMode = BlendMode.SRC_OVER
                alpha = (config.opacity * 255f).toInt().coerceIn(20, 255)
            }
        }
        val stamp = getOrCreateStamp(if (config.preset.hardness < 0.5f) BrushKind.SOFT_ROUND else BrushKind.HARD_ROUND)
        val half = stamp.width * 0.5f
        val s = radius / half
        stampMatrix.reset()
        stampMatrix.postTranslate(-half, -half)
        stampMatrix.postScale(s, s)
        stampMatrix.postTranslate(x, y)
        c.drawBitmap(stamp, stampMatrix, p)

        val rInt = ceil(radius + 2f).toInt()
        val rect = Rect((x - rInt).toInt(), (y - rInt).toInt(), (x + rInt).toInt(), (y + rInt).toInt())
        if (outDirty.isEmpty) outDirty.set(rect) else outDirty.union(rect)
    }

    // --- Clone Stamp (S) ---

    private fun stampCloneSingle(
        layer: DrawingLayer,
        srcX: Float,
        srcY: Float,
        dstX: Float,
        dstY: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val radius = max(6f, computeRadius(config, pressure, 0f))
        val diameter = max(12, ceil(radius * 2f).toInt()).coerceAtMost(320)
        val half = diameter / 2
        val (buf, bufCanvas) = ensurePatchBuffer(diameter)
        bufCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val srcLeft = (srcX - half).roundToInt()
        val srcTop = (srcY - half).roundToInt()
        bufCanvas.drawBitmap(
            layer.bitmap,
            Rect(srcLeft, srcTop, srcLeft + diameter, srcTop + diameter),
            Rect(0, 0, diameter, diameter),
            null
        )

        radialMaskPaint.shader = RadialGradient(
            diameter * 0.5f, diameter * 0.5f, diameter * 0.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xEEFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        bufCanvas.drawRect(0f, 0f, diameter.toFloat(), diameter.toFloat(), radialMaskPaint)

        stampPaint.colorFilter = null
        stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        stampPaint.alpha = (config.opacity * (0.4f + 0.6f * pressure) * 255f).toInt().coerceIn(25, 255)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(buf, dstX - half, dstY - half, stampPaint)
        }
        unionDirtyCircle(outDirty, dstX, dstY, half + 2)
    }

    // --- Spot Healing Brush (J) ---

    private fun stampSpotHeal(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val radius = max(8f, computeRadius(config, pressure, 0f)).coerceAtMost(90f)
        val rInt = ceil(radius).toInt()
        val outerR = rInt + max(4, rInt / 3)
        val w = layer.bitmap.width
        val h = layer.bitmap.height
        val left = (cx.roundToInt() - outerR).coerceAtLeast(0)
        val top = (cy.roundToInt() - outerR).coerceAtLeast(0)
        val right = (cx.roundToInt() + outerR).coerceAtMost(w)
        val bottom = (cy.roundToInt() + outerR).coerceAtMost(h)
        val pw = right - left
        val ph = bottom - top
        if (pw < 6 || ph < 6) return

        val pixels = IntArray(pw * ph)
        layer.bitmap.getPixels(pixels, 0, pw, left, top, pw, ph)
        val localCx = cx - left
        val localCy = cy - top

        // Sample average color from the clean perimeter ring just outside the brush tip
        var sumR = 0f; var sumG = 0f; var sumB = 0f; var count = 0
        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius * 0.92f && dist <= outerR.toFloat()) {
                    val c = pixels[py * pw + px]
                    if (((c ushr 24) and 0xFF) > 16) {
                        sumR += ((c ushr 16) and 0xFF)
                        sumG += ((c ushr 8) and 0xFF)
                        sumB += (c and 0xFF)
                        count++
                    }
                }
            }
        }
        if (count == 0) return
        val avgR = sumR / count
        val avgG = sumG / count
        val avgB = sumB / count

        // Softly blend interior toward perimeter tone + gentle local blur so texture stays natural
        val blurred = pixels.copyOf()
        ImageFiltersEngine.stackBlurInPlace(blurred, pw, ph, max(2, rInt / 4).coerceAtMost(14))

        val outPixels = pixels.copyOf()
        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius) continue
                val idx = py * pw + px
                val orig = pixels[idx]
                val a = (orig ushr 24) and 0xFF
                if (a == 0) continue
                val t = (1f - dist / radius).coerceIn(0f, 1f)
                val falloff = t * t * (3f - 2f * t) * config.opacity * 0.85f
                val bl = blurred[idx]
                val targetR = avgR * 0.55f + ((bl ushr 16) and 0xFF) * 0.45f
                val targetG = avgG * 0.55f + ((bl ushr 8) and 0xFF) * 0.45f
                val targetB = avgB * 0.55f + (bl and 0xFF) * 0.45f

                val nr = (((orig ushr 16) and 0xFF) * (1f - falloff) + targetR * falloff).roundToInt().coerceIn(0, 255)
                val ng = (((orig ushr 8) and 0xFF) * (1f - falloff) + targetG * falloff).roundToInt().coerceIn(0, 255)
                val nb = ((orig and 0xFF) * (1f - falloff) + targetB * falloff).roundToInt().coerceIn(0, 255)
                outPixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(outPixels, 0, pw, 0, 0, pw, ph)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), null)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Dodge, Burn & Sponge Tools (O) ---

    private fun stampToningBrush(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        tool: DrawingTool,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val radius = max(6f, computeRadius(config, pressure, 0f)).coerceAtMost(120f)
        val rInt = ceil(radius).toInt()
        val w = layer.bitmap.width
        val h = layer.bitmap.height
        val left = (cx.roundToInt() - rInt).coerceAtLeast(0)
        val top = (cy.roundToInt() - rInt).coerceAtLeast(0)
        val right = (cx.roundToInt() + rInt).coerceAtMost(w)
        val bottom = (cy.roundToInt() + rInt).coerceAtMost(h)
        val pw = right - left
        val ph = bottom - top
        if (pw < 2 || ph < 2) return

        val pixels = IntArray(pw * ph)
        layer.bitmap.getPixels(pixels, 0, pw, left, top, pw, ph)
        val localCx = cx - left
        val localCy = cy - top
        val strength = (config.opacity * (0.25f + 0.75f * pressure) * 0.24f).coerceIn(0.02f, 0.35f)

        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius) continue
                val idx = py * pw + px
                val c = pixels[idx]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue

                val u = 1f - dist / radius
                val f = u * u * strength
                var r = ((c ushr 16) and 0xFF) / 255f
                var g = ((c ushr 8) and 0xFF) / 255f
                var b = (c and 0xFF) / 255f

                when (tool) {
                    DrawingTool.DODGE -> {
                        r = (r + (1f - r) * f * 1.15f + f * 0.15f).coerceIn(0f, 1f)
                        g = (g + (1f - g) * f * 1.15f + f * 0.15f).coerceIn(0f, 1f)
                        b = (b + (1f - b) * f * 1.15f + f * 0.15f).coerceIn(0f, 1f)
                    }
                    DrawingTool.BURN -> {
                        val mult = (1f - f * 1.15f).coerceAtLeast(0.05f)
                        r = (r * mult - f * 0.08f).coerceIn(0f, 1f)
                        g = (g * mult - f * 0.08f).coerceIn(0f, 1f)
                        b = (b * mult - f * 0.08f).coerceIn(0f, 1f)
                    }
                    DrawingTool.SPONGE -> {
                        val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                        val satDelta = if (spongeMode == SpongeMode.SATURATE) 1f + f * 2.4f else (1f - f * 2.2f).coerceAtLeast(0f)
                        r = (lum + (r - lum) * satDelta).coerceIn(0f, 1f)
                        g = (lum + (g - lum) * satDelta).coerceIn(0f, 1f)
                        b = (lum + (b - lum) * satDelta).coerceIn(0f, 1f)
                    }
                    else -> Unit
                }
                pixels[idx] = (a shl 24) or
                    ((r * 255f).roundToInt() shl 16) or
                    ((g * 255f).roundToInt() shl 8) or
                    (b * 255f).roundToInt()
            }
        }

        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(pixels, 0, pw, 0, 0, pw, ph)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), null)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Blur Brush & Sharpen Brush (R) ---

    private fun stampFocusBrush(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        isSharpen: Boolean,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val radius = max(8f, computeRadius(config, pressure, 0f)).coerceAtMost(100f)
        val rInt = ceil(radius).toInt()
        val w = layer.bitmap.width
        val h = layer.bitmap.height
        val left = (cx.roundToInt() - rInt).coerceAtLeast(0)
        val top = (cy.roundToInt() - rInt).coerceAtLeast(0)
        val right = (cx.roundToInt() + rInt).coerceAtMost(w)
        val bottom = (cy.roundToInt() + rInt).coerceAtMost(h)
        val pw = right - left
        val ph = bottom - top
        if (pw < 4 || ph < 4) return

        val orig = IntArray(pw * ph)
        layer.bitmap.getPixels(orig, 0, pw, left, top, pw, ph)
        val blurred = orig.copyOf()
        val blurR = if (isSharpen) 2 else max(2, (config.opacity * 6f).roundToInt())
        ImageFiltersEngine.stackBlurInPlace(blurred, pw, ph, blurR)

        val localCx = cx - left
        val localCy = cy - top
        val strength = (config.opacity * (0.3f + 0.7f * pressure)).coerceIn(0.08f, 0.9f)

        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius) continue
                val idx = py * pw + px
                val o = orig[idx]
                val a = (o ushr 24) and 0xFF
                if (a == 0) continue
                val b = blurred[idx]
                val u = 1f - dist / radius
                val f = u * u * strength

                val or = (o ushr 16) and 0xFF; val og = (o ushr 8) and 0xFF; val ob = o and 0xFF
                val br = (b ushr 16) and 0xFF; val bg = (b ushr 8) and 0xFF; val bb = b and 0xFF

                val nr: Int; val ng: Int; val nb: Int
                if (isSharpen) {
                    val amt = f * 1.15f
                    nr = (or + (or - br) * amt).roundToInt().coerceIn(0, 255)
                    ng = (og + (og - bg) * amt).roundToInt().coerceIn(0, 255)
                    nb = (ob + (ob - bb) * amt).roundToInt().coerceIn(0, 255)
                } else {
                    nr = (or * (1f - f) + br * f).roundToInt().coerceIn(0, 255)
                    ng = (og * (1f - f) + bg * f).roundToInt().coerceIn(0, 255)
                    nb = (ob * (1f - f) + bb * f).roundToInt().coerceIn(0, 255)
                }
                orig[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(orig, 0, pw, 0, 0, pw, ph)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), null)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Core Procedural Brush & Eraser ---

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
                val dx = x - cx; val dy = y - cy
                for (k in 0 until 8) {
                    val ang = (2.0 * PI * k / 8.0).toFloat()
                    val ca = cos(ang); val sa = sin(ang)
                    stampSingle(layer, cx + dx * ca - dy * sa, cy + dx * sa + dy * ca, pressure, tilt, orientation + ang, tool, config, color, selectionClip, outDirty)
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
            BrushKind.SOFT_ROUND -> 0.28f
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
            drawX += (hashFloat(stampCounter * 73856093) - 0.5f) * radius * preset.scatter * 2f
            drawY += (hashFloat(stampCounter * 19349663) - 0.5f) * radius * preset.scatter * 2f
        }

        val stamp = getOrCreateStamp(preset.kind)
        val halfStamp = stamp.width * 0.5f
        val sx = (radius * scaleXFactor) / halfStamp
        val sy = (radius * scaleYFactor) / halfStamp

        val angleDeg = when (preset.kind) {
            BrushKind.CALLIGRAPHY_NIB, BrushKind.CHISEL_MARKER -> {
                if (config.tiltEnabled && tilt > 0.25f) Math.toDegrees(orientation.toDouble()).toFloat()
                else preset.fixedNibAngleDeg
            }
            BrushKind.PENCIL_6B, BrushKind.ROUND_PAINT, BrushKind.WATERCOLOR_WASH -> {
                if (tiltFactor > 0.1f) Math.toDegrees(orientation.toDouble()).toFloat()
                else (stampCounter * 47 % 360).toFloat()
            }
            else -> 0f
        }

        stampMatrix.reset()
        stampMatrix.postTranslate(-halfStamp, -halfStamp)
        stampMatrix.postScale(sx, sy)
        if (angleDeg != 0f) stampMatrix.postRotate(angleDeg)
        stampMatrix.postTranslate(drawX, drawY)

        val targetCanvas: Canvas
        if (layer.isEditingMaskActive && layer.maskCanvas != null) {
            targetCanvas = layer.maskCanvas!!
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

        drawWithOptionalClip(targetCanvas, selectionClip) {
            targetCanvas.drawBitmap(stamp, stampMatrix, stampPaint)
        }
        unionDirtyCircle(outDirty, drawX, drawY, ceil(radius * max(scaleXFactor, scaleYFactor) + 3f).toInt())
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
        val (buf, bufCanvas) = ensurePatchBuffer(diameter)
        bufCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val srcLeft = (fromX - half).toInt()
        val srcTop = (fromY - half).toInt()
        bufCanvas.drawBitmap(
            layer.bitmap,
            Rect(srcLeft, srcTop, srcLeft + diameter, srcTop + diameter),
            Rect(0, 0, diameter, diameter),
            null
        )
        radialMaskPaint.shader = RadialGradient(
            diameter * 0.5f, diameter * 0.5f, diameter * 0.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xAAFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        bufCanvas.drawRect(0f, 0f, diameter.toFloat(), diameter.toFloat(), radialMaskPaint)

        stampPaint.colorFilter = null
        stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        stampPaint.alpha = (config.opacity * (0.35f + 0.55f * pressure) * 255f).toInt().coerceIn(20, 235)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(buf, toX - half, toY - half, stampPaint)
        }
        unionDirtyCircle(outDirty, toX, toY, half + 2)
    }

    private fun ensurePatchBuffer(diameter: Int): Pair<Bitmap, Canvas> {
        val existing = patchBufferBitmap
        if (existing == null || existing.isRecycled || existing.width != diameter) {
            existing?.recycle()
            val nb = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888)
            patchBufferBitmap = nb
            patchBufferCanvas = Canvas(nb)
        }
        return patchBufferBitmap!! to patchBufferCanvas!!
    }

    private inline fun drawWithOptionalClip(canvas: Canvas, clip: Path?, block: () -> Unit) {
        if (clip != null && !clip.isEmpty) {
            val sc = canvas.save()
            canvas.clipPath(clip)
            block()
            canvas.restoreToCount(sc)
        } else {
            block()
        }
    }

    private fun unionDirtyCircle(outDirty: Rect, x: Float, y: Float, r: Int) {
        val rect = Rect(floor(x - r).toInt(), floor(y - r).toInt(), ceil(x + r).toInt(), ceil(y + r).toInt())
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

    private fun getOrCreateStamp(kind: BrushKind): Bitmap =
        stampCache.getOrPut(kind) { generateStampBitmap(kind) }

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
                    BrushKind.HARD_ROUND, BrushKind.STUDIO_INK, BrushKind.TECHNICAL_PEN -> {
                        ((1f - r) * 14f).coerceIn(0f, 1f)
                    }
                    BrushKind.SOFT_ROUND -> {
                        if (r >= 1f) 0f else (1f - r * r).pow(1.8f).coerceIn(0f, 1f)
                    }
                    BrushKind.SOFT_AIRBRUSH -> {
                        if (r >= 1f) 0f else exp(-3.8f * r * r) * (1f - r * r).coerceIn(0f, 1f)
                    }
                    BrushKind.PENCIL_6B -> {
                        if (r >= 1f) 0f else {
                            val edge = (1f - r.pow(2.2f)).coerceIn(0f, 1f)
                            val grain = valueNoise(x * 0.42f, y * 0.42f) * 0.65f +
                                valueNoise(x * 0.95f, y * 0.95f) * 0.35f
                            (edge * ((grain - 0.22f) * 1.45f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.ROUND_PAINT -> {
                        if (r >= 1f) 0f else {
                            val edge = ((1f - r) * 4.5f).coerceIn(0f, 1f)
                            (edge * (0.68f + 0.32f * valueNoise(x * 0.28f, y * 0.85f))).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.WATERCOLOR_WASH -> {
                        if (r >= 1f) 0f else {
                            val wetRim = if (r < 0.78f) 0.62f + 0.34f * (r / 0.78f).pow(2f)
                            else ((1f - r) / 0.22f).coerceIn(0f, 1f) * 0.96f
                            (wetRim * (0.72f + 0.28f * valueNoise(x * 0.18f, y * 0.18f))).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.CALLIGRAPHY_NIB -> ((1f - r) * 12f).coerceIn(0f, 1f)
                    BrushKind.CHISEL_MARKER -> {
                        val boxDist = max(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        min(((1f - boxDist) * 10f).coerceIn(0f, 1f), ((1.18f - r) * 6f).coerceIn(0f, 1f))
                    }
                }
                pixels[y * size + x] = ((alphaF * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun hashFloat(seed: Int): Float {
        var x = seed
        x = (x shl 13) xor x
        return ((x * (x * x * 15731 + 789221) + 1376312589) and 0x7fffffff) / 2147483647f
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val u = fx * fx * (3f - 2f * fx); val v = fy * fy * (3f - 2f * fy)
        val n00 = hashFloat(ix * 374761393 + iy * 668265263)
        val n10 = hashFloat((ix + 1) * 374761393 + iy * 668265263)
        val n01 = hashFloat(ix * 374761393 + (iy + 1) * 668265263)
        val n11 = hashFloat((ix + 1) * 374761393 + (iy + 1) * 668265263)
        return (n00 + (n10 - n00) * u) + ((n01 + (n11 - n01) * u) - (n00 + (n10 - n00) * u)) * v
    }

    fun renderBrushPreview(preset: BrushPreset, width: Int, height: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val layer = DrawingLayer(com.fincazerostudio.fzdraw.model.LayerState(name = "preview"), bmp)
        val previewSize = min(height * 0.42f, max(10f, preset.defaultSize * 0.55f))
        val cfg = ActiveBrushConfig(preset, previewSize, preset.defaultOpacity, streamlineOverride = 0.1f, pressureCurve = 1.0f, tiltEnabled = false)
        val padX = width * 0.08f
        val samples = (0..64).map { i ->
            val t = i / 64f
            StrokeSample(
                x = padX + (width - padX * 2f) * t,
                y = height * 0.5f + sin(t * PI * 2.0).toFloat() * (height * 0.24f),
                pressure = (0.12f + 0.88f * sin(t * PI).toFloat()).coerceIn(0.1f, 1f),
                tilt = 0f, orientation = 0f, timestampMs = i.toLong()
            )
        }
        replayStroke(samples, layer, width, height, DrawingTool.BRUSH, cfg, color, DrawingGuideMode.NONE)
        return bmp
    }

    fun recycle() {
        stampCache.values.forEach { if (!it.isRecycled) it.recycle() }
        stampCache.clear()
        patchBufferBitmap?.let { if (!it.isRecycled) it.recycle() }
        patchBufferBitmap = null
        patchBufferCanvas = null
    }
}
