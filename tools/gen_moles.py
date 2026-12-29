"""밭두더지 모델을 packs/rpg 에 생성한다 (Moles.java). 농부의 밀짚모자를 훔쳐 쓴 두더지와 흙더미.

사용법 (MNSEVER 폴더에서):  python tools/gen_moles.py
출력: items·models·textures 의 mole/{up,hit,mound}   미리보기: build/moles.png
좌표는 gen_chests.py 와 같다: 앞 = -Z, 바닥은 모델 가운데의 13px 아래. Moles.java 의 LIFT 와 같아야 한다.
"""
import numpy as np
from PIL import Image

import gen_chests as gc
import gen_greatsword as gs

FUR = dict(plate=[(38, 28, 34), (62, 46, 50), (88, 66, 66), (118, 92, 86), (156, 128, 114)], cloth=[(150, 74, 78), (196, 106, 104), (226, 142, 132), (246, 178, 160), (255, 214, 196)],
           ember=[(120, 14, 20), (170, 24, 26), (208, 40, 34), (232, 70, 52), (248, 112, 84)],
           brass=[(120, 84, 34), (168, 124, 52), (206, 164, 78), (234, 202, 116), (250, 230, 164)], leather=[(58, 38, 26), (82, 56, 38), (108, 76, 50), (134, 98, 66), (160, 122, 86)],
           horn=[(196, 178, 150), (220, 206, 180), (238, 228, 208), (248, 242, 228), (255, 252, 244)])
EYES = dict(FUR, leather=[(14, 10, 14), (18, 13, 18), (24, 17, 22), (32, 24, 30), (44, 34, 40)])    # 숯 재질에는 불씨 금이 있어 눈은 가죽을 검게 칠한다
Z = gc.DEPTH / 2                                       # add 의 z 는 상자 가운데가 0 이라, 이만큼 밀어야 모델 한가운데


def add(p, x, y, z, size, mat, tilt=None, both=False, **kw):
    (p.mirror if both else p.add)((x, y, z + Z), size, mat, tilt, **kw)


def mole(hit):
    p = gc.Part(21)
    add(p, 0, 3, 0, (10, 6, 9), "plate"); add(p, 0, 8, 0, (9, 5, 8), "plate"); add(p, 0, 11.4, 0, (7, 2, 6), "plate")
    add(p, 0, 3.6, -4.3, (6, 5, 0.6), "horn")                                                                 # 배
    add(p, 0, 7.4, -4.8, (4.6, 3, 2.4), "plate"); add(p, 0, 8.2, -6.4, (3, 2.4, 1.6), "cloth")                    # 주둥이와 코
    add(p, 0.7, 5.7, -5, (1, 1.5, 0.6), "horn"); add(p, -0.7, 5.7, -5, (1, 1.5, 0.6), "horn")                    # 앞니
    if hit:                                                                                               # 가위표 눈, 늘어진 혀와 팔
        for s in (1, -1):
            for a in (45, -45): add(p, s * 2.9, 9.9, -4.2, (0.7, 2.8, 0.5), "leather", ("z", a, (s * 2.9, 9.9, Z - 4.2)))
        add(p, 1.4, 4.6, -5.4, (2, 2.4, 0.6), "cloth")
        add(p, 6, 3.4, -1.4, (2.4, 5, 3.4), "plate", both=True); add(p, 6.2, 0.9, -2, (3.4, 1.6, 4.4), "cloth", both=True)
    else:
        add(p, 2.8, 9.8, -4.2, (1.4, 1.6, 0.5), "leather", both=True); add(p, 2.5, 10.2, -4.5, (0.5, 0.5, 0.3), "horn", both=True)
        add(p, 6, 6.4, -2, (2.4, 4.4, 3), "plate", ("z", 22.5), both=True); add(p, 6.8, 9.2, -3, (4, 3.4, 1.6), "cloth", both=True)   # 번쩍 든 앞발
        for x in (5.4, 6.8, 8.2): add(p, x, 11.4, -3, (0.8, 1.6, 0.8), "horn", both=True)
    top, lean = (13.4, 22.5) if hit else (12.6, 0)
    for y, w, h, mat in ((0, 13, 0.9, "brass"), (1.6, 7.4, 2.4, "brass"), (1, 8, 1.4, "ember"), (3.2, 5, 1, "brass")):       # 밀짚모자
        add(p, 0, top + y, 0.6, (w, h, w), mat, ("z", lean, (0, top, Z)) if lean else None)
    return p


def mound():
    p = gc.Part(22)
    add(p, 0, 0.6, 0, (15, 1.2, 15), "leather", ("y", 22.5)); add(p, 0, 0.8, 0, (14.4, 1.6, 14.4), "leather")
    for x, z, w, h, a in ((6, -5, 4, 3, 22.5), (-6.4, -4, 3.6, 2.6, -22.5), (6.6, 4, 4, 3.4, 45), (-6, 5.4, 4.6, 3, 0), (0, 7, 5, 3.6, 22.5), (-0.6, -7, 3.4, 2, -22.5)):
        add(p, x, h / 2, z, (w, h, w), "leather", ("y", a))
    add(p, 0, 1.7, 0, (10, 0.3, 10), "plate", sides=("up",))
    return p


if __name__ == "__main__":
    with gc.colors(**EYES): (u, ut), (h, ht) = mole(False).export("up", "mole"), mole(True).export("hit", "mole")
    with gc.colors(**FUR): m, mt = mound().export("mound", "mole")
    sheet = Image.new("RGB", (1200, 420))
    for i, (q, yaw) in enumerate(((((u, ut), (m, mt)), 205), (((h, ht), (m, mt)), 205), (((u, ut),), 40))):
        r = gs.rot(18, yaw, 0)
        sheet.paste(gs.render([f for e, t in q for f in gc.quads(e, t, 0)], r, r @ np.array([0, 5, 0.0]), (400, 420), 14), (400 * i, 0))
    sheet.save(gc.ROOT / "build/moles.png")
    print("밭두더지 생성")
