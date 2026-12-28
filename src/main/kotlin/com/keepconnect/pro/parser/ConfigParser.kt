package com.keepconnect.pro.parser

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.GZIPInputStream

data class ParsedConfig(
    var protocol: String = "vless",
    var name: String = "",
    var server: String = "",
    var port: Int = 443,
    var uuid: String = "",
    var encryption: String = "none",
    var flow: String = "",
    var networkType: String = "tcp",
    var security: String = "none",
    var path: String = "",
    var host: String = "",
    var sni: String = "",
    var alpn: String = "",
    var fingerPrint: String = "chrome",
    var allowInsecure: Boolean = false,
    var publicKey: String = "",
    var shortId: String = "",
    var spiderX: String = "",
    var serviceName: String = "",
    var mode: String = "",
    var ech: String = "",
    var tcpHeaderType: String = "none",
    var wgLocalAddress: String = "172.16.0.2/32",
    var wgReserved: String = "",
    var wgPresharedKey: String = "",
    var wgMtu: Int = 1380,
    var wgKeepAlive: Int = 25,
    var awgJc: Int = 0,
    var awgJmin: Int = 0,
    var awgJmax: Int = 0,
    var awgS1: Int = 0,
    var awgS2: Int = 0,
    var awgH1: Long = 1L,
    var awgH2: Long = 2L,
    var awgH3: Long = 3L,
    var awgH4: Long = 4L,
    var hy2Obfs: String = "",
    var hy2ObfsPassword: String = "",
    var hy2PortHopping: String = "",
    var hy2UpMbps: Int = 100,
    var hy2DownMbps: Int = 100,
    var chainProxyUri: String = "",
    var finalMaskJson: String = "",
    var dialMode: String = "",
    var tcpUserTimeout: Int = 0,
    var aetherTorMode: String = "off",
    var aetherTorBridgeMode: String = "auto",
    var aetherTorBridges: String = "",
    var aetherTorRelays: String = "auto",
    var aetherTorRelayPorts: String = "web",
    var aetherTorCountry: String = "",
    var aetherTorDirectSecs: Int = 0,
    var aetherIpVersion: String = "IPv4",
    var aetherScanMode: String = "Normal",
    var aetherObscurity: String = "Automatic",
    var aetherInnerKey: String = "",
    var aetherInnerEndpoint: String = "",
    var aetherFragment: Boolean = true,
    var aetherFragmentSize: String = "",
    var aetherFragmentDelay: String = "",
    var aetherEch: Boolean = false,
    var aetherEchDns: String = "",
    var aetherEchDomain: String = "",
    var aetherExitLoc: String = "",
    var aetherDns: String = "",
    var aetherCommand: String = "",
    var aetherOpener: String = "auto",
    var aetherHandshakeVia: String = "",
    var aetherNat64: String = "",
    var aetherTeamOrg: String = "",
    var aetherTeamToken: String = "",
    var aetherTeamId: String = "",
    var aetherTeamSecret: String = "",
    var aetherPsiphonMode: String = "off",
    var aetherPsiphonTransport: String = "auto",
    var aetherPsiphonTactics: String = "auto",
    var aetherPsiphonBundled: Boolean = true,
    var aetherPsiphonFrontingIps: String = "",
    var aetherPsiphonCdnLists: String = "",
    var aetherPsiphonCdnSni: String = "",
    var ovpnRawProfile: String = "",
    var rawJsonConfig: String = ""
) {
    fun toUriString(): String {
        if (rawJsonConfig.isNotBlank()) return rawJsonConfig
        if (ovpnRawProfile.isNotBlank()) return ovpnRawProfile
        val proto = protocol.lowercase().trim()
        val hostFmt = if (server.contains(":") && !server.startsWith("[")) "[$server]" else server.trim()
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val remark = if (name.isNotBlank()) "#${enc(name.trim()).replace("+", "%20")}" else ""

        return when (proto) {
            "vmess" -> {
                val obj = JSONObject().apply {
                    put("v", "2")
                    put("ps", name.ifBlank { "VMess-$server" })
                    put("add", server.trim())
                    put("port", port.toString())
                    put("id", uuid.trim())
                    put("aid", "0")
                    put("scy", encryption.takeIf { it.isNotBlank() && it != "none" } ?: "auto")
                    put("net", networkType.ifBlank { "tcp" })
                    put("type", tcpHeaderType.ifBlank { "none" })
                    put("host", host.trim())
                    put("path", path.trim())
                    put("tls", if (security.equals("tls", true)) "tls" else "")
                    put("sni", sni.trim())
                    put("alpn", alpn.trim())
                    put("fp", fingerPrint.ifBlank { "chrome" })
                    if (ech.isNotBlank()) put("ech", ech.trim())
                    if (allowInsecure) put("allowInsecure", true)
                    if (finalMaskJson.isNotBlank()) put("fm", finalMaskJson.trim())
                }
                "vmess://" + Base64.getEncoder().encodeToString(obj.toString().toByteArray(Charsets.UTF_8))
            }
            "shadowsocks", "ss" -> {
                val method = encryption.takeIf { it.isNotBlank() && it != "none" } ?: "chacha20-ietf-poly1305"
                val userB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("$method:${uuid.trim()}".toByteArray(Charsets.UTF_8))
                "ss://$userB64@$hostFmt:$port$remark"
            }
            "hysteria2", "hy2" -> {
                val params = mutableListOf<String>()
                if (sni.isNotBlank()) params.add("sni=${enc(sni)}")
                if (alpn.isNotBlank()) params.add("alpn=${enc(alpn)}")
                if (ech.isNotBlank()) params.add("ech=${enc(ech)}")
                if (allowInsecure) params.add("insecure=1")
                if (hy2Obfs.isNotBlank() && hy2Obfs != "none") {
                    params.add("obfs=${enc(hy2Obfs)}")
                    if (hy2ObfsPassword.isNotBlank()) params.add("obfs-password=${enc(hy2ObfsPassword)}")
                }
                if (hy2PortHopping.isNotBlank()) params.add("mport=${enc(hy2PortHopping)}")
                if (hy2UpMbps > 0 && hy2UpMbps != 100) params.add("upmbps=$hy2UpMbps")
                if (hy2DownMbps > 0 && hy2DownMbps != 100) params.add("downmbps=$hy2DownMbps")
                val q = if (params.isNotEmpty()) "?${params.joinToString("&")}" else ""
                "hysteria2://${enc(uuid.trim())}@$hostFmt:$port$q$remark"
            }
            "tuic", "tuicv5" -> {
                val pass = hy2ObfsPassword.ifBlank { if (encryption != "none") encryption else "" }
                val params = mutableListOf<String>()
                if (sni.isNotBlank()) params.add("sni=${enc(sni)}")
                params.add("alpn=${enc(alpn.ifBlank { "h3" })}")
                params.add("congestion_control=${enc(mode.ifBlank { "bbr" })}")
                if (serviceName.isNotBlank()) params.add("udp_relay_mode=${enc(serviceName)}")
                if (ech.isNotBlank()) params.add("ech=${enc(ech)}")
                if (allowInsecure) params.add("allow_insecure=1")
                "tuic://${enc(uuid.trim())}:${enc(pass)}@$hostFmt:$port?${params.joinToString("&")}$remark"
            }
            "wireguard", "wg", "amneziawg", "awg" -> {
                val scheme = if (proto == "amneziawg" || proto == "awg" || awgJc > 0) "awg" else "wireguard"
                val params = mutableListOf<String>()
                if (publicKey.isNotBlank()) params.add("publickey=${enc(publicKey)}")
                if (wgPresharedKey.isNotBlank()) params.add("presharedkey=${enc(wgPresharedKey)}")
                if (wgLocalAddress.isNotBlank()) params.add("address=${enc(wgLocalAddress)}")
                if (wgReserved.isNotBlank()) params.add("reserved=${enc(wgReserved)}")
                params.add("mtu=$wgMtu")
                if (wgKeepAlive in 5..300) params.add("keepalive=$wgKeepAlive")
                if (awgJc > 0) {
                    params.add("jc=$awgJc")
                    params.add("jmin=$awgJmin")
                    params.add("jmax=$awgJmax")
                    params.add("s1=$awgS1")
                    params.add("s2=$awgS2")
                    params.add("h1=$awgH1")
                    params.add("h2=$awgH2")
                    params.add("h3=$awgH3")
                    params.add("h4=$awgH4")
                }
                "$scheme://${enc(uuid.trim())}@$hostFmt:$port?${params.joinToString("&")}$remark"
            }
            "ssh" -> {
                val auth = if (encryption.isNotBlank() && encryption != "none") {
                    "${enc(uuid.ifBlank { "root" })}:${enc(encryption)}"
                } else enc(uuid.ifBlank { "root" })
                val q = if (publicKey.isNotBlank()) "?key=${enc(publicKey)}" else ""
                "ssh://$auth@$hostFmt:$port$q$remark"
            }
            "psiphon", "psiphon-only" -> {
                val cc = spiderX.ifBlank { "AL" }.uppercase()
                val params = mutableListOf("country=${enc(cc)}", "psiphon=psiphon-only")
                if (aetherPsiphonTransport.isNotBlank()) params.add("psiphon_mode=${enc(aetherPsiphonTransport.trim().lowercase())}")
                if (aetherPsiphonTactics.isNotBlank() && aetherPsiphonTactics != "auto") params.add("psiphon_tactics=${enc(aetherPsiphonTactics.trim().lowercase())}")
                params.add("bundled=${if (aetherPsiphonBundled) "1" else "0"}")
                if (aetherPsiphonCdnLists.isNotBlank()) params.add("cdn_lists=${enc(aetherPsiphonCdnLists.trim())}")
                if (aetherPsiphonFrontingIps.isNotBlank()) params.add("fronting_ips=${enc(aetherPsiphonFrontingIps.trim())}")
                if (aetherPsiphonCdnSni.isNotBlank()) params.add("cdn_sni=${enc(aetherPsiphonCdnSni.trim())}")
                "psiphon-only://auto@auto:0?${params.joinToString("&")}$remark"
            }
            "firefoxvpn", "fxvpn", "ffvpn" -> {
                val cc = spiderX.ifBlank { "REC" }.uppercase()
                val params = mutableListOf("country=${enc(cc)}", "transport=${enc(mode.ifBlank { "h2" })}")
                if (serviceName.isNotBlank()) params.add("city=${enc(serviceName)}")
                if (host.isNotBlank()) params.add("edge=${enc(host)}")
                if (allowInsecure) params.add("frag=sni")
                "firefoxvpn://$cc@${hostFmt.ifBlank { "p.m1.fastly-masque.net" }}:${port.takeIf { it in 1..65535 } ?: 2499}?${params.joinToString("&")}$remark"
            }
            "serverless" -> {
                val pkt = mode.ifBlank { "tlshello" }
                val len = path.ifBlank { "10-20" }
                val ivl = serviceName.ifBlank { "10-20" }
                val params = mutableListOf(
                    "mode=${enc(pkt)}",
                    "length=${enc(len)}",
                    "interval=${enc(ivl)}"
                )
                if (host.isNotBlank()) params.add("doh=${enc(host.trim())}")
                if (sni.isNotBlank()) params.add("sni=${enc(sni.trim())}")
                if (dialMode.isNotBlank()) params.add("engine=${enc(dialMode.trim().lowercase())}")
                "serverless://anti-dpi@${hostFmt.ifBlank { "162.159.135.42" }}:$port?${params.joinToString("&")}$remark"
            }
            "aether", "gool", "tor-only", "aether-tor", "warp-tor", "masque", "masque-h2", "masque-http2", "warp-masque", "warp", "warp-psiphon", "psiphon", "cfon", "oblivion", "psiphon-only" -> {
                val encSecret = enc(uuid.trim().ifBlank { "auto" })
                val rawSrvClean = server.trim().removeSurrounding("[", "]")
                val aetherHost = when {
                    rawSrvClean.isBlank() || rawSrvClean.equals("auto", ignoreCase = true) -> "auto"
                    rawSrvClean.contains(":") -> "[$rawSrvClean]"
                    else -> rawSrvClean
                }
                val aetherPort = if (aetherHost == "auto" || port <= 0) 0 else port.coerceIn(1, 65535)
                val params = mutableListOf<String>()
                if (wgLocalAddress.isNotBlank()) params.add("address=${enc(wgLocalAddress.trim())}")
                if (publicKey.isNotBlank()) params.add("publickey=${enc(publicKey.trim())}")
                if (wgReserved.isNotBlank()) params.add("reserved=${enc(wgReserved.trim())}")
                if (wgMtu in 1280..1500) params.add("mtu=$wgMtu")
                params.add("mode=${enc(mode.trim().ifBlank { "masque-h2" })}")
                params.add("scan_mode=${enc(aetherScanMode.trim().ifBlank { "Normal" })}")
                params.add("obscurity=${enc(aetherObscurity.trim().ifBlank { "Automatic" })}")
                params.add("ip_ver=${enc(aetherIpVersion.trim().ifBlank { "IPv4" })}")
                val innerK = aetherInnerKey.trim().ifBlank { hy2ObfsPassword.trim() }
                if (innerK.isNotBlank()) params.add("inner_key=${enc(innerK)}")
                if (aetherInnerEndpoint.isNotBlank()) params.add("inner=${enc(aetherInnerEndpoint.trim())}")
                if (sni.isNotBlank()) params.add("sni=${enc(sni.trim())}")
                if (alpn.isNotBlank()) params.add("alpn=${enc(alpn.trim())}")
                if (fingerPrint.isNotBlank()) params.add("fp=${enc(fingerPrint.trim())}")
                params.add("fragment=${if (aetherFragment) "1" else "0"}")
                if (aetherFragmentSize.isNotBlank()) params.add("fragment_size=${enc(aetherFragmentSize.trim())}")
                if (aetherFragmentDelay.isNotBlank()) params.add("fragment_delay=${enc(aetherFragmentDelay.trim())}")
                if (aetherEch) {
                    params.add("ech=1")
                    if (aetherEchDns.isNotBlank()) params.add("ech_dns=${enc(aetherEchDns.trim())}")
                    if (aetherEchDomain.isNotBlank()) params.add("ech_domain=${enc(aetherEchDomain.trim())}")
                }
                if (aetherExitLoc.isNotBlank()) params.add("exit_loc=${enc(aetherExitLoc.trim().uppercase())}")
                if (aetherDns.isNotBlank()) params.add("dns=${enc(aetherDns.trim())}")
                if (aetherOpener.isNotBlank() && !aetherOpener.equals("auto", true)) params.add("opener=${enc(aetherOpener.trim().lowercase())}")
                if (aetherHandshakeVia.isNotBlank()) params.add("handshake_via=${enc(aetherHandshakeVia.trim().uppercase())}")
                if (aetherNat64.isNotBlank() && !aetherNat64.equals("auto", true)) params.add("nat64=${enc(aetherNat64.trim())}")
                if (aetherTeamOrg.isNotBlank()) params.add("team_org=${enc(aetherTeamOrg.trim())}")
                if (aetherTeamToken.isNotBlank()) params.add("team_token=${enc(aetherTeamToken.trim())}")
                if (aetherTeamId.isNotBlank()) params.add("team_id=${enc(aetherTeamId.trim())}")
                if (aetherTeamSecret.isNotBlank()) params.add("team_secret=${enc(aetherTeamSecret.trim())}")
                if (aetherCommand.isNotBlank()) params.add("cmd=${enc(aetherCommand.trim())}")
                if (spiderX.isNotBlank()) params.add("country=${enc(spiderX.trim().uppercase())}")
                if (aetherPsiphonMode.isNotBlank() && !aetherPsiphonMode.equals("off", true) || aetherHandshakeVia.isNotBlank()) {
                    if (aetherPsiphonMode.isNotBlank() && !aetherPsiphonMode.equals("off", true)) {
                        params.add("psiphon=${enc(aetherPsiphonMode.trim().lowercase())}")
                    }
                    params.add("psiphon_mode=${enc(aetherPsiphonTransport.trim().ifBlank { "auto" })}")
                    if (aetherPsiphonTactics.isNotBlank() && !aetherPsiphonTactics.equals("auto", true)) {
                        params.add("psiphon_tactics=${enc(aetherPsiphonTactics.trim().lowercase())}")
                    }
                    params.add("bundled=${if (aetherPsiphonBundled) "1" else "0"}")
                    if (aetherPsiphonFrontingIps.isNotBlank()) params.add("fronting_ips=${enc(aetherPsiphonFrontingIps.trim())}")
                    if (aetherPsiphonCdnLists.isNotBlank()) params.add("cdn_lists=${enc(aetherPsiphonCdnLists.trim())}")
                    if (aetherPsiphonCdnSni.isNotBlank()) params.add("cdn_sni=${enc(aetherPsiphonCdnSni.trim())}")
                }
                if (aetherTorMode.isNotBlank() && !aetherTorMode.equals("off", true)) params.add("tor_mode=${enc(aetherTorMode.trim().lowercase())}")
                if (aetherTorBridgeMode.isNotBlank() && !aetherTorBridgeMode.equals("auto", true)) params.add("tor_bridges=${enc(aetherTorBridgeMode.trim().lowercase())}")
                if (aetherTorRelays.isNotBlank() && !aetherTorRelays.equals("auto", true)) params.add("tor_relays=${enc(aetherTorRelays.trim().lowercase())}")
                if (aetherTorRelayPorts.isNotBlank() && !aetherTorRelayPorts.equals("web", true)) params.add("tor_relay_ports=${enc(aetherTorRelayPorts.trim().lowercase())}")
                if (aetherTorCountry.isNotBlank()) params.add("tor_country=${enc(aetherTorCountry.trim().lowercase())}")
                if (aetherTorDirectSecs > 0) params.add("tor_direct_secs=$aetherTorDirectSecs")
                if (aetherTorBridges.isNotBlank()) params.add("tor_bridge_lines=${enc(aetherTorBridges.trim())}")
                if (finalMaskJson.isNotBlank()) params.add("fm=${enc(finalMaskJson.trim())}")
                if (dialMode.isNotBlank()) params.add("dm=${enc(dialMode.trim())}")
                if (tcpUserTimeout > 0) params.add("tut=$tcpUserTimeout")
                if (chainProxyUri.isNotBlank()) params.add("chain=${enc(chainProxyUri.trim())}")
                val q = if (params.isNotEmpty()) "?${params.joinToString("&")}" else ""
                val schemeOut = if (proto == "warp" && aetherPsiphonMode == "off" && aetherTorMode == "off") "warp" else "aether"
                "$schemeOut://$encSecret@$aetherHost:$aetherPort$q$remark"
            }
            "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar",
            "masterdns", "masterdnsvpn", "mdns",
            "vaydns", "slipnet", "slipnet-enc",
            "slipstream",
            "dnstt", "dnst", "slowdns", "noizdns", "dns" -> {
                val scheme = when (proto) {
                    "cottendns", "whitedns", "soar", "storm", "sdns" -> "stormdns"
                    "masterdnsvpn", "mdns" -> "masterdns"
                    "dnst", "noizdns", "slowdns", "dns" -> "dnstt"
                    "slipnet", "slipnet-enc" -> "vaydns"
                    else -> proto
                }
                val rawKey = publicKey.ifBlank { uuid }.trim()
                val isDummy = rawKey.isBlank() || rawKey.equals(scheme, true) || rawKey.equals(proto, true) ||
                    rawKey.equals("masterdns", true) || rawKey.equals("stormdns", true) || rawKey.equals("none", true)
                val keyPart = if (isDummy) "" else rawKey
                val userPrefix = if (keyPart.isNotEmpty()) "${enc(keyPart)}@" else ""
                val params = mutableListOf<String>()
                if (keyPart.isNotEmpty()) {
                    val keyParam = if (scheme in setOf("masterdns", "stormdns")) "mkey" else "pubkey"
                    params.add("$keyParam=${enc(keyPart)}")
                }
                val resClean = host.trim().ifBlank { "8.8.8.8:53,1.1.1.1:53" }
                params.add("resolver=${enc(resClean)}")
                val defaultEnc = if (scheme in setOf("stormdns", "masterdns", "vaydns")) "1" else "5"
                params.add("enc=${enc(encryption.ifBlank { defaultEnc })}")
                val defaultRtype = if (scheme in setOf("stormdns", "masterdns")) "ns" else "txt"
                params.add("rtype=${enc(serviceName.ifBlank { defaultRtype })}")
                val dnsMode = mode.ifBlank {
                    when {
                        resClean.startsWith("https://", true) -> "doh"
                        resClean.startsWith("tls://", true) -> "dot"
                        else -> "udp"
                    }
                }
                params.add("mode=${enc(dnsMode)}")
                "$scheme://$userPrefix$hostFmt:${port.takeIf { it in 1..65535 } ?: 53}?${params.joinToString("&")}$remark"
            }
            "socks", "socks5", "http" -> {
                val scheme = if (proto == "http") "http" else "socks"
                val auth = if (uuid.isNotBlank()) "${enc(uuid)}:${enc(encryption.takeUnless { it == "none" }.orEmpty())}@" else ""
                "$scheme://$auth$hostFmt:$port$remark"
            }
            else -> {
                val p = if (proto == "trojan") "trojan" else "vless"
                val params = mutableListOf<String>()
                params.add("type=${networkType.ifBlank { "tcp" }}")
                params.add("security=${security.ifBlank { "none" }}")
                if (p == "vless" && encryption.isNotBlank()) params.add("encryption=${enc(encryption)}")
                if (path.isNotBlank()) params.add("path=${enc(path)}")
                if (host.isNotBlank()) params.add("host=${enc(host)}")
                if (sni.isNotBlank()) params.add("sni=${enc(sni)}")
                if (alpn.isNotBlank()) params.add("alpn=${enc(alpn)}")
                if (fingerPrint.isNotBlank()) params.add("fp=${enc(fingerPrint)}")
                if (flow.isNotBlank()) params.add("flow=${enc(flow)}")
                if (publicKey.isNotBlank()) params.add("pbk=${enc(publicKey)}")
                if (shortId.isNotBlank()) params.add("sid=${enc(shortId)}")
                if (spiderX.isNotBlank()) params.add("spx=${enc(spiderX)}")
                if (serviceName.isNotBlank()) params.add("serviceName=${enc(serviceName)}")
                if (mode.isNotBlank()) params.add("mode=${enc(mode)}")
                if (tcpHeaderType.isNotBlank() && tcpHeaderType != "none") params.add("headerType=${enc(tcpHeaderType)}")
                if (ech.isNotBlank()) params.add("ech=${enc(ech)}")
                if (allowInsecure) params.add("allowInsecure=1")
                if (finalMaskJson.isNotBlank()) params.add("fm=${enc(finalMaskJson)}")
                "$p://${enc(uuid.trim())}@$hostFmt:$port?${params.joinToString("&")}$remark"
            }
        }
    }
}

object ConfigParser {

    private val URI_SCHEME_REGEX = Regex(
        """(?:vless|vmess|trojan|hysteria2|hy2|tuic|tuicv5|ss|shadowsocks|wireguard|wg|amneziawg|awg|vpn|ssh|openvpn|ovpn|firefoxvpn|fxvpn|riseupvpn|serverless|domainfronting|warp|masque|masque-h2|masque-http2|warp-masque|warp-psiphon|psiphon|cfon|oblivion|psiphon-only|aether|gool|tor-only|aether-tor|warp-tor|stormdns|storm|sdns|cottendns|whitedns|soar|masterdns|masterdnsvpn|mdns|dnstt|dnst|slowdns|noizdns|vaydns|slipnet|slipnet-enc|slipstream|socks|socks5|http)://[^\s"'<>`]+""",
        RegexOption.IGNORE_CASE
    )

    fun decodeUrl(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        } catch (_: Throwable) {
            value
        }
    }

    fun decodeBase64Flexible(input: String): String? {
        val clean = input.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace("\t", "")
            .replace(" ", "")
        if (clean.length < 4) return null
        val std = clean.replace('-', '+').replace('_', '/').trimEnd('=')
        val padded = when (std.length % 4) {
            2 -> "$std=="
            3 -> "$std="
            0 -> std
            else -> return null
        }
        return try {
            val bytes = Base64.getDecoder().decode(padded)
            if (bytes.size > 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
                GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).readText()
            } else {
                String(bytes, Charsets.UTF_8)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun normalizeWgKey(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var s = decodeUrl(raw.trim()).replace("\r", "").replace("\n", "").trim()
        if (s.length == 64 && s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            val bytes = ByteArray(32) { idx -> s.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
            return Base64.getEncoder().encodeToString(bytes)
        }
        s = s.replace(' ', '+').replace('-', '+').replace('_', '/').trimEnd('=')
        val padded = when (s.length % 4) {
            2 -> "$s=="
            3 -> "$s="
            0 -> s
            else -> return ""
        }
        return try {
            val bytes = Base64.getDecoder().decode(padded)
            if (bytes.size == 32) Base64.getEncoder().encodeToString(bytes) else ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun extractAllConfigsFromText(rawBlob: String): List<String> {
        val trimmed = rawBlob.trim()
        if (trimmed.isEmpty()) return emptyList()

        // 1. Raw JSON config (Xray, Sing-box, or WhiteDNS/StormDNS/MasterDNS/VayDNS JSON/TOML)
        if (isDnsTunnelTomlOrJson(trimmed)) {
            return listOf(trimmed)
        }
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            if (AmneziaConfigDecoder.isAmneziaJson(trimmed)) {
                return listOf(AmneziaConfigDecoder.normalizeInput(trimmed))
            }
            if (trimmed.contains("\"outbounds\"")) {
                return listOf(trimmed)
            }
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.contains("\"outbounds\"")) {
            val arr = runCatching { org.json.JSONArray(trimmed) }.getOrNull()
            if (arr != null) {
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.toString()?.let { list.add(it) }
                }
                if (list.isNotEmpty()) return list
            }
        }

        // 2. WireGuard INI or OpenVPN .ovpn profile
        if (trimmed.contains("[Interface]", ignoreCase = true) && trimmed.contains("[Peer]", ignoreCase = true)) {
            return listOf(AmneziaConfigDecoder.convertWgIniToUri(trimmed))
        }
        if (trimmed.contains("remote ") && (trimmed.contains("<ca>") || trimmed.contains("dev tun") || trimmed.contains("dev tap") || trimmed.contains("<tls-crypt>"))) {
            return listOf(trimmed)
        }

        // 3. Extract direct URI matches
        val found = LinkedHashSet<String>()
        URI_SCHEME_REGEX.findAll(trimmed).forEach { match ->
            val candidate = AmneziaConfigDecoder.normalizeInput(match.value.trim())
            if (parse(candidate) != null) {
                found.add(candidate)
            }
        }
        if (found.isNotEmpty()) return found.toList()

        // 4. Base64-encoded subscription payload
        val decoded = decodeBase64Flexible(trimmed)
        if (!decoded.isNullOrBlank() && decoded != trimmed) {
            URI_SCHEME_REGEX.findAll(decoded).forEach { match ->
                val candidate = AmneziaConfigDecoder.normalizeInput(match.value.trim())
                if (parse(candidate) != null) {
                    found.add(candidate)
                }
            }
            if (found.isEmpty()) {
                decoded.lines()
                    .map { it.trim() }
                    .filter { it.contains("://") }
                    .forEach { line ->
                        val norm = AmneziaConfigDecoder.normalizeInput(line)
                        if (parse(norm) != null) found.add(norm)
                    }
            }
        }
        return found.toList()
    }

    fun parse(rawInput: String): ParsedConfig? {
        val normalized = AmneziaConfigDecoder.normalizeInput(rawInput).trim()
        if (normalized.isEmpty()) return null

        // DNS Tunnel JSON or TOML (WhiteDNS / StormDNS / MasterDNS / VayDNS / Slipstream / DNSTT)
        if (isDnsTunnelTomlOrJson(normalized)) {
            return parseDnsTunnelTomlOrJson(normalized)
        }

        // Raw Xray / Sing-box JSON
        if (normalized.startsWith("{") && normalized.endsWith("}") && normalized.contains("\"outbounds\"")) {
            return parseRawJsonConfig(normalized)
        }

        // WireGuard INI
        if (normalized.contains("[Interface]", ignoreCase = true) && normalized.contains("[Peer]", ignoreCase = true)) {
            val uri = AmneziaConfigDecoder.convertWgIniToUri(normalized)
            return parse(uri)
        }

        // OpenVPN .ovpn
        if (normalized.contains("remote ") && (normalized.contains("<ca>") || normalized.contains("dev tun") || normalized.contains("dev tap") || normalized.contains("<tls-crypt>"))) {
            return parseOpenVpnProfile(normalized)
        }

        if (!normalized.contains("://")) {
            val b64 = decodeBase64Flexible(normalized)
            if (!b64.isNullOrBlank() && b64.contains("://")) {
                return parse(b64.lines().first { it.contains("://") })
            }
            return null
        }

        val scheme = normalized.substringBefore("://").lowercase().trim()
        return when (scheme) {
            "vmess" -> parseVmess(normalized)
            "vless", "trojan" -> parseVlessOrTrojan(normalized, scheme)
            "ss", "shadowsocks" -> parseShadowsocks(normalized)
            "hysteria2", "hy2" -> parseHysteria2(normalized)
            "tuic", "tuicv5" -> parseTuic(normalized)
            "wireguard", "wg", "amneziawg", "awg" -> parseWireGuardOrAwg(normalized, scheme)
            "openvpn", "ovpn" -> parseOpenVpnUri(normalized)
            "ssh" -> parseSsh(normalized)
            "firefoxvpn", "fxvpn", "ffvpn" -> parseFirefoxVpn(normalized)
            "riseupvpn" -> parseRiseupVpn(normalized)
            "serverless", "iran-serverless", "domainfronting", "df" -> parseServerless(normalized, scheme)
            "warp", "masque", "masque-h2", "masque-http2", "warp-masque", "warp-psiphon", "psiphon", "cfon", "oblivion", "psiphon-only", "aether", "gool", "tor-only", "aether-tor", "warp-tor" -> parseWarpOrAether(normalized, scheme)
            "stormdns", "storm", "sdns", "cottendns", "whitedns", "soar",
            "masterdns", "masterdnsvpn", "mdns",
            "dnstt", "dnst", "slowdns", "noizdns", "dns",
            "vaydns", "slipnet", "slipnet-enc",
            "slipstream" -> parseDnsTunnel(normalized, scheme)
            "socks", "socks5", "http" -> parseSocksOrHttp(normalized, scheme)
            else -> null
        }
    }

    private fun parseRawJsonConfig(jsonText: String): ParsedConfig? {
        return try {
            val root = JSONObject(jsonText)
            val remarks = root.optString("remarks", "").trim()
            val outbounds = root.optJSONArray("outbounds") ?: return null
            var host = "json-outbound"
            var port = 443
            var proto = "json"
            for (i in 0 until outbounds.length()) {
                val ob = outbounds.optJSONObject(i) ?: continue
                val p = ob.optString("protocol", ob.optString("type", "")).lowercase()
                if (p in setOf("direct", "freedom", "block", "blackhole", "dns")) continue
                proto = p.ifBlank { "json" }
                host = ob.optString("server", "").ifBlank {
                    val settings = ob.optJSONObject("settings")
                    settings?.optJSONArray("vnext")?.optJSONObject(0)?.optString("address", "")
                        ?.ifBlank { null }
                        ?: settings?.optJSONArray("servers")?.optJSONObject(0)?.optString("address", "")
                        ?: "json-config"
                }
                port = ob.optInt("server_port", 0).takeIf { it > 0 }
                    ?: ob.optJSONObject("settings")?.optJSONArray("vnext")?.optJSONObject(0)?.optInt("port", 443)
                    ?: 443
                break
            }
            ParsedConfig(
                protocol = proto,
                name = remarks.ifBlank { "Custom JSON ($proto)" },
                server = host,
                port = port,
                rawJsonConfig = jsonText
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseOpenVpnUri(uri: String): ParsedConfig? {
        val afterScheme = uri.substringAfter("://")
        val remark = if (afterScheme.contains("#")) decodeUrl(afterScheme.substringAfter("#")).trim() else ""
        val body = afterScheme.substringBefore("#").substringBefore("?").trim()
        val decoded = decodeBase64Flexible(body) ?: return null
        if (!decoded.contains("remote ", ignoreCase = true)) return null
        val parsed = parseOpenVpnProfile(decoded)
        if (remark.isNotBlank()) parsed.name = remark
        return parsed
    }

    private fun parseOpenVpnProfile(ovpn: String): ParsedConfig {
        var host = "openvpn"
        var port = 1194
        var proto = "udp"
        var explicitName = ""
        for (line in ovpn.lines()) {
            val rawTrim = line.trim()
            if (explicitName.isBlank() && (rawTrim.startsWith("# name:", true) || rawTrim.startsWith("#name:", true))) {
                explicitName = rawTrim.substringAfter(":").trim()
            }
            val clean = rawTrim.substringBefore("#").substringBefore(";").trim()
            if (clean.startsWith("remote ", ignoreCase = true)) {
                val parts = clean.split(Regex("\\s+"))
                if (parts.size >= 2) host = parts[1]
                if (parts.size >= 3) port = parts[2].toIntOrNull() ?: 1194
                if (parts.size >= 4) proto = if (parts[3].startsWith("tcp", true)) "tcp" else "udp"
            } else if (clean.startsWith("proto ", ignoreCase = true)) {
                val pVal = clean.substringAfter(" ").trim().lowercase()
                proto = if (pVal.startsWith("tcp")) "tcp" else "udp"
            }
        }
        return ParsedConfig(
            protocol = "openvpn",
            name = explicitName.ifBlank { "OpenVPN ($host:$port/${proto.uppercase()})" },
            server = host,
            port = port,
            mode = proto,
            ovpnRawProfile = ovpn
        )
    }

    private fun splitUriParts(uri: String, defaultPort: Int): Quadruple {
        val afterScheme = uri.substringAfter("://")
        val remarkRaw = if (afterScheme.contains("#")) afterScheme.substringAfterLast("#") else ""
        val remark = decodeUrl(remarkRaw).trim()
        val withoutHash = afterScheme.substringBefore("#")
        val queryStr = if (withoutHash.contains("?")) withoutHash.substringAfter("?") else ""
        val authorityAndPath = withoutHash.substringBefore("?")
        val pathPart = if (authorityAndPath.contains("/")) "/" + authorityAndPath.substringAfter("/") else ""
        val authority = authorityAndPath.substringBefore("/")

        val userInfo: String
        val hostPort: String
        val atIdx = authority.lastIndexOf('@')
        if (atIdx >= 0) {
            userInfo = authority.substring(0, atIdx)
            hostPort = authority.substring(atIdx + 1)
        } else {
            userInfo = ""
            hostPort = authority
        }

        val (host, port) = splitHostPort(hostPort, defaultPort)
        val params = linkedMapOf<String, String>()
        if (queryStr.isNotEmpty()) {
            for (pair in queryStr.split("&")) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim().lowercase()
                    val v = decodeUrl(pair.substring(eq + 1).trim())
                    params[k] = v
                    params[k.replace("-", "").replace("_", "")] = v
                }
            }
        }
        return Quadruple(userInfo, host, port, pathPart, params, remark)
    }

    private data class Quadruple(
        val userInfo: String,
        val host: String,
        val port: Int,
        val path: String,
        val params: Map<String, String>,
        val remark: String
    )

    private fun splitHostPort(hostPort: String, defaultPort: Int): Pair<String, Int> {
        val hp = hostPort.trim()
        if (hp.isEmpty()) return "" to defaultPort
        if (hp.startsWith("[")) {
            val close = hp.indexOf(']')
            if (close > 0) {
                val h = hp.substring(1, close)
                val p = if (close + 2 <= hp.length && hp[close + 1] == ':') {
                    hp.substring(close + 2).toIntOrNull() ?: defaultPort
                } else defaultPort
                return h to p
            }
        }
        if (hp.count { it == ':' } > 1) return hp to defaultPort
        val colon = hp.lastIndexOf(':')
        return if (colon > 0) {
            hp.substring(0, colon).trim() to (hp.substring(colon + 1).trim().toIntOrNull() ?: defaultPort)
        } else {
            hp to defaultPort
        }
    }

    private fun parseVmess(uri: String): ParsedConfig? {
        val payload = uri.substringAfter("://").trim()
        // Standard vmess://BASE64_JSON
        val decoded = decodeBase64Flexible(payload.substringBefore("#"))
        if (!decoded.isNullOrBlank() && decoded.trim().startsWith("{")) {
            return try {
                val obj = JSONObject(decoded.trim())
                val host = obj.optString("add", "").trim()
                if (host.isEmpty()) return null
                val port = obj.optString("port", "443").trim().toIntOrNull() ?: obj.optInt("port", 443)
                val id = obj.optString("id", "").trim()
                val net = obj.optString("net", "tcp").trim().lowercase()
                val tls = obj.optString("tls", "").trim().lowercase()
                ParsedConfig(
                    protocol = "vmess",
                    name = obj.optString("ps", "VMess-$host").trim(),
                    server = host,
                    port = port.coerceIn(1, 65535),
                    uuid = id,
                    encryption = obj.optString("scy", "auto").ifBlank { "auto" },
                    networkType = net.ifBlank { "tcp" },
                    tcpHeaderType = obj.optString("type", "none"),
                    host = obj.optString("host", "").trim(),
                    path = obj.optString("path", "").trim(),
                    security = if (tls == "tls") "tls" else "none",
                    sni = obj.optString("sni", "").trim(),
                    alpn = obj.optString("alpn", "").trim(),
                    fingerPrint = obj.optString("fp", "chrome").ifBlank { "chrome" },
                    ech = obj.optString("ech", "").trim(),
                    allowInsecure = obj.optBoolean("allowInsecure", false) || obj.optString("allowInsecure", "") == "1",
                    finalMaskJson = obj.optString("fm", obj.optString("finalmask", "")).trim()
                )
            } catch (_: Throwable) {
                null
            }
        }
        return parseVlessOrTrojan(uri, "vmess")
    }

    private fun parseVlessOrTrojan(uri: String, proto: String): ParsedConfig? {
        val parts = splitUriParts(uri, 443)
        if (parts.host.isBlank()) return null
        val p = parts.params
        val net = p["type"] ?: p["network"] ?: "tcp"
        val sec = p["security"] ?: if (proto == "trojan") "tls" else "none"
        return ParsedConfig(
            protocol = proto,
            name = parts.remark.ifBlank { "${proto.uppercase()}-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = decodeUrl(parts.userInfo),
            encryption = p["encryption"] ?: "none",
            flow = p["flow"].orEmpty(),
            networkType = net.lowercase(),
            security = sec.lowercase(),
            path = p["path"] ?: parts.path,
            host = p["host"] ?: p["authority"] ?: "",
            sni = p["sni"] ?: p["peer"] ?: "",
            alpn = p["alpn"].orEmpty(),
            fingerPrint = p["fp"] ?: p["fingerprint"] ?: "chrome",
            allowInsecure = p["allowinsecure"] == "1" || p["allowinsecure"] == "true" || p["insecure"] == "1",
            publicKey = p["pbk"] ?: p["publickey"] ?: "",
            shortId = p["sid"] ?: p["shortid"] ?: "",
            spiderX = p["spx"] ?: p["spiderx"] ?: "",
            serviceName = p["servicename"].orEmpty(),
            mode = p["mode"].orEmpty(),
            ech = p["ech"].orEmpty(),
            tcpHeaderType = p["headertype"] ?: "none",
            finalMaskJson = p["fm"].orEmpty(),
            chainProxyUri = p["chain"].orEmpty()
        )
    }

    private fun parseShadowsocks(uri: String): ParsedConfig? {
        val withoutScheme = uri.substringAfter("://")
        val remark = if (withoutScheme.contains("#")) decodeUrl(withoutScheme.substringAfterLast("#")) else ""
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")
        if (!mainPart.contains("@")) {
            val decoded = decodeBase64Flexible(mainPart) ?: return null
            return parse("ss://$decoded#${URLEncoder.encode(remark, "UTF-8")}")
        }
        val parts = splitUriParts(uri, 8388)
        if (parts.host.isBlank()) return null
        val rawUser = decodeUrl(parts.userInfo)
        val userDecoded = if (rawUser.contains(":")) rawUser else (decodeBase64Flexible(rawUser) ?: rawUser)
        val method = userDecoded.substringBefore(":", "chacha20-ietf-poly1305").trim()
        val password = userDecoded.substringAfter(":", "").trim()
        return ParsedConfig(
            protocol = "shadowsocks",
            name = parts.remark.ifBlank { "SS-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = password,
            encryption = method
        )
    }

    private fun parseHysteria2(uri: String): ParsedConfig? {
        val parts = splitUriParts(uri, 443)
        if (parts.host.isBlank()) return null
        val p = parts.params
        return ParsedConfig(
            protocol = "hysteria2",
            name = parts.remark.ifBlank { "HY2-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = decodeUrl(parts.userInfo),
            security = "tls",
            sni = p["sni"] ?: parts.host,
            alpn = p["alpn"] ?: "h3",
            allowInsecure = p["insecure"] == "1" || p["allowinsecure"] == "1" || p["insecure"] == "true",
            hy2Obfs = p["obfs"].orEmpty(),
            hy2ObfsPassword = p["obfspassword"].orEmpty(),
            hy2PortHopping = p["mport"] ?: p["ports"] ?: "",
            hy2UpMbps = p["upmbps"]?.toIntOrNull() ?: 100,
            hy2DownMbps = p["downmbps"]?.toIntOrNull() ?: 100
        )
    }

    private fun parseTuic(uri: String): ParsedConfig? {
        val parts = splitUriParts(uri, 443)
        if (parts.host.isBlank()) return null
        val p = parts.params
        val userDecoded = decodeUrl(parts.userInfo)
        val uuid = userDecoded.substringBefore(":")
        val pass = userDecoded.substringAfter(":", p["password"].orEmpty())
        return ParsedConfig(
            protocol = "tuic",
            name = parts.remark.ifBlank { "TUIC-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = uuid,
            encryption = pass,
            hy2ObfsPassword = pass,
            security = "tls",
            sni = p["sni"] ?: parts.host,
            alpn = p["alpn"] ?: "h3",
            mode = p["congestioncontrol"] ?: "bbr",
            serviceName = p["udprelaymode"] ?: "native",
            allowInsecure = p["allowinsecure"] == "1" || p["insecure"] == "1"
        )
    }

    private fun parseWireGuardOrAwg(uri: String, scheme: String): ParsedConfig? {
        val parts = splitUriParts(uri, 51820)
        if (parts.host.isBlank()) return null
        val p = parts.params
        val isAwg = scheme == "amneziawg" || scheme == "awg" || p.containsKey("jc")
        return ParsedConfig(
            protocol = if (isAwg) "amneziawg" else "wireguard",
            name = parts.remark.ifBlank { "${if (isAwg) "AWG" else "WG"}-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = decodeUrl(parts.userInfo).ifBlank { p["privatekey"].orEmpty() },
            publicKey = p["publickey"] ?: p["pbk"] ?: "",
            wgPresharedKey = p["presharedkey"] ?: p["psk"] ?: "",
            wgLocalAddress = p["address"] ?: "172.16.0.2/32",
            wgReserved = p["reserved"].orEmpty(),
            wgMtu = p["mtu"]?.toIntOrNull()?.coerceIn(1280, 1500) ?: 1380,
            awgJc = p["jc"]?.toIntOrNull() ?: 0,
            awgJmin = p["jmin"]?.toIntOrNull() ?: 0,
            awgJmax = p["jmax"]?.toIntOrNull() ?: 0,
            awgS1 = p["s1"]?.toIntOrNull() ?: 0,
            awgS2 = p["s2"]?.toIntOrNull() ?: 0
        )
    }

    private fun parseSsh(uri: String): ParsedConfig? {
        val parts = splitUriParts(uri, 22)
        if (parts.host.isBlank()) return null
        val auth = decodeUrl(parts.userInfo)
        val user = auth.substringBefore(":").ifBlank { "root" }
        val pass = auth.substringAfter(":", "")
        return ParsedConfig(
            protocol = "ssh",
            name = parts.remark.ifBlank { "SSH-${parts.host}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = user,
            encryption = pass.ifBlank { "none" },
            publicKey = parts.params["key"].orEmpty()
        )
    }

    private fun parseFirefoxVpn(uri: String): ParsedConfig {
        val parts = splitUriParts(uri, 2499)
        val p = parts.params
        val cc = (p["country"] ?: decodeUrl(parts.userInfo)).ifBlank { "REC" }.uppercase()
        return ParsedConfig(
            protocol = "firefoxvpn",
            name = parts.remark.ifBlank { "Firefox VPN ($cc)" },
            server = parts.host.ifBlank { "p.m1.fastly-masque.net" },
            port = parts.port.takeIf { it in 1..65535 } ?: 2499,
            spiderX = cc,
            host = p["edge"].orEmpty(),
            serviceName = p["city"].orEmpty(),
            mode = p["transport"] ?: "h2",
            allowInsecure = p["frag"] == "sni" || p["frag"] == "1" || p["frag"] == "first-byte"
        )
    }

    private fun parseRiseupVpn(uri: String): ParsedConfig {
        val parts = splitUriParts(uri, 443)
        return ParsedConfig(
            protocol = "riseupvpn",
            name = parts.remark.ifBlank { "Riseup Free VPN" },
            server = parts.host.ifBlank { "auto" },
            port = parts.port.takeIf { it in 1..65535 } ?: 443
        )
    }

    private fun parseServerless(uri: String, scheme: String): ParsedConfig {
        val parts = splitUriParts(uri, 443)
        val p = parts.params
        return ParsedConfig(
            protocol = if (scheme.contains("df") || scheme.contains("domainfronting")) "domainfronting" else "serverless",
            name = parts.remark.ifBlank { "Serverless Anti-DPI (Fragment)" },
            server = parts.host.ifBlank { "162.159.135.42" },
            port = parts.port.takeIf { it in 1..65535 } ?: 443,
            sni = p["sni"].orEmpty(),
            host = p["doh"] ?: p["host"] ?: "",
            mode = p["mode"] ?: "tlshello",
            path = p["length"] ?: "10-20",
            serviceName = p["interval"] ?: "10-20",
            dialMode = (p["engine"] ?: "").trim().lowercase()
        )
    }

    private fun parseWarpOrAether(uri: String, scheme: String): ParsedConfig {
        val parts = splitUriParts(uri, 0)
        val p = parts.params
        var privKey = decodeUrl(parts.userInfo).ifBlank { p["privatekey"] ?: p["secretkey"] ?: p["key"] ?: "" }
        if (privKey.equals("auto", true)) privKey = ""

        var host = parts.host.trim()
        var port = parts.port
        if (host.isBlank() || host.equals("auto", true) || host == "0") {
            host = "auto"
            port = 0
        }

        val pattProto = (p["protocol"] ?: "").trim().lowercase()
        val pattTransport = (p["transport"] ?: "").trim().lowercase()
        val defaultMode = when (scheme) {
            "wg", "warp" -> "wg"
            "gool" -> "gool"
            "masque" -> "masque"
            "masque-h2", "masque-http2", "warp-masque", "aether" -> "masque-h2"
            else -> "masque-h2"
        }
        val mode = (p["mode"] ?: when (pattProto) {
            "wg", "wireguard", "warp" -> "wg"
            "gool", "wiw", "warp-in-warp" -> "wiw"
            "mim", "masque-in-masque" -> "mim"
            "wg-over-masque" -> "gool"
            "masque" -> if (pattTransport == "h3" || pattTransport == "quic") "masque" else "masque-h2"
            else -> defaultMode
        }).trim()

        if (host == "auto" && !p["outer"].isNullOrBlank()) {
            val (oHost, oPort) = splitHostPort(p["outer"].orEmpty().trim(), if (mode == "wg" || mode == "wiw") 2408 else 443)
            if (oHost.isNotBlank()) {
                host = oHost
                port = oPort
            }
        }

        val rawScan = (p["scan_mode"] ?: p["scanmode"] ?: p["scan"] ?: "Normal").trim()
        val scanMode = when (rawScan.lowercase()) {
            "fast", "turbo" -> "Fast"
            "thorough" -> "Thorough"
            "validated", "verified" -> "Validated"
            "ultra", "ironclad" -> "Ironclad"
            else -> "Normal"
        }
        val rawObs = (p["obscurity"] ?: p["noize"] ?: "Automatic").trim()
        val obscurity = when (rawObs.lowercase()) {
            "off", "none" -> "Off"
            "light" -> "Light"
            "firewall" -> "Firewall"
            "balanced", "normal" -> "Normal"
            "gfw", "goshit" -> "GFW"
            "aggressive" -> "Aggressive"
            else -> "Automatic"
        }
        val rawIpVer = (p["ip_ver"] ?: p["ipver"] ?: p["ip"] ?: if (host.contains(":")) "IPv6" else "IPv4").trim()
        val ipVer = when {
            rawIpVer.equals("ipv6", true) || rawIpVer == "6" -> "IPv6"
            rawIpVer.equals("ipv4/ipv6", true) || rawIpVer.equals("both", true) || rawIpVer.equals("dual", true) -> "IPv4/IPv6"
            else -> "IPv4"
        }

        val rawCountry = (p["country"] ?: p["region"] ?: "DE").trim().uppercase()
        val country = if (rawCountry == "AUTO" || rawCountry == "ALL" || rawCountry == "BEST") "AL" else rawCountry.take(2)
        val defaultPsi = when (scheme) {
            "psiphon-only" -> "psiphon-only"
            "warp-psiphon", "psiphon", "cfon", "oblivion" -> "masque-psiphon"
            else -> "off"
        }
        val psiMode = (p["psiphon"] ?: defaultPsi).trim().lowercase().let {
            when (it) {
                "chain", "masque-psiphon" -> "masque-psiphon"
                "warp-psiphon" -> "warp-psiphon"
                "reverse", "psiphon-reverse" -> "psiphon-reverse"
                "only", "psiphon-only" -> "psiphon-only"
                else -> "off"
            }
        }
        val defaultTor = when (scheme) {
            "tor-only" -> "tor-only"
            "aether-tor", "warp-tor" -> "tor"
            else -> "off"
        }
        val torMode = (p["tor_mode"] ?: p["tormode"] ?: p["tor"] ?: defaultTor).trim().lowercase().let {
            when (it) {
                "1", "true", "on", "tor", "chain" -> "tor"
                "reverse", "tor-reverse" -> "tor-reverse"
                "only", "tor-only" -> "tor-only"
                else -> "off"
            }
        }
        val torBridgeMode = (p["tor_bridges"] ?: p["torbridges"] ?: "auto").trim().lowercase().let {
            when (it) {
                "always", "first" -> "always"
                "off", "never" -> "off"
                "custom", "own" -> "custom"
                else -> "auto"
            }
        }
        val torRelays = (p["tor_relays"] ?: p["torrelays"] ?: "auto").trim().lowercase().let {
            if (it in listOf("auto", "only", "off")) it else "auto"
        }
        val torRelayPorts = (p["tor_relay_ports"] ?: p["torrelayports"] ?: "web").trim().lowercase().let {
            if (it in listOf("web", "any")) it else "web"
        }
        val torCountry = (p["tor_country"] ?: p["torcountry"] ?: "").trim().lowercase().takeIf { Regex("^[a-z]{2}$").matches(it) }.orEmpty()
        val torDirectSecs = (p["tor_direct_secs"] ?: p["tordirectsecs"] ?: "0").toIntOrNull()?.coerceIn(0, 300) ?: 0
        val torBridgeLines = (p["tor_bridge_lines"] ?: p["torbridgelines"] ?: p["tor_bridge"] ?: p["bridge"] ?: p["bridges"]?.replace(";", "\n") ?: "").trim()

        val defaultLabel = when {
            psiMode == "psiphon-only" -> "Aether (Psiphon-Only)"
            psiMode == "psiphon-reverse" -> "Aether (Psiphon ➔ MASQUE)"
            psiMode != "off" -> "Aether (Psiphon $country)"
            torMode == "tor-only" -> "Aether (Tor-Only)"
            torMode == "tor-reverse" -> "Aether (Tor ➔ MASQUE)"
            torMode == "tor" -> "Aether (MASQUE ➔ Tor)"
            host == "auto" -> "Aether • ${mode.uppercase()} ($ipVer)"
            else -> "Aether • $host"
        }

        val innerKey = (p["inner_key"] ?: p["innerkey"] ?: "").trim()
        return ParsedConfig(
            protocol = if (scheme == "warp" && psiMode == "off" && torMode == "off" && !p.containsKey("scan_mode")) "warp" else "aether",
            name = parts.remark.ifBlank { defaultLabel },
            server = host,
            port = port,
            uuid = privKey,
            hy2ObfsPassword = innerKey,
            networkType = if (mode == "wg" || mode == "wiw") "udp" else "xhttp",
            security = if (mode == "wg" || mode == "wiw") "none" else "tls",
            path = scanMode,
            shortId = obscurity,
            host = ipVer,
            sni = (p["sni"] ?: "www.cloudflare.com").trim(),
            alpn = (p["alpn"] ?: if (mode == "wg" || mode == "wiw") "" else if (mode == "masque") "h3" else "h2").trim(),
            fingerPrint = (p["fp"] ?: p["fingerprint"] ?: "chrome").trim(),
            mode = mode,
            spiderX = country,
            publicKey = (p["publickey"] ?: p["pbk"] ?: "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=").trim(),
            wgLocalAddress = (p["address"] ?: "172.16.0.2/32").trim(),
            wgReserved = (p["reserved"] ?: "").trim(),
            wgMtu = (p["mtu"] ?: "1280").toIntOrNull()?.coerceIn(1280, 1420) ?: 1280,
            finalMaskJson = (p["fm"] ?: p["finalmask"] ?: "").trim(),
            dialMode = (p["dm"] ?: p["dialmode"] ?: "").trim(),
            tcpUserTimeout = (p["tut"] ?: "0").toIntOrNull()?.coerceAtLeast(0) ?: 0,
            chainProxyUri = (p["chain"] ?: "").trim(),
            aetherTorMode = torMode,
            aetherTorBridgeMode = torBridgeMode,
            aetherTorBridges = torBridgeLines,
            aetherTorRelays = torRelays,
            aetherTorRelayPorts = torRelayPorts,
            aetherTorCountry = torCountry,
            aetherTorDirectSecs = torDirectSecs,
            aetherIpVersion = ipVer,
            aetherScanMode = scanMode,
            aetherObscurity = obscurity,
            aetherInnerKey = innerKey,
            aetherInnerEndpoint = (p["inner"] ?: p["inner_endpoint"] ?: p["innerendpoint"] ?: "").trim(),
            aetherFragment = if (p.containsKey("fragment")) p["fragment"] != "0" else true,
            aetherFragmentSize = (p["fragment_size"] ?: p["fragmentsize"] ?: "").trim(),
            aetherFragmentDelay = (p["fragment_delay"] ?: p["fragmentdelay"] ?: "").trim(),
            aetherEch = p["ech"] == "1" || p["ech"].equals("true", true) || p["ech"].equals("auto", true),
            aetherEchDns = (p["ech_dns"] ?: p["echdns"] ?: "").trim(),
            aetherEchDomain = (p["ech_domain"] ?: p["echdomain"] ?: "").trim(),
            aetherExitLoc = (p["exit_loc"] ?: p["exitloc"] ?: "").trim().uppercase(),
            aetherDns = (p["dns"] ?: "").trim(),
            aetherOpener = (p["opener"] ?: "auto").trim().lowercase().let { if (it in listOf("auto", "stun", "quic-v2", "off")) it else "auto" },
            aetherHandshakeVia = (p["handshake_via"] ?: p["handshakevia"] ?: "").trim().uppercase().takeIf { Regex("^[A-Z]{2}$").matches(it) }.orEmpty(),
            aetherNat64 = (p["nat64"] ?: "").trim(),
            aetherTeamOrg = (p["team_org"] ?: p["teamorg"] ?: p["organization"] ?: "").trim(),
            aetherTeamToken = (p["team_token"] ?: p["teamtoken"] ?: p["access_token"] ?: "").trim(),
            aetherTeamId = (p["team_id"] ?: p["teamid"] ?: p["access_id"] ?: "").trim(),
            aetherTeamSecret = (p["team_secret"] ?: p["teamsecret"] ?: p["access_secret"] ?: "").trim(),
            aetherCommand = (p["cmd"] ?: p["command"] ?: "").trim(),
            aetherPsiphonMode = psiMode,
            aetherPsiphonTransport = (p["psiphon_mode"] ?: p["psiphonmode"] ?: "auto").trim().lowercase(),
            aetherPsiphonTactics = (p["psiphon_tactics"] ?: p["psiphontactics"] ?: "auto").trim().lowercase().let { if (it in listOf("auto", "off", "on")) it else "auto" },
            aetherPsiphonBundled = (p["bundled"] ?: p["psiphon_bundled"] ?: "1") != "0",
            aetherPsiphonFrontingIps = (p["fronting_ips"] ?: p["frontingips"] ?: p["cdn_ips"] ?: "").trim(),
            aetherPsiphonCdnLists = (p["cdn_lists"] ?: p["cdnlists"] ?: p["cdn_sets"] ?: "").trim(),
            aetherPsiphonCdnSni = (p["cdn_sni"] ?: p["cdnsni"] ?: "").trim()
        )
    }

    fun isDnsTunnelTomlOrJson(raw: String): Boolean {
        val t = raw.trim()
        val low = t.lowercase()
        if (t.startsWith("{") && t.endsWith("}")) {
            if (low.contains("\"outbounds\"") && !low.contains("\"masterdns\"") && !low.contains("\"stormdns\"") &&
                !low.contains("\"whitedns\"") && !low.contains("\"vaydns\"") && !low.contains("\"slipstream\"") && !low.contains("\"dnstt\"")
            ) return false
            return low.contains("\"masterdns\"") || low.contains("\"stormdns\"") || low.contains("\"whitedns\"") ||
                low.contains("\"whitedns.profile\"") || low.contains("\"stormsettings\"") || low.contains("\"vaydns\"") ||
                low.contains("\"slipstream\"") || low.contains("\"dnstt\"") || low.contains("\"ns_domain\"") ||
                low.contains("\"data_encryption_method\"") || low.contains("\"encryption_key\"")
        }
        val hasDomains = low.contains("domains =") || low.contains("domains=") || low.contains("ns_domain")
        val hasDnsKey = low.contains("encryption_key") || low.contains("data_encryption_method") ||
            low.contains("resolver") || low.contains("pubkey") || low.contains("protocol_type")
        return hasDomains && hasDnsKey
    }

    private fun normalizeDnsProtoScheme(rawScheme: String): String {
        val s = rawScheme.lowercase().trim()
        return when {
            s in setOf("cottendns", "whitedns", "whitedns.profile", "soar", "storm", "sdns", "stormdns") ||
                s.contains("whitedns") || s.contains("stormdns") || s.contains("cottendns") -> "stormdns"
            s in setOf("masterdnsvpn", "mdns", "masterdns") || s.contains("masterdns") -> "masterdns"
            s in setOf("dnst", "noizdns", "slowdns", "dns", "dnstt") || s.contains("dnstt") || s.contains("slowdns") || s.contains("noizdns") -> "dnstt"
            s in setOf("slipnet", "slipnet-enc", "vaydns") || s.contains("vaydns") || s.contains("slipnet") -> "vaydns"
            s == "slipstream" || s.contains("slipstream") -> "slipstream"
            else -> s
        }
    }

    private fun normalizeDnsRecordType(raw: String, fallback: String): String {
        return when (raw.trim().lowercase()) {
            "2", "ns" -> "ns"
            "16", "txt" -> "txt"
            "5", "cname" -> "cname"
            "1", "a" -> "a"
            "28", "aaaa" -> "aaaa"
            "33", "srv" -> "srv"
            "10", "null" -> "null"
            else -> fallback
        }
    }

    private fun findJsonStrIgnoreCase(obj: JSONObject, keys: List<String>): String {
        val keyMap = mutableMapOf<String, String>()
        obj.keys().forEach { k -> keyMap[k.lowercase()] = k }
        for (target in keys) {
            val actual = keyMap[target.lowercase()] ?: continue
            val v = obj.opt(actual) ?: continue
            when (v) {
                is org.json.JSONArray -> {
                    val joined = (0 until v.length()).mapNotNull { i -> v.optString(i, "").trim().takeIf { it.isNotEmpty() } }.joinToString(",")
                    if (joined.isNotBlank()) return joined
                }
                else -> {
                    val s = v.toString().trim()
                    if (s.isNotBlank() && s != "null") return s
                }
            }
        }
        // Check 1-level nested objects (e.g. stormSettings, profile, dns, settings)
        obj.keys().forEach { k ->
            val sub = obj.optJSONObject(k)
            if (sub != null) {
                val found = findJsonStrIgnoreCase(sub, keys)
                if (found.isNotBlank()) return found
            }
        }
        return ""
    }

    private fun parseDnsTunnelTomlOrJson(rawText: String, defaultProto: String = "stormdns", fallbackRemark: String = ""): ParsedConfig? {
        return try {
            val trimmed = rawText.trim()
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                val obj = JSONObject(trimmed)
                val protoRaw = findJsonStrIgnoreCase(obj, listOf("protocol", "engine", "core", "backend", "tunnel_type", "tunnelType", "type"))
                val proto = if (protoRaw.isNotBlank()) normalizeDnsProtoScheme(protoRaw) else when {
                    trimmed.contains("vaydns", true) || trimmed.contains("slipnet", true) -> "vaydns"
                    trimmed.contains("slipstream", true) -> "slipstream"
                    trimmed.contains("masterdns", true) -> "masterdns"
                    trimmed.contains("dnstt", true) || trimmed.contains("slowdns", true) -> "dnstt"
                    else -> defaultProto
                }
                val domainRaw = findJsonStrIgnoreCase(
                    obj,
                    listOf("domains", "domain", "tunnelDomain", "tunnel_domain", "nsDomain", "ns_domain", "nsRecord", "ns_record", "serverDomain", "server_domain", "dnsDomain", "zone", "hostname", "ns", "nameserver", "server", "host")
                )
                val domain = domainRaw.split(",")
                    .map { it.trim().removePrefix("https://").removePrefix("http://").substringBefore("/").trim('"', '\'', ' ', '.') }
                    .firstOrNull { it.contains(".") && !it.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) }
                    ?: domainRaw.split(",").firstOrNull()?.trim().orEmpty()
                if (domain.isBlank()) return null

                val resolversRaw = findJsonStrIgnoreCase(obj, listOf("resolvers", "resolver", "client_resolvers", "dnsServers", "dns_servers", "dns", "doh", "dot", "ns_ip"))
                val resolvers = resolversRaw.ifBlank { "8.8.8.8:53,1.1.1.1:53" }
                val key = findJsonStrIgnoreCase(obj, listOf("encryptionKey", "encryption_key", "mkey", "pubkey", "publicKey", "public_key", "pbk", "key", "secret", "password", "token"))
                val xorBool = findJsonStrIgnoreCase(obj, listOf("xor")).equals("true", true)
                val encRaw = if (xorBool) "1" else findJsonStrIgnoreCase(obj, listOf("data_encryption_method", "dataEncryptionMethod", "encryption_method", "encryption", "enc", "cipher", "method"))
                val encCode = normalizeDnsEncParam(encRaw, proto)
                val defaultRtype = if (proto in setOf("stormdns", "masterdns")) "ns" else "txt"
                val rType = normalizeDnsRecordType(findJsonStrIgnoreCase(obj, listOf("query_types", "query_type", "record_type", "rtype", "qtype", "record")), defaultRtype)
                val dnsMode = findJsonStrIgnoreCase(obj, listOf("mode", "transport")).lowercase().ifBlank {
                    when {
                        resolvers.startsWith("https://", true) -> "doh"
                        resolvers.startsWith("tls://", true) -> "dot"
                        else -> "udp"
                    }
                }
                val jsonRemark = findJsonStrIgnoreCase(obj, listOf("profileName", "profile_name", "remarks", "remark", "name", "ps", "title", "label"))
                val remark = fallbackRemark.ifBlank {
                    if (jsonRemark.isNotBlank() && !jsonRemark.equals("whitedns.profile", true)) jsonRemark
                    else "${proto.uppercase()}-$domain"
                }
                val port = findJsonStrIgnoreCase(obj, listOf("port", "server_port")).toIntOrNull()?.takeIf { it in 1..65535 } ?: 53
                return ParsedConfig(
                    protocol = proto,
                    name = remark,
                    server = domain.lowercase(),
                    port = port,
                    uuid = key.ifBlank { "none" },
                    publicKey = key,
                    host = resolvers,
                    encryption = encCode,
                    serviceName = rType,
                    mode = dnsMode
                )
            }

            // TOML format (MasterDnsVPN / StormDNS client_config.toml)
            var domain = ""
            var resolvers = "8.8.8.8:53,1.1.1.1:53"
            var key = ""
            var enc = if (defaultProto in setOf("stormdns", "masterdns")) "1" else "5"
            var rtype = if (defaultProto in setOf("stormdns", "masterdns")) "ns" else "txt"
            var mode = "udp"
            var name = fallbackRemark
            val protoDetected = when {
                trimmed.contains("UPLOAD_PACKET_DUPLICATION_COUNT", true) || trimmed.contains("DNS_AUTO_QUERY_TYPES", true) -> "stormdns"
                trimmed.contains("FD_CONTROL_UNIX_SOCKET", true) || trimmed.contains("masterdns", true) -> "masterdns"
                else -> defaultProto
            }
            for (line in trimmed.lines()) {
                val clean = line.substringBefore("#").trim()
                if (!clean.contains("=")) continue
                val k = clean.substringBefore("=").trim().lowercase()
                val v = clean.substringAfter("=").trim().trim('[', ']', '"', '\'', ' ')
                when (k) {
                    "domains", "domain", "ns_domain", "tunnel_domain" -> {
                        val cand = v.split(",").map { it.trim('"', '\'', ' ') }.firstOrNull { it.contains(".") }.orEmpty()
                        if (cand.isNotBlank()) domain = cand.lowercase()
                    }
                    "resolvers", "resolver", "client_resolvers", "dns" -> if (v.isNotBlank()) resolvers = v
                    "encryption_key", "mkey", "pubkey", "public_key", "key" -> key = v
                    "data_encryption_method", "encryption_method", "encryption", "enc" -> enc = normalizeDnsEncParam(v, protoDetected)
                    "query_types", "query_type", "record_type", "rtype", "dns_auto_query_types" -> rtype = normalizeDnsRecordType(v.substringBefore(","), rtype)
                    "mode", "transport" -> mode = v.lowercase()
                    "name", "remarks", "profile_name" -> if (name.isBlank() && v.isNotBlank()) name = v
                }
            }
            if (domain.isBlank()) return null
            ParsedConfig(
                protocol = protoDetected,
                name = name.ifBlank { "${protoDetected.uppercase()}-$domain" },
                server = domain,
                port = 53,
                uuid = key.ifBlank { "none" },
                publicKey = key,
                host = resolvers,
                encryption = enc,
                serviceName = rtype,
                mode = mode
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun normalizeDnsEncParam(raw: String, proto: String): String {
        val t = raw.substringBefore("#").trim().lowercase()
        return when {
            t == "0" || t == "none" || t == "plain" -> "0"
            t == "1" || t == "xor" || t.startsWith("xor") -> "1"
            t == "2" || t.contains("chacha") -> "2"
            t == "3" || t.contains("128") -> "3"
            t == "4" || t.contains("192") -> "4"
            t == "5" || t.contains("256") -> "5"
            t.isEmpty() -> if (proto in setOf("stormdns", "masterdns", "vaydns")) "1" else "5"
            else -> "1"
        }
    }

    private fun parseDnsTunnel(uri: String, scheme: String): ParsedConfig? {
        val proto = normalizeDnsProtoScheme(scheme)
        val afterScheme = uri.substringAfter("://")
        val hashRemark = if (afterScheme.contains("#")) decodeUrl(afterScheme.substringAfterLast("#")).trim() else ""
        val withoutHash = afterScheme.substringBefore("#")
        val bodyBeforeQuery = withoutHash.substringBefore("?").trim().trim('/')

        // Handle Base64-encoded payloads (e.g. whitedns://BASE64_JSON, slipnet://BASE64, stormdns://BASE64)
        if (!bodyBeforeQuery.contains("@") && bodyBeforeQuery.isNotEmpty() && !bodyBeforeQuery.contains(".")) {
            val dec = decodeBase64Flexible(bodyBeforeQuery)?.trim()
            if (!dec.isNullOrBlank()) {
                if (dec.startsWith("{") || isDnsTunnelTomlOrJson(dec)) {
                    parseDnsTunnelTomlOrJson(dec, proto, hashRemark)?.let { return it }
                }
                if (dec.contains("://")) {
                    parse(dec)?.let {
                        if (hashRemark.isNotBlank()) it.name = hashRemark
                        return it
                    }
                }
                if (dec.contains("|")) {
                    val segs = dec.split("|").map { it.trim() }
                    val domPart = segs.firstOrNull { it.contains(".") && !it.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+(:\\d+)?$")) }.orEmpty()
                    val ipPart = segs.firstOrNull { it.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+(:\\d+)?$")) || it.startsWith("https://", true) } ?: "8.8.8.8:53,1.1.1.1:53"
                    val keyPart = segs.firstOrNull { it != domPart && it != ipPart && it.length >= 4 }.orEmpty()
                    if (domPart.isNotEmpty()) {
                        return ParsedConfig(
                            protocol = proto,
                            name = hashRemark.ifBlank { "${proto.uppercase()}-$domPart" },
                            server = domPart.lowercase(),
                            port = 53,
                            uuid = keyPart.ifBlank { "none" },
                            publicKey = keyPart,
                            host = ipPart,
                            encryption = if (proto in setOf("stormdns", "masterdns", "vaydns")) "1" else "5",
                            serviceName = if (proto in setOf("stormdns", "masterdns")) "ns" else "txt",
                            mode = if (ipPart.startsWith("https://", true)) "doh" else "udp"
                        )
                    }
                }
                if (dec.contains("&") && dec.contains("=")) {
                    parseDnsTunnel("$proto://?$dec" + if (hashRemark.isNotBlank()) "#$hashRemark" else "", proto)?.let { return it }
                }
                if (dec.contains("@")) {
                    parseDnsTunnel("$proto://$dec" + if (hashRemark.isNotBlank()) "#$hashRemark" else "", proto)?.let { return it }
                }
            }
        }

        val parts = splitUriParts(uri, 53)
        val p = parts.params
        val embedded = p["data"] ?: p["config"] ?: p["profile"] ?: p["payload"]
        if (!embedded.isNullOrBlank()) {
            val dec = decodeBase64Flexible(embedded) ?: embedded
            if (dec.trim().startsWith("{")) {
                parseDnsTunnelTomlOrJson(dec, proto, parts.remark)?.let { return it }
            }
        }

        val dummyHosts = setOf("profile", "config", "import", "connect", "tunnel", "default", "auto", "stormdns", "masterdns", "cottendns", "whitedns", "dnstt", "vaydns", "slipnet", "slipstream")
        val hostCand = parts.host.trim().takeUnless { it.lowercase() in dummyHosts || !it.contains(".") }.orEmpty()
        val domain = (
            p["domain"] ?: p["domains"] ?: p["tunneldomain"] ?: p["nsdomain"] ?: p["nsrecord"]
                ?: p["serverdomain"] ?: p["dnsdomain"] ?: p["zone"] ?: p["hostname"] ?: p["ns"]
                ?: p["nameserver"] ?: p["server"] ?: p["host"] ?: p["sni"] ?: p["d"] ?: hostCand
            ).split(",").firstOrNull().orEmpty().trim().removePrefix("https://").removePrefix("http://").substringBefore("/").trim('.').lowercase()

        if (domain.isBlank()) return null

        val userPart = decodeUrl(parts.userInfo).trim()
        val isUserDummy = userPart.lowercase() in setOf("", "none", "null", "profile", "config", "stormdns", "masterdns", "dnstt", "vaydns", "slipnet", "slipstream", "user")
        val key = (
            p["encryptionkey"] ?: p["encryptkey"] ?: p["dataencryptionkey"] ?: p["mkey"] ?: p["key"]
                ?: p["sharedkey"] ?: p["secretkey"] ?: p["secret"] ?: p["psk"] ?: p["password"]
                ?: p["pubkey"] ?: p["publickey"] ?: p["pbk"] ?: p["pk"] ?: p["k"]
                ?: if (!isUserDummy) userPart else ""
            ).trim()

        val resolver = (
            p["resolver"] ?: p["resolvers"] ?: p["clientresolvers"] ?: p["dnsservers"]
                ?: p["dns"] ?: p["doh"] ?: p["dot"] ?: p["nsip"] ?: "8.8.8.8:53,1.1.1.1:53"
            ).trim()

        val encRaw = if (p["xor"] == "1" || p["xor"].equals("true", true)) "1"
        else (p["enc"] ?: p["encryption"] ?: p["encryptionmethod"] ?: p["dataencryptionmethod"] ?: p["cipher"] ?: p["method"] ?: p["e"] ?: "")
        val enc = normalizeDnsEncParam(encRaw, proto)

        val defaultRType = if (proto in setOf("stormdns", "masterdns") || p.containsKey("ns") || p.containsKey("nsdomain")) "ns" else "txt"
        val rType = normalizeDnsRecordType(p["rtype"] ?: p["record"] ?: p["recordtype"] ?: p["qtype"] ?: p["querytype"] ?: p["dnstype"] ?: "", defaultRType)

        val defaultMode = when {
            resolver.startsWith("https://", true) -> "doh"
            resolver.startsWith("tls://", true) -> "dot"
            else -> "udp"
        }
        val modeCand = (p["mode"] ?: p["transport"] ?: defaultMode).lowercase()
        val mode = if (modeCand in setOf("udp", "doh", "dot", "tcp")) modeCand else defaultMode

        val name = parts.remark.ifBlank { p["profilename"] ?: p["remarks"] ?: p["name"] ?: "${proto.uppercase()}-$domain" }
        return ParsedConfig(
            protocol = proto,
            name = name,
            server = domain,
            port = parts.port.takeIf { it in 1..65535 } ?: 53,
            uuid = key.ifBlank { "none" },
            publicKey = key,
            host = resolver,
            encryption = enc,
            serviceName = rType,
            mode = mode
        )
    }

    private fun parseSocksOrHttp(uri: String, scheme: String): ParsedConfig? {
        val parts = splitUriParts(uri, 1080)
        if (parts.host.isBlank()) return null
        val auth = decodeUrl(parts.userInfo)
        val user = auth.substringBefore(":", "")
        val pass = if (auth.contains(":")) auth.substringAfter(":") else ""
        return ParsedConfig(
            protocol = if (scheme == "http") "http" else "socks",
            name = parts.remark.ifBlank { "${scheme.uppercase()}-${parts.host}:${parts.port}" },
            server = parts.host,
            port = parts.port.coerceIn(1, 65535),
            uuid = user,
            encryption = pass.ifBlank { "none" }
        )
    }
}
