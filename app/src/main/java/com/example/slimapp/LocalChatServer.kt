package com.example.slimapp

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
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
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

interface ChatServerListener {
    fun onStateChanged()
}

class LocalChatServer(
    context: Context,
    private val store: ChatStore,
    private val listener: ChatServerListener,
    private val webHtmlProvider: () -> String
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "PlainChat-Net").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)
    private val uploadDir = File(appContext.cacheDir, "web_uploads").apply { mkdirs() }

    private var httpServerSocket: ServerSocket? = null
    private var httpsServerSocket: ServerSocket? = null

    @Volatile
    var httpPort: Int = 8080
        private set

    @Volatile
    var httpsPort: Int = 8443
        private set

    @Volatile
    var httpsEnabled: Boolean = false
        private set

    private data class WsClient(
        val sessionId: String,
        var deviceId: String,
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
                    val s = sslFactory.createServerSocket() as javax.net.ssl.SSLServerSocket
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
        wsClients.values.forEach { client ->
            runCatching { client.socket.close() }
        }
        wsClients.clear()
        runCatching { httpServerSocket?.close() }
        runCatching { httpsServerSocket?.close() }
        httpServerSocket = null
        httpsServerSocket = null
        httpsEnabled = false
        notifyUi()
    }

    private fun submitSafe(block: () -> Unit) {
        if (workerPool.isShutdown) return
        runCatching {
            workerPool.execute {
                runCatching(block)
            }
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
        store.appendMessage(msg)
        broadcastJson(JSONObject().apply {
            put("type", "message")
            put("message", msg.toJson())
        })
        notifyUi()
        return msg
    }

    fun sendServerFileShortcut(uri: Uri, displayName: String, sizeBytes: Long, mimeType: String): ChatMessage? {
        val finalName = displayName.trim().ifEmpty { "未命名文件" }
        val finalMime = mimeType.ifBlank {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(finalName.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
        }
        val shortcut = FileShortcut(
            fileId = UUID.randomUUID().toString(),
            displayName = finalName,
            sourceUriOrPath = uri.toString(),
            sizeBytes = sizeBytes,
            mimeType = finalMime,
            lastModified = System.currentTimeMillis()
        )
        store.registerShortcut(shortcut)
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
        store.appendMessage(msg)
        broadcastJson(JSONObject().apply {
            put("type", "message")
            put("message", msg.toJson())
        })
        notifyUi()
        return msg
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
        val isOnline = wsClients.values.any { it.deviceId == deviceId }
        store.setDeviceOnline(deviceId, isOnline)
        sendToDevice(deviceId, JSONObject().apply {
            put("type", "auth_state")
            put("status", AuthStatus.APPROVED.name)
            put("deviceName", dev.deviceName)
        })
        if (isOnline) {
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
        targets.forEach { client ->
            runCatching {
                writeWsText(client.out, JSONObject().apply {
                    put("type", "auth_state")
                    put("status", AuthStatus.REVOKED.name)
                }.toString())
                client.out.flush()
            }
            runCatching { client.socket.close() }
            wsClients.remove(client.sessionId)
        }
        broadcastDevices()
        notifyUi()
    }

    fun clearAllCache() {
        store.clearCacheAndHistory()
        uploadDir.listFiles()?.forEach { it.deleteRecursively() }
        broadcastJson(JSONObject().apply {
            put("type", "cache_cleared")
        })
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
        try {
            socket.use { sock ->
                sock.soTimeout = 60000
                val rawIn = BufferedInputStream(sock.getInputStream())
                val out = BufferedOutputStream(sock.getOutputStream())

                while (running.get() && !sock.isClosed) {
                    val requestLine = try {
                        readAsciiLine(rawIn)
                    } catch (_: SocketTimeoutException) {
                        break
                    } catch (_: Exception) {
                        break
                    } ?: break

                    val parts = requestLine.split(" ")
                    if (parts.size < 2) break
                    val method = parts[0].uppercase()
                    val rawTarget = parts[1]

                    val headers = LinkedHashMap<String, String>()
                    var headerReadOk = true
                    while (true) {
                        val line = try {
                            readAsciiLine(rawIn)
                        } catch (_: Exception) {
                            headerReadOk = false
                            null
                        } ?: run {
                            headerReadOk = false
                            break
                        }
                        if (line.isEmpty()) break
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            val key = line.substring(0, colon).trim().lowercase()
                            val valStr = line.substring(colon + 1).trim()
                            headers[key] = valStr
                        }
                    }
                    if (!headerReadOk) break

                    val pathOnly = rawTarget.substringBefore('?')
                    val decodedPath = runCatching { URLDecoder.decode(pathOnly, "UTF-8") }.getOrDefault(pathOnly)

                    val upgradeHeader = headers["upgrade"]?.lowercase() ?: ""
                    if (method == "GET" && upgradeHeader.contains("websocket")) {
                        handleWebSocket(sock, rawIn, out, headers)
                        break
                    }

                    when {
                        method == "GET" && (decodedPath == "/" || decodedPath == "/index.html") -> {
                            val htmlBytes = webHtmlProvider().toByteArray(Charsets.UTF_8)
                            writeHttpResponse(out, 200, "OK", "text/html; charset=utf-8", htmlBytes.size.toLong(), false)
                            out.write(htmlBytes)
                            out.flush()
                            break
                        }

                        method == "POST" && decodedPath == "/api/upload" -> {
                            handleWebFileUpload(rawIn, headers, out)
                            break
                        }

                        method == "GET" && decodedPath.startsWith("/api/file/") -> {
                            val fileId = decodedPath.removePrefix("/api/file/").trim()
                            handleFileDownload(fileId, headers, out, methodOnlyHead = false)
                            break
                        }

                        method == "HEAD" && decodedPath.startsWith("/api/file/") -> {
                            val fileId = decodedPath.removePrefix("/api/file/").trim()
                            handleFileDownload(fileId, headers, out, methodOnlyHead = true)
                            break
                        }

                        else -> {
                            val body = "Not Found".toByteArray(Charsets.UTF_8)
                            writeHttpResponse(out, 404, "Not Found", "text/plain; charset=utf-8", body.size.toLong(), false)
                            out.write(body)
                            out.flush()
                            break
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // 忽略单条客户端连接异常，防止线程/进程崩溃
        }
    }

    private fun handleWebFileUpload(
        rawIn: BufferedInputStream,
        headers: Map<String, String>,
        out: OutputStream
    ) {
        val rawDevId = headers["x-device-id"]?.trim().orEmpty()
        val devId = runCatching { URLDecoder.decode(rawDevId, "UTF-8") }.getOrDefault(rawDevId).trim()
        val dev = if (devId.isNotEmpty()) store.getDevice(devId) else null
        if (dev == null || dev.status != AuthStatus.APPROVED) {
            val err = JSONObject().put("ok", false).put("error", "unauthorized").toString().toByteArray(Charsets.UTF_8)
            writeHttpResponse(out, 403, "Forbidden", "application/json; charset=utf-8", err.size.toLong(), false)
            out.write(err)
            out.flush()
            return
        }

        val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
        val maxUploadBytes = 512L * 1024L * 1024L
        if (contentLength <= 0L || contentLength > maxUploadBytes) {
            val err = JSONObject().put("ok", false).put("error", "invalid_size").toString().toByteArray(Charsets.UTF_8)
            writeHttpResponse(out, 400, "Bad Request", "application/json; charset=utf-8", err.size.toLong(), false)
            out.write(err)
            out.flush()
            return
        }

        val encodedName = headers["x-file-name"] ?: ""
        val decodedName = runCatching { URLDecoder.decode(encodedName, "UTF-8") }.getOrDefault(encodedName).trim()
        val finalName = decodedName.ifEmpty { "网页文件" }

        val rawMime = headers["x-file-mime"]?.trim().orEmpty()
        val decodedMime = runCatching { URLDecoder.decode(rawMime, "UTF-8") }.getOrDefault(rawMime).trim()
        val mime = decodedMime.ifEmpty {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(finalName.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
        }

        val fileId = UUID.randomUUID().toString()
        val outFile = File(uploadDir, "$fileId.bin")
        var written = 0L
        FileOutputStream(outFile).use { fos ->
            val buf = ByteArray(16384)
            while (written < contentLength) {
                val toRead = minOf(buf.size.toLong(), contentLength - written).toInt()
                val n = rawIn.read(buf, 0, toRead)
                if (n <= 0) break
                fos.write(buf, 0, n)
                written += n.toLong()
            }
            fos.flush()
        }

        if (written <= 0L) {
            outFile.delete()
            val err = JSONObject().put("ok", false).put("error", "empty_stream").toString().toByteArray(Charsets.UTF_8)
            writeHttpResponse(out, 400, "Bad Request", "application/json; charset=utf-8", err.size.toLong(), false)
            out.write(err)
            out.flush()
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
        store.registerShortcut(shortcut)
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
        store.appendMessage(msg)
        broadcastJson(JSONObject().apply {
            put("type", "message")
            put("message", msg.toJson())
        })
        notifyUi()

        val respBody = JSONObject().apply {
            put("ok", true)
            put("msgId", msg.msgId)
        }.toString().toByteArray(Charsets.UTF_8)
        writeHttpResponse(out, 200, "OK", "application/json; charset=utf-8", respBody.size.toLong(), false)
        out.write(respBody)
        out.flush()
    }

    private fun handleFileDownload(
        fileId: String,
        headers: Map<String, String>,
        out: OutputStream,
        methodOnlyHead: Boolean
    ) {
        val shortcut = store.getShortcut(fileId)
        if (shortcut == null) {
            val err = "File shortcut not found".toByteArray(Charsets.UTF_8)
            writeHttpResponse(out, 404, "Not Found", "text/plain; charset=utf-8", err.size.toLong(), false)
            if (!methodOnlyHead) out.write(err)
            out.flush()
            return
        }

        val uri = Uri.parse(shortcut.sourceUriOrPath)
        val totalSize = resolveStreamLength(uri, shortcut.sizeBytes)
        if (totalSize <= 0L) {
            val err = "Source file unavailable".toByteArray(Charsets.UTF_8)
            writeHttpResponse(out, 410, "Gone", "text/plain; charset=utf-8", err.size.toLong(), false)
            if (!methodOnlyHead) out.write(err)
            out.flush()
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
                    if (parsedStart != null && parsedEnd != null && parsedStart in 0..parsedEnd && parsedEnd < totalSize) {
                        startOffset = parsedStart
                        endOffset = parsedEnd
                        isPartial = true
                    } else if (parsedStart != null && parsedStart >= totalSize) {
                        val headerText = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$totalSize\r\nConnection: close\r\n\r\n"
                        out.write(headerText.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        return
                    }
                }
            }
        }

        val contentLength = endOffset - startOffset + 1L
        val safeFilename = shortcut.displayName.replace("\"", "_")
        val extraHeaders = buildString {
            append("Accept-Ranges: bytes\r\n")
            append("Content-Disposition: inline; filename=\"$safeFilename\"\r\n")
            if (isPartial) {
                append("Content-Range: bytes $startOffset-$endOffset/$totalSize\r\n")
            }
        }

        if (isPartial) {
            writeHttpResponse(out, 206, "Partial Content", shortcut.mimeType, contentLength, false, extraHeaders)
        } else {
            writeHttpResponse(out, 200, "OK", shortcut.mimeType, contentLength, false, extraHeaders)
        }

        if (methodOnlyHead) {
            out.flush()
            return
        }

        openSourceStream(uri)?.use { rawStream ->
            skipFully(rawStream, startOffset)
            val buf = ByteArray(16384)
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

    private fun openSourceStream(uri: Uri): InputStream? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val f = File(path)
            if (!f.exists() || !f.isFile) return null
            return FileInputStream(f)
        }
        return runCatching { appContext.contentResolver.openInputStream(uri) }.getOrNull()
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var skippedTotal = 0L
        val buf = ByteArray(16384)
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
        val sha1 = MessageDigest.getInstance("SHA-1").digest((wsKey + acceptMagic).toByteArray(Charsets.US_ASCII))
        val acceptKey = Base64.getEncoder().encodeToString(sha1)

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
                    0x9 -> {
                        synchronized(out) {
                            writeWsControlFrame(out, 0xA, frame.payload)
                            out.flush()
                        }
                    }
                    0x1 -> {
                        val msgText = String(frame.payload, Charsets.UTF_8)
                        handleWsTextMessage(client, msgText)
                    }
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
                store.appendMessage(msg)
                broadcastJson(JSONObject().apply {
                    put("type", "message")
                    put("message", msg.toJson())
                })
                notifyUi()
            }

            "recall" -> {
                val msgId = obj.optString("msgId", "").trim()
                if (msgId.isNotEmpty()) {
                    recallMessage(msgId)
                }
            }

            "delete" -> {
                val msgId = obj.optString("msgId", "").trim()
                if (msgId.isNotEmpty()) {
                    deleteMessage(msgId)
                }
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
        synchronized(client.out) {
            runCatching {
                writeWsText(client.out, snap.toString())
                client.out.flush()
            }
        }
    }

    private fun sendToDevice(deviceId: String, payload: JSONObject) {
        val text = payload.toString()
        wsClients.values.filter { it.deviceId == deviceId }.forEach { client ->
            synchronized(client.out) {
                runCatching {
                    writeWsText(client.out, text)
                    client.out.flush()
                }
            }
        }
    }

    private fun broadcastDevices() {
        val arr = JSONArray()
        store.listDevices().forEach { d ->
            val onlineNow = wsClients.values.any { it.deviceId == d.deviceId }
            arr.put(d.copy(online = onlineNow).toJson().apply {
                put("online", onlineNow)
            })
        }
        broadcastJson(JSONObject().apply {
            put("type", "devices")
            put("devices", arr)
        })
    }

    private fun broadcastJson(payload: JSONObject) {
        val text = payload.toString()
        wsClients.values.forEach { client ->
            if (client.deviceId.isNotEmpty()) {
                val dev = store.getDevice(client.deviceId)
                if (dev?.status == AuthStatus.APPROVED || payload.optString("type") == "auth_state") {
                    synchronized(client.out) {
                        runCatching {
                            writeWsText(client.out, text)
                            client.out.flush()
                        }
                    }
                }
            }
        }
    }

    private fun writeHttpResponse(
        out: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        contentLength: Long,
        keepAlive: Boolean,
        extraHeaders: String = ""
    ) {
        val connHdr = if (keepAlive) "keep-alive" else "close"
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: $contentLength\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            extraHeaders +
            "Connection: $connHdr\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
    }

    private fun readAsciiLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else buf.toString(Charsets.US_ASCII.name())
            }
            if (b == '\n'.code) {
                val raw = buf.toByteArray()
                val len = if (raw.isNotEmpty() && raw[raw.size - 1] == '\r'.code.toByte()) raw.size - 1 else raw.size
                return String(raw, 0, len, Charsets.US_ASCII)
            }
            buf.write(b)
        }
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

        if (len < 0L || len > 16L * 1024L * 1024L) return null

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

    private fun writeWsText(out: OutputStream, text: String) {
        writeWsControlFrame(out, 0x1, text.toByteArray(Charsets.UTF_8))
    }

    private fun writeWsControlFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        val b0 = (0x80 or (opcode and 0x0F)).toByte()
        out.write(b0.toInt())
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
}
