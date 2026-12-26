#!/usr/bin/env python3
"""Generate the glitchy shattered-screen overlay used by the ERROR 422/404 finale effect."""
import math
import os
import random
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "starfall", "textures", "gui", "screen_cracks.png")
PREVIEW = os.path.join(ROOT, "tools", "preview", "cracks_preview.png")


def make_cracks(w=1024, h=576, ss=2):
    W, H = w * ss, h * ss
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img, "RGBA")
    rnd = random.Random(422404)

    def draw_crack(x, y, angle, length, width, depth):
        steps = max(4, int(length / (30 * ss)))
        pts = [(x, y)]
        a = angle
        for _ in range(steps):
            a += rnd.uniform(-0.26, 0.26)
            # gently pull the crack back toward its original heading so it stays jagged but directional
            a += (angle - a) * 0.16
            x += math.cos(a) * length / steps
            y += math.sin(a) * length / steps
            pts.append((x, y))
            if depth > 0 and rnd.random() < 0.24:
                draw_crack(x, y, a + rnd.choice([-1, 1]) * rnd.uniform(0.42, 0.95),
                           length * rnd.uniform(0.34, 0.62), width * 0.60, depth - 1)
            if depth > 0 and rnd.random() < 0.10:
                draw_crack(x, y, a + rnd.choice([-1, 1]) * rnd.uniform(0.20, 0.40),
                           length * rnd.uniform(0.25, 0.45), width * 0.50, depth - 1)

        # dark glass cut + bright core + cold cyan inner edge
        layers = [
            (width * 2.1, (2, 4, 12, 185)),
            (width * 1.25, (210, 228, 245, 210)),
            (max(1.0, width * 0.85), (244, 252, 255, 238)),
            (max(1.0, width * 0.34), (125, 228, 255, 215)),
        ]
        for lw, col in layers:
            d.line(pts, fill=col, width=max(1, int(round(lw))), joint="curve")

        # white stress nodes
        for i in range(1, len(pts) - 1, max(1, len(pts) // 4)):
            r = rnd.uniform(1.4, 3.0) * ss * max(0.7, width / (3.0 * ss))
            d.ellipse([pts[i][0] - r, pts[i][1] - r, pts[i][0] + r, pts[i][1] + r], fill=(248, 252, 255, 225))

    def shatter_core(cx, cy, radius):
        # translucent shards around an impact point
        for _ in range(14):
            a1 = rnd.uniform(0, math.pi * 2)
            a2 = a1 + rnd.uniform(0.18, 0.55)
            r = rnd.uniform(0.35, 1.0) * radius
            pts = [(cx, cy),
                   (cx + math.cos(a1) * r, cy + math.sin(a1) * r),
                   (cx + math.cos(a2) * r * 0.82, cy + math.sin(a2) * r * 0.82)]
            d.polygon(pts, fill=(170, 224, 255, rnd.randint(10, 28)), outline=(232, 246, 255, 135))
        for k in range(9):
            a = k * math.pi * 2 / 9 + rnd.uniform(-0.25, 0.25)
            draw_crack(cx, cy, a, rnd.uniform(0.55, 1.0) * radius, rnd.uniform(2.2, 3.6) * ss, 2)

    # Impact points mostly near the frame edges, like a screen that fractured inward.
    impacts = [
        (0.10 * W, 0.18 * H, 0.52 * H),
        (0.91 * W, 0.72 * H, 0.55 * H),
        (0.56 * W, 0.04 * H, 0.42 * H),
        (0.30 * W, 0.98 * H, 0.40 * H),
    ]
    for ix, iy, rad in impacts:
        shatter_core(ix, iy, rad)
        for k in range(9):
            a = k * math.pi * 2 / 9 + rnd.uniform(-0.28, 0.28)
            draw_crack(ix, iy, a, rnd.uniform(0.55, 1.25) * rad, rnd.uniform(2.4, 4.2) * ss, 3)

    # Long fractures running across the middle of the screen.
    draw_crack(0.06 * W, 0.62 * H, -0.24, 0.72 * W, 4.6 * ss, 3)
    draw_crack(0.95 * W, 0.38 * H, math.pi + 0.30, 0.62 * W, 4.0 * ss, 3)

    out = img.resize((w, h), Image.LANCZOS)
    return out


def main():
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    cracks = make_cracks()
    cracks.save(OUT)
    os.makedirs(os.path.dirname(PREVIEW), exist_ok=True)
    bg = Image.new("RGBA", cracks.size, (10, 12, 24, 255))
    bg.alpha_composite(cracks)
    bg.save(PREVIEW)
    print("cracks generated", OUT)


if __name__ == "__main__":
    main()
