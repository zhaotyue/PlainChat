package com.example.slimapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : Activity(), ChatServerListener {

    private val ioPool = Executors.newCachedThreadPool()

    private lateinit var store: ChatStore
    private lateinit var server: LocalChatServer

    private lateinit var tvLanInfo: TextView
    private lateinit var deviceStrip: LinearLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var etMessage: EditText

    private val pickFileRequestCode = 1001
    private val saveFileRequestCode = 1002
    private var pendingExportShortcut: FileShortcut? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvLanInfo = findViewById(R.id.tvLanInfo)
        deviceStrip = findViewById(R.id.deviceStrip)
        chatScrollView = findViewById(R.id.chatScrollView)
        chatContainer = findViewById(R.id.chatContainer)
        etMessage = findViewById(R.id.etMessage)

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

        findViewById<Button>(R.id.btnPickFile).setOnClickListener {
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

        findViewById<Button>(R.id.btnClearCache).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("清除缓存与记录")
                .setMessage("将清空聊天记录、快捷方式索引与预览缓存（保留已授权设备配置，不会删除手机原始文件），是否继续？")
                .setPositiveButton("确定") { _, _ ->
                    server.clearAllCache()
                    Toast.makeText(this, "已清理缓存与记录", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("取消", null)
                .show()
        }

        findViewById<Button>(R.id.btnSend).setOnClickListener {
            val text = etMessage.text.toString()
            if (server.sendServerText(text) != null) {
                etMessage.setText("")
            }
        }

        server.start()
        refreshLanAddressBanner()
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        if (!server.isRunning()) {
            server.start()
        }
        refreshLanAddressBanner()
        renderAll()
    }

    override fun onDestroy() {
        super.onDestroy()
        server.stop()
        ioPool.shutdownNow()
    }

    override fun onStateChanged() {
        refreshLanAddressBanner()
        renderAll()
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
            val meta = queryFileMeta(uri)
            server.sendServerFileShortcut(
                uri = uri,
                displayName = meta.first,
                sizeBytes = meta.second,
                mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
            )
        } else if (requestCode == saveFileRequestCode) {
            val dstUri = data.data ?: return
            val sc = pendingExportShortcut ?: return
            pendingExportShortcut = null
            ioPool.execute {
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
        return name to size
    }

    private fun copyShortcutToUri(shortcut: FileShortcut, dstUri: Uri): Boolean {
        val srcUri = Uri.parse(shortcut.sourceUriOrPath)
        val inp = if (srcUri.scheme == "file") {
            val f = java.io.File(srcUri.path ?: return false)
            if (!f.exists()) return false
            f.inputStream()
        } else {
            contentResolver.openInputStream(srcUri)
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
        renderDevices()
        renderMessages()
    }

    private fun renderDevices() {
        deviceStrip.removeAllViews()
        val list = store.listDevices()
        if (list.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "暂无网页设备接入（长按设备名可重命名/授权/移除）"
                textSize = 12sp
                setTextColor(Color.parseColor("#6B7280"))
            }
            deviceStrip.addView(emptyTv)
            return
        }

        list.forEach { dev ->
            val chip = TextView(this).apply {
                val badge = when {
                    dev.status == AuthStatus.REVOKED -> "[已移除]"
                    dev.status == AuthStatus.PENDING -> "[待授权]"
                    dev.online -> "[在线]"
                    else -> "[离线]"
                }
                text = "${dev.deviceName} $badge"
                textSize = 12sp
                setTextColor(if (dev.status == AuthStatus.APPROVED) Color.parseColor("#111827") else Color.parseColor("#92400E"))
                background = GradientDrawable().apply {
                    cornerRadius = 24f
                    setColor(if (dev.status == AuthStatus.APPROVED) Color.parseColor("#E5E7EB") else Color.parseColor("#FEF3C7"))
                }
                setPadding(24, 12, 24, 12)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 14
                }
                layoutParams = lp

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

        AlertDialog.Builder(this)
            .setTitle(dev.deviceName)
            .setItems(actions.toTypedArray()) { _, which ->
                when (actions[which]) {
                    "授权接入" -> server.approveDevice(dev.deviceId)
                    "重命名设备" -> showRenameDeviceDialog(dev)
                    "删除授权（需重新配对）" -> server.revokeDevice(dev.deviceId)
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
                    server.renameDevice(dev.deviceId, newName)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun renderMessages() {
        chatContainer.removeAllViews()
        val msgs = store.getMessages()
        msgs.forEach { msg ->
            val isServer = msg.senderSide == SenderSide.SERVER
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (isServer) Gravity.END else Gravity.START
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 16
                }
                layoutParams = lp
            }

            val senderLabel = TextView(this).apply {
                text = if (isServer) "手机服务端" else msg.peerDeviceName
                textSize = 11sp
                setTextColor(Color.parseColor("#6B7280"))
                setPadding(6, 0, 6, 4)
            }
            row.addView(senderLabel)

            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = 22f
                    setColor(
                        when {
                            msg.kind == MessageKind.RECALLED -> Color.parseColor("#E5E7EB")
                            isServer -> Color.parseColor("#2563EB")
                            else -> Color.parseColor("#FFFFFF")
                        }
                    )
                }
                setPadding(24, 18, 24, 18)
                val maxW = (resources.displayMetrics.widthPixels * 0.78f).toInt()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    // 限制最大宽度交给子视图控制
                }
                minimumWidth = 80
                setOnLongClickListener {
                    showMessageActionsDialog(msg)
                    true
                }
                tag = maxW
            }

            val bodyTv = TextView(this).apply {
                text = when (msg.kind) {
                    MessageKind.RECALLED -> "已撤回"
                    MessageKind.FILE -> "${msg.fileShortcut?.displayName ?: msg.text} (${msg.fileShortcut?.sizeBytes ?: 0L} B)"
                    MessageKind.TEXT -> msg.text
                }
                textSize = if (msg.kind == MessageKind.RECALLED) 13sp else 14sp
                setTextColor(
                    when {
                        msg.kind == MessageKind.RECALLED -> Color.parseColor("#6B7280")
                        isServer -> Color.WHITE
                        else -> Color.parseColor("#1F2328")
                    }
                )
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

    private fun attachInlinePreviewIfSupported(bubble: LinearLayout, sc: FileShortcut) {
        val lower = sc.displayName.lowercase()
        val mime = sc.mimeType.lowercase()

        if (mime.startsWith("image/")) {
            val uri = Uri.parse(sc.sourceUriOrPath)
            val bmp = runCatching {
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (bmp != null) {
                val iv = ImageView(this).apply {
                    setImageBitmap(bmp)
                    adjustViewBounds = true
                    maxHeight = 420
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 10 }
                    layoutParams = lp
                }
                bubble.addView(iv)
            }
            return
        }

        if (mime == "application/pdf" || lower.endsWith(".pdf")) {
            ioPool.execute {
                val cachedPng = OfflinePreviewHelper.renderPdfFirstPageToCache(this, sc)
                if (cachedPng != null && cachedPng.exists()) {
                    val bmp = runCatching { BitmapFactory.decodeFile(cachedPng.absolutePath) }.getOrNull()
                    if (bmp != null) {
                        runOnUiThread {
                            val iv = ImageView(this).apply {
                                setImageBitmap(bmp)
                                adjustViewBounds = true
                                maxHeight = 420
                                val lp = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { topMargin = 10 }
                                layoutParams = lp
                            }
                            bubble.addView(iv)
                        }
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
                textSize = 12sp
                setTextColor(Color.parseColor("#374151"))
                setBackgroundColor(Color.parseColor("#F3F4F6"))
                setPadding(12, 10, 12, 10)
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 10 }
                layoutParams = lp
            }
            bubble.addView(previewTv)
            ioPool.execute {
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
        if (msg.kind == MessageKind.FILE && msg.fileShortcut != null) {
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
                    "导出/下载文件" -> {
                        val sc = msg.fileShortcut ?: return@setItems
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
                    "撤回" -> server.recallMessage(msg.msgId)
                    "删除" -> server.deleteMessage(msg.msgId)
                }
            }
            .show()
    }
}
