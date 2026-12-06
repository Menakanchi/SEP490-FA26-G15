"""Phần xử lý số của ``worker/sensor_recorder.py`` — không cần CARLA."""

from __future__ import annotations

import math
from pathlib import Path
from types import SimpleNamespace

import pytest
import sensor_recorder


def test_retry_drops_previous_camera_frames_before_recording(tmp_path, monkeypatch) -> None:
    camera = tmp_path / "camera"
    camera.mkdir()
    (camera / "00000100.png").write_bytes(b"previous attempt")
    (camera / "notes.txt").write_text("keep")
    for name in ("frames.csv", "ground_truth.csv", "collisions.json", "summary.json"):
        (tmp_path / name).write_text("previous attempt")
    (tmp_path / "notes.txt").write_text("keep")
    monkeypatch.setattr(sensor_recorder.threading, "Thread", lambda **_: SimpleNamespace(start=lambda: None))
    recorder = sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=False)
    recorder.start()
    assert not (camera / "00000100.png").exists()
    assert (camera / "notes.txt").read_text() == "keep"
    recorder._write()  # no samples in this attempt: no old measurements may remain visible
    assert not any((tmp_path / name).exists() for name in ("frames.csv", "ground_truth.csv", "collisions.json", "summary.json"))
    assert (tmp_path / "notes.txt").read_text() == "keep"


def test_retry_also_drops_frames_named_past_eight_digits(tmp_path, monkeypatch) -> None:
    # Server CARLA chạy liên tục vài ngày: số frame vượt 99 999 999 (run 243 ngày 03/12/2026). Ảnh cũ sót lại sẽ lẫn vào video lần chạy lại.
    camera = tmp_path / "camera"
    camera.mkdir()
    for name in ("104029731.png", "00000100.png", "1234567.png", "12345678901234567890.png"):
        (camera / name).write_bytes(b"x")
    monkeypatch.setattr(sensor_recorder.threading, "Thread", lambda **_: SimpleNamespace(start=lambda: None))
    sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True).start()
    assert sorted(p.name for p in camera.iterdir()) == ["1234567.png", "12345678901234567890.png"]  # chỉ xoá đúng tên do recorder ghi


def _image(frame: int, saved: list[str]) -> SimpleNamespace:
    return SimpleNamespace(frame=frame, save_to_disk=saved.append)


def test_camera_renders_only_the_frames_it_keeps(tmp_path) -> None:
    recorder = sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True, step_s=0.01)
    assert recorder.camera_interval_s == 0.03
    assert recorder.camera_sensor_tick() == "0.029000"  # dưới 3 bước một chút: sai số float không đẩy sang bước thứ 4
    assert sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True, step_s=0.05).camera_sensor_tick() == "0.0"


def test_camera_keeps_frames_by_spacing_not_by_divisibility(tmp_path, monkeypatch) -> None:
    saved: list[str] = []
    monkeypatch.setattr(sensor_recorder, "save_camera_png", lambda image, path: image.save_to_disk(path))
    recorder = sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True, step_s=0.01)
    # Với sensor_tick, CARLA giao các frame không chia hết cho 3; server bỏ qua sensor_tick thì giao mỗi frame.
    for frame in (104029731, 104029734, 104029737, 104029738, 104029739, 104029740, 104029744):
        recorder._on_camera(_image(frame, saved))
    assert [Path(p).name for p in saved] == ["104029731.png", "104029734.png", "104029737.png", "104029740.png", "104029744.png"]


def _det(depth: float, velocity: float, azimuth_deg: float = 0.0, altitude_deg: float = 0.0) -> SimpleNamespace:
    return SimpleNamespace(
        depth=depth, velocity=velocity, azimuth=math.radians(azimuth_deg), altitude=math.radians(altitude_deg)
    )


def _ego(length_half: float, height_half: float) -> SimpleNamespace:
    box = SimpleNamespace(location=SimpleNamespace(x=0.0, z=height_half), extent=SimpleNamespace(x=length_half, z=height_half))
    return SimpleNamespace(bounding_box=box)


def test_review_camera_follows_from_behind_and_above_each_vehicle() -> None:
    low = sensor_recorder.camera_mount(_ego(2.4, 0.72))  # xe thấp (sedan)
    tall = sensor_recorder.camera_mount(_ego(2.9, 1.3))  # xe cao và dài (van)
    assert low[0] == -2.4 - sensor_recorder.CAMERA_BACK_M and tall[0] == -2.9 - sensor_recorder.CAMERA_BACK_M  # sau đuôi xe, xe dài thì lùi xa hơn
    assert low[1] == 2 * 0.72 + sensor_recorder.CAMERA_ABOVE_ROOF_M and tall[1] > low[1]  # cao hơn nóc từng xe
    assert sensor_recorder.camera_mount(SimpleNamespace()) == sensor_recorder.CAMERA_FALLBACK_M


def test_nearest_target_ahead_gives_ttc() -> None:
    target = sensor_recorder.nearest_radar_target([_det(30.0, -5.0), _det(10.0, -2.5), _det(5.0, -1.0, azimuth_deg=20)])
    assert target == {"radar_depth_m": 10.0, "radar_rel_velocity_ms": -2.5, "radar_ttc_s": 4.0}


def test_road_returns_and_spawn_glitches_are_ignored() -> None:
    # Mặt đường (góc âm) và vận tốc phi vật lý lúc spawn không được thành mục tiêu.
    assert sensor_recorder.nearest_radar_target([_det(3.0, -8.0, altitude_deg=-5), _det(60.0, -5604.0)]) is None


def test_receding_target_has_no_ttc() -> None:
    assert sensor_recorder.nearest_radar_target([_det(12.0, 1.5)])["radar_ttc_s"] is None


def test_summary_reports_braking_and_collision() -> None:
    rows = [
        {"sim_time_s": 0.1, "brake": 0.3, "imu_accel_x_ms2": -47.0},  # khởi tạo của ScenarioRunner
        {"sim_time_s": 0.5, "brake": 0.0, "imu_accel_x_ms2": 0.2, "radar_ttc_s": 3.0},
        {"sim_time_s": 1.0, "brake": 0.8, "imu_accel_x_ms2": -6.5, "imu_jerk_ms3": -13.4, "radar_ttc_s": 1.2},
        {"sim_time_s": 1.5, "brake": 1.0, "imu_accel_x_ms2": -8.0, "obstacle_distance_m": 1.5},
        {"sim_time_s": 2.0, "brake": 1.0, "imu_accel_x_ms2": -40.0},  # xung lực đâm xe
    ]
    summary = sensor_recorder.summarise(rows, [{"sim_time_s": 2.0}])
    assert summary["radar_min_ttc_s"] == 1.2
    assert summary["max_deceleration_ms2"] == 8.0
    assert summary["max_abs_jerk_ms3"] == 13.4
    assert summary["first_brake_time_s"] == 1.0
    assert summary["duration_s"] == 1.9
    assert summary["impact_peak_accel_ms2"] == 40.0
    assert summary["collisions"] == 1
    assert summary["obstacle_min_distance_m"] == 1.5


def _snap(x: float, y: float, vel: tuple, acc: tuple, yaw: float = 0.0) -> SimpleNamespace:
    v3 = lambda t: SimpleNamespace(x=t[0], y=t[1], z=t[2])  # noqa: E731
    tf = SimpleNamespace(location=SimpleNamespace(x=x, y=y, z=0.0), rotation=SimpleNamespace(yaw=yaw))
    return SimpleNamespace(get_transform=lambda: tf, get_velocity=lambda: v3(vel), get_acceleration=lambda: v3(acc))


def test_accel_along_velocity_sign_tells_speeding_up_from_braking() -> None:
    assert sensor_recorder.accel_along_velocity((10.0, 0.0, 0.0), (-6.0, 0.0, 0.0)) == -6.0
    assert sensor_recorder.accel_along_velocity((0.0, -3.0, 0.0), (0.0, -1.0, 0.0)) == 1.0
    # gia tốc vuông góc vận tốc: đổi hướng, không nhanh/chậm dần
    assert sensor_recorder.accel_along_velocity((5.0, 0.0, 0.0), (0.0, 2.0, 0.0)) == 0.0
    # đứng yên: không xác định hướng, không chia cho 0
    assert sensor_recorder.accel_along_velocity((0.0, 0.0, 0.0), (1.0, 0.0, 0.0)) is None


def test_gt_row_keeps_full_vectors() -> None:
    row = sensor_recorder.gt_row(7, 31, "target", "walker.pedestrian.0001", _snap(60.0, -3.6, (0.0, 3.0, 0.0), (0.0, 0.5, 0.0), 90.0))
    assert row == {
        "frame": 7, "actor_id": 31, "role": "target", "type_id": "walker.pedestrian.0001",
        "x_m": 60.0, "y_m": -3.6, "z_m": 0.0, "yaw_deg": 90.0,
        "vx_ms": 0.0, "vy_ms": 3.0, "vz_ms": 0.0, "ax_ms2": 0.0, "ay_ms2": 0.5, "az_ms2": 0.0,
        "speed_ms": 3.0, "a_along_v_ms2": 0.5,
    }
    assert set(row) | {"sim_time_s"} == set(sensor_recorder.GT_COLUMNS)


def _gt(frame: int, role: str, actor_id: int, vx: float, vy: float) -> dict:
    return {"frame": frame, "role": role, "actor_id": actor_id, "vx_ms": vx, "vy_ms": vy, "vz_ms": 0.0,
            "speed_ms": round((vx**2 + vy**2) ** 0.5, 3)}


def test_impact_uses_last_frame_before_contact_and_vector_difference() -> None:
    rows = [
        _gt(10, "ego", 1, 8.0, 0.0), _gt(10, "target", 31, 0.0, 3.0),
        _gt(11, "ego", 1, 6.0, 0.0), _gt(11, "target", 31, 0.0, 4.0),
        _gt(12, "ego", 1, 1.0, 0.0), _gt(12, "target", 31, 9.0, 9.0),  # frame va chạm: đã chịu xung lực
    ]
    impact = sensor_recorder.impact_from_ground_truth({"frame": 12, "other_actor_id": 31}, rows)
    # băng ngang: |(6,0) - (0,4)| = 7,211, không phải 6 - 4 = 2
    assert impact == {"gt_frame_before": 11, "ego_speed_before_ms": 6.0, "other_speed_before_ms": 4.0,
                      "relative_speed_before_ms": 7.211}


def test_impact_without_ground_truth_is_left_empty_not_zero() -> None:
    assert sensor_recorder.impact_from_ground_truth({"frame": 5, "other_actor_id": 99}, [_gt(4, "ego", 1, 5.0, 0.0)]) == {}
    assert sensor_recorder.impact_from_ground_truth({"frame": 5, "other_actor_id": None}, []) == {}


def test_ground_truth_summary_reports_step_gaps_and_actors() -> None:
    rows = [dict(_gt(f, "ego", 1, 5.0, 0.0), sim_time_s=round((f - 100) * 0.01, 3), type_id="vehicle.audi.etron")
            for f in (100, 101, 102, 104)]
    rows.append(dict(_gt(101, "target", 31, 0.0, 3.0), sim_time_s=0.01, type_id="walker.pedestrian.0001"))
    rows[0]["ax_ms2"] = -1664.37  # ScenarioRunner dịch xe lúc khởi tạo
    s = sensor_recorder.summarise_ground_truth(rows)
    assert s["frames"] == 4
    assert s["missing_frames"] == 1
    assert (s["implausible_accel_rows"], s["implausible_accel_last_t"]) == (1, 0.0)
    assert s["step_s"] == {"min": 0.01, "max": 0.02, "mean": 0.0133}
    assert [(a["role"], a["rows"]) for a in s["actors"]] == [("ego", 4), ("target", 1)]
    assert s["coordinates"]["units"]["acceleration"] == "m/s^2"


def _recorded(tmp_path, frames: range) -> sensor_recorder.SensorRecorder:
    recorder = sensor_recorder.SensorRecorder("localhost", 2000, tmp_path / "sensors", camera=True)
    for frame in frames:
        recorder._frame_time[frame] = frame * 0.01
        recorder._gt[frame] = {"ego_speed_ms": 1.0, "throttle": 0.0, "brake": 1.0, "steer": 0.0}
        recorder._gt_actors.append({"frame": frame, "actor_id": 1, "role": "ego", "type_id": "vehicle.audi.etron", "speed_ms": 1.0,
                                    "vx_ms": 1.0, "vy_ms": 0.0, "vz_ms": 0.0})
    return recorder


def _csv_frames(path) -> list[int]:
    import csv
    with path.open(encoding="utf-8") as fh:
        return [int(r["frame"]) for r in csv.DictReader(fh)]


def test_measured_csv_ends_where_it_did_before_the_video_tail(tmp_path) -> None:
    # Lõi chốt ở frame 100; trước đây ScenarioRunner dừng sau 3 tick nên CSV hết ở 103. Đoạn đuôi 104.. chỉ để vẽ video.
    import json
    recorder = _recorded(tmp_path, range(90, 140))
    recorder._collisions = [{"frame": 99, "sim_time_s": 0.99, "other_actor_id": 2}, {"frame": 120, "sim_time_s": 1.2, "other_actor_id": 2}]
    (tmp_path / sensor_recorder.EVALUATION_END_FILE).write_text(json.dumps({"frame": 100, "video_tail_s": 2.0}), encoding="utf-8")
    recorder._write()
    sensors = tmp_path / "sensors"
    assert _csv_frames(sensors / "frames.csv") == list(range(90, 104))
    assert _csv_frames(sensors / sensor_recorder.TAIL_FRAMES_FILE) == list(range(104, 140))
    assert {r for r in _csv_frames(sensors / "ground_truth.csv")} == set(range(90, 104))
    assert [c["frame"] for c in json.loads((sensors / "collisions.json").read_text(encoding="utf-8"))] == [99]  # cú chạm lại sau đó không tính
    assert recorder.summary["collisions"] == 1


def test_without_a_video_tail_a_collision_is_cut_at_the_same_frame(tmp_path) -> None:
    # Lượt không camera giữ kịch bản tới khung chốt + 3 rồi dừng: CSV đo cắt cùng mốc với lượt có camera, không ghi frames_tail.csv.
    import json
    recorder = _recorded(tmp_path, range(90, 106))
    recorder._collisions = [{"frame": 102, "sim_time_s": 1.02, "other_actor_id": 2}, {"frame": 105, "sim_time_s": 1.05, "other_actor_id": 2}]
    (tmp_path / sensor_recorder.EVALUATION_END_FILE).write_text(json.dumps({"frame": 100, "video_tail_s": 0}), encoding="utf-8")
    recorder._write()
    sensors = tmp_path / "sensors"
    assert _csv_frames(sensors / "frames.csv") == list(range(90, 104))
    assert {r for r in _csv_frames(sensors / "ground_truth.csv")} == set(range(90, 104))
    assert [c["frame"] for c in json.loads((sensors / "collisions.json").read_text(encoding="utf-8"))] == [102]  # tiếp xúc báo sau lõi 2 tick vẫn có
    assert not (sensors / sensor_recorder.TAIL_FRAMES_FILE).exists()


def test_runs_without_an_evaluation_end_keep_every_frame(tmp_path) -> None:
    recorder = _recorded(tmp_path, range(90, 105))
    recorder._write()
    assert _csv_frames(tmp_path / "sensors" / "frames.csv") == list(range(90, 105))
    assert not (tmp_path / "sensors" / sensor_recorder.TAIL_FRAMES_FILE).exists()


def test_camera_frames_are_compressed_off_the_callback_and_all_saved_after_detach(tmp_path, monkeypatch) -> None:
    import threading
    import time

    recorder = sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True, step_s=0.01)
    saved: list[str] = []
    gate = threading.Event()

    def slow_save(image, path: str) -> None:  # noqa: ANN001
        gate.wait(2)  # nén PNG chậm (máy bận)
        time.sleep(0.01)
        saved.append(path)

    monkeypatch.setattr(sensor_recorder, "save_camera_png", slow_save)
    recorder._start_camera_writer()
    assert len(recorder._camera_writers) == sensor_recorder.CAMERA_WRITERS
    started = time.monotonic()
    for i in range(20):
        recorder._on_camera(SimpleNamespace(frame=1000 + 3 * i))
    assert time.monotonic() - started < 0.5  # callback trả về ngay, không chờ nén
    gate.set()
    recorder._flush_camera()
    assert len(saved) == 20 and recorder._camera_writers == []


def test_camera_png_keeps_the_colours_and_never_leaves_a_partial_file(tmp_path) -> None:
    pil_image = pytest.importorskip("PIL.Image")  # CI chỉ cài pytest và ruff; Pillow có trong venv CARLA

    # carla.Image.raw_data là BGRA: một điểm đỏ thuần phải ra (255, 0, 0) trong PNG.
    raw = bytes([0, 0, 255, 255]) * 6
    path = tmp_path / "104029731.png"
    sensor_recorder.save_camera_png(SimpleNamespace(width=3, height=2, raw_data=raw), str(path))
    with pil_image.open(path) as image:
        assert image.mode == "RGB" and image.size == (3, 2) and image.getpixel((1, 1)) == (255, 0, 0)
    assert sorted(p.name for p in tmp_path.iterdir()) == ["104029731.png"]  # không còn .tmp.png


def test_retry_drops_partial_frames_left_by_an_interrupted_writer(tmp_path, monkeypatch) -> None:
    camera = tmp_path / "camera"
    camera.mkdir()
    (camera / ("104029731" + sensor_recorder.CAMERA_TMP_SUFFIX)).write_bytes(b"half")
    (camera / "keep.tmp.png").write_bytes(b"x")
    monkeypatch.setattr(sensor_recorder.threading, "Thread", lambda **_: SimpleNamespace(start=lambda: None))
    sensor_recorder.SensorRecorder("localhost", 2000, tmp_path, camera=True).start()
    assert sorted(p.name for p in camera.iterdir()) == ["keep.tmp.png"]
