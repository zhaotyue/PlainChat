package com.example

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLServerSocket

interface ChatServerListener {
    fun onStateChanged()
}

/**
 * Embedded HTTP/HTTPS + RFC 6455 WebSocket server using only JDK & Android framework APIs.
 * Supports range-resumable file downloads, authenticated browser uploads, and real-time sync.
 */
class LocalChatServer(
    context: Context,
    private val store: ChatStore,
    private val listener: ChatServerListener,
    private val webHtmlProvider: () -> String
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "PlainChat-Srv").apply { isDaemon = true }
    }
    private val uploadDir = File(appContext.filesDir, "plainchat_uploads").apply { mkdirs() }

    private var httpServerSocket: ServerSocket? = null
    private var httpsServerSocket: ServerSocket? = null

    @Volatile
    var httpPort: Int = 8080
        private set

    @Volatile
    var httpsPort: Int = 0
        private set

    @Volatile
    var httpsEnabled: Boolean = false
        private set

    private data class WsClient(
        val sessionId: String,
        @Volatile var deviceId: String,
        val out: OutputStream,
        val socket: Socket
    )

    private val wsClients = ConcurrentHashMap<String, WsClient>()

    fun isRunning(): Boolean = running.get()

    fun start(preferredHttpPort: Int = 8080, preferredHttpsPort: Int = 8443) {
        if (running.getAndSet(true)) return

        submitSafe {
            val httpSock = bindServerSocket(preferredHttpPort)
            httpServerSocket = httpSock
            httpPort = httpSock?.localPort ?: 0

            val sslFactory = LocalTlsConfig.createServerSocketFactory(appContext)
            if (sslFactory != null) {
                val rawSsl = runCatching {
                    val s = sslFactory.createServerSocket() as SSLServerSocket
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(preferredHttpsPort), 64)
                    s
                }.getOrNull()
                httpsServerSocket = rawSsl
                httpsPort = rawSsl?.localPort ?: 0
                httpsEnabled = rawSsl != null
            } else {
                httpsServerSocket = null
                httpsPort = 0
                httpsEnabled = false
            }

            if (httpSock != null) {
                submitSafe { acceptLoop(httpSock) }
            }
            httpsServerSocket?.let { sslSock ->
                submitSafe { acceptLoop(sslSock) }
            }
            notifyUi()
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        wsClients.values.forEach { client -> runCatching { client.socket.close() } }
        wsClients.clear()
        runCatching { httpServerSocket?.close() }
        runCatching { httpsServerSocket?.close() }
        httpServerSocket = null
        httpsServerSocket = null
        httpPort = 0
        httpsPort = 0
        httpsEnabled = false
        notifyUi()
    }

    fun shutdown() {
        stop()
        workerPool.shutdownNow()
    }

    private fun submitSafe(block: () -> Unit) {
        if (workerPool.isShutdown) return
        runCatching {
            workerPool.execute { runCatching(block) }
        }
    }

    fun sendServerText(text: String): ChatMessage? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val msg = ChatMessage(
            msgId = UUID.randomUUID().toString(),
            peerDeviceId = "",
            peerDeviceName = "手机服务端",
            senderSide = SenderSide.SERVER,
            kind = MessageKind.TEXT,
            text = clean,
            timestamp = System.currentTimeMillis()
        )
        publishMessage(msg)
        return msg
    }

    fun sendServerFileShortcut(
        uri: Uri,
        displayName: String,
        sizeBytes: Long,
        mimeType: String
    ): ChatMessage {
        val finalName = FileTypeHelper.sanitizeDisplayName(displayName)
        val finalMime = FileTypeHelper.resolveMimeType(finalName, mimeType)
        val shortcut = FileShortcut(
            fileId = UUID.randomUUID().toString(),
            displayName = finalName,
            sourceUriOrPath = uri.toString(),
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            mimeType = finalMime,
            lastModified = System.currentTimeMillis()
        )
        val msg = ChatMessage(
            msgId = UUID.randomUUID().toString(),
            peerDeviceId = "",
            peerDeviceName = "手机服务端",
            senderSide = SenderSide.SERVER,
            kind = MessageKind.FILE,
            text = finalName,
            timestamp = System.currentTimeMillis(),
            fileShortcut = shortcut
        )
        publishMessage(msg)
        return msg
    }

    private fun publishMessage(msg: ChatMessage) {
        store.appendMessage(msg)
        broadcastJson(JSONObject().apply {
            put("type", "message")
            put("message", msg.toJson())
        })
        notifyUi()
    }

    fun recallMessage(msgId: String) {
        val recalled = store.recallMessage(msgId) ?: return
        broadcastJson(JSONObject().apply {
            put("type", "recalled")
            put("message", recalled.toJson())
        })
        notifyUi()
    }

    fun deleteMessage(msgId: String) {
        if (!store.deleteMessage(msgId)) return
        broadcastJson(JSONObject().apply {
            put("type", "deleted")
            put("msgId", msgId)
        })
        notifyUi()
    }

    fun approveDevice(deviceId: String) {
        val dev = store.approveDevice(deviceId) ?: return
        val online = wsClients.values.any { it.deviceId == deviceId }
        store.setDeviceOnline(deviceId, online)
        sendToDevice(deviceId, JSONObject().apply {
            put("type", "auth_state")
            put("status", AuthStatus.APPROVED.name)
            put("deviceName", dev.deviceName)
        })
        if (online) {
            wsClients.values.filter { it.deviceId == deviceId }.forEach { client ->
                sendSnapshotToClient(client, dev)
            }
        }
        broadcastDevices()
        notifyUi()
    }

    fun renameDevice(deviceId: String, newName: String) {
        val dev = store.renameDevice(deviceId, newName) ?: return
        sendToDevice(deviceId, JSONObject().apply {
            put("type", "device_renamed")
            put("deviceName", dev.deviceName)
        })
        broadcastDevices()
        notifyUi()
    }

    fun revokeDevice(deviceId: String) {
        store.revokeDeviceAuth(deviceId) ?: return
        val targets = wsClients.values.filter { it.deviceId == deviceId }
        val payload = JSONObject().apply {
            put("type", "auth_state")
            put("status", AuthStatus.REVOKED.name)
        }.toString()
        targets.forEach { client ->
            writeWsSafely(client, payload)
            runCatching { client.socket.close() }
            wsClients.remove(client.sessionId)
        }
        broadcastDevices()
        notifyUi()
    }

    fun clearAllCache() {
        store.clearCacheAndHistory()
        OfflinePreviewHelper.clearCaches()
        uploadDir.listFiles()?.forEach { it.deleteRecursively() }
        broadcastJson(JSONObject().apply { put("type", "cache_cleared") })
        notifyUi()
    }

    private fun bindServerSocket(preferredPort: Int): ServerSocket? {
        return runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort), 64)
            }
        }.getOrElse {
            runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0), 64)
                }
            }.getOrNull()
        }
    }

    private fun acceptLoop(serverSocket: ServerSocket) {
        while (running.get() && !serverSocket.isClosed) {
            val client = try {
                serverSocket.accept()
            } catch (_: Exception) {
                if (!running.get() || serverSocket.isClosed) break
                continue
            }
            submitSafe { handleConnection(client) }
        }
    }

    private fun handleConnection(socket: Socket) {
        runCatching {
            socket.use { sock ->
                sock.soTimeout = SOCKET_TIMEOUT_MS
                val rawIn = BufferedInputStream(sock.getInputStream())
                val out = BufferedOutputStream(sock.getOutputStream())

                val requestLine = readAsciiLine(rawIn) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]

                val headers = LinkedHashMap<String, String>()
                var headerCount = 0
                while (headerCount < MAX_HEADERS) {
                    val line = readAsciiLine(rawIn) ?: return
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim().lowercase()
                        val value = line.substring(colon + 1).trim()
                        headers[key] = value
                    }
                    headerCount++
                }

                val pathOnly = rawTarget.substringBefore('?')
                val decodedPath = runCatching { URLDecoder.decode(pathOnly, "UTF-8") }
                    .getOrDefault(pathOnly)

                val upgradeHeader = headers["upgrade"]?.lowercase().orEmpty()
                if (method == "GET" && upgradeHeader.contains("websocket")) {
                    handleWebSocket(sock, rawIn, out, headers)
                    return
                }

                when {
                    method == "GET" && (decodedPath == "/" || decodedPath == "/index.html") -> {
                        val htmlBytes = webHtmlProvider().toByteArray(Charsets.UTF_8)
                        writeHttpResponse(
                            out = out,
                            statusCode = 200,
                            statusText = "OK",
                            contentType = "text/html; charset=utf-8",
                            contentLength = htmlBytes.size.toLong(),
                            extraHeaders = "Cache-Control: no-store\r\n"
                        )
                        out.write(htmlBytes)
                        out.flush()
                    }

                    method == "POST" && decodedPath == "/api/upload" -> {
                        handleWebFileUpload(rawIn, headers, out)
                    }

                    method == "GET" && decodedPath.startsWith("/api/file/") -> {
                        val fileId = decodedPath.removePrefix("/api/file/").trim()
                        handleFileDownload(fileId, headers, out, headOnly = false)
                    }

                    method == "HEAD" && decodedPath.startsWith("/api/file/") -> {
                        val fileId = decodedPath.removePrefix("/api/file/").trim()
                        handleFileDownload(fileId, headers, out, headOnly = true)
                    }

                    else -> {
                        sendTextError(out, 404, "Not Found", "Not Found")
                    }
                }
            }
        }
    }

    private fun handleWebFileUpload(
        rawIn: BufferedInputStream,
        headers: Map<String, String>,
        out: OutputStream
    ) {
        val rawDevId = headers["x-device-id"]?.trim().orEmpty()
        val devId = runCatching { URLDecoder.decode(rawDevId, "UTF-8") }
            .getOrDefault(rawDevId)
            .trim()
        val dev = if (devId.isNotEmpty()) store.getDevice(devId) else null
        if (dev == null || dev.status != AuthStatus.APPROVED) {
            sendJsonError(out, 403, "Forbidden", "unauthorized")
            return
        }

        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        if (contentLength <= 0L || contentLength > MAX_UPLOAD_BYTES) {
            sendJsonError(out, 400, "Bad Request", "invalid_size")
            return
        }

        val encodedName = headers["x-file-name"].orEmpty()
        val decodedName = runCatching { URLDecoder.decode(encodedName, "UTF-8") }
            .getOrDefault(encodedName)
        val finalName = FileTypeHelper.sanitizeDisplayName(decodedName, fallback = "网页文件")

        val rawMime = headers["x-file-mime"]?.trim().orEmpty()
        val decodedMime = runCatching { URLDecoder.decode(rawMime, "UTF-8") }
            .getOrDefault(rawMime)
        val mime = FileTypeHelper.resolveMimeType(finalName, decodedMime)

        val fileId = UUID.randomUUID().toString()
        val outFile = File(uploadDir, "$fileId.bin")
        var written = 0L
        runCatching {
            FileOutputStream(outFile).use { fos ->
                val buf = ByteArray(IO_BUFFER_SIZE)
                while (written < contentLength) {
                    val toRead = minOf(buf.size.toLong(), contentLength - written).toInt()
                    val n = rawIn.read(buf, 0, toRead)
                    if (n <= 0) break
                    fos.write(buf, 0, n)
                    written += n.toLong()
                }
                fos.flush()
            }
        }.onFailure {
            outFile.delete()
            sendJsonError(out, 500, "Internal Server Error", "write_failed")
            return
        }

        if (written <= 0L) {
            outFile.delete()
            sendJsonError(out, 400, "Bad Request", "empty_stream")
            return
        }

        val shortcut = FileShortcut(
            fileId = fileId,
            displayName = finalName,
            sourceUriOrPath = Uri.fromFile(outFile).toString(),
            sizeBytes = written,
            mimeType = mime,
            lastModified = System.currentTimeMillis()
        )
        val msg = ChatMessage(
            msgId = UUID.randomUUID().toString(),
            peerDeviceId = dev.deviceId,
            peerDeviceName = dev.deviceName,
            senderSide = SenderSide.WEB,
            kind = MessageKind.FILE,
            text = finalName,
            timestamp = System.currentTimeMillis(),
            fileShortcut = shortcut
        )
        publishMessage(msg)

        val respBody = JSONObject()
            .put("ok", true)
            .put("msgId", msg.msgId)
            .toString()
            .toByteArray(Charsets.UTF_8)
        writeHttpResponse(
            out = out,
            statusCode = 200,
            statusText = "OK",
            contentType = "application/json; charset=utf-8",
            contentLength = respBody.size.toLong(),
            extraHeaders = "Cache-Control: no-store\r\n"
        )
        out.write(respBody)
        out.flush()
    }

    private fun handleFileDownload(
        fileId: String,
        headers: Map<String, String>,
        out: OutputStream,
        headOnly: Boolean
    ) {
        val shortcut = store.getShortcut(fileId)
        if (shortcut == null) {
            sendTextError(out, 404, "Not Found", "File shortcut not found", headOnly)
            return
        }

        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val totalSize = resolveStreamLength(uri, shortcut.sizeBytes)
        if (totalSize <= 0L) {
            sendTextError(out, 410, "Gone", "Source file unavailable", headOnly)
            return
        }

        var startOffset = 0L
        var endOffset = totalSize - 1L
        var isPartial = false

        val rangeHeader = headers["range"]
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").substringBefore(',').trim()
            val dashIdx = spec.indexOf('-')
            if (dashIdx >= 0) {
                val startStr = spec.substring(0, dashIdx).trim()
                val endStr = spec.substring(dashIdx + 1).trim()
                if (startStr.isEmpty() && endStr.isNotEmpty()) {
                    val suffixLen = endStr.toLongOrNull() ?: -1L
                    if (suffixLen > 0L) {
                        startOffset = (totalSize - suffixLen).coerceAtLeast(0L)
                        endOffset = totalSize - 1L
                        isPartial = true
                    }
                } else {
                    val parsedStart = startStr.toLongOrNull()
                    val parsedEnd = if (endStr.isEmpty()) totalSize - 1L else endStr.toLongOrNull()
                    if (parsedStart != null && parsedEnd != null &&
                        parsedStart in 0..parsedEnd && parsedEnd < totalSize
                    ) {
                        startOffset = parsedStart
                        endOffset = parsedEnd
                        isPartial = true
                    } else if (parsedStart != null && parsedStart >= totalSize) {
                        val headerText = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                            "Content-Range: bytes */$totalSize\r\n" +
                            "Content-Length: 0\r\n" +
                            "Connection: close\r\n\r\n"
                        out.write(headerText.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        return
                    }
                }
            }
        }

        val contentLength = endOffset - startOffset + 1L
        val safeFilename = FileTypeHelper.sanitizeHeaderFilename(shortcut.displayName)
        val encodedFilename = runCatching {
            URLEncoder.encode(shortcut.displayName, "UTF-8").replace("+", "%20")
        }.getOrDefault(safeFilename)
        val extraHeaders = buildString {
            append("Accept-Ranges: bytes\r\n")
            append("Content-Disposition: inline; filename=\"$safeFilename\"; filename*=UTF-8''$encodedFilename\r\n")
            if (isPartial) {
                append("Content-Range: bytes $startOffset-$endOffset/$totalSize\r\n")
            }
        }

        writeHttpResponse(
            out = out,
            statusCode = if (isPartial) 206 else 200,
            statusText = if (isPartial) "Partial Content" else "OK",
            contentType = shortcut.mimeType,
            contentLength = contentLength,
            extraHeaders = extraHeaders
        )

        if (headOnly) {
            out.flush()
            return
        }

        OfflinePreviewHelper.openStream(appContext, uri)?.use { rawStream ->
            skipFully(rawStream, startOffset)
            val buf = ByteArray(IO_BUFFER_SIZE)
            var remaining = contentLength
            while (remaining > 0L) {
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val readCount = rawStream.read(buf, 0, toRead)
                if (readCount <= 0) break
                out.write(buf, 0, readCount)
                remaining -= readCount.toLong()
            }
            out.flush()
        }
    }

    private fun resolveStreamLength(uri: Uri, fallbackSize: Long): Long {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: return fallbackSize)
            if (f.exists() && f.isFile) return f.length()
        }
        val afd = runCatching { appContext.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
        if (afd != null) {
            afd.use {
                if (it.length > 0L) return it.length
            }
        }
        return fallbackSize
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var skippedTotal = 0L
        val buf = ByteArray(IO_BUFFER_SIZE)
        while (skippedTotal < bytesToSkip) {
            val skipped = input.skip(bytesToSkip - skippedTotal)
            if (skipped > 0L) {
                skippedTotal += skipped
            } else {
                val toRead = minOf(buf.size.toLong(), bytesToSkip - skippedTotal).toInt()
                val n = input.read(buf, 0, toRead)
                if (n <= 0) break
                skippedTotal += n.toLong()
            }
        }
    }

    private fun handleWebSocket(
        socket: Socket,
        rawIn: BufferedInputStream,
        out: OutputStream,
        headers: Map<String, String>
    ) {
        val wsKey = headers["sec-websocket-key"] ?: return
        val acceptMagic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1")
            .digest((wsKey + acceptMagic).toByteArray(Charsets.US_ASCII))
        // android.util.Base64 works on API 24+ (java.util.Base64 requires API 26+)
        val acceptKey = Base64.encodeToString(sha1, Base64.NO_WRAP)

        val handshake = "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: $acceptKey\r\n\r\n"
        out.write(handshake.toByteArray(Charsets.US_ASCII))
        out.flush()

        val sessionId = UUID.randomUUID().toString()
        val client = WsClient(sessionId = sessionId, deviceId = "", out = out, socket = socket)
        wsClients[sessionId] = client

        try {
            while (running.get() && !socket.isClosed) {
                val frame = try {
                    readWsFrame(rawIn)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                } ?: break

                when (frame.opcode) {
                    0x8 -> break
                    0x9 -> synchronized(out) {
                        runCatching {
                            writeWsControlFrame(out, 0xA, frame.payload)
                            out.flush()
                        }
                    }
                    0x1 -> handleWsTextMessage(client, String(frame.payload, Charsets.UTF_8))
                }
            }
        } finally {
            wsClients.remove(sessionId)
            val devId = client.deviceId
            if (devId.isNotEmpty()) {
                val stillOnline = wsClients.values.any { it.deviceId == devId }
                store.setDeviceOnline(devId, stillOnline)
                broadcastDevices()
                notifyUi()
            }
        }
    }

    private fun handleWsTextMessage(client: WsClient, rawJson: String) {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val type = obj.optString("type", "")

        if (type == "hello") {
            val devId = obj.optString("deviceId", "").trim()
            if (devId.isEmpty()) return
            val reportedName = obj.optString("deviceName", "网页设备")
            client.deviceId = devId
            val dev = store.upsertDeviceOnConnect(devId, reportedName, online = true)
            when (dev.status) {
                AuthStatus.APPROVED -> {
                    sendToDevice(devId, JSONObject().apply {
                        put("type", "auth_state")
                        put("status", AuthStatus.APPROVED.name)
                        put("deviceName", dev.deviceName)
                    })
                    sendSnapshotToClient(client, dev)
                }
                AuthStatus.REVOKED -> {
                    sendToDevice(devId, JSONObject().apply {
                        put("type", "auth_state")
                        put("status", AuthStatus.REVOKED.name)
                    })
                }
                AuthStatus.PENDING -> {
                    sendToDevice(devId, JSONObject().apply {
                        put("type", "auth_state")
                        put("status", AuthStatus.PENDING.name)
                        put("deviceName", dev.deviceName)
                    })
                }
            }
            broadcastDevices()
            notifyUi()
            return
        }

        val devId = client.deviceId
        if (devId.isEmpty()) return
        val currentDev = store.getDevice(devId) ?: return
        if (currentDev.status != AuthStatus.APPROVED) {
            sendToDevice(devId, JSONObject().apply {
                put("type", "auth_state")
                put("status", currentDev.status.name)
            })
            return
        }

        when (type) {
            "send_text" -> {
                val text = obj.optString("text", "").trim()
                if (text.isEmpty()) return
                val msg = ChatMessage(
                    msgId = UUID.randomUUID().toString(),
                    peerDeviceId = currentDev.deviceId,
                    peerDeviceName = currentDev.deviceName,
                    senderSide = SenderSide.WEB,
                    kind = MessageKind.TEXT,
                    text = text,
                    timestamp = System.currentTimeMillis()
                )
                publishMessage(msg)
            }

            "recall" -> {
                val msgId = obj.optString("msgId", "").trim()
                if (msgId.isNotEmpty()) recallMessage(msgId)
            }

            "delete" -> {
                val msgId = obj.optString("msgId", "").trim()
                if (msgId.isNotEmpty()) deleteMessage(msgId)
            }
        }
    }

    private fun sendSnapshotToClient(client: WsClient, dev: WebDevice) {
        val msgArr = JSONArray()
        store.getMessages().forEach { msgArr.put(it.toJson()) }
        val snap = JSONObject().apply {
            put("type", "snapshot")
            put("deviceId", dev.deviceId)
            put("deviceName", dev.deviceName)
            put("messages", msgArr)
        }
        writeWsSafely(client, snap.toString())
    }

    private fun sendToDevice(deviceId: String, payload: JSONObject) {
        val text = payload.toString()
        wsClients.values.filter { it.deviceId == deviceId }.forEach { client ->
            writeWsSafely(client, text)
        }
    }

    private fun broadcastDevices() {
        val arr = JSONArray()
        store.listDevices().forEach { d ->
            val onlineNow = wsClients.values.any { it.deviceId == d.deviceId }
            arr.put(d.copy(online = onlineNow).toJson())
        }
        broadcastJson(JSONObject().apply {
            put("type", "devices")
            put("devices", arr)
        })
    }

    private fun broadcastJson(payload: JSONObject) {
        val text = payload.toString()
        val isAuthState = payload.optString("type") == "auth_state"
        wsClients.values.forEach { client ->
            val devId = client.deviceId
            if (devId.isNotEmpty()) {
                val dev = store.getDevice(devId)
                if (dev?.status == AuthStatus.APPROVED || isAuthState) {
                    writeWsSafely(client, text)
                }
            }
        }
    }

    private fun writeWsSafely(client: WsClient, text: String) {
        synchronized(client.out) {
            runCatching {
                writeWsControlFrame(client.out, 0x1, text.toByteArray(Charsets.UTF_8))
                client.out.flush()
            }.onFailure {
                runCatching { client.socket.close() }
                wsClients.remove(client.sessionId)
            }
        }
    }

    private fun sendJsonError(out: OutputStream, status: Int, reason: String, code: String) {
        val body = JSONObject().put("ok", false).put("error", code).toString()
            .toByteArray(Charsets.UTF_8)
        writeHttpResponse(
            out = out,
            statusCode = status,
            statusText = reason,
            contentType = "application/json; charset=utf-8",
            contentLength = body.size.toLong(),
            extraHeaders = "Cache-Control: no-store\r\n"
        )
        out.write(body)
        out.flush()
    }

    private fun sendTextError(
        out: OutputStream,
        status: Int,
        reason: String,
        message: String,
        headOnly: Boolean = false
    ) {
        val body = message.toByteArray(Charsets.UTF_8)
        writeHttpResponse(
            out = out,
            statusCode = status,
            statusText = reason,
            contentType = "text/plain; charset=utf-8",
            contentLength = body.size.toLong()
        )
        if (!headOnly) out.write(body)
        out.flush()
    }

    private fun writeHttpResponse(
        out: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        contentLength: Long,
        extraHeaders: String = ""
    ) {
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: $contentLength\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            extraHeaders +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (buf.size() < MAX_HEADER_LINE_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else buf.toString(Charsets.US_ASCII.name())
            }
            if (b == '\n'.code) {
                val raw = buf.toByteArray()
                val len = if (raw.isNotEmpty() && raw[raw.size - 1] == '\r'.code.toByte()) {
                    raw.size - 1
                } else {
                    raw.size
                }
                return String(raw, 0, len, Charsets.US_ASCII)
            }
            buf.write(b)
        }
        return null
    }

    private data class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun readWsFrame(input: InputStream): WsFrame? {
        val b0 = input.read()
        if (b0 == -1) return null
        val b1 = input.read()
        if (b1 == -1) return null

        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()

        if (len == 126L) {
            val ext = readExact(input, 2) ?: return null
            len = ((ext[0].toInt() and 0xFF) shl 8 or (ext[1].toInt() and 0xFF)).toLong()
        } else if (len == 127L) {
            val ext = readExact(input, 8) ?: return null
            var v = 0L
            for (i in 0 until 8) {
                v = (v shl 8) or (ext[i].toLong() and 0xFFL)
            }
            len = v
        }

        if (len < 0L || len > MAX_WS_FRAME_BYTES) return null

        val maskKey = if (masked) (readExact(input, 4) ?: return null) else ByteArray(0)
        val payload = readExact(input, len.toInt()) ?: return null
        if (masked) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, payload)
    }

    private fun readExact(input: InputStream, count: Int): ByteArray? {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(out, offset, count - offset)
            if (n <= 0) return null
            offset += n
        }
        return out
    }

    private fun writeWsControlFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        out.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> out.write(len)
            len <= 65535 -> {
                out.write(126)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(127)
                for (shift in 56 downTo 0 step 8) {
                    out.write(((len.toLong() ushr shift) and 0xFFL).toInt())
                }
            }
        }
        out.write(payload)
    }

    private fun notifyUi() {
        mainHandler.post { runCatching { listener.onStateChanged() } }
    }

    private companion object {
        const val SOCKET_TIMEOUT_MS = 60_000
        const val IO_BUFFER_SIZE = 32 * 1024
        const val MAX_HEADERS = 100
        const val MAX_HEADER_LINE_BYTES = 8 * 1024
        const val MAX_UPLOAD_BYTES = 512L * 1024L * 1024L
        const val MAX_WS_FRAME_BYTES = 16L * 1024L * 1024L
    }
}
