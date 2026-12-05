#!/usr/bin/env python3
"""Make the black & white launcher icon (e-ink tablets) from V1's icon drawing, with 4 thicker staff lines.

    python3 tools/make_bw_icon.py ../parteb/app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.webp android/app/src/main/res

Writes mipmap-*/ic_launcher_bw_foreground.webp (adaptive icon foreground: the drawing in black, filling 85% of the
visible 72 dp, since the Onyx launcher draws its own frame on the edge of that area).
"""
from PIL import Image, ImageChops, ImageDraw, ImageFilter

# Measured on V1's 432 px foreground, after cropping to the drawing (178 x 164):
STAFF = [(66, 69), (80, 84), (94, 98), (109, 112), (123, 126)]   # rows of the 5 lines, soft edges included
NOTE_BOX = (70, 45, 130, 130)                                    # the note (head, stem, flag) is inside
FILL = 0.85   # share of the visible 72 dp the drawing fills

def glyph(src, lines=4, thick=4.5):
    fg = Image.open(src).convert('RGBA')
    r, g, b, a = fg.split()
    mask = ImageChops.multiply(b.point(lambda v: max(0, min(255, round((v - 60) * 255 / 195)))), a)
    gl = mask.crop(mask.point(lambda v: 255 if v > 40 else 0).getbbox())
    if lines == 5:
        return gl
    W, H = gl.size
    px = gl.load()
    base = gl.copy(); bp = base.load()
    for y0, y1 in STAFF:
        for y in range(y0, y1 + 1):
            # runs of ink in this row; a run reaching the staff's sides is the line, a run in the middle is the note
            x = 0
            while x < W:
                if px[x, y] <= 100:
                    # not ink (or the line's soft edge): keep only what crosses the line (page sides, bar, stem)
                    bp[x, y] = min(px[x, y0 - 1], px[x, y1 + 1])
                    x += 1
                    continue
                s = x
                while x < W and px[x, y] > 100:
                    x += 1
                if s < 45 or x > 135:
                    for xx in range(s, x):
                        bp[xx, y] = min(px[xx, y0 - 1], px[xx, y1 + 1])
    # the note, with a thin white gap around it like the original
    box = Image.new('L', (W, H), 0); ImageDraw.Draw(box).rectangle(NOTE_BOX, fill=255)
    note = ImageChops.multiply(base, box)
    halo = note.point(lambda v: 255 if v > 60 else 0).filter(ImageFilter.MaxFilter(5))
    # new lines, drawn 4x larger then reduced (smooth edges)
    k = 4
    big = Image.new('L', (W * k, H * k), 0)
    d = ImageDraw.Draw(big)
    top, bottom = 67.5, 124.5
    for i in range(lines):
        c = top + (bottom - top) * i / (lines - 1)
        d.rectangle((4 * k, (c - thick / 2) * k, 177 * k, (c + thick / 2) * k), fill=255)
    ln = ImageChops.subtract(big.resize((W, H), Image.LANCZOS), halo)
    out = ImageChops.lighter(base, ln)
    return out.point(lambda v: max(0, min(255, round((v - 50) * 255 / 160))))   # no grey leftovers


def main():
    import sys
    src, res = sys.argv[1], sys.argv[2]
    gl = glyph(src)
    for d, px in {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}.items():
        k = px * 72 / 108 * FILL / max(gl.size)
        gw, gh = round(gl.width * k), round(gl.height * k)
        m = gl.resize((gw, gh), Image.LANCZOS).point(lambda v: max(0, min(255, round((v - 40) * 255 / 175))))
        canvas = Image.new('L', (px, px), 0)
        canvas.paste(m, ((px - gw) // 2, (px - gh) // 2))
        out = Image.new('RGBA', (px, px), (0, 0, 0, 0))
        out.paste(Image.new('RGBA', (px, px), (0, 0, 0, 255)), (0, 0), canvas)
        out.save(f'{res}/mipmap-{d}/ic_launcher_bw_foreground.webp', 'WEBP', lossless=True)
        print(d, px, gw, gh)


if __name__ == '__main__':
    main()
