package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import java.io.PushbackInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single-port Dual-Protocol (HTTP CONNECT + SOCKS5) LAN Proxy Share Server.
 * Inspects the first byte (`0x05` -> SOCKS5, ASCII -> HTTP Proxy) and forwards into
 * the active local tunnel ports so phones, tablets, consoles, and other PCs on Wi-Fi
 * can share the Windows VPN connection seamlessly.
 *
 * Security hardened:
 * - Accepts ONLY private RFC1918 LAN, link-local & loopback clients (blocks external public IPs).
 * - Enforces bounded concurrency (128 concurrent connections) & 180s idle timeout to prevent leaks.
 */
object LanShareProxyServer {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var pool: ExecutorService? = null
    private val connPermits = Semaphore(128)

    @Volatile
    var activePort: Int = 10890
        private set

    val isRunning: Boolean get() = running.get()

    private fun isAllowedLanClient(addr: InetAddress?): Boolean {
        if (addr == null) return false
        return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
    }

    fun start(listenPort: Int, targetSocksPort: Int, targetHttpPort: Int): Boolean {
        stop()
        return try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), listenPort))
            serverSocket = srv
            activePort = listenPort
            running.set(true)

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
                    if (!isAllowedLanClient(client.inetAddress)) {
                        AppLogger.warn("LANShare", "Blocked non-LAN client attempt from ${client.inetAddress?.hostAddress}")
                        runCatching { client.close() }
                        continue
                    }
                    if (!connPermits.tryAcquire()) {
                        runCatching { client.close() }
                        continue
                    }
                    exec.submit {
                        try {
                            routeClient(client, targetSocksPort, targetHttpPort, exec)
                        } finally {
                            connPermits.release()
                        }
                    }
                }
            }
            AppLogger.success("LANShare", "Wi-Fi / LAN Dual HTTP+SOCKS5 Proxy listening on 0.0.0.0:$listenPort (LAN-only ACL active)")
            true
        } catch (e: Throwable) {
            AppLogger.error("LANShare", "Could not start LAN Share on port $listenPort: ${e.message}")
            stop()
            false
        }
    }

    fun stop() {
        val wasRunning = running.getAndSet(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { pool?.shutdownNow() }
        pool = null
        if (wasRunning) {
            AppLogger.info("LANShare", "LAN Proxy Share stopped")
        }
    }

    private fun routeClient(
        client: Socket,
        targetSocksPort: Int,
        targetHttpPort: Int,
        exec: ExecutorService
    ) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val pbin = PushbackInputStream(client.getInputStream(), 4)
            val firstByte = pbin.read()
            if (firstByte < 0) {
                client.close()
                return
            }
            pbin.unread(firstByte)

            val targetPort = if (firstByte == 0x05) targetSocksPort else targetHttpPort
            upstream = Socket()
            upstream.tcpNoDelay = true
            upstream.connect(InetSocketAddress("127.0.0.1", targetPort), 8_000)

            client.soTimeout = 180_000
            upstream.soTimeout = 180_000

            val up = upstream
            val closeBoth = {
                runCatching { client.close() }
                runCatching { up.close() }
                Unit
            }
            exec.submit {
                TrafficMeter.relayWithMeter(pbin, up.getOutputStream(), isUpload = true, onCloseBoth = closeBoth)
            }
            TrafficMeter.relayWithMeter(up.getInputStream(), client.getOutputStream(), isUpload = false, onCloseBoth = closeBoth)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { upstream?.close() }
        }
    }
}
