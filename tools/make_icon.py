"""KETTEN app icon: the chain link from ketten.nl as green pixel art.

Rendered the way the wallpaper renders: every shape writes an intensity into a
low-res art grid, and a 4x4 Bayer pass maps intensity onto the 6-colour palette
(see docs/KETTEN_SDD.md section 4.2).

Usage:  python make_icon.py <output-dir>
Writes: app-icon-512.png                       Google Play icon (64 art px, 8x)
        mipmap-<density>/ic_launcher_foreground.png  adaptive foreground, transparent
        mipmap-<density>/ic_launcher_monochrome.png  themed-icon silhouette, white
        preview-launcher-round.png             how it looks under a round mask
        logo_ketten_mark.png                   HUD mark: grayscale intensity map (I*255)
        logo_ketten_mark_small.png             same at half scale, for coarse art grids
        preview-hud-mark*.png                  how the HUD marks look after the palette pass
        (adaptive background: colour #000000, no file)
"""
import math, os, sys
from PIL import Image, ImageDraw

PALETTE = [(0x00,0x00,0x00),(0x14,0x33,0x26),(0x2B,0x58,0x43),
           (0x58,0x93,0x76),(0xA7,0xCF,0xAF),(0xE6,0xF4,0xE9)]
BAYER = [[0,8,2,10],[12,4,14,6],[3,11,1,9],[15,7,13,5]]
S = 16            # supersampling per art pixel
K = 0.30          # SVG units -> art pixels
DESIGN = 64       # the design lives in a 64x64 art box

def T(k): return k / 5.0

# The "pinda" chain link, exactly as in ketten.nl's icon.svg (SVG units).
def bez(p0, p1, p2, p3, n=40):
    return [((1-t)**3*p0[0]+3*(1-t)**2*t*p1[0]+3*(1-t)*t**2*p2[0]+t**3*p3[0],
             (1-t)**3*p0[1]+3*(1-t)**2*t*p1[1]+3*(1-t)*t**2*p2[1]+t**3*p3[1])
            for t in [i/n for i in range(n+1)]]
def arc(cx, cy, r, a0, a1, n=60):
    return [(cx+r*math.cos(math.radians(a0+(a1-a0)*i/n)),
             cy+r*math.sin(math.radians(a0+(a1-a0)*i/n))) for i in range(n+1)]
PINDA = (arc(30,50,35,270,90) + bez((30,85),(50,85),(55,70),(75,70))[1:]
         + bez((75,70),(95,70),(100,85),(120,85))[1:] + arc(120,50,35,90,-90)[1:]
         + bez((120,15),(100,15),(95,30),(75,30))[1:] + bez((75,30),(55,30),(50,15),(30,15))[1:])

def render(G, off, glow=True, traces=True, scale=1.0):
    """Return (intensity grid, silhouette grid) for a G x G canvas with the
    64-px design box at offset `off`. `scale` < 1 draws a smaller variant
    natively (sharp pixels, no resampling)."""
    W = G * S
    k = K * scale
    CX, CY = off + 32.0 * scale, off + 37.0 * scale
    def P(ux, uy): return ((CX + (ux-75)*k) * S, (CY + (uy-50)*k) * S)
    def new(): return Image.new("L", (W, W), 0)
    def cov(img):
        sm = img.resize((G, G), Image.BOX)
        return [[sm.getpixel((x, y)) >= 128 for x in range(G)] for y in range(G)]

    layers = []
    # PCB traces with 45-degree bends, running off the bottom edge.
    tr = new(); d = ImageDraw.Draw(tr)
    (lx, by), (rx, _) = P(30, 85), P(120, 85); lx, rx, by = lx/S, rx/S, by/S
    for pts in ([(lx,by),(lx,by+4),(lx-6,by+10),(lx-6,G)],
                [(rx,by),(rx,by+4),(rx+6,by+10),(rx+6,G)],
                [(lx+4,by-1),(lx+4,by+7),(lx+2,by+9),(lx+2,G)],
                [(rx-4,by-1),(rx-4,by+7),(rx-2,by+9),(rx-2,G)]):
        d.line([(x*S, y*S) for x, y in pts], fill=255, width=S)
    if traces: layers.append((tr, T(2)))
    # Sprout growing out of the top of the link.
    stem = new(); (tx, ty) = P(75, 30); tx, ty = tx/S, ty/S
    sp = [(tx + 3.0*scale*math.sin(t*2.6)*t, ty - t*17*scale) for t in [i/60 for i in range(61)]]
    ImageDraw.Draw(stem).line([(x*S, y*S) for x, y in sp], fill=255, width=int(max(1.0, 1.6*scale)*S), joint="curve")
    layers.append((stem, T(3)))
    lv = new()
    for t, ang, ln, wd in [(0.30,-150,7.5,3.6),(0.52,-25,8.5,4.0),(0.74,-160,6.5,3.2),(0.93,-60,6.0,3.0)]:
        x, y = sp[int(t*60)]; a = math.radians(ang); ln, wd = ln*scale, max(1.6, wd*scale)
        half = [(i/40*ln, math.sin(math.pi*i/40)*wd/2) for i in range(41)]
        shape = half + [(px, -py) for px, py in reversed(half)]
        ImageDraw.Draw(lv).polygon([((x+px*math.cos(a)-py*math.sin(a))*S,
                                     (y+px*math.sin(a)+py*math.cos(a))*S) for px, py in shape], fill=255)
    layers.append((lv, T(4)))
    # The link itself, on top.
    inside = new(); ImageDraw.Draw(inside).polygon([P(*p) for p in PINDA], fill=255)
    layers.append((inside, 0.0))
    outline = new(); dd = ImageDraw.Draw(outline); w = max(1.0, 8*k)*S; pts = [P(*p) for p in PINDA]
    dd.line(pts + [pts[0]], fill=255, width=int(round(w)), joint="curve")
    for x, y in pts: dd.ellipse((x-w/2, y-w/2, x+w/2, y+w/2), fill=255)
    layers.append((outline, T(4)))
    rings = new(); dr = ImageDraw.Draw(rings)
    for ux in (30, 120):
        cx, cy = P(ux, 50); r = 16*k*S; ww = max(1.0, 8*k)*S
        dr.ellipse((cx-r-ww/2, cy-r-ww/2, cx+r+ww/2, cy+r+ww/2), fill=255)
        dr.ellipse((cx-r+ww/2, cy-r+ww/2, cx+r-ww/2, cy+r-ww/2), fill=0)
    layers.append((rings, T(3)))
    dots = new(); dt = ImageDraw.Draw(dots)
    for ux in (30, 120):
        cx, cy = P(ux, 50); r = max(0.75, 7*k)*S; dt.ellipse((cx-r, cy-r, cx+r, cy+r), fill=255)
    layers.append((dots, T(5)))

    I = [[0.0]*G for _ in range(G)]
    sil = [[False]*G for _ in range(G)]
    gx, gy, R = CX, CY - 4, 31.0
    for y in range(G):
        for x in range(G):
            dist = math.hypot(x+.5-gx, y+.5-gy)
            if glow and dist < R: I[y][x] = 0.30 * (1 - dist/R) ** 1.6
    for mask, val in layers:
        c = cov(mask)
        for y in range(G):
            for x in range(G):
                if c[y][x]:
                    I[y][x] = val; sil[y][x] = val > 0
    oc = cov(outline)
    for x in range(G):            # top edge of the link catches the light
        for y in range(G):
            if oc[y][x]:
                if y < CY - 2: I[y][x] = T(5)
                break
    return I, sil

def to_index(I, G):
    return [[min(5, max(0, int(math.floor(I[y][x]*5 + (BAYER[y%4][x%4]+.5)/16))))
             for x in range(G)] for y in range(G)]

def main(out):
    os.makedirs(out, exist_ok=True)
    # Play icon: full-bleed square, design fills the 64 grid.
    I, _ = render(64, 0)
    idx = to_index(I, 64)
    img = Image.new("RGB", (64, 64))
    for y in range(64):
        for x in range(64): img.putpixel((x, y), PALETTE[idx[y][x]])
    img.resize((512, 512), Image.NEAREST).save(os.path.join(out, "app-icon-512.png"))
    # Adaptive icon: 108 dp canvas = 108 art px (4 px each at 432); the
    # design box sits in the middle so the link stays inside the 66 dp safe zone.
    G = 108; I, sil = render(G, 22); idx = to_index(I, G)
    fg = Image.new("RGBA", (G, G), (0, 0, 0, 0)); mono = Image.new("RGBA", (G, G), (0, 0, 0, 0))
    for y in range(G):
        for x in range(G):
            if idx[y][x]: fg.putpixel((x, y), PALETTE[idx[y][x]] + (255,))
            if sil[y][x]: mono.putpixel((x, y), (255, 255, 255, 255))
    for dens, size in [("mdpi",108),("hdpi",162),("xhdpi",216),("xxhdpi",324),("xxxhdpi",432)]:
        dd = os.path.join(out, "mipmap-" + dens); os.makedirs(dd, exist_ok=True)
        fg.resize((size, size), Image.NEAREST).save(os.path.join(dd, "ic_launcher_foreground.png"))
        mono.resize((size, size), Image.NEAREST).save(os.path.join(dd, "ic_launcher_monochrome.png"))
    # Preview of the adaptive icon under a circular launcher mask (72 dp visible).
    prev = Image.new("RGB", (G, G), (0, 0, 0)); prev.paste(fg, (0, 0), fg)
    prev = prev.crop((18, 18, 90, 90)).resize((288, 288), Image.NEAREST)
    m = Image.new("L", (288, 288), 0); ImageDraw.Draw(m).ellipse((0, 0, 287, 287), fill=255)
    bg = Image.new("RGB", (288, 288), (60, 60, 60)); bg.paste(prev, (0, 0), m)
    bg.save(os.path.join(out, "preview-launcher-round.png"))
    # HUD marks for inside the wallpaper: link + sprout, no glow, no traces.
    # Grayscale intensity maps (value = I * 255, 0 = nothing); the wallpaper's own
    # palette pass turns them into colour, so they dither like the rest of the scene.
    # The small variant is for coarse art grids where the full mark would not fit (SDD §4.4).
    sizes = []
    for name, G, scale in (("logo_ketten_mark", 64, 1.0), ("logo_ketten_mark_small", 40, 0.5)):
        I, _ = render(G, 0, glow=False, traces=False, scale=scale)
        xs = [x for y in range(G) for x in range(G) if I[y][x] > 0]
        ys = [y for y in range(G) for x in range(G) if I[y][x] > 0]
        x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
        mark = Image.new("L", (x1 - x0 + 1, y1 - y0 + 1), 0)
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                mark.putpixel((x - x0, y - y0), int(round(I[y][x] * 255)))
        mark.save(os.path.join(out, name + ".png"))
        idx = to_index(I, G)
        pv = Image.new("RGB", (x1 - x0 + 1, y1 - y0 + 1))
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1): pv.putpixel((x - x0, y - y0), PALETTE[idx[y][x]])
        pv.resize((pv.width * 6, pv.height * 6), Image.NEAREST).save(os.path.join(out, "preview-" + name.replace("logo_ketten_", "hud-").replace("_", "-") + ".png"))
        sizes.append(mark.size)
    print("ok", sizes)

if __name__ == "__main__":
    main(sys.argv[1])
