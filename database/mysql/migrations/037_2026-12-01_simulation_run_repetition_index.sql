-- Migration 037 (renumbered from 035 when merged into main on 01/12/2026).
-- Supports RunService.nextRepetition without changing the repetition definition.
ALTER TABLE simulation_runs
  ADD KEY idx_sr_repetition (scenario_version_id, aeb_version_id, aeb_mode, carla_vehicle_model_id, simulator_version, random_seed);
