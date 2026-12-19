#!/usr/bin/env python3
"""BillAgg v29 logo: artistic redesign, PIL 4x supersample -> 1024.

D 三溪入玉  three brush streams converge into a jade ring holding water-lines
E 枯木新芽账 branch + open ledger, sprout/ember/stream three colour accents
F 月账      jade crescent embracing a ledger, three coloured stars
No brand marks, no pseudo-Chinese / seal decoration.
"""
import math, os, random
from PIL import Image, ImageDraw, ImageFont, ImageFilter

SS = 4
S = 1024
N = S * SS
HERE = os.path.dirname(os.path.abspath(__file__))

GREEN = (52, 224, 130)
BLUE = (64, 165, 255)
ORANGE = (255, 166, 56)
JADE = (111, 211, 197)
JADE_PALE = (196, 240, 228)
PAPER = (243, 247, 240)
INK = (8, 38, 34)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def sc(pts):
    return [(x * SS, y * SS) for x, y in pts]


def background(glow=(512, 460), glow_col=(20, 78, 68), top=(10, 44, 42), bot=(3, 12, 12)):
    """Vertical ink-teal gradient + soft radial glow + fine grain."""
    img = Image.new("RGB", (N, N), bot)
    d = ImageDraw.Draw(img)
    for y in range(0, N, 8):
        t = y / N
        d.rectangle([0, y, N, y + 8], fill=lerp(top, bot, t ** 1.25))
    glow_img = Image.new("RGB", (N, N), (0, 0, 0))
    gd = ImageDraw.Draw(glow_img)
    cx, cy = glow[0] * SS, glow[1] * SS
    for r_frac, a in ((0.62, 26), (0.46, 40), (0.32, 58)):
        r = N * r_frac
        gd.ellipse([cx - r, cy - r, cx + r, cy + r],
                   fill=tuple(int(c * a / 255) for c in glow_col))
    glow_img = glow_img.filter(ImageFilter.GaussianBlur(N * 0.06))
    img = Image.fromarray(
        __import__("numpy").clip(
            __import__("numpy").asarray(img, dtype=int) +
            __import__("numpy").asarray(glow_img, dtype=int), 0, 255).astype("uint8"))
    # grain
    random.seed(29)
    noise = Image.effect_noise((N // 2, N // 2), 14).resize((N, N))
    img = Image.blend(img, Image.merge("RGB", (noise, noise, noise)), 0.045)
    return img.convert("RGBA")


def bezier(p0, p1, p2, p3, n=120):
    pts = []
    for i in range(n + 1):
        t = i / n; mt = 1 - t
        pts.append((mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0],
                    mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]))
    return pts


def ribbon(pts, w0, w1, bulge=0.35):
    """Tapered brush ribbon polygon along a path (width w0->w1, swells mid)."""
    left, right = [], []
    for i, (x, y) in enumerate(pts):
        t = i / (len(pts) - 1)
        w = (w0 + (w1 - w0) * t) * (1 + bulge * math.sin(math.pi * t)) / 2
        x0, y0 = pts[max(0, i - 1)]; x1, y1 = pts[min(len(pts) - 1, i + 1)]
        dx, dy = x1 - x0, y1 - y0
        L = math.hypot(dx, dy) or 1
        nx, ny = -dy / L, dx / L
        left.append((x + nx * w, y + ny * w))
        right.append((x - nx * w, y - ny * w))
    return left + right[::-1]


def draw_ribbon(base, pts, w0, w1, color, alpha=235, bulge=0.35, glow=True):
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.polygon(sc(ribbon(pts, w0, w1, bulge)), fill=color + (alpha,))
    # pale core line for brush sheen
    core = ribbon(pts, w0 * 0.34, max(2, w1 * 0.3), bulge * 0.6)
    d.polygon(sc(core), fill=lerp(color, (255, 255, 255), 0.45) + (110,))
    if glow:
        g = layer.filter(ImageFilter.GaussianBlur(18 * SS // 2))
        base.alpha_composite(g)
    base.alpha_composite(layer)
    return base


def dot(base, cx, cy, r, color, alpha=255, glow_r=0):
    if glow_r:
        g = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        gd = ImageDraw.Draw(g)
        gd.ellipse(sc([(cx - glow_r, cy - glow_r), (cx + glow_r, cy + glow_r)]),
                   fill=color + (90,))
        base.alpha_composite(g.filter(ImageFilter.GaussianBlur(16 * SS // 2)))
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(layer).ellipse(sc([(cx - r, cy - r), (cx + r, cy + r)]),
                                  fill=color + (alpha,))
    base.alpha_composite(layer)
    return base


def arc_brush(base, cx, cy, R, width, start, end, col0, col1, alpha=255):
    """Arc drawn as many short tapered segments -> gradient + brush ends."""
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    steps = 140
    for i in range(steps):
        t = i / steps
        a0 = math.radians(start + (end - start) * t)
        a1 = math.radians(start + (end - start) * (i + 1) / steps)
        taper = min(1.0, min(t, 1 - t) * 9 + 0.25)
        w = width * taper * SS / 2
        for a in (a0, a1):
            x, y = cx + R * math.cos(a), cy + R * math.sin(a)
            d.ellipse([x * SS - w, y * SS - w, x * SS + w, y * SS + w],
                      fill=lerp(col0, col1, t) + (alpha,))
    g = layer.filter(ImageFilter.GaussianBlur(10 * SS // 2))
    base.alpha_composite(g)
    base.alpha_composite(layer)
    return base


def ledger_page(base, x0, y0, x1, y1, radius=42, lines=3, line_col=INK,
                paper=PAPER, spine=True):
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    # soft shadow
    sh = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle(
        sc([(x0 + 10, y0 + 22), (x1 + 10, y1 + 22)]), radius=radius * SS,
        fill=(0, 0, 0, 150))
    base.alpha_composite(sh.filter(ImageFilter.GaussianBlur(18 * SS // 2)))
    # paper with slight vertical gradient via mask
    grad = Image.new("RGB", (N, N))
    gd = ImageDraw.Draw(grad)
    for y in range(0, N, 16):
        gd.rectangle([0, y, N, y + 16],
                     fill=lerp((252, 253, 248), (222, 233, 224), y / N))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).rounded_rectangle(sc([(x0, y0), (x1, y1)]),
                                           radius=radius * SS, fill=255)
    base.paste(grad, (0, 0), mask)
    d = ImageDraw.Draw(base)
    if spine:
        sx = x0 + (x1 - x0) * 0.17
        draw_ribbon(base, [(sx, y0 + 36), (sx, (y0 + y1) / 2), (sx, y1 - 36)],
                    15, 15, JADE, alpha=230, bulge=0, glow=False)
        d = ImageDraw.Draw(base)
    lx0 = x0 + (x1 - x0) * 0.34
    lx1 = x1 - (x1 - x0) * 0.15
    for i in range(lines):
        y = y0 + (y1 - y0) * (0.30 + 0.20 * i)
        end = lx1 if i < lines - 1 else lx0 + (lx1 - lx0) * 0.6
        draw_ribbon(base, bezier((lx0, y), (lx0 + 60, y - 7), (end - 60, y + 7), (end, y)),
                    19, 13, line_col, alpha=235, bulge=0.08, glow=False)
    return base


def finish(img):
    return img.convert("RGB").resize((S, S), Image.LANCZOS)


# ---------------- D 三溪入玉 ----------------
def concept_d():
    img = background(glow=(590, 500))
    cx, cy, R = 592, 512, 272
    # three streams from left, converging to ring mouth at (cx-R, cy)
    streams = [
        (GREEN, (150, 238), (360, 250), (430, 400), (372, 478)),
        (BLUE, (118, 512), (300, 512), (420, 512), (352, 512)),
        (ORANGE, (150, 786), (360, 774), (430, 624), (372, 546)),
    ]
    for color, p0, p1, p2, p3 in streams:
        draw_ribbon(img, bezier(p0, p1, p2, p3), 40, 88, color, alpha=232)
        dot(img, p0[0], p0[1], 34, color, glow_r=76)
    # jade ring, gap facing left where streams enter (angles: 0=east, cw)
    arc_brush(img, cx, cy, R, 76, 205, 155 + 360, JADE_PALE, JADE)
    # inside: ledger as mountain-water horizontal lines (no box, breathing room)
    for i, (yy, half, col) in enumerate(((430, 128, PAPER), (512, 152, JADE_PALE),
                                          (594, 104, PAPER))):
        pts = bezier((cx - half, yy), (cx - half * 0.3, yy - 26),
                     (cx + half * 0.3, yy + 26), (cx + half, yy))
        draw_ribbon(img, pts, 34, 20, col, alpha=248, bulge=0.15, glow=False)
    # small jade dot = spring / source heart
    dot(img, cx, 512, 17, JADE, glow_r=52)
    return finish(img)


# ---------------- E 枯木新芽账 ----------------
def concept_e():
    img = background(glow=(560, 430), top=(12, 40, 38))
    # open ledger: two curved pages centre-right
    # branch first (behind pages at base, twigs over)
    branch = bezier((120, 900), (300, 760), (420, 700), (520, 640))
    draw_ribbon(img, branch, 88, 26, (46, 34, 26), alpha=255, bulge=0.1, glow=False)
    draw_ribbon(img, bezier((300, 768), (380, 660), (430, 600), (470, 520)),
                30, 8, (52, 40, 30), alpha=255, bulge=0.1, glow=False)
    draw_ribbon(img, bezier((210, 832), (300, 830), (380, 850), (470, 880)),
                24, 6, (52, 40, 30), alpha=255, bulge=0.1, glow=False)
    # pages: left page + right page as polygons with curved top
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    sh = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(sh).polygon(sc([(330, 360), (560, 300), (800, 360),
                                   (800, 700), (560, 640), (330, 700)]),
                               fill=(0, 0, 0, 150))
    img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(20 * SS // 2)))
    left_page = bezier((330, 368), (440, 322), (500, 308), (562, 306)) + \
        [(562, 646)] + bezier((562, 646), (470, 662), (400, 682), (330, 704))
    right_page = bezier((562, 306), (640, 308), (720, 330), (798, 368)) + \
        [(798, 704)] + bezier((798, 704), (720, 678), (640, 656), (562, 646))
    d.polygon(sc(left_page), fill=(232, 240, 230, 255))
    d.polygon(sc(right_page), fill=PAPER + (255,))
    img.alpha_composite(layer)
    # centre fold
    draw_ribbon(img, [(562, 312), (562, 480), (562, 640)], 13, 13, JADE,
                alpha=220, bulge=0, glow=False)
    # ruled lines both pages
    for i in range(3):
        y = 420 + i * 78
        draw_ribbon(img, bezier((382, y), (440, y - 8), (480, y - 12), (516, y - 14)),
                    17, 12, INK, alpha=225, bulge=0.05, glow=False)
        draw_ribbon(img, bezier((610, y - 14), (660, y - 10), (700, y - 4), (752, y + 2)),
                    17, 12, INK, alpha=225, bulge=0.05, glow=False)
    # sprout: stem + two leaves above fold
    draw_ribbon(img, bezier((562, 306), (560, 256), (566, 220), (574, 186)),
                17, 9, GREEN, alpha=255, bulge=0.1)
    for (ex, ey, cx1, cy1) in ((452, 168, 500, 240), (700, 150, 640, 232)):
        leaf = bezier((574, 192), (cx1, cy1), (ex + 30, ey + 66), (ex, ey)) + \
            bezier((ex, ey), (ex + 86, ey + 6), (cx1 + 40, cy1 - 34), (574, 192))[::-1]
        lay = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        ImageDraw.Draw(lay).polygon(sc(leaf), fill=GREEN + (242,))
        img.alpha_composite(lay)
    # ember dot (orange) on branch + blue stream stroke below
    dot(img, 252, 796, 30, ORANGE, glow_r=88)
    dot(img, 252, 796, 13, (255, 214, 150))
    draw_ribbon(img, bezier((180, 930), (420, 884), (640, 946), (862, 896)),
                34, 12, BLUE, alpha=215)
    return finish(img)


# ---------------- F 月账 ----------------
def concept_f():
    img = background(glow=(470, 470), top=(8, 36, 44), bot=(2, 10, 16),
                     glow_col=(18, 70, 74))
    # faint stars
    random.seed(7)
    for _ in range(46):
        x, y = random.uniform(60, 964), random.uniform(50, 700)
        r = random.uniform(2.5, 6)
        dot(img, x, y, r, (210, 235, 230), alpha=random.randint(50, 130))
    # crescent: big circle minus offset circle, jade gradient via mask
    cres = Image.new("L", (N, N), 0)
    cd = ImageDraw.Draw(cres)
    cd.ellipse(sc([(172, 172), (852, 852)]), fill=255)
    cd.ellipse(sc([(330, 128), (940, 738)]), fill=0)
    grad = Image.new("RGB", (N, N))
    gd = ImageDraw.Draw(grad)
    for y in range(0, N, 16):
        gd.rectangle([0, y, N, y + 16],
                     fill=lerp((214, 246, 232), (84, 196, 178), y / N))
    glow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    glow.paste(Image.new("RGB", (N, N), JADE), (0, 0), cres)
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(26 * SS // 2)))
    img.paste(grad, (0, 0), cres)
    # ledger nestled in the crescent's embrace, right of centre
    ledger_page(img, 452, 352, 742, 712, radius=40)
    # three coloured stars
    for (x, y, col, r) in ((800, 252, BLUE, 34), (866, 430, ORANGE, 27),
                           (812, 640, GREEN, 24)):
        dot(img, x, y, r, col, glow_r=r * 2.0)
        dot(img, x, y, r * 0.42, (255, 255, 255), alpha=235)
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
    labels = ["D 三溪入玉", "E 枯木新芽账", "F 月账"]
    notes = ["三溪汇入玉环，山水为账", "枯木托账，新芽一点绿", "玉月环抱账本，三星点睛"]
    colw, W, H = 560, 560 * 3 + 80, 1180
    img = Image.new("RGB", (W, H), (22, 24, 24))
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 44)
    small = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 30)
    for i, icon in enumerate(icons):
        x = 40 + i * colw
        img.paste(masked(icon, 440, "rounded"), (x + 40, 50), masked(icon, 440, "rounded"))
        d.text((x + 260, 530), labels[i], font=font, fill=(240, 240, 240), anchor="ma")
        d.text((x + 260, 600), notes[i], font=small, fill=(160, 165, 162), anchor="ma")
        img.paste(masked(icon, 150, "circle"), (x + 60, 690), masked(icon, 150, "circle"))
        img.paste(masked(icon, 150, "rounded"), (x + 250, 690), masked(icon, 150, "rounded"))
        img.paste(masked(icon, 48, "rounded"), (x + 450, 700), masked(icon, 48, "rounded"))
        img.paste(masked(icon, 48, "circle"), (x + 450, 770), masked(icon, 48, "circle"))
        d.text((x + 135, 860), "圆形遮罩", font=small, fill=(160, 165, 162), anchor="ma")
        d.text((x + 325, 860), "圆角遮罩", font=small, fill=(160, 165, 162), anchor="ma")
        d.text((x + 474, 860), "48px", font=small, fill=(160, 165, 162), anchor="ma")
        tiny = masked(icon, 48, "rounded").resize((192, 192), Image.NEAREST)
        bg = Image.new("RGBA", (192, 192), (40, 44, 42, 255))
        bg.alpha_composite(tiny)
        img.paste(bg.convert("RGB"), (x + 164, 930))
        d.text((x + 260, 1140), "48px 放大看像素", font=small, fill=(160, 165, 162), anchor="ma")
    return img


def export_assets(final):
    final.save(os.path.join(HERE, "logo-final-1024.png"))
    res = os.path.join(HERE, "..", "app", "src", "main", "res")
    for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96,
                     "xxhdpi": 144, "xxxhdpi": 192}.items():
        folder = os.path.join(res, "mipmap-" + name)
        os.makedirs(folder, exist_ok=True)
        final.resize((px, px), Image.LANCZOS).save(os.path.join(folder, "ic_launcher.png"))
        masked(final, px, "circle").save(os.path.join(folder, "ic_launcher_round.png"))
        print("mipmap-" + name, px)


if __name__ == "__main__":
    icons = [concept_d(), concept_e(), concept_f()]
    for icon, name in zip(icons, ["concept-d.png", "concept-e.png", "concept-f.png"]):
        icon.save(os.path.join(HERE, name))
        print(name, icon.size)
    sheet(icons).save(os.path.join(HERE, "icon-concepts-v29.png"))
    print("icon-concepts-v29.png done")
    export_assets(icons[1])  # chosen: E 枯木新芽账
