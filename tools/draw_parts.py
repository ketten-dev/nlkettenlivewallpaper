"""Drawn trunk parts for the vegetation atlas, in the manner of the original KETTEN artwork.

The trunks of the original are columns of small square LED cells (5 px with a 1 px dark joint), each cell with a
faint glyph inside; light falls on one side, the far edge catches a rim of light, and bark plates break the columns
into runs. These functions draw that as intensity (grey, 0 … 255 = position on the green ramp; amber (I, 0, 0)).

Tiles repeat vertically without a seam (everything wraps around the tile height); the foot is a sprite.
"""
import math
import random
from PIL import Image

CELL = 6          # cell pitch in px: 5 lit + 1 joint


def _glyph(px, x0, y0, v, kind, w, h):
    """One 5×5 cell at (x0, y0) of brightness v (0 … 1); y wraps around the tile height h."""
    for dy in range(5):
        for dx in range(5):
            edge = dx in (0, 4) or dy in (0, 4)
            if kind == 0:      # plain tile, slightly lighter heart
                f = 0.86 if edge else 1.0
            elif kind == 1:    # ring with a dark heart, like a hollow LED
                f = 1.0 if edge else (0.55 if (dx, dy) == (2, 2) else 0.8)
            elif kind == 2:    # four sub-dots
                f = 1.0 if (dx in (1, 3) and dy in (1, 3)) else 0.6
            else:              # cross
                f = 1.0 if (dx == 2 or dy == 2) else 0.62
            x = x0 + dx
            if 0 <= x < w:
                y = (y0 + dy) % h
                g = int(255 * max(0.0, min(1.0, v * f)))
                if g > px[x, y][0]:
                    px[x, y] = (g, g, g)


def _shade(c, light=-0.38):
    """Brightness across a round trunk at c in −1 … 1: lit side, dark flank, a thin rim on the far edge."""
    body = 0.30 + 0.42 * math.sqrt(max(0.0, 1 - c * c))
    streak = 0.36 * math.exp(-((c - light) / 0.22) ** 2)
    rim = 0.16 * math.exp(-((c - 0.92) / 0.12) ** 2)
    return body + streak + rim


def trunk_tile(cols, rows, seed, light=-0.38, plates=(2, 5)):
    """A seamless trunk tile of [cols] × [rows] cells."""
    rnd = random.Random(seed)
    w, h = cols * CELL, rows * CELL
    im = Image.new("RGB", (w, h))
    px = im.load()
    # Bark: each column is cut into plates of 2 … 5 cells; a plate is shifted by a few px and has its own tone, and
    # between plates a cell stays dark (the furrow).
    for c in range(cols):
        cc = (c + 0.5) / cols * 2 - 1
        base = _shade(cc, light)
        y = rnd.randrange(rows)
        shift = rnd.randrange(CELL)
        end = y + rows
        while y < end:
            run = rnd.randint(*plates)
            tone = rnd.uniform(0.85, 1.12)
            off = shift + rnd.choice((0, 0, 1, 2, 3))
            for r in range(run):
                if y + r >= end:
                    break
                v = base * tone * rnd.uniform(0.9, 1.08)
                kind = rnd.choices((0, 1, 2, 3), (8, 2, 1, 0.5))[0]
                if rnd.random() < 0.025:
                    v = 0.95          # a spark in the bark
                if rnd.random() < 0.04:
                    continue          # a missing cell
                _glyph(px, c * CELL, (y + r) * CELL + off, v, kind, w, h)
            y += run + (1 if rnd.random() < 0.55 else 0)
    return im


def stem_tile(seed):
    """A thin stem: one chain of cells, alternately brighter, with a faint glyph."""
    rnd = random.Random(seed)
    w, h = CELL + 2, CELL * 4
    im = Image.new("RGB", (w, h))
    px = im.load()
    for r in range(4):
        v = (0.62 if r % 2 == 0 else 0.48) * rnd.uniform(0.92, 1.08)
        _glyph(px, 1, r * CELL, v, r % 3, w, h)
    return im


def trunk_foot(cols, seed, light=-0.38):
    """
    The foot of a main trunk: over the last cells the trunk widens, one cell column more at a time, and runs out
    into root fingers, dotted chains that end in a bright pad, as traces end in a via. Base at the bottom centre,
    tip at the top centre; the top row has the width of the trunk tile.
    """
    rnd = random.Random(seed)
    rows = 8
    w = cols * CELL + 2 * 5 * CELL
    h = rows * CELL + 4 * CELL
    im = Image.new("RGB", (w, h))
    px = im.load()
    cx = w / 2
    outer = []
    for r in range(rows):
        t = r / (rows - 1)                          # 0 at the top, 1 at the ground
        n = cols + 2 * int(round(2.2 * t ** 1.8))   # one column more on each side, lower down
        x0 = cx - n * CELL / 2
        for c in range(n):
            cc = (c + 0.5) / n * 2 - 1
            v = _shade(cc, light) * rnd.uniform(0.9, 1.08) * (1 - 0.3 * t)
            if rnd.random() < 0.04 and 0 < c < n - 1:
                continue
            _glyph(px, int(round(x0 + c * CELL)), r * CELL, v, rnd.choices((0, 1, 2, 3), (8, 2, 1, 0.5))[0], w, 10 ** 6)
        if r == rows - 1:
            outer = [(x0, -1), (x0 + (n - 1) * CELL, 1)]
    # Root fingers from the outer cells, and one from the middle, running down and out along the ground.
    starts = outer + [(cx - CELL / 2 + rnd.choice((-1, 1)) * CELL, rnd.choice((-1, 1)))]
    for x, sd in starts:
        y = (rows - 1) * CELL
        for k in range(3):
            x += sd * CELL
            y += CELL * 0.6
            if 0 <= x <= w - 5 and y <= h - 5:
                _glyph(px, int(round(x)), int(round(y)), 0.4 * (1 - 0.12 * k), 0, w, 10 ** 6)
        x += sd * CELL
        y += CELL * 0.6
        if 0 <= x <= w - 5 and y <= h - 5:
            _glyph(px, int(round(x)), int(round(y)), 0.92, 1, w, 10 ** 6)   # the pad at the end
    return im
