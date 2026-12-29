package com.keepconnect.pro.platform

import com.keepconnect.pro.model.ThemeMode
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.Union
import com.sun.jna.WString
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import org.json.JSONObject
import java.awt.Window
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

private interface WinInetLib : StdCallLibrary {
    fun InternetSetOptionW(
        hInternet: Pointer?,
        dwOption: Int,
        lpBuffer: Pointer?,
        dwBufferLength: Int
    ): Boolean

    companion object {
        const val INTERNET_OPTION_SETTINGS_CHANGED = 39
        const val INTERNET_OPTION_REFRESH = 37
        const val INTERNET_OPTION_PER_CONNECTION_OPTION = 75

        const val INTERNET_PER_CONN_FLAGS = 1
        const val INTERNET_PER_CONN_PROXY_SERVER = 2
        const val INTERNET_PER_CONN_PROXY_BYPASS = 3

        const val PROXY_TYPE_DIRECT = 0x00000001
        const val PROXY_TYPE_PROXY = 0x00000002

        val INSTANCE: WinInetLib? by lazy {
            runCatching {
                Native.load("wininet", WinInetLib::class.java, W32APIOptions.DEFAULT_OPTIONS)
            }.getOrNull()
        }
    }
}

@Structure.FieldOrder("dwValue", "pszValue")
private class InternetPerConnOptionValue : Union() {
    @JvmField var dwValue: Int = 0
    @JvmField var pszValue: WString? = null
}

@Structure.FieldOrder("dwOption", "value")
private class InternetPerConnOptionW : Structure() {
    @JvmField var dwOption: Int = 0
    @JvmField var value: InternetPerConnOptionValue = InternetPerConnOptionValue()
}

@Structure.FieldOrder("dwSize", "pszConnection", "dwOptionCount", "dwOptionError", "pOptions")
private class InternetPerConnOptionListW : Structure() {
    @JvmField var dwSize: Int = 0
    @JvmField var pszConnection: WString? = null
    @JvmField var dwOptionCount: Int = 0
    @JvmField var dwOptionError: Int = 0
    @JvmField var pOptions: Pointer? = null
}

private interface Shell32AdminExt : StdCallLibrary {
    fun IsUserAnAdmin(): Boolean

    companion object {
        val INSTANCE: Shell32AdminExt? by lazy {
            runCatching {
                Native.load("shell32", Shell32AdminExt::class.java, W32APIOptions.DEFAULT_OPTIONS)
            }.getOrNull()
        }
    }
}

private interface IpHlpApiNative : StdCallLibrary {
    fun GetIfTable(pIfTable: Pointer?, pdwSize: IntByReference, bOrder: Boolean): Int

    companion object {
        val INSTANCE: IpHlpApiNative? by lazy {
            runCatching {
                Native.load("iphlpapi", IpHlpApiNative::class.java, W32APIOptions.DEFAULT_OPTIONS)
            }.getOrNull()
        }
    }
}

private interface DwmApiNative : StdCallLibrary {
    fun DwmSetWindowAttribute(
        hwnd: WinDef.HWND,
        dwAttribute: Int,
        pvAttribute: Pointer,
        cbAttribute: Int
    ): Int

    companion object {
        const val DWMWA_USE_IMMERSIVE_DARK_MODE_PRE20H1 = 19
        const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
        const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
        const val DWMWA_BORDER_COLOR = 34
        const val DWMWA_CAPTION_COLOR = 35
        const val DWMWA_TEXT_COLOR = 36
        const val DWMWCP_ROUND = 2

        val INSTANCE: DwmApiNative? by lazy {
            runCatching {
                Native.load("dwmapi", DwmApiNative::class.java, W32APIOptions.DEFAULT_OPTIONS)
            }.getOrNull()
        }
    }
}

object WindowsSystemIntegration {
    private const val INTERNET_SETTINGS_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings"
    private const val STARTUP_RUN_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val STARTUP_APP_NAME = "KeepConnectPro"

    private val BASE_BYPASS_ENTRIES = listOf(
        "localhost",
        "127.*",
        "10.*",
        "172.16.*",
        "172.17.*",
        "172.18.*",
        "172.19.*",
        "172.20.*",
        "172.21.*",
        "172.22.*",
        "172.23.*",
        "172.24.*",
        "172.25.*",
        "172.26.*",
        "172.27.*",
        "172.28.*",
        "172.29.*",
        "172.30.*",
        "172.31.*",
        "192.168.*",
        "[::1]",
        "*.local"
    )

    private val IRAN_BYPASS_ENTRIES = listOf(
        "*.ir",
        "*.shaparak.com",
        "*.digikala.com",
        "*.aparat.com",
        "*.varzesh3.com"
    )

    val isWindowsOs: Boolean by lazy {
        System.getProperty("os.name").orEmpty().lowercase().contains("win")
    }

    fun isRunningAsAdmin(): Boolean {
        if (!isWindowsOs) return false
        Shell32AdminExt.INSTANCE?.let {
            return runCatching { it.IsUserAnAdmin() }.getOrDefault(false)
        }
        return try {
            val proc = ProcessBuilder("net", "session")
                .redirectErrorStream(true)
                .start()
            proc.waitFor(2, TimeUnit.SECONDS)
            proc.exitValue() == 0
        } catch (_: Throwable) {
            false
        }
    }

    private const val PREF_PENDING_ADMIN_ACTION = "kpc_pending_admin_action"

    fun consumePendingAdminAction(): String {
        val action = DesktopPrefs.getString(PREF_PENDING_ADMIN_ACTION, "").trim()
        if (action.isNotEmpty()) {
            DesktopPrefs.putString(PREF_PENDING_ADMIN_ACTION, "")
        }
        return action
    }

    /**
     * Seamlessly restarts this app in Administrator mode for a privileged action (e.g. Full TUN, OpenVPN, WinDivert)
     * and IMMEDIATELY exits the current non-admin window so ZERO duplicate windows remain open.
     * The new elevated window reads `pendingAction` on startup and executes it automatically.
     */
    fun relaunchElevatedAndExit(pendingAction: String, onBeforeExit: () -> Unit = {}): Boolean {
        if (!isWindowsOs) return false
        if (isRunningAsAdmin()) return true
        if (pendingAction.isNotBlank()) {
            DesktopPrefs.putString(PREF_PENDING_ADMIN_ACTION, pendingAction.trim())
        }
        val launched = relaunchAsAdmin()
        if (launched) {
            runCatching { onBeforeExit() }
            kotlin.system.exitProcess(0)
        } else if (pendingAction.isNotBlank()) {
            DesktopPrefs.putString(PREF_PENDING_ADMIN_ACTION, "")
        }
        return launched
    }

    fun relaunchAsAdmin(): Boolean {
        if (!isWindowsOs) return false
        return try {
            val currentExe = ProcessHandle.current().info().command().orElse("")
            val cmdArgs = ProcessHandle.current().info().arguments().orElse(emptyArray())
            if (currentExe.isBlank()) return false
            val joinedArgs = cmdArgs.joinToString(" ") { arg ->
                if (arg.contains(" ")) "\"$arg\"" else arg
            }
            val instance = Shell32.INSTANCE.ShellExecute(
                null,
                "runas",
                currentExe,
                joinedArgs.ifBlank { null },
                File(".").absolutePath,
                1 // SW_SHOWNORMAL
            )
            val code = instance.toLong()
            code > 32L
        } catch (e: Throwable) {
            AppLogger.warn("Admin", "Failed to restart with Administrator privileges: ${e.message}")
            false
        }
    }

    fun enableSystemProxy(
        host: String = "127.0.0.1",
        httpPort: Int,
        bypassIran: Boolean,
        extraBypass: String = ""
    ): Boolean {
        if (!isWindowsOs) return false
        return try {
            backupCurrentProxyIfNeeded()

            val entries = mutableListOf<String>()
            entries.addAll(BASE_BYPASS_ENTRIES)
            if (bypassIran) {
                entries.addAll(IRAN_BYPASS_ENTRIES)
            }
            extraBypass.split(";", ",", "\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { entries.add(it) }
            entries.add("<local>")
            val bypassStr = entries.distinct().joinToString(";")
            val proxyServerValue = "$host:$httpPort"

            Advapi32Util.registrySetIntValue(
                WinReg.HKEY_CURRENT_USER,
                INTERNET_SETTINGS_KEY,
                "ProxyEnable",
                1
            )
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER,
                INTERNET_SETTINGS_KEY,
                "ProxyServer",
                proxyServerValue
            )
            Advapi32Util.registrySetStringValue(
                WinReg.HKEY_CURRENT_USER,
                INTERNET_SETTINGS_KEY,
                "ProxyOverride",
                bypassStr
            )
            // Clear any conflicting PAC/AutoConfigURL so browsers cannot bypass System Proxy
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "AutoConfigURL")) {
                runCatching { Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "AutoConfigURL") }
            }
            // Apply atomically via official Win32 INTERNET_OPTION_PER_CONNECTION_OPTION (updates DefaultConnectionSettings for Chrome/Edge/UWP!)
            applyWinInetPerConnectionProxy(enabled = true, proxyServer = proxyServerValue, proxyBypass = bypassStr)
            notifyWinInetChanged()
            AppLogger.success("WinProxy", "Windows System Proxy enabled -> $proxyServerValue (Bypass IR: $bypassIran)")
            true
        } catch (e: Throwable) {
            AppLogger.error("WinProxy", "Could not configure Windows System Proxy: ${e.message}")
            false
        }
    }

    fun disableSystemProxy(): Boolean {
        if (!isWindowsOs) return false
        return try {
            val guardFile = AppPaths.proxyGuardFile
            if (guardFile.isFile) {
                val backup = runCatching { JSONObject(guardFile.readText(Charsets.UTF_8)) }.getOrNull()
                if (backup != null) {
                    val prevEnable = backup.optInt("proxyEnable", 0)
                    val prevServer = backup.optString("proxyServer", "")
                    val prevOverride = backup.optString("proxyOverride", "")
                    val wasOwnProxy = prevServer.startsWith("127.0.0.1:108")
                    if (!wasOwnProxy && prevEnable == 1 && prevServer.isNotBlank()) {
                        Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable", 1)
                        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer", prevServer)
                        Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyOverride", prevOverride)
                        applyWinInetPerConnectionProxy(enabled = true, proxyServer = prevServer, proxyBypass = prevOverride)
                    } else {
                        Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable", 0)
                        applyWinInetPerConnectionProxy(enabled = false, proxyServer = "", proxyBypass = "")
                    }
                } else {
                    Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable", 0)
                    applyWinInetPerConnectionProxy(enabled = false, proxyServer = "", proxyBypass = "")
                }
                runCatching { guardFile.delete() }
            } else {
                Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable", 0)
                applyWinInetPerConnectionProxy(enabled = false, proxyServer = "", proxyBypass = "")
            }
            notifyWinInetChanged()
            AppLogger.info("WinProxy", "Windows System Proxy disabled cleanly")
            true
        } catch (e: Throwable) {
            AppLogger.warn("WinProxy", "Failed disabling Windows System Proxy: ${e.message}")
            false
        }
    }

    fun recoverOrphanedSystemProxyOnStartup() {
        if (!isWindowsOs) return
        try {
            val guardFile = AppPaths.proxyGuardFile
            val currentEnabled = runCatching {
                Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable")
            }.getOrDefault(0)
            val currentServer = runCatching {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer")
            }.getOrDefault("")

            if (guardFile.isFile || (currentEnabled == 1 && currentServer.startsWith("127.0.0.1:108"))) {
                AppLogger.warn("ProxyGuard", "Recovered orphaned Windows System Proxy ($currentServer) from previous session")
                disableSystemProxy()
            }
        } catch (_: Throwable) {
        }
    }

    fun readCurrentSystemProxySummary(): String {
        if (!isWindowsOs) return "Unsupported OS"
        return try {
            val en = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable")
            val srv = if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer")) {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer")
            } else ""
            if (en == 1 && srv.isNotBlank()) "ON ($srv)" else "OFF"
        } catch (_: Throwable) {
            "OFF"
        }
    }

    private fun backupCurrentProxyIfNeeded() {
        val guardFile = AppPaths.proxyGuardFile
        if (guardFile.isFile) return
        try {
            val prevEnable = if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable")) {
                Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable")
            } else 0
            val prevServer = if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer")) {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer")
            } else ""
            val prevOverride = if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyOverride")) {
                Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyOverride")
            } else ""

            val json = JSONObject().apply {
                put("proxyEnable", prevEnable)
                put("proxyServer", prevServer)
                put("proxyOverride", prevOverride)
                put("timestamp", System.currentTimeMillis())
            }
            guardFile.writeText(json.toString(2), Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    /**
     * Atomically applies Windows System Proxy via official WinINet `INTERNET_OPTION_PER_CONNECTION_OPTION (75)`.
     * Updates both Registry values AND `Connections\DefaultConnectionSettings` binary blob (identical to native Win32 proxy setters)
     * so Chrome, Edge, Electron, WinHTTP, and UWP apps immediately route all requests without stale cache leaks.
     */
    private fun applyWinInetPerConnectionProxy(enabled: Boolean, proxyServer: String, proxyBypass: String): Boolean {
        return runCatching {
            val lib = WinInetLib.INSTANCE ?: return@runCatching false
            val optCount = if (enabled) 3 else 1
            val firstOpt = InternetPerConnOptionW()
            val opts = firstOpt.toArray(optCount) as Array<InternetPerConnOptionW>

            opts[0].dwOption = WinInetLib.INTERNET_PER_CONN_FLAGS
            opts[0].value.setType(Int::class.javaPrimitiveType)
            opts[0].value.dwValue = if (enabled) {
                WinInetLib.PROXY_TYPE_DIRECT or WinInetLib.PROXY_TYPE_PROXY
            } else {
                WinInetLib.PROXY_TYPE_DIRECT
            }
            opts[0].write()

            if (enabled) {
                opts[1].dwOption = WinInetLib.INTERNET_PER_CONN_PROXY_SERVER
                opts[1].value.setType(WString::class.java)
                opts[1].value.pszValue = WString(proxyServer)
                opts[1].write()

                opts[2].dwOption = WinInetLib.INTERNET_PER_CONN_PROXY_BYPASS
                opts[2].value.setType(WString::class.java)
                opts[2].value.pszValue = WString(proxyBypass)
                opts[2].write()
            }

            val list = InternetPerConnOptionListW()
            list.dwSize = list.size()
            list.pszConnection = null // LAN / default connection
            list.dwOptionCount = optCount
            list.dwOptionError = 0
            list.pOptions = opts[0].pointer
            list.write()

            lib.InternetSetOptionW(
                null,
                WinInetLib.INTERNET_OPTION_PER_CONNECTION_OPTION,
                list.pointer,
                list.size()
            )
        }.getOrDefault(false)
    }

    private fun notifyWinInetChanged() {
        runCatching {
            val lib = WinInetLib.INSTANCE ?: return@runCatching
            lib.InternetSetOptionW(null, WinInetLib.INTERNET_OPTION_SETTINGS_CHANGED, null, 0)
            lib.InternetSetOptionW(null, WinInetLib.INTERNET_OPTION_REFRESH, null, 0)
        }
    }

    fun isLaunchAtStartupEnabled(): Boolean {
        if (!isWindowsOs) return false
        return runCatching {
            Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, STARTUP_RUN_KEY, STARTUP_APP_NAME)
        }.getOrDefault(false)
    }

    fun setLaunchAtStartup(enabled: Boolean): Boolean {
        if (!isWindowsOs) return false
        return try {
            if (enabled) {
                val exePath = resolveLaunchCommandForStartup()
                if (exePath.isBlank()) return false
                Advapi32Util.registrySetStringValue(
                    WinReg.HKEY_CURRENT_USER,
                    STARTUP_RUN_KEY,
                    STARTUP_APP_NAME,
                    exePath
                )
            } else if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, STARTUP_RUN_KEY, STARTUP_APP_NAME)) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, STARTUP_RUN_KEY, STARTUP_APP_NAME)
            }
            true
        } catch (e: Throwable) {
            AppLogger.warn("Startup", "Could not update Windows Startup registry: ${e.message}")
            false
        }
    }

    private fun resolveLaunchCommandForStartup(): String {
        val cmd = ProcessHandle.current().info().command().orElse("")
        if (cmd.endsWith("KeepConnectPro.exe", ignoreCase = true)) {
            return "\"$cmd\" --minimized"
        }
        val bat = File("run_windows.bat").absoluteFile
        if (bat.isFile) {
            return "\"${bat.absolutePath}\""
        }
        return if (cmd.isNotBlank()) "\"$cmd\"" else ""
    }

    fun flushWindowsDnsCache(): Boolean {
        if (!isWindowsOs) return false
        return try {
            val proc = ProcessBuilder("ipconfig", "/flushdns")
                .redirectErrorStream(true)
                .start()
            proc.inputStream.bufferedReader().readText()
            proc.waitFor(4, TimeUnit.SECONDS)
            val ok = proc.exitValue() == 0
            if (ok) AppLogger.info("DNS", "Windows DNS resolver cache flushed")
            ok
        } catch (_: Throwable) {
            false
        }
    }

    fun detectLanInterfaces(): List<Pair<String, String>> {
        return try {
            val scored = mutableListOf<Triple<Int, String, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            val excludedTokens = listOf(
                "wintun", "keepconnect", "keepping", "sing-box", "tap-windows",
                "vmware", "vmnet", "virtualbox", "vbox", "hyper-v", "wsl",
                "vethernet", "docker", "bluetooth", "teredo", "isatap",
                "tailscale", "zerotier", "radmin", "hamachi", "openvpn",
                "wireguard", "npcap", "loopback", "pseudo"
            )
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val display = nif.displayName.orEmpty().trim()
                val dispLow = (display + " " + nif.name.orEmpty()).lowercase()
                if (excludedTokens.any { dispLow.contains(it) }) continue

                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isBlank() || ip.startsWith("169.254.") || ip.startsWith("172.19.")) continue
                        val score = when {
                            ip.startsWith("192.168.137.") -> 100 // Windows Mobile Hotspot / ICS
                            dispLow.contains("wi-fi") || dispLow.contains("wifi") || dispLow.contains("wireless") || dispLow.contains("wlan") -> 95
                            dispLow.contains("ethernet") || dispLow.contains("lan") || dispLow.contains("realtek") || dispLow.contains("intel") -> 90
                            ip.startsWith("192.168.") -> 80
                            ip.startsWith("10.") -> 75
                            addr.isSiteLocalAddress -> 70
                            else -> 40
                        }
                        val shortLabel = when {
                            ip.startsWith("192.168.137.") -> "Hotspot"
                            dispLow.contains("wi-fi") || dispLow.contains("wifi") || dispLow.contains("wireless") || dispLow.contains("wlan") -> "Wi-Fi"
                            dispLow.contains("ethernet") -> "Ethernet"
                            else -> display.take(18).ifBlank { nif.name ?: "LAN" }
                        }
                        scored.add(Triple(score, shortLabel, ip))
                    }
                }
            }
            scored.sortedByDescending { it.first }
                .distinctBy { it.third }
                .map { it.second to it.third }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun detectLanIpv4Addresses(): List<String> = detectLanInterfaces().map { it.second }

    /**
     * Zero-spawn, language-independent Windows adapter byte counter via native `iphlpapi.dll!GetIfTable`.
     * Reads total OutOctets (Tx) and InOctets (Rx) across non-loopback UP interfaces in <0.1ms.
     */
    fun readSystemNetworkBytesFast(): Pair<Long, Long>? {
        if (!isWindowsOs) return null
        val api = IpHlpApiNative.INSTANCE ?: return null
        return try {
            val sizeRef = IntByReference(0)
            api.GetIfTable(null, sizeRef, false)
            val needed = sizeRef.value
            if (needed <= 4 || needed > 2 * 1024 * 1024) return null
            val mem = Memory(needed.toLong())
            if (api.GetIfTable(mem, sizeRef, false) != 0) return null
            val numEntries = mem.getInt(0L)
            // MIB_IFROW size on Windows is 860 bytes:
            // offset 516 = dwType (IF_TYPE_SOFTWARE_LOOPBACK = 24), offset 552 = dwInOctets, offset 576 = dwOutOctets
            val rowSize = 860L
            var totalIn = 0L
            var totalOut = 0L
            for (i in 0 until numEntries) {
                val base = 4L + (i * rowSize)
                if (base + rowSize > needed) break
                val ifType = mem.getInt(base + 516L)
                if (ifType == 24) continue // skip loopback
                val inOctets = mem.getInt(base + 552L).toLong() and 0xFFFFFFFFL
                val outOctets = mem.getInt(base + 576L).toLong() and 0xFFFFFFFFL
                totalIn += inOctets
                totalOut += outOctets
            }
            totalOut to totalIn
        } catch (_: Throwable) {
            null
        }
    }

    private fun rgbToColorRef(r: Int, g: Int, b: Int): Int =
        ((b and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (r and 0xFF)

    /**
     * Styles the native Windows 10/11 window title bar, caption text, rounded corners, and window border
     * via `dwmapi.dll!DwmSetWindowAttribute` so it seamlessly matches the active KeepConnect Pro theme
     * while preserving 100% native resize, Snap Layouts, and multi-DPI behavior.
     */
    fun applyThemedWindowChrome(
        awtWindow: Window,
        themeMode: ThemeMode,
        isConnected: Boolean = false,
        isMinimized: Boolean = false
    ): Boolean {
        if (!isWindowsOs) return false
        val dwm = DwmApiNative.INSTANCE ?: return false
        return try {
            val hwndPtr = Native.getWindowPointer(awtWindow) ?: return false
            val hwnd = WinDef.HWND(hwndPtr)

            val isDark = isMinimized || themeMode != ThemeMode.LIGHT
            val darkVal = IntByReference(if (isDark) 1 else 0)
            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_USE_IMMERSIVE_DARK_MODE, darkVal.pointer, 4)
            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_USE_IMMERSIVE_DARK_MODE_PRE20H1, darkVal.pointer, 4)

            val roundVal = IntByReference(DwmApiNative.DWMWCP_ROUND)
            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_WINDOW_CORNER_PREFERENCE, roundVal.pointer, 4)

            val captionColor = when {
                isMinimized -> rgbToColorRef(0x26, 0x18, 0x05) // Warm amber-bronze minimized state
                themeMode == ThemeMode.AURORA_3D -> rgbToColorRef(0x0A, 0x06, 0x1C)
                themeMode == ThemeMode.DARK -> rgbToColorRef(0x06, 0x0D, 0x1A)
                else -> rgbToColorRef(0xEE, 0xF4, 0xFA)
            }
            val textColor = when {
                isMinimized -> rgbToColorRef(0xFD, 0xE6, 0x8A)
                themeMode == ThemeMode.AURORA_3D -> rgbToColorRef(0xF5, 0xF3, 0xFF)
                themeMode == ThemeMode.DARK -> rgbToColorRef(0xF1, 0xF5, 0xF9)
                else -> rgbToColorRef(0x0F, 0x17, 0x2A)
            }
            val borderColor = when {
                isMinimized -> rgbToColorRef(0xF5, 0x9E, 0x0B) // Golden amber minimized border
                isConnected -> rgbToColorRef(0x10, 0xB9, 0x81) // Live Emerald glow border when VPN connected
                themeMode == ThemeMode.AURORA_3D -> rgbToColorRef(0x3E, 0x2B, 0x7D)
                themeMode == ThemeMode.DARK -> rgbToColorRef(0x1F, 0x35, 0x50)
                else -> rgbToColorRef(0xCB, 0xD5, 0xE1)
            }

            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_CAPTION_COLOR, IntByReference(captionColor).pointer, 4)
            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_TEXT_COLOR, IntByReference(textColor).pointer, 4)
            dwm.DwmSetWindowAttribute(hwnd, DwmApiNative.DWMWA_BORDER_COLOR, IntByReference(borderColor).pointer, 4)

            // Match AWT backing canvas color so there is zero white flash during resize
            awtWindow.background = when {
                isMinimized -> java.awt.Color(0x26, 0x18, 0x05)
                themeMode == ThemeMode.AURORA_3D -> java.awt.Color(0x0A, 0x06, 0x1C)
                themeMode == ThemeMode.DARK -> java.awt.Color(0x06, 0x0D, 0x1A)
                else -> java.awt.Color(0xEE, 0xF4, 0xFA)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    // ==================== ZERO-LEAK WINDOWS KILL SWITCH (WFP FIREWALL + PROXY GUARD) ====================

    private const val KS_RULE_PREFIX = "KeepConnectPro_KillSwitch_"

    @Volatile
    var isKillSwitchActive: Boolean = false
        private set

    private fun runNetshSilent(vararg args: String): Boolean {
        return try {
            val proc = ProcessBuilder(listOf("netsh") + args)
                .redirectErrorStream(true)
                .start()
            proc.inputStream.bufferedReader().readText()
            proc.waitFor(5, TimeUnit.SECONDS)
            proc.exitValue() == 0
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Engages a leak-proof Windows Kill Switch:
     * - With Admin rights: uses Windows Filtering Platform (`netsh advfirewall`) default-deny outbound policy
     *   with explicit allow rules ONLY for Loopback, active VPN server endpoint IPs, KeepConnect core binaries,
     *   DHCP, and (optionally) local LAN subnets — guaranteeing zero IP/DNS leaks if the tunnel drops.
     * - Without Admin rights: records active guard state so if the core crashes unexpectedly, Windows System Proxy
     *   is locked to blackhole `127.0.0.1:9` instead of leaking unencrypted traffic.
     */
    fun engageKillSwitch(
        allowedServerIps: List<String> = emptyList(),
        allowLan: Boolean = true
    ): Pair<Boolean, String> {
        if (!isWindowsOs) return false to "Kill Switch is Windows-only"
        if (!isRunningAsAdmin()) {
            isKillSwitchActive = true
            runCatching { AppPaths.killSwitchGuardFile.writeText("proxy-only", Charsets.UTF_8) }
            AppLogger.info("KillSwitch", "Proxy-Level Kill Switch armed (run as Admin for kernel WFP Firewall Kill Switch)")
            return true to "Kill Switch armed (Proxy Guard)"
        }
        return try {
            // Write guard flag first so crash/power-loss always recovers cleanly on next launch
            AppPaths.killSwitchGuardFile.parentFile?.mkdirs()
            AppPaths.killSwitchGuardFile.writeText("wfp-firewall", Charsets.UTF_8)
            clearKillSwitchFirewallRulesOnly()

            // 1. Allow Loopback & DHCP
            runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}Loopback", "dir=out", "action=allow", "remoteip=127.0.0.0/8,::1", "profile=any")
            runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}DHCP", "dir=out", "action=allow", "protocol=UDP", "localport=68", "remoteport=67", "profile=any")

            // 2. Allow LAN subnets if Bypass Domestic & LAN / LAN Share is enabled
            if (allowLan) {
                runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}LAN", "dir=out", "action=allow", "remoteip=192.168.0.0/16,10.0.0.0/8,172.16.0.0/12,169.254.0.0/16,100.64.0.0/10", "profile=any")
            }

            // 3. Allow VPN tunnel virtual subnets (Wintun IPv4+IPv6 / Sing-box / OpenVPN)
            runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}TUN", "dir=out", "action=allow", "localip=172.19.0.0/16,172.16.0.0/16,10.8.0.0/16,fdfe:dcba:9876::/64", "profile=any")

            // 4. Allow active VPN server IPs (strictly validated IPv4 & IPv6 literals — zero injection surface)
            val validIps = allowedServerIps
                .map { it.trim().removeSurrounding("[", "]") }
                .filter { ip ->
                    ip.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) ||
                        (ip.contains(":") && ip.matches(Regex("^[0-9a-fA-F:]+$")))
                }
                .distinct()
            if (validIps.isNotEmpty()) {
                runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}Server", "dir=out", "action=allow", "remoteip=${validIps.joinToString(",")}", "profile=any")
            }

            // 5. Allow KeepConnect Pro core binaries so encrypted tunnel handshakes & reconnects succeed
            val coreBins = mutableListOf<File>()
            AppPaths.coresDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("exe", ignoreCase = true) }
                .take(16)
                .forEach { coreBins.add(it) }
            ProcessHandle.current().info().command().orElse("").takeIf { it.endsWith(".exe", true) }?.let {
                val f = File(it)
                if (f.isFile) coreBins.add(f)
            }
            coreBins.distinctBy { it.absolutePath.lowercase() }.forEachIndexed { idx, exe ->
                runNetshSilent("advfirewall", "firewall", "add", "rule", "name=${KS_RULE_PREFIX}Core_$idx", "dir=out", "action=allow", "program=${exe.absolutePath}", "profile=any")
            }

            // 6. Engage WFP Default-Deny Outbound Policy (Zero-Leak Lock)
            val locked = runNetshSilent("advfirewall", "set", "allprofiles", "firewallpolicy", "blockinbound,blockoutbound")
            if (!locked) {
                disengageKillSwitch()
                return false to "Could not activate Windows Firewall Kill Switch"
            }
            isKillSwitchActive = true
            AppLogger.success("KillSwitch", "WFP Firewall Kill Switch ENGAGED (zero-leak outbound lock active)")
            true to "Windows Firewall Kill Switch active (Zero-Leak)"
        } catch (e: Throwable) {
            disengageKillSwitch()
            false to "Kill Switch error: ${e.message}"
        }
    }

    /**
     * Engages non-admin blackhole proxy lock on unexpected core crash when Kill Switch is enabled.
     */
    fun engageProxyBlackholeGuard() {
        if (!isWindowsOs) return
        try {
            backupCurrentProxyIfNeeded()
            Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyEnable", 1)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, INTERNET_SETTINGS_KEY, "ProxyServer", "127.0.0.1:9")
            notifyWinInetChanged()
            AppLogger.warn("KillSwitch", "Core dropped unexpectedly -> Proxy Blackhole Kill Switch locked traffic to prevent leak")
        } catch (_: Throwable) {
        }
    }

    fun disengageKillSwitch(): Boolean {
        if (!isWindowsOs) return false
        isKillSwitchActive = false
        val hadGuard = AppPaths.killSwitchGuardFile.isFile
        val mode = runCatching { if (hadGuard) AppPaths.killSwitchGuardFile.readText(Charsets.UTF_8).trim() else "" }.getOrDefault("")
        if (isRunningAsAdmin() && (mode == "wfp-firewall" || !hadGuard)) {
            runNetshSilent("advfirewall", "set", "allprofiles", "firewallpolicy", "blockinbound,allowoutbound")
            clearKillSwitchFirewallRulesOnly()
        }
        runCatching { AppPaths.killSwitchGuardFile.delete() }
        if (hadGuard) {
            AppLogger.info("KillSwitch", "Kill Switch disengaged cleanly (normal outbound traffic restored)")
        }
        return true
    }

    fun recoverOrphanedKillSwitchOnStartup() {
        if (!isWindowsOs) return
        if (AppPaths.killSwitchGuardFile.isFile) {
            AppLogger.warn("KillSwitch", "Recovering orphaned Kill Switch state from previous session...")
            disengageKillSwitch()
        }
    }

    private fun clearKillSwitchFirewallRulesOnly() {
        val names = listOf("Loopback", "DHCP", "LAN", "TUN", "Server") + (0..18).map { "Core_$it" }
        names.forEach { suffix ->
            runNetshSilent("advfirewall", "firewall", "delete", "rule", "name=${KS_RULE_PREFIX}$suffix")
        }
    }

    // ==================== WINDOWS DEFENDER FIREWALL FOR LAN PROXY SHARE ====================

    private const val LAN_FW_RULE_NAME = "KeepConnectPro_LANShare_In"
    private const val FW_POLICY_ROOT = "SYSTEM\\CurrentControlSet\\Services\\SharedAccess\\Parameters\\FirewallPolicy"
    private const val FW_RULES_KEY = "$FW_POLICY_ROOT\\FirewallRules"

    /**
     * Checks via HKLM Registry (fast, locale-independent, works without Admin) whether any Windows Defender
     * Firewall profile (Domain, Private/Standard, or Public) is currently enabled.
     */
    fun isWindowsFirewallEnabled(): Boolean {
        if (!isWindowsOs) return false
        val profiles = listOf("StandardProfile", "PublicProfile", "DomainProfile")
        return profiles.any { prof ->
            runCatching {
                Advapi32Util.registryGetIntValue(
                    WinReg.HKEY_LOCAL_MACHINE,
                    "$FW_POLICY_ROOT\\$prof",
                    "EnableFirewall"
                ) == 1
            }.getOrDefault(false)
        }
    }

    /**
     * Checks via HKLM Registry whether our inbound LAN Share Firewall rule exists and allows the requested port.
     */
    fun isLanShareFirewallRulePresent(requiredPort: Int = 0): Boolean {
        if (!isWindowsOs) return true
        return runCatching {
            val values = Advapi32Util.registryGetValues(WinReg.HKEY_LOCAL_MACHINE, FW_RULES_KEY)
            values.values.any { rawVal ->
                val s = rawVal?.toString().orEmpty()
                val matchesRule = s.contains("Name=$LAN_FW_RULE_NAME", ignoreCase = true) &&
                    s.contains("Action=Allow", ignoreCase = true) &&
                    s.contains("Active=TRUE", ignoreCase = true) &&
                    s.contains("Dir=In", ignoreCase = true)
                if (!matchesRule) return@any false
                if (requiredPort !in 1024..65535) return@any true
                val portToken = "LPort=$requiredPort"
                s.contains("$portToken|", ignoreCase = true) ||
                    s.endsWith(portToken, ignoreCase = true) ||
                    s.contains(",$requiredPort,", ignoreCase = true) ||
                    s.contains("=$requiredPort,", ignoreCase = true) ||
                    s.contains(",$requiredPort|", ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    /**
     * Creates a hardened Windows Defender Firewall inbound Allow rule ONLY for private LAN / Hotspot / Link-Local
     * subnets across Domain, Private, and Public profiles on the strictly validated local proxy TCP ports.
     * Public Internet IPs remain 100% blocked at the Windows Filtering Platform kernel level.
     */
    fun ensureLanShareFirewallRule(ports: List<Int>): Pair<Boolean, String> {
        if (!isWindowsOs) return true to "Non-Windows OS"
        val cleanPorts = ports.filter { it in 1024..65535 }.distinct().sorted()
        if (cleanPorts.isEmpty()) return false to "No valid LAN proxy ports specified"
        if (!isRunningAsAdmin()) {
            if (!isWindowsFirewallEnabled()) {
                return true to "Windows Firewall is OFF (LAN ports open)"
            }
            if (isLanShareFirewallRulePresent(cleanPorts.first())) {
                return true to "LAN Firewall rule already active"
            }
            return false to "Administrator permission required to add Windows Firewall LAN inbound rule"
        }
        return try {
            val portArg = cleanPorts.joinToString(",")
            runNetshSilent("advfirewall", "firewall", "delete", "rule", "name=$LAN_FW_RULE_NAME")
            val added = runNetshSilent(
                "advfirewall", "firewall", "add", "rule",
                "name=$LAN_FW_RULE_NAME",
                "dir=in",
                "action=allow",
                "protocol=TCP",
                "localport=$portArg",
                "remoteip=localsubnet,192.168.0.0/16,10.0.0.0/8,172.16.0.0/12,169.254.0.0/16,100.64.0.0/10,fe80::/10,fc00::/7",
                "profile=any",
                "enable=yes"
            )
            if (added) {
                AppLogger.success("LANShare", "Windows Firewall inbound LAN rule opened for TCP ports [$portArg] (LAN subnets only)")
                true to "Windows Firewall opened for LAN ports $portArg"
            } else {
                // Fallback via PowerShell New-NetFirewallRule if netsh advfirewall helper is unavailable
                val psCmd = "Remove-NetFirewallRule -DisplayName '$LAN_FW_RULE_NAME' -ErrorAction SilentlyContinue; " +
                    "New-NetFirewallRule -DisplayName '$LAN_FW_RULE_NAME' -Direction Inbound -Action Allow -Protocol TCP " +
                    "-LocalPort @($portArg) -RemoteAddress @('LocalSubnet','192.168.0.0/16','10.0.0.0/8','172.16.0.0/12','100.64.0.0/10') -Profile Any | Out-Null"
                val proc = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", psCmd)
                    .redirectErrorStream(true)
                    .start()
                proc.inputStream.bufferedReader().readText()
                proc.waitFor(8, TimeUnit.SECONDS)
                if (proc.exitValue() == 0) {
                    AppLogger.success("LANShare", "Windows Firewall inbound LAN rule opened via NetFirewall for TCP ports [$portArg]")
                    true to "Windows Firewall opened for LAN ports $portArg"
                } else {
                    AppLogger.warn("LANShare", "Could not register Windows Firewall LAN rule for ports [$portArg]")
                    false to "Could not add Windows Firewall inbound rule"
                }
            }
        } catch (e: Throwable) {
            false to "Firewall rule error: ${e.message}"
        }
    }

    fun removeLanShareFirewallRule(): Boolean {
        if (!isWindowsOs || !isRunningAsAdmin()) return false
        return runNetshSilent("advfirewall", "firewall", "delete", "rule", "name=$LAN_FW_RULE_NAME")
    }
}
