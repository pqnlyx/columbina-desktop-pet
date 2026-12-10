#!/usr/bin/env python3
"""
Convert PC VP9 Alpha WebM assets into Android Animated WebP + AppWidget static portraits.

Usage:
    python scripts/convert_assets_android.py --src assets/videos --out android/app/src/main
"""

from __future__ import annotations

import argparse
import json
import math
import subprocess
import sys
from pathlib import Path

import numpy as np
import cv2
from PIL import Image, ImageDraw, ImageFilter

# Clips that play once (transition / exit / enter), matching PC pet.py TRANSITION_CLIPS
SINGLE_PLAY_CLIPS = {
    "sleep_enter",
    "sleep_wake",
    "spirit_enter",
    "spirit_play",
    "spirit_exit",
    "run_left_enter",
    "run_left_loop",
    "run_left_exit",
    "run_right_enter",
    "run_right_loop",
    "run_right_exit",
}

ALPHA_THRESHOLD = 8
CROP_PADDING_PX = 4
WIDGET_MAX_BYTES = 80 * 1024


def probe_video(video_path: Path) -> tuple[int, int]:
    """Return (width, height) of a WebM video."""
    cmd = [
        "ffprobe",
        "-v", "error",
        "-c:v", "libvpx-vp9",
        "-select_streams", "v:0",
        "-show_entries", "stream=width,height",
        "-of", "json",
        str(video_path),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, check=True)
    data = json.loads(res.stdout)
    stream = data["streams"][0]
    return int(stream["width"]), int(stream["height"])


def decode_rgba_frames(video_path: Path, width: int, height: int) -> np.ndarray:
    """Decode all RGBA frames of a VP9-alpha WebM into a numpy array (N, H, W, 4)."""
    cmd = [
        "ffmpeg",
        "-v", "error",
        "-c:v", "libvpx-vp9",
        "-i", str(video_path),
        "-f", "rawvideo",
        "-pix_fmt", "rgba",
        "-",
    ]
    res = subprocess.run(cmd, capture_output=True, check=True)
    frame_bytes = width * height * 4
    total_bytes = len(res.stdout)
    n_frames = total_bytes // frame_bytes
    if n_frames == 0:
        raise RuntimeError(f"No frames decoded from {video_path}")
    arr = np.frombuffer(res.stdout[: n_frames * frame_bytes], dtype=np.uint8)
    return arr.reshape((n_frames, height, width, 4))


def scan_unified_bbox(video_paths: list[Path], sample_step: int = 2) -> tuple[int, int, int, int, int, int]:
    """Compute a unified non-transparent bounding box (x, y, w, h) across all clips."""
    gx0, gy0, gx1, gy1 = 10**9, 10**9, 0, 0
    src_w, src_h = 0, 0

    for path in video_paths:
        w, h = probe_video(path)
        src_w, src_h = w, h
        frames = decode_rgba_frames(path, w, h)
        sampled = frames[::sample_step]
        alpha_max = sampled[:, :, :, 3].max(axis=0)
        ys, xs = np.where(alpha_max > ALPHA_THRESHOLD)
        if len(xs) > 0:
            vx0, vy0 = int(xs.min()), int(ys.min())
            vx1, vy1 = int(xs.max()), int(ys.max())
            gx0 = min(gx0, vx0)
            gy0 = min(gy0, vy0)
            gx1 = max(gx1, vx1)
            gy1 = max(gy1, vy1)
            print(f"  [scan] {path.stem:18s}: {frames.shape[0]:3d} frames, bbox=({vx0},{vy0})..({vx1},{vy1})")

    x0 = max(0, gx0 - CROP_PADDING_PX)
    y0 = max(0, gy0 - CROP_PADDING_PX)
    x1 = min(src_w - 1, gx1 + CROP_PADDING_PX)
    y1 = min(src_h - 1, gy1 + CROP_PADDING_PX)

    crop_w = (x1 - x0 + 1) & ~1
    crop_h = (y1 - y0 + 1) & ~1
    return x0, y0, crop_w, crop_h, src_w, src_h


def convert_to_animated_webp(
    src_path: Path,
    dst_path: Path,
    crop_box: tuple[int, int, int, int],
    target_w: int,
    target_h: int,
    fps: int,
    quality: int,
    loop: bool,
) -> int:
    """Transcode a VP9-alpha WebM to Animated WebP and return output frame count."""
    cx, cy, cw, ch = crop_box
    loop_arg = "0" if loop else "1"
    vf = (
        f"crop={cw}:{ch}:{cx}:{cy},"
        f"fps={fps},"
        f"scale={target_w}:{target_h}:flags=lanczos,"
        f"format=bgra"
    )
    cmd = [
        "ffmpeg",
        "-y",
        "-v", "error",
        "-c:v", "libvpx-vp9",
        "-i", str(src_path),
        "-vf", vf,
        "-c:v", "libwebp_anim",
        "-lossless", "0",
        "-quality", str(quality),
        "-preset", "picture",
        "-loop", loop_arg,
        "-an",
        str(dst_path),
    ]
    subprocess.run(cmd, check=True)

    # Probe resulting WebP frame count via Pillow
    with Image.open(dst_path) as im:
        n_frames = getattr(im, "n_frames", 1)
    return int(n_frames)


def compute_webp_duration_ms(webp_path: Path, fallback_fps: int = 20) -> int:
    """Sum exact per-frame durations (in ms) from an Animated WebP via Pillow."""
    default_frame_ms = max(1, int(round(1000.0 / max(1, fallback_fps))))
    with Image.open(webp_path) as im:
        n_frames = getattr(im, "n_frames", 1)
        total_ms = 0
        for i in range(n_frames):
            im.seek(i)
            d = im.info.get("duration")
            total_ms += int(d) if isinstance(d, (int, float)) and d > 0 else default_frame_ms
        return max(total_ms, default_frame_ms)


def compute_webp_visible_insets(webp_path: Path, alpha_thresh: int = 20, sample_step: int = 2) -> dict[str, float]:
    """Compute normalized visible foreground insets (left, top, right, bottom) of an Animated WebP."""
    with Image.open(webp_path) as im:
        w, h = im.size
        n_frames = getattr(im, "n_frames", 1)
        gx0, gy0, gx1, gy1 = w, h, -1, -1
        for i in range(0, n_frames, sample_step):
            im.seek(i)
            arr = np.array(im.convert("RGBA"))
            ys, xs = np.where(arr[:, :, 3] > alpha_thresh)
            if len(xs) > 0:
                gx0 = min(gx0, int(xs.min()))
                gy0 = min(gy0, int(ys.min()))
                gx1 = max(gx1, int(xs.max()))
                gy1 = max(gy1, int(ys.max()))
        if gx1 < gx0 or gy1 < gy0:
            return {"left": 0.0, "top": 0.0, "right": 0.0, "bottom": 0.0}
        return {
            "left": round(gx0 / w, 4),
            "top": round(gy0 / h, 4),
            "right": round((w - 1 - gx1) / w, 4),
            "bottom": round((h - 1 - gy1) / h, 4),
        }


def save_widget_webp(img: Image.Image, dst_path: Path, max_bytes: int = WIDGET_MAX_BYTES) -> int:
    """Save a static RGBA image as WebP under max_bytes."""
    for q in (88, 80, 72, 64, 55):
        img.save(dst_path, format="WEBP", quality=q, method=6)
        size = dst_path.stat().st_size
        if size <= max_bytes:
            return size
    # If still over limit, downscale slightly and retry
    w, h = img.size
    resized = img.resize((int(w * 0.85), int(h * 0.85)), Image.Resampling.LANCZOS)
    resized.save(dst_path, format="WEBP", quality=60, method=6)
    return dst_path.stat().st_size


def extract_keyframe(
    src_path: Path,
    crop_box: tuple[int, int, int, int],
    target_size: tuple[int, int],
    frame_ratio: float,
) -> Image.Image:
    """Extract a single RGBA keyframe from a WebM clip, cropped and resized."""
    w, h = probe_video(src_path)
    frames = decode_rgba_frames(src_path, w, h)
    idx = min(len(frames) - 1, max(0, int(round((len(frames) - 1) * frame_ratio))))
    cx, cy, cw, ch = crop_box
    cropped = frames[idx, cy : cy + ch, cx : cx + cw, :]
    img = Image.fromarray(cropped, mode="RGBA")
    return img.resize(target_size, Image.Resampling.LANCZOS)


def key_empty_moon_widget(src_image: Path, target_size: tuple[int, int]) -> Image.Image:
    """Key green screen + despill from widget_moon_empty_green.jpeg and fit proportionally."""
    if not src_image.is_file():
        raise FileNotFoundError(f"Empty moon green-screen source not found: {src_image}")

    with Image.open(src_image) as probe_im:
        src_w, src_h = probe_im.size

    cmd = [
        "ffmpeg",
        "-v", "error",
        "-i", str(src_image),
        "-vf", "chromakey=0x00FF00:0.20:0.08,despill=type=green:mix=0.6:expand=0,format=rgba",
        "-f", "rawvideo",
        "-pix_fmt", "rgba",
        "-",
    ]
    res = subprocess.run(cmd, capture_output=True, check=True)
    expected = src_w * src_h * 4
    arr = np.frombuffer(res.stdout[:expected], dtype=np.uint8).reshape((src_h, src_w, 4))

    ys, xs = np.where(arr[:, :, 3] > ALPHA_THRESHOLD)
    if len(xs) > 0:
        pad = 16
        x0 = max(0, int(xs.min()) - pad)
        y0 = max(0, int(ys.min()) - pad)
        x1 = min(src_w, int(xs.max()) + 1 + pad)
        y1 = min(src_h, int(ys.max()) + 1 + pad)
        arr = arr[y0:y1, x0:x1, :]

    fg = Image.fromarray(arr, mode="RGBA")
    tw, th = target_size
    scale = min(tw / fg.width, th / fg.height)
    nw = max(1, int(round(fg.width * scale)))
    nh = max(1, int(round(fg.height * scale)))
    fg_resized = fg.resize((nw, nh), Image.Resampling.LANCZOS)

    canvas = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    canvas.paste(fg_resized, ((tw - nw) // 2, (th - nh) // 2), fg_resized)
    return canvas


def process_widget_frame(src_image: Path, target_width: int = 720) -> Image.Image:
    """Process Columbina widget frame: flood-fill white bg if opaque, trim margins, resize for HD widget."""
    if not src_image.is_file():
        raise FileNotFoundError(f"Widget frame source not found: {src_image}")

    with Image.open(src_image) as im:
        rgba = im.convert("RGBA")
    arr = np.array(rgba)
    h, w = arr.shape[:2]

    # If image is mostly opaque (no pre-keyed alpha), flood-fill pure-white background
    # from the 4 corners and center cutout without touching white feathers inside borders.
    if int(arr[:, :, 3].min()) > 200:
        rgb = arr[:, :, :3].copy()
        mask = np.zeros((h + 2, w + 2), dtype=np.uint8)
        seeds = [(0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1), (w // 2, h // 2)]
        for sx, sy in seeds:
            if int(rgb[sy, sx].min()) >= 240:
                cv2.floodFill(rgb, mask, (sx, sy), (0, 0, 0), loDiff=(14, 14, 14), upDiff=(15, 15, 15), flags=cv2.FLOODFILL_MASK_ONLY | (255 << 8))
        bg_mask = mask[1:-1, 1:-1] > 0
        alpha = np.where(bg_mask, 0, 255).astype(np.uint8)
        # Soft anti-aliased edge transition
        alpha = cv2.GaussianBlur(alpha, (3, 3), 0.7)
        arr[:, :, 3] = np.minimum(arr[:, :, 3], alpha)
    else:
        # Clean faint compression noise on pre-keyed RGBA
        arr[:, :, 3] = np.where(arr[:, :, 3] <= 4, 0, arr[:, :, 3])

    ys, xs = np.where(arr[:, :, 3] > 10)
    if len(xs) > 0:
        pad = 2
        x0 = max(0, int(xs.min()) - pad)
        y0 = max(0, int(ys.min()) - pad)
        x1 = min(w, int(xs.max()) + 1 + pad)
        y1 = min(h, int(ys.max()) + 1 + pad)
        arr = arr[y0:y1, x0:x1, :]

    fg = Image.fromarray(arr, mode="RGBA")
    target_h = max(1, int(round(fg.height * target_width / fg.width)))
    return fg.resize((target_width, target_h), Image.Resampling.LANCZOS)


def main() -> int:
    parser = argparse.ArgumentParser(description="Transcode PC WebM pet assets to Android Animated WebP & Widget portraits.")
    parser.add_argument("--src", type=Path, default=Path("assets/videos"), help="Source directory containing PC .webm files")
    parser.add_argument("--out", type=Path, default=Path("android/app/src/main"), help="Android main source set directory")
    parser.add_argument("--width", type=int, default=480, help="Target Animated WebP width in px (default: 480)")
    parser.add_argument("--fps", type=int, default=20, help="Target FPS (default: 20)")
    parser.add_argument("--quality", type=int, default=85, help="WebP quality 0-100 (default: 85)")
    parser.add_argument(
        "--moon-src",
        type=Path,
        default=Path("android/assets_src/widget_moon_empty_green.jpeg"),
        help="Green-screen source image for widget_moon_empty.webp",
    )
    parser.add_argument(
        "--frame-src",
        type=Path,
        default=Path("android/assets_src/widget_frame_raw.png"),
        help="Source image for widget_frame_columbina.webp",
    )
    args = parser.parse_args()

    src_dir: Path = args.src.resolve()
    out_dir: Path = args.out.resolve()
    pet_out_dir = out_dir / "assets" / "pet"
    widget_out_dir = out_dir / "res" / "drawable-nodpi"

    if not src_dir.is_dir():
        print(f"Error: source directory not found: {src_dir}", file=sys.stderr)
        return 1

    webm_files = sorted(src_dir.glob("*.webm"))
    if not webm_files:
        print(f"Error: no .webm files found in {src_dir}", file=sys.stderr)
        return 1

    pet_out_dir.mkdir(parents=True, exist_ok=True)
    widget_out_dir.mkdir(parents=True, exist_ok=True)

    print(f"[1/3] Scanning {len(webm_files)} WebM clips for unified alpha bounding box...")
    cx, cy, cw, ch, src_w, src_h = scan_unified_bbox(webm_files)
    target_w = args.width + (args.width % 2)
    target_h = int(round(ch * target_w / cw))
    target_h += target_h % 2
    print(f"  Source: {src_w}x{src_h} -> Unified crop: ({cx},{cy}) {cw}x{ch} -> Output: {target_w}x{target_h}")

    print(f"\n[2/3] Transcoding Animated WebP clips (fps={args.fps}, quality={args.quality})...")
    manifest_clips: dict[str, dict] = {}
    total_pet_bytes = 0

    for webm in webm_files:
        name = webm.stem
        loop = name not in SINGLE_PLAY_CLIPS
        dst_webp = pet_out_dir / f"{name}.webp"
        n_frames = convert_to_animated_webp(
            src_path=webm,
            dst_path=dst_webp,
            crop_box=(cx, cy, cw, ch),
            target_w=target_w,
            target_h=target_h,
            fps=args.fps,
            quality=args.quality,
            loop=loop,
        )
        size_bytes = dst_webp.stat().st_size
        total_pet_bytes += size_bytes
        duration_ms = compute_webp_duration_ms(dst_webp, args.fps)
        insets = compute_webp_visible_insets(dst_webp)
        manifest_clips[name] = {
            "file": f"pet/{name}.webp",
            "frames": n_frames,
            "fps": args.fps,
            "duration_ms": duration_ms,
            "width": target_w,
            "height": target_h,
            "loop": loop,
            "size_bytes": size_bytes,
            "visible_insets": insets,
        }
        print(
            f"  {name:18s} -> {dst_webp.name:22s} | {n_frames:3d}f | loop={str(loop):5s} | {size_bytes / 1024:7.1f} KB"
        )

    manifest = {
        "version": 1,
        "width": target_w,
        "height": target_h,
        "fps": args.fps,
        "crop_box": {"x": cx, "y": cy, "w": cw, "h": ch, "src_w": src_w, "src_h": src_h},
        "total_size_bytes": total_pet_bytes,
        "clips": manifest_clips,
    }
    manifest_path = pet_out_dir / "assets_manifest.json"
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"\n[3/3] Generating 6 static AppWidget portraits (< 80 KB each)...")
    widget_w = 320
    widget_h = int(round(target_h * widget_w / target_w))
    widget_specs = [
        ("widget_pet_idle", "idle_float.webm", 0.50),
        ("widget_pet_happy", "happy_tilt.webm", 0.45),
        ("widget_pet_spirit", "spirit_enter.webm", 0.80),
        ("widget_pet_shy", "bow_curtsy.webm", 0.50),
        ("widget_pet_sleep", "sleep_loop.webm", 0.50),
    ]
    total_widget_bytes = 0
    for out_name, clip_file, ratio in widget_specs:
        src_clip = src_dir / clip_file
        if not src_clip.exists():
            src_clip = webm_files[0]
        img = extract_keyframe(src_clip, (cx, cy, cw, ch), (widget_w, widget_h), ratio)
        dst_file = widget_out_dir / f"{out_name}.webp"
        size = save_widget_webp(img, dst_file)
        total_widget_bytes += size
        print(f"  {dst_file.name:24s} -> {size / 1024:6.1f} KB")

    moon_img = key_empty_moon_widget(args.moon_src.resolve(), (widget_w, widget_h))
    moon_dst = widget_out_dir / "widget_moon_empty.webp"
    moon_size = save_widget_webp(moon_img, moon_dst)
    total_widget_bytes += moon_size
    print(f"  {moon_dst.name:24s} -> {moon_size / 1024:6.1f} KB")

    if args.frame_src.resolve().is_file():
        frame_img = process_widget_frame(args.frame_src.resolve())
        frame_dst = widget_out_dir / "widget_frame_columbina.webp"
        frame_size = save_widget_webp(frame_img, frame_dst)
        total_widget_bytes += frame_size
        print(f"  {frame_dst.name:24s} -> {frame_size / 1024:6.1f} KB")

    grand_total_mb = (total_pet_bytes + total_widget_bytes) / (1024 * 1024)
    print("\n=== Transcoding Summary ===")
    print(f"  Animated WebP clips : {len(manifest_clips)} files, {total_pet_bytes / (1024 * 1024):.2f} MB")
    print(f"  Widget portraits    : 6 files, {total_widget_bytes / 1024:.1f} KB")
    print(f"  Total output size   : {grand_total_mb:.2f} MB")
    print(f"  Manifest written    : {manifest_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
