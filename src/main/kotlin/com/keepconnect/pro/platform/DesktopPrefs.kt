package com.keepconnect.pro.platform

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object DesktopPrefs {
    private val lock = Any()
    private val secureLock = Any()

    @Volatile
    private var cache: JSONObject? = null

    @Volatile
    private var secureCache: JSONObject? = null

    private fun loadUnlocked(): JSONObject {
        cache?.let { return it }
        val loaded = try {
            val f = AppPaths.prefsFile
            if (f.isFile && f.length() > 0L) {
                JSONObject(f.readText(Charsets.UTF_8))
            } else {
                JSONObject()
            }
        } catch (_: Throwable) {
            JSONObject()
        }
        cache = loaded
        return loaded
    }

    private fun saveUnlocked(obj: JSONObject) {
        try {
            val f = AppPaths.prefsFile
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(obj.toString(2), Charsets.UTF_8)
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Throwable) {
        }
    }

    fun getString(key: String, default: String = ""): String = synchronized(lock) {
        val obj = loadUnlocked()
        if (obj.has(key)) obj.optString(key, default) else default
    }

    fun putString(key: String, value: String) = synchronized(lock) {
        val obj = loadUnlocked()
        obj.put(key, value)
        saveUnlocked(obj)
    }

    fun getBoolean(key: String, default: Boolean = false): Boolean = synchronized(lock) {
        val obj = loadUnlocked()
        if (obj.has(key)) obj.optBoolean(key, default) else default
    }

    fun putBoolean(key: String, value: Boolean) = synchronized(lock) {
        val obj = loadUnlocked()
        obj.put(key, value)
        saveUnlocked(obj)
    }

    fun getInt(key: String, default: Int = 0): Int = synchronized(lock) {
        val obj = loadUnlocked()
        if (obj.has(key)) obj.optInt(key, default) else default
    }

    fun putInt(key: String, value: Int) = synchronized(lock) {
        val obj = loadUnlocked()
        obj.put(key, value)
        saveUnlocked(obj)
    }

    fun getLong(key: String, default: Long = 0L): Long = synchronized(lock) {
        val obj = loadUnlocked()
        if (obj.has(key)) obj.optLong(key, default) else default
    }

    fun putLong(key: String, value: Long) = synchronized(lock) {
        val obj = loadUnlocked()
        obj.put(key, value)
        saveUnlocked(obj)
    }

    // ==================== AES-256-GCM Machine-Bound Vault ====================

    private fun deriveMachineVaultKey(): SecretKeySpec {
        val host = System.getenv("COMPUTERNAME").orEmpty()
        val user = System.getProperty("user.name").orEmpty()
        val home = System.getProperty("user.home").orEmpty()
        val material = "KeepConnectPro-Windows-Vault-v1|$host|$user|$home"
        val hash = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(hash, "AES")
    }

    fun getDeviceFingerprintHex(): String {
        val host = System.getenv("COMPUTERNAME").orEmpty()
        val user = System.getProperty("user.name").orEmpty()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("KeepConnect-WinDevice:$host:$user".toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun loadSecureUnlocked(): JSONObject {
        secureCache?.let { return it }
        val loaded = try {
            val f = AppPaths.secureVaultFile
            if (!f.isFile || f.length() < 16L) {
                JSONObject()
            } else {
                val raw = Base64.getDecoder().decode(f.readText(Charsets.UTF_8).trim())
                val iv = raw.copyOfRange(0, 12)
                val cipherBytes = raw.copyOfRange(12, raw.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, deriveMachineVaultKey(), GCMParameterSpec(128, iv))
                val plain = cipher.doFinal(cipherBytes)
                JSONObject(String(plain, Charsets.UTF_8))
            }
        } catch (_: Throwable) {
            JSONObject()
        }
        secureCache = loaded
        return loaded
    }

    private fun saveSecureUnlocked(obj: JSONObject) {
        try {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, deriveMachineVaultKey(), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
            val combined = iv + encrypted
            val encoded = Base64.getEncoder().encodeToString(combined)
            val f = AppPaths.secureVaultFile
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Throwable) {
        }
    }

    fun getSecureString(key: String, default: String = ""): String = synchronized(secureLock) {
        val obj = loadSecureUnlocked()
        if (obj.has(key)) obj.optString(key, default) else default
    }

    fun putSecureString(key: String, value: String) = synchronized(secureLock) {
        val obj = loadSecureUnlocked()
        obj.put(key, value)
        saveSecureUnlocked(obj)
    }
}
