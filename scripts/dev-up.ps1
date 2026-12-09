<#
Start VehicSim locally on Windows:
  MySQL + Redis (native services or docker compose fallback)
  Backend  http://localhost:8001  (Spring Boot; simulations run as worker/ Python child processes)
  Frontend http://localhost:3000  (Next.js dev)

Each service opens in its own PowerShell window; close the window to stop it.
Services that are already running are skipped, so running this twice is safe.
Use -Hidden to start service windows in the background (used by dev-carla.ps1).
Usage: double-click scripts\dev-up.cmd, or
       powershell -ExecutionPolicy Bypass -File scripts\dev-up.ps1
(ASCII only on purpose: Windows PowerShell 5.1 misreads UTF-8 without BOM.)
#>
param([switch]$Hidden)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$mvnw = Join-Path $root 'mvnw.cmd'
if (-not (Test-Path $mvnw)) { throw "mvnw.cmd not found in $root" }
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'java not found (JDK 21 required).' }
if (-not (Get-Command python -ErrorAction SilentlyContinue)) { Write-Host 'WARNING: python not on PATH - simulations need Python >= 3.10 (set VEHICSIM_WORKER_PYTHON).' }
if (-not (Test-Path (Join-Path $root 'mobo\.venv\Scripts\python.exe')) -and -not $env:VEHICSIM_MOBO_PYTHON) {
    Write-Host 'WARNING: mobo\.venv not found - run .\scripts\setup-mobo.ps1 once before running MOBO optimization.' -ForegroundColor Yellow
}

# Run a native command silently and return success. Goes through cmd.exe because
# Windows PowerShell 5.1 turns redirected stderr (e.g. compose warnings) into errors.
function Test-Quiet([string]$commandLine) {
    cmd /c "$commandLine >nul 2>&1"
    return $LASTEXITCODE -eq 0
}

function Test-Port([int]$port) {
    [bool](Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
}

function Start-Window([string]$title, [string]$dir, [string]$command) {
    $script = "`$host.UI.RawUI.WindowTitle = '$title'; Set-Location '$dir'; $command"
    $bytes = [System.Text.Encoding]::Unicode.GetBytes($script)
    $encoded = [Convert]::ToBase64String($bytes)
    $serviceWindowStyle = if ($Hidden) { 'Hidden' } else { 'Normal' }
    Start-Process powershell -WorkingDirectory $dir -WindowStyle $serviceWindowStyle -ArgumentList '-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-EncodedCommand', $encoded | Out-Null
    Write-Host "  started: $title"
}

# 1 & 2. MySQL + Redis (native or Docker Desktop)
$hasNativeMysql = Test-Port 3306
if (-not (Test-Port 6379)) {
    if (Get-Command redis-server -ErrorAction SilentlyContinue) {
        Write-Host 'Starting local Redis server...'
        Start-Process redis-server -ArgumentList '--port 6379' -WindowStyle Hidden
        Start-Sleep -Seconds 2
    }
}
$hasNativeRedis = Test-Port 6379

if (-not ($hasNativeMysql -and $hasNativeRedis)) {
    if (-not (Test-Quiet 'docker info')) {
        Write-Host 'Starting Docker Desktop...'
        Start-Process (Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe')
        $deadline = (Get-Date).AddMinutes(4)
        do { Start-Sleep -Seconds 2 } until ((Test-Quiet 'docker info') -or (Get-Date) -gt $deadline)
        if (-not (Test-Quiet 'docker info')) { throw 'Docker did not start within 4 minutes.' }
    }

    Write-Host 'Starting MySQL + Redis via Docker...'
    $compose = "docker compose -f `"$(Join-Path $root 'docker-compose.yml')`""
    if (-not (Test-Quiet "$compose up -d mysql redis")) { throw 'docker compose up failed.' }
    $deadline = (Get-Date).AddMinutes(2)
    do { Start-Sleep -Seconds 2 } until ((Test-Quiet "$compose exec -T mysql mysqladmin ping -h 127.0.0.1 --silent") -or (Get-Date) -gt $deadline)
    Write-Host '  MySQL + Redis ready'
} else {
    Write-Host '  MySQL + Redis ready (native)'
}

# 3. App services
Write-Host 'Starting app services...'
$env:PYTHONIOENCODING = 'utf-8'
if (Test-Port 8001) { Write-Host '  skip: port 8001 already in use (backend running?)' }
else { Start-Window 'VehicSim backend :8001' $root "& '$mvnw' spring-boot:run" }

if (Test-Port 3000) { Write-Host '  skip: port 3000 already in use (frontend running?)' }
else { Start-Window 'VehicSim frontend :3000' (Join-Path $root 'frontend') "`$env:NEXT_PUBLIC_API_URL = 'http://localhost:8001'; npm.cmd run dev -- --port 3000" }

Write-Host ''
Write-Host 'Open http://localhost:3000 (backend health: http://localhost:8001/health, API docs: http://localhost:8001/swagger-ui.html)'
