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
    "inherit_stone": {"W": (252, 240, 255), "Y": (242, 201, 76), "O": (176, 128, 40), "G": (214, 140, 255), "g": (122, 60, 190), "K": (32, 18, 48)},
    "refine_stone": {"W": (244, 255, 250), "G": (143, 240, 208), "g": (48, 150, 140), "K": (16, 34, 40)},
    "engrave_stone": {"W": (255, 250, 214), "Y": (96, 84, 104), "O": (58, 48, 70), "G": (255, 215, 106), "g": (206, 128, 34), "K": (20, 16, 28)},
    "herb_ember": {"W": (255, 196, 150), "G": (255, 110, 78), "g": (190, 44, 44), "Y": (110, 176, 84), "O": (58, 112, 58), "K": (40, 16, 20)},
    "herb_sun": {"W": (255, 246, 178), "G": (255, 212, 66), "g": (218, 146, 30), "Y": (120, 184, 84), "O": (62, 116, 56), "K": (44, 28, 14)},
    "herb_dew": {"W": (255, 214, 90), "G": (240, 246, 255), "g": (170, 196, 226), "Y": (110, 180, 110), "O": (54, 112, 74), "K": (26, 34, 48)},
    "herb_star": {"W": (255, 236, 160), "G": (202, 150, 255), "g": (124, 82, 206), "Y": (104, 170, 110), "O": (50, 104, 74), "K": (30, 20, 48)},
    "lord": {"W": (255, 206, 104), "G": (255, 232, 140), "g": (255, 120, 30), "K": (20, 10, 16)},
    # 잡템 (gear.yml 의 materials 가운데 price 가 있는 것)
    "thorn_leg": {"W": (202, 212, 173), "G": (138, 160, 74), "g": (85, 99, 45), "O": (55, 64, 29), "K": (26, 29, 18)},
    "shroud": {"W": (219, 214, 203), "G": (176, 166, 140), "g": (109, 102, 86), "O": (70, 66, 56), "K": (31, 29, 26)},
    "bone_arrow": {"W": (244, 241, 230), "G": (232, 224, 200), "g": (143, 138, 124), "O": (92, 89, 80), "K": (37, 36, 34)},
    "dry_wrap": {"W": (232, 221, 202), "G": (205, 181, 138), "g": (127, 112, 85), "O": (82, 72, 55), "K": (34, 31, 26)},
    "ash_cloth": {"W": (214, 210, 217), "G": (164, 156, 172), "g": (101, 96, 106), "O": (65, 62, 68), "K": (29, 28, 30)},
    "burnt_string": {"W": (237, 201, 173), "G": (216, 137, 74), "g": (133, 84, 45), "O": (86, 54, 29), "K": (35, 26, 18)},
    "frost_nail": {"W": (209, 239, 250), "G": (154, 220, 244), "g": (95, 136, 151), "O": (61, 88, 97), "K": (28, 36, 39)},
    "rime_feather": {"W": (235, 247, 255), "G": (212, 238, 255), "g": (131, 147, 158), "O": (84, 95, 102), "K": (35, 38, 40)},
    "crypt_key": {"W": (219, 195, 173), "G": (176, 122, 74), "g": (109, 75, 45), "O": (70, 48, 29), "K": (31, 24, 18)},
    "cinder_helm": {"W": (207, 201, 203), "G": (150, 136, 140), "g": (93, 84, 86), "O": (60, 54, 56), "K": (28, 26, 26)},
    "live_coal": {"W": (255, 195, 166), "G": (255, 122, 58), "g": (158, 75, 35), "O": (102, 48, 23), "K": (40, 24, 16)},
    "moss_shard": {"W": (203, 219, 183), "G": (140, 176, 96), "g": (86, 109, 59), "O": (56, 70, 38), "K": (26, 31, 21)},
    "spore_piece": {"W": (233, 195, 233), "G": (208, 122, 208), "g": (128, 75, 128), "O": (83, 48, 83), "K": (34, 24, 34)},
    "rice_cake": {"W": (255, 248, 250), "G": (255, 240, 244), "g": (158, 148, 151), "O": (102, 96, 97), "K": (40, 38, 39)},
    "broken_club": {"W": (237, 202, 180), "G": (216, 138, 90), "g": (133, 85, 55), "O": (86, 55, 36), "K": (35, 26, 20)},
    "lantern_wick": {"W": (255, 237, 202), "G": (255, 217, 138), "g": (158, 134, 85), "O": (102, 86, 55), "K": (40, 36, 26)},
    "barnacle": {"W": (221, 228, 223), "G": (180, 196, 184), "g": (111, 121, 114), "O": (72, 78, 73), "K": (31, 33, 32)},
    "glow_tentacle": {"W": (195, 248, 242), "G": (122, 240, 228), "g": (75, 148, 141), "O": (48, 96, 91), "K": (24, 38, 37)},
    "crab_claw": {"W": (248, 192, 173), "G": (240, 116, 74), "g": (148, 71, 45), "O": (96, 46, 29), "K": (38, 23, 18)},
    "red_scale": {"W": (241, 173, 166), "G": (224, 74, 58), "g": (138, 45, 35), "O": (89, 29, 23), "K": (36, 18, 16)},
    "sting": {"W": (230, 205, 248), "G": (200, 144, 240), "g": (124, 89, 148), "O": (80, 57, 96), "K": (34, 27, 38)},
    "gold_mask": {"W": (255, 232, 173), "G": (255, 206, 74), "g": (158, 127, 45), "O": (102, 82, 29), "K": (40, 34, 18)},
    "drake_scale": {"W": (255, 202, 166), "G": (255, 138, 58), "g": (158, 85, 35), "O": (102, 55, 23), "K": (40, 26, 16)},
    "obsidian_chip": {"W": (209, 194, 237), "G": (154, 120, 216), "g": (95, 74, 133), "O": (61, 48, 86), "K": (28, 24, 35)},
    "prayer_beads": {"W": (237, 172, 180), "G": (216, 72, 90), "g": (133, 44, 55), "O": (86, 28, 36), "K": (35, 18, 20)},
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
    "inherit_stone": ("....YY....", "..YYWGYY..", ".YWWGGGgY.", ".YWGOGGgY.", "YWGOOOGGgY", "YGGGOGOggY", ".YGGOOOgY.", ".YGggOggY.", "..YYggYY..", "....YY...."),
    "engrave_stone": ("..YYYYYYO.", ".YYYYYYYOO", "YYYGGGYYOO", "YYGYWYGYOO", "YYYYWYYYOO", "YYGWWWGYOO", "YYYYWYYYOO", "YYYGWgYYOO", "YYYYgYYOOO", ".YYYYYOOO.", "..OOOOOO.."),
    "frost_crown": ("W.....W.....W", "Y..W..W..W..Y", "YY.Y..Y..Y.YO", "YYYYYYYYYYYOO", "YGgYYYGYYYGgO", "YggYYGWgYYggO", "YYYYYYgYYYYOO", "OOOOOOOOOOOOO", ".YYYYYYYYYYO."),
    "dragon_heart": ("..Y....Y..", ".YOY..YOY.", ".YGGYYGGO.", "YGWWGGGGgO", "YGWGGGYGgO", "YYGGYYGggO", "OYGGGGgYOO", ".OYGYggOO.", "..OGGgOO..", "...OggO...", "....OO...."),
    "ember_heart": (".YY...YYO.", "YGGY.YGgOO", "YGWGYGGGgO", "GWWGGGGYgg", "GWGGYGGgYg", "YGGYGGgggO", ".YGGGgYgO.", "..YGGggO..", "...YGgO...", "....gO...."),
    "stone_heart": ("...YYYY...", ".YYYYYYYO.", "YYGYYYYGOO", "YYYGWWgYOO", "YYGWWGGgOO", "YOGWGGGgOO", "YYYGGggOOO", "YYgYggYgOO", ".YYYOYOOO.", "...OOOO..."),
    "thorn_leg": ("........WG", "......WGg.", ".....WGgg.", "....WGg.g.", "...WGg....", ".g.WGg....", "..gWG.....", "..WGg.....", ".WGg.g....", ".Gg..g....", "Gg........", "g........."),
    "shroud": (".WWGGG.WG.", "WWGGGGGGGg", "WGGGgGGGgg", ".GGgGGGGg.", ".WGGGGgGgg", "WGGGGGGGg.", "GGgGGOGGgg", ".GGGGGGgg.", ".Gg.GGg.g.", "..g..g...."),
    "bone_arrow": (".......WWW", ".......GWW", "......GWgW", ".....WG...", "....WG....", "...WG.....", "g.WG......", "gWGg......", ".gGgg.....", "ggg......."),
    "dry_wrap": ("..WWWWG...", ".WGGGGGg..", "WGgOOgGGg.", "WGOKKOGGg.", "WGOKKOGGg.", "WGgOOgGGg.", ".GGGGGgg..", "..gGGGGG..", "....WGGGGG", "......gggg"),
    "ash_cloth": ("WGG....WG.", "WGGGWWGGGg", ".GGGGGGGg.", ".WGGOGGGg.", "WGGGGGOGgg", "GGGOGGGGg.", ".GGGGGGg..", ".G.GGg.g..", "....g....."),
    "burnt_string": ("..WWWG....", ".WG..gG...", ".G....gG..", ".Gg....G..", "..Gg...G..", "...GGGgG..", "WG...gGg..", ".GGGGGg...", "...gg....."),
    "frost_nail": ("........WW", "......WWG.", "....WWGGg.", "...WGGGg..", "..WGGGg...", ".WGGGg....", ".WGGg.....", "WGGg......", "WGg.......", "Gg........"),
    "rime_feather": (".......WWW", ".....WWGGW", "....WGGWGg", "...WGGWGg.", "..WGGWGgg.", "..GGWGGg..", ".WGWGGg...", ".GWGgg....", ".WGg......", "Wg........", "g........."),
    "crypt_key": (".WWG......", "WG.Gg.....", "G...G.....", "Gg.GG.....", ".GGGWG....", "....gWG...", ".....gWG..", "......gWGg", ".......GWG", "......Gg.g"),
    "cinder_helm": ("...WWGG...", "..WGGGGg..", ".WGGGGGGg.", ".WGGGGGGgg", ".GGKKGKKgg", ".GGGGGGG..", ".WGGgGG...", ".GGg.Gg...", ".Gg......."),
    "live_coal": ("...OOO....", ".OOGWOOO..", ".OGWWGOOO.", "OOGWGOOGOO", "OOOGOOGWGO", "OGOOOGWGOO", ".OGOOOGOO.", "..OOGOOO..", "....OO...."),
    "moss_shard": ("...WWWG...", ".WWGWGGW..", "WGWGGWGGg.", "GGggGGggGg", ".OOOOgOOgg", ".OgOOOOOO.", "..OOOgOO..", "...OOOO..."),
    "spore_piece": ("...GGGG...", ".GGWWGGGg.", "GGWWGGWGgg", "GGGGGGGGgg", "gGWGGGWGgg", ".gggggggg.", "....WWO...", "....WWO...", "...WWWO..."),
    "rice_cake": ("..WWWWWW..", ".WWWWWWGG.", "WWWWWWWGGG", "WWWWWWGGGg", "GWWWWGGGgg", "gGGGGGGgg.", ".ggggggg..", ".OgOgOgO.."),
    "broken_club": ("......WGG.", ".....WGGGg", "....WGWGgg", "....GGGGgg", "...WGWGgg.", "...GGGgg..", "..OGgg....", ".OO.......", "OO........"),
    "lantern_wick": ("....WW....", "...WWWW...", "...WGGW...", "....GG....", "....OO....", "...OOOO...", "..OOOOOO..", "..OgOOgO..", "..OOOOOO..", "...OOOO..."),
    "barnacle": ("....WG....", "...WGGg...", "..WGgGGg..", "..WGgGGgg.", ".WGgGGGGgg", "WGGgGGgGgg", "WGgGGGgGgg", "GGgGGGGggg", ".ggggggg.."),
    "glow_tentacle": ("..WWG.....", ".WGGGg....", ".WG..Gg...", "..G..WG...", "....WGg...", "...WGg.WG.", "..WGg..GG.", "..WG..WGg.", "..GGgGGg..", "...gggg..."),
    "crab_claw": ("...WG..WG.", "..WGGg.WGg", ".WGGg...Gg", ".GGGg..gGg", ".GGGGggGGg", ".GGGGGGGg.", "..gGGGgg..", "...OOO....", "..WGGg....", "..GGgg...."),
    "red_scale": ("....WG....", "...WGGg...", "..WGGGGg..", ".WGWGGGgg.", ".GGGWGGgg.", ".GGGGGggg.", ".gGGGGggg.", "..gGGggg..", "...gggg...", "....gg...."),
    "sting": (".......WW.", "......WGg.", ".....WGg..", "....WGGg..", "...WGGg...", "..WGGGg...", ".WGGGGgg..", ".GGGGGgg..", ".gGGGggg..", "..ggggg..."),
    "gold_mask": (".WWGGGGG..", "WGGGGGGGg.", "WGGGOGGGgg", "GKKGOGKKgg", "GGGGGGGOgg", "GGGGGGGGOg", ".GGKKKGOg.", ".gGGGGGgg.", "..gGGgg...", "...ggg...."),
    "drake_scale": (".WG....WG.", ".WGG..GGg.", "..WGGGGg..", "..GWGGGg..", "..GGWGgg..", "..gGGGgg..", "...GGgg...", "...gGgg...", "....gg....", "....g....."),
    "obsidian_chip": ("......WG..", "....WWGg..", "...WOOGg..", "..WOOOOgg.", ".WGOOWOOg.", ".GOOOGOOgg", "gOOWOOOOg.", ".gOGOOOg..", "..gggOg...", "....gg...."),
    "prayer_beads": ("...GGG....", ".WG...Gg..", ".GG...gg..", "GG.....Gg.", "Gg.....gg.", ".WG...Gg..", ".GggGGgg..", "....WG....", "...WWWW...", "....WG....", "....Gg...."),
}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2), encoding="utf-8", newline="\n")


def treasures():
    """숨은 보물의 입체 모델: 별빛 크리스탈과 황금 큐브 (Treasures.java)"""
    def paint(name, base, light, dark, mark):
        img = Image.new("RGBA", (N, N))
        for y in range(N):
            for x in range(N):
                edge = x in (0, N - 1) or y in (0, N - 1)
                c = light if edge or mark(x, y) else dark if (x * 3 + y * 5) % 11 < 3 else base
                img.putpixel((x, y), c + (255,))
        path = PACK / f"textures/item/treasure/{name}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path)
        return img

    def box(a, b, turn=None):
        size = [b[i] - a[i] for i in range(3)]
        e = {"from": a, "to": b, "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#t"} for f in ("north", "south", "east", "west", "up", "down")}}
        assert min(size) > 0
        if turn:
            e["rotation"] = {"origin": [8, 8, 8], "axis": turn[0], "angle": turn[1]}
        return e

    def facets():
        """위는 밝고 아래는 짙은 결정 면. 왼쪽 모서리를 따라 빛이 든다"""
        img = Image.new("RGBA", (N, N))
        for y in range(N):
            for x in range(N):
                t = y / (N - 1)
                c = [round(a + (b - a) * t) for a, b in zip((206, 246, 255), (72, 132, 236))]
                shine = 40 if x < 3 or x - y in (4, 5) else -22 if x > 12 else 0
                img.putpixel((x, y), tuple(max(0, min(255, v + shine)) for v in c) + (255,))
        img.save(PACK / "textures/item/treasure/crystal.png")
        return img

    (PACK / "textures/item/treasure").mkdir(parents=True, exist_ok=True)
    out = [facets(), paint("cube", (255, 200, 60), (255, 240, 160), (214, 142, 34), lambda x, y: abs(x - 7.5) + abs(y - 7.5) < 4)]
    shapes = {
        # 마름모로 세운 판을 엇갈려 겹친 결정. 얇은 판이 끝을 뾰족하게, 두꺼운 판이 가운데를 굵게 한다. 세로로 늘리는 것은 display
        "crystal": [box([8 - a if k == "z" else 8 - t, 8 - a, 8 - t if k == "z" else 8 - a], [8 + a if k == "z" else 8 + t, 8 + a, 8 + t if k == "z" else 8 + a], (k, 45))
                    for k in "zx" for a, t in ((3.6, 0.7), (3, 1.7), (2.4, 2.4))],
        "cube": [box([4, 4, 4], [12, 12, 12])] + [box([x, y, z], [x + 2.4, y + 2.4, z + 2.4]) for x in (3.4, 10.2) for y in (3.4, 10.2) for z in (3.4, 10.2)],
    }
    for name, elements in shapes.items():
        write_json(PACK / f"models/item/treasure/{name}.json", {"textures": {"t": f"jhrpg:item/treasure/{name}", "particle": f"jhrpg:item/treasure/{name}"},
                   "elements": elements, "display": {"gui": {"rotation": [25, 40, 0], "scale": [0.95, 1.4 if name == "crystal" else 0.95, 0.95]},
                                                     "fixed": {"scale": [1, 1.6 if name == "crystal" else 1, 1]}}})
        write_json(PACK / f"items/treasure/{name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/treasure/{name}"}})
    return out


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

    # 상점의 잡템 팔기 단추: 금화 자루
    img = grid("...bBBb...", "....RR....", "...BBBb...", "..BBYBBb..", ".BBYYYBBb.", "BBBYBBBBbb", "BBBYYYBBbb", "BBBBBYBBbb", "BBBYYYBbbb", ".BBBYBbbb.", "..bbbbbb..").image()
    img.save(PACK / "textures/item/gui/sell.png")
    previews.append(img)
    write_json(PACK / "models/item/gui/sell.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "jhrpg:item/gui/sell"}})
    write_json(PACK / "items/gui/sell.json", {"model": {"type": "minecraft:model", "model": "jhrpg:item/gui/sell"}})

    previews += treasures()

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

    # 미리보기: 8배 확대, 회색 바탕, 한 줄에 13개
    scale, gap, cols = 8, 8, 13
    cell = N * scale + gap
    sheet = Image.new("RGBA", (cols * cell + gap, -(-len(previews) // cols) * cell + gap), (70, 74, 84, 255))
    for n, img in enumerate(previews):
        sheet.alpha_composite(img.resize((N * scale, N * scale), Image.NEAREST), (gap + n % cols * cell, gap + n // cols * cell))
    out = ROOT / "build/item_preview.png"
    out.parent.mkdir(exist_ok=True)
    sheet.save(out)
    print(f"생성 완료: {len(previews)}개 -> {PACK.relative_to(ROOT)}\n미리보기: {out.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
