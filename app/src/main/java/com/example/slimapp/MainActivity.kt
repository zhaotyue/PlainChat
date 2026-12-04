package com.example.slimapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : Activity(), ChatServerListener {

    private data class BubbleTheme(val bgColor: Int, val textColor: Int)

    private val webPalette = listOf(
        BubbleTheme(Color.parseColor("#E0F2FE"), Color.parseColor("#0C4A6E")),
        BubbleTheme(Color.parseColor("#DCFCE7"), Color.parseColor("#14532D")),
        BubbleTheme(Color.parseColor("#FEF3C7"), Color.parseColor("#78350F")),
        BubbleTheme(Color.parseColor("#EDE9FE"), Color.parseColor("#4C1D95")),
        BubbleTheme(Color.parseColor("#FCE7F3"), Color.parseColor("#831843")),
        BubbleTheme(Color.parseColor("#CCFBF1"), Color.parseColor("#134E4A")),
        BubbleTheme(Color.parseColor("#FFEDD5"), Color.parseColor("#7C2D12")),
        BubbleTheme(Color.parseColor("#E0E7FF"), Color.parseColor("#312E81"))
    )

    private val ioPool = Executors.newCachedThreadPool { r ->
        Thread(r, "PlainChat-IO").apply { isDaemon = true }
    }

    private lateinit var store: ChatStore
    private lateinit var server: LocalChatServer

    private lateinit var topBar: LinearLayout
    private lateinit var tvLanInfo: TextView
    private lateinit var deviceStrip: LinearLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var etMessage: EditText

    private val hiddenDeviceKeys = LinkedHashSet<String>()
    private val dismissedUntilOnlineKeys = LinkedHashSet<String>()
    private val seenTimeMap = LinkedHashMap<String, Long>()
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val pickFileRequestCode = 1001
    private val saveFileRequestCode = 1002
    private var pendingExportShortcut: FileShortcut? = null
    private var pendingInstallShortcut: FileShortcut? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        topBar = findViewById<LinearLayout>(R.id.topBar)
        tvLanInfo = findViewById<TextView>(R.id.tvLanInfo)
        deviceStrip = findViewById<LinearLayout>(R.id.deviceStrip)
        chatScrollView = findViewById<ScrollView>(R.id.chatScrollView)
        chatContainer = findViewById<LinearLayout>(R.id.chatContainer)
        etMessage = findViewById<EditText>(R.id.etMessage)

        applyTopStatusBarInset(topBar)

        store = ChatStore(this)
        val appTitle = getString(R.string.app_name)
        server = LocalChatServer(
            context = this,
            store = store,
            listener = this,
            webHtmlProvider = { WebChatPage.buildHtml(appTitle) }
        )

        findViewById<Button>(R.id.btnRefreshIp).setOnClickListener {
            refreshLanAddressBanner()
        }

        val blankLongClick = View.OnLongClickListener {
            showClearCacheDialog()
            true
        }
        chatScrollView.setOnLongClickListener(blankLongClick)
        chatContainer.setOnLongClickListener(blankLongClick)

        val btnSend = findViewById<Button>(R.id.btnSend)
        btnSend.setOnClickListener {
            val text = etMessage.text.toString().trim()
            if (text.isEmpty()) return@setOnClickListener
            etMessage.setText("")
            runIo {
                server.sendServerText(text)
            }
        }
        btnSend.setOnLongClickListener {
            openFilePickerForSend()
            true
        }

        server.start()
        refreshLanAddressBanner()
        renderAll()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatMessageTime(msg: ChatMessage): String {
        val rawTs = runCatching {
            val prop = msg.javaClass.methods.firstOrNull {
                it.parameterCount == 0 && it.name in listOf("getTimestamp", "getCreatedAt", "getSentAt", "getTimeMs")
            }
            val v = prop?.invoke(msg)
            when (v) {
                is Long -> v
                is Int -> v.toLong()
                is Number -> v.toLong()
                else -> null
            }
        }.getOrNull()

        val ts = if (rawTs != null && rawTs > 0L) {
            rawTs
        } else {
            seenTimeMap.getOrPut(msg.msgId) { System.currentTimeMillis() }
        }
        return runCatching { timeFormatter.format(Date(ts)) }.getOrDefault("")
    }

    private fun getThemeBySender(senderSide: SenderSide, peerDeviceId: String, peerDeviceName: String): BubbleTheme {
        if (senderSide == SenderSide.SERVER) {
            return BubbleTheme(Color.parseColor("#2563EB"), Color.WHITE)
        }
        val key = peerDeviceId.ifBlank { peerDeviceName }.ifBlank { "web_default" }
        val idx = abs(key.hashCode()) % webPalette.size
        return webPalette[idx]
    }

    private fun getBubbleTheme(msg: ChatMessage): BubbleTheme {
        if (msg.kind == MessageKind.RECALLED) {
            return BubbleTheme(Color.parseColor("#E5E7EB"), Color.parseColor("#6B7280"))
        }
        return getThemeBySender(msg.senderSide, msg.peerDeviceId, msg.peerDeviceName)
    }

    private fun getMsgDeviceKey(msg: ChatMessage): String {
        if (msg.senderSide == SenderSide.SERVER) return "SERVER"
        return msg.peerDeviceId.ifBlank { msg.peerDeviceName }.ifBlank { "web_default" }
    }

    private fun getDeviceKeys(dev: WebDevice): Set<String> {
        val keys = LinkedHashSet<String>()
        if (dev.deviceId.isNotBlank()) keys.add(dev.deviceId)
        if (dev.deviceName.isNotBlank()) keys.add(dev.deviceName)
        if (keys.isEmpty()) keys.add("web_default")
        return keys
    }

    private fun syncDismissedDevicesWithOnlineState(devices: List<WebDevice>) {
        if (dismissedUntilOnlineKeys.isEmpty()) return
        val onlineKeys = HashSet<String>()
        devices.forEach { dev ->
            if (dev.online) {
                onlineKeys.addAll(getDeviceKeys(dev))
            }
        }
        if (onlineKeys.isNotEmpty()) {
            dismissedUntilOnlineKeys.removeAll(onlineKeys)
        }
    }

    private fun isDeviceDismissed(dev: WebDevice): Boolean {
        if (dev.online) {
            dismissedUntilOnlineKeys.removeAll(getDeviceKeys(dev))
            return false
        }
        return getDeviceKeys(dev).any { dismissedUntilOnlineKeys.contains(it) }
    }

    private fun isMsgDeviceDismissed(msg: ChatMessage): Boolean {
        if (msg.senderSide == SenderSide.SERVER) return false
        val key = getMsgDeviceKey(msg)
        return dismissedUntilOnlineKeys.contains(key)
    }

    private fun dismissDeviceUntilOnline(dev: WebDevice) {
        val keys = getDeviceKeys(dev)
        dismissedUntilOnlineKeys.addAll(keys)
        hiddenDeviceKeys.removeAll(keys)
        Toast.makeText(
            this,
            "已删除设备「${dev.deviceName}」的界面显示，再次上线前不再显示",
            Toast.LENGTH_SHORT
        ).show()
        renderAll()
    }

    private fun toggleDeviceHidden(devKey: String, labelText: String) {
        if (devKey.isBlank()) return
        val nowHidden = if (hiddenDeviceKeys.contains(devKey)) {
            hiddenDeviceKeys.remove(devKey)
            false
        } else {
            hiddenDeviceKeys.add(devKey)
            true
        }
        Toast.makeText(
            this,
            if (nowHidden) "已隐藏「$labelText」的消息" else "已恢复显示「$labelText」的消息",
            Toast.LENGTH_SHORT
        ).show()
        renderDevices()
        renderMessages()
    }

    private fun formatCompactFileLabel(sc: FileShortcut?): String {
        val name = sc?.displayName ?: ""
        val dot = name.lastIndexOf('.')
        if (dot > 0 && dot < name.length - 1) {
            val ext = name.slice(dot + 1 until name.length)
                .lowercase()
                .filter { it.isLetterOrDigit() }
            if (ext.isNotEmpty()) return "${ext}文件"
        }
        return "文件"
    }

    private fun openFilePickerForSend() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching {
            startActivityForResult(intent, pickFileRequestCode)
        }.onFailure {
            Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showClearCacheDialog() {
        AlertDialog.Builder(this)
            .setTitle("清除缓存与记录")
            .setMessage("将清空聊天记录、快捷方式索引与预览缓存（保留已授权设备配置，不会删除手机原始文件），是否继续？")
            .setPositiveButton("清除缓存") { _, _ ->
                runIo {
                    server.clearAllCache()
                    runOnUiThread {
                        seenTimeMap.clear()
                        dismissedUntilOnlineKeys.clear()
                        Toast.makeText(this, "已清理缓存与记录", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun isImage(sc: FileShortcut): Boolean {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()
        return mime.startsWith("image/") ||
            listOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp").any { lower.endsWith(it) }
    }

    private fun isVideo(sc: FileShortcut): Boolean {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()
        return mime.startsWith("video/") ||
            listOf(".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp").any { lower.endsWith(it) }
    }

    private fun isAudio(sc: FileShortcut): Boolean {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()
        return mime.startsWith("audio/") ||
            listOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus").any { lower.endsWith(it) }
    }

    private fun isApk(sc: FileShortcut): Boolean {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()
        return mime == "application/vnd.android.package-archive" || lower.endsWith(".apk")
    }

    private fun isMediaOrImage(sc: FileShortcut): Boolean = isImage(sc) || isVideo(sc) || isAudio(sc)

    private fun materializeApkToCache(sc: FileShortcut): File? {
        val apkDir = File(cacheDir, "apks").apply { mkdirs() }
        val safeName = sc.displayName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .takeLast(60)
            .let { if (it.lowercase().endsWith(".apk")) it else "${sc.fileId}.apk" }
        val targetFile = File(apkDir, "${sc.fileId}_$safeName")

        val raw = sc.sourceUriOrPath
        val srcUri = if (raw.startsWith("/")) Uri.fromFile(File(raw)) else Uri.parse(raw)

        val ok = runCatching {
            val inputStream = if (srcUri.scheme == "file") {
                val f = File(srcUri.path ?: return@runCatching false)
                if (!f.exists() || !f.canRead()) return@runCatching false
                f.inputStream()
            } else {
                contentResolver.openInputStream(srcUri)
            } ?: return@runCatching false

            inputStream.use { inp ->
                FileOutputStream(targetFile).use { out ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)

        return if (ok) targetFile else null
    }

    private fun launchSystemInstaller(apkFile: File) {
        val authority = "$packageName.apkcache"
        val contentUri = Uri.Builder()
            .scheme("content")
            .authority(authority)
            .appendPath(apkFile.name)
            .build()

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val resInfoList = packageManager.queryIntentActivities(intent, 0)
        for (resolveInfo in resInfoList) {
            val targetPackage = resolveInfo.activityInfo?.packageName
            if (!targetPackage.isNullOrBlank()) {
                grantUriPermission(targetPackage, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val launched = runCatching {
            startActivity(intent)
            true
        }.getOrDefault(false)

        if (!launched) {
            Toast.makeText(this, "未找到可用的系统安装程序", Toast.LENGTH_SHORT).show()
        }
    }

    private fun installApkShortcut(sc: FileShortcut) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!packageManager.canRequestPackageInstalls()) {
                pendingInstallShortcut = sc
                val ok = runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        )
                    )
                    true
                }.getOrDefault(false)
                if (!ok) {
                    Toast.makeText(this, "请在系统设置中允许安装未知应用", Toast.LENGTH_SHORT).show()
                }
                return
            }
        }

        Toast.makeText(this, "正在准备安装包...", Toast.LENGTH_SHORT).show()
        runIo {
            val cachedApk = materializeApkToCache(sc)
            runOnUiThread {
                if (cachedApk == null) {
                    Toast.makeText(this, "无法读取 APK 文件，安装已取消", Toast.LENGTH_SHORT).show()
                } else {
                    launchSystemInstaller(cachedApk)
                }
            }
        }
    }

    private fun previewShortcut(sc: FileShortcut) {
        when {
            isImage(sc) -> showImagePreviewDialog(sc)
            isVideo(sc) -> showVideoPreviewDialog(sc)
            isAudio(sc) -> showAudioPreviewDialog(sc)
            else -> {
                if (isApk(sc)) {
                    installApkShortcut(sc)
                    return
                }
                val lower = sc.displayName.lowercase()
                val mime = sc.mimeType.lowercase()
                if (mime == "application/pdf" || lower.endsWith(".pdf")) {
                    runIo {
                        val cachedPng = OfflinePreviewHelper.renderPdfFirstPageToCache(this, sc)
                        val bmp = cachedPng?.takeIf { it.exists() }?.let {
                            runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull()
                        }
                        runOnUiThread {
                            if (bmp != null) {
                                showBitmapDialog(sc.displayName, bmp)
                            } else {
                                Toast.makeText(this, "PDF 预览失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } else {
                    val isText = mime.startsWith("text/") || lower.endsWith(".txt") || lower.endsWith(".md") ||
                        lower.endsWith(".json") || lower.endsWith(".log") || lower.endsWith(".csv")
                    val isOffice = lower.endsWith(".docx") || lower.endsWith(".xlsx")
                    if (isText || isOffice) {
                        runIo {
                            val txt = if (isText) {
                                OfflinePreviewHelper.buildTextPreview(this, sc)
                            } else {
                                OfflinePreviewHelper.buildLightweightOfficePreview(this, sc)
                            }
                            runOnUiThread {
                                AlertDialog.Builder(this)
                                    .setTitle(sc.displayName)
                                    .setMessage(txt)
                                    .setPositiveButton("复制内容") { _, _ -> copyTextToClipboard(txt) }
                                    .setNegativeButton("关闭", null)
                                    .show()
                            }
                        }
                    } else {
                        Toast.makeText(this, "该文件类型暂不支持直接预览", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun showBitmapDialog(title: String, bmp: Bitmap) {
        val iv = ImageView(this).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(16, 16, 16, 16)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(iv)
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun showImagePreviewDialog(sc: FileShortcut) {
        runIo {
            val bmp = decodeSampledBitmap(Uri.parse(sc.sourceUriOrPath), 1280)
            runOnUiThread {
                if (bmp != null) {
                    showBitmapDialog(sc.displayName, bmp)
                } else {
                    Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun materializeToCacheFile(sc: FileShortcut, onReady: (File?) -> Unit) {
        runIo {
            val srcUri = Uri.parse(sc.sourceUriOrPath)
            if (srcUri.scheme == "file") {
                val f = File(srcUri.path ?: "")
                runOnUiThread { onReady(if (f.exists()) f else null) }
                return@runIo
            }
            val ext = sc.displayName.substringAfterLast('.', "bin").take(8)
            val tmpFile = File(cacheDir, "media_preview_${sc.fileId}.$ext")
            val ok = runCatching {
                contentResolver.openInputStream(srcUri)?.use { inp ->
                    FileOutputStream(tmpFile).use { out ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                } != null && tmpFile.length() > 0L
            }.getOrDefault(false)
            runOnUiThread { onReady(if (ok) tmpFile else null) }
        }
    }

    private fun showVideoPreviewDialog(sc: FileShortcut) {
        materializeToCacheFile(sc) { file ->
            if (file == null) {
                Toast.makeText(this, "视频文件无法加载", Toast.LENGTH_SHORT).show()
                return@materializeToCacheFile
            }
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 16, 16, 16)
            }
            val videoView = VideoView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (resources.displayMetrics.heightPixels * 0.45f).toInt()
                )
                setVideoPath(file.absolutePath)
                setMediaController(MediaController(this@MainActivity).apply { setAnchorView(this@apply) })
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
            }
            container.addView(videoView)

            AlertDialog.Builder(this)
                .setTitle(sc.displayName)
                .setView(container)
                .setPositiveButton("关闭") { _, _ ->
                    runCatching { videoView.stopPlayback() }
                }
                .setOnDismissListener {
                    runCatching { videoView.stopPlayback() }
                }
                .show()
        }
    }

    private fun showAudioPreviewDialog(sc: FileShortcut) {
        materializeToCacheFile(sc) { file ->
            if (file == null) {
                Toast.makeText(this, "音频文件无法加载", Toast.LENGTH_SHORT).show()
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
                Toast.makeText(this, "音频播放失败", Toast.LENGTH_SHORT).show()
                return@materializeToCacheFile
            }

            val tv = TextView(this).apply {
                text = "正在播放：${sc.displayName}"
                setPadding(24, 24, 24, 24)
            }
            AlertDialog.Builder(this)
                .setTitle("音频预览")
                .setView(tv)
                .setPositiveButton("停止并关闭") { _, _ ->
                    runCatching {
                        if (mp.isPlaying) mp.stop()
                        mp.release()
                    }
                }
                .setOnDismissListener {
                    runCatching {
                        if (mp.isPlaying) mp.stop()
                        mp.release()
                    }
                }
                .show()
        }
    }

    private fun copyTextToClipboard(text: String) {
        if (text.isEmpty()) return
        val ok = runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching false
            cm.setPrimaryClip(ClipData.newPlainText("PlainChat", text))
            true
        }.getOrDefault(false)
        Toast.makeText(this, if (ok) "已复制" else "复制失败", Toast.LENGTH_SHORT).show()
    }

    private fun runIo(block: () -> Unit) {
        if (ioPool.isShutdown) return
        runCatching {
            ioPool.execute {
                runCatching(block)
            }
        }
    }

    private fun applyTopStatusBarInset(targetView: View) {
        val basePad = dp(10)
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarPx = if (resId > 0) resources.getDimensionPixelSize(resId) else 0
        targetView.setPadding(basePad, basePad + statusBarPx, basePad, basePad)

        targetView.setOnApplyWindowInsetsListener { v, insets ->
            val topInset = runCatching {
                val method = insets.javaClass.getMethod("getSystemWindowInsetTop")
                (method.invoke(insets) as? Int) ?: statusBarPx
            }.getOrDefault(statusBarPx)
            val safeTop = maxOf(topInset, statusBarPx)
            v.setPadding(basePad, basePad + safeTop, basePad, basePad)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        if (!server.isRunning()) {
            server.start()
        }
        refreshLanAddressBanner()
        renderAll()

        val waitingApk = pendingInstallShortcut
        if (waitingApk != null) {
            val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                packageManager.canRequestPackageInstalls()
            if (allowed) {
                pendingInstallShortcut = null
                installApkShortcut(waitingApk)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        server.stop()
        ioPool.shutdownNow()
    }

    override fun onStateChanged() {
        runCatching {
            refreshLanAddressBanner()
            renderAll()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return

        if (requestCode == pickFileRequestCode) {
            val uri = data.data ?: return
            val takeFlags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if (takeFlags != 0) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
            runIo {
                val meta = queryFileMeta(uri)
                server.sendServerFileShortcut(
                    uri = uri,
                    displayName = meta.first,
                    sizeBytes = meta.second,
                    mimeType = mime
                )
            }
        } else if (requestCode == saveFileRequestCode) {
            val dstUri = data.data ?: return
            val sc = pendingExportShortcut ?: return
            pendingExportShortcut = null
            runIo {
                val ok = copyShortcutToUri(sc, dstUri)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (ok) "已导出: ${sc.displayName}" else "导出失败",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文件"
        var size = 0L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) {
                        name = c.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                        size = c.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun copyShortcutToUri(shortcut: FileShortcut, dstUri: Uri): Boolean {
        val srcUri = Uri.parse(shortcut.sourceUriOrPath)
        val inp = if (srcUri.scheme == "file") {
            val f = File(srcUri.path ?: return false)
            if (!f.exists()) return false
            f.inputStream()
        } else {
            runCatching { contentResolver.openInputStream(srcUri) }.getOrNull()
        } ?: return false

        return inp.use { input ->
            contentResolver.openOutputStream(dstUri)?.use { output ->
                val buf = ByteArray(16384)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
                true
            } ?: false
        }
    }

    private fun refreshLanAddressBanner() {
        val ips = LanAddressProvider.getLocalIpv4Addresses(this)
        if (ips.isEmpty()) {
            tvLanInfo.text = "未检测到局域网 IP（请连接 Wi-Fi 或开启热点）"
            return
        }
        val primaryIp = ips.first()
        val httpUrl = "http://$primaryIp:${server.httpPort}"
        val httpsPart = if (server.httpsEnabled && server.httpsPort > 0) {
            " | https://$primaryIp:${server.httpsPort}"
        } else {
            ""
        }
        val extraIps = if (ips.size > 1) " (其他: ${ips.drop(1).joinToString(",")})" else ""
        tvLanInfo.text = "$httpUrl$httpsPart$extraIps"
    }

    private fun renderAll() {
        val devices = store.listDevices()
        syncDismissedDevicesWithOnlineState(devices)
        renderDevices(devices)
        renderMessages()
    }

    private fun renderDevices(devices: List<WebDevice> = store.listDevices()) {
        syncDismissedDevicesWithOnlineState(devices)
        deviceStrip.removeAllViews()
        val list = devices.filter { !isDeviceDismissed(it) }

        val serverHidden = hiddenDeviceKeys.contains("SERVER")
        val serverTheme = getThemeBySender(SenderSide.SERVER, "", "服务端")
        val serverChip = TextView(this).apply {
            val eye = if (serverHidden) "🙈" else "👁"
            val hiddenTag = if (serverHidden) " [已隐藏]" else ""
            text = "$eye 服务端$hiddenTag"
            textSize = 12f
            alpha = if (serverHidden) 0.58f else 1.0f
            setTextColor(serverTheme.textColor)
            background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(serverTheme.bgColor)
            }
            setPadding(24, 12, 24, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 14
            }
            setOnClickListener {
                toggleDeviceHidden("SERVER", "服务端")
            }
        }
        deviceStrip.addView(serverChip)

        if (list.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "暂无网页设备接入（点设备名显隐，长按/右击设备名可管理）"
                textSize = 12f
                setTextColor(Color.parseColor("#6B7280"))
            }
            deviceStrip.addView(emptyTv)
            return
        }

        list.forEach { dev ->
            val devKey = dev.deviceId.ifBlank { dev.deviceName }
            val isHidden = hiddenDeviceKeys.contains(devKey)
            val theme = getThemeBySender(SenderSide.WEB, dev.deviceId, dev.deviceName)
            val chip = TextView(this).apply {
                val eye = if (isHidden) "🙈" else "👁"
                val stateTag = when {
                    isHidden -> "[已隐藏]"
                    dev.status == AuthStatus.REVOKED -> "[已移除]"
                    dev.status == AuthStatus.PENDING -> "[待授权]"
                    dev.online -> "[在线]"
                    else -> "[离线]"
                }
                text = "$eye ${dev.deviceName} $stateTag"
                textSize = 12f
                alpha = if (isHidden) 0.58f else 1.0f
                setTextColor(theme.textColor)
                background = GradientDrawable().apply {
                    cornerRadius = 24f
                    setColor(theme.bgColor)
                }
                setPadding(24, 12, 24, 12)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = 14
                }

                setOnClickListener {
                    toggleDeviceHidden(devKey, dev.deviceName)
                }
                setOnLongClickListener {
                    showDeviceManageDialog(dev)
                    true
                }
            }
            deviceStrip.addView(chip)
        }
    }

    private fun showDeviceManageDialog(dev: WebDevice) {
        val actions = ArrayList<String>()
        if (dev.status != AuthStatus.APPROVED) {
            actions.add("授权接入")
        }
        actions.add("重命名设备")
        if (dev.status != AuthStatus.REVOKED) {
            actions.add("删除授权（需重新配对）")
        }
        actions.add("删除设备")

        AlertDialog.Builder(this)
            .setTitle(dev.deviceName)
            .setItems(actions.toTypedArray()) { _, which ->
                when (actions[which]) {
                    "授权接入" -> runIo { server.approveDevice(dev.deviceId) }
                    "重命名设备" -> showRenameDeviceDialog(dev)
                    "删除授权（需重新配对）" -> runIo { server.revokeDevice(dev.deviceId) }
                    "删除设备" -> dismissDeviceUntilOnline(dev)
                }
            }
            .show()
    }

    private fun showRenameDeviceDialog(dev: WebDevice) {
        val input = EditText(this).apply {
            setText(dev.deviceName)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("重命名网页设备")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    runIo { server.renameDevice(dev.deviceId, newName) }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun renderMessages() {
        chatContainer.removeAllViews()
        val allMsgs = store.getMessages().filter { msg ->
            !isMsgDeviceDismissed(msg)
        }
        val visibleMsgs = allMsgs.filter { msg ->
            !hiddenDeviceKeys.contains(getMsgDeviceKey(msg))
        }
        val alignGravity = { isServer: Boolean -> if (isServer) Gravity.END else Gravity.START }

        if (visibleMsgs.isEmpty() && allMsgs.isNotEmpty()) {
            val emptyTip = TextView(this).apply {
                text = "当前所有设备消息均已隐藏，点击顶部设备名可恢复显示"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(0, dp(20), 0, dp(20))
            }
            chatContainer.addView(emptyTip)
            return
        }

        visibleMsgs.forEach { msg ->
            val isServer = msg.senderSide == SenderSide.SERVER
            val devKey = getMsgDeviceKey(msg)
            val senderText = if (isServer) "服务端" else msg.peerDeviceName
            val senderTheme = getThemeBySender(msg.senderSide, msg.peerDeviceId, msg.peerDeviceName)
            val bubbleTheme = getBubbleTheme(msg)
            val timeText = formatMessageTime(msg)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = alignGravity(isServer)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 16
                }
                layoutParams = lp
            }

            val headerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = if (isServer) Gravity.END else Gravity.START
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 6
                    gravity = alignGravity(isServer)
                }
                layoutParams = lp
            }

            val senderLabel = TextView(this).apply {
                text = "👁 $senderText"
                textSize = 11f
                setTextColor(senderTheme.textColor)
                background = GradientDrawable().apply {
                    cornerRadius = 18f
                    setColor(senderTheme.bgColor)
                }
                setPadding(14, 4, 14, 4)
                setOnClickListener {
                    toggleDeviceHidden(devKey, senderText)
                }
            }

            val timeTv = TextView(this).apply {
                text = timeText
                textSize = 11f
                setTextColor(Color.parseColor("#6B7280"))
                if (isServer) {
                    setPadding(0, 4, 8, 4)
                } else {
                    setPadding(8, 4, 0, 4)
                }
            }

            if (isServer) {
                if (timeText.isNotEmpty()) headerRow.addView(timeTv)
                headerRow.addView(senderLabel)
            } else {
                headerRow.addView(senderLabel)
                if (timeText.isNotEmpty()) headerRow.addView(timeTv)
            }
            row.addView(headerRow)

            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = alignGravity(isServer)
                background = GradientDrawable().apply {
                    cornerRadius = 22f
                    setColor(bubbleTheme.bgColor)
                }
                setPadding(24, 18, 24, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = alignGravity(isServer)
                }
                minimumWidth = 80
                setOnClickListener {
                    val sc = msg.fileShortcut
                    if (msg.kind == MessageKind.FILE && sc != null && (isMediaOrImage(sc) || isApk(sc))) {
                        previewShortcut(sc)
                    } else if (msg.kind == MessageKind.TEXT && msg.text.isNotEmpty()) {
                        copyTextToClipboard(msg.text)
                    }
                }
                setOnLongClickListener {
                    showMessageActionsDialog(msg)
                    true
                }
            }

            val bodyTv = TextView(this).apply {
                text = when (msg.kind) {
                    MessageKind.RECALLED -> "已撤回"
                    MessageKind.FILE -> formatCompactFileLabel(msg.fileShortcut)
                    MessageKind.TEXT -> msg.text
                }
                textSize = if (msg.kind == MessageKind.RECALLED) 13f else 14f
                maxWidth = dp(140)
                gravity = alignGravity(isServer)
                setTextColor(bubbleTheme.textColor)
            }
            bubble.addView(bodyTv)

            val sc = msg.fileShortcut
            if (msg.kind == MessageKind.FILE && sc != null) {
                attachInlinePreviewIfSupported(bubble, sc)
            }

            row.addView(bubble)
            chatContainer.addView(row)
        }

        chatScrollView.post {
            chatScrollView.fullScroll(ScrollView.FOCUS_DOWN)
        }
    }

    private fun decodeSampledBitmap(uri: Uri, maxSide: Int = 720): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return runCatching {
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
    }

    private fun attachInlinePreviewIfSupported(bubble: LinearLayout, sc: FileShortcut) {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()

        if (isImage(sc)) {
            val boxSize = dp(120)
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(boxSize, boxSize).apply {
                    topMargin = dp(8)
                }
                setOnClickListener { showImagePreviewDialog(sc) }
            }
            bubble.addView(iv)
            runIo {
                val bmp = decodeSampledBitmap(Uri.parse(sc.sourceUriOrPath), 720)
                if (bmp != null) {
                    runOnUiThread { iv.setImageBitmap(bmp) }
                }
            }
            return
        }

        if (mime == "application/pdf" || lower.endsWith(".pdf")) {
            val boxSize = dp(120)
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(boxSize, boxSize).apply {
                    topMargin = dp(8)
                }
                setOnClickListener { previewShortcut(sc) }
            }
            bubble.addView(iv)
            runIo {
                val cachedPng = OfflinePreviewHelper.renderPdfFirstPageToCache(this, sc)
                if (cachedPng != null && cachedPng.exists()) {
                    val bmp = runCatching { BitmapFactory.decodeFile(cachedPng.absolutePath) }.getOrNull()
                    if (bmp != null) {
                        runOnUiThread { iv.setImageBitmap(bmp) }
                    }
                }
            }
            return
        }

        val isText = mime.startsWith("text/") || lower.endsWith(".txt") || lower.endsWith(".md") ||
            lower.endsWith(".json") || lower.endsWith(".log") || lower.endsWith(".csv")
        val isOffice = lower.endsWith(".docx") || lower.endsWith(".xlsx")

        if (isText || isOffice) {
            val previewTv = TextView(this).apply {
                text = "加载预览中..."
                textSize = 12f
                maxLines = 6
                maxWidth = dp(140)
                setTextColor(Color.parseColor("#374151"))
                setBackgroundColor(Color.parseColor("#F3F4F6"))
                setPadding(12, 10, 12, 10)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                layoutParams = lp
            }
            bubble.addView(previewTv)
            runIo {
                val content = if (isText) {
                    OfflinePreviewHelper.buildTextPreview(this, sc)
                } else {
                    OfflinePreviewHelper.buildLightweightOfficePreview(this, sc)
                }
                runOnUiThread {
                    previewTv.text = content
                }
            }
        }
    }

    private fun showMessageActionsDialog(msg: ChatMessage) {
        val options = ArrayList<String>()
        if (msg.kind == MessageKind.TEXT && msg.text.isNotEmpty()) {
            options.add("复制文本")
        }
        val sc = msg.fileShortcut
        if (msg.kind == MessageKind.FILE && sc != null) {
            options.add("预览内容")
            options.add("导出/下载文件")
        }
        if (msg.kind != MessageKind.RECALLED) {
            options.add("撤回")
        }
        options.add("删除")

        AlertDialog.Builder(this)
            .setTitle("消息操作")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "复制文本" -> copyTextToClipboard(msg.text)
                    "预览内容" -> {
                        if (sc != null) {
                            previewShortcut(sc)
                        }
                    }
                    "导出/下载文件" -> {
                        if (sc == null) return@setItems
                        pendingExportShortcut = sc
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = sc.mimeType.ifBlank { "*/*" }
                            putExtra(Intent.EXTRA_TITLE, sc.displayName)
                        }
                        runCatching {
                            startActivityForResult(intent, saveFileRequestCode)
                        }.onFailure {
                            Toast.makeText(this, "无法创建导出文件", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "撤回" -> runIo { server.recallMessage(msg.msgId) }
                    "删除" -> runIo { server.deleteMessage(msg.msgId) }
                }
            }
            .show()
    }
}
