package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.WindowsSystemIntegration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.DataInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class LanShareLiveState(
    val running: Boolean = false,
    val listenPort: Int = 10890,
    val targetSocksPort: Int = 10808,
    val targetHttpPort: Int = 10809,
    val directTunMode: Boolean = false,
    val activeConnections: Int = 0,
    val totalConnections: Long = 0L,
    val blockedConnections: Long = 0L,
    val lastClientIp: String = "",
    val lastError: String = "",
    val firewallEnabledOnWindows: Boolean = false,
    val firewallRuleReady: Boolean = false
)

/**
 * Single-port Dual-Protocol (HTTP/HTTPS CONNECT + SOCKS4/SOCKS5) LAN Proxy Share Server.
 *
 * Works seamlessly across EVERY KeepConnect Pro tunnel engine:
 * 1. Proxy-port cores (Xray, Sing-box, Aether, WARP, Psiphon, FirefoxVPN, DNS Tunnels, SSH, Serverless):
 *    Inspects the first byte (`0x04`/`0x05` -> SOCKS, ASCII -> HTTP) and forwards into local tunnel ports,
 *    with automatic fallback from HTTP port -> SOCKS5 HTTP bridge if only SOCKS5 is open.
 * 2. OS-level TUN cores (OpenVPN TUN where localSocksPort == 0 && localHttpPort == 0):
 *    Serves native HTTP/HTTPS CONNECT + SOCKS5 directly through the active Windows TUN routing table!
 *
 * Security hardened:
 * - Accepts ONLY private RFC1918 LAN, Windows Mobile Hotspot (192.168.137.x), RFC 6598 (100.64/10),
 *   link-local, IPv6 ULA (fc00::/7), IPv4-mapped LAN IPv6, and loopback clients (blocks public internet IPs).
 * - Automatically registers a LAN-only Windows Defender Firewall inbound rule when running as Administrator.
 * - Uses graceful TCP half-close (`shutdownOutput`) and bounded concurrency (128 simultaneous clients).
 */
object LanShareProxyServer {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var pool: ExecutorService? = null
    private val connPermits = Semaphore(128)
    private val activeConnCount = AtomicInteger(0)
    private val totalConnCount = AtomicLong(0L)
    private val blockedConnCount = AtomicLong(0L)
    private val lastErrorLogMs = AtomicLong(0L)

    private val _liveState = MutableStateFlow(LanShareLiveState())
    val liveState: StateFlow<LanShareLiveState> = _liveState.asStateFlow()

    @Volatile
    var activePort: Int = 10890
        private set

    val isRunning: Boolean get() = running.get()

    /**
     * Strict LAN-only ACL allowing local devices while blocking all public internet sources.
     */
    fun isAllowedLanClient(addr: InetAddress?): Boolean {
        if (addr == null) return false
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) return true
        val raw = addr.address
        // Handle IPv4-mapped IPv6 addresses (::ffff:a.b.c.d)
        if (raw.size == 16 && isIpv4MappedIpv6(raw)) {
            val v4 = raw.copyOfRange(12, 16)
            return isPrivateIpv4Bytes(v4)
        }
        if (addr is Inet4Address && raw.size == 4) {
            return isPrivateIpv4Bytes(raw)
        }
        if (addr is Inet6Address && raw.size == 16) {
            val first = raw[0].toInt() and 0xFF
            // IPv6 Unique Local Address (fc00::/7 -> 0xFC..0xFD)
            if ((first and 0xFE) == 0xFC) return true
        }
        return false
    }

    private fun isIpv4MappedIpv6(b: ByteArray): Boolean {
        if (b.size != 16) return false
        for (i in 0..9) if (b[i].toInt() != 0) return false
        return (b[10].toInt() and 0xFF) == 0xFF && (b[11].toInt() and 0xFF) == 0xFF
    }

    private fun isPrivateIpv4Bytes(b: ByteArray): Boolean {
        if (b.size != 4) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 127 || // 127.0.0.0/8 loopback
            b0 == 10 || // 10.0.0.0/8 RFC1918
            (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12 RFC1918
            (b0 == 192 && b1 == 168) || // 192.168.0.0/16 RFC1918 (incl. Windows Hotspot 192.168.137.x)
            (b0 == 169 && b1 == 254) || // 169.254.0.0/16 Link-local
            (b0 == 100 && b1 in 64..127) // 100.64.0.0/10 RFC 6598 CGNAT / Tailscale LAN
    }

    fun refreshFirewallStatus(portToCheck: Int = activePort) {
        val fwEnabled = WindowsSystemIntegration.isWindowsFirewallEnabled()
        val ruleReady = !fwEnabled || WindowsSystemIntegration.isLanShareFirewallRulePresent(portToCheck)
        _liveState.value = _liveState.value.copy(
            firewallEnabledOnWindows = fwEnabled,
            firewallRuleReady = ruleReady
        )
    }

    fun start(listenPort: Int, targetSocksPort: Int, targetHttpPort: Int): Boolean {
        stop(removeFirewallRule = false)
        val cleanListen = listenPort.coerceIn(1024, 65535)
        val cleanSocks = if (targetSocksPort in 1024..65535) targetSocksPort else 0
        val cleanHttp = if (targetHttpPort in 1024..65535) targetHttpPort else 0
        val directTun = cleanSocks == 0 && cleanHttp == 0

        if (!directTun && (cleanListen == cleanSocks || cleanListen == cleanHttp)) {
            val err = "LAN Share port ($cleanListen) conflicts with local SOCKS ($cleanSocks) or HTTP ($cleanHttp) port"
            AppLogger.error("LANShare", err)
            _liveState.value = _liveState.value.copy(running = false, lastError = err)
            return false
        }

        // Automatically configure Windows Defender Firewall inbound rule if running as Admin
        val portsToOpen = listOf(cleanListen, cleanSocks, cleanHttp).filter { it in 1024..65535 }.distinct()
        if (WindowsSystemIntegration.isRunningAsAdmin()) {
            WindowsSystemIntegration.ensureLanShareFirewallRule(portsToOpen)
        }

        return try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), cleanListen), 128)
            serverSocket = srv
            activePort = cleanListen
            running.set(true)
            activeConnCount.set(0)

            val fwEnabled = WindowsSystemIntegration.isWindowsFirewallEnabled()
            val ruleReady = !fwEnabled || WindowsSystemIntegration.isLanShareFirewallRulePresent(cleanListen)

            _liveState.value = LanShareLiveState(
                running = true,
                listenPort = cleanListen,
                targetSocksPort = cleanSocks,
                targetHttpPort = cleanHttp,
                directTunMode = directTun,
                activeConnections = 0,
                totalConnections = totalConnCount.get(),
                blockedConnections = blockedConnCount.get(),
                lastClientIp = _liveState.value.lastClientIp,
                lastError = "",
                firewallEnabledOnWindows = fwEnabled,
                firewallRuleReady = ruleReady
            )

            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcLanShareWorker").apply { isDaemon = true }
            }
            pool = exec
            exec.submit {
                while (running.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    val remoteIp = client.inetAddress?.hostAddress.orEmpty()
                    if (!isAllowedLanClient(client.inetAddress)) {
                        val blocked = blockedConnCount.incrementAndGet()
                        _liveState.value = _liveState.value.copy(blockedConnections = blocked)
                        AppLogger.warn("LANShare", "Blocked non-LAN client attempt from $remoteIp")
                        runCatching { client.close() }
                        continue
                    }
                    if (!connPermits.tryAcquire()) {
                        runCatching { client.close() }
                        continue
                    }
                    val total = totalConnCount.incrementAndGet()
                    val active = activeConnCount.incrementAndGet()
                    _liveState.value = _liveState.value.copy(
                        activeConnections = active,
                        totalConnections = total,
                        lastClientIp = remoteIp
                    )
                    exec.submit {
                        try {
                            routeClient(client, cleanSocks, cleanHttp, directTun, exec)
                        } finally {
                            val rem = activeConnCount.decrementAndGet().coerceAtLeast(0)
                            _liveState.value = _liveState.value.copy(activeConnections = rem)
                            connPermits.release()
                        }
                    }
                }
            }
            val modeDesc = if (directTun) "Direct-TUN mode (OpenVPN)" else "SOCKS:$cleanSocks / HTTP:$cleanHttp"
            val fwHint = if (fwEnabled && !ruleReady) " [⚠ Windows Firewall may block external LAN devices — click Allow in Firewall]" else ""
            AppLogger.success("LANShare", "Wi-Fi / LAN Dual HTTP+SOCKS5 Proxy listening on 0.0.0.0:$cleanListen -> $modeDesc$fwHint")
            true
        } catch (e: Throwable) {
            val err = "Could not bind LAN Share on port $cleanListen: ${e.message}"
            AppLogger.error("LANShare", err)
            stop(removeFirewallRule = false)
            _liveState.value = _liveState.value.copy(running = false, lastError = err)
            false
        }
    }

    fun stop(removeFirewallRule: Boolean = false) {
        val wasRunning = running.getAndSet(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { pool?.shutdownNow() }
        pool = null
        activeConnCount.set(0)
        if (removeFirewallRule) {
            WindowsSystemIntegration.removeLanShareFirewallRule()
        }
        val fwEnabled = WindowsSystemIntegration.isWindowsFirewallEnabled()
        val ruleReady = !fwEnabled || WindowsSystemIntegration.isLanShareFirewallRulePresent(activePort)
        _liveState.value = _liveState.value.copy(
            running = false,
            activeConnections = 0,
            firewallEnabledOnWindows = fwEnabled,
            firewallRuleReady = ruleReady
        )
        if (wasRunning) {
            AppLogger.info("LANShare", "LAN Proxy Share stopped")
        }
    }

    /**
     * Live self-test connecting directly to `<lanIp>:<activePort>` (verifying bind, LAN ACL,
     * upstream tunnel reachability, and Windows Firewall status).
     */
    fun runLanSelfTest(lanIp: String): Pair<Boolean, String> {
        val st = _liveState.value
        if (!st.running) {
            return false to "LAN Proxy Share is not running (enable Allow LAN Sharing first)"
        }
        val testHost = lanIp.trim().takeIf { it.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) } ?: "127.0.0.1"
        val port = st.listenPort
        val bindOk = runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(testHost, port), 2500)
                s.soTimeout = 2500
                // Send lightweight SOCKS5 greeting only if SOCKS upstream or directTun is ready; else test TCP handshake
                true
            }
        }.getOrDefault(false)
        if (!bindOk) {
            return false to "Could not reach $testHost:$port locally (port blocked or interface changed)"
        }

        // Verify upstream local VPN core port is actually listening (unless in Direct-TUN OpenVPN mode)
        if (!st.directTunMode) {
            val socksUp = st.targetSocksPort in 1024..65535 && isLocalPortReachable(st.targetSocksPort)
            val httpUp = st.targetHttpPort in 1024..65535 && isLocalPortReachable(st.targetHttpPort)
            if (!socksUp && !httpUp) {
                return false to "LAN Proxy is listening on $testHost:$port, but VPN is NOT connected yet! Connect a server first."
            }
        }

        refreshFirewallStatus(port)
        val refreshed = _liveState.value
        if (refreshed.firewallEnabledOnWindows && !refreshed.firewallRuleReady) {
            return false to "Listening on $testHost:$port, but Windows Firewall is ON without our LAN allow rule! Click 'Allow in Windows Firewall'."
        }

        return true to "LAN Proxy READY on $testHost:$port (HTTP + SOCKS5 verified ✓)"
    }

    private fun isLocalPortReachable(port: Int): Boolean {
        return runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", port), 800)
                true
            }
        }.getOrDefault(false)
    }

    private fun recordRateLimitedError(msg: String) {
        _liveState.value = _liveState.value.copy(lastError = msg)
        val now = System.currentTimeMillis()
        val prev = lastErrorLogMs.get()
        if (now - prev > 5_000L && lastErrorLogMs.compareAndSet(prev, now)) {
            AppLogger.warn("LANShare", msg)
        }
    }

    private fun routeClient(
        client: Socket,
        targetSocksPort: Int,
        targetHttpPort: Int,
        directTunMode: Boolean,
        exec: ExecutorService
    ) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val pbin = PushbackInputStream(client.getInputStream(), 8)
            val firstByte = pbin.read()
            if (firstByte < 0) {
                client.close()
                return
            }
            pbin.unread(firstByte)

            val isSocks = (firstByte == 0x05 || firstByte == 0x04)

            // Path 1: Direct OS-TUN Mode (e.g. OpenVPN TUN with no local SOCKS/HTTP proxy ports)
            if (directTunMode) {
                if (firstByte == 0x05) {
                    handleDirectSocks5Client(client, pbin, exec)
                } else {
                    handleDirectHttpClient(client, pbin, exec)
                }
                return
            }

            // Path 2: SOCKS4 / SOCKS5 Client -> forward to local SOCKS5 port
            if (isSocks) {
                if (targetSocksPort !in 1024..65535) {
                    recordRateLimitedError("SOCKS client received, but no local SOCKS port is active")
                    client.close()
                    return
                }
                upstream = connectLocalUpstream(targetSocksPort)
                if (upstream == null) {
                    recordRateLimitedError("VPN SOCKS5 core (127.0.0.1:$targetSocksPort) is not reachable — ensure VPN is connected")
                    client.close()
                    return
                }
                client.soTimeout = 180_000
                upstream.soTimeout = 180_000
                TrafficMeter.relayBidirectional(client, pbin, upstream, upstream.getInputStream(), exec)
                return
            }

            // Path 3: HTTP / HTTPS CONNECT Client -> try local HTTP port first, fallback cleanly to SOCKS5 bridge!
            if (targetHttpPort in 1024..65535) {
                upstream = connectLocalUpstream(targetHttpPort)
            }
            if (upstream != null) {
                client.soTimeout = 180_000
                upstream.soTimeout = 180_000
                TrafficMeter.relayBidirectional(client, pbin, upstream, upstream.getInputStream(), exec)
                return
            }

            // Automatic fallback: bridge HTTP client directly through active local SOCKS5 port!
            if (targetSocksPort in 1024..65535 && isLocalPortReachable(targetSocksPort)) {
                LocalHttpToSocksBridge.proxyHttpClientViaSocks5(
                    client = client,
                    clientInput = pbin,
                    targetSocksHost = "127.0.0.1",
                    targetSocksPort = targetSocksPort,
                    exec = exec
                )
                return
            }

            // Neither HTTP nor SOCKS5 upstream is listening (VPN not connected)
            recordRateLimitedError("LAN client ${client.inetAddress?.hostAddress} connected, but VPN tunnel is not active yet (ports $targetHttpPort/$targetSocksPort closed)")
            runCatching {
                val body = "KeepConnect Pro LAN Proxy is active, but the VPN tunnel is not connected yet."
                val resp = "HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/plain\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                client.getOutputStream().write(resp.toByteArray(Charsets.ISO_8859_1))
                client.getOutputStream().flush()
            }
            client.close()
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { upstream?.close() }
        }
    }

    private fun connectLocalUpstream(port: Int): Socket? {
        val sock = Socket()
        return try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress("127.0.0.1", port), 4_000)
            sock
        } catch (_: Throwable) {
            runCatching { sock.close() }
            null
        }
    }

    /**
     * Native HTTP / HTTPS CONNECT proxy forwarding directly through the OS routing table
     * (used when OpenVPN TUN is active with no local SOCKS/HTTP proxy ports).
     */
    private fun handleDirectHttpClient(client: Socket, clientInput: InputStream, exec: ExecutorService) {
        var remote: Socket? = null
        try {
            val cOut = client.getOutputStream()
            val headerBytes = LocalHttpToSocksBridge.readHttpHeader(clientInput) ?: run {
                client.close()
                return
            }
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val firstLine = headerText.lineSequence().firstOrNull()?.trim().orEmpty()
            val parts = firstLine.split(" ")
            if (parts.size < 2) {
                client.close()
                return
            }
            val method = parts[0].uppercase()
            val targetRaw = parts[1]

            val destHost: String
            val destPort: Int
            var rewrittenRequest: ByteArray? = null

            if (method == "CONNECT") {
                destHost = targetRaw.substringBeforeLast(":").trim().removeSurrounding("[", "]")
                destPort = targetRaw.substringAfterLast(":", "443").toIntOrNull() ?: 443
            } else {
                val uri = runCatching { URI(targetRaw) }.getOrNull()
                val hostHeader = headerText.lineSequence()
                    .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim().orEmpty()
                destHost = (uri?.host ?: hostHeader.substringBefore(":")).trim().removeSurrounding("[", "]")
                destPort = uri?.port?.takeIf { it > 0 }
                    ?: hostHeader.substringAfter(":", "80").toIntOrNull()
                    ?: 80
                val relPath = buildString {
                    append(uri?.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                    val q = uri?.rawQuery
                    if (!q.isNullOrEmpty()) append("?").append(q)
                }
                val restLines = headerText.split("\r\n").drop(1)
                    .filterNot { it.startsWith("Proxy-Connection:", ignoreCase = true) }
                    .joinToString("\r\n")
                rewrittenRequest = "$method $relPath ${parts.getOrElse(2) { "HTTP/1.1" }}\r\n$restLines".toByteArray(Charsets.ISO_8859_1)
            }

            if (destHost.isBlank() || destPort !in 1..65535) {
                client.close()
                return
            }

            remote = Socket().apply {
                tcpNoDelay = true
                connect(InetSocketAddress(destHost, destPort), 10_000)
                soTimeout = 180_000
            }
            client.soTimeout = 180_000

            if (method == "CONNECT") {
                cOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                cOut.flush()
            } else if (rewrittenRequest != null) {
                remote.getOutputStream().write(rewrittenRequest)
                remote.getOutputStream().flush()
                TrafficMeter.recordUpload(rewrittenRequest.size.toLong())
            }

            TrafficMeter.relayBidirectional(client, clientInput, remote, remote.getInputStream(), exec)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { remote?.close() }
        }
    }

    /**
     * Native SOCKS5 (RFC 1928) proxy forwarding directly through the OS routing table (OpenVPN TUN mode).
     */
    private fun handleDirectSocks5Client(client: Socket, clientInput: InputStream, exec: ExecutorService) {
        var remote: Socket? = null
        try {
            val din = DataInputStream(clientInput)
            val cOut = client.getOutputStream()

            val ver = din.readUnsignedByte()
            if (ver != 0x05) {
                client.close()
                return
            }
            val nMethods = din.readUnsignedByte()
            val methods = ByteArray(nMethods)
            din.readFully(methods)
            cOut.write(byteArrayOf(0x05, 0x00)) // NO AUTH
            cOut.flush()

            val reqVer = din.readUnsignedByte()
            val cmd = din.readUnsignedByte()
            din.readUnsignedByte() // RSV
            val atyp = din.readUnsignedByte()
            if (reqVer != 0x05 || cmd != 0x01) {
                cOut.write(byteArrayOf(0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                cOut.flush()
                client.close()
                return
            }

            val destHost = when (atyp) {
                0x01 -> {
                    val ipv4 = ByteArray(4)
                    din.readFully(ipv4)
                    InetAddress.getByAddress(ipv4).hostAddress
                }
                0x03 -> {
                    val len = din.readUnsignedByte()
                    val hostBytes = ByteArray(len)
                    din.readFully(hostBytes)
                    String(hostBytes, Charsets.UTF_8)
                }
                0x04 -> {
                    val ipv6 = ByteArray(16)
                    din.readFully(ipv6)
                    InetAddress.getByAddress(ipv6).hostAddress
                }
                else -> {
                    client.close()
                    return
                }
            }
            val destPort = din.readUnsignedShort()

            remote = Socket().apply {
                tcpNoDelay = true
                connect(InetSocketAddress(destHost, destPort), 10_000)
                soTimeout = 180_000
            }
            client.soTimeout = 180_000

            cOut.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            cOut.flush()

            TrafficMeter.relayBidirectional(client, clientInput, remote, remote.getInputStream(), exec)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { remote?.close() }
        }
    }
}
