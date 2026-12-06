"""100% BoTorch Multi-Objective Bayesian Optimization (qEHVI) for VehicSim AEB tuning.

Minimizes 3 AEB objectives (ADR-040):
  1. rms_jerk (m/s^3)
  2. impact_speed (m/s)
  3. stopping_distance (m)
over 4 AEB parameters:
  TTC_THRESHOLD, BRAKE_ACTIVATION_DELAY, BRAKE_BUILDUP_RATE, MAX_DECELERATION.

Because BoTorch maximizes objectives by convention, normalized objectives in [0, 1]^3
are negated to [-1, 0]^3 with reference point (-1.1, -1.1, -1.1).
"""

from __future__ import annotations

import math
import warnings
from typing import Any

import torch
from botorch.acquisition.multi_objective.monte_carlo import (
    qExpectedHypervolumeImprovement,
)
from botorch.fit import fit_gpytorch_mll
from botorch.models import ModelListGP, SingleTaskGP
from botorch.models.transforms.outcome import Standardize
from botorch.optim import optimize_acqf
from botorch.sampling.normal import SobolQMCNormalSampler
from botorch.utils.multi_objective.box_decompositions.non_dominated import (
    FastNondominatedPartitioning,
)
from botorch.utils.multi_objective.pareto import is_non_dominated
from botorch.utils.sampling import draw_sobol_samples
from botorch.utils.transforms import normalize, unnormalize
from gpytorch.kernels import RBFKernel, ScaleKernel
from gpytorch.mlls import SumMarginalLogLikelihood

PARAM_KEYS = (
    "TTC_THRESHOLD",
    "BRAKE_ACTIVATION_DELAY",
    "BRAKE_BUILDUP_RATE",
    "MAX_DECELERATION",
)
INITIAL_DESIGN = "INITIAL_DESIGN"
ACQUISITION = "ACQUISITION"

DEDUP_TOLERANCE = 0.04
MC_SAMPLES = 64
NUM_RESTARTS = 10
RAW_SAMPLES = 128
REF_POINT = (-1.1, -1.1, -1.1)
DTYPE = torch.double


def _parse_bounds(bounds_map: dict[str, list[float]]) -> torch.Tensor:
    lows: list[float] = []
    highs: list[float] = []
    for key in PARAM_KEYS:
        pair = bounds_map[key]
        lo, hi = float(pair[0]), float(pair[1])
        if not (math.isfinite(lo) and math.isfinite(hi)) or lo > hi:
            raise ValueError(f"invalid bounds for {key}: [{lo}, {hi}]")
        lows.append(lo)
        highs.append(hi)
    return torch.tensor([lows, highs], dtype=DTYPE)


def _normalize_x(x_raw: torch.Tensor, bounds: torch.Tensor) -> torch.Tensor:
    span = bounds[1] - bounds[0]
    safe_bounds = bounds.clone()
    zero_mask = span <= 1e-12
    safe_bounds[1, zero_mask] = safe_bounds[0, zero_mask] + 1.0
    x_unit = normalize(x_raw, safe_bounds)
    if zero_mask.any():
        x_unit = x_unit.clone()
        x_unit[..., zero_mask] = 0.0
    return x_unit.clamp(0.0, 1.0)


def _unnormalize_to_dict(x_unit: torch.Tensor, bounds: torch.Tensor) -> dict[str, float]:
    raw = unnormalize(x_unit.clamp(0.0, 1.0), bounds).tolist()
    result: dict[str, float] = {}
    for idx, key in enumerate(PARAM_KEYS):
        lo = float(bounds[0, idx].item())
        hi = float(bounds[1, idx].item())
        val = round(float(raw[idx]), 3)
        result[key] = max(lo, min(hi, val))
    return result


def _is_valid_trial(trial: dict[str, Any]) -> bool:
    if bool(trial.get("constraint_violated")):
        return False
    for field in ("rms_jerk", "impact_speed", "stopping_distance"):
        val = trial.get(field)
        if val is None or not math.isfinite(float(val)):
            return False
    return True


def _is_near_duplicate(candidate_unit: torch.Tensor, evaluated_unit: torch.Tensor) -> bool:
    if evaluated_unit.numel() == 0:
        return False
    dists = torch.cdist(candidate_unit.unsqueeze(0), evaluated_unit).squeeze(0)
    return bool((dists < DEDUP_TOLERANCE).any().item())


def _normalize_objectives_for_maximize(y_raw: torch.Tensor) -> torch.Tensor:
    """Normalize MINIMIZE objectives to [0, 1]^3 and negate to [-1, 0]^3 for BoTorch MAXIMIZE."""
    y_min = y_raw.min(dim=0).values
    y_max = y_raw.max(dim=0).values
    span = y_max - y_min
    safe_span = torch.where(span > 1e-12, span, torch.ones_like(span))
    y_norm = torch.where(span > 1e-12, (y_raw - y_min) / safe_span, torch.zeros_like(y_raw))
    return -y_norm


def _compute_pareto_numbers(valid_trials: list[dict[str, Any]]) -> list[int]:
    if not valid_trials:
        return []
    y_raw = torch.tensor(
        [
            [
                float(t["rms_jerk"]),
                float(t["impact_speed"]),
                float(t["stopping_distance"]),
            ]
            for t in valid_trials
        ],
        dtype=DTYPE,
    )
    # BoTorch is_non_dominated assumes MAXIMIZE; negate for MINIMIZE objectives.
    mask = is_non_dominated(-y_raw)
    nums = [int(t["trial_number"]) for t, keep in zip(valid_trials, mask.tolist()) if keep]
    return sorted(nums)


def propose(payload: dict[str, Any]) -> dict[str, Any]:
    """Propose the next 4-parameter AEB configuration using BoTorch."""
    bounds = _parse_bounds(payload["bounds"])
    n_initial_points = int(payload.get("n_initial_points", 5))
    seed = int(payload.get("seed", 42))
    trials: list[dict[str, Any]] = list(payload.get("trials") or [])

    torch.manual_seed(seed + len(trials))

    unit_bounds = torch.stack(
        [torch.zeros(len(PARAM_KEYS), dtype=DTYPE), torch.ones(len(PARAM_KEYS), dtype=DTYPE)]
    )

    if trials:
        eval_x_raw = torch.tensor(
            [[float(t["params"][k]) for k in PARAM_KEYS] for t in trials],
            dtype=DTYPE,
        )
        evaluated_unit = _normalize_x(eval_x_raw, bounds)
    else:
        evaluated_unit = torch.empty((0, len(PARAM_KEYS)), dtype=DTYPE)

    valid_trials = [t for t in trials if _is_valid_trial(t)]
    pareto_numbers = _compute_pareto_numbers(valid_trials)

    # Phase 1: Sobol initial design until n_initial_points valid trials exist.
    if len(valid_trials) < n_initial_points:
        sobol = draw_sobol_samples(
            bounds=unit_bounds,
            n=64,
            q=1,
            seed=seed + len(trials),
        ).squeeze(1)
        chosen = sobol[0]
        for cand in sobol:
            if not _is_near_duplicate(cand, evaluated_unit):
                chosen = cand
                break
        return {
            "proposed_params": _unnormalize_to_dict(chosen, bounds),
            "sampling_source": INITIAL_DESIGN,
            "acquisition_value": None,
            "pareto_trial_numbers": pareto_numbers,
            "engine": "botorch",
        }

    # Phase 2: 3 independent SingleTaskGP models (RBF kernel) + qEHVI + optimize_acqf.
    train_x_raw = torch.tensor(
        [[float(t["params"][k]) for k in PARAM_KEYS] for t in valid_trials],
        dtype=DTYPE,
    )
    train_x = _normalize_x(train_x_raw, bounds)

    train_y_raw = torch.tensor(
        [
            [
                float(t["rms_jerk"]),
                float(t["impact_speed"]),
                float(t["stopping_distance"]),
            ]
            for t in valid_trials
        ],
        dtype=DTYPE,
    )
    train_y = _normalize_objectives_for_maximize(train_y_raw)

    models: list[SingleTaskGP] = []
    for m in range(3):
        y_col = train_y[:, m : m + 1]
        use_standardize = y_col.shape[0] > 1 and float(y_col.std().item()) > 1e-9
        gp = SingleTaskGP(
            train_X=train_x,
            train_Y=y_col,
            covar_module=ScaleKernel(RBFKernel(ard_num_dims=len(PARAM_KEYS))),
            outcome_transform=Standardize(m=1) if use_standardize else None,
        )
        models.append(gp)

    model = ModelListGP(*models)
    mll = SumMarginalLogLikelihood(model.likelihood, model)
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        fit_gpytorch_mll(mll)

    ref_point = torch.tensor(REF_POINT, dtype=DTYPE)
    partitioning = FastNondominatedPartitioning(ref_point=ref_point, Y=train_y)
    sampler = SobolQMCNormalSampler(
        sample_shape=torch.Size([MC_SAMPLES]),
        seed=seed + len(trials),
    )
    acqf = None
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        acqf = qExpectedHypervolumeImprovement(
            model=model,
            ref_point=ref_point.tolist(),
            partitioning=partitioning,
            sampler=sampler,
        )
        candidates, acq_values = optimize_acqf(
            acq_function=acqf,
            bounds=unit_bounds,
            q=1,
            num_restarts=NUM_RESTARTS,
            raw_samples=RAW_SAMPLES,
            return_best_only=False,
        )

    order = torch.argsort(acq_values, descending=True)
    chosen_unit: torch.Tensor | None = None
    chosen_val = 0.0
    for idx in order.tolist():
        cand = candidates[idx, 0]
        if not _is_near_duplicate(cand, evaluated_unit):
            chosen_unit = cand
            chosen_val = float(acq_values[idx].item())
            break

    # Fallback if all L-BFGS-B restarts converged near previously evaluated points.
    if chosen_unit is None:
        pool = draw_sobol_samples(
            bounds=unit_bounds,
            n=256,
            q=1,
            seed=seed + len(trials) + 997,
        )
        with torch.no_grad():
            pool_vals = acqf(pool)
        pool_order = torch.argsort(pool_vals, descending=True)
        for idx in pool_order.tolist():
            cand = pool[idx, 0]
            if not _is_near_duplicate(cand, evaluated_unit):
                chosen_unit = cand
                chosen_val = float(pool_vals[idx].item())
                break
        if chosen_unit is None:
            best_idx = int(order[0].item())
            chosen_unit = candidates[best_idx, 0]
            chosen_val = float(acq_values[best_idx].item())

    return {
        "proposed_params": _unnormalize_to_dict(chosen_unit, bounds),
        "sampling_source": ACQUISITION,
        "acquisition_value": round(max(0.0, chosen_val), 6),
        "pareto_trial_numbers": pareto_numbers,
        "engine": "botorch",
    }
