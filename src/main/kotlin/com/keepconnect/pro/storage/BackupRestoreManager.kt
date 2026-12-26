package com.keepconnect.pro.storage

import com.keepconnect.pro.engine.AppUpdaterManager
import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.CoreEngineChoice
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.SubscriptionSource
import com.keepconnect.pro.model.ThemeMode
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class RestoreMode {
    MERGE,
    REPLACE
}

data class BackupSnapshotInfo(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val isEncrypted: Boolean
)

data class BackupPreviewResult(
    val ok: Boolean,
    val needsPassword: Boolean = false,
    val error: String = "",
    val appVersion: String = "",
    val createdAtMs: Long = 0L,
    val machineName: String = "",
    val isEncrypted: Boolean = false,
    val serverCount: Int = 0,
    val subscriptionCount: Int = 0,
    val hasSettings: Boolean = false
)

data class BackupOperationResult(
    val ok: Boolean,
    val message: String,
    val outputFile: File? = null,
    val serversAffected: Int = 0,
    val subscriptionsAffected: Int = 0
)

/**
 * Complete Backup & Restore Engine for KeepConnect Pro Windows:
 * - Exports user servers (strictly excluding protected free configs), subscriptions & all 37 app settings
 * - Supports optional AES-256-GCM + PBKDF2-HMAC-SHA256 password encryption
 * - Supports Merge or Replace restore modes with automatic pre-restore safety snapshot
 * - Manages quick local snapshots inside `%LOCALAPPDATA%/KeepConnectPro/backups/`
 */
object BackupRestoreManager {
    private const val FORMAT_VERSION = 1
    private const val ENC_PREFIX = "KPCBACKUP-AES256-V1:"
    private const val PBKDF2_ITERATIONS = 120_000

    fun buildBackupJson(
        includeServers: Boolean = true,
        includeSubscriptions: Boolean = true,
        includeSettings: Boolean = true
    ): JSONObject {
        val root = JSONObject()
        root.put("formatVersion", FORMAT_VERSION)
        root.put("app", "KeepConnect Pro Windows")
        root.put("appVersion", AppUpdaterManager.APP_VERSION_NAME)
        root.put("createdAtMs", System.currentTimeMillis())
        root.put("machineName", System.getenv("COMPUTERNAME").orEmpty().ifBlank { "Windows-PC" })
        root.put("selectedServerId", AppRepository.selectedServerId.value)

        // Export only non-protected user configs so free/1-click configs remain strictly non-exportable
        val serversArr = JSONArray()
        if (includeServers) {
            AppRepository.servers.value
                .filterNot { it.isExportProtected }
                .forEach { n ->
                    serversArr.put(JSONObject().apply {
                        put("id", n.id)
                        put("name", n.name)
                        put("address", n.address)
                        put("port", n.port)
                        put("protocol", n.protocol)
                        put("rawConfig", n.rawConfig)
                        put("groupName", n.groupName)
                        put("subscriptionId", n.subscriptionId)
                        put("countryCode", n.countryCode)
                        put("isFavorite", n.isFavorite)
                    })
                }
        }
        root.put("servers", serversArr)

        val subsArr = JSONArray()
        if (includeSubscriptions) {
            AppRepository.subscriptions.value.forEach { s ->
                subsArr.put(JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("url", s.url)
                    put("enabled", s.enabled)
                    put("lastUpdatedMs", s.lastUpdatedMs)
                    put("nodeCount", s.nodeCount)
                    put("userInfoSummary", s.userInfoSummary)
                })
            }
        }
        root.put("subscriptions", subsArr)

        if (includeSettings) {
            root.put("settings", serializeSettings(AppRepository.settings.value))
        }

        return root
    }

    fun exportToFile(
        targetFile: File,
        password: String = "",
        includeServers: Boolean = true,
        includeSubscriptions: Boolean = true,
        includeSettings: Boolean = true
    ): BackupOperationResult {
        return try {
            targetFile.parentFile?.mkdirs()
            val payload = buildBackupJson(includeServers, includeSubscriptions, includeSettings)
            val plainJson = payload.toString(2)
            val finalContent = if (password.isNotBlank()) {
                encryptPayload(plainJson, password)
            } else {
                plainJson
            }
            targetFile.writeText(finalContent, Charsets.UTF_8)
            val srvCount = payload.optJSONArray("servers")?.length() ?: 0
            val subCount = payload.optJSONArray("subscriptions")?.length() ?: 0
            AppLogger.success(
                "Backup",
                "Exported backup to ${targetFile.name} ($srvCount servers, $subCount subs, encrypted=${password.isNotBlank()})"
            )
            BackupOperationResult(
                ok = true,
                message = "Backup saved: ${targetFile.name} ($srvCount servers, $subCount subscriptions)",
                outputFile = targetFile,
                serversAffected = srvCount,
                subscriptionsAffected = subCount
            )
        } catch (t: Throwable) {
            AppLogger.error("Backup", "Export failed: ${t.message}")
            BackupOperationResult(ok = false, message = "Export failed: ${t.message}")
        }
    }

    fun createLocalSnapshot(label: String = "snapshot", password: String = ""): BackupOperationResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeLabel = label.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifBlank { "snapshot" }
        val file = File(AppPaths.backupsDir, "${safeLabel}_$stamp.kpcbackup")
        return exportToFile(file, password = password)
    }

    fun listLocalSnapshots(): List<BackupSnapshotInfo> {
        val dir = AppPaths.backupsDir
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".kpcbackup", true) || it.name.endsWith(".json", true)) && !it.name.equals("proxy_guard.json", true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val head = runCatching { f.bufferedReader(Charsets.UTF_8).use { it.readLine() }.orEmpty() }.getOrDefault("")
                BackupSnapshotInfo(
                    file = f,
                    name = f.name,
                    sizeBytes = f.length(),
                    modifiedMs = f.lastModified(),
                    isEncrypted = head.startsWith(ENC_PREFIX)
                )
            }
            .orEmpty()
    }

    fun deleteLocalSnapshot(file: File): Boolean {
        return runCatching { file.isFile && file.delete() }.getOrDefault(false)
    }

    fun inspectBackupFile(file: File, password: String = ""): BackupPreviewResult {
        if (!file.isFile) return BackupPreviewResult(ok = false, error = "File not found")
        val raw = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()
            ?: return BackupPreviewResult(ok = false, error = "Unable to read file")

        val encrypted = raw.startsWith(ENC_PREFIX)
        val jsonText = if (encrypted) {
            if (password.isBlank()) {
                return BackupPreviewResult(ok = false, needsPassword = true, isEncrypted = true, error = "Password required to decrypt backup")
            }
            decryptPayload(raw, password)
                ?: return BackupPreviewResult(ok = false, needsPassword = true, isEncrypted = true, error = "Wrong password or corrupted encrypted backup")
        } else {
            raw
        }

        return try {
            val root = JSONObject(jsonText)
            if (!root.has("servers") && !root.has("subscriptions") && !root.has("settings")) {
                return BackupPreviewResult(ok = false, error = "Not a valid KeepConnect Pro backup file")
            }
            BackupPreviewResult(
                ok = true,
                appVersion = root.optString("appVersion", "1.2.0"),
                createdAtMs = root.optLong("createdAtMs", file.lastModified()),
                machineName = root.optString("machineName", ""),
                isEncrypted = encrypted,
                serverCount = root.optJSONArray("servers")?.length() ?: 0,
                subscriptionCount = root.optJSONArray("subscriptions")?.length() ?: 0,
                hasSettings = root.has("settings")
            )
        } catch (t: Throwable) {
            BackupPreviewResult(ok = false, error = "Invalid backup JSON: ${t.message}")
        }
    }

    fun restoreFromFile(
        file: File,
        password: String = "",
        mode: RestoreMode = RestoreMode.MERGE,
        restoreSettings: Boolean = true,
        createSafetySnapshot: Boolean = true
    ): BackupOperationResult {
        if (!file.isFile) return BackupOperationResult(ok = false, message = "Backup file not found")
        val raw = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()
            ?: return BackupOperationResult(ok = false, message = "Could not read backup file")

        val jsonText = if (raw.startsWith(ENC_PREFIX)) {
            if (password.isBlank()) {
                return BackupOperationResult(ok = false, message = "Password required to decrypt this backup")
            }
            decryptPayload(raw, password)
                ?: return BackupOperationResult(ok = false, message = "Incorrect password or corrupted encrypted backup")
        } else {
            raw
        }

        return try {
            val root = JSONObject(jsonText)

            if (createSafetySnapshot) {
                createLocalSnapshot("pre_restore")
            }

            val servers = parseServers(root.optJSONArray("servers"))
            val subs = parseSubscriptions(root.optJSONArray("subscriptions"))
            val parsedSettings = if (restoreSettings && root.has("settings")) {
                deserializeSettings(root.optJSONObject("settings"))
            } else null
            val selId = root.optString("selectedServerId", "").takeIf { it.isNotBlank() }

            val (srvCount, subCount) = AppRepository.applyRestoredState(
                restoredServers = servers,
                restoredSubscriptions = subs,
                restoredSettings = parsedSettings,
                selectedServerIdOverride = selId,
                replaceExisting = mode == RestoreMode.REPLACE
            )

            AppLogger.success(
                "Backup",
                "Restored ${file.name} (${mode.name}): $srvCount servers, $subCount subscriptions, settings=${parsedSettings != null}"
            )
            BackupOperationResult(
                ok = true,
                message = "Restored $srvCount server(s) & $subCount subscription(s) (${mode.name})",
                serversAffected = srvCount,
                subscriptionsAffected = subCount
            )
        } catch (t: Throwable) {
            AppLogger.error("Backup", "Restore failed: ${t.message}")
            BackupOperationResult(ok = false, message = "Restore failed: ${t.message}")
        }
    }

    private fun deriveAesKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun encryptPayload(plainText: String, password: String): String {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val key = deriveAesKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = salt + iv + cipherBytes
        return ENC_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    private fun decryptPayload(encoded: String, password: String): String? {
        return try {
            val b64 = encoded.removePrefix(ENC_PREFIX).trim()
            val combined = Base64.getDecoder().decode(b64)
            if (combined.size < 44) return null
            val salt = combined.copyOfRange(0, 16)
            val iv = combined.copyOfRange(16, 28)
            val cipherBytes = combined.copyOfRange(28, combined.size)
            val key = deriveAesKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseServers(arr: JSONArray?): List<ServerNode> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val raw = o.optString("rawConfig", "")
                if (raw.isBlank()) continue
                add(
                    ServerNode(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", "Restored Server"),
                        address = o.optString("address", ""),
                        port = o.optInt("port", 443),
                        protocol = o.optString("protocol", "VLESS"),
                        rawConfig = raw,
                        groupName = o.optString("groupName", "Restored"),
                        subscriptionId = o.optString("subscriptionId", ""),
                        countryCode = o.optString("countryCode", ""),
                        isFavorite = o.optBoolean("isFavorite", false),
                        isVipLocked = false
                    )
                )
            }
        }
    }

    private fun parseSubscriptions(arr: JSONArray?): List<SubscriptionSource> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "")
                if (url.isBlank()) continue
                add(
                    SubscriptionSource(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "Subscription"),
                        url = url,
                        enabled = o.optBoolean("enabled", true),
                        lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                        nodeCount = o.optInt("nodeCount", 0),
                        userInfoSummary = o.optString("userInfoSummary", "")
                    )
                )
            }
        }
    }

    private fun serializeSettings(s: AppSettingsState): JSONObject = JSONObject().apply {
        put("themeMode", s.themeMode.key)
        put("language", s.language.key)
        put("connectionMode", s.connectionMode.key)
        put("coreEngineChoice", s.coreEngineChoice.key)
        put("localSocksPort", s.localSocksPort)
        put("localHttpPort", s.localHttpPort)
        put("lanSharePort", s.lanSharePort)
        put("lanShareEnabled", s.lanShareEnabled)
        put("bypassIran", s.bypassIran)
        put("blockQuicUdp443", s.blockQuicUdp443)
        put("blockAds", s.blockAds)
        put("enableIpv6", s.enableIpv6)
        put("preferIpv6", s.preferIpv6)
        put("enableLocalDns", s.enableLocalDns)
        put("enableFakeDns", s.enableFakeDns)
        put("enableDohShield", s.enableDohShield)
        put("killSwitchEnabled", s.killSwitchEnabled)
        put("remoteDns", s.remoteDns)
        put("domesticDns", s.domesticDns)
        put("enableSniffing", s.enableSniffing)
        put("enableFragment", s.enableFragment)
        put("fragmentPackets", s.fragmentPackets)
        put("fragmentLength", s.fragmentLength)
        put("fragmentInterval", s.fragmentInterval)
        put("enableMux", s.enableMux)
        put("muxConcurrency", s.muxConcurrency)
        put("muxQuicPolicy", s.muxQuicPolicy)
        put("mtuSize", s.mtuSize)
        put("autoFailover", s.autoFailover)
        put("minimizeToTray", s.minimizeToTray)
        put("flushDnsOnDisconnect", s.flushDnsOnDisconnect)
        put("customDirectRules", s.customDirectRules)
        put("customProxyRules", s.customProxyRules)
        put("customBlockRules", s.customBlockRules)
        put("customSubscriptionUserAgent", s.customSubscriptionUserAgent)
        put("autoUpdateSubsOnStart", s.autoUpdateSubsOnStart)
        put("autoCleanOldLogsDays", s.autoCleanOldLogsDays)
    }

    private fun deserializeSettings(o: JSONObject?): AppSettingsState? {
        if (o == null) return null
        val cur = AppRepository.settings.value
        return cur.copy(
            themeMode = ThemeMode.fromKey(o.optString("themeMode", cur.themeMode.key)),
            language = AppLanguage.fromKey(o.optString("language", cur.language.key)),
            connectionMode = ConnectionMode.fromKey(o.optString("connectionMode", cur.connectionMode.key)),
            coreEngineChoice = CoreEngineChoice.fromKey(o.optString("coreEngineChoice", cur.coreEngineChoice.key)),
            localSocksPort = o.optInt("localSocksPort", cur.localSocksPort).coerceIn(1024, 65535),
            localHttpPort = o.optInt("localHttpPort", cur.localHttpPort).coerceIn(1024, 65535),
            lanSharePort = o.optInt("lanSharePort", cur.lanSharePort).coerceIn(1024, 65535),
            lanShareEnabled = o.optBoolean("lanShareEnabled", cur.lanShareEnabled),
            bypassIran = o.optBoolean("bypassIran", cur.bypassIran),
            blockQuicUdp443 = o.optBoolean("blockQuicUdp443", cur.blockQuicUdp443),
            blockAds = o.optBoolean("blockAds", cur.blockAds),
            enableIpv6 = o.optBoolean("enableIpv6", cur.enableIpv6),
            preferIpv6 = o.optBoolean("preferIpv6", cur.preferIpv6),
            enableLocalDns = o.optBoolean("enableLocalDns", cur.enableLocalDns),
            enableFakeDns = o.optBoolean("enableFakeDns", cur.enableFakeDns),
            enableDohShield = o.optBoolean("enableDohShield", cur.enableDohShield),
            killSwitchEnabled = o.optBoolean("killSwitchEnabled", cur.killSwitchEnabled),
            remoteDns = o.optString("remoteDns", cur.remoteDns),
            domesticDns = o.optString("domesticDns", cur.domesticDns),
            enableSniffing = o.optBoolean("enableSniffing", cur.enableSniffing),
            enableFragment = o.optBoolean("enableFragment", cur.enableFragment),
            fragmentPackets = o.optString("fragmentPackets", cur.fragmentPackets),
            fragmentLength = o.optString("fragmentLength", cur.fragmentLength),
            fragmentInterval = o.optString("fragmentInterval", cur.fragmentInterval),
            enableMux = o.optBoolean("enableMux", cur.enableMux),
            muxConcurrency = o.optInt("muxConcurrency", cur.muxConcurrency).coerceIn(1, 64),
            muxQuicPolicy = o.optString("muxQuicPolicy", cur.muxQuicPolicy),
            mtuSize = o.optInt("mtuSize", cur.mtuSize).coerceIn(1280, 1500),
            autoFailover = o.optBoolean("autoFailover", cur.autoFailover),
            minimizeToTray = o.optBoolean("minimizeToTray", cur.minimizeToTray),
            flushDnsOnDisconnect = o.optBoolean("flushDnsOnDisconnect", cur.flushDnsOnDisconnect),
            customDirectRules = o.optString("customDirectRules", cur.customDirectRules),
            customProxyRules = o.optString("customProxyRules", cur.customProxyRules),
            customBlockRules = o.optString("customBlockRules", cur.customBlockRules),
            customSubscriptionUserAgent = o.optString("customSubscriptionUserAgent", cur.customSubscriptionUserAgent),
            autoUpdateSubsOnStart = o.optBoolean("autoUpdateSubsOnStart", cur.autoUpdateSubsOnStart),
            autoCleanOldLogsDays = o.optInt("autoCleanOldLogsDays", cur.autoCleanOldLogsDays).coerceIn(1, 90)
        )
    }
}
