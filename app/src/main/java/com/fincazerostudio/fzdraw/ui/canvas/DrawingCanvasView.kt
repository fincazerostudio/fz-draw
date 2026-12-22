package com.fincazerostudio.fzdraw.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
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
import com.fincazerostudio.fzdraw.engine.SelectionManager
import com.fincazerostudio.fzdraw.engine.StrokeSample
import com.fincazerostudio.fzdraw.model.ActiveBrushConfig
import com.fincazerostudio.fzdraw.model.DrawingGuideMode
import com.fincazerostudio.fzdraw.model.DrawingTool
import com.fincazerostudio.fzdraw.model.GradientToolConfig
import com.fincazerostudio.fzdraw.model.SelectionCombineMode
import com.fincazerostudio.fzdraw.model.ShapeKind
import com.fincazerostudio.fzdraw.model.ShapeToolConfig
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
 * Hardware-accelerated 90 Hz Photoshop/PhotoCraft + Procreate tablet canvas view.
 *
 * Supports:
 * - Raw 4,096-level stylus pressure, tilt, orientation, historical points, hover cursor & palm rejection
 * - Animated Marching Ants selection overlay (Rect/Ellipse Marquee, Lasso, Magic Wand)
 * - Live interactive Free Transform (Move, 4-corner Scale, Rotation handle)
 * - Interactive Rule-of-Thirds Canvas Crop with corner handles & aspect ratio lock
 * - Live Gradient drag vector, Shape drag preview, Paint Bucket, and Type placement
 * - 2-finger zoom/pan/rotate, 2-finger tap Undo, 3-finger tap Redo, 4-finger tap Fullscreen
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
                cancelInteractiveTransform(invalidateNow = false)
                resetCropRectToFull(value)
                if (width > 0 && height > 0) fitToScreen()
            }
            invalidate()
        }

    var brushEngine: BrushEngine = BrushEngine()
    var selectionManager: SelectionManager = SelectionManager()
    var activeTool: DrawingTool = DrawingTool.BRUSH
        set(value) {
            if (field != value) {
                if (field == DrawingTool.MOVE && isTransformPending) {
                    commitInteractiveTransform()
                }
                field = value
                if (value == DrawingTool.CROP) {
                    document?.let { resetCropRectToFull(it) }
                }
                invalidate()
            }
        }
    var selectionCombineMode: SelectionCombineMode = SelectionCombineMode.REPLACE
    var brushConfig: ActiveBrushConfig = ActiveBrushConfig()
    var shapeConfig: ShapeToolConfig = ShapeToolConfig()
    var gradientConfig: GradientToolConfig = GradientToolConfig()
    var activeColor: Int = Color.BLACK
    var secondaryColor: Int = Color.WHITE
    var guideMode: DrawingGuideMode = DrawingGuideMode.NONE
    var preferences: StudioPreferences = StudioPreferences()
    var cropAspectRatio: Float? = null // null = Free, else width/height

    // Callbacks back to Compose studio
    var onDocumentMutated: (() -> Unit)? = null
    var onSelectionChanged: (() -> Unit)? = null
    var onTransformStateChanged: ((Boolean) -> Unit)? = null
    var onCanvasInteractionStarted: (() -> Unit)? = null
    var onTwoFingerUndo: (() -> Unit)? = null
    var onThreeFingerRedo: (() -> Unit)? = null
    var onFourFingerFullscreen: (() -> Unit)? = null
    var onColorSampled: ((Int) -> Unit)? = null
    var onTextPlacementRequested: ((Float, Float) -> Unit)? = null
    var onHudMessage: ((String) -> Unit)? = null

    private val viewMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val mapPointBuf = FloatArray(2)
    private var hasInitializedViewport = false

    // Stroke state
    private var isDrawingStroke = false
    private var activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
    private var effectiveStrokeTool = DrawingTool.BRUSH
    private val rawStrokeSamples = ArrayList<StrokeSample>(256)
    private var quickShapeSnapped = false
    private var lastStationaryCheckX = 0f
    private var lastStationaryCheckY = 0f

    // Generic drag-tool state (Marquee, Lasso, Shape, Gradient)
    private var isDraggingTool = false
    private var dragToolPointerId = MotionEvent.INVALID_POINTER_ID
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragCurrX = 0f
    private var dragCurrY = 0f
    private val lassoPoints = ArrayList<Pair<Float, Float>>(128)

    // Interactive Move / Free Transform state
    var isTransformPending: Boolean = false
        private set
    private var transformFloatingBmp: Bitmap? = null
    private var transformBaseRect = RectF()
    private var transformTx = 0f
    private var transformTy = 0f
    private var transformScale = 1f
    private var transformRotDeg = 0f
    private var transformDragMode = 0 // 0=none, 1=move, 2=scale, 3=rotate
    private var transformPrevX = 0f
    private var transformPrevY = 0f
    private var transformStartDist = 1f
    private var transformStartScale = 1f
    private var transformStartAngle = 0f
    private var transformStartRot = 0f

    // Interactive Crop state
    private var cropRect = RectF()
    private var cropDragHandle = 0 // 0=none, 1=TL, 2=TR, 3=BR, 4=BL, 5=MOVE
    private var cropPrevX = 0f
    private var cropPrevY = 0f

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

    // Eyedropper loupe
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

    // Marching ants animation phase
    private var antsPhase = 0f
    private val mainHandler = Handler(Looper.getMainLooper())
    private val antsTicker = object : Runnable {
        override fun run() {
            if (selectionManager.hasSelection && isAttachedToWindow) {
                antsPhase = (antsPhase + 2.2f) % 24f
                invalidate()
                mainHandler.postDelayed(this, 60L)
            }
        }
    }

    private val quickShapeRunnable = Runnable {
        if (isDrawingStroke && !quickShapeSnapped && preferences.quickShapeEnabled &&
            effectiveStrokeTool == DrawingTool.BRUSH
        ) {
            trySnapQuickShape()
        }
    }

    private val longPressEyedropperRunnable = Runnable {
        if (!isDrawingStroke && !isNavigating && !isDraggingTool && !gestureMovedTooFar && gestureMaxPointers == 1) {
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
    private val canvasShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    private val canvasBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2C2C34.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val checkerPaint: Paint by lazy { createCheckerboardPaint() }
    private val guideLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF38BDF8.toInt()
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val gridLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF94A3B8.toInt()
        style = Paint.Style.STROKE
    }
    private val antsDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
    }
    private val antsLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
    }
    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF38BDF8.toInt()
        style = Paint.Style.STROKE
    }
    private val cropDimPaint = Paint().apply {
        color = 0xAA000000.toInt()
        style = Paint.Style.FILL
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
    private val loupeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val loupeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val canvasBoundsRect = RectF()
    private val previewPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureAntsTicker()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        mainHandler.removeCallbacks(antsTicker)
        mainHandler.removeCallbacks(quickShapeRunnable)
        mainHandler.removeCallbacks(longPressEyedropperRunnable)
    }

    fun ensureAntsTicker() {
        mainHandler.removeCallbacks(antsTicker)
        if (selectionManager.hasSelection && isAttachedToWindow) {
            mainHandler.post(antsTicker)
        }
    }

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
        viewMatrix.postTranslate((width - doc.width * scale) * 0.5f, (height - doc.height * scale) * 0.5f)
        hasInitializedViewport = true
        invalidate()
    }

    fun zoomTo100Percent() {
        val doc = document ?: return
        if (width <= 0 || height <= 0) return
        viewMatrix.reset()
        viewMatrix.postTranslate((width - doc.width) * 0.5f, (height - doc.height) * 0.5f)
        invalidate()
        onHudMessage?.invoke("Zoom: 100%")
    }

    fun resetRotationAndFit() {
        fitToScreen()
        onHudMessage?.invoke("Fit to Screen")
    }

    fun getCurrentScale(): Float {
        viewMatrix.getValues(matrixValues)
        return hypot(matrixValues[Matrix.MSCALE_X], matrixValues[Matrix.MSKEW_Y]).coerceAtLeast(0.05f)
    }

    fun getCurrentRotationDegrees(): Float {
        viewMatrix.getValues(matrixValues)
        return Math.toDegrees(atan2(matrixValues[Matrix.MSKEW_Y].toDouble(), matrixValues[Matrix.MSCALE_X].toDouble())).toFloat()
    }

    fun screenToCanvas(sx: Float, sy: Float): Pair<Float, Float> {
        viewMatrix.invert(inverseMatrix)
        mapPointBuf[0] = sx
        mapPointBuf[1] = sy
        inverseMatrix.mapPoints(mapPointBuf)
        return mapPointBuf[0] to mapPointBuf[1]
    }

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
        val filled = doc.floodFillActiveLayer(ix, iy, color, preferences.colorDropThreshold, selectionManager.selectionPath)
        if (filled) {
            invalidate()
            onDocumentMutated?.invoke()
            onHudMessage?.invoke("ColorDrop Filled")
        }
        return filled
    }

    // --- Interactive Free Transform API ---

    private fun beginInteractiveTransformIfNeeded() {
        if (isTransformPending) return
        val doc = document ?: return
        val layer = doc.activeLayer
        if (layer.state.locked) {
            onHudMessage?.invoke("Active layer is locked")
            return
        }
        val selPath = selectionManager.selectionPath
        val extracted = Bitmap.createBitmap(doc.width, doc.height, Bitmap.Config.ARGB_8888)
        val ec = Canvas(extracted)
        if (selPath != null && !selPath.isEmpty) {
            ec.save()
            ec.clipPath(selPath)
            ec.drawBitmap(layer.bitmap, 0f, 0f, null)
            ec.restore()
            transformBaseRect = selectionManager.getBounds() ?: RectF(0f, 0f, doc.width.toFloat(), doc.height.toFloat())
        } else {
            ec.drawBitmap(layer.bitmap, 0f, 0f, null)
            transformBaseRect = computeContentBounds(layer.bitmap)
                ?: RectF(0f, 0f, doc.width.toFloat(), doc.height.toFloat())
        }
        transformFloatingBmp = extracted
        transformTx = 0f
        transformTy = 0f
        transformScale = 1f
        transformRotDeg = 0f
        isTransformPending = true
        onTransformStateChanged?.invoke(true)
        invalidate()
    }

    private fun buildCurrentTransformMatrix(): Matrix {
        val cx = transformBaseRect.centerX()
        val cy = transformBaseRect.centerY()
        return Matrix().apply {
            postTranslate(-cx, -cy)
            postScale(transformScale, transformScale)
            postRotate(transformRotDeg)
            postTranslate(cx + transformTx, cy + transformTy)
        }
    }

    fun commitInteractiveTransform() {
        if (!isTransformPending) return
        val doc = document
        if (doc != null) {
            val m = buildCurrentTransformMatrix()
            doc.applyLayerTransform(m, selectionManager.selectionPath)
            selectionManager.selectionPath?.transform(m)
            onDocumentMutated?.invoke()
            onSelectionChanged?.invoke()
        }
        cancelInteractiveTransform(invalidateNow = true)
        onHudMessage?.invoke("Transform Applied")
    }

    fun cancelInteractiveTransform(invalidateNow: Boolean = true) {
        transformFloatingBmp?.let { if (!it.isRecycled) it.recycle() }
        transformFloatingBmp = null
        isTransformPending = false
        transformDragMode = 0
        transformTx = 0f
        transformTy = 0f
        transformScale = 1f
        transformRotDeg = 0f
        onTransformStateChanged?.invoke(false)
        if (invalidateNow) invalidate()
    }

    fun rotatePendingTransform(deltaDeg: Float) {
        beginInteractiveTransformIfNeeded()
        if (!isTransformPending) return
        transformRotDeg = (transformRotDeg + deltaDeg) % 360f
        invalidate()
    }

    fun scalePendingTransform(factor: Float) {
        beginInteractiveTransformIfNeeded()
        if (!isTransformPending) return
        transformScale = (transformScale * factor).coerceIn(0.1f, 8f)
        invalidate()
    }

    // --- Interactive Crop API ---

    private fun resetCropRectToFull(doc: CanvasDocument) {
        cropRect.set(0f, 0f, doc.width.toFloat(), doc.height.toFloat())
    }

    fun setCropAspectRatioPreset(ratio: Float?) {
        cropAspectRatio = ratio
        val doc = document ?: return
        if (ratio != null) {
            val w = doc.width.toFloat()
            val h = doc.height.toFloat()
            val targetW: Float
            val targetH: Float
            if (w / h > ratio) {
                targetH = h * 0.9f
                targetW = targetH * ratio
            } else {
                targetW = w * 0.9f
                targetH = targetW / ratio
            }
            val l = (w - targetW) * 0.5f
            val t = (h - targetH) * 0.5f
            cropRect.set(l, t, l + targetW, t + targetH)
        } else {
            resetCropRectToFull(doc)
        }
        invalidate()
    }

    fun getCurrentCropRect(): Rect = Rect(
        cropRect.left.roundToInt(),
        cropRect.top.roundToInt(),
        cropRect.right.roundToInt(),
        cropRect.bottom.roundToInt()
    )

    // --- Hover & Touch Input ---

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

                val (cx, cy) = screenToCanvas(event.x, event.y)

                // Handle non-painting Photoshop tools directly (work with stylus OR finger!)
                when (activeTool) {
                    DrawingTool.EYEDROPPER -> {
                        startEyedropper(event.x, event.y, pointerId, doc)
                        return true
                    }
                    DrawingTool.TEXT -> {
                        if (cx in 0f..doc.width.toFloat() && cy in 0f..doc.height.toFloat()) {
                            onTextPlacementRequested?.invoke(cx, cy)
                        }
                        return true
                    }
                    DrawingTool.FILL_BUCKET -> {
                        if (cx in 0f..doc.width.toFloat() && cy in 0f..doc.height.toFloat()) {
                            if (doc.floodFillActiveLayer(
                                    cx.roundToInt(), cy.roundToInt(),
                                    activeColor, preferences.colorDropThreshold,
                                    selectionManager.selectionPath
                                )
                            ) {
                                onDocumentMutated?.invoke()
                                onHudMessage?.invoke("Filled")
                                invalidate()
                            }
                        }
                        return true
                    }
                    DrawingTool.MAGIC_WAND -> {
                        if (cx in 0f..doc.width.toFloat() && cy in 0f..doc.height.toFloat()) {
                            val ok = selectionManager.applyMagicWand(
                                bitmap = doc.activeLayer.bitmap,
                                startX = cx.roundToInt(),
                                startY = cy.roundToInt(),
                                tolerance = preferences.colorDropThreshold,
                                mode = selectionCombineMode
                            )
                            ensureAntsTicker()
                            onSelectionChanged?.invoke()
                            onHudMessage?.invoke(if (ok) "Magic Wand Selected" else "No matching region")
                            invalidate()
                        }
                        return true
                    }
                    DrawingTool.MOVE -> {
                        beginInteractiveTransformIfNeeded()
                        if (isTransformPending) {
                            startTransformDrag(cx, cy, pointerId)
                        }
                        return true
                    }
                    DrawingTool.CROP -> {
                        startCropDrag(cx, cy, pointerId)
                        return true
                    }
                    DrawingTool.MARQUEE_RECT, DrawingTool.MARQUEE_ELLIPSE, DrawingTool.LASSO,
                    DrawingTool.GRADIENT, DrawingTool.SHAPE -> {
                        isDraggingTool = true
                        dragToolPointerId = pointerId
                        dragStartX = cx
                        dragStartY = cy
                        dragCurrX = cx
                        dragCurrY = cy
                        lassoPoints.clear()
                        lassoPoints.add(cx to cy)
                        invalidate()
                        return true
                    }
                    DrawingTool.BRUSH, DrawingTool.ERASER, DrawingTool.SMUDGE -> {
                        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
                        val isMouse = toolType == MotionEvent.TOOL_TYPE_MOUSE
                        if (isStylus || isMouse || !preferences.stylusOnlyDrawing) {
                            startStroke(event, actionIndex, pointerId, toolType, doc)
                        } else {
                            eyedropperScreenX = event.x
                            eyedropperScreenY = event.y
                            eyedropperPointerId = pointerId
                            mainHandler.removeCallbacks(longPressEyedropperRunnable)
                            mainHandler.postDelayed(longPressEyedropperRunnable, 420L)
                        }
                        return true
                    }
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mainHandler.removeCallbacks(longPressEyedropperRunnable)
                mainHandler.removeCallbacks(quickShapeRunnable)
                gestureMaxPointers = max(gestureMaxPointers, event.pointerCount)
                gestureDownCoords[pointerId] = event.x to event.y

                if (isDrawingStroke) {
                    val activeIdx = event.findPointerIndex(activeStylusPointerId)
                    val activeIsStylus = activeIdx >= 0 &&
                        (event.getToolType(activeIdx) == MotionEvent.TOOL_TYPE_STYLUS ||
                            event.getToolType(activeIdx) == MotionEvent.TOOL_TYPE_ERASER)
                    if (!activeIsStylus && (event.eventTime - gestureDownTimeMs) < 160L) {
                        abortCurrentStroke(doc)
                    }
                }
                if (isDraggingTool && (event.eventTime - gestureDownTimeMs) < 160L) {
                    isDraggingTool = false
                    lassoPoints.clear()
                }
                if (transformDragMode != 0 && (event.eventTime - gestureDownTimeMs) < 140L) {
                    transformDragMode = 0
                }
                if (cropDragHandle != 0 && (event.eventTime - gestureDownTimeMs) < 140L) {
                    cropDragHandle = 0
                }

                if (!isDrawingStroke && !isEyedropperActive && !isDraggingTool && transformDragMode == 0 && cropDragHandle == 0 && event.pointerCount == 2) {
                    beginTwoFingerNavigation(event)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!gestureMovedTooFar) {
                    val maxTapSlop = 28f * resources.displayMetrics.density
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        val start = gestureDownCoords[pid]
                        if (start != null && hypot(event.getX(i) - start.first, event.getY(i) - start.second) > maxTapSlop) {
                            gestureMovedTooFar = true
                            mainHandler.removeCallbacks(longPressEyedropperRunnable)
                            break
                        }
                    }
                }

                if (isEyedropperActive) {
                    val idx = event.findPointerIndex(eyedropperPointerId)
                    if (idx >= 0) updateEyedropper(event.getX(idx), event.getY(idx), doc)
                    return true
                }

                if (transformDragMode != 0) {
                    val idx = event.findPointerIndex(dragToolPointerId)
                    if (idx >= 0) {
                        val (cx, cy) = screenToCanvas(event.getX(idx), event.getY(idx))
                        updateTransformDrag(cx, cy)
                    }
                    return true
                }

                if (cropDragHandle != 0) {
                    val idx = event.findPointerIndex(dragToolPointerId)
                    if (idx >= 0) {
                        val (cx, cy) = screenToCanvas(event.getX(idx), event.getY(idx))
                        updateCropDrag(cx, cy, doc)
                    }
                    return true
                }

                if (isDraggingTool) {
                    val idx = event.findPointerIndex(dragToolPointerId)
                    if (idx >= 0) {
                        val (cx, cy) = screenToCanvas(event.getX(idx), event.getY(idx))
                        dragCurrX = cx
                        dragCurrY = cy
                        if (activeTool == DrawingTool.LASSO) {
                            val last = lassoPoints.lastOrNull()
                            if (last == null || hypot(cx - last.first, cy - last.second) > 4f) {
                                lassoPoints.add(cx to cy)
                            }
                        }
                        invalidate()
                    }
                    return true
                }

                if (isDrawingStroke) {
                    val idx = event.findPointerIndex(activeStylusPointerId)
                    if (idx >= 0) processStrokeMove(event, idx, doc)
                    return true
                }

                if (isNavigating && event.pointerCount >= 2) {
                    updateTwoFingerNavigation(event)
                    return true
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (isDrawingStroke && pointerId == activeStylusPointerId) finishStroke(doc)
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
                if (transformDragMode != 0) {
                    transformDragMode = 0
                    invalidate()
                    return true
                }
                if (cropDragHandle != 0) {
                    cropDragHandle = 0
                    invalidate()
                    return true
                }
                if (isDraggingTool) {
                    finishDragTool(doc)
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
                if (isDrawingStroke) abortCurrentStroke(doc)
                isDraggingTool = false
                transformDragMode = 0
                cropDragHandle = 0
                isNavigating = false
                isEyedropperActive = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishDragTool(doc: CanvasDocument) {
        isDraggingTool = false
        val rect = RectF(min(dragStartX, dragCurrX), min(dragStartY, dragCurrY), max(dragStartX, dragCurrX), max(dragStartY, dragCurrY))
        when (activeTool) {
            DrawingTool.MARQUEE_RECT -> {
                selectionManager.applyRect(rect, selectionCombineMode, doc.width, doc.height)
                ensureAntsTicker()
                onSelectionChanged?.invoke()
            }
            DrawingTool.MARQUEE_ELLIPSE -> {
                selectionManager.applyEllipse(rect, selectionCombineMode, doc.width, doc.height)
                ensureAntsTicker()
                onSelectionChanged?.invoke()
            }
            DrawingTool.LASSO -> {
                selectionManager.applyLasso(lassoPoints, selectionCombineMode, doc.width, doc.height)
                lassoPoints.clear()
                ensureAntsTicker()
                onSelectionChanged?.invoke()
            }
            DrawingTool.GRADIENT -> {
                if (hypot(dragCurrX - dragStartX, dragCurrY - dragStartY) > 6f) {
                    doc.drawGradient(
                        dragStartX, dragStartY, dragCurrX, dragCurrY,
                        activeColor, secondaryColor, gradientConfig, selectionManager.selectionPath
                    )
                    onDocumentMutated?.invoke()
                    onHudMessage?.invoke("${gradientConfig.kind.label} Gradient Applied")
                }
            }
            DrawingTool.SHAPE -> {
                if (hypot(dragCurrX - dragStartX, dragCurrY - dragStartY) > 4f) {
                    doc.drawShape(
                        dragStartX, dragStartY, dragCurrX, dragCurrY,
                        activeColor, secondaryColor, shapeConfig, selectionManager.selectionPath
                    )
                    onDocumentMutated?.invoke()
                    onHudMessage?.invoke("Drew ${shapeConfig.kind.label}")
                }
            }
            else -> Unit
        }
        invalidate()
    }

    // --- Transform Drag Math ---

    private fun startTransformDrag(cx: Float, cy: Float, pointerId: Int) {
        dragToolPointerId = pointerId
        val m = buildCurrentTransformMatrix()
        val corners = floatArrayOf(
            transformBaseRect.left, transformBaseRect.top,
            transformBaseRect.right, transformBaseRect.top,
            transformBaseRect.right, transformBaseRect.bottom,
            transformBaseRect.left, transformBaseRect.bottom,
            transformBaseRect.centerX(), transformBaseRect.top - 52f / getCurrentScale()
        )
        m.mapPoints(corners)
        val hitR = 38f / getCurrentScale()
        val center = floatArrayOf(transformBaseRect.centerX(), transformBaseRect.centerY())
        m.mapPoints(center)

        // Check rotation handle first
        if (hypot(cx - corners[8], cy - corners[9]) < hitR) {
            transformDragMode = 3
            transformStartAngle = atan2(cy - center[1], cx - center[0])
            transformStartRot = transformRotDeg
            return
        }
        // Check 4 corner scale handles
        for (k in 0 until 4) {
            if (hypot(cx - corners[k * 2], cy - corners[k * 2 + 1]) < hitR) {
                transformDragMode = 2
                transformStartDist = max(12f, hypot(cx - center[0], cy - center[1]))
                transformStartScale = transformScale
                return
            }
        }
        // Default: free move
        transformDragMode = 1
        transformPrevX = cx
        transformPrevY = cy
    }

    private fun updateTransformDrag(cx: Float, cy: Float) {
        val m = buildCurrentTransformMatrix()
        val center = floatArrayOf(transformBaseRect.centerX(), transformBaseRect.centerY())
        m.mapPoints(center)

        when (transformDragMode) {
            1 -> {
                transformTx += (cx - transformPrevX)
                transformTy += (cy - transformPrevY)
                transformPrevX = cx
                transformPrevY = cy
            }
            2 -> {
                val dist = max(8f, hypot(cx - center[0], cy - center[1]))
                transformScale = (transformStartScale * (dist / transformStartDist)).coerceIn(0.1f, 8f)
            }
            3 -> {
                val angle = atan2(cy - center[1], cx - center[0])
                var deg = transformStartRot + Math.toDegrees((angle - transformStartAngle).toDouble()).toFloat()
                // Snap gently near 0/90/180/-90
                for (snap in floatArrayOf(0f, 90f, 180f, -90f, -180f)) {
                    if (abs(deg - snap) < 3.5f) { deg = snap; break }
                }
                transformRotDeg = deg
            }
        }
        invalidate()
    }

    // --- Crop Drag Math ---

    private fun startCropDrag(cx: Float, cy: Float, pointerId: Int) {
        dragToolPointerId = pointerId
        cropPrevX = cx
        cropPrevY = cy
        val hitR = 44f / getCurrentScale()
        cropDragHandle = when {
            hypot(cx - cropRect.left, cy - cropRect.top) < hitR -> 1
            hypot(cx - cropRect.right, cy - cropRect.top) < hitR -> 2
            hypot(cx - cropRect.right, cy - cropRect.bottom) < hitR -> 3
            hypot(cx - cropRect.left, cy - cropRect.bottom) < hitR -> 4
            cropRect.contains(cx, cy) -> 5
            else -> 0
        }
    }

    private fun updateCropDrag(cx: Float, cy: Float, doc: CanvasDocument) {
        val minSize = 64f
        val dw = doc.width.toFloat()
        val dh = doc.height.toFloat()
        val x = cx.coerceIn(0f, dw)
        val y = cy.coerceIn(0f, dh)

        when (cropDragHandle) {
            1 -> {
                cropRect.left = min(x, cropRect.right - minSize)
                cropRect.top = min(y, cropRect.bottom - minSize)
                enforceCropAspect(anchorRight = true, anchorBottom = true, dw = dw, dh = dh)
            }
            2 -> {
                cropRect.right = max(x, cropRect.left + minSize)
                cropRect.top = min(y, cropRect.bottom - minSize)
                enforceCropAspect(anchorRight = false, anchorBottom = true, dw = dw, dh = dh)
            }
            3 -> {
                cropRect.right = max(x, cropRect.left + minSize)
                cropRect.bottom = max(y, cropRect.top + minSize)
                enforceCropAspect(anchorRight = false, anchorBottom = false, dw = dw, dh = dh)
            }
            4 -> {
                cropRect.left = min(x, cropRect.right - minSize)
                cropRect.bottom = max(y, cropRect.top + minSize)
                enforceCropAspect(anchorRight = true, anchorBottom = false, dw = dw, dh = dh)
            }
            5 -> {
                val dx = cx - cropPrevX
                val dy = cy - cropPrevY
                val w = cropRect.width()
                val h = cropRect.height()
                val nl = (cropRect.left + dx).coerceIn(0f, dw - w)
                val nt = (cropRect.top + dy).coerceIn(0f, dh - h)
                cropRect.set(nl, nt, nl + w, nt + h)
                cropPrevX = cx
                cropPrevY = cy
            }
        }
        invalidate()
    }

    private fun enforceCropAspect(anchorRight: Boolean, anchorBottom: Boolean, dw: Float, dh: Float) {
        val ratio = cropAspectRatio ?: return
        val w = cropRect.width()
        var h = w / ratio
        if (h > dh) {
            h = dh
            val nw = h * ratio
            if (anchorRight) cropRect.left = (cropRect.right - nw).coerceAtLeast(0f)
            else cropRect.right = (cropRect.left + nw).coerceAtMost(dw)
        }
        if (anchorBottom) {
            cropRect.top = (cropRect.bottom - h).coerceAtLeast(0f)
        } else {
            cropRect.bottom = (cropRect.top + h).coerceAtMost(dh)
        }
    }

    // --- 90Hz Brush Stroke Pipeline ---

    private fun startStroke(event: MotionEvent, pointerIndex: Int, pointerId: Int, toolType: Int, doc: CanvasDocument) {
        val layer = doc.activeLayer
        if (layer.state.locked) {
            onHudMessage?.invoke("Active layer is locked")
            return
        }
        if (!layer.state.visible) {
            onHudMessage?.invoke("Active layer is hidden")
            return
        }

        val stylusEraserOverride = toolType == MotionEvent.TOOL_TYPE_ERASER ||
            (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        effectiveStrokeTool = if (stylusEraserOverride) DrawingTool.ERASER else activeTool

        isDrawingStroke = true
        activeStylusPointerId = pointerId
        quickShapeSnapped = false
        rawStrokeSamples.clear()

        doc.beginStrokeUndoCapture()
        val sample = extractSample(event, pointerIndex, -1, toolType == MotionEvent.TOOL_TYPE_STYLUS)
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
            guideMode = guideMode,
            selectionClip = selectionManager.selectionPath
        )
        if (!dirty.isEmpty) doc.rebuildComposite(dirty)
        invalidate()
    }

    private fun processStrokeMove(event: MotionEvent, pointerIndex: Int, doc: CanvasDocument) {
        val layer = doc.activeLayer
        val toolType = event.getToolType(pointerIndex)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val cfg = brushConfig.copy(pressureCurve = preferences.pressureCurve)
        val clip = selectionManager.selectionPath

        if (quickShapeSnapped) {
            val latest = extractSample(event, pointerIndex, -1, isStylus)
            val first = rawStrokeSamples.firstOrNull() ?: return
            if (hypot(latest.x - lastStationaryCheckX, latest.y - lastStationaryCheckY) > 3f) {
                lastStationaryCheckX = latest.x
                lastStationaryCheckY = latest.y
                val avgP = rawStrokeSamples.map { it.pressure }.average().toFloat().coerceIn(0.25f, 1f)
                val updatedLine = DetectedShape.Line(first.x, first.y, latest.x, latest.y, avgP)
                doc.restoreStrokeBackupToActiveLayer(brushEngine.getCurrentStrokeDirtyRect())
                val newDirty = brushEngine.replayStroke(
                    QuickShapeDetector.generateSamples(updatedLine),
                    layer, doc.width, doc.height, effectiveStrokeTool, cfg, activeColor, guideMode, clip
                )
                doc.rebuildComposite(newDirty)
                invalidate()
            }
            return
        }

        val combinedDirty = Rect()
        val histSize = event.historySize
        for (h in 0 until histSize) {
            val sample = extractSample(event, pointerIndex, h, isStylus)
            rawStrokeSamples.add(sample)
            val seg = brushEngine.continueStroke(sample, layer, doc.width, doc.height, effectiveStrokeTool, cfg, activeColor, guideMode, clip)
            if (!seg.isEmpty) {
                if (combinedDirty.isEmpty) combinedDirty.set(seg) else combinedDirty.union(seg)
            }
        }
        val current = extractSample(event, pointerIndex, -1, isStylus)
        rawStrokeSamples.add(current)
        val seg = brushEngine.continueStroke(current, layer, doc.width, doc.height, effectiveStrokeTool, cfg, activeColor, guideMode, clip)
        if (!seg.isEmpty) {
            if (combinedDirty.isEmpty) combinedDirty.set(seg) else combinedDirty.union(seg)
        }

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
        doc.restoreStrokeBackupToActiveLayer(brushEngine.getCurrentStrokeDirtyRect())
        val newDirty = brushEngine.replayStroke(
            QuickShapeDetector.generateSamples(shape),
            doc.activeLayer, doc.width, doc.height, effectiveStrokeTool,
            brushConfig.copy(pressureCurve = preferences.pressureCurve),
            activeColor, guideMode, selectionManager.selectionPath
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
        val label = when (effectiveStrokeTool) {
            DrawingTool.ERASER -> "Eraser Stroke"
            DrawingTool.SMUDGE -> "Smudge Stroke"
            else -> brushConfig.preset.name
        }
        if (quickShapeSnapped) {
            doc.commitStrokeUndoCapture(Rect(0, 0, doc.width, doc.height), label = "QuickShape")
        } else {
            doc.commitStrokeUndoCapture(dirty, label = label)
        }
        rawStrokeSamples.clear()
        quickShapeSnapped = false
        onDocumentMutated?.invoke()
        invalidate()
    }

    private fun abortCurrentStroke(doc: CanvasDocument) {
        mainHandler.removeCallbacks(quickShapeRunnable)
        doc.restoreStrokeBackupToActiveLayer(brushEngine.endStroke())
        doc.cancelStrokeUndoCapture()
        isDrawingStroke = false
        activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
        rawStrokeSamples.clear()
        quickShapeSnapped = false
        invalidate()
    }

    private fun extractSample(event: MotionEvent, pointerIndex: Int, historicalIndex: Int, isStylus: Boolean): StrokeSample {
        val sx: Float; val sy: Float; val rawP: Float; val tilt: Float; val ori: Float; val timeMs: Long
        if (historicalIndex >= 0) {
            sx = event.getHistoricalX(pointerIndex, historicalIndex)
            sy = event.getHistoricalY(pointerIndex, historicalIndex)
            rawP = event.getHistoricalPressure(pointerIndex, historicalIndex)
            tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, historicalIndex)
            ori = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, historicalIndex)
            timeMs = event.getHistoricalEventTime(historicalIndex)
        } else {
            sx = event.getX(pointerIndex)
            sy = event.getY(pointerIndex)
            rawP = event.getPressure(pointerIndex)
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
            ori = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
            timeMs = event.eventTime
        }
        val (cx, cy) = screenToCanvas(sx, sy)
        val p = if (isStylus) rawP.coerceIn(0.02f, 1.0f) else if (rawP in 0.05f..0.99f) rawP else 0.72f
        return StrokeSample(cx, cy, p, if (isStylus) tilt else 0f, if (isStylus) ori else 0f, timeMs)
    }

    // --- Two-Finger Navigation ---

    private fun beginTwoFingerNavigation(event: MotionEvent) {
        isNavigating = true
        navPointerId0 = event.getPointerId(0)
        navPointerId1 = event.getPointerId(1)
        val x0 = event.getX(0); val y0 = event.getY(0)
        val x1 = event.getX(1); val y1 = event.getY(1)
        navPrevMidX = (x0 + x1) * 0.5f
        navPrevMidY = (y0 + y1) * 0.5f
        navPrevSpan = max(10f, hypot(x1 - x0, y1 - y0))
        navPrevAngle = atan2(y1 - y0, x1 - x0)
    }

    private fun updateTwoFingerNavigation(event: MotionEvent) {
        val i0 = event.findPointerIndex(navPointerId0)
        val i1 = event.findPointerIndex(navPointerId1)
        if (i0 < 0 || i1 < 0) return
        val x0 = event.getX(i0); val y0 = event.getY(i0)
        val x1 = event.getX(i1); val y1 = event.getY(i1)
        val midX = (x0 + x1) * 0.5f; val midY = (y0 + y1) * 0.5f
        val span = max(10f, hypot(x1 - x0, y1 - y0))
        val angle = atan2(y1 - y0, x1 - x0)

        val currentScale = getCurrentScale()
        val nextScale = (currentScale * (span / navPrevSpan)).coerceIn(0.12f, 24f)
        val scaleFactor = nextScale / currentScale

        var dAngleDeg = Math.toDegrees((angle - navPrevAngle).toDouble()).toFloat()
        if (dAngleDeg > 180f) dAngleDeg -= 360f
        if (dAngleDeg < -180f) dAngleDeg += 360f

        viewMatrix.postTranslate(midX - navPrevMidX, midY - navPrevMidY)
        viewMatrix.postScale(scaleFactor, scaleFactor, midX, midY)
        viewMatrix.postRotate(dAngleDeg, midX, midY)

        navPrevMidX = midX; navPrevMidY = midY
        navPrevSpan = span; navPrevAngle = angle
        invalidate()
    }

    private fun snapRotationIfClose() {
        val rot = getCurrentRotationDegrees()
        for (target in floatArrayOf(0f, 90f, 180f, -90f, -180f)) {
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

    // --- Rendering ---

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(workspaceBgColor)

        val doc = document ?: return
        if (!hasInitializedViewport && width > 0 && height > 0) fitToScreen()

        canvas.save()
        canvas.concat(viewMatrix)

        val w = doc.width.toFloat()
        val h = doc.height.toFloat()
        val invScale = 1f / getCurrentScale()
        val shadowOffset = 10f * invScale
        canvasBoundsRect.set(shadowOffset, shadowOffset, w + shadowOffset, h + shadowOffset)
        canvas.drawRect(canvasBoundsRect, canvasShadowPaint)

        if (!doc.backgroundVisible) {
            canvas.drawRect(0f, 0f, w, h, checkerPaint)
        }

        canvas.drawBitmap(doc.compositeBitmap, 0f, 0f, canvasBitmapPaint)

        // Live Transform floating preview & handles
        if (isTransformPending && transformFloatingBmp != null) {
            drawTransformOverlay(canvas, invScale)
        }

        // Crisp artboard frame
        canvasBorderPaint.strokeWidth = 1.5f * invScale
        canvas.drawRect(0f, 0f, w, h, canvasBorderPaint)

        // Drawing Guides & Symmetry Axes
        drawGuidesOverlay(canvas, w, h, invScale)

        // Live Drag Tool Preview (Marquee, Lasso, Shape, Gradient)
        if (isDraggingTool) {
            drawActiveDragPreview(canvas, invScale)
        }

        // Animated Marching Ants Selection
        selectionManager.selectionPath?.let { selPath ->
            drawMarchingAnts(canvas, selPath, invScale)
        }

        // Interactive Rule-of-Thirds Crop Overlay
        if (activeTool == DrawingTool.CROP) {
            drawCropOverlay(canvas, w, h, invScale)
        }

        canvas.restore()

        // Stylus Hover Cursor
        if (isHovering && preferences.showHoverCursor && !isDrawingStroke &&
            (activeTool == DrawingTool.BRUSH || activeTool == DrawingTool.ERASER || activeTool == DrawingTool.SMUDGE)
        ) {
            val radiusPx = (brushConfig.size * 0.5f * getCurrentScale()).coerceIn(3f, 400f)
            canvas.drawCircle(hoverScreenX, hoverScreenY, radiusPx, hoverCursorInnerPaint)
            canvas.drawCircle(hoverScreenX, hoverScreenY, radiusPx + 1f, hoverCursorOuterPaint)
        }

        if (isEyedropperActive) drawEyedropperLoupe(canvas)
    }

    private fun drawTransformOverlay(canvas: Canvas, invScale: Float) {
        val m = buildCurrentTransformMatrix()
        transformFloatingBmp?.let { bmp ->
            canvas.drawBitmap(bmp, m, canvasBitmapPaint)
        }
        val pts = floatArrayOf(
            transformBaseRect.left, transformBaseRect.top,
            transformBaseRect.right, transformBaseRect.top,
            transformBaseRect.right, transformBaseRect.bottom,
            transformBaseRect.left, transformBaseRect.bottom,
            transformBaseRect.centerX(), transformBaseRect.top,
            transformBaseRect.centerX(), transformBaseRect.top - 52f * invScale
        )
        m.mapPoints(pts)

        handleStrokePaint.strokeWidth = 2.2f * invScale
        canvas.drawLine(pts[0], pts[1], pts[2], pts[3], handleStrokePaint)
        canvas.drawLine(pts[2], pts[3], pts[4], pts[5], handleStrokePaint)
        canvas.drawLine(pts[4], pts[5], pts[6], pts[7], handleStrokePaint)
        canvas.drawLine(pts[6], pts[7], pts[0], pts[1], handleStrokePaint)
        // Rotation stem + knob
        canvas.drawLine(pts[8], pts[9], pts[10], pts[11], handleStrokePaint)

        val r = 10f * invScale
        for (k in 0 until 4) {
            canvas.drawCircle(pts[k * 2], pts[k * 2 + 1], r, handleFillPaint)
            canvas.drawCircle(pts[k * 2], pts[k * 2 + 1], r, handleStrokePaint)
        }
        canvas.drawCircle(pts[10], pts[11], r * 1.15f, handleFillPaint)
        canvas.drawCircle(pts[10], pts[11], r * 1.15f, handleStrokePaint)
    }

    private fun drawActiveDragPreview(canvas: Canvas, invScale: Float) {
        val rect = RectF(min(dragStartX, dragCurrX), min(dragStartY, dragCurrY), max(dragStartX, dragCurrX), max(dragStartY, dragCurrY))
        when (activeTool) {
            DrawingTool.MARQUEE_RECT -> {
                previewPath.reset()
                previewPath.addRect(rect, Path.Direction.CW)
                drawMarchingAnts(canvas, previewPath, invScale)
            }
            DrawingTool.MARQUEE_ELLIPSE -> {
                previewPath.reset()
                previewPath.addOval(rect, Path.Direction.CW)
                drawMarchingAnts(canvas, previewPath, invScale)
            }
            DrawingTool.LASSO -> {
                if (lassoPoints.size >= 2) {
                    previewPath.reset()
                    previewPath.moveTo(lassoPoints[0].first, lassoPoints[0].second)
                    for (i in 1 until lassoPoints.size) previewPath.lineTo(lassoPoints[i].first, lassoPoints[i].second)
                    drawMarchingAnts(canvas, previewPath, invScale)
                }
            }
            DrawingTool.GRADIENT -> {
                handleStrokePaint.strokeWidth = 2.5f * invScale
                canvas.drawLine(dragStartX, dragStartY, dragCurrX, dragCurrY, handleStrokePaint)
                val r = 10f * invScale
                loupeFillPaint.color = activeColor
                canvas.drawCircle(dragStartX, dragStartY, r, loupeFillPaint)
                canvas.drawCircle(dragStartX, dragStartY, r, handleStrokePaint)
                loupeFillPaint.color = if (gradientConfig.toTransparent) Color.TRANSPARENT else secondaryColor
                canvas.drawCircle(dragCurrX, dragCurrY, r, loupeFillPaint)
                canvas.drawCircle(dragCurrX, dragCurrY, r, handleStrokePaint)
            }
            DrawingTool.SHAPE -> {
                val pFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = activeColor
                    alpha = 180
                    style = Paint.Style.FILL
                }
                val pStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (shapeConfig.kind == ShapeKind.LINE || shapeConfig.kind == ShapeKind.ARROW) activeColor else secondaryColor
                    style = Paint.Style.STROKE
                    strokeWidth = shapeConfig.strokeWidth
                    strokeCap = Paint.Cap.ROUND
                }
                when (shapeConfig.kind) {
                    ShapeKind.RECTANGLE -> {
                        if (shapeConfig.fillEnabled) canvas.drawRect(rect, pFill)
                        if (shapeConfig.strokeEnabled) canvas.drawRect(rect, pStroke)
                    }
                    ShapeKind.ROUNDED_RECT -> {
                        val cr = shapeConfig.cornerRadius.coerceAtMost(min(rect.width(), rect.height()) * 0.5f)
                        if (shapeConfig.fillEnabled) canvas.drawRoundRect(rect, cr, cr, pFill)
                        if (shapeConfig.strokeEnabled) canvas.drawRoundRect(rect, cr, cr, pStroke)
                    }
                    ShapeKind.ELLIPSE -> {
                        if (shapeConfig.fillEnabled) canvas.drawOval(rect, pFill)
                        if (shapeConfig.strokeEnabled) canvas.drawOval(rect, pStroke)
                    }
                    ShapeKind.LINE, ShapeKind.ARROW -> {
                        canvas.drawLine(dragStartX, dragStartY, dragCurrX, dragCurrY, pStroke)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun drawMarchingAnts(canvas: Canvas, path: Path, invScale: Float) {
        val dash = 8f * invScale
        antsDarkPaint.strokeWidth = 2.0f * invScale
        antsDarkPaint.pathEffect = null
        canvas.drawPath(path, antsDarkPaint)

        antsLightPaint.strokeWidth = 2.0f * invScale
        antsLightPaint.pathEffect = DashPathEffect(floatArrayOf(dash, dash), antsPhase * invScale)
        canvas.drawPath(path, antsLightPaint)
    }

    private fun drawCropOverlay(canvas: Canvas, w: Float, h: Float, invScale: Float) {
        // Dim outside crop area
        canvas.drawRect(0f, 0f, w, cropRect.top, cropDimPaint)
        canvas.drawRect(0f, cropRect.bottom, w, h, cropDimPaint)
        canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, cropDimPaint)
        canvas.drawRect(cropRect.right, cropRect.top, w, cropRect.bottom, cropDimPaint)

        // Rule of thirds grid inside crop rect
        gridLinePaint.color = 0x88FFFFFF.toInt()
        gridLinePaint.strokeWidth = 1.2f * invScale
        val thirdW = cropRect.width() / 3f
        val thirdH = cropRect.height() / 3f
        canvas.drawLine(cropRect.left + thirdW, cropRect.top, cropRect.left + thirdW, cropRect.bottom, gridLinePaint)
        canvas.drawLine(cropRect.left + thirdW * 2f, cropRect.top, cropRect.left + thirdW * 2f, cropRect.bottom, gridLinePaint)
        canvas.drawLine(cropRect.left, cropRect.top + thirdH, cropRect.right, cropRect.top + thirdH, gridLinePaint)
        canvas.drawLine(cropRect.left, cropRect.top + thirdH * 2f, cropRect.right, cropRect.top + thirdH * 2f, gridLinePaint)

        // Crisp crop border & corner handles
        handleStrokePaint.strokeWidth = 2.5f * invScale
        canvas.drawRect(cropRect, handleStrokePaint)
        val r = 12f * invScale
        val corners = listOf(
            cropRect.left to cropRect.top,
            cropRect.right to cropRect.top,
            cropRect.right to cropRect.bottom,
            cropRect.left to cropRect.bottom
        )
        for ((hx, hy) in corners) {
            canvas.drawCircle(hx, hy, r, handleFillPaint)
            canvas.drawCircle(hx, hy, r, handleStrokePaint)
        }
    }

    private fun drawGuidesOverlay(canvas: Canvas, w: Float, h: Float, invScale: Float) {
        if (guideMode == DrawingGuideMode.NONE) return
        val alphaInt = (preferences.guideOpacity.coerceIn(0.1f, 0.9f) * 255f).toInt()
        when (guideMode) {
            DrawingGuideMode.GRID_2D -> {
                gridLinePaint.color = 0xFF94A3B8.toInt()
                gridLinePaint.alpha = alphaInt
                gridLinePaint.strokeWidth = 1.2f * invScale
                val step = preferences.gridSpacingPx.coerceIn(32, 512).toFloat()
                var x = step; while (x < w) { canvas.drawLine(x, 0f, x, h, gridLinePaint); x += step }
                var y = step; while (y < h) { canvas.drawLine(0f, y, w, y, gridLinePaint); y += step }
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
                val cx = w * 0.5f; val cy = h * 0.5f; val len = hypot(w, h)
                for (k in 0 until 4) {
                    val ang = (PI * k / 4.0).toFloat()
                    canvas.drawLine(cx - cos(ang) * len, cy - sin(ang) * len, cx + cos(ang) * len, cy + sin(ang) * len, guideLinePaint)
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

        loupeStrokePaint.color = 0x99000000.toInt()
        loupeStrokePaint.strokeWidth = 14f * density
        canvas.drawCircle(cx, cy, radius, loupeStrokePaint)

        val ringRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        loupeStrokePaint.strokeWidth = 10f * density
        loupeStrokePaint.color = eyedropperSampledColor
        canvas.drawArc(ringRect, 180f, 180f, false, loupeStrokePaint)
        loupeStrokePaint.color = eyedropperOldColor
        canvas.drawArc(ringRect, 0f, 180f, false, loupeStrokePaint)

        loupeStrokePaint.color = Color.WHITE
        loupeStrokePaint.strokeWidth = 1.8f * density
        canvas.drawCircle(cx, cy, radius + 5f * density, loupeStrokePaint)

        loupeFillPaint.color = Color.WHITE
        canvas.drawCircle(eyedropperScreenX, eyedropperScreenY, 4f * density, loupeFillPaint)
        loupeStrokePaint.color = Color.BLACK
        loupeStrokePaint.strokeWidth = 1.5f * density
        canvas.drawCircle(eyedropperScreenX, eyedropperScreenY, 4f * density, loupeStrokePaint)
    }

    private fun computeContentBounds(bmp: Bitmap): RectF? {
        val w = bmp.width
        val h = bmp.height
        val step = max(1, min(w, h) / 256)
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        var y = 0
        while (y < h) {
            val row = y * w
            var x = 0
            while (x < w) {
                if (((pixels[row + x] ushr 24) and 0xFF) > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += step
            }
            y += step
        }
        return if (maxX > minX && maxY > minY) {
            RectF(
                max(0, minX - step).toFloat(),
                max(0, minY - step).toFloat(),
                min(w, maxX + step).toFloat(),
                min(h, maxY + step).toFloat()
            )
        } else null
    }

    private fun createCheckerboardPaint(): Paint {
        val tile = 32
        val bmp = Bitmap.createBitmap(tile * 2, tile * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p1 = Paint().apply { color = 0xFF2B2B32.toInt() }
        val p2 = Paint().apply { color = 0xFF3A3A44.toInt() }
        c.drawRect(0f, 0f, tile.toFloat(), tile.toFloat(), p1)
        c.drawRect(tile.toFloat(), tile.toFloat(), tile * 2f, tile * 2f, p1)
        c.drawRect(tile.toFloat(), 0f, tile * 2f, tile.toFloat(), p2)
        c.drawRect(0f, tile.toFloat(), tile.toFloat(), tile * 2f, p2)
        return Paint().apply { shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }
}
