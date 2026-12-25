package com.keepconnect.pro.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.FileWriter
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

enum class LogLevel {
    INFO, CORE, SUCCESS, WARN, ERROR
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
) {
    fun formattedLine(): String = "[$timestamp] [$tag] $message"
}

object AppLogger {
    private const val MAX_ENTRIES = 650
    private val seq = AtomicLong(1L)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val lock = Any()

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun info(tag: String, message: String) = append(LogLevel.INFO, tag, message)
    fun core(tag: String, message: String) = append(LogLevel.CORE, tag, message)
    fun success(tag: String, message: String) = append(LogLevel.SUCCESS, tag, message)
    fun warn(tag: String, message: String) = append(LogLevel.WARN, tag, message)
    fun error(tag: String, message: String) = append(LogLevel.ERROR, tag, message)

    fun log(message: String) {
        val trimmed = message.trim()
        if (trimmed.isEmpty()) return
        val level = when {
            trimmed.contains("ERROR", ignoreCase = true) || trimmed.contains("failed", ignoreCase = true) -> LogLevel.ERROR
            trimmed.contains("WARN", ignoreCase = true) -> LogLevel.WARN
            trimmed.contains("CONNECTED", ignoreCase = true) || trimmed.contains("SUCCESS", ignoreCase = true) -> LogLevel.SUCCESS
            trimmed.startsWith("Xray", ignoreCase = true) || trimmed.startsWith("Sing-box", ignoreCase = true) -> LogLevel.CORE
            else -> LogLevel.INFO
        }
        append(level, "KpC", trimmed)
    }

    fun append(level: LogLevel, tag: String, message: String) {
        val clean = message.trim()
        if (clean.isEmpty()) return
        val entry = LogEntry(
            id = seq.getAndIncrement(),
            timestamp = LocalTime.now().format(timeFmt),
            level = level,
            tag = tag,
            message = clean
        )
        synchronized(lock) {
            val current = _entries.value
            val updated = if (current.size >= MAX_ENTRIES) {
                current.drop(current.size - MAX_ENTRIES + 1) + entry
            } else {
                current + entry
            }
            _entries.value = updated
            runCatching {
                val f = AppPaths.keepLogFile
                if (f.exists() && f.length() > 2 * 1024 * 1024L) {
                    f.writeText("")
                }
                FileWriter(f, true).use { fw ->
                    fw.write("${entry.formattedLine()}\n")
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            _entries.value = emptyList()
            runCatching { AppPaths.keepLogFile.writeText("") }
        }
    }

    fun exportAllText(): String = _entries.value.joinToString("\n") { it.formattedLine() }
}
