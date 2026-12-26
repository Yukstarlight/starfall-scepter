# -*- coding: utf-8 -*-
"""Generate CurseForge listing artwork from the mod's real assets.

Outputs (into build/curseforge-assets, which is git-ignored):
  icon-512.png
  gallery/banner.png            - promotional banner (actual sky texture render + mod icon)
  gallery/sky-dome-360.png      - the actual flat 360-degree sky texture with a caption
  gallery/items-bosses.png      - actual item icons and boss entity textures with labels
"""
import math
import os
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, 'src', 'main', 'resources', 'assets', 'starfall')
OUT = os.path.join(ROOT, 'build', 'curseforge-assets')
GALLERY = os.path.join(OUT, 'gallery')
WIN_FONTS = os.path.join(os.environ.get('WINDIR', r'C:\Windows'), 'Fonts')
FONT_BOLD = os.path.join(WIN_FONTS, 'segoeuib.ttf')
FONT_REG = os.path.join(WIN_FONTS, 'segoeui.ttf')
FONT_CN = os.path.join(WIN_FONTS, 'msyhbd.ttc')
if not os.path.exists(FONT_BOLD):
    FONT_BOLD = os.path.join(WIN_FONTS, 'arialbd.ttf')
if not os.path.exists(FONT_REG):
    FONT_REG = os.path.join(WIN_FONTS, 'arial.ttf')


def font(path, size):
    return ImageFont.truetype(path, size)


def render_sky_view(dome_img, vw, vh, yaw_deg, pitch_deg, fov=85.0):
    px = np.asarray(dome_img.convert('RGB'), dtype=np.float32) / 255.0
    h, w = px.shape[:2]
    t = math.tan(math.radians(fov) / 2.0)
    aspect = vw / vh
    xs = ((np.arange(vw, dtype=np.float32) + 0.5) / vw * 2.0 - 1.0) * aspect * t
    ys = (1.0 - (np.arange(vh, dtype=np.float32) + 0.5) / vh * 2.0) * t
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
    return Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8))


def make_icon():
    src = Image.open(os.path.join(ASSETS, 'icon.png')).convert('RGBA')
    src = src.resize((512, 512), Image.LANCZOS)
    src.save(os.path.join(OUT, 'icon-512.png'))


def make_banner(dome_img):
    W, H = 1280, 720
    bg = render_sky_view(dome_img, W, H, 0.0, 12.0).convert('RGBA')
    # Left-to-right dark gradient so the text stays readable without hiding the painting.
    grad = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    gp = grad.load()
    for x in range(W):
        a = max(0.0, 1.0 - x / (W * 0.72))
        a = min(0.86, a ** 1.15 * 0.9)
        for y in range(H):
            gp[x, y] = (3, 6, 24, int(255 * a))
    bg.alpha_composite(grad)

    # Icon with soft glow on the right.
    icon = Image.open(os.path.join(OUT, 'icon-512.png')).convert('RGBA').resize((470, 470), Image.LANCZOS)
    glow = icon.filter(ImageFilter.GaussianBlur(26))
    glow_a = glow.split()[3].point(lambda v: int(v * 0.55))
    glow.putalpha(glow_a)
    ix, iy = W - 470 - 48, (H - 470) // 2 - 8
    bg.alpha_composite(glow, (ix, iy))
    bg.alpha_composite(icon, (ix, iy))

    d = ImageDraw.Draw(bg)
    x = 64
    d.text((x, 92), 'STARFALL SCEPTER', font=font(FONT_BOLD, 64), fill=(255, 244, 214, 255))
    d.text((x, 168), '星临权杖', font=font(FONT_CN, 58), fill=(140, 220, 255, 255))
    d.line([(x, 250), (x + 520, 250)], fill=(120, 190, 255, 180), width=3)
    d.text((x, 276), 'A 3D Van Gogh Starry Night scepter for Minecraft 26.3 · Fabric',
           font=font(FONT_REG, 25), fill=(224, 236, 255, 255))
    lines = [
        '13 Abyssal Eyes crown · permanent flight & invincibility',
        '360° 3D Starry Night sky drawn in-game from Van Gogh brushwork',
        '1500 damage + 1500×1500 block finale that erases even bedrock',
        '2 Overworld bosses · rare drops · new crafting chain',
    ]
    y = 340
    for line in lines:
        d.ellipse([x, y + 9, x + 9, y + 18], fill=(120, 200, 255, 255))
        d.text((x + 22, y), line, font=font(FONT_REG, 22), fill=(236, 243, 255, 255))
        y += 40

    # Bottom caption strip.
    d.rectangle([0, H - 42, W, H], fill=(3, 6, 22, 205))
    d.text((18, H - 31),
           'Promotional artwork rendered from the mod\'s own 360° sky texture and icon. Sky: collage of Van Gogh\'s "The Starry Night" (1889, public domain). Not an in-game screenshot.',
           font=font(FONT_REG, 14), fill=(178, 192, 220, 255))
    bg.convert('RGB').save(os.path.join(GALLERY, 'banner.png'), optimize=True)


def make_sky_dome(dome_img):
    W = 1600
    img = dome_img.convert('RGB').resize((W, W // 2), Image.LANCZOS)
    cap = 64
    out = Image.new('RGB', (W, W // 2 + cap), (4, 8, 26))
    out.paste(img, (0, 0))
    d = ImageDraw.Draw(out)
    d.text((20, W // 2 + 12),
           'The mod\'s actual 4096×2048 equirectangular sky texture — drawn in-game as a 360° 3D dome around the player (not a screenshot).',
           font=font(FONT_REG, 19), fill=(210, 224, 248))
    d.text((20, W // 2 + 36),
           'Collage built from Vincent van Gogh\'s "The Starry Night" (1889, public domain).',
           font=font(FONT_REG, 17), fill=(168, 184, 214))
    out.save(os.path.join(GALLERY, 'sky-dome-360.png'), optimize=True)


def make_items_bosses(dome_img):
    W, H = 1280, 720
    bg = render_sky_view(dome_img, W, H, 180.0, 35.0).convert('RGBA')
    bg = bg.filter(ImageFilter.GaussianBlur(14))
    overlay = Image.new('RGBA', (W, H), (4, 8, 26, 200))
    bg.alpha_composite(overlay)
    d = ImageDraw.Draw(bg)
    d.text((48, 24), 'ITEMS & BOSSES', font=font(FONT_BOLD, 42), fill=(255, 244, 214, 255))
    d.text((50, 78), 'Actual mod assets: item icons and boss entity textures (not an in-game screenshot).',
           font=font(FONT_REG, 18), fill=(190, 206, 236, 255))

    # --- items row
    items = [
        ('starfall_scepter.png', 150, 'Starfall Scepter', '星临权杖'),
        ('finality_core.png', 104, 'Finality Core', '终焉核心'),
        ('infinite_energy.png', 104, 'Infinite Energy', '无尽能源'),
        ('command_ingot.png', 104, 'Command Ingot', '命令锭'),
    ]
    col_w = 220
    start_x = (W - col_w * len(items)) // 2 + 10
    icon_cy = 212
    for i, (name, sz, en, cn) in enumerate(items):
        cx = start_x + i * col_w + col_w // 2
        im = Image.open(os.path.join(ASSETS, 'textures', 'item', name)).convert('RGBA')
        im = im.resize((sz, sz), Image.LANCZOS)
        bg.alpha_composite(im, (cx - sz // 2, icon_cy - sz // 2))
        f1 = font(FONT_BOLD, 18)
        f2 = font(FONT_CN, 17)
        w1 = d.textlength(en, font=f1)
        d.text((cx - w1 / 2, 300), en, font=f1, fill=(240, 246, 255, 255))
        w2 = d.textlength(cn, font=f2)
        d.text((cx - w2 / 2, 326), cn, font=f2, fill=(140, 210, 255, 255))

    d.line([(60, 376), (W - 60, 376)], fill=(110, 160, 230, 120), width=2)

    # --- bosses row: two cards, texture above, caption below
    cards = [
        (44, 'abyssal_behemoth.png', 'Abyssal Behemoth', '深渊巨兽', '480 HP · 22 melee damage · rare night spawn in the Overworld'),
        (656, 'final_watcher.png', 'Final Watcher', '终焉守望者', '320 HP · 14 gaze damage · orbits, kites and swipes in melee'),
    ]
    card_y, card_h, card_w = 396, 268, 580
    for cx0, name, en, cn, desc in cards:
        d.rounded_rectangle([cx0, card_y, cx0 + card_w, card_y + card_h], radius=14,
                            fill=(9, 16, 44, 215), outline=(90, 140, 220, 160), width=2)
        im = Image.open(os.path.join(ASSETS, 'textures', 'entity', name)).convert('RGBA')
        im = im.resize((int(im.width * 1.25), int(im.height * 1.25)), Image.LANCZOS)
        ix = cx0 + (card_w - im.width) // 2
        bg.alpha_composite(im, (ix, card_y + 10))
        f1 = font(FONT_BOLD, 20)
        fcn = font(FONT_CN, 19)
        fsep = font(FONT_REG, 20)
        f2 = font(FONT_REG, 15)
        w_en = d.textlength(en, font=f1)
        w_sep = d.textlength('  ·  ', font=fsep)
        w_cn = d.textlength(cn, font=fcn)
        tx = cx0 + (card_w - (w_en + w_sep + w_cn)) / 2
        d.text((tx, card_y + 180), en, font=f1, fill=(240, 246, 255, 255))
        d.text((tx + w_en, card_y + 180), '  ·  ', font=fsep, fill=(150, 180, 230, 255))
        d.text((tx + w_en + w_sep, card_y + 181), cn, font=fcn, fill=(140, 210, 255, 255))
        w2 = d.textlength(desc, font=f2)
        d.text((cx0 + (card_w - w2) / 2, card_y + 214), desc, font=f2, fill=(186, 204, 236, 255))

    d.rectangle([0, H - 36, W, H], fill=(3, 6, 22, 215))
    d.text((16, H - 27),
           'All graphics are procedurally generated assets of this mod (entity textures shown as flat maps).',
           font=font(FONT_REG, 15), fill=(178, 192, 220, 255))
    bg.convert('RGB').save(os.path.join(GALLERY, 'items-bosses.png'), optimize=True)


def main():
    os.makedirs(GALLERY, exist_ok=True)
    make_icon()
    dome = Image.open(os.path.join(ASSETS, 'textures', 'effect', 'starry_dome.png'))
    make_banner(dome)
    make_sky_dome(dome)
    make_items_bosses(dome)
    for n in ['icon-512.png', 'gallery/banner.png', 'gallery/sky-dome-360.png', 'gallery/items-bosses.png']:
        p = os.path.join(OUT, n)
        print(n, os.path.getsize(p) // 1024, 'KiB', Image.open(p).size)


if __name__ == '__main__':
    main()
