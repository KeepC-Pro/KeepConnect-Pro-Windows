package com.keepconnect.pro.model

import java.util.UUID

enum class ThemeMode(val key: String) {
    AURORA_3D("AURORA_3D"),
    DARK("DARK"),
    LIGHT("LIGHT");

    companion object {
        fun fromKey(raw: String): ThemeMode =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: AURORA_3D
    }
}

enum class AppLanguage(val key: String) {
    FA("FA"),
    EN("EN");

    companion object {
        fun fromKey(raw: String): AppLanguage =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: FA
    }
}

enum class ConnectionMode(val key: String) {
    SYSTEM_PROXY("SYSTEM_PROXY"),
    TUN_VPN("TUN_VPN"),
    PROXY_ONLY("PROXY_ONLY");

    companion object {
        fun fromKey(raw: String): ConnectionMode =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: SYSTEM_PROXY
    }
}

enum class CoreEngineChoice(val key: String) {
    AUTO("AUTO"),
    XRAY("XRAY"),
    SING_BOX("SING_BOX"),
    BUILT_IN("BUILT_IN");

    companion object {
        fun fromKey(raw: String): CoreEngineChoice =
            entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) } ?: AUTO
    }
}

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

enum class DesktopTab {
    DASHBOARD,
    SERVERS,
    FREE_HUB,
    AETHER_STUDIO,
    DNS_TUNNEL,
    OPENVPN,
    SNI_SPOOFING,
    GAME_BOOSTER,
    IDENTITY_CLOAK,
    SPEED_TEST,
    SCANNERS,
    SETTINGS,
    BACKUP_RESTORE,
    CORES,
    LOGS,
    ABOUT
}

data class ServerNode(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val address: String,
    val port: Int,
    val protocol: String,
    val rawConfig: String,
    val groupName: String = "Default",
    val subscriptionId: String = "",
    val countryCode: String = "",
    val pingMs: Int = -1,
    val lastSpeedMbps: Double = 0.0,
    val totalBytesUsed: Long = 0L,
    val isFavorite: Boolean = false,
    val isVipLocked: Boolean = false
) {
    /** True for free / 1-click / built-in KeepConnect configs that must never be copied, exported or shared. */
    val isExportProtected: Boolean
        get() = isVipLocked ||
            subscriptionId.startsWith("kpc_direct_", ignoreCase = true) ||
            subscriptionId.startsWith("cf_worker_", ignoreCase = true) ||
            groupName.equals("Built-in Free", ignoreCase = true) ||
            groupName.equals("FreeFinder", ignoreCase = true) ||
            groupName.equals("Free Finder", ignoreCase = true) ||
            groupName.startsWith("KeepConnect •", ignoreCase = true) ||
            groupName.startsWith("Cloud Fetch", ignoreCase = true)
}

data class SubscriptionSource(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val enabled: Boolean = true,
    val lastUpdatedMs: Long = 0L,
    val nodeCount: Int = 0,
    val userInfoSummary: String = ""
)

data class AppSettingsState(
    val themeMode: ThemeMode = ThemeMode.AURORA_3D,
    val language: AppLanguage = AppLanguage.FA,
    val connectionMode: ConnectionMode = ConnectionMode.SYSTEM_PROXY,
    val coreEngineChoice: CoreEngineChoice = CoreEngineChoice.AUTO,
    val localSocksPort: Int = 10808,
    val localHttpPort: Int = 10809,
    val lanSharePort: Int = 10890,
    val lanShareEnabled: Boolean = false,
    val bypassIran: Boolean = true,
    val blockQuicUdp443: Boolean = true,
    val blockAds: Boolean = false,
    val enableIpv6: Boolean = false,
    val preferIpv6: Boolean = false,
    val enableLocalDns: Boolean = true,
    val enableFakeDns: Boolean = false,
    val enableDohShield: Boolean = true,
    val killSwitchEnabled: Boolean = false,
    val remoteDns: String = "https://1.1.1.1/dns-query",
    val domesticDns: String = "178.22.122.100",
    val enableSniffing: Boolean = true,
    val enableFragment: Boolean = false,
    val fragmentPackets: String = "tlshello",
    val fragmentLength: String = "10-20",
    val fragmentInterval: String = "10-20",
    val enableMux: Boolean = false,
    val muxConcurrency: Int = 8,
    val muxQuicPolicy: String = "reject",
    val mtuSize: Int = 1420,
    val autoFailover: Boolean = true,
    val minimizeToTray: Boolean = true,
    val startWithWindows: Boolean = false,
    val flushDnsOnDisconnect: Boolean = true,
    val customDirectRules: String = "",
    val customProxyRules: String = "",
    val customBlockRules: String = "",
    val customSubscriptionUserAgent: String = "KeepConnectPro/1.1.4",
    val autoUpdateSubsOnStart: Boolean = false,
    val autoCleanOldLogsDays: Int = 7
)

data class TunnelLiveState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeServer: ServerNode? = null,
    val activeEngineName: String = "IDLE",
    val activeMode: ConnectionMode = ConnectionMode.SYSTEM_PROXY,
    val localSocksPort: Int = 10808,
    val localHttpPort: Int = 10809,
    val connectedSinceMs: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val sessionUploadBytes: Long = 0L,
    val sessionDownloadBytes: Long = 0L,
    val uploadHistoryBps: List<Long> = List(48) { 0L },
    val downloadHistoryBps: List<Long> = List(48) { 0L },
    val exitIp: String = "",
    val exitCountryCode: String = "",
    val exitLocation: String = "",
    val exitIsp: String = "",
    val liveLatencyMs: Long = -1L,
    val statusMessage: String = ""
)
