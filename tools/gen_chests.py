"""던전 테마별 보상 상자 모델(몸통·뚜껑)을 packs/rpg 에 생성한다. 칠하는 법은 gen_ember_lord.py 와 같고 색만 테마마다 바꾼다.

사용법 (MNSEVER 폴더에서):  python tools/gen_chests.py
출력: items·models·textures 의 chest/<테마>_{base,lid}, chest/runaway_{base,lid,leg} (줄행랑 궤짝, Runaway.java)   미리보기: build/chests_preview.png, build/runaway.png

좌표: 앞 = -Z, 1px = 1/16칸. 몸통과 뚜껑 모두 뒤쪽 경첩이 모델 가운데 (8, 8, 8) 이고 바닥은 그 13px 아래다.
RewardChest.java 의 HINGE_Y, HINGE_BACK 과 반드시 같아야 한다.
"""
import json
import math
import sys
from contextlib import contextmanager
from pathlib import Path
import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gen_ember_lord as el
import gen_greatsword as gs

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "packs/rpg/assets/jhrpg"
HINGE_Y, DEPTH = 13, 18
SLOT = {"plate": el.RAMPS["plate"], "brass": gs.BRASS, "ember": gs.EMBER, "horn": el.BONEW, "cloth": el.CLOTH, "char": el.CHAR, "leather": gs.LEATHER}


@contextmanager
def colors(**ramps):
    """gen_ember_lord 의 재질 색을 잠시 바꾼다. 원래 색 수에 맞춰 늘이거나 줄인다"""
    old = {k: list(v) for k, v in SLOT.items()}
    try:
        for k, r in ramps.items():
            n = len(SLOT[k])
            at = [i * (len(r) - 1) / (n - 1) for i in range(n)]
            SLOT[k][:] = [tuple(round(a + (b - a) * (t % 1)) for a, b in zip(r[int(t)], r[min(int(t) + 1, len(r) - 1)])) for t in at]
        yield
    finally:
        for k, v in old.items(): SLOT[k][:] = v


# 어두운 색 → 밝은 색
THEMES = {
    "ash": dict(plate=[(24, 22, 24), (52, 48, 50), (84, 78, 78), (124, 116, 112), (178, 168, 158)], brass=[(48, 34, 28), (96, 66, 48), (150, 108, 74), (206, 164, 118), (240, 214, 176)],
                ember=[(110, 40, 20), (190, 84, 36), (240, 140, 60), (255, 206, 130), (255, 244, 210)]),
    "frost": dict(plate=[(18, 24, 44), (34, 48, 78), (58, 80, 118), (96, 128, 168), (168, 204, 228)], brass=[(50, 62, 90), (100, 124, 160), (158, 186, 214), (210, 232, 246), (250, 255, 255)],
                  ember=[(30, 90, 170), (56, 146, 224), (104, 204, 250), (176, 238, 255), (244, 255, 255)]),
    "ember": dict(plate=[(16, 12, 18), (32, 24, 32), (52, 40, 46), (82, 64, 66), (134, 108, 98)]),
    "moss": dict(plate=[(18, 26, 22), (36, 48, 40), (60, 76, 62), (96, 114, 90), (152, 168, 134)], brass=[(34, 44, 22), (62, 84, 34), (96, 128, 48), (142, 178, 72), (200, 226, 122)],
                 ember=[(24, 96, 50), (52, 156, 66), (112, 214, 84), (184, 246, 130), (242, 255, 210)], horn=[(40, 28, 20), (70, 50, 34), (104, 76, 48), (142, 108, 70), (184, 148, 100)],
                 cloth=[(22, 40, 18), (38, 66, 26), (58, 96, 36), (86, 130, 48), (122, 166, 66)]),
    "tide": dict(plate=[(44, 54, 60), (68, 84, 90), (98, 118, 122), (138, 158, 158), (190, 206, 200)], brass=[(74, 60, 24), (118, 96, 36), (166, 138, 54), (210, 182, 84), (246, 226, 146)],
                 ember=[(16, 90, 130), (28, 150, 180), (60, 206, 214), (150, 244, 236), (238, 255, 252)], horn=[(110, 106, 96), (150, 144, 128), (190, 184, 164), (222, 216, 196), (246, 242, 228)],
                 cloth=[(122, 112, 104), (170, 160, 146), (206, 198, 182), (232, 226, 210), (250, 246, 236)], char=[(14, 30, 38), (22, 44, 54), (34, 62, 72), (52, 86, 94)]),
    "dragon": dict(plate=[(24, 18, 24), (42, 30, 36), (64, 44, 50), (92, 64, 66), (132, 96, 90)], brass=[(56, 34, 28), (104, 66, 46), (156, 104, 64), (210, 156, 98), (242, 208, 158)],
                   ember=[(150, 24, 12), (214, 62, 16), (250, 116, 28), (255, 182, 78), (255, 240, 190)], horn=[(70, 54, 48), (112, 90, 76), (158, 132, 108), (202, 178, 146), (238, 222, 192)],
                   cloth=[(70, 14, 18), (106, 24, 22), (146, 40, 28), (184, 64, 38), (216, 98, 56)], char=[(12, 8, 14), (22, 14, 22), (34, 22, 32), (52, 34, 44)]),
    "sun": dict(plate=[(92, 56, 34), (134, 86, 50), (178, 122, 74), (214, 164, 108), (244, 208, 156)], brass=[(104, 62, 16), (160, 104, 26), (214, 156, 44), (246, 204, 84), (255, 240, 164)],
                ember=[(196, 70, 16), (240, 124, 24), (255, 182, 54), (255, 226, 124), (255, 252, 220)], horn=[(12, 52, 60), (18, 80, 86), (30, 116, 116), (60, 158, 148), (118, 204, 182)],
                cloth=[(86, 20, 26), (132, 34, 32), (180, 60, 40), (220, 104, 60)], char=[(44, 26, 22), (66, 40, 32), (94, 60, 46), (124, 84, 62)]),
    "moon": dict(plate=[(48, 34, 84), (76, 56, 122), (112, 86, 164), (158, 130, 204), (212, 192, 238)], brass=[(94, 54, 20), (150, 94, 30), (204, 146, 48), (240, 194, 84), (255, 234, 150)],
                 ember=[(150, 60, 150), (214, 104, 190), (246, 160, 214), (255, 212, 234), (255, 250, 255)], horn=[(110, 34, 70), (170, 60, 104), (222, 98, 140), (246, 146, 178), (255, 206, 222)],
                 cloth=[(120, 30, 66), (170, 50, 92), (214, 84, 124), (240, 130, 160), (252, 190, 206)], char=[(36, 22, 60), (54, 34, 84), (78, 52, 112), (106, 76, 144)]),
}


class Part(el.Painted):
    """기울인 조각도 되는 아이템 모델. y 는 바닥부터, z 는 상자 가운데부터 잰다"""

    def __init__(self, seed):
        super().__init__("chest", None, seed=seed)
        self.bone("all")
        self.tilts = []

    def add(self, c, size, mat, tilt=None, **kw):
        """tilt: (축, 각도[, 중심]) 중심을 안 주면 조각의 밑면 가운데"""
        shift = lambda p: (p[0] + 8, p[1] + 8 - HINGE_Y, p[2] + 8 - DEPTH / 2)
        if tilt:
            tilt = {"axis": tilt[0], "angle": tilt[1], "origin": list(shift(tilt[2] if len(tilt) > 2 else (c[0], c[1] - size[1] / 2, c[2])))}
        self.box("all", shift(c), size, mat, **kw)
        self.tilts.append(tilt)

    def mirror(self, c, size, mat, tilt=None, **kw):
        for s in (1, -1):
            t = tilt and (tilt[0], tilt[1] * (s if tilt[0] != "x" else 1), *((s * q[0], *q[1:]) for q in tilt[2:]))
            self.add((s * c[0], *c[1:]), size, mat, t, **kw)

    def export(self, name, kind="chest"):
        used = self.shelf[1] + self.shelf[2]
        side = 64
        while side < used: side *= 2
        assert side <= el.ATLAS
        wide = el.ATLAS                                        # 가로는 다 쓰므로 세로만 자른다
        tex = Image.fromarray(self.atlas[:side])
        out = []
        for e, tilt in zip(self.elements, self.tilts):
            assert all(-16 <= v <= 32 for v in e["from"] + e["to"]), (name, e["from"], e["to"])
            faces = {}
            for f, d in e["faces"].items():
                if d["texture"] is None: continue
                u0, v0, u1, v1 = d["uv"]
                faces[f] = {"uv": [u0 * 16 / wide, v0 * 16 / side, u1 * 16 / wide, v1 * 16 / side], "texture": "#t"}
            q = {"from": e["from"], "to": e["to"], "faces": faces}
            if e["light_emission"]: q["light_emission"] = 15
            if tilt: q["rotation"] = tilt
            out.append(q)
        for sub in ("textures/item", "models/item", "items"): (J / sub / kind).mkdir(parents=True, exist_ok=True)
        tex.save(J / f"textures/item/{kind}/{name}.png")
        write(J / f"models/item/{kind}/{name}.json", {"textures": {"t": f"jhrpg:item/{kind}/{name}", "particle": f"jhrpg:item/{kind}/{name}"}, "elements": out})
        write(J / f"items/{kind}/{name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/{kind}/{name}"}})
        return out, tex


def write(path, data):
    path.write_text(json.dumps(data, separators=(",", ":")), encoding="utf-8", newline="\n")


def base(theme):
    p = Part(3)
    p.add((0, 6.5, 0), (26, 11, 16), "plate")
    p.add((0, 1.2, 0), (29, 2.4, 19), "plate", trim=True)
    p.add((0, 11.8, 0), (28, 2.2, 18), "plate", trim=True)
    p.add((0, 12.95, 0), (23, 0.3, 13), "ember", sides=("up",))                          # 열면 보이는 빛
    for z in (-1, 1): p.mirror((12.6, 6.6, z * 7.6), (4, 11.4, 4), "brass")
    for z in (-1, 1): p.mirror((13, 1, z * 8.2), (4.6, 2, 4.6), "brass")
    p.mirror((6.6, 6.6, -8.4), (2.4, 8.8, 1), "brass"); p.mirror((14, 7.4, 0), (1, 4, 6), "brass")
    p.add((0, 7.4, -8.5), (8, 7, 1.4), "brass"); p.add((0, 7.4, -9.2), (5, 4.6, 1), "ember")
    if theme == "ash":                                                                   # 금 간 돌판과 타다 남은 못
        for x, a in ((-9.4, 22.5), (9.4, -22.5)): p.add((x, 6.5, -8.3), (0.9, 7, 0.6), "ember", ("z", a, (x, 6.5, -8)))
        p.mirror((15, 11, -6), (2, 5, 2), "char", ("z", -22.5)); p.mirror((15, 11, 6), (2, 4, 2), "char", ("z", -22.5))
    elif theme == "frost":
        for x, z, h, a in ((13.5, -8.5, 8, -22.5), (15, -5, 5, -45), (11, -9.6, 5, 22.5), (14.5, 8, 7, -22.5)):
            p.mirror((x, h / 2 + 0.5, z), (2.2, h, 2.2), "ember", ("z", a))
        for x, h in ((-10, 4), (-4, 3), (3, 5), (9, 3.4)): p.add((x, 10.8 - h / 2, -9), (1.2, h, 1.2), "ember")  # 고드름
    elif theme == "ember":
        p.mirror((14.5, 6, -9), (2.2, 8, 2.2), "horn", ("x", 22.5)); p.mirror((14.5, 13, -5.8), (1.4, 5, 1.4), "horn", ("x", 45))
        for x in (-9.6, 9.6): p.add((x, 6.4, -8.3), (2, 6, 0.6), "ember")
        p.mirror((14.2, 5, 2), (0.8, 5, 1.4), "ember"); p.mirror((14.2, 5, -2), (0.8, 5, 1.4), "ember")
    elif theme == "tide":                                                                 # 따개비와 걸린 닻
        for x, y, w in ((-10.4, 9.4, 3.4), (-8, 6.6, 2.4), (-11.4, 5.6, 2.2)): p.add((x, y, -8.8), (w, w, 1.6), "horn"); p.add((x, y, -9.7), (w * 0.5, w * 0.5, 0.3), "char")
        p.add((10.2, 6.6, -8.9), (1.4, 8, 1), "char"); p.add((10.2, 3.4, -8.9), (6, 1.4, 1), "char"); p.add((10.2, 9.4, -8.9), (4, 1.2, 1), "char")
        p.mirror((14.2, 5, 0), (0.8, 5, 5), "ember")
    elif theme == "dragon":                                                               # 상자를 움켜쥔 용 발톱
        for x in (-10.4, -7.8, 7.8, 10.4): p.add((x, 9, -9), (1.8, 7, 1.8), "horn"); p.add((x, 4.6, -9.4), (1.2, 3, 1.2), "horn")
        p.mirror((14.2, 6, 0), (0.8, 5, 8), "ember"); p.mirror((14.6, 8, -5), (1.4, 5, 1.8), "horn"); p.mirror((14.6, 8, 5), (1.4, 5, 1.8), "horn")
    elif theme == "sun":                                                                  # 양옆의 청록 기둥과 뱀 무늬
        for x in (-10, 10):
            p.add((x, 6.6, -8.8), (3, 9, 1), "horn"); p.add((x, 10.6, -9), (4, 1.4, 1.2), "brass"); p.add((x, 2.8, -9), (4, 1.4, 1.2), "brass")
        p.mirror((14, 6, 0), (0.8, 6, 6), "ember"); p.mirror((14.2, 6, 0), (0.8, 2, 10), "brass")
    elif theme == "moon":                                                                 # 매듭과 꽃송이
        for x, y in ((-10, 9), (10.4, 5)):
            p.add((x, y, -8.8), (5, 1.8, 1), "horn"); p.add((x, y, -8.9), (1.8, 5, 1), "horn"); p.add((x, y, -9.4), (1.6, 1.6, 1), "brass")
        p.mirror((14, 6, 0), (0.8, 6, 6), "ember")
    else:
        p.add((-7, 9, -8.9), (11, 6, 0.8), "cloth", fray=True); p.add((10, 10, -9.1), (7, 5, 0.8), "cloth", fray=True)
        p.mirror((14.4, 8, 0), (0.8, 8, 12), "cloth")
        for x, z, a in ((-14, -9, 22.5), (13, -10, -22.5), (15, 7, -45)): p.add((x, 3, z), (2.4, 7, 2.4), "horn", ("z", a))  # 뿌리
        p.add((9.6, 5, -9.2), (1.4, 4, 1.4), "horn"); p.add((9.6, 7.4, -9.2), (4.2, 1.8, 4.2), "ember")          # 빛나는 버섯
        p.add((6.6, 3.4, -9.6), (1, 2.6, 1), "horn"); p.add((6.6, 5, -9.6), (3, 1.4, 3), "ember")
    return p


def lid(theme):
    p = Part(4)
    for y, w, d, h in ((14.4, 28, 18, 2.8), (17, 25, 14.6, 2.6), (19.2, 21, 10, 2)): p.add((0, y, 0), (w, h, d), "plate", trim=y < 19)
    p.add((0, 12.95, 0), (23, 0.3, 13), "char", sides=("down",))
    p.mirror((6.6, 17, 0), (2.6, 7.6, 15.4), "brass"); p.mirror((6.6, 14.5, 0), (2.7, 3.2, 18.8), "brass")
    for z in (-1, 1): p.mirror((13, 14.5, z * 8), (4, 3.4, 4), "brass")
    p.add((0, 13.6, -9.3), (4.6, 5, 1.6), "brass"); p.add((0, 13.4, -10), (2.2, 2.6, 0.8), "ember")
    if theme == "ash":
        for x, z, h, a in ((-10, 2, 5, 22.5), (10.5, -2, 6, -22.5), (0, 3, 5, 0), (3, -2, 3.6, -22.5), (-3, -1, 4, 22.5)):
            p.add((x, 19 + h / 2, z), (2.2, h, 2.2), "char", ("z", a)); p.add((x, 19.4, z), (2.8, 1, 2.8), "ember", ("z", a))
    elif theme == "frost":
        for x, z, h, w, a in ((0, 1, 11, 3.4, 0), (-3.6, 0, 8, 2.6, 22.5), (3.8, 1.6, 7.4, 2.6, -22.5), (-6.6, 2, 5, 2, 45), (6.8, -1, 5, 2, -45), (1.4, -3.2, 5, 2, 0)):
            p.add((x, 19.6 + h / 2, z), (w, h, w), "ember", ("z", a) if a else ("y", 45))
        p.mirror((11, 16.8, 0), (4, 1.2, 14), "brass")
    elif theme == "ember":
        for s in (1, -1):                                                                # 휘어 오르는 뿔
            p.add((s * 13, 19, 0), (3.6, 7, 3.6), "horn", ("z", -s * 45, (s * 11, 16, 0)))
            p.add((s * 17.4, 22.5, 0), (2.6, 7, 2.6), "horn", ("z", -s * 22.5))
            p.add((s * 19, 28.4, 0), (1.6, 5, 1.6), "ember")
        for x, h in ((-5, 4), (0, 7), (5, 4)): p.add((x, 19.6 + h / 2, 0), (1.8, h, 1.8), "brass"); p.add((x, 20.4 + h, 0), (1, 2, 1), "ember")
        p.mirror((11.4, 17, 0), (1, 3.4, 11), "ember")
    elif theme == "tide":                                                                 # 뚜껑에 앉은 게와 조개
        p.add((0, 21.6, 0), (8, 3, 6), "brass"); p.mirror((1.6, 24, -2), (1, 2.4, 1), "brass"); p.mirror((1.6, 25.6, -2), (1.8, 1.8, 1.8), "ember")
        p.mirror((6, 22.4, -3.4), (3.4, 3, 4), "brass"); p.mirror((5.6, 20.6, 2), (4, 1.2, 1.2), "brass")
        for x, z, w in ((-10, 3, 3.6), (9.4, 4, 3), (-8, -5.4, 2.6), (11, -3, 2.4)): p.add((x, 18.8, z), (w, w * 0.8, w), "horn")
    elif theme == "dragon":                                                               # 뚜껑에 얹은 용 머리뼈와 뒤로 휜 뿔
        p.add((0, 22.4, 1), (11, 5, 8), "horn"); p.add((0, 21.6, -5.4), (7, 3.4, 5), "horn"); p.mirror((3, 23, -3.2), (2.8, 2, 0.8), "ember"); p.mirror((1.6, 22.4, -8), (1.2, 1, 0.5), "char")
        p.mirror((2.8, 19.6, -7), (1.1, 2, 1.1), "horn")
        for s in (1, -1): p.add((s * 7.4, 25.4, 3), (2.8, 7, 2.8), "horn", ("z", -s * 45, (s * 5.4, 23.6, 3))); p.add((s * 11.4, 28.8, 3), (2, 6, 2), "horn", ("z", -s * 22.5)); p.add((s * 12.6, 32, 3), (1.2, 2, 1.2), "ember")
        for x in (-2, 2): p.add((x, 26, 3), (1.2, 3.4, 2), "plate")
    elif theme == "sun":                                                                  # 떠오르는 해와 고개 든 뱀 두 마리
        for y, w in ((21, 9), (23.4, 11), (25.8, 9), (27.8, 5)): p.add((0, y, 0), (w, 2.4, 2.4), "brass"); p.add((0, y, -0.6), (w * 0.62, 2.4, 2.2), "ember")
        for x, y, a in ((-7.4, 24, 45), (7.4, 24, -45), (-6, 28.4, 22.5), (6, 28.4, -22.5), (0, 30.6, 0)): p.add((x, y, 0), (1.6, 4, 1.6), "ember", ("z", a, (x, y, 0)))
        for s in (1, -1): p.add((s * 11, 20.4, -2), (2.6, 7, 2.6), "horn"); p.add((s * 11, 24.6, -3.2), (3.4, 2.4, 5), "horn"); p.add((s * 11, 25, -5.8), (2.2, 0.8, 0.5), "ember"); p.add((s * 11, 21.6, -2), (6, 4, 1), "brass")
    elif theme == "moon":                                                                 # 초승달과 내려앉은 꽃잎
        for x, y, h in ((-1.6, 22, 3), (-4, 24.4, 4), (-4.6, 27.6, 4.4), (-3.4, 30.8, 3.4), (-0.6, 32.6, 2.4), (1.4, 21.4, 2)): p.add((x, y, 0), (3.2, h, 2.4), "ember")
        p.mirror((9, 18.6, 3), (5, 1.2, 5), "horn"); p.add((8, 19, -5), (3.4, 1.2, 3.4), "horn"); p.add((-7, 20.6, -2), (3, 1.2, 3), "horn")
        p.mirror((11, 16.6, 0), (4, 1.2, 15), "brass")
    else:
        p.add((-5, 20.6, 1), (13, 1.4, 11), "cloth"); p.add((-9, 18, -7.4), (9, 5, 0.8), "cloth", fray=True); p.add((9, 18.5, 2), (8, 1.4, 13), "cloth")
        p.add((5, 24, 1), (2, 7, 2), "horn", ("z", -22.5)); p.add((9.6, 28.4, 1), (6, 4, 6), "cloth"); p.add((6.4, 27, 2), (4.6, 3, 4.6), "cloth")   # 뚜껑에 자란 어린나무
        for x, z, h, w in ((-7, 2, 3.6, 5), (-3, -2, 2.4, 3.4)): p.add((x, 21 + h / 2, z), (1.4, h, 1.4), "horn"); p.add((x, 21.8 + h, z), (w, 1.8, w), "ember")
    return p


# ── 줄행랑 궤짝: 붉은 옻칠에 자개를 박은 궤짝. 눈과 이, 다리가 있다 ──

LACQUER = dict(plate=[(58, 12, 18), (94, 20, 26), (134, 32, 34), (172, 50, 44), (212, 84, 64)], brass=[(104, 62, 16), (160, 104, 26), (214, 156, 44), (246, 204, 84), (255, 240, 164)],
               ember=[(70, 150, 160), (120, 200, 200), (176, 232, 222), (226, 240, 250), (255, 250, 255)], horn=[(196, 184, 164), (220, 210, 190), (238, 230, 214), (248, 244, 232), (255, 255, 250)],
               cloth=[(140, 36, 60), (184, 56, 80), (220, 84, 104), (240, 124, 138), (252, 170, 176)], char=[(20, 10, 14), (30, 16, 20), (44, 24, 28), (62, 36, 38)], leather=[(52, 28, 22), (78, 44, 32), (108, 64, 44), (140, 88, 60)])


def run_base():
    p = Part(11)
    p.add((0, 7, 0), (24, 11, 16), "plate")
    p.add((0, 2.2, 0), (26, 2.4, 18), "brass")
    for z in (-1, 1): p.mirror((12, 7, z * 8), (2.6, 11.4, 2.6), "brass")
    p.add((0, 12.6, 0), (21, 0.4, 13), "brass", sides=("up",))                            # 가득 찬 금화
    for x, z, w in ((-6, 1, 5), (1, 3, 6), (6.4, 0, 4.4), (-1.4, -2.6, 4)): p.add((x, 13.2, z), (w, 1.2, w), "brass")
    for i, x in enumerate((-9, -5.4, -1.8, 1.8, 5.4, 9)): p.add((x, 13 + i % 2 * 0.4, -7.6), (2, 2.2, 1.4), "horn")   # 아랫니
    p.add((3.4, 11.4, -9.2), (5, 1, 4), "cloth", ("x", -22.5)); p.add((3.4, 9, -10.2), (4.4, 4, 0.8), "cloth")       # 늘어진 혀
    for x, y in ((-7, 7.4), (8.6, 6)):                                                    # 자개 꽃
        p.add((x, y, -8.2), (4.4, 1.4, 0.6), "ember"); p.add((x, y, -8.25), (1.4, 4.4, 0.6), "ember"); p.add((x, y, -8.4), (1.3, 1.3, 0.7), "brass")
    p.mirror((12.2, 7, 0), (0.7, 1.6, 7), "ember"); p.mirror((12.25, 7, 0), (0.7, 6, 1.6), "ember")
    return p


def run_lid():
    p = Part(12)
    for y, w, d, h in ((14.4, 25, 17, 2.8), (17, 22, 13.6, 2.6), (19.2, 17, 9, 2)): p.add((0, y, 0), (w, h, d), "plate")
    p.add((0, 12.95, 0), (21, 0.3, 13), "char", sides=("down",))
    p.mirror((7.4, 16.8, 0), (2.4, 7.4, 14.2), "brass"); p.add((0, 13.6, 0), (26, 1.4, 18), "brass")
    for x in (-7.2, -3.6, 0, 3.6, 7.2): p.add((x, 12.4, -8), (2, 2.4, 1.4), "horn")                                   # 윗니
    p.mirror((4.2, 18.4, -7.4), (6.4, 6.4, 3), "horn"); p.mirror((3.6, 18, -9), (2.6, 3, 0.6), "char"); p.mirror((3, 18.9, -9.4), (0.9, 0.9, 0.3), "horn")
    p.mirror((4.6, 22.6, -7.6), (6, 1.3, 2), "char", ("z", -22.5))                        # 겁먹은 눈썹
    p.add((0, 20.6, 2), (4, 1, 4), "ember"); p.add((0, 21.2, 2), (1.8, 0.8, 1.8), "brass")
    return p


def run_leg():
    """다리 하나. 엉덩이(모델 가운데)를 축으로 흔든다"""
    p = Part(13)
    p.add((0, 11, DEPTH / 2), (3, 5, 3), "leather"); p.add((0, 7.6, DEPTH / 2), (3.8, 2.4, 3.8), "brass")
    p.add((0, 5.6, DEPTH / 2 - 1.4), (5, 3, 7.6), "plate"); p.add((0, 6.2, DEPTH / 2 - 5.6), (3, 2.4, 1.4), "brass")
    return p


def runaway():
    with colors(**LACQUER): (b, bt), (l, lt), (g, gt) = (f().export(f"runaway_{n}") for f, n in ((run_base, "base"), (run_lid, "lid"), (run_leg, "leg")))
    sheet = Image.new("RGB", (1200, 380))
    for i, (yaw, a) in enumerate(((212, 0), (200, 35), (30, 0))):
        r, q = gs.rot(18, yaw, 0), list(quads(b, bt, 0)) + list(quads(l, lt, a))
        for x in (-6, 6):
            q += [(o + np.array([x, -11, -DEPTH / 2]), u, v, im, e) for o, u, v, im, e in quads(g, gt, 14 if x > 0 else -14)]
        sheet.paste(gs.render(q, r, r @ np.array([0, -4, -9.0]), (400, 380), 8), (400 * i, 0))
    sheet.save(ROOT / "build/runaway.png")


# ── 미리보기 ──

def quads(elements, tex, angle, lift=0.0):
    """gen_greatsword.render 가 받는 면 목록. angle 은 경첩을 축으로 연 각도"""
    a = math.radians(angle)
    M = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    img = np.asarray(tex.convert("RGBA"))
    H, W = img.shape[:2]
    for e in elements:
        R, o = np.eye(3), np.zeros(3)
        if t := e.get("rotation"):
            R, o = el.zyx([t["angle"] if ax == t["axis"] else 0 for ax in "xyz"]), np.array(t["origin"], float)
        for side, f in e["faces"].items():
            q, qa, qb = (M @ (R @ (np.array([(e["from"], e["to"])[k[i]][i] for i in range(3)], float) - o) + o - 8) for k in gs.CORNERS[side])
            u0, v0, u1, v1 = f["uv"]
            im = img[round(v0 * H / 16):max(round(v1 * H / 16), round(v0 * H / 16) + 1), round(u0 * W / 16):max(round(u1 * W / 16), round(u0 * W / 16) + 1)]
            yield q, qa - q, qb - q, im, "light_emission" in e


def main():
    rows = []
    for theme, ramps in THEMES.items():
        with colors(**ramps):
            b, l = base(theme).export(f"{theme}_base"), lid(theme).export(f"{theme}_lid")
        r = gs.rot(24, 212, 0)
        rows.append([gs.render(list(quads(*b, 0)) + list(quads(*l, a)), r, r @ np.array([0, 2, 9.0]), (400, 380), 8) for a in (0, 105)])
    sheet = Image.new("RGB", (400 * len(rows), 760))
    for i, (closed, opened) in enumerate(rows): sheet.paste(closed, (400 * i, 0)); sheet.paste(opened, (400 * i, 380))
    sheet.save(ROOT / "build/chests_preview.png")
    runaway()
    print(f"보상 상자 {len(rows)}종, 줄행랑 궤짝 -> packs/rpg\n미리보기: build/chests_preview.png, build/runaway.png")


if __name__ == "__main__":
    main()
