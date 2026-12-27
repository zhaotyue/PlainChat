package com.example

import android.content.Context
import org.json.JSONArray
import java.io.File

/**
 * Thread-safe JSON store with atomic file replacement to avoid corruption on sudden termination.
 */
class ChatStore(context: Context) {
    private val appContext = context.applicationContext
    private val dataDir = File(appContext.filesDir, "plainchat_data").apply { mkdirs() }
    private val cachePreviewDir = File(appContext.cacheDir, "preview_cache").apply { mkdirs() }

    private val devicesFile = File(dataDir, "devices.json")
    private val messagesFile = File(dataDir, "messages.json")
    private val shortcutsFile = File(dataDir, "shortcuts.json")

    private val lock = Any()
    private val devices = LinkedHashMap<String, WebDevice>()
    private val messages = ArrayList<ChatMessage>()
    private val shortcuts = LinkedHashMap<String, FileShortcut>()

    init {
        loadAll()
    }

    private fun loadAll() {
        synchronized(lock) {
            devices.clear()
            readJsonArray(devicesFile)?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val dev = WebDevice.fromJson(obj, online = false) ?: continue
                    devices[dev.deviceId] = dev
                }
            }

            messages.clear()
            readJsonArray(messagesFile)?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val msg = ChatMessage.fromJson(obj) ?: continue
                    if (!msg.deleted) {
                        messages.add(msg)
                    }
                }
            }

            shortcuts.clear()
            readJsonArray(shortcutsFile)?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sc = FileShortcut.fromJson(obj) ?: continue
                    shortcuts[sc.fileId] = sc
                }
            }
        }
    }

    private fun readJsonArray(file: File): JSONArray? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun writeAtomic(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            tmp.writeText(content, Charsets.UTF_8)
            if (target.exists() && !tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            } else if (!target.exists()) {
                tmp.renameTo(target)
            }
        }.onFailure {
            runCatching { tmp.delete() }
        }
    }

    private fun saveDevicesLocked() {
        val arr = JSONArray()
        devices.values.forEach { arr.put(it.toJson()) }
        writeAtomic(devicesFile, arr.toString())
    }

    private fun saveMessagesLocked() {
        val arr = JSONArray()
        messages.filterNot { it.deleted }.forEach { arr.put(it.toJson()) }
        writeAtomic(messagesFile, arr.toString())
    }

    private fun saveShortcutsLocked() {
        val arr = JSONArray()
        shortcuts.values.forEach { arr.put(it.toJson()) }
        writeAtomic(shortcutsFile, arr.toString())
    }

    fun upsertDeviceOnConnect(deviceId: String, reportedName: String, online: Boolean): WebDevice {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cleanName = reportedName.trim().ifEmpty { "网页设备" }.take(32)
            val existing = devices[deviceId]
            val updated = if (existing == null) {
                WebDevice(
                    deviceId = deviceId,
                    deviceName = cleanName,
                    status = AuthStatus.PENDING,
                    lastSeenAt = now,
                    online = online
                )
            } else {
                existing.copy(
                    deviceName = if (existing.status == AuthStatus.PENDING) cleanName else existing.deviceName,
                    lastSeenAt = now,
                    online = online
                )
            }
            devices[deviceId] = updated
            saveDevicesLocked()
            return updated
        }
    }

    fun setDeviceOnline(deviceId: String, online: Boolean) {
        synchronized(lock) {
            val existing = devices[deviceId] ?: return
            devices[deviceId] = existing.copy(
                online = online,
                lastSeenAt = System.currentTimeMillis()
            )
        }
    }

    fun approveDevice(deviceId: String): WebDevice? {
        synchronized(lock) {
            val existing = devices[deviceId] ?: return null
            val updated = existing.copy(status = AuthStatus.APPROVED)
            devices[deviceId] = updated
            saveDevicesLocked()
            return updated
        }
    }

    fun renameDevice(deviceId: String, newName: String): WebDevice? {
        val finalName = newName.trim().take(32)
        if (finalName.isEmpty()) return null
        synchronized(lock) {
            val existing = devices[deviceId] ?: return null
            val updated = existing.copy(deviceName = finalName)
            devices[deviceId] = updated
            saveDevicesLocked()
            return updated
        }
    }

    fun revokeDeviceAuth(deviceId: String): WebDevice? {
        synchronized(lock) {
            val existing = devices[deviceId] ?: return null
            val updated = existing.copy(status = AuthStatus.REVOKED, online = false)
            devices[deviceId] = updated
            saveDevicesLocked()
            return updated
        }
    }

    fun getDevice(deviceId: String): WebDevice? = synchronized(lock) { devices[deviceId] }

    fun listDevices(): List<WebDevice> = synchronized(lock) { devices.values.toList() }

    fun registerShortcut(shortcut: FileShortcut): FileShortcut {
        synchronized(lock) {
            shortcuts[shortcut.fileId] = shortcut
            saveShortcutsLocked()
            return shortcut
        }
    }

    fun getShortcut(fileId: String): FileShortcut? = synchronized(lock) { shortcuts[fileId] }

    fun appendMessage(message: ChatMessage) {
        synchronized(lock) {
            message.fileShortcut?.let { sc ->
                shortcuts[sc.fileId] = sc
                saveShortcutsLocked()
            }
            messages.add(message)
            if (messages.size > MAX_MESSAGES) {
                val dropped = messages.removeAt(0)
                dropped.fileShortcut?.let { sc ->
                    if (messages.none { it.fileShortcut?.fileId == sc.fileId }) {
                        shortcuts.remove(sc.fileId)
                        saveShortcutsLocked()
                    }
                }
            }
            saveMessagesLocked()
        }
    }

    fun getMessages(): List<ChatMessage> = synchronized(lock) {
        messages.filterNot { it.deleted }.toList()
    }

    fun recallMessage(msgId: String): ChatMessage? {
        synchronized(lock) {
            val idx = messages.indexOfFirst { it.msgId == msgId && !it.deleted }
            if (idx < 0) return null
            val target = messages[idx]
            target.fileShortcut?.let { sc ->
                shortcuts.remove(sc.fileId)
                saveShortcutsLocked()
            }
            val recalled = target.copy(
                kind = MessageKind.RECALLED,
                text = "已撤回",
                fileShortcut = null
            )
            messages[idx] = recalled
            saveMessagesLocked()
            return recalled
        }
    }

    fun deleteMessage(msgId: String): Boolean {
        synchronized(lock) {
            val idx = messages.indexOfFirst { it.msgId == msgId && !it.deleted }
            if (idx < 0) return false
            val target = messages[idx]
            target.fileShortcut?.let { sc ->
                shortcuts.remove(sc.fileId)
                saveShortcutsLocked()
            }
            messages.removeAt(idx)
            saveMessagesLocked()
            return true
        }
    }

    fun clearCacheAndHistory() {
        synchronized(lock) {
            messages.clear()
            shortcuts.clear()
            saveMessagesLocked()
            saveShortcutsLocked()
            cachePreviewDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    private companion object {
        const val MAX_MESSAGES = 500
    }
}
