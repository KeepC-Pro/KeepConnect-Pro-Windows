<p align="center">
  <img src="src/main/resources/app_icon.png" alt="KeepConnect Pro 3D Logo" width="128" />
</p>

<h1 align="center">KeepConnect Pro — Windows Desktop</h1>

<p align="center">
  <b>Open-Source Multi-Core Anti-Censorship VPN, Anti-DPI, DNS Tunneling, Gaming Ping Booster & Network Diagnostics Suite for Windows</b>
</p>

<p align="center">
  <a href="https://github.com/KeepC-Pro"><img src="https://img.shields.io/badge/GitHub-KeepC--Pro-0ea5e9?style=for-the-badge&logo=github" alt="KeepC-Pro GitHub"/></a>
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-10b981?style=for-the-badge" alt="GPL-3.0 License"/></a>
  <img src="https://img.shields.io/badge/Platform-Windows%20x64%20%7C%20ARM64%20%7C%20x86-3b82f6?style=for-the-badge&logo=windows" alt="Windows Platforms"/>
  <img src="https://img.shields.io/badge/Version-v1.2.0-f59e0b?style=for-the-badge" alt="Version 1.2.0"/>
  <a href="./public-key.asc"><img src="https://img.shields.io/badge/GPG-Signed%20Release-8b5cf6?style=for-the-badge&logo=gnuprivacyguard" alt="GPG Signed"/></a>
</p>

---

## Overview

**KeepConnect Pro for Windows** is the native desktop counterpart to [KeepConnect Pro](https://github.com/KeepC-Pro/KeepConnect-Pro), built with **Kotlin 2.3** and **Compose Multiplatform Desktop (Skia DirectX)**. It combines 12+ native tunneling & anti-censorship engines, a 42-source live FreeConfig Smart Finder, built-in **Firefox Free VPN**, **Psiphon Conduit + Global Locations**, **Cloudflare WARP Free (1.1.1.1 Turbo)**, **Serverless Anti-DPI Studio**, **KeepPing Game Booster**, full OpenVPN Tunneling & Gaming modes, Windows WFP Kill Switch, GeoIP/GeoSite/Sing-box `.srs` routing databases, Standalone Speed Test Pro, AES-256 Backup & Restore, Pro Multi-Protocol Config Editor, real online country flags, and DogLog into a single GPU-accelerated desktop app with **English (LTR)** and **Persian / پارسی (RTL)** support.

---

## Screenshots

| Connect Hub (Dashboard) | Free Finder & Built-In VPNs |
| :---: | :---: |
| ![Connect Hub Dashboard](docs/screenshots/dashboard.png) | ![Free Finder and Built-in VPNs](docs/screenshots/free-hub.png) |

| KeepPing Game Booster & Telemetry HUD | Servers & Subscriptions Manager |
| :---: | :---: |
| ![KeepPing Game Booster](docs/screenshots/game-booster.png) | ![Servers and Subscriptions](docs/screenshots/servers.png) |

---

## Package Languages & Tech Stack

All languages used across this package and its integrated native core ecosystem (also documented in machine-readable [`package-languages.json`](./package-languages.json)):

| Language | Role in Package | Files / Components |
| :--- | :--- | :--- |
| **Kotlin 2.3 (JVM 21)** | Core Desktop App, Compose Desktop UI, Tunnel Orchestrator, Parsers, Scanners, JNA OS Interop | `src/main/kotlin/**/*.kt`, `*.gradle.kts` |
| **Java / JVM** | Standard TLS/Networking, OkHttp DoH, JSch SSH Tunnel, ZXing QR Engine, JNA Win32 Bridges | OpenJDK 21/27 Runtime + JVM Libraries |
| **JavaScript (ES2023)** | Cloudflare Worker Backend (Android HMAC/AES-GCM Fetch, Windows 1-Click Direct Fetch, Push Admin Panel) | `cloudflare_worker_updated.js` |
| **PowerShell** | Multi-Architecture Packaging, GPG Release Signing, VPS Publishing, WFP Kill Switch & NIC Optimizer | `build_windows_app.ps1`, `publish_vps_release.ps1`, `scripts/*.ps1` |
| **Batchfile (CMD)** | One-Click Launchers & Architecture-Aware Portable Runners (`x64` / `x86` / `ARM64`) | `run_windows.bat`, `gradlew.bat` |
| **Shell (`sh`)** | Cross-Platform Gradle Wrapper & CI Helpers | `gradlew` |
| **YAML** | Automated Multi-Arch Build, GPG Signing & GitHub Release CI/CD | `.github/workflows/release-windows.yml` |
| **JSON & TOML** | Dynamic Core Configs (`Xray 26.x`, `Sing-box 1.14`, `StormDNS`, `MasterDnsVPN`) | Runtime Generated Configs |
| **Go** *(Integrated Cores)* | Native Anti-Censorship & DNS Tunnel Binaries | Xray-core, Sing-box, Aether, SNI-Spoofing-Go, V2Fly, StormDNS, MasterDnsVPN, VayDNS, DNSTT |
| **Rust** *(Integrated Core)* | High-Speed QUIC-over-DNS Multipath Tunnel | Slipstream Rust |
| **C / C++** *(Native Drivers/UI)* | TUN Driver, Kernel Packet Interceptor & GPU Renderer | OpenVPN 2.6 + Wintun, WinDivert64, Skia/Skiko |

**UI Localizations:** `English (LTR)` • `Persian / پارسی (RTL)`

---

## Key Features

- **Multi-Core Tunneling Engines:**
  - **Xray-core 26.x** (flat outbound schema: VLESS Reality/XHTTP/gRPC/WS, VMess, Trojan, Shadowsocks, Fragment DPI, Mux, FakeDNS, IPv6).
  - **Sing-box 1.14 + Wintun TUN** (Full-System Windows VPN, Hysteria2, TUIC v5, WireGuard/AmneziaWG endpoints, local binary `.srs` GeoIP/GeoSite/Ad-Block rule-sets).
  - **OpenVPN 2.6 + Wintun** (Dedicated Tunneling Studio + Low-Latency Gaming Mode with MTU/UDP tuning).
  - **DNS Tunneling Suite:** WhiteDNS / StormDNS, MasterDnsVPN (Encryption 0–5), VayDNS / SlipNet, Slipstream Rust, DNSTT.
  - **Built-In Free Engines:** Firefox Free VPN (Mozilla Fastly H2/H1), Psiphon Free VPN (**Conduit Relay Mode**, 12+ Country Locations, CDN Fronting & RSA-Verified Servers), **Cloudflare WARP Free (1.1.1.1 Turbo, WARP-in-WARP 2-Hop, HTTPS/H2 & Clean Endpoint Scanner)**, **Serverless Anti-DPI Studio** (Iran DPI Presets, Edge Scanner & Live Verify), Aether Studio, and SSH Dynamic Proxy.
  - **KeepPing Game Booster:** Two-Core Per-Process Wintun TUN Split Routing (works across Xray VLESS/MLKEM/XHTTP & Sing-box Hysteria2/TUIC), OpenVPN Gaming Mode, Live 50-Point Ping/Jitter HUD, Anti-Sanction Game DNS Switcher, and Windows TCP/QoS Optimizer.
  - **SNI Spoofing + WinDivert64:** Fake ClientHello & uTLS DPI bypass.
- **42-Source Deep FreeConfig Smart Finder:** Fast / Standard / Deep scan modes with live streaming verification across Reality, VLESS, Hysteria2, TUIC, Trojan, VMess, Shadowsocks & AmneziaWG.
- **GeoIP & GeoSite Database Manager:** Default **Iran + Global (`chocolate4u/Iran-v2ray-rules`)**, **V2Fly Official**, and **Loyalsoldier** sources with automatic sync across Xray, V2Fly, and Sing-box `.srs` rule-sets.
- **Security, Backup & Diagnostics:** Real **WFP Firewall + Proxy Blackhole Kill Switch** (IPv4+IPv6), Crash-Safe Proxy Recovery, Zip-Slip & LAN-ACL Hardening, **Backup & Restore** (plain or AES-256-GCM encrypted `.kpcbackup` + Local Quick Snapshots), **Standalone Speed Test Pro**, **Pro Multi-Protocol Config Editor** (UUID/Encryption/Flow/Transport/FinalMask/TLS/ECH/Reality), and selectable/copyable **DogLog**.
- **Native Windows Desktop Polish:** Exclusive High-Contrast Royal-Sapphire & Platinum-Cyan 3D `KC` Monogram Logo, Real Online Country Flags, DWM Themed Titlebar (shifts to Amber on Minimize), Automatic Same-Version Upgrade Installer (auto-uninstalls previous versions cleanly), Close Confirmation Dialog with "Don't ask again" option, Modern Connection Status Pill, 3 Themes (**Aurora 3D Flower of Life**, **Midnight Dark**, **Clean Light**), and smooth native scrollbars.

---

## Download & Release Packages (v1.2.0)

Every release archive is accompanied by a detached **OpenPGP (`.sig`)** signature verified against [`public-key.asc`](./public-key.asc) and recorded in `SHA256SUMS.txt`.

| Package | Architecture | Format | Signature | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `KeepConnectPro-1.2.0-windows-x64.exe` | Windows 64-bit (`x64`) | Executable `.exe` | `KeepConnectPro-1.2.0-windows-x64.exe.sig` | Direct Windows 64-bit EXE Installer (Start Menu + Desktop Shortcut) |
| `KeepConnectPro-1.2.0-windows-x64-setup.exe` | Windows 64-bit (`x64`) | Setup `.exe` | `KeepConnectPro-1.2.0-windows-x64-setup.exe.sig` | Windows Setup Wizard (Start Menu + Desktop Shortcut) |
| `KeepConnectPro-1.2.0-windows-desktop.zip` | Windows Desktop (`x64`) | Portable `.zip` | `KeepConnectPro-1.2.0-windows-desktop.zip.sig` | Full self-contained bundle (JRE + Skiko + `icudtl.dat`) |
| `KeepConnectPro-1.2.0-windows-x64.zip` | Windows 64-bit (`x64`) | Portable `.zip` | `KeepConnectPro-1.2.0-windows-x64.zip.sig` | Portable x64 package — extract & run `KeepConnectPro.exe` |
| `KeepConnectPro-1.2.0-windows-arm64.zip` | Windows ARM64 (`aarch64`) | Portable `.zip` | `KeepConnectPro-1.2.0-windows-arm64.zip.sig` | Native ARM64 OpenJDK 21 JRE + `skiko-windows-arm64.dll` + `icudtl.dat` |
| `KeepConnectPro-1.2.0-windows-x86.zip` | Windows `x86` (32-bit Compat) | Portable `.zip` | `KeepConnectPro-1.2.0-windows-x86.zip.sig` | Compatibility edition (auto-launches WOW64/x64 GPU UI or 32-bit core launcher) |
| `public-key.asc` | All Platforms | OpenPGP Key | — | Official RSA-4096 public signing key |
| `SHA256SUMS.txt` | All Platforms | Checksums | `SHA256SUMS.txt.sig` | SHA-256 hashes of all release files |

---

## Verifying Signatures (`public-key.asc` + `.sig`)

### Windows (PowerShell / Git Bash) & Linux / macOS

```bash
# 1. Import the official KeepConnect Pro public signing key
gpg --import public-key.asc

# 2. Verify any release package signature
gpg --verify KeepConnectPro-1.2.0-windows-x64.exe.sig KeepConnectPro-1.2.0-windows-x64.exe
gpg --verify KeepConnectPro-1.2.0-windows-x64-setup.exe.sig KeepConnectPro-1.2.0-windows-x64-setup.exe
gpg --verify KeepConnectPro-1.2.0-windows-desktop.zip.sig KeepConnectPro-1.2.0-windows-desktop.zip
gpg --verify KeepConnectPro-1.2.0-windows-x64.zip.sig KeepConnectPro-1.2.0-windows-x64.zip
gpg --verify KeepConnectPro-1.2.0-windows-x86.zip.sig KeepConnectPro-1.2.0-windows-x86.zip
gpg --verify KeepConnectPro-1.2.0-windows-arm64.zip.sig KeepConnectPro-1.2.0-windows-arm64.zip
gpg --verify SHA256SUMS.txt.sig SHA256SUMS.txt
```

```powershell
# 3. Verify SHA-256 checksum on Windows PowerShell
Get-FileHash KeepConnectPro-1.2.0-windows-desktop.zip -Algorithm SHA256
```

---

## Build From Source

```powershell
# Run desktop app from source
.\gradlew.bat run

# Run tests
.\gradlew.bat test --no-daemon

# Build Windows x64 portable app (auto-bundles Skiko icudtl.dat)
.\gradlew.bat createDistributable --no-daemon

# Build all GitHub release archives (Desktop, x64, x86, ARM64) + GPG .sig + SHA256SUMS.txt
.\scripts\package_github_release.ps1
```

---

## License

This project is free and open-source software licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [`LICENSE`](./LICENSE) for full details.
