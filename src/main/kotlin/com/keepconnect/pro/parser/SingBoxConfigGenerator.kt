package com.keepconnect.pro.parser

import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.platform.AppPaths
import org.json.JSONArray
import org.json.JSONObject

/**
 * Modern Sing-box 1.12 / 1.13+ JSON configuration generator for Windows.
 * Uses new `dns.servers` (`type` + `server`), `route.rules` actions (`sniff`, `hijack-dns`, `reject`),
 * `default_domain_resolver`, and native Windows Wintun TUN (`auto_route` + `strict_route`).
 */
object SingBoxConfigGenerator {

    fun isRawSingBoxJson(raw: String): Boolean {
        val t = raw.trim()
        if (!t.startsWith("{")) return false
        return runCatching {
            val root = JSONObject(t)
            val obs = root.optJSONArray("outbounds") ?: return@runCatching false
            obs.length() > 0 && obs.getJSONObject(0).has("type") && !obs.getJSONObject(0).has("protocol")
        }.getOrDefault(false)
    }

    fun shouldPreferSingBox(cfg: ParsedConfig): Boolean {
        val p = cfg.protocol.lowercase()
        return p in setOf("hysteria2", "hy2", "tuic", "tuicv5", "shadowtls")
    }

    private val CORE_BYPASS_PROCESS_NAMES = listOf(
        "xray.exe",
        "v2ray.exe",
        "sing-box.exe",
        "aether.exe",
        "warp-plus.exe",
        "sni-spoofing.exe",
        "openvpn.exe",
        "stormdns.exe",
        "masterdns.exe",
        "vaydns.exe",
        "slipstream.exe",
        "dnstt.exe",
        "KeepConnectPro.exe",
        "javaw.exe",
        "java.exe"
    )

    /**
     * Two-Core Wintun TUN Sidecar Generator (identical to modern Windows desktop TUN architecture):
     * Keeps Xray-core (or Aether / Psiphon / FirefoxVPN / DNS Tunnel) as the primary proxy core on 127.0.0.1:socksPort
     * so 100% of Xray features (VLESS mlkem768x25519plus encryption, XHTTP, HTTPUpgrade, Reality, Fragment, Mux, FinalMask)
     * work natively, while Sing-box acts purely as a high-speed Wintun TUN -> local SOCKS5 bridge with:
     * - `process_name` anti-loop bypass BEFORE `hijack-dns` (prevents Xray's own traffic from looping back into TUN!)
     * - `strict_route: true` + `stack: "gvisor"` (eliminates Windows OS DNS/IPv6 leaks & TCP stack stalls)
     * - Encrypted TCP DNS (8.8.8.8) or FakeIP routed through the local SOCKS5 tunnel (zero ISP DNS leak!)
     */
    fun generateTunSidecarToSocks(
        socksPort: Int,
        settings: AppSettingsState,
        serverHostOrIp: String = "",
        gameProcessNames: List<String> = emptyList()
    ): String {
        val root = JSONObject()
        val isGameSplitMode = gameProcessNames.isNotEmpty()
        val domesticIp = settings.domesticDns.trim()
            .removePrefix("https://").removePrefix("udp://").removePrefix("tcp://")
            .substringBefore("/").substringBefore(":")
            .takeIf { it.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) }
            ?: "178.22.122.100"

        val rawRemoteHost = settings.remoteDns.trim()
            .removePrefix("https://").removePrefix("udp://").removePrefix("tcp://")
            .substringBefore("/").substringBefore(":")
            .ifBlank { "8.8.8.8" }
        val effectiveRemoteDns = if (rawRemoteHost == "1.1.1.1" || rawRemoteHost == "1.0.0.1") "8.8.8.8" else rawRemoteHost

        root.put("log", JSONObject().apply {
            put("level", "warn")
            put("timestamp", true)
        })

        // 1. Zero-Leak TUN DNS (All foreign DNS goes via TCP through the local Xray SOCKS5 tunnel -> remote server!)
        root.put("dns", JSONObject().apply {
            val servers = JSONArray()
            servers.put(JSONObject().apply {
                put("tag", "dns-remote")
                put("type", "tcp")
                put("server", effectiveRemoteDns)
                put("detour", "proxy")
            })
            servers.put(JSONObject().apply {
                put("tag", "dns-direct")
                put("type", "udp")
                put("server", domesticIp)
            })
            if (settings.enableFakeDns && !isGameSplitMode) {
                servers.put(JSONObject().apply {
                    put("tag", "dns-fakeip")
                    put("type", "fakeip")
                    put("inet4_range", "198.18.0.0/15")
                    if (settings.enableIpv6) put("inet6_range", "fc00::/18")
                })
            }
            put("servers", servers)

            val dnsRules = JSONArray()
            val cleanSrv = serverHostOrIp.trim().removeSurrounding("[", "]")
            val srvIsIp = cleanSrv.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) || cleanSrv.contains(":")
            if (cleanSrv.isNotBlank() && !srvIsIp && !cleanSrv.equals("auto", true)) {
                dnsRules.put(JSONObject().apply {
                    put("domain", JSONArray().apply { put(cleanSrv) })
                    put("server", "dns-direct")
                    // Always resolve outer VPN server via IPv4 on local ISP so IPv6-enabled TUN never stalls on IPv4-only ISPs!
                    put("strategy", "ipv4_only")
                })
            }
            if (settings.bypassIran && !isGameSplitMode) {
                dnsRules.put(JSONObject().apply {
                    put("domain_suffix", JSONArray().apply { put(".ir"); put("ir") })
                    put("server", "dns-direct")
                    put("strategy", "ipv4_only")
                })
            }
            if (settings.enableFakeDns && !isGameSplitMode) {
                dnsRules.put(JSONObject().apply {
                    put("query_type", JSONArray().apply {
                        put("A")
                        if (settings.enableIpv6) put("AAAA")
                    })
                    put("server", "dns-fakeip")
                })
            }
            if (dnsRules.length() > 0) put("rules", dnsRules)
            put("final", "dns-remote")
            put(
                "strategy",
                when {
                    settings.enableIpv6 && settings.preferIpv6 -> "prefer_ipv6"
                    settings.enableIpv6 -> "prefer_ipv4"
                    else -> "ipv4_only"
                }
            )
        })

        // 2. Wintun TUN Inbound ONLY (NO duplicate SOCKS/HTTP port bindings — zero port conflict with Xray!)
        root.put("inbounds", JSONArray().apply {
            put(JSONObject().apply {
                put("type", "tun")
                put("tag", "tun-in")
                put("interface_name", if (isGameSplitMode) "KeepPing-TUN" else "KeepConnect-TUN")
                put("address", JSONArray().apply {
                    put("172.19.0.1/30")
                    if (settings.enableIpv6 && !isGameSplitMode) put("fdfe:dcba:9876::1/126")
                })
                put("mtu", if (isGameSplitMode) 1360 else settings.mtuSize.coerceIn(1280, 9000))
                put("auto_route", true)
                put("strict_route", true)
                put("endpoint_independent_nat", true)
                put("stack", "gvisor")
                put("route_exclude_address", JSONArray().apply {
                    put("10.0.0.0/8")
                    put("172.16.0.0/12")
                    put("192.168.0.0/16")
                    put("100.64.0.0/10")
                    put("127.0.0.0/8")
                    put("169.254.0.0/16")
                    if (settings.enableIpv6 && !isGameSplitMode) {
                        put("::1/128")
                        put("fc00::/7")
                        put("fe80::/10")
                        put("ff00::/8")
                    }
                })
            })
        })

        // 3. Outbounds: Forward straight into the primary core's local SOCKS5 port
        root.put("outbounds", JSONArray().apply {
            put(JSONObject().apply {
                put("type", "socks")
                put("tag", "proxy")
                put("server", "127.0.0.1")
                put("server_port", socksPort)
                put("version", "5")
            })
            put(JSONObject().apply {
                put("type", "direct")
                put("tag", "direct")
            })
        })

        // 4. Routing Rules — Anti-loop process bypass MUST precede hijack-dns!
        val rules = JSONArray()
        rules.put(JSONObject().apply { put("action", "sniff") })
        rules.put(JSONObject().apply {
            put("process_name", JSONArray().apply { CORE_BYPASS_PROCESS_NAMES.forEach { put(it) } })
            put("outbound", "direct")
        })
        rules.put(JSONObject().apply {
            put("protocol", "dns")
            put("action", "hijack-dns")
        })
        rules.put(JSONObject().apply {
            put("port", 53)
            put("action", "hijack-dns")
        })
        rules.put(JSONObject().apply {
            put("ip_is_private", true)
            put("outbound", "direct")
        })

        val cleanSrv = serverHostOrIp.trim().removeSurrounding("[", "]")
        if (cleanSrv.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
            rules.put(JSONObject().apply {
                put("ip_cidr", JSONArray().apply { put("$cleanSrv/32") })
                put("outbound", "direct")
            })
        } else if (cleanSrv.contains(":") && !cleanSrv.equals("auto", true)) {
            rules.put(JSONObject().apply {
                put("ip_cidr", JSONArray().apply { put("$cleanSrv/128") })
                put("outbound", "direct")
            })
        }

        val ruleSets = JSONArray()
        val hasGeoIpIrSrs = AppPaths.singBoxGeoIpIrSrs.isFile && AppPaths.singBoxGeoIpIrSrs.length() > 256L
        val hasGeoSiteIrSrs = AppPaths.singBoxGeoSiteIrSrs.isFile && AppPaths.singBoxGeoSiteIrSrs.length() > 256L
        val hasGeoSiteAdsSrs = AppPaths.singBoxGeoSiteAdsSrs.isFile && AppPaths.singBoxGeoSiteAdsSrs.length() > 256L

        if (isGameSplitMode) {
            rules.put(JSONObject().apply {
                put("process_name", JSONArray().apply {
                    gameProcessNames.distinct().forEach { put(it) }
                })
                put("outbound", "proxy")
            })
        } else {
            if (settings.blockQuicUdp443) {
                rules.put(JSONObject().apply {
                    put("network", "udp")
                    put("port", 443)
                    put("action", "reject")
                })
            }
            if (settings.blockAds && hasGeoSiteAdsSrs) {
                ruleSets.put(JSONObject().apply {
                    put("tag", "geosite-ads")
                    put("type", "local")
                    put("format", "binary")
                    put("path", AppPaths.singBoxGeoSiteAdsSrs.absolutePath)
                })
                rules.put(JSONObject().apply {
                    put("rule_set", JSONArray().apply { put("geosite-ads") })
                    put("action", "reject")
                })
            }
            appendCustomSingBoxRules(rules, settings.customBlockRules, action = "reject", outbound = null)
            appendCustomSingBoxRules(rules, settings.customDirectRules, action = null, outbound = "direct")
            appendCustomSingBoxRules(rules, settings.customProxyRules, action = null, outbound = "proxy")
            if (settings.bypassIran) {
                val irTags = JSONArray()
                if (hasGeoIpIrSrs) {
                    ruleSets.put(JSONObject().apply {
                        put("tag", "geoip-ir")
                        put("type", "local")
                        put("format", "binary")
                        put("path", AppPaths.singBoxGeoIpIrSrs.absolutePath)
                    })
                    irTags.put("geoip-ir")
                }
                if (hasGeoSiteIrSrs) {
                    ruleSets.put(JSONObject().apply {
                        put("tag", "geosite-ir")
                        put("type", "local")
                        put("format", "binary")
                        put("path", AppPaths.singBoxGeoSiteIrSrs.absolutePath)
                    })
                    irTags.put("geosite-ir")
                }
                if (irTags.length() > 0) {
                    rules.put(JSONObject().apply {
                        put("rule_set", irTags)
                        put("outbound", "direct")
                    })
                }
                rules.put(JSONObject().apply {
                    put("domain_suffix", JSONArray().apply { put(".ir"); put("ir") })
                    put("outbound", "direct")
                })
            }
        }

        root.put("route", JSONObject().apply {
            if (ruleSets.length() > 0) put("rule_set", ruleSets)
            put("rules", rules)
            put("final", if (isGameSplitMode) "direct" else "proxy")
            put("default_domain_resolver", "dns-direct")
            put("auto_detect_interface", true)
        })

        return root.toString(2)
    }

    fun generate(
        rawOrUri: String,
        settings: AppSettingsState,
        enableTun: Boolean = settings.connectionMode == ConnectionMode.TUN_VPN,
        gameProcessNames: List<String> = emptyList(),
        wgLocalEndpointOverride: String? = null
    ): String {
        val trimmed = rawOrUri.trim()
        if (isRawSingBoxJson(trimmed)) {
            return trimmed
        }
        val cfg = ConfigParser.parse(trimmed)
            ?: throw IllegalArgumentException("Invalid configuration for Sing-box")

        val root = JSONObject()
        val listenHost = if (settings.lanShareEnabled) "0.0.0.0" else "127.0.0.1"

        // 1. Log
        root.put("log", JSONObject().apply {
            put("level", "warn")
            put("timestamp", true)
        })

        // 2. Modern Sing-box 1.12+/1.14 DNS Format (type + server + optional FakeIP & DoH Shield)
        val domesticIp = settings.domesticDns.trim()
            .removePrefix("https://").removePrefix("udp://").removePrefix("tcp://")
            .substringBefore("/").substringBefore(":")
            .takeIf { it.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) }
            ?: "8.8.8.8"

        val rawRemoteHost = settings.remoteDns.trim()
            .removePrefix("https://").removePrefix("udp://").removePrefix("tcp://")
            .substringBefore("/").substringBefore(":")
            .ifBlank { "8.8.8.8" }
        // CRITICAL: Cloudflare Worker / CDN proxies refuse outbound connections to 1.1.1.1 / 1.0.0.1 (unexpected EOF!).
        // Using 8.8.8.8 over TCP inside the encrypted proxy tunnel works reliably on 100% of servers & transports.
        val effectiveRemoteDns = if (rawRemoteHost == "1.1.1.1" || rawRemoteHost == "1.0.0.1") "8.8.8.8" else rawRemoteHost
        val serverIsIp = cfg.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")) || cfg.server.contains(":")

        root.put("dns", JSONObject().apply {
            val servers = JSONArray()
            servers.put(JSONObject().apply {
                put("tag", "dns-remote")
                // TCP DNS over the encrypted proxy tunnel avoids double-TLS EOFs & works over TCP-only CDN proxies
                put("type", if (enableTun) "tcp" else if (settings.enableDohShield) "https" else "udp")
                put("server", effectiveRemoteDns)
                put("detour", "proxy")
            })
            servers.put(JSONObject().apply {
                put("tag", "dns-direct")
                put("type", "udp")
                put("server", domesticIp)
            })
            servers.put(JSONObject().apply {
                put("tag", "dns-local")
                put("type", "local")
            })
            if (settings.enableFakeDns) {
                servers.put(JSONObject().apply {
                    put("tag", "dns-fakeip")
                    put("type", "fakeip")
                    put("inet4_range", "198.18.0.0/15")
                    if (settings.enableIpv6) put("inet6_range", "fc00::/18")
                })
            }
            put("servers", servers)
            val dnsRules = JSONArray()
            if (!serverIsIp && cfg.server.isNotBlank() && !cfg.server.equals("auto", true)) {
                dnsRules.put(JSONObject().apply {
                    put("domain", JSONArray().apply { put(cfg.server) })
                    put("server", "dns-direct")
                    put("strategy", "ipv4_only")
                })
            }
            if (settings.bypassIran) {
                dnsRules.put(JSONObject().apply {
                    put("domain_suffix", JSONArray().apply { put(".ir"); put("ir") })
                    put("server", "dns-direct")
                    put("strategy", "ipv4_only")
                })
            }
            if (settings.enableFakeDns) {
                dnsRules.put(JSONObject().apply {
                    put("query_type", JSONArray().apply {
                        put("A")
                        if (settings.enableIpv6) put("AAAA")
                    })
                    put("server", "dns-fakeip")
                })
            }
            if (dnsRules.length() > 0) {
                put("rules", dnsRules)
            }
            put("final", "dns-remote")
            put(
                "strategy",
                when {
                    settings.enableIpv6 && settings.preferIpv6 -> "prefer_ipv6"
                    settings.enableIpv6 -> "prefer_ipv4"
                    else -> "ipv4_only"
                }
            )
        })

        // 3. Inbounds (No deprecated inbound `sniff` fields)
        val isGameSplitMode = gameProcessNames.isNotEmpty()
        val inbounds = JSONArray()
        if (enableTun) {
            inbounds.put(JSONObject().apply {
                put("type", "tun")
                put("tag", "tun-in")
                put("interface_name", if (isGameSplitMode) "KeepPing-TUN" else "KeepConnect-TUN")
                put("address", JSONArray().apply {
                    put("172.19.0.1/30")
                    if (settings.enableIpv6 && !isGameSplitMode) put("fdfe:dcba:9876::1/126")
                })
                put("mtu", if (isGameSplitMode) 1360 else settings.mtuSize.coerceIn(1280, 9000))
                put("auto_route", true)
                put("strict_route", true)
                put("endpoint_independent_nat", true)
                put("route_exclude_address", JSONArray().apply {
                    put("10.0.0.0/8")
                    put("172.16.0.0/12")
                    put("192.168.0.0/16")
                    put("100.64.0.0/10")
                    put("127.0.0.0/8")
                    put("169.254.0.0/16")
                    if (settings.enableIpv6 && !isGameSplitMode) {
                        put("::1/128")
                        put("fc00::/7")
                        put("fe80::/10")
                        put("ff00::/8")
                    }
                })
                put("stack", "gvisor")
            })
        }
        inbounds.put(JSONObject().apply {
            put("type", "mixed")
            put("tag", "mixed-socks")
            put("listen", listenHost)
            put("listen_port", settings.localSocksPort)
        })
        if (settings.localHttpPort != settings.localSocksPort) {
            inbounds.put(JSONObject().apply {
                put("type", "http")
                put("tag", "http-in")
                put("listen", listenHost)
                put("listen_port", settings.localHttpPort)
            })
        }
        root.put("inbounds", inbounds)

        // 4. Outbounds & Modern Sing-box 1.13+/1.14 WireGuard Endpoints
        val outbounds = JSONArray()
        val endpoints = JSONArray()
        val isMainWg = cfg.protocol.lowercase() in setOf("wireguard", "wg", "amneziawg", "awg")
        val hasChain = cfg.chainProxyUri.isNotBlank() && ConfigParser.parse(cfg.chainProxyUri) != null

        if (isMainWg) {
            val wgEp = buildWireGuardEndpoint(cfg, tag = "proxy", wgLocalEndpointOverride = wgLocalEndpointOverride)
            if (hasChain) wgEp.put("detour", "chain-entry")
            endpoints.put(wgEp)
        } else {
            val mainOb = buildOutbound(cfg, tag = "proxy")
            if (hasChain) mainOb.put("detour", "chain-entry")
            outbounds.put(mainOb)
        }
        if (hasChain) {
            ConfigParser.parse(cfg.chainProxyUri)?.let { entryCfg ->
                if (entryCfg.protocol.lowercase() in setOf("wireguard", "wg", "amneziawg", "awg")) {
                    endpoints.put(buildWireGuardEndpoint(entryCfg, tag = "chain-entry", wgLocalEndpointOverride = null))
                } else {
                    outbounds.put(buildOutbound(entryCfg, tag = "chain-entry"))
                }
            }
        }
        outbounds.put(JSONObject().apply {
            put("type", "direct")
            put("tag", "direct")
        })
        if (endpoints.length() > 0) {
            root.put("endpoints", endpoints)
        }
        root.put("outbounds", outbounds)

        // 5. Modern Sing-box 1.12+/1.14 Route Rules with Actions
        val rules = JSONArray()
        // In Full TUN mode, bypass KeepConnect core processes BEFORE hijack-dns to prevent routing loops!
        if (enableTun || settings.enableSniffing || settings.enableFakeDns) {
            rules.put(JSONObject().apply {
                put("action", "sniff")
            })
        }
        if (enableTun) {
            rules.put(JSONObject().apply {
                put("process_name", JSONArray().apply { CORE_BYPASS_PROCESS_NAMES.forEach { put(it) } })
                put("outbound", "direct")
            })
        }
        if (enableTun || settings.enableLocalDns || settings.enableFakeDns) {
            rules.put(JSONObject().apply {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            if (enableTun) {
                rules.put(JSONObject().apply {
                    put("port", 53)
                    put("action", "hijack-dns")
                })
            }
        }
        if (enableTun && cfg.server.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
            rules.put(JSONObject().apply {
                put("ip_cidr", JSONArray().apply { put("${cfg.server}/32") })
                put("outbound", "direct")
            })
        }
        rules.put(JSONObject().apply {
            put("ip_is_private", true)
            put("outbound", "direct")
        })
        val ruleSets = JSONArray()
        val hasGeoIpIrSrs = AppPaths.singBoxGeoIpIrSrs.isFile && AppPaths.singBoxGeoIpIrSrs.length() > 256L
        val hasGeoSiteIrSrs = AppPaths.singBoxGeoSiteIrSrs.isFile && AppPaths.singBoxGeoSiteIrSrs.length() > 256L
        val hasGeoSiteAdsSrs = AppPaths.singBoxGeoSiteAdsSrs.isFile && AppPaths.singBoxGeoSiteAdsSrs.length() > 256L

        if (isGameSplitMode) {
            // ExitLag-style Per-Process Game Routing: ONLY boosted game processes route through the low-ping proxy!
            rules.put(JSONObject().apply {
                put("process_name", JSONArray().apply {
                    gameProcessNames.distinct().forEach { put(it) }
                })
                put("outbound", "proxy")
            })
        } else {
            if (settings.blockQuicUdp443 && cfg.protocol.lowercase() !in setOf("hysteria2", "hy2", "tuic", "tuicv5")) {
                rules.put(JSONObject().apply {
                    put("network", "udp")
                    put("port", 443)
                    put("action", "reject")
                })
            }
            if (settings.blockAds && hasGeoSiteAdsSrs) {
                ruleSets.put(JSONObject().apply {
                    put("tag", "geosite-ads")
                    put("type", "local")
                    put("format", "binary")
                    put("path", AppPaths.singBoxGeoSiteAdsSrs.absolutePath)
                })
                rules.put(JSONObject().apply {
                    put("rule_set", JSONArray().apply { put("geosite-ads") })
                    put("action", "reject")
                })
            }
            appendCustomSingBoxRules(rules, settings.customBlockRules, action = "reject", outbound = null)
            appendCustomSingBoxRules(rules, settings.customDirectRules, action = null, outbound = "direct")
            appendCustomSingBoxRules(rules, settings.customProxyRules, action = null, outbound = "proxy")
            if (settings.bypassIran) {
                val irRuleSetTags = JSONArray()
                if (hasGeoIpIrSrs) {
                    ruleSets.put(JSONObject().apply {
                        put("tag", "geoip-ir")
                        put("type", "local")
                        put("format", "binary")
                        put("path", AppPaths.singBoxGeoIpIrSrs.absolutePath)
                    })
                    irRuleSetTags.put("geoip-ir")
                }
                if (hasGeoSiteIrSrs) {
                    ruleSets.put(JSONObject().apply {
                        put("tag", "geosite-ir")
                        put("type", "local")
                        put("format", "binary")
                        put("path", AppPaths.singBoxGeoSiteIrSrs.absolutePath)
                    })
                    irRuleSetTags.put("geosite-ir")
                }
                if (irRuleSetTags.length() > 0) {
                    rules.put(JSONObject().apply {
                        put("rule_set", irRuleSetTags)
                        put("outbound", "direct")
                    })
                }
                rules.put(JSONObject().apply {
                    put("domain_suffix", JSONArray().apply {
                        put(".ir")
                        put("ir")
                    })
                    put("outbound", "direct")
                })
            }
        }

        root.put("route", JSONObject().apply {
            if (ruleSets.length() > 0) {
                put("rule_set", ruleSets)
            }
            put("rules", rules)
            put("final", if (isGameSplitMode) "direct" else "proxy")
            put("default_domain_resolver", "dns-direct")
            put("auto_detect_interface", true)
        })

        return root.toString(2)
    }

    private fun appendCustomSingBoxRules(rules: JSONArray, rawList: String, action: String?, outbound: String?) {
        val tokens = rawList.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("geosite:", true) && !it.startsWith("geoip:", true) }
        if (tokens.isEmpty()) return
        val domainSuffix = JSONArray()
        val ipCidr = JSONArray()
        for (t in tokens) {
            val clean = t.removePrefix("domain:").removePrefix("full:").trim()
            val isIp = clean.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(/\\d{1,2})?$")) || clean.contains(":")
            if (isIp) {
                ipCidr.put(if (clean.contains("/")) clean else "$clean/32")
            } else if (clean.isNotBlank()) {
                domainSuffix.put(clean)
            }
        }
        if (domainSuffix.length() > 0) {
            rules.put(JSONObject().apply {
                put("domain_suffix", domainSuffix)
                if (action != null) put("action", action) else if (outbound != null) put("outbound", outbound)
            })
        }
        if (ipCidr.length() > 0) {
            rules.put(JSONObject().apply {
                put("ip_cidr", ipCidr)
                if (action != null) put("action", action) else if (outbound != null) put("outbound", outbound)
            })
        }
    }

    private fun buildWireGuardEndpoint(
        cfg: ParsedConfig,
        tag: String,
        wgLocalEndpointOverride: String?
    ): JSONObject {
        val (peerHost, peerPort) = if (!wgLocalEndpointOverride.isNullOrBlank() && wgLocalEndpointOverride.contains(":")) {
            wgLocalEndpointOverride.substringBeforeLast(":") to (wgLocalEndpointOverride.substringAfterLast(":").toIntOrNull() ?: cfg.port)
        } else {
            cfg.server to cfg.port
        }
        return JSONObject().apply {
            put("type", "wireguard")
            put("tag", tag)
            put("address", JSONArray().apply {
                cfg.wgLocalAddress.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                    put(if (it.contains("/")) it else "$it/32")
                }
            })
            put("private_key", ConfigParser.normalizeWgKey(cfg.uuid))
            put("mtu", cfg.wgMtu.coerceIn(1280, 1500))
            put("peers", JSONArray().apply {
                put(JSONObject().apply {
                    put("address", peerHost)
                    put("port", peerPort)
                    put("public_key", ConfigParser.normalizeWgKey(cfg.publicKey))
                    if (cfg.wgPresharedKey.isNotBlank()) {
                        put("pre_shared_key", ConfigParser.normalizeWgKey(cfg.wgPresharedKey))
                    }
                    put("allowed_ips", JSONArray().apply { put("0.0.0.0/0") })
                    if (cfg.wgReserved.isNotBlank()) {
                        val nums = cfg.wgReserved.split(",").mapNotNull { it.trim().toIntOrNull() }
                        if (nums.size == 3) {
                            put("reserved", JSONArray().apply { nums.forEach { put(it) } })
                        }
                    }
                })
            })
        }
    }

    private fun buildOutbound(cfg: ParsedConfig, tag: String): JSONObject {
        val proto = cfg.protocol.lowercase()
        return when (proto) {
            "hysteria2", "hy2" -> JSONObject().apply {
                put("type", "hysteria2")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("password", cfg.uuid)
                put("up_mbps", cfg.hy2UpMbps.coerceAtLeast(10))
                put("down_mbps", cfg.hy2DownMbps.coerceAtLeast(10))
                if (cfg.hy2Obfs.equals("salamander", true) && cfg.hy2ObfsPassword.isNotBlank()) {
                    put("obfs", JSONObject().apply {
                        put("type", "salamander")
                        put("password", cfg.hy2ObfsPassword)
                    })
                }
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", cfg.sni.ifBlank { cfg.server })
                    put("insecure", cfg.allowInsecure)
                    put("alpn", JSONArray().apply { put("h3") })
                })
            }
            "tuic", "tuicv5" -> JSONObject().apply {
                put("type", "tuic")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("uuid", cfg.uuid)
                put("password", cfg.hy2ObfsPassword.ifBlank { cfg.encryption.takeUnless { it == "none" }.orEmpty() })
                put("congestion_control", cfg.mode.ifBlank { "bbr" })
                put("udp_relay_mode", cfg.serviceName.ifBlank { "native" })
                put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", cfg.sni.ifBlank { cfg.server })
                    put("insecure", cfg.allowInsecure)
                    put("alpn", JSONArray().apply { put("h3") })
                })
            }
            "wireguard", "wg", "amneziawg", "awg" -> JSONObject().apply {
                put("type", "wireguard")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("local_address", JSONArray().apply {
                    cfg.wgLocalAddress.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        put(if (it.contains("/")) it else "$it/32")
                    }
                })
                put("private_key", ConfigParser.normalizeWgKey(cfg.uuid))
                put("peer_public_key", ConfigParser.normalizeWgKey(cfg.publicKey))
                if (cfg.wgPresharedKey.isNotBlank()) {
                    put("pre_shared_key", ConfigParser.normalizeWgKey(cfg.wgPresharedKey))
                }
                put("mtu", cfg.wgMtu.coerceIn(1280, 1500))
            }
            "shadowsocks", "ss" -> JSONObject().apply {
                put("type", "shadowsocks")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("method", cfg.encryption.ifBlank { "chacha20-ietf-poly1305" })
                put("password", cfg.uuid)
            }
            "socks", "socks5" -> JSONObject().apply {
                put("type", "socks")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                if (cfg.uuid.isNotBlank()) put("username", cfg.uuid)
                if (cfg.encryption.isNotBlank() && cfg.encryption != "none") put("password", cfg.encryption)
            }
            "http" -> JSONObject().apply {
                put("type", "http")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                if (cfg.uuid.isNotBlank()) put("username", cfg.uuid)
                if (cfg.encryption.isNotBlank() && cfg.encryption != "none") put("password", cfg.encryption)
            }
            "trojan" -> JSONObject().apply {
                put("type", "trojan")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("password", cfg.uuid)
                attachSingBoxTlsAndTransport(this, cfg)
            }
            "vmess" -> JSONObject().apply {
                put("type", "vmess")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("uuid", cfg.uuid)
                put("security", cfg.encryption.ifBlank { "auto" })
                put("alter_id", 0)
                attachSingBoxTlsAndTransport(this, cfg)
            }
            else -> JSONObject().apply {
                put("type", "vless")
                put("tag", tag)
                put("server", cfg.server)
                put("server_port", cfg.port)
                put("uuid", cfg.uuid)
                if (cfg.flow.isNotBlank()) put("flow", cfg.flow)
                attachSingBoxTlsAndTransport(this, cfg)
            }
        }
    }

    private fun attachSingBoxTlsAndTransport(target: JSONObject, cfg: ParsedConfig) {
        val sec = cfg.security.lowercase()
        val net = cfg.networkType.lowercase()
        if (sec == "tls" || sec == "reality") {
            target.put("tls", JSONObject().apply {
                put("enabled", true)
                put("server_name", cfg.sni.ifBlank { cfg.host.ifBlank { cfg.server } })
                put("insecure", cfg.allowInsecure)
                // CRITICAL: WS & HTTPUpgrade require HTTP/1.1 ALPN — without it, uTLS chrome negotiates h2 and CDN drops with EOF!
                val alpnList = when {
                    net == "ws" || net == "httpupgrade" -> listOf("http/1.1")
                    net == "grpc" -> listOf("h2")
                    cfg.alpn.isNotBlank() -> cfg.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    else -> emptyList()
                }
                if (alpnList.isNotEmpty()) {
                    put("alpn", JSONArray().apply { alpnList.forEach { put(it) } })
                }
                if (cfg.fingerPrint.isNotBlank()) {
                    put("utls", JSONObject().apply {
                        put("enabled", true)
                        put("fingerprint", cfg.fingerPrint)
                    })
                }
                if (sec == "reality") {
                    put("reality", JSONObject().apply {
                        put("enabled", true)
                        put("public_key", cfg.publicKey)
                        put("short_id", cfg.shortId)
                    })
                }
            })
        }
        when (net) {
            "ws" -> target.put("transport", JSONObject().apply {
                put("type", "ws")
                val rawPath = cfg.path.ifBlank { "/" }
                val edMatch = Regex("""[?&]ed=(\d+)""").find(rawPath)
                if (edMatch != null) {
                    val cleanPath = rawPath.replace(Regex("""([?&])ed=\d+&?"""), "$1").trimEnd('?', '&').ifBlank { "/" }
                    put("path", cleanPath)
                    put("max_early_data", edMatch.groupValues[1].toIntOrNull() ?: 2048)
                    put("early_data_header_name", "Sec-WebSocket-Protocol")
                } else {
                    put("path", rawPath)
                }
                if (cfg.host.isNotBlank()) {
                    put("headers", JSONObject().apply { put("Host", cfg.host) })
                }
            })
            "grpc" -> target.put("transport", JSONObject().apply {
                put("type", "grpc")
                put("service_name", cfg.serviceName)
            })
            "httpupgrade" -> target.put("transport", JSONObject().apply {
                put("type", "httpupgrade")
                put("path", cfg.path.ifBlank { "/" })
                if (cfg.host.isNotBlank()) put("host", cfg.host)
            })
        }
    }
}
