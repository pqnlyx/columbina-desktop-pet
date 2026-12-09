"""Preprocess 1x4 sprite sheets in assets/ into aligned transparent PNG frames."""

from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

ASSETS_DIR = Path(__file__).resolve().parent / "assets"
OUTPUT_DIR = ASSETS_DIR / "processed"
ACTIONS = ("idle", "wave", "sing", "sleep")
NUM_FRAMES = 4

# Target canvas dimensions (480px height for crisp HiDPI downscaling, 256px width)
CANVAS_WIDTH = 256
CANVAS_HEIGHT = 480
PADDING_X = 12
PADDING_Y = 12


def has_meaningful_alpha(img: Image.Image) -> bool:
    """Return True if the image already has a transparent background via alpha channel."""
    if img.mode != "RGBA":
        return False
    alpha = np.asarray(img, dtype=np.uint8)[:, :, 3]
    transparent_ratio = np.mean(alpha < 16)
    return transparent_ratio > 0.05


def flood_fill_background(img: Image.Image, color_tol: int = 24, feather_radius: int = 1) -> Image.Image:
    """Remove solid/near-white background using edge-seeded flood fill only.

    Never deletes interior white regions (clothes, wings, ribbons).
    """
    rgba = img.convert("RGBA")
    arr = np.array(rgba, dtype=np.uint8)
    h, w = arr.shape[:2]
    rgb = arr[:, :, :3].astype(np.int16)

    # Estimate background color from the 4 corners
    corners = np.array([rgb[0, 0], rgb[0, w - 1], rgb[h - 1, 0], rgb[h - 1, w - 1]])
    bg_color = np.median(corners, axis=0)

    dist = np.max(np.abs(rgb - bg_color), axis=2)
    is_bg_candidate = dist <= color_tol

    visited = np.zeros((h, w), dtype=bool)
    queue: deque[tuple[int, int]] = deque()

    # Seed from all 4 borders
    for x in range(w):
        for y in (0, h - 1):
            if is_bg_candidate[y, x] and not visited[y, x]:
                visited[y, x] = True
                queue.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if is_bg_candidate[y, x] and not visited[y, x]:
                visited[y, x] = True
                queue.append((y, x))

    while queue:
        cy, cx = queue.popleft()
        for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            ny, nx = cy + dy, cx + dx
            if 0 <= ny < h and 0 <= nx < w and not visited[ny, nx] and is_bg_candidate[ny, nx]:
                visited[ny, nx] = True
                queue.append((ny, nx))

    alpha = arr[:, :, 3].copy()
    alpha[visited] = 0

    # Gentle edge softening on pixels adjacent to flood-filled background
    if feather_radius > 0:
        from scipy.ndimage import binary_dilation

        border_band = binary_dilation(visited, iterations=feather_radius) & (~visited)
        near_bg = np.clip((dist[border_band] - color_tol * 0.5) / max(color_tol, 1), 0.0, 1.0)
        alpha[border_band] = np.minimum(alpha[border_band], (near_bg * 255).astype(np.uint8))

    arr[:, :, 3] = alpha
    return Image.fromarray(arr, mode="RGBA")


def split_frames(sheet: Image.Image, num_frames: int = NUM_FRAMES) -> list[Image.Image]:
    """Split a 1xN horizontal sprite sheet into N frames."""
    w, h = sheet.size
    cell_w = w // num_frames
    frames = []
    for i in range(num_frames):
        left = i * cell_w
        right = (i + 1) * cell_w if i < num_frames - 1 else w
        frames.append(sheet.crop((left, 0, right, h)))
    return frames


def get_fg_bbox(frame: Image.Image, alpha_thresh: int = 10) -> tuple[int, int, int, int]:
    """Return (x_min, y_min, x_max, y_max) inclusive bounding box of foreground pixels."""
    alpha = np.asarray(frame, dtype=np.uint8)[:, :, 3]
    ys, xs = np.where(alpha > alpha_thresh)
    if len(xs) == 0:
        return (0, 0, frame.width - 1, frame.height - 1)
    return int(xs.min()), int(ys.min()), int(xs.max()), int(ys.max())


def clean_alpha_specks(frame: Image.Image, min_area: int = 16) -> Image.Image:
    """Remove tiny isolated foreground specks while keeping all character details intact."""
    from scipy.ndimage import label

    arr = np.array(frame, dtype=np.uint8)
    mask = arr[:, :, 3] > 8
    labeled, num_features = label(mask)
    if num_features > 1:
        counts = np.bincount(labeled.ravel())
        keep = counts >= min_area
        keep[0] = False
        valid_mask = keep[labeled]
        arr[:, :, 3] = np.where(valid_mask, arr[:, :, 3], 0)
    return Image.fromarray(arr, mode="RGBA")


def process_all() -> None:
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)

    raw_frames: dict[str, list[Image.Image]] = {}
    bboxes: dict[str, list[tuple[int, int, int, int]]] = {}

    for action in ACTIONS:
        src_path = ASSETS_DIR / f"{action}.png"
        img = Image.open(src_path)
        if has_meaningful_alpha(img):
            print(f"[{action}] Existing RGBA alpha channel detected; preserving interior pixels.")
            rgba = img.convert("RGBA")
        else:
            print(f"[{action}] No alpha channel; applying edge-seeded flood-fill background removal.")
            rgba = flood_fill_background(img)

        frames = [clean_alpha_specks(f) for f in split_frames(rgba)]
        raw_frames[action] = frames
        bboxes[action] = [get_fg_bbox(f) for f in frames]

    # Compute uniform scale factor across all actions so character proportions stay consistent
    max_fg_w = max(bx[2] - bx[0] + 1 for action in ACTIONS for bx in bboxes[action])
    floating_actions = ("idle", "wave", "sing")
    global_y_min = min(bx[1] for action in floating_actions for bx in bboxes[action])
    global_y_max = max(bx[3] for action in floating_actions for bx in bboxes[action])
    max_fg_h = global_y_max - global_y_min + 1

    avail_w = CANVAS_WIDTH - 2 * PADDING_X
    avail_h = CANVAS_HEIGHT - 2 * PADDING_Y
    scale = min(avail_w / max_fg_w, avail_h / max_fg_h)

    print(f"Global floating y-span: [{global_y_min}, {global_y_max}] (h={max_fg_h}), max_w={max_fg_w}")
    print(f"Uniform scale factor: {scale:.5f} -> canvas {CANVAS_WIDTH}x{CANVAS_HEIGHT}")

    bottom_baseline = CANVAS_HEIGHT - PADDING_Y

    for action in ACTIONS:
        action_dir = OUTPUT_DIR / action
        action_dir.mkdir(parents=True, exist_ok=True)

        for idx, (frame, bbox) in enumerate(zip(raw_frames[action], bboxes[action])):
            x0, y0, x1, y1 = bbox
            cropped = frame.crop((x0, y0, x1 + 1, y1 + 1))
            new_w = max(1, round(cropped.width * scale))
            new_h = max(1, round(cropped.height * scale))
            resized = cropped.resize((new_w, new_h), Image.Resampling.LANCZOS)

            canvas = Image.new("RGBA", (CANVAS_WIDTH, CANVAS_HEIGHT), (0, 0, 0, 0))
            paste_x = (CANVAS_WIDTH - new_w) // 2

            if action == "sleep":
                # Sleep keeps bottom alignment so she rests steadily at the bottom
                paste_y = bottom_baseline - new_h
            else:
                # Preserve relative vertical float offset from the original sprite sheet
                rel_bottom = round((global_y_max - y1) * scale)
                paste_y = bottom_baseline - new_h - rel_bottom

            canvas.paste(resized, (paste_x, paste_y), resized)
            out_path = action_dir / f"{action}_{idx}.png"
            canvas.save(out_path, format="PNG")
            print(f"  Saved {out_path.relative_to(ASSETS_DIR.parent)} (fg={new_w}x{new_h} at ({paste_x}, {paste_y}))")


if __name__ == "__main__":
    process_all()
