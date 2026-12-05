"""Gắn sensor CARLA lên xe ego và ghi dữ liệu cho AEB — chạy song song với ScenarioRunner.

``trajectory.TrajectoryRecorder`` đọc **ground truth** (``get_location``/``get_velocity``):
đúng tuyệt đối nhưng không phải thứ một AEB thật nhìn thấy. File này ghi thứ cảm biến
**đo được**, để so với ground truth. Theo ADR-040 lõi AEB có 4 tham số chỉnh được (TTC Threshold,
Brake Activation Delay, Max Deceleration, Brake Build-up Rate) và 6 hằng số trong lõi AEB Java
(``com.vsos.core``; ``docs/vehicsim/aeb-parameter-ranges.md``):

====================  ===================================  ======================  ==========================
Sensor CARLA          Ghi gì                               Tham số chỉnh được      Hằng số liên quan
====================  ===================================  ======================  ==========================
``other.radar``       khoảng cách, vận tốc tương đối,      TTC Threshold           Relative Velocity,
                      TTC của mục tiêu gần nhất phía trước                         Prediction Horizon
``other.obstacle``    khoảng cách tới actor động phía      —                       Safety Distance Margin
                      trước (tia dò dọc trục xe)
``other.imu``         gia tốc dọc, jerk                    Max Deceleration,       Jerk Limit
                                                           Brake Build-up Rate
``other.collision``   thời điểm, actor, xung lực va chạm   kết quả COLLISION       —
``camera.rgb``        ảnh PNG (tuỳ chọn ``--camera``)      —                       Detection Confidence
                                                                                   (cần detector chạy trên ảnh)
ground truth          tốc độ ego, throttle/brake           Brake Activation Delay  Actuator Response Time
====================  ===================================  ======================  ==========================

Ba mục tiêu MOBO tính từ ``frames.csv`` + ``collisions.json`` ở ``TelemetryMetricsService.java`` (backend).

Tất cả sensor là **built-in của CARLA**, tạo qua Python API — không gọi dịch vụ ngoài.

Chỉ **đọc**: dùng ``wait_for_tick()`` chứ không ``tick()``, nên không phá chế độ
synchronous của ScenarioRunner — cùng cơ chế với ``follow_hero.py``.

    python worker/sensor_recorder.py --out out/sensors            # chờ ego, ghi mọi lượt chạy
    python worker/sensor_recorder.py --out out/sensors --camera --once

Mỗi lượt chạy ra một thư mục ``<out>/<YYYYmmdd-HHMMSS>/`` gồm ``frames.csv`` (một dòng
mỗi tick), ``ground_truth.csv`` (một dòng mỗi tick × actor), ``collisions.json``, ``summary.json``
và ``camera/*.png`` nếu bật camera.

``ground_truth.csv`` là trạng thái thật **trong mô phỏng** của ego và mọi người đi bộ/xe khác (kế hoạch
20/10 §5.2): vector vị trí, vận tốc, gia tốc trong hệ tọa độ world của CARLA, kèm frame/timestamp.
File chỉ để chấm và đối chiếu; không đi vào lõi AEB, không đổi ``result.json`` nên không đổi identity run.
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import queue
import sys
import threading
import time
from pathlib import Path

EGO_ROLE = "hero"

RADAR_FOV_DEG = 30.0
RADAR_RANGE_M = 100.0
RADAR_TARGET_HALF_ANGLE_DEG = 4.0
"""Chỉ điểm radar trong nón ±4° quanh trục xe mới coi là "phía trước"; ở 50 m nón
này rộng ~7 m — vừa đủ một làn kề, không vơ cả lề đường."""

RADAR_MIN_ALTITUDE_DEG = -1.0
"""Bỏ điểm dội từ mặt đường. Radar gắn ở 0,7 m, mặt đường dội về ở góc âm và trông
như một vật cản đứng yên đang lao tới với đúng tốc độ ego — TTC giả."""

MAX_PLAUSIBLE_REL_VELOCITY_MS = 70.0
MAX_PLAUSIBLE_ACCEL_MS2 = 50.0
"""Bỏ số phi vật lý. Lúc ScenarioRunner spawn rồi dịch ego về điểm xuất phát, và lúc
va chạm, IMU báo tới ~190.000 m/s² còn radar báo vận tốc tương đối ~-5.600 m/s
(đo 17/10/2026). Để lọt vào thì "giảm tốc tối đa" và "TTC nhỏ nhất" là số rác."""

SUMMARY_WARMUP_S = 0.5
"""``summary.json`` bỏ nửa giây đầu (CSV vẫn giữ). Lúc khởi tạo, ScenarioRunner đặt lại
tốc độ/vị trí ego: tốc độ thật tụt 8,6 → 6,6 m/s trong 0,03 s (≈ 47 m/s², đo 17/10/2026)
và có lệnh brake ngắn — đó là khởi tạo kịch bản, không phải xe phanh."""

JERK_WINDOW_S = 0.1
"""Jerk lấy đạo hàm gia tốc đã trung bình trên 0,1 s. Đạo hàm thô mỗi tick (~0,015 s)
khuếch đại nhiễu IMU ±0,16 m/s² lên hàng trăm m/s³ dù xe không phanh."""

CAMERA_WIDTH, CAMERA_HEIGHT, CAMERA_FOV_DEG = 1280, 720, 90
"""Ảnh camera chỉ để xem lại (video.mp4, thanh chọn khung), không đi vào lõi AEB. 1280×720: ảnh 800×450 bị phóng to trên web nên nhìn mờ. Mỗi ảnh PNG
khoảng 1,5 MB (800×450 là 0,6 MB)."""

CAMERA_BACK_M, CAMERA_ABOVE_ROOF_M, CAMERA_PITCH_DEG = 5.5, 1.6, -11.0
"""Camera góc nhìn thứ ba của video xem lại: phía sau xe ``CAMERA_BACK_M`` tính từ đuôi, cao hơn nóc ``CAMERA_ABOVE_ROOF_M``, chúi xuống để thấy cả xe, mặt
đường và người đi bộ lúc băng qua. Vị trí tính theo bounding box nên đúng cho cả xe thấp (Model 3) lẫn xe cao (Patrol, Sprinter). Trước 23/11 là camera trong xe
(x = 1,5, z = 1,4); với xe cao nó nằm trong cabin và bị kính chắn gió, táp-lô che. ``CAMERA_FALLBACK_M`` (x, z) chỉ dùng khi không đọc được bounding box."""

CAMERA_FALLBACK_M = (-8.0, 3.6)

CAMERA_INTERVAL_S = 0.03  # khoảng thời gian giữa hai ảnh lưu → ≈33 ảnh/giây để video.mp4 (make_video.py) mượt; trước 29/11 là 0,1 s (10 ảnh/giây), trước 13/11 là 0,25 s
CAMERA_REF_STEP_S = 0.01  # bước mô phỏng mặc định (100 Hz); số bước giữa hai ảnh = round(CAMERA_INTERVAL_S / bước thật), tối thiểu 1
"""Từ 05/12/2026 camera đặt ``sensor_tick`` bằng khoảng lưu ảnh nên CARLA chỉ render khung cần lưu (trước đó render mỗi tick 100 Hz rồi bỏ 2/3).
Ảnh chỉ để xem lại, không vào lõi AEB. Server vẫn gửi mỗi tick (bỏ qua ``sensor_tick``) thì callback chỉ lưu ảnh cách ảnh trước ít nhất N bước."""

CAMERA_FRAME_STEM_DIGITS = (8, 19)  # tên ảnh ``{frame:08d}.png``: ≥ 8 chữ số, server chạy lâu ngày có 9+ (khớp make_video.FRAME_NAME)
CAMERA_WRITERS = 4
CAMERA_PNG_LEVEL = 1
CAMERA_FLUSH_MAX_S = 120.0
"""Callback camera chỉ đưa ảnh vào hàng đợi; ``CAMERA_WRITERS`` luồng nén PNG bằng Pillow mức ``CAMERA_PNG_LEVEL`` (Pillow nhả GIL khi nén nên chạy song
song). Đo trên ảnh CARLA 1280×720 ngày 05/12/2026: ``save_to_disk`` của CARLA ~160 ms/ảnh (1,9 MB) — trước đây chạy trong callback, chặn luồng nhận ảnh và làm
chậm cả server (lượt ~28 s, không camera ~8 s); Pillow mức 1 ~18,5 ms/ảnh, 4 luồng ~4,9 ms/ảnh (0,9 MB). Ghi ``<frame>.tmp.png`` rồi đổi tên nên không bao giờ
để lại ảnh dở. Gỡ camera ngay khi lượt xong (giữ camera sống sau khi ScenarioRunner thoát làm CARLA sập) rồi chờ luồng ghi lưu hết, tối đa ``CAMERA_FLUSH_MAX_S``."""
CAMERA_TMP_SUFFIX = ".tmp.png"  # không khớp make_video.FRAME_NAME / RunService.CAMERA_FRAME_NAME
EGO_POLL_S = 0.02
"""Chu kỳ tìm ego trước khi gắn cảm biến. Trước 05/12/2026 là 0,2 s: khi camera còn nén PNG trong callback, server chạy chậm nên không lộ; nén ở luồng
riêng thì lượt chạy nhanh hơn và recorder có lúc bắt đầu trễ 15–18 tick (CSV 389–392 dòng thay vì 407, kiểm CARLA thật)."""


def save_camera_png(image, path: str) -> None:  # noqa: ANN001 — carla.Image
    """Ảnh BGRA của ``carla.Image`` → PNG nén nhanh ở ``path``; ghi file tạm rồi đổi tên. Thiếu Pillow thì dùng ``save_to_disk`` của CARLA (chậm hơn)."""
    tmp = path[: -len(".png")] + CAMERA_TMP_SUFFIX
    try:
        from PIL import Image  # noqa: PLC0415 — có trong venv CARLA (requirements-carla-0.9.16.txt)
    except ImportError:
        image.save_to_disk(tmp)
    else:
        Image.frombytes("RGB", (image.width, image.height), bytes(image.raw_data), "raw", "BGRX").save(tmp, "PNG", compress_level=CAMERA_PNG_LEVEL)
    os.replace(tmp, path)

EVALUATION_END_FILE = "evaluation_end.json"
"""Controller ghi file này (cạnh ``result.json``) khi lõi chốt va chạm, có camera hay không: kịch bản còn chạy thêm sau mốc chốt (ít nhất
``EVALUATION_STOP_FRAMES`` tick; lượt có camera thêm đoạn đuôi video ``video_tail_s``)."""
EVALUATION_STOP_FRAMES = 3
"""``frames.csv``, ``ground_truth.csv``, ``collisions.json`` của lượt va chạm cắt đúng ở khung chốt + 3 — cùng mốc ``frames.csv`` của lượt cũ (trước 05/12/2026
ScenarioRunner dừng 3 tick sau khi lõi chốt; khung + 3 có xung lực va chạm). Kịch bản còn sống tới mốc đó nên ground truth và sự kiện tiếp xúc của CARLA (cảm biến
có thể báo sau lõi 1–2 tick ở ca xe-xe) luôn có đủ, nên lượt có camera và không camera cho cùng đầu ra. Các khung sau mốc của lượt có đoạn đuôi ghi
``frames_tail.csv``, chỉ để vẽ số lên video."""
TAIL_FRAMES_FILE = "frames_tail.csv"

FRAME_COLUMNS = [
    "frame",
    "sim_time_s",
    "ego_speed_ms",
    "throttle",
    "brake",
    "steer",
    "imu_accel_x_ms2",
    "imu_jerk_ms3",
    "radar_points",
    "radar_depth_m",
    "radar_rel_velocity_ms",
    "radar_ttc_s",
    "obstacle_distance_m",
    "obstacle_actor",
]

GT_COLUMNS = [
    "frame",
    "sim_time_s",
    "actor_id",
    "role",
    "type_id",
    "x_m",
    "y_m",
    "z_m",
    "yaw_deg",
    "vx_ms",
    "vy_ms",
    "vz_ms",
    "ax_ms2",
    "ay_ms2",
    "az_ms2",
    "speed_ms",
    "a_along_v_ms2",
]

GT_COORDINATES = {
    "frame": "CARLA world",
    "handedness": "left-handed (x, y mặt đất; z hướng lên)",
    "yaw": "độ, quanh trục z",
    "units": {"position": "m", "velocity": "m/s", "acceleration": "m/s^2", "time": "s"},
    "source": "ActorSnapshot của world.wait_for_tick() — ground truth, không phải số đo cảm biến",
}

GT_TARGET_FILTERS = ("walker.pedestrian.*", "vehicle.*")
GT_REFRESH_TARGETS_S = 0.5
"""Danh sách mục tiêu lấy lại mỗi 0,5 s: ScenarioRunner có thể spawn người đi bộ/xe sau ego."""

MIN_SPEED_FOR_DIRECTION_MS = 0.1
"""Dưới tốc độ này hướng chuyển động không xác định: ``a_along_v_ms2`` để trống, không chia cho 0."""


def _vec(v) -> tuple[float, float, float]:  # noqa: ANN001 — carla.Vector3D hoặc giả lập
    return (v.x, v.y, v.z)


def _norm(v: tuple[float, float, float]) -> float:
    return math.sqrt(v[0] ** 2 + v[1] ** 2 + v[2] ** 2)


def accel_along_velocity(velocity: tuple[float, float, float], accel: tuple[float, float, float]) -> float | None:
    """``a_t = dot(a, v) / |v|``: dương là nhanh dần, âm là chậm dần (kế hoạch 20/10 §5.2). Gần đứng yên thì ``None``."""
    speed = _norm(velocity)
    if speed < MIN_SPEED_FOR_DIRECTION_MS:
        return None
    return sum(a * v for a, v in zip(accel, velocity)) / speed


def gt_row(frame: int, actor_id: int, role: str, type_id: str, actor) -> dict:  # noqa: ANN001 — carla.ActorSnapshot
    """Một dòng ``ground_truth.csv`` từ snapshot của một actor ở một frame."""
    tf = actor.get_transform()
    vel, acc = _vec(actor.get_velocity()), _vec(actor.get_acceleration())
    along = accel_along_velocity(vel, acc)
    return {
        "frame": frame,
        "actor_id": actor_id,
        "role": role,
        "type_id": type_id,
        "x_m": round(tf.location.x, 3),
        "y_m": round(tf.location.y, 3),
        "z_m": round(tf.location.z, 3),
        "yaw_deg": round(tf.rotation.yaw, 3),
        "vx_ms": round(vel[0], 3),
        "vy_ms": round(vel[1], 3),
        "vz_ms": round(vel[2], 3),
        "ax_ms2": round(acc[0], 3),
        "ay_ms2": round(acc[1], 3),
        "az_ms2": round(acc[2], 3),
        "speed_ms": round(_norm(vel), 3),
        "a_along_v_ms2": None if along is None else round(along, 3),
    }


def impact_from_ground_truth(collision: dict, gt_rows: list[dict]) -> dict:
    """Tốc độ ngay **trước** va chạm từ ground truth: frame cuối < frame va chạm có cả ego và actor bị đâm.

    Không dùng frame va chạm hay sau đó: lúc ấy vận tốc đã chịu xung lực (kế hoạch 20/10 §5.2). Vận tốc tương đối là
    độ lớn hiệu hai vector — đúng cho cả băng ngang, khác với hiệu hai tốc độ vô hướng. Thiếu dữ liệu thì trả ``{}``,
    không bịa số 0.
    """
    other_id, hit_frame = collision.get("other_actor_id"), collision.get("frame")
    if other_id is None or hit_frame is None:
        return {}
    by_frame: dict[int, dict[str, dict]] = {}
    for r in gt_rows:
        if r["frame"] < hit_frame:
            by_frame.setdefault(r["frame"], {})["ego" if r["role"] == "ego" else r["actor_id"]] = r
    for frame in sorted(by_frame, reverse=True):
        ego, other = by_frame[frame].get("ego"), by_frame[frame].get(other_id)
        if ego is None or other is None:
            continue
        rel = (ego["vx_ms"] - other["vx_ms"], ego["vy_ms"] - other["vy_ms"], ego["vz_ms"] - other["vz_ms"])
        return {
            "gt_frame_before": frame,
            "ego_speed_before_ms": ego["speed_ms"],
            "other_speed_before_ms": other["speed_ms"],
            "relative_speed_before_ms": round(_norm(rel), 3),
        }
    return {}


def summarise_ground_truth(gt_rows: list[dict]) -> dict:
    """Chất lượng ``ground_truth.csv``: số frame, bước thời gian thực, frame bị hụt, actor nào có mặt bao lâu."""
    times = sorted({(r["frame"], r["sim_time_s"]) for r in gt_rows})
    frames = [f for f, _ in times]
    steps = [round(b[1] - a[1], 4) for a, b in zip(times, times[1:])]
    actors: dict[int, dict] = {}
    for r in gt_rows:
        a = actors.setdefault(r["actor_id"], {"actor_id": r["actor_id"], "role": r["role"], "type_id": r["type_id"], "rows": 0})
        a["rows"] += 1
    # Gia tốc phi vật lý: ScenarioRunner dịch xe lúc khởi tạo (đo 13/11/2026: ego −1664 m/s² ở frame đầu) và xung lực va chạm.
    # CSV giữ số thô; ai dùng gia tốc ground truth phải bỏ các khung này, giống SUMMARY_WARMUP_S của frames.csv.
    implausible = [r for r in gt_rows if any(abs(r.get(k) or 0.0) > MAX_PLAUSIBLE_ACCEL_MS2 for k in ("ax_ms2", "ay_ms2", "az_ms2"))]
    return {
        "frames": len(frames),
        "missing_frames": (frames[-1] - frames[0] + 1 - len(frames)) if frames else 0,
        "implausible_accel_rows": len(implausible),
        "implausible_accel_last_t": max((r["sim_time_s"] for r in implausible), default=None),
        "step_s": {"min": min(steps), "max": max(steps), "mean": round(sum(steps) / len(steps), 4)} if steps else None,
        "actors": sorted(actors.values(), key=lambda a: (a["role"] != "ego", a["actor_id"])),
        "coordinates": GT_COORDINATES,
    }


def nearest_radar_target(detections) -> dict | None:  # noqa: ANN001 — carla.RadarMeasurement hoặc list giả lập
    """Điểm radar gần nhất trong nón phía trước, kèm TTC nếu đang tiến lại gần.

    ``velocity`` của CARLA là vận tốc **xuyên tâm tương đối**, âm khi hai vật lại gần.
    """
    best = None
    for det in detections:
        if abs(math.degrees(det.azimuth)) > RADAR_TARGET_HALF_ANGLE_DEG:
            continue
        if math.degrees(det.altitude) < RADAR_MIN_ALTITUDE_DEG:
            continue
        if abs(det.velocity) > MAX_PLAUSIBLE_REL_VELOCITY_MS:
            continue
        if best is None or det.depth < best.depth:
            best = det
    if best is None:
        return None
    closing = -best.velocity
    return {
        "radar_depth_m": round(best.depth, 3),
        "radar_rel_velocity_ms": round(best.velocity, 3),
        "radar_ttc_s": round(best.depth / closing, 3) if closing > 0.1 else None,
    }


def summarise(rows: list[dict], collisions: list[dict]) -> dict:
    """Số tóm tắt một lượt chạy — đọc nhanh mà không mở CSV.

    Chỉ số phanh (giảm tốc, jerk, TTC, lần phanh đầu) chỉ tính trong khoảng
    ``[SUMMARY_WARMUP_S, va chạm đầu tiên)``. Sau va chạm IMU đo xung lực đâm xe
    (~40 m/s² ở ``cut_in``), không phải phanh — số đó nằm riêng ở ``impact_peak_accel_ms2``.
    """
    duration = round(rows[-1]["sim_time_s"] - rows[0]["sim_time_s"], 3) if rows else 0.0
    t_hit = collisions[0]["sim_time_s"] if collisions else None
    before = [r for r in rows if r["sim_time_s"] >= SUMMARY_WARMUP_S and (t_hit is None or r["sim_time_s"] < t_hit)]
    after = [r for r in rows if t_hit is not None and r["sim_time_s"] >= t_hit]

    def values(subset: list[dict], key: str) -> list[float]:
        return [r[key] for r in subset if r.get(key) is not None]

    ttc, obstacle = values(before, "radar_ttc_s"), values(before, "obstacle_distance_m")
    accel, jerk = values(before, "imu_accel_x_ms2"), values(before, "imu_jerk_ms3")
    impact = values(after, "imu_accel_x_ms2")
    first_brake = next((r["sim_time_s"] for r in before if (r.get("brake") or 0) > 0.05), None)
    return {
        "frames": len(rows),
        "duration_s": duration,
        "radar_min_ttc_s": min(ttc) if ttc else None,
        "obstacle_min_distance_m": min(obstacle) if obstacle else None,
        "max_deceleration_ms2": round(-min(accel), 3) if accel and min(accel) < 0 else 0.0,
        "max_abs_jerk_ms3": round(max(abs(j) for j in jerk), 3) if jerk else None,
        "first_brake_time_s": first_brake,
        "collisions": len(collisions),
        "first_collision_time_s": t_hit,
        "impact_peak_accel_ms2": round(max(abs(a) for a in impact), 3) if impact else None,
    }


def camera_mount(ego) -> tuple[float, float]:  # noqa: ANN001 — carla.Vehicle
    """Vị trí (x tới trước, z lên) của camera xem lại, trong khung xe ego: sau đuôi xe và cao hơn nóc, theo bounding box của chính xe đó."""
    try:
        box = ego.bounding_box
        return (box.location.x - box.extent.x - CAMERA_BACK_M, box.location.z + box.extent.z + CAMERA_ABOVE_ROOF_M)
    except Exception:  # noqa: BLE001 — actor giả / không có bounding box
        return CAMERA_FALLBACK_M


class SensorRecorder:
    """Gắn sensor lên ego trong một thread riêng; ``stop()`` gỡ sensor và ghi file."""

    def __init__(self, host: str, port: int, out_dir: Path, *, camera: bool = False, step_s: float = CAMERA_REF_STEP_S) -> None:
        self._host, self._port = host, int(port)
        self.out_dir = Path(out_dir)
        self._camera = camera
        self._step_s = step_s
        self._camera_every = max(1, round(CAMERA_INTERVAL_S / step_s))
        self.camera_interval_s = self._camera_every * step_s  # khoảng thời gian giữa hai ảnh đã lưu — make_video.py dùng để đặt nhịp video
        self._last_camera_frame: int | None = None
        self._camera_queue: queue.Queue | None = None
        self._camera_writers: list[threading.Thread] = []
        self.camera_save_errors = 0
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self._lock = threading.Lock()
        self._sensors: list = []
        self._gt: dict[int, dict] = {}
        self._gt_actors: list[dict] = []
        self._radar: dict[int, dict] = {}
        self._obstacle: dict[int, dict] = {}
        self._imu: dict[int, float] = {}
        self._collisions: list[dict] = []
        self._frame_time: dict[int, float] = {}
        self.error: str | None = None
        self.summary: dict | None = None

    def start(self) -> None:
        # Retrying a failed run reuses its output directory. A recorder that receives no rows
        # writes no output, so remove prior measurements before attempting the new connection.
        for name in ("frames.csv", "ground_truth.csv", "collisions.json", "summary.json", TAIL_FRAMES_FILE):
            (self.out_dir / name).unlink(missing_ok=True)
        # Clear only generated camera frames, even when this attempt has no camera.
        low, high = CAMERA_FRAME_STEM_DIGITS
        for path in (self.out_dir / "camera").glob("*.png"):
            stem = path.name[: -len(CAMERA_TMP_SUFFIX)] if path.name.endswith(CAMERA_TMP_SUFFIX) else path.stem
            if low <= len(stem) <= high and stem.isascii() and stem.isdigit() and path.is_file():
                path.unlink()
        self._last_camera_frame = None
        self._thread = threading.Thread(target=self._run, name="sensors", daemon=True)
        self._thread.start()

    def wait_finished(self, timeout_s: float | None = None) -> None:
        """Chờ tới khi ego biến mất (lượt chạy kết thúc) rồi mới ghi file."""
        if self._thread is not None:
            self._thread.join(timeout=timeout_s)

    def stop(self, join_timeout_s: float = CAMERA_FLUSH_MAX_S + 10.0) -> dict | None:
        self._stop.set()
        self.wait_finished(join_timeout_s)
        return self.summary

    # -- thread -------------------------------------------------------------

    def _run(self) -> None:
        try:
            import carla  # noqa: PLC0415 — chỉ worker mới có
        except ImportError as exc:
            self.error = f"không import được carla: {exc}"
            return
        try:
            client = carla.Client(self._host, self._port)
            client.set_timeout(20.0)
            ego = world = None
            while not self._stop.is_set() and ego is None:
                # Lấy lại world mỗi vòng: ScenarioRunner load_world() sau khi recorder bật.
                world = client.get_world()
                ego = self._find_ego(world)
                if ego is None:
                    time.sleep(EGO_POLL_S)
            if ego is None:
                return
            self._attach(carla, world, ego)
            self._record(world, ego)
        except Exception as exc:  # noqa: BLE001 — đo hỏng không được làm hỏng lượt chạy
            self.error = f"{type(exc).__name__}: {exc}"
        finally:
            self._detach()  # gỡ cảm biến ngay như trước; ảnh đã nhận nằm trong hàng đợi của luồng ghi
            self._flush_camera()
            self._write()

    def _start_camera_writer(self, workers: int = CAMERA_WRITERS) -> None:
        self._camera_queue = queue.Queue()
        self._camera_writers = [threading.Thread(target=self._save_camera_frames, name=f"camera-writer-{i}", daemon=True) for i in range(workers)]
        for writer in self._camera_writers:
            writer.start()

    def _save_camera_frames(self) -> None:
        while True:
            item = self._camera_queue.get()
            if item is None:
                return
            image, path = item
            try:
                save_camera_png(image, path)
            except Exception:  # noqa: BLE001 — thiếu một ảnh chỉ làm video hụt khung, không làm hỏng lượt chạy
                with self._lock:
                    self.camera_save_errors += 1

    def _flush_camera(self, max_s: float = CAMERA_FLUSH_MAX_S) -> None:
        """Chờ các luồng ghi lưu hết ảnh đã nhận. Cảm biến đã gỡ nên không có ảnh mới; quá ``max_s`` thì thôi chờ (ảnh dở chỉ là file tạm)."""
        if not self._camera_writers or self._camera_queue is None:
            return
        for _ in self._camera_writers:
            self._camera_queue.put(None)
        deadline = time.monotonic() + max_s
        for writer in self._camera_writers:
            writer.join(max(0.0, deadline - time.monotonic()))
        self._camera_writers = []

    @staticmethod
    def _find_ego(world):  # noqa: ANN001, ANN205
        for actor in world.get_actors().filter("vehicle.*"):
            if actor.attributes.get("role_name") == EGO_ROLE:
                return actor
        return None

    def _attach(self, carla, world, ego) -> None:  # noqa: ANN001
        lib = world.get_blueprint_library()
        front = carla.Transform(carla.Location(x=2.3, z=0.7))

        radar_bp = lib.find("sensor.other.radar")
        radar_bp.set_attribute("horizontal_fov", str(RADAR_FOV_DEG))
        radar_bp.set_attribute("vertical_fov", "10")
        radar_bp.set_attribute("range", str(RADAR_RANGE_M))
        radar_bp.set_attribute("points_per_second", "3000")
        self._spawn(world, radar_bp, front, ego, self._on_radar)

        obstacle_bp = lib.find("sensor.other.obstacle")
        obstacle_bp.set_attribute("distance", "60")
        obstacle_bp.set_attribute("hit_radius", "0.8")
        obstacle_bp.set_attribute("only_dynamics", "true")
        self._spawn(world, obstacle_bp, front, ego, self._on_obstacle)

        self._spawn(world, lib.find("sensor.other.imu"), carla.Transform(), ego, self._on_imu)
        self._spawn(world, lib.find("sensor.other.collision"), carla.Transform(), ego, self._on_collision)

        if self._camera:
            cam_bp = lib.find("sensor.camera.rgb")
            cam_bp.set_attribute("image_size_x", str(CAMERA_WIDTH))
            cam_bp.set_attribute("image_size_y", str(CAMERA_HEIGHT))
            cam_bp.set_attribute("fov", str(CAMERA_FOV_DEG))
            # Motion blur mặc định của CARLA làm ảnh nhoè khi xe chạy nhanh; ảnh dùng để xem lại nên tắt.
            if cam_bp.has_attribute("motion_blur_intensity"):
                cam_bp.set_attribute("motion_blur_intensity", "0.0")
            cam_bp.set_attribute("sensor_tick", self.camera_sensor_tick())
            cam_x, cam_z = camera_mount(ego)
            cam_tf = carla.Transform(carla.Location(x=cam_x, z=cam_z), carla.Rotation(pitch=CAMERA_PITCH_DEG))
            (self.out_dir / "camera").mkdir(parents=True, exist_ok=True)
            self._start_camera_writer()
            self._spawn(world, cam_bp, cam_tf, ego, self._on_camera)

    def _spawn(self, world, bp, transform, ego, callback) -> None:  # noqa: ANN001
        sensor = world.spawn_actor(bp, transform, attach_to=ego)
        sensor.listen(callback)
        self._sensors.append(sensor)

    @staticmethod
    def _find_targets(world, ego_id: int) -> dict[int, str]:  # noqa: ANN001
        actors = world.get_actors()
        found: dict[int, str] = {}
        for pattern in GT_TARGET_FILTERS:
            for actor in actors.filter(pattern):
                if actor.id != ego_id:
                    found[actor.id] = actor.type_id
        return found

    def _record(self, world, ego) -> None:  # noqa: ANN001
        targets: dict[int, str] = {}
        refreshed_at: float | None = None
        while not self._stop.is_set():
            try:
                snapshot = world.wait_for_tick(5.0)
            except RuntimeError:
                break  # world ngừng tick: ScenarioRunner đã dừng
            ego_snap = snapshot.find(ego.id)
            if ego_snap is None:
                break  # ego đã bị huỷ — lượt chạy kết thúc
            now = snapshot.timestamp.elapsed_seconds
            if refreshed_at is None or now - refreshed_at >= GT_REFRESH_TARGETS_S:
                try:
                    targets = self._find_targets(world, ego.id)
                except RuntimeError:
                    pass  # giữ danh sách cũ; ground truth không được làm hỏng lượt chạy
                refreshed_at = now
            v = ego.get_velocity()
            control = ego.get_control()
            gt = [gt_row(snapshot.frame, ego.id, "ego", ego.type_id, ego_snap)]
            for actor_id, type_id in targets.items():
                snap = snapshot.find(actor_id)
                if snap is not None:
                    gt.append(gt_row(snapshot.frame, actor_id, "target", type_id, snap))
            with self._lock:
                self._frame_time[snapshot.frame] = now
                self._gt_actors.extend(gt)
                self._gt[snapshot.frame] = {
                    "ego_speed_ms": round(math.sqrt(v.x**2 + v.y**2 + v.z**2), 3),
                    "throttle": round(control.throttle, 3),
                    "brake": round(control.brake, 3),
                    "steer": round(control.steer, 3),
                }

    def _detach(self) -> None:
        for sensor in self._sensors:
            try:
                sensor.stop()
                sensor.destroy()
            except RuntimeError:
                pass  # parent đã bị ScenarioRunner huỷ trước
        self._sensors.clear()

    # -- callback (chạy trên thread của CARLA client) ------------------------

    def _on_radar(self, data) -> None:  # noqa: ANN001
        target = nearest_radar_target(data) or {}
        target["radar_points"] = len(data)
        with self._lock:
            self._radar[data.frame] = target
            self._frame_time.setdefault(data.frame, data.timestamp)

    def _on_obstacle(self, event) -> None:  # noqa: ANN001
        with self._lock:
            self._obstacle[event.frame] = {
                "obstacle_distance_m": round(event.distance, 3),
                "obstacle_actor": event.other_actor.type_id if event.other_actor else None,
            }

    def _on_imu(self, data) -> None:  # noqa: ANN001
        with self._lock:
            self._imu[data.frame] = data.accelerometer.x
            self._frame_time.setdefault(data.frame, data.timestamp)

    def _on_collision(self, event) -> None:  # noqa: ANN001
        impulse = event.normal_impulse
        with self._lock:
            self._collisions.append(
                {
                    "frame": event.frame,
                    "sim_time_s": round(event.timestamp, 3),
                    "other_actor": event.other_actor.type_id if event.other_actor else None,
                    "other_actor_id": event.other_actor.id if event.other_actor else None,
                    "impulse_ns": round(math.sqrt(impulse.x**2 + impulse.y**2 + impulse.z**2), 1),
                }
            )

    def camera_sensor_tick(self) -> str:
        """``sensor_tick`` của camera: thấp hơn khoảng lưu ảnh 1/10 bước để sai số cộng dồn float không làm trễ sang bước thứ N+1; "0" = mỗi tick."""
        if self._camera_every <= 1:
            return "0.0"
        return f"{self.camera_interval_s - self._step_s / 10:.6f}"

    def _on_camera(self, image) -> None:  # noqa: ANN001
        # Một luồng cảm biến gọi tuần tự cho camera này. Tính khoảng cách theo ảnh đã lưu (không theo frame % N): với sensor_tick, số frame
        # CARLA giao không nhất thiết chia hết cho N.
        last = self._last_camera_frame
        if last is not None and image.frame - last < self._camera_every:
            return
        self._last_camera_frame = image.frame
        path = str(self.out_dir / "camera" / f"{image.frame:08d}.png")
        if self._camera_queue is None:  # chưa có luồng ghi (gọi trực tiếp ngoài _attach)
            save_camera_png(image, path)
        else:  # nén PNG ở luồng riêng: callback trả về ngay, hàng đợi của CARLA client không dồn
            self._camera_queue.put((image, path))

    # -- ghi file -----------------------------------------------------------

    def rows(self) -> list[dict]:
        with self._lock:
            # Bắt đầu từ tick đầu tiên thấy ego: sensor có thể gửi frame trước đó.
            start = min(self._gt) if self._gt else 0
            frames = sorted(f for f in set(self._gt) | set(self._radar) | set(self._imu) if f >= start)
            t0 = self._frame_time.get(frames[0], 0.0) if frames else 0.0
            rows, prev, window = [], None, []
            for frame in frames:
                row = {"frame": frame, "sim_time_s": round(self._frame_time.get(frame, t0) - t0, 3)}
                row.update(self._gt.get(frame, {}))
                row.update(self._radar.get(frame, {}))
                row.update(self._obstacle.get(frame, {}))
                accel = self._imu.get(frame)
                if accel is not None and abs(accel) <= MAX_PLAUSIBLE_ACCEL_MS2:
                    row["imu_accel_x_ms2"] = round(accel, 3)
                    now = row["sim_time_s"]
                    window = [(t, a) for t, a in window if now - t < JERK_WINDOW_S] + [(now, accel)]
                    smooth = sum(a for _, a in window) / len(window)
                    if prev is not None and now - prev[0] >= JERK_WINDOW_S:
                        row["imu_jerk_ms3"] = round((smooth - prev[1]) / (now - prev[0]), 3)
                        prev = (now, smooth)
                    elif prev is None:
                        prev = (now, smooth)
                rows.append(row)
            return rows

    def ground_truth_rows(self, t0: float) -> list[dict]:
        """Dòng ``ground_truth.csv`` theo thứ tự frame, thời gian tính từ cùng mốc ``t0`` với ``frames.csv``."""
        with self._lock:
            out = []
            for r in self._gt_actors:
                row = dict(r)
                row["sim_time_s"] = round(self._frame_time.get(r["frame"], t0) - t0, 3)
                out.append(row)
            return out

    def evaluation_cut_frame(self) -> int | None:
        """Khung cuối được ghi vào CSV đo khi lõi chốt va chạm (xem ``EVALUATION_STOP_FRAMES``); ``None`` = không cắt (lượt không có ``evaluation_end.json``)."""
        try:
            doc = json.loads((self.out_dir.parent / EVALUATION_END_FILE).read_text(encoding="utf-8"))
            return int(doc["frame"]) + EVALUATION_STOP_FRAMES
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            return None

    def video_tail_requested(self) -> bool:
        """Lượt có quay đoạn đuôi video (``video_tail_s`` > 0 trong ``evaluation_end.json``): chỉ khi đó mới ghi ``frames_tail.csv``."""
        try:
            doc = json.loads((self.out_dir.parent / EVALUATION_END_FILE).read_text(encoding="utf-8"))
            return float(doc.get("video_tail_s") or 0) > 0
        except (OSError, ValueError, TypeError, AttributeError):
            return False

    def _write(self) -> None:
        all_rows = self.rows()
        if not all_rows:
            return
        cut = self.evaluation_cut_frame()
        rows = [r for r in all_rows if cut is None or r["frame"] <= cut]
        tail = [r for r in all_rows if cut is not None and r["frame"] > cut]
        t0 = self._frame_time.get(rows[0]["frame"], 0.0)
        gt_rows = [r for r in self.ground_truth_rows(t0) if cut is None or r["frame"] <= cut]
        collisions = [c for c in self._collisions if cut is None or c["frame"] <= cut]
        for c in collisions:
            c["sim_time_s"] = round(c["sim_time_s"] - t0, 3)
            c.update(impact_from_ground_truth(c, gt_rows))
        self.out_dir.mkdir(parents=True, exist_ok=True)
        with (self.out_dir / "frames.csv").open("w", newline="", encoding="utf-8") as fh:
            writer = csv.DictWriter(fh, fieldnames=FRAME_COLUMNS, extrasaction="ignore")
            writer.writeheader()
            writer.writerows(rows)
        if tail and self.video_tail_requested():  # đoạn đuôi sau va chạm: chỉ make_video.py đọc để vẽ tốc độ, không vào số đo/FA
            with (self.out_dir / TAIL_FRAMES_FILE).open("w", newline="", encoding="utf-8") as fh:
                writer = csv.DictWriter(fh, fieldnames=FRAME_COLUMNS, extrasaction="ignore")
                writer.writeheader()
                writer.writerows(tail)
        with (self.out_dir / "ground_truth.csv").open("w", newline="", encoding="utf-8") as fh:
            writer = csv.DictWriter(fh, fieldnames=GT_COLUMNS, extrasaction="ignore")
            writer.writeheader()
            writer.writerows(gt_rows)
        (self.out_dir / "collisions.json").write_text(json.dumps(collisions, indent=1), encoding="utf-8")
        self.summary = summarise(rows, collisions)
        self.summary["ground_truth"] = summarise_ground_truth(gt_rows)
        if self.camera_save_errors:  # summary.json giữ đúng khóa cũ; chỉ báo trong log
            print(f"[camera] Không lưu được {self.camera_save_errors} ảnh", file=sys.stderr)
        if self.error:
            self.summary["error"] = self.error
        (self.out_dir / "summary.json").write_text(json.dumps(self.summary, indent=1), encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description="Ghi dữ liệu sensor CARLA của xe ego")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=2000)
    parser.add_argument("--out", type=Path, default=Path("out/sensors"))
    parser.add_argument("--camera", action="store_true", help=f"Lưu ảnh RGB mỗi {CAMERA_INTERVAL_S:g} giây mô phỏng")
    parser.add_argument("--once", action="store_true", help="Ghi đúng một lượt chạy rồi thoát")
    args = parser.parse_args()

    print(f"Chờ xe '{EGO_ROLE}' trên {args.host}:{args.port} … Ctrl-C để dừng.")
    try:
        while True:
            run_dir = args.out / time.strftime("%Y%m%d-%H%M%S")
            recorder = SensorRecorder(args.host, args.port, run_dir, camera=args.camera)
            recorder.start()
            recorder.wait_finished()
            if recorder.summary:
                print(f"Đã ghi {run_dir}: {json.dumps(recorder.summary, ensure_ascii=False)}")
            elif recorder.error:
                print(f"Lỗi: {recorder.error}")
                time.sleep(2)
            if args.once:
                return
    except KeyboardInterrupt:
        recorder.stop()
        print("\nĐã dừng.")


if __name__ == "__main__":
    main()
