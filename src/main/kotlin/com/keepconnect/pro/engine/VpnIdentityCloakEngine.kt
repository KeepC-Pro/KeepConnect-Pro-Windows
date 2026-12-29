package com.keepconnect.pro.engine

import com.keepconnect.pro.platform.AppLogger
import com.keepconnect.pro.platform.AppPaths
import com.keepconnect.pro.platform.DesktopPrefs
import com.keepconnect.pro.platform.WindowsSystemIntegration
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.TimeUnit

data class CountryCloakProfile(
    val countryCode: String,
    val countryName: String,
    val windowsTzId: String,
    val ianaTz: String,
    val geoNationId: String,
    val localeTag: String,
    val utcOffset: String,
    val lat: Double,
    val lon: Double
)

data class CloakSettings(
    val autoCloakOnConnect: Boolean = false,
    val syncWindowsTimezone: Boolean = true,
    val syncWindowsRegion: Boolean = true,
    val blockWindowsGpsLocation: Boolean = true,
    val autoRestoreOnDisconnect: Boolean = true
)

data class IdentityCloakLiveState(
    val isCloakActive: Boolean = false,
    val targetCountryCode: String = "",
    val targetCountryName: String = "",
    val targetWindowsTz: String = "",
    val targetIanaTz: String = "",
    val currentWindowsTz: String = "",
    val currentWindowsRegion: String = "",
    val currentGpsBlocked: Boolean = false,
    val originalWindowsTz: String = "",
    val originalWindowsRegion: String = "",
    val originalGpsConsent: String = "",
    val timezoneMatched: Boolean = false,
    val regionMatched: Boolean = false,
    val stealthScore: Int = 0,
    val statusMessage: String = ""
)

/**
 * VPN Identity, Timezone, Region & GPS Anti-Leak Camouflage Engine for Windows.
 *
 * Automatically synchronizes Windows system identity with the connected VPN exit country:
 * - Windows Timezone (`tzutil.exe /s`) with allowlist validation (zero shell injection)
 * - Windows Home Region / GeoID (`HKCU\Control Panel\International\Geo\Nation` & `Name`)
 * - Windows GPS / Location Sensor Consent (`HKCU\...\ConsentStore\location\Value = "Deny"`)
 * - Isolated Zero-Leak Stealth Browser Launcher (WebRTC UDP leak block + exit TZ + exit --lang)
 * - 100% crash-safe automatic backup & full restoration on Disconnect / App Exit / Next Startup!
 */
object VpnIdentityCloakEngine {
    private const val GEO_REG_KEY = "Control Panel\\International\\Geo"
    private const val LOC_CONSENT_KEY = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\CapabilityAccessManager\\ConsentStore\\location"

    val COUNTRY_PROFILES: Map<String, CountryCloakProfile> = listOf(
        CountryCloakProfile("DE", "Germany", "W. Europe Standard Time", "Europe/Berlin", "94", "de-DE", "UTC+01:00", 50.1109, 8.6821),
        CountryCloakProfile("NL", "Netherlands", "W. Europe Standard Time", "Europe/Amsterdam", "176", "nl-NL", "UTC+01:00", 52.3676, 4.9041),
        CountryCloakProfile("US", "United States", "Eastern Standard Time", "America/New_York", "244", "en-US", "UTC-05:00", 40.7128, -74.0060),
        CountryCloakProfile("GB", "United Kingdom", "GMT Standard Time", "Europe/London", "242", "en-GB", "UTC+00:00", 51.5074, -0.1278),
        CountryCloakProfile("FR", "France", "Romance Standard Time", "Europe/Paris", "84", "fr-FR", "UTC+01:00", 48.8566, 2.3522),
        CountryCloakProfile("CH", "Switzerland", "W. Europe Standard Time", "Europe/Zurich", "223", "de-CH", "UTC+01:00", 47.3769, 8.5417),
        CountryCloakProfile("AT", "Austria", "W. Europe Standard Time", "Europe/Vienna", "14", "de-AT", "UTC+01:00", 48.2082, 16.3738),
        CountryCloakProfile("SE", "Sweden", "W. Europe Standard Time", "Europe/Stockholm", "221", "sv-SE", "UTC+01:00", 59.3293, 18.0686),
        CountryCloakProfile("FI", "Finland", "FLE Standard Time", "Europe/Helsinki", "77", "fi-FI", "UTC+02:00", 60.1699, 24.9384),
        CountryCloakProfile("NO", "Norway", "W. Europe Standard Time", "Europe/Oslo", "177", "nb-NO", "UTC+01:00", 59.9139, 10.7522),
        CountryCloakProfile("DK", "Denmark", "Romance Standard Time", "Europe/Copenhagen", "61", "da-DK", "UTC+01:00", 55.6761, 12.5683),
        CountryCloakProfile("CA", "Canada", "Eastern Standard Time", "America/Toronto", "39", "en-CA", "UTC-05:00", 43.6532, -79.3832),
        CountryCloakProfile("JP", "Japan", "Tokyo Standard Time", "Asia/Tokyo", "122", "ja-JP", "UTC+09:00", 35.6762, 139.6503),
        CountryCloakProfile("SG", "Singapore", "Singapore Standard Time", "Asia/Singapore", "215", "en-SG", "UTC+08:00", 1.3521, 103.8198),
        CountryCloakProfile("AU", "Australia", "AUS Eastern Standard Time", "Australia/Sydney", "12", "en-AU", "UTC+10:00", -33.8688, 151.2093),
        CountryCloakProfile("TR", "Turkey", "Turkey Standard Time", "Europe/Istanbul", "235", "tr-TR", "UTC+03:00", 41.0082, 28.9784),
        CountryCloakProfile("AE", "United Arab Emirates", "Arabian Standard Time", "Asia/Dubai", "224", "en-AE", "UTC+04:00", 25.2048, 55.2708),
        CountryCloakProfile("IT", "Italy", "W. Europe Standard Time", "Europe/Rome", "118", "it-IT", "UTC+01:00", 41.9028, 12.4964),
        CountryCloakProfile("ES", "Spain", "Romance Standard Time", "Europe/Madrid", "217", "es-ES", "UTC+01:00", 40.4168, -3.7038),
        CountryCloakProfile("PL", "Poland", "Central European Standard Time", "Europe/Warsaw", "191", "pl-PL", "UTC+01:00", 52.2297, 21.0122),
        CountryCloakProfile("CZ", "Czechia", "Central Europe Standard Time", "Europe/Prague", "75", "cs-CZ", "UTC+01:00", 50.0755, 14.4378),
        CountryCloakProfile("IE", "Ireland", "GMT Standard Time", "Europe/Dublin", "68", "en-IE", "UTC+00:00", 53.3498, -6.2603),
        CountryCloakProfile("BE", "Belgium", "Romance Standard Time", "Europe/Brussels", "21", "nl-BE", "UTC+01:00", 50.8503, 4.3517),
        CountryCloakProfile("RO", "Romania", "GTB Standard Time", "Europe/Bucharest", "200", "ro-RO", "UTC+02:00", 44.4268, 26.1025),
        CountryCloakProfile("BG", "Bulgaria", "FLE Standard Time", "Europe/Sofia", "35", "bg-BG", "UTC+02:00", 42.6977, 23.3219),
        CountryCloakProfile("HK", "Hong Kong", "China Standard Time", "Asia/Hong_Kong", "104", "en-HK", "UTC+08:00", 22.3193, 114.1694),
        CountryCloakProfile("KR", "South Korea", "Korea Standard Time", "Asia/Seoul", "134", "ko-KR", "UTC+09:00", 37.5665, 126.9780),
        CountryCloakProfile("IN", "India", "India Standard Time", "Asia/Kolkata", "113", "en-IN", "UTC+05:30", 19.0760, 72.8777),
        CountryCloakProfile("BR", "Brazil", "E. South America Standard Time", "America/Sao_Paulo", "32", "pt-BR", "UTC-03:00", -23.5505, -46.6333),
        CountryCloakProfile("BH", "Bahrain", "Arab Standard Time", "Asia/Bahrain", "17", "en-BH", "UTC+03:00", 26.2285, 50.5860),
        CountryCloakProfile("AM", "Armenia", "Caucasus Standard Time", "Asia/Yerevan", "7", "hy-AM", "UTC+04:00", 40.1792, 44.4991),
        CountryCloakProfile("GE", "Georgia", "Georgian Standard Time", "Asia/Tbilisi", "88", "ka-GE", "UTC+04:00", 41.7151, 44.8271),
        CountryCloakProfile("IR", "Iran", "Iran Standard Time", "Asia/Tehran", "116", "fa-IR", "UTC+03:30", 35.6892, 51.3890)
    ).associateBy { it.countryCode }

    private val IANA_TO_WIN_TZ: Map<String, String> = mapOf(
        "America/Los_Angeles" to "Pacific Standard Time",
        "America/Denver" to "Mountain Standard Time",
        "America/Chicago" to "Central Standard Time",
        "America/New_York" to "Eastern Standard Time",
        "America/Toronto" to "Eastern Standard Time",
        "America/Vancouver" to "Pacific Standard Time",
        "Europe/London" to "GMT Standard Time",
        "Europe/Dublin" to "GMT Standard Time",
        "Europe/Berlin" to "W. Europe Standard Time",
        "Europe/Amsterdam" to "W. Europe Standard Time",
        "Europe/Zurich" to "W. Europe Standard Time",
        "Europe/Vienna" to "W. Europe Standard Time",
        "Europe/Stockholm" to "W. Europe Standard Time",
        "Europe/Rome" to "W. Europe Standard Time",
        "Europe/Paris" to "Romance Standard Time",
        "Europe/Madrid" to "Romance Standard Time",
        "Europe/Brussels" to "Romance Standard Time",
        "Europe/Warsaw" to "Central European Standard Time",
        "Europe/Prague" to "Central Europe Standard Time",
        "Europe/Helsinki" to "FLE Standard Time",
        "Europe/Bucharest" to "GTB Standard Time",
        "Europe/Istanbul" to "Turkey Standard Time",
        "Asia/Dubai" to "Arabian Standard Time",
        "Asia/Singapore" to "Singapore Standard Time",
        "Asia/Tokyo" to "Tokyo Standard Time",
        "Asia/Seoul" to "Korea Standard Time",
        "Asia/Hong_Kong" to "China Standard Time",
        "Australia/Sydney" to "AUS Eastern Standard Time",
        "Asia/Tehran" to "Iran Standard Time"
    )

    private val VALID_WIN_TZ_REGEX = Regex("^[A-Za-z0-9 .()+-]{3,64}$")

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<CloakSettings> = _settings.asStateFlow()

    private val _liveState = MutableStateFlow(IdentityCloakLiveState())
    val liveState: StateFlow<IdentityCloakLiveState> = _liveState.asStateFlow()

    fun updateSettings(transform: (CloakSettings) -> CloakSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        DesktopPrefs.putBoolean("cloak_auto_connect", next.autoCloakOnConnect)
        DesktopPrefs.putBoolean("cloak_sync_tz", next.syncWindowsTimezone)
        DesktopPrefs.putBoolean("cloak_sync_region", next.syncWindowsRegion)
        DesktopPrefs.putBoolean("cloak_block_gps", next.blockWindowsGpsLocation)
        DesktopPrefs.putBoolean("cloak_auto_restore", next.autoRestoreOnDisconnect)
    }

    fun resolveProfileForExit(countryCode: String, ianaTzHint: String = ""): CountryCloakProfile? {
        val cc = countryCode.trim().uppercase()
        val base = COUNTRY_PROFILES[cc] ?: return null
        val mappedWinTz = IANA_TO_WIN_TZ[ianaTzHint.trim()]
        return if (mappedWinTz != null) {
            base.copy(windowsTzId = mappedWinTz, ianaTz = ianaTzHint.trim())
        } else base
    }

    fun recoverOrphanedCloakOnStartup() {
        if (DesktopPrefs.getBoolean("cloak_backup_active", false)) {
            AppLogger.warn("IdentityCloak", "Detected orphaned identity cloak from previous session — restoring original Windows Timezone/Region/GPS...")
            restoreOriginalIdentity()
        } else {
            refreshAuditState()
        }
    }

    fun refreshAuditState(
        exitCountryCode: String = TunnelOrchestrator.liveState.value.exitCountryCode,
        exitConnected: Boolean = TunnelOrchestrator.isConnected
    ): IdentityCloakLiveState {
        val curTz = readCurrentWindowsTimezone()
        val curReg = readCurrentWindowsRegionName()
        val gpsBlocked = isWindowsLocationBlocked()
        val backupActive = DesktopPrefs.getBoolean("cloak_backup_active", false)

        val targetCc = exitCountryCode.trim().uppercase().ifBlank { _liveState.value.targetCountryCode }
        val profile = COUNTRY_PROFILES[targetCc]

        val tzMatched = profile != null && curTz.equals(profile.windowsTzId, ignoreCase = true)
        val regMatched = profile != null && curReg.equals(profile.countryCode, ignoreCase = true)

        var score = 0
        if (exitConnected) score += 15
        if (gpsBlocked) score += 25
        if (tzMatched) score += 35
        if (regMatched) score += 25

        val next = _liveState.value.copy(
            isCloakActive = backupActive,
            targetCountryCode = profile?.countryCode ?: targetCc,
            targetCountryName = profile?.countryName ?: "",
            targetWindowsTz = profile?.windowsTzId ?: "",
            targetIanaTz = profile?.ianaTz ?: "",
            currentWindowsTz = curTz,
            currentWindowsRegion = curReg,
            currentGpsBlocked = gpsBlocked,
            originalWindowsTz = DesktopPrefs.getString("cloak_orig_tz", ""),
            originalWindowsRegion = DesktopPrefs.getString("cloak_orig_geo_name", ""),
            originalGpsConsent = DesktopPrefs.getString("cloak_orig_loc_consent", ""),
            timezoneMatched = tzMatched,
            regionMatched = regMatched,
            stealthScore = score.coerceIn(0, 100)
        )
        _liveState.value = next
        return next
    }

    fun applyCloakForCountry(
        countryCode: String,
        ianaTimezoneHint: String = "",
        cfg: CloakSettings = _settings.value
    ): Pair<Boolean, String> {
        val profile = resolveProfileForExit(countryCode, ianaTimezoneHint)
            ?: return false to "No cloak profile for country '$countryCode'"

        // Save exact original Windows state once before mutating (never overwrite original backup while active!)
        if (!DesktopPrefs.getBoolean("cloak_backup_active", false)) {
            val origTz = readCurrentWindowsTimezone()
            val origGeoName = readCurrentWindowsRegionName()
            val origGeoNation = readCurrentWindowsRegionNation()
            val origConsent = readWindowsLocationConsent()
            DesktopPrefs.putString("cloak_orig_tz", origTz)
            DesktopPrefs.putString("cloak_orig_geo_name", origGeoName)
            DesktopPrefs.putString("cloak_orig_geo_nation", origGeoNation)
            DesktopPrefs.putString("cloak_orig_loc_consent", origConsent)
            DesktopPrefs.putBoolean("cloak_backup_active", true)
        }

        val appliedParts = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        if (cfg.syncWindowsTimezone) {
            if (setWindowsTimezone(profile.windowsTzId)) {
                appliedParts.add("TZ=${profile.windowsTzId}")
            } else {
                warnings.add("TZ requires Admin/Time privilege")
            }
        }
        if (cfg.syncWindowsRegion) {
            if (setWindowsRegion(profile.geoNationId, profile.countryCode)) {
                appliedParts.add("Region=${profile.countryCode}")
            } else {
                warnings.add("Region write failed")
            }
        }
        if (cfg.blockWindowsGpsLocation) {
            if (setWindowsLocationConsent("Deny")) {
                appliedParts.add("GPS=Blocked")
            } else {
                warnings.add("GPS block failed")
            }
        }

        val msg = if (appliedParts.isNotEmpty()) {
            "Identity Cloaked to ${profile.countryName} (${appliedParts.joinToString(" • ")})" +
                if (warnings.isNotEmpty()) " [Note: ${warnings.joinToString(", ")}]" else ""
        } else {
            "Identity Cloak failed: ${warnings.joinToString(", ")}"
        }
        _liveState.value = _liveState.value.copy(
            targetCountryCode = profile.countryCode,
            targetCountryName = profile.countryName,
            targetWindowsTz = profile.windowsTzId,
            targetIanaTz = profile.ianaTz,
            statusMessage = msg
        )
        refreshAuditState(profile.countryCode, TunnelOrchestrator.isConnected)
        if (appliedParts.isNotEmpty()) AppLogger.success("IdentityCloak", msg) else AppLogger.warn("IdentityCloak", msg)
        return appliedParts.isNotEmpty() to msg
    }

    fun restoreOriginalIdentity(): Pair<Boolean, String> {
        if (!DesktopPrefs.getBoolean("cloak_backup_active", false)) {
            refreshAuditState()
            return true to "Windows identity is already at original settings"
        }
        val origTz = DesktopPrefs.getString("cloak_orig_tz", "")
        val origGeoNation = DesktopPrefs.getString("cloak_orig_geo_nation", "")
        val origGeoName = DesktopPrefs.getString("cloak_orig_geo_name", "")
        val origConsent = DesktopPrefs.getString("cloak_orig_loc_consent", "Allow").ifBlank { "Allow" }

        val restored = mutableListOf<String>()
        if (origTz.isNotBlank() && setWindowsTimezone(origTz)) restored.add("TZ=$origTz")
        if (origGeoNation.isNotBlank() && origGeoName.isNotBlank() && setWindowsRegion(origGeoNation, origGeoName)) {
            restored.add("Region=$origGeoName")
        }
        if (setWindowsLocationConsent(origConsent)) restored.add("GPS=$origConsent")

        DesktopPrefs.putBoolean("cloak_backup_active", false)
        val msg = "Restored original Windows identity (${restored.joinToString(" • ").ifBlank { "clean" }})"
        _liveState.value = _liveState.value.copy(isCloakActive = false, statusMessage = msg)
        refreshAuditState()
        AppLogger.info("IdentityCloak", msg)
        return true to msg
    }

    /**
     * Launches an isolated Zero-Leak Chromium/Edge/Brave session matched to the VPN exit country:
     * - Blocks WebRTC local/public IP UDP leaks (`disable_non_proxied_udp`)
     * - Forces exact exit-country `TZ` timezone + `--lang`
     * - Routes directly through the active local SOCKS5 proxy (or Full TUN)
     */
    fun launchStealthBrowser(
        countryCode: String,
        socksPort: Int,
        isFullTun: Boolean
    ): Pair<Boolean, String> {
        if (!WindowsSystemIntegration.isWindowsOs) return false to "Windows only"
        val profile = COUNTRY_PROFILES[countryCode.trim().uppercase()] ?: COUNTRY_PROFILES["DE"]!!
        val browserExe = findInstalledChromiumBrowser()
            ?: return false to "Chrome, Edge, or Brave not found on this PC"

        return try {
            val profileDir = File(AppPaths.appDataDir, "stealth-browser-${profile.countryCode.lowercase()}").apply { mkdirs() }
            val args = mutableListOf(
                browserExe.absolutePath,
                "--user-data-dir=${profileDir.absolutePath}",
                "--lang=${profile.localeTag}",
                "--force-webrtc-ip-handling-policy=disable_non_proxied_udp",
                "--disable-features=WebRtcHideLocalIpsWithMdns,AutofillServerCommunication",
                "--no-first-run",
                "--no-default-browser-check"
            )
            if (!isFullTun && socksPort in 1024..65535) {
                args.add("--proxy-server=socks5://127.0.0.1:$socksPort")
                args.add("--host-resolver-rules=MAP * ~NOTFOUND , EXCLUDE 127.0.0.1")
            }
            args.add("https://browserleaks.com/ip")

            val pb = ProcessBuilder(args)
            pb.environment()["TZ"] = profile.ianaTz
            pb.start()
            val msg = "Launched Stealth ${browserExe.nameWithoutExtension} (${profile.countryCode} • ${profile.ianaTz} • WebRTC Leak Blocked)"
            AppLogger.success("IdentityCloak", msg)
            true to msg
        } catch (e: Throwable) {
            false to "Stealth Browser launch error: ${e.message}"
        }
    }

    private fun findInstalledChromiumBrowser(): File? {
        val localApp = System.getenv("LOCALAPPDATA").orEmpty()
        val progFiles = System.getenv("ProgramFiles").orEmpty()
        val progX86 = System.getenv("ProgramFiles(x86)").orEmpty()
        val candidates = listOf(
            File("$progFiles\\BraveSoftware\\Brave-Browser\\Application\\brave.exe"),
            File("$localApp\\BraveSoftware\\Brave-Browser\\Application\\brave.exe"),
            File("$progFiles\\Google\\Chrome\\Application\\chrome.exe"),
            File("$progX86\\Google\\Chrome\\Application\\chrome.exe"),
            File("$localApp\\Google\\Chrome\\Application\\chrome.exe"),
            File("$progX86\\Microsoft\\Edge\\Application\\msedge.exe"),
            File("$progFiles\\Microsoft\\Edge\\Application\\msedge.exe")
        )
        return candidates.firstOrNull { it.isFile }
    }

    fun readCurrentWindowsTimezone(): String {
        if (!WindowsSystemIntegration.isWindowsOs) return "UTC"
        return runCatching {
            val p = ProcessBuilder("tzutil.exe", "/g").redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
            p.waitFor(3, TimeUnit.SECONDS)
            out.lineSequence().firstOrNull()?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun setWindowsTimezone(winTzId: String): Boolean {
        if (!WindowsSystemIntegration.isWindowsOs) return false
        val clean = winTzId.trim()
        if (!VALID_WIN_TZ_REGEX.matches(clean)) return false
        return runCatching {
            val p = ProcessBuilder("tzutil.exe", "/s", clean).redirectErrorStream(true).start()
            p.inputStream.bufferedReader().readText()
            p.waitFor(5, TimeUnit.SECONDS)
            p.exitValue() == 0
        }.getOrDefault(false)
    }

    fun readCurrentWindowsRegionName(): String {
        if (!WindowsSystemIntegration.isWindowsOs) return "US"
        return runCatching {
            Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY, "Name").trim().uppercase()
        }.getOrDefault("")
    }

    private fun readCurrentWindowsRegionNation(): String {
        if (!WindowsSystemIntegration.isWindowsOs) return ""
        return runCatching {
            Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY, "Nation").trim()
        }.getOrDefault("")
    }

    private fun setWindowsRegion(nationId: String, iso2: String): Boolean {
        if (!WindowsSystemIntegration.isWindowsOs) return false
        if (!Regex("^\\d{1,5}$").matches(nationId.trim()) || !Regex("^[A-Z]{2}$").matches(iso2.trim().uppercase())) return false
        return runCatching {
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY)) {
                Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY)
            }
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY, "Nation", nationId.trim())
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, GEO_REG_KEY, "Name", iso2.trim().uppercase())
            true
        }.getOrDefault(false)
    }

    fun readWindowsLocationConsent(): String {
        if (!WindowsSystemIntegration.isWindowsOs) return "Deny"
        return runCatching {
            Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, LOC_CONSENT_KEY, "Value").trim()
        }.getOrDefault("Allow")
    }

    fun isWindowsLocationBlocked(): Boolean =
        readWindowsLocationConsent().equals("Deny", ignoreCase = true)

    private fun setWindowsLocationConsent(value: String): Boolean {
        if (!WindowsSystemIntegration.isWindowsOs) return false
        val safeVal = if (value.equals("Deny", true)) "Deny" else "Allow"
        return runCatching {
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, LOC_CONSENT_KEY)) {
                Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, LOC_CONSENT_KEY)
            }
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, LOC_CONSENT_KEY, "Value", safeVal)
            true
        }.getOrDefault(false)
    }

    private fun loadSettings(): CloakSettings = CloakSettings(
        autoCloakOnConnect = DesktopPrefs.getBoolean("cloak_auto_connect", false),
        syncWindowsTimezone = DesktopPrefs.getBoolean("cloak_sync_tz", true),
        syncWindowsRegion = DesktopPrefs.getBoolean("cloak_sync_region", true),
        blockWindowsGpsLocation = DesktopPrefs.getBoolean("cloak_block_gps", true),
        autoRestoreOnDisconnect = DesktopPrefs.getBoolean("cloak_auto_restore", true)
    )
}
