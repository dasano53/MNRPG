"""/메뉴 화면의 그림을 packs/rpg 에 생성한다.

사용법:  py tools/gen_menu.py      미리보기: build/menu_preview.png

6줄 상자 창의 제목 자리에 폰트 jhrpg:menu 의 그림 글자를 넣어 창 전체(위 메뉴 + 아래 인벤토리)를 덮는다.
칸에는 보이지 않는 아이템(jhrpg:blank)이 놓이고, 타일 그림이 놓인 칸을 누르면 그 기능이 열린다.
타일 배치(TILES)와 크기는 plugin 의 Menu.java 와 반드시 같아야 한다.
판·금테·메달·문양은 다른 창과 같은 그림(emblems.py)을 쓴다. 타일은 화면 크기의 두 배로 그린다.
"""
import json
from PIL import Image, ImageDraw

from emblems import (AMETHYST, BRASS, CX, CY, EH, EW, INK, IRON, RUBY, SAPPHIRE, SYMBOLS, THEMES, WOOD,
                     at, medal, mix, pattern, shape)
from gen_board import HEX, J, ROOT, frame_lines, title_text
from gen_board import WIDTH as BOARD_W

W, H = 240, 250                 # 화면 크기. 창(176x222)보다 좌우 32, 위로 24 크다
OX, OY = 32, 24
FX0, FX1, FY0, FY1 = OX - 9, OX + 184, 2, OY + 221      # 틀의 바깥 선

HEX |= {
    "뉴": "0000000010001000100010000FFC000000007FFF041004100410041004100410",
    "메": "0000000000123F9220922092209220F220922092209220921F92001200120012",
    "광": "000000003F840084008400870084048404047FF400000FF81004100410040FF8",
    "닫": "000000003F84200420042007200420041F84000400001FFC1000100010000FFC",
    "마": "0000000000043F84208420842084208720842084208420841F84000400040004",
    "문": "000000001FFC1004100410040FFC000000007FFF008010801080100010000FFC",
    "보": "0000000000001004100410041FFC100410040FFC0080008000807FFF00000000",
    "산": "000000000404040404040A070A04110420840004000410041000100010000FFC",
    "양": "000000000E04110420872084208411070E04000400000FF81004100410040FF8",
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


def cross(img):
    for s in (1, -1):
        shape(img, at([(-8, -6), (-6, -8), (8, 6), (6, 8)], s), *BRASS)


# 이 화면에서만 쓰는 상징. 나머지는 emblems.py 의 SYMBOLS 를 그대로 쓴다
EXTRA = {"castle": (castle, (62, 50, 36)), "mine": (mine, (30, 58, 66)), "cross": (cross, (70, 40, 30))}


# ───────────────────────── 타일 ─────────────────────────

def label(img, text, cx, y, theme):
    """16px 글자. 색은 창 제목과 같은 방식 (밝은 상아색 → 영역 색)"""
    light, mid, _ = THEMES[theme][0]
    x, on = 0, set()
    for c in text:
        if c != " ":
            for row in range(16):
                bits = int(HEX[c][row * 4:row * 4 + 4], 16)
                on |= {(x + i, row) for i in range(16) if bits >> (15 - i) & 1}
        x += 8 if c == " " else 17
    x0 = cx - x // 2
    for a, b in {(a + p, b + q) for a, b in on for p in (-1, 0, 1) for q in (-1, 0, 1)}:
        img.putpixel((x0 + a, y + b), INK)
    for a, b in on:
        img.putpixel((x0 + a, y + b), mix((255, 250, 236), mix(light, mid, 0.35)[:3], b / 15) + (255,))


def edge(img, theme):
    """타일 테두리: 다른 창의 틀과 같은 어두운 이중선"""
    _, mid, dark = THEMES[theme][0]
    d = ImageDraw.Draw(img)
    w, h = img.width - 1, img.height - 1
    d.rectangle([0, 0, w, h], outline=INK)
    d.rectangle([1, 1, w - 1, h - 1], outline=mix(dark, mid, 0.3)[:3] + (255,))
    d.rectangle([2, 2, w - 2, h - 2], outline=INK)


def big(w, h, symbol, theme, text):
    """큰 타일: 영역 무늬 + 메달 + 상징, 아래에 이름판"""
    (light, mid, dark), panel, header, _ = THEMES[theme]
    draw, tint = EXTRA.get(symbol) or SYMBOLS[symbol]
    art = Image.new("RGBA", (EW, EH), panel + (255,))
    over = Image.new("RGBA", (EW, EH), (0, 0, 0, 0))
    pattern(over, theme)
    medal(over, tint, theme)
    draw(over)
    art.alpha_composite(over)
    img = Image.new("RGBA", (w, h), panel + (255,))
    cy = 32 if h < 100 else 44
    img.paste(art.crop((CX - w // 2, max(0, CY - cy), CX - w // 2 + w, EH)), (0, max(0, cy - CY)))
    d = ImageDraw.Draw(img)
    y0 = h - 22
    d.rectangle([0, y0, w, h], fill=header + (255,))
    d.line([0, y0 - 1, w, y0 - 1], fill=INK)
    d.line([0, y0, w, y0], fill=mix(dark, mid, 0.5)[:3] + (255,))
    half = len(text) * 17 // 2 + 9
    for s in (1, -1):                       # 이름 양옆의 마름모와 선
        x = w // 2 + s * half
        for i in range(4, 22):
            if 3 < x + s * i < w - 3:
                img.putpixel((x + s * i, h - 11), mix(mid, header, i / 22)[:3] + (255,))
        shape(img, [(x - 2, h - 11), (x, h - 13), (x + 2, h - 11), (x, h - 9)], light, mid, dark)
    label(img, text, w // 2, h - 20, theme)
    edge(img, theme)
    return img


def flat(w, h, symbol, theme, text):
    """납작한 타일: 왼쪽에 상징, 오른쪽에 이름"""
    (_, mid, _), panel, header, _ = THEMES[theme]
    img = Image.new("RGBA", (w, h))
    for x in range(w):                      # 상징 쪽이 은은하게 밝다
        ImageDraw.Draw(img).line([x, 0, x, h], fill=mix(mix(header, mid, 0.16), panel, min(1, x // 4 * 4 / (w * 0.8))) + (255,))
    draw = (EXTRA.get(symbol) or SYMBOLS[symbol])[0]
    ink = Image.new("RGBA", (EW, EH), (0, 0, 0, 0))
    draw(ink)
    ink = ink.crop(ink.getbbox())
    if ink.height > h - 8:                  # 위아래 테두리에 닿지 않게 줄인다
        ink = ink.resize((round(ink.width * (h - 8) / ink.height), h - 8), Image.Resampling.NEAREST)
    ix = w // 2 if not text else 24 if w > 80 else 19
    img.alpha_composite(ink, (ix - ink.width // 2, (h - ink.height) // 2))
    if text:
        label(img, text, (ix + 14 + w - 4) // 2, h // 2 - 8, theme)
    edge(img, theme)
    return img


def profile(w, h, theme):
    """왼쪽 첫 칸에는 플레이어 머리 아이템이 놓인다"""
    img = Image.new("RGBA", (w, h), THEMES[theme][2] + (255,))
    edge(img, theme)
    mid = THEMES[theme][0][1]
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, 35, h - 1], fill=INK)
    d.rectangle([1, 1, 34, h - 2], fill=THEMES[theme][1] + (255,), outline=mid)
    label(img, "내 정보", 71, h // 2 - 8, theme)
    return img


# 이름, 첫 칸(열, 줄), 크기(칸), 상징, 영역, 글씨 : Menu.java 의 Tile 과 같은 배치
TILES = [
    ("TOWN", 0, 0, 3, 2, "castle", "quest", "마을"), ("DUNGEON", 3, 0, 3, 3, "gate", "dungeon", "던전"),
    ("MINE", 6, 0, 3, 2, "mine", "job", "광산"), ("SHOP", 0, 2, 3, 2, "coins", "shop", "상점"),
    ("PROFILE", 3, 3, 3, 1, None, "dungeon", None), ("ENHANCE", 6, 2, 3, 2, "anvil", "forge", "강화"),
    ("QUEST", 0, 4, 3, 1, "scroll", "quest", "의뢰"), ("SKILL", 3, 4, 3, 1, "sword_shield", "skill", "권능"),
    ("ACCESSORY", 6, 4, 3, 1, "gem", "jewel", "장신구"), ("CODEX", 0, 5, 2, 1, "skull", "codex", "도감"),
    ("JOB", 2, 5, 2, 1, "tools", "job", "직업"), ("PARTY", 4, 5, 2, 1, "shield", "party", "파티"),
    ("ART", 6, 5, 2, 1, "laurel", "quest", "문양"), ("CLOSE", 8, 5, 1, 1, "cross", "forge", None),
]


# ───────────────────────── 틀 ─────────────────────────

def frame():
    """의뢰 창과 같은 갈색 판·금선 틀"""
    theme = "quest"
    (light, mid, dark), panel, header, _ = THEMES[theme]
    lines = frame_lines(theme)
    big_w = (BOARD_W - W) // 2                              # 제목 글자 함수가 440 폭 그림의 가운데에 쓴다
    img = Image.new("RGBA", (BOARD_W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    x0, x1 = FX0 + big_w, FX1 + big_w
    d.rectangle([x0, FY0, x1, FY1], fill=panel + (255,))
    for i, c in enumerate(lines):
        d.rectangle([x0 + i, FY0 + i, x1 - i, FY1 - i], outline=c)
    y1 = OY + 9                                             # 제목 줄
    d.rectangle([x0 + 6, FY0 + 6, x1 - 6, y1], fill=header + (255,))
    for y, c in ((y1 + 1, INK), (y1 + 2, lines[4]), (y1 + 3, INK)):
        d.line([x0 + 5, y, x1 - 5, y], fill=c)
    cx, cy = BOARD_W // 2, (FY0 + 6 + y1) // 2
    for s in (1, -1):
        e = cx + s * 25
        for i in range(52):
            img.putpixel((e + s * (i + 4), cy), mix(mid, header, i / 52)[:3] + (255,))
        shape(img, [(e - 3, cy), (e, cy - 3), (e + 3, cy), (e, cy + 3)], light, mid, dark)
    title_text(img, "메뉴", cy, mix(light, mid, 0.35)[:3])
    y = OY + 131                                            # 메뉴와 인벤토리 사이 장식
    for s in (1, -1):
        for i in range(84):
            img.putpixel((cx + s * i, y), mix(mid, panel, i / 84)[:3] + (255,))
    shape(img, [(cx - 5, y), (cx, y - 4), (cx + 5, y), (cx, y + 4)], light, mid, dark)
    for row, y in enumerate((138, 156, 174, 196)):          # 인벤토리 칸
        for c in range(9):
            a, b = big_w + OX + 7 + c * 18, OY + y
            d.rectangle([a, b, a + 17, b + 17], fill=(18, 14, 13, 255), outline=mix(dark, panel, 0.35 if row == 3 else 0.6)[:3] + (255,))
    y = FY1 - 3
    shape(img, [(cx - 3, y), (cx, y - 2), (cx + 3, y), (cx, y + 2)], light, mid, dark)
    img = img.crop((big_w, 0, big_w + W, H)).resize((W * 2, H * 2), Image.Resampling.NEAREST)
    gx, gy = (OX + 7) * 2, (OY + 17) * 2
    d = ImageDraw.Draw(img)
    d.rectangle([gx - 3, gy - 3, gx + 326, gy + 218], fill=INK)
    d.rectangle([gx - 2, gy - 2, gx + 325, gy + 217], outline=dark)
    for name, c, r, w, h, symbol, theme, text in TILES:
        if name == "PROFILE":
            t = profile(w * 36, h * 36, theme)
        else:
            t = (big if h > 1 else flat)(w * 36, h * 36, symbol, theme, text)
        img.paste(t, (gx + c * 36, gy + r * 36))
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
