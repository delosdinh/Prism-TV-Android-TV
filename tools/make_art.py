#!/usr/bin/env python3
"""Made-up backdrops for Home's placeholder Spotlight and the look previews (app/src/main/res/drawable-nodpi).

Plain shapes drawn here, so the public repository holds no one else's pictures: a sky, a soft sun or aurora,
layered hills and their reflection. Run from the repository's root: python3 tools/make_art.py (needs Pillow, numpy).
"""
import os

import numpy as np
from PIL import Image, ImageFilter

W, H = 1920, 1080
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'res', 'drawable-nodpi')

SCENES = {
    # name: sky top, sky horizon, glow colour, glow centre (x, y as parts), hills (far to near), water
    'backdrop_dusk': ((38, 30, 86), (244, 140, 92), (255, 196, 120), (0.62, 0.52),
                      [(122, 72, 120), (82, 46, 96), (44, 26, 62)], (60, 40, 90)),
    'backdrop_coast': ((14, 58, 112), (126, 206, 220), (220, 250, 255), (0.30, 0.40),
                       [(40, 112, 140), (22, 78, 108), (10, 46, 70)], (18, 84, 120)),
    'backdrop_aurora': ((6, 10, 30), (22, 52, 82), (90, 230, 170), (0.48, 0.30),
                        [(26, 44, 70), (16, 28, 48), (8, 14, 26)], (10, 22, 40)),
}


def ridge(x, seed, base, amp):
    rng = np.random.default_rng(seed)
    y = np.full_like(x, base, dtype=np.float32)
    for k in range(1, 7):
        y += amp / k * np.sin(x * (0.002 * k * (1 + rng.random())) + rng.random() * 6.28)
    return y


def scene(name, top, horizon, glow, centre, hills, water):
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    t = np.clip(yy / (H * 0.62), 0, 1)[..., None]
    img = np.array(top, np.float32) * (1 - t) + np.array(horizon, np.float32) * t
    cx, cy = centre[0] * W, centre[1] * H
    d2 = ((xx - cx) / W) ** 2 + ((yy - cy) / H) ** 2
    if name == 'backdrop_aurora':
        # curtains of light: bands that sway across the sky
        band = np.exp(-((yy - (cy + 120 * np.sin(xx / 260.0))) / 110.0) ** 2) * (0.55 + 0.45 * np.sin(xx / 90.0) ** 2)
        img += (np.array(glow, np.float32) - img) * (band * 0.75)[..., None]
        rng = np.random.default_rng(3)
        stars = rng.random((H, W)) > 0.9993
        img[stars & (yy < H * 0.55)] = 235
    else:
        a = np.exp(-d2 / 0.012) * 0.95 + np.exp(-d2 / 0.09) * 0.35
        img += (np.array(glow, np.float32) - img) * a[..., None]
    x = np.arange(W, dtype=np.float32)
    for i, colour in enumerate(hills):
        y = ridge(x, 11 + i * 7 + len(name), H * (0.52 + i * 0.07), 40 + i * 18)
        mask = yy > y[None, :]
        haze = 0.35 - i * 0.12
        c = np.array(colour, np.float32)
        img[mask] = img[mask] * haze + c * (1 - haze)
    # water: the lower part mirrors the sky, darker, with soft ripples
    sea = int(H * 0.80)
    mirror = img[sea - (H - sea):sea][::-1].copy()
    ripple = (np.sin(np.arange(H - sea)[:, None] / 3.0 + xx[sea:] / 40.0) * 6).astype(np.float32)
    img[sea:] = mirror * 0.55 + np.array(water, np.float32) * 0.45 + ripple[..., None]
    rng = np.random.default_rng(7)
    img += rng.normal(0, 1.2, (H, W, 1)).astype(np.float32)
    out = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8), 'RGB').filter(ImageFilter.GaussianBlur(1.2))
    out.save(os.path.join(OUT, name + '.jpg'), quality=86, optimize=True, progressive=True)


if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for n, args in SCENES.items():
        scene(n, *args)
        print('wrote', n)
