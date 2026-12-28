package com.keepconnect.pro.platform

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.util.concurrent.TimeUnit

data class WindowsGameTweakStatus(
    val tcpNoDelayOptimized: Boolean,
    val networkThrottlingDisabled: Boolean,
    val activeAdapterName: String,
    val currentDnsSummary: String
)

/**
 * Reversible Windows Gaming Network Optimizer & Active Adapter DNS Switcher.
 * - TCPNoDelay & TcpAckFrequency (disables Nagle's algorithm batching delay)
 * - NetworkThrottlingIndex = 0xFFFFFFFF & SystemResponsiveness = 0
 * - Safe per-adapter Gaming DNS switching with 1-click Auto-DHCP restore
 */
object WindowsGameOptimizer {
    private const val MULTIMEDIA_KEY = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\Multimedia\\SystemProfile"
    private const val TCPIP_INTERFACES_KEY = "SYSTEM\\CurrentControlSet\\Services\\Tcpip\\Parameters\\Interfaces"
    private val STRICT_IPV4_REGEX = Regex("^(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")

    fun isValidIpv4(ip: String): Boolean = STRICT_IPV4_REGEX.matches(ip.trim())

    private fun sanitizeAdapterName(raw: String): String =
        raw.trim().replace(Regex("[\\r\\n\"&|;<>`^]"), "").take(80)

    fun inspectCurrentStatus(): WindowsGameTweakStatus {
        if (!WindowsSystemIntegration.isWindowsOs) {
            return WindowsGameTweakStatus(false, false, "N/A", "Auto")
        }
        val throttlingOff = runCatching {
            val v = Advapi32Util.registryGetIntValue(WinReg.HKEY_LOCAL_MACHINE, MULTIMEDIA_KEY, "NetworkThrottlingIndex")
            v == -1 // 0xFFFFFFFF
        }.getOrDefault(false)

        val tcpNoDelayOn = runCatching {
            val subkeys = Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, TCPIP_INTERFACES_KEY)
            subkeys.any { guid ->
                val full = "$TCPIP_INTERFACES_KEY\\$guid"
                Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, full, "TCPNoDelay") &&
                    Advapi32Util.registryGetIntValue(WinReg.HKEY_LOCAL_MACHINE, full, "TCPNoDelay") == 1
            }
        }.getOrDefault(false)

        val adapter = detectPrimaryActiveAdapterName()
        val dns = readAdapterDnsSummary(adapter)
        return WindowsGameTweakStatus(
            tcpNoDelayOptimized = tcpNoDelayOn,
            networkThrottlingDisabled = throttlingOff,
            activeAdapterName = adapter,
            currentDnsSummary = dns
        )
    }

    fun detectPrimaryActiveAdapterName(): String {
        if (!WindowsSystemIntegration.isWindowsOs) return "Ethernet"
        return try {
            val proc = ProcessBuilder("netsh", "interface", "show", "interface")
                .redirectErrorStream(true)
                .start()
            val lines = proc.inputStream.bufferedReader(Charsets.UTF_8).readLines()
            proc.waitFor(3, TimeUnit.SECONDS)
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.contains("Connected", ignoreCase = true) &&
                    !trimmed.contains("KeepConnect", ignoreCase = true) &&
                    !trimmed.contains("Wintun", ignoreCase = true) &&
                    !trimmed.contains("Loopback", ignoreCase = true)
                ) {
                    val parts = trimmed.split(Regex("\\s{2,}"))
                    val name = parts.lastOrNull()?.trim().orEmpty()
                    if (name.isNotBlank()) return name
                }
            }
            "Wi-Fi"
        } catch (_: Throwable) {
            "Wi-Fi"
        }
    }

    fun readAdapterDnsSummary(adapterName: String): String {
        if (!WindowsSystemIntegration.isWindowsOs || adapterName.isBlank()) return "Auto (DHCP)"
        return try {
            val proc = ProcessBuilder("netsh", "interface", "ip", "show", "dns", "name=$adapterName")
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
            proc.waitFor(3, TimeUnit.SECONDS)
            val ips = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b""").findAll(out).map { it.value }.distinct().toList()
            if (out.contains("DHCP", ignoreCase = true)) {
                if (ips.isNotEmpty()) "Auto DHCP (${ips.take(2).joinToString(", ")})" else "Auto (DHCP)"
            } else if (ips.isNotEmpty()) {
                ips.take(2).joinToString(" / ")
            } else {
                "Auto (DHCP)"
            }
        } catch (_: Throwable) {
            "Auto (DHCP)"
        }
    }

    fun applyGamingDnsToAdapter(adapterName: String, primaryDns: String, secondaryDns: String): Pair<Boolean, String> {
        if (!WindowsSystemIntegration.isWindowsOs) return false to "Windows only"
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            return false to "Setting Windows Adapter DNS requires Administrator rights"
        }
        val cleanPrimary = primaryDns.trim()
        val cleanSecondary = secondaryDns.trim()
        if (!isValidIpv4(cleanPrimary)) {
            return false to "Invalid Primary DNS IPv4 address"
        }
        if (cleanSecondary.isNotEmpty() && !isValidIpv4(cleanSecondary)) {
            return false to "Invalid Secondary DNS IPv4 address"
        }
        val cleanAdapter = sanitizeAdapterName(adapterName.ifBlank { detectPrimaryActiveAdapterName() })
        if (cleanAdapter.isBlank()) return false to "Active network adapter not found"
        return try {
            val p1 = ProcessBuilder("netsh", "interface", "ip", "set", "dns", "name=$cleanAdapter", "static", cleanPrimary)
                .redirectErrorStream(true)
                .start()
            val out1 = p1.inputStream.bufferedReader().readText().trim()
            p1.waitFor(5, TimeUnit.SECONDS)
            if (p1.exitValue() != 0) {
                return false to "netsh set dns failed: ${out1.ifBlank { "Exit ${p1.exitValue()}" }}"
            }

            if (cleanSecondary.isNotEmpty()) {
                val p2 = ProcessBuilder("netsh", "interface", "ip", "add", "dns", "name=$cleanAdapter", cleanSecondary, "index=2")
                    .redirectErrorStream(true)
                    .start()
                p2.inputStream.bufferedReader().readText()
                p2.waitFor(5, TimeUnit.SECONDS)
            }

            WindowsSystemIntegration.flushWindowsDnsCache()
            AppLogger.success("GameDNS", "Applied DNS $cleanPrimary / $cleanSecondary to adapter '$cleanAdapter'")
            true to "Game DNS applied ($cleanPrimary) on $cleanAdapter"
        } catch (e: Throwable) {
            false to "DNS apply error: ${e.message}"
        }
    }

    fun restoreAutoDhcpDns(adapterName: String): Pair<Boolean, String> {
        if (!WindowsSystemIntegration.isWindowsOs) return false to "Windows only"
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            return false to "Restoring Windows Adapter DNS requires Administrator rights"
        }
        val cleanAdapter = sanitizeAdapterName(adapterName.ifBlank { detectPrimaryActiveAdapterName() })
        if (cleanAdapter.isBlank()) return false to "Active network adapter not found"
        return try {
            val p = ProcessBuilder("netsh", "interface", "ip", "set", "dns", "name=$cleanAdapter", "dhcp")
                .redirectErrorStream(true)
                .start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(5, TimeUnit.SECONDS)
            if (p.exitValue() != 0) {
                return false to "netsh dhcp restore failed: $out"
            }
            WindowsSystemIntegration.flushWindowsDnsCache()
            AppLogger.info("GameDNS", "Restored Automatic DHCP DNS on adapter '$cleanAdapter'")
            true to "Restored Automatic (DHCP) DNS on $cleanAdapter"
        } catch (e: Throwable) {
            false to "DNS restore error: ${e.message}"
        }
    }

    fun applyWindowsGamingNetworkTweaks(): Pair<Boolean, String> {
        if (!WindowsSystemIntegration.isWindowsOs) return false to "Windows only"
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            return false to "Windows TCP/QoS Registry Tweaks require Administrator rights"
        }
        return try {
            // 1. Disable Windows Multimedia Network Throttling (0xFFFFFFFF) + SystemResponsiveness = 0
            Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, MULTIMEDIA_KEY, "NetworkThrottlingIndex", -1)
            Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, MULTIMEDIA_KEY, "SystemResponsiveness", 0)

            // 2. Disable Nagle's Algorithm (TCPNoDelay = 1 & TcpAckFrequency = 1) on interfaces with active IP/DHCP
            var tunedCount = 0
            val guids = Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, TCPIP_INTERFACES_KEY)
            for (guid in guids) {
                val sub = "$TCPIP_INTERFACES_KEY\\$guid"
                val hasIp = Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, sub, "DhcpIPAddress") ||
                    Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, sub, "IPAddress")
                if (hasIp) {
                    Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, sub, "TCPNoDelay", 1)
                    Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, sub, "TcpAckFrequency", 1)
                    tunedCount++
                }
            }
            WindowsSystemIntegration.flushWindowsDnsCache()
            AppLogger.success("GameOpt", "Applied TCPNoDelay + NetworkThrottlingIndex=OFF across $tunedCount active adapter(s)")
            true to "Gaming TCP/QoS optimizations applied ($tunedCount adapters)"
        } catch (e: Throwable) {
            false to "Optimization error: ${e.message}"
        }
    }

    fun restoreWindowsDefaultNetworkTweaks(): Pair<Boolean, String> {
        if (!WindowsSystemIntegration.isWindowsOs) return false to "Windows only"
        if (!WindowsSystemIntegration.isRunningAsAdmin()) {
            return false to "Restoring Registry Defaults requires Administrator rights"
        }
        return try {
            // Restore standard Windows defaults (NetworkThrottlingIndex = 10, SystemResponsiveness = 20)
            Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, MULTIMEDIA_KEY, "NetworkThrottlingIndex", 10)
            Advapi32Util.registrySetIntValue(WinReg.HKEY_LOCAL_MACHINE, MULTIMEDIA_KEY, "SystemResponsiveness", 20)

            val guids = Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, TCPIP_INTERFACES_KEY)
            for (guid in guids) {
                val sub = "$TCPIP_INTERFACES_KEY\\$guid"
                if (Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, sub, "TCPNoDelay")) {
                    Advapi32Util.registryDeleteValue(WinReg.HKEY_LOCAL_MACHINE, sub, "TCPNoDelay")
                }
                if (Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, sub, "TcpAckFrequency")) {
                    Advapi32Util.registryDeleteValue(WinReg.HKEY_LOCAL_MACHINE, sub, "TcpAckFrequency")
                }
            }
            WindowsSystemIntegration.flushWindowsDnsCache()
            AppLogger.info("GameOpt", "Restored Windows default TCP/NetworkThrottling settings")
            true to "Restored Windows default network settings"
        } catch (e: Throwable) {
            false to "Restore error: ${e.message}"
        }
    }
}
