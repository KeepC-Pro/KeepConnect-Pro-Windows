package com.keepconnect.pro.parser

import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.platform.AppPaths
import org.json.JSONArray
import org.json.JSONObject

object XrayConfigGenerator {

    fun generate(
        rawOrUri: String,
        settings: AppSettingsState,
        socksPort: Int = settings.localSocksPort,
        httpPort: Int = settings.localHttpPort,
        wgLocalEndpointOverride: String? = null
    ): String {
        val trimmed = rawOrUri.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            return patchRawXrayJsonPorts(trimmed, socksPort, httpPort, settings.lanShareEnabled)
        }
        val parsed = ConfigParser.parse(trimmed)
            ?: throw IllegalArgumentException("Invalid configuration URI")
        return buildXrayJson(parsed, settings, socksPort, httpPort, wgLocalEndpointOverride)
    }

    private fun patchRawXrayJsonPorts(
        rawJson: String,
        socksPort: Int,
        httpPort: Int,
        allowLan: Boolean
    ): String {
        return try {
            val root = JSONObject(rawJson)
            val listenHost = if (allowLan) "0.0.0.0" else "127.0.0.1"
            val inbounds = JSONArray()
            inbounds.put(JSONObject().apply {
                put("tag", "socks-in")
                put("port", socksPort)
                put("listen", listenHost)
                put("protocol", "socks")
                put("settings", JSONObject().apply {
                    put("auth", "noauth")
                    put("udp", true)
                })
                put("sniffing", JSONObject().apply {
                    put("enabled", true)
                    put("destOverride", JSONArray().apply { put("http"); put("tls"); put("quic") })
                })
            })
            inbounds.put(JSONObject().apply {
                put("tag", "http-in")
                put("port", httpPort)
                put("listen", listenHost)
                put("protocol", "http")
                put("settings", JSONObject().apply {
                    put("allowTransparent", false)
                })
            })
            root.put("inbounds", inbounds)
            root.toString(2)
        } catch (_: Throwable) {
            rawJson
        }
    }

    fun buildXrayJson(
        cfg: ParsedConfig,
        settings: AppSettingsState,
        socksPort: Int,
        httpPort: Int,
        wgLocalEndpointOverride: String? = null
    ): String {
        val root = JSONObject()
        val listenAddr = if (settings.lanShareEnabled) "0.0.0.0" else "127.0.0.1"

        // 1. Log
        root.put("log", JSONObject().apply {
            put("loglevel", "warning")
        })

        // 2. DNS & Optional FakeDNS
        if (settings.enableFakeDns) {
            val fakeArr = JSONArray()
            fakeArr.put(JSONObject().apply {
                put("ipPool", "198.18.0.0/15")
                put("poolSize", 65535)
            })
            if (settings.enableIpv6) {
                fakeArr.put(JSONObject().apply {
                    put("ipPool", "fc00::/18")
                    put("poolSize", 65535)
                })
            }
            root.put("fakedns", fakeArr)
        }

        val hasGeoIp = AppPaths.geoIpDatFile.isFile && AppPaths.geoIpDatFile.length() > 100_000L
        val hasGeoSite = AppPaths.geoSiteDatFile.isFile && AppPaths.geoSiteDatFile.length() > 100_000L
        val hasCustomIpRules = listOf(settings.customDirectRules, settings.customProxyRules, settings.customBlockRules)
            .any { raw ->
                raw.split(",", "\n", ";").map { it.trim() }.any { t ->
                    t.startsWith("geoip:", true) || t.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(/\\d{1,2})?$"))
                }
            }
        // Only enable Xray local DNS when needed (bypassIran, FakeDNS, DoH Shield, Local DNS, or custom IP rules).
        // When OFF, routing uses "AsIs" so Xray NEVER resolves foreign domains on the local ISP DNS (zero DNS/sanction leak!).
        val needXrayDns = settings.enableLocalDns || settings.enableFakeDns || settings.enableDohShield || settings.bypassIran
        val cleanDomesticIp = settings.domesticDns.trim()
            .removePrefix("https://").removePrefix("udp://").removePrefix("tcp://")
            .substringBefore("/").substringBefore(":")
            .takeIf { it.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) }
            ?: "178.22.122.100"

        if (needXrayDns) {
            root.put("dns", JSONObject().apply {
                put("tag", "dns-internal")
                val servers = JSONArray()
                if (settings.enableFakeDns) {
                    servers.put("fakedns")
                }
                val rawRemote = settings.remoteDns.trim().ifBlank { "https://8.8.8.8/dns-query" }
                val rawRemoteHost = rawRemote
                    .removePrefix("https://").removePrefix("tcp://").removePrefix("udp://")
                    .substringBefore("/").substringBefore(":")
                // Avoid 1.1.1.1 inside Cloudflare Worker proxies (CF blocks self-loop to 1.1.1.1); use 8.8.8.8 via proxy
                val safeRemoteHost = if (rawRemoteHost == "1.1.1.1" || rawRemoteHost == "1.0.0.1" || rawRemoteHost.isBlank()) "8.8.8.8" else rawRemoteHost
                val remoteAddr = if (settings.enableDohShield) "https://$safeRemoteHost/dns-query" else "tcp://$safeRemoteHost"
                servers.put(remoteAddr)
                servers.put("tcp://8.8.4.4")

                if (settings.bypassIran) {
                    servers.put(JSONObject().apply {
                        put("address", cleanDomesticIp)
                        put("domains", JSONArray().apply {
                            if (hasGeoSite) put("geosite:category-ir")
                            put("domain:ir")
                        })
                        if (hasGeoIp) {
                            put("expectIPs", JSONArray().apply { put("geoip:ir") })
                        }
                    })
                }
                put("servers", servers)
                put(
                    "queryStrategy",
                    when {
                        // CRITICAL: Never use IPv6-only "UseIPv6" — it breaks all IPv4-only hosts and IPv4-only ISPs!
                        // "UseIP" resolves dual-stack A + AAAA cleanly so both IPv4 & IPv6 destinations work seamlessly.
                        settings.enableIpv6 -> "UseIP"
                        else -> "UseIPv4"
                    }
                )
                put("disableFallbackIfMatch", true)
            })
        }

        // 3. Inbounds (SOCKS5 + HTTP — BOTH with Sniffing enabled so domain routing & anti-leak work identically!)
        val sniffingObj = JSONObject().apply {
            put("enabled", true)
            put("destOverride", JSONArray().apply {
                put("http")
                put("tls")
                put("quic")
                if (settings.enableFakeDns) put("fakedns")
            })
            put("routeOnly", !settings.enableFakeDns)
        }
        val inbounds = JSONArray()
        inbounds.put(JSONObject().apply {
            put("tag", "socks-in")
            put("port", socksPort)
            put("listen", listenAddr)
            put("protocol", "socks")
            put("settings", JSONObject().apply {
                put("auth", "noauth")
                put("udp", true)
            })
            put("sniffing", sniffingObj)
        })
        inbounds.put(JSONObject().apply {
            put("tag", "http-in")
            put("port", httpPort)
            put("listen", listenAddr)
            put("protocol", "http")
            put("settings", JSONObject().apply {
                put("allowTransparent", false)
            })
            put("sniffing", JSONObject(sniffingObj.toString()))
        })
        root.put("inbounds", inbounds)

        // 4. Outbounds (Main + Optional Proxy Chain Entry + Optional Fragment Dialer + Direct + Block)
        val outbounds = JSONArray()
        val chainEntryCfg = cfg.chainProxyUri.takeIf { it.isNotBlank() }?.let { ConfigParser.parse(it) }
        val useFragmentDialer = settings.enableFragment &&
            chainEntryCfg == null &&
            cfg.protocol.lowercase() !in setOf("serverless", "wireguard", "amneziawg")

        val dialerTag = when {
            chainEntryCfg != null -> "chain-entry"
            useFragmentDialer -> "fragment-out"
            else -> null
        }

        outbounds.put(
            buildSingleOutbound(
                cfg = cfg,
                tag = "proxy",
                settings = settings,
                dialerProxyTag = dialerTag,
                wgLocalEndpointOverride = wgLocalEndpointOverride
            )
        )

        if (chainEntryCfg != null) {
            outbounds.put(
                buildSingleOutbound(
                    cfg = chainEntryCfg,
                    tag = "chain-entry",
                    settings = settings,
                    dialerProxyTag = if (settings.enableFragment) "fragment-out" else null,
                    wgLocalEndpointOverride = null
                )
            )
        }

        if (useFragmentDialer || (chainEntryCfg != null && settings.enableFragment)) {
            outbounds.put(buildFragmentFreedomOutbound("fragment-out", settings))
        }

        outbounds.put(JSONObject().apply {
            put("tag", "direct")
            put("protocol", "freedom")
            put("settings", JSONObject().apply {
                put(
                    "domainStrategy",
                    when {
                        settings.enableIpv6 && settings.preferIpv6 -> "UseIPv6v4"
                        settings.enableIpv6 -> "UseIPv4v6"
                        else -> "UseIPv4"
                    }
                )
            })
        })
        outbounds.put(JSONObject().apply {
            put("tag", "block")
            put("protocol", "blackhole")
            put("settings", JSONObject())
        })
        root.put("outbounds", outbounds)

        // 5. Routing (Zero-Leak DNS + Custom Direct / Proxy / Block Rules)
        val rules = JSONArray()
        if (needXrayDns) {
            // Ensure Xray's own remote DNS traffic ALWAYS exits through the encrypted proxy tunnel (never local ISP!)
            if (settings.bypassIran) {
                rules.put(JSONObject().apply {
                    put("type", "field")
                    put("inboundTag", JSONArray().apply { put("dns-internal") })
                    put("ip", JSONArray().apply { put(cleanDomesticIp) })
                    put("outboundTag", "direct")
                })
            }
            rules.put(JSONObject().apply {
                put("type", "field")
                put("inboundTag", JSONArray().apply { put("dns-internal") })
                put("outboundTag", "proxy")
            })
        }
        appendCustomXrayRules(rules, settings.customBlockRules, "block")
        appendCustomXrayRules(rules, settings.customDirectRules, "direct")
        appendCustomXrayRules(rules, settings.customProxyRules, "proxy")
        if (settings.blockQuicUdp443) {
            rules.put(JSONObject().apply {
                put("type", "field")
                put("network", "udp")
                put("port", "443")
                put("outboundTag", "block")
            })
        }
        if (settings.blockAds && hasGeoSite) {
            rules.put(JSONObject().apply {
                put("type", "field")
                put("domain", JSONArray().apply { put("geosite:category-ads-all") })
                put("outboundTag", "block")
            })
        }
        rules.put(JSONObject().apply {
            put("type", "field")
            put("ip", JSONArray().apply {
                if (hasGeoIp) {
                    put("geoip:private")
                } else {
                    put("10.0.0.0/8")
                    put("172.16.0.0/12")
                    put("192.168.0.0/16")
                    put("127.0.0.0/8")
                    put("::1/128")
                    put("fc00::/7")
                    put("fe80::/10")
                }
            })
            put("outboundTag", "direct")
        })
        if (settings.bypassIran) {
            rules.put(JSONObject().apply {
                put("type", "field")
                put("domain", JSONArray().apply {
                    if (hasGeoSite) put("geosite:category-ir")
                    put("domain:ir")
                })
                put("outboundTag", "direct")
            })
            if (hasGeoIp) {
                rules.put(JSONObject().apply {
                    put("type", "field")
                    put("ip", JSONArray().apply { put("geoip:ir") })
                    put("outboundTag", "direct")
                })
            }
        }

        // CRITICAL ANTI-LEAK & IPv6 STABILITY:
        // Use "AsIs" whenever no local IP-based GeoIP routing is required (including when IPv6 is enabled on IPv4-only ISPs!).
        // In "AsIs" mode, Xray forwards raw domain names straight inside the encrypted tunnel so the remote VPS resolves both A & AAAA!
        val needsIpResolutionForRouting = (settings.bypassIran && hasGeoIp) || hasCustomIpRules
        root.put("routing", JSONObject().apply {
            put("domainStrategy", if (needsIpResolutionForRouting) "IPIfNonMatch" else "AsIs")
            put("rules", rules)
        })

        return root.toString(2)
    }

    private fun appendCustomXrayRules(rules: JSONArray, rawList: String, outboundTag: String) {
        val tokens = rawList.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
        if (tokens.isEmpty()) return
        val domains = JSONArray()
        val ips = JSONArray()
        for (t in tokens) {
            val isIpOrCidr = t.startsWith("geoip:", true) ||
                t.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(/\\d{1,2})?$")) ||
                (t.contains(":") && !t.startsWith("domain:", true) && !t.startsWith("full:", true) && !t.startsWith("regexp:", true) && !t.startsWith("geosite:", true))
            if (isIpOrCidr) {
                ips.put(t)
            } else {
                val norm = if (t.contains(":")) t else "domain:$t"
                domains.put(norm)
            }
        }
        if (domains.length() > 0) {
            rules.put(JSONObject().apply {
                put("type", "field")
                put("domain", domains)
                put("outboundTag", outboundTag)
            })
        }
        if (ips.length() > 0) {
            rules.put(JSONObject().apply {
                put("type", "field")
                put("ip", ips)
                put("outboundTag", outboundTag)
            })
        }
    }

    private fun buildFragmentFreedomOutbound(tag: String, settings: AppSettingsState): JSONObject {
        return JSONObject().apply {
            put("tag", tag)
            put("protocol", "freedom")
            put("settings", JSONObject().apply {
                put("domainStrategy", if (settings.enableIpv6) "UseIPv4v6" else "UseIPv4")
                put("fragment", JSONObject().apply {
                    put("packets", settings.fragmentPackets.ifBlank { "tlshello" })
                    put("length", settings.fragmentLength.ifBlank { "10-20" })
                    put("interval", settings.fragmentInterval.ifBlank { "10-20" })
                })
            })
            put("streamSettings", JSONObject().apply {
                put("sockopt", JSONObject().apply {
                    put("tcpNoDelay", true)
                })
            })
        }
    }

    private fun buildSingleOutbound(
        cfg: ParsedConfig,
        tag: String,
        settings: AppSettingsState,
        dialerProxyTag: String?,
        wgLocalEndpointOverride: String?
    ): JSONObject {
        val proto = cfg.protocol.lowercase()
        if (proto == "serverless" || proto == "domainfronting") {
            return JSONObject().apply {
                put("tag", tag)
                put("protocol", "freedom")
                put("settings", JSONObject().apply {
                    put("domainStrategy", "UseIPv4")
                    put("fragment", JSONObject().apply {
                        put("packets", cfg.mode.ifBlank { "tlshello" })
                        put("length", cfg.path.removePrefix("/").ifBlank { "10-20" })
                        put("interval", cfg.serviceName.ifBlank { "10-20" })
                    })
                })
                put("streamSettings", JSONObject().apply {
                    put("sockopt", JSONObject().apply { put("tcpNoDelay", true) })
                })
            }
        }

        if (proto == "wireguard" || proto == "wg" || proto == "amneziawg" || proto == "awg") {
            return JSONObject().apply {
                put("tag", tag)
                put("protocol", "wireguard")
                put("settings", JSONObject().apply {
                    put("secretKey", ConfigParser.normalizeWgKey(cfg.uuid))
                    put("address", JSONArray().apply {
                        cfg.wgLocalAddress.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { put(it) }
                    })
                    put("mtu", cfg.wgMtu.coerceIn(1280, 1500))
                    put("noKernelTun", true)
                    put("peers", JSONArray().apply {
                        put(JSONObject().apply {
                            put("publicKey", ConfigParser.normalizeWgKey(cfg.publicKey))
                            if (cfg.wgPresharedKey.isNotBlank()) {
                                put("preSharedKey", ConfigParser.normalizeWgKey(cfg.wgPresharedKey))
                            }
                            val endpoint = wgLocalEndpointOverride?.takeIf { it.isNotBlank() } ?: run {
                                val hostPart = if (cfg.server.contains(":") && !cfg.server.startsWith("[")) "[${cfg.server}]" else cfg.server
                                "$hostPart:${cfg.port}"
                            }
                            put("endpoint", endpoint)
                            put("keepAlive", cfg.wgKeepAlive.coerceIn(10, 120))
                        })
                    })
                    if (cfg.wgReserved.isNotBlank()) {
                        val nums = cfg.wgReserved.split(",").mapNotNull { it.trim().toIntOrNull() }
                        if (nums.size == 3) {
                            put("reserved", JSONArray().apply { nums.forEach { put(it) } })
                        }
                    }
                })
            }
        }

        val outbound = JSONObject()
        outbound.put("tag", tag)

        when (proto) {
            "vmess" -> {
                outbound.put("protocol", "vmess")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    put("id", cfg.uuid)
                    put("security", cfg.encryption.ifBlank { "auto" })
                })
            }
            "trojan" -> {
                outbound.put("protocol", "trojan")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    put("password", cfg.uuid)
                })
            }
            "shadowsocks", "ss" -> {
                outbound.put("protocol", "shadowsocks")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    put("method", cfg.encryption.ifBlank { "chacha20-ietf-poly1305" })
                    put("password", cfg.uuid)
                })
            }
            "socks", "socks5" -> {
                outbound.put("protocol", "socks")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    if (cfg.uuid.isNotBlank()) {
                        put("user", cfg.uuid)
                        put("pass", cfg.encryption.takeUnless { it == "none" }.orEmpty())
                    }
                })
            }
            "http" -> {
                outbound.put("protocol", "http")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    if (cfg.uuid.isNotBlank()) {
                        put("user", cfg.uuid)
                        put("pass", cfg.encryption.takeUnless { it == "none" }.orEmpty())
                    }
                })
            }
            else -> {
                outbound.put("protocol", "vless")
                outbound.put("settings", JSONObject().apply {
                    put("address", cfg.server)
                    put("port", cfg.port)
                    put("id", cfg.uuid)
                    put("encryption", cfg.encryption.ifBlank { "none" })
                    if (cfg.flow.isNotBlank()) put("flow", cfg.flow)
                })
            }
        }

        // Stream Settings
        val net = cfg.networkType.lowercase().ifBlank { "tcp" }
        val rawSec = cfg.security.lowercase().ifBlank { "none" }
        val sec = if (proto == "trojan" && rawSec == "none") "tls" else rawSec
        val stream = JSONObject()
        stream.put("network", if (net == "xhttp" || net == "splithttp") "xhttp" else net)
        stream.put("security", sec)

        when (net) {
            "ws" -> {
                stream.put("wsSettings", JSONObject().apply {
                    put("path", cfg.path.ifBlank { "/" })
                    if (cfg.host.isNotBlank()) {
                        put("headers", JSONObject().apply { put("Host", cfg.host) })
                    }
                })
            }
            "grpc" -> {
                stream.put("grpcSettings", JSONObject().apply {
                    put("serviceName", cfg.serviceName)
                    put("multiMode", cfg.mode.equals("multi", true))
                })
            }
            "httpupgrade" -> {
                stream.put("httpupgradeSettings", JSONObject().apply {
                    put("path", cfg.path.ifBlank { "/" })
                    if (cfg.host.isNotBlank()) put("host", cfg.host)
                })
            }
            "xhttp", "splithttp" -> {
                stream.put("xhttpSettings", JSONObject().apply {
                    put("path", cfg.path.ifBlank { "/" })
                    if (cfg.host.isNotBlank()) put("host", cfg.host)
                    if (cfg.mode.isNotBlank()) put("mode", cfg.mode)
                })
            }
            "tcp" -> {
                if (cfg.tcpHeaderType.equals("http", true)) {
                    stream.put("tcpSettings", JSONObject().apply {
                        put("header", JSONObject().apply {
                            put("type", "http")
                            put("request", JSONObject().apply {
                                put("path", JSONArray().apply { put(cfg.path.ifBlank { "/" }) })
                                if (cfg.host.isNotBlank()) {
                                    put("headers", JSONObject().apply {
                                        put("Host", JSONArray().apply { put(cfg.host) })
                                    })
                                }
                            })
                        })
                    })
                }
            }
        }

        if (sec == "tls") {
            stream.put("tlsSettings", JSONObject().apply {
                val sni = cfg.sni.ifBlank { cfg.host.ifBlank { cfg.server } }
                if (sni.isNotBlank()) put("serverName", sni)
                put("fingerprint", cfg.fingerPrint.ifBlank { "chrome" })
                if (cfg.alpn.isNotBlank()) {
                    put("alpn", JSONArray().apply {
                        cfg.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { put(it) }
                    })
                }
                if (cfg.ech.isNotBlank()) {
                    put("echConfigList", cfg.ech)
                }
                if (cfg.allowInsecure) put("allowInsecure", true)
            })
        } else if (sec == "reality") {
            stream.put("realitySettings", JSONObject().apply {
                put("serverName", cfg.sni.ifBlank { cfg.host })
                put("fingerprint", cfg.fingerPrint.ifBlank { "chrome" })
                put("publicKey", cfg.publicKey)
                put("shortId", cfg.shortId)
                put("spiderX", cfg.spiderX.ifBlank { "/" })
            })
        }

        if (cfg.finalMaskJson.trim().startsWith("{")) {
            runCatching { stream.put("finalmask", JSONObject(cfg.finalMaskJson.trim())) }
        }

        stream.put("sockopt", JSONObject().apply {
            put("tcpNoDelay", true)
            if (!dialerProxyTag.isNullOrBlank()) {
                put("dialerProxy", dialerProxyTag)
            }
        })
        outbound.put("streamSettings", stream)

        if (settings.enableMux && cfg.flow.isBlank() && net != "xhttp") {
            val quicPolicy = settings.muxQuicPolicy.lowercase().takeIf { it in setOf("reject", "skip", "allow") } ?: "reject"
            outbound.put("mux", JSONObject().apply {
                put("enabled", true)
                put("concurrency", settings.muxConcurrency.coerceIn(1, 64))
                put("xudpConcurrency", 16)
                put("xudpProxyUDP443", quicPolicy)
            })
        }

        return outbound
    }
}
