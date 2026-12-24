"""은파항 앞바다 모델 생성기: 따개비 선원·집게 장수·등불 해파리, 토벌 보스 '난파선 소라게 무르간' 1·2단계, 물결 이펙트 4종.
칠하는 법과 이펙트 뼈대는 gen_ember_lord.py, 두 발 몬스터의 동작은 gen_blossom.py 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_tide.py [--preview]
출력: models/boss/jhmob_{sailor,crab,jelly}.bbmodel, jhboss_hermit{,2}.bbmodel, models/fx/jhfx_tide_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/tide_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 공격 동작의 타격 시각(HIT)은 dungeons.yml 의 wreck_hermit windup 과 같아야 한다.
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import biped
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.3, "fissure": 1.1, "ring": 1.3, "swords": 1.5}
AQUA = THEMES["tide"]["ember"]
WOOD = [(52, 34, 26), (82, 54, 38), (116, 78, 52), (150, 106, 70), (188, 142, 98)]
SHELL = [(122, 34, 36), (178, 58, 46), (224, 96, 62), (250, 156, 100)]
BONE = [(110, 106, 96), (150, 144, 128), (190, 184, 164), (222, 216, 196), (246, 242, 228)]
SAIL = [(122, 112, 104), (160, 150, 138), (196, 186, 170), (222, 214, 196), (240, 234, 220), (252, 248, 240)]
BRASS = [(74, 60, 24), (118, 96, 36), (166, 138, 54), (210, 182, 84), (246, 226, 146)]
WET = [(14, 30, 38), (22, 44, 54), (34, 62, 72), (52, 86, 94), (80, 118, 122)]
SAILOR = dict(plate=[(60, 72, 78), (92, 106, 110), (128, 142, 142), (168, 180, 176), (212, 220, 212)], cloth=[(26, 44, 90), (36, 60, 118), (52, 84, 152), (78, 116, 186), (120, 158, 214), (170, 200, 236)],
              leather=[(64, 40, 28), (92, 60, 40), (124, 86, 56), (162, 118, 78)], horn=BONE, char=[(44, 84, 78), (58, 108, 96), (82, 138, 118), (116, 172, 146)], brass=BRASS, ember=AQUA)
CRAB = dict(plate=SHELL, leather=[(150, 70, 50), (196, 104, 70), (232, 150, 104), (252, 196, 150)], horn=BONE, brass=BRASS, cloth=[(20, 60, 74), (28, 84, 96), (40, 114, 122), (66, 150, 152), (108, 188, 182), (160, 220, 208)], char=WET, ember=AQUA)
JELLY = dict(plate=[(70, 60, 140), (98, 88, 180), (134, 124, 214), (176, 168, 240), (218, 214, 255)], cloth=[(60, 130, 170), (84, 164, 200), (116, 196, 224), (156, 222, 240), (200, 240, 250), (236, 252, 255)],
             horn=[(170, 90, 170), (206, 122, 196), (234, 162, 218), (250, 204, 238)], leather=[(78, 68, 150), (110, 98, 188), (148, 136, 220), (192, 182, 246)], brass=BRASS, char=[(50, 44, 110), (66, 58, 134), (88, 78, 162), (118, 106, 192)], ember=AQUA)
HERMIT = dict(plate=WOOD, leather=SHELL, horn=BONE, cloth=SAIL, brass=BRASS, char=WET, ember=AQUA)


def barnacles(m, bone, *at):
    for x, y, z, w in at: m.box(bone, (x, y, z), (w, w * 0.8, w), "horn"); m.box(bone, (x, y + w * 0.45, z), (w * 0.5, 0.3, w * 0.5), "char", sides=("up",))


def sailor():
    """가라앉은 배의 선원. 이 빠진 휜 칼, 몸 한쪽을 따개비가 덮었다"""
    m = el.Painted("jhmob_sailor", el.BOSS, seed=60)
    root = m.bone("root"); waist = m.bone("waist", (0, 14, 0), parent=root)
    m.box(waist, (0, 14.8, 0), (8.6, 3.6, 5.4), "leather"); m.box(waist, (0, 16.2, 0), (9.4, 1.6, 6.2), "brass"); m.box(waist, (0, 12.6, 3), (8, 6, 0.8), "cloth", fray=True)
    chest = m.bone("chest", (0, 17, 0), parent=waist)
    m.box(chest, (0, 21, 0), (10, 8.4, 5.6), "cloth"); m.box(chest, (0, 21, -2.8), (4, 8.6, 0.8), "horn")                  # 풀어헤친 외투 사이 갈비뼈
    for y in (19, 21.2, 23.4): m.box(chest, (0, y, -3.3), (3.4, 0.8, 0.5), "char")
    m.box(chest, (0, 25.4, 0), (11.6, 2, 6.8), "cloth"); barnacles(m, chest, (-5, 27, -1, 3.2), (-3.4, 26.8, 1.6, 2.4), (-5.4, 23, -3, 2.6), (-4, 20.4, -3.2, 2))
    head = m.bone("head", (0, 26.6, 0), parent=chest)
    m.box(head, (0, 30, -0.4), (7.6, 7, 7.4), "char"); m.box(head, (0, 27, -1.4), (5.6, 2, 5.4), "horn")
    for s in (1, -1): m.box(head, (s * 1.9, 30.2, -4.2), (1.9, 1.7, 0.6), "ember")
    m.box(head, (0, 33.4, -0.2), (8.6, 2.4, 8.4), "cloth"); m.box(head, (0, 35.2, 0), (13, 1.6, 6.4), "leather"); m.box(head, (0, 37.4, 0), (7.4, 3.4, 5.4), "leather")   # 삼각모
    m.box(head, (0, 36.2, -3.4), (3, 2.4, 0.8), "brass"); barnacles(m, head, (-4, 33, -2.6, 2.4), (3.6, 36.8, 1.4, 2.2))
    for x in (-2.6, 0, 2.4): m.box(head, (x, 25, -3), (1.4, 5, 1), "char")                                                      # 해초 수염
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 6, 24.6, 0), parent=chest); m.box(up, (s * 6.8, 21.4, 0), (3.6, 7.4, 4.2), "cloth")
        fo = m.bone(f"armf_{side}", (s * 6.8, 18, 0), parent=up); m.box(fo, (s * 6.8, 15.2, 0), (3, 6, 3.4), "char" if s > 0 else "horn"); m.box(fo, (s * 6.8, 17, 0), (4.4, 2, 5), "cloth"); m.box(fo, (s * 6.8, 11.6, 0), (3, 2.4, 3.4), "horn")
        if side == "r":
            w = m.bone("weapon", (6.8, 11.6, 0), parent=fo)
            m.box(w, (6.8, 12, 0), (1.4, 5, 1.4), "leather"); m.box(w, (6.8, 14.8, 0), (2.4, 1.2, 5.6), "brass"); m.box(w, (6.8, 12, -2.6), (1.2, 5.4, 1), "brass")
            for y, z, d in ((18, -0.2, 3.2), (22.4, -0.6, 3.8), (26.8, -1.4, 4.2), (30.6, -2.6, 3.6), (33.4, -4, 2.2)): m.box(w, (6.8, y, z), (0.9, 4.8, d), "plate")
            barnacles(m, w, (6.8, 20, 1.6, 1.8))
        leg = m.bone(f"legu_{side}", (s * 2.4, 14, 0), parent=root); m.box(leg, (s * 2.5, 10.8, 0), (4, 7, 4.4), "cloth")
        lo = m.bone(f"legl_{side}", (s * 2.5, 7.4, 0), parent=leg)
        if s > 0: m.box(lo, (s * 2.5, 4.6, 0), (4.2, 5.8, 4.6), "leather"); m.box(lo, (s * 2.5, 1.2, -1), (4.4, 2.4, 6.6), "leather")
        else: m.box(lo, (s * 2.5, 6.4, 0), (4.4, 2, 4.8), "brass"); m.box(lo, (s * 2.5, 2.8, 0), (2, 5.6, 2), "leather")          # 나무 의족
    rest = {"root": {"p": ZERO}, "chest": (-10, 0, 3), "head": (8, 0, -5), "armu_r": (20, 0, 10), "armf_r": (40, 0, 0), "weapon": (-84, 0, 0), "armu_l": (30, 0, -6), "armf_l": (30, 0, 0),
            "legu_r": (4, 0, 3), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -3), "legl_l": ZERO}
    biped(m, rest)
    return m


def crab():
    """갑옷 대신 등딱지를 입은 집게 장수. 왼손은 큰 집게, 오른손은 부러진 노로 만든 창"""
    m = el.Painted("jhmob_crab", el.BOSS, seed=61)
    root = m.bone("root"); waist = m.bone("waist", (0, 11, 0), parent=root)
    m.box(waist, (0, 12.4, 0), (10, 4, 7), "leather"); m.box(waist, (0, 11.4, -3.8), (6, 5.4, 0.9), "cloth", fray=True); m.box(waist, (0, 14, 0), (11, 1.4, 8), "brass")
    chest = m.bone("chest", (0, 14.6, 0), parent=waist)
    m.box(chest, (0, 19.4, 0.4), (17, 9.6, 11), "plate"); m.box(chest, (0, 18.6, -5.4), (11, 7.6, 1.2), "leather")
    for y in (16.8, 19, 21.2): m.box(chest, (0, y, -6.1), (9.6 - abs(y - 19), 1, 0.6), "plate")
    m.box(chest, (0, 25, 1.4), (20, 3, 12), "plate"); m.box(chest, (0, 27, 2.4), (13, 2, 9), "plate"); barnacles(m, chest, (-7, 27.4, 3, 3.4), (-4.2, 28.6, 4.6, 2.6), (7, 27.2, 0, 2.8), (3.6, 28.8, 3, 2.2))
    for s in (1, -1): m.box(chest, (s * 9.6, 25, -1), (2.4, 4, 5), "plate")
    head = m.bone("head", (0, 24, -4), parent=chest)
    m.box(head, (0, 25, -6), (8.4, 4.6, 4), "leather"); m.box(head, (0, 22.8, -7.8), (5, 1.8, 1.4), "plate")
    for s in (1, -1):
        st = m.bone(f"eye_{'r' if s > 0 else 'l'}", (s * 2.6, 27, -6), (0, 0, s * -10), head)
        m.box(st, (s * 2.6, 29.4, -6), (1.4, 5, 1.4), "leather"); m.box(st, (s * 2.6, 32.6, -6), (2.8, 2.8, 2.8), "ember"); m.box(st, (s * 2.6, 32.6, -7.5), (0.9, 1.9, 0.4), "char")
        m.box(head, (s * 5.4, 26.6, -9.4), (0.7, 0.7, 8), "plate")                                                          # 더듬이
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 9.4, 22.6, 0), parent=chest); m.box(up, (s * 11, 19, 0), (4.6, 8, 5), "plate")
        fo = m.bone(f"armf_{side}", (s * 11, 15.6, 0), parent=up)
        if side == "r":
            m.box(fo, (11, 12.4, 0), (4.8, 6.6, 5.2), "plate"); m.box(fo, (11, 8.4, 0), (3.6, 3, 4), "leather")
            w = m.bone("weapon", (11, 8.4, 0), parent=fo)
            m.box(w, (11, 13, 0), (1.5, 34, 1.5), "char"); m.box(w, (11, 30, 0), (2.6, 2.6, 2.6), "brass"); m.box(w, (11, 34, 0), (1.4, 7, 4), "horn"); m.box(w, (11, 38.6, 0), (1.1, 3, 2), "horn"); m.box(w, (11, -4.4, 0), (1.4, 6, 4.6), "char")
        else:
            m.box(fo, (-11.4, 11.4, 0), (8, 9, 9), "plate"); m.box(fo, (-13.4, 4.4, 0), (3.4, 7, 7), "plate"); barnacles(m, fo, (-15.4, 13, 2, 2.4))
            pin = m.bone("pin", (-9, 7.6, 0), (0, 0, 14), fo); m.box(pin, (-8.4, 4, 0), (2.8, 7.4, 5.4), "leather")
            for y in (3, 5.6): m.box(fo, (-11.4, y, 0), (1, 1.4, 4), "horn")
        leg = m.bone(f"legu_{side}", (s * 3.4, 11, 0), parent=root); m.box(leg, (s * 3.8, 8.4, 0), (4.8, 6, 5.4), "plate")
        lo = m.bone(f"legl_{side}", (s * 3.8, 5.8, 0), parent=leg); m.box(lo, (s * 3.8, 3.4, 0), (4, 5.4, 4.4), "leather"); m.box(lo, (s * 3.8, 1, -1), (5.4, 2, 7), "plate")
        for i, z in enumerate((2.6, 5)):                                                                                   # 등 쪽 작은 다리
            b = m.bone(f"rib{i}_{side}", (s * 6, 15, z), (0, s * -20, s * 34), chest); m.box(b, (s * 11, 15, z), (10, 2, 2), "plate"); m.box(b, (s * 15.6, 12, z), (1.8, 7, 1.8), "leather")
    rest = {"root": {"p": ZERO}, "chest": (-8, 0, 0), "head": (6, 0, 0), "armu_r": (22, 0, 14), "armf_r": (50, 0, 0), "weapon": (-60, 0, 0), "armu_l": (40, 0, -12), "armf_l": (34, 0, 0),
            "legu_r": (4, 0, 6), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -6), "legl_l": (-4, 0, 0)}
    biped(m, rest)
    return m


def jelly():
    """땅 위를 떠다니는 등불 해파리. 갓 속의 빛이 비친다"""
    m = el.Painted("jhmob_jelly", el.BOSS, seed=62)
    root = m.bone("root"); waist = m.bone("waist", (0, 18, 0), parent=root); chest = m.bone("chest", (0, 18, 0), parent=waist); head = m.bone("head", (0, 20, 0), parent=chest)
    m.box(head, (0, 23, 0), (18, 4, 18), "cloth"); m.box(head, (0, 27, 0), (15.4, 5, 15.4), "cloth"); m.box(head, (0, 31, 0), (11, 4, 11), "cloth"); m.box(head, (0, 33.4, 0), (6, 1.6, 6), "cloth")
    m.box(head, (0, 20.4, 0), (9, 5, 9), "ember"); m.box(head, (0, 21, 0), (19, 1.2, 19), "horn")
    for i in range(12):
        a = math.tau * i / 12
        m.box(head, (9 * math.cos(a), 20, 9 * math.sin(a)), (2.2, 2.6, 2.2), "horn")                                          # 갓의 술
    for x, z in ((-7.8, 0), (7.8, 0), (0, 7.8)): m.box(head, (x, 27, z), (0.7 if x else 5, 2.6, 5 if x else 0.7), "ember")
    for s in (1, -1): m.box(head, (s * 3.6, 26.6, -7.9), (2.6, 3.4, 0.6), "char"); m.box(head, (s * 3.2, 27.6, -8.3), (1, 1.1, 0.3), "ember")
    m.box(head, (0, 24.4, -9.1), (2.4, 1, 0.5), "char")
    tent = (("armu_r", "armf_r", 5.4, -4), ("armu_l", "armf_l", -5.4, -4), ("legu_r", "legl_r", 3.4, 4), ("legu_l", "legl_l", -3.4, 4))
    for a, b, x, z in tent:
        u = m.bone(a, (x, 19, z), parent=chest if a.startswith("arm") else root)
        m.box(u, (x, 14, z), (2.4, 10, 2.4), "plate"); m.box(u, (x, 17, z), (3.4, 2, 3.4), "horn")
        lo = m.bone(b, (x, 9.4, z), parent=u); m.box(lo, (x, 6, z), (1.8, 7, 1.8), "plate"); m.box(lo, (x, 2, z), (2.8, 2.4, 2.8), "ember")
    for x, z in ((0, -5), (0, 0), (-6, 0), (6, 0), (0, 6)): m.box(chest, (x, 13.4, z), (1, 9, 1), "leather")
    m.bone("weapon", (5.4, 4, -4), parent="armf_r")
    rest = {"root": {"p": (0, 3, 0)}, "chest": ZERO, "head": ZERO, "armu_r": (-8, 0, 8), "armf_r": (14, 0, 0), "weapon": ZERO, "armu_l": (-8, 0, -8), "armf_l": (14, 0, 0),
            "legu_r": (10, 0, 8), "legl_r": (-16, 0, 0), "legu_l": (10, 0, -8), "legl_l": (-16, 0, 0)}
    biped(m, rest)
    return m


# ── 토벌 보스: 난파선 소라게 무르간 ──

LEGS = [(f"l{i}_{s}", z) for i, z in enumerate((-5, 3, 11)) for s in "rl"]
REST = {"root": {"r": ZERO, "p": ZERO}, "body": {"r": ZERO, "p": ZERO}, "ship": {"r": ZERO, "p": ZERO}, "face": {"r": ZERO, "p": ZERO},
        **{f"{n}_{s}": (0, 0, 0) for n in ("armu", "armf", "pin") for s in "rl"}, **{n: (0, 0, 0) for n, _ in LEGS}, **{n + "k": (0, 0, 0) for n, _ in LEGS}}


def mix(**over): return {**REST, **over}


def hermit(phase):
    """phase 1: 난파선을 껍데기로 졌다 / phase 2: 선체가 부서져 늑골 사이로 심해의 빛이 샌다"""
    m = el.Painted("jhboss_hermit" + ("" if phase == 1 else "2"), el.BOSS, seed=70 + phase, dens=1.4)
    whole = phase == 1
    root = m.bone("root"); body = m.bone("body", (0, 14, 0), parent=root)
    m.box(body, (0, 14, -2), (25, 11, 20), "leather"); m.box(body, (0, 19.6, -5), (21, 3, 13), "leather"); m.box(body, (0, 9.4, -3), (19, 3, 16), "horn")
    barnacles(m, body, (-9, 21.6, -8, 3.4), (-6.4, 21.4, -10, 2.4), (9.4, 21.4, -9, 3))
    face = m.bone("face", (0, 15, -11), parent=body)
    m.box(face, (0, 14.4, -13.4), (17, 8.4, 5), "leather"); m.box(face, (0, 18.6, -14.4), (19, 2.4, 5), "leather")
    for s in (1, -1):
        n = "r" if s > 0 else "l"
        e = m.bone(f"eye_{n}", (s * 4.6, 18, -13.6), (6, 0, s * -12), face)
        m.box(e, (s * 4.6, 23, -13.6), (2.6, 9, 2.6), "leather"); m.box(e, (s * 4.6, 28.6, -13.6), (5, 5, 5), "ember"); m.box(e, (s * 4.6, 28.4, -16.2), (1.6, 3.6, 0.5), "char"); m.box(e, (s * 4.6, 31.2, -13.8), (5.8, 1.6, 5.8), "leather")
        j = m.bone(f"jaw_{n}", (s * 3, 13, -15.6), (0, 0, s * 12), face); m.box(j, (s * 3, 10.4, -16.6), (3, 6, 2.4), "leather"); m.box(j, (s * 2.6, 7, -16.8), (1.8, 2.4, 1.8), "horn")
        f = m.bone(f"feeler_{n}", (s * 7.4, 18, -15), (24, s * -26, 0), face); m.box(f, (s * 7.4, 18, -25), (1.2, 1.2, 20), "leather"); m.box(f, (s * 7.4, 18, -35.4), (2, 2, 2), "ember")
    m.box(face, (0, 12.4, -16), (5, 2, 0.6), "char")
    for side, s in (("r", 1), ("l", -1)):                                                                                  # 오른 집게가 훨씬 크다
        k = 1.25 if s > 0 else 0.9
        up = m.bone(f"armu_{side}", (s * 11.6, 15, -9), parent=body); m.box(up, (s * 15, 15, -14), (7, 7, 11), "leather")
        fo = m.bone(f"armf_{side}", (s * 16, 15, -19), (0, s * 14, 0), up)
        m.box(fo, (s * 17, 15, -19 - 7.4 * k), (13 * k, 12 * k, 14 * k), "leather"); m.box(fo, (s * 17, 15 + 6.4 * k, -19 - 6 * k), (9 * k, 1.8, 9 * k), "leather")
        m.box(fo, (s * 17, 15 - 3.4 * k, -19 - 19 * k), (9 * k, 5 * k, 12 * k), "leather"); m.box(fo, (s * 17, 15 - 3 * k, -19 - 26.4 * k), (5.6 * k, 3.6 * k, 4 * k), "leather")
        for i in range(3): m.box(fo, (s * 17, 15 - 0.4 * k, -19 - (15.4 + i * 3.6) * k), (3 * k, 1.8 * k, 2 * k), "horn")
        pin = m.bone(f"pin_{side}", (s * 17, 15 + 4 * k, -19 - 13 * k), (16, 0, 0), fo)
        m.box(pin, (s * 17, 15 + 4.6 * k, -19 - 19 * k), (8 * k, 4.4 * k, 13 * k), "leather"); m.box(pin, (s * 17, 15 + 3.6 * k, -19 - 26.6 * k), (4.6 * k, 3 * k, 4 * k), "leather")
        for i in range(2): m.box(pin, (s * 17, 15 + 2 * k, -19 - (17 + i * 4) * k), (2.6 * k, 1.8 * k, 2 * k), "horn")
        barnacles(m, fo, (s * (17 + 3 * k), 15 + 7.6 * k, -23, 3), (s * (17 - 2 * k), 15 + 7.4 * k, -27, 2.2))
    for n, z in LEGS:
        s = 1 if n.endswith("r") else -1
        u = m.bone(n, (s * 11.6, 14, z), (0, s * (z - 3) * -2.4, 0), body); m.box(u, (s * 18, 16, z), (14, 5, 5.4), "leather"); m.box(u, (s * 24, 17, z), (4.4, 6, 6), "leather")
        lo = m.bone(n + "k", (s * 24.4, 16, z), parent=u); m.box(lo, (s * 25.4, 9.4, z), (4.2, 12, 4.4), "leather"); m.box(lo, (s * 26, 2, z), (2.6, 4.6, 2.8), "horn")

    ship = m.bone("ship", (0, 18, 6), (12, 0, 7), body)
    wood = "plate"
    m.box(ship, (0, 21.6, 11), (15, 5, 28), wood)                                                                        # 용골 쪽
    if whole:
        m.box(ship, (0, 29, 11), (25, 11, 29), wood)
        for s in (1, -1):
            for z in (3, 11, 19): m.box(ship, (s * 12.8, 29.6, z), (1, 4.6, 4.6), "char"); m.box(ship, (s * 14.6, 29.6, z), (4.6, 2.8, 2.8), "char"); m.box(ship, (s * 17, 29.6, z), (0.8, 1.6, 1.6), "ember")   # 포문
    else:
        m.box(ship, (0, 30, 11), (13, 13, 22), "ember"); m.box(ship, (0, 30, 11), (8, 17, 14), "ember")                          # 심해의 심장
        for s in (1, -1):
            for i, z in enumerate((-1, 6, 13, 20)):
                b = m.bone(f"hull{i}_{'r' if s > 0 else 'l'}", (s * 8, 24, z), (0, 0, s * -8), ship)
                m.box(b, (s * 11.6, 28.6, z), (2.8, 13, 3), wood); m.box(b, (s * 9.8, 36, z), (2.6, 4.4, 2.6), wood)                # 드러난 늑골
            m.box(ship, (s * 12.2, 25.4, 9), (1.4, 3, 20), wood)
    m.box(ship, (0, 35.6, 11), (28, 3, 32) if whole else (9, 2.4, 30), wood, trim=whole)
    m.box(ship, (0, 30.4, 29.6), (17, 11, 9), wood); m.box(ship, (0, 32.6, 37), (9, 8, 7), wood)                              # 뱃머리는 뒤로 들렸다
    sprit = m.bone("sprit", (0, 36, 38), (-24, 0, 0), ship); m.box(sprit, (0, 36, 46), (2.4, 2.4, 18), wood); m.box(sprit, (0, 36, 40), (3.6, 3.6, 2), "brass")
    m.box(ship, (0, 38, -5.4), (25, 9, 9) if whole else (16, 7, 7), wood, trim=whole)                                          # 선장실
    if whole:
        for x in (-7.6, 0, 7.6): m.box(ship, (x, 38.6, -10.2), (4.6, 5, 0.8), "ember"); m.box(ship, (x, 38.6, -10.7), (0.8, 5, 0.5), "brass"); m.box(ship, (x, 38.6, -10.7), (4.6, 0.8, 0.5), "brass")
        m.box(ship, (0, 43.4, -5.4), (27.4, 1.8, 11), wood)
        for x in (-12, 12): m.box(ship, (x, 46.6, -9.4), (2, 5, 2), "brass"); m.box(ship, (x, 50, -9.4), (3.4, 3.4, 3.4), "ember")       # 선미등
        for x in range(-12, 13, 6): m.box(ship, (x, 38.8, 26), (1.6, 4, 1.6), wood)
    mast = m.bone("mast", (0, 36, 10), ZERO if whole else (18, 0, -26), ship)
    m.box(mast, (0, 50, 10), (3.4, 28 if whole else 20, 3.4), wood)
    if whole:
        m.box(mast, (0, 58, 9), (30, 2.2, 2.2), wood); m.box(mast, (0, 62, 10), (7, 3, 7), wood, trim=False); m.box(mast, (0, 67, 10), (2, 8, 2), wood)
        sail = m.bone("sail", (0, 57, 8.4), (-6, 0, 0), mast); m.box(sail, (-3, 49.4, 8.2), (20, 15, 0.8), "cloth", fray=True); m.box(sail, (10, 53, 8.2), (6, 8, 0.8), "cloth", fray=True)
        flag = m.bone("flag", (0, 69, 11), parent=mast); m.box(flag, (0, 68, 16), (0.7, 5, 9), "leather")
    else:
        m.box(mast, (0, 58, 9), (16, 2, 2), wood); sail = m.bone("sail", (0, 57, 8.4), (-6, 0, 0), mast); m.box(sail, (-3, 52, 8.2), (8, 10, 0.8), "cloth", fray=True)
    barnacles(m, ship, (-11, 37.8, 4, 4), (-8, 37.6, 8, 3), (-12, 24, 20, 3.6), (9, 37.8, 20, 3.6), (6, 37.6, 23, 2.6))
    for x, z, h in ((-12.8, -2, 9), (13, 14, 11), (-13, 16, 8), (12.8, 24, 7)): m.box(ship, (x, 35 - h / 2, z), (0.9, h, 3), "char")     # 늘어진 해초
    anchor = m.bone("anchor", (14.6, 35, 2), parent=ship)
    m.box(anchor, (15.4, 28, 2), (1.8, 13, 1.8), "char"); m.box(anchor, (15.4, 22, 2), (2, 2.4, 10), "char"); m.box(anchor, (15.4, 33, 2), (1.6, 1.6, 6), "char")
    if not whole:
        orbit = m.bone("orbit", (0, 30, 0), parent=root)
        for i in range(7):
            a = math.tau * i / 7
            x, y, z = 34 * math.cos(a), 16 + 11 * (i % 3), 34 * math.sin(a)
            b = m.bone(f"drop{i}", (x, y, z), (0, 45 * i, 0), orbit); m.box(b, (x, y, z), (2.8, 2.8, 2.8), "ember")
    moves(m, whole)
    return m


def moves(m, whole):
    def ambient(length):
        m.key("sail", "rotation", (0, ZERO), (length / 2, (10, 0, 0)), (length, ZERO)); m.key("anchor", "rotation", (0, ZERO), (length / 2, (0, 0, 7)), (length, ZERO))
        for s, a in (("r", 1), ("l", -1)):
            m.key(f"feeler_{s}", "rotation", (0, ZERO), (length / 2, (10, a * 14, 0)), (length, ZERO)); m.key(f"jaw_{s}", "rotation", *[(length * i / 6, (0, 0, a * (10 if i % 2 else 0))) for i in range(7)])
        if not whole: m.key("orbit", "rotation", (0, ZERO), (length / 2, (0, 180, 0)), (length, (0, 360, 0)))

    low = {"r": ZERO, "p": (0, -1.2, 0)}
    m.poses("idle", 3.6, "loop", [(0, REST), (1.8, mix(body=low, ship={"r": (2, 0, 2), "p": ZERO}, armu_r=(5, 0, 0), armu_l=(8, 0, 0), pin_r=(14, 0, 0), pin_l=(-8, 0, 0))), (3.6, REST)]); ambient(3.6)

    def scuttle(a):
        """이웃한 다리가 엇갈려 움직인다. 들린 다리는 무릎이 접힌다"""
        out = {}
        for i, (n, _) in enumerate(LEGS):
            s, v = (1 if n.endswith("r") else -1), a * (1 if (i // 2 + i) % 2 else -1)
            out[n] = (0, s * v * 14, s * max(0, v) * 12); out[n + "k"] = (0, 0, s * max(0, v) * -10)
        return mix(**out, body={"r": (0, 0, a * 2.4), "p": (0, abs(a) * 0.8, 0)}, ship={"r": (0, 0, a * -3), "p": ZERO}, armu_r=(8 + a * 3, 0, 0), armu_l=(8 - a * 3, 0, 0))
    m.poses("walk", 1.2, "loop", [(0, scuttle(1)), (0.3, scuttle(0)), (0.6, scuttle(-1)), (0.9, scuttle(0)), (1.2, scuttle(1))]); ambient(1.2)

    # -Z 로 뻗은 집게는 x 가 + 이면 들리고 - 이면 내려간다
    brace = {n: (0, 0, (1 if n.endswith("r") else -1) * -8) for n, _ in LEGS}
    up = mix(body={"r": (22, 0, 0), "p": (0, 4, 2)}, armu_r=(66, 0, 0), armu_l=(66, 0, 0), armf_r=(20, 0, 0), armf_l=(20, 0, 0), pin_r=(34, 0, 0), pin_l=(34, 0, 0), ship={"r": (4, 0, 0), "p": ZERO})
    down = mix(**brace, body={"r": (-14, 0, 0), "p": (0, -3, -2)}, armu_r=(-8, 0, 0), armu_l=(-8, 0, 0), armf_r=(-4, 0, 0), armf_l=(-4, 0, 0), pin_r=(-14, 0, 0), pin_l=(-14, 0, 0), ship={"r": (-6, 0, 0), "p": ZERO})
    h = HIT["slam"]
    m.poses("slam", h + 1.1, "once", [(0, REST), (0.65, up), (h - 0.12, up), (h, down), (h + 0.5, down), (h + 1.1, REST)])
    # 큰 집게로 땅을 가른다
    back = mix(body={"r": (8, -20, 6), "p": (0, 1, 2)}, armu_r=(84, 0, -10), armf_r=(24, 0, 0), pin_r=(36, 0, 0), armu_l=(-4, 0, 0), ship={"r": (0, 0, 6), "p": ZERO})
    chop = mix(**brace, body={"r": (-12, 12, -4), "p": (0, -3, -4)}, armu_r=(-6, -14, 0), armf_r=(-6, 0, 0), pin_r=(-14, 0, 0), armu_l=(12, 0, 0), ship={"r": (-6, 0, -5), "p": ZERO})
    h = HIT["fissure"]
    m.poses("fissure", h + 1.0, "once", [(0, REST), (0.55, back), (h - 0.12, back), (h, chop), (h + 0.45, chop), (h + 1.0, REST)])
    # 껍데기에 숨어 팽이처럼 돈다
    def tuck(turn, y=-7):
        folded = {n: (0, 0, (1 if n.endswith("r") else -1) * 40) for n, _ in LEGS} | {n + "k": (0, 0, (1 if n.endswith("r") else -1) * -70) for n, _ in LEGS}
        return mix(**folded, root={"r": (0, turn, 0), "p": ZERO}, body={"r": ZERO, "p": (0, y, 0)}, face={"r": (-20, 0, 0), "p": (0, -1, 8)}, armu_r=(0, 60, 0), armu_l=(0, -60, 0), armf_r=(0, 50, 0), armf_l=(0, -50, 0), pin_r=(-14, 0, 0), pin_l=(-14, 0, 0))
    h = HIT["ring"]
    m.poses("ring", h + 1.1, "once", [(0, REST), (0.55, tuck(0)), (h - 0.35, tuck(-40)), (h, tuck(200, -3)), (h + 0.25, tuck(450, -3)), (h + 0.55, tuck(660)), (h + 0.75, tuck(720)), (h + 1.1, mix(root={"r": (0, 720, 0), "p": ZERO}))])
    # 닻 부르기: 몸을 세우고 집게를 부딪친다
    wide = mix(body={"r": (30, 0, 0), "p": (0, 6, 4)}, armu_r=(40, -40, 0), armu_l=(40, 40, 0), pin_r=(34, 0, 0), pin_l=(34, 0, 0))
    clap = mix(body={"r": (24, 0, 0), "p": (0, 5, 3)}, armu_r=(44, 34, 0), armu_l=(44, -34, 0), pin_r=(-14, 0, 0), pin_l=(-14, 0, 0), ship={"r": (8, 0, 0), "p": ZERO})
    h = HIT["swords"]
    m.poses("swords", h + 0.9, "once", [(0, REST), (0.45, wide), (0.6, clap), (0.8, wide), (0.95, clap), (h - 0.15, wide), (h, down), (h + 0.4, down), (h + 0.9, REST)])

    burst = {**wide, "ship": {"r": (14, 0, 0), "p": (0, 3, 0)}}
    if whole:
        m.poses("transform", 2.1, "once", [(0, REST), (0.45, tuck(0)), *[(0.5 + 0.1 * i, {**tuck(0), "ship": {"r": (0, 0, 7 if i % 2 else -7), "p": ZERO}}) for i in range(1, 12)], (1.85, burst), (2.1, burst)])
    else:
        m.poses("emerge", 1.4, "once", [(0, burst), (0.8, burst), (1.4, REST)])
    splay = {n: (0, 0, (1 if n.endswith("r") else -1) * 34) for n, _ in LEGS} | {n + "k": (0, 0, (1 if n.endswith("r") else -1) * 50) for n, _ in LEGS}
    flat = mix(**splay, body={"r": (-6, 0, 5), "p": (0, -9, 0)}, face={"r": (-14, 0, 0), "p": ZERO}, armu_r=(4, -30, 0), armu_l=(4, 30, 0), pin_r=(26, 0, 0), pin_l=(26, 0, 0), ship={"r": (0, 0, 22), "p": ZERO})
    m.poses("death", 2.0, "once", [(0, REST), (0.4, burst), (1.0, flat), (2.0, flat)])
    m.key("root", "scale", (0, ONE), (1.6, ONE), (2.0, (1.1, 0.02, 1.1)))


# ── 이펙트 ──

def fx_anchor():
    """닻이 떨어져 박히고 둘레로 물기둥이 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_tide_sword", el.FX, seed=15, dens=1)
    m.new_anim("play", 1.6, "once")
    b, t = m.bone("anchor", (0, 0, 0), (9, 25, 7)), el.SWORD_LAND
    m.box(b, (0, 32, 0), (7, 58, 7), "plate"); m.box(b, (0, 52, 0), (30, 6, 6), "plate"); m.box(b, (0, 2, 0), (11, 10, 10), "plate")
    for s in (1, -1):
        a = m.bone(f"arm{s}", (0, 2, 0), (0, 0, s * 28), b); m.box(a, (s * 13, 3, 0), (24, 7, 7), "plate"); m.box(a, (s * 24, 10, 0), (6, 13, 11), "plate"); m.box(a, (s * 24, 18, 0), (3.4, 6, 6), "ember")
        m.box(b, (s * 16, 52, 0), (4, 8, 8), "brass"); m.box(b, (s * 4.4, 65, 0), (3, 9, 3), "brass")
    m.box(b, (0, 70, 0), (11, 3, 3), "brass"); m.box(b, (0, 61, 0), (8, 3, 8), "brass"); m.box(b, (0, 30, 0), (8, 3, 8), "ember")
    trail = m.bone("trail", (0, 74, 0), parent=b)
    for size, sides in (((22, 56, 0.1), ("north", "south")), ((0.1, 56, 22), ("east", "west"))): m.box(trail, (0, 98, 0), size, "flame", sides=sides)
    m.key("anchor", "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 3, 0)), (t + 0.12, ZERO), (1.3, ZERO), (1.6, (0, -40, 0)))
    m.key("anchor", "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (1.35, ONE), (1.6, GONE)); m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE))
    for i in range(8):
        a = math.tau * i / 8
        x, z = 24 * math.sin(a), -24 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-20, 0, 0), o)
        el.spike(m, c, x, z, 16, 7, 1.8); el.rise(m, c, t + 0.02, 20, 0.45, 0.25)
    return m


def fissure():
    m = el.fx_fissure()
    m.name = "jhfx_tide_fissure"
    return m


def build():
    out = []
    for ramps, makers in ((SAILOR, (sailor,)), (CRAB, (crab,)), (JELLY, (jelly,)), (HERMIT, (lambda: hermit(1), lambda: hermit(2))),
                          (THEMES["tide"], (fissure, lambda: el.fx_ring("jhfx_tide_ring", 72, 144, 22, 40), lambda: el.fx_ring("jhfx_tide_core", 0, 72, 13, 34), fx_anchor))):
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
    el.strip(B / "tide_mobs.png", [el.shot(m, "idle", 0, y, 10, (300, 380), 7, 19) for m in mobs for y in (180, 215)])
    act = dict(yaw=225, size=(250, 300), scale=5, mid=20)
    el.strip(B / "tide_mobs_anim.png", [el.shot(m, n, t, **act) for m in mobs for n, t in (("walk", 0.0), ("attack", 0.08), ("attack", 0.2))])
    big = dict(size=(520, 520), scale=5.4, mid=32)
    el.strip(B / "tide_boss.png", [el.shot(m, "idle", 0, y, **big) for m in (a, b) for y in (180, 222)])
    act = dict(yaw=230, size=(400, 400), scale=3.6, mid=30)
    el.strip(B / "tide_boss_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "walk", 0), (a, "slam", 1.0), (a, "slam", 1.4), (a, "fissure", 0.9), (a, "fissure", 1.2))])
    el.strip(B / "tide_boss_anim2.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "ring", 0.8), (b, "ring", 1.3), (b, "swords", 0.95), (a, "transform", 1.2), (b, "death", 1.4))])
    el.strip(B / "tide_fx.png", [el.shot(fx[0], "play", 0.62, 235, 25, (520, 400), 1.9, 10), el.shot(fx[1], "play", 0.4, 200, 35, (520, 400), 1.6, 10), el.shot(fx[3], "play", 0.3, 200, 15, (300, 400), 2.4, 80), el.shot(fx[3], "play", 0.7, 200, 15, (400, 400), 4, 34)])


if __name__ == "__main__":
    main()
