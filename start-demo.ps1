$ErrorActionPreference = "Stop"
$ProjectRoot = $PSScriptRoot
$TunnelLog = Join-Path $ProjectRoot "cloudflared.log"
$TunnelErrLog = Join-Path $ProjectRoot "cloudflared.err.log"
$CloudflaredExe = Join-Path $ProjectRoot "cloudflared.exe"

if (-not (Test-Path $CloudflaredExe)) {
    Write-Host "ERROR: cloudflared.exe not found in $ProjectRoot" -ForegroundColor Red
    exit 1
}

# Clean up any old process bound to port 5678 or old tunnel so buttons/UI always load the latest version
try {
    $existing = Get-NetTCPConnection -LocalPort 5678 -State Listen -ErrorAction SilentlyContinue
    if ($existing) {
        $existing | Select-Object -ExpandProperty OwningProcess -Unique | ForEach-Object {
            Stop-Process -Id $_ -Force -ErrorAction SilentlyContinue
        }
    }
    Get-Process cloudflared -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    Start-Sleep -Milliseconds 500
} catch {}

Write-Host "1. Starting Cloudflare Quick Tunnel on port 5678..." -ForegroundColor Cyan
if (Test-Path $TunnelLog) { Remove-Item $TunnelLog -Force }
if (Test-Path $TunnelErrLog) { Remove-Item $TunnelErrLog -Force }

$cfProc = Start-Process -FilePath $CloudflaredExe `
    -ArgumentList "tunnel --url http://127.0.0.1:5678 --no-autoupdate" `
    -RedirectStandardOutput $TunnelLog `
    -RedirectStandardError $TunnelErrLog `
    -PassThru -WindowStyle Hidden

$TunnelUrl = $null
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 1
    $combined = ""
    if (Test-Path $TunnelLog) { $combined += (Get-Content $TunnelLog -Raw -ErrorAction SilentlyContinue) }
    if (Test-Path $TunnelErrLog) { $combined += (Get-Content $TunnelErrLog -Raw -ErrorAction SilentlyContinue) }
    if ($combined -match "(https://[a-zA-Z0-9-]+\.trycloudflare\.com)") {
        $TunnelUrl = $Matches[1]
        break
    }
}

if (-not $TunnelUrl) {
    Write-Host "ERROR: Could not detect Cloudflare Tunnel URL. Check cloudflared.err.log" -ForegroundColor Red
    Stop-Process -Id $cfProc.Id -Force -ErrorAction SilentlyContinue
    exit 1
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Green
Write-Host "  LOCAL DASHBOARD:   http://127.0.0.1:5678" -ForegroundColor Cyan
Write-Host "  TUNNEL LIVE:       $TunnelUrl" -ForegroundColor Green
Write-Host "  META CALLBACK URL: $TunnelUrl/webhook/vishva-wa" -ForegroundColor Yellow
Write-Host "  META VERIFY TOKEN: vishva_demo_2026" -ForegroundColor Yellow
Write-Host "==========================================================" -ForegroundColor Green
Write-Host ""

Start-Process "http://127.0.0.1:5678"

Write-Host "2. Starting Vishva Agrovet Server (Ctrl+C to stop)..." -ForegroundColor Cyan
try {
    & node --use-system-ca (Join-Path $ProjectRoot "demo-server.js")
}
finally {
    Write-Host "Stopping Cloudflare Tunnel..." -ForegroundColor Yellow
    Stop-Process -Id $cfProc.Id -Force -ErrorAction SilentlyContinue
}
