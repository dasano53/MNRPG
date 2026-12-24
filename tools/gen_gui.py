"""상자형 창(상점·권능)의 도트 배경, 권능 아이콘, 단추 그림을 packs/rpg 에 생성한다.

사용법 (MNSEVER 폴더에서):  python tools/gen_gui.py
미리보기: build/gui_preview.png

상자 창 제목 자리에 폰트 jhrpg:gui 의 그림 글자를 넣어 배경으로 쓴다. 아이템은 그 위에 놓인다.
글리프 코드·좌표는 plugin 의 ChestUi.java 와 반드시 같아야 한다.
좌표는 모두 상자 창의 왼쪽 위가 (0, 0). 칸 (열, 줄) 의 아이템은 (8 + 열*18, 18 + 줄*18) 에 그려진다.
"""
import json
import math
import random
import re
from pathlib import Path
from PIL import Image, ImageDraw

from emblems import mix

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "packs/rpg/assets/jhrpg"

# ChestUi.java 와 같은 값
SIDE, TOP = 22, 32                 # 창 밖으로 나가는 장식의 폭과 높이
W = 176 + SIDE * 2                 # 글리프는 256px 을 넘을 수 없다
SHOP_BG, SKILL_BG, TAB, ALTAR = 0xE000, 0xE001, 0xE002, 0xE003
DIGITS = "0123456789,"
DIGIT_W, DIGIT_Y = 6, 22
SHOP_ROWS, SKILL_ROWS = 4, 5

INK = (24, 16, 20, 255)


def rgb(h, a=255):
    return (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16), a)


def c4(c):
    return tuple(c[:3]) + (255,)


class Canvas:
    """창 좌표로 그리는 도화지"""

    def __init__(self, rows):
        self.rows, self.gui_h = rows, 114 + rows * 18
        self.img = Image.new("RGBA", (W, TOP + self.gui_h + 6), (0, 0, 0, 0))
        self.d = ImageDraw.Draw(self.img)

    def p(self, pts):
        return [(x + SIDE, y + TOP) for x, y in pts]

    def rect(self, x0, y0, x1, y1, fill, outline=None):
        self.d.rectangle(self.p([(x0, y0), (x1, y1)]), fill=fill, outline=outline)

    def line(self, *pts, fill, width=1):
        self.d.line(self.p(pts), fill=fill, width=width)

    def poly(self, *pts, fill, outline=None):
        self.d.polygon(self.p(pts), fill=fill, outline=outline)

    def oval(self, x0, y0, x1, y1, fill=None, outline=None):
        self.d.ellipse(self.p([(x0, y0), (x1, y1)]), fill=fill, outline=outline)

    def dot(self, x, y, c):
        if 0 <= x + SIDE < W and 0 <= y + TOP < self.img.height:
            self.img.putpixel((x + SIDE, y + TOP), c)

    def grad(self, x0, y0, x1, y1, top, bottom):
        for y in range(y0, y1 + 1):
            self.line((x0, y), (x1, y), fill=c4(mix(top, bottom, (y - y0) / max(1, y1 - y0))))

    def plank(self, x0, y0, x1, y1, base, seed=0, vertical=False):
        """나뭇결이 있는 판자"""
        r = random.Random(seed)
        light, dark = c4(mix(base, (255, 236, 200), 0.28)), c4(mix(base, (30, 12, 10), 0.4))
        self.rect(x0, y0, x1, y1, base, INK)
        self.line((x0 + 1, y0 + 1), (x1 - 1, y0 + 1), fill=light)
        self.line((x0 + 1, y0 + 1), (x0 + 1, y1 - 1), fill=light)
        self.line((x0 + 1, y1 - 1), (x1 - 1, y1 - 1), fill=dark)
        self.line((x1 - 1, y0 + 2), (x1 - 1, y1 - 1), fill=dark)
        grain = c4(mix(base, (30, 12, 10), 0.16))
        for _ in range((x1 - x0) * (y1 - y0) // 90):
            x, y, n = r.randint(x0 + 3, max(x0 + 3, x1 - 4)), r.randint(y0 + 3, max(y0 + 3, y1 - 4)), r.randint(2, 8)
            end = (x, min(y + n, y1 - 3)) if vertical else (min(x + n, x1 - 3), y)
            self.line((x, y), end, fill=grain)

    def slot(self, x, y, fill, dark, light):
        """아이템이 (x, y) 에 놓이는 칸"""
        self.rect(x - 1, y - 1, x + 16, y + 16, fill)
        self.line((x - 1, y + 16), (x - 1, y - 1), (x + 16, y - 1), fill=dark)
        self.line((x, y + 16), (x + 16, y + 16), (x + 16, y), fill=light)

    def inventory(self, fill, dark, light):
        y0 = 31 + self.rows * 18
        for row in range(4):
            for col in range(9):
                self.slot(8 + col * 18, y0 + (58 if row == 3 else row * 18), fill, dark, light)

    def finish(self):
        # 글리프 폭은 투명하지 않은 마지막 열로 정해지므로 끝 열이 비면 안 된다
        if not any(self.img.getpixel((W - 1, y))[3] for y in range(self.img.height)):
            self.img.putpixel((W - 1, self.img.height - 1), (0, 0, 0, 1))
        return self.img


# ───────────────────────── 제목 글씨 (직접 그린 획) ─────────────────────────
STROKES = {
    "상": [[(6, 0), (6, 3), (1, 9)], [(6, 3), (11, 9)], [(15, 0), (15, 11)], [(15, 5), (19, 5)], (5, 12, 16, 20)],
    "점": [[(1, 1), (11, 1)], [(6, 1), (6, 4), (1, 9)], [(6, 4), (11, 9)], [(17, 0), (17, 11)], [(13, 5), (17, 5)],
          [(5, 14), (17, 14), (17, 20), (5, 20), (5, 14)]],
    "권": [[(2, 1), (11, 1), (11, 5)], [(0, 8), (13, 8)], [(7, 8), (7, 12)], [(18, 0), (18, 14)], [(13, 12), (18, 12)],
          [(4, 15), (4, 20), (18, 20)]],
    "능": [[(4, 0), (4, 6), (17, 6)], [(0, 10), (20, 10)], (5, 13, 16, 21)],
}


def lettering(cv, text, cx, y, top, bottom, edge):
    adv = 26
    mask = Image.new("1", cv.img.size)
    d = ImageDraw.Draw(mask)
    x = cx - (adv * len(text) - 5) // 2
    for ch in text:
        for s in STROKES[ch]:
            if isinstance(s, tuple):
                d.ellipse(cv.p([(x + s[0], y + s[1]), (x + s[2], y + s[3])]), outline=1, width=3)
            else:
                pts = cv.p([(x + a, y + b) for a, b in s])
                for a, b in zip(pts, pts[1:]):
                    d.line([a, b], fill=1, width=3)
                for a, b in pts:
                    d.rectangle([a - 1, b - 1, a + 1, b + 1], fill=1)
        x += adv
    px = mask.load()
    on = [(a, b) for b in range(mask.height) for a in range(mask.width) if px[a, b]]
    for r, c in ((3, INK), (2, edge)):
        for a, b in on:
            for dx in range(-r, r + 1):
                for dy in range(-r, r + 1 + (r == 3)):
                    if abs(dx) + abs(dy) <= r + 1:
                        q = (a + dx, b + dy)
                        if 0 <= q[0] < mask.width and 0 <= q[1] < mask.height:
                            cv.img.putpixel(q, c)
    for a, b in on:
        k = (b - TOP - y + 1) / 23
        cv.img.putpixel((a, b), c4(mix(top, bottom, min(1, max(0, k)))) if px[a, b - 1] else (255, 255, 255, 255))


def close_button(cv, x, y):
    cv.rect(x - 1, y - 1, x + 16, y + 16, rgb("#c8413c"), INK)
    cv.line((x, y), (x + 15, y), fill=rgb("#f08a72"))
    cv.line((x, y + 15), (x + 15, y + 15), fill=rgb("#7c2228"))
    for a, b in (((x + 4, y + 4), (x + 11, y + 11)), ((x + 11, y + 4), (x + 4, y + 11))):
        cv.line(a, b, fill=INK, width=4)
    for a, b in (((x + 4, y + 4), (x + 11, y + 11)), ((x + 11, y + 4), (x + 4, y + 11))):
        cv.line(a, b, fill=rgb("#fff2e0"), width=2)


# ───────────────────────── 상점: 등불을 단 나무 노점 ─────────────────────────
def lantern(cv, x, y):
    cv.line((x, y - 8), (x, y), fill=INK)
    cv.rect(x - 3, y, x + 3, y + 2, rgb("#5b3a2a"), INK)
    cv.rect(x - 5, y + 3, x + 5, y + 13, rgb("#ffb347"), INK)
    cv.rect(x - 3, y + 5, x + 3, y + 11, rgb("#ffe08a"))
    cv.rect(x - 1, y + 6, x + 1, y + 10, rgb("#fffbe0"))
    cv.line((x - 2, y + 3), (x - 2, y + 13), fill=rgb("#a85c2a"))
    cv.line((x + 2, y + 3), (x + 2, y + 13), fill=rgb("#a85c2a"))
    cv.rect(x - 3, y + 14, x + 3, y + 15, rgb("#5b3a2a"), INK)
    cv.line((x, y + 16), (x, y + 19), fill=rgb("#c8413c"))


def shop():
    cv = Canvas(SHOP_ROWS)
    h = cv.gui_h
    wood, post = rgb("#9a5f38"), rgb("#7a4529")
    # 기둥
    for x in (-13, 180):
        cv.plank(x, -8, x + 8, h + 1, post, x, vertical=True)
        cv.plank(x - 2, h - 5, x + 10, h + 4, rgb("#5e3522"), x)
    # 몸통
    cv.rect(-5, 2, 180, h + 4, wood, INK)
    cv.plank(-4, 12, 179, h + 3, wood, 3)
    cv.rect(2, 36 - 4, 173, 93, rgb("#f0d9a8"), INK)               # 진열대
    cv.grad(3, 33, 172, 92, (250, 232, 190), (226, 190, 134))
    for row in range(1, SHOP_ROWS):
        for col in range(9):
            cv.slot(8 + col * 18, 18 + row * 18, rgb("#b98a5a"), rgb("#7d5333"), rgb("#fff1cc"))
    cv.rect(2, h - 95 - 0, 173, h - 3, rgb("#e3c08a"), INK)        # 가방
    cv.line((3, h - 94), (172, h - 94), fill=rgb("#fff1cc"))
    cv.inventory(rgb("#a9794c"), rgb("#6f4a2e"), rgb("#f8e0b0"))
    # 줄무늬 천막 (제목 뒤)
    n, w = 11, 20
    for i in range(n):
        x = -22 + i * w
        a, b = (rgb("#2f9c8c"), rgb("#1d6b66")) if i % 2 == 0 else (rgb("#fff1d6"), rgb("#dcbb92"))
        x1 = min(x + w - 1, 197)
        cv.grad(x, -14, x1, 7, a, b)
        cv.d.pieslice(cv.p([(x, 0), (x1, 14)]), 0, 180, fill=b, outline=INK)
        cv.line((x, -14), (x, 7), fill=c4(mix(b, (0, 0, 0), 0.25)))
    cv.plank(-22, -18, 197, -12, rgb("#7a4529"), 9)
    # 간판
    cv.line((52, -30), (52, -14), fill=INK, width=2)
    cv.plank(44, -29, 131, 11, rgb("#a8693d"), 5)
    cv.rect(48, -25, 127, 7, rgb("#5a3324"), rgb("#e8b04a"))
    for x, y in ((46, -27), (129, -27), (46, 9), (129, 9)):
        cv.dot(x, y, rgb("#ffe08a"))
    lettering(cv, "상점", 88, -20, (255, 240, 170), (255, 158, 58), rgb("#8a2f24"))
    # 맨 윗줄: 닫기 · 골드 · 쪽
    close_button(cv, 8, 18)
    cv.rect(28, 17, 114, 34, rgb("#20161a"), INK)
    cv.rect(29, 18, 113, 33, rgb("#2c1d20"), rgb("#e8b04a"))
    cv.oval(32, 20, 43, 31, rgb("#f2b632"), INK)
    cv.oval(34, 22, 41, 29, rgb("#ffd968"), rgb("#b87818"))
    cv.line((37, 24), (37, 27), fill=rgb("#b87818"), width=2)
    for col, flip in ((6, 1), (8, -1)):
        x = 8 + col * 18
        cv.slot(x, 18, rgb("#7d4d30"), rgb("#4a2a1c"), rgb("#c08a58"))
        arrow(cv.img, x + SIDE, 18 + TOP, flip, rgb("#5f3826"), rgb("#5f3826"), rgb("#4a2a1c"))
    cv.rect(133, 17, 150, 34, rgb("#fff1d6"), INK)
    # 양옆 장식
    lantern(cv, -9 - 6, 22)
    lantern(cv, 190, 22)
    for x, y in ((-21, h - 22), (184, h - 22)):                     # 통
        cv.rect(x + 1, y, x + 13, y + 24, rgb("#b0713f"), INK)
        for a in (4, 7, 10):
            cv.line((x + a, y + 1), (x + a, y + 23), fill=rgb("#8a5230"))
        for b in (4, 18):
            cv.rect(x, y + b, x + 14 - (x > 0), y + b + 2, rgb("#8d95a3"), INK)
        cv.oval(x + 2, y - 3, x + 12, y + 3, rgb("#d99a5c"), INK)
    for x, y, c in ((-18, h - 28, "#c8413c"), (-13, h - 29, "#e8a23a"), (188, h - 28, "#7fb24a"), (193, h - 29, "#c8413c")):
        cv.oval(x - 2, y - 2, x + 4, y + 4, rgb(c), INK)
        cv.dot(x, y, rgb("#fff2e0"))
    return cv.finish()


# ───────────────────────── 권능: 별이 도는 마법 제단 ─────────────────────────
KEYS = ["F", "^F", "Q", "^Q"]
TINY = {"F": ["1111", "1000", "1110", "1000", "1000"], "Q": ["0110", "1001", "1001", "1010", "0101"],
        "^": ["00100", "01010", "11011", "01010", "01110"]}
ALTAR_COLS = (1, 3, 5, 7)


def crystal(cv, x, y, h, w, light, mid, dark):
    cv.poly((x, y - h), (x + w, y - h + w * 2), (x + w - 1, y), (x - w + 1, y), (x - w, y - h + w * 2), fill=mid, outline=INK)
    cv.poly((x, y - h + 1), (x, y - 1), (x - w + 2, y - 1), (x - w + 1, y - h + w * 2), fill=light)
    cv.poly((x + 1, y - h + 2), (x + w - 1, y - h + w * 2), (x + w - 2, y - 1), (x + 1, y - 1), fill=dark)
    cv.line((x, y - h + 1), (x, y - 1), fill=mid)
    cv.line((x - w + 2, y - h + w * 2 + 1), (x - w + 2, y - 4), fill=(255, 255, 255, 255))


def skill():
    cv = Canvas(SKILL_ROWS)
    h = cv.gui_h
    stone, gold = rgb("#4b3f6e"), rgb("#e8b85a")
    v = (rgb("#f0d4ff"), rgb("#b46cf0"), rgb("#6a34a8"))
    b = (rgb("#d4f4ff"), rgb("#5cb8f0"), rgb("#2c6aa8"))
    # 양옆 돌기둥과 불꽃
    for s, x0 in ((-1, 0), (1, 175)):
        cv.plank(x0 + min(s * 5, s * 15), 12, x0 + max(s * 5, s * 15), h - 52, stone, 4, vertical=True)
        cv.rect(x0 + min(s * 3, s * 17), 8, x0 + max(s * 3, s * 17), 13, rgb("#6a5a94"), INK)
        x = x0 + s * 10
        for r, c in ((6, "#6a34a8"), (4, "#b46cf0"), (2, "#f6e0ff")):
            cv.poly((x, 8 - r * 3), (x + r, 6 - r // 2), (x + r - 1, 7), (x - r + 1, 7), (x - r, 6 - r // 2), fill=rgb(c))
        for y in range(24, h - 60, 18):
            cv.poly((x, y - 3), (x + 2, y), (x, y + 3), (x - 2, y), fill=v[1])
    # 몸통
    cv.rect(-5, 2, 180, h + 4, stone, INK)
    cv.grad(-4, 3, 179, h + 3, (98, 82, 138), (58, 46, 90))
    cv.line((-4, 3), (-4, h + 3), fill=rgb("#8f7cc0"))
    cv.line((179, 3), (179, h + 3), fill=rgb("#2c2148"))
    for s, x0 in ((-1, 0), (1, 175)):                               # 수정
        crystal(cv, x0 + s * 6, h + 4, 50, 5, *b)
        crystal(cv, x0 + s * 12, h + 4, 36, 6, *v)
        crystal(cv, x0 + s * 17, h + 4, 19, 4, *b)
    # 무기 고르는 줄
    cv.rect(2, 14, 173, 35, rgb("#2a2042"), INK)
    close_button(cv, 8, 18)
    for col in range(1, 8):
        cv.slot(8 + col * 18, 18, rgb("#584a80"), rgb("#1c1430"), rgb("#8f7cc0"))
    cv.rect(151, 17, 168, 34, rgb("#3f78b8"), INK)                  # 도움말
    cv.line((152, 18), (167, 18), fill=rgb("#a4d4f8"))
    for i, row in enumerate(("01110", "11011", "00011", "00110", "00100", "00000", "00100")):
        for j, bit in enumerate(row):
            if bit == "1":
                cv.rect(155 + j * 2 - 0, 19 + i * 2, 156 + j * 2, 20 + i * 2, rgb("#fff2e0"))
    # 제단: 밤하늘 + 마법진
    cv.rect(2, 36, 173, 88, INK, gold)
    cv.grad(3, 37, 172, 87, (22, 16, 48), (74, 40, 112))
    r = random.Random(11)
    for _ in range(90):
        x, y = r.randint(4, 171), r.randint(38, 84)
        cv.dot(x, y, r.choice((rgb("#ffffff"), rgb("#8f7cc0"), rgb("#6a5a94"), rgb("#5cb8f0"))))
    for rx, ry, c in ((82, 22, "#7a46b8"), (78, 20, "#4d2c80"), (56, 14, "#7a46b8")):
        cv.oval(88 - rx, 64 - ry, 88 + rx, 64 + ry, outline=rgb(c))
    for i in range(12):
        a = math.tau * i / 12
        x, y = round(88 + math.cos(a) * 80), round(64 + math.sin(a) * 21)
        cv.poly((x, y - 2), (x + 2, y), (x, y + 2), (x - 2, y), fill=rgb("#d49cff"))
    centers = [8 + col * 18 + 8 for col in ALTAR_COLS]
    for x0, x1 in zip(centers, centers[1:]):
        cv.line((x0, 62), (x1, 62), fill=rgb("#d49cff"))
        cv.poly((x0 + 18, 59), (x0 + 21, 62), (x0 + 18, 65), (x0 + 15, 62), fill=gold, outline=INK)
    for i, x in enumerate(centers):
        cv.poly((x - 14, 86), (x - 10, 74), (x + 10, 74), (x + 14, 86), fill=rgb("#5a4a86"), outline=INK)   # 받침
        cv.line((x - 10, 78), (x + 10, 78), fill=rgb("#8f7cc0"))
        cv.rect(x - 12, 50, x + 11, 73, gold, INK)
        cv.line((x - 11, 51), (x + 10, 51), fill=rgb("#fff0b8"))
        cv.line((x - 11, 72), (x + 10, 72), fill=rgb("#8a5a24"))
        cv.slot(x - 8, 54, rgb("#33245a"), rgb("#120a26"), rgb("#6a5a94"))
        label = KEYS[i]                                             # 자판 모양 표시
        kw = sum(len(TINY[ch][0]) + 1 for ch in label) - 1
        k0 = x - (kw + 6) // 2
        cv.rect(k0, 38, k0 + kw + 5, 48, rgb("#fff2e0"), INK)
        cv.line((k0 + 1, 47), (k0 + kw + 4, 47), fill=rgb("#b8a0a8"))
        kx = k0 + 3
        for ch in label:
            for j, row in enumerate(TINY[ch]):
                for n, bit in enumerate(row):
                    if bit == "1":
                        cv.dot(kx + n, 41 + j, INK)
            kx += len(TINY[ch][0]) + 1
    # 배운 권능 줄
    cv.rect(2, 88, 173, 108, rgb("#2a2042"), INK)
    cv.line((3, 89), (172, 89), fill=gold)
    for col in range(9):
        x = 8 + col * 18
        if col in ALTAR_COLS:
            cv.slot(x, 90, rgb("#7a68a8"), rgb("#1c1430"), rgb("#b8a4e8"))
        else:
            cv.poly((x + 8, 95), (x + 11, 98), (x + 8, 101), (x + 5, 98), fill=rgb("#4b3f6e"))
    # 가방
    cv.rect(2, h - 95, 173, h - 3, rgb("#c8bce4"), INK)
    cv.line((3, h - 94), (172, h - 94), fill=rgb("#f4ecff"))
    cv.inventory(rgb("#7f6fae"), rgb("#4b3f6e"), rgb("#ece2ff"))
    # 머리: 날개 달린 제목판
    for s in (-1, 1):
        for i, (n, y) in enumerate(((60, -14), (50, -8), (40, -2))):
            cv.poly((88 + s * 34, y), (88 + s * (34 + n - 8), y - 5), (88 + s * (34 + n), y - 2), (88 + s * (34 + n - 12), y + 5),
                    (88 + s * 34, y + 8), fill=rgb(("#e8b85a", "#c8923c", "#a06a2c")[i]), outline=INK)
    cv.poly((40, -26), (136, -26), (142, -9), (136, 11), (40, 11), (34, -9), fill=gold, outline=INK)
    cv.poly((43, -23), (133, -23), (138, -9), (133, 8), (43, 8), (38, -9), fill=rgb("#3a2468"), outline=rgb("#8a5a24"))
    cv.poly((88, -32), (93, -27), (88, -22), (83, -27), fill=b[1], outline=INK)
    cv.dot(87, -28, rgb("#ffffff"))
    lettering(cv, "권능", 88, -18, (255, 255, 255), (206, 150, 255), rgb("#5a2494"))
    return cv.finish()


# ───────────────────────── 겹쳐 놓는 작은 그림 ─────────────────────────
def arrow(img, x, y, flip, light, mid, edge):
    """16x16 화살표. flip=1 이면 왼쪽"""
    pts = [(2, 8), (8, 2), (8, 5), (14, 5), (14, 10), (8, 10), (8, 13)]
    pts = [(x + (a if flip == 1 else 15 - a), y + b) for a, b in pts]
    d = ImageDraw.Draw(img)
    d.polygon(pts, fill=mid, outline=edge)
    d.line([pts[3][0], y + 6, pts[2][0], y + 6], fill=light)


def frame(size, outer, inner):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, size - 1, size - 1], outline=outer)
    d.rectangle([1, 1, size - 2, size - 2], outline=inner)
    return img


DIGIT_ROWS = {
    "0": "01110 11011 11011 11011 11011 11011 01110", "1": "00110 01110 00110 00110 00110 00110 01111",
    "2": "01110 11011 00011 00110 01100 11000 11111", "3": "11110 00011 00011 01110 00011 00011 11110",
    "4": "00111 01111 11011 11011 11111 00011 00011", "5": "11111 11000 11110 00011 00011 11011 01110",
    "6": "01110 11000 11000 11110 11011 11011 01110", "7": "11111 00011 00011 00110 00110 01100 01100",
    "8": "01110 11011 11011 01110 11011 11011 01110", "9": "01110 11011 11011 01111 00011 00011 01110",
    ",": "00000 00000 00000 00000 00000 01100 01000"}


def digits():
    """숫자 한 줄. 모든 글자의 폭이 같도록 끝 열에 안 보이는 점을 찍는다"""
    img = Image.new("RGBA", (DIGIT_W * len(DIGITS), 8), (0, 0, 0, 0))
    for i, ch in enumerate(DIGITS):
        for y, row in enumerate(DIGIT_ROWS[ch].split()):
            for x, bit in enumerate(row):
                if bit == "1":
                    img.putpixel((i * DIGIT_W + x, y), (255, 255, 255, 255))
        img.putpixel((i * DIGIT_W + DIGIT_W - 1, 7), (255, 255, 255, 1))
    return img


# ───────────────────────── 권능 아이콘 ─────────────────────────
GRADE = {"COMMON": "#c8ccd8", "RARE": "#5ff0f0", "EPIC": "#e87cff", "LEGENDARY": "#ffc23c"}
WH, ST, SD = rgb("#ffffff"), rgb("#cdd6e4"), rgb("#7a869c")
GO, GD = rgb("#ffd968"), rgb("#b87818")
FL, FM, FD = rgb("#fff0a0"), rgb("#ff9a3c"), rgb("#d8402c")
WO = rgb("#8a5230")


def blade(d, x0, y0, x1, y1, c=ST, edge=WH):
    d.line([x0, y0, x1, y1], fill=c, width=2)
    d.line([x0, y0, x1, y1], fill=edge)


def star(d, x, y, r, c):
    d.line([x - r, y, x + r, y], fill=c)
    d.line([x, y - r, x, y + r], fill=c)
    d.point((x, y), fill=WH)


def i_shield_charge(d, c):
    d.polygon([(7, 3), (13, 4), (12, 10), (10, 13), (7, 11), (6, 6)], fill=ST, outline=SD)
    d.line([9, 4, 10, 11], fill=GO); d.line([7, 7, 12, 7], fill=GO)
    for y in (5, 8, 11): d.line([2, y, 4, y], fill=c)


def i_rally(d, c):
    d.polygon([(3, 7), (8, 4), (8, 11), (3, 9)], fill=GO, outline=GD); d.rectangle([4, 10, 5, 12], fill=GD)
    for r in (3, 5): d.arc([9 - r, 7 - r, 9 + r, 7 + r], -50, 50, fill=WH)


def i_bulwark(d, c):
    d.polygon([(3, 3), (7, 2), (8, 2), (12, 3), (12, 9), (8, 13), (7, 13), (3, 9)], fill=c, outline=GO)
    d.line([7, 4, 7, 11], fill=WH, width=2); d.line([4, 6, 11, 6], fill=WH)


def i_verdict(d, c):
    d.polygon([(6, 1), (9, 1), (11, 11), (4, 11)], fill=FL); d.line([7, 1, 7, 11], fill=WH, width=2)
    d.ellipse([2, 9, 13, 13], outline=GO)


def i_ember_fissure(d, c):
    d.line([2, 13, 5, 10, 7, 11, 10, 7, 13, 8], fill=FD, width=3); d.line([2, 13, 5, 10, 7, 11, 10, 7, 13, 8], fill=FL)
    for x, y in ((4, 6), (8, 3), (12, 3)): d.polygon([(x - 1, y + 2), (x, y - 1), (x + 1, y + 2)], fill=FM)


def i_blazing_rush(d, c):
    blade(d, 5, 10, 13, 2); d.line([4, 8, 7, 11], fill=GD, width=2)
    d.line([2, 7, 6, 3], fill=FM); d.line([2, 10, 4, 8], fill=FD); d.line([8, 13, 13, 8], fill=FM); d.line([5, 13, 7, 12], fill=FD)


def i_ember_dive(d, c):
    d.rectangle([7, 1, 8, 3], fill=WO); d.line([5, 4, 10, 4], fill=GO)
    d.polygon([(6, 5), (9, 5), (9, 9), (7, 12), (6, 9)], fill=ST); d.line([7, 5, 7, 11], fill=WH)
    d.polygon([(1, 13), (3, 8), (5, 13)], fill=FM); d.polygon([(10, 13), (12, 8), (14, 13)], fill=FM); d.line([3, 13, 12, 13], fill=FL)


def i_lords_blade(d, c):
    d.polygon([(5, 5), (10, 5), (10, 10), (8, 14), (7, 14), (5, 10)], fill=FD); d.line([7, 5, 7, 13], fill=FL, width=2)
    d.polygon([(3, 4), (3, 1), (5, 3), (7, 0), (8, 0), (10, 3), (12, 1), (12, 4)], fill=GO, outline=GD)


def i_flurry(d, c):
    for o in (0, 4, 8): d.line([2 + o, 9 - o // 4, 6 + o, 3 - o // 8], fill=WH); d.line([2 + o, 12, 5 + o, 8], fill=c)


def i_shadow_step(d, c):
    d.polygon([(2, 13), (3, 6), (5, 3), (7, 6), (8, 13)], fill=rgb("#4a2c78")); d.polygon([(7, 13), (8, 6), (10, 3), (12, 6), (13, 13)], fill=c)
    d.point([(9, 6), (11, 6)], fill=WH)


def i_blade_storm(d, c):
    for a in (0, 120, 240): d.arc([2, 2, 13, 13], a, a + 80, fill=WH, width=2); d.arc([5, 5, 10, 10], a + 60, a + 130, fill=c)


def i_moonless(d, c):
    d.ellipse([3, 2, 12, 11], fill=FL); d.ellipse([5, 1, 14, 10], fill=rgb("#1c1030")); d.line([2, 13, 13, 5], fill=c); d.line([5, 13, 13, 8], fill=WH)


def i_lunge(d, c):
    d.line([2, 13, 10, 5], fill=WO, width=2); d.polygon([(13, 2), (12, 7), (8, 3)], fill=ST, outline=WH); d.line([2, 8, 5, 5], fill=c); d.line([7, 13, 10, 10], fill=c)


def i_sweep(d, c):
    d.arc([1, 3, 14, 16], 180, 360, fill=c, width=2); d.arc([2, 4, 13, 15], 200, 340, fill=WH); d.line([7, 13, 12, 7], fill=WO)


def i_skyward(d, c):
    d.polygon([(7, 1), (11, 6), (9, 6), (9, 10), (6, 10), (6, 6), (4, 6)], fill=c, outline=WH)
    for x in (3, 7, 11): d.line([x, 12, x, 13], fill=WH)


def i_comet_lance(d, c):
    d.line([1, 3, 9, 9], fill=c, width=3); d.line([2, 2, 10, 8], fill=WH); d.ellipse([8, 7, 13, 12], fill=GO, outline=WH); star(d, 4, 11, 1, c)


def i_ground_smash(d, c):
    d.rectangle([4, 2, 11, 6], fill=ST, outline=SD); d.rectangle([7, 7, 8, 10], fill=WO); d.line([2, 13, 5, 11, 7, 13, 10, 11, 13, 13], fill=FM)


def i_cleave(d, c):
    d.line([3, 13, 10, 4], fill=WO, width=2); d.polygon([(7, 2), (12, 2), (13, 7), (10, 7)], fill=ST, outline=WH); d.arc([1, 1, 12, 12], 100, 190, fill=c)


def i_quake(d, c):
    d.rectangle([2, 9, 13, 13], fill=WO); d.line([2, 9, 13, 9], fill=rgb("#c08a58")); d.line([7, 9, 6, 11, 8, 13], fill=INK, width=2)
    for x, y in ((3, 5), (7, 2), (11, 5)): d.rectangle([x, y, x + 1, y + 2], fill=c)


def i_titan_fall(d, c):
    d.polygon([(4, 1), (11, 1), (12, 6), (9, 8), (6, 8), (3, 6)], fill=c, outline=GO); d.line([5, 4, 10, 4], fill=WH)
    d.line([2, 13, 13, 13], fill=GO); d.line([4, 11, 2, 10], fill=FL); d.line([11, 11, 13, 10], fill=FL)


def shaft(d, x, y, n, c):
    d.line([x, y, x + n, y - n], fill=c); d.polygon([(x + n + 1, y - n - 1), (x + n + 1, y - n + 1), (x + n - 1, y - n - 1)], fill=WH)


def i_volley(d, c):
    for x, y in ((2, 9), (4, 12), (7, 13)): shaft(d, x, y, 5, c)


def i_retreat_shot(d, c):
    d.polygon([(2, 8), (6, 4), (6, 12)], fill=c); d.line([6, 8, 8, 8], fill=c, width=2); d.arc([6, 2, 13, 13], -80, 80, fill=WO, width=2); d.line([10, 3, 10, 12], fill=WH)


def i_arrow_rain(d, c):
    for x, y in ((3, 2), (7, 4), (11, 2)): d.line([x, y, x, y + 5], fill=c); d.polygon([(x - 1, y + 6), (x + 1, y + 6), (x, y + 8)], fill=WH)
    d.line([2, 13, 13, 13], fill=SD)


def i_starfall_shot(d, c):
    d.polygon([(9, 2), (10, 5), (13, 5), (11, 7), (12, 10), (9, 8), (6, 10), (7, 7), (5, 5), (8, 5)], fill=GO, outline=WH)
    d.line([2, 13, 6, 9], fill=c); d.line([2, 10, 4, 8], fill=c)


def i_heal(d, c):
    d.rectangle([6, 3, 9, 12], fill=rgb("#7cf08c")); d.rectangle([3, 6, 12, 9], fill=rgb("#7cf08c")); d.rectangle([7, 4, 8, 11], fill=WH); d.rectangle([4, 7, 11, 8], fill=WH)


def i_arcane_burst(d, c):
    for a in range(0, 360, 45):
        r = math.radians(a); d.line([7.5 + 2 * math.cos(r), 7.5 + 2 * math.sin(r), 7.5 + 5.5 * math.cos(r), 7.5 + 5.5 * math.sin(r)], fill=c)
    d.ellipse([5, 5, 10, 10], fill=WH, outline=rgb("#b48cff"))


def i_ward(d, c):
    d.ellipse([2, 2, 13, 13], outline=c, width=2); d.arc([4, 4, 11, 11], 180, 270, fill=WH); d.polygon([(7, 5), (10, 8), (7, 11), (5, 8)], fill=rgb("#b48cff"), outline=WH)


def i_meteor(d, c):
    d.polygon([(13, 1), (13, 5), (8, 12), (3, 7), (9, 1)], fill=FD); d.polygon([(11, 3), (8, 10), (5, 7)], fill=FM); d.ellipse([2, 6, 9, 13], fill=rgb("#6a4038"), outline=FL); d.point([(5, 9), (6, 11)], fill=INK)


def skill_icon(sid, weapon_color, grade):
    """등급 색 테두리 + 무기 색 바탕 + 권능 그림. (배움, 못 배움) 두 장"""
    base = rgb(weapon_color)
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y in range(16):
        for x in range(16):
            k = min(1, math.hypot(x - 7.5, y - 7.5) / 9)
            img.putpixel((x, y), c4(mix(mix(base, (20, 14, 30), 0.55), (18, 12, 26), k)))
    d = ImageDraw.Draw(img)
    globals()[f"i_{sid}"](d, base)
    edge = rgb(GRADE[grade])
    d.rectangle([0, 0, 15, 15], outline=edge)
    d.line([1, 15, 15, 15, 15, 1], fill=c4(mix(edge, (0, 0, 0), 0.4)))
    for q in ((0, 0), (15, 0), (0, 15), (15, 15)):
        img.putpixel(q, (0, 0, 0, 0))
    r, g, b, a = img.convert("LA").convert("RGBA").split()
    locked = Image.merge("RGBA", [c.point(lambda v: int(v * 0.5)) for c in (r, g, b)] + [a])
    d = ImageDraw.Draw(locked)
    d.rectangle([8, 7, 15, 15], fill=INK)                           # 오른쪽 아래 작은 자물쇠
    d.line([10, 10, 10, 8, 13, 8, 13, 10], fill=ST)
    d.rectangle([9, 10, 14, 14], fill=GO, outline=GD); d.rectangle([11, 11, 12, 13], fill=INK)
    return img, locked


# ───────────────────────── 쓰기 ─────────────────────────
def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=True), encoding="utf-8", newline="\n")


def item(name, img):
    path = J / f"textures/item/{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)
    write_json(J / f"models/item/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/{name}"}})
    write_json(J / f"items/{name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/{name}"}})


def powers():
    """config.yml 에서 (무기, 색, 권능 id, 등급)"""
    text = (ROOT / "plugin/src/main/resources/config.yml").read_text(encoding="utf-8")
    colors = dict(re.findall(r'^  ([A-Z]+): \{ material:.*color: "(#\w+)"', text, re.M))
    weapon = None
    for line in text.split("\npowers:")[1].splitlines():
        if m := re.match(r"  ([A-Z]+):", line):
            weapon = m[1]
        elif m := re.search(r"id: (\w+),.*grade: (\w+)", line):
            yield weapon, colors[weapon], m[1], m[2]
        elif re.match(r"\S", line) and not line.startswith("#"):
            return


def main():
    out = J / "textures/font/gui"
    out.mkdir(parents=True, exist_ok=True)
    providers = []

    def glyph(name, img, chars, y):
        img.save(out / f"{name}.png")
        providers.append({"type": "bitmap", "file": f"jhrpg:font/gui/{name}.png",
                          "ascent": 6 + 7 - y, "height": img.height, "chars": [chars]})   # 제목 글자는 y 6 에 그려진다

    bg = {"shop": shop(), "skill": skill()}
    sel = frame(20, rgb("#fff6c8"), rgb("#ffc23c"))
    glyph("shop", bg["shop"], chr(SHOP_BG), -TOP)
    glyph("skill", bg["skill"], chr(SKILL_BG), -TOP)
    glyph("tab", sel, chr(TAB), 16)
    glyph("altar", frame(24, rgb("#ffffff"), rgb("#8cf0ff")), chr(ALTAR), 50)
    glyph("digits", digits(), DIGITS, DIGIT_Y)
    write_json(J / "font/gui.json", {"providers": providers})

    for name, flip in (("prev", 1), ("next", -1)):
        img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
        arrow(img, 0, 0, flip, rgb("#d4fff4"), rgb("#4cc4b0"), INK)
        item(f"gui/{name}", img)
    write_json(J / "items/gui/blank.json", {"model": {"type": "minecraft:empty"}})   # 배경에 그려진 단추 위의 투명한 아이템
    icons = {}
    for weapon, color, sid, grade in powers():
        icons[sid] = weapon, *skill_icon(sid, color, grade)
        item(f"skill/{sid}", icons[sid][1])
        item(f"skill/{sid}_locked", icons[sid][2])

    # 미리보기
    s = 3
    sheet = Image.new("RGBA", (W * 2 + 20, 330), (96, 118, 92, 255))
    for n, (name, x) in enumerate((("shop", 0), ("skill", W + 10))):
        sheet.alpha_composite(bg[name], (x + 5, 4))
    ox = W + 15 + SIDE
    great = [v for v in icons.values() if v[0] == "GREATSWORD"]
    for i, v in enumerate(great):
        for y, im in ((54, v[1]), (90, v[1] if i < 3 else v[2])):
            sheet.alpha_composite(im, (ox + 8 + ALTAR_COLS[i] * 18, 4 + TOP + y))
    sheet.alpha_composite(sel, (ox + 8 + 36 - 2, 4 + TOP + 16))
    dg = digits()
    for i, ch in enumerate("12,480"):
        k = DIGITS.index(ch)
        sheet.alpha_composite(dg.crop((k * DIGIT_W, 0, k * DIGIT_W + DIGIT_W, 8)), (5 + SIDE + 48 + i * 7, 4 + TOP + DIGIT_Y))
    for i, v in enumerate(icons.values()):
        for k in (1, 2):
            sheet.alpha_composite(v[k], (6 + i % 24 * 18, 254 + i // 24 * 36 + (k - 1) * 18))
    (ROOT / "build").mkdir(exist_ok=True)
    sheet.resize((sheet.width * s, sheet.height * s), Image.NEAREST).save(ROOT / "build/gui_preview.png")
    print(f"생성 완료: 창 2종, 권능 아이콘 {len(icons)}개 -> packs/rpg\n미리보기: build/gui_preview.png")


if __name__ == "__main__":
    main()
