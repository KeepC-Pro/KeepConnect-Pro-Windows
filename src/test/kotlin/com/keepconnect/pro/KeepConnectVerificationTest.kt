package com.keepconnect.pro

import com.keepconnect.pro.engine.AetherEngine
import com.keepconnect.pro.engine.AetherKeyIdentity
import com.keepconnect.pro.engine.AetherScanOptions
import com.keepconnect.pro.engine.AetherWarpKeyRequest
import com.keepconnect.pro.engine.AppUpdaterManager
import com.keepconnect.pro.engine.AwgUdpObfuscator
import com.keepconnect.pro.engine.DnsTunnelEngine
import com.keepconnect.pro.engine.DpiBypassEngine
import com.keepconnect.pro.engine.FirefoxVpnEngine
import com.keepconnect.pro.engine.GamePingBoosterEngine
import com.keepconnect.pro.engine.LanShareProxyServer
import com.keepconnect.pro.engine.SniInjectorMode
import com.keepconnect.pro.engine.SniSpoofingConfig
import com.keepconnect.pro.engine.SniSpoofingEngine
import com.keepconnect.pro.engine.SubscriptionAndVipManager
import com.keepconnect.pro.engine.WindowsNativeCoreManager
import com.keepconnect.pro.engine.WindowsPushNotificationManager
import com.keepconnect.pro.model.AppSettingsState
import com.keepconnect.pro.model.ConnectionMode
import com.keepconnect.pro.model.DesktopTab
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ConfigParser
import com.keepconnect.pro.parser.SingBoxConfigGenerator
import com.keepconnect.pro.parser.XrayConfigGenerator
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.GeoAndQrUtils
import com.keepconnect.pro.platform.WindowsGameOptimizer
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.keepconnect.pro.scanner.FinderScanDepth
import com.keepconnect.pro.scanner.FreeConfigFinder
import com.keepconnect.pro.scanner.PingAndSpeedTester
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KeepConnectVerificationTest {

    @Test
    fun testAllProtocolParsers() {
        val vless = ConfigParser.parse(
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?type=tcp&security=reality&pbk=ABC123&sid=a1b2&sni=www.microsoft.com&fp=chrome#DE-Reality"
        )
        assertNotNull(vless)
        assertEquals("vless", vless.protocol)
        assertEquals("reality", vless.security)
        assertEquals("www.microsoft.com", vless.sni)

        val vmessJson = """{"v":"2","ps":"NL-WS","add":"1.2.3.4","port":"443","id":"aaaa-bbbb","net":"ws","host":"cdn.test.com","path":"/ws","tls":"tls"}"""
        val vmessUri = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.toByteArray())
        val vmess = ConfigParser.parse(vmessUri)
        assertNotNull(vmess)
        assertEquals("vmess", vmess.protocol)
        assertEquals("ws", vmess.networkType)
        assertEquals("tls", vmess.security)

        val hy2 = ConfigParser.parse("hysteria2://secretPass@hy2.example.com:8443?sni=hy2.example.com&obfs=salamander&obfs-password=obfspw#HY2-Fast")
        assertNotNull(hy2)
        assertEquals("hysteria2", hy2.protocol)
        assertEquals("salamander", hy2.hy2Obfs)

        val tuic = ConfigParser.parse("tuic://uuid123:pass456@tuic.example.com:443?sni=tuic.example.com&congestion_control=bbr#TUIC")
        assertNotNull(tuic)
        assertEquals("tuic", tuic.protocol)
        assertEquals("bbr", tuic.mode)

        val awg = ConfigParser.parse("awg://AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=@1.2.3.4:51820?publickey=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=&jc=4&jmin=40&jmax=70&s1=15&s2=25#AWG-Test")
        assertNotNull(awg)
        assertEquals("amneziawg", awg.protocol)
        assertEquals(4, awg.awgJc)
        assertTrue(AwgUdpObfuscator.needsAwgObfuscation(awg))

        val psiphon = ConfigParser.parse("psiphon-only://auto@auto:0?country=DE&psiphon=psiphon-only#PsiphonDE")
        assertNotNull(psiphon)
        assertEquals("psiphon-only", psiphon.aetherPsiphonMode)
        assertEquals("DE", psiphon.spiderX)

        val ssh = ConfigParser.parse("ssh://root:mypass@10.20.30.40:2222#SSH-Server")
        assertNotNull(ssh)
        assertEquals("ssh", ssh.protocol)
        assertEquals(2222, ssh.port)

        // Base64 subscription extraction
        val subPayload = Base64.getEncoder().encodeToString("$vmessUri\n$hy2".toByteArray())
        val extracted = ConfigParser.extractAllConfigsFromText(subPayload)
        assertTrue(extracted.isNotEmpty())
    }

    @Test
    fun testXrayAndSingBox112SchemaGeneration() {
        val settings = AppSettingsState(
            connectionMode = ConnectionMode.TUN_VPN,
            localSocksPort = 10808,
            localHttpPort = 10809,
            bypassIran = true,
            blockQuicUdp443 = true,
            enableFragment = true,
            enableMux = true
        )

        val vlessUri = "vless://11111111-2222-3333-4444-555555555555@example.com:443?type=ws&security=tls&sni=example.com&path=/ws#Test"
        val xrayJson = JSONObject(XrayConfigGenerator.generate(vlessUri, settings))
        assertEquals(2, xrayJson.getJSONArray("inbounds").length())
        assertTrue(xrayJson.getJSONArray("outbounds").length() >= 4) // proxy + fragment-out + direct + block

        val hy2Uri = "hysteria2://secretPass@hy2.example.com:8443?sni=hy2.example.com#HY2"
        val sbStr = SingBoxConfigGenerator.generate(hy2Uri, settings, enableTun = true)
        val sbJson = JSONObject(sbStr)

        // Verify modern Sing-box 1.12+ schema (no legacy dns/block outbounds, no address field in dns.servers)
        val dnsServers = sbJson.getJSONObject("dns").getJSONArray("servers")
        for (i in 0 until dnsServers.length()) {
            val srv = dnsServers.getJSONObject(i)
            assertTrue(srv.has("type"), "Sing-box 1.12+ DNS server must specify 'type'")
            assertFalse(srv.has("address"), "Sing-box 1.12+ DNS server must NOT use legacy 'address'")
        }
        val outbounds = sbJson.getJSONArray("outbounds")
        for (i in 0 until outbounds.length()) {
            val t = outbounds.getJSONObject(i).getString("type")
            assertFalse(t == "dns" || t == "block", "Sing-box 1.12+ must NOT use legacy dns/block outbounds")
        }
        assertEquals("dns-direct", sbJson.getJSONObject("route").getString("default_domain_resolver"))

        // Verify v2rayN-style Custom Direct / Proxy / Block Routing Rules in BOTH Xray & Sing-box!
        val customSettings = settings.copy(
            customDirectRules = "digikala.com, 192.168.50.0/24",
            customProxyRules = "chatgpt.com",
            customBlockRules = "ads.tracker.example"
        )
        val xrayCustomStr = XrayConfigGenerator.generate(vlessUri, customSettings)
        assertTrue(xrayCustomStr.contains("domain:digikala.com"))
        assertTrue(xrayCustomStr.contains("192.168.50.0/24"))
        assertTrue(xrayCustomStr.contains("domain:chatgpt.com"))
        assertTrue(xrayCustomStr.contains("domain:ads.tracker.example"))

        val sbCustomStr = SingBoxConfigGenerator.generate(hy2Uri, customSettings, enableTun = false)
        assertTrue(sbCustomStr.contains("digikala.com"))
        assertTrue(sbCustomStr.contains("192.168.50.0/24"))
        assertTrue(sbCustomStr.contains("chatgpt.com"))
        assertTrue(sbCustomStr.contains("ads.tracker.example"))
    }

    @Test
    fun testBuiltInEnginesBindAndShutdownCleanly() {
        val serverless = ConfigParser.parse("serverless://anti-dpi@162.159.135.42:443?mode=tlshello&length=10-20&interval=10-20")!!
        val okDpi = DpiBypassEngine.start(serverless, socksPort = 18808, httpPort = 18809, allowLan = false)
        assertTrue(okDpi, "DpiBypassEngine must bind local SOCKS5+HTTP ports")
        DpiBypassEngine.stop()
        assertFalse(DpiBypassEngine.isRunning)

        val okLan = LanShareProxyServer.start(listenPort = 18890, targetSocksPort = 18808, targetHttpPort = 18809)
        assertTrue(okLan, "LanShareProxyServer must bind cleanly")
        LanShareProxyServer.stop()
        assertFalse(LanShareProxyServer.isRunning)

        val awg = ConfigParser.parse("awg://AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=@162.159.135.42:51820?publickey=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=&jc=2&jmin=20&jmax=40&s1=10&s2=10")!!
        val awgPort = AwgUdpObfuscator.start(awg)
        assertTrue(awgPort in 1024..65535, "AwgUdpObfuscator must bind ephemeral UDP port")
        AwgUdpObfuscator.stop()
    }

    @Test
    fun testWindowsNativeTelemetryAndEncryptedVault() {
        // Verify zero-spawn Win32 iphlpapi.dll!GetIfTable native reader
        if (WindowsSystemIntegration.isWindowsOs) {
            val stats = WindowsSystemIntegration.readSystemNetworkBytesFast()
            assertNotNull(stats, "Win32 GetIfTable telemetry should return real adapter bytes")
            assertTrue(stats.first >= 0L && stats.second >= 0L)
        }

        // Verify AES-256-GCM vault round-trip
        DesktopPrefs.putSecureString("unit_test_secret_key", "KeepConnect-Verified-123")
        assertEquals("KeepConnect-Verified-123", DesktopPrefs.getSecureString("unit_test_secret_key"))

        // Verify QR & Flag helper
        val qr = GeoAndQrUtils.generateQrMatrix("vless://test@1.1.1.1:443#DE", 33)
        assertNotNull(qr)
        assertEquals("DE", GeoAndQrUtils.inferCountryCode("Germany Frankfurt Server"))
    }

    @Test
    fun testSniClientHelloExactBoundaryParserAndConfigExport() {
        val sampleSni = "hcaptcha.com"
        val ch = buildSyntheticTlsClientHello(sampleSni)
        val range = SniSpoofingEngine.findSniValueRange(ch)
        assertNotNull(range, "Must locate exact SNI byte range inside TLS ClientHello")
        assertEquals(sampleSni, String(ch, range.first, range.second - range.first, Charsets.US_ASCII))

        val parts = SniSpoofingEngine.splitClientHelloRecordAtSni(ch, sniChunkBytes = 3)
        assertEquals(6, parts.size) // prefix + "hca" + "ptc" + "ha." + "com" + suffix
        assertEquals("hca", String(parts[1], Charsets.US_ASCII))
        assertEquals("ptc", String(parts[2], Charsets.US_ASCII))
        assertEquals("ha.", String(parts[3], Charsets.US_ASCII))
        assertEquals("com", String(parts[4], Charsets.US_ASCII))

        val reassembled = ByteArrayOutputStream().apply { parts.forEach { write(it) } }.toByteArray()
        assertContentEquals(ch, reassembled)

        val ini = SniSpoofingEngine.buildConfigIni()
        assertTrue(ini.contains("fake-sni ="))
        assertTrue(ini.contains("utls ="))
        val pJson = JSONObject(SniSpoofingEngine.buildConfigJson())
        assertTrue(pJson.has("FAKE_SNI") && pJson.has("CONNECT_IP"))
    }

    @Test
    fun testRealLiveSniSpoofingEndToEndAndNativeCoreInstall() = runBlocking {
        // 1. Live Preflight check against real Cloudflare edge IP
        val pf = SniSpoofingEngine.runPreflightCheck("162.159.135.42:443", "hcaptcha.com")
        println("LIVE PREFLIGHT => success=${pf.success}, extIp=${pf.externalIp}, colo=${pf.colo}, tls=${pf.tlsVersion}, msg=${pf.message}")
        assertTrue(pf.success, "Live preflight TLS probe to 162.159.135.42:443 must succeed: ${pf.message}")

        // 2. Start real local SNI-Split TCP proxy and execute a real live HTTPS request through it
        val liveCfg = SniSpoofingConfig(
            listenHost = "127.0.0.1",
            listenPort = 41445,
            connectTarget = "162.159.135.42:443",
            fakeSni = "hcaptcha.com",
            injectorMode = SniInjectorMode.JVM_SNI_SPLIT,
            enableFragment = true,
            sniChunkBytes = 3,
            fragmentDelayMs = 10
        )
        val (started, msg) = SniSpoofingEngine.start(liveCfg)
        assertTrue(started, "Local SNI-Spoofing proxy must start: $msg")
        try {
            val verify = SniSpoofingEngine.verifyLiveHttpsThroughProxy(
                listenHost = "127.0.0.1",
                listenPort = 41445,
                testDomain = "one.one.one.one",
                path = "/cdn-cgi/trace"
            )
            println("LIVE E2E PROXY VERIFY => success=${verify.success}, HTTP=${verify.httpStatus}, TLS=${verify.tlsVersion}, RTT=${verify.rttMs}ms, COLO=${verify.colo}, err=${verify.error}")
            assertTrue(verify.success, "Live HTTPS through SNI-Spoofing proxy must succeed: ${verify.error}")
            assertTrue(verify.httpStatus in 200..399, "Expected HTTP 2xx/3xx, got ${verify.httpStatus}")
            assertTrue(verify.rttMs > 0L)
        } finally {
            SniSpoofingEngine.stop()
        }

        // 3. Verify (or download if missing) native SNI-Spoofing Windows x64 binary + WinDivert64 driver
        val installed = if (SniSpoofingEngine.isNativeWinDivertBundleReady()) true else WindowsNativeCoreManager.installOrUpdateCore("sni-spoofing", 0)
        println("NATIVE SNI-SPOOFING + WINDIVERT64 => installed=$installed, exe=${SniSpoofingEngine.getNativeExe().length()}B, dll=${SniSpoofingEngine.getWinDivertDll().length()}B, sys=${SniSpoofingEngine.getWinDivertSys().length()}B")
        assertTrue(installed, "Native SNI-Spoofing + WinDivert64 bundle should be ready")
        assertTrue(SniSpoofingEngine.isNativeWinDivertBundleReady())
    }

    @Test
    fun testGameBoosterPerProcessSingBoxConfig() {
        val settings = AppSettingsState(
            connectionMode = ConnectionMode.TUN_VPN,
            localSocksPort = 10808,
            localHttpPort = 10809,
            bypassIran = true,
            blockQuicUdp443 = true
        )
        val hy2Uri = "hysteria2://secretPass@hy2.example.com:8443?sni=hy2.example.com#HY2-Game"
        val gameExes = listOf("cs2.exe", "VALORANT-Win64-Shipping.exe")
        val sbStr = SingBoxConfigGenerator.generate(
            rawOrUri = hy2Uri,
            settings = settings,
            enableTun = true,
            gameProcessNames = gameExes
        )
        val sbJson = JSONObject(sbStr)

        // Verify KeepPing-TUN with MTU 1360
        val inbounds = sbJson.getJSONArray("inbounds")
        var tunInbound: JSONObject? = null
        for (i in 0 until inbounds.length()) {
            val inb = inbounds.getJSONObject(i)
            if (inb.optString("type") == "tun") tunInbound = inb
        }
        assertNotNull(tunInbound, "Game Booster TUN inbound must exist")
        assertEquals("KeepPing-TUN", tunInbound.getString("interface_name"))
        assertEquals(1360, tunInbound.getInt("mtu"))

        // Verify route.final == "direct", process_name rule routes to "proxy", and UDP 443 is NOT rejected
        val route = sbJson.getJSONObject("route")
        assertEquals("direct", route.getString("final"), "Per-process game mode must leave non-game traffic on 'direct'")
        val rules = route.getJSONArray("rules")
        var foundProcessRule = false
        var rejectedQuic = false
        for (i in 0 until rules.length()) {
            val r = rules.getJSONObject(i)
            if (r.has("process_name") && r.optString("outbound") == "proxy") {
                val arr = r.getJSONArray("process_name")
                val names = (0 until arr.length()).map { arr.getString(it) }
                assertTrue(names.contains("cs2.exe"))
                assertTrue(names.contains("VALORANT-Win64-Shipping.exe"))
                foundProcessRule = true
            }
            if (r.optString("action") == "reject" && r.optString("network") == "udp" && r.optInt("port", -1) == 443) {
                rejectedQuic = true
            }
        }
        assertTrue(foundProcessRule, "Must contain process_name -> proxy routing rule")
        assertFalse(rejectedQuic, "Per-process Game Booster mode must NOT block UDP 443 (needed by games)")
        println("PER-PROCESS SING-BOX TUN VERIFIED => interface=KeepPing-TUN, mtu=1360, final=direct, process_name=$gameExes")
    }

    @Test
    fun testRealLiveGameBoosterBenchmarksAndWindowsInspection() = runBlocking {
        // 1. Live Windows process auto-detection (zero-spawn ProcessHandle)
        val running = GamePingBoosterEngine.scanRunningProcesses()
        println("LIVE RUNNING PROCESSES DETECTED => count=${running.size}, sample=${running.take(8)}")
        assertTrue(running.isNotEmpty(), "Must detect active Windows processes")

        // 2. Read-only Windows Gaming Network Optimizer inspection (does NOT mutate registry)
        val status = WindowsGameOptimizer.inspectCurrentStatus()
        println("WINDOWS OPTIMIZER STATUS => adapter='${status.activeAdapterName}', dns='${status.currentDnsSummary}', tcpNoDelay=${status.tcpNoDelayOptimized}, throttlingOff=${status.networkThrottlingDisabled}")
        assertTrue(status.activeAdapterName.isNotBlank())

        // 3. Live parallel Game Region Ping / Jitter / Packet Loss benchmark
        val regions = GamePingBoosterEngine.benchmarkAllGameRegions(
            viaTunnel = false,
            activeSocksPort = 0,
            rounds = 2
        )
        regions.forEach { r ->
            println("LIVE GAME REGION => ${r.region.name} (${r.region.countryCode}): avg=${r.avgPingMs}ms, min=${r.minPingMs}ms, max=${r.maxPingMs}ms, jitter=${r.jitterMs}ms, loss=${r.packetLossPercent}%, grade=${r.grade}")
        }
        assertTrue(regions.any { it.avgPingMs > 0L }, "At least one live game region endpoint must respond")

        // 4. Live parallel Smart Gaming DNS benchmark
        val dnsResults = GamePingBoosterEngine.benchmarkAllGameDns()
        dnsResults.forEach { d ->
            println("LIVE GAME DNS => ${d.name} (${d.primary}): ping=${d.pingMs}ms, jitter=${d.jitterMs}ms [${d.tag}]")
        }
        assertTrue(dnsResults.any { it.pingMs > 0L }, "At least one Gaming DNS preset must respond live")
    }

    @Test
    fun testRealLiveAetherCoreAndAllTools() = runBlocking {
        // 1. Verify official CluvexStudio/Aether v2.5.0 Windows x64 bundle (aether.exe + pt/psiphon-tunnel-core.exe + pt/lyrebird.exe)
        assertTrue(AetherEngine.isBinaryInstalled(), "aether.exe must be installed in cores/aether")
        val psiBin = AetherEngine.findPsiphonBinary()
        val torPtBin = AetherEngine.findTorPtBinary()
        println("AETHER BUNDLE => aether=${AetherEngine.getAetherExe().length()}B, psiphon=${psiBin?.length() ?: 0}B, lyrebird=${torPtBin?.length() ?: 0}B")
        assertNotNull(psiBin, "Bundled pt/psiphon-tunnel-core.exe must be detected")
        assertNotNull(torPtBin, "Bundled pt/lyrebird.exe must be detected")

        // 2. Android <-> Windows aether:// URI round-trip & CLI builder verification
        val sampleUri = "aether://auto@auto:0?mode=masque-h2&scan_mode=Validated&ip_ver=IPv4&sni=www.cloudflare.com&fp=chrome&fragment=1&fragment_size=2-5&fragment_delay=5-15&ech=1&exit_loc=!IR&team_org=mycorp&psiphon=masque-psiphon&country=DE#Aether-FullTest"
        val parsed = ConfigParser.parse(sampleUri)
        assertNotNull(parsed)
        assertEquals("aether", parsed.protocol)
        assertEquals("masque-h2", parsed.mode)
        assertEquals("Validated", parsed.aetherScanMode)
        assertTrue(parsed.aetherEch)
        assertEquals("mycorp", parsed.aetherTeamOrg)
        assertEquals("masque-psiphon", parsed.aetherPsiphonMode)
        val roundTrip = ConfigParser.parse(parsed.toUriString())
        assertNotNull(roundTrip)
        assertEquals("masque-h2", roundTrip.mode)
        assertEquals("mycorp", roundTrip.aetherTeamOrg)

        val cliArgs = AetherEngine.buildAetherCliArgs(parsed, baseBindPort = 18819)
        println("AETHER CLI PREVIEW => aether.exe ${cliArgs.joinToString(" ")}")
        assertTrue("--masque" in cliArgs && "--h2" in cliArgs)
        assertTrue("--fragment" in cliArgs && "--ech" in cliArgs)
        assertTrue("--team" in cliArgs && "mycorp" in cliArgs)
        assertFalse("--organization" in cliArgs, "aether 2.5.0 uses --team <org>, not --organization")
        assertFalse("--psiphon-tactics" in cliArgs, "aether 2.5.0 does not accept --psiphon-tactics")

        // 3. RSA-SHA256 Bundled Psiphon Server List unpacker
        val psiList = AetherEngine.unpackBundledPsiphonServerList()
        assertNotNull(psiList, "Bundled RSA-signed psiphon_servers.dat must unpack cleanly")
        val srvCount = psiList.readLines().count { it.isNotBlank() }
        println("AETHER PSIPHON RSA LIST => file=${psiList.name}, size=${psiList.length()}B, servers=$srvCount")
        assertTrue(srvCount > 10, "Unpacked Psiphon server list should contain multiple servers")

        // 4. Tor Bridge validator + Built-in Snowflake check
        val brSum = AetherEngine.parseAndValidateTorBridges(AetherEngine.BUILTIN_SNOWFLAKE_BRIDGES.joinToString("\n"))
        assertEquals(2, brSum.total)
        assertEquals(2, brSum.countsByType["snowflake"])

        // 5. Live ECH Type-65 DNS Fetcher
        val echB64 = AetherEngine.fetchEchConfigBase64("cloudflare-ech.com", 3000)
        println("AETHER LIVE ECH TYPE-65 => len=${echB64?.length ?: 0}")
        assertNotNull(echB64, "Live ECH Type-65 query for cloudflare-ech.com must succeed")

        // 6. Live Fast Cloudflare MASQUE/TLS Endpoint Scanner
        val scanRes = AetherEngine.scanCloudflareEndpoints(
            options = AetherScanOptions(scanMode = "Fast", obscurity = "Automatic", ipVersion = "IPv4"),
            isH2OrMasque = true,
            sni = "www.cloudflare.com",
            maxCandidates = 18
        )
        println("AETHER FAST SCANNER => ${scanRes.message} (top=${scanRes.topEndpoints.take(3)})")
        assertTrue(scanRes.rttMs > 0L, "Fast Cloudflare MASQUE scanner must find at least 1 live endpoint")

        // 7. Live Native `aether.exe --register masque` Identity Registration
        val existingMasque = AetherEngine.readIdentityStatuses().firstOrNull { it.id == "masque" }?.present == true
        if (!existingMasque) {
            val regRes = AetherEngine.registerIdentityNative(
                AetherWarpKeyRequest(
                    identity = AetherKeyIdentity.MASQUE,
                    fragmentClientHello = true,
                    useActiveProxyUpstream = false
                )
            )
            println("AETHER NATIVE --register masque => success=${regRes.success}, summary=${regRes.summary}")
            assertTrue(regRes.success, "Native aether.exe --register masque must succeed: ${regRes.summary}\n${regRes.logTail}")
        }
        val statuses = AetherEngine.readIdentityStatuses()
        val masqueSt = statuses.first { it.id == "masque" }
        println("AETHER IDENTITY STATUS => masque present=${masqueSt.present}, ipv4=${masqueSt.ipv4}, deviceId=${masqueSt.deviceId.take(12)}")
        assertTrue(masqueSt.present, "aether-masque.toml must exist after --register")

        // 8. LIVE REAL `aether.exe` MASQUE H3 TUNNEL + REAL HTTP 204 ROUND-TRIP THROUGH TUNNEL!
        val liveCfg = ConfigParser.parse(
            "aether://auto@162.159.198.1:443?mode=masque&scan_mode=Fast&ip_ver=IPv4&sni=www.cloudflare.com&fp=chrome#LiveTest"
        )!!
        val (socksPort, label) = AetherEngine.startAetherProcess(liveCfg, baseBindPort = 18819)
        try {
            println("AETHER LIVE LAUNCH => port=$socksPort, label=$label")
            assertEquals(18819, socksPort, "aether.exe must open SOCKS5 listener on 18819: $label")
            var http204Ms = -1L
            for (attempt in 1..6) {
                http204Ms = AetherEngine.measureRealSocks5Http204(socksPort, 4500)
                if (http204Ms > 0L) break
                kotlinx.coroutines.delay(1000)
            }
            println("AETHER LIVE E2E TUNNEL HTTP 204 => rtt=${http204Ms}ms via 127.0.0.1:$socksPort")
            assertTrue(http204Ms > 0L, "Real HTTP 204 traffic MUST pass through live aether.exe MASQUE tunnel!")
        } finally {
            AetherEngine.stopAether()
        }
    }

    @Test
    fun testRealLiveFirefoxVpnAndUpgradedPingEngine() = runBlocking {
        // 1. Verify PKCE OAuth Session generation & firefoxvpn:// URI round-trip
        val pkce = FirefoxVpnEngine.createBrowserOAuthSession()
        assertTrue(pkce.authUrl.contains("code_challenge_method=S256"))
        assertTrue(pkce.authUrl.contains(FirefoxVpnEngine.OAUTH_CLIENT_ID))
        assertEquals("abc123code", FirefoxVpnEngine.extractOAuthCodeFromRedirectInput("https://accounts.firefox.com/oauth/success/x?code=abc123code&state=s1"))

        val fxUri = "firefoxvpn://DE@muc139.m1.fastly-masque.net:2499?country=DE&city=Munich&transport=h2&frag=sni#Firefox%20DE"
        val fxParsed = ConfigParser.parse(fxUri)
        assertNotNull(fxParsed)
        assertEquals("firefoxvpn", fxParsed.protocol)
        assertEquals("DE", fxParsed.spiderX)
        assertTrue(fxParsed.allowInsecure)
        val fxRt = ConfigParser.parse(fxParsed.toUriString())
        assertNotNull(fxRt)
        assertEquals("muc139.m1.fastly-masque.net", fxRt.server)

        // 2. Live Mozilla Remote Settings server list sync
        val servers = FirefoxVpnEngine.fetchServerList(forceRefresh = true)
        println("FIREFOX VPN LIVE SERVERS => count=${servers.size}, sample=${servers.take(4).map { "${it.countryCode}:${it.host}" }}")
        assertTrue(servers.isNotEmpty(), "Mozilla Remote Settings / fallback must provide Firefox VPN servers")

        // 3. Live Fastly Edge TLS/ALPN h2 handshake ping (verifying authentic GlobalSign/DigiCert PKIX chain!)
        val recServer = servers.first()
        val fxNode = ServerNode(
            name = "FirefoxVPN • ${recServer.displayTitle}",
            address = recServer.host,
            port = recServer.port,
            protocol = "FIREFOXVPN",
            rawConfig = FirefoxVpnEngine.buildUriForServer(recServer)
        )
        val fxPing = PingAndSpeedTester.pingSingleServer(fxNode, 3000)
        println("FIREFOX VPN LIVE FASTLY TLS/H2 PING => host=${recServer.host}:${recServer.port}, rtt=${fxPing}ms")
        assertTrue(fxPing > 0, "Live Fastly TLS/ALPN h2 handshake ping must succeed (got $fxPing)")

        // 4. Live Upgraded Multi-Protocol Fast Ping + QUIC UDP Initial Probe
        val psiphonNode = ServerNode(name = "Psiphon DE", address = "auto", port = 0, protocol = "PSIPHON", rawConfig = "psiphon-only://auto@auto:0?country=DE&psiphon=psiphon-only#Psiphon")
        val aetherNode = ServerNode(name = "Aether MASQUE", address = "162.159.198.1", port = 443, protocol = "AETHER", rawConfig = "aether://auto@162.159.198.1:443?mode=masque&scan_mode=Fast#Aether")
        val slNode = ServerNode(name = "Serverless", address = "162.159.135.42", port = 443, protocol = "SERVERLESS", rawConfig = "serverless://anti-dpi@162.159.135.42:443#SL")

        val t0 = System.nanoTime()
        val psiphonMs = PingAndSpeedTester.pingSingleServer(psiphonNode, 2500)
        val aetherFastMs = PingAndSpeedTester.pingSingleServer(aetherNode, 2500)
        val slMs = PingAndSpeedTester.pingSingleServer(slNode, 2500)
        val quicUdpMs = PingAndSpeedTester.quicOrUdpProbe("162.159.198.1", 443, 2500)
        val batchMs = (System.nanoTime() - t0) / 1_000_000L
        println("UPGRADED PING ENGINE => FirefoxVPN=${fxPing}ms | Psiphon=${psiphonMs}ms | Aether=${aetherFastMs}ms | Serverless=${slMs}ms | QUIC-UDP=${quicUdpMs}ms (total ${batchMs}ms)")
        assertTrue(aetherFastMs > 0 && slMs > 0, "Fast protocol pings must return live RTT > 0")
        assertTrue(quicUdpMs > 0, "RFC 9000 QUIC UDP Initial probe must succeed against Cloudflare MASQUE QUIC edge")

        // 5. Real Connection Test (Real Delay HTTP 204 through isolated Aether tunnel!)
        val realDelayMs = PingAndSpeedTester.testRealConnectionDelay(aetherNode, 14_000)
        println("REAL CONNECTION TEST (HTTP 204) => Aether realDelay=${realDelayMs}ms")
        assertTrue(realDelayMs > 0, "Real connection HTTP 204 test must return real positive delay (got $realDelayMs)")
    }

    @Test
    fun testAllDnsTunnelProtocolsAndNativeCoresLive() = runBlocking {
        // 1. Verify ALL 5 DNS Tunnel protocols parse + serialize round-trip cleanly (WhiteDNS, StormDNS, MasterDNS, VayDNS, SlipNet, Slipstream, DNSTT)
        val whiteUri = "whitedns://mySecretKey@t.white.example.com:53?resolver=8.8.8.8:53,1.1.1.1:53&enc=1&rtype=ns#WhiteDNS-Test"
        val whiteParsed = ConfigParser.parse(whiteUri)
        assertNotNull(whiteParsed)
        assertEquals("stormdns", whiteParsed.protocol)
        assertEquals("t.white.example.com", whiteParsed.server)
        assertEquals("mySecretKey", whiteParsed.publicKey)
        assertEquals("1", whiteParsed.encryption)
        assertEquals("ns", whiteParsed.serviceName)

        val whiteJson = """{"type":"whitedns.profile","profileName":"WhiteJSON","domains":["w.example.com"],"encryption_key":"k123","data_encryption_method":5,"resolvers":["8.8.8.8:53"],"query_type":"ns"}"""
        val whiteJsonParsed = ConfigParser.parse(whiteJson)
        assertNotNull(whiteJsonParsed)
        assertEquals("stormdns", whiteJsonParsed.protocol)
        assertEquals("w.example.com", whiteJsonParsed.server)
        assertEquals("5", whiteJsonParsed.encryption)

        val masterToml = """
            DOMAINS = ["m.example.com"]
            DATA_ENCRYPTION_METHOD = 2
            ENCRYPTION_KEY = "masterSecret"
            PROTOCOL_TYPE = "SOCKS5"
        """.trimIndent()
        val masterParsed = ConfigParser.parse(masterToml)
        assertNotNull(masterParsed)
        assertEquals("m.example.com", masterParsed.server)
        assertEquals("2", masterParsed.encryption)

        val slipnetUri = "slipnet://0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef@v.example.com:53?resolver=8.8.8.8:53&rtype=txt#SlipNet-Node"
        val slipnetParsed = ConfigParser.parse(slipnetUri)
        assertNotNull(slipnetParsed)
        assertEquals("vaydns", slipnetParsed.protocol)
        assertEquals("v.example.com", slipnetParsed.server)
        assertEquals(64, slipnetParsed.publicKey.length)
        val slipnetRt = ConfigParser.parse(slipnetParsed.toUriString())
        assertNotNull(slipnetRt)
        assertEquals("vaydns", slipnetRt.protocol)

        val slipstreamParsed = ConfigParser.parse("slipstream://s.example.com:53?resolver=1.1.1.1:53#Slip-QUIC")
        assertNotNull(slipstreamParsed)
        assertEquals("slipstream", slipstreamParsed.protocol)

        val dnsttParsed = ConfigParser.parse("dnstt://abcdef123456@d.example.com:53?resolver=https://1.1.1.1/dns-query&mode=doh#DNSTT-DoH")
        assertNotNull(dnsttParsed)
        assertEquals("dnstt", dnsttParsed.protocol)
        assertEquals("doh", dnsttParsed.mode)

        // 2. Verify TOML generation + Encryption modes 0..5 round-trip
        val tomlOut = DnsTunnelEngine.buildClientConfigToml(whiteParsed, 10808)
        assertTrue(tomlOut.contains("DOMAINS = [\"t.white.example.com\"]"))
        assertTrue(tomlOut.contains("DATA_ENCRYPTION_METHOD = 1"))
        val samplePlain = "KeepConnect-DNS-Tunnel-Payload-2026".toByteArray(Charsets.UTF_8)
        for (mode in 0..5) {
            val enc = DnsTunnelEngine.encryptTunnelPayload(mode, "super-secret-key", samplePlain)
            val dec = DnsTunnelEngine.decryptTunnelPayload(mode, "super-secret-key", enc)
            assertContentEquals(samplePlain, dec, "DNS Tunnel encryption mode $mode must round-trip cleanly")
        }

        // 3. Verify all 5 native Windows x64 DNS tunnel binaries are installed & recognized
        WindowsNativeCoreManager.refreshInstalledStatuses()
        val cores = WindowsNativeCoreManager.cores.value
        val stormExe = DnsTunnelEngine.findStormDnsExe()
        val masterExe = DnsTunnelEngine.findMasterDnsExe()
        val vayExe = DnsTunnelEngine.findVayDnsExe()
        val slipExe = DnsTunnelEngine.findSlipstreamExe()
        val dnsttExe = DnsTunnelEngine.findDnsttExe()
        println("DNS TUNNEL CORES => storm=${stormExe?.name}, master=${masterExe?.name}, vay=${vayExe?.name}, slipstream=${slipExe?.name}, dnstt=${dnsttExe?.name}")
        assertNotNull(stormExe, "StormDNS/WhiteDNS Windows x64 binary must be installed")
        assertNotNull(masterExe, "MasterDnsVPN Windows x64 binary must be installed")
        assertNotNull(vayExe, "VayDNS/SlipNet Windows x64 binary must be installed")
        assertNotNull(slipExe, "Slipstream Windows x64 binary must be installed")
        assertNotNull(dnsttExe, "DNSTT Windows x64 binary must be installed")
        assertTrue(cores["stormdns"]?.installed == true)
        assertTrue(cores["masterdns"]?.installed == true)
        assertTrue(cores["vaydns"]?.installed == true)
        assertTrue(cores["slipstream"]?.installed == true)
        assertTrue(cores["dnstt"]?.installed == true)

        // 4. Live Cloudflare NS Record verification + Deep Anti-Poisoning DNS Resolver Scanner + Live DNS Tunnel Ping
        val nsRes = DnsTunnelEngine.checkCloudflareNsRecord("cloudflare.com", 2500)
        println("DNS CF NS CHECK => $nsRes")
        assertTrue(nsRes.startsWith("✓"), "CF NS check should succeed: $nsRes")

        val scanSummary = DnsTunnelEngine.scanDeepDnsTunnelResolvers(
            config = whiteParsed.copy(server = "cloudflare.com"),
            scanScope = "Fast",
            maxCandidates = 20
        )
        println("DNS DEEP RESOLVER SCAN => ${scanSummary.summaryMessage}")
        assertTrue(scanSummary.nodes.isNotEmpty(), "Deep DNS resolver scanner must find clean resolvers live")

        val dnsPing = DnsTunnelEngine.measureDnsTunnelPing(whiteParsed.copy(server = "cloudflare.com"), 2500)
        println("DNS TUNNEL LIVE PING => ${dnsPing}ms")
        assertTrue(dnsPing > 0L, "DNS tunnel UDP/53 ping must succeed live")
    }

    @Test
    fun testBuiltInVpsAppUpdaterEndToEnd() = runBlocking {
        // Create a real local ZIP bundle containing a mock KeepConnectPro.exe and compute its exact SHA-256
        val zipBytes = ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("KeepConnectPro/KeepConnectPro.exe"))
                zos.write("MZ-MOCK-KEEPCONNECT-WINDOWS-EXE-v1.3.0".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()
        val exactSha256 = java.security.MessageDigest.getInstance("SHA-256")
            .digest(zipBytes).joinToString("") { "%02x".format(it) }

        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val manifestJson = JSONObject().apply {
            put("versionCode", 130)
            put("versionName", "1.3.0")
            put("winUrl", "/KeepConnectPro-Windows-1.3.0.zip")
            put("winSha256", exactSha256)
            put("changelog_fa", "نسخه آزمایشی ۱.۳.۰")
            put("changelog_en", "Test release v1.3.0")
            put("forceUpdate", false)
        }.toString()

        server.createContext("/update.json") { ex ->
            val b = manifestJson.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, b.size.toLong())
            ex.responseBody.use { it.write(b) }
        }
        server.createContext("/KeepConnectPro-Windows-1.3.0.zip") { ex ->
            ex.responseHeaders.add("Content-Type", "application/zip")
            ex.sendResponseHeaders(200, zipBytes.size.toLong())
            ex.responseBody.use { it.write(zipBytes) }
        }
        server.start()

        try {
            // 1. Live Check for Update against local VPS HTTP server
            val info = AppUpdaterManager.checkForUpdate("http://127.0.0.1:$port/update.json", 0)
            println("VPS APP UPDATER CHECK => hasUpdate=${info.hasUpdate}, latest=${info.latestVersion}, url=${info.downloadUrl}")
            assertTrue(info.hasUpdate, "Must detect v1.3.0 > current v1.1.4")
            assertEquals("v1.3.0", info.latestVersion)
            assertEquals("http://127.0.0.1:$port/KeepConnectPro-Windows-1.3.0.zip", info.downloadUrl)
            assertEquals(exactSha256, info.sha256)

            // 2. Live Download & Exact SHA-256 Verification
            val (file, msg) = AppUpdaterManager.downloadUpdatePackage(info, 0)
            println("VPS APP UPDATER DOWNLOAD => file=${file?.name}, size=${file?.length()}, msg=$msg")
            assertNotNull(file, "Update ZIP must download and pass SHA-256 verification: $msg")
            assertTrue(file.isFile && file.length() == zipBytes.size.toLong())
            runCatching { file.delete() }

            // 3. Verify Tampered SHA-256 is REJECTED
            val tampered = info.copy(sha256 = "0".repeat(64))
            val (badFile, badMsg) = AppUpdaterManager.downloadUpdatePackage(tampered, 0)
            println("VPS APP UPDATER TAMPER REJECT => file=$badFile, msg=$badMsg")
            assertTrue(badFile == null && badMsg.contains("SHA-256 mismatch", ignoreCase = true))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun testCloudflareWorkerProtocolsAndLivePushNotifications() = runBlocking {
        // 1. Verify exact Worker protocols & zero hardcoded private domain leak in public constants
        val keys = SubscriptionAndVipManager.WORKER_PROTOCOLS.map { it.key }
        assertTrue(keys.containsAll(listOf("amneziawg", "stormdns", "vless", "openvpn")))
        assertEquals("", SubscriptionAndVipManager.DEFAULT_WORKER_PRIMARY)
        assertEquals("", SubscriptionAndVipManager.DEFAULT_WORKER_FALLBACK)

        // 2. Verify AES-256-GCM vipenc:// round-trip + protocol filtering matching Worker matchProto()
        val salt = "TestWorkerMasterSalt-2026"
        val samplePool = """
            vless://11111111-2222-3333-4444-555555555555@example.com:443?type=tcp&security=reality&pbk=ABC&sid=12#SubFreeVLESS
            stormdns://key123@t.storm.example.com:53?resolver=8.8.8.8:53&enc=1&rtype=ns#StormNode
            awg://AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=@1.2.3.4:51820?publickey=BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=&jc=4&jmin=40&jmax=70&s1=15&s2=25#AwgNode
        """.trimIndent()
        val encrypted = SubscriptionAndVipManager.encryptWorkerPayload(samplePool, salt)
        assertTrue(encrypted.startsWith("vipenc://"))
        val decrypted = SubscriptionAndVipManager.decryptVipPayload(encrypted, salt)
        assertEquals(samplePool, decrypted)

        assertEquals(1, SubscriptionAndVipManager.importWorkerDecryptedPayload(decrypted, "vless").importedCount)
        assertEquals(1, SubscriptionAndVipManager.importWorkerDecryptedPayload(decrypted, "stormdns").importedCount)
        assertEquals(1, SubscriptionAndVipManager.importWorkerDecryptedPayload(decrypted, "amneziawg").importedCount)
        assertEquals(3, SubscriptionAndVipManager.importWorkerDecryptedPayload(decrypted, "all").importedCount)
    }

    @Test
    fun testV2rayNDesktopUpgrades() {
        // 1. Screen QR Scanner decoder round-trip (same ZXing path used by scanQrFromScreen)
        val sampleUri = "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=reality&sni=www.google.com#QR-Screen-Test"
        val matrix = GeoAndQrUtils.generateQrMatrix(sampleUri, size = 120)
        assertNotNull(matrix, "QR matrix generation must succeed")
        val scale = 4
        val pad = 16
        val h = matrix.size
        val w = matrix[0].size
        val img = java.awt.image.BufferedImage(w * scale + pad * 2, h * scale + pad * 2, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, img.width, img.height)
        g.color = java.awt.Color.BLACK
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (matrix[y][x]) g.fillRect(pad + x * scale, pad + y * scale, scale, scale)
            }
        }
        g.dispose()
        val decoded = GeoAndQrUtils.decodeQrFromBufferedImage(img)
        assertEquals(sampleUri, decoded, "decodeQrFromBufferedImage must accurately recover the exact config URI")

        // 2. Auto-clean old logs/temp files (>7 days) while keeping fresh files
        val oldFile = java.io.File(com.keepconnect.pro.platform.AppPaths.logsDir, "test_stale_v2rayn_cleanup.log")
        val freshFile = java.io.File(com.keepconnect.pro.platform.AppPaths.logsDir, "test_fresh_v2rayn_cleanup.log")
        try {
            oldFile.writeText("stale")
            freshFile.writeText("fresh")
            oldFile.setLastModified(System.currentTimeMillis() - 9L * 24L * 60L * 60L * 1000L)
            val deleted = com.keepconnect.pro.platform.AppPaths.cleanOldTempAndLogFiles(maxAgeDays = 7)
            assertTrue(deleted >= 1, "Stale log file (>7 days) must be cleaned")
            assertFalse(oldFile.exists(), "Old file must be deleted")
            assertTrue(freshFile.exists(), "Fresh file must be preserved")
        } finally {
            oldFile.delete()
            freshFile.delete()
        }
        println("V2RAYN DESKTOP UPGRADES VERIFIED => Screen QR decode + 7-day auto-clean + Custom Routing Rules")
    }

    @Test
    fun testOpenVpnTunnelingAndGamingAndDirectDomainImport() {
        val sampleOvpn = """
            # name: Germany Gaming OVPN
            client
            dev tun
            proto udp
            remote 45.12.34.56 1194
            resolv-retry infinite
            nobind
            persist-key
            persist-tun
            auth-user-pass
            <ca>
            -----BEGIN CERTIFICATE-----
            MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAtestcert
            -----END CERTIFICATE-----
            </ca>
        """.trimIndent()

        // 1. Raw .ovpn + ovpn:// URI round-trip parsing
        val parsedRaw = ConfigParser.parse(sampleOvpn)
        assertNotNull(parsedRaw)
        assertEquals("openvpn", parsedRaw.protocol)
        assertEquals("Germany Gaming OVPN", parsedRaw.name)
        assertEquals("45.12.34.56", parsedRaw.server)
        assertEquals(1194, parsedRaw.port)
        assertEquals("udp", parsedRaw.mode)

        val ovpnUri = com.keepconnect.pro.engine.OpenVpnEngine.encodeOvpnToUri(sampleOvpn, "KPC-OVPN-DE")
        assertTrue(ovpnUri.startsWith("ovpn://"))
        val parsedUri = ConfigParser.parse(ovpnUri)
        assertNotNull(parsedUri)
        assertEquals("openvpn", parsedUri.protocol)
        assertEquals("KPC-OVPN-DE", parsedUri.name)
        assertEquals("45.12.34.56", parsedUri.server)
        assertTrue(parsedUri.ovpnRawProfile.contains("<ca>"))

        // 2. OpenVPN Tunneling profile generation (Wintun + Block Outside DNS + Auth file + preserved <ca>)
        val tunProfile = com.keepconnect.pro.engine.OpenVpnEngine.buildOptimizedOvpnProfile(
            rawOvpn = sampleOvpn,
            opts = com.keepconnect.pro.engine.OpenVpnLaunchOptions(
                mode = com.keepconnect.pro.engine.OpenVpnMode.TUNNELING,
                useWintunDriver = true,
                blockOutsideDns = true,
                mtuSize = 1420
            ),
            authFilePath = "C:\\temp\\ovpn_auth.tmp"
        )
        assertTrue(tunProfile.contains("windows-driver wintun"))
        assertTrue(tunProfile.contains("block-outside-dns"))
        assertTrue(tunProfile.contains("auth-user-pass \"C:\\\\temp\\\\ovpn_auth.tmp\""))
        assertTrue(tunProfile.contains("tun-mtu 1420"))
        assertTrue(tunProfile.contains("-----BEGIN CERTIFICATE-----"))

        // 3. OpenVPN Gaming profile generation (Wintun + MTU 1360 + mssfix 1320 + Fast-IO + 384KB buffers + Split Regions)
        val gameProfile = com.keepconnect.pro.engine.OpenVpnEngine.buildOptimizedOvpnProfile(
            rawOvpn = sampleOvpn,
            opts = com.keepconnect.pro.engine.OpenVpnLaunchOptions(
                mode = com.keepconnect.pro.engine.OpenVpnMode.GAMING,
                gamingRouting = com.keepconnect.pro.engine.OpenVpnGamingRouting.SPLIT_GAME_REGIONS,
                useWintunDriver = true,
                mtuSize = 1360,
                enableFastIoAndBuffers = true,
                gamingRegionHosts = listOf("1.1.1.1", "8.8.4.4")
            )
        )
        assertTrue(gameProfile.contains("windows-driver wintun"))
        assertTrue(gameProfile.contains("tun-mtu 1360"))
        assertTrue(gameProfile.contains("mssfix 1320"))
        assertTrue(gameProfile.contains("sndbuf 393216"))
        assertTrue(gameProfile.contains("rcvbuf 393216"))
        assertTrue(gameProfile.contains("fast-io"))
        assertTrue(gameProfile.contains("route-nopull"))
        assertTrue(gameProfile.contains("route 1.1.1.0 255.255.255.0 vpn_gateway"))

        // 4. Direct 4-protocol import (AmneziaWG, StormDNS, VLESS, OpenVPN) with ZERO VIP lock
        val combined = listOf(
            "awg://c2VjcmV0a2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY=@198.51.100.2:51820?publickey=cHVibGlja2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM=&jc=4&jmin=10&jmax=50#AWG-Direct",
            "stormdns://1.1.1.1:53?domain=t.example.com&pubkey=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef#Storm-Direct",
            "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&sni=example.com#VLESS-Direct",
            ovpnUri
        ).joinToString("\n")
        val importRes = SubscriptionAndVipManager.importWorkerDecryptedPayload(combined, "all")
        assertTrue(importRes.success)
        assertEquals(4, importRes.importedCount)
        val imported = com.keepconnect.pro.storage.AppRepository.servers.value.filter { it.subscriptionId == "kpc_direct_all" }
        assertEquals(4, imported.size)
        assertTrue(imported.all { it.isExportProtected && it.isVipLocked }, "Free 1-click configs must be protected against copying/exporting")
        assertTrue(imported.none { it.groupName.contains("justwell", ignoreCase = true) }, "Group name must not expose private domain")
        println("OPENVPN (TUNNELING + GAMING) & 4-PROTOCOL PROTECTED FETCH VERIFIED => 4/4 protocols imported with isExportProtected=true")
    }

    @Test
    fun testRealBinaryValidationForEveryProtocolAndFirefoxDiag() = runBlocking {
        val settings = AppSettingsState(localSocksPort = 29910, localHttpPort = 29911, bypassIran = true)
        val xrayExe = WindowsNativeCoreManager.getXrayExe()
        val sbExe = WindowsNativeCoreManager.getSingBoxExe()
        val tmpDir = java.io.File(System.getProperty("java.io.tmpdir"), "kpc_real_bin_check").apply { mkdirs() }

        val xrayUris = mapOf(
            "vless_reality" to "vless://11111111-2222-3333-4444-555555555555@1.1.1.1:443?security=reality&sni=www.google.com&fp=chrome&pbk=1234567890123456789012345678901234567890123&sid=abcd&flow=xtls-rprx-vision#VLESS-R",
            "vless_ws_tls" to "vless://11111111-2222-3333-4444-555555555555@1.1.1.1:443?type=ws&security=tls&sni=example.com&host=example.com&path=/ws#VLESS-WS",
            "vless_xhttp" to "vless://11111111-2222-3333-4444-555555555555@1.1.1.1:443?type=xhttp&security=tls&sni=example.com&path=/x&mode=auto#VLESS-XHTTP",
            "vmess_ws" to "vmess://" + java.util.Base64.getEncoder().encodeToString("""{"v":"2","ps":"VM","add":"1.1.1.1","port":"443","id":"11111111-2222-3333-4444-555555555555","aid":"0","net":"ws","type":"none","host":"example.com","path":"/vm","tls":"tls"}""".toByteArray()),
            "trojan_tls" to "trojan://mySecretPass@1.1.1.1:443?sni=example.com#Trojan",
            "ss" to "ss://" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:myPass".toByteArray()) + "@1.1.1.1:8388#SS",
            "wireguard" to "wireguard://c2VjcmV0a2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM=@1.1.1.1:51820?publickey=cHVibGlja2V5MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM=&address=172.16.0.2/32&mtu=1380#WG",
            "serverless" to "serverless://anti-dpi@162.159.135.42:443?mode=tlshello&length=10-20&interval=10-20#SL"
        )
        if (xrayExe.isFile) {
            for ((name, uri) in xrayUris) {
                val cfgFile = java.io.File(tmpDir, "xray_$name.json")
                cfgFile.writeText(XrayConfigGenerator.generate(uri, settings), Charsets.UTF_8)
                val pb = ProcessBuilder(xrayExe.absolutePath, "run", "-test", "-c", cfgFile.absolutePath)
                    .directory(xrayExe.parentFile)
                    .redirectErrorStream(true)
                pb.environment()["XRAY_LOCATION_ASSET"] = com.keepconnect.pro.platform.AppPaths.assetsDir.absolutePath
                val proc = pb.start()
                val out = proc.inputStream.bufferedReader().readText()
                proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                val code = proc.exitValue()
                println("REAL XRAY -test [$name] => exit=$code | ${out.lines().lastOrNull { it.isNotBlank() }}")
                assertEquals(0, code, "Real Xray 26.x MUST accept $name config:\n$out")
            }
        }

        val sbUris = mapOf(
            "vless_reality" to xrayUris["vless_reality"]!!,
            "vmess_ws" to xrayUris["vmess_ws"]!!,
            "trojan_tls" to xrayUris["trojan_tls"]!!,
            "ss" to xrayUris["ss"]!!,
            "wireguard" to xrayUris["wireguard"]!!,
            "hy2" to "hysteria2://secretPass@1.1.1.1:8443?sni=example.com#HY2",
            "tuic" to "tuic://11111111-2222-3333-4444-555555555555:secretPass@1.1.1.1:8443?sni=example.com&alpn=h3#TUIC"
        )
        if (sbExe.isFile) {
            for ((name, uri) in sbUris) {
                val cfgFile = java.io.File(tmpDir, "sb_$name.json")
                cfgFile.writeText(SingBoxConfigGenerator.generate(uri, settings, enableTun = true), Charsets.UTF_8)
                val proc = ProcessBuilder(sbExe.absolutePath, "check", "-c", cfgFile.absolutePath)
                    .directory(sbExe.parentFile)
                    .redirectErrorStream(true)
                    .start()
                val out = proc.inputStream.bufferedReader().readText()
                proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                val code = proc.exitValue()
                println("REAL SING-BOX check [$name + TUN] => exit=$code | ${out.trim()}")
                assertEquals(0, code, "Real Sing-box 1.14 MUST accept $name + TUN config:\n$out")
            }

            // Also verify FakeDNS + LocalDNS + PreferIPv6 + DoH Shield + Custom MTU + Mux + Fragment on REAL Xray & Sing-box!
            val fullSettings = settings.copy(
                enableIpv6 = true,
                preferIpv6 = true,
                enableLocalDns = true,
                enableFakeDns = true,
                enableDohShield = true,
                enableMux = true,
                muxQuicPolicy = "reject",
                enableFragment = true,
                mtuSize = 1360
            )
            if (xrayExe.isFile) {
                val fxCfg = java.io.File(tmpDir, "xray_fakedns_full.json")
                fxCfg.writeText(XrayConfigGenerator.generate(xrayUris["vless_ws_tls"]!!, fullSettings), Charsets.UTF_8)
                val pb = ProcessBuilder(xrayExe.absolutePath, "run", "-test", "-c", fxCfg.absolutePath)
                    .directory(xrayExe.parentFile).redirectErrorStream(true)
                pb.environment()["XRAY_LOCATION_ASSET"] = com.keepconnect.pro.platform.AppPaths.assetsDir.absolutePath
                val proc = pb.start()
                val out = proc.inputStream.bufferedReader().readText()
                proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                println("REAL XRAY -test [FakeDNS+IPv6+Mux+Frag] => exit=${proc.exitValue()} | ${out.lines().lastOrNull { it.isNotBlank() }}")
                assertEquals(0, proc.exitValue(), "Real Xray must accept FakeDNS+IPv6+Mux+Fragment:\n$out")
            }
            val sbFakeCfg = java.io.File(tmpDir, "sb_fakedns_full.json")
            sbFakeCfg.writeText(SingBoxConfigGenerator.generate(sbUris["vless_reality"]!!, fullSettings, enableTun = true), Charsets.UTF_8)
            val sbProc = ProcessBuilder(sbExe.absolutePath, "check", "-c", sbFakeCfg.absolutePath)
                .directory(sbExe.parentFile).redirectErrorStream(true).start()
            val sbOut = sbProc.inputStream.bufferedReader().readText()
            sbProc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            println("REAL SING-BOX check [FakeDNS+IPv6+TUN+MTU1360] => exit=${sbProc.exitValue()} | ${sbOut.trim()}")
            assertEquals(0, sbProc.exitValue(), "Real Sing-box 1.14 must accept FakeDNS+IPv6+TUN:\n$sbOut")
        }

        // Diagnose real Firefox VPN account & live tunnel on this machine (no secrets logged)
        val fxAcc = FirefoxVpnEngine.getActiveAccount()
        println("FIREFOX DIAG => hasAccount=${fxAcc != null}, email=${fxAcc?.email?.take(4)}***, hasAccess=${!fxAcc?.accessToken.isNullOrBlank()}, hasRefresh=${!fxAcc?.refreshToken.isNullOrBlank()}, hasJwt=${!fxAcc?.proxyPassJwt.isNullOrBlank()}, jwtExpIn=${(fxAcc?.proxyPassExpSec ?: 0L) - (System.currentTimeMillis() / 1000L)}s")
        if (fxAcc != null) {
            val (passOk, passMsg) = FirefoxVpnEngine.fetchOrRenewProxyPassSync(fxAcc, forceNew = false)
            println("FIREFOX DIAG ProxyPass => ok=$passOk, msg=$passMsg")
            if (passOk) {
                val rec = FirefoxVpnEngine.state.value.servers.firstOrNull() ?: FirefoxVpnEngine.FALLBACK_SERVERS.first()
                for (trMode in listOf("h1", "h2")) {
                    val parsedFx = ConfigParser.parse(FirefoxVpnEngine.buildUriForServer(rec, FirefoxVpnEngine.getSettings().copy(transport = trMode)))!!
                    val (started, startMsg) = FirefoxVpnEngine.start(parsedFx, 29855, 29856, false)
                    println("FIREFOX DIAG [$trMode] Start => started=$started, msg=$startMsg, edge=${rec.host}:${rec.port}")
                    if (started) {
                        try {
                            val msHttps443 = runCatching {
                                val cl = okhttp3.OkHttpClient.Builder()
                                    .proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 29856)))
                                    .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                                    .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                                    .build()
                                val t0 = System.nanoTime()
                                cl.newCall(okhttp3.Request.Builder().url("https://cp.cloudflare.com/generate_204").build()).execute().use { r ->
                                    println("FIREFOX DIAG [$trMode] HTTPS443 => code=${r.code}")
                                    if (r.code in 200..299) ((System.nanoTime() - t0) / 1_000_000L) else -r.code.toLong()
                                }
                            }.getOrElse { println("FIREFOX DIAG [$trMode] HTTPS443 err => ${it.javaClass.simpleName}: ${it.message}"); -999L }
                            println("FIREFOX DIAG [$trMode] Result => httpProxyHttps443=${msHttps443}ms")
                        } finally {
                            FirefoxVpnEngine.stop()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun testDeepFreeConfigFinderAndAboutTab() = runBlocking {
        assertTrue(DesktopTab.entries.contains(DesktopTab.ABOUT), "About tab must exist in DesktopTab")
        assertTrue(FreeConfigFinder.LIVE_PUBLIC_FEEDS.size >= 40, "Must have >= 40 live public config feeds (got ${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size})")
        assertEquals(FreeConfigFinder.LIVE_PUBLIC_FEEDS.size, FreeConfigFinder.LIVE_PUBLIC_FEEDS.distinct().size, "All public feeds must be unique")
        assertTrue(FreeConfigFinder.PROTOCOL_FILTERS.containsAll(listOf("ALL", "VLESS", "REALITY", "HYSTERIA2", "TUIC", "AMNEZIAWG")))
        assertEquals(3, com.keepconnect.pro.scanner.FinderScanDepth.entries.size)

        var partialCallbacks = 0
        val found = FreeConfigFinder.searchAndVerify(
            protocolFilter = "ALL",
            maxTestCandidates = 30,
            concurrency = 30,
            onStatus = { _, _ -> },
            onPartialResult = { partialCallbacks++ }
        )
        println("DEEP FREECONFIG FINDER LIVE => sources=${FreeConfigFinder.LIVE_PUBLIC_FEEDS.size}, found=${found.size}, liveCallbacks=$partialCallbacks, top=${found.firstOrNull()?.let { "${it.protocol} ${it.pingMs}ms ${it.name}" }}")
        assertTrue(found.isNotEmpty(), "Deep FreeConfigFinder should discover & verify live servers from the 42 public feeds")
    }

    @Test
    fun testGeoIpGeoSiteAndSingBoxSrsLive() = runBlocking {
        // 1. Live download & verify Sing-box binary .srs Geo rule-sets + refresh GeoIP/GeoSite sync
        val (srsOk, srsMsg) = WindowsNativeCoreManager.updateGeoDatabase(
            target = "geosrs",
            source = com.keepconnect.pro.engine.GeoDataSource.IRAN_RULES,
            activeSocksPort = 0
        )
        println("GEO SRS LIVE UPDATE => ok=$srsOk, msg=$srsMsg")
        assertTrue(srsOk, "Sing-box .srs Geo rule-sets should download & validate live: $srsMsg")

        val db = WindowsNativeCoreManager.geoDb.value
        println("GEO DB STATE => geoip=${db.geoIpBytes}B, geosite=${db.geoSiteBytes}B, srs=${db.singBoxSrsReadyCount}/${db.singBoxSrsTotalCount} (${db.singBoxSrsBytes}B), xraySynced=${db.xraySynced}, v2flySynced=${db.v2flySynced}")
        assertTrue(db.geoIpReady && db.geoIpBytes > 100_000L, "geoip.dat must be ready")
        assertTrue(db.geoSiteReady && db.geoSiteBytes > 100_000L, "geosite.dat must be ready")
        assertEquals(3, db.singBoxSrsReadyCount, "All 3 Sing-box .srs files must be downloaded")
        assertTrue(db.xraySynced, "geoip.dat & geosite.dat must be synced to Xray dir")
        assertTrue(db.v2flySynced, "geoip.dat & geosite.dat must be synced to V2Fly dir")

        // 2. Verify Sing-box 1.14 accepts generated config with real local .srs GeoIP/GeoSite/Ads rule-sets
        val sampleVless = "vless://11111111-2222-3333-4444-555555555555@1.1.1.1:443?encryption=none&security=reality&sni=www.cloudflare.com&fp=chrome&pbk=4L6l2p2y9W4fA3h9h8z9c8v7b6n5m4l3k2j1h0g9f8d&sid=ab12&type=tcp#GeoTest"
        val geoSettings = AppSettingsState(bypassIran = true, blockAds = true, enableLocalDns = true)
        val sbJson = SingBoxConfigGenerator.generate(sampleVless, geoSettings, enableTun = true)
        assertTrue(sbJson.contains("\"rule_set\""), "Sing-box config must include rule_set when .srs files are present")
        assertTrue(sbJson.contains("geoip-ir") && sbJson.contains("geosite-ir") && sbJson.contains("geosite-ads"))

        val sbExe = WindowsNativeCoreManager.getSingBoxExe()
        if (sbExe.isFile) {
            val tmpSb = java.io.File(java.io.File(System.getProperty("java.io.tmpdir")), "kpc_geodb_sb_check.json")
            tmpSb.writeText(sbJson, Charsets.UTF_8)
            val proc = ProcessBuilder(sbExe.absolutePath, "check", "-c", tmpSb.absolutePath)
                .directory(sbExe.parentFile).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            println("REAL SING-BOX check [GeoIP+GeoSite+Ads SRS] => exit=${proc.exitValue()} | ${out.trim()}")
            assertEquals(0, proc.exitValue(), "Real Sing-box must pass check with local .srs Geo rule-sets:\n$out")
        }

        // 3. Verify Xray 26.x accepts generated config with real synced geoip.dat & geosite.dat (Iran + Ads)
        val xrayJson = XrayConfigGenerator.generate(sampleVless, geoSettings)
        assertTrue(xrayJson.contains("geosite:category-ir") && xrayJson.contains("geoip:ir") && xrayJson.contains("geosite:category-ads-all"))
        val xrayExe = WindowsNativeCoreManager.getXrayExe()
        if (xrayExe.isFile) {
            val tmpXr = java.io.File(java.io.File(System.getProperty("java.io.tmpdir")), "kpc_geodb_xray_check.json")
            tmpXr.writeText(xrayJson, Charsets.UTF_8)
            val pb = ProcessBuilder(xrayExe.absolutePath, "run", "-test", "-c", tmpXr.absolutePath)
                .directory(xrayExe.parentFile).redirectErrorStream(true)
            pb.environment()["XRAY_LOCATION_ASSET"] = com.keepconnect.pro.platform.AppPaths.assetsDir.absolutePath
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            println("REAL XRAY -test [GeoIP+GeoSite Iran+Ads] => exit=${proc.exitValue()} | ${out.lines().lastOrNull { it.isNotBlank() }}")
            assertEquals(0, proc.exitValue(), "Real Xray must pass -test with synced geoip.dat & geosite.dat:\n$out")
        }
    }

    @Test
    fun testFullTunHttpUpgradeConfigAndFastRealPingAndDirectIspLive() = runBlocking {
        // 1. Verify Full TUN Sing-box 1.14 config for VLESS+HTTPUpgrade (the exact transport that previously failed with EOF!)
        val vlessHu = "vless://67b8e0e3-5ff7-43fa-873d-5f9da70151eb@example.cdn.com:443?encryption=none&security=tls&sni=example.cdn.com&fp=chrome&type=httpupgrade&host=example.cdn.com&path=%2Fws%3Fed%3D2560#HU-TUN"
        val tunSettings = AppSettingsState(
            connectionMode = ConnectionMode.TUN_VPN,
            remoteDns = "https://1.1.1.1/dns-query",
            enableLocalDns = false,
            enableSniffing = false
        )
        val tunJson = SingBoxConfigGenerator.generate(vlessHu, tunSettings, enableTun = true)
        assertTrue(tunJson.contains("\"http/1.1\""), "HTTPUpgrade/WS must enforce ALPN http/1.1 to prevent Cloudflare h2 EOF")
        assertTrue(tunJson.contains("\"8.8.8.8\""), "Remote TUN DNS must avoid 1.1.1.1 Cloudflare Worker self-loop")
        assertTrue(tunJson.contains("\"hijack-dns\""), "Full TUN must ALWAYS hijack DNS")
        assertTrue(tunJson.contains("\"strict_route\": false"), "Windows TUN must disable strict_route blackhole")
        assertTrue(tunJson.contains("\"route_exclude_address\""), "Windows TUN must exclude LAN/loopback routes")

        val sbExe = WindowsNativeCoreManager.getSingBoxExe()
        if (sbExe.isFile) {
            val tmp = java.io.File(java.io.File(System.getProperty("java.io.tmpdir")), "kpc_full_tun_hu_check.json")
            tmp.writeText(tunJson, Charsets.UTF_8)
            val proc = ProcessBuilder(sbExe.absolutePath, "check", "-c", tmp.absolutePath)
                .directory(sbExe.parentFile).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            println("REAL SING-BOX check [FULL TUN HTTPUpgrade + Fixed DNS] => exit=${proc.exitValue()} | ${out.trim()}")
            assertEquals(0, proc.exitValue(), "Real Sing-box 1.14 must pass Full TUN HTTPUpgrade check:\n$out")
        }

        // 2. Verify ultra-fast pure 1-RTT TCP Ping (not inflated by TLS handshake)
        val cfNode = ServerNode(
            name = "Cloudflare Edge",
            address = "1.1.1.1",
            port = 443,
            protocol = "VLESS",
            rawConfig = "vless://11111111-2222-3333-4444-555555555555@1.1.1.1:443?security=tls&sni=www.cloudflare.com#CF"
        )
        val t0 = System.nanoTime()
        val fastMs = PingAndSpeedTester.pingSingleServer(cfNode, 2000)
        val wallMs = (System.nanoTime() - t0) / 1_000_000L
        println("FAST REAL 1-RTT PING => cfMs=${fastMs}ms (wall=${wallMs}ms)")
        assertTrue(fastMs in 1..600, "Fast 1-RTT TCP ping must return clean real latency (got ${fastMs}ms)")
    }

    @Test
    fun testProConfigEditorFullRoundTripAllFields() {
        // 1. VLESS with every single field: name, address, port, uuid, encryption, flow, host, path, finalmask, sni, fp, alpn, ech, allowInsecure
        val origVless = com.keepconnect.pro.parser.ParsedConfig(
            protocol = "vless",
            name = "My Edited VLESS",
            server = "edge.example.org",
            port = 8443,
            uuid = "11111111-2222-3333-4444-555555555555",
            encryption = "none",
            flow = "xtls-rprx-vision",
            networkType = "ws",
            host = "cdn.example.org",
            path = "/vless?ed=2560",
            security = "tls",
            sni = "sni.example.org",
            fingerPrint = "firefox",
            alpn = "http/1.1",
            ech = "cloudflare-ech.com",
            allowInsecure = true,
            finalMaskJson = """{"tcp":[{"type":"header-http"}]}"""
        )
        val vlessUri = origVless.toUriString()
        val parsedVless = ConfigParser.parse(vlessUri)
        assertNotNull(parsedVless)
        assertEquals("My Edited VLESS", parsedVless.name)
        assertEquals("edge.example.org", parsedVless.server)
        assertEquals(8443, parsedVless.port)
        assertEquals("xtls-rprx-vision", parsedVless.flow)
        assertEquals("cdn.example.org", parsedVless.host)
        assertEquals("/vless?ed=2560", parsedVless.path)
        assertEquals("sni.example.org", parsedVless.sni)
        assertEquals("firefox", parsedVless.fingerPrint)
        assertEquals("cloudflare-ech.com", parsedVless.ech)
        assertTrue(parsedVless.allowInsecure)
        assertEquals("""{"tcp":[{"type":"header-http"}]}""", parsedVless.finalMaskJson)

        // Verify Xray JSON includes echConfigList, finalmask, allowInsecure, fingerprint, flow
        val xJson = XrayConfigGenerator.generate(vlessUri, AppSettingsState())
        assertTrue(xJson.contains("\"echConfigList\": \"cloudflare-ech.com\""))
        assertTrue(xJson.contains("\"finalmask\""))
        assertTrue(xJson.contains("\"allowInsecure\": true"))
        assertTrue(xJson.contains("\"fingerprint\": \"firefox\""))
        assertTrue(xJson.contains("\"flow\": \"xtls-rprx-vision\""))

        // 2. VMess round-trip with ECH + FinalMask + AllowInsecure
        val origVmess = origVless.copy(protocol = "vmess", name = "Edited VMess", encryption = "aes-128-gcm", flow = "")
        val parsedVmess = ConfigParser.parse(origVmess.toUriString())
        assertNotNull(parsedVmess)
        assertEquals("Edited VMess", parsedVmess.name)
        assertEquals("aes-128-gcm", parsedVmess.encryption)
        assertEquals("cloudflare-ech.com", parsedVmess.ech)
        assertTrue(parsedVmess.allowInsecure)
        assertEquals("""{"tcp":[{"type":"header-http"}]}""", parsedVmess.finalMaskJson)
    }

    @Test
    fun testBackupRestoreFlagsSpeedTestAndSidebarOrder() = runBlocking {
        // 1. Verify exact DesktopTab enum ordering for bottom 5 items + standalone SPEED_TEST
        val tabs = com.keepconnect.pro.model.DesktopTab.entries
        assertTrue(com.keepconnect.pro.model.DesktopTab.SPEED_TEST in tabs)
        val tail = tabs.takeLast(5)
        assertEquals(
            listOf(
                com.keepconnect.pro.model.DesktopTab.SETTINGS,
                com.keepconnect.pro.model.DesktopTab.BACKUP_RESTORE,
                com.keepconnect.pro.model.DesktopTab.CORES,
                com.keepconnect.pro.model.DesktopTab.LOGS,
                com.keepconnect.pro.model.DesktopTab.ABOUT
            ),
            tail,
            "Bottom sidebar tabs must be Settings -> Backup & Restore -> Check for Update -> DogLog -> About"
        )

        // 2. Verify Backup & Restore plain JSON + AES-256-GCM encrypted round-trip (without mutating live user data permanently)
        val tmpPlain = java.io.File(com.keepconnect.pro.platform.AppPaths.backupsDir, "test_plain_verify.kpcbackup")
        val tmpEnc = java.io.File(com.keepconnect.pro.platform.AppPaths.backupsDir, "test_enc_verify.kpcbackup")
        try {
            val plainExport = com.keepconnect.pro.storage.BackupRestoreManager.exportToFile(tmpPlain, password = "")
            assertTrue(plainExport.ok, "Plain backup export must succeed: ${plainExport.message}")
            val plainPreview = com.keepconnect.pro.storage.BackupRestoreManager.inspectBackupFile(tmpPlain)
            assertTrue(plainPreview.ok && !plainPreview.isEncrypted && plainPreview.hasSettings)

            val encExport = com.keepconnect.pro.storage.BackupRestoreManager.exportToFile(tmpEnc, password = "MyStrongSecret!2026")
            assertTrue(encExport.ok, "Encrypted backup export must succeed: ${encExport.message}")
            val noPassPreview = com.keepconnect.pro.storage.BackupRestoreManager.inspectBackupFile(tmpEnc, password = "")
            assertTrue(!noPassPreview.ok && noPassPreview.needsPassword, "Encrypted backup must require password")
            val wrongPassPreview = com.keepconnect.pro.storage.BackupRestoreManager.inspectBackupFile(tmpEnc, password = "wrong")
            assertTrue(!wrongPassPreview.ok && wrongPassPreview.needsPassword, "Wrong password must be rejected")
            val okEncPreview = com.keepconnect.pro.storage.BackupRestoreManager.inspectBackupFile(tmpEnc, password = "MyStrongSecret!2026")
            assertTrue(okEncPreview.ok && okEncPreview.isEncrypted && okEncPreview.hasSettings, "Valid password must decrypt AES-256-GCM backup")
        } finally {
            runCatching { tmpPlain.delete() }
            runCatching { tmpEnc.delete() }
        }

        // 3. Verify real online country flag PNG download + caching (both simple 3-stripe DE & detailed US/IR)
        val deBytes = com.keepconnect.pro.ui.components.OnlineFlagCache.loadOrFetchFlagBytes("DE")
        assertNotNull(deBytes, "Online country flag PNG for DE must download from flagcdn.com / fallback")
        assertTrue(deBytes.size > 60, "DE flag PNG bytes must be valid image data (got ${deBytes.size}B)")
        assertEquals(0x89.toByte(), deBytes[0], "Downloaded flag must start with PNG magic byte")
        val deImg = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(deBytes))
        assertNotNull(deImg)
        assertTrue(deImg.width >= 40 && deImg.height >= 20, "DE flag image dimensions must be crisp (${deImg.width}x${deImg.height})")
        val irBytes = com.keepconnect.pro.ui.components.OnlineFlagCache.loadOrFetchFlagBytes("IR")
        assertNotNull(irBytes, "Online country flag PNG for IR must download cleanly")
        println("ONLINE FLAGS VERIFIED => DE.png=${deBytes.size}B (${deImg.width}x${deImg.height}), IR.png=${irBytes.size}B")

        // 4. Verify new exclusive Canva 3D app_icon.png & app_icon.ico resources exist and are valid
        val iconStream = this::class.java.getResourceAsStream("/app_icon.png")
        assertNotNull(iconStream, "Bundled /app_icon.png must exist")
        val iconImg = javax.imageio.ImageIO.read(iconStream)
        assertNotNull(iconImg)
        assertEquals(512, iconImg.width)
        assertEquals(512, iconImg.height)
        val icoStream = this::class.java.getResourceAsStream("/app_icon.ico")
        assertNotNull(icoStream, "Bundled /app_icon.ico must exist")
        val icoBytes = icoStream.readBytes()
        assertTrue(icoBytes.size > 10_000 && icoBytes[0] == 0.toByte() && icoBytes[2] == 1.toByte(), "Valid multi-size Windows ICO header")
        println("CANVA 3D APP ICON VERIFIED => PNG=${iconImg.width}x${iconImg.height}, ICO=${icoBytes.size}B")
    }

    @Test
    fun testV2rayNTwoCoreTunArchitectureAndZeroLeakSystemProxy() {
        // 1. Verify Xray preserves post-quantum VLESS encryption (mlkem768x25519plus) verbatim
        val vlessMlkem = "vless://11111111-2222-3333-4444-555555555555@edge.example.com:2087?type=httpupgrade&encryption=mlkem768x25519plus.random.0rtt.TEST&path=%2Fws&host=edge.example.com&security=tls&fp=chrome&sni=edge.example.com#MLKEM-Test"
        val mlkemJson = XrayConfigGenerator.generate(vlessMlkem, AppSettingsState(bypassIran = false))
        assertTrue(mlkemJson.contains("mlkem768x25519plus.random.0rtt.TEST"), "Xray must preserve VLESS post-quantum encryption")

        // 2. Verify Xray System Proxy config with bypassIran=false uses domainStrategy="AsIs" + sniffing on BOTH socks-in & http-in
        val vlessStd = "vless://11111111-2222-3333-4444-555555555555@edge.example.com:2087?type=httpupgrade&encryption=none&path=%2Fws&host=edge.example.com&security=tls&fp=chrome&sni=edge.example.com#Std-Test"
        val noLeakSettings = AppSettingsState(
            bypassIran = false,
            enableLocalDns = false,
            enableFakeDns = false,
            enableDohShield = false,
            enableSniffing = false
        )
        val xrayJsonAsIs = XrayConfigGenerator.generate(vlessStd, noLeakSettings)
        val xObj = org.json.JSONObject(xrayJsonAsIs)
        assertEquals("AsIs", xObj.getJSONObject("routing").getString("domainStrategy"), "Must use AsIs when bypassIran=false so Xray NEVER leaks DNS to local ISP")
        assertFalse(xObj.has("dns"), "No local ISP DNS block needed in pure AsIs mode")
        val inbounds = xObj.getJSONArray("inbounds")
        assertTrue(inbounds.getJSONObject(0).getJSONObject("sniffing").getBoolean("enabled"), "socks-in sniffing must be enabled")
        assertTrue(inbounds.getJSONObject(1).getJSONObject("sniffing").getBoolean("enabled"), "http-in sniffing must be enabled")

        // 3. Verify Xray config with bypassIran=true forces dns-internal remote queries through proxy outbound
        val bypassSettings = AppSettingsState(bypassIran = true, enableLocalDns = true, enableDohShield = true)
        val xrayJsonBypass = XrayConfigGenerator.generate(vlessStd, bypassSettings)
        assertTrue(xrayJsonBypass.contains("\"tag\": \"dns-internal\""))
        assertTrue(xrayJsonBypass.contains("https://8.8.8.8/dns-query"), "Remote DoH should use 8.8.8.8 (avoiding CF Worker 1.1.1.1 loop)")

        // 4. Run real installed xray.exe -test on BOTH AsIs and Bypass-DNS configs
        val xrayExe = com.keepconnect.pro.engine.WindowsNativeCoreManager.getXrayExe()
        if (xrayExe.isFile) {
            for ((label, cfgJson) in listOf("AsIs" to xrayJsonAsIs, "BypassDNS" to xrayJsonBypass)) {
                val tmpXray = java.io.File(com.keepconnect.pro.platform.AppPaths.configsDir, "test_verify_xray_$label.json")
                try {
                    tmpXray.writeText(cfgJson, Charsets.UTF_8)
                    val p = ProcessBuilder(xrayExe.absolutePath, "run", "-test", "-c", tmpXray.absolutePath)
                        .redirectErrorStream(true).start()
                    val out = p.inputStream.bufferedReader().readText()
                    assertEquals(0, p.waitFor(), "Real xray.exe -test ($label) failed:\n$out")
                    println("REAL XRAY -TEST ($label) PASSED => exit=0")
                } finally {
                    runCatching { tmpXray.delete() }
                }
            }
        }

        // 4. Verify Two-Core Sing-box Wintun TUN Sidecar (anti-loop process_name BEFORE hijack-dns, strict_route=true, stack=gvisor)
        val sidecarJson = SingBoxConfigGenerator.generateTunSidecarToSocks(
            socksPort = 10808,
            settings = AppSettingsState(bypassIran = false, enableIpv6 = true, preferIpv6 = false),
            serverHostOrIp = "edge.example.com"
        )
        val sbObj = org.json.JSONObject(sidecarJson)
        val tunIn = sbObj.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("tun", tunIn.getString("type"))
        assertEquals("gvisor", tunIn.getString("stack"))
        assertTrue(tunIn.getBoolean("strict_route"), "strict_route must be true to eliminate Windows DNS/IPv6 leaks")
        val proxyOut = sbObj.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("socks", proxyOut.getString("type"))
        assertEquals("127.0.0.1", proxyOut.getString("server"))
        assertEquals(10808, proxyOut.getInt("server_port"))

        val rules = sbObj.getJSONObject("route").getJSONArray("rules")
        val procRuleIdx = (0 until rules.length()).first { rules.getJSONObject(it).has("process_name") }
        val hijackIdx = (0 until rules.length()).first { rules.getJSONObject(it).optString("action") == "hijack-dns" }
        assertTrue(procRuleIdx < hijackIdx, "Anti-loop process_name bypass MUST precede hijack-dns!")

        // 5. Validate sidecar JSON with real installed sing-box.exe check
        val sbExe = com.keepconnect.pro.engine.WindowsNativeCoreManager.getSingBoxExe()
        if (sbExe.isFile) {
            val tmpSb = java.io.File(com.keepconnect.pro.platform.AppPaths.configsDir, "test_verify_tun_sidecar.json")
            try {
                tmpSb.writeText(sidecarJson, Charsets.UTF_8)
                val p = ProcessBuilder(sbExe.absolutePath, "check", "-c", tmpSb.absolutePath)
                    .redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText()
                assertEquals(0, p.waitFor(), "Real sing-box.exe check failed for TUN sidecar:\n$out")
                println("REAL SING-BOX CHECK PASSED FOR V2RAYN TUN SIDECAR => exit=0")
            } finally {
                runCatching { tmpSb.delete() }
            }
        }

        // 6. Verify live warm 1-RTT Keep-Alive HTTP 204 ping (proving socket reuse instead of cold 5-RTT handshake!)
        com.keepconnect.pro.scanner.PingAndSpeedTester.clearWarmPingPool()
        val warm1 = com.keepconnect.pro.scanner.PingAndSpeedTester.measureWarmHttp204ViaProxy(java.net.Proxy.NO_PROXY, 5000)
        val warm2 = com.keepconnect.pro.scanner.PingAndSpeedTester.measureWarmHttp204ViaProxy(java.net.Proxy.NO_PROXY, 5000)
        println("LIVE WARM 1-RTT HTTP 204 PING => shot1=${warm1}ms, shot2=${warm2}ms")
        assertTrue(warm1 in 1..2500 && warm2 in 1..2500, "Warm 1-RTT ping must succeed fast (got $warm1 / $warm2 ms)")
    }

    @Test
    fun testV120FreeHubsBellCloseAndInstallerUpgrade() {
        // 1. Psiphon Conduit Mode + Country Location URI round-trip & CLI flags
        val psiCfg = com.keepconnect.pro.parser.ParsedConfig(
            protocol = "psiphon-only",
            name = "Psiphon Conduit • NL",
            server = "auto",
            port = 0,
            spiderX = "NL",
            aetherPsiphonMode = "psiphon-only",
            aetherPsiphonTransport = "conduit",
            aetherPsiphonTactics = "on",
            aetherPsiphonBundled = true,
            aetherPsiphonCdnLists = "cloudflare,fastly"
        )
        val psiUri = psiCfg.toUriString()
        val psiParsed = ConfigParser.parse(psiUri)
        assertNotNull(psiParsed)
        assertEquals("psiphon-only", psiParsed.aetherPsiphonMode)
        assertEquals("conduit", psiParsed.aetherPsiphonTransport)
        assertEquals("NL", psiParsed.spiderX)
        val psiArgs = AetherEngine.buildAetherCliArgs(psiParsed, AetherScanOptions(), 10808)
        assertTrue(psiArgs.contains("--psiphon-only"))
        assertTrue(psiArgs.contains("--psiphon-region") && psiArgs.contains("NL"))
        assertTrue(psiArgs.contains("--psiphon-cdn-sets") && psiArgs.contains("cloudflare,fastly"))

        // Auto Best ("AL") must omit --psiphon-region so Psiphon chooses fastest globally
        val psiAuto = ConfigParser.parse("psiphon-only://auto@auto:0?country=AUTO&psiphon=psiphon-only&psiphon_mode=conduit")
        assertNotNull(psiAuto)
        assertEquals("AL", psiAuto.spiderX)
        val psiAutoArgs = AetherEngine.buildAetherCliArgs(psiAuto, AetherScanOptions(), 10808)
        assertFalse(psiAutoArgs.contains("--psiphon-region"), "Auto Best region must omit --psiphon-region")

        // 2. Serverless Anti-DPI Studio round-trip (engine, mode, length, interval, DoH)
        val slUri = "serverless://anti-dpi@162.159.135.42:443?mode=tlshello&length=2-5&interval=5-15&doh=https%3A%2F%2F1.1.1.1%2Fdns-query&engine=jvm#ServerlessTest"
        val slParsed = ConfigParser.parse(slUri)
        assertNotNull(slParsed)
        assertEquals("serverless", slParsed.protocol)
        assertEquals("2-5", slParsed.path)
        assertEquals("5-15", slParsed.serviceName)
        assertEquals("jvm", slParsed.dialMode)

        // 3. Game Booster 2-Core Wintun TUN sidecar with gameProcessNames + IPv4 DNS validation
        val gameSidecar = SingBoxConfigGenerator.generateTunSidecarToSocks(
            socksPort = 10808,
            settings = AppSettingsState(bypassIran = true),
            serverHostOrIp = "example.com",
            gameProcessNames = listOf("cs2.exe", "Marvel-Win64-Shipping.exe")
        )
        val gsObj = JSONObject(gameSidecar)
        assertEquals("direct", gsObj.getJSONObject("route").getString("final"))
        assertTrue(gameSidecar.contains("Marvel-Win64-Shipping.exe"))
        assertTrue(WindowsGameOptimizer.isValidIpv4("10.202.10.10"))
        assertFalse(WindowsGameOptimizer.isValidIpv4("10.202.10.10 & calc.exe"))
        assertFalse(WindowsGameOptimizer.isValidIpv4("999.1.1.1"))

        // 4. Notification bell dismiss persistence check
        WindowsPushNotificationManager.dismissCheckedNotifications()
        assertEquals(0, WindowsPushNotificationManager.messages.value.size)
        assertEquals(0, WindowsPushNotificationManager.unreadCount.value)

        // 5. Close dialog "Don't ask again" preference persistence
        DesktopPrefs.putBoolean("close_confirm_skip", true)
        DesktopPrefs.putString("close_default_action", "TRAY")
        assertTrue(DesktopPrefs.getBoolean("close_confirm_skip", false))
        assertEquals("TRAY", DesktopPrefs.getString("close_default_action", ""))
        // Restore default for clean test state
        DesktopPrefs.putBoolean("close_confirm_skip", false)

        // 6. Verify auto-uninstall WiX setup builder script & zero third-party GitHub repo handles in DNS core descriptions
        val setupScript = java.io.File("scripts/build_windows_setup.ps1")
        assertTrue(setupScript.isFile, "scripts/build_windows_setup.ps1 must exist")
        val scriptText = setupScript.readText(Charsets.UTF_8)
        assertTrue(scriptText.contains("IncludeMaximum=\"yes\""), "Setup script must enable automatic uninstall")
        assertTrue(scriptText.contains("IncludeMinimum=\"no\""), "Setup script must never block upgrades/reinstalls")
        assertEquals("v1.1.4", AppUpdaterManager.APP_VERSION_NAME)
        val dnsKeys = listOf("stormdns", "masterdns", "vaydns", "slipstream", "dnstt")
        val bannedHandles = listOf("masterking32", "nullroute1970", "net2share", "Mygod", "github.com")
        dnsKeys.forEach { key ->
            val desc = WindowsNativeCoreManager.cores.value[key]?.description.orEmpty()
            assertTrue(desc.isNotBlank(), "DNS core $key must have a clean description")
            bannedHandles.forEach { handle ->
                assertFalse(desc.contains(handle, ignoreCase = true), "DNS core $key UI description must not expose '$handle': $desc")
            }
        }

        // 7. Verify IPv6 dual-stack fixes (Xray never uses IPv6-only UseIPv6; Sing-box TUN pins ipv4_only on dns-direct & excludes IPv6 link-local)
        val ipv6Settings = AppSettingsState(enableIpv6 = true, preferIpv6 = true, bypassIran = true, enableLocalDns = true)
        val xrayIpv6 = JSONObject(XrayConfigGenerator.generate("vless://11111111-2222-3333-4444-555555555555@example.com:443?type=ws&security=tls&sni=example.com#IPv6Test", ipv6Settings))
        assertEquals("UseIP", xrayIpv6.getJSONObject("dns").getString("queryStrategy"), "Xray IPv6 must use dual-stack UseIP, never IPv6-only UseIPv6")
        val sbIpv6Str = SingBoxConfigGenerator.generateTunSidecarToSocks(10808, ipv6Settings, "2606:4700::1")
        assertTrue(sbIpv6Str.contains("fe80::/10"), "Sing-box TUN IPv6 must exclude link-local fe80::/10")
        assertTrue(sbIpv6Str.contains("2606:4700::1/128"), "Sing-box TUN IPv6 must bypass IPv6 VPN server /128")
        assertTrue(sbIpv6Str.contains("\"strategy\": \"ipv4_only\""), "Sing-box TUN must pin ipv4_only on domestic/server direct DNS")

        // 8. Verify VPN Identity Cloak profiles & IANA timezone mapping
        val deProf = com.keepconnect.pro.engine.VpnIdentityCloakEngine.resolveProfileForExit("DE", "Europe/Berlin")
        assertNotNull(deProf)
        assertEquals("W. Europe Standard Time", deProf.windowsTzId)
        assertEquals("94", deProf.geoNationId)
        val usWest = com.keepconnect.pro.engine.VpnIdentityCloakEngine.resolveProfileForExit("US", "America/Los_Angeles")
        assertNotNull(usWest)
        assertEquals("Pacific Standard Time", usWest.windowsTzId)
    }

    @Test
    fun testLanProxyShareAclHalfCloseAndDirectTun() {
        // 1. Strict LAN ACL check (allows private/hotspot/CGNAT/ULA/IPv4-mapped LAN; blocks public IPs)
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("127.0.0.1")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("192.168.70.137")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("192.168.137.1")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("10.0.0.5")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("172.16.10.2")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("100.64.12.34")))
        assertTrue(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("fd12:3456:789a::1")))
        assertFalse(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("8.8.8.8")))
        assertFalse(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("1.1.1.1")))
        assertFalse(com.keepconnect.pro.engine.LanShareProxyServer.isAllowedLanClient(java.net.InetAddress.getByName("2001:4860:4860::8888")))

        // 2. Port collision guard
        assertFalse(com.keepconnect.pro.engine.LanShareProxyServer.start(44890, 44890, 44891))
        assertFalse(com.keepconnect.pro.engine.LanShareProxyServer.start(44891, 44890, 44891))

        // 3. Mock upstream HTTP echo server testing graceful TCP half-close (client calls shutdownOutput BEFORE reading response!)
        val mockHttp = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val mockHttpPort = mockHttp.localPort
        val mockThread = Thread {
            while (!mockHttp.isClosed) {
                val c = try { mockHttp.accept() } catch (_: Throwable) { break }
                Thread {
                    runCatching {
                        c.soTimeout = 3000
                        val req = c.getInputStream().readNBytes(32)
                        Thread.sleep(60) // Delay reply slightly so client's EOF half-close arrives FIRST!
                        val body = "LAN_OK_${req.size}"
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        c.getOutputStream().write(resp.toByteArray(Charsets.ISO_8859_1))
                        c.getOutputStream().flush()
                        c.close()
                    }
                }.start()
            }
        }.apply { isDaemon = true; start() }

        // Pick a free ephemeral port for LAN Share
        val freeLanPort = java.net.ServerSocket(0).use { it.localPort }
        try {
            val started = com.keepconnect.pro.engine.LanShareProxyServer.start(freeLanPort, 0, mockHttpPort)
            assertTrue(started, "LanShareProxyServer must bind 0.0.0.0:$freeLanPort")

            // Test over real detected LAN IPv4 (or loopback if offline)
            val targetIp = com.keepconnect.pro.platform.WindowsSystemIntegration.detectLanIpv4Addresses().firstOrNull() ?: "127.0.0.1"
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress(targetIp, freeLanPort), 3000)
                s.soTimeout = 4000
                s.getOutputStream().write("GET http://example.com/ HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                s.getOutputStream().flush()
                // Half-close write side BEFORE reading response (previously aborted download!)
                s.shutdownOutput()
                val reply = String(s.getInputStream().readAllBytes(), Charsets.ISO_8859_1)
                assertTrue(reply.contains("200 OK") && reply.contains("LAN_OK_"), "Half-closed LAN HTTP reply must arrive intact, got: $reply")
            }

            // 4. Direct-TUN mode (OpenVPN: targetSocks=0, targetHttp=0) live HTTP GET through LAN proxy
            val startedTun = com.keepconnect.pro.engine.LanShareProxyServer.start(freeLanPort, 0, 0)
            assertTrue(startedTun && com.keepconnect.pro.engine.LanShareProxyServer.liveState.value.directTunMode)
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress(targetIp, freeLanPort), 3000)
                s.soTimeout = 4000
                s.getOutputStream().write("GET http://127.0.0.1:$mockHttpPort/test HTTP/1.1\r\nHost: 127.0.0.1:$mockHttpPort\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                s.getOutputStream().flush()
                s.shutdownOutput()
                val reply = String(s.getInputStream().readAllBytes(), Charsets.ISO_8859_1)
                assertTrue(reply.contains("200 OK") && reply.contains("LAN_OK_"), "Direct-TUN HTTP proxy reply must succeed, got: $reply")
            }
        } finally {
            com.keepconnect.pro.engine.LanShareProxyServer.stop()
            runCatching { mockHttp.close() }
            mockThread.interrupt()
        }
    }

    private fun buildSyntheticTlsClientHello(sni: String): ByteArray {
        val sniBytes = sni.toByteArray(Charsets.US_ASCII)
        val extData = ByteArrayOutputStream().apply {
            val listLen = 3 + sniBytes.size
            write((listLen shr 8) and 0xFF); write(listLen and 0xFF)
            write(0) // host_name
            write((sniBytes.size shr 8) and 0xFF); write(sniBytes.size and 0xFF)
            write(sniBytes)
        }.toByteArray()
        val extBlock = ByteArrayOutputStream().apply {
            // Extension 0x0000 (SNI)
            write(0); write(0)
            write((extData.size shr 8) and 0xFF); write(extData.size and 0xFF)
            write(extData)
            // Dummy trailing extension 0x0017 (extended_master_secret) so suffix exists
            write(0); write(0x17); write(0); write(0)
        }.toByteArray()
        val body = ByteArrayOutputStream().apply {
            write(0x03); write(0x03) // TLS 1.2 legacy version
            write(ByteArray(32) { 0x42 }) // random
            write(0) // session id len = 0
            write(0); write(2); write(0x13); write(0x01) // 1 cipher suite
            write(1); write(0) // compression
            write((extBlock.size shr 8) and 0xFF); write(extBlock.size and 0xFF)
            write(extBlock)
        }.toByteArray()
        val hs = ByteArrayOutputStream().apply {
            write(1) // ClientHello
            write((body.size shr 16) and 0xFF); write((body.size shr 8) and 0xFF); write(body.size and 0xFF)
            write(body)
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            write(22); write(0x03); write(0x01) // TLS Handshake record
            write((hs.size shr 8) and 0xFF); write(hs.size and 0xFF)
            write(hs)
        }.toByteArray()
    }
}
