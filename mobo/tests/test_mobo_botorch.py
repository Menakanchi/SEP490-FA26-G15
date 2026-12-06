"""Unit & protocol tests for the 100% BoTorch MOBO engine and stdio bridge."""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

from mobo.engine import ACQUISITION, INITIAL_DESIGN, PARAM_KEYS, propose

DEFAULT_BOUNDS = {
    "TTC_THRESHOLD": [0.5, 3.5],
    "BRAKE_ACTIVATION_DELAY": [0.05, 0.45],
    "BRAKE_BUILDUP_RATE": [5.0, 20.0],
    "MAX_DECELERATION": [5.0, 10.0],
}


def _synthetic_objectives(params: dict[str, float]) -> tuple[float, float, float]:
    """Toy MINIMIZE AEB problem with clear trade-off between jerk and stopping distance."""
    ttc = params["TTC_THRESHOLD"]
    delay = params["BRAKE_ACTIVATION_DELAY"]
    buildup = params["BRAKE_BUILDUP_RATE"]
    decel = params["MAX_DECELERATION"]
    rms_jerk = 0.25 * buildup + 0.3 * decel + 0.5 / (delay + 0.05)
    impact_speed = max(0.0, 18.0 - ((ttc - delay) * 8.5 + decel * 0.8))
    stopping_distance = max(8.0, 10.0 + ttc * 4.0 - decel * 0.9)
    return round(rms_jerk, 3), round(impact_speed, 3), round(stopping_distance, 3)


def test_initial_design_is_in_bounds_and_reproducible() -> None:
    payload = {"bounds": DEFAULT_BOUNDS, "n_initial_points": 5, "seed": 42, "trials": []}
    a = propose(payload)
    b = propose(payload)

    assert a == b
    assert a["sampling_source"] == INITIAL_DESIGN
    assert a["acquisition_value"] is None
    assert a["pareto_trial_numbers"] == []
    assert a["engine"] == "botorch"
    for key in PARAM_KEYS:
        lo, hi = DEFAULT_BOUNDS[key]
        assert lo <= a["proposed_params"][key] <= hi


def test_pareto_excludes_dominated_and_violated_trials() -> None:
    trials = [
        {
            "trial_number": 1,
            "params": {"TTC_THRESHOLD": 1.2, "BRAKE_ACTIVATION_DELAY": 0.15, "BRAKE_BUILDUP_RATE": 12.0, "MAX_DECELERATION": 7.5},
            "rms_jerk": 2.0,
            "impact_speed": 0.0,
            "stopping_distance": 15.0,
            "constraint_violated": False,
        },
        {
            "trial_number": 2,
            "params": {"TTC_THRESHOLD": 1.4, "BRAKE_ACTIVATION_DELAY": 0.25, "BRAKE_BUILDUP_RATE": 15.0, "MAX_DECELERATION": 6.0},
            "rms_jerk": 4.0,
            "impact_speed": 5.0,
            "stopping_distance": 20.0,  # dominated by trial 1
            "constraint_violated": False,
        },
        {
            "trial_number": 3,
            "params": {"TTC_THRESHOLD": 2.5, "BRAKE_ACTIVATION_DELAY": 0.10, "BRAKE_BUILDUP_RATE": 8.0, "MAX_DECELERATION": 9.0},
            "rms_jerk": 1.0,
            "impact_speed": 2.0,
            "stopping_distance": 14.0,
            "constraint_violated": False,
        },
        {
            "trial_number": 4,
            "params": {"TTC_THRESHOLD": 3.0, "BRAKE_ACTIVATION_DELAY": 0.08, "BRAKE_BUILDUP_RATE": 6.0, "MAX_DECELERATION": 9.5},
            "rms_jerk": 0.1,
            "impact_speed": 0.0,
            "stopping_distance": 1.0,  # best numbers, but constraint_violated
            "constraint_violated": True,
        },
    ]
    res = propose({"bounds": DEFAULT_BOUNDS, "n_initial_points": 5, "seed": 42, "trials": trials})
    assert res["sampling_source"] == INITIAL_DESIGN  # only 3 valid < 5
    assert res["pareto_trial_numbers"] == [1, 3]


def test_full_botorch_loop_runs_initial_then_qehvi_and_handles_constant_objective() -> None:
    trials: list[dict] = []
    for n in range(1, 8):
        res = propose({"bounds": DEFAULT_BOUNDS, "n_initial_points": 4, "seed": 42, "trials": trials})
        expected_source = INITIAL_DESIGN if n <= 4 else ACQUISITION
        assert res["sampling_source"] == expected_source
        if expected_source == ACQUISITION:
            assert res["acquisition_value"] is not None
            assert res["acquisition_value"] >= 0.0
        for key in PARAM_KEYS:
            lo, hi = DEFAULT_BOUNDS[key]
            assert lo <= res["proposed_params"][key] <= hi

        jerk, _, stop = _synthetic_objectives(res["proposed_params"])
        # Force impact_speed = 0.0 across all trials to verify constant-objective safety.
        trials.append(
            {
                "trial_number": n,
                "params": res["proposed_params"],
                "rms_jerk": jerk,
                "impact_speed": 0.0,
                "stopping_distance": stop,
                "constraint_violated": False,
            }
        )
    assert len(res["pareto_trial_numbers"]) >= 1


def test_stdio_bridge_ping_and_propose() -> None:
    repo_root = Path(__file__).resolve().parent.parent.parent
    proc = subprocess.Popen(
        [sys.executable, str(repo_root / "mobo" / "bridge.py")],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
    )
    assert proc.stdin is not None and proc.stdout is not None
    try:
        proc.stdin.write(json.dumps({"cmd": "ping"}) + "\n")
        proc.stdin.flush()
        pong = json.loads(proc.stdout.readline())
        assert pong == {"ok": True, "protocol": "vsos-mobo/1", "engine": "botorch"}

        req = {
            "cmd": "propose",
            "payload": {"bounds": DEFAULT_BOUNDS, "n_initial_points": 3, "seed": 7, "trials": []},
        }
        proc.stdin.write(json.dumps(req) + "\n")
        proc.stdin.flush()
        reply = json.loads(proc.stdout.readline())
        assert reply["ok"] is True
        assert reply["result"]["sampling_source"] == INITIAL_DESIGN
        assert reply["result"]["engine"] == "botorch"
    finally:
        proc.stdin.close()
        proc.wait(timeout=10)
        assert proc.returncode == 0
