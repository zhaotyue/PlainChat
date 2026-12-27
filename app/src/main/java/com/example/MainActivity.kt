package com.example

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : Activity(), ChatServerListener {

    private data class BubbleTheme(val bgColor: Int, val textColor: Int, val borderColor: Int)

    private val webPalette = listOf(
        BubbleTheme(Color.parseColor("#E0F2FE"), Color.parseColor("#0C4A6E"), Color.parseColor("#BAE6FD")),
        BubbleTheme(Color.parseColor("#DCFCE7"), Color.parseColor("#14532D"), Color.parseColor("#BBF7D0")),
        BubbleTheme(Color.parseColor("#FEF3C7"), Color.parseColor("#78350F"), Color.parseColor("#FDE68A")),
        BubbleTheme(Color.parseColor("#EDE9FE"), Color.parseColor("#4C1D95"), Color.parseColor("#DDD6FE")),
        BubbleTheme(Color.parseColor("#FCE7F3"), Color.parseColor("#831843"), Color.parseColor("#FBCFE8")),
        BubbleTheme(Color.parseColor("#CCFBF1"), Color.parseColor("#134E4A"), Color.parseColor("#99F6E4")),
        BubbleTheme(Color.parseColor("#FFEDD5"), Color.parseColor("#7C2D12"), Color.parseColor("#FED7AA")),
        BubbleTheme(Color.parseColor("#E0E7FF"), Color.parseColor("#312E81"), Color.parseColor("#C7D2FE"))
    )

    private val ioPool = Executors.newCachedThreadPool { r ->
        Thread(r, "PlainChat-IO").apply { isDaemon = true }
    }

    private lateinit var store: ChatStore
    private lateinit var deletedDeviceStore: DeletedDeviceStore
    private lateinit var server: LocalChatServer
    private lateinit var statusDot: View
    private lateinit var tvLanInfo: TextView
    private lateinit var deviceStrip: LinearLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var etMessage: EditText

    private val hiddenDeviceKeys = LinkedHashSet<String>()
    private val permanentlyDeletedDeviceKeys = LinkedHashSet<String>()
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var currentPrimaryUrl: String = ""
    private var pendingExportShortcut: FileShortcut? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootContainer = findViewById<View>(R.id.rootContainer)
        WindowInsetsHelper.applyEdgeToEdgeInsets(rootContainer)

        statusDot = findViewById(R.id.statusDot)
        tvLanInfo = findViewById(R.id.tvLanInfo)
        deviceStrip = findViewById(R.id.deviceStrip)
        chatScrollView = findViewById(R.id.chatScrollView)
        chatContainer = findViewById(R.id.chatContainer)
        etMessage = findViewById(R.id.etMessage)

        store = ChatStore(this)
        deletedDeviceStore = DeletedDeviceStore(this)
        permanentlyDeletedDeviceKeys.addAll(deletedDeviceStore.loadDeletedKeys())

        val appTitle = getString(R.string.app_name)
        server = LocalChatServer(
            context = this,
            store = store,
            listener = this,
            webHtmlProvider = { WebChatPage.buildHtml(appTitle) }
        )

        findViewById<Button>(R.id.btnCopyUrl).setOnClickListener {
            if (currentPrimaryUrl.isNotEmpty()) {
                copyText(currentPrimaryUrl, getString(R.string.toast_url_copied))
            } else {
                refreshLanAddressBanner()
            }
        }
        findViewById<Button>(R.id.btnRefreshIp).setOnClickListener {
            refreshLanAddressBanner()
        }
        findViewById<Button>(R.id.btnAttach).setOnClickListener {
            openFilePickerForSend()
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
            runIo { server.sendServerText(text) }
        }
        btnSend.setOnLongClickListener {
            openFilePickerForSend()
            true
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
        server.shutdown()
        ioPool.shutdownNow()
    }

    override fun onStateChanged() {
        if (isFinishing || isDestroyed) return
        refreshLanAddressBanner()
        renderAll()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_PICK_FILE -> {
                val uri = data.data ?: return
                val takeFlags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
                if (takeFlags != 0) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                }
                val rawMime = runCatching { contentResolver.getType(uri) }.getOrNull()
                runIo {
                    val (name, size) = queryFileMeta(uri)
                    server.sendServerFileShortcut(
                        uri = uri,
                        displayName = name,
                        sizeBytes = size,
                        mimeType = rawMime.orEmpty()
                    )
                }
            }

            REQ_SAVE_FILE -> {
                val dstUri = data.data ?: return
                val sc = pendingExportShortcut ?: return
                pendingExportShortcut = null
                runIo {
                    val ok = copyShortcutToUri(sc, dstUri)
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            if (ok) "已导出：${sc.displayName}" else "导出失败",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun runIo(block: () -> Unit) {
        if (ioPool.isShutdown) return
        runCatching { ioPool.execute { runCatching(block) } }
    }

    private fun formatMessageTime(msg: ChatMessage): String {
        val ts = msg.timestamp
        if (ts <= 0L) return ""
        return runCatching { timeFormatter.format(Date(ts)) }.getOrDefault("")
    }

    private fun themeFor(side: SenderSide, peerId: String, peerName: String): BubbleTheme {
        if (side == SenderSide.SERVER) {
            return BubbleTheme(
                bgColor = Color.parseColor("#1D4ED8"),
                textColor = Color.WHITE,
                borderColor = Color.parseColor("#1E40AF")
            )
        }
        val key = peerId.ifBlank { peerName.ifBlank { "web_default" } }
        return webPalette[abs(key.hashCode()) % webPalette.size]
    }

    private fun bubbleThemeFor(msg: ChatMessage): BubbleTheme {
        if (msg.kind == MessageKind.RECALLED) {
            return BubbleTheme(
                bgColor = Color.parseColor("#E2E8F0"),
                textColor = Color.parseColor("#64748B"),
                borderColor = Color.parseColor("#CBD5E1")
            )
        }
        return themeFor(msg.senderSide, msg.peerDeviceId, msg.peerDeviceName)
    }

    private fun msgDeviceKey(msg: ChatMessage): String {
        if (msg.senderSide == SenderSide.SERVER) return SERVER_KEY
        return msg.peerDeviceId.ifBlank { msg.peerDeviceName.ifBlank { "web_default" } }
    }

    private fun deviceKeys(dev: WebDevice): Set<String> = linkedSetOf<String>().apply {
        if (dev.deviceId.isNotBlank()) add(dev.deviceId.trim())
        if (dev.deviceName.isNotBlank()) add(dev.deviceName.trim())
        if (isEmpty()) add("web_default")
    }

    private fun isDeviceDeleted(dev: WebDevice): Boolean =
        deviceKeys(dev).any { it in permanentlyDeletedDeviceKeys }

    private fun isMsgDeviceDeleted(msg: ChatMessage): Boolean {
        if (msg.senderSide == SenderSide.SERVER) return false
        val idKey = msg.peerDeviceId.trim()
        val nameKey = msg.peerDeviceName.trim()
        return (idKey.isNotEmpty() && idKey in permanentlyDeletedDeviceKeys) ||
            (nameKey.isNotEmpty() && nameKey in permanentlyDeletedDeviceKeys)
    }

    private fun deleteDevicePermanently(dev: WebDevice) {
        val keys = deviceKeys(dev)
        permanentlyDeletedDeviceKeys.addAll(keys)
        hiddenDeviceKeys.removeAll(keys)
        deletedDeviceStore.saveDeletedKeys(permanentlyDeletedDeviceKeys)
        runIo { server.revokeDevice(dev.deviceId) }
        Toast.makeText(this, "已删除设备「${dev.deviceName}」", Toast.LENGTH_SHORT).show()
        renderAll()
    }

    private fun toggleDeviceHidden(devKey: String, labelText: String) {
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

    private fun refreshLanAddressBanner() {
        val ips = LanAddressProvider.getLocalIpv4Addresses(this)
        val dotColor = if (server.isRunning() && server.httpPort > 0 && ips.isNotEmpty()) {
            getColor(R.color.pc_status_ok)
        } else {
            getColor(R.color.pc_status_warn)
        }
        (statusDot.background as? GradientDrawable)?.setColor(dotColor)

        if (!server.isRunning() || server.httpPort <= 0) {
            currentPrimaryUrl = ""
            tvLanInfo.text = getString(R.string.status_starting)
            return
        }
        if (ips.isEmpty()) {
            currentPrimaryUrl = ""
            tvLanInfo.text = getString(R.string.status_no_lan)
            return
        }

        val primaryIp = ips.first()
        currentPrimaryUrl = "http://$primaryIp:${server.httpPort}"
        val httpsPart = if (server.httpsEnabled && server.httpsPort > 0) {
            " · https://$primaryIp:${server.httpsPort}"
        } else {
            ""
        }
        val extraIps = if (ips.size > 1) " (其他: ${ips.drop(1).joinToString(", ")})" else ""
        tvLanInfo.text = "$currentPrimaryUrl$httpsPart$extraIps"
    }

    private fun renderAll() {
        val devices = store.listDevices().filterNot { isDeviceDeleted(it) }
        renderDevices(devices)
        renderMessages()
    }

    private fun makeChipDrawable(bg: Int, border: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(999).toFloat()
        setColor(bg)
        setStroke(dp(1), border)
    }

    private fun renderDevices(
        devices: List<WebDevice> = store.listDevices().filterNot { isDeviceDeleted(it) }
    ) {
        deviceStrip.removeAllViews()

        val serverHidden = SERVER_KEY in hiddenDeviceKeys
        val serverTheme = themeFor(SenderSide.SERVER, "", getString(R.string.label_server))
        deviceStrip.addView(buildDeviceChip(
            text = if (serverHidden) "服务端 [已隐藏]" else "服务端",
            theme = serverTheme,
            hidden = serverHidden,
            onClick = { toggleDeviceHidden(SERVER_KEY, getString(R.string.label_server)) },
            onLongClick = null
        ))

        if (devices.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = getString(R.string.empty_devices)
                textSize = 12f
                setTextColor(getColor(R.color.pc_text_secondary))
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            deviceStrip.addView(emptyTv)
            return
        }

        devices.forEach { dev ->
            val devKey = dev.deviceId.ifBlank { dev.deviceName }
            val isHidden = devKey in hiddenDeviceKeys
            val theme = themeFor(SenderSide.WEB, dev.deviceId, dev.deviceName)
            val stateTag = when {
                isHidden -> " [已隐藏]"
                dev.status == AuthStatus.REVOKED -> " [已移除]"
                dev.status == AuthStatus.PENDING -> " [待授权]"
                dev.online -> " [在线]"
                else -> " [离线]"
            }
            deviceStrip.addView(buildDeviceChip(
                text = "${dev.deviceName}$stateTag",
                theme = theme,
                hidden = isHidden,
                onClick = { toggleDeviceHidden(devKey, dev.deviceName) },
                onLongClick = { showDeviceManageDialog(dev) }
            ))
        }
    }

    private fun buildDeviceChip(
        text: String,
        theme: BubbleTheme,
        hidden: Boolean,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)?
    ): View {
        val wrapper = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(48)
            ).apply {
                marginEnd = dp(8)
            }
            isClickable = true
            isFocusable = true
            contentDescription = text
            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }
        val pill = TextView(this).apply {
            this.text = text
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            alpha = if (hidden) 0.55f else 1.0f
            setTextColor(theme.textColor)
            gravity = Gravity.CENTER_VERTICAL
            background = makeChipDrawable(theme.bgColor, theme.borderColor)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        wrapper.addView(pill)
        return wrapper
    }

    private fun renderMessages() {
        chatContainer.removeAllViews()
        val allMsgs = store.getMessages().filterNot { isMsgDeviceDeleted(it) }
        val visibleMsgs = allMsgs.filter { msgDeviceKey(it) !in hiddenDeviceKeys }

        if (visibleMsgs.isEmpty()) {
            val emptyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(48), dp(24), dp(48))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val titleTv = TextView(this).apply {
                text = if (allMsgs.isEmpty()) getString(R.string.empty_chat_title)
                else getString(R.string.empty_chat_hidden)
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.pc_text_primary))
            }
            emptyCard.addView(titleTv)
            if (allMsgs.isEmpty()) {
                emptyCard.addView(TextView(this).apply {
                    text = getString(R.string.empty_chat_subtitle)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTextColor(getColor(R.color.pc_text_secondary))
                    setPadding(0, dp(8), 0, 0)
                })
            }
            chatContainer.addView(emptyCard)
            return
        }

        visibleMsgs.forEach { msg ->
            chatContainer.addView(buildMessageRow(msg))
        }

        chatScrollView.post {
            chatScrollView.fullScroll(ScrollView.FOCUS_DOWN)
        }
    }

    private fun buildMessageRow(msg: ChatMessage): View {
        val isServer = msg.senderSide == SenderSide.SERVER
        val gravitySide = if (isServer) Gravity.END else Gravity.START
        val devKey = msgDeviceKey(msg)
        val senderText = if (isServer) getString(R.string.label_server) else msg.peerDeviceName
        val senderTheme = themeFor(msg.senderSide, msg.peerDeviceId, msg.peerDeviceName)
        val bubbleTheme = bubbleThemeFor(msg)
        val timeText = formatMessageTime(msg)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = gravitySide
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(4)
                gravity = gravitySide
            }
        }

        val senderLabel = TextView(this).apply {
            text = senderText
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(senderTheme.textColor)
            background = makeChipDrawable(senderTheme.bgColor, senderTheme.borderColor)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { toggleDeviceHidden(devKey, senderText) }
        }
        val timeTv = TextView(this).apply {
            text = timeText
            textSize = 11f
            setTextColor(getColor(R.color.pc_text_secondary))
            setPadding(if (isServer) 0 else dp(6), 0, if (isServer) dp(6) else 0, 0)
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
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(bubbleTheme.bgColor)
                setStroke(dp(1), bubbleTheme.borderColor)
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = gravitySide
            }
            setOnClickListener {
                val sc = msg.fileShortcut
                if (msg.kind == MessageKind.FILE && sc != null) {
                    previewShortcut(sc)
                } else if (msg.kind == MessageKind.TEXT && msg.text.isNotEmpty()) {
                    copyText(msg.text, getString(R.string.toast_copied))
                }
            }
            setOnLongClickListener {
                showMessageActionsDialog(msg)
                true
            }
        }

        val bodyTv = TextView(this).apply {
            val sc = msg.fileShortcut
            text = when (msg.kind) {
                MessageKind.RECALLED -> "已撤回"
                MessageKind.FILE -> FileTypeHelper.formatCompactLabel(sc)
                MessageKind.TEXT -> msg.text
            }
            textSize = if (msg.kind == MessageKind.RECALLED) 13f else 14f
            if (msg.kind == MessageKind.FILE) setTypeface(typeface, Typeface.BOLD)
            maxWidth = dp(240)
            setTextColor(bubbleTheme.textColor)
        }
        bubble.addView(bodyTv)

        val sc = msg.fileShortcut
        if (msg.kind == MessageKind.FILE && sc != null) {
            if (sc.sizeBytes > 0L) {
                bubble.addView(TextView(this).apply {
                    text = FileTypeHelper.formatFileSize(sc.sizeBytes)
                    textSize = 11f
                    alpha = 0.8f
                    setTextColor(bubbleTheme.textColor)
                    setPadding(0, dp(2), 0, 0)
                })
            }
            attachInlinePreview(bubble, sc)
        }

        row.addView(bubble)
        return row
    }

    private fun attachInlinePreview(bubble: LinearLayout, sc: FileShortcut) {
        when {
            FileTypeHelper.isImage(sc) -> {
                val iv = ImageView(this).apply {
                    tag = sc.fileId
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = sc.displayName
                    layoutParams = LinearLayout.LayoutParams(dp(156), dp(156)).apply {
                        topMargin = dp(8)
                    }
                    setOnClickListener { previewShortcut(sc) }
                }
                bubble.addView(iv)
                runIo {
                    val bmp = OfflinePreviewHelper.decodeSampledBitmapCached(this, sc, 720)
                    if (bmp != null) {
                        runOnUiThread {
                            if (iv.tag == sc.fileId) iv.setImageBitmap(bmp)
                        }
                    }
                }
            }

            FileTypeHelper.isPdf(sc) -> {
                val iv = ImageView(this).apply {
                    tag = sc.fileId
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = sc.displayName
                    layoutParams = LinearLayout.LayoutParams(dp(156), dp(156)).apply {
                        topMargin = dp(8)
                    }
                    setOnClickListener { previewShortcut(sc) }
                }
                bubble.addView(iv)
                runIo {
                    val bmp = OfflinePreviewHelper.renderPdfFirstPageBitmap(this, sc)
                    if (bmp != null) {
                        runOnUiThread {
                            if (iv.tag == sc.fileId) iv.setImageBitmap(bmp)
                        }
                    }
                }
            }

            FileTypeHelper.isText(sc) || FileTypeHelper.isOffice(sc) -> {
                val previewTv = TextView(this).apply {
                    tag = sc.fileId
                    text = "加载预览中..."
                    textSize = 12f
                    maxLines = 5
                    maxWidth = dp(220)
                    setTextColor(getColor(R.color.pc_text_primary))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(Color.parseColor("#CCF8FAFC"))
                    }
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(8)
                    }
                }
                bubble.addView(previewTv)
                runIo {
                    val content = if (FileTypeHelper.isText(sc)) {
                        OfflinePreviewHelper.buildTextPreview(this, sc, 400)
                    } else {
                        OfflinePreviewHelper.buildLightweightOfficePreview(this, sc, 400)
                    }
                    runOnUiThread {
                        if (previewTv.tag == sc.fileId) previewTv.text = content
                    }
                }
            }
        }
    }

    private fun previewShortcut(sc: FileShortcut) {
        PreviewDialogs.previewShortcut(
            activity = this,
            sc = sc,
            runIo = ::runIo,
            onCopy = { copyText(it, getString(R.string.toast_copied)) },
            onExportApk = ::openExportPicker
        )
    }

    private fun openFilePickerForSend() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { startActivityForResult(intent, REQ_PICK_FILE) }
            .onFailure {
                Toast.makeText(this, getString(R.string.toast_picker_error), Toast.LENGTH_SHORT).show()
            }
    }

    private fun openExportPicker(sc: FileShortcut) {
        pendingExportShortcut = sc
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = sc.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_TITLE, sc.displayName)
        }
        runCatching { startActivityForResult(intent, REQ_SAVE_FILE) }
            .onFailure {
                Toast.makeText(this, getString(R.string.toast_export_error), Toast.LENGTH_SHORT).show()
            }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文件"
        var size = 0L
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun copyShortcutToUri(shortcut: FileShortcut, dstUri: Uri): Boolean {
        val inp = OfflinePreviewHelper.openStream(this, Uri.parse(shortcut.sourceUriOrPath))
            ?: return false
        return inp.use { input ->
            contentResolver.openOutputStream(dstUri)?.use { output ->
                val buf = ByteArray(32 * 1024)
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

    private fun copyText(text: String, successToast: String) {
        if (text.isEmpty()) return
        val ok = runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@runCatching false
            cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
            true
        }.getOrDefault(false)
        Toast.makeText(
            this,
            if (ok) successToast else getString(R.string.toast_copy_failed),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showClearCacheDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_clear_title))
            .setMessage(getString(R.string.dialog_clear_message))
            .setPositiveButton(getString(R.string.dialog_clear_confirm)) { _, _ ->
                runIo {
                    server.clearAllCache()
                    runOnUiThread {
                        Toast.makeText(this, getString(R.string.toast_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .show()
    }

    private fun showDeviceManageDialog(dev: WebDevice) {
        val actions = ArrayList<String>()
        if (dev.status != AuthStatus.APPROVED) actions.add(getString(R.string.action_approve))
        actions.add(getString(R.string.action_rename))
        if (dev.status != AuthStatus.REVOKED) actions.add(getString(R.string.action_revoke))
        actions.add(getString(R.string.action_delete_device))

        AlertDialog.Builder(this)
            .setTitle(dev.deviceName)
            .setItems(actions.toTypedArray()) { _, which ->
                when (actions[which]) {
                    getString(R.string.action_approve) -> runIo { server.approveDevice(dev.deviceId) }
                    getString(R.string.action_rename) -> showRenameDeviceDialog(dev)
                    getString(R.string.action_revoke) -> runIo { server.revokeDevice(dev.deviceId) }
                    getString(R.string.action_delete_device) -> deleteDevicePermanently(dev)
                }
            }
            .show()
    }

    private fun showRenameDeviceDialog(dev: WebDevice) {
        val input = EditText(this).apply {
            setText(dev.deviceName)
            setSelection(text.length)
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_rename_title))
            .setView(input)
            .setPositiveButton(getString(R.string.dialog_save)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) runIo { server.renameDevice(dev.deviceId, newName) }
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .show()
    }

    private fun showMessageActionsDialog(msg: ChatMessage) {
        val options = ArrayList<String>()
        if (msg.kind == MessageKind.TEXT && msg.text.isNotEmpty()) {
            options.add(getString(R.string.action_copy_text))
        }
        val sc = msg.fileShortcut
        if (msg.kind == MessageKind.FILE && sc != null) {
            options.add(getString(R.string.action_preview))
            options.add(getString(R.string.action_export))
        }
        if (msg.kind != MessageKind.RECALLED) options.add(getString(R.string.action_recall))
        options.add(getString(R.string.action_delete))

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_message_actions))
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    getString(R.string.action_copy_text) -> copyText(msg.text, getString(R.string.toast_copied))
                    getString(R.string.action_preview) -> if (sc != null) previewShortcut(sc)
                    getString(R.string.action_export) -> if (sc != null) openExportPicker(sc)
                    getString(R.string.action_recall) -> runIo { server.recallMessage(msg.msgId) }
                    getString(R.string.action_delete) -> runIo { server.deleteMessage(msg.msgId) }
                }
            }
            .show()
    }

    private companion object {
        const val SERVER_KEY = "SERVER"
        const val REQ_PICK_FILE = 1001
        const val REQ_SAVE_FILE = 1002
    }
}
