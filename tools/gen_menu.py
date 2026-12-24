"""/메뉴 화면의 그림을 packs/rpg 에 생성한다.

사용법:  py tools/gen_menu.py      미리보기: build/menu_preview.png

6줄 상자 창의 제목 자리에 폰트 jhrpg:menu 의 그림 글자를 넣어 창 전체(위 메뉴 + 아래 인벤토리)를 덮는다.
칸에는 보이지 않는 아이템(jhrpg:blank)이 놓이고, 타일 그림이 놓인 칸을 누르면 그 기능이 열린다.
타일 배치(TILES)와 크기는 plugin 의 Menu.java 와 반드시 같아야 한다.
판·금선·상징은 다른 창과 같은 것(emblems.py)을 쓴다. 그림은 모두 화면 크기의 두 배로 그린다.
"""
import json
from PIL import Image, ImageDraw

from emblems import AMETHYST, CX, CY, EH, EW, INK, IRON, RUBY, SAPPHIRE, SYMBOLS, THEMES, WOOD, at, mix, shape
from gen_board import HEX, J, ROOT

W, H = 240, 250                 # 화면 크기. 창(176x222)보다 좌우 32, 위로 24 크다
OX, OY = 32, 24

HEX |= {
    "뉴": "0000000010001000100010000FFC000000007FFF041004100410041004100410",
    "메": "0000000000123F9220922092209220F220922092209220921F92001200120012",
    "광": "000000003F840084008400870084048404047FF400000FF81004100410040FF8",
    "마": "0000000000043F84208420842084208720842084208420841F84000400040004",
    "보": "0000000000001004100410041FFC100410040FFC0080008000807FFF00000000",
    "산": "000000000404040404040A070A04110420840004000410041000100010000FFC",
    "을": "000000000FF81004100410040FF800007FFF000000001FFC00041FF810000FFC",
    "정": "000000003F84040404040A3C0A0411042084000400000FF81004100410040FF8",
}


# ───────────────────────── 새 상징 ─────────────────────────

def castle(img):
    for s in (1, -1):
        shape(img, at([(8, -4), (15, -4), (15, 13), (8, 13)], s), *IRON)
        shape(img, at([(7, -5), (11, -12), (16, -5)], s), *RUBY)
    shape(img, at([(-7, -8), (7, -8), (7, 13), (-7, 13)]), *IRON)
    shape(img, at([(-9, -9), (0, -19), (9, -9)]), *RUBY)
    d = ImageDraw.Draw(img)
    d.rectangle([CX - 3, CY + 4, CX + 3, CY + 13], fill=INK)
    d.rectangle([CX - 1, CY - 4, CX + 1, CY - 1], fill=(255, 206, 110, 255))
    for x in (-12, 11):
        d.rectangle([CX + x, CY + 1, CX + x + 1, CY + 4], fill=INK)


def mine(img):
    for x, y, h, c in ((-9, 13, 12, SAPPHIRE), (9, 13, 10, AMETHYST), (0, 14, 16, SAPPHIRE)):
        shape(img, at([(x - 4, y), (x - 5, y - h + 5), (x, y - h), (x + 5, y - h + 5), (x + 4, y)]), *c)
    shape(img, at([(-12, 6), (-10, 8), (9, -11), (7, -13)]), *WOOD)
    shape(img, at([(-6, -15), (3, -17), (11, -13), (15, -5), (14, 3), (10, -4), (4, -9), (-5, -12)]), *IRON)


# 이 화면에서만 쓰는 상징. 나머지는 emblems.py 의 SYMBOLS 를 그대로 쓴다
EXTRA = {"castle": (castle,), "mine": (mine,)}


# ───────────────────────── 타일 ─────────────────────────
# 규격 (그림 px, 화면 크기의 두 배): 칸 36, 타일은 칸보다 사방 2 작아서 타일 사이는 늘 4.
# 큰 타일은 3x2칸, 작은 타일은 3x1칸 두 가지뿐이고 상징·글씨 자리가 종류마다 같다.
CELL, GAP = 36, 2
NAME_H = 22                     # 큰 타일 아래 이름 줄
LIGHT, MID, DARK = (c[:3] for c in THEMES["quest"][0])
PANEL, HEADER = THEMES["quest"][1:3]
IVORY = (255, 246, 222)


def label(img, text, cx, y, k=1):
    """16px 글자의 k 배. 위는 상아색, 아래로 갈수록 금색"""
    x, on = 0, set()
    for c in text:
        if c != " ":
            for row in range(16):
                bits = int(HEX[c][row * 4:row * 4 + 4], 16)
                on |= {(x + i, row) for i in range(16) if bits >> (15 - i) & 1}
        x += 8 if c == " " else 17
    x0 = cx - (min(a for a, _ in on) + max(a for a, _ in on) + 1) * k // 2      # 획이 있는 곳의 가운데
    px = {(a * k + i, b * k + j) for a, b in on for i in range(k) for j in range(k)}
    for a, b in {(a + i, b + j) for a, b in px for i in (-1, 0, 1) for j in (-1, 0, 1)}:
        img.putpixel((x0 + a, y + b), INK)
    for a, b in px:
        img.putpixel((x0 + a, y + b), mix(IVORY, mix(LIGHT, MID, 0.3)[:3], b / (16 * k)) + (255,))


def icon(symbol, size=None):
    """상징을 여백 없이 잘라 온다. size 를 주면 그 네모 안에 맞춰 줄인다"""
    ink = Image.new("RGBA", (EW, EH), (0, 0, 0, 0))
    (EXTRA.get(symbol) or SYMBOLS[symbol])[0](ink)
    ink = ink.crop(ink.getbbox())
    if size:
        k = size / max(ink.size)
        ink = ink.resize((round(ink.width * k), round(ink.height * k)), Image.Resampling.LANCZOS)
    return ink


def glow(img, cx, cy, r, color, k):
    for y in range(max(0, cy - r), min(img.height, cy + r)):
        for x in range(max(0, cx - r), min(img.width, cx + r)):
            q = 1 - ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5 / r
            if q > 0:
                img.putpixel((x, y), mix(img.getpixel((x, y))[:3], color, q * k) + (255,))


def tile(w, h, symbol, theme, text):
    """모든 타일이 같은 판과 금선을 쓰고, 상징 뒤의 빛만 영역 색이다"""
    w, h = w * CELL - GAP * 2, h * CELL - GAP * 2
    img = Image.new("RGBA", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        d.line([0, y, w, y], fill=mix(mix(PANEL, MID, 0.10), PANEL, y / h) + (255,))
    color = THEMES[theme][0][1][:3]
    line = mix(DARK, PANEL, 0.25) + (255,)
    if h > CELL:                            # 큰 타일: 위에 상징, 아래에 이름
        cx, cy = w // 2, (h - NAME_H) // 2 + 1
        glow(img, cx, cy, 40, color, 0.42)
        d.rectangle([0, h - NAME_H, w, h], fill=HEADER + (255,))
        d.line([0, h - NAME_H, w, h - NAME_H], fill=line)
        label(img, text, cx, h - NAME_H + 3)
        ink = icon(symbol)
    else:                                   # 작은 타일: 왼쪽 네모에 상징, 오른쪽에 이름
        cx, cy = h // 2, h // 2
        d.rectangle([0, 0, h - 1, h], fill=HEADER + (255,))
        box = img.crop((0, 0, h, h))
        glow(box, cx, cy, 20, color, 0.42)
        img.paste(box, (0, 0))
        d.line([h, 0, h, h], fill=line)
        label(img, text, h + (w - h) // 2, h // 2 - 8)
        ink = icon(symbol, 24) if symbol else None
    if ink:
        img.alpha_composite(ink, (cx - ink.width // 2, cy - ink.height // 2))
    d.rectangle([0, 0, w - 1, h - 1], outline=INK)
    d.rectangle([1, 1, w - 2, h - 2], outline=line)
    d.line([1, 1, w - 2, 1], fill=mix(DARK, MID, 0.45) + (255,))
    return img


# 이름, 첫 칸(열, 줄), 크기(칸), 상징, 빛의 영역 색, 글씨 : Menu.java 의 Tile 과 같은 배치
# 내 정보의 상징 자리에는 플레이어 머리 아이템이 놓인다
TILES = [
    ("TOWN", 0, 0, 3, 2, "castle", "quest", "마을"),
    ("DUNGEON", 3, 0, 3, 2, "gate", "forge", "던전"),
    ("MINE", 6, 0, 3, 2, "mine", "job", "광산"),
    ("QUEST", 0, 2, 3, 2, "scroll", "quest", "의뢰"),
    ("ENHANCE", 3, 2, 3, 2, "anvil", "forge", "강화"),
    ("SHOP", 6, 2, 3, 2, "coins", "shop", "상점"),
    ("SKILL", 0, 4, 3, 1, "sword_shield", "skill", "권능"),
    ("ACCESSORY", 3, 4, 3, 1, "gem", "jewel", "장신구"),
    ("CODEX", 6, 4, 3, 1, "skull", "codex", "도감"),
    ("JOB", 0, 5, 3, 1, "tools", "job", "직업"),
    ("PARTY", 3, 5, 3, 1, "shield", "party", "파티"),
    ("PROFILE", 6, 5, 3, 1, None, "quest", "내 정보"),
]


# ───────────────────────── 틀 ─────────────────────────

def frame():
    """의뢰 창과 같은 갈색 판·금선 틀. 타일 판에서 사방 같은 여백(PAD)을 둔다"""
    PAD, EDGE, TITLE = 12, 6, 44
    img = Image.new("RGBA", (W * 2, H * 2), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    gx, gy = (OX + 7) * 2, (OY + 17) * 2
    gw, gh = 9 * CELL, 6 * CELL
    ix0, ix1 = gx - PAD, gx + gw + PAD - 1                  # 금선 안쪽
    top = gy - PAD - TITLE
    bottom = (OY + 214) * 2 + PAD - 1
    gold, soft = mix(DARK, MID, 0.45) + (255,), mix(DARK, PANEL, 0.25) + (255,)
    for i, c in enumerate((INK, mix(PANEL, MID, 0.22) + (255,), mix(PANEL, MID, 0.12) + (255,), INK, gold, gold)):
        q = EDGE - i
        d.rectangle([ix0 - q, top - q, ix1 + q, bottom + q], fill=PANEL + (255,), outline=c)
    # 제목 줄
    d.rectangle([ix0, top, ix1, gy - PAD - 1], fill=HEADER + (255,))
    d.rectangle([ix0, gy - PAD - 2, ix1, gy - PAD - 1], fill=gold)
    cx, cy = gx + gw // 2, top + (TITLE - 2) // 2
    label(img, "메뉴", cx, cy - 16, 2)
    for s in (1, -1):
        e = cx + s * 52
        for i in range(6, 90):
            d.line([e + s * i, cy, e + s * i, cy + 1], fill=mix(MID, HEADER, i / 90) + (255,))
        shape(img, [(e - 5, cy), (e, cy - 5), (e + 5, cy), (e, cy + 5)], *THEMES["quest"][0])
    # 메뉴와 인벤토리 사이
    y = (gy + gh + (OY + 138) * 2) // 2
    for i in range(gw // 2):
        for s in (1, -1):
            img.putpixel((cx + s * i, y), mix(mix(DARK, MID, 0.3), PANEL, i / (gw / 2)) + (255,))
    shape(img, [(cx - 4, y), (cx, y - 4), (cx + 4, y), (cx, y + 4)], *THEMES["quest"][0])
    # 인벤토리 칸
    for row, y in enumerate((138, 156, 174, 196)):
        for c in range(9):
            a, b = gx + c * CELL + 1, (OY + y) * 2 + 1
            d.rectangle([a, b, a + 33, b + 33], fill=(17, 13, 12, 255), outline=soft if row == 3 else mix(DARK, PANEL, 0.6) + (255,))
    for _, c, r, w, h, symbol, theme, text in TILES:
        img.paste(tile(w, h, symbol, theme, text), (gx + c * CELL + GAP, gy + r * CELL + GAP))
    return img


def main():
    img = frame()
    (ROOT / "build").mkdir(exist_ok=True)
    img.save(ROOT / "build/menu_preview.png")
    out = J / "textures/font/menu"
    out.mkdir(parents=True, exist_ok=True)
    providers = [{"type": "space", "advances": {"\uf801": -1, "\uf802": -W, "\uf803": -8 - OX}}]
    # 글리프는 256px 을 넘을 수 없어 네 조각으로 나눈다. 제목 글자의 화면 y 는 6, 기준선은 13
    for i in range(4):
        x, y = i % 2 * W, i // 2 * H
        part = img.crop((x, y, x + W, y + H))
        if not any(part.getpixel((W - 1, q))[3] for q in range(H)):
            part.putpixel((W - 1, 0), (0, 0, 0, 1))        # 글리프 폭이 줄지 않게 오른쪽 끝에 안 보이는 점
        part.save(out / f"menu_{i}.png")
        providers.append({"type": "bitmap", "file": f"jhrpg:font/menu/menu_{i}.png", "height": H // 2,
                          "ascent": 13 + OY - i // 2 * (H // 2), "chars": [chr(0xE000 + i)]})
    (J / "font/menu.json").write_text(json.dumps({"providers": providers}, indent=1), encoding="utf-8")
    (J / "items").mkdir(exist_ok=True)
    (J / "items/blank.json").write_text(json.dumps({"model": {"type": "minecraft:empty"}}), encoding="utf-8")
    print("생성 완료: 메뉴 화면 -> packs/rpg, 미리보기: build/menu_preview.png")


if __name__ == "__main__":
    main()
