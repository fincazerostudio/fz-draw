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
import com.fincazerostudio.fzdraw.model.LayerGroup
import com.fincazerostudio.fzdraw.model.TextLayerData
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
        val afterPatch: Bitmap,
        val textAfter: TextLayerData? = null
    ) : HistoryAction(label) {
        var textBefore: TextLayerData? = null
    }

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

    /** Layer order and folders, before and after. */
    class StructureChanged(
        label: String,
        val before: LayerStructure,
        val after: LayerStructure
    ) : HistoryAction(label)

    class LayerMergedDown(
        val topIndex: Int,
        val topState: LayerState,
        val topSnapshot: Bitmap,
        val topMaskSnapshot: Bitmap?,
        val bottomState: LayerState,
        val bottomStateAfter: LayerState,
        val bottomBefore: Bitmap,
        val bottomMaskBefore: Bitmap?,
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

    /** Memory held by this undo step, used to keep undo history light enough for a tablet. */
    val sizeBytes: Long
        get() = when (this) {
            is PixelPatch -> bytesOf(beforePatch, afterPatch)
            is LayerAdded -> bytesOf(snapshot, maskSnapshot)
            is LayerRemoved -> bytesOf(snapshot, maskSnapshot)
            is LayerMergedDown -> bytesOf(topSnapshot, topMaskSnapshot, bottomBefore, bottomMaskBefore, bottomAfter)
            is MaskReplaced -> bytesOf(beforeMask, afterMask)
            is StructureChanged, is CanvasFlipped, is BackgroundChanged -> 0L
        }

    private fun bytesOf(vararg bitmaps: Bitmap?): Long =
        bitmaps.sumOf { b -> if (b == null || b.isRecycled) 0L else b.allocationByteCount.toLong() }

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
                bottomMaskBefore?.let { if (!it.isRecycled) it.recycle() }
                if (!bottomAfter.isRecycled) bottomAfter.recycle()
            }
            is MaskReplaced -> {
                beforeMask?.let { if (!it.isRecycled) it.recycle() }
                afterMask?.let { if (!it.isRecycled) it.recycle() }
            }
            is StructureChanged, is CanvasFlipped, is BackgroundChanged -> Unit
        }
    }
}

data class LayerStructure(
    val order: List<Pair<String, String?>>, // layer id to folder id
    val groups: List<LayerGroup>,
    val activeLayerId: String
)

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
    initialLayers: List<DrawingLayer>? = null,
    initialGroups: List<LayerGroup> = emptyList()
) {
    val groups: MutableList<LayerGroup> = initialGroups.toMutableList()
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

    /** True once this document's bitmaps are freed. A recycled document must never be saved. */
    var isRecycled: Boolean = false
        private set

    /** Layers whose files could not be read when this document was opened. */
    var damagedLayerNames: List<String> = emptyList()

    /** The document as it was before Crop / Rotate 90 / Flatten, so those can be undone. */
    var previousDocument: CanvasDocument? = null
        private set
    var nextDocument: CanvasDocument? = null
        private set
    private var previousLabel: String = ""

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
        keepFoldersTogether()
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

    val canUndo: Boolean get() = undoStack.isNotEmpty() || previousDocument != null
    val canRedo: Boolean get() = redoStack.isNotEmpty() || nextDocument != null
    val hasOwnUndo: Boolean get() = undoStack.isNotEmpty()
    val hasOwnRedo: Boolean get() = redoStack.isNotEmpty()
    val historyBytes: Long get() = undoStack.sumOf { it.sizeBytes } + redoStack.sumOf { it.sizeBytes }

    /** Marks this document as the result of replacing [old]. Only one replacement is kept, to save memory. */
    fun linkPrevious(old: CanvasDocument, label: String) {
        old.dropPreviousDocument()
        old.dropNextDocument()
        old.clearRedo()
        previousDocument = old
        previousLabel = label
        old.nextDocument = this
    }

    fun dropPreviousDocument() {
        val p = previousDocument ?: return
        previousDocument = null
        p.nextDocument = null
        p.recycle()
    }

    private fun dropNextDocument() {
        val n = nextDocument ?: return
        nextDocument = null
        n.previousDocument = null
        n.recycle()
    }

    private fun clearRedo() {
        while (redoStack.isNotEmpty()) redoStack.removeLast().recycle()
    }

    fun getHistoryTimeline(): Pair<List<String>, List<String>> =
        ((if (previousDocument != null) listOf(previousLabel) else emptyList()) + undoStack.map { it.label }) to
            (redoStack.map { it.label }.reversed() + listOfNotNull(nextDocument?.previousLabel))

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

    /** Applies a finished filter to the layer it was computed from, even if another layer is active now. */
    fun commitLayerReplacement(layerId: String, newBitmap: Bitmap, historyLabel: String): Boolean {
        val layer = if (isRecycled) null else findLayerById(layerId)
        if (layer == null || layer.state.locked) {
            newBitmap.recycle()
            return false
        }
        setLayerPreviewBitmap(null, null)
        val before = layer.copyBitmap()
        layer.replaceBitmap(newBitmap)
        recordChange(historyLabel, layer, before)
        rebuildComposite()
        return true
    }

    /**
     * Adds an undo step for a layer (or mask) that was just edited, storing only the area that changed.
     * Takes ownership of [before].
     */
    private fun recordChange(
        label: String,
        layer: DrawingLayer,
        before: Bitmap,
        isMask: Boolean = false,
        textAfter: TextLayerData? = null
    ) {
        val after = if (isMask) layer.maskBitmap else layer.bitmap
        val rect = after?.let { findChangedRect(before, it) }
        if (after == null || rect == null) {
            before.recycle()
            return
        }
        val isFull = rect.width() == width && rect.height() == height
        val beforePatch = if (isFull) before else {
            Bitmap.createBitmap(before, rect.left, rect.top, rect.width(), rect.height()).also { before.recycle() }
        }
        val afterPatch = Bitmap.createBitmap(after, rect.left, rect.top, rect.width(), rect.height())
        pushHistory(HistoryAction.PixelPatch(label, layer.state.id, isMask, rect, beforePatch, afterPatch, textAfter))
    }

    private fun findChangedRect(a: Bitmap, b: Bitmap): Rect? {
        val strip = 64
        val pa = IntArray(width * strip)
        val pb = IntArray(width * strip)
        var minX = width; var maxX = -1; var minY = -1; var maxY = -1
        var y0 = 0
        while (y0 < height) {
            val rows = min(strip, height - y0)
            a.getPixels(pa, 0, width, 0, y0, width, rows)
            b.getPixels(pb, 0, width, 0, y0, width, rows)
            for (r in 0 until rows) {
                val off = r * width
                var x = 0
                while (x < width && pa[off + x] == pb[off + x]) x++
                if (x == width) continue
                minX = min(minX, x)
                var e = width - 1
                while (e > maxX && pa[off + e] == pb[off + e]) e--
                maxX = max(maxX, e)
                if (minY < 0) minY = y0 + r
                maxY = y0 + r
            }
            y0 += rows
        }
        return if (maxY < 0) null else Rect(minX, minY, maxX + 1, maxY + 1)
    }

    // --- Mask-aware editing: while a layer's mask is selected, tools edit the mask and not the artwork ---

    private fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    private fun maskGray(color: Int): Int = ((luminance(color) * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF

    /** On a mask, dark colors hide and light colors reveal. */
    private fun setEditBlend(paint: Paint, layer: DrawingLayer, color: Int) {
        if (layer.isEditingMaskActive) {
            paint.color = Color.WHITE
            paint.blendMode = if (luminance(color) < 0.5f) BlendMode.DST_OUT else BlendMode.SRC_OVER
        } else {
            paint.color = color or 0xFF000000.toInt()
            paint.blendMode = if (layer.state.alphaLock) BlendMode.SRC_ATOP else BlendMode.SRC_OVER
        }
    }

    /** Runs [draw] on the layer or its mask, clipped to the selection, and records one undo step. */
    private fun editLayer(layer: DrawingLayer, label: String, selectionPath: Path?, draw: (Canvas) -> Unit) {
        val isMask = layer.isEditingMaskActive
        val target = if (isMask) layer.maskCanvas ?: return else layer.canvas
        val before = (if (isMask) layer.copyMaskBitmap() else layer.copyBitmap()) ?: return
        val sc = target.save()
        if (selectionPath != null && !selectionPath.isEmpty) target.clipPath(selectionPath)
        draw(target)
        target.restoreToCount(sc)
        recordChange(if (isMask) "$label (Mask)" else label, layer, before, isMask)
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
        val newLayer = DrawingLayer(LayerState(name = layerName, groupId = joinFolderAt(insertIdx - 1)), bmp)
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
        val newLayer = DrawingLayer(LayerState(name = name, groupId = joinFolderAt(insertIdx - 1)), bmp)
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
        val newState = LayerState(name = "${src.state.name} Copy", groupId = joinFolderAt(activeLayerIndex))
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
            groupId = joinFolderAt(index),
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

    // --- Layer Order & Folders ---

    /** The folder a layer added above [index] belongs in. Opens it, so the new layer can be seen in the list. */
    private fun joinFolderAt(index: Int): String? {
        val id = layers.getOrNull(index)?.state?.groupId ?: return null
        val i = groups.indexOfFirst { it.id == id }
        if (i >= 0) groups[i] = groups[i].copy(collapsed = false)
        return id
    }

    fun groupOf(layer: DrawingLayer): LayerGroup? = groups.firstOrNull { it.id == layer.state.groupId }

    /** False if the layer, or the folder it's in, is hidden. */
    fun isShown(layer: DrawingLayer): Boolean = layer.state.visible && groupOf(layer)?.visible != false

    /** Repairs bad data: unknown folders, or a folder whose layers aren't next to each other. */
    private fun keepFoldersTogether() {
        val finished = HashSet<String>()
        var previous: String? = null
        for (layer in layers) {
            val id = layer.state.groupId
            if (id != previous) previous?.let { finished.add(it) }
            if (id != null && (id in finished || groups.none { it.id == id })) {
                layer.state = layer.state.copy(groupId = null)
            }
            previous = layer.state.groupId
        }
    }

    private fun structure() = LayerStructure(
        layers.map { it.state.id to it.state.groupId }, groups.toList(), activeLayer.state.id
    )

    private fun applyStructure(s: LayerStructure) {
        val byId = layers.associateBy { it.state.id }
        val ordered = s.order.mapNotNull { (id, group) ->
            byId[id]?.also { it.state = it.state.copy(groupId = group) }
        }
        if (ordered.size != layers.size) return
        layers.clear()
        layers.addAll(ordered)
        // Names, visibility and opacity aren't part of undo, so keep their current values
        val restored = s.groups.map { g -> groups.firstOrNull { it.id == g.id } ?: g }
        groups.clear()
        groups.addAll(restored)
        activeLayerIndex = layers.indexOfFirst { it.state.id == s.activeLayerId }.coerceAtLeast(0)
        rebuildComposite()
    }

    private fun changeStructure(label: String, change: () -> Unit): Boolean {
        val before = structure()
        change()
        activeLayerIndex = layers.indexOfFirst { it.state.id == before.activeLayerId }.coerceAtLeast(0)
        val after = structure()
        if (after == before) return false
        pushHistory(HistoryAction.StructureChanged(label, before, after))
        rebuildComposite()
        return true
    }

    /**
     * Moves a layer one step up or down. At the edge of a folder, one step goes in or out of it.
     * Closed folders are stepped over in one go.
     */
    fun moveLayerStep(index: Int, up: Boolean): Boolean {
        val layer = layers.getOrNull(index) ?: return false
        val step = if (up) 1 else -1
        val own = layer.state.groupId
        val neighbor = layers.getOrNull(index + step)
        val next = neighbor?.state?.groupId
        return changeStructure("Move Layer") {
            when {
                own != null && next != own -> layer.state = layer.state.copy(groupId = null)
                neighbor == null -> Unit
                own == null && next != null -> {
                    if (groupOf(neighbor)?.collapsed == true) {
                        var target = index + step
                        while (layers.getOrNull(target + step)?.state?.groupId == next) target += step
                        layers.removeAt(index)
                        layers.add(target, layer)
                    } else {
                        layer.state = layer.state.copy(groupId = next)
                    }
                }
                else -> {
                    layers.removeAt(index)
                    layers.add(index + step, layer)
                }
            }
        }
    }

    /** Puts a layer in a new folder. Folders can't go inside other folders. */
    fun createGroup(index: Int = activeLayerIndex): Boolean {
        val layer = layers.getOrNull(index) ?: return false
        if (layer.state.groupId != null) return false
        val used = groups.map { it.name }.toSet()
        val group = LayerGroup(name = generateSequence(1) { it + 1 }.map { "Folder $it" }.first { it !in used })
        return changeStructure("New Folder") {
            groups.add(group)
            layer.state = layer.state.copy(groupId = group.id)
        }
    }

    /** Removes a folder but keeps its layers. */
    fun ungroup(groupId: String): Boolean = changeStructure("Ungroup") {
        layers.filter { it.state.groupId == groupId }.forEach { it.state = it.state.copy(groupId = null) }
        groups.removeAll { it.id == groupId }
    }

    fun updateGroup(groupId: String, transform: (LayerGroup) -> LayerGroup) {
        val i = groups.indexOfFirst { it.id == groupId }
        if (i < 0) return
        groups[i] = transform(groups[i])
        rebuildComposite()
    }

    fun mergeLayerDown(index: Int = activeLayerIndex): Boolean {
        if (index <= 0 || index !in layers.indices) return false
        val top = layers[index]
        val bottom = layers[index - 1]
        if (!isShown(bottom) || bottom.state.locked || top.state.locked) return false
        if (bottom.state.groupId != top.state.groupId) return false
        val bottomState = bottom.state
        val bottomBefore = bottom.copyBitmap()
        val bottomMaskBefore = bottom.copyMaskBitmap()
        val topSnapshot = top.copyBitmap()
        val topMaskSnapshot = top.copyMaskBitmap()

        // Bake the lower layer's own opacity, mask and effects in first, so the picture looks the same afterwards
        val merged = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val mc = Canvas(merged)
        val bottomPaint = Paint().apply { alpha = (bottomState.opacity.coerceIn(0f, 1f) * 255f).toInt() }
        val showTop = top.state.visible && top.state.opacity > 0f
        val renderedTop = if (showTop) renderLayerWithMaskAndEffects(top) else null
        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (top.state.opacity.coerceIn(0f, 1f) * 255f).toInt()
            blendMode = top.state.blendMode.androidBlendMode
        }
        if (top.state.clippingMask) {
            // Clipped layers share the lower layer's shape and opacity
            val group = mc.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), bottomPaint)
            drawLayerContentUnblended(mc, bottom, 0f, 0f, width.toFloat(), height.toFloat())
            renderedTop?.let { mc.drawBitmap(it, 0f, 0f, topPaint) }
            mc.drawBitmap(bottom.bitmap, 0f, 0f, maskPaint)
            if (bottomState.hasMask && bottomState.maskEnabled) {
                bottom.maskBitmap?.let { mc.drawBitmap(it, 0f, 0f, maskPaint) }
            }
            mc.restoreToCount(group)
        } else {
            val renderedBottom = renderLayerWithMaskAndEffects(bottom)
            mc.drawBitmap(renderedBottom, 0f, 0f, bottomPaint)
            if (renderedBottom !== bottom.bitmap) renderedBottom.recycle()
            renderedTop?.let { mc.drawBitmap(it, 0f, 0f, topPaint) }
        }
        if (renderedTop != null && renderedTop !== top.bitmap) renderedTop.recycle()

        bottom.replaceBitmap(merged)
        bottom.replaceMaskBitmap(null)
        bottom.state = bottomState.copy(opacity = 1f, hasMask = false, editingMask = false, style = LayerStyle(), text = null)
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
                bottomState = bottomState,
                bottomStateAfter = bottom.state,
                bottomBefore = bottomBefore,
                bottomMaskBefore = bottomMaskBefore,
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
        editLayer(layer, "Clear", selectionPath) { it.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR) }
    }

    fun fillLayer(color: Int, index: Int = activeLayerIndex, selectionPath: Path? = null) {
        if (index !in layers.indices) return
        val layer = layers[index]
        if (layer.state.locked) return
        editLayer(layer, "Fill", selectionPath) { c ->
            when {
                layer.isEditingMaskActive -> c.drawColor(maskGray(color), PorterDuff.Mode.SRC)
                layer.state.alphaLock -> c.drawColor(color, BlendMode.SRC_ATOP)
                else -> c.drawColor(color, PorterDuff.Mode.SRC)
            }
        }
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
        val onMask = layer.isEditingMaskActive

        val c1 = when {
            !onMask -> fgColor or 0xFF000000.toInt()
            config.toTransparent -> Color.WHITE
            else -> maskGray(fgColor)
        }
        val c2 = when {
            onMask && config.toTransparent -> 0x00FFFFFF
            onMask -> maskGray(bgColor)
            config.toTransparent -> fgColor and 0x00FFFFFF
            else -> bgColor or 0xFF000000.toInt()
        }
        val dist = hypot(endX - startX, endY - startY).coerceAtLeast(4f)

        val shader = when (config.kind) {
            GradientKind.LINEAR -> LinearGradient(startX, startY, endX, endY, c1, c2, Shader.TileMode.CLAMP)
            GradientKind.RADIAL -> RadialGradient(startX, startY, dist, c1, c2, Shader.TileMode.CLAMP)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        setEditBlend(paint, layer, fgColor)
        if (onMask && !config.toTransparent) paint.blendMode = BlendMode.SRC
        paint.shader = shader
        editLayer(layer, "${config.kind.label} Gradient", selectionPath) {
            it.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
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

        val rect = RectF(min(startX, endX), min(startY, endY), max(startX, endX), max(startY, endY))
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        setEditBlend(fillPaint, layer, fillColor)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = config.strokeWidth.coerceAtLeast(1f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        setEditBlend(strokePaint, layer, strokeColor)

        editLayer(layer, "Draw ${config.kind.label}", selectionPath) { canvas ->
            when (config.kind) {
                ShapeKind.RECTANGLE -> {
                    if (config.fillEnabled) canvas.drawRect(rect, fillPaint)
                    if (config.strokeEnabled) canvas.drawRect(rect, strokePaint)
                }
                ShapeKind.ROUNDED_RECT -> {
                    val r = config.cornerRadius.coerceAtMost(min(rect.width(), rect.height()) * 0.5f)
                    if (config.fillEnabled) canvas.drawRoundRect(rect, r, r, fillPaint)
                    if (config.strokeEnabled) canvas.drawRoundRect(rect, r, r, strokePaint)
                }
                ShapeKind.ELLIPSE -> {
                    if (config.fillEnabled) canvas.drawOval(rect, fillPaint)
                    if (config.strokeEnabled) canvas.drawOval(rect, strokePaint)
                }
                ShapeKind.TRIANGLE, ShapeKind.POLYGON, ShapeKind.STAR -> {
                    val shapePath = buildShapePath(rect, config)
                    if (config.fillEnabled) canvas.drawPath(shapePath, fillPaint)
                    if (config.strokeEnabled) canvas.drawPath(shapePath, strokePaint)
                }
                ShapeKind.LINE -> {
                    setEditBlend(strokePaint, layer, fillColor)
                    canvas.drawLine(startX, startY, endX, endY, strokePaint)
                }
                ShapeKind.ARROW -> {
                    setEditBlend(strokePaint, layer, fillColor)
                    canvas.drawLine(startX, startY, endX, endY, strokePaint)
                    val angle = atan2((endY - startY).toDouble(), (endX - startX).toDouble())
                    val headLen = max(24f, config.strokeWidth * 4.2f)
                    val spread = Math.toRadians(28.0)
                    val x1 = endX - headLen * cos(angle - spread).toFloat()
                    val y1 = endY - headLen * sin(angle - spread).toFloat()
                    val x2 = endX - headLen * cos(angle + spread).toFloat()
                    val y2 = endY - headLen * sin(angle + spread).toFloat()
                    canvas.drawLine(endX, endY, x1, y1, strokePaint)
                    canvas.drawLine(endX, endY, x2, y2, strokePaint)
                }
            }
        }
    }

    fun strokeVectorPath(path: Path, color: Int, strokeWidthPx: Float, selectionPath: Path?) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible || path.isEmpty) return

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx.coerceIn(1f, 220f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        setEditBlend(paint, layer, color)
        editLayer(layer, "Stroke Pen Path", selectionPath) { it.drawPath(path, paint) }
    }

    fun fillVectorPath(path: Path, color: Int, selectionPath: Path?) {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible || path.isEmpty) return

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        setEditBlend(paint, layer, color)
        editLayer(layer, "Fill Pen Path", selectionPath) { it.drawPath(path, paint) }
    }

    fun magicEraseAt(x: Int, y: Int, tolerance: Float, selectionPath: Path? = null): Boolean =
        floodRegion(x, y, Color.TRANSPARENT, erase = true, tolerance, selectionPath, "Magic Eraser")

    fun floodFillActiveLayer(x: Int, y: Int, fillColor: Int, tolerance: Float, selectionPath: Path? = null): Boolean {
        val onMask = activeLayer.isEditingMaskActive
        val hides = onMask && luminance(fillColor) < 0.5f
        return floodRegion(x, y, if (onMask) Color.WHITE else fillColor, erase = hides, tolerance, selectionPath, "Flood Fill")
    }

    private fun floodRegion(
        x: Int,
        y: Int,
        color: Int,
        erase: Boolean,
        tolerance: Float,
        selectionPath: Path?,
        label: String
    ): Boolean {
        val layer = activeLayer
        if (layer.state.locked || !layer.state.visible) return false
        val onMask = layer.isEditingMaskActive
        val bitmap = if (onMask) layer.maskBitmap ?: return false else layer.bitmap
        val canvas = if (onMask) layer.maskCanvas ?: return false else layer.canvas
        beginStrokeUndoCapture()
        val dirtyRect = FloodFillEngine.floodFill(
            bitmap = bitmap,
            startX = x,
            startY = y,
            fillColor = color,
            tolerance = tolerance,
            alphaLock = !onMask && layer.state.alphaLock,
            erase = erase
        )
        if (dirtyRect == null || dirtyRect.isEmpty) {
            cancelStrokeUndoCapture()
            return false
        }
        val backup = strokeBackupBitmap
        if (backup != null && selectionPath != null && !selectionPath.isEmpty) {
            // Put back everything outside the selection
            val sc = canvas.save()
            canvas.clipOutPath(selectionPath)
            canvas.drawBitmap(backup, 0f, 0f, replacePaint)
            canvas.restoreToCount(sc)
        }
        commitStrokeUndoCapture(dirtyRect, label = label)
        rebuildComposite(dirtyRect)
        return true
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
        val data = TextLayerData(
            clean, color or 0xFF000000.toInt(), config, matrixValues(Matrix().apply { setTranslate(x, y) })
        )
        val insertIdx = (activeLayerIndex + 1).coerceIn(0, layers.size)
        val state = LayerState(name = data.layerName, groupId = joinFolderAt(insertIdx - 1), text = data)
        val newLayer = DrawingLayer(state, renderText(data))
        layers.add(insertIdx, newLayer)
        activeLayerIndex = insertIdx
        pushHistory(HistoryAction.LayerAdded("Type Layer", insertIdx, newLayer.state, newLayer.copyBitmap(), null))
        rebuildComposite()
        return newLayer
    }

    /** Changes the words, color or style of a text layer that hasn't been painted on. */
    fun editTextLayer(layerId: String, text: String, color: Int, config: TextToolConfig): Boolean {
        val layer = findLayerById(layerId) ?: return false
        val old = layer.state.text ?: return false
        val clean = text.trim()
        if (clean.isEmpty() || layer.state.locked) return false
        val data = old.copy(text = clean, color = color or 0xFF000000.toInt(), config = config)
        val before = layer.copyBitmap()
        layer.replaceBitmap(renderText(data))
        recordChange("Edit Text", layer, before, textAfter = data)
        rebuildComposite()
        return true
    }

    /** The topmost visible text layer under a point, or -1. */
    fun findTextLayerAt(x: Float, y: Float): Int = layers.indices.reversed().firstOrNull { i ->
        val data = layers[i].state.text
        if (data == null || !isShown(layers[i])) return@firstOrNull false
        val inverse = Matrix()
        if (!matrixOf(data).invert(inverse)) return@firstOrNull false
        val p = floatArrayOf(x, y)
        inverse.mapPoints(p)
        val paint = textPaint(data)
        val lines = data.text.split("\n")
        val pad = paint.textSize * 0.2f
        p[0] >= -pad && p[0] <= lines.maxOf { paint.measureText(it) } + pad &&
            p[1] >= paint.ascent() - pad && p[1] <= paint.descent() + (lines.size - 1) * paint.fontSpacing + pad
    } ?: -1

    private fun textPaint(data: TextLayerData): Paint {
        val family = when (data.config.fontStyle) {
            TextFontStyle.SANS -> Typeface.SANS_SERIF
            TextFontStyle.SERIF -> Typeface.SERIF
            TextFontStyle.MONO -> Typeface.MONOSPACE
        }
        val style = when {
            data.config.bold && data.config.italic -> Typeface.BOLD_ITALIC
            data.config.bold -> Typeface.BOLD
            data.config.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = data.color
            textSize = data.config.sizePx.coerceIn(16f, 480f)
            typeface = Typeface.create(family, style)
        }
    }

    private fun renderText(data: TextLayerData): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = textPaint(data)
        c.concat(matrixOf(data))
        data.text.split("\n").forEachIndexed { i, line -> c.drawText(line, 0f, i * paint.fontSpacing, paint) }
        return bmp
    }

    private fun matrixOf(data: TextLayerData) = Matrix().apply { setValues(data.matrix.toFloatArray()) }

    private fun matrixValues(m: Matrix): List<Float> = FloatArray(9).also { m.getValues(it) }.toList()

    /** The same text after the layer was moved, turned or resized by [m]. */
    private fun TextLayerData.movedBy(m: Matrix): TextLayerData =
        copy(matrix = matrixValues(matrixOf(this).apply { postConcat(m) }))

    private fun setLayerText(layer: DrawingLayer, data: TextLayerData?) {
        val old = layer.state.text
        val rename = data != null && old != null && layer.state.name == old.layerName
        layer.state = layer.state.copy(text = data, name = if (rename) data!!.layerName else layer.state.name)
    }

    fun applyLayerTransform(matrix: Matrix, selectionPath: Path?, layerId: String = activeLayer.state.id) {
        val layer = findLayerById(layerId) ?: return
        if (layer.state.locked) return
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

        // Moved text can still be edited, but moving only part of it turns it into pixels
        val movedText = if (selectionPath == null || selectionPath.isEmpty) layer.state.text?.movedBy(matrix) else null
        recordChange("Transform", layer, before, textAfter = movedText)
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
            val offset = Matrix().apply { setTranslate(-r.left.toFloat(), -r.top.toFloat()) }
            DrawingLayer(l.state.copy(text = l.state.text?.movedBy(offset)), newBmp, newMask)
        }
        return CanvasDocument(
            id = id,
            title = title,
            width = r.width(),
            height = r.height(),
            backgroundColor = backgroundColor,
            backgroundVisible = backgroundVisible,
            initialLayers = croppedLayers,
            initialGroups = groups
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
            DrawingLayer(l.state.copy(text = l.state.text?.movedBy(m)), nb, nm)
        }
        return CanvasDocument(
            id = id,
            title = title,
            width = newW,
            height = newH,
            backgroundColor = backgroundColor,
            backgroundVisible = backgroundVisible,
            initialLayers = rotatedLayers,
            initialGroups = groups
        )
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
            layer.state = layer.state.copy(text = layer.state.text?.movedBy(matrix))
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
                    if (!action.isMask) setLayerText(layer, action.textBefore)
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
            is HistoryAction.StructureChanged -> applyStructure(action.before)
            is HistoryAction.LayerMergedDown -> {
                val bottomIdx = (action.topIndex - 1).coerceIn(0, layers.lastIndex)
                layers[bottomIdx].replaceBitmap(action.bottomBefore.copy(Bitmap.Config.ARGB_8888, true))
                layers[bottomIdx].replaceMaskBitmap(action.bottomMaskBefore?.copy(Bitmap.Config.ARGB_8888, true))
                layers[bottomIdx].state = action.bottomState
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
                    if (!action.isMask) setLayerText(layer, action.textAfter)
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
            is HistoryAction.StructureChanged -> applyStructure(action.after)
            is HistoryAction.LayerMergedDown -> {
                val bottomIdx = (action.topIndex - 1).coerceIn(0, layers.lastIndex)
                layers[bottomIdx].replaceBitmap(action.bottomAfter.copy(Bitmap.Config.ARGB_8888, true))
                layers[bottomIdx].replaceMaskBitmap(null)
                layers[bottomIdx].state = action.bottomStateAfter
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

        var start = 0
        while (start < layers.size) {
            val groupId = layers[start].state.groupId
            var end = start
            while (end + 1 < layers.size && layers[end + 1].state.groupId == groupId) end++
            val group = groupOf(layers[start])
            if (group == null || (group.visible && group.opacity >= 1f)) {
                renderLayerRange(target, start, end, left, top, right, bottom)
            } else if (group.visible && group.opacity > 0f) {
                val sc = target.saveLayerAlpha(left, top, right, bottom, (group.opacity * 255f).toInt())
                renderLayerRange(target, start, end, left, top, right, bottom)
                target.restoreToCount(sc)
            }
            start = end + 1
        }
    }

    private fun renderLayerRange(
        target: Canvas, first: Int, last: Int, left: Float, top: Float, right: Float, bottom: Float
    ) {
        var i = first
        while (i <= last) {
            val base = layers[i]
            var clipEnd = i
            while (clipEnd + 1 <= last && layers[clipEnd + 1].state.clippingMask) {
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
        if (action is HistoryAction.PixelPatch && !action.isMask) {
            findLayerById(action.layerId)?.let {
                action.textBefore = it.state.text
                setLayerText(it, action.textAfter)
            }
        }
        clearRedo()
        dropNextDocument()
        undoStack.addLast(action)
        var bytes = undoStack.sumOf { it.sizeBytes }
        while (undoStack.size > maxHistorySteps ||
            (undoStack.size > MIN_HISTORY_STEPS && bytes > maxHistoryBytes)
        ) {
            val oldest = undoStack.removeFirst()
            bytes -= oldest.sizeBytes
            oldest.recycle()
            // Older steps are gone, so jumping back past them would silently lose work
            dropPreviousDocument()
        }
    }

    fun recycle() {
        if (isRecycled) return
        isRecycled = true
        dropPreviousDocument()
        dropNextDocument()
        previewOverrideLayerId = null
        previewOverrideBitmap?.let { if (!it.isRecycled) it.recycle() }
        previewOverrideBitmap = null
        while (undoStack.isNotEmpty()) undoStack.removeFirst().recycle()
        clearRedo()
        strokeBackupBitmap?.let { if (!it.isRecycled) it.recycle() }
        strokeBackupBitmap = null
        if (!historySnapshotBitmap.isRecycled) historySnapshotBitmap.recycle()
        layers.forEach { it.recycle() }
        layers.clear()
        if (!compositeBitmap.isRecycled) compositeBitmap.recycle()
    }

    companion object {
        private const val MIN_HISTORY_STEPS = 3

        /** Undo memory limit. The app sets this from the tablet's RAM at startup. */
        var maxHistoryBytes: Long = 192L * 1024 * 1024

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
