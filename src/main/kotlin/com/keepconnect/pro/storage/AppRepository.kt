package com.keepconnect.pro.storage

import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.CoreEngineChoice
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.model.SubscriptionSource
import com.keepconnect.pro.model.ThemeMode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.platform.WindowsSystemIntegration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

object AppRepository {
    private val fileLock = Any()

    private val _settings = MutableStateFlow(loadSettingsFromPrefs())
    val settings: StateFlow<AppSettingsState> = _settings.asStateFlow()

    private val _servers = MutableStateFlow<List<ServerNode>>(emptyList())
    val servers: StateFlow<List<ServerNode>> = _servers.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<SubscriptionSource>>(emptyList())
    val subscriptions: StateFlow<List<SubscriptionSource>> = _subscriptions.asStateFlow()

    private val _selectedServerId = MutableStateFlow(DesktopPrefs.getString("selected_server_id", ""))
    val selectedServerId: StateFlow<String> = _selectedServerId.asStateFlow()

    init {
        val loadedServers = loadServersFromDisk()
        if (loadedServers.isEmpty() && !DesktopPrefs.getBoolean("initial_seed_v1_done", false)) {
            val seeded = buildStarterNodes()
            _servers.value = seeded
            saveServersToDisk(seeded)
            _selectedServerId.value = seeded.first().id
            DesktopPrefs.putString("selected_server_id", seeded.first().id)
            DesktopPrefs.putBoolean("initial_seed_v1_done", true)
        } else {
            // Migrate away any legacy Opera VPN built-in entries cleanly
            val cleaned = loadedServers.filterNot { it.protocol.equals("OPERAVPN", ignoreCase = true) }
            if (cleaned.size != loadedServers.size) {
                saveServersToDisk(cleaned)
            }
            _servers.value = cleaned
            if ((_selectedServerId.value.isBlank() || cleaned.none { it.id == _selectedServerId.value }) && cleaned.isNotEmpty()) {
                _selectedServerId.value = cleaned.first().id
            }
        }
        _subscriptions.value = loadSubscriptionsFromDisk()
    }

    private fun buildStarterNodes(): List<ServerNode> = listOf(
        ServerNode(
            id = UUID.randomUUID().toString(),
            name = "Psiphon Free VPN • Germany (Built-in)",
            address = "auto",
            port = 0,
            protocol = "PSIPHON",
            rawConfig = "psiphon-only://auto@auto:0?country=DE&psiphon=psiphon-only#Psiphon%20Free%20VPN%20%E2%80%A2%20Germany",
            groupName = "Built-in Free",
            countryCode = "DE",
            isFavorite = true,
            isVipLocked = true
        ),
        ServerNode(
            id = UUID.randomUUID().toString(),
            name = "Psiphon Free VPN • Netherlands (Built-in)",
            address = "auto",
            port = 0,
            protocol = "PSIPHON",
            rawConfig = "psiphon-only://auto@auto:0?country=NL&psiphon=psiphon-only#Psiphon%20Free%20VPN%20%E2%80%A2%20Netherlands",
            groupName = "Built-in Free",
            countryCode = "NL",
            isVipLocked = true
        ),
        ServerNode(
            id = UUID.randomUUID().toString(),
            name = "Serverless Anti-DPI • TLS Fragment (Zero-Server)",
            address = "162.159.135.42",
            port = 443,
            protocol = "SERVERLESS",
            rawConfig = "serverless://anti-dpi@162.159.135.42:443?mode=tlshello&length=10-20&interval=10-20#Serverless%20Anti-DPI",
            groupName = "Built-in Free",
            countryCode = "DE",
            isFavorite = true,
            isVipLocked = true
        )
    )

    fun updateSettings(transform: (AppSettingsState) -> AppSettingsState) {
        val next = transform(_settings.value)
        _settings.value = next
        saveSettingsToPrefs(next)
    }

    fun selectServer(serverId: String) {
        _selectedServerId.value = serverId
        DesktopPrefs.putString("selected_server_id", serverId)
    }

    fun getSelectedServer(): ServerNode? {
        val list = _servers.value
        val selId = _selectedServerId.value
        return list.firstOrNull { it.id == selId } ?: list.firstOrNull()
    }

    fun importConfigsFromText(
        rawText: String,
        groupName: String = "Imported",
        subscriptionId: String = "",
        replaceSubscriptionGroup: Boolean = false
    ): Int {
        val extracted = ConfigParser.extractAllConfigsFromText(rawText)
        if (extracted.isEmpty()) return 0

        val newNodes = extracted.mapNotNull { raw ->
            val parsed = ConfigParser.parse(raw) ?: return@mapNotNull null
            val cc = GeoAndQrUtils.inferCountryCode(parsed.name, parsed.server)
            ServerNode(
                id = UUID.randomUUID().toString(),
                name = parsed.name.ifBlank { "${parsed.protocol.uppercase()} • ${parsed.server}" },
                address = parsed.server,
                port = parsed.port,
                protocol = parsed.protocol.uppercase(),
                rawConfig = raw,
                groupName = groupName,
                subscriptionId = subscriptionId,
                countryCode = cc
            )
        }
        if (newNodes.isEmpty()) return 0

        synchronized(fileLock) {
            val base = if (replaceSubscriptionGroup && subscriptionId.isNotBlank()) {
                _servers.value.filterNot { it.subscriptionId == subscriptionId }
            } else {
                _servers.value
            }
            val existingSigs = base.map { "${it.protocol}:${it.address}:${it.port}:${it.name}" }.toHashSet()
            val filtered = newNodes.filter { node ->
                val sig = "${node.protocol}:${node.address}:${node.port}:${node.name}"
                existingSigs.add(sig)
            }
            val merged = base + filtered
            _servers.value = merged
            saveServersToDisk(merged)
            if (_selectedServerId.value.isBlank() && merged.isNotEmpty()) {
                selectServer(merged.first().id)
            }
            return filtered.size
        }
    }

    fun addOrUpdateServer(node: ServerNode) {
        synchronized(fileLock) {
            val list = _servers.value.toMutableList()
            val idx = list.indexOfFirst { it.id == node.id }
            if (idx >= 0) list[idx] = node else list.add(0, node)
            _servers.value = list
            saveServersToDisk(list)
            if (_selectedServerId.value.isBlank()) selectServer(node.id)
        }
    }

    fun deleteServer(id: String) {
        synchronized(fileLock) {
            val updated = _servers.value.filterNot { it.id == id }
            _servers.value = updated
            saveServersToDisk(updated)
            if (_selectedServerId.value == id) {
                selectServer(updated.firstOrNull()?.id.orEmpty())
            }
        }
    }

    fun deleteDeadServers(): Int {
        synchronized(fileLock) {
            val before = _servers.value
            val alive = before.filterNot { it.pingMs == -2 }
            val removed = before.size - alive.size
            if (removed > 0) {
                _servers.value = alive
                saveServersToDisk(alive)
            }
            return removed
        }
    }

    fun deduplicateServers(): Int {
        synchronized(fileLock) {
            val seen = HashSet<String>()
            val before = _servers.value
            val unique = before.filter { node ->
                seen.add("${node.protocol.lowercase()}|${node.address.lowercase()}|${node.port}|${node.rawConfig.substringBefore("#")}")
            }
            val removed = before.size - unique.size
            if (removed > 0) {
                _servers.value = unique
                saveServersToDisk(unique)
            }
            return removed
        }
    }

    fun sortServersByPing() {
        synchronized(fileLock) {
            val sorted = _servers.value.sortedWith(
                compareByDescending<ServerNode> { it.isFavorite }
                    .thenBy { if (it.pingMs > 0) it.pingMs else Int.MAX_VALUE }
            )
            _servers.value = sorted
            saveServersToDisk(sorted)
        }
    }

    fun sortServersByName() {
        synchronized(fileLock) {
            val sorted = _servers.value.sortedWith(
                compareByDescending<ServerNode> { it.isFavorite }
                    .thenBy { it.name.lowercase() }
            )
            _servers.value = sorted
            saveServersToDisk(sorted)
        }
    }

    fun sortServersByProtocol() {
        synchronized(fileLock) {
            val sorted = _servers.value.sortedWith(
                compareByDescending<ServerNode> { it.isFavorite }
                    .thenBy { it.protocol.uppercase() }
                    .thenBy { if (it.pingMs > 0) it.pingMs else Int.MAX_VALUE }
            )
            _servers.value = sorted
            saveServersToDisk(sorted)
        }
    }

    fun toggleFavorite(id: String) {
        synchronized(fileLock) {
            val updated = _servers.value.map {
                if (it.id == id) it.copy(isFavorite = !it.isFavorite) else it
            }
            _servers.value = updated
            saveServersToDisk(updated)
        }
    }

    fun updateServerPing(id: String, pingMs: Int) {
        synchronized(fileLock) {
            val updated = _servers.value.map {
                if (it.id == id) it.copy(pingMs = pingMs) else it
            }
            _servers.value = updated
            saveServersToDisk(updated)
        }
    }

    fun applyCleanIpToServer(serverId: String, cleanIp: String): Boolean {
        val current = _servers.value.firstOrNull { it.id == serverId } ?: return false
        val parsed = ConfigParser.parse(current.rawConfig) ?: return false
        if (parsed.sni.isBlank() && !parsed.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
            parsed.sni = parsed.server
        }
        if (parsed.host.isBlank() && parsed.networkType in listOf("ws", "httpupgrade", "xhttp") &&
            !parsed.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))
        ) {
            parsed.host = parsed.server
        }
        parsed.server = cleanIp.trim()
        val updatedUri = parsed.toUriString()
        addOrUpdateServer(
            current.copy(
                address = cleanIp.trim(),
                rawConfig = updatedUri,
                name = if (current.name.contains("[CleanIP]")) current.name else "${current.name} [CleanIP]"
            )
        )
        return true
    }

    fun addOrUpdateSubscription(sub: SubscriptionSource) {
        synchronized(fileLock) {
            val list = _subscriptions.value.toMutableList()
            val idx = list.indexOfFirst { it.id == sub.id }
            if (idx >= 0) list[idx] = sub else list.add(sub)
            _subscriptions.value = list
            saveSubscriptionsToDisk(list)
        }
    }

    fun deleteSubscription(id: String) {
        synchronized(fileLock) {
            val subs = _subscriptions.value.filterNot { it.id == id }
            _subscriptions.value = subs
            saveSubscriptionsToDisk(subs)
            val nodes = _servers.value.filterNot { it.subscriptionId == id }
            _servers.value = nodes
            saveServersToDisk(nodes)
        }
    }

    /**
     * Atomically applies restored servers, subscriptions and settings from BackupRestoreManager.
     */
    fun applyRestoredState(
        restoredServers: List<ServerNode>,
        restoredSubscriptions: List<SubscriptionSource>,
        restoredSettings: AppSettingsState?,
        selectedServerIdOverride: String?,
        replaceExisting: Boolean
    ): Pair<Int, Int> {
        synchronized(fileLock) {
            val finalServers = if (replaceExisting) {
                val protectedKept = _servers.value.filter { it.isExportProtected }
                val seen = protectedKept.map { "${it.protocol}:${it.address}:${it.port}:${it.name}" }.toHashSet()
                protectedKept + restoredServers.filter { !it.isExportProtected && seen.add("${it.protocol}:${it.address}:${it.port}:${it.name}") }
            } else {
                val existing = _servers.value
                val seen = existing.map { "${it.protocol}:${it.address}:${it.port}:${it.name}" }.toHashSet()
                existing + restoredServers.filter { !it.isExportProtected && seen.add("${it.protocol}:${it.address}:${it.port}:${it.name}") }
            }

            val finalSubs = if (replaceExisting) {
                restoredSubscriptions
            } else {
                val existing = _subscriptions.value
                val seenUrls = existing.map { it.url.trim().lowercase() }.toHashSet()
                existing + restoredSubscriptions.filter { seenUrls.add(it.url.trim().lowercase()) }
            }

            _servers.value = finalServers
            saveServersToDisk(finalServers)

            _subscriptions.value = finalSubs
            saveSubscriptionsToDisk(finalSubs)

            if (restoredSettings != null) {
                _settings.value = restoredSettings
                saveSettingsToPrefs(restoredSettings)
            }

            val targetSel = selectedServerIdOverride?.takeIf { id -> finalServers.any { it.id == id } }
                ?: finalServers.firstOrNull()?.id.orEmpty()
            if (targetSel.isNotBlank()) {
                selectServer(targetSel)
            }

            return restoredServers.size to restoredSubscriptions.size
        }
    }

    private fun loadSettingsFromPrefs(): AppSettingsState {
        return AppSettingsState(
            themeMode = ThemeMode.fromKey(DesktopPrefs.getString("theme_mode", ThemeMode.AURORA_3D.key)),
            language = AppLanguage.fromKey(DesktopPrefs.getString("language", AppLanguage.FA.key)),
            connectionMode = ConnectionMode.fromKey(DesktopPrefs.getString("connection_mode", ConnectionMode.SYSTEM_PROXY.key)),
            coreEngineChoice = CoreEngineChoice.fromKey(DesktopPrefs.getString("core_engine_choice", CoreEngineChoice.AUTO.key)),
            localSocksPort = DesktopPrefs.getInt("local_socks_port", 10808).coerceIn(1024, 65535),
            localHttpPort = DesktopPrefs.getInt("local_http_port", 10809).coerceIn(1024, 65535),
            lanSharePort = DesktopPrefs.getInt("lan_share_port", 10890).coerceIn(1024, 65535),
            lanShareEnabled = DesktopPrefs.getBoolean("lan_share_enabled", false),
            bypassIran = DesktopPrefs.getBoolean("bypass_iran", true),
            blockQuicUdp443 = DesktopPrefs.getBoolean("block_quic_udp_443", true),
            blockAds = DesktopPrefs.getBoolean("block_ads", false),
            enableIpv6 = DesktopPrefs.getBoolean("enable_ipv6", false),
            preferIpv6 = DesktopPrefs.getBoolean("prefer_ipv6", false),
            enableLocalDns = DesktopPrefs.getBoolean("enable_local_dns", true),
            enableFakeDns = DesktopPrefs.getBoolean("enable_fake_dns", false),
            enableDohShield = DesktopPrefs.getBoolean("enable_doh_shield", true),
            killSwitchEnabled = DesktopPrefs.getBoolean("kill_switch_enabled", false),
            remoteDns = DesktopPrefs.getString("remote_dns", "https://1.1.1.1/dns-query"),
            domesticDns = DesktopPrefs.getString("domestic_dns", "178.22.122.100"),
            enableSniffing = DesktopPrefs.getBoolean("enable_sniffing", true),
            enableFragment = DesktopPrefs.getBoolean("enable_fragment", false),
            fragmentPackets = DesktopPrefs.getString("fragment_packets", "tlshello"),
            fragmentLength = DesktopPrefs.getString("fragment_length", "10-20"),
            fragmentInterval = DesktopPrefs.getString("fragment_interval", "10-20"),
            enableMux = DesktopPrefs.getBoolean("enable_mux", false),
            muxConcurrency = DesktopPrefs.getInt("mux_concurrency", 8).coerceIn(1, 64),
            muxQuicPolicy = DesktopPrefs.getString("mux_quic_policy", "reject"),
            mtuSize = DesktopPrefs.getInt("mtu_size", 1420).coerceIn(1280, 1500),
            autoFailover = DesktopPrefs.getBoolean("auto_failover", true),
            minimizeToTray = DesktopPrefs.getBoolean("minimize_to_tray", true),
            startWithWindows = WindowsSystemIntegration.isLaunchAtStartupEnabled(),
            flushDnsOnDisconnect = DesktopPrefs.getBoolean("flush_dns_on_disconnect", true),
            customDirectRules = DesktopPrefs.getString("custom_direct_rules", ""),
            customProxyRules = DesktopPrefs.getString("custom_proxy_rules", ""),
            customBlockRules = DesktopPrefs.getString("custom_block_rules", ""),
            customSubscriptionUserAgent = DesktopPrefs.getString("custom_sub_ua", "KeepConnectPro/1.1.4")
                .let { if (it.contains("v2rayn", ignoreCase = true)) "KeepConnectPro/1.1.4" else it },
            autoUpdateSubsOnStart = DesktopPrefs.getBoolean("auto_update_subs_on_start", false),
            autoCleanOldLogsDays = DesktopPrefs.getInt("auto_clean_old_logs_days", 7).coerceIn(1, 90)
        )
    }

    private fun saveSettingsToPrefs(s: AppSettingsState) {
        DesktopPrefs.putString("theme_mode", s.themeMode.key)
        DesktopPrefs.putString("language", s.language.key)
        DesktopPrefs.putString("connection_mode", s.connectionMode.key)
        DesktopPrefs.putString("core_engine_choice", s.coreEngineChoice.key)
        DesktopPrefs.putInt("local_socks_port", s.localSocksPort)
        DesktopPrefs.putInt("local_http_port", s.localHttpPort)
        DesktopPrefs.putInt("lan_share_port", s.lanSharePort)
        DesktopPrefs.putBoolean("lan_share_enabled", s.lanShareEnabled)
        DesktopPrefs.putBoolean("bypass_iran", s.bypassIran)
        DesktopPrefs.putBoolean("block_quic_udp_443", s.blockQuicUdp443)
        DesktopPrefs.putBoolean("block_ads", s.blockAds)
        DesktopPrefs.putBoolean("enable_ipv6", s.enableIpv6)
        DesktopPrefs.putBoolean("prefer_ipv6", s.preferIpv6)
        DesktopPrefs.putBoolean("enable_local_dns", s.enableLocalDns)
        DesktopPrefs.putBoolean("enable_fake_dns", s.enableFakeDns)
        DesktopPrefs.putBoolean("enable_doh_shield", s.enableDohShield)
        DesktopPrefs.putBoolean("kill_switch_enabled", s.killSwitchEnabled)
        DesktopPrefs.putString("remote_dns", s.remoteDns)
        DesktopPrefs.putString("domestic_dns", s.domesticDns)
        DesktopPrefs.putBoolean("enable_sniffing", s.enableSniffing)
        DesktopPrefs.putBoolean("enable_fragment", s.enableFragment)
        DesktopPrefs.putString("fragment_packets", s.fragmentPackets)
        DesktopPrefs.putString("fragment_length", s.fragmentLength)
        DesktopPrefs.putString("fragment_interval", s.fragmentInterval)
        DesktopPrefs.putBoolean("enable_mux", s.enableMux)
        DesktopPrefs.putInt("mux_concurrency", s.muxConcurrency)
        DesktopPrefs.putString("mux_quic_policy", s.muxQuicPolicy)
        DesktopPrefs.putInt("mtu_size", s.mtuSize)
        DesktopPrefs.putBoolean("auto_failover", s.autoFailover)
        DesktopPrefs.putBoolean("minimize_to_tray", s.minimizeToTray)
        DesktopPrefs.putBoolean("flush_dns_on_disconnect", s.flushDnsOnDisconnect)
        DesktopPrefs.putString("custom_direct_rules", s.customDirectRules)
        DesktopPrefs.putString("custom_proxy_rules", s.customProxyRules)
        DesktopPrefs.putString("custom_block_rules", s.customBlockRules)
        DesktopPrefs.putString("custom_sub_ua", s.customSubscriptionUserAgent)
        DesktopPrefs.putBoolean("auto_update_subs_on_start", s.autoUpdateSubsOnStart)
        DesktopPrefs.putInt("auto_clean_old_logs_days", s.autoCleanOldLogsDays)
    }

    private fun loadServersFromDisk(): List<ServerNode> {
        val f = AppPaths.serversFile
        if (!f.isFile || f.length() == 0L) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ServerNode(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            name = o.optString("name", "Server"),
                            address = o.optString("address", ""),
                            port = o.optInt("port", 443),
                            protocol = o.optString("protocol", "VLESS"),
                            rawConfig = o.optString("rawConfig", ""),
                            groupName = o.optString("groupName", "Default"),
                            subscriptionId = o.optString("subscriptionId", ""),
                            countryCode = o.optString("countryCode", ""),
                            pingMs = o.optInt("pingMs", -1),
                            lastSpeedMbps = o.optDouble("lastSpeedMbps", 0.0),
                            totalBytesUsed = o.optLong("totalBytesUsed", 0L),
                            isFavorite = o.optBoolean("isFavorite", false),
                            isVipLocked = o.optBoolean("isVipLocked", false)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveServersToDisk(list: List<ServerNode>) {
        try {
            val arr = JSONArray()
            list.forEach { n ->
                arr.put(JSONObject().apply {
                    put("id", n.id)
                    put("name", n.name)
                    put("address", n.address)
                    put("port", n.port)
                    put("protocol", n.protocol)
                    put("rawConfig", n.rawConfig)
                    put("groupName", n.groupName)
                    put("subscriptionId", n.subscriptionId)
                    put("countryCode", n.countryCode)
                    put("pingMs", n.pingMs)
                    put("lastSpeedMbps", n.lastSpeedMbps)
                    put("totalBytesUsed", n.totalBytesUsed)
                    put("isFavorite", n.isFavorite)
                    put("isVipLocked", n.isVipLocked)
                })
            }
            atomicWrite(AppPaths.serversFile, arr.toString(2))
        } catch (_: Throwable) {
        }
    }

    private fun loadSubscriptionsFromDisk(): List<SubscriptionSource> {
        val f = AppPaths.subscriptionsFile
        if (!f.isFile || f.length() == 0L) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        SubscriptionSource(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            title = o.optString("title", "Subscription"),
                            url = o.optString("url", ""),
                            enabled = o.optBoolean("enabled", true),
                            lastUpdatedMs = o.optLong("lastUpdatedMs", 0L),
                            nodeCount = o.optInt("nodeCount", 0),
                            userInfoSummary = o.optString("userInfoSummary", "")
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveSubscriptionsToDisk(list: List<SubscriptionSource>) {
        try {
            val arr = JSONArray()
            list.forEach { s ->
                arr.put(JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("url", s.url)
                    put("enabled", s.enabled)
                    put("lastUpdatedMs", s.lastUpdatedMs)
                    put("nodeCount", s.nodeCount)
                    put("userInfoSummary", s.userInfoSummary)
                })
            }
            atomicWrite(AppPaths.subscriptionsFile, arr.toString(2))
        } catch (_: Throwable) {
        }
    }

    private fun atomicWrite(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
