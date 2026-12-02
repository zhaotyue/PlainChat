package com.example.slimapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

object OfflinePreviewHelper {

    fun buildTextPreview(context: Context, shortcut: FileShortcut, maxChars: Int = 4000): String {
        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val stream = openStream(context, uri) ?: return "无法读取文件内容"
        return stream.use { inp ->
            val buf = ByteArray(minOf(shortcut.sizeBytes.coerceAtLeast(1024L), 65536L).toInt().coerceAtLeast(4096))
            val out = ByteArrayOutputStream()
            var total = 0
            while (total < 65536) {
                val n = inp.read(buf, 0, minOf(buf.size, 65536 - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            val rawText = out.toString(Charsets.UTF_8.name())
            if (rawText.length <= maxChars) rawText else rawText.substring(0, maxChars) + "\n...(已截断)"
        }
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
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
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
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FileOutputStream(outFile).use { fos ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 85, fos)
                        }
                        bmp.recycle()
                        outFile
                    }
                }
            }.getOrNull()
        }
    }

    fun buildLightweightOfficePreview(context: Context, shortcut: FileShortcut, maxChars: Int = 3000): String {
        val lower = shortcut.displayName.lowercase()
        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val stream = openStream(context, uri) ?: return "无法读取文档内容"
        return stream.use { inp ->
            val extracted = when {
                lower.endsWith(".docx") -> extractDocxText(inp)
                lower.endsWith(".xlsx") -> extractXlsxText(inp)
                else -> "当前文档支持下载或使用本地其他应用查看"
            }
            if (extracted.isBlank()) "文档中未提取到可离线显示的纯文本"
            else if (extracted.length <= maxChars) extracted
            else extracted.substring(0, maxChars) + "\n...(已截断)"
        }
    }

    private fun extractDocxText(input: InputStream): String {
        val sb = StringBuilder()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val xml = zis.readBytes().toString(Charsets.UTF_8)
                    val clean = xml
                        .replace(Regex("</w:p>"), "\n")
                        .replace(Regex("</w:tr>"), "\n")
                        .replace(Regex("<w:tab[^>]*/?>"), "\t")
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&quot;", "\"")
                        .replace("&apos;", "'")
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
        val sheetXmls = ArrayList<String>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when {
                    entry.name == "xl/sharedStrings.xml" -> {
                        val xml = zis.readBytes().toString(Charsets.UTF_8)
                        val siMatches = Regex("<si[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                        for (m in siMatches) {
                            val txt = m.groupValues[1]
                                .replace(Regex("<[^>]+>"), "")
                                .replace("&amp;", "&")
                                .replace("&lt;", "<")
                                .replace("&gt;", ">")
                            sharedStrings.add(txt)
                        }
                    }
                    entry.name.startsWith("xl/worksheets/sheet") && entry.name.endsWith(".xml") -> {
                        sheetXmls.add(zis.readBytes().toString(Charsets.UTF_8))
                    }
                }
                entry = zis.nextEntry
            }
        }
        if (sheetXmls.isEmpty()) return ""
        val sb = StringBuilder()
        val firstSheet = sheetXmls.first()
        val rowMatches = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(firstSheet)
        for (row in rowMatches) {
            val cells = ArrayList<String>()
            val cMatches = Regex("<c\\b([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])
            for (c in cMatches) {
                val attrs = c.groupValues[1]
                val body = c.groupValues[2]
                val isShared = attrs.contains("t=\"s\"") || attrs.contains("t='s'")
                val vMatch = Regex("<v[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(body)
                if (vMatch != null) {
                    val rawVal = vMatch.groupValues[1].trim()
                    if (isShared) {
                        val idx = rawVal.toIntOrNull()
                        cells.add(if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawVal)
                    } else {
                        cells.add(rawVal)
                    }
                }
            }
            if (cells.isNotEmpty()) {
                sb.append(cells.joinToString(" | ")).append('\n')
            }
        }
        return sb.toString().trim()
    }

    private fun openStream(context: Context, uri: Uri): InputStream? {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return null)
            if (!f.exists()) return null
            return f.inputStream()
        }
        return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }
}
