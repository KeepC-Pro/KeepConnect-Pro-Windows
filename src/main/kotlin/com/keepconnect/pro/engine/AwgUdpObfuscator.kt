package com.keepconnect.pro.engine

import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.scanner.DnsCleanResolver
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure-JVM AmneziaWG Local UDP Obfuscation Proxy for Windows.
 * Sits between Xray-core's local WireGuard outbound and the remote AmneziaWG server:
 * - Sends `Jc` junk UDP packets of length `Jmin..Jmax` before Handshake Initiation.
 * - Prepends `S1` random bytes to Type 1 (Handshake Initiation) and `S2` random bytes to Type 2 (Response).
 * - Rewrites WireGuard 4-byte little-endian message types `1..4` <-> custom `H1..H4` headers.
 */
object AwgUdpObfuscator {
    private val running = AtomicBoolean(false)
    private val rng = SecureRandom()

    @Volatile
    private var localSock: DatagramSocket? = null
    @Volatile
    private var remoteSock: DatagramSocket? = null
    @Volatile
    private var clientEndpoint: InetSocketAddress? = null

    @Volatile
    var activeLocalPort: Int = 0
        private set

    fun needsAwgObfuscation(cfg: ParsedConfig): Boolean {
        val p = cfg.protocol.lowercase()
        if (p !in setOf("amneziawg", "awg", "wireguard", "wg")) return false
        return cfg.awgJc > 0 || cfg.awgS1 > 0 || cfg.awgS2 > 0 ||
            cfg.awgH1 != 1L || cfg.awgH2 != 2L || cfg.awgH3 != 3L || cfg.awgH4 != 4L
    }

    fun start(cfg: ParsedConfig): Int {
        stop()
        return try {
            val remoteIp = DnsCleanResolver.resolveCleanIpv4(cfg.server)
            val remoteAddr = InetSocketAddress(InetAddress.getByName(remoteIp), cfg.port)

            val lSock = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
            val rSock = DatagramSocket()
            localSock = lSock
            remoteSock = rSock
            activeLocalPort = lSock.localPort
            running.set(true)

            val jc = cfg.awgJc.coerceIn(0, 32)
            val jmin = cfg.awgJmin.coerceIn(8, 1280)
            val jmax = cfg.awgJmax.coerceAtLeast(jmin).coerceIn(jmin, 1280)
            val s1 = cfg.awgS1.coerceIn(0, 512)
            val s2 = cfg.awgS2.coerceIn(0, 512)
            val h1 = cfg.awgH1.toInt()
            val h2 = cfg.awgH2.toInt()
            val h3 = cfg.awgH3.toInt()
            val h4 = cfg.awgH4.toInt()

            // Local (Xray WG) -> Remote (AWG Server)
            Thread({
                val buf = ByteArray(4096)
                val pkt = DatagramPacket(buf, buf.size)
                while (running.get()) {
                    try {
                        lSock.receive(pkt)
                        clientEndpoint = InetSocketAddress(pkt.address, pkt.port)
                        val len = pkt.length
                        if (len < 4) continue
                        val raw = buf.copyOf(len)
                        val wgType = readLeInt(raw, 0)

                        if (wgType == 1 && jc > 0) {
                            repeat(jc) {
                                val jLen = if (jmax > jmin) jmin + rng.nextInt(jmax - jmin + 1) else jmin
                                val junk = ByteArray(jLen).also { rng.nextBytes(it) }
                                rSock.send(DatagramPacket(junk, junk.size, remoteAddr))
                            }
                        }

                        val mappedHeader = when (wgType) {
                            1 -> h1
                            2 -> h2
                            3 -> h3
                            4 -> h4
                            else -> wgType
                        }
                        writeLeInt(raw, 0, mappedHeader)

                        val outPayload = when (wgType) {
                            1 -> if (s1 > 0) ByteArray(s1).also { rng.nextBytes(it) } + raw else raw
                            2 -> if (s2 > 0) ByteArray(s2).also { rng.nextBytes(it) } + raw else raw
                            else -> raw
                        }
                        rSock.send(DatagramPacket(outPayload, outPayload.size, remoteAddr))
                        TrafficMeter.recordUpload(outPayload.size.toLong())
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }, "KpcAwgTx").apply { isDaemon = true; start() }

            // Remote (AWG Server) -> Local (Xray WG)
            Thread({
                val buf = ByteArray(4096)
                val pkt = DatagramPacket(buf, buf.size)
                while (running.get()) {
                    try {
                        rSock.receive(pkt)
                        val dst = clientEndpoint ?: continue
                        val len = pkt.length
                        if (len < 4) continue
                        val raw = buf.copyOf(len)

                        val stripped = when {
                            s2 > 0 && len == 92 + s2 && readLeInt(raw, s2) == h2 -> {
                                raw.copyOfRange(s2, len).also { writeLeInt(it, 0, 2) }
                            }
                            s1 > 0 && len == 148 + s1 && readLeInt(raw, s1) == h1 -> {
                                raw.copyOfRange(s1, len).also { writeLeInt(it, 0, 1) }
                            }
                            else -> {
                                val hdr = readLeInt(raw, 0)
                                val restored = when (hdr) {
                                    h1 -> 1
                                    h2 -> 2
                                    h3 -> 3
                                    h4 -> 4
                                    else -> hdr
                                }
                                raw.also { writeLeInt(it, 0, restored) }
                            }
                        }
                        lSock.send(DatagramPacket(stripped, stripped.size, dst))
                        TrafficMeter.recordDownload(stripped.size.toLong())
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }, "KpcAwgRx").apply { isDaemon = true; start() }

            AppLogger.success("AWG", "AmneziaWG UDP Obfuscator active on 127.0.0.1:$activeLocalPort -> $remoteIp:${cfg.port} (Jc=$jc, S1=$s1, S2=$s2)")
            activeLocalPort
        } catch (e: Throwable) {
            AppLogger.error("AWG", "Could not start AmneziaWG obfuscator: ${e.message}")
            stop()
            0
        }
    }

    fun stop() {
        running.set(false)
        activeLocalPort = 0
        clientEndpoint = null
        runCatching { localSock?.close() }
        runCatching { remoteSock?.close() }
        localSock = null
        remoteSock = null
    }

    private fun readLeInt(arr: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(arr, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun writeLeInt(arr: ByteArray, offset: Int, value: Int) {
        ByteBuffer.wrap(arr, offset, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(value)
    }
}
