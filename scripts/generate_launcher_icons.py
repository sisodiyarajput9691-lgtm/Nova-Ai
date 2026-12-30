#!/usr/bin/env python3
"""Render a crisp 3D glowing capital 'A' launcher icon suite (zero external API dependency)."""

from pathlib import Path
import math
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"
OUT_MASTER = ROOT / "app" / "assets_src" / "alexa_a_icon_master.png"

MIPMAPS = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def make_background(size: int) -> Image.Image:
    # Radial obsidian navy -> deep midnight blue gradient with subtle cyan/violet aura
    img = Image.new("RGBA", (size, size), (7, 11, 20, 255))
    px = img.load()
    cx = cy = size * 0.5
    max_r = size * 0.72
    for y in range(0, size, 2):
        dy = (y - cy) / max_r
        for x in range(0, size, 2):
            dx = (x - cx) / max_r
            r = math.sqrt(dx * dx + dy * dy)
            t = max(0.0, 1.0 - r)
            glow = t * t
            red = int(7 + 16 * glow + 12 * max(0.0, (x / size) - 0.3) * glow)
            green = int(11 + 22 * glow)
            blue = int(20 + 46 * glow)
            c = (min(255, red), min(255, green), min(255, blue), 255)
            px[x, y] = c
            if x + 1 < size:
                px[x + 1, y] = c
            if y + 1 < size:
                px[x, y + 1] = c
                if x + 1 < size:
                    px[x + 1, y + 1] = c
    return img


def make_gradient_mask(size: int, c1, c2, c3) -> Image.Image:
    grad = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(grad)
    for i in range(size):
        t = i / max(1, size - 1)
        if t < 0.5:
            u = t * 2.0
            r = int(c1[0] * (1 - u) + c2[0] * u)
            g = int(c1[1] * (1 - u) + c2[1] * u)
            b = int(c1[2] * (1 - u) + c2[2] * u)
        else:
            u = (t - 0.5) * 2.0
            r = int(c2[0] * (1 - u) + c3[0] * u)
            g = int(c2[1] * (1 - u) + c3[1] * u)
            b = int(c2[2] * (1 - u) + c3[2] * u)
        draw.line([(0, i), (size, i)], fill=(r, g, b, 255))
    return grad


def draw_a_polygon_mask(size: int, ox: float = 0.0, oy: float = 0.0, expand: float = 0.0) -> Image.Image:
    m = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(m)
    s = size
    # Sculpted modern geometric 'A' with crisp proportions & centered safe-zone
    apex_x = s * 0.5 + ox
    apex_y = s * 0.21 + oy - expand
    bot_y = s * 0.78 + oy + expand
    half_top = s * 0.068 + expand
    half_bot = s * 0.29 + expand
    leg_w = s * 0.095 + expand

    outer = [
        (apex_x - half_top, apex_y),
        (apex_x + half_top, apex_y),
        (apex_x + half_bot, bot_y),
        (apex_x + half_bot - leg_w * 1.15, bot_y),
        (apex_x, apex_y + s * 0.165),
        (apex_x - half_bot + leg_w * 1.15, bot_y),
        (apex_x - half_bot, bot_y),
    ]
    d.polygon(outer, fill=255)

    # Crossbar (floating futuristic bevel bar with subtle gap)
    bar_y1 = s * 0.555 + oy - expand * 0.5
    bar_y2 = s * 0.635 + oy + expand * 0.5
    bar_l = apex_x - s * 0.135 - expand
    bar_r = apex_x + s * 0.135 + expand
    d.rounded_rectangle([bar_l, bar_y1, bar_r, bar_y2], radius=int(s * 0.025), fill=255)

    return m


def render_master(size: int = 1024) -> Image.Image:
    base = make_background(size)

    # Volumetric cyan + violet ambient halo beneath 'A'
    aura = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ad = ImageDraw.Draw(aura)
    ad.ellipse([size * 0.18, size * 0.18, size * 0.82, size * 0.82], fill=(34, 211, 238, 65))
    ad.ellipse([size * 0.28, size * 0.30, size * 0.78, size * 0.84], fill=(129, 140, 248, 70))
    aura = aura.filter(ImageFilter.GaussianBlur(size * 0.095))
    base = Image.alpha_composite(base, aura)

    # Outer glowing rim behind 'A'
    glow_mask = draw_a_polygon_mask(size, expand=size * 0.012)
    glow_grad = make_gradient_mask(size, (34, 211, 238), (129, 140, 248), (244, 114, 182))
    glow_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    glow_layer.paste(glow_grad, (0, 0), glow_mask)
    glow_layer = glow_layer.filter(ImageFilter.GaussianBlur(size * 0.036))
    base = Image.alpha_composite(base, glow_layer)

    # Deep 3D extruded bevel shadow layers
    for i in range(18, 0, -1):
        depth_mask = draw_a_polygon_mask(size, ox=i * size * 0.0014, oy=i * size * 0.0022)
        shade = int(18 + (18 - i) * 3.5)
        depth_layer = Image.new("RGBA", (size, size), (shade, shade + 10, min(255, shade + 48), 255))
        layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        layer.paste(depth_layer, (0, 0), depth_mask)
        base = Image.alpha_composite(base, layer)

    # Front sculptural metallic-glass 'A' face
    face_mask = draw_a_polygon_mask(size)
    face_grad = make_gradient_mask(size, (165, 243, 252), (56, 189, 248), (168, 85, 247))
    face_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    face_layer.paste(face_grad, (0, 0), face_mask)

    # Glossy top specular sheen clipped to 'A'
    spec = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(spec)
    sd.ellipse([size * 0.22, size * 0.10, size * 0.78, size * 0.46], fill=(255, 255, 255, 115))
    spec = spec.filter(ImageFilter.GaussianBlur(size * 0.04))
    spec_clipped = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    spec_clipped.paste(spec, (0, 0), face_mask)
    face_layer = Image.alpha_composite(face_layer, spec_clipped)

    base = Image.alpha_composite(base, face_layer)

    # Subtle pulsing inner white-cyan core dot in the center triangle
    core = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    cd = ImageDraw.Draw(core)
    r = size * 0.026
    cd.ellipse([size * 0.5 - r, size * 0.475 - r, size * 0.5 + r, size * 0.475 + r], fill=(34, 211, 238, 220))
    core = core.filter(ImageFilter.GaussianBlur(size * 0.012))
    base = Image.alpha_composite(base, core)
    dot = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    dd = ImageDraw.Draw(dot)
    r2 = size * 0.014
    dd.ellipse([size * 0.5 - r2, size * 0.475 - r2, size * 0.5 + r2, size * 0.475 + r2], fill=(255, 255, 255, 240))
    base = Image.alpha_composite(base, dot)

    return base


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
    master = render_master(1024)
    OUT_MASTER.parent.mkdir(parents=True, exist_ok=True)
    master.convert("RGB").save(OUT_MASTER, "PNG", optimize=True)
    print(f"Generated master 3D 'A' icon: {OUT_MASTER}")

    for folder, size in MIPMAPS.items():
        out_dir = RES / folder
        out_dir.mkdir(parents=True, exist_ok=True)
        square = master.resize((size, size), Image.Resampling.LANCZOS)
        square.save(out_dir / "ic_launcher.png", "PNG", optimize=True)
        make_round(square).save(out_dir / "ic_launcher_round.png", "PNG", optimize=True)
        print(f"Wrote {folder}/ic_launcher.png and ic_launcher_round.png ({size}x{size})")

    fg_dir = RES / "drawable-nodpi"
    fg_dir.mkdir(parents=True, exist_ok=True)
    fg = master.resize((432, 432), Image.Resampling.LANCZOS)
    fg.save(fg_dir / "ic_alexa_a_adaptive_fg.png", "PNG", optimize=True)
    print("Wrote drawable-nodpi/ic_alexa_a_adaptive_fg.png (432x432)")

    splash = master.resize((512, 512), Image.Resampling.LANCZOS)
    splash.save(RES / "drawable" / "img_nova_icon_clean.png", "PNG", optimize=True)
    print("Updated drawable/img_nova_icon_clean.png (512x512)")


if __name__ == "__main__":
    main()
