<#
One-time setup for VehicSim BoTorch MOBO Python environment (mobo\.venv) on Windows.
Installs CPU-only PyTorch first to avoid multi-GB CUDA downloads, then installs mobo\requirements.txt.
Usage:
  powershell -ExecutionPolicy Bypass -File .\scripts\setup-mobo.ps1
(ASCII only on purpose: Windows PowerShell 5.1 misreads UTF-8 without BOM.)
#>
param(
    [switch]$WithDevTools
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$venvRoot = Join-Path $repoRoot 'mobo\.venv'
$python = Join-Path $venvRoot 'Scripts\python.exe'
$requirements = Join-Path $repoRoot 'mobo\requirements.txt'

if (-not (Test-Path -LiteralPath $requirements)) {
    throw "mobo\requirements.txt not found in $repoRoot"
}

function Find-BasePython {
    if (Get-Command py -ErrorAction SilentlyContinue) {
        foreach ($ver in @('-3.12', '-3.11', '-3')) {
            cmd /c "py $ver --version >nul 2>&1"
            if ($LASTEXITCODE -eq 0) {
                return @('py', $ver)
            }
        }
    }
    if (Get-Command python -ErrorAction SilentlyContinue) {
        return @('python')
    }
    throw 'Python >= 3.11 is required to set up mobo/.venv (install Python 3.12).'
}

if (-not (Test-Path -LiteralPath $python)) {
    $base = Find-BasePython
    Write-Host "Creating mobo/.venv using: $($base -join ' ')"
    if ($base.Count -eq 2) {
        & $base[0] $base[1] -m venv $venvRoot
    } else {
        & $base[0] -m venv $venvRoot
    }
    if ($LASTEXITCODE -ne 0) { throw 'Failed to create mobo/.venv.' }
}

$pyVerCheck = & $python -c "import sys; print(f'{sys.version_info.major}.{sys.version_info.minor}'); sys.exit(0 if sys.version_info >= (3, 11) else 1)"
if ($LASTEXITCODE -ne 0) {
    throw "Python $pyVerCheck detected in mobo/.venv, but Python >= 3.11 is recommended for BoTorch. Delete mobo\.venv and install Python 3.12."
}

Write-Host 'Installing CPU-only PyTorch...'
& $python -m pip install --upgrade pip
& $python -m pip install --index-url https://download.pytorch.org/whl/cpu "torch>=2.2.2,<3.0"
if ($LASTEXITCODE -ne 0) { throw 'PyTorch CPU installation failed.' }

Write-Host 'Installing BoTorch MOBO dependencies...'
& $python -m pip install -r $requirements
if ($LASTEXITCODE -ne 0) { throw 'mobo/requirements.txt installation failed.' }

if ($WithDevTools) {
    Write-Host 'Installing pytest and ruff...'
    & $python -m pip install "pytest==8.*" "ruff==0.16.0"
    if ($LASTEXITCODE -ne 0) { throw 'Dev tools installation failed.' }
}

& $python -c "import torch, botorch, gpytorch; print('BoTorch MOBO ready:', torch.__version__, botorch.__version__, gpytorch.__version__)"
if ($LASTEXITCODE -ne 0) { throw 'BoTorch import verification failed.' }

Write-Host 'Ready. Backend will auto-detect mobo\.venv\Scripts\python.exe.'
