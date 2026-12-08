"""encore brand assets, "Aurora" liquid-glass edition.

Run from anywhere:  python3 tools/make_brand.py <repo> [preview-dir]
Needs fontTools and rsvg-convert. Everything is drawn as SVG (soft liquid colour blobs, a glass glyph with a
rim light and a soft shadow) and rasterised; the wordmark is a vector traced from Inter Display Bold (OFL).

Writes
  res/drawable-nodpi/ic_launcher_bg.png   adaptive icon background (full bleed, 432 px = 108 dp @4x)
  res/drawable-nodpi/ic_launcher_fg.png   adaptive icon foreground: the glass glyph inside the safe zone
  res/drawable/ic_launcher_mono.xml       themed (monochrome) icon: the plain glyph
  res/drawable-nodpi/splash_tile.png      the full tile shown on the splash screen
  res/drawable-xhdpi/banner.png           Google TV banner (320x180 dp)
  res/drawable/wordmark.xml               "encore" for the splash
  res/mipmap-*/ic_launcher.png, docs/icon.png
"""
import math, os, subprocess, sys
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

REPO = sys.argv[1]
PREVIEW = sys.argv[2] if len(sys.argv) > 2 else None
FONT = "/usr/share/fonts/opentype/inter/InterDisplay-Bold.otf"
WORD = "encore"

# ---------------------------------------------------------------- palette: Aurora
BG_STOPS = [(0, "#FF3C78"), (0.5, "#C42BD9"), (1, "#5B3BFF")]
BLOBS = [(220, 240, 420, "#FF9A6B", .8), (860, 820, 480, "#3D7BFF", .75), (760, 180, 300, "#FF5CC8", .55)]
TINT = "#FFFFFF"

# ---------------------------------------------------------------- the glyph (1024 space): a note in an "again" loop
CX, CY, R, SW = 512.0, 512.0, 200.0, 50.0
A0, A1 = -58.0, 238.0


def f(v):
    return ("%.2f" % v).rstrip("0").rstrip(".")


def pt(a, r=R):
    t = math.radians(a)
    return CX + r * math.cos(t), CY + r * math.sin(t)


x0, y0 = pt(A0)
x1, y1 = pt(A1)
LOOP = "M%s,%s A%s,%s 0 1,1 %s,%s" % (f(x0), f(y0), f(R), f(R), f(x1), f(y1))
_tx, _ty = -math.sin(math.radians(A1)), math.cos(math.radians(A1))
_nx, _ny = math.cos(math.radians(A1)), math.sin(math.radians(A1))
_L, _W = 86.0, 60.0
_tip = (x1 + _tx * _L * 0.62, y1 + _ty * _L * 0.62)
_base = (x1 - _tx * _L * 0.38, y1 - _ty * _L * 0.38)
_b1 = (_base[0] + _nx * _W, _base[1] + _ny * _W)
_b2 = (_base[0] - _nx * _W, _base[1] - _ny * _W)
ARROW = "M%s,%sL%s,%sL%s,%sZ" % (f(_tip[0]), f(_tip[1]), f(_b1[0]), f(_b1[1]), f(_b2[0]), f(_b2[1]))
NOTE = "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"
NS = 12.4
NX, NY = CX - 12 * NS + 6, CY - 12 * NS + 4

DEFS = f'''
 <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">{"".join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in BG_STOPS)}</linearGradient>
 <filter id="blob" filterUnits="userSpaceOnUse" x="-1200" y="-1200" width="3424" height="3424"><feGaussianBlur stdDeviation="90"/></filter>
 <filter id="shadow" filterUnits="userSpaceOnUse" x="-400" y="-400" width="1824" height="1824"><feGaussianBlur stdDeviation="22"/></filter>
 <filter id="frost" filterUnits="userSpaceOnUse" x="-400" y="-400" width="1824" height="1824"><feGaussianBlur stdDeviation="3"/></filter>
 <linearGradient id="body" x1="0.15" y1="0.1" x2="0.85" y2="0.95">
   <stop offset="0" stop-color="{TINT}" stop-opacity=".78"/><stop offset=".45" stop-color="{TINT}" stop-opacity=".42"/>
   <stop offset="1" stop-color="{TINT}" stop-opacity=".22"/></linearGradient>
 <linearGradient id="rim" x1="0" y1="0" x2="1" y2="1">
   <stop offset="0" stop-color="#fff" stop-opacity="1"/><stop offset=".35" stop-color="#fff" stop-opacity=".25"/>
   <stop offset=".7" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#fff" stop-opacity=".55"/></linearGradient>
 <radialGradient id="sheen" gradientUnits="userSpaceOnUse" cx="287" cy="123" r="717"><stop offset="0" stop-color="#fff" stop-opacity=".34"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient>'''


def shape(fill):
    return (f'<path d="{LOOP}" fill="none" stroke="{fill}" stroke-width="{SW}" stroke-linecap="round"/>'
            f'<path d="{ARROW}" fill="{fill}" stroke="{fill}" stroke-width="16" stroke-linejoin="round"/>'
            f'<g transform="translate({f(NX)},{f(NY)}) scale({NS})"><path d="{NOTE}" fill="{fill}"/></g>')


def glass_glyph():
    """The glyph as a piece of glass, in the 1024 space."""
    inner = f"translate({f(CX)},{f(CY)}) scale({f((R - SW / 2 + 3) / R)}) translate({f(-CX)},{f(-CY)})"
    outer = f"translate({f(CX)},{f(CY)}) scale({f((R + SW / 2 - 3) / R)}) translate({f(-CX)},{f(-CY)})"
    return f'''<g transform="translate(10,26)" filter="url(#shadow)" opacity=".38">{shape("#000")}</g>
 <g filter="url(#frost)">{shape("url(#body)")}</g>
 <g opacity=".55">{shape("url(#body)")}</g>
 <g>
  <path d="{LOOP}" fill="none" stroke="url(#rim)" stroke-width="5" stroke-linecap="round" transform="translate(-2,-2)"/>
  <path d="{LOOP}" fill="none" stroke="url(#rim)" stroke-width="4" stroke-linecap="round" opacity=".7" transform="{inner}"/>
  <path d="{LOOP}" fill="none" stroke="url(#rim)" stroke-width="4" stroke-linecap="round" opacity=".9" transform="{outer}"/>
  <g transform="translate({f(NX)},{f(NY)}) scale({NS})"><path d="{NOTE}" fill="none" stroke="url(#rim)" stroke-width=".42"/></g>
  <path d="{ARROW}" fill="none" stroke="url(#rim)" stroke-width="5" stroke-linejoin="round"/>
 </g>'''


def background():
    bl = "".join(f'<circle cx="{x}" cy="{y}" r="{r}" fill="{c}" opacity="{o}"/>' for x, y, r, c, o in BLOBS)
    return (f'<rect x="-1024" y="-1024" width="3072" height="3072" fill="url(#bg)"/>'
            f'<g filter="url(#blob)">{bl}</g><rect x="-1024" y="-1024" width="3072" height="3072" fill="url(#sheen)"/>')


def svg(view, body, w, h):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}" width="{w}" height="{h}">'
            f'<defs>{DEFS}</defs>{body}</svg>')


def scaled(body, s):
    return f'<g transform="translate({f(CX * (1 - s))},{f(CY * (1 - s))}) scale({s})">{body}</g>'


def tile(rounded=True, glyph_scale=1.16):
    clip = '<clipPath id="tc"><rect width="1024" height="1024" rx="230"/></clipPath>' if rounded else ''
    body = (f'<defs>{clip}</defs><g{" clip-path=\"url(#tc)\"" if rounded else ""}>'
            f'{background()}{scaled(glass_glyph(), glyph_scale)}</g>')
    return body


def render(svg_text, png, w, h=None):
    os.makedirs(os.path.dirname(png), exist_ok=True)
    src = png + ".svg"
    open(src, "w").write(svg_text)
    subprocess.check_call(["rsvg-convert", src, "-o", png, "-w", str(w), "-h", str(h or w)])
    os.remove(src)


# ---------------------------------------------------------------- wordmark (vector)
def text_path(s, size, tracking=0.0):
    font = TTFont(FONT)
    gs, cmap, upm = font.getGlyphSet(), font.getBestCmap(), font["head"].unitsPerEm
    k, x, pen = size / upm, 0.0, SVGPathPen(font.getGlyphSet())
    for ch in s:
        g = cmap[ord(ch)]
        gs[g].draw(TransformPen(pen, (k, 0, 0, -k, x, 0)))
        x += font["hmtx"][g][0] * k + tracking
    xh = font["OS/2"].sxHeight * k
    return pen.getCommands(), x - tracking, xh


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "w").write(text)


def main():
    res = os.path.join(REPO, "res")
    # old vector layers of the same names would clash with the bitmaps
    for old in ("drawable/ic_launcher_bg.xml", "drawable/ic_launcher_fg.xml", "drawable/banner.xml"):
        p = os.path.join(res, old)
        if os.path.exists(p):
            os.remove(p)

    # adaptive icon: the launcher shows the middle 72 of 108 dp; the glyph keeps the tile's proportions there
    view_bleed = "-256 -256 1536 1536"
    render(svg(view_bleed, background(), 432, 432), os.path.join(res, "drawable-nodpi/ic_launcher_bg.png"), 432)
    render(svg(view_bleed, scaled(glass_glyph(), 1.16), 432, 432), os.path.join(res, "drawable-nodpi/ic_launcher_fg.png"), 432)
    # splash tile and legacy icons: the whole tile
    render(svg("0 0 1024 1024", tile(rounded=False), 512, 512), os.path.join(res, "drawable-nodpi/splash_tile.png"), 512)
    for dens, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        render(svg("0 0 1024 1024", tile(), px, px), os.path.join(res, "mipmap-%s/ic_launcher.png" % dens), px)
    render(svg("0 0 1024 1024", tile(), 512, 512), os.path.join(REPO, "docs/icon.png"), 512)

    # themed icon: the plain glyph, white, in the safe zone (108 dp space)
    k = 108 / 1536 * 1.16
    ox = (256 + CX * (1 - 1.16)) * 108 / 1536
    write(os.path.join(res, "drawable/ic_launcher_mono.xml"), f'''<?xml version="1.0" encoding="utf-8"?>
<!-- encore themed (monochrome) icon: the glyph alone. Generated by tools/make_brand.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:translateX="{f(ox)}" android:translateY="{f(ox)}" android:scaleX="{f(k)}" android:scaleY="{f(k)}">
        <path android:strokeColor="#FFFFFFFF" android:strokeWidth="{SW}" android:strokeLineCap="round" android:pathData="{LOOP}" />
        <path android:fillColor="#FFFFFFFF" android:strokeColor="#FFFFFFFF" android:strokeWidth="16" android:strokeLineJoin="round" android:pathData="{ARROW}" />
        <group android:translateX="{f(NX)}" android:translateY="{f(NY)}" android:scaleX="{NS}" android:scaleY="{NS}">
            <path android:fillColor="#FFFFFFFF" android:pathData="{NOTE}" />
        </group>
    </group>
</vector>
''')

    # banner 320x180 dp (xhdpi: 640x360): the colour field, the glass glyph, "encore"
    d, w, xh = text_path(WORD, 150, tracking=-3)
    gsz = 0.44                                   # glyph scale in banner px (1024 -> ~450)
    half = (R + SW / 2) * 1.16 * gsz
    gap = 44
    total = 2 * half + gap + w
    left = (1280 - total) / 2
    gx = left + half - CX * gsz
    gy = 360 - CY * gsz
    tx = left + 2 * half + gap
    ty = 360 + xh / 2
    banner_body = (f'<g transform="scale(1.25,0.703125)">{background()}</g>'
                   f'<g transform="translate({f(gx)},{f(gy)}) scale({gsz})">{scaled(glass_glyph(), 1.16)}</g>'
                   f'<g transform="translate({f(tx)},{f(ty)})"><path d="{d}" fill="#fff"/></g>')
    render(svg("0 0 1280 720", banner_body, 640, 360), os.path.join(res, "drawable-xhdpi/banner.png"), 640, 360)

    # wordmark for the splash: 150x36 dp, lowercase, x-height centred
    d, w, xh = text_path(WORD, 40, tracking=-0.6)
    vw, vh = 150, 36
    s = min((vw - 4) / w, 24 / max(xh, 1) * 0.72)
    tx, ty = (vw - w * s) / 2, vh / 2 + xh * s / 2
    write(os.path.join(res, "drawable/wordmark.xml"), f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Splash wordmark "encore" (MainActivity.makeSplash). Inter Display Bold, OFL. Generated by tools/make_brand.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{vw}dp" android:height="{vh}dp" android:viewportWidth="{vw}" android:viewportHeight="{vh}">
    <group android:translateX="{f(tx)}" android:translateY="{f(ty)}" android:scaleX="{f(s)}" android:scaleY="{f(s)}">
        <path android:fillColor="#FFFFFFFF" android:pathData="{d}" />
    </group>
</vector>
''')

    if PREVIEW:
        render(svg("0 0 1024 1024", tile(), 512, 512), os.path.join(PREVIEW, "icon.png"), 512)
        render(svg(view_bleed, background() + scaled(glass_glyph(), 1.16), 432, 432), os.path.join(PREVIEW, "adaptive_full.png"), 432)
        render(svg("0 0 1280 720", banner_body, 640, 360), os.path.join(PREVIEW, "banner.png"), 960, 540)
    print("ok")


if __name__ == "__main__":
    main()
