package com.example.slimapp

import android.content.Context

class DeletedDeviceStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadDeletedKeys(): Set<String> {
        return LinkedHashSet(
            prefs.getStringSet(KEY_DELETED_DEVICES, emptySet()).orEmpty()
        )
    }

    fun saveDeletedKeys(keys: Collection<String>) {
        prefs.edit()
            .putStringSet(KEY_DELETED_DEVICES, LinkedHashSet(keys))
            .apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_DELETED_DEVICES).apply()
    }

    companion object {
        private const val PREFS_NAME = "plainchat_deleted_devices"
        private const val KEY_DELETED_DEVICES = "deleted_device_keys"
    }
}
