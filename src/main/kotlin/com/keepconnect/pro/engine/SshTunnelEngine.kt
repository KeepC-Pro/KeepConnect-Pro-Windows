package com.keepconnect.pro.engine

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.platform.AppLogger
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Properties
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Built-in Zero-Binary SSH Dynamic SOCKS5 & HTTP Tunnel Engine powered by pure-JVM JSch.
 */
object SshTunnelEngine {
    private val running = AtomicBoolean(false)
    private var sshSession: Session? = null
    private var socksServer: ServerSocket? = null
    private var httpBridge: LocalHttpToSocksBridge? = null
    private var pool: ExecutorService? = null

    val isRunning: Boolean get() = running.get()

    fun start(
        cfg: ParsedConfig,
        socksPort: Int,
        httpPort: Int,
        allowLan: Boolean
    ): Boolean {
        stop()
        val host = cfg.server.trim().removeSurrounding("[", "]")
        val port = cfg.port.takeIf { it in 1..65535 } ?: 22
        val user = cfg.uuid.trim().ifBlank { "root" }
        val password = cfg.encryption.takeUnless { it == "none" }?.trim().orEmpty()
        val privKey = cfg.publicKey.trim()

        if (host.isBlank()) {
            AppLogger.error("SSH", "SSH server address is empty")
            return false
        }

        return try {
            val jsch = JSch()
            if (privKey.contains("PRIVATE KEY")) {
                jsch.addIdentity("kpc-ssh-key", privKey.toByteArray(Charsets.UTF_8), null, null)
            }
            val session = jsch.getSession(user, host, port)
            if (password.isNotEmpty()) {
                session.setPassword(password)
            }
            session.setConfig(Properties().apply {
                put("StrictHostKeyChecking", "no")
                put("PreferredAuthentications", "publickey,password,keyboard-interactive")
                put("Compression", "no")
            })
            session.serverAliveInterval = 20_000
            session.serverAliveCountMax = 3
            session.connect(12_000)
            sshSession = session

            val bindHost = if (allowLan) "0.0.0.0" else "127.0.0.1"
            val srv = ServerSocket()
            srv.reuseAddress = true
            srv.bind(InetSocketAddress(InetAddress.getByName(bindHost), socksPort))
            socksServer = srv
            running.set(true)

            val exec = Executors.newCachedThreadPool { r ->
                Thread(r, "KpcSshWorker").apply { isDaemon = true }
            }
            pool = exec
            exec.submit {
                while (running.get() && session.isConnected) {
                    val client = try {
                        srv.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    exec.submit { handleSocksClient(client, session, exec) }
                }
            }

            val bridge = LocalHttpToSocksBridge(
                listenHost = bindHost,
                httpListenPort = httpPort,
                targetSocksHost = "127.0.0.1",
                targetSocksPort = socksPort
            )
            if (bridge.start()) httpBridge = bridge

            AppLogger.success("SSH", "SSH Dynamic Tunnel connected -> $user@$host:$port")
            true
        } catch (e: Throwable) {
            AppLogger.error("SSH", "SSH connection failed: ${e.message}")
            stop()
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { httpBridge?.stop() }
        httpBridge = null
        runCatching { socksServer?.close() }
        socksServer = null
        runCatching { sshSession?.disconnect() }
        sshSession = null
        runCatching { pool?.shutdownNow() }
        pool = null
    }

    private fun handleSocksClient(client: Socket, session: Session, exec: ExecutorService) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val cin = DataInputStream(client.getInputStream())
            val cout = client.getOutputStream()

            if (cin.readUnsignedByte() != 0x05) {
                client.close(); return
            }
            val nm = cin.readUnsignedByte()
            cin.readFully(ByteArray(nm))
            cout.write(byteArrayOf(0x05, 0x00))
            cout.flush()

            val ver = cin.readUnsignedByte()
            val cmd = cin.readUnsignedByte()
            cin.readUnsignedByte()
            val atyp = cin.readUnsignedByte()
            if (ver != 0x05 || cmd != 0x01) {
                client.close(); return
            }

            val destHost = when (atyp) {
                0x01 -> { val b = ByteArray(4); cin.readFully(b); InetAddress.getByAddress(b).hostAddress }
                0x03 -> { val l = cin.readUnsignedByte(); val b = ByteArray(l); cin.readFully(b); String(b, Charsets.UTF_8) }
                0x04 -> { val b = ByteArray(16); cin.readFully(b); InetAddress.getByAddress(b).hostAddress }
                else -> { client.close(); return }
            }
            val destPort = cin.readUnsignedShort()

            channel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
            channel.setHost(destHost)
            channel.setPort(destPort)
            val chIn = channel.inputStream
            val chOut = channel.outputStream
            channel.connect(10_000)

            cout.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
            cout.flush()
            client.soTimeout = 0

            val ch = channel
            val closeBoth = {
                runCatching { client.close() }
                runCatching { ch.disconnect() }
                Unit
            }
            exec.submit {
                TrafficMeter.relayWithMeter(cin, chOut, isUpload = true, onCloseBoth = closeBoth)
            }
            TrafficMeter.relayWithMeter(chIn, cout, isUpload = false, onCloseBoth = closeBoth)
        } catch (_: Throwable) {
            runCatching { client.close() }
            runCatching { channel?.disconnect() }
        }
    }
}
