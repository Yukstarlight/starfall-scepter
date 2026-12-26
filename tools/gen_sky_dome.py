"""Builds the 360-degree Van Gogh sky-dome texture from the public-domain painting.

The painting (Vincent van Gogh, *The Starry Night*, 1889) is cut into its swirling sky,
ringed stars, crescent moon, hills, village and cypress, and those crops are re-projected
onto a sphere as rotated / mirrored tangent-plane patches (in 15-degree steps, like a
collage), producing a seamless equirectangular sky texture for the 3D dome in Minecraft.

Usage:
    python tools/gen_sky_dome.py [--source tools/starry_night_source.jpg]
"""
import argparse
import math
import os

import numpy as np
from PIL import Image, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_TEXTURE = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'starfall', 'textures', 'effect', 'starry_dome.png')
PREVIEW_DIR = os.path.join(ROOT, 'tools', 'preview')
DOME_W, DOME_H = 4096, 2048
SRC_SCALE = 2.0

# ---------------------------------------------------------------- painting crops (source px, 1280x1014)

TILES = [
    ('swirl', (470, 170, 860, 560)),
    ('topright', (750, 14, 1010, 232)),
    ('leftsky', (16, 70, 188, 360)),
    ('topmid', (330, 14, 690, 240)),
    ('rightlow', (965, 300, 1264, 575)),
    ('starwhite', (330, 400, 660, 660)),
    ('swirl2', (420, 350, 700, 560)),
]
TILE_BY_NAME = {n: b for n, b in TILES}

BIG_SWIRL = (460, 180, 850, 570)
RIGHT_SWIRL = (755, 385, 965, 595)

STARS = {
    'tl': (83, 8, 183, 108),
    'top2': (259, 12, 331, 84),
    'top3': (417, 12, 493, 88),
    'top4': (497, 44, 553, 100),
    'rightup': (682, 36, 794, 148),
    'rightmid': (852, 187, 952, 287),
    'leftmid': (248, 123, 352, 227),
    'leftmid2': (380, 292, 460, 372),
    'farleft': (22, 417, 82, 477),
    'leftlow': (113, 436, 197, 520),
    'whitebig': (372, 457, 532, 617),
}
MOON = (1005, 45, 1249, 289)

HORIZON_CROPS = {
    'village': (540, 560, 1264, 1000),
    'darkhill': (940, 565, 1264, 760),
    'midhills': (500, 640, 950, 790),
    'leftside': (405, 650, 560, 950),
    'houses': (840, 760, 1264, 960),
    'hills2': (380, 660, 560, 950),
}

CYPRESS_BOX = (105, 40, 530, 1005)

# ---------------------------------------------------------------- numpy helpers


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def sample_bilinear(src, fx, fy):
    """Samples src (H, W, C) float32 at float pixel coords, clamped to the image."""
    h, w = src.shape[:2]
    fx = np.clip(fx, 0.0, w - 1.001)
    fy = np.clip(fy, 0.0, h - 1.001)
    x0 = fx.astype(np.int32)
    y0 = fy.astype(np.int32)
    wx = (fx - x0)[..., None]
    wy = (fy - y0)[..., None]
    c = src.shape[2] if src.ndim == 3 else 1
    a = src[y0, x0]
    b = src[y0, x0 + 1]
    c2 = src[y0 + 1, x0]
    d = src[y0 + 1, x0 + 1]
    return (a * (1 - wx) + b * wx) * (1 - wy) + (c2 * (1 - wx) + d * wx) * wy


class Dome:
    def __init__(self, w, h):
        self.w = w
        self.h = h
        az = (np.arange(w, dtype=np.float32) + 0.5) / w * 2.0 * math.pi - math.pi   # -pi..pi, az=atan2(x,z)
        el = (0.5 - (np.arange(h, dtype=np.float32) + 0.5) / h) * math.pi           # +pi/2 .. -pi/2
        self.az1d = az
        self.el1d = el
        ce = np.cos(el)[:, None]
        self.dx = ce * np.sin(az)[None, :]
        self.dy = np.sin(el)[:, None] * np.ones((1, w), dtype=np.float32)
        self.dz = ce * np.cos(az)[None, :]
        self.px = np.zeros((h, w, 3), dtype=np.float32)

    def basis(self, az_deg, el_deg):
        a = math.radians(az_deg)
        e = math.radians(el_deg)
        c = (math.cos(e) * math.sin(a), math.sin(e), math.cos(e) * math.cos(a))
        tx = (math.cos(a), 0.0, -math.sin(a))
        ty = (c[1] * tx[2] - c[2] * tx[1], c[2] * tx[0] - c[0] * tx[2], c[0] * tx[1] - c[1] * tx[0])
        return c, tx, ty

    def patch(self, texture, box, az_deg, el_deg, half_w_deg, rot_deg=0.0, flip_h=False, flip_v=False,
              feather=0.35, disc=False, opacity=1.0, extra_alpha=None, name=''):
        """Re-projects the crop `box` (source px) onto the dome around (az, el)."""
        (cx, cy, cz), tx, ty = self.basis(az_deg, el_deg)
        half_w = math.radians(half_w_deg)
        t_x = math.tan(half_w)
        sx0, sy0, sx1, sy1 = [v * SRC_SCALE for v in box]
        cw = sx1 - sx0
        ch = sy1 - sy0
        aspect = cw / ch
        t_y = t_x / aspect
        half_h = math.atan(t_y)

        # restrict to a generous sub-rectangle of the dome for speed
        az_c = math.radians(az_deg)
        el_c = math.radians(el_deg)
        corner = math.atan(math.hypot(t_x, t_y)) + 0.04
        if abs(el_c) + corner >= math.pi / 2:
            lon_span = math.pi
        else:
            lon_span = min(math.pi, corner / max(0.25, math.cos(min(abs(el_c) + corner, math.pi / 2 - 0.01))) + 0.05)
        lat_span = min(math.pi / 2, corner)
        d_az = (self.az1d - az_c + math.pi) % (2 * math.pi) - math.pi
        cols = np.nonzero(np.abs(d_az) <= lon_span)[0]
        rows = np.nonzero(np.abs(self.el1d - el_c) <= lat_span)[0]
        if cols.size < self.w and lon_span >= math.pi - 1e-6:
            cols = np.arange(self.w)
        if cols.size == 0 or rows.size == 0:
            return
        # handle azimuth wrap: unwrap columns near +-pi to sample the right directions already in grid
        sub_dx = self.dx[np.ix_(rows, cols)]
        sub_dy = self.dy[np.ix_(rows, cols)]
        sub_dz = self.dz[np.ix_(rows, cols)]
        facing = sub_dx * cx + sub_dy * cy + sub_dz * cz
        px = (sub_dx * tx[0] + sub_dy * tx[1] + sub_dz * tx[2]) / np.maximum(facing, 1e-4)
        py = (sub_dx * ty[0] + sub_dy * ty[1] + sub_dz * ty[2]) / np.maximum(facing, 1e-4)

        r = math.radians(rot_deg)
        cr, sr = math.cos(r), math.sin(r)
        qx = px * cr - py * sr
        qy = px * sr + py * cr

        u = qx / t_x * 0.5 + 0.5
        v = 0.5 - qy / t_y * 0.5
        if flip_h:
            u = 1.0 - u
        if flip_v:
            v = 1.0 - v

        inside = (facing > 0.05) & (u >= 0.0) & (u <= 1.0) & (v >= 0.0) & (v <= 1.0)
        edge = np.minimum(np.minimum(u, 1.0 - u), np.minimum(v, 1.0 - v))
        alpha = smoothstep(0.0, feather, edge)
        if disc:
            rr = np.sqrt(((qx / t_x) ** 2 + (qy / t_y) ** 2) * 0.5)
            alpha *= smoothstep(1.0, 1.0 - feather, rr)
        alpha = alpha * inside.astype(np.float32) * opacity

        fx = sx0 + np.clip(u, 0.0, 1.0) * (cw - 1.0)
        fy = sy0 + np.clip(v, 0.0, 1.0) * (ch - 1.0)
        rgb = sample_bilinear(texture, fx, fy)
        if extra_alpha is not None:
            alpha = alpha * sample_bilinear(extra_alpha, fx, fy)[..., 0]
            rgb = rgb[..., :3]
        a3 = alpha[..., None]
        sub = self.px[np.ix_(rows, cols)]
        self.px[np.ix_(rows, cols)] = sub * (1.0 - a3) + rgb * a3

    def fill(self, top_color, horizon_color, bottom_color):
        el = self.el1d[:, None]
        c = np.where(el >= 0.0,
                     horizon_color + (top_color - horizon_color) * np.clip(el / (math.pi / 2), 0.0, 1.0) ** 0.8,
                     horizon_color + (bottom_color - horizon_color) * np.clip(-el / (math.pi / 2), 0, 1) ** 0.55)
        self.px[:] = c[:, None, :]


def make_cypress(rgb_src):
    """Soft darkness matte for the cypress flame, constrained to a hand-shaped region."""
    x0, y0, x1, y1 = [int(v * SRC_SCALE) for v in CYPRESS_BOX]
    arr = rgb_src[y0:y1, x0:x1]
    mx = arr.max(axis=2)
    h, w = mx.shape
    ys = (np.arange(h, dtype=np.float32) + y0) / SRC_SCALE + CYPRESS_BOX[1]
    xs = (np.arange(w, dtype=np.float32) + x0) / SRC_SCALE + CYPRESS_BOX[0]
    ky = np.array([40, 150, 300, 500, 700, 1000], dtype=np.float32)
    kc = np.array([250, 250, 255, 270, 285, 310], dtype=np.float32)
    kh = np.array([22, 42, 68, 100, 145, 205], dtype=np.float32)
    cx = np.interp(ys, ky, kc)[:, None]
    hw = np.interp(ys, ky, kh)[:, None]
    r = np.abs(xs[None, :] - cx) / hw
    roi = np.clip((1.0 - r) / 0.18, 0.0, 1.0)
    a = np.clip((0.34 - mx) / 0.10, 0.0, 1.0)
    a = a * a * (3 - 2 * a) * roi
    am = Image.fromarray((a * 255).astype(np.uint8), 'L').filter(ImageFilter.MaxFilter(3)).filter(ImageFilter.MinFilter(3)).filter(ImageFilter.GaussianBlur(1.4))
    a = np.asarray(am, dtype=np.float32) / 255.0
    # bottom fade so the trunk melts into the horizon
    fade = np.clip((h - 1 - np.arange(h, dtype=np.float32)) / (h * 0.07), 0.0, 1.0)[:, None]
    a = a * fade
    rgba = np.concatenate([arr, a[..., None]], axis=2)
    return rgba, x0, y0, x1, y1


def build_dome(src_rgb):
    dome = Dome(DOME_W, DOME_H)
    src = np.asarray(src_rgb.resize((int(src_rgb.width * SRC_SCALE), int(src_rgb.height * SRC_SCALE)), Image.LANCZOS), dtype=np.float32) / 255.0
    dome.fill(np.array([0.035, 0.075, 0.200], dtype=np.float32),
              np.array([0.060, 0.115, 0.270], dtype=np.float32),
              np.array([0.010, 0.018, 0.042], dtype=np.float32))

    # 1. Sky tiles: rotated / mirrored crops of the painted sky covering the whole upper hemisphere.
    tile_cycle = ['swirl', 'topmid', 'topright', 'starwhite', 'swirl2', 'leftsky', 'rightlow', 'swirl']
    rotations = [15, -15, 0, 30, -30, 15, -15, 45, 0, 15, -30, 30, -15, 15, 0, -45]

    # 1a. Undercoat of large overlapping patches so no flat fill can ever peek through.
    for k in range(8):
        dome.patch(src, TILE_BY_NAME[tile_cycle[k]], k * 45.0, 31.0, 29.0,
                   rot_deg=15 if k % 2 == 0 else -15, flip_h=(k % 2 == 1), feather=0.24)
    for k in range(6):
        dome.patch(src, TILE_BY_NAME[tile_cycle[(k + 2) % 8]], k * 60.0 + 30.0, 66.0, 25.0,
                   rot_deg=-15 if k % 2 == 0 else 30, flip_h=(k % 2 == 1), feather=0.24)

    # 1b. Main collage rings, rotated in 15-degree steps and mirrored alternately.
    ri = 0
    rings = [
        (15.0, 21.0, 10, 0.0),
        (43.0, 20.0, 10, 18.0),
        (67.0, 18.0, 8, 10.0),
    ]
    for el, hw, count, off in rings:
        for k in range(count):
            name = tile_cycle[(k + ri) % len(tile_cycle)]
            box = TILE_BY_NAME[name]
            az = off + k * 360.0 / count
            rot = rotations[(k * 3 + ri) % len(rotations)]
            flip = ((k + ri) % 2 == 1)
            dome.patch(src, box, az, el, hw, rot_deg=rot, flip_h=flip, feather=0.30)
            ri += 1
    # 1c. Tight ascending rings towards the zenith so the pole is covered by gentle close-ups
    #     instead of one hugely magnified crop.
    for el, hw, count, off in [(72.0, 14.0, 10, 0.0), (82.0, 11.0, 8, 22.0), (88.0, 9.0, 6, 10.0)]:
        for k in range(count):
            name = tile_cycle[(k + ri) % len(tile_cycle)]
            box = TILE_BY_NAME[name]
            az = off + k * 360.0 / count
            rot = rotations[(k * 3 + ri * 2) % len(rotations)]
            flip = ((k + ri) % 2 == 1)
            dome.patch(src, box, az, el, hw, rot_deg=rot, flip_h=flip, feather=0.26)
            ri += 1

    # 2. Hero swirls: the two painted spirals, dropped around the sky with rotated copies.
    swirls = [
        (BIG_SWIRL, 0.0, 37.0, 20.0, 0.0, False),
        (BIG_SWIRL, 100.0, 41.0, 20.0, 30.0, True),
        (BIG_SWIRL, -105.0, 39.0, 19.0, -30.0, True),
        (BIG_SWIRL, 172.0, 41.0, 21.0, 15.0, False),
        (RIGHT_SWIRL, 22.0, 29.0, 10.5, 0.0, False),
        (RIGHT_SWIRL, -150.0, 34.0, 10.5, 15.0, True),
        (RIGHT_SWIRL, 62.0, 30.0, 9.5, -15.0, False),
        (RIGHT_SWIRL, 137.0, 27.0, 9.5, 15.0, True),
    ]
    for box, az, el, hw, rot, flip in swirls:
        dome.patch(src, box, az, el, hw, rot_deg=rot, flip_h=flip, feather=0.30, disc=True)

    # 3. Ringed stars with soft circular halos, scattered around the whole dome.
    stars = [
        ('whitebig', -17.0, 20.0, 9.0, 0.0, False),
        ('tl', -27.0, 56.0, 7.2, 15.0, False),
        ('rightup', 12.0, 51.0, 7.2, 0.0, False),
        ('top3', -50.0, 62.0, 5.6, 15.0, True),
        ('leftmid', -41.0, 41.0, 6.6, 15.0, False),
        ('leftmid2', -61.0, 31.0, 5.2, 0.0, False),
        ('rightmid', 41.0, 38.0, 6.2, 15.0, False),
        ('top2', 30.0, 62.0, 5.2, 0.0, False),
        ('top4', 51.0, 52.0, 4.4, -15.0, True),
        ('farleft', -74.0, 25.0, 4.6, 0.0, False),
        ('tl', 76.0, 52.0, 6.6, -15.0, True),
        ('whitebig', 104.0, 30.0, 7.8, 15.0, False),
        ('top2', 128.0, 62.0, 5.2, 15.0, True),
        ('leftmid', 152.0, 42.0, 6.2, 0.0, False),
        ('rightmid', 176.0, 32.0, 5.6, -15.0, True),
        ('top3', -164.0, 56.0, 5.6, 15.0, False),
        ('farleft', -118.0, 46.0, 4.6, 15.0, False),
        ('top4', -146.0, 34.0, 4.4, -15.0, False),
        ('rightup', -95.0, 52.0, 6.6, 30.0, True),
        ('whitebig', -166.0, 23.0, 7.8, 0.0, True),
        ('leftlow', -84.0, 35.0, 5.2, 0.0, False),
        ('leftmid2', 58.0, 24.0, 5.2, 15.0, False),
    ]
    for name, az, el, hw, rot, flip in stars:
        dome.patch(src, STARS[name], az, el, hw, rot_deg=rot, flip_h=flip, feather=0.32, disc=True)

    # 4. The crescent moon with its golden halo, upper right of the showcase view.
    dome.patch(src, MOON, 31.0, 41.0, 12.5, rot_deg=0.0, feather=0.30, disc=True)

    # 5. Painted horizon: ten overlapping strips of hills, village and church along el = 0.
    horizon = ['village', 'midhills', 'darkhill', 'houses', 'village', 'midhills',
               'darkhill', 'houses', 'village', 'midhills', 'darkhill', 'houses']
    for k, name in enumerate(horizon):
        az = k * 30.0
        box = HORIZON_CROPS[name]
        flip = (k % 2 == 1)
        hw = 21.0
        el = -3.0 if name in ('village', 'houses') else -2.0
        dome.patch(src, box, az, el, hw, rot_deg=0.0, flip_h=flip, feather=0.26)

    # 6. Cypresses (matte cutouts) standing on the horizon.
    rgba, x0, y0, x1, y1 = make_cypress(src)
    cy_tex = rgba[..., :3]
    cy_alpha = rgba[..., 3:4].astype(np.float32)

    def cypress(az, el, hw, flip):
        # patch() takes boxes in source px; convert back from upscaled px
        box = (x0 / SRC_SCALE, y0 / SRC_SCALE, x1 / SRC_SCALE, y1 / SRC_SCALE)
        dome_cypress(dome, cy_tex, cy_alpha, box, az, el, hw, flip)

    cypress(-37.0, 24.5, 13.0, False)
    cypress(128.0, 20.0, 10.5, True)
    cypress(-142.0, 15.5, 9.0, False)
    cypress(62.0, 8.5, 5.6, True)
    return dome.px


def dome_cypress(dome, tex, alpha_tex, box, az_deg, el_deg, half_w_deg, flip):
    """Same as Dome.patch but samples a local crop texture with its own alpha matte."""
    (cx, cy, cz), tx, ty = dome.basis(az_deg, el_deg)
    half_w = math.radians(half_w_deg)
    t_x = math.tan(half_w)
    aspect = (box[2] - box[0]) / (box[3] - box[1])
    t_y = t_x / aspect
    half_h = math.atan(t_y)
    az_c, el_c = math.radians(az_deg), math.radians(el_deg)
    corner = math.atan(math.hypot(t_x, t_y)) + 0.03
    lon_span = min(math.pi, corner / max(0.25, math.cos(min(abs(el_c) + corner, math.pi / 2 - 0.01))) + 0.05)
    lat_span = min(math.pi / 2, corner)
    d_az = (dome.az1d - az_c + math.pi) % (2 * math.pi) - math.pi
    cols = np.nonzero(np.abs(d_az) <= lon_span)[0]
    rows = np.nonzero(np.abs(dome.el1d - el_c) <= lat_span)[0]
    if cols.size == 0 or rows.size == 0:
        return
    sub_dx = dome.dx[np.ix_(rows, cols)]
    sub_dy = dome.dy[np.ix_(rows, cols)]
    sub_dz = dome.dz[np.ix_(rows, cols)]
    facing = sub_dx * cx + sub_dy * cy + sub_dz * cz
    px = (sub_dx * tx[0] + sub_dy * tx[1] + sub_dz * tx[2]) / np.maximum(facing, 1e-4)
    py = (sub_dx * ty[0] + sub_dy * ty[1] + sub_dz * ty[2]) / np.maximum(facing, 1e-4)
    u = px / t_x * 0.5 + 0.5
    v = 0.5 - py / t_y * 0.5
    if flip:
        u = 1.0 - u
    inside = (facing > 0.05) & (u >= 0.0) & (u <= 1.0) & (v >= 0.0) & (v <= 1.0)
    edge = np.minimum(np.minimum(u, 1.0 - u), np.minimum(v, 1.0 - v))
    alpha = smoothstep(0.0, 0.05, edge) * inside.astype(np.float32)
    fx = np.clip(u, 0.0, 1.0) * (tex.shape[1] - 1)
    fy = np.clip(v, 0.0, 1.0) * (tex.shape[0] - 1)
    rgb = sample_bilinear(tex, fx, fy)
    alpha = alpha * sample_bilinear(alpha_tex, fx, fy)[..., 0]
    a3 = alpha[..., None]
    sub = dome.px[np.ix_(rows, cols)]
    dome.px[np.ix_(rows, cols)] = sub * (1.0 - a3) + rgb * a3


# ---------------------------------------------------------------- previews


def preview_views(px):
    h, w = px.shape[:2]
    views = [('showcase_yaw0', 0.0, 12.0), ('yaw90', 90.0, 12.0), ('yaw180', 180.0, 12.0), ('yaw270', 270.0, 12.0), ('zenith', 0.0, 78.0)]
    vw, vh, fov = 640, 360, 85.0
    t = math.tan(math.radians(fov) / 2.0)
    aspect = vw / vh
    xs = ((np.arange(vw, dtype=np.float32) + 0.5) / vw * 2.0 - 1.0) * aspect * t
    ys = (1.0 - (np.arange(vh, dtype=np.float32) + 0.5) / vh * 2.0) * t
    for name, yaw_deg, pitch_deg in views:
        yaw = math.radians(yaw_deg)
        pitch = math.radians(pitch_deg)
        f = np.array([math.sin(yaw) * math.cos(pitch), math.sin(pitch), math.cos(yaw) * math.cos(pitch)], dtype=np.float32)
        r = np.array([math.cos(yaw), 0.0, -math.sin(yaw)], dtype=np.float32)
        u = np.cross(f, r)
        d = f[None, None, :] + r[None, None, :] * xs[None, :, None] + u[None, None, :] * ys[:, None, None]
        d /= np.linalg.norm(d, axis=2, keepdims=True)
        az = np.arctan2(d[..., 0], d[..., 2])
        el = np.arcsin(np.clip(d[..., 1], -1, 1))
        fu = ((az / (2 * math.pi) + 0.5) % 1.0) * w - 0.5
        fv = np.clip((0.5 - el / math.pi) * h - 0.5, 0, h - 1.001)
        fu = np.mod(fu, w)
        x0 = np.floor(fu).astype(np.int32)
        y0 = np.floor(fv).astype(np.int32)
        x1 = (x0 + 1) % w
        y1 = np.minimum(y0 + 1, h - 1)
        wx = (fu - np.floor(fu))[..., None]
        wy = (fv - y0)[..., None]
        out = (px[y0, x0] * (1 - wx) + px[y0, x1] * wx) * (1 - wy) + (px[y1, x0] * (1 - wx) + px[y1, x1] * wx) * wy
        Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8)).save(os.path.join(PREVIEW_DIR, 'sky_' + name + '.jpg'), quality=90)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--source', default=os.path.join(ROOT, 'tools', 'starry_night_source.jpg'))
    args = ap.parse_args()
    os.makedirs(PREVIEW_DIR, exist_ok=True)
    src_rgb = Image.open(args.source).convert('RGB')
    px = build_dome(src_rgb)

    # gentle unsharp to restore crisp impasto edges after the 4096-wide composite
    img = Image.fromarray((np.clip(px, 0, 1) * 255).astype(np.uint8))
    img = img.filter(ImageFilter.UnsharpMask(radius=2.0, percent=55, threshold=2))
    img.save(OUT_TEXTURE, optimize=True)
    eq = img.resize((1280, 640), Image.LANCZOS)
    eq.save(os.path.join(PREVIEW_DIR, 'sky_dome_equirect.jpg'), quality=88)
    preview_views(np.asarray(img, dtype=np.float32) / 255.0)
    print('sky dome written:', OUT_TEXTURE, os.path.getsize(OUT_TEXTURE) // 1024, 'KiB')


if __name__ == '__main__':
    main()
