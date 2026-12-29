package com.keepconnect.pro.engine

import com.keepconnect.pro.model.AppLanguage
import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.scanner.DnsCleanResolver
import com.keepconnect.pro.storage.AppRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PushNotificationMessage(
    val id: String,
    val title: String,
    val body: String,
    val actionUrl: String = "",
    val sentAt: String = "",
    val isRead: Boolean = false
)

/**
 * Windows Push Notification Manager powered by the user's Cloudflare Worker (`/v1/push`).
 * Fetches announcements through Active SOCKS5 -> Direct -> Cloudflare Clean-IP TLS Fragment,
 * persists seen IDs & message history, and triggers native Windows System Tray notifications.
 */
object WindowsPushNotificationManager {
    private const val PREF_SEEN_IDS = "kpc_win_push_seen_ids"
    private const val PREF_DISMISSED_IDS = "kpc_win_push_dismissed_ids"
    private const val PREF_HISTORY = "kpc_win_push_history"
    private const val PREF_BASELINE_SYNCED = "kpc_win_push_baseline_synced"
    private const val POLL_INTERVAL_MS = 15L * 60L * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _messages = MutableStateFlow<List<PushNotificationMessage>>(loadSavedHistory())
    val messages: StateFlow<List<PushNotificationMessage>> = _messages.asStateFlow()

    private val _unreadCount = MutableStateFlow(_messages.value.count { !it.isRead })
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    @Volatile
    private var pollJob: Job? = null

    @Volatile
    private var onNewMessageCallback: ((PushNotificationMessage) -> Unit)? = null

    fun setOnNewMessageListener(listener: (PushNotificationMessage) -> Unit) {
        onNewMessageCallback = listener
    }

    fun startBackgroundPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            delay(2500L)
            while (isActive) {
                val port = if (TunnelOrchestrator.isConnected) TunnelOrchestrator.liveState.value.localSocksPort else 0
                val isFaNow = AppRepository.settings.value.language == AppLanguage.FA
                runCatching { pollNow(activeSocksPort = port, isFa = isFaNow) }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stopBackgroundPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun markAllAsRead() {
        val updated = _messages.value.map { it.copy(isRead = true) }
        _messages.value = updated
        _unreadCount.value = 0
        saveHistory(updated)
    }

    /**
     * Permanently dismisses all currently visible notifications once the user has opened/checked the bell,
     * so reopening the bell never shows already-checked notifications again until a new message ID arrives.
     */
    fun dismissCheckedNotifications() {
        val current = _messages.value
        if (current.isEmpty()) {
            _unreadCount.value = 0
            return
        }
        val dismissed = loadDismissedIds().toMutableSet()
        val seen = loadSeenIds().toMutableSet()
        current.forEach { msg ->
            dismissed.add(msg.id)
            seen.add(msg.id)
        }
        saveDismissedIds(dismissed)
        saveSeenIds(seen)
        _messages.value = emptyList()
        _unreadCount.value = 0
        DesktopPrefs.putString(PREF_HISTORY, "[]")
    }

    fun clearHistory() {
        dismissCheckedNotifications()
    }

    suspend fun pollNow(
        activeSocksPort: Int = 0,
        isFa: Boolean = AppRepository.settings.value.language == AppLanguage.FA
    ): List<PushNotificationMessage> = withContext(Dispatchers.IO) {
        val mirrors = SubscriptionAndVipManager.getCloudflareWorkerMirrors()
        var rawJson: String? = null
        var usedMirror = ""

        for (base in mirrors) {
            val url = "${base.trimEnd('/')}/v1/push"
            val body = DnsCleanResolver.fetchUrlSmart(
                urlStr = url,
                activeSocksPort = activeSocksPort,
                timeoutMs = 8_000,
                extraHeaders = mapOf("Accept" to "application/json", "Cache-Control" to "no-cache")
            ) ?: DnsCleanResolver.fetchHttpsFragmentedDirect(
                urlStr = url,
                timeoutMs = 8_000,
                extraHeaders = mapOf("Accept" to "application/json", "Cache-Control" to "no-cache"),
                fallbackIps = SubscriptionAndVipManager.CLOUDFLARE_CLEAN_IPS
            )
            if (!body.isNullOrBlank() && (body.trim().startsWith("{") || body.trim().startsWith("["))) {
                rawJson = body.trim()
                usedMirror = base
                break
            }
        }

        if (rawJson.isNullOrBlank()) {
            return@withContext emptyList()
        }

        val parsed = parseMessagesFromJson(rawJson, isFa)
        if (parsed.isEmpty()) {
            if (!DesktopPrefs.getBoolean(PREF_BASELINE_SYNCED, false)) {
                DesktopPrefs.putBoolean(PREF_BASELINE_SYNCED, true)
            }
            return@withContext emptyList()
        }

        val isFirstInstallSync = !DesktopPrefs.getBoolean(PREF_BASELINE_SYNCED, false)
        val seen = loadSeenIds().toMutableSet()
        val dismissed = loadDismissedIds().toMutableSet()
        val currentList = _messages.value.filterNot { it.id in dismissed }.toMutableList()
        val newlyArrived = mutableListOf<PushNotificationMessage>()

        for (msg in parsed) {
            if (msg.id in dismissed) continue
            if (!seen.contains(msg.id)) {
                seen.add(msg.id)
                currentList.removeAll { it.id == msg.id }
                if (isFirstInstallSync) {
                    // On first install, silently mark baseline notifications as dismissed so bell starts clean
                    dismissed.add(msg.id)
                } else {
                    newlyArrived.add(msg)
                    currentList.add(0, msg.copy(isRead = false))
                }
            }
        }

        if (isFirstInstallSync) {
            DesktopPrefs.putBoolean(PREF_BASELINE_SYNCED, true)
        }

        val trimmedHistory = currentList.take(30)
        saveSeenIds(seen)
        saveDismissedIds(dismissed)
        saveHistory(trimmedHistory)
        _messages.value = trimmedHistory
        _unreadCount.value = trimmedHistory.count { !it.isRead }

        if (newlyArrived.isNotEmpty()) {
            AppLogger.info("Push", "Received ${newlyArrived.size} notification(s) from $usedMirror")
            newlyArrived.forEach { msg ->
                runCatching { onNewMessageCallback?.invoke(msg) }
            }
        }
        newlyArrived
    }

    fun parseMessagesFromJson(raw: String, isFa: Boolean = true): List<PushNotificationMessage> {
        val out = mutableListOf<PushNotificationMessage>()
        val fallbackTime = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

        fun parseObj(obj: JSONObject): PushNotificationMessage? {
            if (!obj.optBoolean("enabled", true)) return null
            val id = obj.optString("id", "").trim()
            val title = if (isFa) {
                obj.optString("title_fa", "").ifBlank { obj.optString("title", "") }
            } else {
                obj.optString("title", "").ifBlank { obj.optString("title_fa", "") }
            }.trim()
            val body = if (isFa) {
                obj.optString("body_fa", "").ifBlank { obj.optString("body", "") }
            } else {
                obj.optString("body", "").ifBlank { obj.optString("body_fa", "") }
            }.trim()
            if (id.isEmpty() || title.isEmpty() || body.isEmpty()) return null
            val actionUrl = obj.optString("action_url", "").trim().takeIf { it.startsWith("https://", true) }.orEmpty()
            val sentAt = obj.optString("sent_at", "").trim().ifBlank { fallbackTime }
            return PushNotificationMessage(
                id = id,
                title = title,
                body = body,
                actionUrl = actionUrl,
                sentAt = sentAt
            )
        }

        runCatching {
            val t = raw.trim()
            if (t.startsWith("[")) {
                val arr = JSONArray(t)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { parseObj(it)?.let(out::add) }
                }
            } else if (t.startsWith("{")) {
                val root = JSONObject(t)
                val arr = root.optJSONArray("messages")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { parseObj(it)?.let(out::add) }
                    }
                } else {
                    parseObj(root)?.let(out::add)
                }
            }
        }
        return out
    }

    private fun loadSeenIds(): Set<String> {
        val out = linkedSetOf<String>()
        runCatching {
            val arr = JSONArray(DesktopPrefs.getString(PREF_SEEN_IDS, "[]"))
            for (i in 0 until arr.length()) {
                arr.optString(i, "").takeIf { it.isNotBlank() }?.let(out::add)
            }
        }
        return out
    }

    private fun saveSeenIds(ids: Set<String>) {
        val arr = JSONArray()
        ids.toList().takeLast(60).forEach { arr.put(it) }
        DesktopPrefs.putString(PREF_SEEN_IDS, arr.toString())
    }

    private fun loadDismissedIds(): Set<String> {
        val out = linkedSetOf<String>()
        runCatching {
            val arr = JSONArray(DesktopPrefs.getString(PREF_DISMISSED_IDS, "[]"))
            for (i in 0 until arr.length()) {
                arr.optString(i, "").takeIf { it.isNotBlank() }?.let(out::add)
            }
        }
        return out
    }

    private fun saveDismissedIds(ids: Set<String>) {
        val arr = JSONArray()
        ids.toList().takeLast(100).forEach { arr.put(it) }
        DesktopPrefs.putString(PREF_DISMISSED_IDS, arr.toString())
    }

    private fun loadSavedHistory(): List<PushNotificationMessage> {
        val dismissed = loadDismissedIds()
        val out = mutableListOf<PushNotificationMessage>()
        runCatching {
            val arr = JSONArray(DesktopPrefs.getString(PREF_HISTORY, "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                val title = o.optString("title", "").trim()
                val body = o.optString("body", "").trim()
                if (id.isNotEmpty() && id !in dismissed && title.isNotEmpty()) {
                    out.add(
                        PushNotificationMessage(
                            id = id,
                            title = title,
                            body = body,
                            actionUrl = o.optString("actionUrl", ""),
                            sentAt = o.optString("sentAt", ""),
                            isRead = o.optBoolean("isRead", true)
                        )
                    )
                }
            }
        }
        return out
    }

    private fun saveHistory(list: List<PushNotificationMessage>) {
        val arr = JSONArray()
        list.take(30).forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("title", m.title)
                    put("body", m.body)
                    put("actionUrl", m.actionUrl)
                    put("sentAt", m.sentAt)
                    put("isRead", m.isRead)
                }
            )
        }
        DesktopPrefs.putString(PREF_HISTORY, arr.toString())
    }
}
