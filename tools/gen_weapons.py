"""정현공책RPG 무기 6종의 16x16 픽셀아트 + 아이템 모델 + 아이템 정의를 packs/rpg 에 생성한다.

사용법 (MNSEVER 폴더에서):  py tools/gen_weapons.py
결과 미리보기: build/weapon_preview.png (8배 확대)

좌표: 손잡이가 왼쪽 아래, 끝이 오른쪽 위인 바닐라 아이템 방향.
D(i, k): 대각선 '/' 위 i번째 칸 (i, 15-i) 에서 '\' 방향으로 k칸 옮긴 점.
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


class Canvas:
    def __init__(self):
        self.px = [[None] * N for _ in range(N)]

    def put(self, x, y, c):
        if 0 <= x < N and 0 <= y < N:
            self.px[y][x] = c

    def d(self, i, k, c):
        """대각선 i번째 칸에서 수직(\\) 방향으로 k칸"""
        self.put(i + k, 15 - i + k, c)

    def outline(self):
        filled = {(x, y) for y in range(N) for x in range(N) if self.px[y][x]}
        for x, y in list(filled):
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                if (x + dx, y + dy) not in filled:
                    self.put(x + dx, y + dy, "K")
        return self

    def image(self):
        img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        for y in range(N):
            for x in range(N):
                c = self.px[y][x]
                if c:
                    img.putpixel((x, y), PALETTE[c] + (255,))
        return img


def blade(c, start, end, light="W", mid="S", dark="D"):
    """양날: 가운데 mid, 위쪽 light, 아래쪽 dark. 끝은 한 칸으로 뾰족하게."""
    for i in range(start, end):
        c.d(i, 0, mid)
        c.put(i + 1, 15 - i, light)   # x+1 → 위쪽 면
        c.put(i, 15 - i + 1, dark)    # y+1 → 아래쪽 면
    c.d(end, 0, light)


def sword():
    c = Canvas()
    blade(c, 6, 13)
    for k in (-2, -1, 0, 1, 2):                      # 금색 가드
        c.d(5, k, "O" if abs(k) == 2 else "Y")
    c.d(5, 0, "G")                                   # 가드 보석
    for i, col in zip((2, 3, 4), "rRr"):             # 가죽 손잡이
        c.d(i, 0, col)
    c.d(1, 0, "Y")
    c.d(0, 0, "O")                                   # 폼멜
    return c.outline()


def dagger():
    c = Canvas()
    blade(c, 7, 11, light="S", mid="D", dark="K")    # 어두운 강철
    c.d(6, -1, "p"); c.d(6, 0, "P"); c.d(6, 1, "p")  # 보라 가드
    for i, col in zip((4, 5), "bB"):
        c.d(i, 0, col)
    c.d(3, 0, "P")
    return c.outline()


def spear():
    c = Canvas()
    for i in range(1, 11):                           # 긴 나무 자루
        c.d(i, 0, "B" if i % 3 else "b")
    c.d(10, -1, "R"); c.d(10, 1, "r")                # 붉은 술
    c.d(9, 1, "R")
    for i in (11, 12, 13):                           # 나뭇잎 모양 창날
        c.d(i, 0, "S")
    c.d(12, -1, "W"); c.d(12, 1, "D")
    c.d(11, -1, "W"); c.d(11, 1, "D")
    c.d(14, 0, "W")
    c.d(0, 0, "O")
    return c.outline()


def axe():
    c = Canvas()
    for i in range(1, 13):                           # 자루
        c.d(i, 0, "B" if i % 4 else "b")
    widths = {9: 2, 10: 4, 11: 4, 12: 3, 13: 1}      # 넓은 도끼날 (위-왼쪽 방향)
    for i, w in widths.items():
        for k in range(1, w + 1):
            c.d(i, -k, "W" if k == w else ("S" if k > 1 else "D"))
    c.d(11, 1, "D"); c.d(10, 1, "D")                 # 뒤쪽 돌기
    c.d(13, 0, "Y")                                  # 금 캡
    c.d(0, 0, "O")
    return c.outline()


def staff():
    c = Canvas()
    for i in range(1, 11):
        c.d(i, 0, "b" if i % 2 else "B")
    c.d(4, -1, "Y"); c.d(4, 1, "Y")                  # 금 고리
    c.d(10, -1, "P"); c.d(10, 1, "P")                # 보석 받침 갈래
    c.d(11, -1, "p"); c.d(11, 1, "p")
    for (i, k, col) in [(12, 0, "G"), (13, 0, "G"), (12, -1, "G"), (13, 1, "g"),
                        (12, 1, "g"), (13, -1, "W"), (14, 0, "G")]:
        c.d(i, k, col)                               # 보석
    c.d(0, 0, "O")
    return c.outline()


def bow(pull):
    """pull: 0=당기지 않음, 1~3=당기는 단계 (화살이 보임)"""
    c = Canvas()
    import math
    pts = []
    for t in range(0, 91, 4):                        # 왼쪽 위로 휜 활대
        a = math.radians(180 + t)
        pts.append((round(14 + 12 * math.cos(a)), round(14 + 12 * math.sin(a))))
    for n, (x, y) in enumerate(pts):
        c.put(x, y, "Y" if n in (len(pts) // 2, len(pts) // 2 - 1) else ("B" if n % 3 else "b"))
    end_a, end_b = (2, 14), (14, 2)
    mid = (8 + pull, 8 + pull)                       # 시위 가운데가 오른쪽 아래로 당겨짐
    for a, b in ((end_a, mid), (mid, end_b)):
        steps = max(abs(b[0] - a[0]), abs(b[1] - a[1]))
        for s in range(1, steps):
            x = round(a[0] + (b[0] - a[0]) * s / steps)
            y = round(a[1] + (b[1] - a[1]) * s / steps)
            if c.px[y][x] is None:
                c.put(x, y, "L")
    if pull:
        for s in range(mid[0] - 1, 4, -1):           # 화살대
            c.put(s, s, "B")
        c.put(4, 4, "W"); c.put(3, 3, "S"); c.put(4, 3, "S"); c.put(3, 4, "S")  # 화살촉
        c.put(mid[0], mid[1] - 1, "R"); c.put(mid[0] - 1, mid[1], "R")          # 깃
    return c.outline()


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


WEAPONS = {"sword": sword, "dagger": dagger, "spear": spear, "axe": axe, "staff": staff}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2), encoding="utf-8")


def save_texture(name, canvas):
    path = PACK / f"textures/item/weapon/{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    img = canvas.image()
    img.save(path)
    return img


def main():
    previews = []
    for name, fn in WEAPONS.items():
        previews.append(save_texture(name, fn()))
        write_json(PACK / f"models/item/weapon/{name}.json",
                   {"parent": "minecraft:item/handheld", "textures": {"layer0": f"jhrpg:item/weapon/{name}"}})
        write_json(PACK / f"items/weapon/{name}.json",
                   {"model": {"type": "minecraft:model", "model": f"jhrpg:item/weapon/{name}"}})

    # 활: 바닐라 활과 같은 구조 (당기는 시간에 따라 모델이 바뀜)
    for pull in range(4):
        tex = "bow" if pull == 0 else f"bow_pulling_{pull - 1}"
        img = save_texture(tex, bow(pull))
        previews.append(img)
        write_json(PACK / f"models/item/weapon/{tex}.json",
                   {"parent": "minecraft:item/bow", "textures": {"layer0": f"jhrpg:item/weapon/{tex}"}})
    m = lambda t: {"type": "minecraft:model", "model": f"jhrpg:item/weapon/{t}"}
    write_json(PACK / "items/weapon/bow.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:using_item",
        "on_false": m("bow"),
        "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_duration", "scale": 0.05,
                    "entries": [{"threshold": 0.65, "model": m("bow_pulling_1")},
                                {"threshold": 0.9, "model": m("bow_pulling_2")}],
                    "fallback": m("bow_pulling_0")}}})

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

    # 미리보기: 8배 확대, 회색 바탕에 나란히
    scale, gap = 8, 8
    sheet = Image.new("RGBA", (len(previews) * (N * scale + gap) + gap, N * scale + 2 * gap), (70, 74, 84, 255))
    for n, img in enumerate(previews):
        big = img.resize((N * scale, N * scale), Image.NEAREST)
        sheet.alpha_composite(big, (gap + n * (N * scale + gap), gap))
    out = ROOT / "build/weapon_preview.png"
    out.parent.mkdir(exist_ok=True)
    sheet.save(out)
    print(f"생성 완료: 무기 {len(WEAPONS)}종 + 활 4단계 -> {PACK.relative_to(ROOT)}\n미리보기: {out.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
