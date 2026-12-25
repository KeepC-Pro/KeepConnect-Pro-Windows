$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

# Prefer JDK 27 (which includes jpackage.exe) for native Windows .exe / portable bundle packaging
$jdk27 = Join-Path $env:USERPROFILE ".jdks\openjdk-27.0.1.1"
if (Test-Path (Join-Path $jdk27 "bin\jpackage.exe")) {
    $env:JAVA_HOME = $jdk27
    Write-Host "Using JDK with jpackage: $jdk27" -ForegroundColor Cyan
}

New-Item -ItemType Directory -Force -Path (Join-Path $PSScriptRoot "build\wix311") | Out-Null
Write-Host "Building KeepConnect Pro Windows portable native app image..." -ForegroundColor Green
& .\gradlew.bat createDistributable -x downloadWix -x unzipWix --no-daemon
if ($LASTEXITCODE -ne 0) {
    throw "Build failed with exit code $LASTEXITCODE"
}

$outDir = Join-Path $PSScriptRoot "build\compose\binaries\main\app\KeepConnectPro"
Write-Host ""
Write-Host "SUCCESS! Standalone Windows app created at:" -ForegroundColor Green
Write-Host "  $outDir\KeepConnectPro.exe" -ForegroundColor Yellow
