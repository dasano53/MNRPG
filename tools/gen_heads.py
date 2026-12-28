"""머리 꾸밈 그림을 packs/rpg 에 생성한다 (Looks.java, config.yml 의 head-looks).
투구마다 items/armor/<투구>_<꾸밈>.json 을 만든다. 머리에 쓰면 꾸밈의 입체 모델이, 가방에서는 원래 투구 그림이 보인다.
머리는 x, y, z 4~12 이고 앞은 -z 다 (gen_armor.py 의 Helm).

사용법 (MNSEVER 폴더에서):  python tools/gen_heads.py      미리보기: build/heads.png
"""
import math

import numpy as np
from PIL import Image

import gen_armor as ga
import gen_greatsword as gs
import gen_gui as gui
from gen_gui import J, ROOT, write_json

VINE = [(38, 66, 34), (58, 98, 44), (92, 138, 58), (142, 184, 84)]
WHITE = [(186, 176, 190), (222, 214, 224), (244, 240, 246), (255, 255, 255)]
PINK = [(176, 72, 112), (220, 112, 150), (246, 160, 188), (255, 208, 220)]
SKY = [(62, 92, 170), (92, 130, 210), (138, 174, 238), (196, 216, 252)]
YOLK = [(196, 124, 28), (232, 168, 44), (250, 206, 84), (255, 236, 150)]
HORN = [(82, 54, 36), (128, 90, 58), (176, 136, 92), (226, 200, 158)]
FUR = [(104, 66, 38), (142, 94, 56), (178, 126, 80), (214, 170, 124)]
INK = [(12, 12, 18), (24, 24, 34), (42, 42, 58), (74, 76, 98)]
AMBER = [(130, 52, 12), (196, 92, 20), (236, 146, 44), (255, 206, 110)]
JADE = [(28, 92, 78), (52, 138, 112), (98, 186, 150), (176, 230, 200)]


def flower(h, x, y, z, side, ramp, r=1.25):
    """머리 둘레에 붙은 꽃. side: 바깥으로 향한 축 ('x-', 'x+', 'z-', 'z+')"""
    s = 1 if side[1] == "+" else -1
    def petal(u0, v0, u1, v1, d, col, lo, hi):
        a, b = sorted((0, s * d))
        if side[0] == "z": h.box(x + u0, y + v0, z + a, x + u1, y + v1, z + b, col, lo, hi)
        else: h.box(x + a, y + v0, z + u0, x + b, y + v1, z + u1, col, lo, hi)
    petal(-r, -r * 0.45, r, r * 0.45, 0.6, ramp, 0.45, 0.9); petal(-r * 0.45, -r, r * 0.45, r, 0.6, ramp, 0.45, 0.9)
    petal(-r * 0.75, -r * 0.75, r * 0.75, r * 0.75, 0.4, ramp, 0.2, 0.6); petal(-r * 0.36, -r * 0.36, r * 0.36, r * 0.36, 1.0, YOLK, 0.5, 0.95)


def band(h, y0, y1, out, ramp, lo=0.35, hi=0.8):
    a, b = 4 - out, 12 + out
    h.box(a, y0, a, b, y1, 4.1, ramp, lo, hi); h.box(a, y0, 11.9, b, y1, b, ramp, lo, hi); h.pair(a, y0, 4, 4.1, y1, 12, ramp, lo=lo, hi=hi)


def wreath():
    h = ga.Helm(); band(h, 9.7, 11.0, 0.55, VINE, 0.2, 0.6)
    for i in range(20):                                          # 위아래로 삐죽한 잎
        t = i / 20 * 4; k, q = int(t), t % 1; u, up = 4 + 8 * q, i % 2
        y = 10.8 if up else 8.9; a = 0.75
        x, z = ((u, 3.2), (12.8, u), (12 - 8 * q, 12.8), (3.2, 12 - 8 * q))[k]
        h.box(x - a, y, z - a, x + a, y + 1.1, z + a, VINE, 0.45, 0.95)
    for x, y, col, r in ((4.7, 10.5, WHITE, 1.5), (7.5, 10.9, PINK, 1.8), (10.4, 10.3, SKY, 1.35)): flower(h, x, y, 3.4, "z-", col, r)
    for z, y, col, r in ((5.6, 10.6, SKY, 1.4), (8.6, 10.2, WHITE, 1.6), (11.2, 10.7, PINK, 1.3)): flower(h, 3.4, y, z, "x-", col, r)
    for z, y, col, r in ((5.4, 10.2, PINK, 1.5), (8.4, 10.8, WHITE, 1.4), (11, 10.3, SKY, 1.5)): flower(h, 12.6, y, z, "x+", col, r)
    for x, y, col, r in ((5.2, 10.4, PINK, 1.4), (8.2, 10.7, SKY, 1.5), (11, 10.3, WHITE, 1.5)): flower(h, x, y, 12.6, "z+", col, r)
    for x, n in ((6.9, 4), (8.7, 3)):                            # 뒤로 늘어진 덩굴
        for i in range(n): h.box(x - 0.3, 8.4 - i * 1.7, 12.6, x + 0.3, 10.1 - i * 1.7, 13.1, VINE, 0.3, 0.6); h.box(x - 0.8 + i % 2 * 0.5, 8.2 - i * 1.7, 12.7, x + 0.3 + i % 2 * 0.5, 9 - i * 1.7, 13.4, VINE, 0.6, 1)
    return h


def antler():
    h = ga.Helm(); band(h, 9.9, 10.9, 0.4, FUR, 0.1, 0.45)
    h.box(7.2, 9.5, 3.1, 8.8, 11.2, 3.7, HORN, 0.5, 0.95); h.box(7.6, 9.9, 2.8, 8.4, 10.8, 3.3, JADE, 0.5, 1)
    main = lambda q: (4.6 - 4.2 * math.sin(q * 1.9), 11.6 + 9.8 * q ** 0.9, 7 + 4.2 * math.sin(q * 2.6))
    h.curve(main, 1.0, 0.42, HORN, 13, lo=0.2, hi=0.55)
    for at, dx, dy, dz, n in ((0.2, 0.6, 2.9, -3.8, 6), (0.5, -3.0, 2.6, -1.4, 6), (0.75, 2.4, 3.0, -1.2, 6)):      # 곁가지
        x, y, z = main(at)
        h.curve(lambda q: (x + dx * q, y + dy * q ** 1.4, z + dz * math.sin(q * 1.4)), 0.7, 0.3, HORN, n, lo=0.35, hi=0.7)
    h.pair(3.6, 11.0, 5.9, 5.6, 12.3, 8.1, VINE, lo=0.3, hi=0.8)  # 뿌리의 이끼
    for i, (x0, x1, y0, y1) in enumerate(((1.9, 3.9, 9.6, 11.6), (0.5, 2.4, 9.9, 11.5), (-0.4, 0.9, 10.2, 11.2))):   # 귀
        h.pair(x0, y0, 8.2, x1, y1, 9.6, FUR, lo=0.35, hi=0.8); h.pair(x0 + 0.2, y0 + 0.45, 7.9, x1 - 0.1, y1 - 0.45, 8.3, PINK, lo=0.5, hi=0.85)
    x, y, z = main(0.5); flower(h, 16 - x, y, z - 0.7, "z-", WHITE, 1.1); x, y, z = main(0.12); flower(h, x, y, z - 1, "z-", PINK, 1.2)
    return h


def disc(h, r, y0, y1, ramp, lo, hi, step=1.0, deco=None):
    n = round(2 * r / step)
    for i in range(n):
        z = -r + (i + 0.5) * step; w = math.sqrt(max(0, r * r - z * z))
        if w > 0.4: h.box(8 - w, y0, 8 + z - step / 2, 8 + w, y1, 8 + z + step / 2, ramp, lo, hi, deco=deco)


def gat():
    h = ga.Helm()
    def weave(d, x, y, put):                                     # 말총을 엮은 결
        if d in ("up", "down"): put((np.floor(x * 2) + np.floor(y * 2)) % 2 < 1, INK, 0.5)
    disc(h, 9.6, 11.3, 11.7, INK, 0.2, 0.5, 1.2, weave); disc(h, 6.2, 11.6, 12.0, INK, 0.3, 0.6, 1.24)
    for r, y0, y1 in ((4.9, 11.9, 14.4), (4.65, 14.3, 16.8), (4.4, 16.7, 19.0)): disc(h, r, y0, y1, INK, 0.25, 0.65, r / 4)
    disc(h, 3.4, 18.9, 19.3, INK, 0.5, 0.8, 0.85); disc(h, 5.1, 12.0, 13.0, JADE, 0.15, 0.5, 5.1 / 4)
    h.box(7.2, 19.2, 7.2, 8.8, 20.2, 8.8, JADE, 0.5, 0.9)         # 옥로
    h.box(7.5, 20.1, 7.5, 8.5, 21.2, 8.5, WHITE, 0.6, 1)
    beads = [(3.3, 11.0 - 0.95 * i, 6.6 - 0.12 * i) for i in range(8)]
    for q in np.linspace(0, 1, 9)[1:]: beads.append((3.3 + 4.5 * q, 3.9 - 3.2 * math.sin(q * math.pi / 2), 5.6 - 2.6 * q))
    for i, (x, y, z) in enumerate(beads):                         # 턱 아래로 늘어진 구슬 갓끈
        r = 0.52 if i % 3 == 2 else 0.36; h.pair(x - r, y - r, z - r, x + r, y + r, z + r, JADE if i % 3 == 2 else AMBER, lo=0.35, hi=0.95)
    return h


HEADS = {"wreath": wreath, "antler": antler, "gat": gat}

if __name__ == "__main__":
    for d in ("textures", "models"): (J / d / "item/head").mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGB", (3 * 700, 480 + 140), (96, 116, 104)); m = lambda n: {"type": "minecraft:model", "model": f"jhrpg:item/{n}"}
    for i, (name, f) in enumerate(HEADS.items()):
        h = f(); img = Image.fromarray(h.img); model = h.model(name)
        assert all(-16 <= v <= 32 for e in h.els for v in e["from"] + e["to"]), name
        icon = Image.fromarray(ga.icon("novice", 0, None, None, h, model)); gui.item(f"head/{name}", icon)
        model["textures"] = {k: f"jhrpg:item/head/{name}_worn" for k in model["textures"]}
        img.save(J / f"textures/item/head/{name}_worn.png"); write_json(J / f"models/item/head/{name}_worn.json", model)
        for ids in ga.IDS.values():
            write_json(J / f"items/armor/{ids[0]}_{name}.json", {"model": {"type": "minecraft:select", "property": "minecraft:display_context",
                       "cases": [{"when": "head", "model": m(f"head/{name}_worn")}], "fallback": m(f"armor/{ids[0]}")}})
        qs = ga.worn(*ga.cloth_maps(("novice", "frost", "lord")[i], ga.WORN), model, img)
        for x, ry in enumerate((-28, 152)):
            r = gs.rot(8, ry, 0); sheet.paste(gs.render(qs, r, r @ np.array([0, -25.0, 0]), (350, 480), 13, (152, 156, 162)), (i * 700 + x * 350, 0))
        big = icon.resize((128, 128), Image.NEAREST); sheet.paste(big, (i * 700 + 280, 486), big); print(name, "큐브", len(h.els))
    sheet.save(ROOT / "build/heads.png")
