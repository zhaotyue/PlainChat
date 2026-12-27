package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Memory-cached, zip-bomb-safe offline preview helper for images, PDFs, plain text, and DOCX/XLSX.
 */
object OfflinePreviewHelper {

    private const val MAX_TEXT_READ_BYTES = 64 * 1024
    private const val MAX_ZIP_ENTRY_BYTES = 2 * 1024 * 1024

    private val bitmapCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val textCache = LruCache<String, String>(60)

    fun clearCaches() {
        bitmapCache.evictAll()
        textCache.evictAll()
    }

    fun decodeSampledBitmapCached(
        context: Context,
        shortcut: FileShortcut,
        maxSide: Int = 720
    ): Bitmap? {
        val cacheKey = "${shortcut.fileId}_$maxSide"
        bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return it }

        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (bmp != null) {
            bitmapCache.put(cacheKey, bmp)
        }
        return bmp
    }

    fun buildTextPreview(context: Context, shortcut: FileShortcut, maxChars: Int = 4000): String {
        val key = "txt_${shortcut.fileId}_$maxChars"
        textCache.get(key)?.let { return it }

        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val stream = openStream(context, uri) ?: return "无法读取文件内容"
        val result = stream.use { inp ->
            val buf = ByteArray(4096)
            val out = ByteArrayOutputStream()
            var total = 0
            while (total < MAX_TEXT_READ_BYTES) {
                val n = inp.read(buf, 0, minOf(buf.size, MAX_TEXT_READ_BYTES - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            val rawText = out.toString(Charsets.UTF_8.name())
            if (rawText.length <= maxChars) rawText else rawText.substring(0, maxChars) + "\n...(已截断)"
        }
        textCache.put(key, result)
        return result
    }

    fun renderPdfFirstPageBitmap(context: Context, shortcut: FileShortcut): Bitmap? {
        val cacheKey = "pdf_${shortcut.fileId}"
        bitmapCache.get(cacheKey)?.let { if (!it.isRecycled) return it }

        val file = renderPdfFirstPageToCache(context, shortcut) ?: return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        if (bmp != null) {
            bitmapCache.put(cacheKey, bmp)
        }
        return bmp
    }

    fun renderPdfFirstPageToCache(context: Context, shortcut: FileShortcut): File? {
        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val cacheDir = File(context.cacheDir, "preview_cache").apply { mkdirs() }
        val outFile = File(cacheDir, "pdf_${shortcut.fileId}.png")
        if (outFile.exists() && outFile.length() > 0L) return outFile

        val pfd: ParcelFileDescriptor? = when (uri.scheme) {
            "file" -> {
                val f = File(uri.path ?: return null)
                if (!f.exists()) return null
                runCatching { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY) }.getOrNull()
            }
            else -> runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        }

        return pfd?.use { descriptor ->
            runCatching {
                PdfRenderer(descriptor).use { renderer ->
                    if (renderer.pageCount <= 0) return@use null
                    renderer.openPage(0).use { page ->
                        val scale = if (page.width > 1080) 1080f / page.width else 1f
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(0xFFFFFFFF.toInt())
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(outFile).use { fos ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 88, fos)
                        }
                        bmp.recycle()
                        outFile
                    }
                }
            }.getOrNull()
        }
    }

    fun buildLightweightOfficePreview(context: Context, shortcut: FileShortcut, maxChars: Int = 3000): String {
        val key = "office_${shortcut.fileId}_$maxChars"
        textCache.get(key)?.let { return it }

        val lower = shortcut.displayName.lowercase()
        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val stream = openStream(context, uri) ?: return "无法读取文档内容"
        val result = stream.use { inp ->
            val extracted = runCatching {
                when {
                    lower.endsWith(".docx") -> extractDocxText(inp)
                    lower.endsWith(".xlsx") -> extractXlsxText(inp)
                    else -> "当前文档支持导出或使用其他应用查看"
                }
            }.getOrDefault("文档解析失败，请导出后查看")
            when {
                extracted.isBlank() -> "文档中未提取到可离线显示的纯文本"
                extracted.length <= maxChars -> extracted
                else -> extracted.substring(0, maxChars) + "\n...(已截断)"
            }
        }
        textCache.put(key, result)
        return result
    }

    private fun readZipEntryBounded(zis: ZipInputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < MAX_ZIP_ENTRY_BYTES) {
            val n = zis.read(buf, 0, minOf(buf.size, MAX_ZIP_ENTRY_BYTES - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun decodeXmlEntities(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")

    private fun extractDocxText(input: InputStream): String {
        val sb = StringBuilder()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val xml = readZipEntryBounded(zis)
                    val clean = decodeXmlEntities(
                        xml.replace("</w:p>", "\n")
                            .replace("</w:tr>", "\n")
                            .replace(Regex("<w:tab[^>]*/?>"), "\t")
                            .replace(Regex("<[^>]+>"), "")
                    )
                    sb.append(clean.trim())
                    break
                }
                entry = zis.nextEntry
            }
        }
        return sb.toString()
    }

    private fun extractXlsxText(input: InputStream): String {
        val sharedStrings = ArrayList<String>()
        var firstSheet: String? = null
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when {
                    entry.name == "xl/sharedStrings.xml" -> {
                        val xml = readZipEntryBounded(zis)
                        val siMatches = Regex("<si[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                        for (m in siMatches) {
                            sharedStrings.add(decodeXmlEntities(m.groupValues[1].replace(Regex("<[^>]+>"), "")))
                        }
                    }
                    firstSheet == null &&
                        entry.name.startsWith("xl/worksheets/sheet") &&
                        entry.name.endsWith(".xml") -> {
                        firstSheet = readZipEntryBounded(zis)
                    }
                }
                entry = zis.nextEntry
            }
        }
        val sheetXml = firstSheet ?: return ""
        val sb = StringBuilder()
        val rowRegex = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
        val cellRegex = Regex("<c\\b([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL)
        val valRegex = Regex("<v[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
        for (row in rowRegex.findAll(sheetXml)) {
            val cells = ArrayList<String>()
            for (c in cellRegex.findAll(row.groupValues[1])) {
                val attrs = c.groupValues[1]
                val isShared = attrs.contains("t=\"s\"") || attrs.contains("t='s'")
                val rawVal = valRegex.find(c.groupValues[2])?.groupValues?.get(1)?.trim() ?: continue
                if (isShared) {
                    val idx = rawVal.toIntOrNull()
                    cells.add(if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawVal)
                } else {
                    cells.add(rawVal)
                }
            }
            if (cells.isNotEmpty()) {
                sb.append(cells.joinToString(" | ")).append('\n')
            }
        }
        return sb.toString().trim()
    }

    fun openStream(context: Context, uri: Uri): InputStream? {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return null)
            if (!f.exists() || !f.isFile) return null
            return runCatching { f.inputStream() }.getOrNull()
        }
        return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }
}
