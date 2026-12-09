"""Adapter ScenarioRunner (``vehicsim_aeb_control.py``) với ``carla``/``srunner`` giả: chạy được không cần CARLA.

Phần giả làm đúng hai hành vi đã đọc trong ScenarioRunner/CARLA 0.9.16: ``NpcVehicleControl.run_step`` lấy lệnh từ ``LocalPlanner.run_step`` rồi
``apply_control``; ``Vehicle.get_control()`` chỉ trả lệnh đã có hiệu lực ở tick trước.
"""

from __future__ import annotations

import importlib
import sys
import types
from types import SimpleNamespace

import pytest


class FakeControl(SimpleNamespace):
    pass


class FakeVehicle:
    def __init__(self) -> None:
        self.is_alive = True
        self.applied: list[FakeControl] = []
        self._ticked = FakeControl(steer=0.0, throttle=0.0, brake=0.0)

    def tick(self) -> None:  # server tick: lệnh cuối cùng của tick này có hiệu lực
        if self.applied:
            self._ticked = self.applied[-1]

    def get_control(self) -> FakeControl:
        return FakeControl(**vars(self._ticked))

    def apply_control(self, control: FakeControl) -> None:
        self.applied.append(control)

    def get_transform(self):  # noqa: ANN201
        return SimpleNamespace(location=SimpleNamespace(x=0.0, y=0.0), get_forward_vector=lambda: SimpleNamespace(x=1.0, y=0.0))

    def get_velocity(self):  # noqa: ANN201
        return SimpleNamespace(x=11.0, y=0.0)


class FakePlanner:
    def __init__(self) -> None:
        self.calls = 0

    def run_step(self, debug: bool = False) -> FakeControl:
        self.calls += 1
        return FakeControl(steer=0.1 * self.calls, throttle=0.5, brake=0.0)


class FakeNpcVehicleControl:
    def __init__(self, actor, args=None) -> None:  # noqa: ANN001
        self._actor = actor
        self._local_planner = FakePlanner()
        self._target_speed = 11.0
        self._init_speed = False

    def run_step(self) -> None:
        control = self._local_planner.run_step(debug=False)
        self._actor.apply_control(control)

    def reset(self) -> None:
        pass


class FakeBridge:
    def __init__(self, log) -> None:  # noqa: ANN001
        self.requests: list[str] = []
        self.steps: list[dict] = []

    def request(self, op: str, timeout: float = 10.0, **fields) -> dict:
        self.requests.append(op)
        if op == "step":
            self.steps.append(fields)
        if op == "open":
            return {"physics": {}, "constants": {"pedestrian_start_y_m": -3.6}}
        return {"skip": False, "decel_cmd": 3.0, "braking": True, "pedal": 0.6, "finished": None}

    def close(self, grace_s: float = 5.0) -> None:
        pass


@pytest.fixture
def adapter(monkeypatch: pytest.MonkeyPatch):  # noqa: ANN201
    carla = types.ModuleType("carla")
    carla.VehicleControl = FakeControl
    carla.Vector3D = lambda *a: a
    modules = {
        "carla": carla,
        "srunner": types.ModuleType("srunner"),
        "srunner.scenariomanager": types.ModuleType("srunner.scenariomanager"),
        "srunner.scenariomanager.actorcontrols": types.ModuleType("srunner.scenariomanager.actorcontrols"),
        "srunner.scenariomanager.actorcontrols.npc_vehicle_control": types.ModuleType("npc_vehicle_control"),
        "srunner.scenariomanager.carla_data_provider": types.ModuleType("carla_data_provider"),
        "srunner.scenariomanager.timer": types.ModuleType("timer"),
    }
    modules["srunner.scenariomanager.actorcontrols.npc_vehicle_control"].NpcVehicleControl = FakeNpcVehicleControl
    clock = SimpleNamespace(t=0.0, frame=0, params=[])
    modules["srunner.scenariomanager.carla_data_provider"].CarlaDataProvider = SimpleNamespace(
        update_osc_global_params=lambda params: clock.params.append(params))
    modules["srunner.scenariomanager.timer"].GameTime = SimpleNamespace(get_time=lambda: clock.t, get_frame=lambda: clock.frame)
    for name, module in modules.items():
        monkeypatch.setitem(sys.modules, name, module)
    monkeypatch.delitem(sys.modules, "vehicsim_aeb_control", raising=False)
    module = importlib.import_module("vehicsim_aeb_control")
    monkeypatch.setattr(module, "Bridge", FakeBridge)
    return module, clock


def test_brake_override_keeps_this_ticks_steering(adapter, tmp_path) -> None:  # noqa: ANN001
    module, clock = adapter
    ego = FakeVehicle()
    ctrl = module.VehicsimAebControl(ego, {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc15"})
    # Bỏ qua _initialize (cần world CARLA): đặt sẵn trạng thái sau khi đã thấy người đi bộ.
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = SimpleNamespace(get_location=lambda: SimpleNamespace(x=20.0, y=-3.6), get_velocity=lambda: SimpleNamespace(x=0.0, y=1.0))

    for tick in (1, 2, 3):
        clock.t = tick * 0.01
        ctrl.run_step()
        last = ego.applied[-1]
        assert last.steer == pytest.approx(0.1 * tick), "lệnh lái phải là lệnh planner vừa tính ở tick này, không phải tick trước"
        assert (last.throttle, last.brake) == (0.0, 0.6)  # phanh/ga do lõi Java quyết định
        ego.tick()
    assert all("radar" not in step for step in ctrl.bridge.steps), "lõi không yêu cầu radar thì step giữ nguyên như trước ADR-043"


def test_radar_points_of_the_latest_measurement_are_forwarded_raw(adapter, tmp_path) -> None:  # noqa: ANN001
    module, clock = adapter
    ctrl = module.VehicsimAebControl(FakeVehicle(), {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc15"})
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = SimpleNamespace(get_location=lambda: SimpleNamespace(x=20.0, y=-3.6), get_velocity=lambda: SimpleNamespace(x=0.0, y=1.0))
    ctrl.radar = object()  # đã gắn cảm biến; điểm đến qua callback
    clock.t = 0.01
    ctrl.run_step()  # chưa có lần đo nào: gửi danh sách rỗng, không bịa điểm
    ctrl._radar_points = [[22.5, -0.15, 0.03, -10.6]]
    clock.t = 0.02
    ctrl.run_step()
    assert [s["radar"] for s in ctrl.bridge.steps] == [[], [[22.5, -0.15, 0.03, -10.6]]]


class SpeedVehicle(FakeVehicle):
    def __init__(self) -> None:
        super().__init__()
        self.velocity_calls: list = []

    def enable_constant_velocity(self, v) -> None:  # noqa: ANN001
        self.velocity_calls.append(("enable", v))

    def disable_constant_velocity(self) -> None:
        self.velocity_calls.append(("disable",))


class GroundedVehicle(SpeedVehicle):
    """Xe CARLA giả cho chế độ ``speed_hold = horizontal`` (ADR-088): hướng 90° (trục y), đang rơi / bám dốc với vz = −0,4 m/s."""

    def __init__(self) -> None:
        super().__init__()
        self.targets: list = []

    def get_transform(self):  # noqa: ANN201
        return SimpleNamespace(location=SimpleNamespace(x=0.0, y=0.0), rotation=SimpleNamespace(yaw=90.0),
                               get_forward_vector=lambda: SimpleNamespace(x=0.0, y=1.0))

    def get_velocity(self):  # noqa: ANN201
        return SimpleNamespace(x=0.0, y=11.0, z=-0.4)

    def set_target_velocity(self, v) -> None:  # noqa: ANN001
        self.targets.append(v)


def test_v17_holds_horizontal_speed_every_tick_and_lets_gravity_act(adapter, tmp_path) -> None:  # noqa: ANN001
    """ADR-088: chạy đều thì mỗi tick đặt lại vận tốc ngang theo hướng xe và giữ vz; không dùng enable_constant_velocity (xe lơ lửng, TD-70)."""
    module, clock = adapter
    ego = GroundedVehicle()
    ctrl = module.VehicsimAebControl(ego, {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc17",
                                           "speed_hold": "horizontal"})
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = SimpleNamespace(get_location=lambda: SimpleNamespace(x=20.0, y=-3.6), get_velocity=lambda: SimpleNamespace(x=0.0, y=1.0))
    cruise = {"skip": False, "decel_cmd": 0.0, "braking": False, "pedal": 0.0, "finished": None}
    decided = {**cruise, "decel_cmd": 6.0}  # AEB đã quyết định, phanh chưa tác dụng (trễ kích hoạt)
    braking = {**decided, "braking": True, "pedal": 0.7}
    replies = iter([cruise, cruise, decided, braking, braking])
    ctrl.bridge.request = lambda op, timeout=10.0, **f: next(replies)
    held = []
    for tick in range(1, 6):
        clock.t = tick * 0.01
        before = len(ego.targets)
        ctrl.run_step()
        held.append(len(ego.targets) - before)
    assert ego.velocity_calls == [], "v17 không bật enable_constant_velocity"
    assert held == [1, 1, 1, 0, 0], "giữ tốc độ mỗi tick tới khi phanh tác dụng, rồi để bàn đạp quyết định"
    vx, vy, vz = ego.targets[0]
    assert (vx, vy, vz) == (pytest.approx(0.0, abs=1e-9), pytest.approx(11.0), -0.4)  # hướng 90°, tốc độ đích 11 m/s, vz giữ nguyên
    assert ego.applied[-1].brake == 0.7


def test_v17_low_speed_override_also_sets_only_the_horizontal_speed(adapter, tmp_path) -> None:  # noqa: ANN001
    module, clock = adapter
    ego = GroundedVehicle()
    ctrl = module.VehicsimAebControl(ego, {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc17",
                                           "speed_hold": "horizontal"})
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = SimpleNamespace(get_location=lambda: SimpleNamespace(x=20.0, y=-3.6), get_velocity=lambda: SimpleNamespace(x=0.0, y=1.0))
    replies = iter([5.92, 0.0])
    base = {"skip": False, "decel_cmd": 8.0, "braking": True, "pedal": 0.9, "finished": None}
    ctrl.bridge.request = lambda op, timeout=10.0, **f: {**base, "override_speed": next(replies)}
    clock.t = 0.01
    ctrl.run_step()
    assert ego.targets[-1][1] == pytest.approx(5.92) and ego.applied[-1].brake == 0.0
    clock.t = 0.02
    count = len(ego.targets)
    ctrl.run_step()
    assert len(ego.targets) == count and ego.applied[-1].brake == 1.0  # về 0: thôi đặt tốc độ, phanh giữ xe
    assert ego.velocity_calls == []


def test_low_speed_override_sets_speed_then_holds_the_brake(adapter, tmp_path) -> None:  # noqa: ANN001
    """ADR-053: lõi Java trả ``override_speed`` ở vùng tốc độ thấp; worker chỉ đặt tốc độ, rồi giữ phanh khi tốc độ về 0."""
    module, clock = adapter
    ego = SpeedVehicle()
    ctrl = module.VehicsimAebControl(ego, {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc15"})
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = SimpleNamespace(get_location=lambda: SimpleNamespace(x=20.0, y=-3.6), get_velocity=lambda: SimpleNamespace(x=0.0, y=1.0))
    replies = iter([5.92, 5.84, 0.0])
    base = {"skip": False, "decel_cmd": 8.0, "braking": True, "pedal": 0.9, "finished": None}
    ctrl.bridge.request = lambda op, timeout=10.0, **f: {**base, "override_speed": next(replies)}

    final_brakes = []
    for tick in (1, 2, 3):
        clock.t = tick * 0.01
        ctrl.run_step()
        final_brakes.append(ego.applied[-1].brake)  # lệnh cuối của tick (planner cũng apply_control một lần trước đó)
        ego.tick()
    assert ego.velocity_calls == [("enable", (5.92, 0.0, 0.0)), ("enable", (5.84, 0.0, 0.0)), ("disable",)]
    assert final_brakes == [0.0, 0.0, 1.0], "đang đặt tốc độ thì nhả bàn đạp; về 0 thì phanh giữ xe"
    assert ctrl.speed_override is False


class FakeWalker(SimpleNamespace):
    def __init__(self) -> None:
        super().__init__(is_alive=True, physics=[])

    def get_location(self):  # noqa: ANN201
        return SimpleNamespace(x=20.0, y=-3.6)

    def get_velocity(self):  # noqa: ANN201
        return SimpleNamespace(x=0.0, y=1.0)

    def set_simulate_physics(self, enabled: bool) -> None:
        self.physics.append(enabled)


def _finishing_controller(module, tmp_path, ego, reason: str, tail: str | None):  # noqa: ANN001, ANN202
    options = {"out_dir": str(tmp_path), "xosc_file": "x.xosc", "simulator_version": "carla-0.9.16-xosc16"}
    if tail is not None:
        options["video_tail_s"] = tail
    ctrl = module.VehicsimAebControl(ego, options)
    ctrl.initialized, ctrl.started_at = True, 0.0
    ctrl.walker = FakeWalker()
    ctrl.bridge.request = lambda op, timeout=10.0, **f: {"skip": False, "decel_cmd": 0.0, "braking": False, "pedal": 0.0, "finished": reason}
    return ctrl


def _tick(ctrl, clock, frame: int) -> None:  # noqa: ANN001
    clock.frame, clock.t = frame, frame * 0.01
    ctrl.run_step()


def test_without_a_video_tail_a_collision_holds_until_the_cut_frame_then_stops(adapter, tmp_path) -> None:  # noqa: ANN001
    """Lượt không camera (tối ưu/hồi quy): giữ kịch bản tới khung chốt + 3 để recorder ghi đủ ground truth và tiếp xúc như lượt có camera, rồi dừng."""
    import json

    module, clock = adapter
    ego = SpeedVehicle()
    ctrl = _finishing_controller(module, tmp_path, ego, "COLLISION", None)
    ctrl.cruising = True
    _tick(ctrl, clock, 100)
    assert clock.params == []
    assert json.loads((tmp_path / module.EVALUATION_END_FILE).read_text(encoding="utf-8")) == {
        "frame": 100, "end_reason": "COLLISION", "video_tail_s": 0.0, "stop_frames": module.EVALUATION_STOP_FRAMES}
    for frame in (101, 102, 103):  # cùng 3 tick như lượt có camera
        _tick(ctrl, clock, frame)
        assert clock.params == [] and ego.applied[-1].brake == 1.0
    _tick(ctrl, clock, 104)
    assert clock.params == [{"vs_done": 1.0}]
    assert ctrl.walker.physics == [] and ego.velocity_calls == []  # không đoạn đuôi: không thả vật lý, không đổi lệnh xe
    _tick(ctrl, clock, 105)
    assert clock.params == [{"vs_done": 1.0}]  # không đặt lại


def test_only_a_collision_gets_a_video_tail(adapter, tmp_path) -> None:  # noqa: ANN001
    module, clock = adapter
    ctrl = _finishing_controller(module, tmp_path, SpeedVehicle(), "EGO_STOPPED", "2.0")
    _tick(ctrl, clock, 100)
    assert clock.params == [{"vs_done": 1.0}] and not (tmp_path / module.EVALUATION_END_FILE).exists()


def test_video_tail_keeps_the_scored_frames_unchanged_then_lets_physics_take_over(adapter, tmp_path) -> None:  # noqa: ANN001
    import json

    module, clock = adapter
    ego = SpeedVehicle()
    ctrl = _finishing_controller(module, tmp_path, ego, "COLLISION", "2.0")
    ctrl.cruising = True  # lượt AEB tắt: xe đang bị giữ tốc độ khi đâm
    _tick(ctrl, clock, 100)  # lõi chốt kết quả ở frame 100
    assert clock.params == []  # chưa dừng kịch bản
    assert json.loads((tmp_path / module.EVALUATION_END_FILE).read_text(encoding="utf-8")) == {
        "frame": 100, "end_reason": "COLLISION", "video_tail_s": 2.0, "stop_frames": module.EVALUATION_STOP_FRAMES}
    for frame in (101, 102, 103):  # 3 tick như khi chưa có đoạn đuôi: phần CSV đo được giữ nguyên
        _tick(ctrl, clock, frame)
        assert ctrl.walker.physics == [] and ego.velocity_calls == [] and ego.applied[-1].brake == 1.0
    _tick(ctrl, clock, 104)
    assert ctrl.walker.physics == [True] and ego.velocity_calls == [("disable",)]  # CARLA tự tính cú văng, không thêm lực
    for frame in range(105, 400):
        _tick(ctrl, clock, frame)
        if clock.params:
            break
    assert clock.params == [{"vs_done": 1.0}] and clock.t == pytest.approx(3.0)  # dừng sau đúng 2 s mô phỏng
    assert ctrl.walker.physics == [True]
