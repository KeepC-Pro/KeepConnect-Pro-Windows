param(
    [string]$Version = "1.1.4",
    [string]$JdkHome = "",
    [string]$WixBinDir = ""
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$AppImage = Join-Path $Root "build\compose\binaries\main\app\KeepConnectPro"
$OutDir = Join-Path $Root "dist\Setup"
$ResDir = Join-Path $Root "build\jpackage-wix-res"

if (-not (Test-Path "$AppImage\KeepConnectPro.exe")) {
    throw "Missing app-image at $AppImage. Run '.\gradlew.bat createDistributable' first."
}
if (-not (Test-Path "$AppImage\app\icudtl.dat")) {
    throw "Missing Skiko icudtl.dat at $AppImage\app\icudtl.dat. Re-run '.\gradlew.bat createDistributable'."
}

# Locate JDK with jpackage + jimage
if ([string]::IsNullOrWhiteSpace($JdkHome)) {
    $candidates = @(
        "$env:USERPROFILE\.jdks\openjdk-27.0.1.1",
        $env:JAVA_HOME
    ) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    foreach ($c in $candidates) {
        if (Test-Path (Join-Path $c "bin\jpackage.exe")) {
            $JdkHome = $c
            break
        }
    }
}
if ([string]::IsNullOrWhiteSpace($JdkHome) -or -not (Test-Path (Join-Path $JdkHome "bin\jpackage.exe"))) {
    $jpCmd = Get-Command jpackage.exe -ErrorAction SilentlyContinue
    if ($jpCmd) {
        $JdkHome = Split-Path -Parent (Split-Path -Parent $jpCmd.Source)
    } else {
        throw "Could not locate jpackage.exe. Set JAVA_HOME or pass -JdkHome."
    }
}

$JPackage = Join-Path $JdkHome "bin\jpackage.exe"
$JImage = Join-Path $JdkHome "bin\jimage.exe"

# Locate WiX Toolset (WiX 3.11 / 3.14 or WiX 4+)
if ([string]::IsNullOrWhiteSpace($WixBinDir)) {
    $envWixBin = ""
    if (-not [string]::IsNullOrWhiteSpace($env:WIX)) {
        $envWixBin = Join-Path $env:WIX "bin"
    }
    $wixCandidates = @(
        (Join-Path $Root "build\wix311"),
        (Join-Path $Root "build\compose\tmp\wix"),
        $envWixBin,
        "C:\Program Files (x86)\WiX Toolset v3.11\bin",
        "C:\Program Files\WiX Toolset v3.11\bin",
        "C:\Program Files (x86)\WiX Toolset v3.14\bin",
        "C:\Program Files\WiX Toolset v3.14\bin"
    ) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    foreach ($w in $wixCandidates) {
        if ((Test-Path (Join-Path $w "candle.exe")) -or (Test-Path (Join-Path $w "wix.exe"))) {
            $WixBinDir = $w
            break
        }
    }
    if ([string]::IsNullOrWhiteSpace($WixBinDir)) {
        $found = Get-ChildItem (Join-Path $Root "build") -Recurse -Filter "candle.exe" -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $WixBinDir = $found.DirectoryName }
    }
}
if (-not [string]::IsNullOrWhiteSpace($WixBinDir) -and (Test-Path $WixBinDir)) {
    $env:PATH = "$WixBinDir;" + $env:PATH
}

Write-Host "Using JDK: $JdkHome" -ForegroundColor Cyan
Write-Host "Extracting active JDK main.wxs template and enabling automatic same-version uninstall/reinstall..." -ForegroundColor Cyan

if (Test-Path $ResDir) { Remove-Item $ResDir -Recurse -Force }
New-Item -ItemType Directory -Path $ResDir -Force | Out-Null
$ExtractTmp = Join-Path $Root "build\_jimg_wxs_tmp"
if (Test-Path $ExtractTmp) { Remove-Item $ExtractTmp -Recurse -Force }

& $JImage extract --include "regex:.*main\.wxs$" --dir $ExtractTmp (Join-Path $JdkHome "lib\modules")
$ExtractedWxs = Join-Path $ExtractTmp "jdk.jpackage\jdk\jpackage\internal\resources\main.wxs"
if (-not (Test-Path $ExtractedWxs)) {
    throw "Failed to extract main.wxs from $JdkHome\lib\modules"
}

$wxs = [System.IO.File]::ReadAllText($ExtractedWxs, [System.Text.Encoding]::UTF8)

# Patch WiX <UpgradeVersion> rules so installing ANY version (older, same, or newer — e.g. 1.1.4 over 1.2.0 or 1.1.4 over 1.1.4)
# AUTOMATICALLY uninstalls the existing KeepConnectPro installation via RemoveExistingProducts without requiring manual uninstall!
$patched = $wxs

# 1. Upgrade entry: Always detect & auto-uninstall ANY prior version (Maximum="99.99.99", IncludeMaximum="yes", OnlyDetect="no")
$upgradePattern = '(?s)(<UpgradeVersion\b[^>]*Property="JP_UPGRADABLE_FOUND"[^>]*?)Maximum="[^"]*"([^>]*?)IncludeMaximum="[^"]*"'
if ([regex]::IsMatch($patched, $upgradePattern)) {
    $patched = [regex]::Replace($patched, $upgradePattern, '$1Maximum="99.99.99"$2IncludeMaximum="yes"')
}
$upgradeOnlyDetect = '(?s)(<UpgradeVersion\b[^>]*?)OnlyDetect="\$\(var\.JpUpgradeVersionOnlyDetectUpgrade\)"([^>]*Property="JP_UPGRADABLE_FOUND")'
if ([regex]::IsMatch($patched, $upgradeOnlyDetect)) {
    $patched = [regex]::Replace($patched, $upgradeOnlyDetect, '$1OnlyDetect="no"$2')
}

# 2. Downgrade entry: Raise Minimum to 99.99.99 with IncludeMinimum="no" so reinstalling/switching versions is NEVER blocked!
$downgradePattern = '(?s)(<UpgradeVersion\b[^>]*Property="JP_DOWNGRADABLE_FOUND"[^>]*?)Minimum="[^"]*"([^>]*?)IncludeMinimum="[^"]*"'
if ([regex]::IsMatch($patched, $downgradePattern)) {
    $patched = [regex]::Replace($patched, $downgradePattern, '$1Minimum="99.99.99"$2IncludeMinimum="no"')
}

if (-not ($patched.Contains('IncludeMaximum="yes"') -and $patched.Contains('IncludeMinimum="no"'))) {
    throw "Failed to patch main.wxs for automatic uninstall/upgrade!"
}

$TargetWxs = Join-Path $ResDir "main.wxs"
[System.IO.File]::WriteAllText($TargetWxs, $patched, (New-Object System.Text.UTF8Encoding($false)))
Remove-Item $ExtractTmp -Recurse -Force

# Also keep repo reference copy synchronized
$RepoPkgDir = Join-Path $Root "packaging\windows"
New-Item -ItemType Directory -Path $RepoPkgDir -Force | Out-Null
[System.IO.File]::WriteAllText((Join-Path $RepoPkgDir "main.wxs"), $patched, (New-Object System.Text.UTF8Encoding($false)))

New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
$TargetExe = Join-Path $OutDir "KeepConnectPro-$Version.exe"
if (Test-Path $TargetExe) { Remove-Item $TargetExe -Force }

Write-Host "Building KeepConnectPro-$Version.exe with automatic upgrade/uninstall support..." -ForegroundColor Green
& $JPackage `
    --type exe `
    --app-image $AppImage `
    --name KeepConnectPro `
    --app-version $Version `
    --description "KeepConnect Pro - Multi-Core Anti-Censorship VPN, Proxy & Network Diagnostics Suite for Windows" `
    --vendor "KeepConnect Pro" `
    --copyright "GPL-3.0 License" `
    --win-upgrade-uuid "8f6d2c19-4a51-4e7b-9d8c-2b5a7c9e1120" `
    --win-per-user-install `
    --win-dir-chooser `
    --win-menu `
    --win-menu-group "KeepConnect Pro" `
    --win-shortcut `
    --icon (Join-Path $Root "src\main\resources\app_icon.ico") `
    --resource-dir $ResDir `
    --dest $OutDir

if ($LASTEXITCODE -ne 0 -or -not (Test-Path $TargetExe)) {
    throw "jpackage failed to build $TargetExe (exit=$LASTEXITCODE)"
}

$sizeMb = [Math]::Round((Get-Item $TargetExe).Length / 1MB, 2)
Write-Host "SUCCESS: Built $TargetExe ($sizeMb MB) with Auto-Uninstall & Same-Version Upgrade enabled!" -ForegroundColor Green
