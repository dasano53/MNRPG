"""이끼 숲길(Lv.17) 모델 생성기: 이끼 석상병, 갓버섯 정령. 동작은 gen_blossom.py 의 biped 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_moss.py [--preview]
출력: models/boss/jhmob_{moss_guard,spore}.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/moss_mobs.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점.
"""
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import biped
from gen_chests import colors
from gen_fx_models import ROOT, SERVER, ZERO

STONE = [(52, 58, 54), (78, 86, 80), (108, 116, 106), (140, 148, 134), (178, 184, 166)]
MOSS = [(40, 62, 26), (60, 90, 34), (86, 122, 46), (116, 154, 62), (154, 190, 88)]
GUARD = dict(plate=STONE, cloth=MOSS, leather=STONE[:4], horn=[(96, 84, 60), (132, 118, 86), (168, 154, 116), (202, 190, 150), (232, 224, 190)], brass=[(62, 56, 36), (98, 88, 48), (138, 124, 64), (178, 162, 88), (214, 200, 124)],
             char=[(22, 28, 24), (32, 40, 34), (46, 54, 46), (64, 72, 62)], ember=[(60, 140, 50), (96, 190, 70), (146, 228, 104), (200, 250, 160), (240, 255, 220)])
SPORE = dict(plate=[(110, 44, 120), (150, 66, 156), (186, 96, 188), (214, 136, 212), (238, 186, 232)], cloth=[(150, 134, 112), (184, 168, 142), (212, 198, 172), (234, 224, 202), (250, 244, 228)], horn=[(196, 170, 200), (218, 196, 220), (236, 220, 236), (248, 238, 248), (255, 252, 255)],
             leather=[(92, 74, 60), (122, 100, 80), (154, 130, 104), (186, 162, 132)], brass=MOSS, char=[(40, 26, 46), (56, 38, 62), (76, 54, 82), (98, 74, 104)], ember=[(200, 110, 30), (236, 156, 50), (252, 200, 92), (255, 230, 150), (255, 250, 215)])


def legs(m, root, mat, boot, w, x, y):
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"legu_{side}", (s * x, y, 0), parent=root); m.box(u, (s * x, y * 0.74, 0), (w, y * 0.56, w + 0.6), mat)
        lo = m.bone(f"legl_{side}", (s * x, y / 2, 0), parent=u); m.box(lo, (s * x, y * 0.28, 0), (w * 0.9, y * 0.5, w), mat); m.box(lo, (s * x, 1.1, -0.8), (w + 1, 2.2, w + 2.6), boot)


def guard():
    """거인을 모시던 병사의 석상. 투구와 어깨에 이끼와 풀이 자랐고, 깨진 가슴 틈으로 초록빛이 샌다"""
    m = el.Painted("jhmob_moss_guard", el.BOSS, seed=140)
    root = m.bone("root"); waist = m.bone("waist", (0, 13, 0), parent=root)
    m.box(waist, (0, 14, 0), (10, 4, 7), "plate"); m.box(waist, (0, 12, -3.4), (5.4, 6, 1.2), "leather"); m.box(waist, (0, 12, 3.4), (7, 6, 1), "cloth", fray=True); m.box(waist, (0, 16, 0), (11, 1.4, 7.8), "brass")
    chest = m.bone("chest", (0, 16.6, 0), parent=waist)
    m.box(chest, (0, 21.4, 0), (13, 9.6, 8), "plate"); m.box(chest, (0, 26.6, 0.4), (15, 2, 8.8), "leather"); m.box(chest, (1.4, 21.6, -4.2), (1.4, 6, 0.6), "ember"); m.box(chest, (-0.4, 19.6, -4.2), (2.4, 1.2, 0.6), "ember"); m.box(chest, (3, 23.4, -4.2), (2, 1.2, 0.6), "ember")
    m.box(chest, (-3.6, 28, 1), (7.4, 1.4, 7.6), "cloth"); m.box(chest, (-6.6, 24, 0), (0.8, 6, 6), "cloth", fray=True)
    head = m.bone("head", (0, 27, -0.6), parent=chest)
    m.box(head, (0, 31, -0.6), (8.4, 8, 8.4), "plate"); m.box(head, (0, 31.4, -5), (6.4, 1.8, 0.6), "char"); m.box(head, (0, 28.6, -5), (1.6, 3.6, 0.8), "leather"); m.box(head, (0, 35.6, -0.6), (9.4, 1.6, 9.4), "leather")
    for s in (1, -1): m.box(head, (s * 1.9, 31.4, -5.3), (1.7, 1.1, 0.4), "ember"); m.box(head, (s * 4.8, 30, -0.6), (1, 6, 5), "leather")
    m.box(head, (1, 37, 0.4), (7, 1.8, 6.6), "cloth"); m.box(head, (0, 38.6, 1.4), (2, 3, 2), "cloth"); m.box(head, (2.4, 39.4, -0.4), (0.8, 4, 0.8), "cloth"); m.box(head, (2.4, 41.8, -0.4), (2.2, 1.6, 2.2), "horn")   # 정수리의 풀꽃
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 7.4, 25, 0), parent=chest); m.box(up, (s * 8.8, 25.4, 0), (6, 4.6, 7.4), "leather"); m.box(up, (s * 8.6, 21, 0), (4.4, 6.4, 5), "plate")
        if s < 0: m.box(up, (-8.8, 28.2, 0), (5.4, 1.2, 6.4), "cloth"); m.box(up, (-11.4, 24, 0), (0.8, 5, 5), "cloth", fray=True)
        fo = m.bone(f"armf_{side}", (s * 8.6, 17.8, 0), parent=up); m.box(fo, (s * 8.6, 14.6, 0), (4.8, 6.4, 5.4), "plate"); m.box(fo, (s * 8.6, 10.8, 0), (4, 2.6, 4.6), "leather")
        if s > 0:                                                                                                          # 돌망치
            w = m.bone("weapon", (8.6, 10.8, 0), parent=fo); m.box(w, (8.6, 16, 0), (1.8, 24, 1.8), "horn"); m.box(w, (8.6, 28, 0), (6.4, 6.6, 11), "plate"); m.box(w, (8.6, 28, -6), (7, 5, 1.4), "leather"); m.box(w, (8.6, 28, 6), (7, 5, 1.4), "leather"); m.box(w, (8.6, 31.8, 1), (5.4, 1.2, 7), "cloth")
        else:                                                                                                              # 금 간 방패
            sh = m.bone("shield", (-10.8, 14, 0), (0, 0, 0), fo); m.box(sh, (-12, 14.4, 0), (1.8, 14, 10.4), "plate"); m.box(sh, (-13.2, 14.4, 0), (0.9, 10, 1.6), "brass"); m.box(sh, (-13.2, 15.6, 0), (0.9, 1.6, 7), "brass"); m.box(sh, (-13.1, 19.4, 2.4), (0.9, 3.6, 4.6), "cloth", fray=True)
    legs(m, root, "plate", "leather", 4.6, 3, 13)
    biped(m, {"root": {"p": ZERO}, "chest": (-6, 0, 0), "head": (5, 0, 0), "armu_r": (18, 0, 8), "armf_r": (44, 0, 0), "weapon": (-70, 0, 0), "armu_l": (26, 0, -8), "armf_l": (34, 0, 0),
              "legu_r": (4, 0, 4), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -4), "legl_l": (-4, 0, 0)})
    return m


def spore():
    """커다란 갓을 쓴 버섯 정령. 갓 밑에서 홀씨가 빛나고 두 팔은 뿌리로 엮였다"""
    m = el.Painted("jhmob_spore", el.BOSS, seed=141)
    root = m.bone("root"); waist = m.bone("waist", (0, 7, 0), parent=root)
    m.box(waist, (0, 8.6, 0), (9.6, 4.4, 8.6), "cloth"); m.box(waist, (0, 6.6, 0), (10.6, 2.4, 9.6), "brass", fray=True)
    chest = m.bone("chest", (0, 10, 0), parent=waist); m.box(chest, (0, 14, 0), (8.4, 9, 7.4), "cloth"); m.box(chest, (0, 17.6, 0), (12, 1.2, 11), "horn", fray=True)       # 턱받이
    head = m.bone("head", (0, 18, 0), parent=chest); m.box(head, (0, 20.6, 0), (7.4, 5.6, 6.6), "cloth")
    for s in (1, -1): m.box(head, (s * 1.9, 21, -3.5), (1.7, 2.4, 0.5), "char"); m.box(head, (s * 1.9, 21.5, -3.8), (0.8, 0.8, 0.4), "ember")
    m.box(head, (0, 18.9, -3.5), (2, 0.8, 0.5), "char")
    cap = m.bone("hat", (0, 23, 0), (-5, 0, 5), head)
    m.box(cap, (0, 23.6, 0), (15, 1.4, 15), "horn"); m.box(cap, (0, 25.4, 0), (20, 2.8, 20), "plate"); m.box(cap, (0, 28.2, 0), (16.4, 3, 16.4), "plate"); m.box(cap, (0, 30.8, 0), (11, 2.4, 11), "plate"); m.box(cap, (0, 32.6, 0), (6, 1.6, 6), "plate")
    for x, y, z, r in ((-6, 30, -4.6, 3.6), (4.6, 30, -5.6, 2.8), (6.2, 29.8, 4, 3.8), (-3, 32.2, 3, 3), (1.6, 33.4, -1, 2.4), (-8.8, 26.6, 5, 2.8), (7.6, 27, -7.2, 2.6), (-3.4, 26.6, -9, 3)): m.box(cap, (x, y, z), (r, 1.4, r), "horn")
    for i in range(6): m.box(cap, ((-6, 0, 6)[i % 3], 22, -5.4 if i < 3 else 5.4), (1, 2, 1), "ember")                         # 갓 밑의 홀씨
    baby = m.bone("baby", (3.6, 12, 4), (30, 0, -20), chest); m.box(baby, (3.6, 14, 6), (1.8, 4.6, 1.8), "cloth"); m.box(baby, (3.6, 16.8, 6), (5.2, 1.8, 5.2), "plate"); m.box(baby, (3.6, 18.2, 6), (3, 1.2, 3), "plate")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 4.8, 16, 0), parent=chest); m.box(up, (s * 5.8, 13, 0), (2.4, 6, 2.6), "leather")
        fo = m.bone(f"armf_{side}", (s * 5.8, 10.4, 0), parent=up); m.box(fo, (s * 5.8, 7.8, 0), (3, 5.2, 3.2), "leather"); m.box(fo, (s * 5.8, 9.6, 0), (3.8, 1.4, 4), "brass")
        for k in (-1, 0, 1): m.box(fo, (s * 5.8 + k * 1.2, 4.6, -0.6), (0.8, 2.6, 0.9), "leather")
    m.bone("weapon", (5.8, 5, 0), parent="armf_r"); legs(m, root, "leather", "brass", 3.4, 2.6, 7)
    biped(m, {"root": {"p": ZERO}, "chest": (-6, 0, 0), "head": (4, 0, 0), "armu_r": (34, 0, 14), "armf_r": (24, 0, 0), "weapon": ZERO, "armu_l": (34, 0, -14), "armf_l": (24, 0, 0),
              "legu_r": (2, 0, 4), "legl_r": (-4, 0, 0), "legu_l": (-2, 0, -4), "legl_l": (-4, 0, 0)})
    return m


def main():
    made = []
    for ramps, make in ((GUARD, guard), (SPORE, spore)):
        with colors(**ramps): made.append(make())
    for m in made:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" in sys.argv:
        el.strip(ROOT / "build/moss_mobs.png", [el.shot(m, n, t, y, 10, (320, 400), 7, 20) for m in made for n, t, y in (("idle", 0, 180), ("idle", 0, 215), ("walk", 0, 215), ("attack", 0.2, 215))])


if __name__ == "__main__":
    main()
