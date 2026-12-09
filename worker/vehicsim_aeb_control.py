"""Controller ScenarioRunner cho ego: lớp CARLA mỏng, KHÔNG có logic AEB (ADR-042).

Mỗi tick: đọc trạng thái CARLA (ego, mục tiêu — người đi bộ hoặc xe phía trước ``lead`` theo ADR-050 — va chạm), gửi cho lõi Java qua ``bridge.Bridge``, nhận lệnh phanh và áp vào xe. Khung tọa độ, đo giảm tốc, AEB,
bàn đạp phanh, điều kiện kết thúc, chấm điểm và ghi ``result.json`` đều ở ``com.vsos.core`` (xem ``bridge.py``).

Module/class name tuân theo ActorControl của ScenarioRunner: vehicsim_aeb_control -> VehicsimAebControl.
Chỉ được import trong tiến trình ScenarioRunner có CARLA, không ở backend hoặc lõi mô phỏng.
"""

from __future__ import annotations

import json
from pathlib import Path

import carla
from bridge import Bridge, BridgeError
from carla_physics import (
    SPEED_HOLD,
    SPEED_HOLD_HORIZONTAL,
    apply_physics_overrides,
    hold_horizontal_speed,
    physics_snapshot,
)
from sensor_recorder import EVALUATION_END_FILE, EVALUATION_STOP_FRAMES
from srunner.scenariomanager.actorcontrols.npc_vehicle_control import NpcVehicleControl
from srunner.scenariomanager.carla_data_provider import CarlaDataProvider
from srunner.scenariomanager.timer import GameTime

COLLISION = "COLLISION"  # lý do kết thúc lõi Java trả về (Evaluation.OUTCOME_COLLISION)


class VehicsimAebControl(NpcVehicleControl):
    def __init__(self, actor, args=None):  # noqa: ANN001 - interface ScenarioRunner
        super().__init__(actor, args)
        # NpcVehicleControl.run_step tự apply_control lệnh của LocalPlanner; actor.get_control() sau đó trả lệnh của TICK TRƯỚC (CARLA chỉ cập nhật khi tick),
        # nên giữ lại đúng lệnh planner vừa tính trong tick này để lấy góc lái hiện tại.
        self._planned = None
        planner_step = self._local_planner.run_step

        def capture(*a, **kw):  # noqa: ANN002, ANN003 - bọc nguyên chữ ký LocalPlanner.run_step
            self._planned = planner_step(*a, **kw)
            return self._planned

        self._local_planner.run_step = capture
        options = args or {}
        self.out = Path(options["out_dir"])
        self.bridge = Bridge(self.out / "bridge.log")
        try:
            request = {"xosc": options["xosc_file"], "out_dir": str(self.out), "simulator_version": options["simulator_version"]}
            if options.get("full_brake_decel") is not None:
                request["full_brake_decel"] = float(options["full_brake_decel"])
            opened = self.bridge.request("open", timeout=30.0, **request)
            physics = opened.get("physics") or {}
            if physics:
                control = actor.get_physics_control()
                apply_physics_overrides(control, physics, carla.Vector3D)
                actor.apply_physics_control(control)
        except Exception:
            self.bridge.close(grace_s=2.0)
            raise
        self.pedestrian_start_y = opened["constants"]["pedestrian_start_y_m"]
        # Lõi Java cho biết mục tiêu là người đi bộ hay xe phía trước và role_name của actor trong .xosc.
        target = opened.get("target") or {"kind": "pedestrian", "role": "pedestrian"}
        self.target_vehicle = target["kind"] == "vehicle"
        self.target_role = target["role"]
        # Radar chạy bóng (ADR-043): thuộc tính lấy từ lõi Java; ở đây chỉ gắn cảm biến và chuyển điểm thô, không lọc/bám.
        self.radar_attributes = opened.get("radar") or {}
        self.radar = None
        self._radar_points: list[list[float]] | None = None
        self.walker = None
        self.started_at = None
        self.initialized = False
        self.cruising = False
        self.speed_override = False  # lõi Java đang đặt tốc độ xe ở vùng tốc độ thấp (ADR-053)
        self.finished = False
        self.collision_types: list[str] = []
        self.sensor = None
        # Đoạn đuôi video sau va chạm (giây mô phỏng); run_xosc.py chỉ đặt > 0 khi lượt có ghi camera.
        self.video_tail_s = max(0.0, float(options.get("video_tail_s") or 0))
        self._finish_frame: int | None = None  # khác None: lõi đã chốt va chạm, đang giữ kịch bản tới khung chốt + EVALUATION_STOP_FRAMES
        self._tail_until: float | None = None
        self._released = False
        # Cách giữ tốc độ (ADR-088): .xosc v17 có speed_hold = horizontal — đặt lại vận tốc ngang mỗi tick để xe tiếp đất; file cũ giữ
        # enable_constant_velocity theo trục xe như trước.
        self.horizontal_hold = options.get(SPEED_HOLD) == SPEED_HOLD_HORIZONTAL
        self._held_speed: float | None = None

    def _hold_speed(self, speed: float) -> None:
        """Giữ tốc độ ``speed`` (m/s) theo hướng xe: v17 ghi lại để áp mỗi tick (:meth:`run_step`), file cũ bật ``enable_constant_velocity``."""
        if self.horizontal_hold:
            self._held_speed = speed
        else:
            self._actor.enable_constant_velocity(carla.Vector3D(speed, 0.0, 0.0))

    def _release_speed(self) -> None:
        """Thôi giữ tốc độ để vật lý (bàn đạp) quyết định."""
        if self.horizontal_hold:
            self._held_speed = None
        else:
            self._actor.disable_constant_velocity()

    def _initialize(self) -> bool:
        world = self._actor.get_world()
        pattern = "vehicle.*" if self.target_vehicle else "walker.*"
        self.walker = next((a for a in world.get_actors().filter(pattern) if a.attributes.get("role_name") == self.target_role), None)
        if self.walker is None:
            return False
        transform = self._actor.get_transform()
        forward, right = transform.get_forward_vector(), transform.get_right_vector()
        location = self.walker.get_location()
        front_offset = self._actor.bounding_box.extent.x + self._actor.bounding_box.location.x
        self.started_at = GameTime.get_time()
        self.sensor = world.spawn_actor(world.get_blueprint_library().find("sensor.other.collision"), carla.Transform(), attach_to=self._actor)
        self.sensor.listen(lambda event: self.collision_types.append(event.other_actor.type_id))
        if self.radar_attributes:
            radar_bp = world.get_blueprint_library().find("sensor.other.radar")
            for key, value in self.radar_attributes.items():
                radar_bp.set_attribute(key, str(value))
            self.radar = world.spawn_actor(radar_bp, carla.Transform(carla.Location(x=front_offset + 0.1, z=1.0)), attach_to=self._actor)
            # Callback chạy ở luồng cảm biến: gán cả danh sách một lần (nguyên tử trong CPython), run_step đọc lần đo mới nhất.
            self.radar.listen(lambda data: setattr(self, "_radar_points",
                                                   [[round(d.depth, 3), round(d.azimuth, 5), round(d.altitude, 5), round(d.velocity, 3)] for d in data]))
        # Đọc lại thông số CARLA thực sự áp cho xe (sau khi ép ở __init__ và đã qua vài tick), ghi vào result.json để đối chiếu.
        applied = physics_snapshot(self._actor.get_physics_control(), self._actor.bounding_box.extent)
        target = {}
        if self.target_vehicle:  # kích thước thật của xe mục tiêu theo bounding box; tâm bbox có thể lệch gốc actor
            box = self.walker.bounding_box
            target = {"target_size": [box.extent.x * 2, box.extent.y * 2], "target_center_offset": box.location.x}
        self.bridge.request("init", ego={"fwd": [forward.x, forward.y], "right": [right.x, right.y]}, walker=[location.x, location.y],
                            front_offset=front_offset,
                            carla={"map": world.get_map().name, "blueprint": self._actor.type_id, "physics": applied,
                                   "target_blueprint": self.walker.type_id}, **target)
        self.initialized = True
        return True

    def run_step(self) -> None:
        self._control_step()
        # v17: vận tốc ngang phải đặt lại mỗi tick (set_target_velocity chỉ có hiệu lực cho bước vật lý kế tiếp).
        if self.horizontal_hold and self._held_speed is not None and self._actor and self._actor.is_alive:
            hold_horizontal_speed(self._actor, self._held_speed, carla.Vector3D)

    def _control_step(self) -> None:
        if not self._actor or not self._actor.is_alive:
            return
        if self.finished:
            if self.speed_override:
                self._release_speed()
                self.speed_override = False
            if self._finish_frame is not None:
                self._after_collision_step()
            self._actor.apply_control(carla.VehicleControl(brake=1.0))
            return
        if not self.initialized and not self._initialize():
            super().run_step()
            return
        t = round(GameTime.get_time() - self.started_at, 3)
        transform, velocity = self._actor.get_transform(), self._actor.get_velocity()
        forward = transform.get_forward_vector()
        location, ped_velocity = self.walker.get_location(), self.walker.get_velocity()
        extra = {"radar": self._radar_points or []} if self.radar is not None else {}
        reply = self.bridge.request(
            "step", t=t,
            ego={"loc": [transform.location.x, transform.location.y], "fwd": [forward.x, forward.y], "vel": [velocity.x, velocity.y]},
            ped={"loc": [location.x, location.y], "vel": [ped_velocity.x, ped_velocity.y]},
            walker_hit=any(name.startswith("walker.") for name in self.collision_types),
            target_hit=self.target_vehicle and any(name.startswith("vehicle.") for name in self.collision_types), **extra)
        if reply["skip"]:  # cùng tick đã xử lý
            return
        if reply["decel_cmd"] > 0:  # AEB đang yêu cầu phanh: thôi giữ tốc độ không đổi
            self._init_speed = False
            if self.cruising:
                self._release_speed()
                self.cruising = False
        # ScenarioRunner lo bám làn; quyết định phanh đến từ lõi Java, không dùng BehaviorAgent để né nguy hiểm.
        self._planned = None
        super().run_step()
        if self._planned is None:  # actor vừa mất giữa tick: NpcVehicleControl đã thoát sớm
            return
        control = self._planned
        control.throttle = 0.0
        control.brake = reply["pedal"] if reply["braking"] else 0.0
        # Vùng tốc độ thấp (ADR-053): lõi Java trả tốc độ cần đặt thay cho bàn đạp; worker chỉ thực thi.
        speed = reply.get("override_speed")
        if speed is not None:
            if speed > 0.0:
                self._hold_speed(speed)
                self.speed_override = True
                control.brake = 0.0
            else:
                if self.speed_override:
                    self._release_speed()
                    self.speed_override = False
                control.brake = 1.0
        if not reply["braking"] and not self.cruising and self._target_speed > 0:
            self._hold_speed(self._target_speed)
            self.cruising = True
        self._actor.apply_control(control)
        if reply["finished"]:
            self.finished = True
            if reply["finished"] == COLLISION:
                # result.json đã ghi. Giữ kịch bản tới khung chốt + EVALUATION_STOP_FRAMES để recorder ghi đủ ground truth và sự kiện tiếp xúc của
                # CARLA (cảm biến va chạm có thể báo sau lõi 1–2 tick), có camera hay không; lượt có camera quay thêm đoạn đuôi video (_after_collision_step).
                self._finish_frame = GameTime.get_frame()
                if self.video_tail_s > 0:
                    self._tail_until = GameTime.get_time() + self.video_tail_s
                doc = {"frame": self._finish_frame, "end_reason": reply["finished"], "video_tail_s": self.video_tail_s,
                       "stop_frames": EVALUATION_STOP_FRAMES}
                (self.out / EVALUATION_END_FILE).write_text(json.dumps(doc), encoding="utf-8")
            else:
                CarlaDataProvider.update_osc_global_params({"vs_done": 1.0})

    def _after_collision_step(self) -> None:
        """Sau khi lõi chốt va chạm (exec plan 2026-12-05-chay-song-song-carla, giai đoạn 1b): không vào kết quả.

        ``EVALUATION_STOP_FRAMES`` tick đầu giữ y như trước (CSV đo cắt ở đó). Lượt không camera dừng kịch bản ngay sau đó. Lượt có camera thôi giữ tốc
        độ không đổi và bật vật lý cho người đi bộ để CARLA tự tính chuyển động sau cú đâm (không thêm lực giả); hết ``video_tail_s`` thì dừng kịch bản.
        """
        if GameTime.get_frame() <= self._finish_frame + EVALUATION_STOP_FRAMES:
            return
        if self._tail_until is None:  # không có đoạn đuôi video
            self._finish_frame = None
            CarlaDataProvider.update_osc_global_params({"vs_done": 1.0})
            return
        if not self._released:
            self._released = True
            if self.cruising:  # lượt AEB tắt: xe đang bị giữ tốc độ; để vật lý (phanh 100 %) quyết định
                self._release_speed()
                self.cruising = False
            if not self.target_vehicle and self.walker is not None and self.walker.is_alive:
                try:
                    self.walker.set_simulate_physics(True)
                except RuntimeError:
                    pass  # không bật được thì video vẫn có đoạn đuôi, chỉ không có cảnh văng
        if GameTime.get_time() >= self._tail_until:
            self._tail_until = self._finish_frame = None
            CarlaDataProvider.update_osc_global_params({"vs_done": 1.0})

    def reset(self) -> None:
        try:
            if self._actor and self._actor.is_alive:
                if self.initialized and not self.finished:
                    try:
                        self.bridge.request("finish", reason="TIMEOUT")
                    except BridgeError:
                        pass  # không có kết quả hợp lệ thì run.py báo lỗi; không tự bịa kết quả
                if self.cruising:
                    self._release_speed()
            for sensor in (self.sensor, self.radar):
                if sensor is not None:
                    try:
                        sensor.stop()
                        sensor.destroy()
                    except RuntimeError:
                        pass
        finally:
            self.bridge.close()
        super().reset()
