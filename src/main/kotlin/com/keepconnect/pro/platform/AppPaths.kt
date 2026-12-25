package com.keepconnect.pro.platform

import java.io.File
import java.io.FileOutputStream

object AppPaths {
    val appDataDir: File by lazy {
        val portableMarker = File("portable.flag")
        val base = if (portableMarker.exists()) {
            File("KeepConnectData").absoluteFile
        } else {
            val localAppData = System.getenv("LOCALAPPDATA")
                ?.takeIf { it.isNotBlank() }
                ?: File(System.getProperty("user.home"), "AppData/Local").absolutePath
            File(localAppData, "KeepConnectPro")
        }
        base.apply { mkdirs() }
    }

    val coresDir: File by lazy { File(appDataDir, "cores").apply { mkdirs() } }
    val xrayDir: File by lazy { File(coresDir, "xray").apply { mkdirs() } }
    val singBoxDir: File by lazy { File(coresDir, "sing-box").apply { mkdirs() } }
    val warpDir: File by lazy { File(coresDir, "warp-plus").apply { mkdirs() } }
    val aetherDir: File by lazy { File(coresDir, "aether").apply { mkdirs() } }
    val aetherDataDir: File by lazy { File(appDataDir, "aether-data").apply { mkdirs() } }
    val aetherPsiphonDir: File by lazy { File(appDataDir, "psiphon-engine").apply { mkdirs() } }
    val aetherTorDir: File by lazy { File(appDataDir, "aether-tor").apply { mkdirs() } }
    val sniSpoofingDir: File by lazy { File(coresDir, "sni-spoofing").apply { mkdirs() } }
    val v2flyDir: File by lazy { File(coresDir, "v2fly").apply { mkdirs() } }
    val openVpnDir: File by lazy { File(coresDir, "openvpn").apply { mkdirs() } }

    val geoIpDatFile: File by lazy { File(assetsDir, "geoip.dat") }
    val geoSiteDatFile: File by lazy { File(assetsDir, "geosite.dat") }
    val singBoxGeoIpIrSrs: File by lazy { File(assetsDir, "geoip-ir.srs") }
    val singBoxGeoSiteIrSrs: File by lazy { File(assetsDir, "geosite-ir.srs") }
    val singBoxGeoSiteAdsSrs: File by lazy { File(assetsDir, "geosite-ads.srs") }
    val masterDnsDir: File by lazy { File(coresDir, "masterdns").apply { mkdirs() } }
    val stormDnsDir: File by lazy { File(coresDir, "stormdns").apply { mkdirs() } }
    val vayDnsDir: File by lazy { File(coresDir, "vaydns").apply { mkdirs() } }
    val slipstreamDir: File by lazy { File(coresDir, "slipstream").apply { mkdirs() } }
    val dnsttDir: File by lazy { File(coresDir, "dnstt").apply { mkdirs() } }
    val dnsRunDir: File by lazy { File(appDataDir, "dns-run").apply { mkdirs() } }
    val updatesDir: File by lazy { File(appDataDir, "updates").apply { mkdirs() } }
    val configsDir: File by lazy { File(appDataDir, "configs").apply { mkdirs() } }
    val logsDir: File by lazy { File(appDataDir, "logs").apply { mkdirs() } }
    val assetsDir: File by lazy { File(appDataDir, "assets").apply { mkdirs() } }
    val backupsDir: File by lazy { File(appDataDir, "backups").apply { mkdirs() } }

    val prefsFile: File by lazy { File(appDataDir, "settings.json") }
    val serversFile: File by lazy { File(appDataDir, "servers.json") }
    val subscriptionsFile: File by lazy { File(appDataDir, "subscriptions.json") }
    val secureVaultFile: File by lazy { File(appDataDir, "vault.dat") }
    val proxyGuardFile: File by lazy { File(backupsDir, "proxy_guard.json") }
    val killSwitchGuardFile: File by lazy { File(backupsDir, "killswitch_guard.flag") }
    val keepLogFile: File by lazy { File(logsDir, "keeplog.txt") }
    val xrayLogFile: File by lazy { File(logsDir, "xray_core.log") }
    val singBoxLogFile: File by lazy { File(logsDir, "singbox_core.log") }

    fun cleanOldTempAndLogFiles(maxAgeDays: Int = 7): Int {
        val cutoff = System.currentTimeMillis() - (maxAgeDays.coerceIn(1, 90) * 24L * 60L * 60L * 1000L)
        var removed = 0
        val dirs = listOf(logsDir, configsDir, updatesDir)
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            dir.listFiles()?.forEach { f ->
                if (!f.isFile) return@forEach
                val isTempOrOldLog = f.name.startsWith("realtest_") ||
                    f.name.endsWith(".tmp", true) ||
                    (dir == logsDir && f.lastModified() < cutoff && f.name != "keeplog.txt") ||
                    (dir == updatesDir && f.lastModified() < cutoff)
                if (isTempOrOldLog && runCatching { f.delete() }.getOrDefault(false)) {
                    removed++
                }
            }
        }
        return removed
    }

    fun ensureBundledAssetsExtracted() {
        val assetNames = listOf("geoip.dat", "geosite.dat", "psiphon_servers.dat")
        for (name in assetNames) {
            val target = File(assetsDir, name)
            if (!target.exists() || target.length() < 1024L) {
                copyResourceToFile("/assets/$name", target)
            }
            // Mirror geoip.dat and geosite.dat next to xray.exe AND v2ray.exe so every engine has identical GeoDB
            if ((name == "geoip.dat" || name == "geosite.dat") && target.exists() && target.length() > 10_000L) {
                for (coreDir in listOf(xrayDir, v2flyDir)) {
                    val copy = File(coreDir, name)
                    if (!copy.exists() || copy.length() != target.length()) {
                        runCatching { target.copyTo(copy, overwrite = true) }
                    }
                }
            }
        }
    }

    private fun copyResourceToFile(resourcePath: String, destination: File): Boolean {
        return try {
            val stream = AppPaths::class.java.getResourceAsStream(resourcePath) ?: return false
            destination.parentFile?.mkdirs()
            stream.use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output)
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }
}
