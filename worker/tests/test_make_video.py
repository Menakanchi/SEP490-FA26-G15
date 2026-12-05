"""Ghép ảnh camera thành video.mp4: chạy được không cần ffmpeg/imageio — ffmpeg được thay bằng hàm giả."""

import subprocess
from pathlib import Path

import make_video
import pytest


def _frames(run: Path, numbers: list[int]) -> Path:
    camera = run / "sensors" / "camera"
    camera.mkdir(parents=True)
    for n in numbers:
        (camera / f"{n:08d}.png").write_bytes(b"png")
    return camera


def _ok_runner(calls: list):
    def run(command, **kwargs):  # noqa: ANN001, ANN202
        calls.append(command)
        Path(command[-1]).write_bytes(b"mp4-bytes")  # ffmpeg thật ghi file đích cuối dòng lệnh
        return subprocess.CompletedProcess(command, 0, "", "")

    return run


def test_frame_files_keep_frame_order_and_skip_other_files(tmp_path: Path) -> None:
    camera = _frames(tmp_path, [301, 21, 101])
    (camera / "notes.txt").write_text("x")
    (camera / "1.png").write_bytes(b"x")
    assert [p.name for p in make_video.frame_files(camera)] == ["00000021.png", "00000101.png", "00000301.png"]
    assert make_video.frame_files(tmp_path / "absent") == []


def test_frame_files_accept_frames_past_99999999_in_numeric_order(tmp_path: Path) -> None:
    # Server CARLA chạy vài ngày: số frame vượt 8 chữ số (run 243 ngày 03/12/2026 ghi 104029731.png) mà video vẫn phải được ghép.
    camera = _frames(tmp_path, [100_000_002, 99_999_998, 104_029_731, 100_000_000])
    assert [p.name for p in make_video.frame_files(camera)] == [
        "99999998.png", "100000000.png", "100000002.png", "104029731.png"]
    lines = make_video.concat_list(make_video.frame_files(camera), 0.03, frame_step_s=0.01).splitlines()
    assert lines[1] == "duration 0.020000"  # 99999998 → 100000000: đúng 2 frame, không âm vì sai thứ tự


def test_concat_list_gives_each_frame_its_interval_and_repeats_the_last(tmp_path: Path) -> None:
    camera = _frames(tmp_path, [1, 11])
    text = make_video.concat_list(make_video.frame_files(camera), 0.1)
    lines = text.splitlines()
    assert lines[1] == "duration 0.100000" and lines[3] == "duration 0.100000"
    assert lines[0] != lines[2]
    assert lines[4] == lines[2]  # ffmpeg bỏ duration của mục cuối: lặp lại để ảnh cuối vẫn đủ thời gian


def test_missing_camera_frames_keep_elapsed_simulation_time(tmp_path: Path) -> None:
    camera = _frames(tmp_path, [100, 130, 140])
    lines = make_video.concat_list(make_video.frame_files(camera), 0.1, frame_step_s=0.01).splitlines()
    assert lines[1] == "duration 0.300000"  # two missed callbacks must not speed up the recording
    assert lines[3] == "duration 0.100000" and lines[5] == "duration 0.100000"


def test_make_video_builds_atomically_and_cleans_temp_files(tmp_path: Path) -> None:
    _frames(tmp_path, [1, 11, 21])
    calls: list = []
    out = tmp_path / make_video.VIDEO_NAME
    result = make_video.make_video(tmp_path / "sensors" / "camera", out, 0.1, ffmpeg="ffmpeg", runner=_ok_runner(calls))
    assert result == out and out.read_bytes() == b"mp4-bytes"
    assert sorted(p.name for p in tmp_path.iterdir()) == ["sensors", "video.mp4"]  # không để lại .partial / .concat
    command = calls[0]
    assert command[0] == "ffmpeg" and "libx264" in command and "+faststart" in command
    assert "fps=10," in command[command.index("-vf") + 1]
    assert command[command.index("-crf") + 1] == str(make_video.VIDEO_CRF) and 20 <= int(make_video.VIDEO_CRF) <= 26  # nhẹ đủ để xem trên mạng, không mờ
    assert command[command.index("-maxrate") + 1] == make_video.VIDEO_MAXRATE and command[command.index("-bufsize") + 1] == make_video.VIDEO_BUFSIZE
    assert command[command.index("-g") + 1] == "10"  # khung chính mỗi giây (10 ảnh/giây → gop 10) để tua / tải từng phần


def test_make_video_returns_none_without_frames_or_ffmpeg(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    out = tmp_path / make_video.VIDEO_NAME
    assert make_video.make_video(tmp_path / "sensors" / "camera", out, 0.1, ffmpeg="ffmpeg", runner=_ok_runner([])) is None
    _frames(tmp_path, [1])
    monkeypatch.setattr(make_video, "find_ffmpeg", lambda: None)
    assert make_video.make_video(tmp_path / "sensors" / "camera", out, 0.1) is None
    assert not out.exists()


def test_ffmpeg_failure_raises_and_leaves_no_partial_video(tmp_path: Path) -> None:
    _frames(tmp_path, [1, 11])

    def failing(command, **kwargs):  # noqa: ANN001, ANN202
        Path(command[-1]).write_bytes(b"half")
        return subprocess.CompletedProcess(command, 1, "", "Unknown encoder 'libx264'")

    with pytest.raises(RuntimeError, match="libx264"):
        make_video.make_video(tmp_path / "sensors" / "camera", tmp_path / make_video.VIDEO_NAME, 0.1, ffmpeg="ffmpeg", runner=failing)
    assert sorted(p.name for p in tmp_path.iterdir()) == ["sensors"]


def _telemetry_csv(run: Path, frames: list[int]) -> None:
    sensors = run / "sensors"
    sensors.mkdir(parents=True, exist_ok=True)
    lines = ["frame,sim_time_s,ego_speed_ms,throttle,brake"] + [f"{n},{i * 0.1:.1f},{10.0 + i},0,{0.5 if i else 0}" for i, n in enumerate(frames)]
    (sensors / "frames.csv").write_text("\n".join(lines) + "\n", encoding="utf-8")


def test_load_telemetry_maps_frame_to_time_speed_kmh_and_brake(tmp_path: Path) -> None:
    _telemetry_csv(tmp_path, [100, 110])
    (tmp_path / "sensors" / "frames.csv").write_text(
        (tmp_path / "sensors" / "frames.csv").read_text(encoding="utf-8") + "bad,row,x,y,z\n", encoding="utf-8")  # hàng hỏng bị bỏ qua
    data = make_video.load_telemetry(tmp_path / "sensors" / "frames.csv")
    assert data[100] == (0.0, 36.0, 0.0) and data[110] == pytest.approx((0.1, 39.6, 0.5))
    assert make_video.load_telemetry(tmp_path / "none.csv") == {}


def test_load_telemetry_skips_non_finite_samples_instead_of_displaying_numbers(tmp_path: Path) -> None:
    telemetry = tmp_path / "frames.csv"
    telemetry.write_text("frame,sim_time_s,ego_speed_ms,brake\n1,NaN,10,0\n2,0,Infinity,0\n3,0,10,NaN\n4,0.2,10,0.5\n", encoding="utf-8")
    assert make_video.load_telemetry(telemetry) == {4: (0.2, 36.0, 0.5)}


def test_overlay_draws_speed_on_a_copy_without_touching_the_source(tmp_path: Path) -> None:
    pil = pytest.importorskip("PIL.Image")
    camera = tmp_path / "sensors" / "camera"
    camera.mkdir(parents=True)
    pil.new("RGB", (1280, 720), (30, 90, 160)).save(camera / "00000100.png")
    _telemetry_csv(tmp_path, [100])
    frames = make_video.frame_files(camera)
    work = tmp_path / "sensors" / make_video.OVERLAY_DIR
    assert make_video.draw_overlays(frames, make_video.load_telemetry(tmp_path / "sensors" / "frames.csv"), work) is True
    with pil.open(camera / "00000100.png") as original, pil.open(work / "00000100.png") as drawn:
        assert original.getpixel((60, 640)) == (30, 90, 160)  # ảnh gốc giữ nguyên
        assert drawn.size == (1280, 720) and drawn.tobytes() != original.tobytes()  # bản vẽ có bảng số liệu
    assert make_video.draw_overlays(frames, {}, tmp_path / "x") is False  # không có số liệu thì dùng ảnh gốc


def test_frames_are_dropped_only_after_the_video_exists(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    camera = _frames(tmp_path, [1, 11])
    monkeypatch.setattr(make_video, "draw_overlays", lambda *a, **k: False)

    def fake_make(source, out_path, interval_s, **kwargs):  # noqa: ANN001, ANN202
        out_path.write_bytes(b"mp4")
        return out_path

    monkeypatch.setattr(make_video, "make_video", fake_make)
    assert make_video.build_run_video(tmp_path, 0.1, keep_frames=True) == tmp_path / make_video.VIDEO_NAME
    assert camera.is_dir()  # --keep-frames giữ ảnh
    assert make_video.build_run_video(tmp_path, 0.1) == tmp_path / make_video.VIDEO_NAME
    assert not camera.exists()  # mặc định ảnh được xoá sau khi ghép xong
    assert sorted(p.name for p in (tmp_path / "sensors").iterdir()) == []  # và không để lại thư mục tạm


def test_frames_are_kept_when_the_video_cannot_be_built(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    camera = _frames(tmp_path, [1, 11])
    monkeypatch.setattr(make_video, "draw_overlays", lambda *a, **k: False)
    monkeypatch.setattr(make_video, "make_video", lambda *a, **k: None)  # không có ffmpeg
    assert make_video.build_run_video(tmp_path, 0.1) is None
    assert len(list(camera.iterdir())) == 2  # không có video thì ảnh là thứ duy nhất để xem


def test_build_run_video_never_breaks_the_run_and_drops_a_stale_video(tmp_path: Path, monkeypatch: pytest.MonkeyPatch,
                                                                      capsys: pytest.CaptureFixture[str]) -> None:
    _frames(tmp_path, [1, 11])
    (tmp_path / make_video.VIDEO_NAME).write_bytes(b"old run")

    def boom(*args, **kwargs):  # noqa: ANN002, ANN003, ANN202
        raise RuntimeError("ffmpeg mã 1: lỗi")

    monkeypatch.setattr(make_video, "make_video", boom)
    assert make_video.build_run_video(tmp_path, 0.1) is None  # lỗi chỉ thành cảnh báo
    assert not (tmp_path / make_video.VIDEO_NAME).exists()  # video của lần chạy trước không đứng cạnh kết quả mới
    assert "Không tạo được video.mp4" in capsys.readouterr().err


def test_missing_telemetry_keeps_original_frame_instead_of_drawing_zeroes(tmp_path: Path) -> None:
    pil = pytest.importorskip("PIL.Image")
    camera = tmp_path / "camera"
    camera.mkdir()
    for frame in (100, 110):
        pil.new("RGB", (1280, 720), (30, 90, 160)).save(camera / f"{frame:08d}.png")
    work = tmp_path / "work"
    assert make_video.draw_overlays(make_video.frame_files(camera), {100: (0.0, 36.0, 0.0)}, work)
    assert (work / "00000110.png").read_bytes() == (camera / "00000110.png").read_bytes()


def test_overlay_workspace_from_interrupted_attempt_is_not_reused(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    _frames(tmp_path, [100])
    work = tmp_path / "sensors" / make_video.OVERLAY_DIR
    work.mkdir()
    (work / "00000001.png").write_bytes(b"previous attempt")

    def overlay(frames, _telemetry, output):  # noqa: ANN001, ANN202
        output.mkdir(exist_ok=True)
        for frame in frames:
            (output / frame.name).write_bytes(b"current attempt")
        return True

    def video(source, output, _interval, **_kwargs):  # noqa: ANN001, ANN003, ANN202
        assert [frame.name for frame in make_video.frame_files(source)] == ["00000100.png"]
        output.write_bytes(b"mp4")
        return output

    monkeypatch.setattr(make_video, "draw_overlays", overlay)
    monkeypatch.setattr(make_video, "make_video", video)
    assert make_video.build_run_video(tmp_path, 0.1) == tmp_path / make_video.VIDEO_NAME


def test_unremovable_stale_video_is_nonfatal(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    camera = _frames(tmp_path, [100])
    output = tmp_path / make_video.VIDEO_NAME
    output.write_bytes(b"stale")
    unlink = Path.unlink

    def locked(path, *args, **kwargs):  # noqa: ANN001, ANN002, ANN003, ANN202
        if path == output:
            raise PermissionError("video in use")
        return unlink(path, *args, **kwargs)

    monkeypatch.setattr(Path, "unlink", locked)
    assert make_video.build_run_video(tmp_path, 0.1) is None
    assert camera.is_dir()


def test_background_encoding_limits_ffmpeg_threads(tmp_path: Path) -> None:
    _frames(tmp_path, [1, 4, 7])
    calls: list = []
    out = tmp_path / make_video.VIDEO_NAME
    make_video.make_video(tmp_path / "sensors" / "camera", out, 0.03, ffmpeg="ffmpeg", runner=_ok_runner(calls), threads=2)
    command = calls[0]
    assert command[command.index("-threads") + 1] == "2" and command[-1].endswith(".partial.mp4")  # file đích vẫn ở cuối lệnh
    make_video.make_video(tmp_path / "sensors" / "camera", out, 0.03, ffmpeg="ffmpeg", runner=_ok_runner(calls))
    assert "-threads" not in calls[1]  # chạy tay: để ffmpeg tự chọn


def _lifecycle(run: Path, camera: object) -> None:
    run.mkdir(exist_ok=True)
    (run / make_video.LIFECYCLE_NAME).write_text(__import__("json").dumps({"stopped": False, "camera": camera}), encoding="utf-8")


def test_cli_reads_the_camera_cadence_written_by_the_deferred_run(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    _lifecycle(tmp_path, {"interval_s": 0.03, "frame_step_s": 0.01})
    calls: list = []
    monkeypatch.setattr(make_video, "lower_priority", lambda: calls.append("low"))

    def build(run_dir, interval, **kwargs):  # noqa: ANN001, ANN003, ANN202
        calls.append((run_dir, interval, kwargs))
        (run_dir / make_video.VIDEO_NAME).write_bytes(b"mp4")
        return run_dir / make_video.VIDEO_NAME

    monkeypatch.setattr(make_video, "build_run_video", build)
    assert make_video.main([str(tmp_path), "--background"]) == 0
    assert calls == ["low", (tmp_path, 0.03, {"keep_frames": False, "frame_step_s": 0.01, "threads": make_video.BACKGROUND_THREADS})]
    calls.clear()
    assert make_video.main([str(tmp_path), "--interval", "0.1", "--keep-frames"]) == 0  # tham số dòng lệnh thắng lifecycle.json
    assert calls == [(tmp_path, 0.1, {"keep_frames": True, "frame_step_s": 0.01, "threads": None})]


@pytest.mark.parametrize("camera", [None, {}, {"interval_s": 0}, {"interval_s": "x"}, {"interval_s": 0.03, "frame_step_s": -1}])
def test_cli_refuses_to_guess_a_missing_or_invalid_cadence(camera: object, tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    _lifecycle(tmp_path, camera)
    monkeypatch.setattr(make_video, "build_run_video", lambda *_, **__: pytest.fail("không ghép khi không biết nhịp ảnh"))
    assert make_video.main([str(tmp_path)]) == 1
    assert make_video.main([str(tmp_path / "absent")]) == 1


def test_cli_reports_failure_when_no_video_was_built(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    _lifecycle(tmp_path, {"interval_s": 0.03})
    monkeypatch.setattr(make_video, "build_run_video", lambda *_, **__: None)
    assert make_video.main([str(tmp_path)]) == 1


def test_tail_after_the_collision_still_gets_speed_drawn_on_the_video(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    import sensor_recorder

    assert make_video.TAIL_FRAMES_NAME == sensor_recorder.TAIL_FRAMES_FILE
    _frames(tmp_path, [100, 103])
    header = "frame,sim_time_s,ego_speed_ms,brake\n"
    (tmp_path / "sensors" / "frames.csv").write_text(header + "100,1.0,5.0,1.0\n", encoding="utf-8")
    (tmp_path / "sensors" / make_video.TAIL_FRAMES_NAME).write_text(header + "103,1.03,4.0,1.0\n", encoding="utf-8")
    seen: dict = {}

    def overlay(frames, telemetry, out_dir):  # noqa: ANN001, ANN202
        seen.update(telemetry)
        return False

    monkeypatch.setattr(make_video, "draw_overlays", overlay)
    monkeypatch.setattr(make_video, "make_video", lambda *_a, **_k: None)
    make_video.build_run_video(tmp_path, 0.03)
    assert sorted(seen) == [100, 103] and seen[103][1] == pytest.approx(14.4)  # 4 m/s của đoạn đuôi
