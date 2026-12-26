param(
    [string]$Version = "1.2.0",
    [switch]$SkipGpgSign
)

$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
$AppImageX64 = Join-Path $Root "build\compose\binaries\main\app\KeepConnectPro"
$SetupExeSrc = Join-Path $Root "dist\Setup\KeepConnectPro-$Version.exe"
if (-not (Test-Path $SetupExeSrc)) {
    $SetupExeSrc = Join-Path $Root "build\compose\binaries\main\exe\KeepConnectPro-$Version.exe"
}

if (-not (Test-Path "$AppImageX64\KeepConnectPro.exe")) {
    throw "Missing x64 app-image at $AppImageX64. Run '.\gradlew.bat createDistributable' first."
}

$CacheDir = Join-Path $Root "build\release-cache"
$StageDir = Join-Path $Root "build\release-stage-$Version"
$OutDir = Join-Path $Root "dist\release-v$Version"

New-Item -ItemType Directory -Path $CacheDir -Force | Out-Null
if (Test-Path $StageDir) { Remove-Item $StageDir -Recurse -Force }
if (Test-Path $OutDir) { Remove-Item $OutDir -Recurse -Force }
New-Item -ItemType Directory -Path $StageDir -Force | Out-Null
New-Item -ItemType Directory -Path $OutDir -Force | Out-Null

Add-Type -AssemblyName System.IO.Compression.FileSystem

function New-CleanZip([string]$SourceFolder, [string]$ZipPath) {
    if (Test-Path $ZipPath) { Remove-Item $ZipPath -Force }
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $SourceFolder,
        $ZipPath,
        [System.IO.Compression.CompressionLevel]::Optimal,
        $false
    )
}

Write-Host "=== [1/4] Packaging Windows Desktop & Windows x64 Bundles ===" -ForegroundColor Cyan
$x64Stage = Join-Path $StageDir "KeepConnectPro-$Version-windows-x64"
Copy-Item $AppImageX64 $x64Stage -Recurse -Force
Copy-Item (Join-Path $Root "LICENSE") $x64Stage -Force
Copy-Item (Join-Path $Root "README.md") $x64Stage -Force
Copy-Item (Join-Path $Root "package-languages.json") $x64Stage -Force

$desktopZip = Join-Path $OutDir "KeepConnectPro-$Version-windows-desktop.zip"
$x64Zip = Join-Path $OutDir "KeepConnectPro-$Version-windows-x64.zip"
New-CleanZip $x64Stage $desktopZip
Copy-Item $desktopZip $x64Zip -Force

if (Test-Path $SetupExeSrc) {
    Copy-Item $SetupExeSrc (Join-Path $OutDir "KeepConnectPro-$Version-windows-x64-setup.exe") -Force
    Copy-Item $SetupExeSrc (Join-Path $OutDir "KeepConnectPro-$Version-windows-x64.exe") -Force
}

Write-Host "=== [2/4] Packaging Native Windows ARM64 Bundle ===" -ForegroundColor Cyan
$skikoArm64Jar = Join-Path $CacheDir "skiko-awt-runtime-windows-arm64-0.9.37.3.jar"
if (-not (Test-Path $skikoArm64Jar) -or (Get-Item $skikoArm64Jar).Length -lt 1000000) {
    Write-Host "Downloading native Skiko Windows ARM64 runtime..."
    Invoke-WebRequest -Uri "https://repo1.maven.org/maven2/org/jetbrains/skiko/skiko-awt-runtime-windows-arm64/0.9.37.3/skiko-awt-runtime-windows-arm64-0.9.37.3.jar" -OutFile $skikoArm64Jar -UseBasicParsing
}

$arm64JreZip = Join-Path $CacheDir "OpenJDK21-jre-windows-arm64.zip"
if (-not (Test-Path $arm64JreZip) -or (Get-Item $arm64JreZip).Length -lt 10000000) {
    Write-Host "Fetching latest Adoptium Temurin OpenJDK 21 Windows ARM64 JRE..."
    $adopt = Invoke-RestMethod -Uri "https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=aarch64&image_type=jre&os=windows&vendor=eclipse" -TimeoutSec 20
    $jreUrl = $adopt[0].binary.package.link
    Invoke-WebRequest -Uri $jreUrl -OutFile $arm64JreZip -UseBasicParsing
}

$arm64Stage = Join-Path $StageDir "KeepConnectPro-$Version-windows-arm64"
$arm64App = Join-Path $arm64Stage "app"
New-Item -ItemType Directory -Path $arm64App -Force | Out-Null

# Copy all platform-independent JARs (excluding x64 native skiko runtime & x64 DLL)
Get-ChildItem "$AppImageX64\app" -File | Where-Object {
    $_.Name -notlike "skiko-awt-runtime-windows-x64*" -and
    $_.Name -ne "skiko-windows-x64.dll" -and
    $_.Name -ne "KeepConnectPro.cfg" -and
    $_.Name -ne ".jpackage.xml"
} | ForEach-Object {
    Copy-Item $_.FullName $arm64App -Force
}
Copy-Item $skikoArm64Jar $arm64App -Force

# Extract skiko-windows-arm64.dll & icudtl.dat directly into app\
$skikoZip = [System.IO.Compression.ZipFile]::OpenRead($skikoArm64Jar)
try {
    foreach ($entryName in @("skiko-windows-arm64.dll", "icudtl.dat")) {
        $entry = $skikoZip.GetEntry($entryName)
        if ($entry) {
            [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $arm64App $entryName), $true)
        }
    }
} finally {
    $skikoZip.Dispose()
}

# Extract ARM64 JRE into runtime\
$arm64JreTmp = Join-Path $StageDir "_arm64_jre_tmp"
[System.IO.Compression.ZipFile]::ExtractToDirectory($arm64JreZip, $arm64JreTmp)
$innerJreDir = Get-ChildItem $arm64JreTmp -Directory | Select-Object -First 1
Move-Item $innerJreDir.FullName (Join-Path $arm64Stage "runtime")
Remove-Item $arm64JreTmp -Recurse -Force

# ARM64 Launchers (Console-free VBS + BAT)
@"
@echo off
setlocal
set "APP_DIR=%~dp0app"
set "JAVA_EXE=%~dp0runtime\bin\javaw.exe"
if not exist "%JAVA_EXE%" set "JAVA_EXE=%~dp0runtime\bin\java.exe"
start "" "%JAVA_EXE%" -Dfile.encoding=UTF-8 -Dsun.java2d.uiScale.enabled=true -Dcompose.application.configure.swing.globals=true -Dskiko.library.path="%APP_DIR%" -cp "%APP_DIR%\*" com.keepconnect.pro.MainKt %*
"@ | Set-Content -Path (Join-Path $arm64Stage "KeepConnectPro-ARM64.bat") -Encoding ASCII

@"
Set WshShell = CreateObject("WScript.Shell")
Set FSO = CreateObject("Scripting.FileSystemObject")
BaseDir = FSO.GetParentFolderName(WScript.ScriptFullName)
AppDir = BaseDir & "\app"
JavaExe = BaseDir & "\runtime\bin\javaw.exe"
Cmd = """" & JavaExe & """ -Dfile.encoding=UTF-8 -Dsun.java2d.uiScale.enabled=true -Dcompose.application.configure.swing.globals=true -Dskiko.library.path=""" & AppDir & """ -cp """ & AppDir & "\*"" com.keepconnect.pro.MainKt"
WshShell.Run Cmd, 0, False
"@ | Set-Content -Path (Join-Path $arm64Stage "KeepConnectPro-ARM64.vbs") -Encoding ASCII

@"
KeepConnect Pro v$Version — Native Windows ARM64 Edition
=========================================================
Double-click KeepConnectPro-ARM64.vbs (silent launcher) or KeepConnectPro-ARM64.bat.
Includes native OpenJDK 21 ARM64 JRE + native skiko-windows-arm64.dll + icudtl.dat.
"@ | Set-Content -Path (Join-Path $arm64Stage "README-ARM64.txt") -Encoding UTF8

Copy-Item (Join-Path $Root "LICENSE") $arm64Stage -Force
Copy-Item (Join-Path $Root "README.md") $arm64Stage -Force
Copy-Item (Join-Path $Root "package-languages.json") $arm64Stage -Force

$arm64Zip = Join-Path $OutDir "KeepConnectPro-$Version-windows-arm64.zip"
New-CleanZip $arm64Stage $arm64Zip

Write-Host "=== [3/4] Packaging Windows x86 (32-bit Compatibility) Bundle ===" -ForegroundColor Cyan
$x86Stage = Join-Path $StageDir "KeepConnectPro-$Version-windows-x86"
$x86App = Join-Path $x86Stage "app"
New-Item -ItemType Directory -Path $x86App -Force | Out-Null

Get-ChildItem "$AppImageX64\app" -File | Where-Object {
    $_.Name -ne "KeepConnectPro.cfg" -and $_.Name -ne ".jpackage.xml"
} | ForEach-Object {
    Copy-Item $_.FullName $x86App -Force
}

@"
@echo off
setlocal
set "APP_DIR=%~dp0app"
set "JAVA_EXE=javaw.exe"
where javaw.exe >nul 2>&1 || set "JAVA_EXE=java.exe"
echo Starting KeepConnect Pro v$Version (Windows x86 / Compatibility Launcher)...
echo Architecture: %PROCESSOR_ARCHITECTURE% / WOW64: %PROCESSOR_ARCHITEW6432%
start "" "%JAVA_EXE%" -Dfile.encoding=UTF-8 -Dsun.java2d.uiScale.enabled=true -Dcompose.application.configure.swing.globals=true -Dskiko.library.path="%APP_DIR%" -cp "%APP_DIR%\*" com.keepconnect.pro.MainKt %*
"@ | Set-Content -Path (Join-Path $x86Stage "KeepConnectPro-x86.bat") -Encoding ASCII

@"
Set WshShell = CreateObject("WScript.Shell")
Set FSO = CreateObject("Scripting.FileSystemObject")
BaseDir = FSO.GetParentFolderName(WScript.ScriptFullName)
AppDir = BaseDir & "\app"
Cmd = "javaw.exe -Dfile.encoding=UTF-8 -Dsun.java2d.uiScale.enabled=true -Dcompose.application.configure.swing.globals=true -Dskiko.library.path=""" & AppDir & """ -cp """ & AppDir & "\*"" com.keepconnect.pro.MainKt"
WshShell.Run Cmd, 0, False
"@ | Set-Content -Path (Join-Path $x86Stage "KeepConnectPro-x86.vbs") -Encoding ASCII

@"
KeepConnect Pro v$Version — Windows x86 / Compatibility Edition
===============================================================
Lightweight portable JAR bundle (no bundled 80MB JRE) designed for x86 / WOW64 systems
with an existing Java 21+ runtime installed.

Launch:
  - Double-click KeepConnectPro-x86.vbs (silent) or KeepConnectPro-x86.bat
  - Note: JetBrains Compose / Skiko GPU rendering requires a 64-bit Windows OS (x64 or ARM64).
    On 64-bit Windows (WOW64), this package launches the full GPU-accelerated UI directly.
    For zero-Java self-contained installs, use KeepConnectPro-$Version-windows-x64.zip
    or KeepConnectPro-$Version-windows-arm64.zip.
"@ | Set-Content -Path (Join-Path $x86Stage "README-x86.txt") -Encoding UTF8

Copy-Item (Join-Path $Root "LICENSE") $x86Stage -Force
Copy-Item (Join-Path $Root "README.md") $x86Stage -Force
Copy-Item (Join-Path $Root "package-languages.json") $x86Stage -Force

$x86Zip = Join-Path $OutDir "KeepConnectPro-$Version-windows-x86.zip"
New-CleanZip $x86Stage $x86Zip

Write-Host "=== [4/4] Generating SHA256SUMS.txt & GPG Signatures ===" -ForegroundColor Cyan
$releaseArtifacts = Get-ChildItem $OutDir -File | Where-Object { $_.Extension -in @(".zip", ".exe") } | Sort-Object Name
$shaLines = @()
foreach ($file in $releaseArtifacts) {
    $hash = (Get-FileHash $file.FullName -Algorithm SHA256).Hash.ToLower()
    $shaLines += "$hash  $($file.Name)"
}
$shaFile = Join-Path $OutDir "SHA256SUMS.txt"
$shaLines -join "`n" | Set-Content -Path $shaFile -Encoding UTF8 -NoNewline

if (-not $SkipGpgSign) {
    $gpgExe = (Get-Command gpg -ErrorAction SilentlyContinue).Source
    if (-not $gpgExe -and (Test-Path "C:\Program Files\Git\usr\bin\gpg.exe")) {
        $gpgExe = "C:\Program Files\Git\usr\bin\gpg.exe"
    }
    if (-not $gpgExe) {
        throw "GPG not found! Install GnuPG or Git for Windows."
    }

    # Isolated GPG homedir outside the git repository so private key is NEVER committed!
    if ($gpgExe -like "*\Git\usr\bin\*") {
        $env:PATH = "C:\Program Files\Git\usr\bin;" + $env:PATH
    }
    $gpgHomeWin = Join-Path $env:USERPROFILE ".keepconnect-gpg-private"
    New-Item -ItemType Directory -Path $gpgHomeWin -Force | Out-Null
    $gpgHome = if ($gpgExe -like "*\Git\usr\bin\*") {
        "/" + ($gpgHomeWin.Substring(0,1).ToLower()) + ($gpgHomeWin.Substring(2) -replace '\\','/')
    } else {
        $gpgHomeWin
    }

    # PowerShell 5.1 treats stderr from gpg (informational banners) as terminating under $ErrorActionPreference=Stop
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"

    $existingKey = (& $gpgExe --homedir $gpgHome --list-secret-keys --with-colons 2>&1) | Select-String "^sec:"
    if (-not $existingKey) {
        Write-Host "Generating official RSA-4096 OpenPGP release signing key for KeepConnect Pro..." -ForegroundColor Yellow
        & $gpgExe --homedir $gpgHome --batch --passphrase "" --quick-generate-key "KeepConnect Pro Release Signing (https://github.com/KeepC-Pro) <release@keepconnect.pro>" rsa4096 default never 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "GPG key generation failed (exit=$LASTEXITCODE)" }
    }

    # Export ASCII-armored public-key.asc to BOTH release folder and repo root
    $pubKeyOut = Join-Path $OutDir "public-key.asc"
    $pubKeyRepo = Join-Path $Root "public-key.asc"
    & $gpgExe --homedir $gpgHome --armor --export "release@keepconnect.pro" 2>$null | Set-Content -Path $pubKeyOut -Encoding ASCII
    if ($LASTEXITCODE -ne 0 -or (Get-Item $pubKeyOut).Length -lt 200) { throw "Failed to export public-key.asc" }
    Copy-Item $pubKeyOut $pubKeyRepo -Force

    # Detached ASCII-armored .sig for EVERY release artifact + SHA256SUMS.txt
    $toSign = @($releaseArtifacts) + @(Get-Item $shaFile)
    foreach ($f in $toSign) {
        $sigPath = "$($f.FullName).sig"
        & $gpgExe --homedir $gpgHome --batch --yes --detach-sign --armor --output $sigPath $f.FullName 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) { throw "GPG sign failed for $($f.Name)" }
    }

    # Verify every single signature using a clean temporary keyring containing ONLY public-key.asc!
    Write-Host "Verifying all detached .sig files using public-key.asc..." -ForegroundColor Green
    $verifyHomeWin = Join-Path $StageDir "_gpg_verify"
    New-Item -ItemType Directory -Path $verifyHomeWin -Force | Out-Null
    $verifyHome = if ($gpgExe -like "*\Git\usr\bin\*") {
        "/" + ($verifyHomeWin.Substring(0,1).ToLower()) + ($verifyHomeWin.Substring(2) -replace '\\','/')
    } else {
        $verifyHomeWin
    }
    & $gpgExe --homedir $verifyHome --batch --import $pubKeyOut 2>&1 | Out-Null
    foreach ($f in $toSign) {
        $sigPath = "$($f.FullName).sig"
        & $gpgExe --homedir $verifyHome --batch --verify $sigPath $f.FullName 2>&1 | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "GPG VERIFICATION FAILED for $($f.Name)!"
        }
        Write-Host "  [VERIFIED OK] $($f.Name).sig" -ForegroundColor Green
    }

    $fprLine = (& $gpgExe --homedir $gpgHome --fingerprint --with-colons "release@keepconnect.pro" 2>$null | Select-String "^fpr:" | Select-Object -First 1)
    if ($fprLine) {
        $fingerprint = $fprLine.ToString().Split(":")[9]
        Write-Host "GPG Key Fingerprint: $fingerprint" -ForegroundColor Yellow
    }
    $ErrorActionPreference = $prevEap
}

Remove-Item $StageDir -Recurse -Force -ErrorAction SilentlyContinue

Write-Host "`n=== Release v$Version Artifacts Ready in $OutDir ===" -ForegroundColor Green
Get-ChildItem $OutDir | Sort-Object Name | ForEach-Object {
    $mb = [math]::Round($_.Length / 1MB, 2)
    Write-Host ("  {0,-52} {1,8} MB" -f $_.Name, $mb)
}
