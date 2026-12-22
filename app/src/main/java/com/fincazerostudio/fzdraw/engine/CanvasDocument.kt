package com.fincazerostudio.fzdraw.engine

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerState
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

class DrawingLayer(
    var state: LayerState,
    var bitmap: Bitmap
) {
    var canvas: Canvas = Canvas(bitmap)

    fun replaceBitmap(newBitmap: Bitmap) {
        val old = bitmap
        bitmap = newBitmap
        canvas = Canvas(bitmap)
        if (!old.isRecycled && old !== newBitmap) {
            old.recycle()
        }
    }

    fun copyBitmap(): Bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)

    fun recycle() {
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
    }
}

sealed class HistoryAction {
    data class PixelPatch(
        val layerId: String,
        val rect: Rect,
        val beforePatch: Bitmap,
        val afterPatch: Bitmap
    ) : HistoryAction()

    data class LayerAdded(
        val index: Int,
        val state: LayerState,
        val snapshot: Bitmap
    ) : HistoryAction()

    data class LayerRemoved(
        val index: Int,
        val state: LayerState,
        val snapshot: Bitmap,
        val prevActiveIndex: Int
    ) : HistoryAction()

    data class LayerReordered(
        val fromIndex: Int,
        val toIndex: Int
    ) : HistoryAction()

    data class LayerMergedDown(
        val topIndex: Int,
        val topState: LayerState,
        val topSnapshot: Bitmap,
        val bottomState: LayerState,
        val bottomBefore: Bitmap,
        val bottomAfter: Bitmap
    ) : HistoryAction()

    data class CanvasFlipped(
        val horizontal: Boolean
    ) : HistoryAction()

    data class BackgroundChanged(
        val oldColor: Int,
        val newColor: Int,
        val oldVisible: Boolean,
        val newVisible: Boolean
    ) : HistoryAction()

    fun recycle() {
        when (this) {
            is PixelPatch -> {
                if (!beforePatch.isRecycled) beforePatch.recycle()
                if (!afterPatch.isRecycled) afterPatch.recycle()
            }
            is LayerAdded -> if (!snapshot.isRecycled) snapshot.recycle()
            is LayerRemoved -> if (!snapshot.isRecycled) snapshot.recycle()
            is LayerMergedDown -> {
                if (!topSnapshot.isRecycled) topSnapshot.recycle()
                if (!bottomBefore.isRecycled) bottomBefore.recycle()
                if (!bottomAfter.isRecycled) bottomAfter.recycle()
            }
            is LayerReordered, is CanvasFlipped, is BackgroundChanged -> Unit
        }
    }
}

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

    // Single reusable backup bitmap for the currently active stroke to build tiny dirty-rect patches
    private var strokeBackupBitmap: Bitmap? = null
    private var strokeBackupLayerId: String? = null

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
    }

    val activeLayer: DrawingLayer
        get() = layers[activeLayerIndex.coerceIn(0, layers.lastIndex)]

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun setActiveLayer(index: Int) {
        if (index in layers.indices) {
            activeLayerIndex = index
        }
    }

    fun findLayerById(id: String): DrawingLayer? = layers.firstOrNull { it.state.id == id }

    /**
     * Snapshots the active layer into a single reusable buffer right before a stroke begins.
     */
    fun beginStrokeUndoCapture() {
        val layer = activeLayer
        val backup = strokeBackupBitmap
        if (backup == null || backup.isRecycled || backup.width != width || backup.height != height) {
            strokeBackupBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }
        val b = strokeBackupBitmap!!
        val c = Canvas(b)
        c.drawBitmap(layer.bitmap, 0f, 0f, replacePaint)
        strokeBackupLayerId = layer.state.id
    }

    /**
     * Restores the active layer back to the start of the current stroke (used by QuickShape snap).
     */
    fun restoreStrokeBackupToActiveLayer(dirtyRect: Rect? = null) {
        val backup = strokeBackupBitmap ?: return
        val layer = activeLayer
        if (layer.state.id != strokeBackupLayerId) return
        if (dirtyRect != null) {
            val clamped = clampRect(dirtyRect)
            if (!clamped.isEmpty) {
                layer.canvas.drawBitmap(backup, clamped, clamped, replacePaint)
                rebuildComposite(clamped)
                return
            }
        }
        layer.canvas.drawBitmap(backup, 0f, 0f, replacePaint)
        rebuildComposite()
    }

    /**
     * Commits only the modified dirty rectangle into the undo stack to keep RAM usage minimal.
     */
    fun commitStrokeUndoCapture(dirtyRect: Rect?) {
        val backup = strokeBackupBitmap ?: return
        val layerId = strokeBackupLayerId ?: return
        strokeBackupLayerId = null
        val layer = findLayerById(layerId) ?: return
        if (dirtyRect == null || dirtyRect.isEmpty) return

        val clamped = clampRect(dirtyRect)
        if (clamped.isEmpty) return

        val beforePatch = Bitmap.createBitmap(
            backup, clamped.left, clamped.top, clamped.width(), clamped.height()
        )
        val afterPatch = Bitmap.createBitmap(
            layer.bitmap, clamped.left, clamped.top, clamped.width(), clamped.height()
        )
        pushHistory(HistoryAction.PixelPatch(layerId, clamped, beforePatch, afterPatch))
    }

    fun cancelStrokeUndoCapture() {
        strokeBackupLayerId = null
    }

    fun addLayer(aboveIndex: Int = activeLayerIndex, name: String? = null): DrawingLayer {
        val insertIdx = (aboveIndex + 1).coerceIn(0, layers.size)
        val layerName = name ?: "Layer ${layers.size + 1}"
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val newLayer = DrawingLayer(LayerState(name = layerName), bmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded(
                index = insertIdx,
                state = newLayer.state,
                snapshot = newLayer.copyBitmap()
            )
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
            clippingMask = false
        )
        val copyBmp = src.copyBitmap()
        val newLayer = DrawingLayer(newState, copyBmp)
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(
            HistoryAction.LayerAdded(
                index = insertIdx,
                state = newState,
                snapshot = newLayer.copyBitmap()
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
                index = index,
                state = removed.state,
                snapshot = removed.copyBitmap(),
                prevActiveIndex = prevActive
            )
        )
        removed.recycle()
        rebuildComposite()
        return true
    }

    fun moveLayer(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in layers.indices || toIndex !in layers.indices || fromIndex == toIndex) {
            return false
        }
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

        // Composite top onto bottom respecting opacity & blend mode (and clipping mask if set)
        if (top.state.visible && top.state.opacity > 0f) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (top.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
                blendMode = top.state.blendMode.androidBlendMode
            }
            if (top.state.clippingMask) {
                val temp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val tc = Canvas(temp)
                tc.drawBitmap(bottom.bitmap, 0f, 0f, null)
                tc.drawBitmap(top.bitmap, 0f, 0f, paint)
                tc.drawBitmap(bottom.bitmap, 0f, 0f, maskPaint)
                bottom.canvas.drawBitmap(temp, 0f, 0f, replacePaint)
                temp.recycle()
            } else {
                bottom.canvas.drawBitmap(top.bitmap, 0f, 0f, paint)
            }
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
                bottomState = bottom.state,
                bottomBefore = bottomBefore,
                bottomAfter = bottomAfter
            )
        )
        rebuildComposite()
        return true
    }

    fun clearLayer(index: Int = activeLayerIndex) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (layer.state.locked) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()
        layer.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch(layer.state.id, fullRect, before, after))
        rebuildComposite()
    }

    fun fillLayer(color: Int, index: Int = activeLayerIndex) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (layer.state.locked) return
        val fullRect = Rect(0, 0, width, height)
        val before = layer.copyBitmap()
        if (layer.state.alphaLock) {
            val paint = Paint().apply {
                this.color = color
                blendMode = BlendMode.SRC_ATOP
            }
            layer.canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            layer.canvas.drawColor(color, PorterDuff.Mode.SRC)
        }
        val after = layer.copyBitmap()
        pushHistory(HistoryAction.PixelPatch(layer.state.id, fullRect, before, after))
        rebuildComposite()
    }

    fun floodFillActiveLayer(x: Int, y: Int, fillColor: Int, tolerance: Float): Boolean {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return false
        beginStrokeUndoCapture()
        val dirtyRect = FloodFillEngine.floodFill(
            bitmap = layer.bitmap,
            startX = x,
            startY = y,
            fillColor = fillColor,
            tolerance = tolerance,
            alphaLock = layer.state.alphaLock
        )
        if (dirtyRect != null && !dirtyRect.isEmpty) {
            commitStrokeUndoCapture(dirtyRect)
            rebuildComposite(dirtyRect)
            return true
        }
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
            HistoryAction.BackgroundChanged(
                oldColor = backgroundColor,
                newColor = color,
                oldVisible = backgroundVisible,
                newVisible = visible
            )
        )
        backgroundColor = color
        backgroundVisible = visible
        rebuildComposite()
    }

    fun flipCanvas(horizontal: Boolean, recordHistory: Boolean = true) {
        val matrix = Matrix().apply {
            if (horizontal) {
                postScale(-1f, 1f, width / 2f, height / 2f)
            } else {
                postScale(1f, -1f, width / 2f, height / 2f)
            }
        }
        for (layer in layers) {
            val flipped = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val c = Canvas(flipped)
            c.drawBitmap(layer.bitmap, matrix, null)
            layer.replaceBitmap(flipped)
        }
        if (recordHistory) {
            pushHistory(HistoryAction.CanvasFlipped(horizontal))
        }
        rebuildComposite()
    }

    fun undo(): Boolean {
        val action = undoStack.removeLastOrNull() ?: return false
        when (action) {
            is HistoryAction.PixelPatch -> {
                val layer = findLayerById(action.layerId)
                if (layer != null) {
                    layer.canvas.drawBitmap(
                        action.beforePatch,
                        null,
                        action.rect,
                        replacePaint
                    )
                    rebuildComposite(action.rect)
                }
            }
            is HistoryAction.LayerAdded -> {
                if (action.index in layers.indices) {
                    val removed = layers.removeAt(action.index)
                    removed.recycle()
                    activeLayerIndex = activeLayerIndex.coerceIn(0, layers.lastIndex)
                    rebuildComposite()
                }
            }
            is HistoryAction.LayerRemoved -> {
                val insertIdx = action.index.coerceIn(0, layers.size)
                layers.add(insertIdx, DrawingLayer(action.state, action.snapshot.copy(Bitmap.Config.ARGB_8888, true)))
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
                val bottom = layers[bottomIdx]
                bottom.replaceBitmap(action.bottomBefore.copy(Bitmap.Config.ARGB_8888, true))
                val restoredTop = DrawingLayer(
                    action.topState,
                    action.topSnapshot.copy(Bitmap.Config.ARGB_8888, true)
                )
                layers.add(action.topIndex.coerceIn(0, layers.size), restoredTop)
                activeLayerIndex = action.topIndex.coerceIn(0, layers.lastIndex)
                rebuildComposite()
            }
            is HistoryAction.CanvasFlipped -> {
                flipCanvas(action.horizontal, recordHistory = false)
            }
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
                    layer.canvas.drawBitmap(
                        action.afterPatch,
                        null,
                        action.rect,
                        replacePaint
                    )
                    rebuildComposite(action.rect)
                }
            }
            is HistoryAction.LayerAdded -> {
                val insertIdx = action.index.coerceIn(0, layers.size)
                layers.add(insertIdx, DrawingLayer(action.state, action.snapshot.copy(Bitmap.Config.ARGB_8888, true)))
                activeLayerIndex = insertIdx
                rebuildComposite()
            }
            is HistoryAction.LayerRemoved -> {
                if (action.index in layers.indices && layers.size > 1) {
                    val removed = layers.removeAt(action.index)
                    removed.recycle()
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
                val bottom = layers[bottomIdx]
                bottom.replaceBitmap(action.bottomAfter.copy(Bitmap.Config.ARGB_8888, true))
                if (action.topIndex in layers.indices) {
                    val removed = layers.removeAt(action.topIndex)
                    removed.recycle()
                }
                activeLayerIndex = bottomIdx.coerceIn(0, layers.lastIndex)
                rebuildComposite()
            }
            is HistoryAction.CanvasFlipped -> {
                flipCanvas(action.horizontal, recordHistory = false)
            }
            is HistoryAction.BackgroundChanged -> {
                backgroundColor = action.newColor
                backgroundVisible = action.newVisible
                rebuildComposite()
            }
        }
        undoStack.addLast(action)
        return true
    }

    /**
     * Composites all visible layers into [compositeBitmap]. When [dirtyRect] is provided,
     * only the affected region is re-composited for smooth 90 Hz drawing performance.
     */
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
        val c = Canvas(out)
        renderLayersOnto(c, includeBackground = includeBackground, clip = null)
        return out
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

            // Check if any consecutive layers directly above this one are clipping masks
            var clipEnd = i
            while (clipEnd + 1 < layers.size && layers[clipEnd + 1].state.clippingMask) {
                clipEnd++
            }

            if (clipEnd == i) {
                // Normal unclipped layer
                if (base.state.visible && base.state.opacity > 0f) {
                    drawSingleLayer(target, base)
                }
                i++
            } else {
                // Base layer + clipping mask group
                if (base.state.visible && base.state.opacity > 0f) {
                    val baseLayerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        alpha = (base.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
                        blendMode = base.state.blendMode.androidBlendMode
                    }
                    // Isolate clipped group into a saveLayer so base alpha masks all clipped children
                    val groupSave = target.saveLayer(left, top, right, bottom, baseLayerPaint)
                    val fullPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    target.drawBitmap(base.bitmap, 0f, 0f, fullPaint)

                    for (j in (i + 1)..clipEnd) {
                        val child = layers[j]
                        if (child.state.visible && child.state.opacity > 0f) {
                            drawSingleLayer(target, child)
                        }
                    }

                    // Mask group cleanly to the base layer's alpha channel
                    target.drawBitmap(base.bitmap, 0f, 0f, maskPaint)
                    target.restoreToCount(groupSave)
                }
                i = clipEnd + 1
            }
        }
    }

    private fun drawSingleLayer(target: Canvas, layer: DrawingLayer) {
        layerPaint.alpha = (layer.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
        layerPaint.blendMode = layer.state.blendMode.androidBlendMode
        target.drawBitmap(layer.bitmap, 0f, 0f, layerPaint)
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
        while (undoStack.isNotEmpty()) undoStack.removeFirst().recycle()
        while (redoStack.isNotEmpty()) redoStack.removeFirst().recycle()
        strokeBackupBitmap?.let { if (!it.isRecycled) it.recycle() }
        strokeBackupBitmap = null
        layers.forEach { it.recycle() }
        layers.clear()
        if (!compositeBitmap.isRecycled) compositeBitmap.recycle()
    }
}
