"""Chạy file .xosc VehicSim bằng ScenarioRunner trên CARLA local, ghi result và sensor.

    worker/.venv-carla/Scripts/python worker/run_xosc.py scenario.xosc --out data/run
    worker/.venv-carla/Scripts/python worker/run_xosc.py --status

CARLA server bật riêng; SR_ROOT mặc định ~/scenario_runner. Chỉ nhận .xosc do web xuất; logic AEB, chấm điểm và đọc
file nằm ở lõi Java (ADR-042), file này chỉ điều phối ScenarioRunner và dọn server CARLA.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import signal
import subprocess
import sys
import time
from pathlib import Path
from xml.etree import ElementTree as ET

import bridge
import make_video
import sensor_recorder

WORKER = Path(__file__).resolve().parent
STOP_FLAG = "stop.requested"  # backend ghi vào thư mục run để xin dừng (Windows không có tín hiệu mềm cho tiến trình con)
POLL_S = 0.5
_ACTOR_PREFIXES = ("vehicle.", "walker.", "sensor.", "controller.")
# Traffic Manager do ScenarioRunner mở trên máy chạy worker. Mỗi server CARLA chạy song song cần cổng TM riêng
# (exec plan 2026-12-05-chay-song-song-carla); một server thì giữ 8005 như trước.
TM_PORT = 8005
# Đoạn quay thêm sau va chạm cho video xem lại (người đi bộ được bật vật lý, CARLA tự tính cú văng). Chỉ khi có --camera; kết quả và CSV đo không đổi.
VIDEO_TAIL_S = 2.0

# Chạy xong thì thoát 0 kể cả khi AEB FAIL (đó là kết quả kiểm thử, không phải lỗi). Khác 0 nghĩa là không có kết quả để đọc.
EXIT_BAD_INPUT = 2
EXIT_SIMULATOR_ERROR = 3
EXIT_STOPPED = 4  # bị yêu cầu dừng (hủy hoặc hết thời gian) — đã dọn dẹp xong mới thoát

LEGACY_JSON_MESSAGE = (
    "run_xosc.py chỉ chạy file .xosc: runner CARLA trực tiếp (bundle .json) đã gỡ ở ADR-042. Xuất lại .xosc từ web; "
    "chạy lại bundle bằng bộ động học: java -cp target/classes com.vsos.core.bridge.BridgeMain kinematic <file>"
)


def install_stop_handlers() -> None:
    """SIGTERM (Linux) / CTRL_BREAK (Windows) -> ``SystemExit`` để các khối ``finally`` kịp chạy.

    Backend dừng worker quá hạn bằng các tín hiệu này trước khi giết cứng. Nếu bị giết cứng giữa chừng, CARLA giữ lại
    xe/người đi bộ/cảm biến và kẹt ở chế độ đồng bộ — đã tái hiện trên 0.9.16 ngày 01/10/2026.
    """

    def _stop(signum, _frame) -> None:
        raise SystemExit(EXIT_STOPPED)

    for name in ("SIGTERM", "SIGBREAK"):
        if hasattr(signal, name):
            signal.signal(getattr(signal, name), _stop)


def _console_safe() -> None:
    # Console Windows (cp1252) không in được "·", "²", chữ Việt -> thay ký tự thay vì chết.
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(errors="replace")
        except (AttributeError, ValueError):
            pass


class RunStoppedError(Exception):
    """Backend xin dừng run này (hủy hoặc hết thời gian); đã dọn xong thì thoát EXIT_STOPPED."""


def wait_for_exit(proc: subprocess.Popen, timeout: float, stop_flag: Path) -> int:
    """Chờ ScenarioRunner thoát, nhưng nhìn thấy cờ dừng trong vòng ``POLL_S`` thay vì chờ hết ``timeout``."""
    waited = 0.0
    while True:
        try:
            return proc.wait(timeout=POLL_S)
        except subprocess.TimeoutExpired:
            waited += POLL_S
        if stop_flag.exists():
            raise RunStoppedError(f"Có yêu cầu dừng ({stop_flag.name})")
        if waited >= timeout:
            raise subprocess.TimeoutExpired(proc.args, timeout)


def carla_simulator(version: str) -> str:
    """``"0.9.16"`` hoặc ``"0.9.16-12-gabc"`` (``client.get_server_version()``) -> ``"carla-0.9.16"``; trùng ``Bundle.carlaSimulator`` của lõi Java."""
    match = re.match(r"\d+\.\d+\.\d+", version.strip())
    return f"carla-{match.group(0) if match else version.strip()}"[:30]


def release_world(client, tm_port: int = TM_PORT) -> int:  # noqa: ANN001 - carla.Client
    """Trả server về trạng thái sạch: không đồng bộ, không còn xe/người/cảm biến của lần chạy trước. Trả số actor đã xoá.

    ScenarioRunner bị giết cứng (hủy, timeout, Windows ``terminate``) không kịp dọn: actor còn lại và server kẹt chế độ
    đồng bộ chờ một tick không bao giờ đến. Một server chỉ chạy tuần tự các run của VehicSim nên xoá theo loại actor là an toàn.
    """
    world = client.get_world()
    settings = world.get_settings()
    settings.synchronous_mode = False
    settings.fixed_delta_seconds = None
    world.apply_settings(settings)
    world.wait_for_tick()  # ở chế độ đồng bộ, get_actors() là ảnh cũ cho tới tick kế tiếp (đo 01/10)
    leftovers = [a for a in world.get_actors() if a.type_id.startswith(_ACTOR_PREFIXES)]
    # Cảm biến và controller phải dừng trước chủ của chúng.
    for actor in sorted(leftovers, key=lambda a: not a.type_id.startswith(("sensor.", "controller."))):
        try:
            if actor.type_id.startswith(("sensor.", "controller.")):
                actor.stop()
            actor.destroy()
        except RuntimeError:  # đã bị xoá cùng chủ
            pass
    client.get_trafficmanager(tm_port).set_synchronous_mode(False)
    return len(leftovers)


def environment(sr_root: Path) -> dict[str, str]:
    env = dict(os.environ)
    carla_root = Path(env.get("CARLA_ROOT", "C:/Carla_package" if os.name == "nt" else "/opt/carla-simulator"))
    env["PYTHONPATH"] = os.pathsep.join((str(WORKER), str(carla_root / "PythonAPI/carla"), str(sr_root), env.get("PYTHONPATH", "")))
    env["PYTHONIOENCODING"] = "utf-8"
    # print() của ScenarioRunner bị đệm khi ghi ra file còn log C++ của CARLA thì không: thiếu dòng này, scenario_runner.log đảo thứ tự
    # (vd. "failed to destroy actor" hiện trước "Preparing scenario" dù xảy ra lúc dọn dẹp cuối run).
    env["PYTHONUNBUFFERED"] = "1"
    return env


def probe(host: str, port: int, sr_root: Path) -> dict:
    info = {"connected": False, "version": None, "scenario_runner": (sr_root / "scenario_runner.py").is_file()}
    try:
        import carla

        client = carla.Client(host, port)
        client.set_timeout(3.0)
        info["version"] = client.get_server_version()
        info["client_version"] = client.get_client_version()
        info["connected"] = True
        info["compatible"] = carla_simulator(info["version"]) == carla_simulator(info["client_version"])
    except (ImportError, RuntimeError) as exc:
        info["error"] = str(exc)
    return info


def prepare_runtime(source: Path, target: Path, out: Path, simulator: str, video_tail_s: float = 0.0) -> None:
    """Bản runtime của ``.xosc`` (file tải xuống giữ nguyên): đường dẫn controller local và ``video_tail_s`` — số giây quay thêm sau va chạm,
    chỉ để xem lại. Lượt va chạm nào controller cũng ghi ``evaluation_end.json`` và recorder cắt CSV đo ở khung chốt + 3, nên đầu ra giống nhau dù có
    đoạn đuôi hay không."""
    tree = ET.parse(source)
    properties = tree.find(".//Controller[@name='VehicSimAEB']/Properties")
    if properties is None:
        raise ValueError("File .xosc thiếu controller AEB của VehicSim")
    overrides = {"module": str(WORKER / "vehicsim_aeb_control.py"), "xosc_file": str(source.resolve()),
                 "out_dir": str(out.resolve()), "simulator_version": simulator, "video_tail_s": f"{max(0.0, video_tail_s):g}"}
    for name, value in overrides.items():
        prop = properties.find(f"Property[@name='{name}']")
        if prop is None:
            prop = ET.SubElement(properties, "Property", name=name)
        prop.set("value", value)
    # Xe phía trước (ADR-050): controller của xe mục tiêu nằm cạnh controller AEB trong worker/.
    lead = tree.find(".//Controller[@name='VehicSimLead']/Properties/Property[@name='module']")
    if lead is not None:
        lead.set("value", str(WORKER / "vehicsim_lead_control.py"))
    tree.write(target, encoding="utf-8", xml_declaration=True)


def run(args: argparse.Namespace) -> int:
    out = (args.out or args.xosc.with_suffix("")).resolve()
    out.mkdir(parents=True, exist_ok=True)
    # Mốc thời gian (giây từ lúc bắt đầu) của từng bước, ghi vào lifecycle.json để đo xem một lượt tốn thời gian ở đâu.
    started = time.monotonic()
    timing: dict[str, float] = {}

    def mark(step: str) -> None:
        timing[step] = round(time.monotonic() - started, 3)

    # Mọi lần gọi Java của run này (kể cả controller trong tiến trình ScenarioRunner, thừa hưởng biến môi trường) dùng một jar chụp sẵn,
    # không đọc target/classes mà mvnw clean/IDE có thể xoá giữa chừng.
    core = bridge.snapshot_core(out / "core" / "vsos-core.jar")
    os.environ["VEHICSIM_CORE_CLASSPATH"] = str(out / "core" / core["jar"])
    mark("core_snapshot")
    # Lõi Java đọc và kiểm file (không nhận XML ngoài hợp đồng/không rõ metadata vào đường ghi kết quả) và cho biết profile thời gian.
    info = bridge.xosc_info(args.xosc)
    mark("xosc_checked")
    state = probe(args.host, args.port, args.sr_root)
    mark("probe")
    if not state["connected"] or not state.get("compatible") or not state["scenario_runner"]:
        raise RuntimeError(
            f"CARLA chưa sẵn sàng ({args.host}:{args.port}): cần server/client tương thích và ScenarioRunner. "
            "Kiểm tra --status hoặc chọn bộ động học để chạy offline."
        )
    import carla

    client = carla.Client(args.host, args.port)
    client.set_timeout(120.0)
    world = client.get_world()
    # Nạp map trước khi gắn recorder, tránh thread recorder bỏ cuộc trong lúc ScenarioRunner load_world.
    map_name = ET.parse(args.xosc).find("./RoadNetwork/LogicFile").attrib["filepath"]
    if world.get_map().name.split("/")[-1] != map_name:
        world = client.load_world(map_name)
    result_file = out / "result.json"
    result_file.unlink(missing_ok=True)
    (out / make_video.VIDEO_NAME).unlink(missing_ok=True)
    (out / sensor_recorder.EVALUATION_END_FILE).unlink(missing_ok=True)  # lần chạy lại không được cắt CSV theo mốc của lần trước
    lifecycle = {"destroyed_before": release_world(client, args.tm_port), "destroyed_after": None, "stopped": False, "core": core,
                 "timing_s": timing}
    mark("world_ready")
    if lifecycle["destroyed_before"]:
        print(f"Dọn lại sau lần chạy bị ngắt: xoá {lifecycle['destroyed_before']} actor cũ.", file=sys.stderr)
    runtime = out / "scenario.runtime.xosc"
    suffix, step_s = info["suffix"], info["step_s"]
    prepare_runtime(args.xosc, runtime, out, carla_simulator(state["version"]) + suffix,
                    video_tail_s=args.video_tail if args.camera else 0.0)
    env = environment(args.sr_root)
    recorder = sensor_recorder.SensorRecorder(args.host, args.port, out / "sensors", camera=args.camera, step_s=step_s)
    if args.camera:  # make_video.py đọc nhịp này khi backend ghép video sau (--defer-video)
        lifecycle["camera"] = {"interval_s": recorder.camera_interval_s, "frame_step_s": step_s}
    follower = proc = None
    succeeded = False
    recorder.start()
    mark("recorder_started")
    command = [sys.executable, str(args.sr_root / "scenario_runner.py"), "--openscenario", str(runtime),
               "--host", args.host, "--port", str(args.port), "--timeout", "120", "--sync", "--frameRate", str(round(1 / step_s)),
               "--trafficManagerPort", str(args.tm_port), "--json", "--outputDir", str(out)]
    try:
        # Retry/restart may reuse this directory. Previous criteria cannot prove that this attempt finished.
        previous_json = {path: path.stat() for path in out.glob("*.json")}
        with (out / "follow_hero.log").open("w", encoding="utf-8") as camera_log, (out / "scenario_runner.log").open("w", encoding="utf-8") as log:
            if args.follow:
                follow = [sys.executable, str(WORKER / "follow_hero.py"), "--host", args.host, "--port", str(args.port), "--view", "chase"]
                if args.hud:
                    follow.append("--hud")
                follower = subprocess.Popen(follow, env=env, stdout=camera_log, stderr=subprocess.STDOUT)
            else:  # server chạy không cửa sổ (-RenderOffScreen): không ai xem spectator, bớt một client và một tiến trình
                camera_log.write("Không bám ego (--no-follow).\n")
            proc = subprocess.Popen(command, cwd=args.sr_root, env=env, stdout=log, stderr=subprocess.STDOUT)
            mark("scenario_runner_started")
            code = wait_for_exit(proc, args.timeout, out / STOP_FLAG)
            mark("scenario_runner_exited")
        criteria = []
        for path in out.glob("*.json"):
            if path in previous_json and path.stat() == previous_json[path]:
                continue
            doc = json.loads(path.read_text(encoding="utf-8"))
            if isinstance(doc, dict) and "criteria" in doc:
                criteria.append(doc)
        if code != 0 or not criteria or not result_file.is_file():
            result_file.unlink(missing_ok=True)
            raise RuntimeError(f"ScenarioRunner kết thúc mã {code} hoặc thiếu kết quả; xem {out / 'scenario_runner.log'}")
        succeeded = True
    except RunStoppedError:
        lifecycle["stopped"] = True
        raise
    finally:
        for child in (proc, follower):
            if child is not None and child.poll() is None:
                child.terminate()
                try:
                    child.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    child.kill()
                    child.wait(timeout=5)
        recorder.stop()
        try:
            lifecycle["destroyed_after"] = release_world(client, args.tm_port)
        except RuntimeError:
            pass
        if not succeeded:
            result_file.unlink(missing_ok=True)  # timeout/error/cancel must not leave a partial result to submit
        mark("cleaned_up")
        (out / "lifecycle.json").write_text(json.dumps(lifecycle), encoding="utf-8")
    # Chỉ khi run thành công (lỗi/dừng đã thoát ở trên); ghép video không bao giờ làm hỏng run. --defer-video: backend ghép sau khi trả khóa
    # CARLA (make_video.py đọc lifecycle["camera"]), để lượt kế tiếp không phải chờ ffmpeg.
    if args.camera and not args.defer_video:
        make_video.build_run_video(out, recorder.camera_interval_s, keep_frames=args.keep_frames, frame_step_s=step_s)
        mark("video_done")
        (out / "lifecycle.json").write_text(json.dumps(lifecycle), encoding="utf-8")
    print(f"Đã chạy .xosc bằng ScenarioRunner: {result_file}")
    return 0


def main(argv: list[str] | None = None) -> int:
    _console_safe()
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("xosc", type=Path, nargs="?")
    parser.add_argument("--out", type=Path)
    parser.add_argument("--host", default=os.environ.get("CARLA_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("CARLA_PORT", "2000")))
    parser.add_argument("--tm-port", type=int, default=int(os.environ.get("CARLA_TM_PORT", str(TM_PORT))),
                        help="cổng Traffic Manager của ScenarioRunner; mỗi server CARLA chạy song song cần một cổng riêng (mặc định 8005)")
    parser.add_argument("--sr-root", type=Path, default=Path(os.environ.get("SR_ROOT", str(Path.home() / "scenario_runner"))))
    parser.add_argument("--timeout", type=float, default=240.0)
    parser.add_argument("--camera", action="store_true")
    parser.add_argument("--keep-frames", action="store_true", help="Giữ ảnh PNG camera sau khi ghép video.mp4 (mặc định xoá để đỡ ~70 MB mỗi run)")
    parser.add_argument("--defer-video", action="store_true",
                        help="không ghép video.mp4; ghi nhịp camera vào lifecycle.json để backend ghép sau khi trả khóa CARLA (make_video.py)")
    parser.add_argument("--video-tail", type=float, default=VIDEO_TAIL_S,
                        help="giây quay thêm sau va chạm cho video (chỉ khi --camera; 0 = dừng sau khung chốt + 3 như lượt không camera)")
    parser.add_argument("--follow", action=argparse.BooleanOptionalAction, default=True,
                        help="bật follow_hero (camera spectator bám xe trong cửa sổ CARLA); --no-follow khi server chạy -RenderOffScreen")
    parser.add_argument("--hud", action=argparse.BooleanOptionalAction, default=True,
                        help="follow_hero vẽ tốc độ/bàn đạp cạnh xe trong cửa sổ CARLA (mặc định bật; --no-hud để tắt)")
    parser.add_argument("--fast", action="store_true", help="tương thích hợp đồng worker; ScenarioRunner dùng sync tick")
    parser.add_argument("--status", action="store_true")
    args = parser.parse_args(argv)
    install_stop_handlers()
    if args.status:
        print(json.dumps(probe(args.host, args.port, args.sr_root), ensure_ascii=False))
        return 0
    if args.xosc is None:
        parser.error("cần file .xosc hoặc --status")
    if args.xosc.suffix.lower() == ".json":
        print(LEGACY_JSON_MESSAGE, file=sys.stderr)
        return EXIT_BAD_INPUT
    try:
        return run(args)
    except RunStoppedError as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_STOPPED
    except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_SIMULATOR_ERROR


if __name__ == "__main__":
    raise SystemExit(main())
