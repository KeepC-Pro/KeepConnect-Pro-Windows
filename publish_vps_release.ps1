param(
    [string]$VersionName = "1.1.4",
    [int]$VersionCode = 120,
    [string]$VpsBaseUrl = "https://YOUR-VPS-DOMAIN.com/keepconnect",
    [string]$ChangelogFa = "بهبود سرعت و پایداری، پشتیبانی کامل از WhiteDNS/MasterDNS/VayDNS/SlipNet و آپدیت خودکار",
    [string]$ChangelogEn = "Full WhiteDNS/MasterDNS/VayDNS/SlipNet support, Tap Free Config, and built-in VPS auto-updater"
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$DistDir = Join-Path $ProjectRoot "build\compose\binaries\main\app\KeepConnectPro"
$OutDir = Join-Path $ProjectRoot "release_vps"

if (-not (Test-Path (Join-Path $DistDir "KeepConnectPro.exe"))) {
    Write-Host "Building standalone Windows distributable first..." -ForegroundColor Cyan
    & (Join-Path $ProjectRoot "gradlew.bat") -p $ProjectRoot createDistributable -x downloadWix -x unzipWix --no-daemon
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$ZipName = "KeepConnectPro-Windows-$VersionName.zip"
$ZipPath = Join-Path $OutDir $ZipName
if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }

Write-Host "Creating $ZipName ..." -ForegroundColor Cyan
Compress-Archive -Path "$DistDir\*" -DestinationPath $ZipPath -CompressionLevel Optimal

$Sha256 = (Get-FileHash -Path $ZipPath -Algorithm SHA256).Hash.ToLowerInvariant()
$CleanBase = $VpsBaseUrl.TrimEnd("/")

$Manifest = [ordered]@{
    # Shared fields (also compatible with Android KeepConnect Pro!)
    versionCode = $VersionCode
    versionName = $VersionName
    changelog_fa = $ChangelogFa
    changelog_en = $ChangelogEn
    forceUpdate = $false

    # Windows Desktop Self-Updater fields
    winVersionCode = $VersionCode
    winVersionName = $VersionName
    winUrl = "$CleanBase/$ZipName"
    winSha256 = $Sha256
    winChangelog_fa = $ChangelogFa
    winChangelog_en = $ChangelogEn

    # Optional nested block (also read automatically by KeepConnect Pro Windows)
    windows = [ordered]@{
        versionCode = $VersionCode
        versionName = $VersionName
        url = "$CleanBase/$ZipName"
        sha256 = $Sha256
        changelog_fa = $ChangelogFa
        changelog_en = $ChangelogEn
        forceUpdate = $false
    }
}

$JsonPath = Join-Path $OutDir "update.json"
$Manifest | ConvertTo-Json -Depth 5 | Set-Content -Path $JsonPath -Encoding UTF8

Write-Host ""
Write-Host "=== VPS Release Package Ready ===" -ForegroundColor Green
Write-Host "ZIP File : $ZipPath"
Write-Host "SHA-256  : $Sha256"
Write-Host "Manifest : $JsonPath"
Write-Host ""
Write-Host "Upload BOTH files to your VPS (e.g. /var/www/html/keepconnect/):" -ForegroundColor Yellow
Write-Host "  scp `"$ZipPath`" `"$JsonPath`" root@YOUR_VPS_IP:/var/www/html/keepconnect/"
Write-Host ""
Write-Host "Then paste this URL in KeepConnect Pro -> Settings -> Check for Update:" -ForegroundColor Cyan
Write-Host "  $CleanBase/update.json"
