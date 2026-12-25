# Contributing to KeepConnect Pro (Windows Desktop)

Thank you for helping improve **KeepConnect Pro**!

## Development Prerequisites
- **JDK 21+** (or JDK 25/27 with `jpackage` for installer packaging)
- **Windows 10 / 11** (`x64` or `arm64`)
- **WiX Toolset 3.11** (for `.exe` / `.msi` installers — auto-cached by Compose Gradle plugin)
- **GnuPG (`gpg`)** for signing release archives

## Building & Testing Locally

```powershell
# Run automated unit & live binary verification tests
.\gradlew.bat test --no-daemon

# Run desktop application directly
.\gradlew.bat run

# Build clean portable Windows app image (automatically bundles Skiko icudtl.dat)
.\gradlew.bat createDistributable --no-daemon
```

## Pull Request Checklist
1. Keep changes scoped and clean; never commit private keys, tokens, or `local_private.properties`.
2. Ensure `./gradlew test` passes without regressions.
3. Update `package-languages.json` and `README.md` if you add new language modules or platforms.
4. All contributions are licensed under **GPL-3.0-or-later**.
