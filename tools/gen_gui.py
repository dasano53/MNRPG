"""상자형 창(상점·권능)의 배경, 권능 아이콘, 단추 그림을 packs/rpg 에 생성한다.

사용법 (MNSEVER 폴더에서):  python tools/gen_gui.py
미리보기: build/gui_preview.png

틀·제목 띠·문양은 다이얼로그 창과 같은 것(gen_board.py, emblems.py)을 폭만 좁혀 쓴다.
상자 창 제목 자리에 폰트 jhrpg:gui 의 그림 글자를 넣어 배경으로 쓴다. 아이템은 그 위에 놓인다.
글리프 코드·좌표는 plugin 의 ChestUi.java 와 반드시 같아야 한다.
좌표는 모두 상자 창의 왼쪽 위가 (0, 0). 칸 (열, 줄) 의 아이템은 (8 + 열*18, 18 + 줄*18) 에 그려진다.
"""
import json
import math
import re
from pathlib import Path
from PIL import Image, ImageDraw

import gen_board as board
from emblems import EH, EW, GOLD, GOLD_D, GOLD_L, PATTERNS, SYMBOLS, THEMES, emblem, mix, shape
from gen_widgets import STYLES, frame

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "packs/rpg/assets/jhrpg"

# ChestUi.java 와 같은 값
SIDE = 14                          # 창 양옆으로 나가는 폭
W = 176 + SIDE * 2
SHOP_TOP, SHOP_BODY, TAB, ALTAR = 0xE000, 0xE001, 0xE002, 0xE003
COOK_TOP, COOK_BODY = 0xE005, 0xE006
MAP_TOP, MAP_BODY, MAP_LEFT, MAP_RIGHT = 0xE040, 0xE041, 0xE042, 0xE043
MAP_Y, MAP_W, MAP_H = 35, 162, 90                    # 둘째 줄부터 여섯째 줄까지의 칸을 덮는다
PIN_YOU, PIN_PARTY, PIN_GOAL, PIN_ROWS = 0xE100, 0xE140, 0xE180, 46    # + 지도 위 y / 2. 11x11, 가운데가 그 자리
BAR, NEEDLE, STRIP = 0xE030, 0xE031, 0xE038          # 불 맞추기 막대. STRIP + n 은 폭 2^n
BAR_W = 164
SKILL_TOP, SKILL_BODY = 0xE010, 0xE018   # + WeaponType 순서
DIGITS = "0123456789,"
DIGIT_W, DIGIT_Y = 6, 94
SHOP_ROWS, SKILL_ROWS = 5, 6

HEAD_Y = -54                       # 창 틀의 윗변
CUT = 34                           # 글리프는 256px 을 넘을 수 없어 이 높이에서 위아래로 나눈다. 위 조각에 제목과 문양이 있다.
MEDAL_Y = 6                        # 문양 가운데
BELOW = 8                          # 창 아래로 나가는 높이
X0 = board.CX - 88                 # 440px 도화지에서 창의 x = 0 인 자리

INK = (13, 10, 9, 255)
board.HEX |= {"륙": "000000001FFC00041FF810000FFC00007FFF0220022000001FFC000400040004", "요": "00000000000007F00808100410041004080807F00220022002207FFF00000000",
              "리": "0000000000043F840084008400843F0420042004200420041F84000400040004"}


def rgb(h, a=255):
    return (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16), a)


def c4(c):
    return tuple(c[:3]) + (255,)


class Window:
    """기존 창과 같은 틀에 상자 칸을 올린 그림. 메서드의 좌표는 창 좌표."""

    def __init__(self, rows, title, symbol, theme):
        self.rows, self.theme, self.gui_h = rows, theme, 114 + rows * 18
        (self.light, self.mid, self.dark), self.panel, self.header, _ = THEMES[theme]
        inset = X0 - SIDE
        self.img = Image.new("RGBA", (board.WIDTH, self.gui_h + BELOW - HEAD_Y), (0, 0, 0, 0))
        board.head(self.img, 0, title, theme, inset)
        # 문양: 틀 안쪽과 제목 띠 아래에 들어오는 부분만
        art = emblem(symbol, theme)
        keep = 86 if theme.startswith("skill") else 92                       # 권능 문양 양옆의 작은 마법진은 잘리므로 뺀다
        top = max(0, HEAD_Y + 34 - (MEDAL_Y - EH // 2))
        part = art.crop((EW // 2 - keep, top, EW // 2 + keep, EH // 2 + CUT - MEDAL_Y))
        self.img.alpha_composite(part, (board.CX - keep, MEDAL_Y - EH // 2 + top - HEAD_Y))
        self.img.paste(board.bottom_piece(theme, inset), (0, self.img.height - board.BOTTOM_H))
        # 마크 기본 상자 그림이 비치지 않게 판을 불투명하게 한다
        self.img.putalpha(self.img.getchannel("A").point(lambda a: 255 if a >= 200 else a))
        self.d = ImageDraw.Draw(self.img)

    def at(self, x, y):
        return x + X0, y - HEAD_Y

    def paste(self, img, x, y):
        self.img.alpha_composite(img, self.at(x, y))

    def rect(self, x0, y0, x1, y1, fill, outline=None):
        self.d.rectangle([self.at(x0, y0), self.at(x1, y1)], fill=fill, outline=outline)

    def diamond(self, x, y, r):
        shape(self.img, [self.at(x - r, y), self.at(x, y - r), self.at(x + r, y), self.at(x, y + r)], self.light, self.mid, self.dark)

    def slot(self, col, row=None, y=None, bright=False):
        """bright 는 누를 수 있는 칸, 아니면 가방 칸"""
        x, y = 7 + col * 18, 17 + row * 18 if y is None else y
        fill = c4(mix(self.panel, (0, 0, 0), 0.42))
        line = c4(mix(self.panel, self.mid[:3], 0.42 if bright else 0.2))
        self.paste(frame(18, 18, fill, line, c4(mix(self.panel, self.mid[:3], 0.85)) if bright else None), x, y)

    def divider(self, y):
        for x in range(1, 175):
            k = 1 - abs(x - 88) / 92
            self.rect(x, y, x, y, c4(mix(self.panel, self.mid[:3], 0.75 * k)))
        self.diamond(88, y, 3)

    def bag(self):
        """가방 이름표와 칸"""
        y = self.gui_h - 94
        # 마크가 이름을 어두운 회색으로 쓰므로 밝은 이름표를 깐다
        self.paste(frame(36, 12, c4(mix(self.mid[:3], self.light[:3], 0.55)), self.light), 4, y - 2)
        for row in range(4):
            for col in range(9):
                self.slot(col, y=y + 10 + (58 if row == 3 else row * 18))

    def close(self):
        top, bottom, line, (light, gold, _) = STYLES["normal"]
        self.paste(frame(18, 18, top + (255,), line, gold), 7, 17)
        for c, n in ((INK, 4), (c4(mix(gold, light, 0.4)), 2)):
            for a, b in (((12, 22), (19, 29)), ((19, 22), (12, 29))):
                self.d.line([self.at(*a), self.at(*b)], fill=c, width=n)

    def pieces(self):
        img = self.img.crop((X0 - SIDE, 0, X0 - SIDE + W, self.img.height))
        return img.crop((0, 0, W, CUT - HEAD_Y)), img.crop((0, CUT - HEAD_Y, W, img.height))


def shop():
    w = Window(SHOP_ROWS, "상점", "coins", "shop")
    w.close()
    for row in range(1, 4):
        for col in range(9):
            w.slot(col, row, bright=True)
    # 지갑
    w.paste(frame(88, 16, c4(mix(w.panel, (0, 0, 0), 0.5)), GOLD_D, GOLD), 44, 90)
    for r, c in ((5, INK), (4, GOLD), (2, GOLD_L)):
        w.d.ellipse([w.at(54 - r, 97 - r), w.at(54 + r, 97 + r)], fill=c)
    w.rect(54, 95, 54, 99, GOLD_D)
    w.bag()
    return w


KEYS = ["F", "^F", "Q", "^Q"]
TINY = {"F": ["1111", "1000", "1110", "1000", "1000"], "Q": ["0110", "1001", "1001", "1010", "0101"],
        "^": ["00100", "01010", "11011", "01010", "01110"]}
ALTAR_COLS = (1, 3, 5, 7)


def weapon_theme(weapon, color):
    """권능 창을 그 무기의 고유 색으로"""
    c = rgb(color)
    THEMES[f"skill_{weapon}"] = ((c4(mix(c, (255, 255, 255), 0.55)), c4(mix(c, (0, 0, 0), 0.12)), c4(mix(c, (0, 0, 0), 0.55))),
                                 mix(c[:3], (19, 16, 22), 0.94), mix(c[:3], (22, 18, 26), 0.84), "round")
    PATTERNS[f"skill_{weapon}"] = PATTERNS["skill"]
    return f"skill_{weapon}"


def skill(title, symbol, theme):
    w = Window(SKILL_ROWS, title, symbol, theme)
    w.close()
    top, _, line, (light, gold, _) = STYLES["normal"]
    w.paste(frame(18, 18, top + (255,), line, gold), 151, 17)        # 도움말
    for i, row in enumerate(("01110", "11011", "00011", "00110", "00100", "00000", "00100")):
        for j, bit in enumerate(row):
            if bit == "1":
                w.rect(155 + j * 2, 19 + i * 2, 156 + j * 2, 20 + i * 2, light)
    for col in range(1, 8):
        w.slot(col, 1, bright=True)
    # 장착 칸
    centers = [16 + col * 18 for col in ALTAR_COLS]
    for x in range(6, 170):
        w.rect(x, 80, x, 80, c4(mix(w.panel, w.mid[:3], 0.7 * (1 - abs(x - 88) / 100))))
    for x in (centers[0] - 18, *(c + 18 for c in centers)):
        w.diamond(x, 80, 3)
    for i, col in enumerate(ALTAR_COLS):
        x = centers[i]
        w.paste(frame(24, 24, c4(w.header), w.mid, w.light), x - 12, 68)
        w.slot(col, 3, bright=True)
        label = KEYS[i]
        kw = sum(len(TINY[ch][0]) + 1 for ch in label) - 1
        w.paste(frame(kw + 6, 11, c4(w.header), w.dark), x - (kw + 6) // 2, 56)
        kx = x - (kw + 6) // 2 + 3
        for ch in label:
            for j, bits in enumerate(TINY[ch]):
                for n, bit in enumerate(bits):
                    if bit == "1":
                        w.rect(kx + n, 59 + j, kx + n, 59 + j, w.light)
            kx += len(TINY[ch][0]) + 1
    for col in range(1, 8):
        w.slot(col, 5, bright=True)                                  # 배운 권능
    w.divider(98)
    w.bag()
    return w


def cook():
    w = Window(SHOP_ROWS, "요리", "pot", "forge")
    w.close()
    for row in (1, 2):
        for col in range(0, 9, 2):
            w.slot(col, row, bright=True)
    w.divider(80)
    for col in (0, 2, 3, 4, 6, 7, 8):
        w.slot(col, 4, bright=True)
    w.bag()
    return w


def atlas():
    w = Window(6, "대륙 지도", "chart", "party")
    w.close()
    top, _, line, (light, gold, _) = STYLES["normal"]
    w.paste(frame(18, 18, top + (255,), line, gold), 151, 17)        # 안내 끄기
    for r, c in ((5, INK), (4, gold), (2, INK)):
        w.d.ellipse([w.at(160 - r, 26 - r), w.at(160 + r, 26 + r)], outline=c, width=2 if r == 4 else 1)
    w.d.line([w.at(156, 30), w.at(164, 22)], fill=(222, 80, 70, 255), width=2)
    w.bag()
    w.rect(4, MAP_Y - 3, 171, MAP_Y + MAP_H + 2, c4(w.dark), INK)     # 지도 액자
    w.rect(5, MAP_Y - 2, 170, MAP_Y + MAP_H + 1, None, w.mid)
    for x in (5, 170):
        for y in (MAP_Y - 2, MAP_Y + MAP_H + 1):
            w.diamond(x, y, 2)
    return w


def land():
    """대륙 그림 324x180 (칸의 두 배 크기): 고지도 색, 비탈 그늘, 해안선, 길, 지명 그림"""
    import numpy as np
    import yaml
    res = ROOT / "plugin/src/main/resources"
    cells = np.asarray(Image.open(res / "continent.png").convert("RGB")).astype(int)
    ih, iw = MAP_H * 2, MAP_W * 2
    h, w = cells.shape[:2]
    ys, xs = (np.arange(ih) + 0.5) * h / ih, (np.arange(iw) + 0.5) * w / iw
    pick = cells[ys.astype(int)][:, xs.astype(int)]
    top, zone = pick[..., 0], pick[..., 1]
    tint = np.array([(58, 104, 140), (226, 206, 150), (150, 178, 92), (104, 142, 70), (84, 122, 86), (236, 238, 236), (176, 214, 230), (150, 144, 132), (96, 84, 84), (206, 96, 44),
                     (196, 122, 72), (232, 174, 196), (112, 142, 74), (150, 178, 92), (206, 184, 96), (196, 184, 162), (142, 134, 122)], float)
    out = tint[zone]
    sea = zone == 0
    slope = top - np.roll(np.roll(top, 2, 0), 2, 1)
    out = out * (1 + np.clip(slope, -14, 14) * 0.022 * ~sea)[..., None]
    out[sea] *= (0.86 + 0.14 * np.clip((top[sea] - 34) / 28, 0, 1))[:, None]
    near = np.zeros_like(sea)
    for a, b in ((0, 1), (1, 0), (0, -1), (-1, 0)):
        near |= sea & ~np.roll(sea, (a, b), (0, 1))
    out[near] = (34, 58, 78)
    wave = sea & ~near & ((np.arange(ih)[:, None] % 9 == 4) & ((np.arange(iw)[None, :] + np.arange(ih)[:, None] * 5) % 23 < 5))
    out[wave] = out[wave] * 1.22
    out = out * 0.9 + np.array((226, 200, 150)) * 0.1                                       # 오래된 종이 빛
    img = Image.fromarray(np.clip(out, 0, 255).astype("uint8")).convert("RGBA")
    d = ImageDraw.Draw(img)
    conf = yaml.safe_load((res / "continent.yml").read_text(encoding="utf-8"))
    fields = yaml.safe_load((res / "dungeons.yml").read_text(encoding="utf-8"))["fields"]
    at = lambda x, z: (round((x + w / 2) * iw / w), round((z + h / 2) * ih / h))
    for road in conf["roads"]:
        pts = [at(*(q if isinstance(q, list) else (conf["places"][q]["x"], conf["places"][q]["z"]))) for q in road]
        d.line(pts, fill=(104, 72, 44, 255), width=3, joint="curve")
        d.line(pts, fill=(240, 216, 160, 255), width=1)
    for f in fields.values():
        if f.get("world") == "jh_land":
            badge(img, *at(f["x"], f["z"]), "field")
    for p in conf["places"].values():
        if p["kind"] != "field":
            badge(img, *at(p["x"], p["z"]), p["kind"])
    for x in range(iw):                                                                      # 가장자리로 갈수록 어둡게
        for y in range(ih):
            e = min(x, y, iw - 1 - x, ih - 1 - y)
            if e < 10:
                img.putpixel((x, y), mix((40, 30, 24), img.getpixel((x, y))[:3], 0.45 + e * 0.055) + (255,))
    # 오른쪽 위 바다의 나침반
    cx, cy = 26, 26
    for r, k in ((13, 0), (7, 1)):
        for i in range(4):
            a, b = [(0, -1), (1, 0), (0, 1), (-1, 0)][i], [(1, 0), (0, 1), (-1, 0), (0, -1)][i]
            if k:
                a, b = (a[0] + b[0], a[1] + b[1]), (b[0] - a[0], b[1] - a[1])
            shape(img, [(cx + a[0] * r, cy + a[1] * r), (cx + b[0] * 3, cy + b[1] * 3), (cx - b[0] * 3, cy - b[1] * 3)], GOLD_L, (200, 60, 50, 255) if i == 0 and not k else GOLD, GOLD_D)
    return img


BADGE = {"capital": (214, 166, 60), "port": (70, 140, 200), "village": (150, 104, 62), "mine": (130, 130, 140), "lighthouse": (222, 90, 80), "shrine": (232, 130, 176),
         "field": (190, 58, 50)}


def badge(img, x, y, kind):
    """지명 그림: 마을과 명소는 집·탑, 던전은 보랏빛 문, 사냥터는 교차한 칼"""
    d = ImageDraw.Draw(img)
    if kind == "field":
        for c, n in ((INK, 5), ((240, 236, 226, 255), 2)):
            for s in (1, -1):
                d.line([x - 6 * s, y - 6, x + 6 * s, y + 6], fill=c, width=n)
        for s in (1, -1):
            d.rectangle([x + 4 * s - 1, y + 3, x + 4 * s + 1, y + 5], fill=BADGE[kind] + (255,))
        return
    if kind == "capital":
        c = c4(BADGE[kind])
        for a, b, t in ((-11, 6, -10), (-4, 13, -15), (6, 6, -10)):
            shape(img, [(x + a, y + 8), (x + a, y + t + 4), (x + a + b // 2, y + t - 2), (x + a + b, y + t + 4), (x + a + b, y + 8)], (255, 246, 214, 255), c, (120, 80, 30, 255))
        d.rectangle([x, y + 2, x + 4, y + 8], fill=INK)
        return
    if kind in BADGE:
        c = c4(BADGE[kind])
        light, dark = c4(mix(c[:3], (255, 255, 255), 0.5)), c4(mix(c[:3], (0, 0, 0), 0.5))
        body = 11 if kind in ("lighthouse", "shrine") else 7
        shape(img, [(x - 5, y + 7), (x - 5, y + 7 - body), (x + 5, y + 7 - body), (x + 5, y + 7)], (255, 255, 255, 255), (236, 224, 200, 255), (150, 130, 104, 255))
        shape(img, [(x - 8, y + 7 - body), (x, y - 1 - body), (x + 8, y + 7 - body)], light, c, dark)
        d.rectangle([x - 1, y + 3, x + 1, y + 7], fill=dark)
        return
    shape(img, [(x - 7, y + 7), (x - 7, y - 4), (x - 3, y - 9), (x + 3, y - 9), (x + 7, y - 4), (x + 7, y + 7)], (220, 210, 236, 255), (120, 106, 148, 255), (60, 48, 84, 255))
    d.polygon([(x - 3, y + 7), (x - 3, y - 2), (x, y - 5), (x + 3, y - 2), (x + 3, y + 7)], fill=(30, 14, 48, 255))
    d.line([x, y - 1, x, y + 5], fill=(190, 110, 255, 255), width=2)


def pin(kind):
    """지도 위 표시 11x11. 가운데 (5, 5) 가 그 자리"""
    img = Image.new("RGBA", (11, 11), (0, 0, 0, 0))
    if kind == "goal":
        d = ImageDraw.Draw(img)
        for c, n in ((INK, 4), (rgb("#ff5a4a"), 2)):
            d.ellipse([5 - n - 1, 5 - n - 1, 5 + n + 1, 5 + n + 1], outline=c, width=2 if n == 2 else 1)
        d.rectangle([5, 5, 5, 5], fill=WH)
        return img
    c = rgb("#4ff06a") if kind == "you" else rgb("#5ab4ff")
    r = 5 if kind == "you" else 3
    shape(img, [(5 - r, 5), (5, 5 - r), (5 + r, 5), (5, 5 + r)], WH, c, c4(mix(c[:3], (0, 0, 0), 0.45)))
    return img


def cook_bar():
    img = frame(BAR_W, 10, (22, 16, 14, 255), GOLD_D, GOLD)
    ImageDraw.Draw(img).rectangle([2, 2, BAR_W - 3, 7], fill=(58, 44, 38, 255))
    return img


def needle():
    img = Image.new("RGBA", (5, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([1, 0, 3, 15], fill=INK)
    d.line([2, 1, 2, 14], fill=(255, 255, 255, 255))
    for y in (0, 15):
        d.line([0, y, 4, y], fill=GOLD_L)
    return img


def batch(text, on):
    """한 번에 만들 횟수 단추"""
    img = frame(16, 16, (92, 62, 30, 255) if on else (40, 31, 27, 255), GOLD if on else GOLD_D, GOLD_L if on else None)
    x = 3
    for ch in text:
        rows = ("000", "000", "101", "010", "101", "101", "000") if ch == "x" else DIGIT_ROWS[ch].split()
        for j, bits in enumerate(rows):
            for i, bit in enumerate(bits):
                if bit == "1":
                    img.putpixel((x + i, 5 + j), (255, 246, 222, 255) if on else (190, 170, 140, 255))
        x += len(rows[0]) + 1
    return img


def herb_icon():
    """약초를 아직 고르지 않은 칸: 흐린 풀잎"""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    dark, light = (70, 82, 62, 255), (108, 124, 92, 255)
    d.line([7, 14, 7, 5], fill=light)
    d.ellipse([1, 6, 6, 9], fill=dark, outline=light)
    d.ellipse([8, 8, 13, 11], fill=dark, outline=light)
    d.ellipse([5, 1, 9, 6], fill=dark, outline=light)
    return img


def cook_icon():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.line([5, 0, 6, 2], fill=ST); d.line([9, 0, 10, 2], fill=ST)
    d.rectangle([1, 4, 14, 5], fill=ST, outline=SD)
    d.polygon([(2, 6), (13, 6), (12, 11), (10, 12), (5, 12), (3, 11)], fill=SD, outline=INK)
    d.line([4, 7, 4, 10], fill=ST)
    d.line([4, 15, 6, 13, 8, 15, 10, 13, 12, 15], fill=FM); d.line([5, 15, 11, 15], fill=FL)
    return img


# ───────────────────────── 겹쳐 놓는 작은 그림 ─────────────────────────
def arrow(flip):
    """16x16 화살표. flip=1 이면 왼쪽"""
    pts = [(2, 8), (8, 2), (8, 5), (14, 5), (14, 10), (8, 10), (8, 13)]
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    shape(img, [(a if flip == 1 else 15 - a, b) for a, b in pts], GOLD_L, GOLD, GOLD_D)
    return img


def glow(size, outer, inner):
    """고른 칸 테두리"""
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


def beam(d, c, core=WH):
    """왼쪽 아래에서 오른쪽 위로 뻗는 광선"""
    d.line([2, 13, 12, 3], fill=c, width=5); d.line([2, 13, 12, 3], fill=core, width=2)


def whirl(d, c, inner=WH):
    """몸을 도는 회오리"""
    for a in (20, 200): d.arc([1, 3, 14, 13], a, a + 130, fill=c, width=2)
    for a in (110, 290): d.arc([4, 5, 11, 11], a, a + 120, fill=inner)


def crescent(d, c, core):
    """오른쪽으로 날아가는 초승달 참격"""
    d.polygon([(4, 1), (10, 3), (13, 8), (10, 12), (4, 14), (8, 11), (9, 8), (8, 4)], fill=c)
    d.line([6, 2, 10, 5, 11, 8, 10, 11, 6, 13], fill=core)


def i_shield_bash(d, c):
    d.polygon([(4, 1), (11, 1), (11, 6), (8, 10), (7, 10), (4, 6)], fill=ST, outline=SD); d.line([7, 2, 7, 8], fill=GO, width=2)
    d.line([1, 13, 4, 11, 6, 13, 9, 13, 11, 11, 14, 13], fill=c); d.line([2, 9, 1, 7], fill=WH); d.line([13, 9, 14, 7], fill=WH)


def i_sword_wave(d, c):
    crescent(d, c, WH); d.line([1, 8, 5, 8], fill=GO); d.line([2, 5, 4, 5], fill=c); d.line([2, 11, 4, 11], fill=c)


def i_sanctuary(d, c):
    d.ellipse([1, 8, 14, 14], outline=GO); d.ellipse([4, 10, 11, 12], outline=c)
    d.line([7, 1, 7, 10], fill=WH, width=2); d.line([4, 4, 11, 4], fill=WH, width=2)


def i_iron_will(d, c):
    d.polygon([(4, 5), (5, 3), (11, 3), (12, 5), (12, 10), (10, 12), (5, 12), (3, 9)], fill=ST, outline=SD)
    for x in (5, 7, 9): d.line([x, 4, x, 7], fill=SD)
    d.line([4, 8, 9, 8], fill=INK); d.line([2, 2, 1, 1], fill=FM); d.line([13, 2, 14, 1], fill=FM); d.line([7, 1, 8, 1], fill=FM)


def i_ember_wave(d, c):
    crescent(d, FD, FL); d.line([2, 4, 6, 6], fill=FM); d.line([1, 8, 7, 8], fill=FL); d.line([2, 12, 6, 10], fill=FM)


def i_inferno_wheel(d, c):
    whirl(d, FD, FM)
    for x, y in ((3, 3), (12, 12), (12, 3), (3, 12)): d.point((x, y), fill=FL)
    blade(d, 4, 11, 11, 4)


def i_knife_fan(d, c):
    for x, y in ((2, 4), (7, 1), (12, 4)):
        d.line([7, 13, x, y], fill=ST); d.line([(7 + x) // 2, (13 + y) // 2, x, y], fill=WH)
    d.rectangle([6, 11, 8, 14], fill=c)


def i_shadow_burst(d, c):
    for a in range(0, 360, 45):
        r = math.radians(a + 22); d.polygon([(7.5 + 3 * math.cos(r - .5), 7.5 + 3 * math.sin(r - .5)), (7.5 + 7 * math.cos(r), 7.5 + 7 * math.sin(r)), (7.5 + 3 * math.cos(r + .5), 7.5 + 3 * math.sin(r + .5))], fill=c)
    d.ellipse([4, 4, 11, 11], fill=rgb("#1c1030"), outline=WH)


def i_phantom_rush(d, c):
    for x, f in ((1, rgb("#4a2c78")), (5, c), (9, WH)): d.polygon([(x, 13), (x + 2, 6), (x + 1, 3), (x + 4, 2), (x + 5, 5), (x + 3, 13)], fill=f)


def i_piercing_ray(d, c):
    beam(d, c); star(d, 12, 3, 2, WH)


def i_spear_wall(d, c):
    for x in (3, 7, 11):
        d.line([x, 6, x, 14], fill=WO, width=2); d.polygon([(x, 1), (x + 1, 1), (x + 2, 5), (x - 1, 5)], fill=ST)
    d.line([1, 10, 14, 10], fill=c, width=2)


def i_whirl_spear(d, c):
    whirl(d, c); d.line([3, 12, 11, 4], fill=WO, width=2); d.polygon([(13, 2), (13, 5), (10, 2)], fill=WH)


def i_war_cry(d, c):
    d.polygon([(1, 5), (6, 6), (6, 10), (1, 11)], fill=c); d.line([2, 7, 5, 7], fill=WH)
    for r in (3, 5, 7): d.arc([6 - r, 8 - r, 6 + r, 8 + r], -45, 45, fill=FL if r < 7 else FM)


def i_earth_split(d, c):
    d.polygon([(1, 14), (14, 14), (14, 9), (1, 9)], fill=WO); d.polygon([(5, 9), (10, 9), (8, 14), (7, 14)], fill=INK); d.line([7, 9, 7, 13], fill=FM)
    d.polygon([(3, 2), (12, 2), (10, 6), (5, 6)], fill=ST, outline=WH); d.line([7, 1, 7, 7], fill=GO)


def i_blood_cyclone(d, c):
    whirl(d, c); d.polygon([(5, 5), (9, 4), (10, 8), (7, 8)], fill=ST, outline=WH); d.line([7, 8, 5, 12], fill=WO, width=2)


def i_piercing_shot(d, c):
    d.line([1, 8, 12, 8], fill=c, width=3); d.line([1, 8, 12, 8], fill=WH); d.polygon([(11, 4), (15, 8), (11, 12)], fill=WH)
    for x in (4, 8): d.arc([x - 1, 3, x + 2, 13], 90, 270, fill=SD)


def i_gale_leap(d, c):
    d.arc([2, 9, 13, 14], 0, 300, fill=c, width=2); d.arc([4, 6, 11, 10], 40, 330, fill=WH); d.polygon([(7, 0), (11, 5), (4, 5)], fill=c, outline=WH)


def i_storm_field(d, c):
    whirl(d, c); d.ellipse([6, 6, 9, 9], fill=WH, outline=SD)


def i_frost_lance(d, c):
    beam(d, rgb("#5cc8ff"), rgb("#e4faff")); d.polygon([(14, 1), (13, 7), (8, 2)], fill=WH); d.line([4, 5, 4, 7], fill=WH); d.line([9, 12, 11, 12], fill=WH)


def i_flame_pillar(d, c):
    d.polygon([(4, 13), (3, 8), (6, 5), (7, 1), (10, 5), (12, 8), (11, 13)], fill=FD); d.polygon([(5, 13), (6, 8), (8, 5), (10, 9), (10, 13)], fill=FM)
    d.polygon([(7, 13), (7, 10), (8, 9), (9, 13)], fill=FL); d.line([2, 14, 13, 14], fill=FL)


def i_blizzard(d, c):
    for a in (0, 60, 120):
        r = math.radians(a); d.line([7.5 - 6 * math.cos(r), 7.5 - 6 * math.sin(r), 7.5 + 6 * math.cos(r), 7.5 + 6 * math.sin(r)], fill=WH)
    d.ellipse([5, 5, 10, 10], outline=c); star(d, 2, 12, 1, c); star(d, 13, 2, 1, c)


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


def weapon_types():
    """WeaponType.java 의 순서"""
    text = (ROOT / "core/src/main/java/kr/jhrpg/core/WeaponType.java").read_text(encoding="utf-8")
    return re.findall(r'\b([A-Z]+)\("', text)


def main():
    out = J / "textures/font/gui"
    out.mkdir(parents=True, exist_ok=True)
    for old in out.glob("*.png"):
        old.unlink()
    providers = []

    def glyph(name, img, chars, y, height=None):
        img.save(out / f"{name}.png")
        providers.append({"type": "bitmap", "file": f"jhrpg:font/gui/{name}.png",
                          "ascent": 6 + 7 - y, "height": height or img.height, "chars": [chars]})   # 제목 글자는 y 6 에 그려진다

    titles = {name: (title, symbol) for name, title, symbol, _ in board.TOPS}
    weapons = weapon_types()
    shop_w = shop()
    colors = {w: c for w, c, _, _ in powers()}
    skills = [skill(*titles[f"SKILL_{w}"], weapon_theme(w, colors[w])) for w in weapons]
    top, body = shop_w.pieces()
    glyph("shop_top", top, chr(SHOP_TOP), HEAD_Y)
    glyph("shop_body", body, chr(SHOP_BODY), CUT)
    for i, w in enumerate(skills):
        glyph(f"skill_top_{weapons[i].lower()}", w.pieces()[0], chr(SKILL_TOP + i), HEAD_Y)
        glyph(f"skill_body_{weapons[i].lower()}", w.pieces()[1], chr(SKILL_BODY + i), CUT)
    light, mid, _ = THEMES["skill"][0]
    tab = glow(20, GOLD_L, GOLD)
    glyph("tab", tab, chr(TAB), 34)
    glyph("altar", glow(26, GOLD_L, light), chr(ALTAR), 67)
    glyph("digits", digits(), DIGITS, DIGIT_Y)
    cook_w = cook()
    top, body = cook_w.pieces()
    glyph("cook_top", top, chr(COOK_TOP), HEAD_Y)
    glyph("cook_body", body, chr(COOK_BODY), CUT)
    atlas_w, picture = atlas(), land()
    top, body = atlas_w.pieces()
    glyph("map_top", top, chr(MAP_TOP), HEAD_Y)
    glyph("map_body", body, chr(MAP_BODY), CUT)
    glyph("map_left", picture.crop((0, 0, MAP_W, MAP_H * 2)), chr(MAP_LEFT), MAP_Y, MAP_H)
    glyph("map_right", picture.crop((MAP_W, 0, MAP_W * 2, MAP_H * 2)), chr(MAP_RIGHT), MAP_Y, MAP_H)
    for kind, code in (("you", PIN_YOU), ("party", PIN_PARTY), ("goal", PIN_GOAL)):
        for n in range(PIN_ROWS):
            glyph(f"pin_{kind}", pin(kind), chr(code + n), MAP_Y + n * 2 - 5)
    # 부제목에 쓰는 글자. y 6 이 글줄의 윗변이다
    glyph("cook_bar", cook_bar(), chr(BAR), 6)
    glyph("cook_needle", needle(), chr(NEEDLE), 3)
    for n in range(6):
        glyph(f"cook_strip_{n}", Image.new("RGBA", (1 << n, 6), (255, 255, 255, 255)), chr(STRIP + n), 8)
    item("gui/cook", cook_icon())
    item("gui/herb", herb_icon())
    for n in "1235":
        item(f"gui/x{n}", batch("x" + n, False))
        item(f"gui/x{n}_on", batch("x" + n, True))
    write_json(J / "font/gui.json", {"providers": providers})

    item("gui/prev", arrow(1))
    item("gui/next", arrow(-1))
    write_json(J / "items/gui/blank.json", {"model": {"type": "minecraft:empty"}})   # 배경에 그려진 단추 위의 투명한 아이템
    icons = {}
    for weapon, color, sid, grade in powers():
        icons[sid] = weapon, *skill_icon(sid, color, grade)
        item(f"skill/{sid}", icons[sid][1])
        item(f"skill/{sid}_locked", icons[sid][2])

    # 미리보기
    s, pad = 3, 8
    crop = [w.img.crop((X0 - SIDE, 0, X0 - SIDE + W, w.img.height)) for w in (shop_w, skills[weapons.index("GREATSWORD")], skills[weapons.index("STAFF")])]
    sheet = Image.new("RGBA", (pad + (W + pad) * 3, max(c.height for c in crop) + pad * 2), (96, 118, 92, 255))
    for i, c in enumerate(crop):
        sheet.alpha_composite(c, (pad + i * (W + pad), pad))
    for i, ch in enumerate("12,480"):
        k = DIGITS.index(ch)
        im = digits().crop((k * DIGIT_W, 0, k * DIGIT_W + DIGIT_W, 8))
        im.paste(rgb("#ffe9a8"), mask=im.getchannel("A"))
        sheet.alpha_composite(im, (pad + SIDE + 64 + i * 7, pad + DIGIT_Y - HEAD_Y))
    for n, name in ((1, "GREATSWORD"), (2, "STAFF")):
        ox, oy = pad + n * (W + pad) + SIDE, pad - HEAD_Y
        sheet.alpha_composite(tab, (ox + 6 + (1 + weapons.index(name)) * 18, oy + 34))
        for i, v in enumerate(v for v in icons.values() if v[0] == name):
            for y, im in ((72, v[1]), (108, v[1] if i < 3 else v[2])):
                if y == 108 or i < 3:
                    sheet.alpha_composite(im, (ox + 8 + (ALTAR_COLS[i] if y == 72 else 1 + i) * 18, oy + y))
    (ROOT / "build").mkdir(exist_ok=True)
    sheet.resize((sheet.width * s, sheet.height * s), Image.NEAREST).save(ROOT / "build/gui_preview.png")
    k = 4
    view = atlas_w.img.crop((X0 - SIDE, 0, X0 - SIDE + W, atlas_w.img.height))
    view = view.resize((view.width * k, view.height * k), Image.NEAREST)
    view.alpha_composite(picture.resize((MAP_W * k, MAP_H * k), Image.NEAREST), ((SIDE + 7) * k, (MAP_Y - HEAD_Y) * k))
    for kind, x, y in (("you", 60, 50), ("goal", 90, 27), ("party", 70, 44)):
        view.alpha_composite(pin(kind).resize((11 * k, 11 * k), Image.NEAREST), ((SIDE + 7 + x - 5) * k, (MAP_Y - HEAD_Y + y - 5) * k))
    view.save(ROOT / "build/map_preview.png")
    print(f"생성 완료: 창 {1 + len(weapons)}종, 권능 아이콘 {len(icons)}개 -> packs/rpg\n미리보기: build/gui_preview.png")


if __name__ == "__main__":
    main()
