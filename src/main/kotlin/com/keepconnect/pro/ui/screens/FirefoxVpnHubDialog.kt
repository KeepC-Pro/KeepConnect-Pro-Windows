package com.keepconnect.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.keepconnect.pro.engine.FirefoxVpnEngine
import com.keepconnect.pro.engine.FxServerNode
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.model.ServerNode
import com.keepconnect.pro.parser.ParsedConfig
import com.keepconnect.pro.scanner.CleanIpScanner
import com.keepconnect.pro.storage.AppRepository
import com.keepconnect.pro.ui.components.CountryFlagIcon
import com.keepconnect.pro.ui.components.DesktopToastManager
import com.keepconnect.pro.ui.components.FirefoxBrandIcon
import com.keepconnect.pro.ui.components.Sculpted3DCard
import com.keepconnect.pro.ui.components.SculptedButton
import com.keepconnect.pro.ui.components.SculptedChip
import com.keepconnect.pro.ui.components.SculptedWell
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import com.keepconnect.pro.ui.theme.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.awt.Desktop
import java.net.URI

@Composable
fun FirefoxVpnHubDialog(onDismiss: () -> Unit) {
    val p = LocalKeepPalette.current
    val scope = rememberCoroutineScope()
    val fxState by FirefoxVpnEngine.state.collectAsState()
    val fxOrange = Color(0xFFFF7139)

    val activeAccount = fxState.accounts.firstOrNull { it.id == fxState.activeAccountId } ?: fxState.accounts.firstOrNull()
    var activeTab by remember { mutableIntStateOf(if (activeAccount == null) 1 else 0) }
    var search by remember { mutableStateOf("") }
    var isSyncingServers by remember { mutableStateOf(false) }
    var isPingingAll by remember { mutableStateOf(false) }
    var isScanningFastly by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    val pingMap = remember { mutableStateMapOf<String, Int>() }

    // Auth States
    var oauthSession by remember { mutableStateOf<FirefoxVpnEngine.PkceOAuthSession?>(null) }
    var oauthRedirectInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var passInput by remember { mutableStateOf("") }
    var pending2FaSession by remember { mutableStateOf("") }
    var code2Fa by remember { mutableStateOf("") }
    var refreshTokenInput by remember { mutableStateOf("") }
    var isAuthBusy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isSyncingServers = true
        FirefoxVpnEngine.fetchServerList(forceRefresh = false)
        isSyncingServers = false
    }

    fun toServerNode(fx: FxServerNode): ServerNode = ServerNode(
        name = "FirefoxVPN • ${fx.displayTitle}",
        address = fx.host,
        port = fx.port,
        protocol = "FIREFOXVPN",
        rawConfig = FirefoxVpnEngine.buildUriForServer(fx, fxState.settings),
        groupName = "Firefox VPN",
        countryCode = if (fx.isRecommended) "US" else fx.countryCode,
        pingMs = pingMap[fx.host] ?: fx.pingMs
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize(0.9f)
                .clip(RoundedCornerShape(18.dp))
                .background(p.sidebarBg)
                .border(1.2.dp, fxOrange.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                .padding(18.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Header
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                        FirefoxBrandIcon(size = 38.dp)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Firefox Free VPN (Mozilla IP Protection • Fastly Edge)", color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black)
                                Text(
                                    text = fxState.settings.transport.uppercase(),
                                    color = fxOrange,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = statusMsg.ifBlank {
                                    if (activeAccount != null) "${activeAccount.email} • 50GB/mo Free Mozilla IP Protection"
                                    else tr("برای اتصال ابتدا در تب «حساب موزیلا» وارد شوید (۵۰ گیگابایت رایگان ماهانه)", "Sign in under Mozilla Account tab (50 GB/mo free Mozilla IP Protection)")
                                },
                                color = if (statusMsg.isNotBlank()) p.accentCyan else p.textMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = p.textPrimary)
                    }
                }

                // 3-Tab Switcher
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(0, Icons.Rounded.Public, tr("سرورهای Fastly (${fxState.servers.size})", "Fastly Servers (${fxState.servers.size})")),
                        Triple(1, Icons.Rounded.AccountCircle, tr("حساب موزیلا (${fxState.accounts.size})", "Mozilla Account (${fxState.accounts.size})")),
                        Triple(2, Icons.Rounded.Tune, tr("هسته H2/H1 و Anti-DPI", "Core H2/H1 & Anti-DPI"))
                    ).forEach { (id, ic, lbl) ->
                        val sel = activeTab == id
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) fxOrange.copy(alpha = 0.22f) else p.wellBg)
                                .border(1.dp, if (sel) fxOrange else p.cardBorder.copy(0.45f), RoundedCornerShape(10.dp))
                                .clickable { activeTab = id }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(ic, contentDescription = null, tint = if (sel) fxOrange else p.textMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(lbl, color = if (sel) p.textPrimary else p.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        // ==================== TAB 0: SERVERS ====================
                        0 -> Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = search,
                                    onValueChange = { search = it },
                                    placeholder = { Text(tr("جستجوی کشور یا شهر...", "Search country or city..."), fontSize = 11.5.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                SculptedButton(
                                    text = tr("بروزرسانی لیست", "Sync Mozilla List"),
                                    icon = Icons.Rounded.Refresh,
                                    height = 38.dp,
                                    loading = isSyncingServers,
                                    onClick = {
                                        isSyncingServers = true
                                        scope.launch {
                                            val list = FirefoxVpnEngine.fetchServerList(forceRefresh = true)
                                            isSyncingServers = false
                                            statusMsg = "Synced ${list.size} Fastly servers from Mozilla Remote Settings"
                                        }
                                    }
                                )
                                SculptedButton(
                                    text = tr("پینگ سریع همه", "Fast Ping All"),
                                    icon = Icons.Rounded.Speed,
                                    height = 38.dp,
                                    loading = isPingingAll,
                                    colorStart = p.emerald,
                                    colorEnd = p.accentCyan,
                                    onClick = {
                                        isPingingAll = true
                                        scope.launch {
                                            val sem = Semaphore(16)
                                            coroutineScope {
                                                fxState.servers.map { srv ->
                                                    async(Dispatchers.IO) {
                                                        sem.withPermit {
                                                            val ms = FirefoxVpnEngine.measureEdgePing(
                                                                ParsedConfig(protocol = "firefoxvpn", server = srv.host, port = srv.port, host = fxState.settings.pinnedEdgeIp),
                                                                2200
                                                            ).toInt()
                                                            pingMap[srv.host] = if (ms > 0) ms else -2
                                                        }
                                                    }
                                                }.awaitAll()
                                            }
                                            isPingingAll = false
                                            val okCount = pingMap.values.count { it > 0 }
                                            statusMsg = "Fastly TLS/ALPN ping done: $okCount/${fxState.servers.size} reachable"
                                        }
                                    }
                                )
                            }

                            val filtered = remember(fxState.servers, search, pingMap.size) {
                                val q = search.trim().lowercase()
                                fxState.servers.filter {
                                    q.isEmpty() || it.countryName.lowercase().contains(q) || it.cityName.lowercase().contains(q) || it.host.contains(q)
                                }.sortedWith(
                                    compareByDescending<FxServerNode> { it.isRecommended }
                                        .thenBy { val pm = pingMap[it.host] ?: -1; if (pm > 0) pm else Int.MAX_VALUE }
                                )
                            }

                            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(filtered, key = { "${it.host}:${it.port}" }) { fx ->
                                    val pm = pingMap[fx.host] ?: fx.pingMs
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(p.wellBg)
                                            .border(0.8.dp, p.cardBorder.copy(0.45f), RoundedCornerShape(11.dp))
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CountryFlagIcon(
                                            countryCode = if (fx.isRecommended || fx.countryCode.equals("REC", true)) "" else fx.countryCode,
                                            width = 25.dp,
                                            height = 18.dp,
                                            cornerRadius = 4.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fx.displayTitle, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            Text("${fx.host}:${fx.port}", color = p.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Text(
                                            text = if (pm > 0) "$pm ms" else if (pm == -2) "Timeout" else "--",
                                            color = if (pm in 1..220) p.emerald else if (pm > 220) p.accentGold else p.textMuted,
                                            fontSize = 11.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(64.dp)
                                        )
                                        SculptedButton(
                                            text = tr("افزودن", "Save"),
                                            icon = Icons.Rounded.Add,
                                            height = 30.dp,
                                            colorStart = p.accentAmethyst,
                                            colorEnd = Color(0xFF4F46E5),
                                            onClick = {
                                                AppRepository.addOrUpdateServer(toServerNode(fx))
                                                DesktopToastManager.show("Added FirefoxVPN • ${fx.displayTitle} to Servers")
                                            }
                                        )
                                        SculptedButton(
                                            text = tr("اتصال", "Connect"),
                                            icon = Icons.Rounded.PlayArrow,
                                            height = 30.dp,
                                            colorStart = fxOrange,
                                            colorEnd = Color(0xFFEA580C),
                                            onClick = {
                                                val node = toServerNode(fx)
                                                AppRepository.addOrUpdateServer(node)
                                                TunnelOrchestrator.connect(node)
                                                onDismiss()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // ==================== TAB 1: MOZILLA ACCOUNT ====================
                        1 -> Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Column(modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // Browser PKCE OAuth (Recommended!)
                                Sculpted3DCard(accent = fxOrange) {
                                    Text(tr("۱. ورود با مرورگر (OAuth PKCE — پیشنهادی)", "1. Browser OAuth PKCE Sign-In (Recommended)"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        tr("روی دکمه زیر بزنید تا صفحه رسمی Mozilla باز شود؛ پس از لاگین، آدرس صفحه‌ی نهایی (یا کد code=...) را در کادر زیر کپی کنید.",
                                            "Click below to open official Mozilla sign-in in your browser, then paste the final redirect URL (or code=...) below."),
                                        color = p.textMuted, fontSize = 11.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    SculptedButton(
                                        text = tr("باز کردن صفحه ورود Mozilla در مرورگر", "Open Mozilla Login in Browser"),
                                        icon = Icons.Rounded.OpenInBrowser,
                                        height = 36.dp,
                                        colorStart = fxOrange,
                                        colorEnd = Color(0xFFEA580C),
                                        onClick = {
                                            val sess = FirefoxVpnEngine.createBrowserOAuthSession()
                                            oauthSession = sess
                                            runCatching { Desktop.getDesktop().browse(URI(sess.authUrl)) }
                                            statusMsg = "Browser opened — paste redirect URL or code below"
                                        }
                                    )
                                    if (oauthSession != null) {
                                        Spacer(Modifier.height(8.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(
                                                value = oauthRedirectInput,
                                                onValueChange = { oauthRedirectInput = it },
                                                label = { Text("Redirect URL or ?code=...", fontSize = 10.5.sp) },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SculptedButton(
                                                text = tr("تایید ورود", "Complete Sign-In"),
                                                height = 38.dp,
                                                loading = isAuthBusy,
                                                colorStart = p.emerald,
                                                colorEnd = p.accentCyan,
                                                onClick = {
                                                    val sess = oauthSession ?: return@SculptedButton
                                                    isAuthBusy = true
                                                    scope.launch {
                                                        val (ok, msg) = FirefoxVpnEngine.exchangeOAuthCode(oauthRedirectInput, sess.codeVerifier)
                                                        isAuthBusy = false
                                                        statusMsg = msg
                                                        DesktopToastManager.show(msg, error = !ok)
                                                        if (ok) { oauthRedirectInput = ""; activeTab = 0 }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                // Direct Email/Pass + 2FA
                                Sculpted3DCard(accent = p.accentCyan) {
                                    Text(tr("۲. ورود مستقیم با ایمیل و رمز عبور + 2FA", "2. Direct Email/Password + 2FA Login"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(value = emailInput, onValueChange = { emailInput = it }, label = { Text("Mozilla Email", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                        OutlinedTextField(value = passInput, onValueChange = { passInput = it }, label = { Text("Password", fontSize = 10.5.sp) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.weight(1f))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    if (pending2FaSession.isNotBlank()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(value = code2Fa, onValueChange = { code2Fa = it }, label = { Text("Email 2FA Code", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                            SculptedButton(
                                                text = tr("تایید کد", "Verify 2FA"),
                                                height = 38.dp,
                                                loading = isAuthBusy,
                                                onClick = {
                                                    isAuthBusy = true
                                                    scope.launch {
                                                        val res = FirefoxVpnEngine.verifyEmail2FaAndComplete(pending2FaSession, code2Fa, emailInput)
                                                        isAuthBusy = false
                                                        statusMsg = res.message
                                                        DesktopToastManager.show(res.message, error = !res.success)
                                                        if (res.success) { pending2FaSession = ""; code2Fa = ""; activeTab = 0 }
                                                    }
                                                }
                                            )
                                        }
                                    } else {
                                        SculptedButton(
                                            text = tr("ورود مستقیم", "Sign In"),
                                            height = 36.dp,
                                            loading = isAuthBusy,
                                            onClick = {
                                                isAuthBusy = true
                                                scope.launch {
                                                    val res = FirefoxVpnEngine.loginWithEmailPassword(emailInput, passInput)
                                                    isAuthBusy = false
                                                    statusMsg = res.message
                                                    if (res.needs2Fa || res.needsEmailLink) pending2FaSession = res.sessionToken
                                                    DesktopToastManager.show(res.message, error = !res.success)
                                                    if (res.success && !res.needs2Fa && !res.needsEmailLink) activeTab = 0
                                                }
                                            }
                                        )
                                    }
                                }

                                // Refresh Token Import
                                Sculpted3DCard(accent = p.accentAmethyst) {
                                    Text(tr("۳. ورود با Refresh Token", "3. Import Mozilla Refresh Token"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(value = refreshTokenInput, onValueChange = { refreshTokenInput = it }, label = { Text("Mozilla Refresh Token", fontSize = 10.5.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                        SculptedButton(
                                            text = tr("وارد کردن", "Import"),
                                            height = 38.dp,
                                            loading = isAuthBusy,
                                            onClick = {
                                                isAuthBusy = true
                                                scope.launch {
                                                    val (ok, msg) = FirefoxVpnEngine.importRefreshToken(refreshTokenInput)
                                                    isAuthBusy = false
                                                    statusMsg = msg
                                                    DesktopToastManager.show(msg, error = !ok)
                                                    if (ok) { refreshTokenInput = ""; activeTab = 0 }
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            // Saved Accounts List
                            Sculpted3DCard(accent = p.emerald, modifier = Modifier.weight(0.85f).fillMaxHeight()) {
                                Text(tr("اکانت‌های ذخیره‌شده (رمزنگاری AES-256)", "Saved Mozilla Accounts (AES-256 Vault)"), color = p.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
                                Spacer(Modifier.height(8.dp))
                                if (fxState.accounts.isEmpty()) {
                                    Text(tr("هنوز هیچ اکانت موزیلایی ثبت نشده است.", "No Mozilla accounts signed in yet."), color = p.textMuted, fontSize = 11.5.sp)
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        fxState.accounts.forEach { acc ->
                                            val sel = acc.id == fxState.activeAccountId
                                            val remGb = acc.effectiveRemainingBytes / (1024.0 * 1024.0 * 1024.0)
                                            SculptedWell(padding = PaddingValues(10.dp)) {
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Column(modifier = Modifier.weight(1f).clickable { FirefoxVpnEngine.setActiveAccount(acc.id) }) {
                                                        Text((if (sel) "✓ " else "") + acc.email, color = if (sel) p.emerald else p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                                        Text("Quota remaining: ${"%.1f".format(remGb.coerceAtLeast(0.0))} GB • ${acc.authMethod}", color = p.textMuted, fontSize = 10.5.sp)
                                                    }
                                                    IconButton(onClick = { FirefoxVpnEngine.removeAccount(acc.id) }) {
                                                        Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = p.danger, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ==================== TAB 2: CORE & ANTI-DPI ====================
                        2 -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Sculpted3DCard(accent = fxOrange) {
                                Text(tr("پروتکل انتقال Fastly و ضد-DPI", "Fastly Transport & Anti-DPI Controls"), color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SculptedChip(label = "HTTP/2 Multiplex (Fast)", selected = fxState.settings.transport == "h2", onClick = { FirefoxVpnEngine.updateSettings { it.copy(transport = "h2") } })
                                    SculptedChip(label = "HTTP/1.1 CONNECT", selected = fxState.settings.transport == "h1", onClick = { FirefoxVpnEngine.updateSettings { it.copy(transport = "h1") } })
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(tr("تکه‌تکه کردن TLS ClientHello:", "TLS ClientHello Fragmentation:"), color = p.textMuted, fontSize = 11.5.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("off" to "Off", "first-byte" to "First-Byte Split", "sni" to "SNI Chunk Split").forEach { (k, lbl) ->
                                        SculptedChip(label = lbl, selected = fxState.settings.tlsFragmentMode == k, onClick = { FirefoxVpnEngine.updateSettings { it.copy(tlsFragmentMode = k) } })
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = fxState.settings.pinnedEdgeIp,
                                        onValueChange = { v -> FirefoxVpnEngine.updateSettings { it.copy(pinnedEdgeIp = v) } },
                                        label = { Text(tr("آی‌پی تمیز Fastly (اختیاری • خالی = خودکار)", "Pinned Clean Fastly IP (optional)"), fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    SculptedButton(
                                        text = tr("اسکن آی‌پی تمیز Fastly", "Scan Clean Fastly IP"),
                                        icon = Icons.Rounded.Radar,
                                        height = 38.dp,
                                        loading = isScanningFastly,
                                        colorStart = p.emerald,
                                        colorEnd = p.accentCyan,
                                        onClick = {
                                            isScanningFastly = true
                                            scope.launch {
                                                val hits = CleanIpScanner.scanCleanIps("Fastly", port = 443, candidateCount = 32) { _, _, _ -> }
                                                isScanningFastly = false
                                                val best = hits.firstOrNull()
                                                if (best != null) {
                                                    FirefoxVpnEngine.updateSettings { it.copy(pinnedEdgeIp = best.ip) }
                                                    statusMsg = "Pinned fastest Fastly IP: ${best.ip} (${best.avgRttMs}ms)"
                                                } else {
                                                    statusMsg = "No Fastly clean IPs responded"
                                                }
                                                DesktopToastManager.show(statusMsg, error = best == null)
                                            }
                                        }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("استفاده از VPN فعال برای تماس با API موزیلا (رفع خطای 451)", "Use Active VPN for Mozilla API (Bypasses HTTP 451)"), color = p.textPrimary, fontSize = 12.sp)
                                    Switch(checked = fxState.settings.useActiveVpnForApi, onCheckedChange = { v -> FirefoxVpnEngine.updateSettings { it.copy(useActiveVpnForApi = v) } })
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("تعویض خودکار اکانت هنگام اتمام سهمیه ۵۰ گیگ", "Auto-Rotate Accounts on 50GB Quota Exhaustion"), color = p.textPrimary, fontSize = 12.sp)
                                    Switch(checked = fxState.settings.autoRotateAccounts, onCheckedChange = { v -> FirefoxVpnEngine.updateSettings { it.copy(autoRotateAccounts = v) } })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
