#!/usr/bin/env python3
"""Generate all Android launcher mipmaps, adaptive foreground, and splash icon from the master 3D 'N' image."""

from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
MASTER = ROOT / "app" / "assets_src" / "neha_n_icon_master.jpg"
RES = ROOT / "app" / "src" / "main" / "res"

MIPMAPS = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def make_round(img: Image.Image) -> Image.Image:
    size = img.size[0]
    mask = Image.new("L", (size * 2, size * 2), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, size * 2 - 1, size * 2 - 1), fill=255)
    mask = mask.resize((size, size), Image.Resampling.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img.convert("RGBA"), (0, 0), mask)
    return out


def main() -> None:
    if not MASTER.exists():
        raise SystemExit(f"Missing master icon: {MASTER}")

    src = Image.open(MASTER).convert("RGBA")
    w, h = src.size
    side = min(w, h)
    src = src.crop(((w - side) // 2, (h - side) // 2, (w + side) // 2, (h + side) // 2))

    # Multi-density launcher icons (square + round)
    for folder, size in MIPMAPS.items():
        out_dir = RES / folder
        out_dir.mkdir(parents=True, exist_ok=True)
        # Slight zoom (1.12x) so the 3D 'N' looks bold & crisp at small launcher sizes
        crop_pad = int(side * 0.06)
        zoomed = src.crop((crop_pad, crop_pad, side - crop_pad, side - crop_pad))
        square = zoomed.resize((size, size), Image.Resampling.LANCZOS)
        square.save(out_dir / "ic_launcher.png", "PNG", optimize=True)
        make_round(square).save(out_dir / "ic_launcher_round.png", "PNG", optimize=True)
        print(f"Wrote {folder}/ic_launcher.png and ic_launcher_round.png ({size}x{size})")

    # Adaptive icon foreground (432x432 with circular safe-zone blend so the 'N' fills the circle crisply)
    fg_dir = RES / "drawable-nodpi"
    fg_dir.mkdir(parents=True, exist_ok=True)
    fg_size = 432
    fg_crop = int(side * 0.04)
    fg_scaled = src.crop((fg_crop, fg_crop, side - fg_crop, side - fg_crop)).resize(
        (fg_size, fg_size), Image.Resampling.LANCZOS
    )
    fg_scaled.save(fg_dir / "ic_neha_n_adaptive_fg.png", "PNG", optimize=True)
    print(f"Wrote drawable-nodpi/ic_neha_n_adaptive_fg.png ({fg_size}x{fg_size})")

    # Splash emblem image (replaces old Nova emblem in-place while preserving drawable resource name)
    splash = src.resize((512, 512), Image.Resampling.LANCZOS)
    splash.save(RES / "drawable" / "img_nova_icon_clean.png", "PNG", optimize=True)
    print("Updated drawable/img_nova_icon_clean.png (512x512)")


if __name__ == "__main__":
    main()
