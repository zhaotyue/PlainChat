package com.example

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.io.FileOutputStream

/**
 * Extracted preview dialogs for images, PDFs, video, audio, and text/office documents.
 * Keeps MainActivity concise and ensures MediaPlayer/VideoView resources are always released.
 */
object PreviewDialogs {

    fun previewShortcut(
        activity: Activity,
        sc: FileShortcut,
        runIo: (() -> Unit) -> Unit,
        onCopy: (String) -> Unit,
        onExportApk: (FileShortcut) -> Unit
    ) {
        when {
            FileTypeHelper.isImage(sc) -> {
                runIo {
                    val bmp = OfflinePreviewHelper.decodeSampledBitmapCached(activity, sc, 1280)
                    activity.runOnUiThread {
                        if (bmp != null) showBitmapDialog(activity, sc.displayName, bmp)
                        else Toast.makeText(activity, "图片读取失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            FileTypeHelper.isVideo(sc) -> showVideoDialog(activity, sc, runIo)
            FileTypeHelper.isAudio(sc) -> showAudioDialog(activity, sc, runIo)

            FileTypeHelper.isApk(sc) -> {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.toast_apk_export_hint),
                    Toast.LENGTH_LONG
                ).show()
                onExportApk(sc)
            }

            FileTypeHelper.isPdf(sc) -> {
                runIo {
                    val bmp = OfflinePreviewHelper.renderPdfFirstPageBitmap(activity, sc)
                    activity.runOnUiThread {
                        if (bmp != null) showBitmapDialog(activity, sc.displayName, bmp)
                        else Toast.makeText(activity, "PDF 预览失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            FileTypeHelper.isText(sc) || FileTypeHelper.isOffice(sc) -> {
                runIo {
                    val txt = if (FileTypeHelper.isText(sc)) {
                        OfflinePreviewHelper.buildTextPreview(activity, sc)
                    } else {
                        OfflinePreviewHelper.buildLightweightOfficePreview(activity, sc)
                    }
                    activity.runOnUiThread {
                        val tv = TextView(activity).apply {
                            text = txt
                            textSize = 13f
                            setPadding(36, 28, 36, 28)
                            setTextIsSelectable(true)
                        }
                        val scroll = ScrollView(activity).apply { addView(tv) }
                        AlertDialog.Builder(activity)
                            .setTitle(sc.displayName)
                            .setView(scroll)
                            .setPositiveButton(activity.getString(R.string.action_copy_text)) { _, _ ->
                                onCopy(txt)
                            }
                            .setNegativeButton(activity.getString(R.string.dialog_close), null)
                            .show()
                    }
                }
            }

            else -> {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.toast_preview_unsupported),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showBitmapDialog(activity: Activity, title: String, bmp: Bitmap) {
        val iv = ImageView(activity).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(24, 24, 24, 24)
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(iv)
            .setPositiveButton(activity.getString(R.string.dialog_close), null)
            .show()
    }

    private fun showVideoDialog(
        activity: Activity,
        sc: FileShortcut,
        runIo: (() -> Unit) -> Unit
    ) {
        materializeToCacheFile(activity, sc, runIo) { file ->
            if (file == null) {
                Toast.makeText(activity, "视频文件无法加载", Toast.LENGTH_SHORT).show()
                return@materializeToCacheFile
            }
            val container = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 16, 16, 16)
            }
            val videoView = VideoView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (activity.resources.displayMetrics.heightPixels * 0.45f).toInt()
                )
                setVideoPath(file.absolutePath)
                setMediaController(MediaController(activity).apply { setAnchorView(this@apply) })
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
            }
            container.addView(videoView)
            AlertDialog.Builder(activity)
                .setTitle(sc.displayName)
                .setView(container)
                .setPositiveButton(activity.getString(R.string.dialog_close)) { _, _ ->
                    runCatching { videoView.stopPlayback() }
                }
                .setOnDismissListener {
                    runCatching { videoView.stopPlayback() }
                }
                .show()
        }
    }

    private fun showAudioDialog(
        activity: Activity,
        sc: FileShortcut,
        runIo: (() -> Unit) -> Unit
    ) {
        materializeToCacheFile(activity, sc, runIo) { file ->
            if (file == null) {
                Toast.makeText(activity, "音频文件无法加载", Toast.LENGTH_SHORT).show()
                return@materializeToCacheFile
            }
            val mp = MediaPlayer()
            val prepared = runCatching {
                mp.setDataSource(file.absolutePath)
                mp.prepare()
                mp.start()
                true
            }.getOrDefault(false)

            if (!prepared) {
                runCatching { mp.release() }
                Toast.makeText(activity, "音频播放失败", Toast.LENGTH_SHORT).show()
                return@materializeToCacheFile
            }

            var released = false
            fun releaseOnce() {
                if (released) return
                released = true
                runCatching {
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }

            val tv = TextView(activity).apply {
                text = "正在播放：${sc.displayName}"
                textSize = 14f
                setPadding(40, 32, 40, 32)
            }
            AlertDialog.Builder(activity)
                .setTitle("音频预览")
                .setView(tv)
                .setPositiveButton("停止并关闭") { _, _ -> releaseOnce() }
                .setOnDismissListener { releaseOnce() }
                .show()
        }
    }

    private fun materializeToCacheFile(
        activity: Activity,
        sc: FileShortcut,
        runIo: (() -> Unit) -> Unit,
        onReady: (File?) -> Unit
    ) {
        runIo {
            val srcUri = Uri.parse(sc.sourceUriOrPath)
            if (srcUri.scheme == "file") {
                val f = File(srcUri.path ?: "")
                activity.runOnUiThread { onReady(if (f.exists()) f else null) }
                return@runIo
            }
            val ext = sc.displayName.substringAfterLast('.', "bin")
                .filter { it.isLetterOrDigit() }
                .take(8)
                .ifEmpty { "bin" }
            val cacheDir = File(activity.cacheDir, "preview_cache").apply { mkdirs() }
            val tmpFile = File(cacheDir, "media_${sc.fileId}.$ext")
            val ok = if (tmpFile.exists() && tmpFile.length() > 0L) {
                true
            } else {
                runCatching {
                    activity.contentResolver.openInputStream(srcUri)?.use { inp ->
                        FileOutputStream(tmpFile).use { out ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                            out.flush()
                        }
                    } != null && tmpFile.length() > 0L
                }.getOrDefault(false)
            }
            activity.runOnUiThread { onReady(if (ok) tmpFile else null) }
        }
    }
}
