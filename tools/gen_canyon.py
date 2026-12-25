"""붉은 협곡 모델 생성기: 붉은비늘 창병·해그늘 전갈·황금가면 근위병, 해무덤의 보스 '해무리 뱀왕 사르한' 1·2단계, 햇빛 이펙트 4종.
칠하는 법과 이펙트 뼈대는 gen_ember_lord.py, 몬스터의 동작은 gen_blossom.py 의 biped 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_canyon.py [--preview]
출력: models/boss/jhmob_{scale,scorpion,mask}.bbmodel, jhboss_serpent{,2}.bbmodel, models/fx/jhfx_sun_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/canyon_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 공격 동작의 타격 시각(HIT)은 dungeons.yml 의 sun_serpent windup 과 같아야 한다.
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import biped
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.2, "fissure": 1.1, "ring": 1.3, "swords": 1.5, "gaze": 2.2}
SUN = THEMES["sun"]["ember"]
GOLD = THEMES["sun"]["brass"]
STONE = THEMES["sun"]["plate"]
BONE = [(118, 98, 74), (160, 138, 106), (200, 180, 144), (230, 214, 180), (250, 242, 218)]
TEAL = [(12, 52, 60), (18, 80, 86), (30, 116, 116), (60, 158, 148), (118, 204, 182), (186, 236, 212)]
LINEN = [(120, 98, 70), (152, 128, 94), (186, 162, 122), (212, 192, 152), (232, 216, 182), (248, 238, 212)]
SHADE = [(28, 16, 18), (44, 26, 28), (66, 40, 38), (92, 60, 52)]
SCALE = dict(leather=[(94, 24, 22), (142, 42, 30), (190, 72, 42), (228, 122, 70)], plate=GOLD, brass=GOLD, horn=BONE, cloth=TEAL, char=SHADE, ember=SUN)
SCORPION = dict(plate=[(34, 20, 34), (58, 32, 50), (90, 48, 66), (130, 72, 82), (184, 116, 108)], leather=[(60, 34, 48), (92, 54, 64), (132, 82, 82), (178, 122, 106)], brass=GOLD, horn=BONE, cloth=TEAL, char=SHADE, ember=SUN)
MASK = dict(cloth=LINEN, plate=STONE, brass=GOLD, horn=GOLD, leather=TEAL[:4], char=SHADE, ember=SUN)
SERPENT = dict(leather=[(86, 20, 26), (132, 34, 32), (180, 60, 40), (220, 104, 60)], horn=[(150, 104, 54), (190, 144, 80), (222, 184, 116), (244, 218, 158), (255, 242, 204)],
               plate=STONE, brass=GOLD, cloth=TEAL, char=SHADE, ember=SUN)


def disc(m, bone, c, r, mat="brass", thick=1.6, core="ember", rays=0):
    """앞(-Z)을 보는 둥근 원반. 가로 막대를 쌓아 만든다. rays: 둘레의 햇살 수"""
    x, y, z = c
    n = max(3, round(r / 1.6))
    h = 2 * r / n
    for i in range(n):
        dy = -r + h * (i + 0.5)
        m.box(bone, (x, y + dy, z), (2 * math.sqrt(max(0.1, r * r - dy * dy)), h, thick), mat)
    if core:
        k = r * 0.62
        for w, hh in ((2 * k, k), (k, 2 * k), (1.55 * k, 1.55 * k)): m.box(bone, (x, y, z - 0.4 - 0.1 * (w < hh)), (w, hh, thick), core)
    for i in range(rays):
        a = 360 * i / rays
        b = m.bone(f"ray{i}_{bone}", (x, y, z), (0, 0, a), bone)
        ln = r * (0.62 if i % 2 == 0 else 0.4)
        m.box(b, (x, y + r + ln / 2 + 0.2, z), (r * 0.2, ln, thick * 0.8), mat); m.box(b, (x, y + r + ln + 0.4, z), (r * 0.11, ln * 0.5, thick * 0.6), core or mat)


# ── 사냥터·웨이브 몬스터 ──

def scale():
    """협곡에 사는 도마뱀 창병. 볏과 긴 꼬리, 햇살 모양 날의 창"""
    m = el.Painted("jhmob_scale", el.BOSS, seed=80)
    root = m.bone("root"); waist = m.bone("waist", (0, 13, 0), parent=root)
    m.box(waist, (0, 14.4, 0), (8.4, 4.4, 6.4), "leather"); m.box(waist, (0, 15.4, 0), (9.4, 1.8, 7.4), "brass"); m.box(waist, (0, 11, -3.4), (5.4, 6.4, 0.8), "cloth", fray=True); m.box(waist, (0, 11.4, 3.4), (5.4, 5.4, 0.8), "cloth", fray=True)
    tail = m.bone("tail", (0, 13, 3), (24, 0, 0), waist)
    m.box(tail, (0, 13, 7), (4.6, 4.6, 9), "leather"); m.box(tail, (0, 15.6, 7), (1, 1.8, 7), "horn")
    t2 = m.bone("tail2", (0, 13, 11), (-16, 0, 0), tail); m.box(t2, (0, 13, 15), (3.2, 3.2, 9), "leather"); m.box(t2, (0, 13, 21.6), (1.9, 1.9, 5), "leather"); m.box(t2, (0, 13, 19), (3.8, 3.8, 1.4), "brass")
    chest = m.bone("chest", (0, 16.8, 0), parent=waist)
    m.box(chest, (0, 20.8, 0), (10.4, 8.4, 6.6), "leather"); m.box(chest, (0, 20.4, -3.2), (6.4, 7.8, 1), "horn")
    m.box(chest, (0, 24.6, 0), (12.6, 2.2, 7.8), "brass"); m.box(chest, (0, 22.8, -3.7), (3, 3, 0.8), "ember")
    head = m.bone("head", (0, 26, -0.6), parent=chest)
    m.box(head, (0, 27, -0.6), (5, 3.4, 5), "leather"); m.box(head, (0, 30.6, -1.6), (7.6, 5.8, 7.6), "leather")
    m.box(head, (0, 30.2, -8.2), (5.4, 3, 6), "leather"); m.box(head, (0, 28.2, -7.6), (4.6, 1.2, 6), "horn"); m.box(head, (0, 31.9, -10), (3.4, 0.8, 1.6), "char")
    for s in (1, -1):
        m.box(head, (s * 3.7, 31.8, -4), (0.8, 1.9, 2.4), "ember"); m.box(head, (s * 3.9, 33.2, -3.8), (1.2, 1, 3.4), "horn")
        for z in (-9.6, -7.4): m.box(head, (s * 2.3, 28.8, z), (0.7, 1.3, 0.8), "horn")
        f = m.bone(f"frill_{'r' if s > 0 else 'l'}", (s * 3.6, 30.6, 1.6), (0, s * -34, 0), head); m.box(f, (s * 6.6, 31, 1.6), (6, 7.6, 0.8), "cloth"); m.box(f, (s * 9.4, 31, 1.6), (1, 5, 1.2), "horn")
    for i, (z, h) in enumerate(((-4, 3), (-1.4, 4.2), (1.4, 3.6))): m.box(head, (0, 33.2 + h / 2, z), (0.9, h, 2.2), "cloth")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 6, 24, 0), parent=chest); m.box(up, (s * 7, 20.8, 0), (3.4, 7.2, 4), "leather"); m.box(up, (s * 7.2, 23.8, 0), (4.8, 2.6, 5.4), "brass")
        fo = m.bone(f"armf_{side}", (s * 7, 17.4, 0), parent=up); m.box(fo, (s * 7, 14.6, 0), (3, 6, 3.6), "leather"); m.box(fo, (s * 7, 15.8, 0), (4, 2.8, 4.6), "brass"); m.box(fo, (s * 7, 11, 0), (3, 2.2, 3.4), "leather")
        if side == "r":
            w = m.bone("weapon", (7, 11, 0), parent=fo)
            m.box(w, (7, 16, 0), (1.3, 36, 1.3), "char"); m.box(w, (7, 34, 0), (2.4, 2, 2.4), "brass"); m.box(w, (7, 39, 0), (1, 8.4, 3), "brass"); m.box(w, (7, 44, 0), (0.8, 3, 1.6), "brass"); m.box(w, (7, 38.4, 0), (1.3, 5, 1), "ember")
            for e in (1, -1): m.box(w, (7, 36.6, e * 3), (0.9, 4.6, 1.2), "brass"); m.box(w, (7, 30.6, e * 0.9), (1, 5, 1), "cloth")
        else:
            m.box(fo, (-9.6, 14.4, -0.4), (1.2, 10, 8), "plate", trim=True); m.box(fo, (-10.4, 14.4, -0.4), (0.9, 4, 3.4), "ember")
        leg = m.bone(f"legu_{side}", (s * 3, 13, 0), parent=root); m.box(leg, (s * 3.2, 10, -0.4), (4, 6.8, 5), "leather")
        lo = m.bone(f"legl_{side}", (s * 3.2, 6.8, 0), parent=leg); m.box(lo, (s * 3.2, 4, 0.6), (3, 6, 3.4), "leather"); m.box(lo, (s * 3.2, 0.9, -1.4), (4.4, 1.8, 6.6), "leather")
        for x in (-1.3, 1.3): m.box(lo, (s * 3.2 + x, 0.7, -5.2), (1, 1.2, 1.8), "horn")
    rest = {"root": {"p": ZERO}, "chest": (-12, 0, 0), "head": (10, 0, 0), "armu_r": (20, 0, 12), "armf_r": (52, 0, 0), "weapon": (-62, 0, 0), "armu_l": (34, 0, -10), "armf_l": (44, 0, 0),
            "legu_r": (14, 0, 4), "legl_r": (-18, 0, 0), "legu_l": (6, 0, -4), "legl_l": (-14, 0, 0), "tail": ZERO, "tail2": ZERO}
    biped(m, rest)
    return m


def scorpion():
    """몸을 낮춘 큰 전갈. 두 집게가 팔, 꼬리 끝에 햇빛 독침"""
    m = el.Painted("jhmob_scorpion", el.BOSS, seed=81)
    root = m.bone("root"); waist = m.bone("waist", (0, 9, 0), parent=root)
    m.box(waist, (0, 9.4, 8), (13, 6, 9), "plate"); m.box(waist, (0, 12.4, 8), (9, 1.6, 8), "plate"); m.box(waist, (0, 9, 14), (9, 5, 5), "plate")
    chest = m.bone("chest", (0, 9, 3), parent=waist)
    m.box(chest, (0, 9.6, -2), (15, 6.6, 12), "plate"); m.box(chest, (0, 13, -1), (11, 1.8, 9.4), "plate"); m.box(chest, (0, 14.2, -1), (4.4, 1, 4.4), "brass"); m.box(chest, (0, 14.7, -1), (2.6, 0.7, 2.6), "ember")
    m.box(chest, (0, 6.4, -1), (10, 1.6, 10), "leather")
    head = m.bone("head", (0, 9.6, -8), parent=chest)
    m.box(head, (0, 9.8, -10), (10, 5, 5), "plate"); m.box(head, (0, 12.4, -9.8), (7, 1.2, 3.6), "plate")
    for s in (1, -1):
        m.box(head, (s * 2.4, 11.6, -12.7), (2.2, 1.4, 0.6), "ember"); m.box(head, (s * 4.4, 10.6, -12.5), (1, 1, 0.6), "ember"); m.box(head, (s * 1.6, 7.4, -13), (1.7, 3, 2), "horn")
    tb, z, y, prev = None, 16.0, 10.0, waist
    for i, (ln, w, bend) in enumerate(((7, 6, -38), (7, 5.4, -34), (7, 4.8, -34), (6.4, 4.2, -32))):                          # 등 위로 말린 꼬리
        tb = m.bone(f"sting{i}", (0, y, z), (bend, 0, 0), prev); m.box(tb, (0, y, z + ln / 2), (w, w, ln), "plate"); m.box(tb, (0, y + w / 2 + 0.3, z + ln / 2), (w * 0.4, 0.8, ln * 0.7), "brass")
        z += ln; prev = tb
    tip = m.bone("sting4", (0, y, z), (-34, 0, 0), prev); m.box(tip, (0, y, z + 2.6), (5.4, 5.4, 6), "leather"); m.box(tip, (0, y, z + 6.8), (3, 3, 3.4), "ember"); m.box(tip, (0, y, z + 9.6), (1.4, 1.4, 3.4), "horn")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 7, 10, -6), parent=chest); m.box(up, (s * 9.4, 7.4, -7), (3.6, 7, 4), "leather")
        fo = m.bone(f"armf_{side}", (s * 9.6, 4.6, -7), parent=up)
        m.box(fo, (s * 10, 0.4, -7), (7, 7.6, 5.4), "plate"); m.box(fo, (s * 12, -6, -7), (2.6, 7, 4), "plate"); m.box(fo, (s * 10, 1, -9.9), (3.4, 3.4, 0.6), "brass")
        pin = m.bone(f"pin_{side}", (s * 8, -3, -7), (0, 0, s * -12), fo); m.box(pin, (s * 7.8, -6, -7), (2.2, 7, 3.4), "plate")
        for k in range(3):                                                                                                # 몸통에 붙은 다리 셋, 넷째 쌍이 걷는 뼈
            b = m.bone(f"rib{k}_{side}", (s * 7, 9, -4 + k * 4.4), (0, s * (k - 1) * -20, 0), chest)
            hi = m.bone(f"hi{k}_{side}", (s * 7, 9, -4 + k * 4.4), (0, 0, s * 26), b); m.box(hi, (s * 12, 9, -4 + k * 4.4), (10, 2.4, 2.6), "plate")
            m.box(b, (s * 16.6, 6.6, -4 + k * 4.4), (2, 13, 2), "leather")
        leg = m.bone(f"legu_{side}", (s * 6, 9, 9), parent=root); m.box(leg, (s * 11, 10.6, 10), (11, 2.6, 2.8), "plate")
        lo = m.bone(f"legl_{side}", (s * 16, 10.6, 10), parent=leg); m.box(lo, (s * 16.6, 5.4, 10), (2.2, 11, 2.2), "leather")
    m.bone("weapon", (10, -4, -7), parent="armf_r")
    rest = {"root": {"p": ZERO}, "chest": ZERO, "head": ZERO, "armu_r": (58, 0, 10), "armf_r": (36, 0, 0), "weapon": ZERO, "armu_l": (58, 0, -10), "armf_l": (36, 0, 0),
            "legu_r": ZERO, "legl_r": ZERO, "legu_l": ZERO, "legl_l": ZERO}
    biped(m, rest)
    stab = lambda k: {f"sting{i}": (-v, 0, 0) for i, v in enumerate(k)}
    coil = (0, 0, 0, 0)                                                                                                  # 뼈에 준 각도에 더해지는 값
    for name, keys in (("idle", ((0, coil), (1.2, (-5, 4, 4, -2)), (2.4, coil))), ("walk", ((0, coil), (0.5, (5, 0, -4, 3)), (1.0, coil))), ("attack", ((0, coil), (0.08, (-14, -10, 0, 0)), (0.18, (44, 10, -18, -26)), (0.34, (44, 10, -18, -26)), (0.65, coil)))):
        m.anim = next(a["animators"] for a in m.anims if a["name"] == name)
        for i in range(4): m.key(f"sting{i}", "rotation", *[(t, stab(k)[f"sting{i}"]) for t, k in keys])
    return m


def mask():
    """신전을 지키는 붕대 근위병. 황금 가면과 휜 낫칼, 등에 진 해 깃발"""
    m = el.Painted("jhmob_mask", el.BOSS, seed=82)
    root = m.bone("root"); waist = m.bone("waist", (0, 15, 0), parent=root)
    m.box(waist, (0, 16, 0), (9.6, 4, 6.4), "cloth"); m.box(waist, (0, 17, 0), (10.8, 2, 7.6), "brass"); m.box(waist, (0, 17, -4), (3.6, 3, 0.9), "ember")
    m.box(waist, (0, 11.6, -3.6), (5.6, 8.4, 0.9), "leather"); m.box(waist, (0, 11.6, -4.1), (1.6, 8.4, 0.5), "brass"); m.box(waist, (0, 12, 3.6), (7, 8, 0.8), "cloth", fray=True)
    for s in (1, -1): m.box(waist, (s * 5.4, 13, 0), (0.9, 6, 6), "leather")
    chest = m.bone("chest", (0, 18.4, 0), parent=waist)
    m.box(chest, (0, 22.8, 0), (11.6, 9, 6.8), "cloth")
    for y, a in ((20, 8), (22.6, -7), (25, 6)):
        b = m.bone(f"wrap{y}", (0, y, 0), (0, 0, a), chest); m.box(b, (0, y, 0), (12.2, 1.3, 7.4), "char" if y == 22.6 else "cloth")
    m.box(chest, (0, 27.4, 0), (15, 2.4, 9), "brass"); m.box(chest, (0, 25.6, -3.9), (9.4, 2.4, 1), "leather"); m.box(chest, (0, 23.8, -3.9), (5.4, 1.4, 1), "brass")
    head = m.bone("head", (0, 28.6, 0), parent=chest)
    m.box(head, (0, 32.6, 0), (7.4, 7.6, 7.4), "cloth"); m.box(head, (0, 32.6, -3.9), (6.8, 8, 1.4), "brass"); m.box(head, (0, 28.2, -4.2), (2, 3.4, 1.2), "leather")
    m.box(head, (0, 32, -4.9), (1.3, 2.8, 0.8), "brass"); m.box(head, (0, 30, -4.7), (2.6, 0.6, 0.4), "char")
    for s in (1, -1):
        m.box(head, (s * 1.8, 33.4, -4.7), (1.9, 1, 0.5), "ember"); m.box(head, (s * 1.9, 34.5, -4.8), (2.4, 0.6, 0.5), "char")
        m.box(head, (s * 4.8, 31.6, -0.6), (2, 9.6, 6.4), "leather"); m.box(head, (s * 4.9, 27.4, -2.4), (2.2, 1.4, 3), "brass")
        for y in (29.6, 32, 34.4): m.box(head, (s * 5, y, -0.6), (2, 0.9, 6.7), "brass")
    m.box(head, (0, 37, 0), (10, 1.8, 8), "brass"); disc(m, head, (0, 41.4, 0), 3.4, thick=1.2)
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 7, 26.6, 0), parent=chest); m.box(up, (s * 8, 23, 0), (3.6, 8.2, 4.2), "cloth"); m.box(up, (s * 8.4, 26.4, 0), (6, 3.4, 7), "brass"); m.box(up, (s * 8.6, 28.4, 0), (3.6, 1.2, 4), "leather")
        fo = m.bone(f"armf_{side}", (s * 8, 19.2, 0), parent=up); m.box(fo, (s * 8, 16, 0), (3.2, 6.8, 3.8), "cloth"); m.box(fo, (s * 8, 17.6, 0), (4.4, 2.6, 5), "brass"); m.box(fo, (s * 8, 12, 0), (3, 2.4, 3.4), "cloth"); m.box(fo, (s * 9.6, 11, 1.4), (0.7, 6, 1.6), "cloth", fray=True)
        if side == "r":                                                                                                 # 앞으로 휜 낫칼
            w = m.bone("weapon", (8, 12, 0), parent=fo)
            m.box(w, (8, 12.4, 0), (1.5, 6, 1.5), "leather"); m.box(w, (8, 16, 0), (2.4, 1.6, 4), "brass"); m.box(w, (8, 20.4, 0), (1.2, 7.6, 2), "brass")
            for y, z, d in ((25.4, -1.4, 3.6), (28.8, -3.4, 4), (32, -4.6, 4), (35.2, -4.4, 3.4), (37.8, -2.8, 2.4)): m.box(w, (8, y, z), (1, 4, d), "plate")
            for y, z in ((28.8, -5.6), (32, -6.8), (35.2, -6.3)): m.box(w, (8, y, z), (0.7, 3.4, 0.7), "ember")
        leg = m.bone(f"legu_{side}", (s * 2.8, 14.6, 0), parent=root); m.box(leg, (s * 3, 11.4, 0), (4.2, 7.2, 4.8), "cloth")
        lo = m.bone(f"legl_{side}", (s * 3, 7.8, 0), parent=leg); m.box(lo, (s * 3, 4.6, 0), (3.6, 6.4, 4), "cloth"); m.box(lo, (s * 3, 5, -1), (4.4, 3.6, 3.4), "brass"); m.box(lo, (s * 3, 1, -1), (4.4, 2, 6.8), "leather")
    rest = {"root": {"p": ZERO}, "chest": (-4, 0, 0), "head": (2, 0, 0), "armu_r": (18, 0, 10), "armf_r": (44, 0, 0), "weapon": (-46, 0, 0), "armu_l": (16, 0, -10), "armf_l": (36, 0, 0),
            "legu_r": (4, 0, 3), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -3), "legl_l": (-4, 0, 0)}
    biped(m, rest)
    return m


# ── 보스: 해무리 뱀왕 사르한 ──

NECK = ["n0", "n1", "n2", "n3"]
TAIL = ["t0", "t1", "t2", "t3", "t4"]
CURVE = {"n0": (-26, 0, 0), "n1": (30, 0, 0), "n2": (18, 0, 0), "n3": (-12, 0, 0)}
REST = {"root": {"r": ZERO, "p": ZERO}, "coil": {"r": ZERO, "p": ZERO}, "coil2": (0, 0, 0), **CURVE, "head": (-10, 0, 0), "jaw": (0, 0, 0), "hood_r": (0, 0, 0), "hood_l": (0, 0, 0),
        "halo": {"r": ZERO, "s": ONE}, "t0": (0, 0, 0), "t1": (0, 0, 0), "t2": (0, 0, 0), "t3": (0, 0, 0), "t4": (0, 0, 0)}


def mix(**over): return {**REST, **over}


def serpent(phase):
    """phase 1: 황금 갑주를 두르고 해 원반을 진 뱀 / phase 2: 원반이 깨져 일식이 되고 비늘 사이로 햇불이 샌다"""
    m = el.Painted("jhboss_serpent" + ("" if phase == 1 else "2"), el.BOSS, seed=90 + phase, dens=1.3)
    whole = phase == 1
    root = m.bone("root"); coil = m.bone("coil", (0, 0, 4), parent=root)

    def ring(bone, cz, r, y, w, h, n, gap=0):
        """몸통이 도는 고리. 살짝 겹친 조각을 두른다"""
        ln = 2 * math.pi * r / n * 1.16
        for i in range(n):
            if i < gap: continue
            a = 360 * i / n
            b = m.bone(f"{bone}_{i}", (0, y, cz), (0, a, 0), bone)
            m.box(b, (0, y, cz - r), (ln, h, w), "leather"); m.box(b, (0, y + h / 2 + 0.3, cz - r), (ln * 0.66, 1.2, w * 0.5), "cloth" if i % 2 else "leather")
            m.box(b, (0, y - h * 0.12, cz - r - w / 2 - 0.2), (ln * 0.8, h * 0.5, 0.8), "horn" if i % 3 else ("brass" if whole else "ember"))
    ring(coil, 4, 17, 5, 10, 10, 11)
    c2 = m.bone("coil2", (0, 10, 4), parent=coil)
    ring(c2, 5, 11, 13.6, 9.4, 9, 8)
    m.box(c2, (0, 12, 5), (14, 8, 14), "char")

    prev, z, y = coil, 21.0, 4.6                                                                                         # 뒤로 풀려나온 꼬리
    for i, n in enumerate(TAIL):
        w = 9 - i * 1.5
        b = m.bone(n, (0, y, z), (0, 0, 0), prev); m.box(b, (0, w / 2 + 0.2, z + 5.4), (w, w, 12), "leather"); m.box(b, (0, w + 0.4, z + 5.4), (w * 0.4, 1.2, 9), "cloth")
        if i % 2 == 0: m.box(b, (0, w / 2 + 0.2, z + 9), (w + 1, w + 0.8, 2), "brass" if whole else "ember")
        z += 11; prev = b
    m.box(prev, (0, 2, z + 2), (2, 2, 7), "horn"); m.box(prev, (0, 2, z + 1), (3.4, 3.4, 1.6), "brass")

    prev, y = c2, 16.0                                                                                                   # 세운 목
    sizes = [(11, 12), (10.4, 12), (10, 12), (9.6, 9)]
    for i, (n, (w, ln)) in enumerate(zip(NECK, sizes)):
        b = m.bone(n, (0, y, 0), (0, 0, 0), prev)
        m.box(b, (0, y + ln / 2, 0), (w, ln + 2, w), "leather"); m.box(b, (0, y + ln / 2, w / 2 + 0.3), (w * 0.4, ln, 1.4), "cloth")
        for k in range(3): m.box(b, (0, y + ln * (k + 0.5) / 3, -w / 2 - 0.4), (w * 0.78, ln / 3 - 0.7, 1.4), "horn")
        if i < 3:
            m.box(b, (0, y + 0.6, 0), (w + 2.4, 2.6, w + 2.4), "brass" if whole else "char", trim=whole)
            if not whole: m.box(b, (0, y + ln * 0.55, 0), (w + 0.6, 1.4, w + 0.6), "ember")
        prev, y = b, y + ln
    # 목 뒤의 해 원반
    halo = m.bone("halo", (0, 56, 9.5), parent="n2")
    if whole:
        disc(m, halo, (0, 56, 10.5), 17, thick=2, rays=12)
    else:                                                                                                                # 일식: 검은 원반 둘레로 불타는 테
        disc(m, halo, (0, 56, 11.4), 17.4, mat="ember", thick=1.4, core=None, rays=0); disc(m, halo, (0, 56, 10), 14.4, mat="char", thick=2, core=None)
        for i in range(10):
            r = m.bone(f"flare{i}", (0, 56, 11), (0, 0, 36 * i), halo); m.box(r, (0, 56 + 23, 11), (3.4 if i % 2 else 2.4, 12 if i % 2 else 8, 1.2), "ember"); m.box(r, (0, 56 + 30, 11), (1.4, 6 if i % 2 else 3, 1), "ember")
    # 후드: 목 양옆으로 펼친 갈기
    for s in (1, -1):
        n = "r" if s > 0 else "l"
        hd = m.bone(f"hood_{n}", (s * 4, 52, 2), (0, 0, 0), "n2")
        for k, (x, yy, w, h) in enumerate(((7.6, 54, 7, 26), (13, 56, 6, 21), (17.6, 58, 4.6, 14))): m.box(hd, (s * x, yy, 2.4 + k * 0.5), (w, h, 2.6), "leather"); m.box(hd, (s * x, yy, 0.8 + k * 0.5), (w * 0.8, h * 0.86, 0.8), "horn" if k != 1 else "cloth")
        m.box(hd, (s * 12.4, 58, 0.6), (5, 5, 1), "brass"); m.box(hd, (s * 12.4, 58, 0.1), (2.6, 2.6, 0.9), "ember")          # 후드의 눈 무늬
        m.box(hd, (s * 20.2, 60, 3.4), (1.6, 8, 2), "brass")
    head = m.bone("head", (0, y, 0), (0, 0, 0), prev)
    m.box(head, (0, y + 4, -3), (14, 9.6, 14), "leather"); m.box(head, (0, y + 3.4, -13), (10.4, 6, 9), "leather"); m.box(head, (0, y + 3, -18.4), (7.4, 4.4, 3.4), "leather")
    m.box(head, (0, y + 6.8, -12), (4, 1.6, 10), "horn"); m.box(head, (0, y + 9.4, -4), (9, 2, 10), "cloth")
    m.box(head, (0, y + 9.6, -9.4), (15, 3.4, 3), "brass"); m.box(head, (0, y + 12.4, -10), (5, 5, 2), "brass"); m.box(head, (0, y + 12.4, -11.2), (2.8, 2.8, 0.8), "ember")   # 이마의 해
    for s in (1, -1):
        m.box(head, (s * 5.4, y + 5.6, -10.4), (2.6, 2.6, 4.4), "ember"); m.box(head, (s * 5.8, y + 5.6, -11.4), (2.4, 2.8, 0.9), "char"); m.box(head, (s * 5.6, y + 7.4, -10.6), (3.6, 1.6, 6), "horn")
        m.box(head, (s * 1.8, y + 4.6, -20.2), (1.2, 1, 0.5), "char"); m.box(head, (s * 7.2, y + 3, 1), (2, 7, 7), "horn")
        h1 = m.bone(f"horn_{'r' if s > 0 else 'l'}", (s * 5.4, y + 9, 1), (-34, s * 10, s * -16), head)
        m.box(h1, (s * 5.4, y + 13, 1), (3.4, 9, 3.4), "horn"); m.box(h1, (s * 5.4, y + 19.4, 1.4), (2.2, 6, 2.2), "horn"); m.box(h1, (s * 5.4, y + 11, 1), (4.2, 1.8, 4.2), "brass")
        fang = m.bone(f"fang_{'r' if s > 0 else 'l'}", (s * 3, y + 1, -17), (10, 0, 0), head); m.box(fang, (s * 3, y - 2, -17), (1.4, 5.4, 1.4), "horn")
    jaw = m.bone("jaw", (0, y + 0.4, -5), (0, 0, 0), head)
    m.box(jaw, (0, y - 1, -12), (9, 2.4, 14), "leather"); m.box(jaw, (0, y - 2.4, -11), (6, 1, 11), "horn"); m.box(jaw, (0, y + 0.4, -11), (6, 0.6, 11), "ember")
    tongue = m.bone("tongue", (0, y + 0.6, -14), parent=jaw); m.box(tongue, (0, y + 0.8, -21), (1.4, 0.5, 10), "char")
    for s in (1, -1): m.box(tongue, (s * 1.1, y + 0.8, -27), (0.8, 0.5, 4), "char")
    if not whole:
        orbit = m.bone("orbit", (0, 34, 0), parent=root)
        for i in range(8):                                                                                               # 떠도는 깨진 원반 조각
            a = math.tau * i / 8
            p = (35 * math.cos(a), 22 + 12 * (i % 3), 35 * math.sin(a))
            b = m.bone(f"shard{i}", p, (20 * i, 45 * i, 0), orbit); m.box(b, p, (5, 2, 4), "brass"); m.box(b, (p[0], p[1] + 1.2, p[2]), (3, 0.8, 2.4), "ember")
    moves(m, whole)
    return m


def moves(m, whole):
    def ambient(length):
        m.key("tongue", "scale", (0, (1, 1, 0.1)), (length * 0.4, (1, 1, 0.1)), (length * 0.46, ONE), (length * 0.52, (1, 1, 0.7)), (length * 0.58, ONE), (length * 0.66, (1, 1, 0.1)), (length, (1, 1, 0.1)))
        if not whole: m.key("orbit", "rotation", (0, ZERO), (length / 2, (0, 180, 0)), (length, (0, 360, 0)))

    def slither(ph, amp=16):
        return {n: (0, amp * math.sin(ph - i * 1.1) * (0.5 + 0.2 * i), 0) for i, n in enumerate(TAIL)}
    tau = math.tau
    m.poses("idle", 4.0, "loop", [(4.0 * k / 4, mix(**slither(tau * k / 4), n0=(-26 + 2 * math.sin(tau * k / 4), 4 * math.cos(tau * k / 4), 0), n2=(18 - 3 * math.sin(tau * k / 4), 0, 0), head=(-10, -4 * math.cos(tau * k / 4), 0),
                                                     hood_r=(0, 6 * math.sin(tau * k / 4), 0), hood_l=(0, -6 * math.sin(tau * k / 4), 0), halo={"r": (0, 0, 22.5 * k), "s": ONE})) for k in range(5)]); ambient(4.0)

    def glide(k):
        s, c = math.sin(tau * k / 4), math.cos(tau * k / 4)
        return mix(**slither(tau * k / 4, 26), coil={"r": (0, 14 * s, 3 * c), "p": (1.6 * c, 0, 0)}, coil2=(0, -20 * s, -4 * c), n0=(-34, 6 * s, 4 * c), n1=(36, 4 * s, 0), n2=(20, -6 * s, 0), head=(-14, -4 * s, 0))
    m.poses("walk", 1.4, "loop", [(1.4 * k / 4, glide(k)) for k in range(5)]); ambient(1.4)

    flare = dict(hood_r=(0, 26, 6), hood_l=(0, -26, -6))
    shut = dict(hood_r=(0, -34, 0), hood_l=(0, 34, 0))
    tall = mix(**flare, n0=(-6, 0, 0), n1=(14, 0, 0), n2=(14, 0, 0), n3=(6, 0, 0), head=(-4, 0, 0), jaw=(-30, 0, 0), coil2=(0, 0, 0))
    down = mix(**shut, n0=(-66, 0, 0), n1=(-28, 0, 0), n2=(4, 0, 0), n3=(24, 0, 0), head=(44, 0, 0), jaw=(-34, 0, 0))
    # 온몸을 세웠다가 땅을 들이받는다
    h = HIT["slam"]
    m.poses("slam", h + 1.1, "once", [(0, REST), (0.6, tall), (h - 0.14, tall), (h, down), (h + 0.5, down), (h + 1.1, REST)])
    # 목을 당겼다가 앞으로 쏘아 뱉는다
    cocked = mix(**flare, n0=(6, 0, 0), n1=(48, 0, 0), n2=(38, 0, 0), n3=(-50, 0, 0), head=(-34, 0, 0), jaw=(-6, 0, 0))
    spit = mix(**flare, n0=(-52, 0, 0), n1=(-10, 0, 0), n2=(16, 0, 0), n3=(14, 0, 0), head=(16, 0, 0), jaw=(-42, 0, 0))
    h = HIT["fissure"]
    m.poses("fissure", h + 1.0, "once", [(0, REST), (0.5, cocked), (h - 0.12, cocked), (h, spit), (h + 0.45, spit), (h + 1.0, REST)])
    # 꼬리를 곧게 뻗어 한 바퀴 휩쓴다
    straight = {n: (0, 0, 0) for n in TAIL}
    def whip(turn, lag=0): return mix(**{**straight, **{n: (0, lag, 0) for n in TAIL}}, coil={"r": (0, turn, 0), "p": ZERO}, coil2=(0, -turn, 0), n0=(-14, 0, 0), n1=(34, 0, 0), n2=(24, 0, 0), head=(-24, 0, 0))
    h = HIT["ring"]
    m.poses("ring", h + 1.0, "once", [(0, REST), (0.55, whip(-50, 14)), (h - 0.2, whip(-60, 16)), (h + 0.05, whip(120, -16)), (h + 0.35, whip(330, -10)), (h + 0.6, whip(360, 0)), (h + 1.0, mix(coil={"r": (0, 360, 0), "p": ZERO}, coil2=(0, -360, 0)))])
    # 하늘을 우러러 해 기둥을 부른다
    sky = mix(**flare, n0=(-10, 0, 0), n1=(24, 0, 0), n2=(30, 0, 0), n3=(20, 0, 0), head=(26, 0, 0), jaw=(-36, 0, 0), halo={"r": (0, 0, 180), "s": (1.25, 1.25, 1.25)})
    h = HIT["swords"]
    m.poses("swords", h + 0.9, "once", [(0, REST), (0.6, sky), (h - 0.14, {**sky, "halo": {"r": (0, 0, 400), "s": (1.35, 1.35, 1.35)}}), (h, {**tall, "head": (-30, 0, 0)}), (h + 0.35, {**tall, "head": (-30, 0, 0)}), (h + 0.9, REST)])
    # 해의 눈: 후드를 활짝 펴고 원반을 키워 노려본다. 마주 보면 맞는다
    stare = lambda k, turn: mix(hood_r=(0, 34, 10), hood_l=(0, -34, -10), n0=(-12, 0, 0), n1=(22, 0, 0), n2=(12, 0, 0), n3=(0, 0, 0), head=(-20, 0, 0), jaw=(-10, 0, 0), halo={"r": (0, 0, turn), "s": (k, k, k)})
    h = HIT["gaze"]
    m.poses("gaze", h + 0.9, "once", [(0, REST), (0.5, stare(1.15, 40)), (1.2, stare(1.35, 160)), (h - 0.1, stare(1.55, 420)), (h, {**stare(1.9, 460), "jaw": (-44, 0, 0)}), (h + 0.3, stare(1.7, 480)), (h + 0.9, REST)])

    writhe = lambda s: mix(**flare, n0=(-14, s * 18, s * 10), n1=(30, 0, s * -14), n2=(20, s * -16, 0), n3=(10, 0, 0), head=(10, s * 24, 0), jaw=(-34, 0, 0), halo={"r": (0, 0, s * 26), "s": (1.1, 1.1, 1.1)})
    if whole:
        m.poses("transform", 2.1, "once", [(0, REST), *[(0.35 + 0.22 * i, writhe(1 if i % 2 else -1)) for i in range(7)], (1.85, tall), (2.1, tall)])
    else:
        m.poses("emerge", 1.4, "once", [(0, tall), (0.8, {**tall, "halo": {"r": (0, 0, 180), "s": (1.4, 1.4, 1.4)}}), (1.4, REST)])
    fall = mix(**shut, n0=(-20, 0, 40), n1=(-14, 0, 38), n2=(0, 0, 26), n3=(6, 0, 8), head=(10, 30, 0), jaw=(-26, 0, 0), coil={"r": ZERO, "p": (0, -2, 0)}, halo={"r": (60, 0, 60), "s": (0.6, 0.6, 0.6)})
    m.poses("death", 2.0, "once", [(0, REST), (0.4, writhe(-1)), (0.7, writhe(1)), (1.2, fall), (2.0, fall)])
    m.key("root", "scale", (0, ONE), (1.6, ONE), (2.0, (1.1, 0.02, 1.1)))


# ── 이펙트 ──

def fx_obelisk():
    """해를 인 돌기둥이 떨어져 박히고 둘레로 햇불이 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_sun_sword", el.FX, seed=17, dens=1)
    m.new_anim("play", 1.6, "once")
    b, t = m.bone("pillar", (0, 0, 0), (-6, 25, 5)), el.SWORD_LAND
    for y, h, w in ((10, 26, 17), (34, 24, 15), (56, 22, 13)): m.box(b, (0, y, 0), (w, h, w), "plate"); m.box(b, (0, y + h / 2, 0), (w + 1.6, 2.4, w + 1.6), "brass")
    for y in (12, 34, 55):
        for dx, dz, w, d in ((0, -1, 5, 0.6), (0, 1, 5, 0.6), (-1, 0, 0.6, 5), (1, 0, 0.6, 5)):
            k = {12: 8.7, 34: 7.7, 55: 6.7}[y]; m.box(b, (dx * k, y, dz * k), (w, 11, d), "ember")
    for i, w in enumerate((11, 7.4, 3.6)): m.box(b, (0, 70 + i * 4.4, 0), (w, 4.6, w), "brass" if i < 2 else "ember")
    trail = m.bone("trail", (0, 76, 0), parent=b)
    for size, sides in (((26, 60, 0.1), ("north", "south")), ((0.1, 60, 26), ("east", "west"))): m.box(trail, (0, 106, 0), size, "flame", sides=sides)
    m.key("pillar", "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 3, 0)), (t + 0.12, ZERO), (1.3, ZERO), (1.6, (0, -50, 0)))
    m.key("pillar", "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (1.35, ONE), (1.6, GONE)); m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE))
    for i in range(8):
        a = math.tau * i / 8
        x, z = 22 * math.sin(a), -22 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-24, 0, 0), o)
        el.spike(m, c, x, z, 18, 7, 1.7); el.rise(m, c, t + 0.02, 20, 0.45, 0.25)
    return m


def fissure():
    m = el.fx_fissure()
    m.name = "jhfx_sun_fissure"
    return m


def build():
    out = []
    for ramps, makers in ((SCALE, (scale,)), (SCORPION, (scorpion,)), (MASK, (mask,)), (SERPENT, (lambda: serpent(1), lambda: serpent(2))),
                          (THEMES["sun"], (fissure, lambda: el.fx_ring("jhfx_sun_ring", 72, 144, 22, 40), lambda: el.fx_ring("jhfx_sun_core", 0, 72, 13, 34), fx_obelisk))):
        with colors(**ramps): out += [f() for f in makers]
    return out


def main():
    made = build()
    for m in made:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" not in sys.argv: return
    B, mobs, (a, b), fx = ROOT / "build", made[:3], made[3:5], made[5:]
    el.strip(B / "canyon_mobs.png", [el.shot(m, "idle", 0, y, 10, (320, 380), 6.4, 20) for m in mobs for y in (180, 215)])
    act = dict(yaw=225, size=(260, 300), scale=4.6, mid=20)
    el.strip(B / "canyon_mobs_anim.png", [el.shot(m, n, t, **act) for m in mobs for n, t in (("walk", 0.0), ("attack", 0.08), ("attack", 0.2))])
    big = dict(size=(520, 560), scale=5, mid=44)
    el.strip(B / "canyon_boss.png", [el.shot(m, "idle", 0, y, **big) for m in (a, b) for y in (180, 222)])
    act = dict(yaw=230, size=(400, 420), scale=3.3, mid=38)
    el.strip(B / "canyon_boss_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "walk", 0.35), (a, "slam", 0.9), (a, "slam", 1.3), (a, "fissure", 0.8), (a, "fissure", 1.2))])
    el.strip(B / "canyon_boss_anim2.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "ring", 1.4), (b, "swords", 1.0), (b, "gaze", 2.2), (a, "transform", 0.8), (b, "death", 1.3))])
    el.strip(B / "canyon_fx.png", [el.shot(fx[0], "play", 0.62, 235, 25, (520, 400), 1.9, 10), el.shot(fx[1], "play", 0.4, 200, 35, (520, 400), 1.6, 10), el.shot(fx[3], "play", 0.7, 200, 15, (400, 400), 4, 40)])


if __name__ == "__main__":
    main()
