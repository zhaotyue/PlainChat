package com.example

import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.util.Locale

enum class AuthStatus {
    PENDING,
    APPROVED,
    REVOKED
}

enum class SenderSide {
    SERVER,
    WEB
}

enum class MessageKind {
    TEXT,
    FILE,
    RECALLED
}

data class WebDevice(
    val deviceId: String,
    val deviceName: String,
    val status: AuthStatus,
    val lastSeenAt: Long,
    val online: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("deviceId", deviceId)
        put("deviceName", deviceName)
        put("status", status.name)
        put("lastSeenAt", lastSeenAt)
        put("online", online)
    }

    companion object {
        fun fromJson(obj: JSONObject, online: Boolean = false): WebDevice? {
            val id = obj.optString("deviceId", "").trim()
            if (id.isEmpty()) return null
            val name = obj.optString("deviceName", "网页设备").trim().ifEmpty { "网页设备" }
            val statusStr = obj.optString("status", AuthStatus.PENDING.name)
            val status = runCatching { AuthStatus.valueOf(statusStr) }.getOrDefault(AuthStatus.PENDING)
            val ts = obj.optLong("lastSeenAt", 0L)
            return WebDevice(
                deviceId = id,
                deviceName = name,
                status = status,
                lastSeenAt = ts,
                online = online
            )
        }
    }
}

data class FileShortcut(
    val fileId: String,
    val displayName: String,
    val sourceUriOrPath: String,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModified: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fileId", fileId)
        put("displayName", displayName)
        put("sourceUriOrPath", sourceUriOrPath)
        put("sizeBytes", sizeBytes)
        put("mimeType", mimeType)
        put("lastModified", lastModified)
    }

    companion object {
        fun fromJson(obj: JSONObject): FileShortcut? {
            val id = obj.optString("fileId", "").trim()
            val path = obj.optString("sourceUriOrPath", "").trim()
            if (id.isEmpty() || path.isEmpty()) return null
            return FileShortcut(
                fileId = id,
                displayName = obj.optString("displayName", "未命名文件").ifEmpty { "未命名文件" },
                sourceUriOrPath = path,
                sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
                mimeType = obj.optString("mimeType", "application/octet-stream")
                    .ifBlank { "application/octet-stream" },
                lastModified = obj.optLong("lastModified", 0L)
            )
        }
    }
}

data class ChatMessage(
    val msgId: String,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val senderSide: SenderSide,
    val kind: MessageKind,
    val text: String,
    val timestamp: Long,
    val fileShortcut: FileShortcut? = null,
    val deleted: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("msgId", msgId)
        put("peerDeviceId", peerDeviceId)
        put("peerDeviceName", peerDeviceName)
        put("senderSide", senderSide.name)
        put("kind", kind.name)
        put("text", text)
        put("timestamp", timestamp)
        put("deleted", deleted)
        if (fileShortcut != null) {
            put("fileShortcut", fileShortcut.toJson())
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): ChatMessage? {
            val id = obj.optString("msgId", "").trim()
            if (id.isEmpty()) return null
            val side = runCatching {
                SenderSide.valueOf(obj.optString("senderSide", SenderSide.WEB.name))
            }.getOrDefault(SenderSide.WEB)
            val kind = runCatching {
                MessageKind.valueOf(obj.optString("kind", MessageKind.TEXT.name))
            }.getOrDefault(MessageKind.TEXT)
            val fileObj = obj.optJSONObject("fileShortcut")
            return ChatMessage(
                msgId = id,
                peerDeviceId = obj.optString("peerDeviceId", ""),
                peerDeviceName = obj.optString("peerDeviceName", "网页设备"),
                senderSide = side,
                kind = kind,
                text = obj.optString("text", ""),
                timestamp = obj.optLong("timestamp", 0L),
                fileShortcut = fileObj?.let { FileShortcut.fromJson(it) },
                deleted = obj.optBoolean("deleted", false)
            )
        }
    }
}

/**
 * Centralized file-classification, naming, and formatting utilities shared across
 * the Android UI, local HTTP server, and offline preview pipeline.
 */
object FileTypeHelper {
    private val imageExts = setOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp")
    private val videoExts = setOf(".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp")
    private val audioExts = setOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus")
    private val textExts = setOf(
        ".txt", ".md", ".markdown", ".json", ".log", ".csv",
        ".xml", ".yaml", ".yml", ".ini", ".conf", ".toml",
        ".html", ".htm", ".css", ".js", ".ts", ".kt", ".java", ".py", ".sh", ".sql"
    )
    private val officeExts = setOf(".docx", ".xlsx")

    private fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot >= 0 && dot < name.length - 1) {
            name.substring(dot).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    fun isImage(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT).startsWith("image/") ||
            extensionOf(sc.displayName) in imageExts

    fun isVideo(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT).startsWith("video/") ||
            extensionOf(sc.displayName) in videoExts

    fun isAudio(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT).startsWith("audio/") ||
            extensionOf(sc.displayName) in audioExts

    fun isPdf(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT) == "application/pdf" ||
            extensionOf(sc.displayName) == ".pdf"

    fun isApk(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT) == "application/vnd.android.package-archive" ||
            extensionOf(sc.displayName) == ".apk"

    fun isText(sc: FileShortcut): Boolean =
        sc.mimeType.lowercase(Locale.ROOT).startsWith("text/") ||
            extensionOf(sc.displayName) in textExts

    fun isOffice(sc: FileShortcut): Boolean =
        extensionOf(sc.displayName) in officeExts

    fun isPlayableMedia(sc: FileShortcut): Boolean = isImage(sc) || isVideo(sc) || isAudio(sc)

    fun resolveMimeType(displayName: String, rawMime: String?): String {
        val clean = rawMime?.trim().orEmpty()
        if (clean.isNotEmpty() && clean != "*/*") return clean
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "apk") return "application/vnd.android.package-archive"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    fun sanitizeDisplayName(raw: String, fallback: String = "未命名文件"): String {
        val leaf = raw
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace(Regex("[\\p{Cntrl}]"), "")
            .trim()
        return leaf.ifEmpty { fallback }.take(180)
    }

    fun sanitizeHeaderFilename(name: String): String =
        name.replace(Regex("[\\r\\n\"\\\\]+"), "_").trim().ifEmpty { "download.bin" }

    fun formatCompactLabel(sc: FileShortcut?): String {
        val name = sc?.displayName ?: return "文件"
        val dot = name.lastIndexOf('.')
        if (dot > 0 && dot < name.length - 1) {
            val ext = name.substring(dot + 1)
                .lowercase(Locale.ROOT)
                .filter { it.isLetterOrDigit() }
            if (ext.isNotEmpty()) return "${ext.uppercase(Locale.ROOT)} · $name"
        }
        return name
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return if (idx == 0) {
            String.format(Locale.US, "%d B", bytes)
        } else {
            String.format(Locale.US, "%.1f %s", value, units[idx])
        }
    }
}
