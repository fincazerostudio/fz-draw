package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.fincazerostudio.fzdraw.model.GradientKind
import com.fincazerostudio.fzdraw.model.GradientToolConfig
import com.fincazerostudio.fzdraw.model.LayerState
import com.fincazerostudio.fzdraw.model.LayerStyle
import com.fincazerostudio.fzdraw.model.ShapeKind
import com.fincazerostudio.fzdraw.model.ShapeToolConfig
import com.fincazerostudio.fzdraw.model.TextFontStyle
import com.fincazerostudio.fzdraw.model.TextToolConfig
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class DrawingLayer(
    var state: LayerState,
    var bitmap: Bitmap,
    var maskBitmap: Bitmap? = null
) {
    var canvas: Canvas = Canvas(bitmap)
    var maskCanvas: Canvas? = maskBitmap?.let { Canvas(it) }

    val isEditingMaskActive: Boolean
        get() = state.hasMask && state.editingMask && maskBitmap != null

    fun replaceBitmap(newBitmap: Bitmap) {
        val old = bitmap
        bitmap = newBitmap
        canvas = Canvas(bitmap)
        if (!old.isRecycled && old !== newBitmap) {
            old.recycle()
        }
    }

    fun replaceMaskBitmap(newMask: Bitmap?) {
        val old = maskBitmap
        maskBitmap = newMask
        maskCanvas = newMask?.let { Canvas(it) }
        if (old != null && !old.isRecycled && old !== newMask) {
            old.recycle()
        }
    }

    fun copyBitmap(): Bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
    fun copyMaskBitmap(): Bitmap? = maskBitmap?.copy(Bitmap.Config.ARGB_8888, true)

    fun recycle() {
        if (!bitmap.isRecycled) bitmap.recycle()
        maskBitmap?.let { if (!it.isRecycled) it.recycle() }
        maskBitmap = null
        maskCanvas = null
    }
}

sealed class HistoryAction(val label: String) {
    class PixelPatch(
        label: String,
        val layerId: String,
        val isMask: Boolean,
        val rect: Rect,
        val beforePatch: Bitmap,
        val afterPatch: Bitmap
    ) : HistoryAction(label)

    class LayerAdded(
        label: String,
        val index: Int,
        val state: LayerState,
        val snapshot: Bitmap,
        val maskSnapshot: Bitmap?
    ) : HistoryAction(label)

    class LayerRemoved(
        label: String,
        val index: Int,
        val state: LayerState,
        val snapshot: Bitmap,
        val maskSnapshot: Bitmap?,
        val prevActiveIndex: Int
    ) : HistoryAction(label)

    class LayerReordered(
        val fromIndex: Int,
        val toIndex: Int
    ) : HistoryAction("Reorder Layer")

    class LayerMergedDown(
        val topIndex: Int,
        val topState: LayerState,
        val topSnapshot: Bitmap,
        val topMaskSnapshot: Bitmap?,
        val bottomState: LayerState,
        val bottomBefore: Bitmap,
        val bottomAfter: Bitmap
    ) : HistoryAction("Merge Down")

    class MaskReplaced(
        label: String,
        val layerId: String,
        val hadMaskBefore: Boolean,
        val beforeMask: Bitmap?,
        val hadMaskAfter: Boolean,
        val afterMask: Bitmap?
    ) : HistoryAction(label)

    class CanvasFlipped(val horizontal: Boolean) :
        HistoryAction(if (horizontal) "Flip Horizontal" else "Flip Vertical")

    class BackgroundChanged(
        val oldColor: Int,
        val newColor: Int,
        val oldVisible: Boolean,
        val newVisible: Boolean
    ) : HistoryAction("Background")

    fun recycle() {
        when (this) {
            is PixelPatch -> {
                if (!beforePatch.isRecycled) beforePatch.recycle()
                if (!afterPatch.isRecycled) afterPatch.recycle()
            }
            is LayerAdded -> {
                if (!snapshot.isRecycled) snapshot.recycle()
                maskSnapshot?.let { if (!it.isRecycled) it.recycle() }
            }
            is LayerRemoved -> {
                if (!snapshot.isRecycled) snapshot.recycle()
                maskSnapshot?.let { if (!it.isRecycled) it.recycle() }
            }
            is LayerMergedDown -> {
                if (!topSnapshot.isRecycled) topSnapshot.recycle()
                topMaskSnapshot?.let { if (!it.isRecycled) it.recycle() }
                if (!bottomBefore.isRecycled) bottomBefore.recycle()
                if (!bottomAfter.isRecycled) bottomAfter.recycle()
            }
            is MaskReplaced -> {
                beforeMask?.let { if (!it.isRecycled) it.recycle() }
                afterMask?.let { if (!it.isRecycled) it.recycle() }
            }
            is LayerReordered, is CanvasFlipped, is BackgroundChanged -> Unit
        }
    }
}

/**
 * Full Photoshop/PhotoCraft-grade layered document engine:
 * - Offscreen ARGB_8888 layer stack with 16 blend modes, Clipping Masks, Alpha Lock
 * - Non-destructive Layer Masks (grayscale alpha masks editable with any brush/eraser)
 * - Live non-destructive Layer Styles (fx: Drop Shadow, Outer Glow, Stroke)
 * - Selection-aware Gradient, Shape, Type, Transform, Flood Fill, Clear, Copy-to-Layer
 * - Dirty-rect patch-based Undo/Redo stack with History Panel labels
 */
class CanvasDocument(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "Untitled Artwork",
    val width: Int,
    val height: Int,
    var backgroundColor: Int = Color.WHITE,
    var backgroundVisible: Boolean = true,
    initialLayers: List<DrawingLayer>? = null
) {
    val layers: MutableList<DrawingLayer> = mutableListOf()
    var activeLayerIndex: Int = 0
        private set

    val compositeBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val compositeCanvas: Canvas = Canvas(compositeBitmap)

    // Snapshot bitmap used by History Brush (Y) to paint back earlier pixels
    var historySnapshotBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private set

    private var strokeBackupBitmap: Bitmap? = null
    private var strokeBackupLayerId: String? = null
    private var strokeBackupIsMask: Boolean = false

    // Live non-destructive adjustment preview override for active layer
    private var previewOverrideLayerId: String? = null
    private var previewOverrideBitmap: Bitmap? = null

    private val undoStack = ArrayDeque<HistoryAction>()
    private val redoStack = ArrayDeque<HistoryAction>()
    private val maxHistorySteps = 50

    private val layerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val maskPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val replacePaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }

    init {
        if (initialLayers != null && initialLayers.isNotEmpty()) {
            layers.addAll(initialLayers)
            activeLayerIndex = layers.lastIndex
        } else {
            val baseBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            layers.add(DrawingLayer(LayerState(name = "Layer 1"), baseBmp))
            activeLayerIndex = 0
        }
        rebuildComposite()
        captureHistorySnapshot()
    }

    fun captureHistorySnapshot() {
        if (historySnapshotBitmap.isRecycled || historySnapshotBitmap.width != width || historySnapshotBitmap.height != height) {
            historySnapshotBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        Canvas(historySnapshotBitmap).drawBitmap(activeLayer.bitmap, 0f, 0f, replacePaint)
    }

    val activeLayer: DrawingLayer
        get() = layers[activeLayerIndex.coerceIn(0, layers.lastIndex)]

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun getHistoryTimeline(): Pair<List<String>, List<String>> =
        undoStack.map { it.label } to redoStack.map { it.label }.reversed()

    fun setActiveLayer(index: Int) {
        if (index in layers.indices) {
            activeLayerIndex = index
        }
    }

    fun findLayerById(id: String): DrawingLayer? = layers.firstOrNull { it.state.id == id }

    // --- Live Adjustment Preview ---

    fun setLayerPreviewBitmap(layerId: String?, previewBmp: Bitmap?) {
        val prev = previewOverrideBitmap
        previewOverrideLayerId = layerId
        previewOverrideBitmap = previewBmp
        if (prev != null && !prev.isRecycled && prev !== previewBmp) {
            prev.recycle()
        }
        rebuildComposite()
    }

    fun commitActiveLayerReplacement(newBitmap: Bitmap, historyLabel: String) {
        val layer = activeLayer
        setLayerPreviewBitmap(null, null)
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()
        layer.replaceBitmap(newBitmap)
        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch(historyLabel, layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    // --- Stroke Undo Capture (supports both Layer Pixels & Layer Mask!) ---

    fun beginStrokeUndoCapture() {
        val layer = activeLayer
        val isMask = layer.isEditingMaskActive && layer.maskBitmap != null
        val srcBmp = if (isMask) layer.maskBitmap!! else layer.bitmap
        val backup = strokeBackupBitmap
        if (backup == null || backup.isRecycled || backup.width != width || backup.height != height) {
            strokeBackupBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        Canvas(strokeBackupBitmap!!).drawBitmap(srcBmp, 0f, 0f, replacePaint)
        strokeBackupLayerId = layer.state.id
        strokeBackupIsMask = isMask
    }

    fun restoreStrokeBackupToActiveLayer(dirtyRect: Rect? = null) {
        val backup = strokeBackupBitmap ?: return
        val layer = activeLayer
        if (layer.state.id != strokeBackupLayerId) return
        val targetCanvas = if (strokeBackupIsMask) layer.maskCanvas ?: return else layer.canvas
        if (dirtyRect != null) {
            val clamped = clampRect(dirtyRect)
            if (!clamped.isEmpty) {
                targetCanvas.drawBitmap(backup, clamped, clamped, replacePaint)
                rebuildComposite(clamped)
                return
            }
        }
        targetCanvas.drawBitmap(backup, 0f, 0f, replacePaint)
        rebuildComposite()
    }

    fun commitStrokeUndoCapture(dirtyRect: Rect?, label: String = "Brush Stroke") {
        val backup = strokeBackupBitmap ?: return
        val layerId = strokeBackupLayerId ?: return
        val isMask = strokeBackupIsMask
        strokeBackupLayerId = null
        val layer = findLayerById(layerId) ?: return
        if (dirtyRect == null || dirtyRect.isEmpty) return

        val clamped = clampRect(dirtyRect)
        if (clamped.isEmpty) return

        val targetBmp = if (isMask) layer.maskBitmap ?: return else layer.bitmap
        val beforePatch = Bitmap.createBitmap(backup, clamped.left, clamped.top, clamped.width(), clamped.height())
        val afterPatch = Bitmap.createBitmap(targetBmp, clamped.left, clamped.top, clamped.width(), clamped.height())
        pushHistory(
            HistoryAction.PixelPatch(
                label = if (isMask) "Mask Stroke" else label,
                layerId = layerId,
                isMask = isMask,
                rect = clamped,
                beforePatch = beforePatch,
                afterPatch = afterPatch
            )
        )
    }

    fun cancelStrokeUndoCapture() {
        strokeBackupLayerId = null
    }

    // --- Layer Stack Operations ---

    fun addLayer(aboveIndex: Int = activeLayerIndex, name: String? = null): DrawingLayer {
        val insertIdx = (aboveIndex + 1).coerceIn(0, layers.size)
        val layerName = name ?: "Layer ${layers.size + 1}"
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val newLayer = DrawingLayer(LayerState(name = layerName), bmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded("New Layer", insertIdx, newLayer.state, newLayer.copyBitmap(), null)
        )
        rebuildComposite()
        return newLayer
    }

    fun placeBitmapAsNewLayer(photo: Bitmap, name: String = "Imported Image"): DrawingLayer {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val scale = min(width.toFloat() / photo.width.coerceAtLeast(1), height.toFloat() / photo.height.coerceAtLeast(1))
        val drawW = photo.width * scale
        val drawH = photo.height * scale
        val left = (width - drawW) * 0.5f
        val top = (height - drawH) * 0.5f
        val dst = RectF(left, top, left + drawW, top + drawH)
        c.drawBitmap(photo, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

        val insertIdx = (activeLayerIndex + 1).coerceIn(0, layers.size)
        val newLayer = DrawingLayer(LayerState(name = name), bmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded("Place Image", insertIdx, newLayer.state, newLayer.copyBitmap(), null)
        )
        rebuildComposite()
        return newLayer
    }

    fun duplicateSelectionToNewLayer(selectionPath: Path?): DrawingLayer? {
        val src = activeLayer
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (selectionPath != null && !selectionPath.isEmpty) {
            c.save()
            c.clipPath(selectionPath)
            c.drawBitmap(src.bitmap, 0f, 0f, null)
            c.restore()
        } else {
            c.drawBitmap(src.bitmap, 0f, 0f, null)
        }
        val insertIdx = (activeLayerIndex + 1).coerceIn(0, layers.size)
        val newState = LayerState(name = "${src.state.name} Copy")
        val newLayer = DrawingLayer(newState, bmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded("Layer via Copy", insertIdx, newState, newLayer.copyBitmap(), null)
        )
        rebuildComposite()
        return newLayer
    }

    fun duplicateLayer(index: Int = activeLayerIndex): DrawingLayer? {
        if (index !in layers.indices) return null
        val src = layers[index]
        val insertIdx = index + 1
        val newState = src.state.copy(
            id = UUID.randomUUID().toString(),
            name = "${src.state.name} Copy",
            clippingMask = false,
            editingMask = false
        )
        val copyBmp = src.copyBitmap()
        val copyMask = src.copyMaskBitmap()
        val newLayer = DrawingLayer(newState, copyBmp, copyMask)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded(
                "Duplicate Layer",
                insertIdx,
                newState,
                newLayer.copyBitmap(),
                newLayer.copyMaskBitmap()
            )
        )
        rebuildComposite()
        return newLayer
    }

    fun deleteLayer(index: Int = activeLayerIndex): Boolean {
        if (layers.size <= 1 || index !in layers.indices) return false
        val prevActive = activeLayerIndex
        val removed = layers.removeAt(index)
        activeLayerIndex = activeLayerIndex.coerceIn(0, layers.lastIndex)
        pushHistory(
            HistoryAction.LayerRemoved(
                "Delete Layer",
                index,
                removed.state,
                removed.copyBitmap(),
                removed.copyMaskBitmap(),
                prevActive
            )
        )
        removed.recycle()
        rebuildComposite()
        return true
    }

    fun moveLayer(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in layers.indices || toIndex !in layers.indices || fromIndex == toIndex) return false
        val moved = layers.removeAt(fromIndex)
        layers.add(toIndex, moved)
        if (activeLayerIndex == fromIndex) {
            activeLayerIndex = toIndex
        } else if (fromIndex < activeLayerIndex && toIndex >= activeLayerIndex) {
            activeLayerIndex -= 1
        } else if (fromIndex > activeLayerIndex && toIndex <= activeLayerIndex) {
            activeLayerIndex += 1
        }
        pushHistory(HistoryAction.LayerReordered(fromIndex, toIndex))
        rebuildComposite()
        return true
    }

    fun mergeLayerDown(index: Int = activeLayerIndex): Boolean {
        if (index <= 0 || index !in layers.indices) return false
        val top = layers[index]
        val bottom = layers[index - 1]
        val bottomBefore = bottom.copyBitmap()
        val topSnapshot = top.copyBitmap()
        val topMaskSnapshot = top.copyMaskBitmap()

        if (top.state.visible && top.state.opacity > 0f) {
            val renderedTop = renderLayerWithMaskAndEffects(top)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (top.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
                blendMode = top.state.blendMode.androidBlendMode
            }
            if (top.state.clippingMask) {
                val temp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val tc = Canvas(temp)
                tc.drawBitmap(bottom.bitmap, 0f, 0f, null)
                tc.drawBitmap(renderedTop, 0f, 0f, paint)
                tc.drawBitmap(bottom.bitmap, 0f, 0f, maskPaint)
                bottom.canvas.drawBitmap(temp, 0f, 0f, replacePaint)
                temp.recycle()
            } else {
                bottom.canvas.drawBitmap(renderedTop, 0f, 0f, paint)
            }
            if (renderedTop !== top.bitmap) renderedTop.recycle()
        }

        val bottomAfter = bottom.copyBitmap()
        layers.removeAt(index)
        top.recycle()
        activeLayerIndex = (index - 1).coerceIn(0, layers.lastIndex)

        pushHistory(
            HistoryAction.LayerMergedDown(
                topIndex = index,
                topState = top.state,
                topSnapshot = topSnapshot,
                topMaskSnapshot = topMaskSnapshot,
                bottomState = bottom.state,
                bottomBefore = bottomBefore,
                bottomAfter = bottomAfter
            )
        )
        rebuildComposite()
        return true
    }

    // --- Non-Destructive Layer Masks ---

    fun addLayerMask(index: Int = activeLayerIndex, selectionPath: Path? = null) {
        if (index !in layers.indices) return
        val layer = layers[index]
        val hadBefore = layer.state.hasMask
        val beforeMask = layer.copyMaskBitmap()

        val newMask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val mc = Canvas(newMask)
        if (selectionPath != null && !selectionPath.isEmpty) {
            // Reveal only inside active selection! (Exact Photoshop behavior!)
            mc.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            mc.drawPath(selectionPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        } else {
            mc.drawColor(Color.WHITE, PorterDuff.Mode.SRC)
        }

        layer.replaceMaskBitmap(newMask)
        layer.state = layer.state.copy(hasMask = true, maskEnabled = true, editingMask = true)

        pushHistory(
            HistoryAction.MaskReplaced(
                label = "Add Layer Mask",
                layerId = layer.state.id,
                hadMaskBefore = hadBefore,
                beforeMask = beforeMask,
                hadMaskAfter = true,
                afterMask = layer.copyMaskBitmap()
            )
        )
        rebuildComposite()
    }

    fun invertLayerMask(index: Int = activeLayerIndex) {
        if (index !in layers.indices) return
        val layer = layers[index]
        val mask = layer.maskBitmap ?: return
        val beforeMask = layer.copyMaskBitmap()

        val pixels = IntArray(width * height)
        mask.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val invA = 255 - Color.alpha(pixels[i])
            pixels[i] = (invA shl 24) or 0x00FFFFFF
        }
        val inverted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        inverted.setPixels(pixels, 0, width, 0, 0, width, height)
        layer.replaceMaskBitmap(inverted)

        pushHistory(
            HistoryAction.MaskReplaced(
                label = "Invert Layer Mask",
                layerId = layer.state.id,
                hadMaskBefore = true,
                beforeMask = beforeMask,
                hadMaskAfter = true,
                afterMask = layer.copyMaskBitmap()
            )
        )
        rebuildComposite()
    }

    fun deleteLayerMask(index: Int = activeLayerIndex) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (!layer.state.hasMask) return
        val beforeMask = layer.copyMaskBitmap()
        layer.replaceMaskBitmap(null)
        layer.state = layer.state.copy(hasMask = false, editingMask = false)
        pushHistory(
            HistoryAction.MaskReplaced(
                label = "Delete Layer Mask",
                layerId = layer.state.id,
                hadMaskBefore = true,
                beforeMask = beforeMask,
                hadMaskAfter = false,
                afterMask = null
            )
        )
        rebuildComposite()
    }

    // --- Selection-Aware Pixel Operations, Gradients, Shapes, Text & Transform ---

    fun clearLayer(index: Int = activeLayerIndex, selectionPath: Path? = null) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (layer.state.locked) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()
        if (selectionPath != null && !selectionPath.isEmpty) {
            val sc = layer.canvas.save()
            layer.canvas.clipPath(selectionPath)
            layer.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            layer.canvas.restoreToCount(sc)
        } else {
            layer.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }
        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Clear", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun fillLayer(color: Int, index: Int = activeLayerIndex, selectionPath: Path? = null) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (layer.state.locked) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()
        val sc = layer.canvas.save()
        if (selectionPath != null && !selectionPath.isEmpty) {
            layer.canvas.clipPath(selectionPath)
        }
        if (layer.state.alphaLock) {
            val paint = Paint().apply {
                this.color = color
                blendMode = BlendMode.SRC_ATOP
            }
            layer.canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            layer.canvas.drawColor(color, PorterDuff.Mode.SRC)
        }
        layer.canvas.restoreToCount(sc)
        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Fill", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun drawGradient(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        fgColor: Int,
        bgColor: Int,
        config: GradientToolConfig,
        selectionPath: Path?
    ) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()

        val c1 = fgColor or 0xFF000000.toInt()
        val c2 = if (config.toTransparent) (fgColor and 0x00FFFFFF) else (bgColor or 0xFF000000.toInt())
        val dist = hypot(endX - startX, endY - startY).coerceAtLeast(4f)

        val shader = when (config.kind) {
            GradientKind.LINEAR -> LinearGradient(startX, startY, endX, endY, c1, c2, Shader.TileMode.CLAMP)
            GradientKind.RADIAL -> RadialGradient(startX, startY, dist, c1, c2, Shader.TileMode.CLAMP)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }
        val sc = layer.canvas.save()
        if (selectionPath != null && !selectionPath.isEmpty) {
            layer.canvas.clipPath(selectionPath)
        }
        layer.canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        layer.canvas.restoreToCount(sc)

        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("${config.kind.label} Gradient", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun drawShape(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        fillColor: Int,
        strokeColor: Int,
        config: ShapeToolConfig,
        selectionPath: Path?
    ) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()

        val rect = RectF(min(startX, endX), min(startY, endY), max(startX, endX), max(startY, endY))
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor or 0xFF000000.toInt()
            style = Paint.Style.FILL
            blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor or 0xFF000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = config.strokeWidth.coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }

        val sc = layer.canvas.save()
        if (selectionPath != null && !selectionPath.isEmpty) {
            layer.canvas.clipPath(selectionPath)
        }

        when (config.kind) {
            ShapeKind.RECTANGLE -> {
                if (config.fillEnabled) layer.canvas.drawRect(rect, fillPaint)
                if (config.strokeEnabled) layer.canvas.drawRect(rect, strokePaint)
            }
            ShapeKind.ROUNDED_RECT -> {
                val r = config.cornerRadius.coerceAtMost(min(rect.width(), rect.height()) * 0.5f)
                if (config.fillEnabled) layer.canvas.drawRoundRect(rect, r, r, fillPaint)
                if (config.strokeEnabled) layer.canvas.drawRoundRect(rect, r, r, strokePaint)
            }
            ShapeKind.ELLIPSE -> {
                if (config.fillEnabled) layer.canvas.drawOval(rect, fillPaint)
                if (config.strokeEnabled) layer.canvas.drawOval(rect, strokePaint)
            }
            ShapeKind.TRIANGLE, ShapeKind.POLYGON, ShapeKind.STAR -> {
                val shapePath = buildShapePath(rect, config)
                if (config.fillEnabled) layer.canvas.drawPath(shapePath, fillPaint)
                if (config.strokeEnabled) layer.canvas.drawPath(shapePath, strokePaint)
            }
            ShapeKind.LINE -> {
                strokePaint.color = fillColor or 0xFF000000.toInt()
                layer.canvas.drawLine(startX, startY, endX, endY, strokePaint)
            }
            ShapeKind.ARROW -> {
                strokePaint.color = fillColor or 0xFF000000.toInt()
                layer.canvas.drawLine(startX, startY, endX, endY, strokePaint)
                val angle = atan2((endY - startY).toDouble(), (endX - startX).toDouble())
                val headLen = max(24f, config.strokeWidth * 4.2f)
                val spread = Math.toRadians(28.0)
                val x1 = endX - headLen * cos(angle - spread).toFloat()
                val y1 = endY - headLen * sin(angle - spread).toFloat()
                val x2 = endX - headLen * cos(angle + spread).toFloat()
                val y2 = endY - headLen * sin(angle + spread).toFloat()
                layer.canvas.drawLine(endX, endY, x1, y1, strokePaint)
                layer.canvas.drawLine(endX, endY, x2, y2, strokePaint)
            }
        }
        layer.canvas.restoreToCount(sc)

        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Draw ${config.kind.label}", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun strokeVectorPath(path: Path, color: Int, strokeWidthPx: Float, selectionPath: Path?) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible || path.isEmpty) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color or 0xFF000000.toInt()
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx.coerceIn(1f, 220f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }
        val sc = layer.canvas.save()
        if (selectionPath != null && !selectionPath.isEmpty) layer.canvas.clipPath(selectionPath)
        layer.canvas.drawPath(path, paint)
        layer.canvas.restoreToCount(sc)

        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Stroke Pen Path", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun fillVectorPath(path: Path, color: Int, selectionPath: Path?) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible || path.isEmpty) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color or 0xFF000000.toInt()
            style = Paint.Style.FILL
            blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }
        val sc = layer.canvas.save()
        if (selectionPath != null && !selectionPath.isEmpty) layer.canvas.clipPath(selectionPath)
        layer.canvas.drawPath(path, paint)
        layer.canvas.restoreToCount(sc)

        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Fill Pen Path", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    fun magicEraseAt(x: Int, y: Int, tolerance: Float, selectionPath: Path? = null): Boolean {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return false
        beginStrokeUndoCapture()
        val beforeCopy = if (selectionPath != null && !selectionPath.isEmpty) layer.copyBitmap() else null
        val dirtyRect = FloodFillEngine.floodFill(
            bitmap = layer.bitmap,
            startX = x,
            startY = y,
            fillColor = Color.TRANSPARENT,
            tolerance = tolerance,
            alphaLock = false
        )
        if (dirtyRect != null && !dirtyRect.isEmpty) {
            if (beforeCopy != null && selectionPath != null) {
                val erased = layer.copyBitmap()
                layer.canvas.drawBitmap(beforeCopy, 0f, 0f, replacePaint)
                val sc = layer.canvas.save()
                layer.canvas.clipPath(selectionPath)
                layer.canvas.drawBitmap(erased, 0f, 0f, replacePaint)
                layer.canvas.restoreToCount(sc)
                erased.recycle()
                beforeCopy.recycle()
            }
            commitStrokeUndoCapture(dirtyRect, label = "Magic Eraser")
            rebuildComposite(dirtyRect)
            return true
        }
        beforeCopy?.recycle()
        cancelStrokeUndoCapture()
        return false
    }

    fun straightenActiveLayer(angleDeg: Float) {
        val layer = activeLayer
        if (layer.state.locked) return
        val m = Matrix().apply {
            postRotate(-angleDeg, width * 0.5f, height * 0.5f)
        }
        applyLayerTransform(m, selectionPath = null)
    }

    fun addTextLayer(text: String, x: Float, y: Float, color: Int, config: TextToolConfig): DrawingLayer? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val baseFamily = when (config.fontStyle) {
            TextFontStyle.SANS -> Typeface.SANS_SERIF
            TextFontStyle.SERIF -> Typeface.SERIF
            TextFontStyle.MONO -> Typeface.MONOSPACE
        }
        val styleInt = when {
            config.bold && config.italic -> Typeface.BOLD_ITALIC
            config.bold -> Typeface.BOLD
            config.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color or 0xFF000000.toInt()
            textSize = config.sizePx.coerceIn(16f, 480f)
            typeface = Typeface.create(baseFamily, styleInt)
        }
        val lines = clean.split("\n")
        val lineHeight = paint.fontSpacing
        lines.forEachIndexed { idx, line ->
            c.drawText(line, x, y + idx * lineHeight, paint)
        }

        val insertIdx = (activeLayerIndex + 1).coerceIn(0, layers.size)
        val label = "T: ${clean.replace('\n', ' ').take(18)}"
        val newLayer = DrawingLayer(LayerState(name = label), bmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(HistoryAction.LayerAdded("Type Layer", insertIdx, newLayer.state, newLayer.copyBitmap(), null))
        rebuildComposite()
        return newLayer
    }

    fun applyLayerTransform(matrix: Matrix, selectionPath: Path?) {
        val layer = activeLayer
        if (layer.state.locked) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()

        if (selectionPath != null && !selectionPath.isEmpty) {
            // Float selected pixels, clear original selection, then stamp transformed pixels
            val extracted = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val ec = Canvas(extracted)
            ec.save()
            ec.clipPath(selectionPath)
            ec.drawBitmap(layer.bitmap, 0f, 0f, null)
            ec.restore()

            val sc = layer.canvas.save()
            layer.canvas.clipPath(selectionPath)
            layer.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            layer.canvas.restoreToCount(sc)

            layer.canvas.drawBitmap(extracted, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            extracted.recycle()
        } else {
            val transformed = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(transformed).drawBitmap(
                layer.bitmap,
                matrix,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            )
            layer.replaceBitmap(transformed)
        }

        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch("Transform", layer.state.id, false, fullRect, before, after))
        rebuildComposite()
    }

    /**
     * Returns a brand-new CanvasDocument cropped to [cropRect], preserving all layers & masks.
     */
    fun createCroppedDocument(cropRect: Rect): CanvasDocument? {
        val r = clampRect(cropRect)
        if (r.width() < 32 || r.height() < 32) return null
        val croppedLayers = layers.map { l ->
            val newBmp = Bitmap.createBitmap(l.bitmap, r.left, r.top, r.width(), r.height())
                .copy(Bitmap.Config.ARGB_8888, true)
            val newMask = l.maskBitmap?.let { m ->
                Bitmap.createBitmap(m, r.left, r.top, r.width(), r.height())
                    .copy(Bitmap.Config.ARGB_8888, true)
            }
            DrawingLayer(l.state.copy(), newBmp, newMask)
        }
        return CanvasDocument(
            id = id,
            title = title,
            width = r.width(),
            height = r.height(),
            backgroundColor = backgroundColor,
            backgroundVisible = backgroundVisible,
            initialLayers = croppedLayers
        )
    }

    /**
     * Returns a brand-new CanvasDocument rotated 90° clockwise or counter-clockwise.
     */
    fun createRotated90Document(clockwise: Boolean): CanvasDocument {
        val newW = height
        val newH = width
        val m = Matrix().apply {
            if (clockwise) {
                postRotate(90f)
                postTranslate(newW.toFloat(), 0f)
            } else {
                postRotate(-90f)
                postTranslate(0f, newH.toFloat())
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rotatedLayers = layers.map { l ->
            val nb = Bitmap.createBitmap(newW, newH, Bitmap.Config.ARGB_8888)
            Canvas(nb).drawBitmap(l.bitmap, m, paint)
            val nm = l.maskBitmap?.let { mb ->
                val nmb = Bitmap.createBitmap(newW, newH, Bitmap.Config.ARGB_8888)
                Canvas(nmb).drawBitmap(mb, m, paint)
                nmb
            }
            DrawingLayer(l.state.copy(), nb, nm)
        }
        return CanvasDocument(
            id = id,
            title = title,
            width = newW,
            height = newH,
            backgroundColor = backgroundColor,
            backgroundVisible = backgroundVisible,
            initialLayers = rotatedLayers
        )
    }

    fun floodFillActiveLayer(x: Int, y: Int, fillColor: Int, tolerance: Float, selectionPath: Path? = null): Boolean {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return false
        beginStrokeUndoCapture()
        val beforeCopy = if (selectionPath != null && !selectionPath.isEmpty) layer.copyBitmap() else null
        val dirtyRect = FloodFillEngine.floodFill(
            bitmap = layer.bitmap,
            startX = x,
            startY = y,
            fillColor = fillColor,
            tolerance = tolerance,
            alphaLock = layer.state.alphaLock
        )
        if (dirtyRect != null && !dirtyRect.isEmpty) {
            if (beforeCopy != null && selectionPath != null) {
                // Restore pixels outside selection
                val filled = layer.copyBitmap()
                layer.canvas.drawBitmap(beforeCopy, 0f, 0f, replacePaint)
                val sc = layer.canvas.save()
                layer.canvas.clipPath(selectionPath)
                layer.canvas.drawBitmap(filled, 0f, 0f, replacePaint)
                layer.canvas.restoreToCount(sc)
                filled.recycle()
                beforeCopy.recycle()
            }
            commitStrokeUndoCapture(dirtyRect, label = "Flood Fill")
            rebuildComposite(dirtyRect)
            return true
        }
        beforeCopy?.recycle()
        cancelStrokeUndoCapture()
        return false
    }

    fun updateLayerState(index: Int, transform: (LayerState) -> LayerState) {
        if (index !in layers.indices) return
        layers[index].state = transform(layers[index].state)
        rebuildComposite()
    }

    fun setBackground(color: Int = backgroundColor, visible: Boolean = backgroundVisible) {
        if (color == backgroundColor && visible == backgroundVisible) return
        pushHistory(
            HistoryAction.BackgroundChanged(backgroundColor, color, backgroundVisible, visible)
        )
        backgroundColor = color
        backgroundVisible = visible
        rebuildComposite()
    }

    fun flipCanvas(horizontal: Boolean, recordHistory: Boolean = true) {
        val matrix = Matrix().apply {
            if (horizontal) postScale(-1f, 1f, width / 2f, height / 2f)
            else postScale(1f, -1f, width / 2f, height / 2f)
        }
        for (layer in layers) {
            val flipped = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(flipped).drawBitmap(layer.bitmap, matrix, null)
            layer.replaceBitmap(flipped)
            layer.maskBitmap?.let { mb ->
                val fMask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(fMask).drawBitmap(mb, matrix, null)
                layer.replaceMaskBitmap(fMask)
            }
        }
        if (recordHistory) pushHistory(HistoryAction.CanvasFlipped(horizontal))
        rebuildComposite()
    }

    fun undo(): Boolean {
        val action = undoStack.removeLastOrNull() ?: return false
        when (action) {
            is HistoryAction.PixelPatch -> {
                val layer = findLayerById(action.layerId)
                if (layer != null) {
                    val target = if (action.isMask) layer.maskCanvas else layer.canvas
                    target?.drawBitmap(action.beforePatch, null, action.rect, replacePaint)
                    rebuildComposite(action.rect)
                }
            }
            is HistoryAction.LayerAdded -> {
                if (action.index in layers.indices) {
                    layers.removeAt(action.index).recycle()
                    activeLayerIndex = activeLayerIndex.coerceIn(0, layers.lastIndex)
                    rebuildComposite()
                }
            }
            is HistoryAction.LayerRemoved -> {
                val insertIdx = action.index.coerceIn(0, layers.size)
                layers.add(
                    insertIdx,
                    DrawingLayer(
                        action.state,
                        action.snapshot.copy(Bitmap.Config.ARGB_8888, true),
                        action.maskSnapshot?.copy(Bitmap.Config.ARGB_8888, true)
                    )
                )
                activeLayerIndex = action.prevActiveIndex.coerceIn(0, layers.lastIndex)
                rebuildComposite()
            }
            is HistoryAction.LayerReordered -> {
                if (action.toIndex in layers.indices && action.fromIndex in layers.indices) {
                    val moved = layers.removeAt(action.toIndex)
                    layers.add(action.fromIndex, moved)
                    activeLayerIndex = action.fromIndex.coerceIn(0, layers.lastIndex)
                    rebuildComposite()
                }
            }
            is HistoryAction.LayerMergedDown -> {
                val bottomIdx = (action.topIndex - 1).coerceIn(0, layers.lastIndex)
                layers[bottomIdx].replaceBitmap(action.bottomBefore.copy(Bitmap.Config.ARGB_8888, true))
                val restoredTop = DrawingLayer(
                    action.topState,
                    action.topSnapshot.copy(Bitmap.Config.ARGB_8888, true),
                    action.topMaskSnapshot?.copy(Bitmap.Config.ARGB_8888, true)
                )
                layers.add(action.topIndex.coerceIn(0, layers.size), restoredTop)
                activeLayerIndex = action.topIndex.coerceIn(0, layers.lastIndex)
                rebuildComposite()
            }
            is HistoryAction.MaskReplaced -> {
                val layer = findLayerById(action.layerId)
                if (layer != null) {
                    layer.replaceMaskBitmap(action.beforeMask?.copy(Bitmap.Config.ARGB_8888, true))
                    layer.state = layer.state.copy(
                        hasMask = action.hadMaskBefore,
                        editingMask = action.hadMaskBefore && layer.state.editingMask
                    )
                    rebuildComposite()
                }
            }
            is HistoryAction.CanvasFlipped -> flipCanvas(action.horizontal, recordHistory = false)
            is HistoryAction.BackgroundChanged -> {
                backgroundColor = action.oldColor
                backgroundVisible = action.oldVisible
                rebuildComposite()
            }
        }
        redoStack.addLast(action)
        return true
    }

    fun redo(): Boolean {
        val action = redoStack.removeLastOrNull() ?: return false
        when (action) {
            is HistoryAction.PixelPatch -> {
                val layer = findLayerById(action.layerId)
                if (layer != null) {
                    val target = if (action.isMask) layer.maskCanvas else layer.canvas
                    target?.drawBitmap(action.afterPatch, null, action.rect, replacePaint)
                    rebuildComposite(action.rect)
                }
            }
            is HistoryAction.LayerAdded -> {
                val insertIdx = action.index.coerceIn(0, layers.size)
                layers.add(
                    insertIdx,
                    DrawingLayer(
                        action.state,
                        action.snapshot.copy(Bitmap.Config.ARGB_8888, true),
                        action.maskSnapshot?.copy(Bitmap.Config.ARGB_8888, true)
                    )
                )
                activeLayerIndex = insertIdx
                rebuildComposite()
            }
            is HistoryAction.LayerRemoved -> {
                if (action.index in layers.indices && layers.size > 1) {
                    layers.removeAt(action.index).recycle()
                    activeLayerIndex = activeLayerIndex.coerceIn(0, layers.lastIndex)
                    rebuildComposite()
                }
            }
            is HistoryAction.LayerReordered -> {
                if (action.fromIndex in layers.indices && action.toIndex in layers.indices) {
                    val moved = layers.removeAt(action.fromIndex)
                    layers.add(action.toIndex, moved)
                    activeLayerIndex = action.toIndex.coerceIn(0, layers.lastIndex)
                    rebuildComposite()
                }
            }
            is HistoryAction.LayerMergedDown -> {
                val bottomIdx = (action.topIndex - 1).coerceIn(0, layers.lastIndex)
                layers[bottomIdx].replaceBitmap(action.bottomAfter.copy(Bitmap.Config.ARGB_8888, true))
                if (action.topIndex in layers.indices) {
                    layers.removeAt(action.topIndex).recycle()
                }
                activeLayerIndex = bottomIdx.coerceIn(0, layers.lastIndex)
                rebuildComposite()
            }
            is HistoryAction.MaskReplaced -> {
                val layer = findLayerById(action.layerId)
                if (layer != null) {
                    layer.replaceMaskBitmap(action.afterMask?.copy(Bitmap.Config.ARGB_8888, true))
                    layer.state = layer.state.copy(
                        hasMask = action.hadMaskAfter,
                        editingMask = action.hadMaskAfter && layer.state.editingMask
                    )
                    rebuildComposite()
                }
            }
            is HistoryAction.CanvasFlipped -> flipCanvas(action.horizontal, recordHistory = false)
            is HistoryAction.BackgroundChanged -> {
                backgroundColor = action.newColor
                backgroundVisible = action.newVisible
                rebuildComposite()
            }
        }
        undoStack.addLast(action)
        return true
    }

    // --- Compositing Engine (Blend Modes + Clipping Masks + Layer Masks + Live fx Layer Styles) ---

    fun rebuildComposite(dirtyRect: Rect? = null) {
        val clamped = dirtyRect?.let { clampRect(it) }
        if (clamped != null && clamped.isEmpty) return

        val saveCount = compositeCanvas.save()
        if (clamped != null) {
            compositeCanvas.clipRect(clamped)
            compositeCanvas.drawRect(clamped, clearPaint)
        } else {
            compositeCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }

        renderLayersOnto(compositeCanvas, includeBackground = backgroundVisible, clip = clamped)
        compositeCanvas.restoreToCount(saveCount)
    }

    fun exportFlattenedBitmap(includeBackground: Boolean): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderLayersOnto(Canvas(out), includeBackground = includeBackground, clip = null)
        return out
    }

    /**
     * Renders a single layer flattened with its Layer Mask (if enabled) so PSD export & merge-down are exact.
     */
    fun renderLayerFlattenedForExport(layer: DrawingLayer): Bitmap = renderLayerWithMaskAndEffects(layer)

    private fun getEffectiveSourceBitmap(layer: DrawingLayer): Bitmap {
        val ov = previewOverrideBitmap
        if (layer.state.id == previewOverrideLayerId && ov != null && !ov.isRecycled) {
            return ov
        }
        return layer.bitmap
    }

    private fun renderLayersOnto(target: Canvas, includeBackground: Boolean, clip: Rect?) {
        if (includeBackground) {
            if (clip != null) {
                layerPaint.blendMode = BlendMode.SRC
                layerPaint.alpha = 255
                layerPaint.color = backgroundColor
                target.drawRect(clip, layerPaint)
            } else {
                target.drawColor(backgroundColor, PorterDuff.Mode.SRC)
            }
        }

        val left = (clip?.left ?: 0).toFloat()
        val top = (clip?.top ?: 0).toFloat()
        val right = (clip?.right ?: width).toFloat()
        val bottom = (clip?.bottom ?: height).toFloat()

        var i = 0
        while (i < layers.size) {
            val base = layers[i]
            var clipEnd = i
            while (clipEnd + 1 < layers.size && layers[clipEnd + 1].state.clippingMask) {
                clipEnd++
            }

            if (clipEnd == i) {
                if (base.state.visible && base.state.opacity > 0f) {
                    drawLayerOnto(target, base, left, top, right, bottom)
                }
                i++
            } else {
                if (base.state.visible && base.state.opacity > 0f) {
                    val baseGroupPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (base.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
                        blendMode = base.state.blendMode.androidBlendMode
                    }
                    val groupSave = target.saveLayer(left, top, right, bottom, baseGroupPaint)
                    drawLayerContentUnblended(target, base, left, top, right, bottom)
                    for (j in (i + 1)..clipEnd) {
                        val child = layers[j]
                        if (child.state.visible && child.state.opacity > 0f) {
                            drawLayerOnto(target, child, left, top, right, bottom)
                        }
                    }
                    // Mask entire clipping group cleanly to base alpha (and base mask if enabled)
                    target.drawBitmap(getEffectiveSourceBitmap(base), 0f, 0f, maskPaint)
                    if (base.state.hasMask && base.state.maskEnabled && base.maskBitmap != null) {
                        target.drawBitmap(base.maskBitmap!!, 0f, 0f, maskPaint)
                    }
                    target.restoreToCount(groupSave)
                }
                i = clipEnd + 1
            }
        }
    }

    private fun drawLayerOnto(target: Canvas, layer: DrawingLayer, l: Float, t: Float, r: Float, b: Float) {
        val src = getEffectiveSourceBitmap(layer)
        val hasActiveMask = layer.state.hasMask && layer.state.maskEnabled && layer.maskBitmap != null
        val style = layer.state.style
        val hasOverlayEffects = style.colorOverlayEnabled || style.innerShadowEnabled

        // Render live fx Layer Styles (Drop Shadow / Outer Glow / Stroke) behind layer pixels
        if (style.dropShadowEnabled || style.outerGlowEnabled || style.strokeEnabled) {
            drawLayerEffectsBehind(target, src, layer.maskBitmap.takeIf { hasActiveMask }, style, layer.state.opacity)
        }

        if (!hasActiveMask && !hasOverlayEffects) {
            layerPaint.alpha = (layer.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
            layerPaint.blendMode = layer.state.blendMode.androidBlendMode
            target.drawBitmap(src, 0f, 0f, layerPaint)
        } else {
            val groupPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (layer.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
                blendMode = layer.state.blendMode.androidBlendMode
            }
            val sc = target.saveLayer(l, t, r, b, groupPaint)
            target.drawBitmap(src, 0f, 0f, null)
            if (hasOverlayEffects) {
                drawLayerEffectsAbove(target, src, style)
            }
            if (hasActiveMask) {
                target.drawBitmap(layer.maskBitmap!!, 0f, 0f, maskPaint)
            }
            target.restoreToCount(sc)
        }
    }

    private fun drawLayerContentUnblended(target: Canvas, layer: DrawingLayer, l: Float, t: Float, r: Float, b: Float) {
        val src = getEffectiveSourceBitmap(layer)
        val hasActiveMask = layer.state.hasMask && layer.state.maskEnabled && layer.maskBitmap != null
        if (!hasActiveMask) {
            target.drawBitmap(src, 0f, 0f, null)
        } else {
            val sc = target.saveLayer(l, t, r, b, null)
            target.drawBitmap(src, 0f, 0f, null)
            target.drawBitmap(layer.maskBitmap!!, 0f, 0f, maskPaint)
            target.restoreToCount(sc)
        }
    }

    private fun drawLayerEffectsAbove(target: Canvas, src: Bitmap, style: LayerStyle) {
        if (style.colorOverlayEnabled && style.colorOverlayOpacity > 0.01f) {
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.colorOverlayColor or 0xFF000000.toInt()
                alpha = (style.colorOverlayOpacity.coerceIn(0f, 1f) * 255f).toInt()
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            target.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
        }
        if (style.innerShadowEnabled && style.innerShadowOpacity > 0.01f) {
            val rad = style.innerShadowRadius.coerceIn(2f, 48f)
            val invMask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val ic = Canvas(invMask)
            ic.drawColor(style.innerShadowColor or 0xFF000000.toInt(), PorterDuff.Mode.SRC)
            ic.drawBitmap(src, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) })
            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                alpha = (style.innerShadowOpacity.coerceIn(0f, 1f) * 255f).toInt()
                maskFilter = BlurMaskFilter(rad, BlurMaskFilter.Blur.NORMAL)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            target.drawBitmap(invMask, rad * 0.25f, rad * 0.35f, blurPaint)
            invMask.recycle()
        }
    }

    private fun drawLayerEffectsBehind(
        target: Canvas,
        src: Bitmap,
        mask: Bitmap?,
        style: LayerStyle,
        layerOpacity: Float
    ) {
        val alphaSource = if (mask != null) {
            val tmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val c = Canvas(tmp)
            c.drawBitmap(src, 0f, 0f, null)
            c.drawBitmap(mask, 0f, 0f, maskPaint)
            tmp
        } else src

        val alphaBmp = alphaSource.extractAlpha()
        if (alphaSource !== src) alphaSource.recycle()

        if (style.dropShadowEnabled) {
            val blur = style.dropShadowBlur.coerceAtLeast(1f)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.dropShadowColor
                alpha = (style.dropShadowOpacity * layerOpacity * 255f).toInt().coerceIn(0, 255)
                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            }
            target.drawBitmap(alphaBmp, style.dropShadowOffsetX, style.dropShadowOffsetY, shadowPaint)
        }

        if (style.outerGlowEnabled) {
            val radius = style.outerGlowRadius.coerceAtLeast(2f)
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.outerGlowColor
                alpha = (style.outerGlowOpacity * layerOpacity * 255f).toInt().coerceIn(0, 255)
                maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            }
            target.drawBitmap(alphaBmp, 0f, 0f, glowPaint)
        }

        if (style.strokeEnabled && style.strokeWidth > 0.5f) {
            val sw = style.strokeWidth.coerceIn(1f, 36f)
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = PorterDuffColorFilter(style.strokeColor or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
                alpha = (layerOpacity * 255f).toInt().coerceIn(0, 255)
            }
            val dirs = 12
            for (k in 0 until dirs) {
                val ang = 2.0 * Math.PI * k / dirs
                target.drawBitmap(
                    alphaBmp,
                    (cos(ang) * sw).toFloat(),
                    (sin(ang) * sw).toFloat(),
                    strokePaint
                )
            }
        }
        alphaBmp.recycle()
    }

    private fun renderLayerWithMaskAndEffects(layer: DrawingLayer): Bitmap {
        val hasMask = layer.state.hasMask && layer.state.maskEnabled && layer.maskBitmap != null
        val style = layer.state.style
        if (!hasMask && !style.hasAnyEffect) return layer.bitmap
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (style.dropShadowEnabled || style.outerGlowEnabled || style.strokeEnabled) {
            drawLayerEffectsBehind(c, layer.bitmap, layer.maskBitmap.takeIf { hasMask }, style, 1f)
        }
        val sc = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        c.drawBitmap(layer.bitmap, 0f, 0f, null)
        if (style.colorOverlayEnabled || style.innerShadowEnabled) {
            drawLayerEffectsAbove(c, layer.bitmap, style)
        }
        if (hasMask) {
            c.drawBitmap(layer.maskBitmap!!, 0f, 0f, maskPaint)
        }
        c.restoreToCount(sc)
        return out
    }

    fun sampleColorAt(x: Int, y: Int): Int {
        val cx = x.coerceIn(0, width - 1)
        val cy = y.coerceIn(0, height - 1)
        val pixel = compositeBitmap.getPixel(cx, cy)
        return if (Color.alpha(pixel) == 0) {
            if (backgroundVisible) backgroundColor else Color.WHITE
        } else {
            (0xFF000000.toInt()) or (pixel and 0x00FFFFFF)
        }
    }

    private fun clampRect(rect: Rect): Rect {
        val l = max(0, rect.left)
        val t = max(0, rect.top)
        val r = min(width, rect.right)
        val b = min(height, rect.bottom)
        return if (l >= r || t >= b) Rect() else Rect(l, t, r, b)
    }

    private fun pushHistory(action: HistoryAction) {
        while (redoStack.isNotEmpty()) {
            redoStack.removeLast().recycle()
        }
        undoStack.addLast(action)
        while (undoStack.size > maxHistorySteps) {
            undoStack.removeFirst().recycle()
        }
    }

    fun recycle() {
        setLayerPreviewBitmap(null, null)
        while (undoStack.isNotEmpty()) undoStack.removeFirst().recycle()
        while (redoStack.isNotEmpty()) redoStack.removeFirst().recycle()
        strokeBackupBitmap?.let { if (!it.isRecycled) it.recycle() }
        strokeBackupBitmap = null
        if (!historySnapshotBitmap.isRecycled) historySnapshotBitmap.recycle()
        layers.forEach { it.recycle() }
        layers.clear()
        if (!compositeBitmap.isRecycled) compositeBitmap.recycle()
    }

    companion object {
        fun buildShapePath(rect: RectF, config: ShapeToolConfig): Path {
            val path = Path()
            val cx = rect.centerX()
            val cy = rect.centerY()
            val rx = (rect.width() * 0.5f).coerceAtLeast(1f)
            val ry = (rect.height() * 0.5f).coerceAtLeast(1f)
            when (config.kind) {
                ShapeKind.TRIANGLE -> {
                    path.moveTo(cx, rect.top)
                    path.lineTo(rect.right, rect.bottom)
                    path.lineTo(rect.left, rect.bottom)
                    path.close()
                }
                ShapeKind.POLYGON -> {
                    val sides = config.polygonSides.coerceIn(3, 12)
                    for (i in 0 until sides) {
                        val a = -Math.PI / 2.0 + 2.0 * Math.PI * i / sides
                        val px = cx + (rx * cos(a)).toFloat()
                        val py = cy + (ry * sin(a)).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                }
                ShapeKind.STAR -> {
                    val points = config.polygonSides.coerceIn(3, 12)
                    val inner = config.starInnerRatio.coerceIn(0.18f, 0.85f)
                    val total = points * 2
                    for (i in 0 until total) {
                        val a = -Math.PI / 2.0 + Math.PI * i / points
                        val mult = if (i % 2 == 0) 1f else inner
                        val px = cx + (rx * mult * cos(a)).toFloat()
                        val py = cy + (ry * mult * sin(a)).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                }
                else -> path.addRect(rect, Path.Direction.CW)
            }
            return path
        }
    }
}
