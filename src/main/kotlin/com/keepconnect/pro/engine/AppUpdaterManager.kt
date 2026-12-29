package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.scanner.DnsCleanResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class WindowsAppUpdateInfo(
    val currentVersion: String = AppUpdaterManager.APP_VERSION_NAME,
    val currentVersionCode: Long = AppUpdaterManager.APP_VERSION_CODE,
    val latestVersion: String = AppUpdaterManager.APP_VERSION_NAME,
    val latestVersionCode: Long = AppUpdaterManager.APP_VERSION_CODE,
    val hasUpdate: Boolean = false,
    val downloadUrl: String = "",
    val releasePageUrl: String = "",
    val sha256: String = "",
    val changelogFa: String = "",
    val changelogEn: String = "",
    val forceUpdate: Boolean = false,
    val sourceLabel: String = "",
    val messageFa: String = "",
    val messageEn: String = ""
)

data class AppUpdaterLiveState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val updateInfo: WindowsAppUpdateInfo? = null,
    val downloadedFile: File? = null,
    val statusMessage: String = "",
    val isError: Boolean = false
)

/**
 * Built-In Windows App Self-Updater powered by the user's Cloudflare Worker (`/v1/update`)
 * with automatic fallback across primary & secondary Worker mirrors + Cloudflare Clean-IP TLS Fragmentation.
 */
object AppUpdaterManager {
    const val APP_VERSION_NAME = "v1.1.4"
    const val APP_VERSION_CODE = 114L
    private const val MAX_UPDATE_BYTES = 350L * 1024L * 1024L
    private const val PREF_UPDATE_URL = "kpc_win_vps_update_url"
    const val DEFAULT_WORKER_UPDATE_URL = ""

    private val _state = MutableStateFlow(AppUpdaterLiveState())
    val state: StateFlow<AppUpdaterLiveState> = _state.asStateFlow()

    fun getConfiguredUpdateUrl(): String {
        val saved = DesktopPrefs.getString(PREF_UPDATE_URL, "").trim()
        if (saved.isNotBlank()) return saved
        val fromProps = SubscriptionAndVipManager.getBuildPrivateProp("kpc.update.url", "")
        if (fromProps.isNotBlank()) return fromProps
        val primary = SubscriptionAndVipManager.getPrimaryWorkerUrl()
        return if (primary.startsWith("https://", true)) "$primary/v1/update" else DEFAULT_WORKER_UPDATE_URL
    }

    fun getConfiguredVpsUpdateUrl(): String = getConfiguredUpdateUrl()

    fun saveVpsUpdateUrl(url: String) {
        DesktopPrefs.putString(PREF_UPDATE_URL, url.trim())
    }

    fun normalizeVersion(v: String): String {
        val m = Regex("""\d+(?:\.\d+)+""").findAll(v.trim()).lastOrNull()?.value
        return m ?: v.trim().lowercase().removePrefix("v").substringBefore("-")
    }

    fun isNewerVersion(latestTag: String, currentTag: String): Boolean {
        val lParts = normalizeVersion(latestTag).split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val cParts = normalizeVersion(currentTag).split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(lParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val l = lParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    fun parseVpsUpdateManifest(
        rawJson: String,
        feedUrl: String,
        currentVer: String = APP_VERSION_NAME,
        currentCode: Long = APP_VERSION_CODE
    ): WindowsAppUpdateInfo {
        val json = JSONObject(rawJson.trim())
        val winObj = json.optJSONObject("windows")

        val remoteCode = winObj?.optLong("versionCode", 0L)?.takeIf { it > 0L }
            ?: json.optLong("winVersionCode", 0L).takeIf { it > 0L }
            ?: json.optLong("versionCode", 0L)

        val rawVerName = winObj?.optString("versionName", "")?.trim().orEmpty()
            .ifBlank { json.optString("winVersionName", "").trim() }
            .ifBlank { json.optString("versionName", "").trim() }
            .ifBlank { json.optString("version", "").trim() }

        val latestVer = when {
            rawVerName.isBlank() -> currentVer
            rawVerName.startsWith("v", true) -> rawVerName
            else -> "v$rawVerName"
        }

        val rawWinPath = winObj?.optString("url", "")?.trim().orEmpty()
            .ifBlank { winObj?.optString("zipUrl", "")?.trim().orEmpty() }
            .ifBlank { winObj?.optString("exeUrl", "")?.trim().orEmpty() }
            .ifBlank { json.optString("winUrl", "").trim() }
            .ifBlank { json.optString("winZipUrl", "").trim() }
            .ifBlank { json.optString("winExeUrl", "").trim() }
            .ifBlank { json.optString("windowsUrl", "").trim() }
            .ifBlank { json.optString("url", "").trim() }

        val resolvedUrl = if (rawWinPath.isNotBlank()) {
            runCatching { URL(URL(feedUrl), rawWinPath).toString() }.getOrDefault(rawWinPath)
        } else ""

        val sha256 = winObj?.optString("sha256", "")?.trim().orEmpty()
            .ifBlank { json.optString("winSha256", "").trim() }
            .ifBlank { json.optString("windowsSha256", "").trim() }
            .ifBlank { json.optString("sha256", "").trim() }
            .lowercase()

        val clFa = winObj?.optString("changelog_fa", "")?.trim().orEmpty()
            .ifBlank { json.optString("winChangelog_fa", "").trim() }
            .ifBlank { json.optString("changelog_fa", "").trim() }
            .ifBlank { json.optString("changelog", "").trim() }

        val clEn = winObj?.optString("changelog_en", "")?.trim().orEmpty()
            .ifBlank { json.optString("winChangelog_en", "").trim() }
            .ifBlank { json.optString("changelog_en", "").trim() }
            .ifBlank { json.optString("changelog", "").trim() }

        val forceUpdate = winObj?.optBoolean("forceUpdate", false) == true || json.optBoolean("forceUpdate", false)

        val hasNewer = when {
            remoteCode > currentCode -> true
            remoteCode in 1..currentCode -> false
            rawVerName.isNotBlank() -> isNewerVersion(latestVer, currentVer)
            else -> false
        }

        return if (hasNewer && resolvedUrl.isNotBlank()) {
            WindowsAppUpdateInfo(
                currentVersion = currentVer,
                currentVersionCode = currentCode,
                latestVersion = latestVer,
                latestVersionCode = remoteCode,
                hasUpdate = true,
                downloadUrl = resolvedUrl,
                releasePageUrl = feedUrl,
                sha256 = sha256,
                changelogFa = clFa,
                changelogEn = clEn,
                forceUpdate = forceUpdate,
                sourceLabel = "Cloudflare Worker",
                messageFa = "نسخه جدید $latestVer آماده دانلود و نصب خودکار است!",
                messageEn = "New version $latestVer is ready to download & install!"
            )
        } else {
            WindowsAppUpdateInfo(
                currentVersion = currentVer,
                currentVersionCode = currentCode,
                latestVersion = latestVer,
                latestVersionCode = remoteCode,
                hasUpdate = false,
                downloadUrl = resolvedUrl,
                releasePageUrl = feedUrl,
                sha256 = sha256,
                changelogFa = clFa,
                changelogEn = clEn,
                sourceLabel = "Cloudflare Worker",
                messageFa = "برنامه روی آخرین نسخه قرار دارد ($currentVer)",
                messageEn = "KeepConnect Pro is up to date ($currentVer)"
            )
        }
    }

    suspend fun checkForUpdate(
        customFeedUrl: String = "",
        activeSocksPort: Int = 0
    ): WindowsAppUpdateInfo = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(
            isChecking = true,
            isError = false,
            statusMessage = "Checking Cloudflare Worker for updates..."
        )

        val candidateUrls = buildList {
            val c = customFeedUrl.trim()
            if (c.isNotBlank()) {
                add(c)
            } else {
                add(getConfiguredUpdateUrl())
                SubscriptionAndVipManager.getCloudflareWorkerMirrors().forEach { m ->
                    add("${m.trimEnd('/')}/v1/update")
                }
            }
        }.distinct()

        try {
            var lastNonJson = false
            for (feedUrl in candidateUrls) {
                val raw = DnsCleanResolver.fetchUrlSmart(
                    urlStr = feedUrl,
                    activeSocksPort = activeSocksPort,
                    timeoutMs = 10_000,
                    extraHeaders = mapOf("Accept" to "application/json", "Cache-Control" to "no-cache")
                ) ?: DnsCleanResolver.fetchHttpsFragmentedDirect(
                    urlStr = feedUrl,
                    timeoutMs = 10_000,
                    extraHeaders = mapOf("Accept" to "application/json", "Cache-Control" to "no-cache"),
                    fallbackIps = SubscriptionAndVipManager.CLOUDFLARE_CLEAN_IPS
                )
                val clean = raw?.trim().orEmpty()
                if (clean.startsWith("{")) {
                    val info = parseVpsUpdateManifest(clean, feedUrl)
                    _state.value = _state.value.copy(
                        isChecking = false,
                        updateInfo = info,
                        isError = false,
                        statusMessage = info.messageEn
                    )
                    AppLogger.info("Updater", "Worker update check OK ($feedUrl): ${info.messageEn}")
                    return@withContext info
                } else if (clean.isNotEmpty()) {
                    lastNonJson = true
                }
            }

            val notConfiguredInfo = WindowsAppUpdateInfo(
                hasUpdate = false,
                sourceLabel = "Cloudflare Worker",
                messageFa = if (lastNonJson) "مسیر /v1/update هنوز روی وورکر فعال نشده است (فایل cloudflare_worker_updated.js را روی وورکر قرار دهید)" else "برنامه روی آخرین نسخه است ($APP_VERSION_NAME) یا وورکر در دسترس نیست",
                messageEn = if (lastNonJson) "Worker /v1/update route not deployed yet (paste cloudflare_worker_updated.js into your Worker)" else "Up to date ($APP_VERSION_NAME) or Worker unreachable"
            )
            _state.value = _state.value.copy(
                isChecking = false,
                updateInfo = notConfiguredInfo,
                isError = false,
                statusMessage = notConfiguredInfo.messageEn
            )
            notConfiguredInfo
        } catch (e: Throwable) {
            val fail = WindowsAppUpdateInfo(
                hasUpdate = false,
                messageFa = "خطا در بررسی آپدیت: ${e.message}",
                messageEn = "Update check failed: ${e.message}"
            )
            _state.value = _state.value.copy(
                isChecking = false,
                updateInfo = fail,
                isError = true,
                statusMessage = fail.messageEn
            )
            AppLogger.warn("Updater", fail.messageEn)
            fail
        }
    }

    suspend fun downloadUpdatePackage(
        info: WindowsAppUpdateInfo,
        activeSocksPort: Int = 0
    ): Pair<File?, String> = withContext(Dispatchers.IO) {
        val url = info.downloadUrl.trim()
        if (url.isBlank()) return@withContext null to "Empty download URL"

        val urlPathLower = url.substringBefore("?").lowercase()
        val ext = when {
            urlPathLower.endsWith(".exe") -> ".exe"
            urlPathLower.endsWith(".msi") -> ".msi"
            else -> ".zip"
        }
        val cleanTag = info.latestVersion.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val tmpFile = File(AppPaths.updatesDir, "KeepConnectPro-$cleanTag$ext.tmp")
        val finalFile = File(AppPaths.updatesDir, "KeepConnectPro-$cleanTag$ext")
        runCatching { tmpFile.delete() }
        runCatching { finalFile.delete() }

        _state.value = _state.value.copy(
            isDownloading = true,
            progressPercent = 0,
            downloadedBytes = 0L,
            totalBytes = 0L,
            downloadedFile = null,
            isError = false,
            statusMessage = "Downloading ${info.latestVersion}..."
        )

        val dohDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname.equals("127.0.0.1", true) || hostname.equals("localhost", true)) {
                    return Dns.SYSTEM.lookup(hostname)
                }
                val dohIp = DnsCleanResolver.resolveCleanIpv4(hostname)
                if (dohIp.isNotBlank() && dohIp != hostname) {
                    runCatching { return listOf(InetAddress.getByName(dohIp)) }
                }
                return Dns.SYSTEM.lookup(hostname)
            }
        }

        val proxies = buildList {
            if (activeSocksPort in 1024..65535) {
                add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
            }
            add(Proxy.NO_PROXY)
        }

        var lastErr = "Download failed"
        var successBytes = 0L
        var computedSha = ""

        for (proxy in proxies) {
            try {
                runCatching { tmpFile.delete() }
                val digest = MessageDigest.getInstance("SHA-256")
                val client = OkHttpClient.Builder()
                    .dns(dohDns)
                    .proxy(proxy)
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(45, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "KeepConnectPro-Windows-Updater/1.2")
                    .header("Cache-Control", "no-cache")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastErr = "HTTP ${resp.code}"
                        return@use
                    }
                    val body = resp.body ?: run { lastErr = "Empty response body"; return@use }
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastEmit = 0L
                    body.byteStream().use { inp ->
                        FileOutputStream(tmpFile).use { fos ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val r = inp.read(buf)
                                if (r <= 0) break
                                downloaded += r
                                if (downloaded > MAX_UPDATE_BYTES) {
                                    throw IllegalStateException("Update exceeds maximum allowed size")
                                }
                                fos.write(buf, 0, r)
                                digest.update(buf, 0, r)
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 100L) {
                                    lastEmit = now
                                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 50
                                    _state.value = _state.value.copy(
                                        progressPercent = pct,
                                        downloadedBytes = downloaded,
                                        totalBytes = total
                                    )
                                }
                            }
                            fos.flush()
                        }
                    }
                    if (total > 0L && downloaded != total) {
                        lastErr = "Truncated download ($downloaded / $total bytes)"
                        return@use
                    }
                    successBytes = downloaded
                    computedSha = digest.digest().joinToString("") { "%02x".format(it) }
                }
                if (successBytes > 0L) break
            } catch (e: Throwable) {
                lastErr = e.message ?: e.javaClass.simpleName
            }
        }

        if (successBytes <= 0L || !tmpFile.isFile) {
            runCatching { tmpFile.delete() }
            _state.value = _state.value.copy(isDownloading = false, isError = true, statusMessage = lastErr)
            AppLogger.error("Updater", "Download failed: $lastErr")
            return@withContext null to lastErr
        }

        val expectedSha = info.sha256.trim().lowercase()
        if (expectedSha.isNotBlank()) {
            if (expectedSha.length != 64 || !expectedSha.equals(computedSha, ignoreCase = true)) {
                runCatching { tmpFile.delete() }
                val msg = "SHA-256 mismatch! Expected ${expectedSha.take(12)}..., got ${computedSha.take(12)}..."
                _state.value = _state.value.copy(isDownloading = false, isError = true, statusMessage = msg)
                AppLogger.error("Updater", msg)
                return@withContext null to msg
            }
            AppLogger.success("Updater", "SHA-256 checksum verified: ${computedSha.take(16)}...")
        }

        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            runCatching { tmpFile.delete() }
        }

        _state.value = _state.value.copy(
            isDownloading = false,
            progressPercent = 100,
            downloadedBytes = successBytes,
            totalBytes = successBytes,
            downloadedFile = finalFile,
            isError = false,
            statusMessage = "Verified & ready to install (${finalFile.name})"
        )
        AppLogger.success("Updater", "Update package ready: ${finalFile.absolutePath}")
        finalFile to "Ready to install"
    }

    fun launchUpdateInstaller(downloadedFile: File): Pair<Boolean, String> {
        if (!downloadedFile.isFile) return false to "Update file missing"
        val lower = downloadedFile.name.lowercase()
        return try {
            when {
                lower.endsWith(".exe") -> {
                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                    ProcessBuilder(downloadedFile.absolutePath).start()
                    true to "Installer launched — closing current app..."
                }
                lower.endsWith(".msi") -> {
                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                    ProcessBuilder("msiexec", "/i", downloadedFile.absolutePath).start()
                    true to "MSI installer launched — closing current app..."
                }
                lower.endsWith(".zip") -> {
                    val stageDir = File(AppPaths.updatesDir, "staged_release")
                    runCatching { stageDir.deleteRecursively() }
                    stageDir.mkdirs()

                    val canonicalStagePrefix = stageDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
                    var totalExtractedBytes = 0L
                    val maxExtractBytes = 512L * 1024L * 1024L
                    ZipInputStream(downloadedFile.inputStream().buffered()).use { zis ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val entry = zis.nextEntry ?: break
                            val norm = entry.name.replace('\\', '/').trimStart('/')
                            if (norm.split('/').any { it == ".." }) {
                                zis.closeEntry()
                                continue
                            }
                            val outFile = File(stageDir, norm)
                            val canon = outFile.canonicalPath
                            if (canon.startsWith(canonicalStagePrefix)) {
                                if (entry.isDirectory) outFile.mkdirs()
                                else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val n = zis.read(buf)
                                            if (n <= 0) break
                                            totalExtractedBytes += n
                                            if (totalExtractedBytes > maxExtractBytes) {
                                                throw SecurityException("ZIP update package exceeded maximum safe extracted size (512 MB)")
                                            }
                                            fos.write(buf, 0, n)
                                        }
                                    }
                                }
                            }
                            zis.closeEntry()
                        }
                    }

                    val stagedExe = stageDir.walkTopDown().firstOrNull { it.isFile && it.name.equals("KeepConnectPro.exe", true) }
                        ?: return false to "ZIP package does not contain KeepConnectPro.exe"
                    val sourceRoot = stagedExe.parentFile

                    val currentPid = ProcessHandle.current().pid()
                    val currentCmd = ProcessHandle.current().info().command().orElse("")
                    val currentExe = File(currentCmd)
                    val targetDir = if (currentExe.isFile && currentExe.name.equals("KeepConnectPro.exe", true)) {
                        currentExe.parentFile
                    } else {
                        File(AppPaths.appDataDir, "App").apply { mkdirs() }
                    }
                    val targetExe = File(targetDir, "KeepConnectPro.exe")

                    fun psSingleQuote(raw: String): String = "'" + raw.replace("'", "''") + "'"
                    val psScript = File(AppPaths.updatesDir, "apply_update.ps1")
                    psScript.writeText(
                        """
                        param()
                        ${'$'}ErrorActionPreference = 'SilentlyContinue'
                        ${'$'}srcRoot = ${psSingleQuote(sourceRoot.absolutePath)}
                        ${'$'}dstRoot = ${psSingleQuote(targetDir.absolutePath)}
                        ${'$'}dstExe  = ${psSingleQuote(targetExe.absolutePath)}
                        for (${'$'}i = 0; ${'$'}i -lt 40; ${'$'}i++) {
                            if (-not (Get-Process -Id $currentPid -ErrorAction SilentlyContinue)) { break }
                            Start-Sleep -Milliseconds 300
                        }
                        Start-Sleep -Milliseconds 400
                        Get-ChildItem -LiteralPath ${'$'}srcRoot -Force | Copy-Item -Destination ${'$'}dstRoot -Recurse -Force
                        if (Test-Path -LiteralPath ${'$'}dstExe) {
                            Start-Process -FilePath ${'$'}dstExe
                        }
                        """.trimIndent(),
                        Charsets.UTF_8
                    )

                    TunnelOrchestrator.shutdownSynchronouslyOnExit()
                    ProcessBuilder(
                        "powershell.exe",
                        "-NoProfile",
                        "-WindowStyle", "Hidden",
                        "-ExecutionPolicy", "Bypass",
                        "-File", psScript.absolutePath
                    ).start()
                    true to "Applying update and restarting KeepConnectPro..."
                }
                else -> false to "Unsupported update package format: ${downloadedFile.name}"
            }
        } catch (e: Throwable) {
            AppLogger.error("Updater", "Installer launch failed: ${e.message}")
            false to "Install error: ${e.message}"
        }
    }
}
