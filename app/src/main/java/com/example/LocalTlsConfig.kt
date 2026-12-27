package com.example

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocketFactory

object LocalTlsConfig {
    private const val KEYSTORE_FILE = "plainchat_lan.p12"
    private const val DEFAULT_PASS_ENV = "PLAINCHAT_TLS_PASS"

    /**
     * Loads an optional user-provisioned PKCS#12 keystore from app-private filesDir.
     * Avoids failing server startup when HTTPS isn't configured.
     */
    fun createServerSocketFactory(context: Context): SSLServerSocketFactory? {
        return runCatching {
            val ksFile = File(context.applicationContext.filesDir, KEYSTORE_FILE)
            if (!ksFile.exists() || ksFile.length() <= 0L) return@runCatching null

            val passChars = (System.getenv(DEFAULT_PASS_ENV) ?: "").toCharArray()
            val keyStore = KeyStore.getInstance("PKCS12")
            FileInputStream(ksFile).use { keyStore.load(it, passChars) }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(keyStore, passChars)
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(kmf.keyManagers, null, SecureRandom())
            sslContext.serverSocketFactory
        }.getOrNull()
    }
}
