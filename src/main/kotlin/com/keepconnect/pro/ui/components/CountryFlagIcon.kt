package com.keepconnect.pro.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.keepconnect.pro.engine.TunnelOrchestrator
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.ui.theme.LocalKeepPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * Online Country Flag Loader & Disk/Memory Cache:
 * Fetches crisp PNG country flags online (flagcdn.com + flagsapi.com fallback),
 * caches them on disk in `%LOCALAPPDATA%/KeepConnectPro/assets/flags/{cc}.png`
 * and in memory so they render instantly with zero flicker on Windows Skia.
 */
object OnlineFlagCache {
    private val memoryCache = ConcurrentHashMap<String, ImageBitmap>()
    private val failedUntilMs = ConcurrentHashMap<String, Long>()
    private val flagsDir: File by lazy { File(AppPaths.assetsDir, "flags").apply { mkdirs() } }

    private val directClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun normalizeCode(raw: String): String {
        val clean = raw.trim().uppercase()
        if (clean.length != 2 || !clean[0].isLetter() || !clean[1].isLetter()) return ""
        return when (clean) {
            "UK" -> "gb"
            "EU" -> "eu"
            "AM" -> "us"
            "AS" -> "sg"
            "XX", "ZZ" -> ""
            else -> clean.lowercase()
        }
    }

    fun getMemoryCached(rawCode: String): ImageBitmap? {
        val code = normalizeCode(rawCode)
        if (code.isBlank()) return null
        return memoryCache[code]
    }

    /**
     * Loads flag bytes from local disk cache or fetches online (using active VPN proxy if connected,
     * with automatic direct fallback).
     */
    suspend fun loadOrFetchFlagBytes(rawCode: String): ByteArray? = withContext(Dispatchers.IO) {
        val code = normalizeCode(rawCode)
        if (code.isBlank()) return@withContext null

        val cachedFile = File(flagsDir, "$code.png")
        if (cachedFile.isFile && cachedFile.length() > 60L) {
            return@withContext runCatching { cachedFile.readBytes() }.getOrNull()
        }

        val retryAfter = failedUntilMs[code] ?: 0L
        if (System.currentTimeMillis() < retryAfter) return@withContext null

        val urls = listOf(
            "https://flagcdn.com/w80/$code.png",
            "https://flagcdn.com/w40/$code.png",
            "https://flagsapi.com/${code.uppercase()}/flat/64.png"
        )

        val clients = buildList {
            if (TunnelOrchestrator.isConnected) {
                val port = TunnelOrchestrator.liveState.value.localSocksPort
                if (port in 1024..65535) {
                    add(
                        directClient.newBuilder()
                            .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
                            .build()
                    )
                }
            }
            add(directClient)
        }

        for (client in clients) {
            for (url in urls) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "KeepConnectPro/1.1.4")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = resp.body?.bytes()
                            if (bytes != null && bytes.size > 60) {
                                // Validate decodable PNG/image before caching
                                val img = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
                                if (img != null && img.width > 8 && img.height > 6) {
                                    runCatching { cachedFile.writeBytes(bytes) }
                                    failedUntilMs.remove(code)
                                    return@withContext bytes
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }

        // Back off for 60s before retrying failed network fetch
        failedUntilMs[code] = System.currentTimeMillis() + 60_000L
        null
    }

    suspend fun loadBitmap(rawCode: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val code = normalizeCode(rawCode)
        if (code.isBlank()) return@withContext null
        memoryCache[code]?.let { return@withContext it }

        val bytes = loadOrFetchFlagBytes(code) ?: return@withContext null
        val bmp = runCatching {
            ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
        }.getOrNull() ?: return@withContext null

        memoryCache[code] = bmp
        bmp
    }
}

/**
 * Renders a crisp, real online country flag image (4:3 aspect ratio with rounded bevel frame).
 * Automatically falls back to a clean country-code pill while loading or offline, or a globe icon
 * when no ISO country code is specified.
 */
@Composable
fun CountryFlagIcon(
    countryCode: String,
    width: Dp = 24.dp,
    height: Dp = 17.dp,
    cornerRadius: Dp = 4.dp,
    modifier: Modifier = Modifier
) {
    val p = LocalKeepPalette.current
    val normalized = remember(countryCode) { OnlineFlagCache.normalizeCode(countryCode) }
    var bitmap by remember(normalized) { mutableStateOf(OnlineFlagCache.getMemoryCached(normalized)) }

    LaunchedEffect(normalized) {
        if (normalized.isNotBlank() && bitmap == null) {
            bitmap = OnlineFlagCache.loadBitmap(normalized)
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(if (bitmap != null) Color.Transparent else p.accentCyan.copy(alpha = 0.14f))
            .border(
                width = 0.75.dp,
                color = if (bitmap != null) Color.White.copy(alpha = 0.28f) else p.cardBorder.copy(alpha = 0.6f),
                shape = shape
            )
    ) {
        val bmp = bitmap
        when {
            bmp != null -> {
                Image(
                    bitmap = bmp,
                    contentDescription = normalized.uppercase(),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            normalized.isNotBlank() -> {
                Text(
                    text = normalized.uppercase(),
                    color = p.accentCyan,
                    fontSize = (height.value * 0.50f).coerceIn(7.5f, 11f).sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = "Global",
                    tint = p.accentCyan,
                    modifier = Modifier.size((height.value * 0.78f).dp)
                )
            }
        }
    }
}
