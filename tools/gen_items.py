"""정현공책RPG 평면 아이템(승급 정수, 강화 보호권, 권능 카드)의 16x16 픽셀아트 + 모델 + 정의를 packs/rpg 에 생성한다.
무기는 gen_weapons3d.py 가 만든다.

사용법 (MNSEVER 폴더에서):  py tools/gen_items.py
결과 미리보기: build/item_preview.png (8배 확대)
"""
import json
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "packs/rpg/assets/jhrpg"
N = 16

PALETTE = {
    "W": (236, 242, 246), "S": (182, 194, 204), "D": (104, 118, 130),   # 강철 밝음/중간/어두움
    "Y": (242, 201, 76), "O": (176, 128, 40),                           # 금
    "B": (139, 92, 52), "b": (92, 58, 31),                              # 나무
    "R": (150, 46, 46), "r": (92, 28, 28),                              # 가죽 감개
    "G": (110, 226, 240), "g": (40, 128, 160),                          # 보석
    "P": (160, 96, 214), "p": (96, 50, 140),                            # 비전
    "L": (226, 226, 214),                                               # 활시위
    "K": (34, 36, 44),                                                  # 외곽선
}

# 승급·제작 재료 색. id 는 gear.yml 의 materials
CORES = {
    "ash": {"W": (206, 200, 214), "G": (255, 150, 70), "g": (170, 64, 34), "K": (24, 20, 30)},
    "frost": {"W": (240, 253, 255), "G": (130, 246, 255), "g": (44, 140, 210), "K": (22, 30, 58)},
    "frost_crown": {"W": (250, 253, 255), "Y": (202, 220, 244), "O": (120, 146, 200), "G": (104, 212, 250), "g": (30, 104, 206), "K": (22, 30, 58)},
    "dragon_heart": {"W": (255, 244, 196), "Y": (92, 64, 72), "O": (48, 32, 42), "G": (255, 120, 52), "g": (206, 26, 40), "K": (18, 8, 14)},
    "ember_heart": {"W": (255, 238, 132), "Y": (92, 62, 74), "O": (54, 34, 46), "G": (254, 98, 34), "g": (176, 18, 46), "K": (20, 10, 16)},
    "stone_heart": {"W": (226, 255, 190), "Y": (140, 146, 136), "O": (82, 90, 84), "G": (120, 214, 90), "g": (36, 128, 72), "K": (22, 30, 26)},
    "refine_stone": {"W": (244, 255, 250), "G": (143, 240, 208), "g": (48, 150, 140), "K": (16, 34, 40)},
    "engrave_stone": {"W": (255, 250, 214), "Y": (96, 84, 104), "O": (58, 48, 70), "G": (255, 215, 106), "g": (206, 128, 34), "K": (20, 16, 28)},
    "herb_ember": {"W": (255, 196, 150), "G": (255, 110, 78), "g": (190, 44, 44), "Y": (110, 176, 84), "O": (58, 112, 58), "K": (40, 16, 20)},
    "herb_sun": {"W": (255, 246, 178), "G": (255, 212, 66), "g": (218, 146, 30), "Y": (120, 184, 84), "O": (62, 116, 56), "K": (44, 28, 14)},
    "herb_dew": {"W": (255, 214, 90), "G": (240, 246, 255), "g": (170, 196, 226), "Y": (110, 180, 110), "O": (54, 112, 74), "K": (26, 34, 48)},
    "herb_star": {"W": (255, 236, 160), "G": (202, 150, 255), "g": (124, 82, 206), "Y": (104, 170, 110), "O": (50, 104, 74), "K": (30, 20, 48)},
    "lord": {"W": (255, 206, 104), "G": (255, 232, 140), "g": (255, 120, 30), "K": (20, 10, 16)},
}


class Canvas:
    def __init__(self):
        self.px = [[None] * N for _ in range(N)]

    def put(self, x, y, c):
        if 0 <= x < N and 0 <= y < N:
            self.px[y][x] = c

    def outline(self):
        filled = {(x, y) for y in range(N) for x in range(N) if self.px[y][x]}
        for x, y in list(filled):
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if (x + dx, y + dy) not in filled:
                    self.put(x + dx, y + dy, "K")
        return self

    def image(self, recolor={}):
        colors = PALETTE | recolor
        img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        for y in range(N):
            for x in range(N):
                c = self.px[y][x]
                if c:
                    img.putpixel((x, y), colors[c] + (255,))
        return img


def scroll():
    """강화 보호권: 말린 양피지 + 파란 봉인"""
    c = Canvas()
    for y in range(4, 12):
        for x in range(4, 12):
            c.put(x, y, "L" if (x + y) % 5 else "S")
    for y in range(3, 13):
        c.put(3, y, "B"); c.put(12, y, "B")      # 양쪽 말린 막대
    c.put(3, 2, "O"); c.put(12, 2, "O"); c.put(3, 13, "O"); c.put(12, 13, "O")
    for x in range(5, 11, 2):
        c.put(x, 6, "D")                          # 글씨 줄
    c.put(5, 8, "D"); c.put(7, 8, "D")
    c.put(8, 10, "G"); c.put(9, 10, "g"); c.put(8, 11, "g"); c.put(9, 11, "G")  # 봉인
    return c.outline()


CARD_COLORS = {"common": ("S", "D"), "rare": ("G", "g"), "epic": ("P", "p"), "legendary": ("Y", "O")}


def skill_card(grade):
    """권능 카드: 등급 색 테두리 + 가운데 문양"""
    light, dark = CARD_COLORS[grade]
    c = Canvas()
    for y in range(2, 14):
        for x in range(4, 12):
            edge = x in (4, 11) or y in (2, 13)
            c.put(x, y, dark if edge else "L")
    for x, y in [(7, 5), (8, 5), (6, 6), (9, 6), (6, 7), (9, 7), (7, 8), (8, 8), (7, 9), (8, 9), (7, 10), (8, 10)]:
        c.put(x, y, light)                       # 가운데 문양 (불꽃 모양)
    c.put(7, 6, dark); c.put(8, 7, dark)
    return c.outline()


def core():
    """승급 정수: 받침 위에서 빛나는 결정"""
    c = Canvas()
    for y, half in zip(range(2, 13), (0, 1, 2, 2, 3, 3, 3, 2, 2, 1, 0)):
        for x in range(8 - half, 8 + half + 1):
            c.put(x, y, "W" if x < 8 - half / 3 else "G" if x < 8 + half / 2 else "g")
    c.put(7, 4, "W"); c.put(8, 6, "W")
    for x, y in ((3, 9), (4, 11), (12, 8), (12, 11), (11, 12)):       # 둘레에 떠 있는 조각
        c.put(x, y, "g" if x > 8 else "G")
    return c.outline()


def grid(*rows):
    c = Canvas()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".": c.put(x + (N - len(row)) // 2, y + (N - len(rows)) // 2, ch)
    return c.outline()


# 보스가 주는 제작 재료. 나머지는 core() 모양
SHAPES = {
    "herb_ember": ("...GGG....", "..GWGGGg..", ".GWGGgGGg.", ".GGGKKggg.", ".gGGKKggg.", "..ggggGg..", "....Y.....", ".YY.Y.....", "..YYYOO...", "....YO....", "....O....."),
    "herb_sun": ("...G.G.G..", "..GGWGGg..", ".GWGWGWGg.", "..GWWWGg..", ".gGGWGGgg.", "...gGgg...", "....Y.....", "....Y.OO..", ".YY.YOO...", "..YYYO....", "....O....."),
    "herb_dew": ("...GG.GG..", "..GGGGGGg.", ".GG.GG.gg.", ".GGGWWGGg.", "..GGWWGg..", ".GGGggGgg.", "..gg.Ygg..", "....Y.OO..", ".YY.YOO...", "..YYYO....", "....O....."),
    "herb_star": ("....GG....", "...GGGg...", "GGGGWWGGgg", ".GGWWWWgg.", "..GGWWgg..", ".GGGGgggg.", ".Gg.YY.gg.", "....Y.OO..", ".YY.YOO...", "..YYYO....", "....O....."),
    "refine_stone": ("....WW....", "...WWGG...", "..WWGGGg..", ".WWGGGGgg.", "WWGGGGGGgg", "gGGGGGGggg", ".gGGGGggg.", "..gGGggg..", "...gggg...", "....gg...."),
    "engrave_stone": ("..YYYYYYO.", ".YYYYYYYOO", "YYYGGGYYOO", "YYGYWYGYOO", "YYYYWYYYOO", "YYGWWWGYOO", "YYYYWYYYOO", "YYYGWgYYOO", "YYYYgYYOOO", ".YYYYYOOO.", "..OOOOOO.."),
    "frost_crown": ("W.....W.....W", "Y..W..W..W..Y", "YY.Y..Y..Y.YO", "YYYYYYYYYYYOO", "YGgYYYGYYYGgO", "YggYYGWgYYggO", "YYYYYYgYYYYOO", "OOOOOOOOOOOOO", ".YYYYYYYYYYO."),
    "dragon_heart": ("..Y....Y..", ".YOY..YOY.", ".YGGYYGGO.", "YGWWGGGGgO", "YGWGGGYGgO", "YYGGYYGggO", "OYGGGGgYOO", ".OYGYggOO.", "..OGGgOO..", "...OggO...", "....OO...."),
    "ember_heart": (".YY...YYO.", "YGGY.YGgOO", "YGWGYGGGgO", "GWWGGGGYgg", "GWGGYGGgYg", "YGGYGGgggO", ".YGGGgYgO.", "..YGGggO..", "...YGgO...", "....gO...."),
    "stone_heart": ("...YYYY...", ".YYYYYYYO.", "YYGYYYYGOO", "YYYGWWgYOO", "YYGWWGGgOO", "YOGWGGGgOO", "YYYGGggOOO", "YYgYggYgOO", ".YYYOYOOO.", "...OOOO..."),
}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2), encoding="utf-8", newline="\n")


def main():
    previews = []

    # 승급·제작 재료
    for tier, colors in CORES.items():
        img = (grid(*SHAPES[tier]) if tier in SHAPES else core()).image(colors)
        (PACK / "textures/item/core").mkdir(parents=True, exist_ok=True)
        img.save(PACK / f"textures/item/core/{tier}.png")
        previews.append(img)
        write_json(PACK / f"models/item/core/{tier}.json",
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/core/{tier}"}})
        write_json(PACK / f"items/core/{tier}.json",
                   {"model": {"type": "minecraft:model", "model": f"jhrpg:item/core/{tier}"}})

    # 강화 보호권 (일반 아이템 모델)
    img = scroll().image()
    (PACK / "textures/item").mkdir(parents=True, exist_ok=True)
    img.save(PACK / "textures/item/protect_scroll.png")
    previews.append(img)
    write_json(PACK / "models/item/protect_scroll.json",
               {"parent": "minecraft:item/generated", "textures": {"layer0": "jhrpg:item/protect_scroll"}})
    write_json(PACK / "items/protect_scroll.json",
               {"model": {"type": "minecraft:model", "model": "jhrpg:item/protect_scroll"}})

    # 권능 카드 (등급 4종)
    for grade in CARD_COLORS:
        img = skill_card(grade).image()
        (PACK / "textures/item/skill_card").mkdir(parents=True, exist_ok=True)
        img.save(PACK / f"textures/item/skill_card/{grade}.png")
        previews.append(img)
        write_json(PACK / f"models/item/skill_card/{grade}.json",
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/skill_card/{grade}"}})
        write_json(PACK / f"items/skill_card/{grade}.json",
                   {"model": {"type": "minecraft:model", "model": f"jhrpg:item/skill_card/{grade}"}})

    # 미리보기: 8배 확대, 회색 바탕
    scale, gap = 8, 8
    cell = N * scale + gap
    sheet = Image.new("RGBA", (len(previews) * cell + gap, cell + gap), (70, 74, 84, 255))
    for n, img in enumerate(previews):
        sheet.alpha_composite(img.resize((N * scale, N * scale), Image.NEAREST), (gap + n * cell, gap))
    out = ROOT / "build/item_preview.png"
    out.parent.mkdir(exist_ok=True)
    sheet.save(out)
    print(f"생성 완료: {len(previews)}개 -> {PACK.relative_to(ROOT)}\n미리보기: {out.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
