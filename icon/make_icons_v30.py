#!/usr/bin/env python3
"""BillAgg v30 logo: 信 > 达 > 雅 (truthful, then legible, then elegant).

G 三流汇账·雅版  three brush streams (green/blue/orange) converge into a ledger
H 三弧抱账·雅版  three tapered colour arcs embrace a ledger
I 三点入账        three coloured drops/streams fall into an open ledger
No brand marks, no pseudo-Chinese / seal decoration, no sprout/moon imagery
that could be misread as a reading / tree-planting / payment app.
"""
import math, os
from PIL import Image, ImageDraw, ImageFont
from make_icons_v29 import (SS, N, GREEN, BLUE, ORANGE, JADE, JADE_PALE,
                            PAPER, INK, background, bezier, draw_ribbon, dot,
                            arc_brush, ledger_page, finish, masked, sc)

HERE = os.path.dirname(os.path.abspath(__file__))


# ---------------- G 三流汇账·雅版 ----------------
def concept_g():
    img = background(glow=(610, 512))
    # ledger on the right, big and unmistakable (达: 账本明确)
    # streams first so their tips tuck under the ledger's left edge
    streams = [
        (GREEN, (168, 252), (340, 268), (452, 392), (566, 468)),
        (BLUE, (140, 512), (320, 512), (470, 512), (566, 512)),
        (ORANGE, (168, 772), (340, 756), (452, 632), (566, 556)),
    ]
    for color, p0, p1, p2, p3 in streams:
        # brush rhythm: thick at source dot, swelling, tapering into the book
        draw_ribbon(img, bezier(p0, p1, p2, p3), 58, 40, color, alpha=238, bulge=0.22)
        dot(img, p0[0], p0[1], 44, color, glow_r=84)
        dot(img, p0[0], p0[1], 17, (255, 255, 255), alpha=215)
    ledger_page(img, 548, 292, 884, 732, radius=46, lines=3)
    # jade convergence point on the spine where the three streams land
    dot(img, 606, 512, 20, JADE, glow_r=56)
    dot(img, 606, 512, 8, (255, 255, 255), alpha=235)
    return finish(img)


# ---------------- H 三弧抱账·雅版 ----------------
def concept_h():
    img = background(glow=(512, 512))
    cx, cy, R = 512, 512, 302
    # three tapered arcs, gaps at upper-right / lower-left / lower-right
    # screen angles (y down): top=270 right=0 bottom=90 left=180; 3x100deg + gaps
    arc_brush(img, cx, cy, R, 92, 220, 320, BLUE, (96, 140, 255))     # top blue
    arc_brush(img, cx, cy, R, 92, 340, 440, ORANGE, (255, 196, 84))   # right-bottom orange
    arc_brush(img, cx, cy, R, 92, 100, 200, GREEN, (52, 224, 170))    # bottom-left green
    # ledger centre; ruled lines gently wavy like water (雅, restrained)
    ledger_page(img, 372, 330, 652, 694, radius=42, lines=0)
    for i in range(3):
        y = 442 + i * 76
        end = 590 if i < 2 else 540
        draw_ribbon(img, bezier((468, y), (510, y - 10), (548, y + 10), (end, y)),
                    20, 13, INK, alpha=235, bulge=0.08, glow=False)
    return finish(img)


# ---------------- I 三点入账 ----------------
def concept_i():
    img = background(glow=(512, 560))
    # three short streams falling from coloured dots into the open book's fold
    streams = [
        (GREEN, (300, 196), (360, 330), (440, 440), (500, 540)),
        (BLUE, (512, 168), (512, 320), (512, 450), (512, 540)),
        (ORANGE, (724, 196), (664, 330), (584, 440), (524, 540)),
    ]
    for color, p0, p1, p2, p3 in streams:
        draw_ribbon(img, bezier(p0, p1, p2, p3), 52, 30, color, alpha=238, bulge=0.18)
        dot(img, p0[0], p0[1], 46, color, glow_r=88)
        dot(img, p0[0], p0[1], 18, (255, 255, 255), alpha=215)
    # open ledger, two pages
    layer = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    left = bezier((252, 596), (380, 548), (460, 536), (512, 534)) + [(512, 836)] + \
        bezier((512, 836), (420, 848), (330, 866), (252, 890))
    right = bezier((512, 534), (564, 536), (644, 548), (772, 596)) + [(772, 890)] + \
        bezier((772, 890), (694, 866), (604, 848), (512, 836))
    d.polygon(sc(left), fill=(232, 240, 230, 255))
    d.polygon(sc(right), fill=PAPER + (255,))
    img.alpha_composite(layer)
    draw_ribbon(img, [(512, 540), (512, 690), (512, 830)], 14, 14, JADE,
                alpha=225, bulge=0, glow=False)
    for i in range(3):
        y = 648 + i * 66
        draw_ribbon(img, bezier((312, y), (380, y - 8), (430, y - 12), (472, y - 14)),
                    18, 12, INK, alpha=228, bulge=0.05, glow=False)
        draw_ribbon(img, bezier((552, y - 14), (610, y - 10), (670, y - 4), (712, y + 2)),
                    18, 12, INK, alpha=228, bulge=0.05, glow=False)
    dot(img, 512, 534, 19, JADE, glow_r=54)
    return finish(img)


def sheet(icons):
    labels = ["G 三流汇账·雅版", "H 三弧抱账·雅版", "I 三点入账"]
    notes = ["三源流向一本账，动作最明确", "三弧环抱，聚合靠暗示", "三点落入账本，极简"]
    scores = ["信9 · 达10 · 雅8", "信9 · 达8 · 雅9", "信8 · 达8 · 雅8"]
    colw, W, H = 560, 560 * 3 + 80, 1240
    img = Image.new("RGB", (W, H), (22, 24, 24))
    d = ImageDraw.Draw(img)
    font = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 44)
    small = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 30)
    for i, icon in enumerate(icons):
        x = 40 + i * colw
        img.paste(masked(icon, 440, "rounded"), (x + 40, 50), masked(icon, 440, "rounded"))
        d.text((x + 260, 530), labels[i], font=font, fill=(240, 240, 240), anchor="ma")
        d.text((x + 260, 600), notes[i], font=small, fill=(160, 165, 162), anchor="ma")
        d.text((x + 260, 648), scores[i], font=small, fill=(150, 220, 205), anchor="ma")
        img.paste(masked(icon, 150, "circle"), (x + 60, 730), masked(icon, 150, "circle"))
        img.paste(masked(icon, 150, "rounded"), (x + 250, 730), masked(icon, 150, "rounded"))
        img.paste(masked(icon, 48, "rounded"), (x + 450, 740), masked(icon, 48, "rounded"))
        img.paste(masked(icon, 48, "circle"), (x + 450, 810), masked(icon, 48, "circle"))
        d.text((x + 135, 900), "圆形遮罩", font=small, fill=(160, 165, 162), anchor="ma")
        d.text((x + 325, 900), "圆角遮罩", font=small, fill=(160, 165, 162), anchor="ma")
        d.text((x + 474, 900), "48px", font=small, fill=(160, 165, 162), anchor="ma")
        tiny = masked(icon, 48, "rounded").resize((192, 192), Image.NEAREST)
        bg = Image.new("RGBA", (192, 192), (40, 44, 42, 255))
        bg.alpha_composite(tiny)
        img.paste(bg.convert("RGB"), (x + 164, 960))
        d.text((x + 260, 1170), "48px 放大看像素", font=small, fill=(160, 165, 162), anchor="ma")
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
    icons = [concept_g(), concept_h(), concept_i()]
    for icon, name in zip(icons, ["concept-g.png", "concept-h.png", "concept-i.png"]):
        icon.save(os.path.join(HERE, name))
        print(name, icon.size)
    sheet(icons).save(os.path.join(HERE, "icon-concepts-v30.png"))
    print("icon-concepts-v30.png done")
    export_assets(icons[1])  # chosen: H 三弧抱账 (Kumu 选定, v31)
