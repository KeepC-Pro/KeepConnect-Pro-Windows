param(
    [string]$Version = "1.2.0",
    [string]$Repo = "KeepC-Pro/KeepConnect-Pro-Windows"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$RelDir = Join-Path $Root "dist\release-v$Version"
if (-not (Test-Path $RelDir)) { throw "Release folder not found: $RelDir" }

$credIn = "protocol=https`nhost=github.com`n`n"
$credOut = $credIn | git credential fill 2>$null
$token = ($credOut | Where-Object { $_ -like "password=*" }) -replace "^password=",""
if (-not $token) { throw "No GitHub credential found in Git Credential Manager." }

$headers = @{
    "Authorization" = "Bearer $token"
    "Accept"        = "application/vnd.github+json"
    "User-Agent"    = "KeepConnectPro-Release"
}

$rel = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/tags/v$Version" -Headers $headers -TimeoutSec 20
$existing = @($rel.assets)
$files = Get-ChildItem $RelDir -File | Sort-Object Length

foreach ($f in $files) {
    $old = $existing | Where-Object { $_.name -eq $f.Name }
    if ($old) {
        Invoke-RestMethod -Method Delete -Uri "https://api.github.com/repos/$Repo/releases/assets/$($old.id)" -Headers $headers -TimeoutSec 20 | Out-Null
    }
    $mime = switch ($f.Extension.ToLower()) {
        ".zip" { "application/zip" }
        ".exe" { "application/vnd.microsoft.portable-executable" }
        ".sig" { "application/pgp-signature" }
        ".asc" { "application/pgp-keys" }
        default { "text/plain" }
    }
    $uploadUrl = "https://uploads.github.com/repos/$Repo/releases/$($rel.id)/assets?name=$([uri]::EscapeDataString($f.Name))"
    Write-Host "Uploading $($f.Name) ($([math]::Round($f.Length/1MB,2)) MB)..." -ForegroundColor Cyan
    $code = & curl.exe -sS --progress-bar -o "$env:TEMP\gh_up.json" -w "%{http_code}" -X POST -H "Expect:" -H "Authorization: Bearer $token" -H "Accept: application/vnd.github+json" -H "Content-Type: $mime" --data-binary "@$($f.FullName)" $uploadUrl
    if ($code -ne "201") {
        throw "Failed uploading $($f.Name) (HTTP $code)"
    }
    Write-Host "  [OK 201] $($f.Name)" -ForegroundColor Green
}
Write-Host "All release assets synced cleanly to https://github.com/$Repo/releases/tag/v$Version" -ForegroundColor Green
