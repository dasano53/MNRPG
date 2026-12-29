"""결 두드리기의 결정과 결 표시를 packs/rpg 에 생성한다 (Veins.java).

사용법 (MNSEVER 폴더에서):  python tools/gen_veins.py
출력: items·models·textures 의 vein/{rock,mark}   미리보기: build/veins.png
좌표는 gen_moles.py 와 같다. 뒷면(z=0)이 광석의 면에 붙고 결정은 앞(-Z)으로 돋는다. 결정의 색은 게임이 광석에 맞춰 입힌다 (tints).
"""
import json

import numpy as np
from PIL import Image

import gen_chests as gc
import gen_greatsword as gs
from gen_moles import add

MID = 13                                                # 모델 한가운데의 y
GREY = [(92, 92, 104), (136, 136, 148), (182, 182, 194), (222, 222, 232), (255, 255, 255)]
ROCK = dict(plate=[(26, 26, 32), (44, 44, 52), (62, 62, 72), (84, 84, 94), (110, 110, 120)], ember=GREY)
GLOW = dict(ember=[(255, 196, 60), (255, 214, 96), (255, 230, 140), (255, 243, 190), (255, 255, 236)])


def rock():
    p = gc.Part(31)
    for x, y, w, h, a in ((0, 0, 13, 13, 0), (-4.6, 4.4, 6, 6, 22.5), (4.8, -4.2, 6, 6, 22.5), (5, 5, 5, 5, -22.5), (-5, -5, 5, 5, -22.5)):     # 깨진 돌 껍질
        add(p, x, MID + y, -0.4, (w, h, 1.2), "plate", ("z", a, (x, MID + y, gc.DEPTH / 2)) if a else None)
    shell = len(p.elements)
    add(p, 0, MID, -1.1, (10.4, 10.4, 0.5), "ember")                                                       # 속살
    for i in range(14):                                                                               # 둘레에서 돋은 결정
        t = i * np.pi / 7
        x, y, h = np.cos(t) * 6, np.sin(t) * 6, (4.2, 2.6, 3.4)[i % 3]
        ax, a = ("y", -22.5 * np.sign(x)) if abs(x) > abs(y) else ("x", 22.5 * np.sign(y))
        w = (2.2, 1.6, 1.9)[i % 3]
        add(p, x, MID + y, -h / 2 - 0.6, (w, w, h), "ember", (ax, a, (x, MID + y, gc.DEPTH / 2 - 0.6)))
    for x, y in ((-2, 1.6), (2.4, 2), (0.4, -2.4), (-3, -2.4)): add(p, x, MID + y, -1.6, (1.4, 1.4, 1), "ember")
    return p, shell


def mark():
    p = gc.Part(32)
    for w, h, a in ((8, 1.1, 0), (1.1, 8, 0), (4.6, 0.9, 45), (4.6, 0.9, -45)):
        add(p, 0, MID, 0, (w, h, 0.5), "ember", ("z", a, (0, MID, gc.DEPTH / 2)) if a else None)
    add(p, 0, MID, -0.1, (2.6, 2.6, 0.7), "ember")
    return p


if __name__ == "__main__":
    with gc.colors(**ROCK):
        p, shell = rock()
        r, rt = p.export("rock", "vein")
    for e in r[shell:]:
        for f in e["faces"].values(): f["tintindex"] = 0
    path = gc.J / "models/item/vein/rock.json"
    gc.write(path, dict(json.loads(path.read_text(encoding="utf-8")), elements=r))
    gc.write(gc.J / "items/vein/rock.json", {"model": {"type": "minecraft:model", "model": "jhrpg:item/vein/rock", "tints": [{"type": "minecraft:custom_model_data", "index": 0, "default": 0xFFFFFF}]}})
    with gc.colors(**GLOW): m, mt = mark().export("mark", "vein")
    sheet = Image.new("RGB", (1200, 420))
    for i, (q, yaw) in enumerate((((r, rt), 180), ((r, rt), 215), ((m, mt), 180))):
        o = gs.rot(15, yaw, 0)
        sheet.paste(gs.render(gc.quads(*q, 0), o, np.zeros(3), (400, 420), 18), (400 * i, 0))
    sheet.save(gc.ROOT / "build/veins.png")
    print("결 두드리기 생성")
