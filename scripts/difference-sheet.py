#!/usr/bin/env python3
"""Builds the sheet of launcher-vs-skin differences from CI's emulator pictures (screenshots/<branch>/api34): one page
per difference, A (Prism TV Launcher) beside B (the Kodi skin), each cut from the same spot of two pictures that differ
only in that choice and enlarged, with a line on what each side does. Writes page-NN.png and one PDF.

    python3 -I scripts/difference-sheet.py <shots dir> <out dir> [--now SETTING=SIDE ...]

The texts follow core/.../looks/DesignChoices.kt (DesignChoice) and the design samples (SamplesModel).
"""
import os
import sys
import textwrap

from PIL import Image, ImageDraw, ImageFont

FONT_DIR = '/usr/share/fonts/opentype/inter'
BG = (21, 22, 28)
CARD = (32, 34, 42)
INK = (245, 245, 247)
SOFT = (170, 174, 186)
BLUE = (10, 132, 255)
GREEN = (52, 199, 89)
W = 1920
COL = 900
GAP = 40
SIDE = (W - 2 * COL - GAP) // 2


def font(weight, size):
    return ImageFont.truetype(os.path.join(FONT_DIR, 'Inter-%s.otf' % weight), size)


# 1080p boxes on the emulator's pictures, and how much each is enlarged
BAR_MID = ((366, 66, 826, 176), 2.0)      # Movies, TV Shows, Discover on the hub bar, over the test city
BAR_END = ((136, 68, 436, 174), 3.0)      # the bar's rounded left end
ROWS = ((900, 236, 1840, 700), 0.96)      # a Settings page's rows (System tab)
SWITCH = ((1560, 350, 1840, 570), 2.5)    # two switches: on (focused row) and off
PANEL_A = ((100, 266, 920, 718), 1.1)     # a design sample's A panel (inside its frame)
PANEL_B = ((1000, 266, 1820, 718), 1.1)   # and its B panel

# (number, title, app now ('A' / 'B' / 'A, your pick'), A line, B line, rows)
# a row: (label or None, A picture, B picture, box)  -- pictures are file names without .png
ITEMS = [
    (1, 'Liquid Glass tint', 'B',
     'A light veil of the colour (on the bar 16 to 22 %). Clear Liquid keeps 60 % of it, so the two Liquid steps '
     'always look different, Clear Glass too.',
     'The skin\'s smoky tint (on the bar 27 to 41 %); Liquid is 1.5 times Clear Liquid. With Clear Glass there is no '
     'tint at all, so Clear Liquid and Liquid look the same (what you noticed).',
     [('Clear Liquid Glass, Material colour Clear Glass', 'choice-liquid-tint-glass_clear-clear-launcher', 'choice-liquid-tint-glass_clear-clear-skin', BAR_MID),
      ('Liquid Glass, Clear Glass', 'choice-liquid-tint-glass-clear-launcher', 'choice-liquid-tint-glass-clear-skin', BAR_MID),
      ('Clear Liquid Glass, Material colour Balanced', 'choice-liquid-tint-glass_clear-bal-launcher', 'choice-liquid-tint-glass_clear-bal-skin', BAR_MID),
      ('Liquid Glass, Balanced', 'choice-liquid-tint-glass-bal-launcher', 'choice-liquid-tint-glass-bal-skin', BAR_MID)]),
    (2, 'Inside Liquid Glass', 'B',
     'Sharp: what is behind the bar stays clear, bent only near the rim, like a lens.',
     'Blurred: what is behind the bar is softened, and bent near the rim.',
     [('Liquid Glass, Clear Glass', 'choice-liquid-inside-launcher', 'choice-liquid-inside-skin', BAR_MID),
      ('The bar\'s end, closer', 'choice-liquid-inside-launcher', 'choice-liquid-inside-skin', BAR_END)]),
    (3, 'How far Liquid Glass bends', 'B',
     'A deep lens: the bend runs up to 16 dp into the glass and pulls in what lies up to 22 dp outside it; colours '
     '45 % livelier.',
     'A shallow lens: the bend runs a fifth of the bar\'s height in; colours 22 % livelier.',
     [('The bar\'s end, closer (inside sharp in both, so the bend shows)', 'choice-liquid-lens-launcher', 'choice-liquid-lens-skin', BAR_END),
      ('Along the bar', 'choice-liquid-lens-launcher', 'choice-liquid-lens-skin', BAR_MID)]),
    (4, 'Liquid Glass rim', 'A (since the start)',
     'An edge light all round, brightest at the top left and the bottom right, and a sheen over the top.',
     'The skin\'s older border, the one you kept in Kodi: a thin light line, brightest along the top, a soft sheen and '
     'a slight shade at the foot.',
     [('The bar\'s end, closer', 'choice-liquid-rim-launcher', 'choice-liquid-rim-skin', BAR_END),
      ('Along the bar', 'choice-liquid-rim-launcher', 'choice-liquid-rim-skin', BAR_MID)]),
    (5, 'Frosted Glass tint', 'B (with your pick for Clear Frosted in Clear Glass)',
     'The launcher\'s frost: its glass colour at 55 % on the bar (72 % on buttons); Clear Frosted keeps 70 % of it, '
     'and Clear Glass 72 % again.',
     'The skin\'s frost: our colours at 80 %; Clear Frosted at about 60 %. With Clear Glass, Clear Frosted is the dark '
     '28 % you chose today.',
     [('Clear Frosted Glass, Clear Glass', 'choice-frosted-tint-classic_clear-clear-launcher', 'choice-frosted-tint-classic_clear-clear-skin', BAR_MID),
      ('Frosted Glass, Clear Glass', 'choice-frosted-tint-classic-clear-launcher', 'choice-frosted-tint-classic-clear-skin', BAR_MID),
      ('Clear Frosted Glass, Balanced', 'choice-frosted-tint-classic_clear-bal-launcher', 'choice-frosted-tint-classic_clear-bal-skin', BAR_MID),
      ('Frosted Glass, Balanced', 'choice-frosted-tint-classic-bal-launcher', 'choice-frosted-tint-classic-bal-skin', BAR_MID)]),
    (6, 'Frosted Glass rim', 'A (your pick today)',
     'A 1 dp white edge, 16 % at the top left fading to 6 %, and a sheen over the top.',
     'The skin\'s ring: a firmer edge in the glass\'s edge colour, brightest along the top, and a soft sheen.',
     [('Frosted Glass, Balanced: the bar\'s end, closer', 'choice-frosted-rim-launcher', 'choice-frosted-rim-skin', BAR_END),
      ('Along the bar', 'choice-frosted-rim-launcher', 'choice-frosted-rim-skin', BAR_MID)]),
    (7, 'Opaque', 'B',
     'Fully solid, in the System colour\'s glass colour, Clear Glass too.',
     'Nearly solid (94 to 95 %); with Clear Glass a dark glass at 55 %, so a little still shows through.',
     [('Opaque, Clear Glass', 'choice-opaque-clear-launcher', 'choice-opaque-clear-skin', BAR_MID),
      ('Opaque, Balanced', 'choice-opaque-bal-launcher', 'choice-opaque-bal-skin', BAR_MID)]),
    (8, 'Switches', 'B',
     'A larger switch (46 x 28 dp), blue when on (violet in Balanced).',
     'A small switch (34 x 16 dp), green when on, as on Apple TV.',
     [('Balanced: on and off', 'choice-settings-switch-balanced-launcher', 'choice-settings-switch-balanced-skin', SWITCH),
      ('Light', 'choice-settings-switch-light-launcher', 'choice-settings-switch-light-skin', SWITCH)]),
    (9, 'Settings rows at rest', 'B',
     'A fuller fill (62 % in Light, 46 % in Balanced and Dark) with a white rim.',
     'A lighter fill (50 % Light, 42 % Balanced, 50 % Dark), a faint rim in Dark only.',
     [('Balanced (the top row has the focus)', 'choice-settings-row_idle-balanced-launcher', 'choice-settings-row_idle-balanced-skin', ROWS),
      ('Light', 'choice-settings-row_idle-light-launcher', 'choice-settings-row_idle-light-skin', ROWS)]),
    (10, 'Settings background', 'B',
     'Always the Home picture blurred: High (shown; the launcher starts on it), Medium or Low.',
     'Plain by default (the page\'s own colour), or the Home picture blurred in three strengths.',
     [(None, 'sample-4-balanced', 'sample-4-balanced', (PANEL_A, PANEL_B))]),
    (11, 'Text size steps', 'B',
     'Nine steps, from 90 % to 140 % (the default is the second).',
     'Five steps, from 84 % to 116 % (the default is the middle one).',
     [(None, 'sample-5-balanced', 'sample-5-balanced', (PANEL_A, PANEL_B))]),
    (12, 'Names of the steps', 'B',
     'More Solid Liquid Glass, More Solid Frosted Glass; Material colour: System, Clear; Settings transparency: High, '
     'Medium, Low.',
     'Liquid Glass, Frosted Glass; Material colour: Same as System Colour, Clear Glass; Settings background: Plain, '
     'Blurred and two more.',
     [(None, 'sample-6-balanced', 'sample-6-balanced', (PANEL_A, PANEL_B))]),
    (13, 'Slider pages', 'B',
     'A large title, a taller preview, every step named under its dot.',
     'A smaller title, the step\'s name and a line under the preview, the two ends named.',
     [(None, 'sample-7-balanced', 'sample-7-balanced', (PANEL_A, PANEL_B))]),
    (14, 'How Settings is laid out', 'B',
     'One list of sections; each opens a page of its own.',
     'Tabs along the top, the focused row\'s big tile and its help on the left, the rows on the right.',
     [(None, 'sample-8-balanced', 'sample-8-balanced', (PANEL_A, PANEL_B))]),
    (15, 'Where Material design starts', 'B',
     'On Clear Liquid Glass (the first step), with Clear Glass.',
     'On Liquid Glass (the second step), with Clear Glass. Item 1 shows both steps.',
     []),
]

# Differences on screens the app does not have yet: words only, for now
LATER = [
    ('Cards on Home', 'B (your word in Kodi): the cards beside the focused one step 18 px aside; A: they stay put. '
     'B: a row goes round at its ends; A: a little bump there. Both grow the same, lean the same and glow the same.'),
    ('The long-press menu', 'B (your words in Kodi): smaller, like iOS, a see-through focused row, line symbols, and a '
     'Menu colour of its own; A: wider rows and a bright focused row with dark words.'),
    ('Pop-ups', 'B: a panel 92.5 % filled (over Home, on the menu\'s glass); A: frosted at 60 to 68 % over the Home '
     'picture blurred. Same size and corners. The update box today is a stand-in for both.'),
    ('Keyboards and banners', 'The same in both (Kodi copied the launcher\'s), so nothing to choose.'),
]


def wrap(draw, text, f, width):
    words, lines, line = text.split(), [], ''
    for w in words:
        t = (line + ' ' + w).strip()
        if draw.textlength(t, font=f) <= width:
            line = t
        else:
            lines.append(line)
            line = w
    if line:
        lines.append(line)
    return lines


def cut(shots, name, box):
    (x0, y0, x1, y1), k = box
    im = Image.open(os.path.join(shots, name + '.png')).convert('RGB').crop((x0, y0, x1, y1))
    w, h = int((x1 - x0) * k), int((y1 - y0) * k)
    im = im.resize((w, h), Image.LANCZOS)
    if w > COL:
        im = im.resize((COL, int(h * COL / w)), Image.LANCZOS)
    return im


def page(item, shots):
    n, title, now, a_line, b_line, rows = item
    f_title, f_now, f_head = font('Bold', 52), font('Medium', 30), font('SemiBold', 32)
    f_row, f_text = font('SemiBold', 28), font('Regular', 28)
    tmp = ImageDraw.Draw(Image.new('RGB', (10, 10)))
    a_lines, b_lines = wrap(tmp, a_line, f_text, COL), wrap(tmp, b_line, f_text, COL)
    pics = []
    for label, a, b, box in rows:
        boxes = box if isinstance(box[0], tuple) and isinstance(box[0][0], tuple) else (box, box)
        pics.append((label, cut(shots, a, boxes[0]), cut(shots, b, boxes[1])))
    h = 60 + 64 + 50 + 30 + 50
    for label, pa, pb in pics:
        h += (44 if label else 0) + max(pa.height, pb.height) + 34
    h += 20 + 38 * max(len(a_lines), len(b_lines)) + 50
    img = Image.new('RGB', (W, h), BG)
    d = ImageDraw.Draw(img)
    y = 50
    d.text((SIDE, y), '%d.  %s' % (n, title), font=f_title, fill=INK)
    y += 72
    d.text((SIDE, y), 'The app now: %s' % now, font=f_now, fill=SOFT)
    y += 60
    xa, xb = SIDE, SIDE + COL + GAP
    d.text((xa, y), 'A  ·  Prism TV Launcher', font=f_head, fill=INK)
    d.text((xb, y), 'B  ·  Kodi skin', font=f_head, fill=INK)
    y += 54
    for label, pa, pb in pics:
        if label:
            d.text((xa, y), label, font=f_row, fill=SOFT)
            y += 44
        img.paste(pa, (xa, y))
        img.paste(pb, (xb, y))
        y += max(pa.height, pb.height) + 34
    y += 10
    for i, line in enumerate(a_lines):
        d.text((xa, y + 38 * i), line, font=f_text, fill=INK)
    for i, line in enumerate(b_lines):
        d.text((xb, y + 38 * i), line, font=f_text, fill=INK)
    return img


def cover(items):
    f_t, f_s, f_n, f_r = font('Bold', 56), font('Regular', 30), font('SemiBold', 30), font('Regular', 30)
    tmp = ImageDraw.Draw(Image.new('RGB', (10, 10)))
    intro = ('Every place where Prism TV Launcher (A) and the Kodi skin (B) draw the same thing differently, on the '
             'screens the app has today. Each page shows both, cut from two pictures that differ only in that one '
             'thing, enlarged. Reply with a letter for each number, like "1A 2B 3A ...". Until you choose, the app '
             'draws B, apart from the two marked A. You can also flip each glass one on your TV: Settings › System › '
             'Design choices.')
    lines = wrap(tmp, intro, f_s, W - 2 * SIDE)
    later_lines = []
    for t, text in LATER:
        later_lines.append((t, wrap(tmp, text, f_r, W - 2 * SIDE - 380)))
    h = 60 + 80 + 42 * len(lines) + 40 + 48 * len(items) + 90 + sum(42 * len(ls) + 16 for _, ls in later_lines) + 60
    img = Image.new('RGB', (W, h), BG)
    d = ImageDraw.Draw(img)
    y = 50
    d.text((SIDE, y), 'Launcher or Kodi skin: the list', font=f_t, fill=INK)
    y += 90
    for line in lines:
        d.text((SIDE, y), line, font=f_s, fill=SOFT)
        y += 42
    y += 30
    for n, title, now, *_ in items:
        d.text((SIDE, y), '%d.' % n, font=f_n, fill=INK)
        d.text((SIDE + 70, y), title, font=f_n, fill=INK)
        d.text((SIDE + 760, y), 'now ' + now, font=f_r, fill=SOFT)
        y += 48
    y += 40
    d.text((SIDE, y), 'Coming with screens not built yet (words only for now)', font=f_n, fill=INK)
    y += 50
    for t, ls in later_lines:
        d.text((SIDE, y), t, font=f_n, fill=INK)
        for i, line in enumerate(ls):
            d.text((SIDE + 380, y + 42 * i), line, font=f_r, fill=SOFT)
        y += 42 * len(ls) + 16
    return img


def main(shots, out):
    os.makedirs(out, exist_ok=True)
    # every item gets a page, those without pictures too (item 15 had none, and so no page, on 9 Dec 2026)
    pages = [cover(ITEMS)] + [page(it, shots) for it in ITEMS]
    for i, p in enumerate(pages):
        p.save(os.path.join(out, 'page-%02d.png' % i))
    pages[0].save(os.path.join(out, 'launcher-or-skin.pdf'), save_all=True, append_images=pages[1:], resolution=150)
    print('%d pages' % len(pages))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
