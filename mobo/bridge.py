"""Persistent line-delimited JSON stdin/stdout bridge for BoTorch MOBO (vsos-mobo/1).

Started lazily by Java backend (PythonMoboClient) so torch/botorch are imported
only once per backend lifetime instead of paying startup cost on every trial.
"""

from __future__ import annotations

import json
import sys
import traceback
from pathlib import Path
from typing import Any

# Allow running both `python -m mobo.bridge` and `python mobo/bridge.py`.
REPO_ROOT = Path(__file__).resolve().parent.parent
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from mobo.engine import propose  # noqa: E402

PROTOCOL = "vsos-mobo/1"


def handle(request: dict[str, Any]) -> dict[str, Any]:
    cmd = request.get("cmd")
    if cmd == "ping":
        return {"ok": True, "protocol": PROTOCOL, "engine": "botorch"}
    if cmd == "propose":
        result = propose(request["payload"])
        return {"ok": True, "result": result}
    return {"ok": False, "error": f"unknown command: {cmd}"}


def main() -> int:
    for raw_line in sys.stdin:
        line = raw_line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
            resp = handle(req)
        except Exception as exc:  # noqa: BLE001
            traceback.print_exc(file=sys.stderr)
            resp = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}
        sys.stdout.write(json.dumps(resp) + "\n")
        sys.stdout.flush()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
