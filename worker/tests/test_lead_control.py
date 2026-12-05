"""Controller xe phía trước (``vehicsim_lead_control.py``) với ``carla``/``srunner`` giả: profile tốc độ và cách giữ tốc độ theo phiên bản .xosc."""

from __future__ import annotations

import importlib
import sys
import types
from types import SimpleNamespace

import pytest
from carla_physics import horizontal_velocity


class FakeLead:
    def __init__(self) -> None:
        self.is_alive = True
        self.calls: list = []

    def get_transform(self):  # noqa: ANN201
        return SimpleNamespace(rotation=SimpleNamespace(yaw=0.0))

    def get_velocity(self):  # noqa: ANN201
        return SimpleNamespace(x=9.7, y=0.0, z=-0.5)

    def enable_constant_velocity(self, v) -> None:  # noqa: ANN001
        self.calls.append(("enable", v))

    def disable_constant_velocity(self) -> None:
        self.calls.append(("disable",))

    def set_target_velocity(self, v) -> None:  # noqa: ANN001
        self.calls.append(("target", v))

    def apply_control(self, control) -> None:  # noqa: ANN001
        self.calls.append(("control", control))


@pytest.fixture
def lead_module(monkeypatch: pytest.MonkeyPatch):  # noqa: ANN201
    carla = types.ModuleType("carla")
    carla.Vector3D = lambda *a: a
    carla.VehicleControl = lambda **kw: SimpleNamespace(**kw)
    basic = types.ModuleType("basic_control")

    class BasicControl:
        def __init__(self, actor) -> None:  # noqa: ANN001
            self._actor = actor

    basic.BasicControl = BasicControl
    clock = SimpleNamespace(t=0.0)
    timer = types.ModuleType("timer")
    timer.GameTime = SimpleNamespace(get_time=lambda: clock.t)
    modules = {
        "carla": carla,
        "srunner": types.ModuleType("srunner"),
        "srunner.scenariomanager": types.ModuleType("srunner.scenariomanager"),
        "srunner.scenariomanager.actorcontrols": types.ModuleType("srunner.scenariomanager.actorcontrols"),
        "srunner.scenariomanager.actorcontrols.basic_control": basic,
        "srunner.scenariomanager.timer": timer,
    }
    for name, module in modules.items():
        monkeypatch.setitem(sys.modules, name, module)
    monkeypatch.delitem(sys.modules, "vehicsim_lead_control", raising=False)
    return importlib.import_module("vehicsim_lead_control"), clock


def test_horizontal_velocity_keeps_vertical_speed_and_points_along_the_heading() -> None:
    assert horizontal_velocity(0.0, 10.0, -0.3) == (pytest.approx(10.0), pytest.approx(0.0), -0.3)
    vx, vy, vz = horizontal_velocity(-90.0, 10.0, 0.2)
    assert (vx, vy, vz) == (pytest.approx(0.0, abs=1e-9), pytest.approx(-10.0), 0.2)


def test_v17_lead_holds_only_horizontal_speed_then_brakes_to_a_stop(lead_module) -> None:  # noqa: ANN001
    module, clock = lead_module
    lead = FakeLead()
    ctrl = module.VehicsimLeadControl(lead, {"speed_mps": "9.722", "decel_mps2": "-8", "brake_start_s": "1", "speed_hold": "horizontal"})
    for t in (0.0, 1.5, 2.3):  # chạy đều, đang phanh theo profile, đã dừng
        clock.t = t
        ctrl.run_step()
    targets = [c[1] for c in lead.calls if c[0] == "target"]
    assert [round(v[0], 3) for v in targets] == [9.722, 5.722]  # profile của bộ động học, theo phương ngang
    assert all(v[2] == -0.5 for v in targets)  # vận tốc đứng do vật lý quyết định
    assert not any(c[0] in ("enable", "disable") for c in lead.calls)
    assert lead.calls[-1][0] == "control" and lead.calls[-1][1].hand_brake is True


def test_older_files_keep_constant_velocity_along_the_car_axis(lead_module) -> None:  # noqa: ANN001
    module, clock = lead_module
    lead = FakeLead()
    ctrl = module.VehicsimLeadControl(lead, {"speed_mps": "9.722", "decel_mps2": "-8", "brake_start_s": "1"})
    for t in (0.0, 2.3):
        clock.t = t
        ctrl.run_step()
    assert [c[0] for c in lead.calls] == ["enable", "disable", "control"]
    assert lead.calls[0][1] == (9.722, 0.0, 0.0)
