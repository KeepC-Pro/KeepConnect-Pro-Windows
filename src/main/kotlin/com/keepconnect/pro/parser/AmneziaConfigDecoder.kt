package com.keepconnect.pro.parser

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64
import java.util.zip.Inflater

object AmneziaConfigDecoder {

    fun isAmneziaJson(raw: String): Boolean {
        val t = raw.trim()
        return t.startsWith("{") && t.contains("\"containers\"") && t.contains("\"defaultContainer\"")
    }

    fun normalizeInput(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.startsWith("vpn://", ignoreCase = true)) {
            decodeVpnContainerUri(trimmed)?.let { return it }
        }
        if (isAmneziaJson(trimmed)) {
            extractConfigFromAmneziaJson(trimmed)?.let { return it }
        }
        return trimmed
    }

    private fun decodeVpnContainerUri(vpnUri: String): String? {
        return try {
            val payload = vpnUri.substringAfter("://").substringBefore("#").trim()
                .replace('-', '+')
                .replace('_', '/')
                .trimEnd('=')
            val padded = when (payload.length % 4) {
                2 -> "$payload=="
                3 -> "$payload="
                else -> payload
            }
            val bytes = Base64.getDecoder().decode(padded)
            for (offset in intArrayOf(4, 0)) {
                if (bytes.size <= offset + 2) continue
                val inflater = Inflater(false)
                try {
                    inflater.setInput(bytes, offset, bytes.size - offset)
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var guard = 0
                    while (!inflater.finished() && guard < 128) {
                        val count = inflater.inflate(buf)
                        if (count > 0) out.write(buf, 0, count)
                        else if (inflater.needsInput()) break
                        guard++
                    }
                    val jsonStr = String(out.toByteArray(), Charsets.UTF_8).trim()
                    if (jsonStr.startsWith("{")) {
                        return extractConfigFromAmneziaJson(jsonStr) ?: jsonStr
                    }
                } catch (_: Throwable) {
                } finally {
                    inflater.end()
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractConfigFromAmneziaJson(jsonText: String): String? {
        return try {
            val root = JSONObject(jsonText)
            val desc = root.optString("description", "AmneziaVPN").trim()
            val hostName = root.optString("hostName", "").trim()
            val containers = root.optJSONArray("containers") ?: return null
            for (i in 0 until containers.length()) {
                val c = containers.optJSONObject(i) ?: continue
                // Awg / WireGuard container
                for (key in listOf("awg", "wireguard")) {
                    val sub = c.optJSONObject(key) ?: continue
                    val lastCfgStr = sub.optString("last_config", "")
                    if (lastCfgStr.isNotBlank()) {
                        val inner = runCatching { JSONObject(lastCfgStr) }.getOrNull()
                        val confText = inner?.optString("config", "")?.takeIf { it.isNotBlank() } ?: lastCfgStr
                        if (confText.contains("[Interface]", ignoreCase = true)) {
                            return convertWgIniToUri(confText, desc.ifBlank { "Amnezia-$hostName" }, isAwg = (key == "awg"))
                        }
                    }
                }
                // Xray container
                c.optJSONObject("xray")?.optString("last_config", "")?.takeIf { it.isNotBlank() }?.let {
                    return it
                }
                // OpenVPN container
                c.optJSONObject("openvpn")?.optString("last_config", "")?.takeIf { it.isNotBlank() }?.let { last ->
                    val inner = runCatching { JSONObject(last) }.getOrNull()
                    return inner?.optString("config", "")?.ifBlank { last } ?: last
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    fun convertWgIniToUri(iniText: String, defaultName: String = "WireGuard", isAwg: Boolean = false): String {
        val map = linkedMapOf<String, String>()
        for (line in iniText.lines()) {
            val clean = line.substringBefore("#").trim()
            val eq = clean.indexOf('=')
            if (eq > 0) {
                val k = clean.substring(0, eq).trim().lowercase()
                val v = clean.substring(eq + 1).trim()
                map[k] = v
            }
        }
        val privKey = map["privatekey"].orEmpty()
        val pubKey = map["publickey"].orEmpty()
        val psk = map["presharedkey"].orEmpty()
        val address = map["address"].orEmpty().ifBlank { "172.16.0.2/32" }
        val mtu = map["mtu"]?.toIntOrNull() ?: 1380
        val endpoint = map["endpoint"].orEmpty()
        val host = endpoint.substringBeforeLast(":", endpoint).trim().removeSurrounding("[", "]")
        val port = endpoint.substringAfterLast(":", "51820").toIntOrNull() ?: 51820

        val hasAwgKeys = isAwg || listOf("jc", "jmin", "jmax", "s1", "s2", "h1").any { map.containsKey(it) }
        val scheme = if (hasAwgKeys) "awg" else "wireguard"
        fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

        val params = mutableListOf<String>()
        if (pubKey.isNotBlank()) params.add("publickey=${enc(pubKey)}")
        if (psk.isNotBlank()) params.add("presharedkey=${enc(psk)}")
        params.add("address=${enc(address)}")
        params.add("mtu=$mtu")
        for (awgParam in listOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3")) {
            map[awgParam]?.takeIf { it.isNotBlank() }?.let { params.add("$awgParam=${enc(it)}") }
        }
        val hostFmt = if (host.contains(":")) "[$host]" else host
        val remark = if (defaultName.isNotBlank()) "#${enc(defaultName).replace("+", "%20")}" else ""
        return "$scheme://${enc(privKey)}@$hostFmt:$port?${params.joinToString("&")}$remark"
    }
}
