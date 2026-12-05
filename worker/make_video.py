"""Ghép ảnh camera RGB của một run CARLA thành ``video.mp4`` để xem lại trên web, có vẽ tốc độ xe lên hình.

Chỉ là bước trình bày sau khi run đã xong: không đi vào lõi AEB, không đổi ``result.json`` nên không đổi identity run. Video hỏng hay thiếu ffmpeg
không làm hỏng run — ``build_run_video`` chỉ in cảnh báo và trả ``None``; khi đó ảnh PNG được giữ lại để vẫn xem được từng khung.

ffmpeg lấy từ gói ``imageio-ffmpeg`` (đã kèm file thực thi, có libx264) hoặc ``ffmpeg`` trong PATH. Số liệu vẽ lên hình (tốc độ, phanh, thời gian) đọc từ
``sensors/frames.csv`` theo số frame CARLA, nên khớp đúng khung ảnh; cần Pillow, thiếu thì video không có chữ.

Từ 05/12/2026 backend ghép video **sau khi trả khóa CARLA** để lượt kế tiếp chạy ngay: ``run_xosc.py --defer-video`` bỏ bước này và ghi nhịp
camera vào ``lifecycle.json``, rồi backend gọi ``python make_video.py <thư mục run> --background``. Chạy ``run_xosc.py`` tay vẫn ghép video như cũ.
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import re
import shutil
import subprocess
import sys
from collections.abc import Callable
from pathlib import Path

VIDEO_NAME = "video.mp4"
TAIL_FRAMES_NAME = "frames_tail.csv"  # = sensor_recorder.TAIL_FRAMES_FILE (không import để make_video chạy độc lập)
LIFECYCLE_NAME = "lifecycle.json"  # run_xosc.py ghi khối "camera" (nhịp ảnh) vào đây khi để backend ghép video sau
BACKGROUND_THREADS = 2  # ffmpeg khi chạy nền: chừa CPU cho ScenarioRunner/lõi Java của lượt CARLA đang chạy song song
# Recorder ghi ``f"{frame:08d}.png"``: đệm 0 tới ít nhất 8 chữ số. Server CARLA chạy liên tục vài ngày thì số frame vượt 99 999 999 và tên có
# 9 chữ số trở lên; mẫu cũ chỉ nhận đúng 8 chữ số nên các run đó mất video. Khớp ``RunService.CAMERA_FRAME_NAME`` ở backend.
FRAME_NAME = re.compile(r"^[0-9]{8,19}\.png$")
FFMPEG_TIMEOUT_S = 120.0
VIDEO_CRF = 24  # libx264: càng nhỏ càng nét. Trước đây 17 (≈10-14 Mbps, 8-9 MB cho clip 5 s) làm xem trên mạng bị giật/lag.
VIDEO_MAXRATE = "2500k"  # trần bitrate: CRF một mình vẫn cho phép đỉnh rất cao ở cảnh nhiều chi tiết (ảnh nhiễu CARLA)
VIDEO_BUFSIZE = "5000k"  # = 2 × maxrate, đủ cho người xem có mạng ~3 Mbps phát liền không dừng
# Khung chính mỗi giây (gop = số ảnh/giây): tua và tải từng phần (HTTP Range) bắt đầu phát nhanh
OVERLAY_DIR = "video_frames"  # thư mục tạm chứa ảnh đã vẽ số liệu; xoá sau khi ghép


def find_ffmpeg() -> str | None:
    """Đường dẫn ffmpeg: ưu tiên bản kèm gói imageio-ffmpeg, sau đó PATH; không có thì ``None``."""
    try:
        import imageio_ffmpeg  # noqa: PLC0415 — thư viện tuỳ chọn

        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:  # noqa: BLE001 — thiếu gói hoặc không tìm được binary đều rơi về PATH
        return shutil.which("ffmpeg")


def frame_files(camera_dir: Path) -> list[Path]:
    """Ảnh ``camera/<frame, ít nhất 8 chữ số>.png`` theo thứ tự số frame (so chuỗi thì ``100000000.png`` đứng trước ``99999999.png``)."""
    if not camera_dir.is_dir():
        return []
    return sorted((p for p in camera_dir.iterdir() if FRAME_NAME.match(p.name)), key=lambda p: int(p.stem))


def load_telemetry(frames_csv: Path) -> dict[int, tuple[float, float, float]]:
    """``sensors/frames.csv`` → ``{frame: (sim_time_s, tốc độ km/h, phanh 0..1)}``. File thiếu hoặc hàng hỏng thì bỏ qua hàng đó."""
    if not frames_csv.is_file():
        return {}
    out: dict[int, tuple[float, float, float]] = {}
    with frames_csv.open(newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            try:
                time_s, speed_kmh, brake = float(row["sim_time_s"]), float(row["ego_speed_ms"]) * 3.6, float(row["brake"])
                if all(math.isfinite(value) for value in (time_s, speed_kmh, brake)):
                    out[int(row["frame"])] = (time_s, speed_kmh, min(1.0, max(0.0, brake)))
            except (KeyError, TypeError, ValueError):
                continue
    return out


def draw_overlay(image, speed_kmh: float, brake: float, t_s: float):  # noqa: ANN001, ANN201 — PIL.Image (nhập trễ)
    """Vẽ bảng số liệu ở góc trái dưới: tốc độ km/h cỡ lớn, thanh phanh, thời gian mô phỏng. Chữ không dấu để font mặc định nào cũng hiển thị được."""
    from PIL import Image, ImageDraw, ImageFont  # noqa: PLC0415 — Pillow tuỳ chọn

    width, height = image.size
    k = width / 1280.0  # bố cục thiết kế cho 1280×720
    panel_w, panel_h, margin = round(340 * k), round(158 * k), round(24 * k)
    left, top = margin, height - margin - panel_h
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    draw.rounded_rectangle((left, top, left + panel_w, top + panel_h), radius=round(14 * k), fill=(10, 14, 20, 165))
    big, mid, small = (ImageFont.load_default(size=max(10, round(s * k))) for s in (74, 28, 24))
    draw.text((left + 20 * k, top + 8 * k), f"{speed_kmh:.0f}", font=big, fill=(255, 255, 255, 255))
    draw.text((left + 20 * k + draw.textlength(f"{speed_kmh:.0f}", font=big) + 10 * k, top + 52 * k), "km/h", font=mid, fill=(200, 210, 225, 255))
    bar_l, bar_t, bar_w, bar_h = left + 20 * k, top + 100 * k, 190 * k, 16 * k
    draw.rounded_rectangle((bar_l, bar_t, bar_l + bar_w, bar_t + bar_h), radius=bar_h / 2, fill=(255, 255, 255, 60))
    if brake > 0.01:
        draw.rounded_rectangle((bar_l, bar_t, bar_l + bar_w * brake, bar_t + bar_h), radius=bar_h / 2, fill=(236, 64, 52, 255))
    draw.text((bar_l + bar_w + 14 * k, bar_t - 5 * k), "PHANH", font=small, fill=(255, 140, 130, 255) if brake > 0.01 else (170, 180, 195, 255))
    draw.text((left + 20 * k, top + 124 * k), f"t = {t_s:.1f} s", font=small, fill=(200, 210, 225, 255))
    return Image.alpha_composite(image.convert("RGBA"), layer).convert("RGB")


def draw_overlays(frames: list[Path], telemetry: dict[int, tuple[float, float, float]], out_dir: Path) -> bool:
    """Vẽ số liệu lên từng ảnh, ghi vào ``out_dir`` (cùng tên file). ``False`` khi không làm được (thiếu Pillow / không có số liệu): khi đó dùng ảnh gốc."""
    try:
        from PIL import Image  # noqa: PLC0415
    except ImportError:
        print("[video] Thiếu Pillow nên video không có số liệu tốc độ (pip install pillow).", file=sys.stderr)
        return False
    if not telemetry:
        return False
    out_dir.mkdir(parents=True, exist_ok=True)
    for path in frames:
        sample = telemetry.get(int(path.stem))
        if sample is None:
            # A camera callback may arrive without a matching sensor sample. Preserve the image;
            # displaying zero speed/brake/time would invent evidence of a stopped vehicle.
            shutil.copyfile(path, out_dir / path.name)
            continue
        t_s, speed_kmh, brake = sample
        with Image.open(path) as image:
            draw_overlay(image, speed_kmh, brake, t_s).save(out_dir / path.name, compress_level=1)
    return True


def concat_list(frames: list[Path], interval_s: float, *, frame_step_s: float | None = None) -> str:
    """Danh sách cho demuxer ``concat`` của ffmpeg. Số frame trong tên file không liên tục (recorder lưu mỗi N frame) nên không dùng mẫu ``%08d``.

    Mỗi ảnh giữ ``interval_s`` giây; ảnh cuối lặp lại một dòng vì ffmpeg bỏ qua ``duration`` của mục cuối.
    """
    def entry(path: Path) -> str:
        return "file '" + path.resolve().as_posix().replace("'", "'\\''") + "'"

    lines: list[str] = []
    for index, path in enumerate(frames):
        duration = interval_s
        if frame_step_s is not None and index + 1 < len(frames):
            duration = (int(frames[index + 1].stem) - int(path.stem)) * frame_step_s
        lines += [entry(path), f"duration {duration:.6f}"]
    lines.append(entry(frames[-1]))
    return "\n".join(lines) + "\n"


def make_video(camera_dir: Path, out_path: Path, interval_s: float, *, ffmpeg: str | None = None,
               runner: Callable[..., subprocess.CompletedProcess] = subprocess.run, frame_step_s: float | None = None,
               threads: int | None = None) -> Path | None:
    """Ghép ``camera_dir/*.png`` thành mp4 H.264. Trả đường dẫn video, hoặc ``None`` khi không có ảnh / không có ffmpeg.

    ffmpeg lỗi thì ném ``RuntimeError`` kèm đuôi stderr. File được ghi tạm rồi đổi tên, nên không bao giờ để lại mp4 dở dang.
    ``threads`` giới hạn số luồng mã hoá (``None`` = để ffmpeg tự chọn theo số nhân).
    """
    frames = frame_files(camera_dir)
    if not frames:
        return None
    exe = ffmpeg or find_ffmpeg()
    if exe is None:
        return None
    fps = max(1, round(1.0 / interval_s))
    listing = out_path.with_name(out_path.stem + ".concat.txt")
    partial = out_path.with_name(out_path.stem + ".partial.mp4")
    listing.write_text(concat_list(frames, interval_s, frame_step_s=frame_step_s), encoding="utf-8")
    command = [exe, "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", str(listing),
               "-vf", f"fps={fps},scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p",
               "-c:v", "libx264", "-preset", "medium", "-crf", str(VIDEO_CRF), "-maxrate", VIDEO_MAXRATE, "-bufsize", VIDEO_BUFSIZE,
               "-g", str(fps), "-an", "-movflags", "+faststart"]  # faststart: moov ở đầu file để phát được khi mới tải một phần
    if threads is not None:
        command += ["-threads", str(max(1, threads))]
    command.append(str(partial))
    try:
        done = runner(command, capture_output=True, text=True, timeout=FFMPEG_TIMEOUT_S, check=False)
        if done.returncode != 0 or not partial.is_file() or partial.stat().st_size == 0:
            raise RuntimeError(f"ffmpeg mã {done.returncode}: {(done.stderr or '').strip()[-400:]}")
        partial.replace(out_path)
    finally:
        listing.unlink(missing_ok=True)
        partial.unlink(missing_ok=True)
    return out_path


def build_run_video(run_dir: Path, interval_s: float, *, keep_frames: bool = False, frame_step_s: float | None = None,
                    threads: int | None = None) -> Path | None:
    """Tạo ``<run_dir>/video.mp4`` từ ``<run_dir>/sensors/camera`` (có vẽ số liệu từ ``sensors/frames.csv``).

    Không bao giờ làm hỏng run: lỗi chỉ thành cảnh báo trên stderr và ảnh PNG được giữ lại. Ghép xong thì xoá ``sensors/camera`` (video đã thay ảnh, mỗi run
    đỡ khoảng 70 MB) trừ khi ``keep_frames``.
    """
    out_path = run_dir / VIDEO_NAME
    camera_dir = run_dir / "sensors" / "camera"
    work = run_dir / "sensors" / OVERLAY_DIR
    try:
        out_path.unlink(missing_ok=True)  # không để video của lần chạy trước đứng cạnh kết quả mới
        source = camera_dir
        try:
            if work.exists():
                shutil.rmtree(work)  # an interrupted attempt must not contribute old frames
            telemetry = load_telemetry(run_dir / "sensors" / "frames.csv")
            # Đoạn đuôi sau va chạm (sensor_recorder.TAIL_FRAMES_FILE): ngoài CSV đo nhưng vẫn vẽ tốc độ lên hình.
            telemetry.update(load_telemetry(run_dir / "sensors" / TAIL_FRAMES_NAME))
            if draw_overlays(frame_files(camera_dir), telemetry, work):
                source = work
        except Exception as exc:  # noqa: BLE001 — chữ trên hình chỉ là phụ, không có thì dùng ảnh gốc
            print(f"[video] Không vẽ được số liệu lên hình, dùng ảnh gốc: {exc}", file=sys.stderr)
        video = make_video(source, out_path, interval_s, frame_step_s=frame_step_s, threads=threads)
    except Exception as exc:  # noqa: BLE001 — video chỉ là phần xem lại
        print(f"[video] Không tạo được {VIDEO_NAME}: {exc}", file=sys.stderr)
        return None
    finally:
        shutil.rmtree(work, ignore_errors=True)
    if video is None:
        print(f"[video] Bỏ qua {VIDEO_NAME}: chưa có ảnh camera hoặc chưa cài ffmpeg (pip install imageio-ffmpeg).", file=sys.stderr)
        return None
    if not keep_frames:
        shutil.rmtree(camera_dir, ignore_errors=True)
    return video


def camera_timing(run_dir: Path) -> tuple[float, float | None] | None:
    """Nhịp ảnh ``(interval_s, frame_step_s)`` mà ``run_xosc.py`` ghi vào ``lifecycle.json``; thiếu hoặc hỏng thì ``None``."""
    try:
        camera = json.loads((run_dir / LIFECYCLE_NAME).read_text(encoding="utf-8"))["camera"]
        interval = float(camera["interval_s"])
        step = camera.get("frame_step_s")
        step = None if step is None else float(step)
    except (OSError, ValueError, KeyError, TypeError):
        return None
    if not (math.isfinite(interval) and interval > 0) or (step is not None and not (math.isfinite(step) and step > 0)):
        return None
    return interval, step


def lower_priority() -> None:
    """Hạ ưu tiên tiến trình này; ffmpeg con thừa hưởng (Windows: lớp BELOW_NORMAL được kế thừa). Không làm được thì chạy bình thường."""
    try:
        if os.name == "nt":
            import ctypes  # noqa: PLC0415

            below_normal = 0x00004000
            kernel32 = ctypes.windll.kernel32
            kernel32.SetPriorityClass(kernel32.GetCurrentProcess(), below_normal)
        else:
            os.nice(5)
    except (OSError, AttributeError):
        pass


def main(argv: list[str] | None = None) -> int:
    """``make_video.py <thư mục run>``: mã 0 khi đã có ``video.mp4``, 1 khi không ghép được (đã in lý do), 2 khi sai tham số."""
    parser = argparse.ArgumentParser(description="Ghép ảnh camera của một run CARLA thành video.mp4")
    parser.add_argument("run_dir", type=Path)
    parser.add_argument("--interval", type=float, help="giây giữa hai ảnh; mặc định đọc lifecycle.json của run")
    parser.add_argument("--frame-step", type=float, help="bước mô phỏng (giây); mặc định đọc lifecycle.json của run")
    parser.add_argument("--keep-frames", action="store_true", help="giữ ảnh PNG sau khi ghép")
    parser.add_argument("--background", action="store_true",
                        help="hạ ưu tiên và giới hạn luồng ffmpeg (backend ghép trong lúc lượt CARLA kế tiếp đang chạy)")
    args = parser.parse_args(argv)
    timing = camera_timing(args.run_dir)  # giá trị nào không truyền trên dòng lệnh thì lấy từ lifecycle.json
    interval = args.interval if args.interval is not None else timing[0] if timing else None
    step = args.frame_step if args.frame_step is not None else timing[1] if timing else None
    if interval is None:
        print(f"[video] {args.run_dir / LIFECYCLE_NAME} không có nhịp camera; truyền --interval.", file=sys.stderr)
        return 1
    if args.background:
        lower_priority()
    video = build_run_video(args.run_dir, interval, keep_frames=args.keep_frames, frame_step_s=step,
                            threads=BACKGROUND_THREADS if args.background else None)
    return 0 if video is not None else 1


if __name__ == "__main__":
    raise SystemExit(main())
