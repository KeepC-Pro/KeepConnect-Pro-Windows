# Security Policy

## Supported Versions

| Version | Supported |
| ------- | --------- |
| 1.2.x   | Yes       |
| < 1.2.0 | No        |

## Verifying Release Authenticity (GPG)

All official releases published under **https://github.com/KeepC-Pro** are signed using our OpenPGP release signing key ([`public-key.asc`](./public-key.asc)).

```bash
gpg --import public-key.asc
gpg --verify KeepConnectPro-1.2.0-windows-desktop.zip.sig KeepConnectPro-1.2.0-windows-desktop.zip
gpg --verify KeepConnectPro-1.2.0-windows-x64.zip.sig KeepConnectPro-1.2.0-windows-x64.zip
gpg --verify KeepConnectPro-1.2.0-windows-x86.zip.sig KeepConnectPro-1.2.0-windows-x86.zip
gpg --verify KeepConnectPro-1.2.0-windows-arm64.zip.sig KeepConnectPro-1.2.0-windows-arm64.zip
gpg --verify SHA256SUMS.txt.sig SHA256SUMS.txt
```

## Reporting a Vulnerability

Please report security vulnerabilities privately via GitHub Security Advisories under `https://github.com/KeepC-Pro` rather than opening a public issue. Include:
- Affected version and Windows architecture (`x64`, `x86`, or `arm64`)
- Steps to reproduce
- Impact assessment (e.g., Kill Switch leak, proxy recovery, signature bypass)
