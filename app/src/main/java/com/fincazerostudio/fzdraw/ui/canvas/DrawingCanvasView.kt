package com.fincazerostudio.fzdraw.ui.canvas

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.fincazerostudio.fzdraw.engine.BrushEngine
import com.fincazerostudio.fzdraw.engine.CanvasDocument
import com.fincazerostudio.fzdraw.engine.DetectedShape
import com.fincazerostudio.fzdraw.engine.QuickShapeDetector
import com.fincazerostudio.fzdraw.engine.StrokeSample
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.StudioPreferences
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Hardware-accelerated 90 Hz drawing surface tailored for the Lenovo Idea Tab & Lenovo Tab Pen.
 *
 * Handles:
 * - Raw 4,096-level stylus pressure + tilt + orientation + historical batched points
 * - Hardware palm rejection (TOOL_TYPE_STYLUS vs TOOL_TYPE_FINGER)
 * - 2-finger pinch zoom / pan / free canvas rotation with magnetic 90° snap
 * - Procreate gestures: 2-finger tap Undo, 3-finger tap Redo, 4-finger tap Fullscreen
 * - Long-press Eyedropper loupe
 * - QuickShape hold-to-snap (Line, Circle, Ellipse)
 * - Stylus hover cursor & ColorDrop coordinate mapping
 */
class DrawingCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var document: CanvasDocument? = null
        set(value) {
            val changed = field !== value
            field = value
            if (changed && value != null) {
                hasInitializedViewport = false
                if (width > 0 && height > 0) {
                    fitToScreen()
                }
            }
            invalidate()
        }

    var brushEngine: BrushEngine = BrushEngine()
    var activeTool: DrawingTool = DrawingTool.BRUSH
    var brushConfig: ActiveBrushConfig = ActiveBrushConfig()
    var activeColor: Int = Color.BLACK
    var guideMode: DrawingGuideMode = DrawingGuideMode.NONE
    var preferences: StudioPreferences = StudioPreferences()

    // Callbacks back to Compose studio
    var onStrokeCommitted: (() -> Unit)? = null
    var onCanvasInteractionStarted: (() -> Unit)? = null
    var onTwoFingerUndo: (() -> Unit)? = null
    var onThreeFingerRedo: (() -> Unit)? = null
    var onFourFingerFullscreen: (() -> Unit)? = null
    var onColorSampled: ((Int) -> Unit)? = null
    var onHudMessage: ((String) -> Unit)? = null

    private val viewMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val mapPointBuf = FloatArray(2)
    private var hasInitializedViewport = false

    // Active stroke state
    private var isDrawingStroke = false
    private var activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
    private var effectiveStrokeTool = DrawingTool.BRUSH
    private val rawStrokeSamples = ArrayList<StrokeSample>(256)
    private var quickShapeSnapped = false
    private var lastStationaryCheckX = 0f
    private var lastStationaryCheckY = 0f

    // Multi-touch navigation & Procreate tap gestures
    private var isNavigating = false
    private var navPrevMidX = 0f
    private var navPrevMidY = 0f
    private var navPrevSpan = 0f
    private var navPrevAngle = 0f
    private var navPointerId0 = MotionEvent.INVALID_POINTER_ID
    private var navPointerId1 = MotionEvent.INVALID_POINTER_ID
    private var gestureMaxPointers = 0
    private var gestureDownTimeMs = 0L
    private var gestureMovedTooFar = false
    private val gestureDownCoords = HashMap<Int, Pair<Float, Float>>()

    // Eyedropper loupe state
    private var isEyedropperActive = false
    private var eyedropperScreenX = 0f
    private var eyedropperScreenY = 0f
    private var eyedropperOldColor = Color.BLACK
    private var eyedropperSampledColor = Color.BLACK
    private var eyedropperPointerId = MotionEvent.INVALID_POINTER_ID

    // Stylus hover cursor
    private var isHovering = false
    private var hoverScreenX = 0f
    private var hoverScreenY = 0f

    private val mainHandler = Handler(Looper.getMainLooper())

    private val quickShapeRunnable = Runnable {
        if (isDrawingStroke && !quickShapeSnapped && preferences.quickShapeEnabled &&
            effectiveStrokeTool == DrawingTool.BRUSH
        ) {
            trySnapQuickShape()
        }
    }

    private val longPressEyedropperRunnable = Runnable {
        if (!isDrawingStroke && !isNavigating && !gestureMovedTooFar && gestureMaxPointers == 1) {
            val doc = document ?: return@Runnable
            val pt = screenToCanvas(eyedropperScreenX, eyedropperScreenY)
            if (pt.first in 0f..doc.width.toFloat() && pt.second in 0f..doc.height.toFloat()) {
                isEyedropperActive = true
                eyedropperOldColor = activeColor
                eyedropperSampledColor = doc.sampleColorAt(pt.first.toInt(), pt.second.toInt())
                onCanvasInteractionStarted?.invoke()
                invalidate()
            }
        }
    }

    // Paints
    private val workspaceBgColor = 0xFF121215.toInt()
    private val canvasBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val canvasShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        style = Paint.Style.FILL
    }
    private val canvasBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2C2C34.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val checkerPaint: Paint by lazy { createCheckerboardPaint() }
    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF38BDF8.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val gridLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF94A3B8.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val hoverCursorOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val hoverCursorInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99000000.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    private val loupeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val loupeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val canvasBoundsRect = RectF()
    private val mappedCanvasRect = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!hasInitializedViewport && document != null && w > 0 && h > 0) {
            fitToScreen()
        }
    }

    fun fitToScreen() {
        val doc = document ?: return
        if (width <= 0 || height <= 0) return

        val margin = min(width, height) * 0.08f
        val availW = max(100f, width - margin * 2f)
        val availH = max(100f, height - margin * 2f)
        val scale = min(availW / doc.width.toFloat(), availH / doc.height.toFloat())

        viewMatrix.reset()
        viewMatrix.postScale(scale, scale)
        val dx = (width - doc.width * scale) * 0.5f
        val dy = (height - doc.height * scale) * 0.5f
        viewMatrix.postTranslate(dx, dy)
        hasInitializedViewport = true
        invalidate()
    }

    fun resetRotationAndFit() {
        fitToScreen()
        onHudMessage?.invoke("Fit to Screen")
    }

    fun getCurrentScale(): Float {
        viewMatrix.getValues(matrixValues)
        val sx = matrixValues[Matrix.MSCALE_X]
        val ky = matrixValues[Matrix.MSKEW_Y]
        return hypot(sx, ky).coerceAtLeast(0.05f)
    }

    fun getCurrentRotationDegrees(): Float {
        viewMatrix.getValues(matrixValues)
        val sx = matrixValues[Matrix.MSCALE_X]
        val ky = matrixValues[Matrix.MSKEW_Y]
        return Math.toDegrees(atan2(ky.toDouble(), sx.toDouble())).toFloat()
    }

    fun screenToCanvas(sx: Float, sy: Float): Pair<Float, Float> {
        viewMatrix.invert(inverseMatrix)
        mapPointBuf[0] = sx
        mapPointBuf[1] = sy
        inverseMatrix.mapPoints(mapPointBuf)
        return mapPointBuf[0] to mapPointBuf[1]
    }

    /**
     * Performs ColorDrop flood-fill at a screen-space coordinate (from dragging the Color Circle).
     */
    fun performColorDropAtScreenPos(screenX: Float, screenY: Float, color: Int): Boolean {
        val doc = document ?: return false
        val (cx, cy) = screenToCanvas(screenX, screenY)
        val ix = cx.roundToInt()
        val iy = cy.roundToInt()
        if (ix !in 0 until doc.width || iy !in 0 until doc.height) return false
        if (doc.activeLayer.state.locked) {
            onHudMessage?.invoke("Layer is locked")
            return false
        }
        if (!doc.activeLayer.state.visible) {
            onHudMessage?.invoke("Active layer is hidden")
            return false
        }
        val filled = doc.floodFillActiveLayer(ix, iy, color, preferences.colorDropThreshold)
        if (filled) {
            invalidate()
            onStrokeCommitted?.invoke()
            onHudMessage?.invoke("ColorDrop Filled")
        }
        return filled
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val toolType = event.getToolType(0)
        if (toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    isHovering = true
                    hoverScreenX = event.x
                    hoverScreenY = event.y
                    invalidate()
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    isHovering = false
                    invalidate()
                }
            }
            return true
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val doc = document ?: return false
        val action = event.actionMasked
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        val toolType = event.getToolType(actionIndex)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                onCanvasInteractionStarted?.invoke()
                isHovering = false
                gestureMaxPointers = 1
                gestureDownTimeMs = event.eventTime
                gestureMovedTooFar = false
                gestureDownCoords.clear()
                gestureDownCoords[pointerId] = event.x to event.y

                // Direct Eyedropper tool mode
                if (activeTool == DrawingTool.EYEDROPPER) {
                    startEyedropper(event.x, event.y, pointerId, doc)
                    return true
                }

                val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                    toolType == MotionEvent.TOOL_TYPE_ERASER
                val isMouse = toolType == MotionEvent.TOOL_TYPE_MOUSE
                val allowFingerDraw = !preferences.stylusOnlyDrawing

                if (isStylus || isMouse || allowFingerDraw) {
                    startStroke(event, actionIndex, pointerId, toolType, doc)
                } else {
                    // Single finger in Stylus-Only mode: schedule long-press eyedropper while waiting for 2nd finger
                    eyedropperScreenX = event.x
                    eyedropperScreenY = event.y
                    eyedropperPointerId = pointerId
                    mainHandler.removeCallbacks(longPressEyedropperRunnable)
                    mainHandler.postDelayed(longPressEyedropperRunnable, 420L)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mainHandler.removeCallbacks(longPressEyedropperRunnable)
                mainHandler.removeCallbacks(quickShapeRunnable)
                gestureMaxPointers = max(gestureMaxPointers, event.pointerCount)
                gestureDownCoords[pointerId] = event.x to event.y

                // If a 2nd finger lands while a finger stroke just started (<140ms), cancel the accidental stroke and navigate!
                if (isDrawingStroke) {
                    val activeIdx = event.findPointerIndex(activeStylusPointerId)
                    val activeIsStylus = activeIdx >= 0 &&
                        (event.getToolType(activeIdx) == MotionEvent.TOOL_TYPE_STYLUS ||
                            event.getToolType(activeIdx) == MotionEvent.TOOL_TYPE_ERASER)
                    if (!activeIsStylus && (event.eventTime - gestureDownTimeMs) < 160L) {
                        abortCurrentStroke(doc)
                    }
                }

                if (!isDrawingStroke && !isEyedropperActive && event.pointerCount == 2) {
                    beginTwoFingerNavigation(event)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // Track if any finger moved beyond tap threshold (for 2/3/4 finger tap gestures)
                if (!gestureMovedTooFar) {
                    val maxTapSlop = 28f * resources.displayMetrics.density
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        val start = gestureDownCoords[pid]
                        if (start != null) {
                            if (hypot(event.getX(i) - start.first, event.getY(i) - start.second) > maxTapSlop) {
                                gestureMovedTooFar = true
                                mainHandler.removeCallbacks(longPressEyedropperRunnable)
                                break
                            }
                        }
                    }
                }

                if (isEyedropperActive) {
                    val idx = event.findPointerIndex(eyedropperPointerId)
                    if (idx >= 0) {
                        updateEyedropper(event.getX(idx), event.getY(idx), doc)
                    }
                    return true
                }

                if (isDrawingStroke) {
                    val idx = event.findPointerIndex(activeStylusPointerId)
                    if (idx >= 0) {
                        processStrokeMove(event, idx, doc)
                    }
                    return true
                }

                if (isNavigating && event.pointerCount >= 2) {
                    updateTwoFingerNavigation(event)
                    return true
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (isDrawingStroke && pointerId == activeStylusPointerId) {
                    finishStroke(doc)
                }
                if (isNavigating && (pointerId == navPointerId0 || pointerId == navPointerId1)) {
                    isNavigating = false
                    snapRotationIfClose()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressEyedropperRunnable)
                mainHandler.removeCallbacks(quickShapeRunnable)

                if (isEyedropperActive) {
                    isEyedropperActive = false
                    onColorSampled?.invoke(eyedropperSampledColor)
                    invalidate()
                    return true
                }

                if (isDrawingStroke) {
                    finishStroke(doc)
                    return true
                }

                if (isNavigating) {
                    isNavigating = false
                    snapRotationIfClose()
                }

                // Evaluate Procreate multi-finger tap gestures
                val duration = event.eventTime - gestureDownTimeMs
                if (!gestureMovedTooFar && duration < 320L) {
                    when (gestureMaxPointers) {
                        2 -> onTwoFingerUndo?.invoke()
                        3 -> onThreeFingerRedo?.invoke()
                        4 -> onFourFingerFullscreen?.invoke()
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressEyedropperRunnable)
                mainHandler.removeCallbacks(quickShapeRunnable)
                if (isDrawingStroke) {
                    abortCurrentStroke(doc)
                }
                isNavigating = false
                isEyedropperActive = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startStroke(
        event: MotionEvent,
        pointerIndex: Int,
        pointerId: Int,
        toolType: Int,
        doc: CanvasDocument
    ) {
        val layer = doc.activeLayer
        if (layer.state.locked) {
            onHudMessage?.invoke("Active layer is locked")
            return
        }
        if (!layer.state.visible) {
            onHudMessage?.invoke("Active layer is hidden")
            return
        }

        // Stylus tail eraser or barrel button temporarily acts as eraser
        val stylusEraserOverride = toolType == MotionEvent.TOOL_TYPE_ERASER ||
            (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        effectiveStrokeTool = if (stylusEraserOverride) DrawingTool.ERASER else activeTool

        isDrawingStroke = true
        activeStylusPointerId = pointerId
        quickShapeSnapped = false
        rawStrokeSamples.clear()

        doc.beginStrokeUndoCapture()

        val sample = extractSample(event, pointerIndex, historicalIndex = -1, isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS)
        rawStrokeSamples.add(sample)
        lastStationaryCheckX = sample.x
        lastStationaryCheckY = sample.y

        val dirty = brushEngine.beginStroke(
            sample = sample,
            layer = layer,
            docWidth = doc.width,
            docHeight = doc.height,
            tool = effectiveStrokeTool,
            config = brushConfig.copy(pressureCurve = preferences.pressureCurve),
            color = activeColor,
            guideMode = guideMode
        )
        if (!dirty.isEmpty) {
            doc.rebuildComposite(dirty)
        }
        invalidate()
    }

    private fun processStrokeMove(event: MotionEvent, pointerIndex: Int, doc: CanvasDocument) {
        val layer = doc.activeLayer
        val toolType = event.getToolType(pointerIndex)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val cfg = brushConfig.copy(pressureCurve = preferences.pressureCurve)

        // If already snapped into a QuickShape, allow dragging endpoint smoothly for straight lines
        if (quickShapeSnapped) {
            val latest = extractSample(event, pointerIndex, -1, isStylus)
            val first = rawStrokeSamples.firstOrNull() ?: return
            if (hypot(latest.x - lastStationaryCheckX, latest.y - lastStationaryCheckY) > 3f) {
                lastStationaryCheckX = latest.x
                lastStationaryCheckY = latest.y
                val avgP = rawStrokeSamples.map { it.pressure }.average().toFloat().coerceIn(0.25f, 1f)
                val updatedLine = DetectedShape.Line(first.x, first.y, latest.x, latest.y, avgP)
                val prevDirty = brushEngine.getCurrentStrokeDirtyRect()
                doc.restoreStrokeBackupToActiveLayer(prevDirty)
                val newDirty = brushEngine.replayStroke(
                    samples = QuickShapeDetector.generateSamples(updatedLine),
                    layer = layer,
                    docWidth = doc.width,
                    docHeight = doc.height,
                    tool = effectiveStrokeTool,
                    config = cfg,
                    color = activeColor,
                    guideMode = guideMode
                )
                doc.rebuildComposite(newDirty)
                invalidate()
            }
            return
        }

        val combinedDirty = android.graphics.Rect()

        // Process ALL hardware historical points between 90Hz frames for ultra-smooth curves
        val histSize = event.historySize
        for (h in 0 until histSize) {
            val sample = extractSample(event, pointerIndex, h, isStylus)
            rawStrokeSamples.add(sample)
            val seg = brushEngine.continueStroke(
                sample = sample,
                layer = layer,
                docWidth = doc.width,
                docHeight = doc.height,
                tool = effectiveStrokeTool,
                config = cfg,
                color = activeColor,
                guideMode = guideMode
            )
            if (!seg.isEmpty) {
                if (combinedDirty.isEmpty) combinedDirty.set(seg) else combinedDirty.union(seg)
            }
        }

        // Process current event sample
        val current = extractSample(event, pointerIndex, -1, isStylus)
        rawStrokeSamples.add(current)
        val seg = brushEngine.continueStroke(
            sample = current,
            layer = layer,
            docWidth = doc.width,
            docHeight = doc.height,
            tool = effectiveStrokeTool,
            config = cfg,
            color = activeColor,
            guideMode = guideMode
        )
        if (!seg.isEmpty) {
            if (combinedDirty.isEmpty) combinedDirty.set(seg) else combinedDirty.union(seg)
        }

        // Reset QuickShape hold timer whenever stylus moves more than 12 canvas px
        if (hypot(current.x - lastStationaryCheckX, current.y - lastStationaryCheckY) > 12f) {
            lastStationaryCheckX = current.x
            lastStationaryCheckY = current.y
            mainHandler.removeCallbacks(quickShapeRunnable)
            if (preferences.quickShapeEnabled && effectiveStrokeTool == DrawingTool.BRUSH && rawStrokeSamples.size >= 8) {
                mainHandler.postDelayed(quickShapeRunnable, 440L)
            }
        }

        if (!combinedDirty.isEmpty) {
            doc.rebuildComposite(combinedDirty)
            invalidate()
        }
    }

    private fun trySnapQuickShape() {
        val doc = document ?: return
        val shape = QuickShapeDetector.detect(rawStrokeSamples) ?: return
        val prevDirty = brushEngine.getCurrentStrokeDirtyRect()
        doc.restoreStrokeBackupToActiveLayer(prevDirty)

        val snappedSamples = QuickShapeDetector.generateSamples(shape)
        val newDirty = brushEngine.replayStroke(
            samples = snappedSamples,
            layer = doc.activeLayer,
            docWidth = doc.width,
            docHeight = doc.height,
            tool = effectiveStrokeTool,
            config = brushConfig.copy(pressureCurve = preferences.pressureCurve),
            color = activeColor,
            guideMode = guideMode
        )
        quickShapeSnapped = true
        doc.rebuildComposite(newDirty)
        invalidate()

        val label = when (shape) {
            is DetectedShape.Line -> "QuickShape: Line"
            is DetectedShape.Ellipse -> if (shape.isCircle) "QuickShape: Circle" else "QuickShape: Ellipse"
        }
        onHudMessage?.invoke(label)
    }

    private fun finishStroke(doc: CanvasDocument) {
        mainHandler.removeCallbacks(quickShapeRunnable)
        isDrawingStroke = false
        activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
        val dirty = brushEngine.endStroke()
        // Expand dirty rect slightly to capture QuickShape replacements safely
        if (quickShapeSnapped) {
            doc.commitStrokeUndoCapture(android.graphics.Rect(0, 0, doc.width, doc.height))
        } else {
            doc.commitStrokeUndoCapture(dirty)
        }
        rawStrokeSamples.clear()
        quickShapeSnapped = false
        onStrokeCommitted?.invoke()
        invalidate()
    }

    private fun abortCurrentStroke(doc: CanvasDocument) {
        mainHandler.removeCallbacks(quickShapeRunnable)
        val dirty = brushEngine.endStroke()
        doc.restoreStrokeBackupToActiveLayer(dirty)
        doc.cancelStrokeUndoCapture()
        isDrawingStroke = false
        activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
        rawStrokeSamples.clear()
        quickShapeSnapped = false
        invalidate()
    }

    private fun extractSample(
        event: MotionEvent,
        pointerIndex: Int,
        historicalIndex: Int,
        isStylus: Boolean
    ): StrokeSample {
        val sx: Float
        val sy: Float
        val rawPressure: Float
        val tilt: Float
        val orientation: Float
        val timeMs: Long

        if (historicalIndex >= 0) {
            sx = event.getHistoricalX(pointerIndex, historicalIndex)
            sy = event.getHistoricalY(pointerIndex, historicalIndex)
            rawPressure = event.getHistoricalPressure(pointerIndex, historicalIndex)
            tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, historicalIndex)
            orientation = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, historicalIndex)
            timeMs = event.getHistoricalEventTime(historicalIndex)
        } else {
            sx = event.getX(pointerIndex)
            sy = event.getY(pointerIndex)
            rawPressure = event.getPressure(pointerIndex)
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
            timeMs = event.eventTime
        }

        val (cx, cy) = screenToCanvas(sx, sy)
        val pressure = if (isStylus) {
            rawPressure.coerceIn(0.02f, 1.0f)
        } else {
            // Finger/mouse fallback: natural medium pressure
            if (rawPressure in 0.05f..0.99f) rawPressure else 0.72f
        }

        return StrokeSample(
            x = cx,
            y = cy,
            pressure = pressure,
            tilt = if (isStylus) tilt else 0f,
            orientation = if (isStylus) orientation else 0f,
            timestampMs = timeMs
        )
    }

    private fun beginTwoFingerNavigation(event: MotionEvent) {
        isNavigating = true
        navPointerId0 = event.getPointerId(0)
        navPointerId1 = event.getPointerId(1)
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        navPrevMidX = (x0 + x1) * 0.5f
        navPrevMidY = (y0 + y1) * 0.5f
        navPrevSpan = max(10f, hypot(x1 - x0, y1 - y0))
        navPrevAngle = atan2(y1 - y0, x1 - x0)
    }

    private fun updateTwoFingerNavigation(event: MotionEvent) {
        val i0 = event.findPointerIndex(navPointerId0)
        val i1 = event.findPointerIndex(navPointerId1)
        if (i0 < 0 || i1 < 0) return

        val x0 = event.getX(i0)
        val y0 = event.getY(i0)
        val x1 = event.getX(i1)
        val y1 = event.getY(i1)

        val midX = (x0 + x1) * 0.5f
        val midY = (y0 + y1) * 0.5f
        val span = max(10f, hypot(x1 - x0, y1 - y0))
        val angle = atan2(y1 - y0, x1 - x0)

        val dx = midX - navPrevMidX
        val dy = midY - navPrevMidY
        var scaleFactor = span / navPrevSpan
        val currentScale = getCurrentScale()
        val nextScale = (currentScale * scaleFactor).coerceIn(0.12f, 24f)
        scaleFactor = nextScale / currentScale

        var dAngleDeg = Math.toDegrees((angle - navPrevAngle).toDouble()).toFloat()
        if (dAngleDeg > 180f) dAngleDeg -= 360f
        if (dAngleDeg < -180f) dAngleDeg += 360f

        viewMatrix.postTranslate(dx, dy)
        viewMatrix.postScale(scaleFactor, scaleFactor, midX, midY)
        viewMatrix.postRotate(dAngleDeg, midX, midY)

        navPrevMidX = midX
        navPrevMidY = midY
        navPrevSpan = span
        navPrevAngle = angle
        invalidate()
    }

    private fun snapRotationIfClose() {
        val rot = getCurrentRotationDegrees()
        val snapAngles = floatArrayOf(0f, 90f, 180f, -90f, -180f)
        for (target in snapAngles) {
            val diff = target - rot
            if (abs(diff) in 0.1f..5.5f) {
                viewMatrix.postRotate(diff, width * 0.5f, height * 0.5f)
                invalidate()
                break
            }
        }
    }

    private fun startEyedropper(sx: Float, sy: Float, pointerId: Int, doc: CanvasDocument) {
        isEyedropperActive = true
        eyedropperPointerId = pointerId
        eyedropperOldColor = activeColor
        updateEyedropper(sx, sy, doc)
    }

    private fun updateEyedropper(sx: Float, sy: Float, doc: CanvasDocument) {
        eyedropperScreenX = sx
        eyedropperScreenY = sy
        val (cx, cy) = screenToCanvas(sx, sy)
        eyedropperSampledColor = doc.sampleColorAt(cx.roundToInt(), cy.roundToInt())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(workspaceBgColor)

        val doc = document ?: return
        if (!hasInitializedViewport && width > 0 && height > 0) {
            fitToScreen()
        }

        // Draw subtle drop shadow and artboard in canvas space
        canvas.save()
        canvas.concat(viewMatrix)

        val w = doc.width.toFloat()
        val h = doc.height.toFloat()
        val invScale = 1f / getCurrentScale()
        val shadowOffset = 10f * invScale
        canvasBoundsRect.set(shadowOffset, shadowOffset, w + shadowOffset, h + shadowOffset)
        canvas.drawRect(canvasBoundsRect, canvasShadowPaint)

        // Checkerboard behind transparent canvas when background is hidden
        if (!doc.backgroundVisible) {
            canvas.drawRect(0f, 0f, w, h, checkerPaint)
        }

        // Draw pre-composited document bitmap (fast single GPU blit at 90Hz!)
        canvas.drawBitmap(doc.compositeBitmap, 0f, 0f, canvasBitmapPaint)

        // Subtle crisp canvas frame
        canvasBorderPaint.strokeWidth = 1.5f * invScale
        canvas.drawRect(0f, 0f, w, h, canvasBorderPaint)

        // Non-destructive Drawing Guides & Symmetry Axes
        drawGuidesOverlay(canvas, w, h, invScale)

        canvas.restore()

        // Stylus hover cursor ring
        if (isHovering && preferences.showHoverCursor && !isDrawingStroke) {
            val radiusPx = (brushConfig.size * 0.5f * getCurrentScale()).coerceIn(3f, 400f)
            canvas.drawCircle(hoverScreenX, hoverScreenY, radiusPx, hoverCursorInnerPaint)
            canvas.drawCircle(hoverScreenX, hoverScreenY, radiusPx + 1f, hoverCursorOuterPaint)
        }

        // Procreate-style Eyedropper Loupe
        if (isEyedropperActive) {
            drawEyedropperLoupe(canvas)
        }
    }

    private fun drawGuidesOverlay(canvas: Canvas, w: Float, h: Float, invScale: Float) {
        if (guideMode == DrawingGuideMode.NONE) return
        val alphaInt = (preferences.guideOpacity.coerceIn(0.1f, 0.9f) * 255f).toInt()

        when (guideMode) {
            DrawingGuideMode.GRID_2D -> {
                gridLinePaint.alpha = alphaInt
                gridLinePaint.strokeWidth = 1.2f * invScale
                val step = preferences.gridSpacingPx.coerceIn(32, 512).toFloat()
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, gridLinePaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, gridLinePaint)
                    y += step
                }
            }
            DrawingGuideMode.SYMMETRY_VERTICAL -> {
                guideLinePaint.alpha = max(140, alphaInt)
                guideLinePaint.strokeWidth = 2.2f * invScale
                canvas.drawLine(w * 0.5f, 0f, w * 0.5f, h, guideLinePaint)
            }
            DrawingGuideMode.SYMMETRY_HORIZONTAL -> {
                guideLinePaint.alpha = max(140, alphaInt)
                guideLinePaint.strokeWidth = 2.2f * invScale
                canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, guideLinePaint)
            }
            DrawingGuideMode.SYMMETRY_QUADRANT -> {
                guideLinePaint.alpha = max(140, alphaInt)
                guideLinePaint.strokeWidth = 2.2f * invScale
                canvas.drawLine(w * 0.5f, 0f, w * 0.5f, h, guideLinePaint)
                canvas.drawLine(0f, h * 0.5f, w, h * 0.5f, guideLinePaint)
            }
            DrawingGuideMode.SYMMETRY_RADIAL -> {
                guideLinePaint.alpha = max(130, alphaInt)
                guideLinePaint.strokeWidth = 2f * invScale
                val cx = w * 0.5f
                val cy = h * 0.5f
                val len = hypot(w, h)
                for (k in 0 until 4) {
                    val ang = (PI * k / 4.0).toFloat()
                    val dx = cos(ang) * len
                    val dy = sin(ang) * len
                    canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, guideLinePaint)
                }
            }
            DrawingGuideMode.NONE -> Unit
        }
    }

    private fun drawEyedropperLoupe(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val radius = 44f * density
        val offsetY = if (eyedropperScreenY > radius * 2.6f) -radius * 1.9f else radius * 1.9f
        val cx = eyedropperScreenX.coerceIn(radius + 12f, width - radius - 12f)
        val cy = (eyedropperScreenY + offsetY).coerceIn(radius + 12f, height - radius - 12f)

        // Outer ring shadow
        loupeStrokePaint.color = 0x99000000.toInt()
        loupeStrokePaint.strokeWidth = 14f * density
        canvas.drawCircle(cx, cy, radius, loupeStrokePaint)

        // Top half: new sampled color; Bottom half: previous color
        val ringRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        loupeStrokePaint.strokeWidth = 10f * density
        loupeStrokePaint.color = eyedropperSampledColor
        canvas.drawArc(ringRect, 180f, 180f, false, loupeStrokePaint)
        loupeStrokePaint.color = eyedropperOldColor
        canvas.drawArc(ringRect, 0f, 180f, false, loupeStrokePaint)

        // Crisp white inner/outer hairline
        loupeStrokePaint.color = Color.WHITE
        loupeStrokePaint.strokeWidth = 1.8f * density
        canvas.drawCircle(cx, cy, radius + 5f * density, loupeStrokePaint)

        // Center target crosshair at exact sample point
        loupeFillPaint.color = Color.WHITE
        canvas.drawCircle(eyedropperScreenX, eyedropperScreenY, 4f * density, loupeFillPaint)
        loupeStrokePaint.color = Color.BLACK
        loupeStrokePaint.strokeWidth = 1.5f * density
        canvas.drawCircle(eyedropperScreenX, eyedropperScreenY, 4f * density, loupeStrokePaint)
    }

    private fun createCheckerboardPaint(): Paint {
        val tile = 32
        val bmp = android.graphics.Bitmap.createBitmap(tile * 2, tile * 2, android.graphics.Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p1 = Paint().apply { color = 0xFF2B2B32.toInt() }
        val p2 = Paint().apply { color = 0xFF3A3A44.toInt() }
        c.drawRect(0f, 0f, tile.toFloat(), tile.toFloat(), p1)
        c.drawRect(tile.toFloat(), tile.toFloat(), tile * 2f, tile * 2f, p1)
        c.drawRect(tile.toFloat(), 0f, tile * 2f, tile.toFloat(), p2)
        c.drawRect(0f, tile.toFloat(), tile.toFloat(), tile * 2f, p2)
        return Paint().apply {
            shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}
