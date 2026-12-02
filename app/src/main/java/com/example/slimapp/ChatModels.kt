package com.example.slimapp

import org.json.JSONObject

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
                sizeBytes = obj.optLong("sizeBytes", 0L),
                mimeType = obj.optString("mimeType", "application/octet-stream"),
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
            val peerId = obj.optString("peerDeviceId", "")
            val peerName = obj.optString("peerDeviceName", "网页设备")
            val side = runCatching {
                SenderSide.valueOf(obj.optString("senderSide", SenderSide.WEB.name))
            }.getOrDefault(SenderSide.WEB)
            val kind = runCatching {
                MessageKind.valueOf(obj.optString("kind", MessageKind.TEXT.name))
            }.getOrDefault(MessageKind.TEXT)
            val fileObj = obj.optJSONObject("fileShortcut")
            return ChatMessage(
                msgId = id,
                peerDeviceId = peerId,
                peerDeviceName = peerName,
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
