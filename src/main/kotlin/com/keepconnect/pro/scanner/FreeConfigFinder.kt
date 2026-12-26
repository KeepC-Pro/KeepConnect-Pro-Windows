package com.keepconnect.pro.scanner

import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.GeoAndQrUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveredFreeConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: String,
    val address: String,
    val port: Int,
    val countryCode: String,
    val pingMs: Int,
    val qualityScore: Int,
    val sourceName: String,
    val rawConfig: String
) {
    fun toServerNode(): ServerNode = ServerNode(
        id = id,
        name = name,
        address = address,
        port = port,
        protocol = protocol.uppercase(),
        rawConfig = rawConfig,
        groupName = "FreeFinder",
        countryCode = countryCode,
        pingMs = pingMs,
        isVipLocked = true
    )
}

enum class FinderScanDepth(val labelEn: String, val labelFa: String, val maxCandidates: Int, val concurrency: Int) {
    FAST("Fast (90)", "سریع (۹۰)", 90, 32),
    STANDARD("Standard (200)", "استاندارد (۲۰۰)", 200, 48),
    DEEP("Deep (420)", "عمیق (۴۲۰)", 420, 64)
}

object FreeConfigFinder {
    private val cancelFlag = AtomicBoolean(false)

    val PROTOCOL_FILTERS = listOf(
        "ALL", "VLESS", "REALITY", "VMESS", "TROJAN", "HYSTERIA2", "TUIC", "SHADOWSOCKS", "WIREGUARD", "AMNEZIAWG"
    )

    // 42 curated, actively-updated open-source multi-protocol subscription & collector feeds
    val LIVE_PUBLIC_FEEDS: List<Pair<String, String>> = listOf(
        // Tier 1: High-freshness multi-protocol & Reality aggregators
        "OpenRay" to "https://raw.githubusercontent.com/sakha1370/OpenRay/main/output/all_valid_proxies.txt",
        "F0rc3Run" to "https://raw.githubusercontent.com/F0rc3Run/F0rc3Run/main/Best-Results/proxies.txt",
        "BarryFar-All" to "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt",
        "BarryFar-VLESS" to "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Splitted-By-Protocol/vless.txt",
        "BarryFar-Trojan" to "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/Splitted-By-Protocol/trojan.txt",
        "SoliSpirit" to "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/all_configs.txt",
        "SoliSpirit-VLESS" to "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/Protocols/vless.txt",
        "SoliSpirit-Hy2" to "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/Protocols/hysteria2.txt",
        "MatinGhanbari" to "https://raw.githubusercontent.com/matinGhanbari/v2ray-configs/main/subscriptions/v2ray/all_sub.txt",
        "ConfigForge" to "https://raw.githubusercontent.com/ShatakVPN/ConfigForge-V2Ray/main/configs/all.txt",
        "MahdiBland" to "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/Eternity",
        "MahdiBland-Sub" to "https://raw.githubusercontent.com/mahdibland/V2RayAggregator/master/sub/sub_merge.txt",
        "TGParse-Mix" to "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/mixed",
        "TGParse-Hy2" to "https://raw.githubusercontent.com/Surfboardv2ray/TGParse/main/splitted/hysteria2",
        "MosiReality" to "https://raw.githubusercontent.com/Mosifree/-FREE2CONFIG/refs/heads/main/Reality",
        "MosiVless" to "https://raw.githubusercontent.com/Mosifree/-FREE2CONFIG/refs/heads/main/Vless",
        "MosiHy2" to "https://raw.githubusercontent.com/Mosifree/-FREE2CONFIG/refs/heads/main/Hysteria",
        "NiREvil-SS" to "https://raw.githubusercontent.com/NiREvil/vless/main/sub/SSTime",
        "NiREvil-VLESS" to "https://raw.githubusercontent.com/NiREvil/vless/main/sub/fragment",
        "ArshiaMix" to "https://raw.githubusercontent.com/arshiacomplus/v2rayExtractor/main/mix/sub.html",
        "Arshia-VLESS" to "https://raw.githubusercontent.com/arshiacomplus/v2rayExtractor/main/vless.html",
        "Arshia-Hy2" to "https://raw.githubusercontent.com/arshiacomplus/v2rayExtractor/main/hy2.html",
        "Arshia-TUIC" to "https://raw.githubusercontent.com/arshiacomplus/v2rayExtractor/main/tuic.html",
        "Au1rxx" to "https://raw.githubusercontent.com/Au1rxx/free-vpn-subscriptions/main/output/v2ray-base64.txt",
        "ProxySorter" to "https://raw.githubusercontent.com/Surfboardv2ray/Proxy-sorter/main/submerge/converted.txt",
        "ALIILAPRO" to "https://raw.githubusercontent.com/ALIILAPRO/v2rayNG-Config/main/sub.txt",
        "ColdWater" to "https://raw.githubusercontent.com/coldwater-10/V2ray-Config-Lite/main/All_Configs_Sub.txt",
        "Pawdroid" to "https://raw.githubusercontent.com/Pawdroid/Free-servers/main/sub",

        // Tier 2: Wide deep-discovery repositories (Ebrasha, Epodonios, NoMoreWalls, Soroush, Goida, Danial, etc.)
        "Ebrasha-Mix" to "https://raw.githubusercontent.com/ebrasha/free-v2ray-public-list/refs/heads/main/all_extracted_configs.txt",
        "Ebrasha-VLESS" to "https://raw.githubusercontent.com/ebrasha/free-v2ray-public-list/refs/heads/main/vless_configs.txt",
        "Epodonios-All" to "https://raw.githubusercontent.com/Epodonios/v2ray-configs/main/All_Configs_Sub.txt",
        "Epodonios-VLESS" to "https://raw.githubusercontent.com/Epodonios/v2ray-configs/main/Splitted-By-Protocol/vless.txt",
        "NoMoreWalls" to "https://raw.githubusercontent.com/peasoft/NoMoreWalls/master/list_raw.txt",
        "GoidaVPN" to "https://raw.githubusercontent.com/AvenCores/goida-vpn-configs/refs/heads/main/githubmirror/26.txt",
        "Soroush-Mix" to "https://raw.githubusercontent.com/soroushmirzaei/telegram-configs-collector/main/protocols/reality",
        "Soroush-VLESS" to "https://raw.githubusercontent.com/soroushmirzaei/telegram-configs-collector/main/protocols/vless",
        "Soroush-Hy2" to "https://raw.githubusercontent.com/soroushmirzaei/telegram-configs-collector/main/protocols/hysteria",
        "Soroush-TUIC" to "https://raw.githubusercontent.com/soroushmirzaei/telegram-configs-collector/main/protocols/tuic",
        "HamedPort443" to "https://raw.githubusercontent.com/hamedcode/port-based-v2ray-configs/main/sub/port_443.txt",
        "DanialV2Go" to "https://raw.githubusercontent.com/Danialsamadi/v2go/main/All_Configs_Sub.txt",
        "MrMohebi" to "https://raw.githubusercontent.com/MrMohebi/xray-proxy-grabber-telegram/master/collected-proxies/row-url/all.txt",
        "MfuuV2Ray" to "https://raw.githubusercontent.com/mfuu/v2ray/master/v2ray"
    )

    fun cancel() {
        cancelFlag.set(true)
    }

    suspend fun searchAndVerify(
        protocolFilter: String = "ALL",
        maxTestCandidates: Int = 180,
        maxLatencyMs: Int = 1800,
        concurrency: Int = 48,
        activeSocksPort: Int = 0,
        onPartialResult: ((List<DiscoveredFreeConfig>) -> Unit)? = null,
        onStatus: (String, Float) -> Unit
    ): List<DiscoveredFreeConfig> = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val totalFeeds = LIVE_PUBLIC_FEEDS.size
        AppLogger.info("FreeFinder", "Deep-fetching $totalFeeds live public sources (filter=$protocolFilter, maxTest=$maxTestCandidates)...")
        onStatus("Fetching $totalFeeds live sources in parallel...", 0.05f)

        val candidates = mutableListOf<Pair<String, String>>()
        val seenKeys = HashSet<String>()
        val targetProto = protocolFilter.uppercase()
        val fetchedFeedsCount = AtomicInteger(0)
        val okFeedsCount = AtomicInteger(0)

        coroutineScope {
            val sem = Semaphore(12)
            val fetchedLists = LIVE_PUBLIC_FEEDS.map { (srcName, url) ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        if (cancelFlag.get()) return@withPermit emptyList<Pair<String, String>>()
                        val body = DnsCleanResolver.fetchUrlSmart(url, activeSocksPort, timeoutMs = 7500)
                        val doneFeeds = fetchedFeedsCount.incrementAndGet()
                        val extracted = if (!body.isNullOrBlank()) {
                            okFeedsCount.incrementAndGet()
                            ConfigParser.extractAllConfigsFromText(body).map { srcName to it }
                        } else emptyList()
                        onStatus(
                            "Sources: ${okFeedsCount.get()}/$totalFeeds active ($doneFeeds/$totalFeeds checked)...",
                            0.05f + (doneFeeds.toFloat() / totalFeeds) * 0.27f
                        )
                        extracted
                    }
                }
            }.awaitAll()

            for (list in fetchedLists) {
                for ((src, raw) in list) {
                    val parsed = ConfigParser.parse(raw) ?: continue
                    val pUp = parsed.protocol.uppercase()
                    val match = when (targetProto) {
                        "ALL" -> true
                        "REALITY" -> parsed.security.equals("reality", true)
                        "HYSTERIA2" -> pUp == "HYSTERIA2" || pUp == "HY2"
                        "TUIC" -> pUp == "TUIC" || pUp == "TUICV5"
                        "SHADOWSOCKS" -> pUp == "SHADOWSOCKS" || pUp == "SS"
                        "WIREGUARD" -> pUp == "WIREGUARD" || pUp == "WG"
                        "AMNEZIAWG" -> pUp == "AMNEZIAWG" || pUp == "AWG"
                        else -> pUp == targetProto
                    }
                    if (!match) continue
                    val sig = "$pUp|${parsed.server.lowercase()}|${parsed.port}|${parsed.uuid.take(8)}"
                    if (seenKeys.add(sig)) {
                        candidates.add(src to raw)
                    }
                }
            }
        }

        if (candidates.isEmpty() || cancelFlag.get()) {
            onStatus("No matching candidates found (${okFeedsCount.get()}/$totalFeeds sources reachable)", 1f)
            return@withContext emptyList()
        }

        // Prioritize Reality & modern protocols slightly when sampling from a large pool
        val prioritized = candidates.shuffled().sortedByDescending { (_, raw) ->
            val low = raw.lowercase()
            when {
                low.contains("security=reality") -> 3
                low.startsWith("hysteria2://") || low.startsWith("hy2://") || low.startsWith("tuic://") -> 2
                low.startsWith("vless://") -> 1
                else -> 0
            }
        }
        val toTest = prioritized.take(maxTestCandidates.coerceIn(15, 500))
        onStatus("Pool: ${candidates.size} unique • Testing ${toTest.size} in ${concurrency}x parallel...", 0.34f)

        val verified = mutableListOf<DiscoveredFreeConfig>()
        val lock = Any()
        var testedCount = 0
        var lastPartialEmit = 0

        coroutineScope {
            val sem = Semaphore(concurrency.coerceIn(16, 64))
            toTest.map { (src, raw) ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        if (cancelFlag.get()) return@withPermit
                        val parsed = ConfigParser.parse(raw) ?: return@withPermit
                        val cc = GeoAndQrUtils.inferCountryCode(parsed.name, parsed.server)
                        val node = ServerNode(
                            name = parsed.name,
                            address = parsed.server,
                            port = parsed.port,
                            protocol = parsed.protocol.uppercase(),
                            rawConfig = raw,
                            countryCode = cc
                        )
                        val ms = PingAndSpeedTester.pingSingleServer(node, timeoutMs = maxLatencyMs)
                        var snapshotToEmit: List<DiscoveredFreeConfig>? = null
                        val progress = synchronized(lock) {
                            testedCount++
                            if (ms in 1..maxLatencyMs) {
                                val score = computeScore(parsed.protocol, parsed.security, ms)
                                verified.add(
                                    DiscoveredFreeConfig(
                                        name = parsed.name.ifBlank { "${parsed.protocol.uppercase()} • ${parsed.server}" },
                                        protocol = parsed.protocol.uppercase(),
                                        address = parsed.server,
                                        port = parsed.port,
                                        countryCode = cc,
                                        pingMs = ms,
                                        qualityScore = score,
                                        sourceName = src,
                                        rawConfig = raw
                                    )
                                )
                                if (onPartialResult != null && (verified.size - lastPartialEmit >= 4 || verified.size <= 3)) {
                                    lastPartialEmit = verified.size
                                    snapshotToEmit = verified.sortedWith(
                                        compareByDescending<DiscoveredFreeConfig> { it.qualityScore }.thenBy { it.pingMs }
                                    )
                                }
                            }
                            0.34f + (testedCount.toFloat() / toTest.size) * 0.66f
                        }
                        snapshotToEmit?.let { onPartialResult?.invoke(it) }
                        onStatus(
                            "Sources ${okFeedsCount.get()}/$totalFeeds • Pool ${candidates.size} • Verified ${verified.size}/${testedCount}",
                            progress
                        )
                    }
                }
            }.awaitAll()
        }

        val sorted = verified.sortedWith(compareByDescending<DiscoveredFreeConfig> { it.qualityScore }.thenBy { it.pingMs })
        AppLogger.success("FreeFinder", "Deep scan done: ${sorted.size} working out of ${toTest.size} tested (pool=${candidates.size}, sources=${okFeedsCount.get()}/$totalFeeds)")
        onStatus("Done • ${sorted.size} verified (from ${candidates.size} unique across ${okFeedsCount.get()} sources)", 1f)
        sorted
    }

    private fun computeScore(proto: String, security: String, pingMs: Int): Int {
        var score = when {
            pingMs < 90 -> 96
            pingMs < 180 -> 88
            pingMs < 320 -> 78
            pingMs < 550 -> 66
            pingMs < 900 -> 54
            else -> 40
        }
        if (security.equals("reality", true)) score += 6
        if (proto.equals("hysteria2", true) || proto.equals("tuic", true) || proto.equals("vless", true)) score += 3
        return score.coerceIn(10, 100)
    }
}
