package com.example.slimapp

import android.content.Context
import org.json.JSONArray
import java.io.File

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
            if (devicesFile.exists()) {
                runCatching {
                    val arr = JSONArray(devicesFile.readText(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val dev = WebDevice.fromJson(obj, online = false) ?: continue
                        devices[dev.deviceId] = dev
                    }
                }
            }

            messages.clear()
            if (messagesFile.exists()) {
                runCatching {
                    val arr = JSONArray(messagesFile.readText(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val msg = ChatMessage.fromJson(obj) ?: continue
                        if (!msg.deleted) {
                            messages.add(msg)
                        }
                    }
                }
            }

            shortcuts.clear()
            if (shortcutsFile.exists()) {
                runCatching {
                    val arr = JSONArray(shortcutsFile.readText(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val sc = FileShortcut.fromJson(obj) ?: continue
                        shortcuts[sc.fileId] = sc
                    }
                }
            }
        }
    }

    private fun saveDevicesLocked() {
        val arr = JSONArray()
        devices.values.forEach { arr.put(it.toJson()) }
        devicesFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun saveMessagesLocked() {
        val arr = JSONArray()
        messages.filter { !it.deleted }.forEach { arr.put(it.toJson()) }
        messagesFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun saveShortcutsLocked() {
        val arr = JSONArray()
        shortcuts.values.forEach { arr.put(it.toJson()) }
        shortcutsFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    fun upsertDeviceOnConnect(deviceId: String, reportedName: String, online: Boolean): WebDevice {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cleanName = reportedName.trim().ifEmpty { "网页设备" }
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
            devices[deviceId] = existing.copy(online = online, lastSeenAt = System.currentTimeMillis())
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
        val finalName = newName.trim()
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
            if (message.fileShortcut != null) {
                shortcuts[message.fileShortcut.fileId] = message.fileShortcut
                saveShortcutsLocked()
            }
            messages.add(message)
            saveMessagesLocked()
        }
    }

    fun getMessages(): List<ChatMessage> = synchronized(lock) {
        messages.filter { !it.deleted }.toList()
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
}
