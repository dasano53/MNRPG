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
from art import art, bright, on_black, outline, stack, tint
from emblems import EH, EW, GOLD, GOLD_D, GOLD_L, PATTERNS, SYMBOLS, THEMES, WRAPS, emblem, mix, parcel, shape
from gen_widgets import STYLES, frame

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "packs/rpg/assets/jhrpg"

# ChestUi.java 와 같은 값
SIDE = 14                          # 창 양옆으로 나가는 폭
W = 176 + SIDE * 2
SHOP_TOP, SHOP_BODY, TAB, ALTAR = 0xE000, 0xE001, 0xE002, 0xE003
COOK_TOP, COOK_BODY = 0xE005, 0xE006
OWN_TOP, OWN_BODY = 0xE069, 0xE06A
BAZAAR_TOP, BAZAAR_BODY = 0xE007, 0xE008
WANTED_TOP, WANTED_BODY = 0xE06B, 0xE06C
GIFT_TOP, GIFT_BODY = 0xE00D, 0xE00E
LOOK_TOP, LOOK_BODY, LOOK_PARTY, LOOK_GIFT = 0xE00F, 0xE004, 0xE02B, 0xE02D
LOOK_TRADE = 0xE067
TRADE_TOP, TRADE_BODY, TRADE_OK, TRADE_READY = 0xE02E, 0xE02F, 0xE064, 0xE066
CRAFT_TOP, CRAFT_BODY = 0xE009, 0xE00A
CRAFT_PICK, CRAFT_READY, CRAFT_BASE, CRAFT_PART, CRAFT_VIEW, CRAFT_MAKE = 0xE020, 0xE022, 0xE024, 0xE026, 0xE028, 0xE029
MAP_TOP, MAP_BODY, MAP_LEFT, MAP_RIGHT = 0xE040, 0xE041, 0xE042, 0xE043
MAP_Y, MAP_W, MAP_H = 35, 162, 90                    # 둘째 줄부터 여섯째 줄까지의 칸을 덮는다
BOOK_TOP, BOOK_BODY = 0xE00B, 0xE00C
BOOK_TAB, BOOK_NODE, BOOK_LINK, BOOK_DOWN, BOOK_ARROW, BOOK_BTN = 0xE050, 0xE051, 0xE057, 0xE05B, 0xE05D, 0xE060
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
              "리": "0000000000043F840084008400843F0420042004200420041F84000400040004",
              "미": "0000000000043F84208420842084208420842084208420841F84000400040004", "보": "0000000000001004100410041FFC100410040FFC0080008000807FFF00000000",
              "월": "000000001F0420842084209C1F0400047FF4040404001FFC00041FF810000FFC", "작": "000000003F84040404040A070A0411042084000400001FFC0004000400040004",
              "제": "0000000000123F920412041204120A720A120A12111211122092001200120012", "모": "0000000000001FFC100410041004100410040FFC0080008000807FFF00000000", "험": "0000000004047FC400041F3C208420841F04000400001FFC1004100410040FFC",
              "일": "000000000E04110420842084208411040E04000400001FFC00041FF810000FFC", "길": "000000003F84008400840104010406043804000400001FFC00041FF810000FFC",
              "읽": "000000000E04110420842084208411040E04000400001F7C01041E0410040F04", "혈": "0000000004047FC4003C1F04208420BC1F04000400001FFC00041FF810000FFC"}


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


def shop(title="상점", symbol="coins", theme="shop"):
    """물건 27칸과 지갑. 장터와 선물함도 같은 배치를 쓴다"""
    w = Window(SHOP_ROWS, title, symbol, theme)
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


def own():
    """손맛 요리: 이름, 완성될 요리, 남은 칸 / 여섯 효과 / 재료와 정하기 단추"""
    w = Window(SHOP_ROWS, "손맛 요리", "pot", "win")
    w.close()
    for col in (2, 4, 6):
        w.slot(col, 1, bright=True)
    for col in (1, 2, 3, 5, 6, 7):
        w.slot(col, 2, bright=True)
    w.divider(80)
    for col in (0, 1, 2, 3, 4, 5, 8):
        w.slot(col, 4, bright=True)
    w.bag()
    return w


TASTES = {"heal": "#ff6a5c", "mana": "#5c9cff", "hp": "#ff9c4a", "defense": "#6ce0e0", "attack": "#ffd84a", "crit": "#d68cff"}


def taste_icon(kind, n):
    """효과 그림과 아래의 다섯 칸. n 칸까지 켜진다"""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    c = rgb(TASTES[kind])
    light, dark = c4(mix(c, (255, 255, 255), 0.5)), c4(mix(c, (0, 0, 0), 0.5))
    heart = [(16, 23), (5, 12), (5, 6), (9, 2), (13, 2), (16, 5), (19, 2), (23, 2), (27, 6), (27, 12)]
    if kind in ("heal", "hp"):
        shape(img, heart, light, c, dark)
        if kind == "hp":                                                             # 최대 체력: 하트 위의 더하기
            d = ImageDraw.Draw(img)
            for r, f in ((3, INK), (2, WH)):
                d.rectangle([16 - r - 2, 11 - r + 1, 16 + r + 2, 11 + r - 1], fill=f)
                d.rectangle([16 - r + 1, 11 - r - 2, 16 + r - 1, 11 + r + 2], fill=f)
    elif kind == "mana":
        shape(img, [(16, 1), (24, 13), (24, 18), (20, 23), (12, 23), (8, 18), (8, 13)], light, c, dark)
    elif kind == "defense":
        shape(img, [(16, 1), (26, 5), (25, 14), (16, 23), (7, 14), (6, 5)], light, c, dark)
    elif kind == "attack":
        shape(img, [(25, 1), (25, 6), (14, 17), (17, 20), (15, 22), (11, 19), (8, 23), (5, 20), (9, 17), (6, 13), (8, 11), (11, 14), (20, 1)], light, c, dark)
    else:
        shape(img, [(16, 1), (19, 9), (27, 12), (19, 15), (16, 23), (13, 15), (5, 12), (13, 9)], light, c, dark)
    if not n:
        img = bright(img, 0.6)
    d = ImageDraw.Draw(img)
    for i in range(5):
        d.rectangle([1 + i * 6, 26, 6 + i * 6, 31], fill=INK)
        d.rectangle([2 + i * 6, 27, 5 + i * 6, 30], fill=c if i < n else (74, 64, 58, 255))
    return img


def ladle():
    """손맛 요리 단추: 국자"""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    shape(img, [(26, 1), (30, 4), (17, 19), (13, 16)], GOLD_L, GOLD, GOLD_D)
    shape(img, [(2, 17), (19, 17), (19, 23), (14, 29), (7, 29), (2, 23)], GOLD_L, GOLD, GOLD_D)
    ImageDraw.Draw(img).ellipse([4, 15, 17, 20], fill=rgb("#b8482c"), outline=INK)
    return img


def craft():
    """최종 장비 제작: 고르기 두 줄, 재료 장비 -> 완성품, 재료, 단추"""
    c = rgb("#ff3355")
    THEMES["blood"] = ((c4(mix(c, (255, 255, 255), 0.55)), c4(mix(c, (0, 0, 0), 0.2)), c4(mix(c, (0, 0, 0), 0.6))), (30, 16, 19), (52, 18, 26), "spike")
    PATTERNS["blood"] = PATTERNS["forge"]
    w = Window(6, "혈월 제작", "anvil", "blood")
    w.close()
    top, _, line, (_, gold, _) = STYLES["normal"]
    w.paste(frame(18, 18, top + (255,), line, gold), 151, 17)        # 대장장이의 솜씨
    for row in (1, 2):
        for col in range(1, 8):
            w.slot(col, row, bright=True)
    w.rect(97, 54, 97, 70, c4(w.mid))                                # 방어구 | 장신구
    for col in (2, 6):
        w.slot(col, 3, bright=True)
    pts = [(66, 79), (100, 79), (100, 75), (110, 80), (100, 85), (100, 81), (66, 81)]
    shape(w.img, [w.at(*p) for p in pts], w.light, w.mid, w.dark)
    for col in (1, 2, 3, 4, 5, 7):
        w.slot(col, 4, bright=True)
    w.bag()
    return w


def look():
    """모험가 창: 왼쪽에 해 질 녘 언덕에 선 얼굴과 레벨 패, 가운데에 장비 두 줄, 오른쪽에 직업·칭호·기록"""
    w = Window(6, "모험가", "compass", "job")
    w.close()
    x0, y0, size = 25, 35, 54
    w.paste(frame(size, size, c4(w.header), w.mid, w.light), x0, y0)
    top, low = (58, 52, 104), (250, 168, 104)
    for y in range(3, size - 3):
        k = min(1, (y - 3) / 34)
        w.rect(x0 + 3, y0 + y, x0 + size - 4, y0 + y, c4(mix(top, low, k)))
    for x, y in ((9, 8), (17, 13), (40, 7), (46, 15), (30, 6), (12, 19)):  # 이른 별
        w.rect(x0 + x, y0 + y, x0 + x, y0 + y, (255, 244, 214, 255))
    w.d.ellipse([w.at(x0 + 36, y0 + 22), w.at(x0 + 46, y0 + 32)], fill=(255, 226, 150, 255))
    for color, base, wave in (((132, 92, 122, 255), 31, ((9, 5), (4, 3))), ((78, 74, 92, 255), 38, ((13, 4), (5, 2))), ((44, 62, 56, 255), 45, ((17, 3), (7, 1)))):
        for x in range(3, size - 3):
            h = base + sum(math.sin((x + base * 3) / a) * b for a, b in wave)
            w.rect(x0 + x, round(y0 + h), x0 + x, y0 + size - 4, color)
    for bx, by, bh in ((8, 27, 9), (13, 24, 12), (17, 28, 8)):             # 멀리 보이는 성
        w.rect(x0 + bx, y0 + by, x0 + bx + 3, y0 + by + bh, (62, 50, 78, 255))
        w.rect(x0 + bx + 1, y0 + by + 3, x0 + bx + 1, y0 + by + 4, (255, 214, 120, 255))
    # 레벨 패
    w.paste(frame(size, 14, c4(mix(w.panel, (0, 0, 0), 0.5)), GOLD_D, GOLD), x0, 91)
    for i, rows in enumerate((("100", "100", "100", "100", "100", "100", "111"), ("10001", "10001", "10001", "01010", "01010", "01010", "00100"))):
        for j, bits in enumerate(rows):
            for n, bit in enumerate(bits):
                if bit == "1":
                    w.rect(x0 + 11 + i * 4 + n, 94 + j, x0 + 11 + i * 4 + n, 94 + j, GOLD_L)
    for row in range(1, 5):
        for col in (5, 6):
            w.slot(col, row, bright=True)
    for row in range(1, 4):
        w.slot(8, row, bright=True)
    w.bag()
    return w


def trade():
    """거래: 왼쪽에 내 칸 4x3, 오른쪽에 상대 칸 4x3, 그 아래 얼굴과 금액, 맨 아래에 골드 단추와 확인"""
    w = Window(6, "거래", "swap", "party")
    w.close()
    for row in (1, 2, 3):
        for col in (0, 1, 2, 3, 5, 6, 7, 8):
            w.slot(col, row, bright=True)
    for y, flip in ((54, 1), (66, -1)):                              # 오가는 화살표
        shape(w.img, [w.at(88 + flip * x, y + dy) for x, dy in ((-7, -1), (1, -1), (1, -5), (8, 0), (1, 5), (1, 1), (-7, 1))], w.light, w.mid, w.dark)
    for col, x in ((0, 25), (8, 97)):
        w.slot(col, 4)
        w.paste(frame(54, 14, c4(mix(w.panel, (0, 0, 0), 0.5)), GOLD_D, GOLD), x, 91)
    for col in range(4):
        w.slot(col, 5, bright=True)
    w.bag()
    return w


def ready():
    """확인한 사람의 칸을 두르는 초록 테 (76x58)"""
    img = Image.new("RGBA", (76, 58), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for i, c in enumerate((rgb("#2c6a30"), rgb("#8cf07a"), rgb("#2c6a30", 170))):
        d.rectangle([i, i, 75 - i, 57 - i], outline=c)
    return img


NONE = {   # 빈 장비 칸의 그림자
    "weapon": [[(12, 1), (14, 1), (14, 3), (7, 10), (5, 8)], [(3, 8), (7, 12), (6, 13), (2, 9)], [(4, 11), (4, 12), (2, 14), (1, 13)]],
    "head": [[(3, 12), (3, 5), (5, 3), (10, 3), (12, 5), (12, 12), (10, 12), (10, 8), (5, 8), (5, 12)]],
    "chest": [[(1, 3), (5, 2), (6, 4), (9, 4), (10, 2), (14, 3), (14, 7), (11, 7), (11, 13), (4, 13), (4, 7), (1, 7)]],
    "legs": [[(4, 2), (11, 2), (12, 14), (9, 14), (8, 6), (7, 6), (6, 14), (3, 14)]],
    "feet": [[(2, 4), (5, 4), (5, 9), (7, 10), (7, 12), (2, 12)], [(9, 4), (12, 4), (12, 9), (14, 10), (14, 12), (9, 12)]],
    "ring": [], "necklace": [[(8, 9), (10, 11), (8, 14), (7, 14), (5, 11), (7, 9)]], "earring": [[(8, 7), (11, 10), (8, 14), (7, 14), (4, 10), (7, 7)]],
}


def none_icon(kind):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    fill = (74, 96, 90, 255)
    for pts in NONE[kind]:
        d.polygon(pts, fill=fill)
    if kind == "ring":
        d.ellipse([3, 5, 12, 14], outline=fill, width=2)
        d.polygon([(6, 1), (9, 1), (10, 3), (8, 5), (7, 5), (5, 3)], fill=fill)
    elif kind == "necklace":
        d.arc([2, -4, 13, 10], 0, 180, fill=fill, width=1)
    elif kind == "earring":
        d.arc([6, 1, 10, 6], 160, 90, fill=fill, width=1)
    return img


def big_button(text, width, style):
    """글자가 적힌 한 줄 높이 단추"""
    fill, edge, ink = style
    img = frame(width, 17, fill, INK, edge)
    step = 17 if len(text) < 4 else 16
    x = (width - step * len(text) + text.count(" ") * (step - 6)) // 2 + (1 if step == 17 else 0)
    for ch in text:
        if ch == " ":
            x += 6
            continue
        for y in range(16):
            bits = int(board.HEX[ch][y * 4:y * 4 + 4], 16)
            for i in range(16):
                if bits >> (15 - i) & 1:
                    img.putpixel((x + i, y), ink)
        x += step
    return img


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


# ───────────────────────── 모험 일지 ─────────────────────────
BOOK_STATE = (((58, 104, 52), "#8fe07a"), ((150, 98, 30), "#ffe08a"), ((44, 38, 36), "#6a5c50"))   # 끝냄, 지금, 아직


def book():
    """위: 장 여덟 개. 가운데: 단계가 이어지는 길(겹쳐 그린다). 아래: 단추와 익혀 두기"""
    w = Window(6, "모험 일지", "scroll", "quest")
    w.close()
    paper, edge = (74, 56, 40, 255), c4(mix(w.panel, w.mid[:3], 0.7))
    w.paste(frame(170, 57, paper, INK, edge), 3, 33)
    for x, y in ((8, 38), (167, 38), (8, 84), (167, 84)):
        w.diamond(x, y, 2)
    for col in range(1, 8):
        w.slot(col, 5, bright=True)
    w.bag()
    return w


def book_node(state):
    fill, edge = BOOK_STATE[state]
    img = frame(20, 20, c4(fill), INK, rgb(edge))
    if state == 1:
        ImageDraw.Draw(img).rectangle([1, 1, 18, 18], outline=WH)
    return img


def book_link(lit, down):
    """단계 사이의 발자국 점선"""
    img = Image.new("RGBA", (8, 14) if down else (14, 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for i in range(3):
        x, y = (3, 1 + i * 5) if down else (1 + i * 5, 3)
        d.rectangle([x - 1, y - 1, x + 2, y + 2], fill=INK)
        d.rectangle([x, y, x + 1, y + 1], fill=rgb("#ffe08a" if lit else "#7a6856"))
    return img


def book_arrow(turn):
    """지금 단계를 가리키는 화살촉. turn: 0 오른쪽 1 왼쪽 2 아래"""
    img = Image.new("RGBA", (14, 14), (0, 0, 0, 0))
    shape(img, [(3, 1), (12, 7), (3, 13)], WH, rgb("#ffe08a"), GOLD_D)
    return img.transpose(Image.Transpose.FLIP_LEFT_RIGHT) if turn == 1 else img.rotate(-90) if turn == 2 else img


def step_icon(kind, state):
    """32x32 단계 그림. state: "" 할 일, "_done" 끝낸 것"""
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if kind == "lock":
        d.arc([10, 5, 21, 20], 180, 360, fill=INK, width=5)
        d.arc([11, 6, 20, 20], 180, 360, fill=(150, 140, 130, 255), width=2)
        d.rectangle([7, 14, 24, 27], fill=(112, 98, 84, 255), outline=INK)
        d.rectangle([15, 18, 16, 23], fill=INK)
        return img
    if kind == "check":
        for c, n in ((INK, 9), (rgb("#8fe07a"), 5)):
            d.line([(5, 17), (13, 25), (27, 8)], fill=c, width=n, joint="curve")
        return img
    if kind == "level":
        shape(img, [(16, 2), (28, 15), (21, 15), (21, 29), (11, 29), (11, 15), (4, 15)], WH, rgb("#8ff06a"), rgb("#2f7a2c"))
    elif kind.startswith("meet_"): # 만날 인물의 얼굴 (gen_npc.py 가 그린 것)
        face = Image.open(J / f"textures/item/npc/{kind[5:]}_face.png").convert("RGBA").resize((24, 24), Image.NEAREST)
        d.rectangle([2, 2, 29, 29], fill=INK)
        img.alpha_composite(face, (4, 4))
    else:
        ink = art({"kill": "W_Sword006", "weapon": "W_Sword003", "find": "I_Map", "dungeon": "w_cavern_entrance"}[kind], 30)
        img.alpha_composite(ink, (16 - ink.width // 2, 16 - ink.height // 2))
    if state:
        img = bright(img, 0.6)
        d = ImageDraw.Draw(img)
        for c, n in ((INK, 7), (rgb("#8fe07a"), 3)):
            d.line([(15, 23), (20, 28), (29, 16)], fill=c, width=n, joint="curve")
    return img


def chapter_icon(no, state):
    """장 번호가 적힌 책갈피"""
    fill, edge = BOOK_STATE[state]
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.polygon([(2, 0), (13, 0), (13, 15), (7, 12), (2, 15)], fill=c4(fill), outline=INK)
    d.line([3, 1, 12, 1], fill=rgb(edge))
    for y, row in enumerate(DIGIT_ROWS[str(no)].split()):
        for x, bit in enumerate(row):
            if bit == "1":
                img.putpixel((5 + x, 3 + y), rgb(edge))
    return img


# 지역 색: Continent.java 의 Zone 순서
LAND = [(52, 112, 158), (234, 212, 150), (148, 186, 84), (112, 156, 70), (92, 136, 92), (236, 242, 248), (160, 212, 236), (150, 144, 132), (92, 82, 84), (232, 98, 36),
        (206, 126, 72), (236, 176, 200), (104, 146, 76), (178, 160, 116), (216, 190, 92), (206, 190, 162), (150, 140, 128)]
# 지명 그림: (tools/art 의 이름, 크기, 지붕 색)
PLACE = {"capital": ("w_stronghold", 42, (206, 62, 48)), "port": ("w_dock", 30, (60, 122, 200)), "village": ("w_farm", 27, (196, 120, 52)), "mine": ("w_coal_mine", 27, None),
         "lighthouse": ("w_guard_tower", 24, (214, 66, 54)), "shrine": ("w_church", 26, (226, 112, 160)),
         "ash": ("w_yale_cave", 26, None), "frost": ("w_cavern_entrance", 26, None), "ember": ("w_academy", 28, (200, 74, 40)),
         "moss": ("w_cavern_entrance_brown", 26, None), "sun": ("w_temple", 28, (236, 180, 60)), "dragon": ("w_wyrm_egg_level_4", 25, None),
         "moon": ("w_temple", 26, (236, 150, 200)), "bones": ("w_farm", 27, (236, 226, 196)), "tide": ("w_cavern_entrance", 26, None), "altar": ("w_temple", 24, (150, 150, 170))}


def place(kind):
    if kind == "field":                                                                     # 사냥터: 붉은 표식 위의 엇갈린 칼
        img = Image.new("RGBA", (15, 15), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse([0, 0, 14, 14], fill=INK)
        d.ellipse([1, 1, 13, 13], fill=GOLD)
        d.ellipse([2, 2, 12, 12], fill=(150, 34, 30, 255))
        d.ellipse([2, 2, 11, 10], fill=(196, 52, 42, 255))
        for flip in (1, -1):
            for n in range(-3, 4):
                img.putpixel((7 + n * flip, 7 + n), WH if n < 2 else GOLD_L)
            img.putpixel((7 + 3 * flip, 8), GOLD_L)
            img.putpixel((7 + flip, 10), GOLD_L)
        return img
    if kind == "range":                                                                     # 바람 활터: 과녁과 꽂힌 화살
        img = Image.new("RGBA", (15, 15), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        for r, c in ((7, INK), (6, (44, 122, 136, 255)), (4, (247, 226, 190, 255)), (2, (214, 66, 58, 255))):
            d.ellipse([7 - r, 7 - r, 7 + r, 7 + r], fill=c)
        d.line([7, 7, 13, 1], fill=GOLD_L)
        d.point([(12, 1), (13, 2), (14, 1), (13, 0)], fill=WH)
        return img
    name, size, hue = PLACE[kind]
    img = bright(art(name, size, hue=hue), 1.6 if kind == "sun" else 1.2)
    if kind in ("frost", "moss", "tide"):
        img = tint(img, {"frost": (150, 200, 236), "moss": (120, 160, 84), "tide": (70, 176, 168)}[kind], 0.55)
    return outline(img)


def tree(kind):
    """나무 한 그루. (잎 밝은색, 잎, 그늘)"""
    light, leaf, dark = {"FOREST": ((134, 184, 74), (84, 138, 52), (48, 92, 42)), "PINE": ((96, 158, 106), (54, 110, 78), (30, 70, 56)),
                         "SNOW": ((255, 255, 255), (178, 206, 222), (62, 96, 104)), "CHERRY": ((255, 224, 238), (244, 158, 194), (190, 92, 140)),
                         "MOSS": ((142, 178, 84), (84, 122, 56), (46, 78, 44)), "CRYSTAL": ((244, 255, 255), (132, 208, 240), (70, 130, 190))}[kind]
    rows = {"PINE": "..#..|.o#..|.o##.|.o##.|oo###|..t..", "SNOW": "..o..|.oo..|.o##.|.oo#.|oo###|..t..", "CRYSTAL": "..o..|.oo#.|.oo#.|o.o##|oo###|.###."}.get(
        kind, ".oo..|ooo#.|oo###|o####|.###.|..t..").split("|")
    img = Image.new("RGBA", (7, 8), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c != ".":
                img.putpixel((x + 1, y + 1), {"o": light, "#": leaf, "t": (92, 62, 42)}[c] + (255,))
    return outline(img.crop((1, 1, 6, 7)), dark + (255,))


def land():
    """대륙 그림 324x180 (칸의 두 배 크기): 풀·물 질감, 높이 그늘, 해안선, 숲과 산, 길, 지명 그림"""
    import random
    import numpy as np
    import yaml
    from PIL import ImageFilter
    res = ROOT / "plugin/src/main/resources"
    cells = np.asarray(Image.open(res / "continent.png").convert("RGB")).astype(int)
    ih, iw = MAP_H * 2, MAP_W * 2
    h, w = cells.shape[:2]
    ys, xs = (np.arange(ih) + 0.5) * h / ih, (np.arange(iw) + 0.5) * w / iw
    pick = cells[ys.astype(int)][:, xs.astype(int)]
    top, zone = pick[..., 0], pick[..., 1]
    names = ["SEA", "BEACH", "PLAINS", "FOREST", "PINE", "SNOW", "CRYSTAL", "ROCK", "ASH", "MAGMA", "CANYON", "CHERRY", "MOSS", "ROAD", "FARM", "CITY", "GRAVEL"]
    sea = zone == 0
    blur = lambda a, r: np.asarray(Image.fromarray(np.clip(a, 0, 255).astype("uint8")).filter(ImageFilter.GaussianBlur(r))).astype(float)

    def grain(name, power):                                                                 # 바닥 그림의 결만 (평균 1)
        t = np.asarray(Image.open(ROOT / f"tools/art/{name}.png").convert("L")).astype(float)
        t = np.tile(t / t.mean(), (ih // t.shape[0] + 1, iw // t.shape[1] + 1))[:ih, :iw]
        return (1 + (t - 1) * power)[..., None]

    color = np.array(LAND, float)
    ground = color[zone]
    ground[sea] = color[1]
    ground = blur(ground, 1.1) * grain("w_plains_1", 0.22)                                    # 지역 경계는 부드럽게
    high = blur(top, 1)
    slope = high - np.roll(np.roll(high, 2, 0), 2, 1)
    ground *= (1 + np.clip(slope, -14, 14) * 0.028)[..., None]
    far = blur(np.where(sea, 0, 255), 7) / 255                                              # 뭍에 가까울수록 옅은 물빛
    depth = np.clip(far * 2.2, 0, 1)[..., None]
    water = (np.array((34, 84, 132)) * (1 - depth) + np.array((104, 184, 200)) * depth) * grain("w_ocean_inner", 0.35)
    out = np.where(sea[..., None], water, ground)
    touch = lambda m: np.roll(m, 1, 0) | np.roll(m, -1, 0) | np.roll(m, 1, 1) | np.roll(m, -1, 1)
    foam = sea & touch(~sea)
    ring = sea & ~foam & touch(foam)
    out[foam] = (236, 246, 240)
    out[ring] = out[ring] * 0.6 + np.array((190, 228, 230)) * 0.4
    under = ~sea & np.roll(sea, -1, 0)
    out[under] *= 0.62                                                                      # 남쪽 물가의 벼랑 그늘
    img = Image.fromarray(np.clip(out, 0, 255).astype("uint8")).convert("RGBA")

    conf = yaml.safe_load((res / "continent.yml").read_text(encoding="utf-8"))
    fields = yaml.safe_load((res / "dungeons.yml").read_text(encoding="utf-8"))["fields"]
    at = lambda x, z: (round((x + w / 2) * iw / w), round((z + h / 2) * ih / h))
    marks = [(*at(p["x"], p["z"]), p["kind"]) for p in conf["places"].values() if p["kind"] != "field"]
    swords = [(*at(f["x"], f["z"]), "field") for f in fields.values() if f.get("world") == "jh_land"]
    def aside(x, y, _):                                                                     # 건물과 겹치는 사냥터 표식은 옆으로 비킨다
        for r in range(0, 26, 2):
            for i in range(16):
                px, py = round(x + math.cos(math.tau * i / 16) * r), round(y + math.sin(math.tau * i / 16) * r)
                if not sea[py, px] and all(math.hypot(px - mx, py - my) > (28 if kind == "capital" else 20) for mx, my, kind in marks):
                    return px, py, "field"
        return x, y, "field"

    swords = [aside(*q) for q in swords]
    lines = [[at(*(q if isinstance(q, list) else (conf["places"][q]["x"], conf["places"][q]["z"]))) for q in road] for road in conf["roads"]]
    busy = Image.new("L", img.size, 0)                                                      # 나무와 산이 비켜 갈 자리
    d = ImageDraw.Draw(busy)
    for pts in lines:
        d.line(pts, fill=255, width=7)
    for x, y, kind in marks + swords:
        r = 24 if kind == "capital" else 10 if kind == "field" else 16
        d.ellipse([x - r, y - r, x + r, y + r], fill=255)

    d = ImageDraw.Draw(img)
    for color, width in (((74, 48, 30, 255), 4), ((236, 208, 148, 255), 2)):
        for pts in lines:
            d.line(pts, fill=color, width=width, joint="curve")
    rnd = random.Random(7)
    stamps = []
    peak = {"ROCK": (150, 146, 140), "SNOW": (214, 232, 246), "ASH": (92, 78, 80), "CANYON": (206, 116, 66), "PINE": (138, 146, 132)}
    chance = {"FOREST": 0.75, "PINE": 0.7, "SNOW": 0.3, "CHERRY": 0.7, "MOSS": 0.75, "CRYSTAL": 0.5, "PLAINS": 0.05}
    for gy in range(4, ih - 6, 4):
        for gx in range(4, iw - 4, 5):
            x, y = gx + rnd.randint(-1, 1) + gy // 4 % 2 * 2, gy + rnd.randint(-1, 1)
            if x >= iw - 4 or busy.getpixel((x, y)) or sea[max(0, y - 4):y + 4, max(0, x - 4):x + 5].any():
                continue
            kind = names[zone[y, x]]
            if rnd.random() < chance.get(kind, 0):
                stamps.append((y, x, tree("FOREST" if kind == "PLAINS" else kind)))
    for _ in range(900):                                                                    # 산은 높고 가파른 곳에
        x, y = rnd.randrange(10, iw - 10), rnd.randrange(12, ih - 8)
        kind = names[zone[y, x]]
        if kind not in peak or (kind != "ROCK" and top[y, x] < (84 if kind == "CANYON" else 98)) or busy.getpixel((x, y)) or sea[y - 4:y + 5, x - 7:x + 8].any():
            continue
        if any(abs(x - q[1]) < 11 and abs(y - q[0]) < 7 for q in stamps if q[2].width > 9):
            continue
        size = rnd.randint(13, 17) + (top[y, x] > 120) * 4
        stamps = [q for q in stamps if q[2].width > 9 or abs(x - q[1]) > size // 2 or not -size < q[0] - y < 3]
        hill = bright(tint(art("w_mountains_outer", size), peak[kind], 0.85), 1.3)
        if kind == "SNOW" or top[y, x] > 128 and kind == "ROCK":                             # 눈 덮인 꼭대기
            for sy in range(hill.height // 2):
                for sx in range(hill.width):
                    p = hill.getpixel((sx, sy))
                    if p[3] > 120 and sy < hill.height * 0.32 + (sx % 3):
                        hill.putpixel((sx, sy), tuple(min(255, int(v * 0.4 + 160)) for v in p[:3]) + (p[3],))
        stamps.append((y, x, outline(hill, (44, 36, 34, 190))))
    ships = [(art("w_ship", 20, flip=f, hue=(190, 60, 50)), x, y) for f, x, y in ((False, 190, 160), (True, 292, 34)) if sea[y - 8:y + 9, x - 10:x + 11].all()]
    stamps += [(y + 8, x, outline(ship, (20, 40, 60, 200))) for ship, x, y in ships]
    stamps += [(y + 12, x, place(kind)) for x, y, kind in marks if kind != "range"]
    for y, x, stamp in sorted(stamps, key=lambda q: q[0]) + [(y + 7, x, place(kind)) for x, y, kind in swords + [m for m in marks if m[2] == "range"]]:
        sx, sy = x - stamp.width // 2, y - stamp.height + 2
        sx, sy = max(2, min(iw - 2 - stamp.width, sx)), max(2, min(ih - 2 - stamp.height, sy))
        if stamp.width > 9:                                                                 # 땅에 붙는 그림자
            shade = Image.new("RGBA", img.size, (0, 0, 0, 0))
            ImageDraw.Draw(shade).ellipse([sx + 1, sy + stamp.height - 5, sx + stamp.width + 1, sy + stamp.height], fill=(20, 16, 20, 80))
            img.alpha_composite(shade)
        img.alpha_composite(stamp, (sx, sy))
    a = np.asarray(img).astype(float)
    edge = np.minimum.reduce(np.broadcast_arrays(np.arange(iw)[None, :], np.arange(ih)[:, None], np.arange(iw)[None, ::-1], np.arange(ih)[::-1, None]))
    k = np.clip(0.5 + edge * 0.06, 0, 1)[..., None]                                          # 가장자리로 갈수록 어둡게
    a[..., :3] = a[..., :3] * k + np.array((30, 24, 22)) * (1 - k)
    img = Image.fromarray(a.astype("uint8"))
    cx, cy = 24, 24                                                                          # 나침반
    d = ImageDraw.Draw(img)
    d.ellipse([cx - 11, cy - 11, cx + 11, cy + 11], outline=INK, width=3)
    d.ellipse([cx - 10, cy - 10, cx + 10, cy + 10], outline=GOLD)
    for i in range(4):
        a, b = [(0, -1), (1, 0), (0, 1), (-1, 0)][i], [(1, 0), (0, 1), (-1, 0), (0, -1)][i]
        shape(img, [(cx + a[0] * 15, cy + a[1] * 15), (cx + b[0] * 3, cy + b[1] * 3), (cx - b[0] * 3, cy - b[1] * 3)], WH if i else (255, 170, 150, 255), GOLD_L if i else (214, 60, 48, 255), GOLD_D)
    return img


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
    return stack(32, (on_black("w_cauldron").resize((32, 30), Image.Resampling.LANCZOS), 0, 0))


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


# 권능 id: tools/art 의 그림. 무기마다 한 줄
SKILL_ART = {
    "shield_charge": "S_Holy09", "rally": "S_Holy01", "shield_bash": "E_Gold01", "sword_wave": "S_Wind05", "bulwark": "E_Metal06", "sanctuary": "S_Holy02", "verdict": "S_Holy08",
    "ember_fissure": "S_Fire06", "blazing_rush": "S_Dagger03", "iron_will": "S_Buff08", "ember_wave": "S_Fire07", "ember_dive": "S_Dagger05", "inferno_wheel": "S_Sword06", "lords_blade": "S_Sword01",
    "flurry": "S_Shadow08", "shadow_step": "S_Shadow14", "knife_fan": "S_Dagger06", "shadow_burst": "S_Shadow09", "blade_storm": "S_Shadow13", "phantom_rush": "S_Wind07", "moonless": "S_Light03",
    "lunge": "S_Bow11", "sweep": "S_Water06", "piercing_ray": "S_Light01", "spear_wall": "E_Metal07", "skyward": "S_Magic04", "whirl_spear": "S_Wind01", "comet_lance": "S_Ice09",
    "ground_smash": "S_Earth04", "cleave": "W_Axe010", "war_cry": "S_Buff14", "earth_split": "S_Earth07", "quake": "S_Earth06", "blood_cyclone": "S_Wind02", "titan_fall": "S_Earth02",
    "volley": "S_Bow08", "retreat_shot": "S_Bow02", "piercing_shot": "S_Bow12", "gale_leap": "S_Wind06", "arrow_rain": "S_Bow13", "storm_field": "S_Magic02", "starfall_shot": "S_Bow06",
    "heal": "S_Holy10", "arcane_burst": "S_Magic01", "frost_lance": "S_Ice04", "flame_pillar": "S_Fire02", "ward": "S_Water07", "blizzard": "S_Ice02", "meteor": "S_Fire05",
    # 두 번째 묶음
    "counter_stance": "S_Magic10", "light_barrier": "S_Holy07", "heaven_swords": "S_Sword09",
    "blood_oath": "S_Sword07", "executioner": "S_Sword10", "sword_rain": "S_Magic08",
    "venom_blade": "S_Poison02", "backstab": "S_Sword04", "shadow_clones": "S_Buff13",
    "returning_spear": "S_Bow05", "vortex_spear": "S_Water05", "thunder_spear": "S_Thunder06",
    "axe_throw": "W_Axe008", "war_drum": "S_Buff09", "beheading": "W_Axe011",
    "snare_trap": "S_Bow09", "poison_arrow": "S_Poison07", "star_bombard": "S_Bow03",
    "chain_lightning": "S_Thunder04", "gravity_orb": "S_Shadow02", "spirit_orbs": "S_Ice06",
}


def skill_icon(sid, weapon_color, grade):
    """32x32: 등급 색 테두리 + 무기 색 바탕 + 권능 그림. (배움, 못 배움) 두 장"""
    base = rgb(weapon_color)
    img = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    for y in range(32):
        for x in range(32):
            k = min(1, math.hypot(x - 15.5, y - 13) / 21)
            img.putpixel((x, y), c4(mix(mix(base, (20, 14, 30), 0.35), (16, 12, 22), k)))
    ink = art(SKILL_ART[sid])
    if sid == "blood_cyclone":
        ink = tint(ink, (230, 60, 60), 0.85)
    if max(ink.size) > 30:
        x, y = (ink.width - min(30, ink.width)) // 2, (ink.height - min(30, ink.height)) // 2
        ink = ink.crop((x, y, x + min(30, ink.width), y + min(30, ink.height)))
    img.alpha_composite(ink, (16 - ink.width // 2, 16 - ink.height // 2))
    d = ImageDraw.Draw(img)
    edge = rgb(GRADE[grade])
    d.rectangle([0, 0, 31, 31], outline=INK)
    d.rectangle([1, 1, 30, 30], outline=edge)
    d.line([2, 30, 30, 30, 30, 2], fill=c4(mix(edge, (0, 0, 0), 0.4)))
    for sx in (0, 31):                                              # 모서리 징
        for sy in (0, 31):
            ix, iy = (1 if sx == 0 else -1), (1 if sy == 0 else -1)
            d.line([sx + ix * 2, sy + iy * 2, sx + ix * 5, sy + iy * 2], fill=edge)
            d.line([sx + ix * 2, sy + iy * 2, sx + ix * 2, sy + iy * 5], fill=edge)
            img.putpixel((sx, sy), (0, 0, 0, 0))
    r, g, b, a = img.convert("LA").convert("RGBA").split()
    locked = Image.merge("RGBA", [c.point(lambda v: int(v * 0.42)) for c in (r, g, b)] + [a])
    d = ImageDraw.Draw(locked)                                      # 가운데 자물쇠
    for c, n in ((INK, 5), (ST, 2)):
        d.arc([11, 7, 20, 20], 180, 360, fill=c, width=n)
    d.rectangle([8, 14, 23, 25], fill=GO, outline=INK)
    d.rectangle([9, 15, 22, 16], fill=FL)
    d.rectangle([9, 23, 22, 24], fill=GD)
    d.rectangle([15, 18, 16, 21], fill=INK)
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
    bazaar_w = shop("장터", "stall", "party")
    top, body = bazaar_w.pieces()
    glyph("bazaar_top", top, chr(BAZAAR_TOP), HEAD_Y)
    glyph("bazaar_body", body, chr(BAZAAR_BODY), CUT)
    top, body = shop("구합니다", "notice", "party").pieces()
    glyph("wanted_top", top, chr(WANTED_TOP), HEAD_Y)
    glyph("wanted_body", body, chr(WANTED_BODY), CUT)
    top, body = shop("선물함", "parcel", "win").pieces()
    glyph("gift_top", top, chr(GIFT_TOP), HEAD_Y)
    glyph("gift_body", body, chr(GIFT_BODY), CUT)
    top, body = look().pieces()
    glyph("look_top", top, chr(LOOK_TOP), HEAD_Y)
    glyph("look_body", body, chr(LOOK_BODY), CUT)
    glyph("look_party", big_button("파티", 54, ((38, 74, 112, 255), rgb("#8cc4f0"), rgb("#e8f6ff"))), chr(LOOK_PARTY), 108)
    glyph("look_party_off", big_button("파티", 54, ((44, 36, 38, 255), (84, 70, 70, 255), (134, 120, 118, 255))), chr(LOOK_PARTY + 1), 108)
    glyph("look_gift", big_button("선물", 54, ((150, 98, 30, 255), GOLD, rgb("#fff2d0"))), chr(LOOK_GIFT), 108)
    green_btn, off_btn = ((38, 96, 48, 255), rgb("#8fe07a"), rgb("#eaffe0")), ((44, 36, 38, 255), (84, 70, 70, 255), (134, 120, 118, 255))
    glyph("look_trade", big_button("거래", 54, green_btn), chr(LOOK_TRADE), 108)
    glyph("look_trade_off", big_button("거래", 54, off_btn), chr(LOOK_TRADE + 1), 108)
    top, body = trade().pieces()
    glyph("trade_top", top, chr(TRADE_TOP), HEAD_Y)
    glyph("trade_body", body, chr(TRADE_BODY), CUT)
    glyph("trade_ok", big_button("확인", 72, green_btn), chr(TRADE_OK), 108)
    glyph("trade_cancel", big_button("취소", 72, ((150, 98, 30, 255), GOLD, rgb("#fff2d0"))), chr(TRADE_OK + 1), 108)
    glyph("trade_ready", ready(), chr(TRADE_READY), 33)
    for kind in NONE:
        item(f"gui/none_{kind}", none_icon(kind))
    # 얼굴: 마크의 머리 모형을 크게. 칸 밖으로 나가도 잘리지 않게 한다
    write_json(J / "models/item/gui/face.json", {"display": {"gui": {"rotation": [18, 32, 0], "translation": [0, 8, 0], "scale": [2.5, 2.5, 2.5]}}})
    write_json(J / "items/gui/face.json", {"oversized_in_gui": True, "model": {"type": "minecraft:special", "base": "jhrpg:item/gui/face", "model": {"type": "minecraft:player_head"},
                                           "transformation": {"left_rotation": [1.0, 0.0, 0.0, 0.0], "right_rotation": [0.0, 0.0, 0.0, 1.0], "scale": [1.0, 1.0, 1.0], "translation": [0.5, 0.0, 0.5]}}})
    for n in range(len(WRAPS)):
        item(f"gui/parcel_{n}", parcel(32, n))
    craft_w = craft()
    top, body = craft_w.pieces()
    glyph("craft_top", top, chr(CRAFT_TOP), HEAD_Y)
    glyph("craft_body", body, chr(CRAFT_BODY), CUT)
    green, red = (rgb("#6ce05a"), rgb("#2f7a2c")), (rgb("#ff5a4a"), rgb("#7a2420"))
    for n in range(2):
        glyph(f"craft_pick_{n}", glow(20, GOLD_L, GOLD), chr(CRAFT_PICK + n), 34 + n * 18)
        glyph(f"craft_ready_{n}", glow(20, *green), chr(CRAFT_READY + n), 34 + n * 18)
        glyph(f"craft_base_{n}", glow(20, *(green, red)[n]), chr(CRAFT_BASE + n), 70)
        glyph(f"craft_part_{n}", glow(20, *(green, red)[n]), chr(CRAFT_PART + n), 88)
    glyph("craft_view", big_button("미리보기", 72, ((38, 52, 70, 255), rgb("#7fc8f0"), rgb("#dff4ff"))), chr(CRAFT_VIEW), 108)
    glyph("craft_make", big_button("제작", 54, ((150, 34, 52, 255), GOLD, rgb("#fff2d0"))), chr(CRAFT_MAKE), 108)
    glyph("craft_make_off", big_button("제작", 54, ((44, 36, 38, 255), (84, 70, 70, 255), (134, 120, 118, 255))), chr(CRAFT_MAKE + 1), 108)
    book_w = book()
    top, body = book_w.pieces()
    glyph("book_top", top, chr(BOOK_TOP), HEAD_Y)
    glyph("book_body", body, chr(BOOK_BODY), CUT)
    glyph("book_tab", glow(20, GOLD_L, GOLD), chr(BOOK_TAB), 16)
    for n, y in enumerate((36, 72)):                                 # 단계가 놓이는 두 줄. 아이템의 윗변
        for state in range(3):
            glyph(f"book_node_{state}", book_node(state), chr(BOOK_NODE + n * 3 + state), y - 2)
        for lit in range(2):
            glyph(f"book_link_{lit}", book_link(lit, False), chr(BOOK_LINK + n * 2 + lit), y + 4)
        glyph(f"book_arrow_{n}", book_arrow(n), chr(BOOK_ARROW + n), y + 1)
    for lit in range(2):
        glyph(f"book_down_{lit}", book_link(lit, True), chr(BOOK_DOWN + lit), 56)
    glyph("book_arrow_2", book_arrow(2), chr(BOOK_ARROW + 2), 56)
    glyph("book_lead", big_button("길 안내", 72, ((150, 98, 30, 255), GOLD, rgb("#fff2d0"))), chr(BOOK_BTN), 90)
    glyph("book_lead_off", big_button("길 안내", 72, ((44, 36, 38, 255), (84, 70, 70, 255), (134, 120, 118, 255))), chr(BOOK_BTN + 1), 90)
    glyph("book_read", big_button("이야기 읽기", 90, ((38, 52, 70, 255), rgb("#7fc8f0"), rgb("#dff4ff"))), chr(BOOK_BTN + 2), 90)
    people = [f"meet_{f.stem[:-5]}" for f in sorted((J / "textures/item/npc").glob("*_face.png")) if f.stem != "quest_face"]
    for kind in ("kill", "weapon", "find", "dungeon", "level", *people):
        item(f"gui/step_{kind}", step_icon(kind, ""))
        item(f"gui/step_{kind}_done", step_icon(kind, "_done"))
    item("gui/step_lock", step_icon("lock", ""))
    item("gui/step_check", step_icon("check", ""))
    for no in range(1, 9):
        for state, suffix in enumerate(("done", "now", "lock")):
            item(f"gui/chapter_{no}_{suffix}", chapter_icon(no, state))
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
    top, body = own().pieces()
    glyph("own_top", top, chr(OWN_TOP), HEAD_Y)
    glyph("own_body", body, chr(OWN_BODY), CUT)
    item("gui/own", ladle())
    for kind in TASTES:
        for n in range(6):
            item(f"gui/taste_{kind}_{n}", taste_icon(kind, n))
    item("gui/herb", herb_icon())
    for n in "1235":
        item(f"gui/x{n}", batch("x" + n, False))
        item(f"gui/x{n}_on", batch("x" + n, True))
    drawn = {p["file"].rsplit("/", 1)[1] for p in providers if "file" in p}
    for old in out.glob("*.png"):  # 다 그린 뒤에 지운다. 먼저 지우면 도중에 멈췄을 때 창이 깨진다
        if old.name not in drawn:
            old.unlink()
    write_json(J / "font/gui.json", {"providers": providers})

    item("gui/prev", arrow(1))
    item("gui/next", arrow(-1))
    write_json(J / "items/gui/blank.json", {"model": {"type": "minecraft:empty"}})   # 배경에 그려진 단추 위의 투명한 아이템
    icons = {}
    for weapon, color, sid, grade in powers():
        icons[sid] = weapon, *skill_icon(sid, color, grade)
        item(f"skill/{sid}", icons[sid][1])
        item(f"skill/{sid}_locked", icons[sid][2])
        small = icons[sid][1].copy()                                 # 전투 화면의 칸: 왼쪽 아래 키 표시 자리를 비운다
        small.paste((0, 0, 0, 0), (0, 22, 17, 32))
        path = J / f"textures/font/skill/{sid}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        small.save(path)
        write_json(J / f"font/skill/{sid}.json", {"providers": [{"type": "bitmap", "file": f"jhrpg:font/skill/{sid}.png", "ascent": 12, "height": 16, "chars": ["\ue000"]}]})

    # 미리보기
    s, pad = 3, 8
    crop = [w.img.crop((X0 - SIDE, 0, X0 - SIDE + W, w.img.height)) for w in (shop_w, bazaar_w, skills[weapons.index("GREATSWORD")], skills[weapons.index("STAFF")])]
    sheet = Image.new("RGBA", (pad + (W + pad) * 4, max(c.height for c in crop) + pad * 2), (96, 118, 92, 255))
    for i, c in enumerate(crop):
        sheet.alpha_composite(c, (pad + i * (W + pad), pad))
    for i, ch in enumerate("12,480"):
        k = DIGITS.index(ch)
        im = digits().crop((k * DIGIT_W, 0, k * DIGIT_W + DIGIT_W, 8))
        im.paste(rgb("#ffe9a8"), mask=im.getchannel("A"))
        sheet.alpha_composite(im, (pad + SIDE + 64 + i * 7, pad + DIGIT_Y - HEAD_Y))
    big = []                                                        # 권능 그림은 32px 이라 키운 뒤에 얹는다
    for n, name in ((2, "GREATSWORD"), (3, "STAFF")):
        ox, oy = pad + n * (W + pad) + SIDE, pad - HEAD_Y
        sheet.alpha_composite(tab, (ox + 6 + (1 + weapons.index(name)) * 18, oy + 34))
        for i, v in enumerate(v for v in icons.values() if v[0] == name):
            for y, im in ((72, v[1]), (108, v[1] if i < 3 else v[2])):
                if y == 108 or i < 3:
                    big.append((im, ox + 8 + (ALTAR_COLS[i] if y == 72 else 1 + i) * 18, oy + y))
    (ROOT / "build").mkdir(exist_ok=True)
    sheet = sheet.resize((sheet.width * s, sheet.height * s), Image.NEAREST)
    for im, x, y in big:
        sheet.alpha_composite(im.resize((16 * s, 16 * s), Image.NEAREST), (x * s, y * s))
    sheet.save(ROOT / "build/gui_preview.png")
    k = 4
    view = atlas_w.img.crop((X0 - SIDE, 0, X0 - SIDE + W, atlas_w.img.height))
    view = view.resize((view.width * k, view.height * k), Image.NEAREST)
    view.alpha_composite(picture.resize((MAP_W * k, MAP_H * k), Image.NEAREST), ((SIDE + 7) * k, (MAP_Y - HEAD_Y) * k))
    for kind, x, y in (("you", 60, 50), ("goal", 90, 27), ("party", 70, 44)):
        view.alpha_composite(pin(kind).resize((11 * k, 11 * k), Image.NEAREST), ((SIDE + 7 + x - 5) * k, (MAP_Y - HEAD_Y + y - 5) * k))
    view.save(ROOT / "build/map_preview.png")
    # 모험 일지: 네 번째 단계를 하는 중인 1장
    view = book_w.img.crop((X0 - SIDE, 0, X0 - SIDE + W, book_w.img.height)).resize((W * k, book_w.img.height * k), Image.NEAREST)

    def put(im, x, y, size=None):
        im = im.resize(((size or im.width) * k, (size or im.height) * k), Image.NEAREST)
        view.alpha_composite(im, ((SIDE + x) * k, (y - HEAD_Y) * k))
    kinds, now = ("weapon", "kill", "find", "kill", "level", "find", "dungeon"), 3
    for i, kind in enumerate(kinds):
        x, y = 8 + (1 + 2 * i if i < 4 else 7 - 2 * (i - 4)) * 18, 36 if i < 4 else 72
        put(book_node(0 if i < now else 1 if i == now else 2), x - 2, y - 2)
        put(step_icon(kind, "_done" if i < now else "") if i <= now else step_icon("lock", ""), x, y, 16)
        if i == 4:
            put(book_link(0, True), x + 4, 56)
        elif i:
            put(book_arrow(0) if i == now else book_link(i < now, False), x - 17 if i < 4 else x + 19, y + (1 if i == now else 4))
    for no in range(1, 9):
        put(chapter_icon(no, 1 if no == 1 else 2), 8 + no * 18, 18)
    put(big_button("길 안내", 72, ((150, 98, 30, 255), GOLD, rgb("#fff2d0"))), 7, 90)
    put(big_button("이야기 읽기", 90, ((38, 52, 70, 255), rgb("#7fc8f0"), rgb("#dff4ff"))), 79, 90)
    view.save(ROOT / "build/book_preview.png")
    print(f"생성 완료: 창 {1 + len(weapons)}종, 권능 아이콘 {len(icons)}개 -> packs/rpg\n미리보기: build/gui_preview.png")


if __name__ == "__main__":
    main()
