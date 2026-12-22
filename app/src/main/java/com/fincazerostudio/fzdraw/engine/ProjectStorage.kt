package com.fincazerostudio.fzdraw.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.fincazerostudio.fzdraw.model.ColorPalette
import com.fincazerostudio.fzdraw.model.DefaultPalettes
import com.fincazerostudio.fzdraw.model.Handedness
import com.fincazerostudio.fzdraw.model.LayerBlendMode
import com.fincazerostudio.fzdraw.model.LayerState
import com.fincazerostudio.fzdraw.model.LayerStyle
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.model.StudioPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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
 * 100% local, offline-only project storage, MediaStore exporter (PNG/JPG/WebP/PSD),
 * and zero-permission Android document/photo importer.
 */
class ProjectStorage(private val context: Context) {

    private val projectsRoot: File
        get() = File(context.filesDir, "projects").apply { mkdirs() }

    private val prefsFile: File
        get() = File(context.filesDir, "preferences.json")

    private val palettesFile: File
        get() = File(context.filesDir, "palettes.json")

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

    suspend fun saveDocument(doc: CanvasDocument): ProjectSummary = withContext(Dispatchers.IO) {
        val dir = File(projectsRoot, doc.id).apply { mkdirs() }
        val now = System.currentTimeMillis()

        val layersArray = JSONArray()
        val activeLayerIds = HashSet<String>()
        for (layer in doc.layers) {
            val st = layer.state
            activeLayerIds.add(st.id)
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
                    put("hasMask", st.hasMask && layer.maskBitmap != null)
                    put("maskEnabled", st.maskEnabled)
                    put("style", serializeStyle(st.style))
                }
            )

            val layerFile = File(dir, "layer_${st.id}.png")
            val tempFile = File(dir, "layer_${st.id}.png.tmp")
            FileOutputStream(tempFile).use { out ->
                layer.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            tempFile.renameTo(layerFile)

            val maskFile = File(dir, "mask_${st.id}.png")
            val maskBmp = layer.maskBitmap
            if (st.hasMask && maskBmp != null && !maskBmp.isRecycled) {
                val mTmp = File(dir, "mask_${st.id}.png.tmp")
                FileOutputStream(mTmp).use { out ->
                    maskBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                mTmp.renameTo(maskFile)
            } else if (maskFile.exists()) {
                maskFile.delete()
            }
        }

        // Clean up deleted layer files
        dir.listFiles { f -> (f.name.startsWith("layer_") || f.name.startsWith("mask_")) && f.name.endsWith(".png") }
            ?.forEach { file ->
                val lid = file.name.removePrefix("layer_").removePrefix("mask_").removeSuffix(".png")
                if (lid !in activeLayerIds) file.delete()
            }

        val thumbFile = File(dir, "thumbnail.jpg")
        val maxThumbDim = 560f
        val scale = min(maxThumbDim / doc.width, maxThumbDim / doc.height).coerceAtMost(1f)
        val tw = max(1, (doc.width * scale).toInt())
        val th = max(1, (doc.height * scale).toInt())
        val flattened = doc.exportFlattenedBitmap(includeBackground = true)
        val thumbBmp = Bitmap.createScaledBitmap(flattened, tw, th, true)
        flattened.recycle()
        FileOutputStream(thumbFile).use { out ->
            thumbBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        thumbBmp.recycle()

        val manifest = JSONObject().apply {
            put("id", doc.id)
            put("title", doc.title)
            put("width", doc.width)
            put("height", doc.height)
            put("backgroundColor", doc.backgroundColor)
            put("backgroundVisible", doc.backgroundVisible)
            put("updatedAt", now)
            put("layers", layersArray)
        }
        val manifestTmp = File(dir, "manifest.json.tmp")
        manifestTmp.writeText(manifest.toString(2))
        manifestTmp.renameTo(File(dir, "manifest.json"))

        ProjectSummary(
            id = doc.id,
            title = doc.title,
            width = doc.width,
            height = doc.height,
            layerCount = doc.layers.size,
            updatedAt = now,
            thumbnailPath = thumbFile.absolutePath,
            backgroundColor = doc.backgroundColor
        )
    }

    suspend fun loadDocument(projectId: String): CanvasDocument? = withContext(Dispatchers.IO) {
        val dir = File(projectsRoot, projectId)
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.exists()) return@withContext null

        val json = JSONObject(manifestFile.readText())
        val width = json.optInt("width", 2560).coerceIn(256, 4096)
        val height = json.optInt("height", 1600).coerceIn(256, 4096)
        val title = json.optString("title", "Untitled Artwork")
        val bgColor = json.optInt("backgroundColor", Color.WHITE)
        val bgVisible = json.optBoolean("backgroundVisible", true)

        val layersJson = json.optJSONArray("layers") ?: JSONArray()
        val loadedLayers = mutableListOf<DrawingLayer>()
        val opts = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        for (i in 0 until layersJson.length()) {
            val lObj = layersJson.getJSONObject(i)
            val hasMask = lObj.optBoolean("hasMask", false)
            val id = lObj.optString("id", UUID.randomUUID().toString())
            val maskFile = File(dir, "mask_$id.png")
            val decodedMask = if (hasMask && maskFile.exists()) {
                decodeFittedBitmap(maskFile.absolutePath, width, height, opts)
            } else null

            val state = LayerState(
                id = id,
                name = lObj.optString("name", "Layer ${i + 1}"),
                visible = lObj.optBoolean("visible", true),
                opacity = lObj.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                blendMode = LayerBlendMode.fromName(lObj.optString("blendMode", "NORMAL")),
                alphaLock = lObj.optBoolean("alphaLock", false),
                clippingMask = lObj.optBoolean("clippingMask", false),
                locked = lObj.optBoolean("locked", false),
                hasMask = decodedMask != null,
                maskEnabled = lObj.optBoolean("maskEnabled", true),
                editingMask = false,
                style = parseStyle(lObj.optJSONObject("style"))
            )
            val layerFile = File(dir, "layer_$id.png")
            val bmp = if (layerFile.exists()) {
                decodeFittedBitmap(layerFile.absolutePath, width, height, opts)
            } else {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            loadedLayers.add(DrawingLayer(state, bmp, decodedMask))
        }

        CanvasDocument(
            id = projectId,
            title = title,
            width = width,
            height = height,
            backgroundColor = bgColor,
            backgroundVisible = bgVisible,
            initialLayers = loadedLayers.ifEmpty { null }
        )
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
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun importPsdFromUri(uri: Uri, title: String = "Imported PSD"): Result<CanvasDocument> =
        withContext(Dispatchers.IO) {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Cannot open file"))
                stream.use { Result.success(PsdCodec.readPsd(it, fallbackTitle = title)) }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun duplicateProject(projectId: String): ProjectSummary? = withContext(Dispatchers.IO) {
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

    suspend fun renameProject(projectId: String, newTitle: String) = withContext(Dispatchers.IO) {
        val manifestFile = File(File(projectsRoot, projectId), "manifest.json")
        if (!manifestFile.exists()) return@withContext
        val json = JSONObject(manifestFile.readText())
        json.put("title", newTitle.trim().ifEmpty { "Untitled Artwork" })
        json.put("updatedAt", System.currentTimeMillis())
        manifestFile.writeText(json.toString(2))
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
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

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FZ Draw")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext Result.failure(IllegalStateException("Unable to create MediaStore entry"))

            resolver.openOutputStream(uri)?.use { out ->
                @Suppress("DEPRECATION")
                val compressFmt = when (format) {
                    ExportImageFormat.PNG, ExportImageFormat.PNG_TRANSPARENT -> Bitmap.CompressFormat.PNG
                    ExportImageFormat.JPG -> Bitmap.CompressFormat.JPEG
                    ExportImageFormat.WEBP -> Bitmap.CompressFormat.WEBP_LOSSY
                }
                val quality = if (format == ExportImageFormat.PNG || format == ExportImageFormat.PNG_TRANSPARENT) 100 else 94
                exportBmp.compress(compressFmt, quality, out)
            }
            exportBmp.recycle()

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Result.success(displayName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportPsdToDownloads(doc: CanvasDocument): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeTitle = doc.title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").trim().ifEmpty { "FZDraw" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val displayName = "${safeTitle}_$stamp.psd"

            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "image/vnd.adobe.photoshop")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/FZ Draw")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext Result.failure(IllegalStateException("Unable to create PSD file in Downloads"))

            resolver.openOutputStream(uri)?.use { out ->
                PsdCodec.writePsd(doc, out)
            }

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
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
                colorDropThreshold = j.optDouble("colorDropThreshold", 0.16).toFloat().coerceIn(0.02f, 0.7f)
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
            }
            prefsFile.writeText(j.toString(2))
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
            palettesFile.writeText(arr.toString(2))
        } catch (_: Exception) {
        }
    }

    private fun decodeFittedBitmap(path: String, w: Int, h: Int, opts: BitmapFactory.Options): Bitmap {
        val decoded = BitmapFactory.decodeFile(path, opts)
        return when {
            decoded == null -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            decoded.width != w || decoded.height != h -> {
                val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
                decoded.recycle()
                scaled.copy(Bitmap.Config.ARGB_8888, true).also { scaled.recycle() }
            }
            !decoded.isMutable -> decoded.copy(Bitmap.Config.ARGB_8888, true).also { decoded.recycle() }
            else -> decoded
        }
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
            outerGlowColor = j.optInt("outerGlowColor", 0xFF38BDF8.toInt()),
            outerGlowRadius = j.optDouble("outerGlowRadius", 22.0).toFloat(),
            outerGlowOpacity = j.optDouble("outerGlowOpacity", 0.75).toFloat()
        )
    }
}
