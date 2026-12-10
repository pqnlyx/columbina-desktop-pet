#!/usr/bin/env python3
"""Generate Columbina-themed BMP wizard images for Inno Setup."""

from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
INSTALLER_DIR = ROOT / "installer"


def make_wizard_large(out_path: Path) -> None:
    """Create 164x314 24-bit BMP with lilac-mist gradient, sparkles, and Columbina portrait."""
    w, h = 164, 314
    bg = Image.new("RGBA", (w, h), (244, 240, 252, 255))
    px = bg.load()
    for y in range(h):
        t = y / max(1, h - 1)
        r = int(round(244 * (1 - t) + 236 * t))
        g = int(round(240 * (1 - t) + 228 * t))
        b = int(round(252 * (1 - t) + 248 * t))
        for x in range(w):
            px[x, y] = (r, g, b, 255)

    # Subtle moonlight sparkles
    draw = ImageDraw.Draw(bg)
    for sx, sy, sr in [(26, 36, 4), (138, 52, 3), (34, 260, 3), (134, 278, 5)]:
        draw.line((sx - sr, sy, sx + sr, sy), fill=(255, 255, 255, 210), width=1)
        draw.line((sx, sy - sr, sx, sy + sr), fill=(255, 255, 255, 210), width=1)

    # Load portrait (prefer processed idle frame or widget idle)
    portrait_candidates = [
        ROOT / "assets" / "processed" / "idle" / "idle_0.png",
        ROOT / "android" / "app" / "src" / "main" / "res" / "drawable-nodpi" / "widget_pet_idle.webp",
        ROOT / "assets" / "icon.png",
    ]
    portrait_path = next((p for p in portrait_candidates if p.is_file()), None)
    if portrait_path is not None:
        with Image.open(portrait_path) as im:
            fg = im.convert("RGBA")
        # Crop non-transparent bbox
        bbox = fg.getbbox()
        if bbox:
            fg = fg.crop(bbox)
        target_w = 148
        target_h = int(round(fg.height * target_w / fg.width))
        if target_h > 240:
            target_h = 240
            target_w = int(round(fg.width * target_h / fg.height))
        fg = fg.resize((target_w, target_h), Image.Resampling.LANCZOS)
        bg.paste(fg, ((w - target_w) // 2, (h - target_h) // 2), fg)

    bg.convert("RGB").save(out_path, format="BMP")


def make_wizard_small(out_path: Path) -> None:
    """Create 55x58 24-bit BMP with pearl white background and Columbina icon."""
    w, h = 55, 58
    bg = Image.new("RGBA", (w, h), (250, 248, 255, 255))
    icon_path = ROOT / "assets" / "icon.png"
    if icon_path.is_file():
        with Image.open(icon_path) as im:
            fg = im.convert("RGBA")
        fg = fg.resize((46, 46), Image.Resampling.LANCZOS)
        bg.paste(fg, ((w - 46) // 2, (h - 46) // 2), fg)
    bg.convert("RGB").save(out_path, format="BMP")


def main() -> int:
    INSTALLER_DIR.mkdir(parents=True, exist_ok=True)
    large_path = INSTALLER_DIR / "wizard_large.bmp"
    small_path = INSTALLER_DIR / "wizard_small.bmp"
    make_wizard_large(large_path)
    make_wizard_small(small_path)
    print(f"Generated {large_path.name} ({large_path.stat().st_size} bytes)")
    print(f"Generated {small_path.name} ({small_path.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
