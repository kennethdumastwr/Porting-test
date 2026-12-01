package com.buckshotport

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Unpacks the game ZIP the user picks into the app's private storage ("cache").
 * Only the web game (resources/app/...) is kept; the 130 MB .exe, DLLs and locales are skipped.
 * The ZIP is read as a stream, so a damaged ZIP still yields every intact file.
 */
object ZipImporter {

    private const val MARKER = "resources/app/"
    private val SKIP = setOf("electron-main.js", "package.json")
    private val LOOSE = Regex("(?:^|/)(index\\.html|script\\.js|icon\\.png|assets/.+)$")

    data class Result(
        val ok: Boolean,
        val files: Int,
        val failed: Int,
        val missingAssets: Int,   // -1 = could not check
        val error: String? = null
    )

    fun isInstalled(dir: File): Boolean =
        File(dir, "index.html").isFile && File(dir, "assets/project.json").isFile

    fun import(context: Context, uri: Uri, gameDir: File, onProgress: (Int) -> Unit): Result {
        val total = querySize(context, uri)
        val tmp = File(gameDir.parentFile, "game_tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val tmpRoot = tmp.canonicalPath + File.separator

        val raw = context.contentResolver.openInputStream(uri)
            ?: return Result(false, 0, 0, 0, "Could not open that file.")
        val counting = CountingInputStream(BufferedInputStream(raw, 1 shl 16))

        var files = 0
        var failed = 0
        var lastPct = -2

        ZipInputStream(counting).use { zis ->
            while (true) {
                val entry: ZipEntry? = try { zis.nextEntry } catch (e: Exception) { failed++; null }
                if (entry == null) break

                if (!entry.isDirectory) {
                    val rel = relativePath(entry.name.replace('\\', '/'))
                    if (rel != null && rel.isNotEmpty() && rel !in SKIP) {
                        val out = File(tmp, rel)
                        // zip-slip guard
                        if (out.canonicalPath.startsWith(tmpRoot)) {
                            out.parentFile?.mkdirs()
                            try {
                                FileOutputStream(out).use { zis.copyTo(it) }
                                files++
                            } catch (e: Exception) {
                                out.delete()   // bad CRC / corrupt entry
                                failed++
                            }
                        }
                    }
                }

                val pct = if (total > 0) ((counting.count * 100) / total).toInt().coerceIn(0, 100) else -1
                if (pct != lastPct) { lastPct = pct; onProgress(pct) }
            }
        }

        if (!isInstalled(tmp)) {
            tmp.deleteRecursively()
            return Result(false, files, failed, 0,
                "That ZIP doesn't contain the game (index.html / assets/project.json not found).")
        }

        gameDir.deleteRecursively()
        if (!tmp.renameTo(gameDir)) {
            return Result(false, files, failed, 0, "Could not move the unpacked game into place.")
        }
        return Result(true, files, failed, countMissing(gameDir))
    }

    private fun relativePath(name: String): String? {
        val i = name.indexOf(MARKER)
        if (i >= 0) return name.substring(i + MARKER.length)
        // also accept a ZIP that only contains the app folder itself
        return LOOSE.find(name)?.groupValues?.get(1)
    }

    /** Counts costumes/sounds referenced by project.json that are not on disk. */
    private fun countMissing(dir: File): Int {
        return try {
            val root = JSONObject(File(dir, "assets/project.json").readText())
            val targets = root.getJSONArray("targets")
            val needed = HashSet<String>()
            for (i in 0 until targets.length()) {
                val t = targets.getJSONObject(i)
                for (key in arrayOf("costumes", "sounds")) {
                    val arr = t.optJSONArray(key) ?: continue
                    for (j in 0 until arr.length()) {
                        val name = arr.getJSONObject(j).optString("md5ext")
                        if (name.isNotEmpty()) needed.add(name)
                    }
                }
            }
            needed.count { !File(dir, "assets/$it").isFile }
        } catch (e: Exception) {
            -1
        }
    }

    private fun querySize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) it.getLong(0) else -1L
            } ?: -1L
        } catch (e: Exception) {
            -1L
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
        override fun read(): Int {
            val r = super.read()
            if (r >= 0) count++
            return r
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) count += r
            return r
        }
    }
}
