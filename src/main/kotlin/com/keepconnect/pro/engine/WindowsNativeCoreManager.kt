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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

enum class GeoDataSource(
    val id: String,
    val labelEn: String,
    val labelFa: String,
    val geoIpUrls: List<String>,
    val geoSiteUrls: List<String>
) {
    IRAN_RULES(
        id = "iran_rules",
        labelEn = "Iran + Global (Recommended)",
        labelFa = "ایران + جهانی (پیشنهادی)",
        geoIpUrls = listOf(
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geoip.dat",
            "https://cdn.jsdelivr.net/gh/chocolate4u/Iran-v2ray-rules@release/geoip.dat",
            "https://github.com/v2fly/geoip/releases/latest/download/geoip.dat"
        ),
        geoSiteUrls = listOf(
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geosite.dat",
            "https://cdn.jsdelivr.net/gh/chocolate4u/Iran-v2ray-rules@release/geosite.dat",
            "https://github.com/v2fly/domain-list-community/releases/latest/download/dlc.dat"
        )
    ),
    V2FLY_OFFICIAL(
        id = "v2fly",
        labelEn = "V2Fly Official",
        labelFa = "رسمی V2Fly",
        geoIpUrls = listOf(
            "https://github.com/v2fly/geoip/releases/latest/download/geoip.dat",
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geoip.dat"
        ),
        geoSiteUrls = listOf(
            "https://github.com/v2fly/domain-list-community/releases/latest/download/dlc.dat",
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geosite.dat"
        )
    ),
    LOYALSOLDIER(
        id = "loyalsoldier",
        labelEn = "Loyalsoldier Enhanced",
        labelFa = "Loyalsoldier پیشرفته",
        geoIpUrls = listOf(
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat",
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geoip.dat"
        ),
        geoSiteUrls = listOf(
            "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat",
            "https://github.com/chocolate4u/Iran-v2ray-rules/releases/latest/download/geosite.dat"
        )
    );

    companion object {
        fun fromId(id: String?): GeoDataSource = entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: IRAN_RULES
    }
}

data class GeoDatabaseState(
    val geoIpReady: Boolean = false,
    val geoIpBytes: Long = 0L,
    val geoIpUpdatedMs: Long = 0L,
    val geoIpUpToDate: Boolean = false,
    val geoSiteReady: Boolean = false,
    val geoSiteBytes: Long = 0L,
    val geoSiteUpdatedMs: Long = 0L,
    val geoSiteUpToDate: Boolean = false,
    val singBoxSrsReadyCount: Int = 0,
    val singBoxSrsTotalCount: Int = 3,
    val singBoxSrsBytes: Long = 0L,
    val singBoxSrsUpdatedMs: Long = 0L,
    val srsUpToDate: Boolean = false,
    val xraySynced: Boolean = false,
    val v2flySynced: Boolean = false,
    val source: GeoDataSource = GeoDataSource.IRAN_RULES,
    val isUpdating: Boolean = false,
    val updatingTarget: String = "",
    val progressPercent: Int = 0,
    val statusNote: String = ""
)

data class CoreBinaryStatus(
    val key: String,
    val title: String,
    val description: String,
    val installed: Boolean,
    val version: String,
    val binaryPath: String,
    val latestVersion: String = "",
    val upToDate: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val statusNote: String = ""
)

object WindowsNativeCoreManager {

    private const val PREF_GEO_SOURCE = "geo_database_source"

    private val _cores = MutableStateFlow<Map<String, CoreBinaryStatus>>(emptyMap())
    val cores: StateFlow<Map<String, CoreBinaryStatus>> = _cores.asStateFlow()

    private val _geoDb = MutableStateFlow(GeoDatabaseState(source = GeoDataSource.fromId(DesktopPrefs.getString(PREF_GEO_SOURCE, GeoDataSource.IRAN_RULES.id))))
    val geoDb: StateFlow<GeoDatabaseState> = _geoDb.asStateFlow()

    init {
        refreshInstalledStatuses()
    }

    fun selectGeoDataSource(source: GeoDataSource) {
        DesktopPrefs.putString(PREF_GEO_SOURCE, source.id)
        _geoDb.value = _geoDb.value.copy(source = source)
    }

    fun getXrayExe(): File = File(AppPaths.xrayDir, "xray.exe")
    fun getSingBoxExe(): File = File(AppPaths.singBoxDir, "sing-box.exe")
    fun getAetherExe(): File = AetherEngine.getAetherExe()
    fun getWarpPlusExe(): File = File(AppPaths.warpDir, "warp-plus.exe")
    fun getV2FlyExe(): File = File(AppPaths.v2flyDir, "v2ray.exe")
    fun findOpenVpnExe(): File? {
        val candidates = listOf(
            File(AppPaths.coresDir, "openvpn/openvpn.exe"),
            File("C:/Program Files/OpenVPN/bin/openvpn.exe"),
            File("C:/Program Files (x86)/OpenVPN/bin/openvpn.exe")
        )
        return candidates.firstOrNull { it.isFile }
    }

    fun refreshInstalledStatuses() {
        AppPaths.ensureBundledAssetsExtracted()
        val xray = getXrayExe()
        val sb = getSingBoxExe()
        val aether = getAetherExe()
        val warp = getWarpPlusExe()
        val v2fly = getV2FlyExe()
        val sniExe = SniSpoofingEngine.getNativeExe()
        val sniReady = SniSpoofingEngine.isNativeWinDivertBundleReady()
        val stormExe = DnsTunnelEngine.findStormDnsExe()
        val masterExe = DnsTunnelEngine.findMasterDnsExe()
        val vayExe = DnsTunnelEngine.findVayDnsExe()
        val slipExe = DnsTunnelEngine.findSlipstreamExe()
        val dnsttExe = DnsTunnelEngine.findDnsttExe()
        val ovpn = findOpenVpnExe()
        val geoip = File(AppPaths.assetsDir, "geoip.dat")
        val geosite = File(AppPaths.assetsDir, "geosite.dat")

        val map = linkedMapOf(
            "xray" to CoreBinaryStatus(
                key = "xray",
                title = "Xray-core",
                description = "VLESS • VMess • Trojan • Reality • XHTTP • Fragment • Mux • WireGuard/AWG",
                installed = xray.isFile && xray.length() > 500_000L,
                version = if (xray.isFile) queryExeVersion(xray, listOf("version")) else "Not Installed",
                binaryPath = xray.absolutePath
            ),
            "singbox" to CoreBinaryStatus(
                key = "singbox",
                title = "Sing-box + Wintun TUN",
                description = "Full-System Windows TUN VPN • Hysteria2 • TUIC v5 • Reality • WireGuard",
                installed = sb.isFile && sb.length() > 500_000L,
                version = if (sb.isFile) queryExeVersion(sb, listOf("version")) else "Not Installed",
                binaryPath = sb.absolutePath
            ),
            "stormdns" to CoreBinaryStatus(
                key = "stormdns",
                title = "StormDNS / WhiteDNS",
                description = "High-Speed WhiteDNS / CottenDNS / Soar DNS Tunnel (CF NS)",
                installed = stormExe != null,
                version = stormExe?.let { Regex("""v\d{4}\.\d{2}\.\d{2}""").find(it.name)?.value ?: "Installed" } ?: "Not Installed",
                binaryPath = stormExe?.absolutePath ?: AppPaths.stormDnsDir.absolutePath
            ),
            "masterdns" to CoreBinaryStatus(
                key = "masterdns",
                title = "MasterDnsVPN",
                description = "ARQ Multi-Resolver DNS Tunnel (Encryption 0..5)",
                installed = masterExe != null,
                version = masterExe?.let { Regex("""v\d{4}\.\d{2}\.\d{2}""").find(it.name)?.value ?: queryExeVersion(it, listOf("-version")) } ?: "Not Installed",
                binaryPath = masterExe?.absolutePath ?: AppPaths.masterDnsDir.absolutePath
            ),
            "vaydns" to CoreBinaryStatus(
                key = "vaydns",
                title = "VayDNS / SlipNet",
                description = "SlipNet & VayDNS Tunnel (UDP / DoH / DoT + DNSTT Compat)",
                installed = vayExe != null,
                version = vayExe?.let { queryExeVersion(it, listOf("-v")) } ?: "Not Installed",
                binaryPath = vayExe?.absolutePath ?: File(AppPaths.vayDnsDir, "vaydns-client.exe").absolutePath
            ),
            "slipstream" to CoreBinaryStatus(
                key = "slipstream",
                title = "Slipstream Rust",
                description = "High-Speed Multipath QUIC-over-DNS Tunnel",
                installed = slipExe != null,
                version = slipExe?.let { queryExeVersion(it, listOf("--version")) } ?: "Not Installed",
                binaryPath = slipExe?.absolutePath ?: AppPaths.slipstreamDir.absolutePath
            ),
            "dnstt" to CoreBinaryStatus(
                key = "dnstt",
                title = "DNSTT / SlowDNS",
                description = "Classic DNSTT / NoizDNS Tunnel (UDP / DoH / DoT)",
                installed = dnsttExe != null,
                version = if (dnsttExe != null) "Installed" else "Not Installed",
                binaryPath = dnsttExe?.absolutePath ?: File(AppPaths.dnsttDir, "dnstt-client.exe").absolutePath
            ),
            "openvpn" to CoreBinaryStatus(
                key = "openvpn",
                title = "OpenVPN + Wintun",
                description = "Official OpenVPN 2.6 Windows x64 + Wintun • Full Tunneling & Low-Latency Gaming Mode",
                installed = ovpn != null,
                version = ovpn?.let { queryExeVersion(it, listOf("--version")) } ?: "Not Installed",
                binaryPath = ovpn?.absolutePath ?: File(AppPaths.openVpnDir, "openvpn.exe").absolutePath
            ),
            "sni-spoofing" to CoreBinaryStatus(
                key = "sni-spoofing",
                title = "SNI Spoofing + WinDivert",
                description = "Native WinDivert64 SNI Engine • Fake ClientHello & uTLS DPI Bypass",
                installed = sniReady,
                version = if (sniReady) "WinDivert64 Ready" else if (sniExe.isFile) "Missing WinDivert.dll" else "Not Installed",
                binaryPath = sniExe.absolutePath
            ),
            "v2fly" to CoreBinaryStatus(
                key = "v2fly",
                title = "V2Fly Core v5",
                description = "Official V2Ray v5 Engine • High Compatibility VMess / VLESS / Trojan",
                installed = v2fly.isFile && v2fly.length() > 500_000L,
                version = if (v2fly.isFile) queryExeVersion(v2fly, listOf("version")) else "Not Installed",
                binaryPath = v2fly.absolutePath
            ),
            "aether" to CoreBinaryStatus(
                key = "aether",
                title = "Aether Engine",
                description = "MASQUE H2/H3 • WARP UDP • WIW/MIM/Gool • Fragment • ECH • Psiphon & Tor",
                installed = aether.isFile && aether.length() > 500_000L,
                version = if (aether.isFile) queryExeVersion(aether, listOf("--version")) else "Not Installed",
                binaryPath = aether.absolutePath
            ),
            "warp" to CoreBinaryStatus(
                key = "warp",
                title = "WARP+ Legacy",
                description = "Legacy Cloudflare WARP • CFON Psiphon Fallback Engine",
                installed = warp.isFile && warp.length() > 500_000L,
                version = if (warp.isFile) queryExeVersion(warp, listOf("--version")) else "Not Installed",
                binaryPath = warp.absolutePath
            ),
            "geodata" to CoreBinaryStatus(
                key = "geodata",
                title = "GeoIP & GeoSite Database",
                description = "Iran + Global Routing DB (geoip.dat • geosite.dat • Sing-box .srs) • Auto-Synced to Xray & V2Fly",
                installed = geoip.isFile && geoip.length() > 100_000L && geosite.isFile && geosite.length() > 100_000L,
                version = buildString {
                    if (geoip.isFile && geosite.isFile) {
                        val mb = (geoip.length() + geosite.length()) / (1024.0 * 1024.0)
                        val srsCount = listOf(AppPaths.singBoxGeoIpIrSrs, AppPaths.singBoxGeoSiteIrSrs, AppPaths.singBoxGeoSiteAdsSrs)
                            .count { it.isFile && it.length() > 256L }
                        append("%.1f MB".format(mb))
                        if (srsCount > 0) append(" + $srsCount/3 SRS")
                    } else {
                        append("Missing")
                    }
                },
                binaryPath = AppPaths.assetsDir.absolutePath
            )
        )
        val prev = _cores.value
        val merged = linkedMapOf<String, CoreBinaryStatus>()
        map.forEach { (k, v) ->
            val old = prev[k]
            merged[k] = if (old != null) {
                v.copy(
                    latestVersion = old.latestVersion,
                    upToDate = v.installed && old.upToDate,
                    isDownloading = old.isDownloading,
                    progressPercent = old.progressPercent,
                    statusNote = old.statusNote
                )
            } else v
        }
        _cores.value = merged
        refreshGeoDatabaseStatus()
    }

    private fun extractVersionSegments(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val match = Regex("""\d+(?:\.\d+)+""").find(cleaned)?.value ?: return emptyList()
        return match.split(".").mapNotNull { it.toIntOrNull() }
    }

    private fun isVersionAtLeast(installedVer: String, remoteTag: String): Boolean {
        val a = extractVersionSegments(installedVer)
        val b = extractVersionSegments(remoteTag)
        if (a.isEmpty() || b.isEmpty()) return false
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return true
    }

    private fun saveInstalledTag(coreKey: String, tag: String) {
        if (tag.isNotBlank() && !tag.equals("latest", ignoreCase = true)) {
            DesktopPrefs.putString("core_installed_tag_$coreKey", tag.trim())
        }
    }

    private fun isCoreAlreadyUpToDate(coreKey: String, remoteTag: String): Boolean {
        val current = _cores.value[coreKey] ?: return false
        if (!current.installed || remoteTag.isBlank() || remoteTag.equals("latest", ignoreCase = true)) return false
        val normRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val savedTag = DesktopPrefs.getString("core_installed_tag_$coreKey", "").trim().removePrefix("v").removePrefix("V")
        if (savedTag.isNotBlank() && savedTag.equals(normRemote, ignoreCase = true)) return true
        val curVer = current.version.trim().removePrefix("v").removePrefix("V")
        if (curVer.equals(normRemote, ignoreCase = true)) return true
        return isVersionAtLeast(curVer, normRemote)
    }

    private fun markCoreUpToDate(coreKey: String, remoteTag: String) {
        saveInstalledTag(coreKey, remoteTag)
        updateState(coreKey) {
            it.copy(
                isDownloading = false,
                progressPercent = 100,
                latestVersion = remoteTag,
                upToDate = true,
                statusNote = "Up to Date ✓ ($remoteTag)"
            )
        }
        AppLogger.info("CoreUpdater", "$coreKey is already Up to Date ($remoteTag) — skipped download")
    }

    private fun probeRemoteFileSignature(url: String, activeSocksPort: Int): Pair<Long, String>? {
        val proxies = buildList {
            if (activeSocksPort in 1024..65535) {
                add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
            }
            add(Proxy.NO_PROXY)
        }
        for (proxy in proxies) {
            try {
                val client = OkHttpClient.Builder()
                    .proxy(proxy)
                    .connectTimeout(8, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .head()
                    .header("User-Agent", "KeepConnectPro-Windows/1.2")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        val etag = resp.header("ETag").orEmpty().trim()
                        val lastMod = resp.header("Last-Modified").orEmpty().trim()
                        return len to "$etag|$lastMod"
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun refreshGeoDatabaseStatus() {
        val geoip = AppPaths.geoIpDatFile
        val geosite = AppPaths.geoSiteDatFile
        val srsFiles = listOf(AppPaths.singBoxGeoIpIrSrs, AppPaths.singBoxGeoSiteIrSrs, AppPaths.singBoxGeoSiteAdsSrs)
        val readySrs = srsFiles.filter { it.isFile && it.length() > 256L }
        val geoIpValid = geoip.isFile && geoip.length() > 100_000L
        val geoSiteValid = geosite.isFile && geosite.length() > 100_000L
        val xrayGeoIp = File(AppPaths.xrayDir, "geoip.dat")
        val xrayGeoSite = File(AppPaths.xrayDir, "geosite.dat")
        val v2GeoIp = File(AppPaths.v2flyDir, "geoip.dat")
        val v2GeoSite = File(AppPaths.v2flyDir, "geosite.dat")

        val cur = _geoDb.value
        _geoDb.value = cur.copy(
            geoIpReady = geoIpValid,
            geoIpBytes = if (geoIpValid) geoip.length() else 0L,
            geoIpUpdatedMs = if (geoIpValid) geoip.lastModified() else 0L,
            geoSiteReady = geoSiteValid,
            geoSiteBytes = if (geoSiteValid) geosite.length() else 0L,
            geoSiteUpdatedMs = if (geoSiteValid) geosite.lastModified() else 0L,
            singBoxSrsReadyCount = readySrs.size,
            singBoxSrsTotalCount = srsFiles.size,
            singBoxSrsBytes = readySrs.sumOf { it.length() },
            singBoxSrsUpdatedMs = readySrs.maxOfOrNull { it.lastModified() } ?: 0L,
            xraySynced = geoIpValid && geoSiteValid &&
                xrayGeoIp.isFile && xrayGeoIp.length() == geoip.length() &&
                xrayGeoSite.isFile && xrayGeoSite.length() == geosite.length(),
            v2flySynced = geoIpValid && geoSiteValid &&
                v2GeoIp.isFile && v2GeoIp.length() == geoip.length() &&
                v2GeoSite.isFile && v2GeoSite.length() == geosite.length()
        )
    }

    private fun queryExeVersion(exe: File, args: List<String>): String {
        return try {
            val proc = ProcessBuilder(listOf(exe.absolutePath) + args)
                .redirectErrorStream(true)
                .start()
            val firstLine = proc.inputStream.bufferedReader().use { it.readLine().orEmpty() }.trim()
            proc.waitFor(2, TimeUnit.SECONDS)
            runCatching { proc.destroy() }
            val verMatch = Regex("""v?[0-9]+\.[0-9]+(\.[0-9]+)?""").find(firstLine)
            verMatch?.value ?: "Installed"
        } catch (_: Throwable) {
            "Installed"
        }
    }

    suspend fun installOrUpdateCore(coreKey: String, activeSocksPort: Int = 0): Boolean = withContext(Dispatchers.IO) {
        updateState(coreKey) { it.copy(isDownloading = true, progressPercent = 5, statusNote = "Checking latest GitHub release...") }
        try {
            when (coreKey) {
                "xray" -> downloadAndExtractGitHubRelease(
                    coreKey = "xray",
                    releaseApiUrl = "https://api.github.com/repos/XTLS/Xray-core/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows-64") && n.endsWith(".zip") && !n.contains("dgst")
                    },
                    targetDir = AppPaths.xrayDir,
                    activeSocksPort = activeSocksPort
                ).also { ok ->
                    if (ok) AppPaths.ensureBundledAssetsExtracted()
                }

                "singbox" -> downloadAndExtractGitHubRelease(
                    coreKey = "singbox",
                    releaseApiUrl = "https://api.github.com/repos/SagerNet/sing-box/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows-amd64") && n.endsWith(".zip") && !n.contains("legacy")
                    },
                    targetDir = AppPaths.singBoxDir,
                    flattenExeName = "sing-box.exe",
                    activeSocksPort = activeSocksPort
                )

                "aether" -> downloadAndExtractGitHubRelease(
                    coreKey = "aether",
                    releaseApiUrl = "https://api.github.com/repos/CluvexStudio/Aether/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows") && (n.contains("x86_64") || n.contains("amd64")) && n.endsWith(".zip")
                    },
                    targetDir = AppPaths.aetherDir,
                    flattenExeName = null,
                    preserveSubdirs = true,
                    activeSocksPort = activeSocksPort
                )

                "warp" -> downloadAndExtractGitHubRelease(
                    coreKey = "warp",
                    releaseApiUrl = "https://api.github.com/repos/bepass-org/warp-plus/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows-amd64") && n.endsWith(".zip")
                    },
                    targetDir = AppPaths.warpDir,
                    flattenExeName = "warp-plus.exe",
                    activeSocksPort = activeSocksPort
                )

                "v2fly" -> downloadAndExtractGitHubRelease(
                    coreKey = "v2fly",
                    releaseApiUrl = "https://api.github.com/repos/v2fly/v2ray-core/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows-64") && n.endsWith(".zip") && !n.contains("dgst")
                    },
                    targetDir = File(AppPaths.coresDir, "v2fly").apply { mkdirs() },
                    activeSocksPort = activeSocksPort
                )

                "sni-spoofing" -> installSniSpoofingAndWinDivert(activeSocksPort)
                "openvpn" -> installOpenVpnCore(activeSocksPort)

                "stormdns" -> downloadAndExtractGitHubRelease(
                    coreKey = "stormdns",
                    releaseApiUrl = "https://api.github.com/repos/nullroute1970/StormDNS/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("client") && n.contains("windows") && n.contains("amd64") && n.endsWith(".zip")
                    },
                    targetDir = AppPaths.stormDnsDir,
                    activeSocksPort = activeSocksPort
                )

                "masterdns" -> downloadAndExtractGitHubRelease(
                    coreKey = "masterdns",
                    releaseApiUrl = "https://api.github.com/repos/masterking32/MasterDnsVPN/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("client") && n.contains("windows") && n.contains("amd64") && n.endsWith(".zip")
                    },
                    targetDir = AppPaths.masterDnsDir,
                    activeSocksPort = activeSocksPort
                )

                "vaydns" -> downloadSingleExeGitHubRelease(
                    coreKey = "vaydns",
                    releaseApiUrl = "https://api.github.com/repos/net2share/vaydns/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("client") && n.contains("windows") && n.contains("amd64") && n.endsWith(".exe")
                    },
                    destExe = File(AppPaths.vayDnsDir, "vaydns-client.exe"),
                    activeSocksPort = activeSocksPort
                )

                "slipstream" -> downloadAndExtractGitHubRelease(
                    coreKey = "slipstream",
                    releaseApiUrl = "https://api.github.com/repos/Mygod/slipstream-rust/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("windows") && (n.contains("x86_64") || n.contains("amd64")) && n.endsWith(".zip")
                    },
                    targetDir = AppPaths.slipstreamDir,
                    preserveSubdirs = true,
                    activeSocksPort = activeSocksPort
                )

                "dnstt" -> downloadSingleExeGitHubRelease(
                    coreKey = "dnstt",
                    releaseApiUrl = "https://api.github.com/repos/net2share/dnstt/releases/latest",
                    assetPredicate = { name ->
                        val n = name.lowercase()
                        n.contains("client") && n.contains("windows") && n.contains("amd64") && n.endsWith(".exe")
                    },
                    destExe = File(AppPaths.dnsttDir, "dnstt-client.exe"),
                    activeSocksPort = activeSocksPort
                )

                "geodata" -> updateGeoDataFiles(activeSocksPort)
                else -> false
            }
        } catch (e: Throwable) {
            AppLogger.error("CoreUpdater", "Update failed for $coreKey: ${e.message}")
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Error: ${e.message}") }
            false
        }
    }

    private fun downloadSingleExeGitHubRelease(
        coreKey: String,
        releaseApiUrl: String,
        assetPredicate: (String) -> Boolean,
        destExe: File,
        activeSocksPort: Int
    ): Boolean {
        val jsonText = DnsCleanResolver.fetchUrlSmart(
            urlStr = releaseApiUrl,
            activeSocksPort = activeSocksPort,
            timeoutMs = 12_000,
            extraHeaders = mapOf("Accept" to "application/vnd.github+json")
        )
        if (jsonText.isNullOrBlank()) {
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Could not reach GitHub API") }
            return false
        }
        val releaseObj = JSONObject(jsonText)
        val tagName = releaseObj.optString("tag_name", "latest")
        if (destExe.isFile && isCoreAlreadyUpToDate(coreKey, tagName)) {
            markCoreUpToDate(coreKey, tagName)
            return true
        }
        val assets = releaseObj.optJSONArray("assets")
        var downloadUrl = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (assetPredicate(a.optString("name", ""))) {
                    downloadUrl = a.optString("browser_download_url", "")
                    break
                }
            }
        }
        if (downloadUrl.isBlank()) {
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Matching Windows x64 binary not found") }
            return false
        }
        updateState(coreKey) { it.copy(progressPercent = 15, statusNote = "Downloading $tagName...") }
        val tmp = File(destExe.parentFile, "${destExe.name}.tmp")
        val ok = downloadBinaryFile(downloadUrl, tmp, activeSocksPort) { pct ->
            updateState(coreKey) { it.copy(progressPercent = (15 + (pct * 0.8).toInt()).coerceIn(15, 96)) }
        }
        if (!ok || !tmp.isFile || tmp.length() < 100_000L) {
            runCatching { tmp.delete() }
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Download failed") }
            return false
        }
        destExe.parentFile?.mkdirs()
        tmp.copyTo(destExe, overwrite = true)
        runCatching { tmp.delete() }
        saveInstalledTag(coreKey, tagName)
        refreshInstalledStatuses()
        updateState(coreKey) {
            it.copy(
                isDownloading = false,
                progressPercent = 100,
                latestVersion = tagName,
                upToDate = true,
                statusNote = "Up to Date ✓ ($tagName)"
            )
        }
        AppLogger.success("CoreUpdater", "Installed $coreKey ($tagName) -> ${destExe.absolutePath}")
        return true
    }

    private fun downloadAndExtractGitHubRelease(
        coreKey: String,
        releaseApiUrl: String,
        assetPredicate: (String) -> Boolean,
        targetDir: File,
        flattenExeName: String? = null,
        preserveSubdirs: Boolean = false,
        activeSocksPort: Int
    ): Boolean {
        val jsonText = DnsCleanResolver.fetchUrlSmart(
            urlStr = releaseApiUrl,
            activeSocksPort = activeSocksPort,
            timeoutMs = 12_000,
            extraHeaders = mapOf("Accept" to "application/vnd.github+json")
        )
        if (jsonText.isNullOrBlank()) {
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Could not reach GitHub API") }
            return false
        }

        val releaseObj = JSONObject(jsonText)
        val tagName = releaseObj.optString("tag_name", "latest")
        if (isCoreAlreadyUpToDate(coreKey, tagName)) {
            markCoreUpToDate(coreKey, tagName)
            return true
        }
        val assets = releaseObj.optJSONArray("assets")
        var downloadUrl = ""
        var assetName = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                if (assetPredicate(name)) {
                    assetName = name
                    downloadUrl = a.optString("browser_download_url", "")
                    break
                }
            }
        }
        if (downloadUrl.isBlank()) {
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Matching Windows x64 package not found") }
            return false
        }

        AppLogger.info("CoreUpdater", "Downloading $assetName ($tagName)...")
        updateState(coreKey) { it.copy(progressPercent = 15, statusNote = "Downloading $tagName...") }

        val tmpZip = File(targetDir, "download_pkg.zip")
        val downloaded = downloadBinaryFile(downloadUrl, tmpZip, activeSocksPort) { pct ->
            updateState(coreKey) { it.copy(progressPercent = (15 + (pct * 0.75).toInt()).coerceIn(15, 92)) }
        }
        if (!downloaded || !tmpZip.isFile || tmpZip.length() < 50_000L) {
            runCatching { tmpZip.delete() }
            updateState(coreKey) { it.copy(isDownloading = false, statusNote = "Download failed") }
            return false
        }

        updateState(coreKey) { it.copy(progressPercent = 95, statusNote = "Extracting binaries...") }
        extractZipSafely(tmpZip, targetDir, flattenExeName, preserveSubdirs)
        runCatching { tmpZip.delete() }
        saveInstalledTag(coreKey, tagName)

        refreshInstalledStatuses()
        updateState(coreKey) {
            it.copy(
                isDownloading = false,
                progressPercent = 100,
                latestVersion = tagName,
                upToDate = true,
                statusNote = "Up to Date ✓ ($tagName)"
            )
        }
        AppLogger.success("CoreUpdater", "Successfully installed $coreKey ($tagName) into ${targetDir.absolutePath}")
        return true
    }

    private fun installSniSpoofingAndWinDivert(activeSocksPort: Int): Boolean {
        val targetDir = AppPaths.sniSpoofingDir
        targetDir.mkdirs()

        // 1. Download native sni-spoofing-windows-amd64.exe binary
        updateState("sni-spoofing") { it.copy(progressPercent = 10, statusNote = "Fetching SNI-Spoofing latest release...") }
        val sniJson = DnsCleanResolver.fetchUrlSmart(
            "https://api.github.com/repos/aleskxyz/SNI-Spoofing-Go/releases/latest",
            activeSocksPort,
            12_000,
            mapOf("Accept" to "application/vnd.github+json")
        )
        if (sniJson.isNullOrBlank()) {
            updateState("sni-spoofing") { it.copy(isDownloading = false, statusNote = "Could not reach SNI-Spoofing-Go release API") }
            return false
        }
        val rel = JSONObject(sniJson)
        val tag = rel.optString("tag_name", "latest")
        if (SniSpoofingEngine.isNativeWinDivertBundleReady() && isCoreAlreadyUpToDate("sni-spoofing", tag)) {
            markCoreUpToDate("sni-spoofing", tag)
            return true
        }
        val assets = rel.optJSONArray("assets")
        var exeUrl = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val n = a.optString("name", "").lowercase()
                if (n.contains("sni-spoofing-windows-amd64") && n.endsWith(".exe") && !n.contains("gui")) {
                    exeUrl = a.optString("browser_download_url", "")
                    break
                }
            }
        }
        if (exeUrl.isBlank()) {
            updateState("sni-spoofing") { it.copy(isDownloading = false, statusNote = "Windows amd64 binary not found in release $tag") }
            return false
        }

        val exeDest = SniSpoofingEngine.getNativeExe()
        val okExe = downloadBinaryFile(exeUrl, exeDest, activeSocksPort) { pct ->
            updateState("sni-spoofing") { it.copy(progressPercent = (10 + pct * 0.45).toInt(), statusNote = "Downloading sni-spoofing.exe ($tag)...") }
        }
        if (!okExe || exeDest.length() < 500_000L) {
            updateState("sni-spoofing") { it.copy(isDownloading = false, statusNote = "Failed downloading sni-spoofing.exe") }
            return false
        }

        // 2. Download WinDivert64 (WinDivert.dll + WinDivert64.sys) from basil00/WinDivert if not present
        if (!SniSpoofingEngine.getWinDivertDll().isFile || !SniSpoofingEngine.getWinDivertSys().isFile) {
            updateState("sni-spoofing") { it.copy(progressPercent = 60, statusNote = "Fetching WinDivert64 driver...") }
            val wdJson = DnsCleanResolver.fetchUrlSmart(
                "https://api.github.com/repos/basil00/WinDivert/releases/latest",
                activeSocksPort,
                12_000,
                mapOf("Accept" to "application/vnd.github+json")
            )
            var wdUrl = "https://github.com/basil00/WinDivert/releases/download/v2.2.2/WinDivert-2.2.2-A.zip"
            if (!wdJson.isNullOrBlank()) {
                runCatching {
                    val wdAssets = JSONObject(wdJson).optJSONArray("assets")
                    if (wdAssets != null) {
                        for (i in 0 until wdAssets.length()) {
                            val a = wdAssets.optJSONObject(i) ?: continue
                            val n = a.optString("name", "")
                            if (n.endsWith("-A.zip", true) || (n.contains("WinDivert", true) && n.endsWith(".zip", true))) {
                                wdUrl = a.optString("browser_download_url", wdUrl)
                                break
                            }
                        }
                    }
                }
            }
            val wdZip = File(targetDir, "windivert.zip")
            val okWd = downloadBinaryFile(wdUrl, wdZip, activeSocksPort) { pct ->
                updateState("sni-spoofing") { it.copy(progressPercent = (60 + pct * 0.35).toInt(), statusNote = "Downloading WinDivert64...") }
            }
            if (okWd && wdZip.isFile) {
                ZipInputStream(wdZip.inputStream().buffered()).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val norm = entry.name.replace('\\', '/')
                        if (!entry.isDirectory && norm.contains("/x64/", ignoreCase = true)) {
                            val base = File(norm).name
                            if (base.equals("WinDivert.dll", true) || base.equals("WinDivert64.sys", true)) {
                                FileOutputStream(File(targetDir, base)).use { fos -> zis.copyTo(fos) }
                            }
                        }
                        zis.closeEntry()
                    }
                }
                runCatching { wdZip.delete() }
            }
        }

        val ready = SniSpoofingEngine.isNativeWinDivertBundleReady()
        if (ready) saveInstalledTag("sni-spoofing", tag)
        refreshInstalledStatuses()
        updateState("sni-spoofing") {
            it.copy(
                isDownloading = false,
                progressPercent = if (ready) 100 else 80,
                latestVersion = tag,
                upToDate = ready,
                statusNote = if (ready) "Up to Date ✓ ($tag)" else "Installed exe (WinDivert64 missing)"
            )
        }
        AppLogger.success("CoreUpdater", "SNI Spoofing ($tag) + WinDivert64 installation finished (ready=$ready)")
        return ready
    }

    suspend fun updateGeoDatabase(
        target: String = "all",
        source: GeoDataSource = _geoDb.value.source,
        activeSocksPort: Int = 0
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val normTarget = target.lowercase().ifBlank { "all" }
        selectGeoDataSource(source)
        _geoDb.value = _geoDb.value.copy(
            isUpdating = true,
            updatingTarget = normTarget,
            progressPercent = 5,
            statusNote = "Checking $normTarget (${source.labelEn})..."
        )
        updateState("geodata") { it.copy(isDownloading = true, progressPercent = 5, statusNote = "Updating GeoDatabase ($normTarget)...") }

        try {
            var skippedCount = 0
            val ok = when (normTarget) {
                "geoip" -> {
                    val (resOk, skipped) = updateSingleGeoDatFile("geoip.dat", source.geoIpUrls, activeSocksPort, 10, 90)
                    if (skipped) skippedCount++
                    if (resOk) _geoDb.value = _geoDb.value.copy(geoIpUpToDate = true)
                    resOk
                }
                "geosite" -> {
                    val (resOk, skipped) = updateSingleGeoDatFile("geosite.dat", source.geoSiteUrls, activeSocksPort, 10, 90)
                    if (skipped) skippedCount++
                    if (resOk) _geoDb.value = _geoDb.value.copy(geoSiteUpToDate = true)
                    resOk
                }
                "geosrs" -> {
                    val (resOk, skipped) = updateSingBoxGeoRuleSets(activeSocksPort, 10, 90)
                    if (skipped) skippedCount++
                    if (resOk) _geoDb.value = _geoDb.value.copy(srsUpToDate = true)
                    resOk
                }
                else -> {
                    val (ipOk, ipSkip) = updateSingleGeoDatFile("geoip.dat", source.geoIpUrls, activeSocksPort, 5, 38)
                    val (siteOk, siteSkip) = updateSingleGeoDatFile("geosite.dat", source.geoSiteUrls, activeSocksPort, 40, 74)
                    val (srsOk, srsSkip) = updateSingBoxGeoRuleSets(activeSocksPort, 76, 98)
                    if (ipSkip && siteSkip && srsSkip) skippedCount = 3
                    _geoDb.value = _geoDb.value.copy(
                        geoIpUpToDate = ipOk,
                        geoSiteUpToDate = siteOk,
                        srsUpToDate = srsOk
                    )
                    ipOk && siteOk && srsOk
                }
            }
            refreshInstalledStatuses()
            val allAlreadyUpToDate = ok && ((normTarget == "all" && skippedCount == 3) || (normTarget != "all" && skippedCount > 0))
            val msg = when {
                allAlreadyUpToDate -> "Geo Database ($normTarget) is already Up to Date ✓"
                ok -> "Geo Database ($normTarget) updated & synced ✓"
                else -> "Geo Database ($normTarget) failed — retry with VPN connected"
            }
            _geoDb.value = _geoDb.value.copy(
                isUpdating = false,
                updatingTarget = "",
                progressPercent = if (ok) 100 else 0,
                statusNote = msg
            )
            updateState("geodata") {
                it.copy(
                    isDownloading = false,
                    progressPercent = if (ok) 100 else 0,
                    upToDate = ok,
                    statusNote = if (allAlreadyUpToDate) "Up to Date ✓" else if (ok) "GeoDB ($normTarget) updated" else "GeoData update failed"
                )
            }
            if (ok) AppLogger.success("GeoDB", msg) else AppLogger.warn("GeoDB", msg)
            ok to msg
        } catch (e: Throwable) {
            val err = "GeoDB error: ${e.message}"
            _geoDb.value = _geoDb.value.copy(isUpdating = false, updatingTarget = "", progressPercent = 0, statusNote = err)
            updateState("geodata") { it.copy(isDownloading = false, progressPercent = 0, statusNote = err) }
            AppLogger.error("GeoDB", err)
            false to err
        }
    }

    private fun updateGeoDataFiles(activeSocksPort: Int): Boolean {
        val source = _geoDb.value.source
        _geoDb.value = _geoDb.value.copy(isUpdating = true, progressPercent = 5, statusNote = "Checking GeoIP + GeoSite + SRS...")
        val (ipOk, ipSkip) = updateSingleGeoDatFile("geoip.dat", source.geoIpUrls, activeSocksPort, 5, 38)
        val (siteOk, siteSkip) = updateSingleGeoDatFile("geosite.dat", source.geoSiteUrls, activeSocksPort, 40, 74)
        val (srsOk, srsSkip) = updateSingBoxGeoRuleSets(activeSocksPort, 76, 98)
        refreshInstalledStatuses()
        val ok = ipOk && siteOk
        val allSkipped = ipSkip && siteSkip && srsSkip
        val note = when {
            ok && allSkipped -> "Up to Date ✓"
            ipOk && siteOk && srsOk -> "GeoIP, GeoSite & Sing-box SRS updated"
            ipOk && siteOk -> "GeoIP & GeoSite updated (SRS partial)"
            else -> "Failed updating GeoData"
        }
        _geoDb.value = _geoDb.value.copy(
            isUpdating = false,
            progressPercent = if (ok) 100 else 0,
            geoIpUpToDate = ipOk,
            geoSiteUpToDate = siteOk,
            srsUpToDate = srsOk,
            statusNote = note
        )
        updateState("geodata") { it.copy(isDownloading = false, progressPercent = if (ok) 100 else 0, upToDate = ok, statusNote = note) }
        if (ok) AppLogger.success("CoreUpdater", note)
        return ok
    }

    private fun updateSingleGeoDatFile(
        fileName: String,
        mirrorUrls: List<String>,
        activeSocksPort: Int,
        pctStart: Int,
        pctEnd: Int
    ): Pair<Boolean, Boolean> {
        val dest = File(AppPaths.assetsDir, fileName)
        val sigPrefKey = "geodb_sig_${_geoDb.value.source.id}_$fileName"
        // Fast HEAD check: skip downloading 10-20MB if remote file size/ETag matches local!
        if (dest.isFile && dest.length() > 150_000L && mirrorUrls.isNotEmpty()) {
            val probe = probeRemoteFileSignature(mirrorUrls.first(), activeSocksPort)
            if (probe != null) {
                val (remoteLen, remoteTag) = probe
                val savedSig = DesktopPrefs.getString(sigPrefKey, "")
                val lenMatches = remoteLen > 0L && remoteLen == dest.length()
                val tagMatches = remoteTag.length > 2 && savedSig == remoteTag
                if (lenMatches || tagMatches) {
                    for (dir in listOf(AppPaths.xrayDir, AppPaths.v2flyDir)) {
                        val c = File(dir, fileName)
                        if (!c.isFile || c.length() != dest.length()) runCatching { dest.copyTo(c, overwrite = true) }
                    }
                    if (remoteTag.length > 2) DesktopPrefs.putString(sigPrefKey, remoteTag)
                    AppLogger.info("GeoDB", "$fileName is already Up to Date (${"%.2f".format(dest.length() / (1024.0 * 1024.0))} MB) — skipped download")
                    return true to true
                }
            }
        }

        val tmp = File(AppPaths.assetsDir, "$fileName.tmp")
        for ((idx, url) in mirrorUrls.withIndex()) {
            runCatching { tmp.delete() }
            val mirrorLabel = if (idx == 0) fileName else "$fileName (mirror ${idx + 1})"
            val ok = downloadBinaryFile(url, tmp, activeSocksPort) { pct ->
                val mapped = (pctStart + ((pctEnd - pctStart) * pct) / 100).coerceIn(pctStart, pctEnd)
                _geoDb.value = _geoDb.value.copy(progressPercent = mapped, statusNote = "Downloading $mirrorLabel ($pct%)...")
                updateState("geodata") { it.copy(progressPercent = mapped, statusNote = "Downloading $mirrorLabel...") }
            }
            if (ok && isValidBinaryGeoFile(tmp, minBytes = 150_000L)) {
                tmp.copyTo(dest, overwrite = true)
                runCatching { tmp.delete() }
                for (dir in listOf(AppPaths.xrayDir, AppPaths.v2flyDir)) {
                    runCatching { dest.copyTo(File(dir, fileName), overwrite = true) }
                }
                probeRemoteFileSignature(url, activeSocksPort)?.second?.takeIf { it.length > 2 }?.let {
                    DesktopPrefs.putString(sigPrefKey, it)
                }
                AppLogger.info("GeoDB", "Updated $fileName (${"%.2f".format(dest.length() / (1024.0 * 1024.0))} MB) from $url")
                return true to false
            }
            runCatching { tmp.delete() }
        }
        return false to false
    }

    private fun updateSingBoxGeoRuleSets(
        activeSocksPort: Int,
        pctStart: Int,
        pctEnd: Int
    ): Pair<Boolean, Boolean> {
        val srsTargets = listOf(
            AppPaths.singBoxGeoIpIrSrs to listOf(
                "https://raw.githubusercontent.com/chocolate4u/Iran-sing-box-rules/rule-set/geoip-ir.srs",
                "https://raw.githubusercontent.com/SagerNet/sing-geoip/rule-set/geoip-ir.srs"
            ),
            AppPaths.singBoxGeoSiteIrSrs to listOf(
                "https://raw.githubusercontent.com/chocolate4u/Iran-sing-box-rules/rule-set/geosite-ir.srs",
                "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-category-ir.srs"
            ),
            AppPaths.singBoxGeoSiteAdsSrs to listOf(
                "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-category-ads-all.srs",
                "https://raw.githubusercontent.com/chocolate4u/Iran-sing-box-rules/rule-set/geosite-ads.srs"
            )
        )
        var succeeded = 0
        var skipped = 0
        srsTargets.forEachIndexed { idx, (destFile, mirrors) ->
            val segStart = pctStart + ((pctEnd - pctStart) * idx) / srsTargets.size
            val segEnd = pctStart + ((pctEnd - pctStart) * (idx + 1)) / srsTargets.size
            val sigKey = "geodb_srs_sig_${destFile.name}"
            if (destFile.isFile && destFile.length() > 256L) {
                val probe = probeRemoteFileSignature(mirrors.first(), activeSocksPort)
                if (probe != null && (probe.first == destFile.length() || (probe.second.length > 2 && DesktopPrefs.getString(sigKey, "") == probe.second))) {
                    succeeded++
                    skipped++
                    return@forEachIndexed
                }
            }
            val tmp = File(AppPaths.assetsDir, "${destFile.name}.tmp")
            var fileOk = false
            for (url in mirrors) {
                runCatching { tmp.delete() }
                val ok = downloadBinaryFile(url, tmp, activeSocksPort, minBytes = 256L) { pct ->
                    val mapped = (segStart + ((segEnd - segStart) * pct) / 100).coerceIn(segStart, segEnd)
                    _geoDb.value = _geoDb.value.copy(progressPercent = mapped, statusNote = "Downloading ${destFile.name}...")
                    updateState("geodata") { it.copy(progressPercent = mapped, statusNote = "Downloading ${destFile.name}...") }
                }
                if (ok && isValidBinaryGeoFile(tmp, minBytes = 256L)) {
                    tmp.copyTo(destFile, overwrite = true)
                    runCatching { tmp.delete() }
                    probeRemoteFileSignature(url, activeSocksPort)?.second?.takeIf { it.length > 2 }?.let {
                        DesktopPrefs.putString(sigKey, it)
                    }
                    fileOk = true
                    break
                }
                runCatching { tmp.delete() }
            }
            if (fileOk) succeeded++
        }
        return (succeeded == srsTargets.size) to (skipped == srsTargets.size)
    }

    private fun isValidBinaryGeoFile(file: File, minBytes: Long): Boolean {
        if (!file.isFile || file.length() < minBytes) return false
        return try {
            val head = ByteArray(64)
            val n = file.inputStream().use { it.read(head) }
            if (n <= 0) return false
            val prefix = String(head, 0, n, Charsets.UTF_8).trimStart().lowercase()
            !prefix.startsWith("<!doctype") && !prefix.startsWith("<html") && !prefix.startsWith("{\"error")
        } catch (_: Throwable) {
            false
        }
    }

    private fun installOpenVpnCore(activeSocksPort: Int): Boolean {
        updateState("openvpn") { it.copy(isDownloading = true, progressPercent = 8, statusNote = "Finding latest OpenVPN 2.6 x64 release...") }
        val indexMirrors = listOf(
            "https://swupdate.openvpn.org/community/releases/",
            "https://build.openvpn.net/downloads/releases/"
        )
        val msiRegex = Regex("""OpenVPN-2\.6\.(\d+)-I(\d+)-amd64\.msi""")
        val candidateUrls = mutableListOf<Pair<String, String>>() // url -> verTag

        for (base in indexMirrors) {
            val html = DnsCleanResolver.fetchUrlSmart(base, activeSocksPort, 12_000).orEmpty()
            val matches = msiRegex.findAll(html).toList()
            if (matches.isNotEmpty()) {
                val sorted = matches.sortedWith(
                    compareByDescending<MatchResult> { it.groupValues[1].toIntOrNull() ?: 0 }
                        .thenByDescending { it.groupValues[2].toIntOrNull() ?: 0 }
                )
                sorted.take(2).forEach { m ->
                    val name = m.value
                    val tag = "2.6.${m.groupValues[1]}"
                    candidateUrls.add("$base$name" to tag)
                }
                break
            }
        }
        // Verified fallback mirrors in case directory listing HTML is unavailable
        listOf(
            "OpenVPN-2.6.14-I001-amd64.msi" to "2.6.14",
            "OpenVPN-2.6.13-I001-amd64.msi" to "2.6.13",
            "OpenVPN-2.6.12-I001-amd64.msi" to "2.6.12"
        ).forEach { (name, tag) ->
            indexMirrors.forEach { base ->
                val pair = "$base$name" to tag
                if (candidateUrls.none { it.first == pair.first }) candidateUrls.add(pair)
            }
        }

        val topVerTag = candidateUrls.firstOrNull()?.second ?: "2.6.14"
        if (findOpenVpnExe() != null && isCoreAlreadyUpToDate("openvpn", topVerTag)) {
            markCoreUpToDate("openvpn", topVerTag)
            return true
        }

        // Stop active OpenVPN process cleanly before replacing binaries so openvpn.exe isn't file-locked
        if (OpenVpnEngine.isRunning) {
            runCatching { OpenVpnEngine.stop() }
        }

        val tmpMsi = File(AppPaths.openVpnDir, "openvpn_setup.msi")
        val stageDir = File(AppPaths.openVpnDir, "_msi_extract")
        runCatching { stageDir.deleteRecursively() }
        stageDir.mkdirs()

        var downloaded = false
        var chosenVer = topVerTag
        for ((msiUrl, verTag) in candidateUrls) {
            val msiFileName = msiUrl.substringAfterLast("/")
            updateState("openvpn") { it.copy(progressPercent = 15, statusNote = "Downloading OpenVPN $verTag ($msiFileName)...") }
            runCatching { tmpMsi.delete() }
            val ok = downloadBinaryFile(msiUrl, tmpMsi, activeSocksPort, minBytes = 500_000L) { pct ->
                updateState("openvpn") { it.copy(progressPercent = 15 + (pct * 65 / 100)) }
            }
            if (ok && tmpMsi.isFile && tmpMsi.length() >= 500_000L) {
                downloaded = true
                chosenVer = verTag
                break
            }
        }
        if (!downloaded) {
            runCatching { tmpMsi.delete() }
            runCatching { stageDir.deleteRecursively() }
            updateState("openvpn") { it.copy(isDownloading = false, statusNote = "Download failed (enable VPN or retry)") }
            return false
        }

        updateState("openvpn") { it.copy(progressPercent = 84, statusNote = "Extracting openvpn.exe & Wintun DLLs...") }
        try {
            val pb = ProcessBuilder(
                "msiexec", "/a", tmpMsi.absolutePath, "/qn",
                "TARGETDIR=${stageDir.absolutePath}"
            )
            pb.redirectErrorStream(true)
            val proc = pb.start()
            proc.inputStream.bufferedReader().readText()
            proc.waitFor(60, TimeUnit.SECONDS)

            val extractedExe = stageDir.walkTopDown().firstOrNull { it.isFile && it.name.equals("openvpn.exe", true) }
            if (extractedExe == null) {
                updateState("openvpn") { it.copy(isDownloading = false, statusNote = "Could not extract openvpn.exe from MSI") }
                return false
            }
            val binDir = extractedExe.parentFile
            binDir?.listFiles()?.forEach { f ->
                if (f.isFile && (f.extension.equals("exe", true) || f.extension.equals("dll", true))) {
                    f.copyTo(File(AppPaths.openVpnDir, f.name), overwrite = true)
                }
            }
            stageDir.walkTopDown()
                .filter { it.isFile && it.name.equals("wintun.dll", true) }
                .firstOrNull()
                ?.copyTo(File(AppPaths.openVpnDir, "wintun.dll"), overwrite = true)

            runCatching { tmpMsi.delete() }
            runCatching { stageDir.deleteRecursively() }
            saveInstalledTag("openvpn", chosenVer)
            refreshInstalledStatuses()
            updateState("openvpn") {
                it.copy(
                    isDownloading = false,
                    progressPercent = 100,
                    latestVersion = chosenVer,
                    upToDate = true,
                    statusNote = "Up to Date ✓ (v$chosenVer)"
                )
            }
            AppLogger.success("CoreUpdater", "OpenVPN $chosenVer + Wintun installed cleanly to ${AppPaths.openVpnDir.absolutePath}")
            return true
        } catch (e: Throwable) {
            runCatching { tmpMsi.delete() }
            runCatching { stageDir.deleteRecursively() }
            updateState("openvpn") { it.copy(isDownloading = false, statusNote = "Extract error: ${e.message}") }
            return false
        }
    }

    private fun downloadBinaryFile(
        url: String,
        dest: File,
        activeSocksPort: Int,
        minBytes: Long = 10_000L,
        onProgress: (Int) -> Unit
    ): Boolean {
        val proxies = buildList {
            if (activeSocksPort in 1024..65535) {
                add(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", activeSocksPort)))
            }
            add(Proxy.NO_PROXY)
        }
        for (proxy in proxies) {
            try {
                val client = OkHttpClient.Builder()
                    .proxy(proxy)
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "KeepConnectPro-Windows/1.2")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body ?: return@use
                    val total = body.contentLength()
                    dest.parentFile?.mkdirs()
                    body.byteStream().use { input ->
                        FileOutputStream(dest).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var downloaded = 0L
                            var lastPct = -1
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                output.write(buf, 0, r)
                                downloaded += r
                                if (total > 0) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }
                    if (dest.isFile && dest.length() >= minBytes) return true
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun extractZipSafely(zipFile: File, targetDir: File, flattenExeName: String?, preserveSubdirs: Boolean = false) {
        val canonicalTargetPrefix = targetDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
        var totalExtractedBytes = 0L
        val maxExtractBytes = 512L * 1024L * 1024L
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val normRel = entry.name.replace('\\', '/').trimStart('/')
                    if (normRel.split('/').any { it == ".." }) {
                        zis.closeEntry()
                        continue
                    }
                    val baseName = File(normRel).name
                    val outFile = when {
                        flattenExeName != null && baseName.equals(flattenExeName, ignoreCase = true) ->
                            File(targetDir, flattenExeName)
                        preserveSubdirs -> File(targetDir, normRel)
                        else -> File(targetDir, baseName)
                    }
                    if (outFile.canonicalPath.startsWith(canonicalTargetPrefix)) {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                totalExtractedBytes += n
                                if (totalExtractedBytes > maxExtractBytes) {
                                    throw SecurityException("Core ZIP exceeded maximum safe size (512 MB)")
                                }
                                fos.write(buf, 0, n)
                            }
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun updateState(key: String, transform: (CoreBinaryStatus) -> CoreBinaryStatus) {
        val current = _cores.value.toMutableMap()
        val item = current[key] ?: return
        current[key] = transform(item)
        _cores.value = current
    }
}
