#!/usr/bin/env python3
"""Writes design/src/main/kotlin/com/prismtv/design/components/PlayerGlyphs.kt: the player's symbols as the Kodi
skin draws them (Trung, 27 Dec 2026: "The video player control icons, can you use the same symbols as the ones on
Kodi?").

The Kodi skin draws each symbol with Pillow on a square (its tools/gen_textures.py: i_play, i_pause, i_stop, i_prev,
i_next, i_subs, i_audio, i_stream, i_layers, i_list and _skip, read at 0.99.133). The same shapes are written here as
vector paths on a 96-unit square, with the skin's own rules for each stroke:
- lines have round ends and round joins (its _line);
- arcs and outlined circles and rounded boxes are stroked centred on their edge, arcs with round ends (its _Centred);
- an outlined polygon is stroked inwards with sharp corners (Pillow's polygon width);
- the skip symbols' arc is stroked inwards with square ends (drawn without _Centred), and "10" is Inter Bold at 27 %
  of the square, centred by its box as Pillow's textbbox gives it, 1 % low; the forward one is the back one mirrored,
  its "10" not.
Stroke widths are the skin's: 13 on 192 for the player's buttons, 12 on 192 for the skip arcs, 7 on 96 for the list.

Run from the repository's root: python3 tools/gen_player_glyphs.py (needs Pillow and fontTools).
"""
import math
import os

from fontTools.pens.basePen import BasePen
from fontTools.ttLib import TTFont
from PIL import ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = os.path.join(ROOT, 'design', 'src', 'main', 'res', 'font', 'inter_bold.ttf')
OUT = os.path.join(ROOT, 'design', 'src', 'main', 'kotlin', 'com', 'prismtv', 'design', 'components', 'PlayerGlyphs.kt')
W = 96.0
OSD = W * 13 / 192          # the player buttons' stroke (icon(fn, 192, 13))
SKIP = W * 12 / 192         # the skip arcs' stroke (glyph_skip(back, 192, 12))
LIST = 7.0                  # icon(i_list): 7 on 96


def f(v):
    s = ('%.3f' % v).rstrip('0').rstrip('.')
    return (s if s not in ('-0', '') else '0') + 'f'


class Glyph(object):
    def __init__(self, name, doc):
        self.name, self.doc, self.paths = name, doc, []

    # one path: ('fill' | 'stroke', width, cap, join, [commands])
    def add(self, kind, cmds, width=0.0, cap='Round', join='Round'):
        self.paths.append((kind, width, cap, join, cmds))

    def line(self, pts, w):
        cmds = [('M', pts[0])] + [('L', p) for p in pts[1:]]
        self.add('stroke', cmds, w)

    def polygon(self, pts):
        self.add('fill', [('M', pts[0])] + [('L', p) for p in pts[1:]] + [('Z',)])

    def polygon_inward(self, pts, w):
        """Pillow's polygon(outline, width): a stroke of ``w`` inside the edge, sharp corners. For a polygon symmetric
        about its centre: the same stroke centred on the polygon shrunk by w / 2 on every side."""
        cx = sum(p[0] for p in pts) / len(pts)
        cy = sum(p[1] for p in pts) / len(pts)
        # distance from the centre to the first edge, then the scale that moves every edge in by w / 2
        (x0, y0), (x1, y1) = pts[0], pts[1]
        ex, ey = x1 - x0, y1 - y0
        dist = abs((cx - x0) * ey - (cy - y0) * ex) / math.hypot(ex, ey)
        k = 1 - (w / 2) / dist
        inner = [(cx + (x - cx) * k, cy + (y - cy) * k) for x, y in pts]
        self.add('stroke', [('M', inner[0])] + [('L', p) for p in inner[1:]] + [('Z',)], w, cap='Butt', join='Miter')

    def ellipse(self, box, fill=True, w=0.0):
        x0, y0, x1, y1 = box
        cx, cy, rx, ry = (x0 + x1) / 2, (y0 + y1) / 2, (x1 - x0) / 2, (y1 - y0) / 2
        cmds = [('M', (cx + rx, cy)), ('A', rx, ry, 1, (cx - rx, cy)), ('A', rx, ry, 1, (cx + rx, cy)), ('Z',)]
        self.add('fill', cmds) if fill else self.add('stroke', cmds, w)

    def arc(self, box, start, end, w, cap='Round'):
        """Pillow's arc: degrees clockwise from three o'clock (y down), as Compose's."""
        x0, y0, x1, y1 = box
        cx, cy, rx, ry = (x0 + x1) / 2, (y0 + y1) / 2, (x1 - x0) / 2, (y1 - y0) / 2
        a, b = math.radians(start), math.radians(end)
        p = (cx + rx * math.cos(a), cy + ry * math.sin(a))
        q = (cx + rx * math.cos(b), cy + ry * math.sin(b))
        large = 1 if (end - start) % 360 > 180 else 0
        self.add('stroke', [('M', p), ('A', rx, ry, large, q)], w, cap=cap)

    def rrect(self, box, r, fill=True, w=0.0):
        x0, y0, x1, y1 = box
        cmds = [('M', (x0 + r, y0)), ('L', (x1 - r, y0)), ('A', r, r, 0, (x1, y0 + r)), ('L', (x1, y1 - r)),
                ('A', r, r, 0, (x1 - r, y1)), ('L', (x0 + r, y1)), ('A', r, r, 0, (x0, y1 - r)),
                ('L', (x0, y0 + r)), ('A', r, r, 0, (x0 + r, y0)), ('Z',)]
        self.add('fill', cmds) if fill else self.add('stroke', cmds, w)

    def kotlin(self):
        out = ['    /** %s */' % self.doc,
               '    val %s: ImageVector by lazy {' % self.name,
               '        ImageVector.Builder("%s", 24.dp, 24.dp, 96f, 96f).apply {' % self.name]
        for kind, width, cap, join, cmds in self.paths:
            if kind == 'fill':
                out.append('            path(fill = White) {')
            else:
                out.append('            path(stroke = White, strokeLineWidth = %s, strokeLineCap = StrokeCap.%s, '
                           'strokeLineJoin = StrokeJoin.%s) {' % (f(width), cap, join))
            line = []
            for c in cmds:
                if c[0] == 'M':
                    line.append('moveTo(%s, %s)' % (f(c[1][0]), f(c[1][1])))
                elif c[0] == 'L':
                    line.append('lineTo(%s, %s)' % (f(c[1][0]), f(c[1][1])))
                elif c[0] == 'A':
                    _, rx, ry, large, (x, y) = c
                    line.append('arcTo(%s, %s, 0f, %s, true, %s, %s)' % (f(rx), f(ry), 'true' if large else 'false',
                                                                          f(x), f(y)))
                elif c[0] == 'Q':
                    line.append('quadTo(%s, %s, %s, %s)' % (f(c[1][0]), f(c[1][1]), f(c[2][0]), f(c[2][1])))
                elif c[0] == 'C':
                    line.append('curveTo(%s, %s, %s, %s, %s, %s)' % (f(c[1][0]), f(c[1][1]), f(c[2][0]), f(c[2][1]),
                                                                     f(c[3][0]), f(c[3][1])))
                elif c[0] == 'Z':
                    line.append('close()')
            # a few commands a line, as Material's own icons are written
            for i in range(0, len(line), 3):
                out.append('                ' + '; '.join(line[i:i + 3]))
            out.append('            }')
        out += ['        }.build()', '    }', '']
        return '\n'.join(out)


class Outline(BasePen):
    """A glyph's outline as path commands, placed by ``to`` (font units -> the square)."""
    def __init__(self, glyphset, to):
        BasePen.__init__(self, glyphset)
        self.to, self.cmds = to, []

    def _moveTo(self, p):
        self.cmds.append(('M', self.to(p)))

    def _lineTo(self, p):
        self.cmds.append(('L', self.to(p)))

    def _qCurveToOne(self, p1, p2):
        self.cmds.append(('Q', self.to(p1), self.to(p2)))

    def _curveToOne(self, p1, p2, p3):
        self.cmds.append(('C', self.to(p1), self.to(p2), self.to(p3)))

    def _closePath(self):
        self.cmds.append(('Z',))


def ten(g):
    """"10" as the skin draws it in _skip: Inter Bold at 27 % of the square, centred on Pillow's textbbox of it, 1 %
    low. Pillow places text from the font's ascent ("la"); each glyph follows the last by its advance and kerning."""
    size = W * 0.27
    font = TTFont(FONT)
    glyphs = font.getGlyphSet()
    cmap = font.getBestCmap()
    upem = font['head'].unitsPerEm
    # Pillow at a large size, scaled back: its box and its kerning, without its pixel rounding
    big = 2000
    pil = ImageFont.truetype(FONT, big)
    box = [v * size / big for v in pil.getbbox('10')]
    ascent = pil.getmetrics()[0] * size / big
    kern = (pil.getlength('10') - pil.getlength('1') - pil.getlength('0')) * size / big
    c = W / 2
    x = c - (box[2] - box[0]) / 2 - box[0]
    y = c - (box[3] - box[1]) / 2 - box[1] + W * 0.01
    s = size / upem
    pen_x = 0.0
    for ch in '10':
        name = cmap[ord(ch)]
        ox = x + pen_x

        def to(p, ox=ox):
            return (ox + p[0] * s, y + ascent - p[1] * s)
        pen = Outline(glyphs, to)
        glyphs[name].draw(pen)
        g.add('fill', pen.cmds)
        pen_x += glyphs[name].width * s + kern


def skip(back):
    g = Glyph('Back10' if back else 'Forward10',
              'Back 10 seconds: a circular arrow with "10" in it (the skin\'s glyph_skip(True))' if back else
              'Forward 10 seconds: the back symbol mirrored, its "10" not (the skin\'s glyph_skip(False))')
    c, r, w = W / 2, W * 0.36, SKIP
    m = (lambda p: p) if back else (lambda p: (W - p[0], p[1]))
    # Pillow strokes an arc inwards from its box with square ends: centred at r - w / 2
    rc = r - w / 2
    a, b = math.radians(-90), math.radians(225)
    p, q = (c + rc * math.cos(a), c + rc * math.sin(a)), (c + rc * math.cos(b), c + rc * math.sin(b))
    if back:
        g.add('stroke', [('M', p), ('A', rc, rc, 1, q)], w, cap='Butt')
    else:
        # mirrored, the arc runs the other way round
        g.add('stroke', [('M', m(q)), ('A', rc, rc, 1, m(p))], w, cap='Butt')
    g.polygon([m((c - r * 0.36, c - r)), m((c + r * 0.06, c - r - r * 0.30)), m((c + r * 0.06, c - r + r * 0.30))])
    ten(g)
    return g


def glyphs():
    out = []
    g = Glyph('Play', 'Play (the skin\'s i_play)')
    g.polygon([(W * 0.30, W * 0.18), (W * 0.82, W * 0.5), (W * 0.30, W * 0.82)])
    out.append(g)
    g = Glyph('Pause', 'Pause (i_pause)')
    g.rrect((W * 0.26, W * 0.2, W * 0.42, W * 0.8), W * 0.04)
    g.rrect((W * 0.58, W * 0.2, W * 0.74, W * 0.8), W * 0.04)
    out.append(g)
    g = Glyph('Stop', 'Stop (i_stop)')
    g.rrect((W * 0.24, W * 0.24, W * 0.76, W * 0.76), W * 0.06)
    out.append(g)
    g = Glyph('Previous', 'Start over / previous chapter (i_prev)')
    g.polygon([(W * 0.84, W * 0.24), (W * 0.52, W * 0.5), (W * 0.84, W * 0.76)])
    g.polygon([(W * 0.56, W * 0.24), (W * 0.24, W * 0.5), (W * 0.56, W * 0.76)])
    g.rrect((W * 0.15, W * 0.24, W * 0.24, W * 0.76), W * 0.02)
    out.append(g)
    g = Glyph('Next', 'Skip ahead / next chapter / next episode (i_next)')
    g.polygon([(W * 0.16, W * 0.24), (W * 0.48, W * 0.5), (W * 0.16, W * 0.76)])
    g.polygon([(W * 0.44, W * 0.24), (W * 0.76, W * 0.5), (W * 0.44, W * 0.76)])
    g.rrect((W * 0.76, W * 0.24, W * 0.85, W * 0.76), W * 0.02)
    out.append(g)
    out.append(skip(True))
    out.append(skip(False))
    g = Glyph('Subtitles', 'Subtitles: a rounded box with two lines of words (i_subs)')
    g.rrect((W * 0.12, W * 0.22, W * 0.88, W * 0.78), W * 0.10, fill=False, w=OSD)
    g.line([(W * 0.28, W * 0.44), (W * 0.48, W * 0.44)], OSD)
    g.line([(W * 0.58, W * 0.44), (W * 0.72, W * 0.44)], OSD)
    g.line([(W * 0.28, W * 0.60), (W * 0.40, W * 0.60)], OSD)
    g.line([(W * 0.50, W * 0.60), (W * 0.72, W * 0.60)], OSD)
    out.append(g)
    g = Glyph('Audio', 'Audio: a loudspeaker with two waves (i_audio)')
    g.polygon([(W * 0.14, W * 0.38), (W * 0.30, W * 0.38), (W * 0.50, W * 0.20), (W * 0.50, W * 0.80),
               (W * 0.30, W * 0.62), (W * 0.14, W * 0.62)])
    g.arc((W * 0.40, W * 0.32, W * 0.68, W * 0.68), -50, 50, OSD)
    g.arc((W * 0.38, W * 0.18, W * 0.86, W * 0.82), -50, 50, OSD)
    out.append(g)
    g = Glyph('StreamInfo', 'Stream info: a level meter (i_stream)')
    for k, h in enumerate((0.34, 0.58, 0.44, 0.72, 0.5)):
        x = W * (0.2 + k * 0.15)
        g.line([(x, W * 0.78), (x, W * (0.78 - h * 0.62))], OSD)
    out.append(g)
    g = Glyph('Streams', 'Streams: three stacked layers (i_layers)')
    for k, y in enumerate((0.30, 0.48, 0.66)):
        c, hw, hh = W * 0.5, W * 0.30, W * 0.10
        pts = [(c - hw, W * y), (c, W * y - hh), (c + hw, W * y), (c, W * y + hh)]
        if k == 0:
            g.polygon_inward(pts, OSD)
        else:
            g.line([(c - hw, W * y), (c, W * y + hh), (c + hw, W * y)], OSD)
    out.append(g)
    g = Glyph('Info', 'Information: a circle with an i (i_info)')
    g.ellipse((W * 0.12, W * 0.12, W * 0.88, W * 0.88), fill=False, w=OSD)
    g.ellipse((W * 0.455, W * 0.27, W * 0.545, W * 0.36))
    g.line([(W * 0.5, W * 0.46), (W * 0.5, W * 0.72)], OSD)
    out.append(g)
    g = Glyph('List', 'Episodes / chapters: the skin\'s list symbol, three dots and lines (i_list, 7 on 96)')
    for y in (0.28, 0.5, 0.72):
        g.ellipse((W * 0.14 - LIST / 2, W * y - LIST / 2, W * 0.14 + LIST / 2, W * y + LIST / 2))
        g.line([(W * 0.30, W * y), (W * 0.86, W * y)], LIST)
    out.append(g)
    return out


HEAD = '''// Generated by tools/gen_player_glyphs.py: the player's symbols as the Kodi skin draws them. Do not edit by hand.
package com.prismtv.design.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private val White = SolidColor(Color.White)

/**
 * The player's symbols, the Kodi skin's own (its tools/gen_textures.py, 0.99.133), on a 96-unit square: drawn white,
 * tinted by [PIcon]. Each fills the square as the skin's picture of it does, so a symbol is drawn at the size the skin
 * gives its picture (gen_player.py: 58 of a 136 button's 136, 72 for the skip ones; 28 of Play's 68).
 */
object PlayerGlyphs {
'''


def main():
    body = '\n'.join(g.kotlin() for g in glyphs())
    with open(OUT, 'w') as fh:
        fh.write(HEAD + body.rstrip() + '\n}\n')
    print('wrote', os.path.relpath(OUT, ROOT))


if __name__ == '__main__':
    main()
