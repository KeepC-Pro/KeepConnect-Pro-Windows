package com.keepconnect.pro.platform

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.util.EnumMap
import javax.imageio.ImageIO

object GeoAndQrUtils {

    private val COUNTRY_NAMES = mapOf(
        "DE" to "Germany",
        "NL" to "Netherlands",
        "US" to "United States",
        "GB" to "United Kingdom",
        "FR" to "France",
        "FI" to "Finland",
        "SE" to "Sweden",
        "CH" to "Switzerland",
        "AT" to "Austria",
        "TR" to "Turkey",
        "SG" to "Singapore",
        "JP" to "Japan",
        "CA" to "Canada",
        "AE" to "UAE",
        "PL" to "Poland",
        "IT" to "Italy",
        "ES" to "Spain",
        "HK" to "Hong Kong",
        "KR" to "South Korea",
        "IN" to "India",
        "RU" to "Russia",
        "AU" to "Australia",
        "IR" to "Iran",
        "EU" to "Europe",
        "AM" to "Americas",
        "AS" to "Asia"
    )

    fun countryCodeToFlag(code: String): String {
        val c = code.trim().uppercase()
        if (c.length != 2 || !c[0].isLetter() || !c[1].isLetter()) return "🌐"
        val first = Character.toChars(0x1F1E6 + (c[0].code - 'A'.code))
        val second = Character.toChars(0x1F1E6 + (c[1].code - 'A'.code))
        return String(first) + String(second)
    }

    fun countryName(code: String): String {
        val c = code.trim().uppercase()
        return COUNTRY_NAMES[c] ?: c.ifBlank { "Global" }
    }

    fun inferCountryCode(name: String, host: String = ""): String {
        val text = "$name $host".uppercase()
        // Check flag emojis inside remark first
        var i = 0
        while (i < name.length - 3) {
            val cp1 = name.codePointAt(i)
            if (cp1 in 0x1F1E6..0x1F1FF) {
                val len1 = Character.charCount(cp1)
                if (i + len1 < name.length) {
                    val cp2 = name.codePointAt(i + len1)
                    if (cp2 in 0x1F1E6..0x1F1FF) {
                        val c1 = ('A'.code + (cp1 - 0x1F1E6)).toChar()
                        val c2 = ('A'.code + (cp2 - 0x1F1E6)).toChar()
                        return "$c1$c2"
                    }
                }
            }
            i++
        }
        return when {
            text.contains("GERMANY") || text.contains("FRANKFURT") || text.contains("FALKENSTEIN") || Regex("""\bDE\b""").containsMatchIn(text) -> "DE"
            text.contains("NETHERLANDS") || text.contains("AMSTERDAM") || Regex("""\bNL\b""").containsMatchIn(text) -> "NL"
            text.contains("UNITED STATES") || text.contains("USA") || text.contains("AMERICA") || Regex("""\bUS\b""").containsMatchIn(text) -> "US"
            text.contains("UNITED KINGDOM") || text.contains("LONDON") || Regex("""\b(UK|GB)\b""").containsMatchIn(text) -> "GB"
            text.contains("FINLAND") || text.contains("HELSINKI") || Regex("""\bFI\b""").containsMatchIn(text) -> "FI"
            text.contains("FRANCE") || text.contains("PARIS") || Regex("""\bFR\b""").containsMatchIn(text) -> "FR"
            text.contains("TURKEY") || text.contains("ISTANBUL") || Regex("""\bTR\b""").containsMatchIn(text) -> "TR"
            text.contains("SWEDEN") || text.contains("STOCKHOLM") || Regex("""\bSE\b""").containsMatchIn(text) -> "SE"
            text.contains("SWITZERLAND") || text.contains("ZURICH") || Regex("""\bCH\b""").containsMatchIn(text) -> "CH"
            text.contains("AUSTRIA") || text.contains("VIENNA") || Regex("""\bAT\b""").containsMatchIn(text) -> "AT"
            text.contains("SINGAPORE") || Regex("""\bSG\b""").containsMatchIn(text) -> "SG"
            text.contains("JAPAN") || text.contains("TOKYO") || Regex("""\bJP\b""").containsMatchIn(text) -> "JP"
            text.contains("CANADA") || text.contains("TORONTO") || Regex("""\bCA\b""").containsMatchIn(text) -> "CA"
            text.contains("UAE") || text.contains("DUBAI") || Regex("""\bAE\b""").containsMatchIn(text) -> "AE"
            text.contains("POLAND") || text.contains("WARSAW") || Regex("""\bPL\b""").containsMatchIn(text) -> "PL"
            else -> ""
        }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b B"
            b < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", b / 1024.0)
            b < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.2f MB", b / (1024.0 * 1024.0))
            else -> String.format(java.util.Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

    fun generateQrMatrix(content: String, size: Int = 65): Array<BooleanArray>? {
        if (content.isBlank()) return null
        return try {
            val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
                put(EncodeHintType.CHARACTER_SET, "UTF-8")
                put(EncodeHintType.MARGIN, 1)
            }
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            Array(matrix.height) { y ->
                BooleanArray(matrix.width) { x -> matrix.get(x, y) }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeQrFromFile(file: File): String? {
        if (!file.isFile) return null
        return try {
            val image = ImageIO.read(file) ?: return null
            decodeQrFromBufferedImage(image)
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeQrFromBufferedImage(image: java.awt.image.BufferedImage): String? {
        return try {
            val source = BufferedImageLuminanceSource(image)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
                put(DecodeHintType.CHARACTER_SET, "UTF-8")
                put(DecodeHintType.TRY_HARDER, true)
            }
            MultiFormatReader().decode(bitmap, hints).text?.trim()
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * v2rayN-style Instant Screen QR Code Scanner:
     * Captures all connected displays via java.awt.Robot and decodes any visible QR code directly without saving files.
     */
    fun scanQrFromScreen(): String? {
        return try {
            val ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            val robot = java.awt.Robot()
            for (device in ge.screenDevices) {
                val capture = robot.createScreenCapture(device.defaultConfiguration.bounds)
                val decoded = decodeQrFromBufferedImage(capture)
                if (!decoded.isNullOrBlank()) return decoded
            }
            null
        } catch (_: Throwable) {
            null
        }
    }
}
