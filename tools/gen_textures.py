#!/usr/bin/env python3
"""Generate all PNG art used by the Starfall Scepter mod (no external downloads)."""
import math
import os
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "assets", "starfall")


# ----------------------------------------------------------------------------- helpers
def smoothstep(a, b, x):
    t = np.clip((x - a) / (b - a + 1e-9), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def hash2(ix, iy, seed=0):
    h = (ix.astype(np.int64) * 374761393 + iy.astype(np.int64) * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    h = (h ^ (h >> 13)) * 1274126177 & 0xFFFFFFFF
    h = h ^ (h >> 16)
    return (h & 0xFFFFFF).astype(np.float64) / float(0xFFFFFF)


def value_noise(x, y, seed=0):
    ix = np.floor(x).astype(np.int64)
    iy = np.floor(y).astype(np.int64)
    fx = x - ix
    fy = y - iy
    ux = fx * fx * (3.0 - 2.0 * fx)
    uy = fy * fy * (3.0 - 2.0 * fy)
    a = hash2(ix, iy, seed)
    b = hash2(ix + 1, iy, seed)
    c = hash2(ix, iy + 1, seed)
    d = hash2(ix + 1, iy + 1, seed)
    return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy


def fbm(x, y, seed=0, octaves=4, gain=0.5, lac=2.0):
    v = np.zeros_like(x, dtype=np.float64)
    amp = 1.0
    norm = 0.0
    for o in range(octaves):
        v += amp * value_noise(x, y, seed + o * 17)
        norm += amp
        x = x * lac + 13.7
        y = y * lac + 7.3
        amp *= gain
    return v / norm


def grid(size):
    xs = (np.arange(size) + 0.5) / size * 2.0 - 1.0
    X, Y = np.meshgrid(xs, xs)
    return X, Y


def to_image(rgba):
    a = np.clip(rgba, 0.0, 1.0)
    return Image.fromarray((a * 255.0 + 0.5).astype(np.uint8), "RGBA")


def lerp_color(t, stops):
    """stops: list of (pos, (r,g,b))"""
    out = np.zeros(t.shape + (3,), dtype=np.float64)
    for i in range(len(stops) - 1):
        p0, c0 = stops[i]
        p1, c1 = stops[i + 1]
        m = (t >= p0) & (t <= p1)
        k = np.clip((t - p0) / (p1 - p0 + 1e-9), 0, 1)
        for ch in range(3):
            out[..., ch] = np.where(m, c0[ch] + (c1[ch] - c0[ch]) * k, out[..., ch])
    p_last, c_last = stops[-1]
    out = np.where((t > p_last)[..., None], np.array(c_last), out)
    p_first, c_first = stops[0]
    out = np.where((t < p_first)[..., None], np.array(c_first), out)
    return out


# ----------------------------------------------------------------------------- effect sprites
def make_portal_swirl(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    th = np.arctan2(Y, X)
    n1 = fbm(X * 2.3 + 10, Y * 2.3 + 4, seed=11, octaves=4)
    n2 = fbm(X * 5.0, Y * 5.0, seed=23, octaves=3)
    warp_th = th + 1.35 * r + (n1 - 0.5) * 1.8
    swirl_a = 0.5 + 0.5 * np.sin(warp_th * 7.0 + 4.0 * n1)
    swirl_b = 0.5 + 0.5 * np.sin(warp_th * 13.0 - 3.0 * r + 5.0 * n2)
    fil = np.clip(swirl_a, 0, 1) ** 2.2
    fil2 = np.clip(swirl_b, 0, 1) ** 4.0
    rw = r + (n1 - 0.5) * 0.10
    ring_outer = np.exp(-((rw - 0.77) / 0.15) ** 2)
    ring_mid = np.exp(-((rw - 0.60) / 0.075) ** 2)
    ring_thin = np.exp(-((rw - 0.90) / 0.028) ** 2)
    edge_break = smoothstep(0.99, 0.86, rw)
    alpha = (ring_outer * (0.10 + 0.85 * fil) + ring_mid * (0.08 + 0.65 * fil2) + ring_thin * 0.75) * edge_break
    alpha += 0.05 * ring_outer * n2
    alpha = np.clip(alpha * 1.15, 0, 1)
    inten = np.clip(fil * 0.8 + fil2 * 0.5 + ring_thin * 0.9, 0, 1)
    col = lerp_color(inten, [
        (0.0, (0.02, 0.10, 0.55)),
        (0.35, (0.05, 0.32, 0.95)),
        (0.68, (0.20, 0.72, 1.00)),
        (0.88, (0.62, 0.93, 1.00)),
        (1.0, (1.00, 1.00, 1.00)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_portal_iris(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    th = np.arctan2(Y, X)
    n = fbm(X * 3.0 + 3, Y * 3.0 + 9, seed=41, octaves=4)
    thw = th + 0.85 * r + (n - 0.5) * 1.4
    tend = np.exp(-(np.sin(thw * 7.0) / 0.26) ** 2)
    tend2 = np.exp(-(np.sin(thw * 14.0 + 1.3) / 0.22) ** 2) * 0.55
    band = smoothstep(0.30, 0.52, r) * (1.0 - smoothstep(0.84, 0.99, r))
    spoke = np.clip(tend + tend2, 0, 1)
    alpha = band * (0.10 + 0.90 * spoke) * (0.55 + 0.45 * n)
    alpha += 0.30 * np.exp(-((r - 0.83) / 0.035) ** 2) * (0.5 + 0.5 * spoke)
    alpha = np.clip(alpha * 1.1, 0, 1)
    inten = np.clip(spoke * 0.85 + 0.15 * n + 0.3 * smoothstep(0.55, 0.9, r), 0, 1)
    col = lerp_color(inten, [
        (0.0, (0.02, 0.08, 0.50)),
        (0.4, (0.04, 0.30, 0.92)),
        (0.75, (0.16, 0.70, 1.0)),
        (1.0, (0.80, 0.97, 1.0)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_void_core(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    th = np.arctan2(Y, X)
    n = fbm(X * 2.5 + 20, Y * 2.5 + 2, seed=77, octaves=4)
    n2 = fbm(X * 6.0, Y * 6.0, seed=91, octaves=3)
    rw = r + (n - 0.5) * 0.10
    disc = 1.0 - smoothstep(0.70, 0.94, rw)
    rim = np.exp(-((rw - 0.80) / 0.045) ** 2)
    rim2 = np.exp(-((rw - 0.66) / 0.10) ** 2) * 0.6
    swirl = 0.5 + 0.5 * np.sin(th * 5.0 + 7.0 * r + 4.0 * n2)
    base_col = lerp_color(np.clip(rw, 0, 1), [
        (0.0, (0.004, 0.006, 0.028)),
        (0.35, (0.008, 0.018, 0.085)),
        (0.62, (0.020, 0.070, 0.250)),
        (0.80, (0.060, 0.240, 0.680)),
        (0.95, (0.200, 0.600, 1.000)),
    ])
    base_col = base_col * (1.0 + 0.35 * (swirl - 0.5) * smoothstep(0.15, 0.6, rw))[..., None]
    glow = np.array([0.35, 0.82, 1.0])
    col = np.clip(base_col + glow * (rim * 0.75 + rim2 * 0.22)[..., None], 0, 1)
    alpha = np.clip(disc * (0.93 + 0.07 * n) + rim * 0.65, 0, 0.985)
    alpha = alpha * (1.0 - smoothstep(0.96, 1.0, r))
    rgba = np.dstack([col, alpha])
    return to_image(rgba)


def make_shock_ring(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    th = np.arctan2(Y, X)
    n = fbm(X * 4.0 + 5, Y * 4.0 + 8, seed=101, octaves=3)
    rw = r + (n - 0.5) * 0.035
    core_ring = np.exp(-((rw - 0.80) / 0.030) ** 2)
    glow_ring = np.exp(-((rw - 0.80) / 0.11) ** 2)
    streak = 0.5 + 0.5 * np.sin(th * 28.0 + 4.0 * n)
    alpha = core_ring * (0.65 + 0.35 * streak ** 2) + glow_ring * (0.25 + 0.30 * streak)
    alpha *= smoothstep(0.99, 0.93, r)
    alpha = np.clip(alpha, 0, 1)
    inten = np.clip(core_ring * 0.9 + glow_ring * 0.35 + 0.25 * streak, 0, 1)
    col = lerp_color(inten, [
        (0.0, (0.10, 0.40, 1.0)),
        (0.55, (0.35, 0.82, 1.0)),
        (1.0, (1.0, 1.0, 1.0)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_glow(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    n = fbm(X * 2.5 + 2, Y * 2.5 + 15, seed=131, octaves=3)
    a = np.exp(-((r + (n - 0.5) * 0.12) * 2.15) ** 1.7)
    a *= (1.0 - smoothstep(0.86, 1.0, r))
    col = lerp_color(np.clip(1.0 - r, 0, 1), [
        (0.0, (0.06, 0.22, 0.85)),
        (0.35, (0.20, 0.58, 1.0)),
        (0.7, (0.70, 0.90, 1.0)),
        (1.0, (1.0, 1.0, 1.0)),
    ])
    rgba = np.dstack([col, np.clip(a, 0, 1)])
    rgba[..., :3] = np.where(a[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_star(size=512):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    ax, ay = np.abs(X), np.abs(Y)

    def ray(a, b, w, length):
        return np.exp(-((b / w) ** 2)) * np.clip(1.0 - (a / length) ** 1.6, 0, 1)

    rays = ray(ax, ay, 0.035, 0.97) + ray(ay, ax, 0.035, 0.97)
    dx = (X + Y) / math.sqrt(2.0)
    dy = (X - Y) / math.sqrt(2.0)
    diag = (ray(np.abs(dx), np.abs(dy), 0.028, 0.55) + ray(np.abs(dy), np.abs(dx), 0.028, 0.55)) * 0.45
    core = np.exp(-(r / 0.12) ** 2)
    halo = np.exp(-(r / 0.36) ** 2) * 0.55
    alpha = np.clip(core + rays + diag + halo, 0, 1)
    alpha *= (1.0 - smoothstep(0.9, 1.0, r))
    inten = np.clip(core + rays * 0.8 + diag * 0.8 + halo * 0.5, 0, 1)
    col = lerp_color(inten, [
        (0.0, (0.10, 0.30, 0.95)),
        (0.35, (0.35, 0.75, 1.0)),
        (0.62, (0.85, 0.95, 1.0)),
        (0.80, (1.0, 0.97, 0.80)),
        (1.0, (1.0, 1.0, 0.96)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_star_dust(size=256):
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    ax, ay = np.abs(X), np.abs(Y)

    def ray(a, b, w, length):
        return np.exp(-((b / w) ** 2)) * np.clip(1.0 - (a / length) ** 1.5, 0, 1)

    rays = ray(ax, ay, 0.05, 0.96) + ray(ay, ax, 0.05, 0.96)
    core = np.exp(-(r / 0.17) ** 2)
    halo = np.exp(-(r / 0.48) ** 2) * 0.45
    alpha = np.clip(core + rays * 0.9 + halo, 0, 1) * (1.0 - smoothstep(0.88, 1.0, r))
    col = lerp_color(np.clip(core + rays * 0.8 + halo * 0.5, 0, 1), [
        (0.0, (0.15, 0.35, 1.0)),
        (0.45, (0.55, 0.85, 1.0)),
        (0.75, (1.0, 0.95, 0.75)),
        (1.0, (1.0, 1.0, 0.98)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def make_beam(w=1024, h=128):
    xs = (np.arange(w) + 0.5) / w
    ys = (np.arange(h) + 0.5) / h * 2.0 - 1.0
    X, Y = np.meshgrid(xs, ys)
    env = smoothstep(0.0, 0.07, X) * (1.0 - smoothstep(0.93, 1.0, X))
    env = env ** 0.7
    ay = np.abs(Y)
    core = np.exp(-(ay / 0.10) ** 2)
    mid = np.exp(-(ay / 0.34) ** 2) * 0.6
    outer = np.exp(-(ay / 0.72) ** 2) * 0.28
    n = fbm(X * 24.0, Y * 2.5 + 3.0, seed=151, octaves=3)
    streak = 0.65 + 0.35 * np.sin(X * 60.0 + n * 9.0 + Y * 4.0)
    alpha = np.clip(env * (core + mid + outer) * (0.65 + 0.45 * streak), 0, 1)
    alpha *= (1.0 - smoothstep(0.9, 1.0, ay))
    inten = np.clip(core * 0.95 + mid * 0.65 + outer * 0.35 + 0.1 * n, 0, 1)
    col = lerp_color(inten, [
        (0.0, (0.08, 0.34, 1.0)),
        (0.45, (0.28, 0.76, 1.0)),
        (0.75, (0.80, 0.95, 1.0)),
        (1.0, (1.0, 1.0, 1.0)),
    ])
    rgba = np.dstack([col, alpha])
    rgba[..., :3] = np.where(alpha[..., None] > 0.004, rgba[..., :3], 0)
    return to_image(rgba)


def build_atlas():
    atlas = Image.new("RGBA", (2048, 1024), (0, 0, 0, 0))
    atlas.paste(make_portal_swirl(512), (0, 0))
    atlas.paste(make_portal_iris(512), (512, 0))
    atlas.paste(make_void_core(512), (0, 512))
    atlas.paste(make_shock_ring(512), (512, 512))
    atlas.paste(make_glow(512), (1024, 0))
    atlas.paste(make_star(512), (1536, 0))
    atlas.paste(make_beam(1024, 128), (1024, 512))
    atlas.paste(make_star_dust(256), (1024, 640))
    return atlas


def make_vignette(size=512):
    X, Y = grid(size)
    r = np.sqrt((X * 1.05) ** 2 + (Y * 1.15) ** 2)
    a = smoothstep(0.42, 1.24, r) ** 1.7 * 0.96
    col = lerp_color(np.clip(smoothstep(0.42, 1.3, r), 0, 1), [
        (0.0, (0.03, 0.12, 0.38)),
        (0.45, (0.015, 0.045, 0.18)),
        (1.0, (0.004, 0.010, 0.055)),
    ])
    rgba = np.dstack([col, np.clip(a, 0, 1)])
    return to_image(rgba)


# ----------------------------------------------------------------------------- scepter item art
def draw_scepter_base(size):
    """Draw the scepter at high resolution; coordinates are in 64-unit design space."""
    S = size / 64.0
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img, "RGBA")

    def P(x, y):
        return (x * S, y * S)

    def line(p0, p1, width, fill):
        d.line([P(*p0), P(*p1)], fill=fill, width=max(1, int(round(width * S))), joint="curve")

    def poly(points, fill, outline=None, width=1):
        pts = [P(*p) for p in points]
        d.polygon(pts, fill=fill)
        if outline:
            d.line(pts + [pts[0]], fill=outline, width=max(1, int(round(width * S))), joint="curve")

    def ellipse(cx, cy, rx, ry, fill=None, outline=None, width=1):
        box = [P(cx - rx, cy - ry), P(cx + rx, cy + ry)]
        d.ellipse(box, fill=fill, outline=outline, width=max(1, int(round(width * S))))

    ax0, ay0 = 13.0, 55.0
    ax1, ay1 = 40.5, 27.5
    ux, uy = (ax1 - ax0), (ay1 - ay0)
    L = math.hypot(ux, uy)
    ux, uy = ux / L, uy / L
    px, py = -uy, ux

    # background aura around the head (drawn first)
    aura = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ad = ImageDraw.Draw(aura, "RGBA")
    for rr, col in [(17, (30, 120, 255, 28)), (14, (40, 160, 255, 42)), (11.5, (90, 215, 255, 55))]:
        ad.ellipse([P(45.0 - rr, 20.0 - rr), P(45.0 + rr, 20.0 + rr)], fill=col)
    aura = aura.filter(ImageFilter.GaussianBlur(radius=2.2 * S))
    img.alpha_composite(aura)
    d = ImageDraw.Draw(img, "RGBA")

    def along(t, off=0.0):
        return (ax0 + ux * L * t + px * off, ay0 + uy * L * t + py * off)

    # shaft: outline, base, mid tone, highlight
    line(along(0.02), along(0.86), 8.2, (7, 10, 34, 255))
    line(along(0.02), along(0.86), 5.8, (26, 36, 86, 255))
    line(along(0.03, -1.1), along(0.85, -1.1), 2.2, (58, 88, 168, 255))
    line(along(0.05, 1.7), along(0.84, 1.7), 1.2, (12, 16, 48, 220))
    line(along(0.08, -1.8), along(0.75, -1.8), 0.9, (126, 177, 255, 190))

    # gold wraps along shaft
    for t in (0.16, 0.30, 0.44, 0.58, 0.72):
        b0 = along(t - 0.018)
        b1 = along(t + 0.018)
        poly([(b0[0] - px * 4.0, b0[1] - py * 4.0), (b1[0] - px * 4.0, b1[1] - py * 4.0),
              (b1[0] + px * 4.0, b1[1] + py * 4.0), (b0[0] + px * 4.0, b0[1] + py * 4.0)],
             (238, 201, 112, 255), outline=(88, 60, 22, 255), width=1.0)
        line((b0[0] - px * 1.2, b0[1] - py * 1.2), (b1[0] - px * 1.2, b1[1] - py * 1.2), 1.1, (255, 242, 184, 255))

    # pommel
    p = along(-0.02)
    poly([(p[0] - ux * 3.6, p[1] - uy * 3.6), (p[0] + px * 3.4, p[1] + py * 3.4),
          (p[0] + ux * 3.0, p[1] + uy * 3.0), (p[0] - px * 3.4, p[1] - py * 3.4)],
         (236, 201, 114, 255), outline=(74, 50, 18, 255), width=1.2)
    ellipse(p[0], p[1], 2.1, 2.1, fill=(64, 204, 255, 255), outline=(8, 24, 70, 255), width=1.0)
    ellipse(p[0] - 0.6, p[1] - 0.6, 0.9, 0.9, fill=(235, 253, 255, 255))

    # head: collar + crescent + orb
    hx, hy = 45.2, 19.6
    c0 = along(0.86)
    poly([(c0[0] - px * 4.8, c0[1] - py * 4.8), (c0[0] + px * 4.8, c0[1] + py * 4.8),
          (hx - px * 6.2 - ux * 1.5, hy - py * 6.2 - uy * 1.5), (hx + px * 6.2 - ux * 1.5, hy + py * 6.2 - uy * 1.5)],
         (238, 203, 118, 255), outline=(80, 54, 18, 255), width=1.3)
    line((c0[0] - px * 2.4, c0[1] - py * 2.4), (hx - px * 3.2 - ux * 1.5, hy - py * 3.2 - uy * 1.5), 1.3, (255, 244, 190, 255))

    R = 10.8
    box = [P(hx - R - 2.0, hy - R - 2.0), P(hx + R + 2.0, hy + R + 2.0)]
    d.arc(box, start=-32, end=212, fill=(72, 48, 16, 255), width=max(1, int(round(7.0 * S))))
    d.arc(box, start=-32, end=212, fill=(233, 193, 102, 255), width=max(1, int(round(5.0 * S))))
    d.arc(box, start=-28, end=210, fill=(255, 231, 157, 255), width=max(1, int(round(2.2 * S))))
    inner_box = [P(hx - R + 1.2, hy - R + 1.2), P(hx + R - 1.2, hy + R - 1.2)]
    d.arc(inner_box, start=20, end=170, fill=(255, 248, 208, 230), width=max(1, int(round(1.0 * S))))

    for ang, ln in [(-58, 12.6), (8, 12.2), (72, 11.6)]:
        a = math.radians(ang)
        bx, by = hx + math.cos(a) * 8.8, hy + math.sin(a) * 8.8
        tx, ty = hx + math.cos(a) * ln, hy + math.sin(a) * ln
        pxr, pyr = -math.sin(a), math.cos(a)
        poly([(bx - pxr * 2.0, by - pyr * 2.0), (tx, ty), (bx + pxr * 2.0, by + pyr * 2.0)],
             (244, 211, 127, 255), outline=(82, 55, 18, 255), width=1.1)
        ellipse(tx, ty, 1.5, 1.5, fill=(255, 242, 190, 255), outline=(96, 66, 22, 255), width=0.8)

    for rr, col in [(11.5, (60, 180, 255, 45)), (9.5, (100, 225, 255, 80)), (8.2, (170, 245, 255, 110))]:
        overlay = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        od = ImageDraw.Draw(overlay, "RGBA")
        od.ellipse([P(hx - rr, hy - rr), P(hx + rr, hy + rr)], fill=col)
        overlay = overlay.filter(ImageFilter.GaussianBlur(radius=1.1 * S))
        img.alpha_composite(overlay)
    d = ImageDraw.Draw(img, "RGBA")

    steps = 26
    for i in range(steps, 0, -1):
        t = i / steps
        rr = 7.6 * t
        if t > 0.72:
            col = (12, 34, 120, 255)
        elif t > 0.48:
            col = (24, 84, 205, 255)
        elif t > 0.26:
            col = (58, 160, 250, 255)
        elif t > 0.12:
            col = (142, 230, 255, 255)
        else:
            col = (245, 254, 255, 255)
        ellipse(hx, hy, rr, rr, fill=col)
    ellipse(hx, hy, 7.6, 7.6, outline=(8, 22, 76, 255), width=1.4)
    ellipse(hx - 2.5, hy - 2.8, 2.0, 1.4, fill=(255, 255, 255, 235))
    ellipse(hx + 2.8, hy + 2.4, 1.2, 1.2, fill=(190, 245, 255, 190))
    sx, sy = hx - 0.6, hy - 0.4
    line((sx - 3.6, sy), (sx + 3.6, sy), 1.0, (255, 255, 255, 230))
    line((sx, sy - 3.6), (sx, sy + 3.6), 1.0, (255, 255, 255, 230))
    line((sx - 2.2, sy - 2.2), (sx + 2.2, sy + 2.2), 0.7, (220, 250, 255, 180))
    line((sx - 2.2, sy + 2.2), (sx + 2.2, sy - 2.2), 0.7, (220, 250, 255, 180))
    d.arc([P(hx - 8.8, hy - 3.2), P(hx + 8.8, hy + 3.2)], start=188, end=352, fill=(250, 222, 148, 235), width=max(1, int(round(1.3 * S))))

    def sparkle(cx, cy, r, col):
        line((cx - r, cy), (cx + r, cy), 1.2, col)
        line((cx, cy - r), (cx, cy + r), 1.2, col)
        line((cx - r * 0.55, cy - r * 0.55), (cx + r * 0.55, cy + r * 0.55), 0.8, col)
        line((cx - r * 0.55, cy + r * 0.55), (cx + r * 0.55, cy - r * 0.55), 0.8, col)
        ellipse(cx, cy, r * 0.25, r * 0.25, fill=(255, 255, 255, 255))

    sparkle(54.5, 10.5, 3.4, (255, 240, 180, 255))
    sparkle(31.5, 22.0, 2.4, (160, 235, 255, 255))
    sparkle(56.0, 31.5, 2.0, (190, 245, 255, 235))
    sparkle(22.0, 38.5, 1.5, (255, 236, 172, 220))
    sparkle(49.0, 4.8, 1.4, (210, 248, 255, 220))

    for ang0, rad, col in [(210, 12.5, (110, 220, 255, 170)), (320, 11.8, (130, 230, 255, 150))]:
        pts = []
        for k in range(14):
            a = math.radians(ang0 + k * 7.5)
            r2 = rad + 2.0 * math.sin(k * 0.55)
            pts.append(P(hx + math.cos(a) * r2, hy + math.sin(a) * r2 * 0.82))
        d.line(pts, fill=col, width=max(1, int(round(1.1 * S))), joint="curve")

    return img


def make_item_and_icon():
    big = draw_scepter_base(512)
    item = big.resize((64, 64), Image.LANCZOS)
    item.save(os.path.join(RES, "textures", "item", "starfall_scepter.png"))

    # 512 x 512 icon (CurseForge requires >= 400 x 400, Modrinth recommends 512 x 512).
    size = 512
    X, Y = grid(size)
    r = np.sqrt(X * X + Y * Y)
    th = np.arctan2(Y, X)
    n = fbm(X * 2.2 + 4, Y * 2.2 + 9, seed=301, octaves=4)
    glow = np.exp(-((r + (n - 0.5) * 0.2) * 1.8) ** 2)
    ring = np.exp(-((r - 0.62 + (n - 0.5) * 0.05) / 0.10) ** 2)
    bg = np.zeros((size, size, 4), dtype=np.float64)
    base = lerp_color(np.clip(r, 0, 1), [
        (0.0, (0.035, 0.10, 0.36)),
        (0.45, (0.02, 0.05, 0.22)),
        (0.85, (0.008, 0.012, 0.07)),
        (1.0, (0.004, 0.006, 0.03)),
    ])
    swirl = 0.5 + 0.5 * np.sin(th * 9.0 + 6.0 * r + n * 5.0)
    bg[..., :3] = np.clip(
        base
        + np.array([0.08, 0.34, 0.75]) * (ring * (0.35 + 0.5 * swirl) * 0.65)[..., None]
        + np.array([0.1, 0.3, 0.6]) * (glow * 0.25)[..., None],
        0, 1)
    mask = 1.0 - smoothstep(0.92, 0.99, np.maximum(np.abs(X), np.abs(Y)))
    bg[..., 3] = mask
    icon = to_image(bg)
    sc = big.resize((448, 448), Image.LANCZOS)
    icon.alpha_composite(sc, (32, 32))
    d = ImageDraw.Draw(icon, "RGBA")
    for (cx, cy, rr, col) in [(424, 72, 20, (255, 244, 190, 255)), (80, 88, 12, (180, 240, 255, 255)), (432, 384, 12, (255, 238, 170, 230))]:
        d.line([(cx - rr, cy), (cx + rr, cy)], fill=col, width=4)
        d.line([(cx, cy - rr), (cx, cy + rr)], fill=col, width=4)
    icon.save(os.path.join(RES, "icon.png"))


def main():
    atlas = build_atlas()
    atlas.save(os.path.join(RES, "textures", "effect", "starfall_atlas.png"))
    make_vignette().save(os.path.join(RES, "textures", "gui", "vignette.png"))
    make_item_and_icon()
    preview_dir = os.path.join(ROOT, "tools", "preview")
    os.makedirs(preview_dir, exist_ok=True)
    atlas.resize((1024, 512), Image.LANCZOS).save(os.path.join(preview_dir, "atlas_preview.png"))
    Image.open(os.path.join(RES, "textures", "item", "starfall_scepter.png")).resize((512, 512), Image.NEAREST).save(os.path.join(preview_dir, "scepter_preview.png"))
    Image.open(os.path.join(RES, "icon.png")).resize((512, 512), Image.NEAREST).save(os.path.join(preview_dir, "icon_preview.png"))
    print("textures generated")


if __name__ == "__main__":
    main()
