package com.example.slimapp

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocketFactory

object LocalTlsConfig {

    private const val KEYSTORE_FILE = "plainchat_lan.p12"
    private const val ALIAS = "plainchat_lan_cert"
    private val PASSWORD = "PlainChatLanPass2026".toCharArray()

    fun createServerSocketFactory(context: Context): SSLServerSocketFactory? {
        return runCatching {
            val ksFile = File(context.applicationContext.filesDir, KEYSTORE_FILE)
            val keyStore = KeyStore.getInstance("PKCS12")
            if (ksFile.exists() && ksFile.length() > 0L) {
                FileInputStream(ksFile).use { keyStore.load(it, PASSWORD) }
            } else {
                generateSelfSignedKeyStore(keyStore, ksFile)
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(keyStore, PASSWORD)
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(kmf.keyManagers, null, SecureRandom())
            sslContext.serverSocketFactory
        }.getOrNull()
    }

    private fun generateSelfSignedKeyStore(keyStore: KeyStore, outFile: File) {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val keyPair = kpg.generateKeyPair()

        keyStore.load(null, null)
        val now = Date()
        val expiry = Date(now.time + 365L * 24 * 60 * 60 * 1000 * 5)

        val generated = runCatching {
            val certGenClass = Class.forName("com.android.org.bouncycastle.x509.X509V3CertificateGenerator")
            val x500NameClass = Class.forName("com.android.org.bouncycastle.asn1.x509.X509Principal")
            val certGen = certGenClass.getConstructor().newInstance()
            val principal = x500NameClass.getConstructor(String::class.java).newInstance("CN=PlainChat-LAN")
            certGenClass.getMethod("setSerialNumber", BigInteger::class.java)
                .invoke(certGen, BigInteger.valueOf(System.currentTimeMillis()))
            certGenClass.getMethod("setIssuerDN", x500NameClass).invoke(certGen, principal)
            certGenClass.getMethod("setSubjectDN", x500NameClass).invoke(certGen, principal)
            certGenClass.getMethod("setNotBefore", Date::class.java).invoke(certGen, now)
            certGenClass.getMethod("setNotAfter", Date::class.java).invoke(certGen, expiry)
            certGenClass.getMethod("setPublicKey", java.security.PublicKey::class.java)
                .invoke(certGen, keyPair.public)
            certGenClass.getMethod("setSignatureAlgorithm", String::class.java)
                .invoke(certGen, "SHA256WithRSA")
            val signMethod = certGenClass.getMethod("generate", java.security.PrivateKey::class.java)
            val cert = signMethod.invoke(certGen, keyPair.private) as java.security.cert.Certificate
            keyStore.setKeyEntry(ALIAS, keyPair.private, PASSWORD, arrayOf(cert))
            FileOutputStream(outFile).use { keyStore.store(it, PASSWORD) }
            true
        }.getOrDefault(false)

        if (!generated) {
            throw IllegalStateException("Local self-signed certificate generation unavailable")
        }
    }
}
