#!/usr/bin/env python3
"""BillAgg v28 logo: three original concepts, drawn with PIL at 3x supersample.

Concept: three sources (WeChat green / Alipay blue / meal-card orange)
converge into one ledger. No brand marks, no pseudo-Chinese decoration.
Colors follow the app: deep teal-black ground, jade accent (#6FD3C5).
"""
import math, os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

SS = 3
S = 1024
GREEN = (43, 217, 107)    # source 1
BLUE = (46, 155, 255)     # source 2
ORANGE = (255, 159, 46)   # source 3
JADE = (111, 211, 197)
WHITE = (245, 248, 247)
INK = (10, 46, 42)
HERE = os.path.dirname(os.path.abspath(__file__))


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def background(size=S):
    """Radial deep teal-black ground, lighter toward upper centre."""
    n = size * SS
    img = Image.new("RGB", (n, n), (4, 10, 9))
    d = ImageDraw.Draw(img)
    cx, cy = n * 0.5, n * 0.42
    maxr = n * 0.85
    steps = 90
    for i in range(steps, 0, -1):
        r = maxr * i / steps
        t = 1 - i / steps
        col = lerp((5, 12, 11), (18, 64, 58), t ** 1.6)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col)
    return img


def finish(img, size=S):
    return img.resize((size, size), Image.LANCZOS)


def bezier(p0, p1, p2, p3, n=80):
    pts = []
    for i in range(n + 1):
        t = i / n
        mt = 1 - t
        x = mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]
        pts.append((x * SS, y * SS))
    return pts


def thick_line(d, pts, width, color):
    # stamp circles along the path: PIL joint="curve" leaves hatch artefacts
    r = width * SS / 2
    dense = []
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        n = max(1, int(math.hypot(x1 - x0, y1 - y0) / (r * 0.4)))
        dense += [(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n) for i in range(n)]
    dense.append(pts[-1])
    for (x, y) in dense:
        d.ellipse([x - r, y - r, x + r, y + r], fill=color)


def dot(d, cx, cy, r, color):
    d.ellipse([(cx - r) * SS, (cy - r) * SS, (cx + r) * SS, (cy + r) * SS], fill=color)


def ledger(d, x0, y0, x1, y1, radius=44):
    """White ledger/book with teal ruled lines and a jade spine."""
    d.rounded_rectangle([x0 * SS, y0 * SS, x1 * SS, y1 * SS],
                        radius=radius * SS, fill=WHITE)
    spine = x0 + (x1 - x0) * 0.16
    d.line([(spine * SS, (y0 + 34) * SS), (spine * SS, (y1 - 34) * SS)],
           fill=JADE, width=int(13 * SS))
    lx0 = spine + (x1 - x0) * 0.14
    lx1 = x1 - (x1 - x0) * 0.14
    h = y1 - y0
    for i, frac in enumerate((0.30, 0.50, 0.70)):
        y = y0 + h * frac
        end = lx1 if i < 2 else lx0 + (lx1 - lx0) * 0.62
        d.line([(lx0 * SS, y * SS), (end * SS, y * SS)],
               fill=INK, width=int(17 * SS))
        r = 8.5 * SS
        d.ellipse([lx0 * SS - r, y * SS - r, lx0 * SS + r, y * SS + r], fill=INK)
        d.ellipse([end * SS - r, y * SS - r, end * SS + r, y * SS + r], fill=INK)


def concept_a():
    """A: three streams converge into the ledger."""
    img = background()
    d = ImageDraw.Draw(img)
    end = (470, 512)
    streams = [
        (GREEN, (215, 268), (360, 268), (380, 470)),
        (BLUE, (180, 512), (330, 512), (400, 512)),
        (ORANGE, (215, 756), (360, 756), (380, 554)),
    ]
    for color, p0, p1, p2 in streams:
        thick_line(d, bezier(p0, p1, p2, end), 62, color)
        dot(d, p0[0], p0[1], 56, color)
    ledger(d, 438, 288, 812, 736)
    return finish(img)


def concept_b():
    """B: three dots in a ring around a yen-sign negative-space centre."""
    img = background()
    d = ImageDraw.Draw(img)
    cx, cy, R = 512, 512, 305
    # faint connecting ring
    d.ellipse([(cx - R) * SS, (cy - R) * SS, (cx + R) * SS, (cy + R) * SS],
              outline=(38, 84, 78), width=int(26 * SS))
    for color, ang in ((BLUE, -90), (GREEN, 150), (ORANGE, 30)):
        a = math.radians(ang)
        dot(d, cx + R * math.cos(a), cy + R * math.sin(a), 92, color)
    # yen sign, bold geometric strokes
    w = 58
    thick_line(d, [(392 * SS, 348 * SS), (512 * SS, 512 * SS)], w, WHITE)
    thick_line(d, [(632 * SS, 348 * SS), (512 * SS, 512 * SS)], w, WHITE)
    thick_line(d, [(512 * SS, 512 * SS), (512 * SS, 706 * SS)], w, WHITE)
    for y in (548, 618):
        thick_line(d, [(404 * SS, y * SS), (620 * SS, y * SS)], 44, WHITE)
    return finish(img)


def arc(d, cx, cy, R, width, start, end, color):
    box = [(cx - R) * SS, (cy - R) * SS, (cx + R) * SS, (cy + R) * SS]
    d.arc(box, start=start, end=end, fill=color, width=int(width * SS))
    for ang in (start, end):  # round caps
        a = math.radians(ang)
        dot(d, cx + R * math.cos(a), cy + R * math.sin(a), width / 2, color)


def concept_c():
    """C: jade ring split into three source-coloured arcs, ledger at centre."""
    img = background()
    d = ImageDraw.Draw(img)
    cx, cy, R, W = 512, 512, 302, 96
    gap = 11
    # PIL angles: 0 = east, increasing clockwise. Top arc centred on 270.
    # flat arc ends (no cap dots: they read as bone joints at small size)
    for start, end, color in ((270 - 60 + gap, 270 + 60 - gap, BLUE),
                              (30 - 60 + gap, 30 + 60 - gap, ORANGE),
                              (150 - 60 + gap, 150 + 60 - gap, GREEN)):
        box = [(cx - R) * SS, (cy - R) * SS, (cx + R) * SS, (cy + R) * SS]
        d.arc(box, start=start, end=end, fill=color, width=int(W * SS))
    ledger(d, 376, 338, 648, 686, radius=40)
    return finish(img)


def masked(icon, size, shape):
    im = icon.resize((size, size), Image.LANCZOS).convert("RGBA")
    m = Image.new("L", (size * 4, size * 4), 0)
    md = ImageDraw.Draw(m)
    if shape == "circle":
        md.ellipse([0, 0, size * 4, size * 4], fill=255)
    else:
        md.rounded_rectangle([0, 0, size * 4, size * 4], radius=size * 4 * 0.24, fill=255)
    im.putalpha(m.resize((size, size), Image.LANCZOS))
    return im


def sheet(icons):
    labels = ["A 三流汇账本", "B 三点成环 · ¥", "C 玉环三色弧"]
    notes = ["故事最完整，小尺寸略忙", "符号直白，¥ 易与支付混淆", "最简洁，小尺寸最可辨"]
    colw, W, H = 560, 560 * 3 + 80, 1180
    img = Image.new("RGB", (W, H), (24, 24, 26))
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 44)
    small = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 30)
    for i, icon in enumerate(icons):
        x = 40 + i * colw
        img.paste(masked(icon, 440, "rounded"), (x + 40, 50), masked(icon, 440, "rounded"))
        d.text((x + 260, 530), labels[i], font=font, fill=(240, 240, 240), anchor="ma")
        d.text((x + 260, 600), notes[i], font=small, fill=(160, 160, 165), anchor="ma")
        # desktop masks + tiny sizes
        img.paste(masked(icon, 150, "circle"), (x + 60, 690), masked(icon, 150, "circle"))
        img.paste(masked(icon, 150, "rounded"), (x + 250, 690), masked(icon, 150, "rounded"))
        img.paste(masked(icon, 48, "rounded"), (x + 450, 700), masked(icon, 48, "rounded"))
        img.paste(masked(icon, 48, "circle"), (x + 450, 770), masked(icon, 48, "circle"))
        d.text((x + 135, 860), "圆形遮罩", font=small, fill=(160, 160, 165), anchor="ma")
        d.text((x + 325, 860), "圆角遮罩", font=small, fill=(160, 160, 165), anchor="ma")
        d.text((x + 474, 860), "48px", font=small, fill=(160, 160, 165), anchor="ma")
        # 48px enlarged with nearest neighbour so pixels can be judged
        tiny = masked(icon, 48, "rounded").resize((192, 192), Image.NEAREST)
        bg = Image.new("RGBA", (192, 192), (40, 40, 44, 255))
        bg.alpha_composite(tiny)
        img.paste(bg.convert("RGB"), (x + 164, 930))
        d.text((x + 260, 1140), "48px 放大看像素", font=small, fill=(160, 160, 165), anchor="ma")
    return img


def export_assets(final):
    """Chosen concept C -> final 1024 + legacy mipmap densities + round."""
    final.save(os.path.join(HERE, "logo-final-1024.png"))
    res = os.path.join(HERE, "..", "app", "src", "main", "res")
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, px in densities.items():
        folder = os.path.join(res, "mipmap-" + name)
        os.makedirs(folder, exist_ok=True)
        final.resize((px, px), Image.LANCZOS).save(
            os.path.join(folder, "ic_launcher.png"))
        masked(final, px, "circle").save(
            os.path.join(folder, "ic_launcher_round.png"))
        print("mipmap-" + name, px)


if __name__ == "__main__":
    icons = [concept_a(), concept_b(), concept_c()]
    names = ["concept-a.png", "concept-b.png", "concept-c.png"]
    for icon, name in zip(icons, names):
        icon.save(os.path.join(HERE, name))
        print(name, icon.size)
    sheet(icons).save(os.path.join(HERE, "icon-concepts.png"))
    print("icon-concepts.png done")
    export_assets(icons[2])  # chosen: C 玉环三色弧
