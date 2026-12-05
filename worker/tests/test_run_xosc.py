"""Phần thuần của ``run_xosc.py`` (bản sao runtime, mã thoát, tên simulator) — không cần server CARLA hay JVM."""

from __future__ import annotations

import json
import os
import signal
import subprocess
import sys
from pathlib import Path
from types import SimpleNamespace
from xml.etree import ElementTree as ET

import pytest
import run_xosc


@pytest.mark.parametrize("state", [
    {"connected": False, "scenario_runner": True},
    {"connected": True, "compatible": False, "scenario_runner": True},
    {"connected": True, "compatible": True, "scenario_runner": False},
])
def test_unavailable_carla_never_creates_synthetic_carla_results(
    state: dict, xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    out = tmp_path / "run"
    monkeypatch.setattr(run_xosc.bridge, "snapshot_core", lambda _: {"jar": "vsos-core.jar"})
    monkeypatch.setattr(run_xosc.bridge, "xosc_info", lambda _: {"suffix": "-xosc16", "step_s": 0.01})
    monkeypatch.setattr(run_xosc, "probe", lambda *_: state)
    monkeypatch.setattr(run_xosc.bridge, "Bridge", lambda *_: pytest.fail("Synthetic frames must not acquire a CARLA identity"))
    monkeypatch.setenv("VEHICSIM_CORE_CLASSPATH", "before-test")
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.1", port=2000, sr_root=tmp_path)
    with pytest.raises(RuntimeError, match="CARLA chưa sẵn sàng"):
        run_xosc.run(args)
    assert not (out / "result.json").exists()
    assert not (out / "lifecycle.json").exists()


@pytest.mark.parametrize("failure", [subprocess.TimeoutExpired("scenario_runner", 1), RuntimeError("process failed")])
def test_failed_scenario_drops_result_written_before_process_failure(
    failure: Exception, xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    out = tmp_path / "run"
    monkeypatch.setattr(run_xosc.bridge, "snapshot_core", lambda _: {"jar": "vsos-core.jar"})
    monkeypatch.setattr(run_xosc.bridge, "xosc_info", lambda _: {"suffix": "-xosc16", "step_s": 0.01})
    monkeypatch.setattr(run_xosc, "probe", lambda *_: {"connected": True, "compatible": True, "scenario_runner": True, "version": "0.9.16"})
    monkeypatch.setenv("VEHICSIM_CORE_CLASSPATH", "before-test")
    world = SimpleNamespace(get_map=lambda: SimpleNamespace(name="Town04"))
    client = SimpleNamespace(set_timeout=lambda _: None, get_world=lambda: world)
    monkeypatch.setitem(sys.modules, "carla", SimpleNamespace(Client=lambda *_: client))
    monkeypatch.setattr(run_xosc, "release_world", lambda *_: 0)
    recorder = SimpleNamespace(start=lambda: None, stop=lambda: None)
    monkeypatch.setattr(run_xosc.sensor_recorder, "SensorRecorder", lambda *_, **__: recorder)
    monkeypatch.setattr(run_xosc.subprocess, "Popen", lambda *_, **__: SimpleNamespace(poll=lambda: 0))

    def failed_wait(*_):
        (out / "result.json").write_text('{"partial": true}', encoding="utf-8")
        raise failure

    monkeypatch.setattr(run_xosc, "wait_for_exit", failed_wait)
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.1", port=2000, sr_root=tmp_path, camera=False, hud=False, timeout=1,
                           tm_port=8005, follow=True, defer_video=False)
    with pytest.raises(type(failure)):
        run_xosc.run(args)
    assert not (out / "result.json").exists()
    assert (out / "lifecycle.json").exists()


@pytest.mark.parametrize("current_criteria", [False, True])
def test_retry_only_accepts_criteria_written_by_the_current_attempt(
    current_criteria: bool, xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    out = tmp_path / "run"
    out.mkdir()
    old_criteria = out / "previous-criteria.json"
    old_criteria.write_text('{"criteria": [{"name": "CollisionTest"}]}', encoding="utf-8")
    # An unrelated old artifact must not break a new run either.
    (out / "old-partial.json").write_text('{"incomplete":', encoding="utf-8")
    monkeypatch.setattr(run_xosc.bridge, "snapshot_core", lambda _: {"jar": "vsos-core.jar"})
    monkeypatch.setattr(run_xosc.bridge, "xosc_info", lambda _: {"suffix": "-xosc16", "step_s": 0.01})
    monkeypatch.setattr(run_xosc, "probe", lambda *_: {"connected": True, "compatible": True, "scenario_runner": True, "version": "0.9.16"})
    monkeypatch.setenv("VEHICSIM_CORE_CLASSPATH", "before-test")
    world = SimpleNamespace(get_map=lambda: SimpleNamespace(name="Town04"))
    client = SimpleNamespace(set_timeout=lambda _: None, get_world=lambda: world)
    monkeypatch.setitem(sys.modules, "carla", SimpleNamespace(Client=lambda *_: client))
    monkeypatch.setattr(run_xosc, "release_world", lambda *_: 0)
    monkeypatch.setattr(run_xosc.sensor_recorder, "SensorRecorder", lambda *_, **__: SimpleNamespace(start=lambda: None, stop=lambda: None))
    monkeypatch.setattr(run_xosc.subprocess, "Popen", lambda *_, **__: SimpleNamespace(poll=lambda: 0))

    def completed_wait(*_):
        (out / "result.json").write_text('{"format": "vehicsim.result/v1"}', encoding="utf-8")
        if current_criteria:
            (out / "current-criteria.json").write_text('{"criteria": [{"name": "CollisionTest", "test_status": "FAILURE"}]}', encoding="utf-8")
        return 0

    monkeypatch.setattr(run_xosc, "wait_for_exit", completed_wait)
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.1", port=2000, sr_root=tmp_path, camera=False, hud=False, timeout=1,
                           tm_port=8005, follow=True, defer_video=False)
    if current_criteria:
        assert run_xosc.run(args) == 0  # CollisionTest FAILURE is an AEB result, not a process failure.
        assert (out / "result.json").exists()
    else:
        with pytest.raises(RuntimeError, match="thiếu kết quả"):
            run_xosc.run(args)
        assert not (out / "result.json").exists()
    assert old_criteria.exists()
    assert json.loads((out / "lifecycle.json").read_text(encoding="utf-8"))["destroyed_after"] == 0


def _completed_run(xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> tuple[Path, list, list, list]:
    """Một lượt chạy xong (ScenarioRunner giả ghi result + criteria); trả thư mục run, các lệnh Popen, lần dọn world, lần ghép video."""
    out = tmp_path / "run"
    monkeypatch.setattr(run_xosc.bridge, "snapshot_core", lambda _: {"jar": "vsos-core.jar"})
    monkeypatch.setattr(run_xosc.bridge, "xosc_info", lambda _: {"suffix": "-xosc16", "step_s": 0.01})
    monkeypatch.setattr(run_xosc, "probe", lambda *_: {"connected": True, "compatible": True, "scenario_runner": True, "version": "0.9.16"})
    monkeypatch.setenv("VEHICSIM_CORE_CLASSPATH", "before-test")
    world = SimpleNamespace(get_map=lambda: SimpleNamespace(name="Town04"))
    client = SimpleNamespace(set_timeout=lambda _: None, get_world=lambda: world)
    monkeypatch.setitem(sys.modules, "carla", SimpleNamespace(Client=lambda *_: client))
    releases: list = []
    monkeypatch.setattr(run_xosc, "release_world", lambda _client, tm_port=8005: releases.append(tm_port) or 0)
    recorder = SimpleNamespace(start=lambda: None, stop=lambda: None, camera_interval_s=0.03)
    monkeypatch.setattr(run_xosc.sensor_recorder, "SensorRecorder", lambda *_, **__: recorder)
    launched: list = []
    monkeypatch.setattr(run_xosc.subprocess, "Popen", lambda command, **__: launched.append(command) or SimpleNamespace(poll=lambda: 0))

    def completed_wait(*_):
        (out / "result.json").write_text('{"format": "vehicsim.result/v1"}', encoding="utf-8")
        (out / "criteria.json").write_text('{"criteria": [{"name": "CollisionTest"}]}', encoding="utf-8")
        return 0

    monkeypatch.setattr(run_xosc, "wait_for_exit", completed_wait)
    videos: list = []
    monkeypatch.setattr(run_xosc.make_video, "build_run_video", lambda *a, **k: videos.append((a, k)))
    return out, launched, releases, videos


def test_deferred_video_leaves_encoding_to_the_backend_and_records_the_camera_cadence(
    xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    out, launched, releases, videos = _completed_run(xosc, tmp_path, monkeypatch)
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.2", port=2010, sr_root=tmp_path, camera=True, hud=False, timeout=1,
                           tm_port=8015, follow=False, defer_video=True, keep_frames=False, video_tail=2.0)
    assert run_xosc.run(args) == 0
    assert videos == []  # ffmpeg không chạy trong lúc backend còn giữ khóa CARLA
    lifecycle = json.loads((out / "lifecycle.json").read_text(encoding="utf-8"))
    assert lifecycle["camera"] == {"interval_s": 0.03, "frame_step_s": 0.01}
    assert list(lifecycle["timing_s"]) == ["core_snapshot", "xosc_checked", "probe", "world_ready", "recorder_started",
                                          "scenario_runner_started", "scenario_runner_exited", "cleaned_up"]
    assert len(launched) == 1  # --no-follow: chỉ ScenarioRunner, không có follow_hero
    command = launched[0]
    assert command[command.index("--trafficManagerPort") + 1] == "8015" and command[command.index("--port") + 1] == "2010"
    assert releases == [8015, 8015]  # dọn trước và sau bằng đúng Traffic Manager của server này
    runtime = ET.parse(out / "scenario.runtime.xosc")
    assert runtime.find(".//Controller[@name='VehicSimAEB']/Properties/Property[@name='video_tail_s']").get("value") == "2"


def test_runs_without_camera_never_get_a_video_tail(xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    out, _, _, _ = _completed_run(xosc, tmp_path, monkeypatch)
    out.mkdir(parents=True)
    (out / run_xosc.sensor_recorder.EVALUATION_END_FILE).write_text('{"frame": 1, "video_tail_s": 2}', encoding="utf-8")  # lần chạy trước
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.1", port=2000, sr_root=tmp_path, camera=False, hud=False, timeout=1,
                           tm_port=8005, follow=True, defer_video=True, keep_frames=False)  # lượt tối ưu / regression: backend bỏ --camera
    assert run_xosc.run(args) == 0
    runtime = ET.parse(out / "scenario.runtime.xosc")
    assert runtime.find(".//Controller[@name='VehicSimAEB']/Properties/Property[@name='video_tail_s']").get("value") == "0"
    assert not (out / run_xosc.sensor_recorder.EVALUATION_END_FILE).exists()  # mốc cũ không được cắt CSV của lần này


def test_manual_runs_still_build_the_video_and_follow_the_ego(xosc: Path, tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    out, launched, _, videos = _completed_run(xosc, tmp_path, monkeypatch)
    args = SimpleNamespace(out=out, xosc=xosc, host="127.0.0.1", port=2000, sr_root=tmp_path, camera=True, hud=True, timeout=1,
                           tm_port=8005, follow=True, defer_video=False, keep_frames=False, video_tail=0.0)
    assert run_xosc.run(args) == 0
    assert len(videos) == 1 and videos[0][0] == (out.resolve(), 0.03)
    assert any("follow_hero.py" in str(part) for part in launched[0]) and "--hud" in launched[0]
    assert "video_done" in json.loads((out / "lifecycle.json").read_text(encoding="utf-8"))["timing_s"]


def test_tm_port_comes_from_the_environment_for_repeat_runs(monkeypatch: pytest.MonkeyPatch) -> None:
    captured: dict = {}
    monkeypatch.setattr(run_xosc, "install_stop_handlers", lambda: None)
    monkeypatch.setattr(run_xosc, "run", lambda args: captured.update(vars(args)) or 0)
    monkeypatch.setenv("CARLA_TM_PORT", "8015")
    assert run_xosc.main(["scenario.xosc"]) == 0
    assert captured["tm_port"] == 8015 and captured["follow"] is True and captured["defer_video"] is False
    assert captured["video_tail"] == run_xosc.VIDEO_TAIL_S == 2.0
    assert run_xosc.main(["scenario.xosc", "--tm-port", "8025", "--no-follow", "--defer-video"]) == 0
    assert captured["tm_port"] == 8025 and captured["follow"] is False and captured["defer_video"] is True


def test_carla_simulator_name_ignores_build_suffix() -> None:
    assert run_xosc.carla_simulator("0.9.16") == "carla-0.9.16"
    assert run_xosc.carla_simulator("0.9.15-12-gabc1234") == "carla-0.9.15"


def test_runtime_copy_keeps_exported_file_unchanged(xosc: Path, tmp_path: Path) -> None:
    target, out = tmp_path / "runtime.xosc", tmp_path / "out"
    original = xosc.read_text(encoding="utf-8")
    run_xosc.prepare_runtime(xosc, target, out, "carla-0.9.16-xosc15")
    assert xosc.read_text(encoding="utf-8") == original  # file tải xuống giữ nguyên, chỉ bản runtime được gắn đường dẫn
    source, runtime = ET.parse(xosc), ET.parse(target)
    assert [p.attrib for p in source.iterfind(".//ParameterDeclaration")] == [p.attrib for p in runtime.iterfind(".//ParameterDeclaration")]
    properties = runtime.find(".//Controller[@name='VehicSimAEB']/Properties")
    values = {p.attrib["name"]: p.attrib["value"] for p in properties.iterfind("Property")}
    assert values["module"] == str(run_xosc.WORKER / "vehicsim_aeb_control.py")
    assert values["xosc_file"] == str(xosc.resolve())
    assert values["out_dir"] == str(out.resolve())
    assert values["simulator_version"] == "carla-0.9.16-xosc15"


def test_runtime_copy_overwrites_stale_controller_properties(xosc: Path, tmp_path: Path) -> None:
    first, second = tmp_path / "a.xosc", tmp_path / "b.xosc"
    run_xosc.prepare_runtime(xosc, first, tmp_path, "carla-0.9.16-xosc2")
    run_xosc.prepare_runtime(first, second, tmp_path, "carla-0.9.16-xosc15")
    properties = ET.parse(second).find(".//Controller[@name='VehicSimAEB']/Properties")
    assert [p.attrib["value"] for p in properties.iterfind("Property[@name='simulator_version']")] == ["carla-0.9.16-xosc15"]


def test_xosc_without_the_vehicsim_controller_is_rejected(tmp_path: Path) -> None:
    other = tmp_path / "other.xosc"
    other.write_text("<OpenSCENARIO><ParameterDeclarations /></OpenSCENARIO>", encoding="utf-8")
    with pytest.raises(ValueError, match="controller AEB"):
        run_xosc.prepare_runtime(other, tmp_path / "runtime.xosc", tmp_path, "carla-0.9.16-xosc15")
    assert not (tmp_path / "runtime.xosc").exists()


def test_environment_puts_worker_and_scenario_runner_on_the_python_path(tmp_path: Path) -> None:
    env = run_xosc.environment(tmp_path)
    paths = env["PYTHONPATH"].split(os.pathsep)
    assert str(run_xosc.WORKER) in paths and str(tmp_path) in paths
    assert env["PYTHONUNBUFFERED"] == "1"  # scenario_runner.log đúng thứ tự thời gian (print Python không bị đệm sau log C++ CARLA)


def test_legacy_json_jobs_fail_clearly_instead_of_running_a_removed_runner(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    monkeypatch.setattr(run_xosc, "install_stop_handlers", lambda: None)
    monkeypatch.setattr(run_xosc, "run", lambda args: pytest.fail("không được chạy ScenarioRunner cho bundle .json"))
    assert run_xosc.main([str(tmp_path / "bundle.json"), "--out", str(tmp_path), "--fast"]) == run_xosc.EXIT_BAD_INPUT
    error = capsys.readouterr().err
    assert ".xosc" in error and "BridgeMain kinematic" in error


def test_run_failures_map_to_distinct_exit_codes(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.setattr(run_xosc, "install_stop_handlers", lambda: None)
    scenario = str(tmp_path / "scenario.xosc")

    def stopped(_args):
        raise run_xosc.RunStoppedError("dừng")

    def broken(_args):
        raise RuntimeError("môi trường chưa sẵn sàng")

    monkeypatch.setattr(run_xosc, "run", stopped)
    assert run_xosc.main([scenario]) == run_xosc.EXIT_STOPPED
    monkeypatch.setattr(run_xosc, "run", broken)
    assert run_xosc.main([scenario]) == run_xosc.EXIT_SIMULATOR_ERROR
    assert len({run_xosc.EXIT_BAD_INPUT, run_xosc.EXIT_SIMULATOR_ERROR, run_xosc.EXIT_STOPPED}) == 3


@pytest.mark.skipif(not hasattr(signal, "SIGTERM"), reason="không có SIGTERM")
def test_stop_signal_becomes_a_clean_exit_so_finally_blocks_run() -> None:
    names = [n for n in ("SIGTERM", "SIGBREAK") if hasattr(signal, n)]
    previous = {n: signal.getsignal(getattr(signal, n)) for n in names}
    try:
        run_xosc.install_stop_handlers()
        with pytest.raises(SystemExit) as stop:
            signal.raise_signal(signal.SIGTERM)
        assert stop.value.code == run_xosc.EXIT_STOPPED
    finally:
        for name, handler in previous.items():
            signal.signal(getattr(signal, name), handler)
