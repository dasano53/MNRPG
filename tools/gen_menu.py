"""/메뉴 화면의 그림을 packs/rpg 에 생성한다.

사용법:  py tools/gen_menu.py      미리보기: build/menu_preview.png

6줄 상자 창의 제목 자리에 폰트 jhrpg:menu 의 그림 글자를 넣어 창 전체(위 메뉴 + 아래 인벤토리)를 덮는다.
칸에는 보이지 않는 아이템(jhrpg:blank)이 놓이고, 타일 그림이 놓인 칸을 누르면 그 기능이 열린다.
타일 배치(TILES)와 크기는 plugin 의 Menu.java 와 반드시 같아야 한다.
판·금선·상징은 다른 창과 같은 것(emblems.py)을 쓴다. 그림은 모두 화면 크기의 두 배로 그린다.
"""
import json
from PIL import Image, ImageDraw

from art import art, bright, outline
from emblems import INK, SYMBOLS, THEMES, mix, shape, wings
from gen_board import HEX, J, ROOT

W, H = 240, 250                 # 화면 크기. 창(176x222)보다 좌우 32, 위로 24 크다
OX, OY = 32, 24

HEX |= {
    "뉴": "0000000010001000100010000FFC000000007FFF041004100410041004100410",
    "메": "0000000000123F9220922092209220F220922092209220921F92001200120012",
    "마": "0000000000043F84208420842084208720842084208420841F84000400040004",
    "보": "0000000000001004100410041FFC100410040FFC0080008000807FFF00000000",
    "을": "000000000FF81004100410040FF800007FFF000000001FFC00041FF810000FFC",
    "제": "0000000000123F920412041204120A720A120A12111211122092001200120012",
    "작": "000000003F84040404040A070A0411042084000400001FFC0004000400040004",
    "정": "000000003F84040404040A3C0A0411042084000400000FF81004100410040FF8",
}


def castle():
    img = art("w_town_hall", hue=(206, 66, 48))
    w, h = img.size
    img.paste((0, 0, 0, 0), (w * 77 // 100, h * 68 // 100, w, h))                 # 옆에 딸린 우물은 뺀다
    img = img.crop(img.getbbox())
    img.thumbnail((44, 42), Image.Resampling.LANCZOS)
    return outline(bright(img, 1.15))


# 이 화면에서만 쓰는 그림. 나머지는 emblems.py 의 SYMBOLS 를 그대로 쓴다
EXTRA = {"castle": castle, "mine": lambda: outline(bright(art("w_coal_mine", 40, hue=(206, 66, 48)), 1.3))}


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


def icon(symbol):
    ink = EXTRA[symbol]() if symbol in EXTRA else SYMBOLS[symbol][0]()
    return ink.crop(ink.getbbox())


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
        ink = icon(symbol) if symbol else None
        if ink and max(ink.size) > 30:
            ink.thumbnail((30, 30), Image.Resampling.LANCZOS)
    if ink:
        img.alpha_composite(ink, (cx - ink.width // 2, cy - ink.height // 2))
    d.rectangle([0, 0, w - 1, h - 1], outline=INK)
    d.rectangle([1, 1, w - 2, h - 2], outline=line)
    d.line([1, 1, w - 2, 1], fill=mix(DARK, MID, 0.45) + (255,))
    # 꺾인 금 모서리와, 큰 타일은 이름 줄 위의 작은 보석
    for sx in (1, -1):
        for sy in (1, -1):
            x, y = 2 if sx > 0 else w - 3, 2 if sy > 0 else h - 3
            d.line([x, y, x + sx * 7, y], fill=MID + (255,))
            d.line([x, y, x, y + sy * 7], fill=MID + (255,))
            d.rectangle([min(x, x + sx), min(y, y + sy), max(x, x + sx), max(y, y + sy)], fill=LIGHT + (255,))
            d.point([(x + sx * 9, y), (x, y + sy * 9)], fill=MID + (255,))
    if h > CELL:
        q = h - NAME_H
        for s in (1, -1):
            for i in range(4, 34):
                img.putpixel((cx + s * i, q), mix(MID, DARK, i / 34) + (255,))
        shape(img, [(cx - 4, q), (cx, q - 4), (cx + 4, q), (cx, q + 4)], *THEMES[theme][0])
    return img


# 이름, 첫 칸(열, 줄), 크기(칸), 상징, 빛의 영역 색, 글씨 : Menu.java 의 Tile 과 같은 배치
# 내 정보의 상징 자리에는 플레이어 머리 아이템이 놓인다
TILES = [
    ("TOWN", 0, 0, 3, 1, "castle", "quest", "마을"),
    ("LAND", 0, 1, 3, 1, "farm", "land", "내 땅"),
    ("DUNGEON", 3, 0, 3, 2, "gate", "forge", "던전"),
    ("MAP", 6, 0, 3, 1, "chart", "party", "지도"),
    ("MINE", 6, 1, 3, 1, "mine", "dungeon", "광산"),
    ("QUEST", 0, 2, 3, 1, "scroll", "quest", "의뢰"),
    ("RANKING", 0, 3, 3, 1, "podium", "win", "순위"),
    ("ENHANCE", 3, 2, 3, 1, "anvil", "forge", "강화"),
    ("CRAFT", 3, 3, 3, 1, "greatsword", "forge", "제작"),
    ("SHOP", 6, 2, 3, 1, "coins", "shop", "상점"),
    ("BAZAAR", 6, 3, 3, 1, "stall", "party", "장터"),
    ("SKILL", 0, 4, 3, 1, "sword_shield", "skill", "권능"),
    ("ACCESSORY", 3, 4, 3, 1, "gem", "jewel", "장신구"),
    ("CODEX", 6, 4, 3, 1, "skull", "codex", "도감"),
    ("JOB", 0, 5, 3, 1, "tools", "job", "직업"),
    ("PARTY", 3, 5, 3, 1, "shield", "party", "파티"),
    ("PROFILE", 6, 5, 3, 1, None, "quest", "내 정보"),
]


# ───────────────────────── 틀 ─────────────────────────

def owl(img, x, y):
    """제목 줄 위에 앉아 메뉴를 내려다보는 공책지기 부엉이. (x, y) 는 발끝 가운데"""
    d = ImageDraw.Draw(img)
    brown = ((214, 168, 116, 255), (150, 100, 62, 255), (92, 58, 38, 255))
    cream = ((255, 246, 224, 255), (238, 214, 172, 255), (190, 150, 104, 255))
    for s in (1, -1):
        shape(img, [(x + s * 5, y - 24), (x + s * 13, y - 32), (x + s * 12, y - 20)], *brown)        # 귀깃
    shape(img, [(x - 13, y - 21), (x - 8, y - 27), (x + 8, y - 27), (x + 13, y - 21), (x + 13, y - 5), (x + 7, y), (x - 7, y), (x - 13, y - 5)], *brown)
    shape(img, [(x - 7, y - 12), (x + 7, y - 12), (x + 6, y - 2), (x - 6, y - 2)], *cream)
    for j in range(3):
        for i in (-3, 0, 3):
            d.point([(x + i + j % 2, y - 10 + j * 3)], fill=brown[1])
    for s in (1, -1):
        ex = x + s * 6
        d.ellipse([ex - 6, y - 24, ex + 5, y - 13], fill=cream[0], outline=GOLD_RIM)                # 안경
        d.ellipse([ex - 3, y - 21, ex + 2, y - 16], fill=INK)
        d.rectangle([ex - 2, y - 20, ex - 1, y - 19], fill=(255, 255, 255, 255))
        d.line([x + s * 13, y - 14, x + s * 15, y - 6], fill=brown[2], width=2)
        d.rectangle([x + s * 5 - 2, y - 1, x + s * 5 + 2, y + 1], fill=(236, 170, 70, 255))          # 발
    shape(img, [(x - 2, y - 16), (x + 2, y - 16), (x, y - 11)], (255, 220, 130, 255), (236, 170, 70, 255), (170, 100, 40, 255))


GOLD_RIM = (206, 160, 80, 255)


def pennant(img, x, y, color):
    """창 옆에 늘어뜨린 깃발. (x, y) 는 막대 가운데"""
    d = ImageDraw.Draw(img)
    light, mid, dark = color
    d.rectangle([x - 17, y, x + 17, y + 3], fill=MID + (255,), outline=INK)
    for s in (1, -1):
        shape(img, [(x + s * 18, y + 1), (x + s * 21, y - 2), (x + s * 24, y + 1), (x + s * 21, y + 4)], *THEMES["quest"][0])
    shape(img, [(x - 13, y + 5), (x + 13, y + 5), (x + 13, y + 92), (x, y + 80), (x - 13, y + 92)], light, mid, dark)
    d.line([x - 10, y + 7, x - 10, y + 84], fill=MID + (255,)); d.line([x + 10, y + 7, x + 10, y + 84], fill=MID + (255,))
    shape(img, [(x - 7, y + 36), (x, y + 26), (x + 7, y + 36), (x, y + 46)], *THEMES["quest"][0])
    shape(img, [(x - 3, y + 36), (x, y + 32), (x + 3, y + 36), (x, y + 40)], (255, 255, 255, 255), light, mid)
    for q in (16, 56, 66):
        shape(img, [(x - 3, y + q), (x, y + q - 3), (x + 3, y + q), (x, y + q + 3)], *THEMES["quest"][0])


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
    # 창 옆의 깃발 (틀 뒤에서 나온 받침대에 걸린다)
    for x, s in ((ix0 - EDGE - 28, 1), (ix1 + EDGE + 28, -1)):
        d.rectangle([min(x, x + s * 28), top + 31, max(x, x + s * 28), top + 33], fill=DARK + (255,), outline=INK)
        pennant(img, x, top + 30, ((230, 130, 120, 255), (150, 44, 48, 255), (86, 24, 32, 255)))
    # 제목 줄
    d.rectangle([ix0, top, ix1, gy - PAD - 1], fill=HEADER + (255,))
    d.rectangle([ix0, gy - PAD - 2, ix1, gy - PAD - 1], fill=gold)
    cx, cy = gx + gw // 2, top + (TITLE - 2) // 2
    label(img, "메뉴", cx, cy - 19, 2)
    for s in (1, -1):
        e = cx + s * 52
        for i in range(6, 90):
            d.line([e + s * i, cy, e + s * i, cy + 1], fill=mix(MID, HEADER, i / 90) + (255,))
        shape(img, [(e - 5, cy), (e, cy - 5), (e + 5, cy), (e, cy + 5)], *THEMES["quest"][0])
    # 바깥 모서리의 쇠장식, 윗변 가운데의 문장, 아랫변 보석
    ox0, ox1, oy0, oy1 = ix0 - EDGE, ix1 + EDGE, top - EDGE, bottom + EDGE
    plate = mix(DARK, MID, 0.35) + (255,)
    for x, sx in ((ox0, 1), (ox1, -1)):
        for y, sy in ((oy0, 1), (oy1, -1)):
            for a, b in ((30, 7), (7, 30)):
                d.rectangle([min(x, x + sx * a), min(y, y + sy * b), max(x, x + sx * a), max(y, y + sy * b)], fill=plate, outline=INK)
            d.line([x + sx, y + sy, x + sx * 29, y + sy], fill=LIGHT + (255,))
            d.line([x + sx, y + sy, x + sx, y + sy * 29], fill=LIGHT + (255,))
            for a, b in ((18, 4), (25, 4), (4, 18), (4, 25)):
                d.rectangle([min(x + sx * a, x + sx * a + 1), min(y + sy * b, y + sy * b + 1), max(x + sx * a, x + sx * a + 1), max(y + sy * b, y + sy * b + 1)], fill=LIGHT + (255,))
            c = (x + sx * 8, y + sy * 8)
            shape(img, [(c[0] - 7, c[1]), (c[0], c[1] - 7), (c[0] + 7, c[1]), (c[0], c[1] + 7)], *THEMES["quest"][0])
            shape(img, [(c[0] - 3, c[1]), (c[0], c[1] - 3), (c[0] + 3, c[1]), (c[0], c[1] + 3)], (255, 220, 220, 255), (214, 70, 70, 255), (130, 30, 40, 255))
    wings(img, cx, top - EDGE + 1, *THEMES["quest"][0], 5)
    wings(img, cx, bottom + EDGE - 5, *THEMES["quest"][0], 4)
    wings(img, cx, gy - PAD - 2, *THEMES["quest"][0], 3)
    owl(img, ix1 - 44, top - EDGE + 13)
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
