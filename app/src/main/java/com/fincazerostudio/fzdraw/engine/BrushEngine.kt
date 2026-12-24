package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import com.fincazerostudio.fzdraw.model.LiquifyMode
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.SpongeMode
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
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
 * Full Photoshop & PhotoCraft 90 Hz procedural + custom-sampled brush & retouching engine:
 * - 18 Built-in Brushes + Unlimited Custom Sampled Tip Brushes (Define Brush Preset, PNG/JPG, .ABR)
 * - Full Brush Studio Dynamics: Hardness, Roundness, Angle, Flip X/Y, Follow Direction,
 *   Size/Angle/Roundness Jitter, Scatter + Multi-Dab Count, FG/BG & HSV Color Dynamics, Flow
 * - Pixel Pencil, Color Replacement Brush, Wet Mixer Brush, History Brush, Background Eraser,
 *   Selection Brush, Clone Stamp (S), Spot Healing (J), Dodge/Burn/Sponge (O), Blur/Sharpen/Smudge (R)
 */
class BrushEngine {

    private val stampCache = HashMap<String, Bitmap>()
    private val customTipCache = HashMap<String, Bitmap>()
    private val stampMatrix = Matrix()
    private val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pixelPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
        style = Paint.Style.FILL
    }

    // Reusable scratch buffer for Smudge, Clone Stamp & History Brush
    private var patchBufferBitmap: Bitmap? = null
    private var patchBufferCanvas: Canvas? = null
    // Swaps retouched pixels in directly. Drawing them on top instead would make see-through paint more solid.
    private val replacePatchPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }
    private val blendMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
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

    // Tool-specific modifiers
    var spongeMode: SpongeMode = SpongeMode.SATURATE
    var secondaryColor: Int = Color.WHITE
    var backgroundEraserTolerance: Float = 0.18f
    var mixerWetness: Float = 0.65f
    var historySnapshotBitmap: Bitmap? = null
    var selectionBrushCombineMode: SelectionCombineMode = SelectionCombineMode.ADD

    // Background Eraser sampled color at stroke start
    private var bgEraseSeedR = 255
    private var bgEraseSeedG = 255
    private var bgEraseSeedB = 255
    private var bgEraseHasSeed = false

    // Mixer Brush live wet pigment state
    private var mixerR = 0f
    private var mixerG = 0f
    private var mixerB = 0f
    private var mixerLoaded = false

    // Active stroke interpolation state
    private var hasLastSample = false
    private var smoothX = 0f
    private var smoothY = 0f
    private var smoothPressure = 0.5f
    private var smoothTilt = 0f
    private var smoothOrientation = 0f
    private var lastStrokeDirDeg = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f
    private var distanceCarry = 0f
    private var stampCounter = 0

    private val strokeDirtyRect = Rect()
    private var hasDirtyBounds = false
    private val hsvTemp = FloatArray(3)
    private val hslTempA = FloatArray(3)
    private val hslTempB = FloatArray(3)

    fun setCloneSource(x: Float, y: Float) {
        cloneSourceX = x
        cloneSourceY = y
        liveCloneSampleX = x
        liveCloneSampleY = y
        hasCloneSource = true
    }

    fun clearCustomTipCache(tipPath: String? = null) {
        if (tipPath == null) {
            customTipCache.values.forEach { if (!it.isRecycled) it.recycle() }
            customTipCache.clear()
        } else {
            customTipCache.remove(tipPath)?.let { if (!it.isRecycled) it.recycle() }
        }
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
        quickMaskTarget: Bitmap? = null,
        selectionBrushTarget: Bitmap? = null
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
        liquifyLastX = sample.x
        liquifyLastY = sample.y
        hasDirtyBounds = false
        strokeDirtyRect.setEmpty()

        if (tool == DrawingTool.CLONE_STAMP && hasCloneSource) {
            cloneOffsetX = cloneSourceX - sample.x
            cloneOffsetY = cloneSourceY - sample.y
            liveCloneSampleX = cloneSourceX
            liveCloneSampleY = cloneSourceY
        }

        if (tool == DrawingTool.BACKGROUND_ERASER) {
            val sx = sample.x.roundToInt().coerceIn(0, layer.bitmap.width - 1)
            val sy = sample.y.roundToInt().coerceIn(0, layer.bitmap.height - 1)
            val seedPx = layer.bitmap.getPixel(sx, sy)
            bgEraseHasSeed = Color.alpha(seedPx) > 12
            bgEraseSeedR = Color.red(seedPx)
            bgEraseSeedG = Color.green(seedPx)
            bgEraseSeedB = Color.blue(seedPx)
        }

        if (tool == DrawingTool.MIXER_BRUSH) {
            // Seed wet brush with mix of FG color and sampled canvas pixel under stylus
            val fgR = Color.red(color).toFloat()
            val fgG = Color.green(color).toFloat()
            val fgB = Color.blue(color).toFloat()
            val sx = sample.x.roundToInt().coerceIn(0, layer.bitmap.width - 1)
            val sy = sample.y.roundToInt().coerceIn(0, layer.bitmap.height - 1)
            val under = layer.bitmap.getPixel(sx, sy)
            if (Color.alpha(under) > 20) {
                val w = mixerWetness.coerceIn(0.1f, 0.95f) * 0.55f
                mixerR = fgR * (1f - w) + Color.red(under) * w
                mixerG = fgG * (1f - w) + Color.green(under) * w
                mixerB = fgB * (1f - w) + Color.blue(under) * w
            } else {
                mixerR = fgR; mixerG = fgG; mixerB = fgB
            }
            mixerLoaded = true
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
                selectionBrushTarget = selectionBrushTarget,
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
        quickMaskTarget: Bitmap? = null,
        selectionBrushTarget: Bitmap? = null
    ): Rect {
        if (!hasLastSample) {
            return beginStroke(
                sample, layer, docWidth, docHeight, tool, config, color,
                guideMode, selectionClip, quickMaskTarget, selectionBrushTarget
            )
        }

        val prevX = smoothX
        val prevY = smoothY
        val prevP = smoothPressure
        val prevTilt = smoothTilt

        val sl = if (tool == DrawingTool.PIXEL_PENCIL) 0f else config.effectiveStreamline
        val alphaPos = (1f - sl * 0.78f).coerceIn(0.14f, 1f)

        smoothX = prevX + (sample.x - prevX) * alphaPos
        smoothY = prevY + (sample.y - prevY) * alphaPos
        smoothPressure = prevP + (sample.pressure.coerceIn(0.02f, 1f) - prevP) * 0.45f
        smoothTilt = prevTilt + (sample.tilt.coerceIn(0f, 1.5f) - prevTilt) * 0.35f
        smoothOrientation = sample.orientation

        val moveDx = smoothX - prevX
        val moveDy = smoothY - prevY
        if (hypot(moveDx, moveDy) > 1.2f) {
            lastStrokeDirDeg = Math.toDegrees(atan2(moveDy.toDouble(), moveDx.toDouble())).toFloat()
        }

        val midX = (prevX + smoothX) * 0.5f
        val midY = (prevY + smoothY) * 0.5f

        val segmentDirty = Rect()
        val approxLen = hypot(midX - lastMidX, midY - lastMidY) +
            hypot(prevX - lastMidX, prevY - lastMidY) * 0.15f

        if (approxLen < 0.25f) return segmentDirty

        val effectiveSpacing = when (tool) {
            DrawingTool.DODGE, DrawingTool.BURN, DrawingTool.SPONGE,
            DrawingTool.BLUR_BRUSH, DrawingTool.SHARPEN_BRUSH, DrawingTool.SPOT_HEAL,
            DrawingTool.COLOR_REPLACEMENT, DrawingTool.BACKGROUND_ERASER -> 0.22f
            DrawingTool.CLONE_STAMP, DrawingTool.HISTORY_BRUSH -> 0.14f
            DrawingTool.MIXER_BRUSH -> 0.12f
            DrawingTool.PIXEL_PENCIL -> 0.12f
            DrawingTool.LIQUIFY -> 0.08f
            DrawingTool.SELECTION_BRUSH -> 0.12f
            else -> config.preset.spacing.coerceIn(0.03f, 1.5f)
        }
        val baseStep = if (tool == DrawingTool.PIXEL_PENCIL) {
            max(0.75f, config.size * 0.18f)
        } else {
            max(1.2f, config.size * effectiveSpacing)
        }
        val subSteps = max(1, ceil(approxLen / max(0.8f, baseStep * 0.5f)).toInt())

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
            val stepSpacing = if (tool == DrawingTool.PIXEL_PENCIL) {
                max(0.75f, config.size * 0.22f)
            } else {
                max(1.0f, computeRadius(config, interpP, interpTilt) * 2f * effectiveSpacing)
            }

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
                    selectionBrushTarget = selectionBrushTarget,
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
        mixerLoaded = false
        bgEraseHasSeed = false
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
        selectionBrushTarget: Bitmap?,
        outDirty: Rect
    ) {
        // Selection Brush paints onto dedicated temporary blue selection overlay bitmap
        if (tool == DrawingTool.SELECTION_BRUSH && selectionBrushTarget != null) {
            stampSelectionBrush(selectionBrushTarget, x, y, pressure, config, outDirty)
            return
        }

        // Quick Mask mode overrides pixel tools to paint/erase the red selection mask
        if (quickMaskTarget != null) {
            stampQuickMask(quickMaskTarget, x, y, pressure, tool, config, color, outDirty)
            return
        }

        when (tool) {
            DrawingTool.PIXEL_PENCIL -> {
                stampPixelPencilWithSymmetry(layer, docWidth, docHeight, x, y, config, color, guideMode, selectionClip, outDirty)
            }
            DrawingTool.COLOR_REPLACEMENT -> {
                if (!layer.isEditingMaskActive) {
                    stampColorReplacement(layer, x, y, pressure, config, color, selectionClip, outDirty)
                }
            }
            DrawingTool.MIXER_BRUSH -> {
                if (!layer.isEditingMaskActive) {
                    stampMixerBrush(layer, x, y, pressure, config, color, selectionClip, outDirty)
                }
            }
            DrawingTool.HISTORY_BRUSH -> {
                val snap = historySnapshotBitmap
                if (snap != null && !snap.isRecycled && !layer.isEditingMaskActive) {
                    stampFromSnapshot(layer, snap, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.BACKGROUND_ERASER -> {
                if (!layer.isEditingMaskActive) {
                    stampBackgroundEraser(layer, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.SMUDGE -> {
                if (!layer.isEditingMaskActive) {
                    stampSmudgeSingle(layer, fromX, fromY, x, y, pressure, config, selectionClip, outDirty)
                }
            }
            DrawingTool.LIQUIFY -> {
                if (!layer.isEditingMaskActive) stampLiquify(layer, x, y, pressure, config, selectionClip, outDirty)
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

    // --- Selection Brush (PhotoCraft v0.24.2 signature paint-to-select) ---

    private fun stampSelectionBrush(
        targetBmp: Bitmap,
        x: Float,
        y: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        outDirty: Rect
    ) {
        val radius = max(4f, config.size * 0.5f * (0.65f + 0.35f * pressure))
        val c = Canvas(targetBmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (selectionBrushCombineMode == SelectionCombineMode.SUBTRACT) {
                0xFFFF5252.toInt()
            } else {
                0xFF2680EB.toInt()
            }
            style = Paint.Style.FILL
        }
        c.drawCircle(x, y, radius, p)
        unionDirtyCircle(outDirty, x, y, ceil(radius + 2f).toInt())
    }

    // --- Pixel Pencil (hard aliased crisp pixel art strokes) ---

    private fun stampPixelPencilWithSymmetry(
        layer: DrawingLayer,
        docWidth: Int,
        docHeight: Int,
        x: Float,
        y: Float,
        config: ActiveBrushConfig,
        color: Int,
        guideMode: DrawingGuideMode,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        fun drawOne(px: Float, py: Float) {
            val sz = max(1, config.size.roundToInt())
            val left = (px - sz * 0.5f).roundToInt()
            val top = (py - sz * 0.5f).roundToInt()
            val maskCanvas = if (layer.isEditingMaskActive) layer.maskCanvas else null
            val targetCanvas = maskCanvas ?: layer.canvas
            pixelPaint.color = color or 0xFF000000.toInt()
            pixelPaint.alpha = (config.opacity * 255f).toInt().coerceIn(8, 255)
            pixelPaint.blendMode = when {
                // On a mask, dark colors hide and light colors reveal
                maskCanvas != null -> {
                    val lum = 0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)
                    if (lum < 127.5f) BlendMode.DST_OUT else BlendMode.SRC_OVER
                }
                layer.state.alphaLock -> BlendMode.SRC_ATOP
                else -> BlendMode.SRC_OVER
            }
            drawWithOptionalClip(targetCanvas, selectionClip) {
                targetCanvas.drawRect(left.toFloat(), top.toFloat(), (left + sz).toFloat(), (top + sz).toFloat(), pixelPaint)
            }
            val rect = Rect(left - 1, top - 1, left + sz + 1, top + sz + 1)
            if (outDirty.isEmpty) outDirty.set(rect) else outDirty.union(rect)
        }

        drawOne(x, y)
        when (guideMode) {
            DrawingGuideMode.SYMMETRY_VERTICAL -> drawOne(docWidth - x, y)
            DrawingGuideMode.SYMMETRY_HORIZONTAL -> drawOne(x, docHeight - y)
            DrawingGuideMode.SYMMETRY_QUADRANT -> {
                drawOne(docWidth - x, y)
                drawOne(x, docHeight - y)
                drawOne(docWidth - x, docHeight - y)
            }
            DrawingGuideMode.SYMMETRY_RADIAL -> {
                val mx = docWidth * 0.5f; val my = docHeight * 0.5f
                for (k in 1 until 8) {
                    val ang = (2.0 * PI * k / 8.0).toFloat()
                    val dx = x - mx; val dy = y - my
                    drawOne(mx + dx * cos(ang) - dy * sin(ang), my + dx * sin(ang) + dy * cos(ang))
                }
            }
            else -> Unit
        }
    }

    // --- Color Replacement Brush (repaints Hue & Saturation while preserving Luminance & Texture!) ---

    private fun stampColorReplacement(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        color: Int,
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

        rgbToHsl(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f, hslTempA)
        val targetH = hslTempA[0]
        val targetS = hslTempA[1]

        val pixels = IntArray(pw * ph)
        layer.bitmap.getPixels(pixels, 0, pw, left, top, pw, ph)
        val localCx = cx - left
        val localCy = cy - top
        val strength = (config.opacity * (0.4f + 0.6f * pressure)).coerceIn(0.08f, 1f)

        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius) continue
                val idx = py * pw + px
                val c = pixels[idx]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue

                val u = 1f - dist / radius
                val f = (u * u * (3f - 2f * u) * strength).coerceIn(0f, 1f)

                val r0 = ((c ushr 16) and 0xFF) / 255f
                val g0 = ((c ushr 8) and 0xFF) / 255f
                val b0 = (c and 0xFF) / 255f
                rgbToHsl(r0, g0, b0, hslTempB)

                // Keep original pixel luminance (hslTempB[2]) for authentic texture preservation!
                hslToRgb(targetH, targetS, hslTempB[2], hslTempB)
                val nr = ((r0 * (1f - f) + hslTempB[0] * f) * 255f).roundToInt().coerceIn(0, 255)
                val ng = ((g0 * (1f - f) + hslTempB[1] * f) * 255f).roundToInt().coerceIn(0, 255)
                val nb = ((b0 * (1f - f) + hslTempB[2] * f) * 255f).roundToInt().coerceIn(0, 255)
                pixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(pixels, 0, pw, 0, 0, pw, ph)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), replacePatchPaint)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Mixer Brush (live wet paint pickup + smooth canvas pigment blending!) ---

    private fun stampMixerBrush(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        fgColor: Int,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val sx = cx.roundToInt().coerceIn(0, layer.bitmap.width - 1)
        val sy = cy.roundToInt().coerceIn(0, layer.bitmap.height - 1)
        val under = layer.bitmap.getPixel(sx, sy)
        val wet = mixerWetness.coerceIn(0.15f, 0.95f)
        val load = (1f - wet * 0.72f).coerceIn(0.08f, 0.75f)

        if (!mixerLoaded) {
            mixerR = Color.red(fgColor).toFloat()
            mixerG = Color.green(fgColor).toFloat()
            mixerB = Color.blue(fgColor).toFloat()
            mixerLoaded = true
        }

        if (Color.alpha(under) > 16) {
            val pick = wet * 0.38f
            mixerR = mixerR * (1f - pick) + Color.red(under) * pick
            mixerG = mixerG * (1f - pick) + Color.green(under) * pick
            mixerB = mixerB * (1f - pick) + Color.blue(under) * pick
        }
        // Gently replenish toward FG color based on paint load
        val replenish = load * 0.14f
        mixerR = mixerR * (1f - replenish) + Color.red(fgColor) * replenish
        mixerG = mixerG * (1f - replenish) + Color.green(fgColor) * replenish
        mixerB = mixerB * (1f - replenish) + Color.blue(fgColor) * replenish

        val mixedColor = Color.rgb(
            mixerR.roundToInt().coerceIn(0, 255),
            mixerG.roundToInt().coerceIn(0, 255),
            mixerB.roundToInt().coerceIn(0, 255)
        )

        val radius = max(4f, computeRadius(config, pressure, 0f))
        val stamp = getOrCreateStampForPreset(config.preset)
        val half = stamp.width * 0.5f
        val scale = radius / half
        stampMatrix.reset()
        stampMatrix.postTranslate(-half, -half)
        stampMatrix.postScale(scale, scale * config.preset.nibAspectRatio)
        if (config.preset.followStrokeDirection) stampMatrix.postRotate(lastStrokeDirDeg)
        stampMatrix.postTranslate(cx, cy)

        stampPaint.colorFilter = BlendModeColorFilter(mixedColor, BlendMode.SRC_IN)
        stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        stampPaint.alpha = (config.opacity * (0.35f + 0.65f * pressure) * 0.72f * 255f).toInt().coerceIn(10, 240)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(stamp, stampMatrix, stampPaint)
        }
        unionDirtyCircle(outDirty, cx, cy, ceil(radius + 3f).toInt())
    }

    // --- History Brush (Y) — paints pixels back from the saved History Snapshot! ---

    private fun stampFromSnapshot(
        layer: DrawingLayer,
        snapshot: Bitmap,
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

        val left = (dstX - half).roundToInt()
        val top = (dstY - half).roundToInt()
        bufCanvas.drawBitmap(
            snapshot,
            Rect(left, top, left + diameter, top + diameter),
            Rect(0, 0, diameter, diameter),
            null
        )

        radialMaskPaint.shader = RadialGradient(
            diameter * 0.5f, diameter * 0.5f, diameter * 0.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xEEFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, (0.35f + config.preset.hardness * 0.5f).coerceIn(0.2f, 0.9f), 1f),
            Shader.TileMode.CLAMP
        )
        bufCanvas.drawRect(0f, 0f, diameter.toFloat(), diameter.toFloat(), radialMaskPaint)

        stampPaint.colorFilter = null
        val strength = (config.opacity * (0.4f + 0.6f * pressure) * 255f).toInt().coerceIn(20, 255)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            blendPatchBuffer(layer.canvas, buf, dstX - half, dstY - half, strength)
        }
        unionDirtyCircle(outDirty, dstX, dstY, half + 2)
    }

    // --- Background Eraser (erases pixels matching seed background color while preserving foreground edges) ---

    private fun stampBackgroundEraser(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        if (!bgEraseHasSeed) return
        val radius = max(8f, computeRadius(config, pressure, 0f)).coerceAtMost(120f)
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
        val tolPx = (backgroundEraserTolerance.coerceIn(0.03f, 0.75f) * 255f)
        val softSpan = max(12f, tolPx * 0.35f)
        var changed = false

        for (py in 0 until ph) {
            for (px in 0 until pw) {
                val dist = hypot(px - localCx, py - localCy)
                if (dist >= radius) continue
                val idx = py * pw + px
                val c = pixels[idx]
                val a = (c ushr 24) and 0xFF
                if (a == 0) continue

                val dr = ((c ushr 16) and 0xFF) - bgEraseSeedR
                val dg = ((c ushr 8) and 0xFF) - bgEraseSeedG
                val db = (c and 0xFF) - bgEraseSeedB
                val colorDist = sqrt((dr * dr + dg * dg + db * db).toFloat()) / 1.732f

                if (colorDist < tolPx + softSpan) {
                    val colorFactor = if (colorDist <= tolPx) 1f else (1f - (colorDist - tolPx) / softSpan).coerceIn(0f, 1f)
                    val edgeFactor = ((1f - dist / radius) * 2.2f).coerceIn(0f, 1f)
                    val eraseAmt = (colorFactor * edgeFactor * config.opacity).coerceIn(0f, 1f)
                    val newA = (a * (1f - eraseAmt)).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (newA shl 24) or (c and 0x00FFFFFF)
                    changed = true
                }
            }
        }

        if (!changed) return
        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(pixels, 0, pw, 0, 0, pw, ph)
        val srcPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), srcPaint)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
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
        val stamp = getOrCreateStamp(if (config.preset.hardness < 0.5f) BrushKind.SOFT_ROUND else BrushKind.HARD_ROUND, config.preset.hardness)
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
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), replacePatchPaint)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Dodge, Burn & Sponge Tools (O) ---

    var liquifyMode: LiquifyMode = LiquifyMode.PUSH
    private var liquifyLastX = 0f
    private var liquifyLastY = 0f

    private fun stampLiquify(
        layer: DrawingLayer,
        cx: Float,
        cy: Float,
        pressure: Float,
        config: ActiveBrushConfig,
        selectionClip: Path?,
        outDirty: Rect
    ) {
        val dx = cx - liquifyLastX
        val dy = cy - liquifyLastY
        liquifyLastX = cx
        liquifyLastY = cy
        val radius = (config.size * 0.5f).coerceIn(8f, 200f)
        val pad = ceil(radius + min(hypot(dx, dy), radius)).toInt() + 2
        val left = (cx.roundToInt() - pad).coerceAtLeast(0)
        val top = (cy.roundToInt() - pad).coerceAtLeast(0)
        val right = (cx.roundToInt() + pad).coerceAtMost(layer.bitmap.width)
        val bottom = (cy.roundToInt() + pad).coerceAtMost(layer.bitmap.height)
        val pw = right - left
        val ph = bottom - top
        if (pw < 2 || ph < 2) return

        val pixels = IntArray(pw * ph)
        layer.bitmap.getPixels(pixels, 0, pw, left, top, pw, ph)
        val warped = LiquifyEngine.warp(
            pixels, pw, ph, cx - left, cy - top, radius, dx, dy,
            liquifyMode, config.opacity * (0.4f + 0.6f * pressure), layer.state.alphaLock
        )
        val patch = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        patch.setPixels(warped, 0, pw, 0, 0, pw, ph)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), replacePatchPaint)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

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
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), replacePatchPaint)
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
            layer.canvas.drawBitmap(patch, left.toFloat(), top.toFloat(), replacePatchPaint)
        }
        patch.recycle()
        val dirty = Rect(left, top, right, bottom)
        if (outDirty.isEmpty) outDirty.set(dirty) else outDirty.union(dirty)
    }

    // --- Core Procedural & Custom-Sampled Brush with Full Dynamics ---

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
            DrawingGuideMode.NONE, DrawingGuideMode.GRID_2D,
            DrawingGuideMode.PERSPECTIVE_1, DrawingGuideMode.PERSPECTIVE_2 -> {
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
        val baseRadius = max(0.75f, (config.size * 0.5f) * (minSizeScale + (1f - minSizeScale) * curvedP))

        val tiltFactor = if (config.tiltEnabled && tilt > 0.18f) {
            ((tilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
        } else 0f

        val scaleXFactor = 1f + (preset.tiltWidthMultiplier - 1f) * tiltFactor
        val minAlphaScale = (1f - preset.pressureOpacityStrength * 0.86f).coerceIn(0.06f, 1f)
        val pAlpha = minAlphaScale + (1f - minAlphaScale) * curvedP
        val tiltAlpha = 1f - preset.tiltSoftensOpacity * tiltFactor
        val flowBase = preset.flow.coerceIn(0.05f, 1f)
        val finalAlpha = (config.opacity * pAlpha * tiltAlpha * flowBase * 255f).toInt().coerceIn(2, 255)

        val stamp = getOrCreateStampForPreset(preset)
        val halfStamp = stamp.width * 0.5f
        val dabs = preset.scatterCount.coerceIn(1, 6)

        val targetCanvas: Canvas
        val isMaskMode = layer.isEditingMaskActive && layer.maskCanvas != null
        targetCanvas = if (isMaskMode) layer.maskCanvas!! else layer.canvas

        for (dabIdx in 0 until dabs) {
            stampCounter++
            val seed = stampCounter * 1973 + dabIdx * 9277

            // Shape Dynamics: Size Jitter & Roundness Jitter
            val sizeRand = if (preset.sizeJitter > 0.005f) {
                (1f - preset.sizeJitter * hashFloat(seed + 11)).coerceIn(0.15f, 1.15f)
            } else 1f
            val radius = max(0.75f, baseRadius * sizeRand)

            val roundnessRand = if (preset.roundnessJitter > 0.005f) {
                (preset.nibAspectRatio * (1f - preset.roundnessJitter * 0.7f * hashFloat(seed + 23))).coerceIn(0.12f, 1f)
            } else preset.nibAspectRatio.coerceIn(0.12f, 1f)

            // Scattering
            var drawX = x
            var drawY = y
            if (preset.scatter > 0.005f) {
                drawX += (hashFloat(seed * 73856093) - 0.5f) * baseRadius * preset.scatter * 2.4f
                drawY += (hashFloat(seed * 19349663) - 0.5f) * baseRadius * preset.scatter * 2.4f
            }

            // Angle Dynamics
            var angleDeg = when {
                preset.followStrokeDirection -> lastStrokeDirDeg + preset.fixedNibAngleDeg
                preset.kind == BrushKind.CALLIGRAPHY_NIB || preset.kind == BrushKind.CHISEL_MARKER -> {
                    if (config.tiltEnabled && tilt > 0.25f) Math.toDegrees(orientation.toDouble()).toFloat()
                    else preset.fixedNibAngleDeg
                }
                else -> preset.fixedNibAngleDeg
            }
            if (preset.angleJitter > 0.005f) {
                angleDeg += (hashFloat(seed + 41) - 0.5f) * 360f * preset.angleJitter
            }

            var sx = (radius * scaleXFactor) / halfStamp
            var sy = (radius * roundnessRand) / halfStamp
            if (preset.flipX) sx = -sx
            if (preset.flipY) sy = -sy

            stampMatrix.reset()
            stampMatrix.postTranslate(-halfStamp, -halfStamp)
            stampMatrix.postScale(sx, sy)
            if (angleDeg != 0f) stampMatrix.postRotate(angleDeg)
            stampMatrix.postTranslate(drawX, drawY)

            if (isMaskMode) {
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
            } else if (tool == DrawingTool.ERASER) {
                stampPaint.colorFilter = null
                stampPaint.blendMode = BlendMode.DST_OUT
                stampPaint.alpha = (config.opacity * pAlpha * 255f).toInt().coerceIn(4, 255)
            } else {
                val dabColor = computeDynamicDabColor(color, preset, seed)
                stampPaint.colorFilter = BlendModeColorFilter(dabColor, BlendMode.SRC_IN)
                stampPaint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
                stampPaint.alpha = finalAlpha
            }

            drawWithOptionalClip(targetCanvas, selectionClip) {
                targetCanvas.drawBitmap(stamp, stampMatrix, stampPaint)
            }
            unionDirtyCircle(outDirty, drawX, drawY, ceil(radius * max(scaleXFactor, 1f) + 4f).toInt())
        }
    }

    private fun computeDynamicDabColor(baseColor: Int, preset: BrushPreset, seed: Int): Int {
        var c = baseColor or 0xFF000000.toInt()
        if (preset.fgBgMixJitter <= 0.005f &&
            preset.hueJitter <= 0.5f &&
            preset.saturationJitter <= 0.005f &&
            preset.brightnessJitter <= 0.005f
        ) {
            return c
        }

        if (preset.fgBgMixJitter > 0.005f) {
            val mix = hashFloat(seed + 101) * preset.fgBgMixJitter
            val r = (Color.red(c) * (1f - mix) + Color.red(secondaryColor) * mix).roundToInt().coerceIn(0, 255)
            val g = (Color.green(c) * (1f - mix) + Color.green(secondaryColor) * mix).roundToInt().coerceIn(0, 255)
            val b = (Color.blue(c) * (1f - mix) + Color.blue(secondaryColor) * mix).roundToInt().coerceIn(0, 255)
            c = Color.rgb(r, g, b)
        }

        if (preset.hueJitter > 0.5f || preset.saturationJitter > 0.005f || preset.brightnessJitter > 0.005f) {
            Color.colorToHSV(c, hsvTemp)
            if (preset.hueJitter > 0.5f) {
                hsvTemp[0] = ((hsvTemp[0] + (hashFloat(seed + 211) - 0.5f) * 2f * preset.hueJitter) % 360f + 360f) % 360f
            }
            if (preset.saturationJitter > 0.005f) {
                hsvTemp[1] = (hsvTemp[1] + (hashFloat(seed + 307) - 0.5f) * 2f * preset.saturationJitter).coerceIn(0f, 1f)
            }
            if (preset.brightnessJitter > 0.005f) {
                hsvTemp[2] = (hsvTemp[2] + (hashFloat(seed + 401) - 0.5f) * 2f * preset.brightnessJitter).coerceIn(0f, 1f)
            }
            c = Color.HSVToColor(hsvTemp)
        }
        return c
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
        val strength = (config.opacity * (0.35f + 0.55f * pressure) * 255f).toInt().coerceIn(20, 235)
        drawWithOptionalClip(layer.canvas, selectionClip) {
            if (layer.state.alphaLock) {
                stampPaint.blendMode = BlendMode.SRC_ATOP
                stampPaint.alpha = strength
                layer.canvas.drawBitmap(buf, toX - half, toY - half, stampPaint)
            } else {
                blendPatchBuffer(layer.canvas, buf, toX - half, toY - half, strength)
            }
        }
        unionDirtyCircle(outDirty, toX, toY, half + 2)
    }

    /**
     * Mixes [buf] (already faded by [radialMaskPaint]) into the canvas: first removes the same share of
     * the existing pixels, then adds the new ones. Transparency is mixed too, instead of piling up.
     */
    private fun blendPatchBuffer(canvas: Canvas, buf: Bitmap, x: Float, y: Float, strength: Int) {
        val sc = canvas.save()
        canvas.translate(x, y)
        blendMaskPaint.shader = radialMaskPaint.shader
        blendMaskPaint.alpha = strength
        canvas.drawRect(0f, 0f, buf.width.toFloat(), buf.height.toFloat(), blendMaskPaint)
        stampPaint.colorFilter = null
        stampPaint.blendMode = BlendMode.PLUS
        stampPaint.alpha = strength
        canvas.drawBitmap(buf, 0f, 0f, stampPaint)
        canvas.restoreToCount(sc)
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

    // --- Procedural + Sampled Brush Tip Generators ---

    private fun getOrCreateStampForPreset(preset: BrushPreset): Bitmap {
        if (preset.kind == BrushKind.CUSTOM_SAMPLED && !preset.customTipPath.isNullOrEmpty()) {
            val path = preset.customTipPath
            val cached = customTipCache[path]
            if (cached != null && !cached.isRecycled) return cached
            val file = File(path)
            if (file.exists()) {
                val decoded = BitmapFactory.decodeFile(path)
                if (decoded != null) {
                    customTipCache[path] = decoded
                    return decoded
                }
            }
        }
        return getOrCreateStamp(preset.kind, preset.hardness)
    }

    private fun getOrCreateStamp(kind: BrushKind, hardness: Float): Bitmap {
        val bucket = if (kind == BrushKind.HARD_ROUND || kind == BrushKind.SOFT_ROUND) {
            (hardness.coerceIn(0f, 1f) * 10f).roundToInt()
        } else -1
        val key = "${kind.name}_$bucket"
        return stampCache.getOrPut(key) { generateStampBitmap(kind, hardness) }
    }

    private fun generateStampBitmap(kind: BrushKind, hardness: Float): Bitmap {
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
                    BrushKind.HARD_ROUND, BrushKind.SOFT_ROUND -> {
                        if (r >= 1f) 0f else {
                            val h = hardness.coerceIn(0.02f, 0.99f)
                            if (r <= h) 1f else {
                                val t = ((1f - r) / (1f - h)).coerceIn(0f, 1f)
                                t * t * (3f - 2f * t)
                            }
                        }
                    }
                    BrushKind.STUDIO_INK, BrushKind.TECHNICAL_PEN -> {
                        ((1f - r) * 14f).coerceIn(0f, 1f)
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
                    BrushKind.CHARCOAL_STICK -> {
                        if (r >= 1f) 0f else {
                            val edge = (1f - r.pow(1.6f)).coerceIn(0f, 1f)
                            val coarse = valueNoise(x * 0.22f, y * 0.22f)
                            val fine = valueNoise(x * 0.78f, y * 0.78f)
                            val grit = ((coarse * 0.55f + fine * 0.45f) - 0.26f) * 1.85f
                            (edge * grit.coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.PASTEL_CHALK -> {
                        if (r >= 1f) 0f else {
                            val box = max(abs(dx), abs(dy))
                            val shape = ((1f - box * 0.92f) * 3.5f).coerceIn(0f, 1f)
                            val dust = valueNoise(x * 0.52f, y * 0.52f) * 0.6f + valueNoise(x * 1.15f, y * 1.15f) * 0.4f
                            (shape * ((dust - 0.28f) * 1.9f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.ROUND_PAINT -> {
                        if (r >= 1f) 0f else {
                            val edge = ((1f - r) * 4.5f).coerceIn(0f, 1f)
                            (edge * (0.68f + 0.32f * valueNoise(x * 0.28f, y * 0.85f))).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.FLAT_BRISTLE -> {
                        val boxX = abs(dx); val boxY = abs(dy)
                        if (boxX > 0.96f || boxY > 0.96f) 0f else {
                            val env = min(((0.96f - boxX) * 6f).coerceIn(0f, 1f), ((0.96f - boxY) * 5f).coerceIn(0f, 1f))
                            val bristles = (sin(y * 0.95f) * 0.5f + 0.5f) * 0.55f + valueNoise(x * 0.14f, y * 0.92f) * 0.45f
                            (env * ((bristles - 0.18f) * 1.35f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.OIL_IMPASTO -> {
                        if (r >= 1f) 0f else {
                            val env = ((1f - r) * 5f).coerceIn(0f, 1f)
                            val ridge = valueNoise(x * 0.18f, y * 0.72f) * 0.65f + (sin(y * 0.7f + x * 0.08f) * 0.5f + 0.5f) * 0.35f
                            (env * (0.45f + 0.55f * ridge)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.WATERCOLOR_WASH -> {
                        if (r >= 1f) 0f else {
                            val wetRim = if (r < 0.78f) 0.62f + 0.34f * (r / 0.78f).pow(2f)
                            else ((1f - r) / 0.22f).coerceIn(0f, 1f) * 0.96f
                            (wetRim * (0.72f + 0.28f * valueNoise(x * 0.18f, y * 0.18f))).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.SPLATTER_SPRAY -> {
                        // Cluster of crisp randomized ink droplets
                        var best = 0f
                        for (k in 0 until 11) {
                            val px = (hashFloat(k * 97 + 13) - 0.5f) * 1.45f
                            val py = (hashFloat(k * 193 + 29) - 0.5f) * 1.45f
                            val pr = 0.09f + hashFloat(k * 317 + 7) * 0.19f
                            val d = hypot(dx - px, dy - py)
                            if (d < pr) {
                                best = max(best, ((pr - d) / (pr * 0.25f)).coerceIn(0f, 1f))
                            }
                        }
                        best
                    }
                    BrushKind.FOLIAGE_LEAVES -> {
                        // Botanical cluster of 3 pointed overlapping leaves
                        var leafAlpha = 0f
                        val leaves = arrayOf(
                            floatArrayOf(-0.22f, -0.18f, -0.45f, 0.44f, 0.22f),
                            floatArrayOf(0.24f, -0.04f, 0.52f, 0.42f, 0.21f),
                            floatArrayOf(-0.04f, 0.28f, 0.08f, 0.40f, 0.20f)
                        )
                        for (lf in leaves) {
                            val tx = dx - lf[0]; val ty = dy - lf[1]
                            val ca = cos(lf[2]); val sa = sin(lf[2])
                            val rx = tx * ca - ty * sa
                            val ry = tx * sa + ty * ca
                            val nx = abs(rx) / lf[3]
                            val ny = abs(ry) / (lf[4] * max(0.08f, 1f - nx * nx * 0.85f))
                            val d = nx * nx + ny * ny
                            if (d < 1f) {
                                leafAlpha = max(leafAlpha, ((1f - d) * 6f).coerceIn(0f, 1f))
                            }
                        }
                        leafAlpha
                    }
                    BrushKind.CLOUD_SMOKE -> {
                        if (r >= 1f) 0f else {
                            val puff1 = (1f - hypot(dx + 0.18f, dy + 0.08f) / 0.72f).coerceIn(0f, 1f)
                            val puff2 = (1f - hypot(dx - 0.22f, dy + 0.05f) / 0.68f).coerceIn(0f, 1f)
                            val puff3 = (1f - hypot(dx, dy - 0.16f) / 0.74f).coerceIn(0f, 1f)
                            val puff = max(puff1, max(puff2, puff3)).pow(1.6f)
                            val wisp = 0.55f + 0.45f * valueNoise(x * 0.12f, y * 0.12f)
                            (puff * wisp * (1f - r * r).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        }
                    }
                    BrushKind.HAIR_RAKE -> {
                        // 7 parallel tapered hair strands oriented along X axis (rotates with stroke!)
                        var best = 0f
                        for (k in -3..3) {
                            val strandY = k * 0.26f
                            val d = hypot(dx * 0.85f, (dy - strandY) * 5.2f)
                            if (d < 0.85f) {
                                val a = ((0.85f - d) * 3.5f).coerceIn(0f, 1f) * (0.72f + 0.28f * hashFloat(k * 71 + 19))
                                best = max(best, a)
                            }
                        }
                        best
                    }
                    BrushKind.CALLIGRAPHY_NIB -> ((1f - r) * 12f).coerceIn(0f, 1f)
                    BrushKind.CHISEL_MARKER -> {
                        val boxDist = max(abs(dx), abs(dy))
                        min(((1f - boxDist) * 10f).coerceIn(0f, 1f), ((1.18f - r) * 6f).coerceIn(0f, 1f))
                    }
                    BrushKind.CUSTOM_SAMPLED -> ((1f - r) * 12f).coerceIn(0f, 1f)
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

    fun renderBrushPreview(preset: BrushPreset, width: Int, height: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val layer = DrawingLayer(com.fincazerostudio.fzdraw.model.LayerState(name = "preview"), bmp)
        val previewSize = min(height * 0.44f, max(10f, preset.defaultSize * 0.52f))
        val cfg = ActiveBrushConfig(preset, previewSize, preset.defaultOpacity, streamlineOverride = 0.1f, pressureCurve = 1.0f, tiltEnabled = false)
        val padX = width * 0.08f
        val samples = (0..64).map { i ->
            val t = i / 64f
            StrokeSample(
                x = padX + (width - padX * 2f) * t,
                y = height * 0.5f + sin(t * PI * 2.0).toFloat() * (height * 0.24f),
                pressure = (0.15f + 0.85f * sin(t * PI).toFloat()).coerceIn(0.12f, 1f),
                tilt = 0f, orientation = 0f, timestampMs = i.toLong()
            )
        }
        replayStroke(samples, layer, width, height, DrawingTool.BRUSH, cfg, color, DrawingGuideMode.NONE)
        return bmp
    }

    fun recycle() {
        stampCache.values.forEach { if (!it.isRecycled) it.recycle() }
        stampCache.clear()
        customTipCache.values.forEach { if (!it.isRecycled) it.recycle() }
        customTipCache.clear()
        patchBufferBitmap?.let { if (!it.isRecycled) it.recycle() }
        patchBufferBitmap = null
        patchBufferCanvas = null
    }

    companion object {
        /**
         * Photoshop "Edit -> Define Brush Preset" & Image-to-Brush Tip converter:
         * Auto-crops to non-empty content, handles both transparent-background artwork AND opaque
         * dark-on-white images, and outputs a centered 160x160 white-with-alpha brush stamp.
         */
        fun extractBrushTipBitmap(source: Bitmap, selectionPath: Path? = null, targetSize: Int = 160): Bitmap? {
            val w = source.width
            val h = source.height
            if (w < 2 || h < 2) return null

            val work: Bitmap
            if (selectionPath != null && !selectionPath.isEmpty) {
                work = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(work)
                c.save()
                c.clipPath(selectionPath)
                c.drawBitmap(source, 0f, 0f, null)
                c.restore()
            } else {
                work = source
            }

            // Downsample huge images before pixel scan for speed
            val maxScan = 512
            val scanScale = if (max(w, h) > maxScan) maxScan.toFloat() / max(w, h) else 1f
            val sw = max(1, (w * scanScale).roundToInt())
            val sh = max(1, (h * scanScale).roundToInt())
            val scanBmp = if (scanScale < 1f) Bitmap.createScaledBitmap(work, sw, sh, true) else work
            if (work !== source && scanBmp !== work) work.recycle()

            val pixels = IntArray(sw * sh)
            scanBmp.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            if (scanBmp !== source) scanBmp.recycle()

            // Detect whether source uses alpha transparency or opaque dark-on-white luminance
            var transparentCount = 0
            for (c in pixels) {
                if (((c ushr 24) and 0xFF) < 20) transparentCount++
            }
            val useAlphaMask = transparentCount > (pixels.size * 0.05f)

            val alphaMap = IntArray(sw * sh)
            var minX = sw; var minY = sh; var maxX = -1; var maxY = -1
            for (y in 0 until sh) {
                val row = y * sw
                for (x in 0 until sw) {
                    val c = pixels[row + x]
                    val a = (c ushr 24) and 0xFF
                    val lum = (0.299f * ((c ushr 16) and 0xFF) +
                        0.587f * ((c ushr 8) and 0xFF) +
                        0.114f * (c and 0xFF)).roundToInt().coerceIn(0, 255)
                    val tipAlpha = if (useAlphaMask) {
                        // Use alpha channel directly (weighted lightly by darkness if white strokes exist)
                        a
                    } else {
                        // Classic Photoshop Define Brush: black = 100% opaque tip, white = transparent
                        ((255 - lum) * (a / 255f)).roundToInt().coerceIn(0, 255)
                    }
                    alphaMap[row + x] = (tipAlpha shl 24) or 0x00FFFFFF
                    if (tipAlpha > 14) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX <= minX || maxY <= minY) return null

            val cropW = (maxX - minX + 1).coerceAtLeast(1)
            val cropH = (maxY - minY + 1).coerceAtLeast(1)
            val rawTip = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            rawTip.setPixels(alphaMap, 0, sw, 0, 0, sw, sh)

            val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val outCanvas = Canvas(out)
            val pad = targetSize * 0.06f
            val avail = targetSize - pad * 2f
            val fitScale = min(avail / cropW, avail / cropH)
            val dstW = cropW * fitScale
            val dstH = cropH * fitScale
            val dstLeft = (targetSize - dstW) * 0.5f
            val dstTop = (targetSize - dstH) * 0.5f
            outCanvas.drawBitmap(
                rawTip,
                Rect(minX, minY, maxX + 1, maxY + 1),
                android.graphics.RectF(dstLeft, dstTop, dstLeft + dstW, dstTop + dstH),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            rawTip.recycle()
            return out
        }
    }
}
