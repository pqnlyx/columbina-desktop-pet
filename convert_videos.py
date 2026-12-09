"""Batch green-screen keying, unified bounding-box cropping, and VP9 Alpha WebM export."""

from __future__ import annotations

import argparse
import subprocess
from pathlib import Path

import av
import cv2
import numpy as np
from PIL import Image, ImageDraw

BASE_DIR = Path(__file__).resolve().parent
RAW_DIR = BASE_DIR / "assets" / "raw_videos"
OUT_DIR = BASE_DIR / "assets" / "videos"
PREVIEW_PATH = OUT_DIR / "_preview_check_v3.png"

# Keying & crop tuning
GREEN_EXCESS_THRESH = 60
CROP_PADDING_PX = 16
TARGET_HEIGHT = 600
CHROMEKEY_COLOR = "0x10F010"
CHROMAKEY_SIMILARITY = 0.18
CHROMAKEY_BLEND = 0.08

# Clips that keep all frames (sleep transitions + *_exit return-to-front clips)
FULL_FRAME_CLIPS = {"sleep_enter", "sleep_wake", "spirit_exit", "run_left_exit", "run_right_exit"}


def get_frame_count(video_path: Path) -> int:
    cap = cv2.VideoCapture(str(video_path))
    n = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    cap.release()
    return n


def scan_global_bbox(video_paths: list[Path], sample_step: int = 3) -> tuple[int, int, int, int]:
    """Scan all raw videos to find a shared foreground bounding box (x, y, w, h)."""
    gx0, gy0, gx1, gy1 = 10**9, 10**9, 0, 0
    src_w, src_h = 0, 0

    for path in video_paths:
        cap = cv2.VideoCapture(str(path))
        if not cap.isOpened():
            raise RuntimeError(f"Cannot open video: {path}")
        src_w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        src_h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        total = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))

        vx0, vy0, vx1, vy1 = src_w, src_h, 0, 0
        for idx in range(0, total, sample_step):
            cap.set(cv2.CAP_PROP_POS_FRAMES, idx)
            ok, bgr = cap.read()
            if not ok:
                break
            b = bgr[:, :, 0].astype(np.int16)
            g = bgr[:, :, 1].astype(np.int16)
            r = bgr[:, :, 2].astype(np.int16)
            fg = (g - np.maximum(r, b)) < GREEN_EXCESS_THRESH
            ys, xs = np.where(fg)
            if len(xs) > 0:
                vx0 = min(vx0, int(xs.min()))
                vy0 = min(vy0, int(ys.min()))
                vx1 = max(vx1, int(xs.max()))
                vy1 = max(vy1, int(ys.max()))
        cap.release()
        print(f"  [scan] {path.name}: ({vx0}, {vy0})..({vx1}, {vy1}) -> {vx1 - vx0 + 1}x{vy1 - vy0 + 1}")
        gx0, gy0 = min(gx0, vx0), min(gy0, vy0)
        gx1, gy1 = max(gx1, vx1), max(gy1, vy1)

    x0 = max(0, gx0 - CROP_PADDING_PX)
    y0 = max(0, gy0 - CROP_PADDING_PX)
    x1 = min(src_w - 1, gx1 + CROP_PADDING_PX)
    y1 = min(src_h - 1, gy1 + CROP_PADDING_PX)

    # Round to even dimensions for VP9 yuva420p compatibility
    crop_w = (x1 - x0 + 1) & ~1
    crop_h = (y1 - y0 + 1) & ~1
    return x0, y0, crop_w, crop_h


def convert_video(src: Path, dst: Path, crop_box: tuple[int, int, int, int], drop_last_frame: bool) -> None:
    """Key green screen, despill, crop, scale, and encode as silent VP9 Alpha WebM."""
    cx, cy, cw, ch = crop_box
    scaled_w = round(cw * TARGET_HEIGHT / ch)
    scaled_w += scaled_w % 2  # Ensure even width

    filters: list[str] = []
    if drop_last_frame:
        total = get_frame_count(src)
        if total > 2:
            filters.append(f"trim=end_frame={total - 1},setpts=PTS-STARTPTS")

    filters.extend([
        f"crop={cw}:{ch}:{cx}:{cy}",
        f"chromakey={CHROMEKEY_COLOR}:{CHROMAKEY_SIMILARITY}:{CHROMAKEY_BLEND}",
        "despill=type=green:mix=0.5:expand=0",
        f"scale={scaled_w}:{TARGET_HEIGHT}:flags=lanczos",
        "format=yuva420p",
    ])

    cmd = [
        "ffmpeg",
        "-y",
        "-i",
        str(src),
        "-vf",
        ",".join(filters),
        "-c:v",
        "libvpx-vp9",
        "-pix_fmt",
        "yuva420p",
        "-crf",
        "24",
        "-b:v",
        "0",
        "-auto-alt-ref",
        "0",
        "-deadline",
        "good",
        "-cpu-used",
        "2",
        "-an",
        str(dst),
        "-loglevel",
        "error",
    ]
    subprocess.run(cmd, check=True)


def reverse_webm(src_webm: Path, dst_webm: Path) -> None:
    """Generate a reversed VP9 Alpha WebM (e.g., sleep_wake from sleep_enter)."""
    cmd = [
        "ffmpeg",
        "-y",
        "-c:v",
        "libvpx-vp9",
        "-i",
        str(src_webm),
        "-vf",
        "reverse,format=yuva420p",
        "-c:v",
        "libvpx-vp9",
        "-pix_fmt",
        "yuva420p",
        "-crf",
        "24",
        "-b:v",
        "0",
        "-auto-alt-ref",
        "0",
        "-deadline",
        "good",
        "-cpu-used",
        "2",
        "-an",
        str(dst_webm),
        "-loglevel",
        "error",
    ]
    subprocess.run(cmd, check=True)


def decode_webm_rgba_frames(webm_path: Path) -> list[Image.Image]:
    """Decode all frames of a WebM explicitly using libvpx-vp9 to preserve alpha."""
    container = av.open(str(webm_path))
    stream = container.streams.video[0]
    codec = av.Codec("libvpx-vp9", "r")
    ctx = av.CodecContext.create(codec)
    ctx.open()
    frames: list[Image.Image] = []
    for pkt in container.demux(stream):
        if pkt.dts is None:
            continue
        for f in ctx.decode(pkt):
            frames.append(Image.fromarray(f.to_ndarray(format="rgba"), mode="RGBA"))
    for f in ctx.decode(None):
        frames.append(Image.fromarray(f.to_ndarray(format="rgba"), mode="RGBA"))
    container.close()
    return frames


def verify_all_alpha(out_dir: Path) -> None:
    """Verify every WebM in out_dir has valid transparent corners under libvpx-vp9."""
    for webm in sorted(out_dir.glob("*.webm")):
        container = av.open(str(webm))
        stream = container.streams.video[0]
        ctx = av.CodecContext.create(av.Codec("libvpx-vp9", "r"))
        ctx.open()
        checked = False
        for pkt in container.demux(stream):
            if pkt.dts is None:
                continue
            for f in ctx.decode(pkt):
                arr = f.to_ndarray(format="rgba")
                corners = (int(arr[0, 0, 3]), int(arr[0, -1, 3]), int(arr[-1, 0, 3]), int(arr[-1, -1, 3]))
                assert all(a <= 16 for a in corners), f"Alpha check failed on {webm.name}: corners={corners}"
                print(f"  [alpha OK] {webm.name}: {arr.shape[1]}x{arr.shape[0]}, corners={corners}")
                checked = True
                break
            if checked:
                break
        container.close()
        assert checked, f"No frames decoded from {webm.name}"


def generate_preview_v3(out_dir: Path, preview_path: Path) -> None:
    """Sample 3 frames each from spirit & run clips onto a dark checkerboard."""
    targets = [
        "spirit_enter.webm",
        "spirit_exit.webm",
        "run_left_enter.webm",
        "run_left_exit.webm",
        "run_right_enter.webm",
        "run_right_exit.webm",
    ]
    sampled_rows: list[list[Image.Image]] = []

    for name in targets:
        webm_path = out_dir / name
        if not webm_path.exists():
            continue
        frames = decode_webm_rgba_frames(webm_path)
        n = len(frames)
        indices = [0, n // 2, n - 1]
        sampled_rows.append([frames[i] for i in indices])

    fw, fh = sampled_rows[0][0].size
    sheet = Image.new("RGBA", (fw * 3, fh * len(sampled_rows)), (40, 44, 52, 255))
    draw = ImageDraw.Draw(sheet)

    for r, row in enumerate(sampled_rows):
        for c, fg in enumerate(row):
            x0, y0 = c * fw, r * fh
            for y in range(y0, y0 + fh, 24):
                for x in range(x0, x0 + fw, 24):
                    if ((x // 24) + (y // 24)) % 2 == 0:
                        draw.rectangle([x, y, min(x + 23, x0 + fw - 1), min(y + 23, y0 + fh - 1)], fill=(56, 60, 70, 255))
            sheet.paste(fg, (x0, y0), fg)

    sheet.save(preview_path, format="PNG")
    print(f"Saved preview sheet: {preview_path} ({sheet.width}x{sheet.height})")


def main() -> None:
    parser = argparse.ArgumentParser(description="Convert green-screen MP4s to VP9 Alpha WebMs.")
    parser.add_argument("--only", nargs="+", help="Only process specific video stems")
    args = parser.parse_args()

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    raw_videos = sorted(RAW_DIR.glob("*.mp4"))
    if not raw_videos:
        raise RuntimeError(f"No .mp4 files found in {RAW_DIR}")

    print(f"Scanning all {len(raw_videos)} raw videos for unified bounding box...")
    crop_box = scan_global_bbox(raw_videos)
    print(f"New global unified crop box: x={crop_box[0]}, y={crop_box[1]}, w={crop_box[2]}, h={crop_box[3]}")

    targets = [p for p in raw_videos if p.stem in set(args.only)] if args.only else raw_videos

    for src in targets:
        dst = OUT_DIR / f"{src.stem}.webm"
        drop_last = src.stem not in FULL_FRAME_CLIPS
        mode_tag = "drop-last-frame" if drop_last else "full-frames"
        print(f"Converting {src.name} ({mode_tag}) -> {dst.name} ...")
        convert_video(src, dst, crop_box, drop_last_frame=drop_last)
        size_kb = dst.stat().st_size / 1024
        print(f"  Done: {dst.name} ({size_kb:.1f} KB)")

    # Auto-generate sleep_wake.webm by reversing sleep_enter.webm if sleep_wake.mp4 was absent
    sleep_enter_webm = OUT_DIR / "sleep_enter.webm"
    sleep_wake_raw = RAW_DIR / "sleep_wake.mp4"
    sleep_wake_webm = OUT_DIR / "sleep_wake.webm"
    if not args.only and sleep_enter_webm.exists() and not sleep_wake_raw.exists():
        print("Generating sleep_wake.webm by reversing sleep_enter.webm ...")
        reverse_webm(sleep_enter_webm, sleep_wake_webm)
        print(f"  Done: {sleep_wake_webm.name} ({sleep_wake_webm.stat().st_size / 1024:.1f} KB)")

    print("Verifying alpha channels of all exported WebMs...")
    verify_all_alpha(OUT_DIR)
    generate_preview_v3(OUT_DIR, PREVIEW_PATH)


if __name__ == "__main__":
    main()
