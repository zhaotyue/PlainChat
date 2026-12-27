package com.example

import android.content.Context

class DeletedDeviceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadDeletedKeys(): Set<String> =
        LinkedHashSet(prefs.getStringSet(KEY_DELETED_DEVICES, emptySet()).orEmpty())

    fun saveDeletedKeys(keys: Collection<String>) {
        prefs.edit()
            .putStringSet(KEY_DELETED_DEVICES, LinkedHashSet(keys))
            .apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_DELETED_DEVICES).apply()
    }

    private companion object {
        const val PREFS_NAME = "plainchat_deleted_devices"
        const val KEY_DELETED_DEVICES = "deleted_device_keys"
    }
}
