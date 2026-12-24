package com.fincazerostudio.fzdraw.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class RestoreResult(val added: Int, val alreadyHere: Int, val damaged: Int)

/** Packs every drawing, custom brush and palette in [filesDir] into one .zip file, and brings them back. */
class BackupArchive(private val filesDir: File) {
    private val projects = File(filesDir, "projects")
    private val tips = File(filesDir, "brush_tips")
    private val brushes = File(filesDir, "custom_brushes.json")
    private val palettes = File(filesDir, "palettes.json")

    /** Returns how many drawings were saved. */
    fun write(out: OutputStream): Int {
        val dirs = projects.listFiles { f -> File(f, "manifest.json").exists() }?.sortedBy { it.name } ?: emptyList()
        ZipOutputStream(out.buffered()).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED) // pictures are already compressed
            fun add(name: String, write: (OutputStream) -> Unit) {
                zip.putNextEntry(ZipEntry(name))
                write(zip)
                zip.closeEntry()
            }
            add(MARKER) { it.write(JSONObject().put("format", 1).put("drawings", dirs.size).toString().toByteArray()) }
            for (dir in dirs) {
                dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { file ->
                    val path = "projects/${dir.name}/${file.relativeTo(dir).invariantSeparatorsPath}"
                    if (ALLOWED.matches(path)) add(path) { o -> file.inputStream().use { it.copyTo(o) } }
                }
            }
            tips.listFiles()?.filter { it.isFile }?.forEach { file ->
                if (ALLOWED.matches("brush_tips/${file.name}")) add("brush_tips/${file.name}") { o -> file.inputStream().use { it.copyTo(o) } }
            }
            for (file in listOf(brushes, palettes)) {
                if (file.exists()) add(file.name) { o -> file.inputStream().use { it.copyTo(o) } }
            }
        }
        return dirs.size
    }

    /**
     * Adds the drawings from a backup. Never replaces a drawing that's already here: an identical one is
     * skipped, and a different version is added next to it as "(restored)".
     */
    fun restore(input: InputStream): RestoreResult {
        val staging = File(filesDir, "restore_tmp").apply { deleteRecursively(); mkdirs() }
        try {
            unpack(input, staging)
            var added = 0
            var alreadyHere = 0
            var damaged = 0
            projects.mkdirs()
            File(staging, "projects").listFiles()?.filter { it.isDirectory }?.forEach { dir ->
                val manifest = File(dir, "manifest.json")
                val json = runCatching { JSONObject(manifest.readText()) }.getOrNull()
                if (json == null || !hasSafeIds(json)) {
                    damaged++
                    return@forEach
                }
                val here = File(projects, dir.name)
                val hereJson = runCatching { JSONObject(File(here, "manifest.json").readText()) }.getOrNull()
                if (hereJson != null && hereJson.optLong("updatedAt") == json.optLong("updatedAt")) {
                    alreadyHere++
                    return@forEach
                }
                val id = if (here.exists()) UUID.randomUUID().toString() else dir.name
                if (here.exists()) json.put("title", "${json.optString("title", "Artwork")} (restored)")
                // The folder name was checked, the id written inside the file wasn't, so make them match
                json.put("id", id)
                manifest.writeText(json.toString(2))
                if (!dir.renameTo(File(projects, id))) throw IOException("Could not add a restored drawing")
                added++
            }
            restoreBrushes(staging)
            mergeById(File(staging, palettes.name), palettes) { it }
            return RestoreResult(added, alreadyHere, damaged)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun unpack(input: InputStream, staging: File) {
        var isBackup = false
        ZipInputStream(input.buffered()).use { zip ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == MARKER) {
                    isBackup = true
                    continue
                }
                if (!isBackup) break // the marker always comes first
                // Only accept names we would write ourselves, so a tampered file can't write anywhere else
                if (!ALLOWED.matches(entry.name)) continue
                val target = File(staging, entry.name)
                if (!target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) continue
                target.parentFile?.mkdirs()
                target.outputStream().use { out ->
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        if (staging.usableSpace < MIN_FREE_BYTES) throw IOException("Not enough free storage")
                        out.write(buffer, 0, n)
                    }
                }
            }
        }
        if (!isBackup) throw IOException("This isn't an FZ Draw backup file")
    }

    private fun hasSafeIds(json: JSONObject): Boolean {
        val layers = json.optJSONArray("layers") ?: return false
        return (0 until layers.length()).all { i ->
            layers.optJSONObject(i)?.optString("id").orEmpty().matches(SAFE_ID)
        }
    }

    private fun restoreBrushes(staging: File) {
        val stagedTips = File(staging, "brush_tips")
        mergeById(File(staging, brushes.name), brushes) { brush ->
            val tipName = File(brush.optString("customTipPath", "")).name
            if (tipName.isEmpty()) return@mergeById brush
            val source = File(stagedTips, tipName)
            if (!source.isFile || !ALLOWED.matches("brush_tips/$tipName")) return@mergeById null
            tips.mkdirs()
            val target = File(tips, tipName)
            if (!target.exists()) source.copyTo(target)
            brush.put("customTipPath", target.absolutePath)
        }
    }

    /** Appends items from [from] whose id isn't in [into] yet. [prepare] can adjust an item, or drop it with null. */
    private fun mergeById(from: File, into: File, prepare: (JSONObject) -> JSONObject?) {
        val incoming = runCatching { JSONArray(from.readText()) }.getOrNull() ?: return
        val current = if (into.exists()) runCatching { JSONArray(into.readText()) }.getOrNull() ?: return else JSONArray()
        val ids = (0 until current.length()).mapNotNull { current.optJSONObject(it)?.optString("id") }.toMutableSet()
        for (i in 0 until incoming.length()) {
            val item = incoming.optJSONObject(i) ?: continue
            if (ids.add(item.optString("id"))) prepare(item)?.let { current.put(it) }
        }
        val tmp = File(into.parentFile, "${into.name}.tmp")
        tmp.writeText(current.toString(2))
        if (!tmp.renameTo(into)) throw IOException("Could not restore ${into.name}")
    }

    companion object {
        const val MARKER = "fz-draw-backup.json"
        private const val MIN_FREE_BYTES = 100L * 1024 * 1024
        private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,64}")
        private const val NAME = "[A-Za-z0-9_-][A-Za-z0-9_.-]{0,200}"
        private val ALLOWED = Regex(
            "projects/[A-Za-z0-9_-]{1,64}/(timelapse/)?$NAME|brush_tips/$NAME|custom_brushes\\.json|palettes\\.json"
        )
    }
}
