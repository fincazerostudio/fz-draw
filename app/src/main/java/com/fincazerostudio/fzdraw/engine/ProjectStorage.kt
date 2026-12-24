package com.fincazerostudio.fzdraw.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.fincazerostudio.fzdraw.model.BrushKind
import com.fincazerostudio.fzdraw.model.BrushPreset
import com.fincazerostudio.fzdraw.model.ColorPalette
import com.fincazerostudio.fzdraw.model.DefaultPalettes
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerGroup
import com.fincazerostudio.fzdraw.model.LayerState
import com.fincazerostudio.fzdraw.model.LayerStyle
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.StudioPreferences
import com.fincazerostudio.fzdraw.model.TextFontStyle
import com.fincazerostudio.fzdraw.model.TextLayerData
import com.fincazerostudio.fzdraw.model.TextToolConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

enum class ExportImageFormat(val label: String, val ext: String, val mime: String) {
    PNG("PNG", "png", "image/png"),
    PNG_TRANSPARENT("Transparent PNG", "png", "image/png"),
    JPG("JPG", "jpg", "image/jpeg"),
    WEBP("WebP", "webp", "image/webp")
}

/**
 * 100% local, offline-only project storage, custom brush & tip storage, MediaStore exporter (PNG/JPG/WebP/PSD),
 * and zero-permission Android document/photo/.ABR importer.
 */
class ProjectStorage(private val context: Context) {

    private val projectsRoot: File
        get() = File(context.filesDir, "projects").apply { mkdirs() }

    private val prefsFile: File
        get() = File(context.filesDir, "preferences.json")

    private val palettesFile: File
        get() = File(context.filesDir, "palettes.json")

    private val customBrushesFile: File
        get() = File(context.filesDir, "custom_brushes.json")

    private val brushTipsDir: File
        get() = File(context.filesDir, "brush_tips").apply { mkdirs() }

    suspend fun listProjects(): List<ProjectSummary> = withContext(Dispatchers.IO) {
        val dirs = projectsRoot.listFiles { f -> f.isDirectory } ?: return@withContext emptyList()
        val summaries = mutableListOf<ProjectSummary>()
        for (dir in dirs) {
            val manifestFile = File(dir, "manifest.json")
            if (!manifestFile.exists()) continue
            try {
                val json = JSONObject(manifestFile.readText())
                val thumbFile = File(dir, "thumbnail.jpg")
                summaries.add(
                    ProjectSummary(
                        id = json.optString("id", dir.name),
                        title = json.optString("title", "Untitled Artwork"),
                        width = json.optInt("width", 2560),
                        height = json.optInt("height", 1600),
                        layerCount = json.optJSONArray("layers")?.length() ?: 1,
                        updatedAt = json.optLong("updatedAt", manifestFile.lastModified()),
                        thumbnailPath = if (thumbFile.exists()) thumbFile.absolutePath else null,
                        backgroundColor = json.optInt("backgroundColor", Color.WHITE)
                    )
                )
            } catch (_: Exception) {
            }
        }
        summaries.sortedByDescending { it.updatedAt }
    }

    /**
     * Saves [doc]. Call from the main thread: each layer is copied there, one at a time, and the copy is
     * written on a background thread, so drawing can continue and only one extra layer is held in memory.
     * Returns null, leaving the saved manifest alone, if the document was closed or kept changing.
     */
    suspend fun saveDocument(doc: CanvasDocument): ProjectSummary? = storageMutex.withLock {
        repeat(3) {
            if (doc.isRecycled || doc.layers.isEmpty()) return@withLock null
            trySaveDocument(doc)?.let { summary -> return@withLock summary }
        }
        null
    }

    private suspend fun trySaveDocument(doc: CanvasDocument): ProjectSummary? {
        val dir = File(projectsRoot, doc.id)
        val savedIds = HashSet<String>()

        for (layer in doc.layers.toList()) {
            if (doc.isRecycled || layer !in doc.layers) return null
            val id = layer.state.id
            savedIds.add(id)
            val pixels = layer.copyBitmap()
            val mask = if (layer.state.hasMask) layer.copyMaskBitmap() else null
            withContext(Dispatchers.IO) {
                try {
                    dir.mkdirs()
                    writeAtomically(File(dir, "layer_$id.png")) { compressOrThrow(pixels, Bitmap.CompressFormat.PNG, 100, it) }
                    if (mask != null) {
                        writeAtomically(File(dir, "mask_$id.png")) { compressOrThrow(mask, Bitmap.CompressFormat.PNG, 100, it) }
                    }
                } finally {
                    pixels.recycle()
                    mask?.recycle()
                }
            }
        }

        // If layers were added or removed meanwhile, start over so the manifest always matches the files
        if (doc.isRecycled || doc.layers.map { it.state.id }.toSet() != savedIds) return null

        val now = System.currentTimeMillis()
        val layersArray = JSONArray()
        val maskIds = HashSet<String>()
        for (layer in doc.layers) {
            val st = layer.state
            val hasMask = st.hasMask && layer.maskBitmap != null
            if (hasMask) maskIds.add(st.id)
            layersArray.put(
                JSONObject().apply {
                    put("id", st.id)
                    put("name", st.name)
                    put("visible", st.visible)
                    put("opacity", st.opacity.toDouble())
                    put("blendMode", st.blendMode.name)
                    put("alphaLock", st.alphaLock)
                    put("clippingMask", st.clippingMask)
                    put("locked", st.locked)
                    put("hasMask", hasMask)
                    put("maskEnabled", st.maskEnabled)
                    put("style", serializeStyle(st.style))
                    if (st.groupId != null) put("groupId", st.groupId)
                    if (st.text != null) put("text", serializeText(st.text))
                }
            )
        }
        val manifest = JSONObject().apply {
            put("id", doc.id)
            put("title", doc.title)
            put("width", doc.width)
            put("height", doc.height)
            put("backgroundColor", doc.backgroundColor)
            put("backgroundVisible", doc.backgroundVisible)
            put("updatedAt", now)
            put("layers", layersArray)
            val used = doc.layers.mapNotNull { it.state.groupId }.toSet()
            put("groups", JSONArray().apply {
                doc.groups.filter { it.id in used }.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("name", g.name)
                        put("visible", g.visible)
                        put("opacity", g.opacity.toDouble())
                        put("collapsed", g.collapsed)
                    })
                }
            })
        }
        val summary = ProjectSummary(
            id = doc.id,
            title = doc.title,
            width = doc.width,
            height = doc.height,
            layerCount = doc.layers.size,
            updatedAt = now,
            thumbnailPath = File(dir, "thumbnail.jpg").absolutePath,
            backgroundColor = doc.backgroundColor
        )
        val thumbnail = renderThumbnail(doc)

        withContext(Dispatchers.IO) {
            try {
                writeAtomically(File(dir, "thumbnail.jpg")) { compressOrThrow(thumbnail, Bitmap.CompressFormat.JPEG, 88, it) }
            } finally {
                thumbnail.recycle()
            }
            writeAtomically(File(dir, "manifest.json")) { it.write(manifest.toString(2).toByteArray()) }

            // Only after the new manifest is safely on disk: remove files it no longer mentions
            dir.listFiles()?.forEach { file ->
                val name = file.name
                val stale = name.endsWith(".png") && when {
                    name.startsWith("layer_") -> name.removePrefix("layer_").removeSuffix(".png") !in savedIds
                    name.startsWith("mask_") -> name.removePrefix("mask_").removeSuffix(".png") !in maskIds
                    else -> false
                }
                if (stale) file.delete()
            }
        }
        return summary
    }

    private fun renderThumbnail(doc: CanvasDocument): Bitmap {
        val maxThumbDim = 560f
        val scale = min(maxThumbDim / doc.width, maxThumbDim / doc.height).coerceAtMost(1f)
        val tw = max(1, (doc.width * scale).toInt())
        val th = max(1, (doc.height * scale).toInt())
        val thumb = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(thumb)
        canvas.drawColor(doc.backgroundColor or 0xFF000000.toInt())
        canvas.drawBitmap(doc.compositeBitmap, null, Rect(0, 0, tw, th), Paint(Paint.FILTER_BITMAP_FLAG))
        return thumb
    }

    private fun compressOrThrow(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int, out: OutputStream) {
        if (!bitmap.compress(format, quality, out)) throw IOException("Could not write image (is storage full?)")
    }

    /** Writes to a temporary file first, so a crash or full disk can never leave a half-written original. */
    private fun writeAtomically(target: File, write: (OutputStream) -> Unit) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                write(out)
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) throw IOException("Could not replace ${target.name}")
        } finally {
            tmp.delete()
        }
    }

    suspend fun loadDocument(projectId: String): CanvasDocument? = storageMutex.withLock { readDocument(projectId) }

    private suspend fun readDocument(projectId: String): CanvasDocument? = withContext(Dispatchers.IO) {
        val dir = File(projectsRoot, projectId)
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.exists()) return@withContext null

        val json = JSONObject(manifestFile.readText())
        val width = json.optInt("width", 2560).coerceIn(1, 4096)
        val height = json.optInt("height", 1600).coerceIn(1, 4096)
        val title = json.optString("title", "Untitled Artwork")
        val bgColor = json.optInt("backgroundColor", Color.WHITE)
        val bgVisible = json.optBoolean("backgroundVisible", true)

        val layersJson = json.optJSONArray("layers") ?: JSONArray()
        val loadedLayers = mutableListOf<DrawingLayer>()
        val damaged = mutableListOf<String>()
        val opts = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        for (i in 0 until layersJson.length()) {
            val lObj = layersJson.getJSONObject(i)
            val hasMask = lObj.optBoolean("hasMask", false)
            val id = lObj.optString("id", UUID.randomUUID().toString())
            val maskFile = File(dir, "mask_$id.png")
            val layerName = lObj.optString("name", "Layer ${i + 1}")
            val decodedMask = if (hasMask) decodeFittedBitmap(maskFile, width, height, opts) else null
            val layerFile = File(dir, "layer_$id.png")
            val decodedLayer = decodeFittedBitmap(layerFile, width, height, opts)
            if (decodedLayer == null || (hasMask && decodedMask == null)) {
                damaged.add(layerName)
                // Keep the unreadable file aside so the next save can't overwrite it
                if (decodedLayer == null) keepDamagedCopy(layerFile)
                if (hasMask && decodedMask == null) keepDamagedCopy(maskFile)
            }

            val state = LayerState(
                id = id,
                name = layerName,
                visible = lObj.optBoolean("visible", true),
                opacity = lObj.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                blendMode = LayerBlendMode.fromName(lObj.optString("blendMode", "NORMAL")),
                alphaLock = lObj.optBoolean("alphaLock", false),
                clippingMask = lObj.optBoolean("clippingMask", false),
                locked = lObj.optBoolean("locked", false),
                hasMask = decodedMask != null,
                maskEnabled = lObj.optBoolean("maskEnabled", true),
                editingMask = false,
                style = parseStyle(lObj.optJSONObject("style")),
                groupId = lObj.optString("groupId").ifEmpty { null },
                // Without its own pixels, text would show up blank, so only keep it if they loaded
                text = if (decodedLayer != null) parseText(lObj.optJSONObject("text")) else null
            )
            val bmp = decodedLayer ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            loadedLayers.add(DrawingLayer(state, bmp, decodedMask))
        }

        CanvasDocument(
            id = projectId,
            title = title,
            width = width,
            height = height,
            backgroundColor = bgColor,
            backgroundVisible = bgVisible,
            initialLayers = loadedLayers.ifEmpty { null },
            initialGroups = parseGroups(json.optJSONArray("groups"))
        ).apply { damagedLayerNames = damaged }
    }

    suspend fun decodeBitmapFromUri(uri: Uri, maxDim: Int = 3072): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inMutable = true
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@withContext null
            applyPhotoOrientation(decoded, uri)
        } catch (_: Exception) {
            null
        }
    }

    /** Cameras often store photos sideways plus a "turn me" note (EXIF). This follows that note. */
    private fun applyPhotoOrientation(bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: IOException) {
            null // Not every image type carries EXIF data
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(270f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(270f)
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        if (turned === bitmap) return bitmap
        bitmap.recycle()
        if (turned.isMutable) return turned
        return turned.copy(Bitmap.Config.ARGB_8888, true).also { turned.recycle() }
    }

    suspend fun importPsdFromUri(uri: Uri, title: String = "Imported PSD"): Result<CanvasDocument> =
        withContext(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Cannot open file"))
                stream.use { Result.success(PsdCodec.readPsd(it, fallbackTitle = title)) }
            } catch (e: Exception) {
                Result.failure(e)
            } catch (e: OutOfMemoryError) {
                Result.failure(IOException("not enough memory for this file", e))
            }
        }

    suspend fun duplicateProject(projectId: String): ProjectSummary? = storageMutex.withLock { duplicateProjectFiles(projectId) }

    private suspend fun duplicateProjectFiles(projectId: String): ProjectSummary? = withContext(Dispatchers.IO) {
        val srcDir = File(projectsRoot, projectId)
        val manifestFile = File(srcDir, "manifest.json")
        if (!manifestFile.exists()) return@withContext null

        val newId = UUID.randomUUID().toString()
        val dstDir = File(projectsRoot, newId).apply { mkdirs() }
        srcDir.listFiles()?.forEach { file ->
            if (file.isFile) file.copyTo(File(dstDir, file.name), overwrite = true)
        }
        val json = JSONObject(manifestFile.readText())
        val newTitle = "${json.optString("title", "Artwork")} Copy"
        val now = System.currentTimeMillis()
        json.put("id", newId)
        json.put("title", newTitle)
        json.put("updatedAt", now)
        File(dstDir, "manifest.json").writeText(json.toString(2))

        ProjectSummary(
            id = newId,
            title = newTitle,
            width = json.optInt("width", 2560),
            height = json.optInt("height", 1600),
            layerCount = json.optJSONArray("layers")?.length() ?: 1,
            updatedAt = now,
            thumbnailPath = File(dstDir, "thumbnail.jpg").takeIf { it.exists() }?.absolutePath,
            backgroundColor = json.optInt("backgroundColor", Color.WHITE)
        )
    }

    suspend fun renameProject(projectId: String, newTitle: String) = storageMutex.withLock { renameProjectFiles(projectId, newTitle) }

    private suspend fun renameProjectFiles(projectId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val manifestFile = File(File(projectsRoot, projectId), "manifest.json")
        if (!manifestFile.exists()) return@withContext
        val json = JSONObject(manifestFile.readText())
        json.put("title", newTitle.trim().ifEmpty { "Untitled Artwork" })
        json.put("updatedAt", System.currentTimeMillis())
        writeAtomically(manifestFile) { it.write(json.toString(2).toByteArray()) }
    }

    suspend fun deleteProject(projectId: String) = storageMutex.withLock { deleteProjectFiles(projectId) }

    private suspend fun deleteProjectFiles(projectId: String) = withContext(Dispatchers.IO) {
        File(projectsRoot, projectId).deleteRecursively()
    }

    suspend fun exportImageToGallery(
        doc: CanvasDocument,
        format: ExportImageFormat
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeTitle = doc.title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().ifEmpty { "FZDraw" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "${safeTitle}_$stamp.${format.ext}"

            val includeBg = if (format == ExportImageFormat.PNG_TRANSPARENT) false else doc.backgroundVisible
            val exportBmp = doc.exportFlattenedBitmap(includeBackground = includeBg)
            val compressFmt = when (format) {
                ExportImageFormat.PNG, ExportImageFormat.PNG_TRANSPARENT -> Bitmap.CompressFormat.PNG
                ExportImageFormat.JPG -> Bitmap.CompressFormat.JPEG
                ExportImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
            }
            val quality = if (compressFmt == Bitmap.CompressFormat.PNG) 100 else 94
            try {
                writeToMediaStore(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, displayName, format.mime,
                    "${Environment.DIRECTORY_PICTURES}/FZ Draw"
                ) { compressOrThrow(exportBmp, compressFmt, quality, it) }
            } finally {
                exportBmp.recycle()
            }
            Result.success(displayName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Creates a shared file, and removes it again if writing fails so no broken file is left behind. */
    private fun writeToMediaStore(
        collection: Uri,
        displayName: String,
        mime: String,
        relativePath: String,
        write: (OutputStream) -> Unit
    ) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Unable to create $displayName")
        var finished = false
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Unable to open $displayName")
            stream.use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            finished = true
        } finally {
            if (!finished) resolver.delete(uri, null, null)
        }
    }

    suspend fun exportPsdToDownloads(doc: CanvasDocument): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeTitle = doc.title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().ifEmpty { "FZDraw" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "${safeTitle}_$stamp.psd"

            writeToMediaStore(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, displayName, "image/vnd.adobe.photoshop",
                "${Environment.DIRECTORY_DOWNLOADS}/FZ Draw"
            ) { PsdCodec.writePsd(doc, it) }
            Result.success(displayName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun loadPreferences(): StudioPreferences {
        if (!prefsFile.exists()) return StudioPreferences()
        return try {
            val j = JSONObject(prefsFile.readText())
            StudioPreferences(
                handedness = if (j.optString("handedness") == Handedness.LEFT_HANDED.name) {
                    Handedness.LEFT_HANDED
                } else Handedness.RIGHT_HANDED,
                stylusOnlyDrawing = j.optBoolean("stylusOnlyDrawing", true),
                quickShapeEnabled = j.optBoolean("quickShapeEnabled", true),
                showHoverCursor = j.optBoolean("showHoverCursor", true),
                pressureCurve = j.optDouble("pressureCurve", 1.0).toFloat().coerceIn(0.5f, 1.8f),
                gridSpacingPx = j.optInt("gridSpacingPx", 128).coerceIn(32, 512),
                guideOpacity = j.optDouble("guideOpacity", 0.35).toFloat().coerceIn(0.1f, 0.9f),
                colorDropThreshold = j.optDouble("colorDropThreshold", 0.16).toFloat().coerceIn(0.02f, 0.7f),
                simpleMode = j.optBoolean("simpleMode", false),
                recordTimelapse = j.optBoolean("recordTimelapse", true),
                horizonY = j.optDouble("horizonY", 0.42).toFloat().coerceIn(0f, 1f),
                vanishX = j.optDouble("vanishX", 0.5).toFloat().coerceIn(0f, 1f),
                vanishLeftX = j.optDouble("vanishLeftX", -0.25).toFloat().coerceIn(-1f, 0.5f),
                vanishRightX = j.optDouble("vanishRightX", 1.25).toFloat().coerceIn(0.5f, 2f)
            )
        } catch (_: Exception) {
            StudioPreferences()
        }
    }

    fun savePreferences(prefs: StudioPreferences) {
        try {
            val j = JSONObject().apply {
                put("handedness", prefs.handedness.name)
                put("stylusOnlyDrawing", prefs.stylusOnlyDrawing)
                put("quickShapeEnabled", prefs.quickShapeEnabled)
                put("showHoverCursor", prefs.showHoverCursor)
                put("pressureCurve", prefs.pressureCurve.toDouble())
                put("gridSpacingPx", prefs.gridSpacingPx)
                put("guideOpacity", prefs.guideOpacity.toDouble())
                put("colorDropThreshold", prefs.colorDropThreshold.toDouble())
                put("simpleMode", prefs.simpleMode)
                put("recordTimelapse", prefs.recordTimelapse)
                put("horizonY", prefs.horizonY.toDouble())
                put("vanishX", prefs.vanishX.toDouble())
                put("vanishLeftX", prefs.vanishLeftX.toDouble())
                put("vanishRightX", prefs.vanishRightX.toDouble())
            }
            writeAtomically(prefsFile) { it.write(j.toString(2).toByteArray()) }
        } catch (_: Exception) {
        }
    }

    fun loadPalettes(): List<ColorPalette> {
        if (!palettesFile.exists()) return DefaultPalettes.all
        return try {
            val arr = JSONArray(palettesFile.readText())
            val list = mutableListOf<ColorPalette>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val colorsJson = obj.optJSONArray("colors") ?: JSONArray()
                val colors = mutableListOf<Int>()
                for (c in 0 until colorsJson.length()) colors.add(colorsJson.getInt(c))
                list.add(
                    ColorPalette(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        name = obj.optString("name", "Palette"),
                        colors = colors
                    )
                )
            }
            list.ifEmpty { DefaultPalettes.all }
        } catch (_: Exception) {
            DefaultPalettes.all
        }
    }

    fun savePalettes(palettes: List<ColorPalette>) {
        try {
            val arr = JSONArray()
            for (p in palettes) {
                val colorsArr = JSONArray()
                p.colors.forEach { colorsArr.put(it) }
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("colors", colorsArr)
                })
            }
            writeAtomically(palettesFile) { it.write(arr.toString(2).toByteArray()) }
        } catch (_: Exception) {
        }
    }

    // --- Custom Brushes & .ABR Importer ---

    fun saveBrushTipBitmap(id: String, tipBitmap: Bitmap): String {
        val file = File(brushTipsDir, "tip_$id.png")
        FileOutputStream(file).use { out ->
            tipBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file.absolutePath
    }

    fun deleteBrushTipFile(tipPath: String?) {
        if (tipPath.isNullOrEmpty()) return
        try {
            val f = File(tipPath)
            if (f.exists() && f.parentFile?.absolutePath == brushTipsDir.absolutePath) {
                f.delete()
            }
        } catch (_: Exception) {
        }
    }

    suspend fun importAbrFromUri(uri: Uri): Result<List<BrushPreset>> = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Cannot open .abr file"))
            val samples = stream.use { AbrParser.parseAbrStream(it, maxBrushes = 24) }
            if (samples.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No sampled brush tips found in .abr file"))
            }
            val imported = samples.map { sample ->
                val id = "abr_${UUID.randomUUID().toString().take(8)}"
                val tipBmp = AbrParser.toTipBitmap(sample, targetSize = 160)
                val tipPath = saveBrushTipBitmap(id, tipBmp)
                tipBmp.recycle()
                BrushPreset(
                    id = id,
                    name = sample.name.take(28),
                    category = "Custom",
                    description = "Imported Photoshop .ABR brush tip (${sample.width}×${sample.height})",
                    kind = BrushKind.CUSTOM_SAMPLED,
                    defaultSize = 68f,
                    minSize = 4f,
                    maxSize = 380f,
                    defaultOpacity = 0.92f,
                    flow = 0.85f,
                    spacing = 0.14f,
                    streamline = 0.22f,
                    pressureSizeStrength = 0.72f,
                    pressureOpacityStrength = 0.35f,
                    hardness = 0.90f,
                    customTipPath = tipPath,
                    isCustom = true
                )
            }
            Result.success(imported)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun loadCustomBrushes(): List<BrushPreset> {
        if (!customBrushesFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(customBrushesFile.readText())
            val out = mutableListOf<BrushPreset>()
            for (i in 0 until arr.length()) {
                val j = arr.getJSONObject(i)
                val kindName = j.optString("kind", BrushKind.HARD_ROUND.name)
                val kind = BrushKind.entries.firstOrNull { it.name == kindName } ?: BrushKind.HARD_ROUND
                val tipPath = j.optString("customTipPath", "").takeIf { it.isNotEmpty() && File(it).exists() }
                if (kind == BrushKind.CUSTOM_SAMPLED && tipPath == null) continue
                out.add(
                    BrushPreset(
                        id = j.optString("id", "custom_${UUID.randomUUID().toString().take(8)}"),
                        name = j.optString("name", "Custom Brush"),
                        category = j.optString("category", "Custom"),
                        description = j.optString("description", "Custom brush preset"),
                        kind = kind,
                        defaultSize = j.optDouble("defaultSize", 42.0).toFloat(),
                        minSize = j.optDouble("minSize", 2.0).toFloat(),
                        maxSize = j.optDouble("maxSize", 380.0).toFloat(),
                        defaultOpacity = j.optDouble("defaultOpacity", 0.95).toFloat(),
                        flow = j.optDouble("flow", 0.88).toFloat(),
                        spacing = j.optDouble("spacing", 0.10).toFloat(),
                        streamline = j.optDouble("streamline", 0.25).toFloat(),
                        pressureSizeStrength = j.optDouble("pressureSizeStrength", 0.75).toFloat(),
                        pressureOpacityStrength = j.optDouble("pressureOpacityStrength", 0.25).toFloat(),
                        tiltWidthMultiplier = j.optDouble("tiltWidthMultiplier", 1.25).toFloat(),
                        tiltSoftensOpacity = j.optDouble("tiltSoftensOpacity", 0.0).toFloat(),
                        hardness = j.optDouble("hardness", 0.85).toFloat(),
                        grainAmount = j.optDouble("grainAmount", 0.0).toFloat(),
                        nibAspectRatio = j.optDouble("nibAspectRatio", 1.0).toFloat(),
                        fixedNibAngleDeg = j.optDouble("fixedNibAngleDeg", 0.0).toFloat(),
                        followStrokeDirection = j.optBoolean("followStrokeDirection", false),
                        flipX = j.optBoolean("flipX", false),
                        flipY = j.optBoolean("flipY", false),
                        scatter = j.optDouble("scatter", 0.0).toFloat(),
                        scatterCount = j.optInt("scatterCount", 1).coerceIn(1, 6),
                        sizeJitter = j.optDouble("sizeJitter", 0.0).toFloat(),
                        angleJitter = j.optDouble("angleJitter", 0.0).toFloat(),
                        roundnessJitter = j.optDouble("roundnessJitter", 0.0).toFloat(),
                        fgBgMixJitter = j.optDouble("fgBgMixJitter", 0.0).toFloat(),
                        hueJitter = j.optDouble("hueJitter", 0.0).toFloat(),
                        saturationJitter = j.optDouble("saturationJitter", 0.0).toFloat(),
                        brightnessJitter = j.optDouble("brightnessJitter", 0.0).toFloat(),
                        customTipPath = tipPath,
                        isCustom = true
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCustomBrushes(brushes: List<BrushPreset>) {
        try {
            val arr = JSONArray()
            for (b in brushes) {
                arr.put(JSONObject().apply {
                    put("id", b.id)
                    put("name", b.name)
                    put("category", b.category)
                    put("description", b.description)
                    put("kind", b.kind.name)
                    put("defaultSize", b.defaultSize.toDouble())
                    put("minSize", b.minSize.toDouble())
                    put("maxSize", b.maxSize.toDouble())
                    put("defaultOpacity", b.defaultOpacity.toDouble())
                    put("flow", b.flow.toDouble())
                    put("spacing", b.spacing.toDouble())
                    put("streamline", b.streamline.toDouble())
                    put("pressureSizeStrength", b.pressureSizeStrength.toDouble())
                    put("pressureOpacityStrength", b.pressureOpacityStrength.toDouble())
                    put("tiltWidthMultiplier", b.tiltWidthMultiplier.toDouble())
                    put("tiltSoftensOpacity", b.tiltSoftensOpacity.toDouble())
                    put("hardness", b.hardness.toDouble())
                    put("grainAmount", b.grainAmount.toDouble())
                    put("nibAspectRatio", b.nibAspectRatio.toDouble())
                    put("fixedNibAngleDeg", b.fixedNibAngleDeg.toDouble())
                    put("followStrokeDirection", b.followStrokeDirection)
                    put("flipX", b.flipX)
                    put("flipY", b.flipY)
                    put("scatter", b.scatter.toDouble())
                    put("scatterCount", b.scatterCount)
                    put("sizeJitter", b.sizeJitter.toDouble())
                    put("angleJitter", b.angleJitter.toDouble())
                    put("roundnessJitter", b.roundnessJitter.toDouble())
                    put("fgBgMixJitter", b.fgBgMixJitter.toDouble())
                    put("hueJitter", b.hueJitter.toDouble())
                    put("saturationJitter", b.saturationJitter.toDouble())
                    put("brightnessJitter", b.brightnessJitter.toDouble())
                    if (b.customTipPath != null) put("customTipPath", b.customTipPath)
                })
            }
            writeAtomically(customBrushesFile) { it.write(arr.toString(2).toByteArray()) }
        } catch (_: Exception) {
        }
    }

    private fun keepDamagedCopy(file: File) {
        if (!file.exists()) return
        file.copyTo(File(file.parentFile, "damaged_${System.currentTimeMillis()}_${file.name}"), overwrite = true)
    }

    /** Returns null if the file is missing or can't be read as an image. */
    private fun decodeFittedBitmap(file: File, w: Int, h: Int, opts: BitmapFactory.Options): Bitmap? {
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return when {
            decoded.width != w || decoded.height != h -> {
                val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
                decoded.recycle()
                scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() }
            }
            !decoded.isMutable -> decoded.copy(Bitmap.Config.ARGB_8888, true).also { decoded.recycle() }
            else -> decoded
        }
    }

    // --- Backup, Share, Reference Photo & Time-lapse ---

    /** Saves every drawing, brush and palette to one file the user picked. Returns the number of drawings. */
    suspend fun backUpEverything(target: Uri): Int = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            try {
                val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Can't write to that place")
                out.use { BackupArchive(context.filesDir).write(it) }
            } catch (e: Exception) {
                // Don't leave half a backup behind that looks like a good one
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                throw e
            }
        }
    }

    suspend fun restoreBackup(source: Uri): RestoreResult = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("Can't open that file")
            input.use { BackupArchive(context.filesDir).restore(it) }
        }
    }

    /** Writes a copy other apps may read, just for the app the user picks in the share sheet. */
    suspend fun prepareShare(doc: CanvasDocument, asPsd: Boolean): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
        val title = doc.title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().take(60).ifEmpty { "FZ Draw" }
        val file = File(dir, if (asPsd) "$title.psd" else "$title.png")
        FileOutputStream(file).use { out ->
            if (asPsd) {
                PsdCodec.writePsd(doc, out)
            } else {
                val flat = doc.exportFlattenedBitmap(includeBackground = doc.backgroundVisible)
                try { compressOrThrow(flat, Bitmap.CompressFormat.PNG, 100, out) } finally { flat.recycle() }
            }
        }
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /**
     * Runs [block] in a project's folder on a background thread, or returns null if it was deleted.
     * The lock is taken and released there too, so a busy screen can't hold up other saves.
     */
    private suspend fun <T> inProject(projectId: String, block: (File) -> T): T? = withContext(Dispatchers.IO) {
        storageMutex.withLock {
            File(projectsRoot, projectId).takeIf { it.isDirectory }?.let(block)
        }
    }

    suspend fun saveReference(projectId: String, photo: Bitmap?) {
        inProject(projectId) { dir ->
            val file = File(dir, "reference.png")
            if (photo == null) file.delete()
            else writeAtomically(file) { compressOrThrow(photo, Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    suspend fun loadReference(projectId: String): Bitmap? =
        inProject(projectId) { BitmapFactory.decodeFile(File(it, "reference.png").absolutePath) }

    /** Takes ownership of [frame]. */
    suspend fun addTimelapseFrame(projectId: String, frame: Bitmap) {
        try {
            inProject(projectId) { Timelapse.addFrame(it, frame) }
        } finally {
            frame.recycle()
        }
    }

    suspend fun timelapseFrames(projectId: String): List<File> = inProject(projectId) { Timelapse.frames(it) } ?: emptyList()

    suspend fun eraseTimelapse(projectId: String) {
        inProject(projectId) { Timelapse.erase(it) }
    }

    /** Makes an MP4 in Movies/FZ Draw and returns its name. */
    suspend fun exportTimelapse(projectId: String, title: String): String = withContext(Dispatchers.IO) {
        // Copy the frames first, so drawing and saving can go on while the video is being made
        val work = File(context.cacheDir, "timelapse_export").apply { deleteRecursively(); mkdirs() }
        try {
            inProject(projectId) { dir -> Timelapse.frames(dir).forEach { it.copyTo(File(work, it.name)) } }
            val frames = work.listFiles()?.sortedBy { it.name } ?: emptyList()
            val video = File(work, "video.mp4")
            Timelapse.encodeVideo(frames, video)
            val safe = title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().ifEmpty { "FZDraw" }
            val name = "${safe}_timelapse_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.mp4"
            writeToMediaStore(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, name, "video/mp4", "${Environment.DIRECTORY_MOVIES}/FZ Draw"
            ) { out -> video.inputStream().use { it.copyTo(out) } }
            name
        } finally {
            work.deleteRecursively()
        }
    }

    private fun parseGroups(arr: JSONArray?): List<LayerGroup> =
        (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }.map { g ->
            LayerGroup(
                id = g.optString("id"),
                name = g.optString("name", "Folder"),
                visible = g.optBoolean("visible", true),
                opacity = g.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                collapsed = g.optBoolean("collapsed", false)
            )
        }

    private fun serializeText(t: TextLayerData): JSONObject = JSONObject().apply {
        put("text", t.text)
        put("color", t.color)
        put("font", t.config.fontStyle.name)
        put("size", t.config.sizePx.toDouble())
        put("bold", t.config.bold)
        put("italic", t.config.italic)
        put("matrix", JSONArray(t.matrix.map { it.toDouble() }))
    }

    private fun parseText(o: JSONObject?): TextLayerData? {
        val m = o?.optJSONArray("matrix") ?: return null
        val matrix = (0 until m.length()).map { m.optDouble(it, Double.NaN).toFloat() }
        if (matrix.size != 9 || matrix.any { !it.isFinite() } || o.optString("text").isEmpty()) return null
        return TextLayerData(
            text = o.optString("text"),
            color = o.optInt("color", Color.BLACK),
            config = TextToolConfig(
                fontStyle = TextFontStyle.entries.firstOrNull { it.name == o.optString("font") } ?: TextFontStyle.SANS,
                sizePx = o.optDouble("size", 96.0).toFloat(),
                bold = o.optBoolean("bold", false),
                italic = o.optBoolean("italic", false)
            ),
            matrix = matrix
        )
    }

    private fun serializeStyle(s: LayerStyle): JSONObject = JSONObject().apply {
        put("dropShadowEnabled", s.dropShadowEnabled)
        put("dropShadowColor", s.dropShadowColor)
        put("dropShadowOpacity", s.dropShadowOpacity.toDouble())
        put("dropShadowBlur", s.dropShadowBlur.toDouble())
        put("dropShadowOffsetX", s.dropShadowOffsetX.toDouble())
        put("dropShadowOffsetY", s.dropShadowOffsetY.toDouble())
        put("strokeEnabled", s.strokeEnabled)
        put("strokeColor", s.strokeColor)
        put("strokeWidth", s.strokeWidth.toDouble())
        put("outerGlowEnabled", s.outerGlowEnabled)
        put("outerGlowColor", s.outerGlowColor)
        put("outerGlowRadius", s.outerGlowRadius.toDouble())
        put("outerGlowOpacity", s.outerGlowOpacity.toDouble())
        put("innerShadowEnabled", s.innerShadowEnabled)
        put("innerShadowColor", s.innerShadowColor)
        put("innerShadowRadius", s.innerShadowRadius.toDouble())
        put("innerShadowOpacity", s.innerShadowOpacity.toDouble())
        put("colorOverlayEnabled", s.colorOverlayEnabled)
        put("colorOverlayColor", s.colorOverlayColor)
        put("colorOverlayOpacity", s.colorOverlayOpacity.toDouble())
    }

    private fun parseStyle(j: JSONObject?): LayerStyle {
        if (j == null) return LayerStyle()
        return LayerStyle(
            dropShadowEnabled = j.optBoolean("dropShadowEnabled", false),
            dropShadowColor = j.optInt("dropShadowColor", Color.BLACK),
            dropShadowOpacity = j.optDouble("dropShadowOpacity", 0.55).toFloat(),
            dropShadowBlur = j.optDouble("dropShadowBlur", 18.0).toFloat(),
            dropShadowOffsetX = j.optDouble("dropShadowOffsetX", 10.0).toFloat(),
            dropShadowOffsetY = j.optDouble("dropShadowOffsetY", 14.0).toFloat(),
            strokeEnabled = j.optBoolean("strokeEnabled", false),
            strokeColor = j.optInt("strokeColor", Color.WHITE),
            strokeWidth = j.optDouble("strokeWidth", 8.0).toFloat(),
            outerGlowEnabled = j.optBoolean("outerGlowEnabled", false),
            outerGlowColor = j.optInt("outerGlowColor", 0xFF2680EB.toInt()),
            outerGlowRadius = j.optDouble("outerGlowRadius", 22.0).toFloat(),
            outerGlowOpacity = j.optDouble("outerGlowOpacity", 0.75).toFloat(),
            innerShadowEnabled = j.optBoolean("innerShadowEnabled", false),
            innerShadowColor = j.optInt("innerShadowColor", Color.BLACK),
            innerShadowRadius = j.optDouble("innerShadowRadius", 16.0).toFloat(),
            innerShadowOpacity = j.optDouble("innerShadowOpacity", 0.55).toFloat(),
            colorOverlayEnabled = j.optBoolean("colorOverlayEnabled", false),
            colorOverlayColor = j.optInt("colorOverlayColor", 0xFF2680EB.toInt()),
            colorOverlayOpacity = j.optDouble("colorOverlayOpacity", 0.65).toFloat()
        )
    }

    private companion object {
        // One save, load, rename or delete at a time, so they can never overwrite each other's files
        val storageMutex = Mutex()
    }
}
