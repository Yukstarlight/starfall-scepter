#!/usr/bin/env python3
"""Generates the new 1.0.0 art: finality core / infinite energy / command ingot / boss spawn eggs
plus the two Overworld boss entity textures (abyssal_behemoth.png, final_watcher.png)."""
import math
import os

import numpy as np
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "src", "main", "resources", "assets", "starfall")
PREVIEW = os.path.join(ROOT, "tools", "preview")
ITEM_DIR = os.path.join(ASSETS, "textures", "item")
ENTITY_DIR = os.path.join(ASSETS, "textures", "entity")


def hash2(ix, iy, seed=0):
    ix = np.asarray(ix, dtype=np.int64)
    iy = np.asarray(iy, dtype=np.int64)
    h = (ix * 374761393 + iy * 668265263 + seed * 1442695041) & 0xFFFFFFFF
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


def fbm(x, y, seed=0, octaves=3, gain=0.55, lac=2.0):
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


def mottle(w, h, c0, c1, scale=0.22, seed=0, octaves=3):
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float64)
    n = fbm(xx * scale, yy * scale, seed, octaves)
    t = np.clip((n - 0.28) / 0.44, 0.0, 1.0)[..., None]
    return np.array(c0)[None, None, :] * (1.0 - t) + np.array(c1)[None, None, :] * t


def save_item(name, rgba):
    os.makedirs(ITEM_DIR, exist_ok=True)
    img = Image.fromarray((np.clip(rgba, 0.0, 1.0) * 255.0 + 0.5).astype(np.uint8), "RGBA")
    img.save(os.path.join(ITEM_DIR, name + ".png"))


# ----------------------------------------------------------------------------- 16x16 item icons


def grid16():
    ys, xs = np.mgrid[0:16, 0:16].astype(np.float64)
    return xs + 0.5, ys + 0.5


def orb_alpha(d, radius):
    return np.clip((radius - d) * 1.6 + 0.5, 0.0, 1.0)


def make_finality_core():
    x, y = grid16()
    dx = x - 8.0
    dy = y - 8.0
    d = np.sqrt(dx * dx + dy * dy)
    a = orb_alpha(d, 6.4)
    ang = np.arctan2(dy, dx)
    col = np.zeros((16, 16, 3))
    # outer abyssal violet shell
    col += np.array([0.16, 0.07, 0.36]) * (1.0 - np.clip(d / 6.4, 0, 1))[..., None]
    col += np.array([0.38, 0.16, 0.72]) * (np.clip(1.0 - d / 6.4, 0, 1) ** 2)[..., None] * 0.8
    # swirling ring
    ring = np.exp(-((d - 4.1) / 0.75) ** 2)
    swirl = 0.6 + 0.4 * np.sin(ang * 3.0 + d * 2.2)
    col += np.array([1.0, 0.78, 0.32]) * (ring * swirl)[..., None] * 0.9
    # glowing core
    core = np.exp(-(d / 1.8) ** 2)
    col = col * (1.0 - core[..., None]) + np.array([1.0, 0.95, 0.72])[None, None, :] * core[..., None]
    col += np.array([0.6, 0.86, 1.0]) * np.exp(-((d - 2.4) / 0.7) ** 2)[..., None] * 0.5
    # sparkles
    for (sx, sy) in [(2, 2), (13, 3), (12, 13), (3, 12)]:
        col[sy, sx] = np.array([1.0, 0.92, 0.65])
        a[sy, sx] = 0.95
    rgba = np.dstack([np.clip(col, 0, 1), a])
    save_item("finality_core", rgba)


def make_infinite_energy():
    x, y = grid16()
    dx = x - 8.0
    dy = y - 8.0
    d = np.sqrt(dx * dx + dy * dy)
    a = orb_alpha(d, 6.6)
    ang = np.arctan2(dy, dx)
    col = np.zeros((16, 16, 3))
    # cyan aura
    col += np.array([0.10, 0.42, 0.72]) * np.clip(1.0 - d / 6.6, 0, 1)[..., None] * 0.9
    col += np.array([0.25, 0.75, 1.0]) * np.exp(-((d - 3.3) / 1.2) ** 2)[..., None] * 0.6
    # eight-point golden starburst
    rays = np.abs(np.cos(ang * 4.0)) ** 10
    ray = rays * np.exp(-((d - 2.0) / 3.4) ** 2) * (d > 1.0)
    col += np.array([1.0, 0.86, 0.45]) * ray[..., None] * 0.95
    # bright white-cyan core
    core = np.exp(-(d / 2.2) ** 2)
    col = col * (1.0 - core[..., None]) + np.array([0.88, 0.98, 1.0])[None, None, :] * core[..., None]
    # orbit sparks
    orbit = np.exp(-((d - 4.9) / 0.55) ** 2) * (0.5 + 0.5 * np.sin(ang * 2.0 + 1.2))
    col += np.array([0.75, 0.95, 1.0]) * orbit[..., None] * 0.7
    rgba = np.dstack([np.clip(col, 0, 1), a])
    save_item("infinite_energy", rgba)


def make_command_ingot():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # ingot body (top face + front face), command-purple metal with dark outline
    outline = (22, 16, 36, 255)
    top = (92, 74, 128, 255)
    top_light = (140, 120, 176, 255)
    front = (62, 48, 92, 255)
    front_dark = (40, 30, 62, 255)

    def poly(points, fill):
        d.polygon(points, fill=fill)

    # silhouette
    poly([(4, 3), (13, 3), (15, 6), (15, 11), (13, 13), (3, 13), (1, 11), (1, 6)], outline)
    poly([(5, 4), (12, 4), (13, 6), (3, 10), (2, 8), (3, 5)], top)
    poly([(5, 4), (12, 4), (11, 5), (4, 8), (3, 6)], top_light)
    poly([(3, 10), (13, 6), (14, 8), (14, 11), (12, 12), (4, 12), (2, 11)], front)
    # command-block orange emblem + dark screen window
    d.rectangle([5, 8, 10, 11], fill=(38, 22, 12, 255))
    d.rectangle([6, 8, 9, 10], fill=(236, 132, 48, 255))
    d.point((7, 9), fill=(255, 214, 120, 255))
    d.point((8, 9), fill=(255, 170, 70, 255))
    d.line([(2, 11), (12, 12)], fill=front_dark)
    img.save(os.path.join(ITEM_DIR, "command_ingot.png"))


def make_spawn_egg(name, base, shade, spots, eye=False):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # egg silhouette rows (x0, x1) per y
    rows = {
        1: (7, 8), 2: (6, 9), 3: (5, 10), 4: (5, 10), 5: (4, 11), 6: (4, 11), 7: (3, 12), 8: (3, 12),
        9: (3, 12), 10: (3, 12), 11: (3, 12), 12: (4, 11), 13: (4, 11), 14: (5, 10), 15: (6, 9)
    }
    for y, (x0, x1) in rows.items():
        for x in range(x0, x1 + 1):
            t = (x - x0) / max(1, (x1 - x0))
            edge = min(x - x0, x1 - x)
            c = shade if edge == 0 else tuple(int(base[k] + (shade[k] - base[k]) * (1.0 - t) * 0.75) for k in range(3))
            d.point((x, y), fill=(c[0], c[1], c[2], 255))
    for (x, y, c) in spots:
        d.point((x, y), fill=(c[0], c[1], c[2], 255))
        if 1 <= x + 1 <= 14:
            d.point((x + 1, y), fill=(c[0], c[1], c[2], 255))
    if eye:
        d.point((7, 7), fill=(255, 240, 180, 255))
        d.point((8, 7), fill=(255, 240, 180, 255))
        d.point((7, 8), fill=(40, 22, 60, 255))
        d.point((8, 8), fill=(40, 22, 60, 255))
    img.save(os.path.join(ITEM_DIR, name + ".png"))



def make_damaged_spawn_egg():
    """A cracked, ashen spawn egg (50% failure result when crafting boss spawn eggs)."""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    rows = {
        1: (7, 8), 2: (6, 9), 3: (5, 10), 4: (5, 10), 5: (4, 11), 6: (4, 11), 7: (3, 12), 8: (3, 12),
        9: (3, 12), 10: (3, 12), 11: (3, 12), 12: (4, 11), 13: (4, 11), 14: (5, 10), 15: (6, 9)
    }
    base, shade, chip = (104, 94, 86), (46, 40, 38), (168, 156, 138)
    for y, (x0, x1) in rows.items():
        for x in range(x0, x1 + 1):
            t = (x - x0) / max(1, (x1 - x0))
            edge = min(x - x0, x1 - x)
            c = shade if edge == 0 else tuple(int(base[k] + (shade[k] - base[k]) * (1.0 - t) * 0.75) for k in range(3))
            d.point((x, y), fill=(c[0], c[1], c[2], 255))
    # A missing chipped corner and a zig-zag crack running down the shell.
    for (x, y) in [(10, 3), (10, 4), (11, 4)]:
        d.point((x, y), fill=(0, 0, 0, 0))
    for (x, y) in [(8, 3), (7, 4), (8, 4), (8, 5), (7, 6), (8, 6), (9, 7), (8, 8), (9, 9), (8, 10), (9, 11), (10, 12), (11, 13)]:
        d.point((x, y), fill=(20, 16, 16, 255))
    d.point((6, 5), fill=chip + (255,))
    d.point((5, 8), fill=chip + (255,))
    d.point((9, 12), fill=(66, 58, 52, 255))
    img.save(os.path.join(ITEM_DIR, "damaged_spawn_egg.png"))


# ----------------------------------------------------------------------------- entity textures

CYAN = (0.35, 0.92, 1.0)
GOLD = (1.0, 0.80, 0.36)
BONE = (0.72, 0.68, 0.54)


def to8(c):
    return tuple(int(max(0, min(1, v)) * 255 + 0.5) for v in c)


def make_abyssal_behemoth():
    W, H = 256, 128
    rgba = np.zeros((H, W, 4), dtype=np.float64)
    base = mottle(W, H, (0.025, 0.04, 0.085), (0.06, 0.10, 0.18), 0.20, 11)
    rgba[..., :3] = base
    rgba[..., 3] = 1.0

    def fill_box(u, v, w, h, d, c0, c1, seed, scale=0.26):
        bw, bh = 2 * (w + d), d + h
        block = mottle(bw, bh, c0, c1, scale, seed)
        rgba[v:v + bh, u:u + bw, :3] = block

    # body: 24 x 20 x 40, texOffs (0, 0) -> 128 x 60
    fill_box(0, 0, 24, 20, 40, (0.045, 0.075, 0.15), (0.11, 0.24, 0.42), 21)
    # head: 20 x 18 x 18, texOffs (0, 64) -> 76 x 36
    fill_box(0, 64, 20, 18, 18, (0.05, 0.08, 0.155), (0.09, 0.19, 0.34), 31, 0.3)
    # jaw: 16 x 6 x 14, texOffs (80, 64) -> 60 x 20
    fill_box(80, 64, 16, 6, 14, (0.04, 0.065, 0.12), (0.075, 0.15, 0.27), 41, 0.32)
    # legs: 10 x 26 x 10, texOffs (144, 0) -> 40 x 36
    fill_box(144, 0, 10, 26, 10, (0.04, 0.065, 0.125), (0.085, 0.175, 0.31), 51, 0.34)
    # feet overlay: 12 x 5 x 12, texOffs (144, 40) -> 48 x 17
    fill_box(144, 40, 12, 5, 12, (0.10, 0.13, 0.18), (0.22, 0.26, 0.31), 61, 0.4)
    # horns: 3 x 11 x 3, texOffs (196, 0) -> 12 x 14
    fill_box(196, 0, 3, 11, 3, (0.36, 0.33, 0.25), (0.72, 0.68, 0.54), 71, 0.5)
    # spines: 4 x 10 x 12, texOffs (210, 0) -> 32 x 22
    fill_box(210, 0, 4, 10, 12, (0.05, 0.10, 0.20), (0.16, 0.40, 0.62), 81, 0.35)
    # tail: 10 x 8 x 26, texOffs (144, 60) -> 72 x 34
    fill_box(144, 60, 10, 8, 26, (0.04, 0.07, 0.135), (0.095, 0.20, 0.36), 91, 0.3)

    # bioluminescent spots along the body's side faces (y 40..60, x 0..128)
    rng = np.random.default_rng(7)
    for _ in range(26):
        sx = int(rng.integers(2, 126))
        sy = int(rng.integers(42, 58))
        if hash2(sx // 3, sy // 3, 5) > 0.35:
            rgba[sy, sx, :3] = CYAN
            rgba[min(H - 1, sy + 1), sx, :3] = (0.16, 0.55, 0.78)
    # glowing spine tip rows
    for x in range(210, 242):
        rgba[0:2, x, :3] = (0.72, 0.96, 1.0)
        rgba[2:5, x, :3] = (0.22, 0.62, 0.86)

    img = Image.fromarray((np.clip(rgba, 0, 1) * 255).astype(np.uint8), "RGBA")
    d = ImageDraw.Draw(img)
    # head front face: u=0,v=64, w=20,h=18,d=18 -> x 18..38, y 82..100
    fx0, fy0 = 18, 82
    d.rectangle([fx0, fy0, fx0 + 19, fy0 + 17], fill=to8((0.035, 0.06, 0.115)) + (255,))
    # brow ridge
    d.rectangle([fx0 + 1, fy0 + 2, fx0 + 18, fy0 + 3], fill=to8((0.02, 0.03, 0.06)) + (255,))
    # eye sockets + glowing eyes
    for ex in (fx0 + 2, fx0 + 12):
        d.rectangle([ex, fy0 + 4, ex + 5, fy0 + 10], fill=to8((0.012, 0.02, 0.04)) + (255,))
        d.rectangle([ex + 1, fy0 + 5, ex + 4, fy0 + 9], fill=to8((0.30, 0.85, 1.0)) + (255,))
        d.rectangle([ex + 2, fy0 + 6, ex + 3, fy0 + 8], fill=to8((0.92, 1.0, 1.0)) + (255,))
    # snout ridge and teeth
    d.line([(fx0 + 8, fy0 + 4), (fx0 + 8, fy0 + 12), (fx0 + 11, fy0 + 12)], fill=to8((0.03, 0.05, 0.09)) + (255,))
    d.rectangle([fx0 + 2, fy0 + 13, fx0 + 17, fy0 + 14], fill=to8((0.015, 0.025, 0.045)) + (255,))
    for tx in range(fx0 + 2, fx0 + 18, 2):
        d.point((tx, fy0 + 15), fill=to8(BONE) + (255,))
        d.point((tx, fy0 + 16), fill=to8((0.55, 0.52, 0.42)) + (255,))
    # jaw front face: u=80,v=64,w=16,h=6,d=14 -> x 94..110, y 78..84
    jx, jy = 94, 78
    d.rectangle([jx, jy, jx + 15, jy + 5], fill=to8((0.045, 0.07, 0.12)) + (255,))
    d.rectangle([jx, jy, jx + 15, jy + 1], fill=to8((0.02, 0.02, 0.03)) + (255,))
    for tx in range(jx + 1, jx + 15, 2):
        d.point((tx, jy + 2), fill=to8(BONE) + (255,))
        d.point((tx, jy + 3), fill=to8((0.58, 0.55, 0.44)) + (255,))
    # leg claws: bottom two rows of the four side-face spans (y 32..35 below v=0,d=10 -> y 10..36)
    for span_x in (144, 154, 164, 174):
        for cx in (span_x + 2, span_x + 5, span_x + 8):
            d.point((cx, 35), fill=to8((0.78, 0.76, 0.66)) + (255,))
            d.point((cx, 34), fill=to8((0.62, 0.60, 0.52)) + (255,))
    img.save(os.path.join(ENTITY_DIR, "abyssal_behemoth.png"))


def make_final_watcher():
    W, H = 256, 128
    rgba = np.zeros((H, W, 4), dtype=np.float64)
    base = mottle(W, H, (0.020, 0.015, 0.050), (0.050, 0.035, 0.110), 0.24, 111)
    rgba[..., :3] = base
    rgba[..., 3] = 1.0

    def fill_box(u, v, w, h, d, c0, c1, seed, scale=0.30):
        bw, bh = 2 * (w + d), d + h
        block = mottle(bw, bh, c0, c1, scale, seed)
        rgba[v:v + bh, u:u + bw, :3] = block

    # robe: 16 x 30 x 14, texOffs (0, 0) -> 60 x 44
    fill_box(0, 0, 16, 30, 14, (0.07, 0.055, 0.17), (0.20, 0.15, 0.42), 121)
    # hood: 14 x 14 x 14, texOffs (64, 0) -> 56 x 28
    fill_box(64, 0, 14, 14, 14, (0.055, 0.04, 0.135), (0.13, 0.10, 0.30), 131, 0.34)
    # eye: 10 x 6 x 3, texOffs (0, 64) -> 26 x 9
    fill_box(0, 64, 10, 6, 3, (0.02, 0.02, 0.04), (0.04, 0.04, 0.07), 141, 0.5)
    # crown spikes: 2 x 11 x 2, texOffs (48, 64) -> 8 x 13
    for y in range(64, 77):
        t = (y - 64) / 12.0
        rgba[y, 48:56, :3] = (0.45 + 0.5 * t, 0.33 + 0.45 * t, 0.14 + 0.22 * t)
    # arms: 4 x 20 x 4, texOffs (64, 40) -> 16 x 24
    fill_box(64, 40, 4, 20, 4, (0.08, 0.06, 0.19), (0.22, 0.16, 0.45), 151, 0.36)
    # tendrils: 3 x 12 x 3, texOffs (96, 40) -> 12 x 15
    fill_box(96, 40, 3, 12, 3, (0.06, 0.045, 0.15), (0.16, 0.11, 0.34), 161, 0.42)

    img = Image.fromarray((np.clip(rgba, 0, 1) * 255).astype(np.uint8), "RGBA")
    d = ImageDraw.Draw(img)
    # gold hem trim along bottom rows of robe's side faces (y = v+d+h-4 .. = 40..43, x 0..59)
    d.rectangle([0, 41, 59, 43], fill=to8((0.78, 0.62, 0.26)) + (255,))
    d.rectangle([0, 40, 59, 40], fill=to8((0.42, 0.30, 0.12)) + (255,))
    # gold cuffs along the bottom of the arm UV blocks (y 62..63)
    d.rectangle([64, 61, 79, 62], fill=to8((0.80, 0.64, 0.28)) + (255,))
    # star specks on the robe cloth region
    for (sx, sy) in [(8, 6), (20, 12), (33, 5), (44, 19), (52, 29), (27, 33), (12, 24), (48, 8)]:
        d.point((sx, sy), fill=to8((0.75, 0.90, 1.0)) + (255,))
    # hood front face: u=64,v=0,w=14,h=14,d=14 -> x 78..92, y 14..28
    hx, hy = 78, 14
    d.rectangle([hx, hy, hx + 13, hy + 13], fill=to8((0.020, 0.022, 0.050)) + (255,))
    d.rectangle([hx, hy, hx + 13, hy + 13], outline=to8((0.62, 0.48, 0.20)) + (255,))
    # inner hood glow
    for yy in range(hy + 3, hy + 11):
        for xx in range(hx + 3, hx + 11):
            if (xx - (hx + 6.5)) ** 2 + (yy - (hy + 6.5)) ** 2 < 18:
                d.point((xx, yy), fill=to8((0.06, 0.10, 0.20)) + (255,))
    # eye front face: u=0,v=64,w=10,h=6,d=3 -> x 3..13, y 67..73 (v+d .. v+d+h => 67..73)
    ex, ey = 3, 67
    d.rectangle([ex, ey, ex + 9, ey + 5], fill=to8((0.015, 0.02, 0.045)) + (255,))
    d.rectangle([ex + 1, ey + 1, ex + 8, ey + 4], fill=to8((0.22, 0.70, 0.95)) + (255,))
    d.rectangle([ex + 2, ey + 1, ex + 7, ey + 4], fill=to8((1.0, 0.82, 0.38)) + (255,))
    d.rectangle([ex + 4, ey + 1, ex + 5, ey + 4], fill=to8((0.06, 0.03, 0.02)) + (255,))
    d.point((ex + 3, ey + 2), fill=to8((1.0, 0.98, 0.85)) + (255,))
    # side faces of the eye box glow softly
    d.rectangle([0, 67, 2, 72], fill=to8((0.12, 0.34, 0.55)) + (255,))
    d.rectangle([14, 67, 25, 72], fill=to8((0.10, 0.26, 0.44)) + (255,))
    img.save(os.path.join(ENTITY_DIR, "final_watcher.png"))


def main():
    os.makedirs(ITEM_DIR, exist_ok=True)
    os.makedirs(ENTITY_DIR, exist_ok=True)
    os.makedirs(PREVIEW, exist_ok=True)
    make_finality_core()
    make_infinite_energy()
    make_command_ingot()
    make_spawn_egg("abyssal_behemoth_spawn_egg", (14, 26, 54), (4, 8, 20),
                   [(5, 5, (80, 210, 250)), (10, 7, (80, 210, 250)), (6, 10, (40, 120, 190)), (9, 12, (80, 210, 250)), (11, 4, (40, 120, 190))])
    make_damaged_spawn_egg()
    make_spawn_egg("final_watcher_spawn_egg", (46, 22, 84), (16, 8, 34),
                   [(5, 5, (255, 205, 100)), (10, 8, (255, 205, 100)), (4, 10, (150, 110, 220)), (10, 12, (255, 205, 100)), (7, 3, (150, 110, 220))], eye=True)
    make_abyssal_behemoth()
    make_final_watcher()

    # preview sheet for quick inspection
    names = ["finality_core", "infinite_energy", "command_ingot", "abyssal_behemoth_spawn_egg", "final_watcher_spawn_egg", "damaged_spawn_egg"]
    sheet = Image.new("RGBA", (len(names) * 132, 132), (30, 30, 36, 255))
    for i, n in enumerate(names):
        im = Image.open(os.path.join(ITEM_DIR, n + ".png")).resize((128, 128), Image.NEAREST)
        sheet.alpha_composite(im, (i * 132 + 2, 2))
    sheet.save(os.path.join(PREVIEW, "extra_items.png"))
    Image.open(os.path.join(ENTITY_DIR, "abyssal_behemoth.png")).resize((512, 256), Image.NEAREST).save(os.path.join(PREVIEW, "abyssal_behemoth_tex.png"))
    Image.open(os.path.join(ENTITY_DIR, "final_watcher.png")).resize((512, 256), Image.NEAREST).save(os.path.join(PREVIEW, "final_watcher_tex.png"))
    print("extra assets written")


if __name__ == "__main__":
    main()
