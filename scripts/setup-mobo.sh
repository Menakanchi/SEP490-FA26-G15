#!/usr/bin/env bash
# One-time setup for VehicSim BoTorch MOBO Python environment (mobo/.venv) on macOS / Linux.
# Usage:
#   bash scripts/setup-mobo.sh
#   bash scripts/setup-mobo.sh --dev   # also install pytest + ruff
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VENV_DIR="$ROOT/mobo/.venv"
REQ_FILE="$ROOT/mobo/requirements.txt"
WITH_DEV=0
if [ "${1:-}" = "--dev" ]; then
  WITH_DEV=1
fi

find_python() {
  if [ -n "${PYTHON:-}" ] && command -v "$PYTHON" >/dev/null 2>&1; then
    echo "$PYTHON"
    return 0
  fi
  for candidate in python3.12 python3.11 python3 python; do
    if command -v "$candidate" >/dev/null 2>&1; then
      if "$candidate" -c "import sys; sys.exit(0 if sys.version_info >= (3, 11) else 1)" 2>/dev/null; then
        echo "$candidate"
        return 0
      fi
    fi
  done
  echo "ERROR: Python >= 3.11 is required for BoTorch (mobo/.venv). Install Python 3.12 or set PYTHON=/path/to/python3.12." >&2
  exit 1
}

if [ ! -x "$VENV_DIR/bin/python" ]; then
  BASE_PY="$(find_python)"
  echo "[mobo] Creating $VENV_DIR using $BASE_PY..."
  "$BASE_PY" -m venv "$VENV_DIR"
fi

PY="$VENV_DIR/bin/python"
"$PY" -m pip install --upgrade pip

OS_NAME="$(uname -s)"
if [ "$OS_NAME" = "Linux" ]; then
  echo "[mobo] Installing CPU-only PyTorch (Linux)..."
  "$PY" -m pip install --index-url https://download.pytorch.org/whl/cpu "torch>=2.2.2,<3.0"
fi

echo "[mobo] Installing $REQ_FILE..."
"$PY" -m pip install -r "$REQ_FILE"

if [ "$WITH_DEV" -eq 1 ]; then
  echo "[mobo] Installing pytest and ruff..."
  "$PY" -m pip install "pytest==8.*" "ruff==0.16.0"
fi

"$PY" -c "import torch, botorch, gpytorch; print('[mobo] Ready:', torch.__version__, botorch.__version__, gpytorch.__version__)"
