#!/usr/bin/env python3
"""Draws the debug build's test picture (app/src/debug/res/drawable-nodpi/backdrop_detail.jpg): a made-up city at
dusk, all straight edges, lit windows and bright signs, so that glass differences (blur or none, how far the rim
bends, colour lift, tint) show in CI's pictures. Made here from nothing (no photo); the same every run (seed 7).

    python3 -I scripts/make-test-backdrop.py app/src/debug/res/drawable-nodpi/backdrop_detail.jpg
"""
import random
import sys

from PIL import Image, ImageDraw, ImageFilter

W, H = 1920, 1080


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def main(out):
    rnd = random.Random(7)
    img = Image.new('RGB', (W, H))
    d = ImageDraw.Draw(img)
    # sky: deep blue at the top, violet, then a warm band low down
    stops = [(0.0, (12, 18, 52)), (0.35, (58, 34, 96)), (0.62, (196, 86, 92)), (0.75, (250, 170, 90)), (1.0, (40, 20, 40))]
    for y in range(H):
        t = y / (H - 1)
        for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
            if t0 <= t <= t1:
                d.line([(0, y), (W, y)], fill=lerp(c0, c1, (t - t0) / (t1 - t0)))
                break
    # stars, crisp
    for _ in range(900):
        x, y = rnd.randrange(W), rnd.randrange(int(H * 0.5))
        v = rnd.randrange(150, 256)
        d.point((x, y), fill=(v, v, min(255, v + 20)))
    # a striped band of light across the top third: hard edges for the lens to bend
    for i in range(0, W, 64):
        d.polygon([(i, 0), (i + 22, 0), (i - 160 + 22, 300), (i - 160, 300)], fill=(90, 70, 150))
    # towers, some to the very top, with lit windows
    x = -20
    while x < W:
        w = rnd.randrange(70, 190)
        top = rnd.choice([rnd.randrange(-40, 60), rnd.randrange(120, 420), rnd.randrange(300, 620)])
        body = rnd.choice([(28, 32, 52), (36, 40, 66), (22, 26, 40), (46, 44, 70)])
        d.rectangle([x, top, x + w, H], fill=body)
        d.rectangle([x, top, x + 3, H], fill=lerp(body, (255, 255, 255), 0.25))
        lit = rnd.choice([(255, 214, 120), (210, 235, 255), (120, 240, 255), (255, 150, 220)])
        for wy in range(max(top, 0) + 10, H - 120, 18):
            for wx in range(x + 10, x + w - 12, 16):
                if rnd.random() < 0.55:
                    d.rectangle([wx, wy, wx + 7, wy + 9], fill=lit if rnd.random() < 0.85 else (255, 255, 255))
        # a sign on some towers, in strong colours
        if rnd.random() < 0.6:
            sy = rnd.randrange(max(top, 0) + 30, max(top, 0) + 260)
            col = rnd.choice([(255, 40, 80), (40, 220, 255), (80, 255, 120), (255, 200, 0), (200, 80, 255)])
            d.rectangle([x + 8, sy, x + w - 8, sy + 26], fill=col)
            d.rectangle([x + 14, sy + 8, x + w - 14, sy + 18], fill=(255, 255, 255))
        x += w + rnd.randrange(4, 30)
    # cables: thin diagonals
    for k in range(6):
        y0 = 40 + k * 26
        d.line([(0, y0), (W, y0 + 200)], fill=(230, 230, 255), width=2)
    # water below: a dark, softened reflection, quieter so the Spotlight's words stay readable
    water = img.crop((0, 0, W, H - 820)).transpose(Image.FLIP_TOP_BOTTOM).resize((W, 260))
    water = water.filter(ImageFilter.GaussianBlur(3))
    shade = Image.new('RGB', water.size, (10, 12, 26))
    img.paste(Image.blend(water, shade, 0.55), (0, H - 260))
    img.save(out, quality=92, optimize=True)


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else 'backdrop_detail.jpg')
