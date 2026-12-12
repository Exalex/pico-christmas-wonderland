#!/usr/bin/env python3
"""
Layered Spatial App Icon Generator (1024x1024 RGBA PNGs)
Project: PICO x TRAE Christmas Wonderland (SnowGlobe Room MR)
License: CC0 1.0 Universal

Produces:
- icons/icon_bg.png: Deep aurora-night winter sky gradient with Northern Lights & bokeh snowflakes
- icons/icon_fg.png: Stylized glowing golden-emerald Christmas tree & star inside crystal snow-globe emblem (transparent alpha)

Rendered at 2048x2048 (2x supersampling) and LANCZOS-downsampled to 1024x1024 for razor-sharp edges.
"""

from __future__ import annotations

import math
import os
from typing import List, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SIZE = 1024
SS = 2  # 2x supersampling
W = SIZE * SS
H = SIZE * SS


def draw_star_polygon(cx: float, cy: float, r_outer: float, r_inner: float, points: int = 5) -> List[Tuple[float, float]]:
    pts = []
    for i in range(points * 2):
        ang = -math.pi * 0.5 + math.pi * i / points
        r = r_outer if i % 2 == 0 else r_inner
        pts.append((cx + r * math.cos(ang), cy + r * math.sin(ang)))
    return pts


def draw_snowflake(draw: ImageDraw.ImageDraw, cx: float, cy: float, radius: float, color: Tuple[int, int, int, int], width: int) -> None:
    for i in range(6):
        ang = math.pi * i / 3.0 + 0.2
        x2 = cx + radius * math.cos(ang)
        y2 = cy + radius * math.sin(ang)
        draw.line([(cx, cy), (x2, y2)], fill=color, width=width)
        # Delicate V-branches at 62% of arm
        bx = cx + radius * 0.62 * math.cos(ang)
        by = cy + radius * 0.62 * math.sin(ang)
        blen = radius * 0.32
        for side in (-0.65, 0.65):
            ax = bx + blen * math.cos(ang + side)
            ay = by + blen * math.sin(ang + side)
            draw.line([(bx, by), (ax, ay)], fill=color, width=max(1, width - 1))


def build_icon_bg() -> Image.Image:
    """1024x1024 deep aurora-night winter sky with Northern Lights ribbons & subtle snowflakes."""
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    nx = xx / W
    ny = yy / H

    # Deep winter night vertical + radial twilight gradient
    # Top: deep midnight navy (7, 13, 38), Mid: rich indigo (15, 29, 68), Bottom: frosty dusk teal-blue (24, 50, 92)
    r = 7.0 + 17.0 * (ny ** 1.35)
    g = 13.0 + 38.0 * (ny ** 1.25)
    b = 38.0 + 58.0 * (ny ** 1.15)

    # Soft central radial ambient midnight glow behind where the snow globe sits
    dist_c = np.sqrt((nx - 0.50) ** 2 + (ny - 0.50) ** 2)
    center_glow = np.exp(-(dist_c ** 2) / (2.0 * 0.34 ** 2))
    r += 18.0 * center_glow
    g += 36.0 * center_glow
    b += 54.0 * center_glow

    # Flowing Aurora Borealis ribbons across upper/mid sky
    wave1 = 0.28 + 0.08 * np.sin(nx * 5.2 + 0.6) + 0.03 * np.cos(nx * 10.0)
    band1 = np.exp(-((ny - wave1) ** 2) / (2.0 * 0.068 ** 2)) * (0.45 + 0.55 * np.sin(nx * math.pi))
    wave2 = 0.39 + 0.07 * np.sin(nx * 4.4 + 2.1)
    band2 = np.exp(-((ny - wave2) ** 2) / (2.0 * 0.085 ** 2)) * (0.35 + 0.65 * np.sin(nx * math.pi))

    # Emerald-mint & cyan-violet aurora tint
    r += 24.0 * band1 + 65.0 * band2
    g += 175.0 * band1 + 115.0 * band2
    b += 145.0 * band1 + 195.0 * band2

    # Warm subtle festive golden horizon bounce at very bottom
    horizon = np.exp(-((ny - 0.96) ** 2) / (2.0 * 0.14 ** 2)) * np.exp(-((nx - 0.5) ** 2) / (2.0 * 0.42 ** 2))
    r += 72.0 * horizon
    g += 46.0 * horizon
    b += 18.0 * horizon

    rgba = np.zeros((H, W, 4), dtype=np.uint8)
    rgba[..., 0] = np.clip(r, 0, 255).astype(np.uint8)
    rgba[..., 1] = np.clip(g, 0, 255).astype(np.uint8)
    rgba[..., 2] = np.clip(b, 0, 255).astype(np.uint8)
    rgba[..., 3] = 255

    img = Image.fromarray(rgba, mode="RGBA")

    # Starlight dust & bokeh snow dots on glow layer
    rng = np.random.default_rng(12252025)
    stars_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sd = ImageDraw.Draw(stars_layer)
    for _ in range(110):
        sx = float(rng.uniform(0.04, 0.96) * W)
        sy = float(rng.uniform(0.04, 0.88) * H)
        sr = float(rng.uniform(2.5, 7.5))
        alpha = int(rng.integers(90, 235))
        tint = (255, 248, 222, alpha) if rng.random() < 0.35 else (225, 244, 255, alpha)
        sd.ellipse((sx - sr, sy - sr, sx + sr, sy + sr), fill=tint)

    # Soft bokeh snow orbs around perimeter
    bokeh_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bokeh_layer)
    for _ in range(26):
        bx = float(rng.uniform(0.05, 0.95) * W)
        by = float(rng.uniform(0.05, 0.95) * H)
        br = float(rng.uniform(14.0, 38.0))
        ba = int(rng.integers(24, 64))
        bd.ellipse((bx - br, by - br, bx + br, by + br), fill=(215, 242, 255, ba))
    bokeh_layer = bokeh_layer.filter(ImageFilter.GaussianBlur(radius=10))

    # Crisp subtle geometric snowflakes in corners/upper sides
    flake_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    fd = ImageDraw.Draw(flake_layer)
    flakes = [
        (0.16, 0.19, 44, 95),
        (0.84, 0.22, 50, 105),
        (0.13, 0.62, 34, 72),
        (0.87, 0.58, 38, 80),
        (0.24, 0.83, 30, 68),
        (0.79, 0.82, 32, 74),
        (0.50, 0.11, 28, 76),
    ]
    for fx, fy, fr, fa in flakes:
        draw_snowflake(fd, fx * W, fy * H, fr * SS * 0.55, (228, 246, 255, fa), width=max(2, int(2.5 * SS * 0.55)))

    img = Image.alpha_composite(img, bokeh_layer)
    img = Image.alpha_composite(img, stars_layer)
    img = Image.alpha_composite(img, flake_layer)
    return img.resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def build_icon_fg() -> Image.Image:
    """1024x1024 RGBA foreground emblem: glowing golden-emerald Christmas tree & star inside crystal snow globe."""
    canvas = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    cx = W * 0.5
    globe_cy = H * 0.455
    globe_r = W * 0.295  # Keeps comfortable margin for PICO spatial parallax & circular mask

    # 1. Soft golden-cyan outer magic aura behind snow globe (translucent glow)
    aura = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ad = ImageDraw.Draw(aura)
    ad.ellipse(
        (cx - globe_r * 1.10, globe_cy - globe_r * 1.10, cx + globe_r * 1.10, globe_cy + globe_r * 1.10),
        fill=(110, 215, 255, 58),
    )
    aura = aura.filter(ImageFilter.GaussianBlur(radius=42))
    canvas = Image.alpha_composite(canvas, aura)

    # 2. Inner crystal snow globe interior backdrop (deep frosty translucent midnight tint)
    globe_mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(globe_mask).ellipse(
        (cx - globe_r, globe_cy - globe_r, cx + globe_r, globe_cy + globe_r),
        fill=255,
    )

    inner = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    idraw = ImageDraw.Draw(inner)
    # Translucent crystal blue-indigo interior tint so foreground looks dimensional even on varied backgrounds
    idraw.ellipse(
        (cx - globe_r, globe_cy - globe_r, cx + globe_r, globe_cy + globe_r),
        fill=(22, 54, 96, 175),
    )

    # Warm golden radial tree backlight inside the globe
    tree_glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    tgd = ImageDraw.Draw(tree_glow)
    tgd.ellipse(
        (cx - globe_r * 0.65, globe_cy - globe_r * 0.72, cx + globe_r * 0.65, globe_cy + globe_r * 0.52),
        fill=(255, 208, 96, 115),
    )
    tree_glow = tree_glow.filter(ImageFilter.GaussianBlur(radius=65))
    inner = Image.alpha_composite(inner, tree_glow)

    # Snowy hill floor inside bottom of globe
    snow_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    snd = ImageDraw.Draw(snow_layer)
    snd.ellipse(
        (cx - globe_r * 1.15, globe_cy + globe_r * 0.42, cx + globe_r * 1.15, globe_cy + globe_r * 1.35),
        fill=(235, 245, 255, 255),
    )
    snd.ellipse(
        (cx - globe_r * 0.90, globe_cy + globe_r * 0.47, cx + globe_r * 0.90, globe_cy + globe_r * 1.15),
        fill=(250, 253, 255, 255),
    )
    inner = Image.alpha_composite(inner, snow_layer)

    # 3. Stylized Emerald-Gold Christmas Tree inside the globe
    tree_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    td = ImageDraw.Draw(tree_layer)

    # Warm wooden trunk
    trunk_w = globe_r * 0.14
    trunk_top = globe_cy + globe_r * 0.34
    trunk_bot = globe_cy + globe_r * 0.56
    td.rounded_rectangle(
        (cx - trunk_w * 0.5, trunk_top, cx + trunk_w * 0.5, trunk_bot),
        radius=10,
        fill=(112, 62, 32, 255),
    )

    # 4 crisp faceted evergreen tiers (base to apex) with golden-emerald shading + snowy tips
    tiers = [
        # (y_apex, y_base, half_w, left_col, right_col)
        (globe_cy + globe_r * 0.02, globe_cy + globe_r * 0.44, globe_r * 0.56, (18, 108, 66, 255), (12, 82, 50, 255)),
        (globe_cy - globe_r * 0.16, globe_cy + globe_r * 0.24, globe_r * 0.46, (24, 132, 78, 255), (16, 98, 58, 255)),
        (globe_cy - globe_r * 0.34, globe_cy + globe_r * 0.04, globe_r * 0.36, (30, 152, 88, 255), (20, 114, 66, 255)),
        (globe_cy - globe_r * 0.52, globe_cy - globe_r * 0.15, globe_r * 0.25, (38, 174, 100, 255), (26, 132, 76, 255)),
    ]
    for y_top, y_bot, hw, col_l, col_r in tiers:
        # Left sunlit facet
        td.polygon([(cx, y_top), (cx - hw, y_bot), (cx, y_bot + 12)], fill=col_l)
        # Right shaded facet
        td.polygon([(cx, y_top), (cx, y_bot + 12), (cx + hw, y_bot)], fill=col_r)
        # Crisp snowy frosted highlight cap near each tier crest
        snow_y = y_top + (y_bot - y_top) * 0.34
        snow_hw = hw * 0.34
        td.polygon([(cx, y_top), (cx - snow_hw, snow_y), (cx, snow_y + 10), (cx + snow_hw, snow_y)], fill=(238, 248, 255, 225))
        # Subtle golden garland edge trim along tier bottom
        td.line([(cx - hw * 0.85, y_bot - 4), (cx, y_bot + 8), (cx + hw * 0.85, y_bot - 4)], fill=(252, 212, 92, 215), width=9)

    # Festive ruby & warm golden glowing ornament baubles on the tree
    baubles = [
        (-0.24, 0.31, 20, (232, 42, 56, 255)),
        (0.22, 0.33, 20, (255, 204, 72, 255)),
        (0.02, 0.25, 18, (238, 52, 64, 255)),
        (-0.18, 0.12, 18, (255, 214, 88, 255)),
        (0.16, 0.10, 18, (232, 42, 56, 255)),
        (-0.10, -0.08, 16, (108, 232, 255, 255)),
        (0.11, -0.10, 16, (255, 218, 102, 255)),
        (0.00, -0.24, 15, (238, 52, 64, 255)),
    ]
    for bx_f, by_f, br, bcol in baubles:
        bx = cx + bx_f * globe_r
        by = globe_cy + by_f * globe_r
        td.ellipse((bx - br, by - br, bx + br, by + br), fill=bcol)
        # Tiny glossy specular dot
        td.ellipse((bx - br * 0.45, by - br * 0.55, bx - br * 0.05, by - br * 0.15), fill=(255, 255, 255, 215))

    # Radiant glowing golden 5-pointed star tree topper!
    star_y = globe_cy - globe_r * 0.56
    star_glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sgd = ImageDraw.Draw(star_glow)
    sgd.ellipse((cx - 115, star_y - 115, cx + 115, star_y + 115), fill=(255, 224, 108, 175))
    star_glow = star_glow.filter(ImageFilter.GaussianBlur(radius=36))
    inner = Image.alpha_composite(inner, star_glow)
    inner = Image.alpha_composite(inner, tree_layer)

    star_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    std = ImageDraw.Draw(star_layer)
    std.polygon(draw_star_polygon(cx, star_y, r_outer=88, r_inner=38, points=5), fill=(255, 206, 58, 255))
    std.polygon(draw_star_polygon(cx, star_y, r_outer=58, r_inner=25, points=5), fill=(255, 246, 188, 255))
    inner = Image.alpha_composite(inner, star_layer)

    # Gentle falling snow sparkles inside the globe
    rng = np.random.default_rng(7788)
    snow_in = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sid = ImageDraw.Draw(snow_in)
    for _ in range(42):
        ang = float(rng.uniform(0.0, 2.0 * math.pi))
        rad = float(math.sqrt(rng.uniform(0.08, 0.88)) * globe_r)
        px = cx + rad * math.cos(ang)
        py = globe_cy + rad * math.sin(ang)
        pr = float(rng.uniform(4.5, 11.5))
        sid.ellipse((px - pr, py - pr, px + pr, py + pr), fill=(245, 252, 255, int(rng.integers(140, 235))))
    inner = Image.alpha_composite(inner, snow_in)

    # Specular glass dome rim + curved crescent reflection highlight
    glass_hi = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ghd = ImageDraw.Draw(glass_hi)
    # Frosted icy rim stroke
    ghd.ellipse(
        (cx - globe_r + 6, globe_cy - globe_r + 6, cx + globe_r - 6, globe_cy + globe_r - 6),
        outline=(205, 240, 255, 210),
        width=18,
    )
    # Crisp white-cyan upper-left specular arc highlight + trailing sparkle dot
    ghd.arc(
        (cx - globe_r * 0.85, globe_cy - globe_r * 0.85, cx + globe_r * 0.85, globe_cy + globe_r * 0.85),
        start=204,
        end=248,
        fill=(255, 255, 255, 195),
        width=24,
    )
    dot_ang = math.radians(257)
    dx = cx + globe_r * 0.83 * math.cos(dot_ang)
    dy = globe_cy + globe_r * 0.83 * math.sin(dot_ang)
    ghd.ellipse((dx - 16, dy - 16, dx + 16, dy + 16), fill=(255, 255, 255, 215))
    inner = Image.alpha_composite(inner, glass_hi)

    # Clip interior cleanly to the circular globe mask
    clipped_globe = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    clipped_globe.paste(inner, (0, 0), mask=globe_mask)
    canvas = Image.alpha_composite(canvas, clipped_globe)

    # 4. Ornate Mahogany & Brushed-Gold Snow Globe Pedestal Base beneath globe
    base_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    bd = ImageDraw.Draw(base_layer)
    base_top_y = globe_cy + globe_r * 0.74
    base_bot_y = globe_cy + globe_r * 1.14
    top_hw = globe_r * 0.72
    bot_hw = globe_r * 0.86

    # Main mahogany trapezoid body with rounded feel
    bd.polygon(
        [
            (cx - top_hw, base_top_y),
            (cx + top_hw, base_top_y),
            (cx + bot_hw, base_bot_y),
            (cx - bot_hw, base_bot_y),
        ],
        fill=(94, 34, 22, 255),
    )
    # Subtle warm left highlight facet & soft shadow under gold collar on pedestal (fully opaque!)
    bd.polygon(
        [
            (cx - top_hw, base_top_y),
            (cx - top_hw * 0.28, base_top_y),
            (cx - bot_hw * 0.28, base_bot_y),
            (cx - bot_hw, base_bot_y),
        ],
        fill=(116, 44, 28, 255),
    )
    bd.polygon(
        [
            (cx - top_hw * 1.00, base_top_y + 18),
            (cx + top_hw * 1.00, base_top_y + 18),
            (cx + top_hw * 1.03, base_top_y + 34),
            (cx - top_hw * 1.03, base_top_y + 34),
        ],
        fill=(64, 20, 12, 255),
    )
    # Rounded bottom lip
    bd.rounded_rectangle(
        (cx - bot_hw * 1.03, base_bot_y - 24, cx + bot_hw * 1.03, base_bot_y + 22),
        radius=22,
        fill=(72, 24, 16, 255),
    )
    # Upper & lower brushed-gold trim collars
    bd.rounded_rectangle(
        (cx - top_hw * 1.04, base_top_y - 16, cx + top_hw * 1.04, base_top_y + 22),
        radius=18,
        fill=(242, 194, 68, 255),
    )
    bd.rounded_rectangle(
        (cx - top_hw * 0.96, base_top_y - 10, cx + top_hw * 0.96, base_top_y + 2),
        radius=8,
        fill=(255, 236, 150, 210),
    )
    bd.rounded_rectangle(
        (cx - bot_hw * 1.01, base_bot_y - 12, cx + bot_hw * 1.01, base_bot_y + 10),
        radius=11,
        fill=(232, 180, 58, 255),
    )
    # Center golden nameplate crest on pedestal
    plaque_w = globe_r * 0.42
    plaque_y = (base_top_y + base_bot_y) * 0.52
    bd.rounded_rectangle(
        (cx - plaque_w, plaque_y - 24, cx + plaque_w, plaque_y + 24),
        radius=16,
        fill=(246, 200, 76, 255),
        outline=(255, 242, 178, 255),
        width=5,
    )
    # Tiny engraved star on plaque
    bd.polygon(draw_star_polygon(cx, plaque_y, r_outer=16, r_inner=7, points=5), fill=(122, 54, 24, 220))

    canvas = Image.alpha_composite(canvas, base_layer)
    return canvas.resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def main() -> None:
    out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "icons")
    os.makedirs(out_dir, exist_ok=True)

    bg = build_icon_bg()
    fg = build_icon_fg()
    bg_path = os.path.join(out_dir, "icon_bg.png")
    fg_path = os.path.join(out_dir, "icon_fg.png")
    bg.save(bg_path, "PNG", optimize=True)
    fg.save(fg_path, "PNG", optimize=True)

    # Also save a composite preview inside icons/ for quick visual inspection (not shipped unless wanted)
    comp = Image.alpha_composite(bg, fg)
    comp_path = os.path.join(out_dir, "icon_preview_composite.png")
    comp.save(comp_path, "PNG", optimize=True)

    for p in (bg_path, fg_path, comp_path):
        im = Image.open(p)
        print(f"{os.path.basename(p):<28} {im.size[0]}x{im.size[1]} {im.mode:<5} {os.path.getsize(p):>8} bytes")


if __name__ == "__main__":
    main()
