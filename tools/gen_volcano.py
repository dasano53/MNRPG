"""화산 모델 생성기: 용암날개 새끼용·흑요 거인·용의 사제, 최종 토벌 보스 '화산룡 이그람' 1·2단계, 용불 이펙트 5종.
칠하는 법과 이펙트 뼈대는 gen_ember_lord.py, 몬스터의 동작은 gen_blossom.py 의 biped 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_volcano.py [--preview]
출력: models/boss/jhmob_{drake,obsidian,priest}.bbmodel, jhboss_dragon{,2}.bbmodel, models/fx/jhfx_dragon_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/volcano_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 뼈에 준 각도에 동작 값이 더해진다. x 회전이 + 면 앞으로 뻗은 것은 들리고 위로 선 것은 뒤로 눕는다.
공격 동작의 타격 시각(HIT)은 dungeons.yml 의 volcano_dragon windup 과 같아야 하고, 불숨이 쓸고 가는 시간(SWEEP)과 각도(FAN)는 Boss.java 와 같아야 한다.
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import biped
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.3, "fissure": 1.1, "ring": 1.3, "swords": 1.5, "breath": 1.4, "share": 3.0}
SWEEP, FAN = 1.5, 55
LAVA = THEMES["dragon"]["ember"]
BLOOD = [(84, 4, 18), (140, 8, 28), (196, 24, 40), (236, 66, 64), (255, 168, 146)]
BONE = [(70, 54, 48), (112, 90, 76), (158, 132, 108), (202, 178, 146), (238, 222, 192)]
SCALES = [(24, 18, 24), (42, 30, 36), (64, 44, 50), (92, 64, 66), (132, 96, 90)]
WING = [(70, 14, 18), (106, 24, 22), (146, 40, 28), (184, 64, 38), (216, 98, 56), (240, 146, 90)]
IRON = [(48, 34, 28), (96, 66, 48), (150, 104, 66), (206, 156, 100), (240, 208, 160)]
NIGHT = [(12, 8, 14), (22, 14, 22), (34, 22, 32), (52, 34, 44)]
DRAKE = dict(leather=[(66, 24, 26), (100, 38, 34), (142, 60, 44), (186, 96, 64)], plate=SCALES, cloth=WING, horn=BONE, brass=IRON, char=NIGHT, ember=LAVA)
OBSIDIAN = dict(plate=[(18, 14, 28), (32, 24, 46), (52, 40, 70), (82, 66, 104), (134, 114, 156)], leather=[(40, 32, 40), (60, 48, 56), (84, 68, 74), (112, 94, 96)], cloth=WING, horn=BONE, brass=IRON, char=NIGHT, ember=LAVA)
PRIEST = dict(cloth=[(40, 14, 22), (62, 20, 28), (90, 28, 34), (120, 40, 42), (152, 60, 54), (188, 92, 74)], leather=[(28, 20, 28), (44, 32, 40), (64, 48, 54), (90, 70, 72)], plate=SCALES, horn=BONE, brass=IRON, char=NIGHT, ember=LAVA)
DRAGON = dict(plate=SCALES, leather=[(56, 26, 30), (86, 38, 38), (122, 56, 48), (162, 84, 64)], cloth=WING, horn=BONE, brass=IRON, char=NIGHT, ember=LAVA)
DRAGON2 = {**DRAGON, "plate": [(16, 10, 18), (30, 18, 28), (48, 28, 40), (74, 42, 56), (116, 66, 78)], "cloth": [(60, 4, 22), (96, 8, 32), (142, 16, 44), (186, 32, 58), (222, 66, 82), (248, 130, 128)], "ember": BLOOD}


# ── 사냥터 몬스터 ──

def drake():
    """두 발로 뛰는 새끼용. 팔이 곧 날개"""
    m = el.Painted("jhmob_drake", el.BOSS, seed=100, dens=1.6)
    root = m.bone("root"); waist = m.bone("waist", (0, 15, 0), parent=root)
    m.box(waist, (0, 16, 2), (9, 8, 10), "leather"); m.box(waist, (0, 13, 1), (6, 3, 9), "horn")
    prev, z = waist, 6.5
    for i, w in enumerate((6, 4.6, 3.2, 2)):
        t = m.bone(f"tail{i}", (0, 16, z), (-10 + i * 7, 0, 0), prev); m.box(t, (0, 16, z + 4), (w, w, 9), "leather"); m.box(t, (0, 16 + w / 2 + 0.7, z + 4), (1, 1.8, 5), "plate"); z += 8; prev = t
    m.box(prev, (0, 16, z + 1), (5, 0.9, 4), "ember")
    chest = m.bone("chest", (0, 17, -2), parent=waist)
    m.box(chest, (0, 19, -5), (10.4, 9.6, 9), "leather"); m.box(chest, (0, 16.4, -6), (7, 5.4, 7.6), "horn"); m.box(chest, (0, 18, -9.8), (3, 3.6, 0.6), "ember")
    for z, h in ((-7, 3), (-3.4, 3.8), (0.4, 3)): m.box(chest, (0, 23.6 + h / 2, z), (1.2, h, 2.4), "plate")
    neck = m.bone("neck", (0, 21, -8), (24, 0, 0), chest); m.box(neck, (0, 22, -12), (5.4, 6, 9), "leather"); m.box(neck, (0, 25.4, -12), (1, 2, 6), "plate")
    head = m.bone("head", (0, 22.6, -16), (-20, 0, 0), neck)
    m.box(head, (0, 24, -18), (8, 6.4, 7), "leather"); m.box(head, (0, 23.4, -23.6), (5.6, 3.6, 5.6), "leather"); m.box(head, (0, 25.4, -23.6), (2.4, 1, 5), "plate")
    jaw = m.bone("jaw", (0, 21.4, -18), (-8, 0, 0), head); m.box(jaw, (0, 20.8, -22.6), (4.8, 1.4, 7), "leather"); m.box(jaw, (0, 21.6, -22.6), (3.4, 0.4, 5.6), "ember")
    for s in (1, -1):
        m.box(head, (s * 4, 25, -19.6), (0.7, 1.6, 2.2), "ember"); m.box(head, (s * 2.2, 21.4, -25.8), (0.8, 1.6, 0.8), "horn")
        h = m.bone(f"horn_{'r' if s > 0 else 'l'}", (s * 2.8, 26.6, -15.6), (-26, s * 14, 0), head); m.box(h, (s * 2.8, 27, -12), (1.8, 1.8, 7), "horn"); m.box(h, (s * 2.8, 27.4, -7.6), (1.1, 1.1, 3), "ember")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 5, 22, -5), parent=chest); m.box(up, (s * 5.8, 17, -5), (2.6, 10.6, 3), "leather"); m.box(up, (s * 5.8, 17, 0.6), (0.7, 10, 8), "cloth", fray=True)
        fo = m.bone(f"armf_{side}", (s * 5.8, 12, -5), parent=up); m.box(fo, (s * 5.8, 6, -5), (2, 12.6, 2.2), "leather"); m.box(fo, (s * 5.8, 6.4, 2), (0.7, 12, 11.6), "cloth", fray=True); m.box(fo, (s * 5.8, 11, -7.4), (1.2, 1.4, 3), "horn"); m.box(fo, (s * 5.8, -0.8, -5), (1.2, 2.6, 1.4), "horn")
        leg = m.bone(f"legu_{side}", (s * 4, 15, 2), parent=root); m.box(leg, (s * 4.4, 11, 2), (5, 8.4, 7), "leather"); m.box(leg, (s * 7, 12, 2), (0.8, 5, 4.6), "plate")
        lo = m.bone(f"legl_{side}", (s * 4.4, 7.2, 3), parent=leg); m.box(lo, (s * 4.4, 4, 3.4), (2.8, 6.6, 3.2), "leather"); m.box(lo, (s * 4.4, 0.9, 1), (4.6, 1.8, 7), "leather")
        for x in (-1.5, 0, 1.5): m.box(lo, (s * 4.4 + x, 0.7, -3.4), (0.9, 1.3, 2.2), "horn")
    m.bone("weapon", (5.8, 0, -5), parent="armf_r")
    rest = {"root": {"p": ZERO}, "chest": (6, 0, 0), "head": (0, 0, 0), "armu_r": (-24, 0, 26), "armf_r": (30, 0, -10), "weapon": ZERO, "armu_l": (-24, 0, -26), "armf_l": (30, 0, 10),
            "legu_r": ZERO, "legl_r": ZERO, "legu_l": ZERO, "legl_l": ZERO}
    biped(m, rest)
    return m


def obsidian():
    """흑요석이 엉겨 일어선 거인. 틈마다 용암이 흐르고 왼팔이 유난히 크다"""
    m = el.Painted("jhmob_obsidian", el.BOSS, seed=101, dens=1.6)
    root = m.bone("root"); waist = m.bone("waist", (0, 14, 0), parent=root)
    m.box(waist, (0, 15.4, 0), (11, 6, 9), "leather"); m.box(waist, (0, 18, 0), (8.6, 3, 7.4), "ember")
    chest = m.bone("chest", (0, 19, 0), parent=waist)
    m.box(chest, (0, 25, 0), (19, 11, 12.6), "plate"); m.box(chest, (0, 25, -6.5), (9, 6.4, 1), "ember")
    for x, y, a in ((-4.4, 26, 24), (4, 23.6, -20), (0.6, 28.4, 8)):
        b = m.bone(f"crust{y}", (x, y, -7), (0, 0, a), chest); m.box(b, (x, y, -7), (7, 4, 1.8), "plate")
    m.box(chest, (0, 31, 1), (16, 3, 10), "leather")
    for x, z, h, a in ((-6, 3, 9, 16), (5, 4, 11, -14), (-1, 6, 7, 4), (8.4, 0, 6, -26), (-9, -1, 7, 28)):
        b = m.bone(f"shard{x}", (x, 31, z), (-10, 0, a), chest); m.box(b, (x, 31 + h / 2, z), (3.2, h, 3.2), "plate"); m.box(b, (x, 32 + h, z), (1.8, 2.6, 1.8), "ember")
    head = m.bone("head", (0, 29, -4), parent=chest)
    m.box(head, (0, 30.6, -7.6), (8.4, 7, 7), "plate"); m.box(head, (0, 33.8, -8), (9.6, 2, 7.6), "plate"); m.box(head, (0, 30.8, -11.3), (6.4, 1.7, 0.6), "ember"); m.box(head, (0, 27.6, -10.4), (6, 2, 2), "leather")
    for side, s in (("r", 1), ("l", -1)):
        k = 1 if s > 0 else 1.35
        up = m.bone(f"armu_{side}", (s * 10.4, 28, 0), parent=chest); m.box(up, (s * 12.4, 24, 0), (6 * k, 9, 7 * k), "plate"); m.box(up, (s * 12.4, 19, 0), (3.6 * k, 2, 4 * k), "ember")
        fo = m.bone(f"armf_{side}", (s * 12.4, 18, 0), parent=up); m.box(fo, (s * 12.4, 12.6, 0), (7 * k, 10, 8 * k), "plate"); m.box(fo, (s * 12.4, 12.6, -4.2 * k), (2 * k, 6, 0.8), "ember"); m.box(fo, (s * 12.4, 6, 0), (8 * k, 5, 9 * k), "leather")
        for z in (-3, 0, 3): m.box(fo, (s * (12.4 + 4 * k), 8, z * k), (1.6, 3, 1.8), "plate")
        leg = m.bone(f"legu_{side}", (s * 4.4, 13.4, 0), parent=root); m.box(leg, (s * 5, 10.4, 0), (6.4, 6, 7), "plate"); m.box(leg, (s * 5, 7, 0), (3.6, 1.6, 4), "ember")
        lo = m.bone(f"legl_{side}", (s * 5, 6.6, 0), parent=leg); m.box(lo, (s * 5, 3.2, -0.4), (8, 6.4, 9), "plate")
    m.bone("weapon", (12.4, 6, 0), parent="armf_r")
    rest = {"root": {"p": ZERO}, "chest": (-10, 0, 0), "head": (8, 0, 0), "armu_r": (14, 0, 10), "armf_r": (28, 0, 0), "weapon": ZERO, "armu_l": (10, 0, -12), "armf_l": (24, 0, 0),
            "legu_r": (2, 0, 4), "legl_r": (-4, 0, 0), "legu_l": (-2, 0, -4), "legl_l": (-2, 0, 0)}
    biped(m, rest)
    return m


def priest():
    """용의 머리뼈를 쓴 사제. 용 발톱이 불덩이를 움켜쥔 지팡이"""
    m = el.Painted("jhmob_priest", el.BOSS, seed=102)
    root = m.bone("root"); waist = m.bone("waist", (0, 14, 0), parent=root)
    m.box(waist, (0, 15.4, 0), (9.4, 4, 6.6), "cloth"); m.box(waist, (0, 16.6, 0), (10.4, 1.6, 7.4), "brass"); m.box(waist, (0, 8.6, 0.6), (11, 11, 8), "cloth", fray=True)
    m.box(waist, (0, 9, -3.8), (4.4, 12, 0.8), "leather"); m.box(waist, (0, 13, -4.4), (2.6, 2.6, 0.6), "ember")
    chest = m.bone("chest", (0, 18, 0), parent=waist)
    m.box(chest, (0, 21.6, 0), (10.6, 8.4, 6.4), "cloth"); m.box(chest, (0, 25.4, 0.4), (14, 3, 9), "plate")
    for s in (1, -1):
        for i, h in enumerate((5, 4)): b = m.bone(f"spine{i}{s}", (s * (5.4 + i * 1.8), 26.6, 1 + i * 2), (-20, 0, s * -(24 + i * 16)), chest); m.box(b, (s * (5.4 + i * 1.8), 26.6 + h / 2, 1 + i * 2), (1.4, h, 1.4), "horn")
    m.box(chest, (0, 22.4, -3.5), (3, 7, 0.8), "leather"); m.box(chest, (0, 23.4, -4), (2, 2, 0.6), "ember"); m.box(chest, (0, 17, 4), (12, 18, 1), "cloth", fray=True)
    head = m.bone("head", (0, 27, 0), parent=chest)
    m.box(head, (0, 30.4, 0.6), (7.4, 7, 7), "cloth"); m.box(head, (0, 29.6, -3), (5.4, 4.4, 0.8), "char")
    m.box(head, (0, 33.6, -2), (7.4, 4, 8), "horn"); m.box(head, (0, 32.6, -7.6), (5, 2.6, 5), "horn"); m.box(head, (0, 33.8, -9.6), (2.4, 0.7, 1), "char")                 # 이마에 얹은 용 머리뼈
    for s in (1, -1):
        m.box(head, (s * 1.7, 29.8, -3.6), (1.5, 0.9, 0.4), "ember"); m.box(head, (s * 2.7, 34, -5.7), (1.8, 1.6, 0.6), "char"); m.box(head, (s * 1.8, 30.8, -9.4), (0.8, 1.6, 0.8), "horn")
        h = m.bone(f"horn_{'r' if s > 0 else 'l'}", (s * 3, 35, 1), (-22, s * 18, 0), head); m.box(h, (s * 3, 35.2, 4.4), (1.8, 1.8, 7), "horn"); m.box(h, (s * 3, 35.8, 9), (1.2, 1.2, 3.4), "horn")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 6, 24.6, 0), parent=chest); m.box(up, (s * 6.8, 21.4, 0), (4, 7.4, 4.8), "cloth")
        fo = m.bone(f"armf_{side}", (s * 6.8, 18, 0), parent=up); m.box(fo, (s * 6.8, 15.2, 0), (5, 6, 6), "cloth", fray=True); m.box(fo, (s * 6.8, 11.6, 0), (2.6, 2.6, 3), "leather")
        if side == "r":
            w = m.bone("weapon", (6.8, 11.6, 0), parent=fo)
            m.box(w, (6.8, 16, 0), (1.5, 34, 1.5), "leather"); m.box(w, (6.8, 32, 0), (2.6, 2, 2.6), "brass"); m.box(w, (6.8, 37.4, 0), (4.4, 4.4, 4.4), "ember")
            for i in range(4):
                a = 90 * i; c = m.bone(f"claw{i}", (6.8, 33, 0), (0, a, 0), w); d = m.bone(f"clawt{i}", (6.8, 33, -1), (-30, 0, 0), c); m.box(d, (6.8, 35.4, -1.4), (1.2, 5, 1.2), "horn"); m.box(d, (6.8, 38.6, -0.6), (0.9, 2.6, 0.9), "horn")
        else: m.box(fo, (-6.8, 9, -1), (2.6, 2.6, 2.6), "ember")
        leg = m.bone(f"legu_{side}", (s * 2.6, 13, 0), parent=root); m.box(leg, (s * 2.6, 9.6, 0), (4, 6.4, 4.6), "leather")
        lo = m.bone(f"legl_{side}", (s * 2.6, 6.4, 0), parent=leg); m.box(lo, (s * 2.6, 3.6, 0), (3.6, 6, 4), "leather"); m.box(lo, (s * 2.6, 1, -1), (4.4, 2, 6.4), "brass")
    rest = {"root": {"p": ZERO}, "chest": (-6, 0, 0), "head": (4, 0, 0), "armu_r": (24, 0, 10), "armf_r": (40, 0, 0), "weapon": (-58, 0, 0), "armu_l": (46, 0, -8), "armf_l": (40, 0, 0),
            "legu_r": (3, 0, 2), "legl_r": (-5, 0, 0), "legu_l": (-3, 0, -2), "legl_l": (-3, 0, 0)}
    biped(m, rest)
    return m


# ── 최종 토벌: 화산룡 이그람 ──

NECK = [f"n{i}" for i in range(4)]
TAIL = [f"t{i}" for i in range(6)]
LEGS = [a + b + "_" + s for a in "fb" for b in "ul" for s in "rl"]
SIDES = (("r", 1), ("l", -1))
CURVE = {"n0": (44, 0, 0), "n1": (14, 0, 0), "n2": (-22, 0, 0), "n3": (-26, 0, 0), "head": (-14, 0, 0)}


def wings(up=44, back=20, fold=-38, tip=-34, y2=-6):
    """up: 어깨를 드는 각, back: 뒤로 젖힘, fold·tip: 둘째·셋째 마디를 뒤로 접는 각"""
    return {k: v for s, a in SIDES for k, v in ((f"w0_{s}", (0, a * -back, a * up)), (f"w1_{s}", (0, a * fold, a * y2)), (f"w2_{s}", (0, a * tip, 0)))}


REST = {"root": {"r": ZERO, "p": ZERO}, "body": {"r": ZERO, "p": ZERO}, **CURVE, "jaw": (0, 0, 0), **wings(), **{n: (0, 0, 0) for n in TAIL}, **{n: (0, 0, 0) for n in LEGS}}


def mix(**over): return {**REST, **over}


def dragon(phase):
    """phase 1: 식은 용암을 두른 검은 용 / phase 2: 비늘이 갈라져 핏빛 불이 새고 등에 혈월을 진다"""
    whole = phase == 1
    m = el.Painted("jhboss_dragon" + ("" if whole else "2"), el.BOSS, seed=110 + phase, dens=1)
    crack = "leather" if whole else "ember"
    root = m.bone("root"); body = m.bone("body", (0, 26, 6), parent=root)
    m.box(body, (0, 29, -6), (24, 22, 20), "plate"); m.box(body, (0, 28, 11), (20, 18, 18), "plate"); m.box(body, (0, 27, 24), (17, 15, 12), "plate")
    for i, (z, w) in enumerate(((-14, 17), (-8, 18), (-2, 17), (4, 16), (10, 15), (16, 14), (22, 12))): m.box(body, (0, 18.4 + i * 0.35, z), (w, 4, 5.2), "horn")
    m.box(body, (0, 29, -16.4), (15, 15, 3), "leather"); m.box(body, (0, 29, -18), (8, 8, 1.4), "ember")                                                    # 가슴의 불
    for z, h, w in ((-13, 8, 5), (-6, 10, 6), (2, 9, 6), (10, 8, 5), (18, 7, 5), (26, 6, 4)):
        b = m.bone(f"spine{z}", (0, 38 if z < 6 else 36, z), (26, 0, 0), body); y = 38 if z < 6 else 36; m.box(b, (0, y + h / 2, z), (2.2, h, w), "plate"); m.box(b, (0, y + h, z), (1.2, 3, w * 0.5), "ember" if not whole else "horn")
    for s in (1, -1):
        for z in (-10, -4, 9, 15): m.box(body, (s * (12.3 if z < 0 else 10.3), 30, z), (1, 10, 1.6), crack)
        m.box(body, (s * 10, 36, -7), (9, 7, 13), "plate")
    prev, z, y = body, -15.0, 34.0
    for i, (n, w) in enumerate(zip(NECK, (15, 13, 11.4, 10.4))):
        b = m.bone(n, (0, y, z), (0, 0, 0), prev); m.box(b, (0, y, z - 5), (w, w * 1.05, 12.4), "plate"); m.box(b, (0, y - w * 0.54, z - 5), (w * 0.7, 2, 10.6), "horn")
        sp = m.bone(f"ns{i}", (0, y + w / 2, z - 5), (28, 0, 0), b); m.box(sp, (0, y + w / 2 + 3, z - 5), (1.8, 7 - i * 0.6, 4.4), "plate")
        for s in (1, -1): m.box(b, (s * (w / 2 + 0.2), y, z - 5), (0.8, w * 0.5, 1.4), crack)
        z -= 10.4; prev = b
    head = m.bone("head", (0, y, z), (0, 0, 0), prev)
    m.box(head, (0, y + 1, z - 6), (14, 11, 13), "plate"); m.box(head, (0, y - 0.4, z - 17), (10, 7, 11), "plate"); m.box(head, (0, y + 3.8, z - 17), (4, 2, 11), "leather"); m.box(head, (0, y + 4, z - 22), (6, 2.4, 3), "horn")
    m.box(head, (0, y + 7.4, z - 5), (9, 2.4, 11), "plate")
    for s, a in SIDES:
        m.box(head, (a * 6.4, y + 3, z - 10.4), (2.2, 2.6, 4.4), "ember"); m.box(head, (a * 6.8, y + 3, z - 11), (2, 2.8, 0.9), "char"); m.box(head, (a * 6.4, y + 5.2, z - 10), (3.2, 1.8, 7), "horn"); m.box(head, (a * 2.4, y + 2.2, z - 22.7), (1.6, 1.4, 0.5), "ember")
        for zz in (-13, -16.4, -19.8): m.box(head, (a * 4.4, y - 4.6, z + zz), (1.2, 3 + (zz == -19.8) * 1.6, 1.4), "horn")
        h = m.bone(f"horn_{s}", (a * 5, y + 6, z), (-34, a * 16, 0), head)
        m.box(h, (a * 5, y + 6.4, z + 6), (4.2, 4.2, 13), "horn"); h2 = m.bone(f"horn2_{s}", (a * 5, y + 6.4, z + 11.6), (26, a * -12, 0), h); m.box(h2, (a * 5, y + 6.4, z + 16), (3, 3, 10), "horn"); m.box(h2, (a * 5, y + 6.4, z + 22.4), (1.7, 1.7, 5), "ember" if not whole else "horn")
        c = m.bone(f"cheek_{s}", (a * 7, y - 1, z - 1), (-8, a * -30, 0), head); m.box(c, (a * 7, y - 1, z + 3), (1.6, 3, 9), "horn"); m.box(c, (a * 7, y - 5, z + 1), (1.4, 2.4, 6), "horn")
    jaw = m.bone("jaw", (0, y - 3, z - 5), (0, 0, 0), head)
    m.box(jaw, (0, y - 5, z - 13), (8.6, 3, 17), "plate"); m.box(jaw, (0, y - 3.3, z - 13), (6, 0.6, 15), "ember"); m.box(jaw, (0, y - 7.4, z - 19), (2, 3, 2), "horn")
    for a in (1, -1): m.box(jaw, (a * 3.6, y - 2.6, z - 20.4), (1.2, 3, 1.2), "horn")
    prev, z, y = body, 29.0, 27.0
    for i, (n, w) in enumerate(zip(TAIL, (13, 11, 9, 7.4, 5.8, 4.2))):
        b = m.bone(n, (0, y, z), (0, 0, 0), prev); m.box(b, (0, y, z + 6), (w, w, 14), "plate"); m.box(b, (0, y - w * 0.52, z + 6), (w * 0.66, 1.4, 12), "horn")
        sp = m.bone(f"ts{i}", (0, y + w / 2, z + 6), (30, 0, 0), b); m.box(sp, (0, y + w / 2 + 2.4, z + 6), (1.6, 5.6 - i * 0.5, 4), "plate" if whole else "ember")
        z += 12; prev = b
    for a, ln in ((0, 13), (38, 9), (-38, 9)): b = m.bone(f"spade{a}", (0, y, z), (0, a, 0), prev); m.box(b, (0, y, z + ln / 2), (3.4, 2, ln), "horn" if whole else "ember")
    for s, a in SIDES:                                                                                                      # 날개: 어깨 → 손목 → 끝
        w0 = m.bone(f"w0_{s}", (a * 10, 38, -8), (0, 0, 0), body)
        m.box(w0, (a * 22, 38, -8), (26, 5, 5), "plate"); m.box(w0, (a * 24, 37.6, 5), (22, 0.9, 24), "cloth", fray=True)
        w1 = m.bone(f"w1_{s}", (a * 34, 38, -8), (0, 0, 0), w0)
        m.box(w1, (a * 49, 38, -8), (32, 3.8, 3.8), "plate"); m.box(w1, (a * 48, 37.7, 8), (28, 0.8, 30), "cloth", fray=True); m.box(w1, (a * 34, 40, -12), (3, 3, 8), "horn")
        for k, ang in enumerate((24, 8)): f = m.bone(f"bone{k}_{s}", (a * (36 + k * 14), 38.2, -7), (0, a * ang, 0), w1); m.box(f, (a * (36 + k * 14), 38.4, 8), (1.7, 1.7, 29), "leather")
        w2 = m.bone(f"w2_{s}", (a * 64, 38, -8), (0, 0, 0), w1)
        m.box(w2, (a * 78, 38, -8), (30, 2.6, 2.6), "plate"); m.box(w2, (a * 76, 37.8, 5.6), (24, 0.7, 24), "cloth", fray=True); m.box(w2, (a * 94, 38, -8), (4, 1.6, 1.6), "horn")
        f = m.bone(f"bone3_{s}", (a * 65, 38.2, -7), (0, a * 10, 0), w2); m.box(f, (a * 65, 38.3, 8), (1.5, 1.5, 28), "leather")
        for n, x, zz, top, k in (("f", 10, -10, 25, 1), ("b", 9, 18, 26, 1.12)):
            u = m.bone(f"{n}u_{s}", (a * x, top, zz), (0, 0, 0), body); m.box(u, (a * (x + 2.4), top - 5, zz), (9 * k, 15, 11 * k), "plate"); m.box(u, (a * (x + 2.4 + 4.6 * k), top - 4, zz), (0.8, 7, 2), crack)
            lo = m.bone(f"{n}l_{s}", (a * (x + 2.4), top - 12, zz + 1), (0, 0, 0), u); m.box(lo, (a * (x + 2.4), 7, zz + 1.4), (6.6, 12, 7), "plate"); m.box(lo, (a * (x + 2.4), 2, zz - 2), (10, 4, 13), "plate")
            for t in (-3.4, 0, 3.4): m.box(lo, (a * (x + 2.4) + t, 1.4, zz - 10), (2, 2.6, 5), "horn")
    if not whole:
        moon = m.bone("moon", (0, 72, 26), parent=root)
        for i in range(9): dy = -16 + 4 * i; m.box(moon, (0, 72 + dy, 26), (2 * math.sqrt(max(4, 324 - dy * dy)), 4, 1.6), "ember")
    moves(m, whole)
    return m


def moves(m, whole):
    tau = math.tau
    def sway(ph, amp=8, droop=0): return {n: (droop, amp * math.sin(ph - i * 0.9), 0) for i, n in enumerate(TAIL)}
    def ambient(length):
        if not whole: m.key("moon", "scale", (0, ONE), (length / 2, (1.06, 1.06, 1)), (length, ONE))
    m.poses("idle", 4.0, "loop", [(k, mix(**sway(tau * k / 4), **wings(up=44 + 5 * math.sin(tau * k / 4)), body={"r": ZERO, "p": (0, -0.8 * math.sin(tau * k / 4), 0)}, n1=(14 + 3 * math.sin(tau * k / 4), 4 * math.cos(tau * k / 4), 0), jaw=(-5 - 4 * math.sin(tau * k / 4), 0, 0))) for k in range(5)]); ambient(4)

    def stride(k):
        s, c = math.sin(tau * k / 4), math.cos(tau * k / 4)
        return mix(**sway(tau * k / 4, 12), body={"r": (0, 3 * s, 2 * c), "p": (0, -1 + abs(c), 0)}, n0=(38, 5 * s, 0), n1=(14, 4 * s, 0),
                   fu_r=(26 * s, 0, 0), fl_r=(-max(0, 24 * c), 0, 0), fu_l=(-26 * s, 0, 0), fl_l=(-max(0, -24 * c), 0, 0), bu_r=(-24 * s, 0, 0), bl_r=(-max(0, -22 * c), 0, 0), bu_l=(24 * s, 0, 0), bl_l=(-max(0, 22 * c), 0, 0))
    m.poses("walk", 1.6, "loop", [(1.6 * k / 4, stride(k)) for k in range(5)]); ambient(1.6)

    spread = wings(up=34, back=0, fold=-10, tip=-8)
    high = wings(up=62, back=-6, fold=-8, tip=-10, y2=-14)
    beat = wings(up=-16, back=-4, fold=-4, tip=-6, y2=-10)
    # 앞발을 들어 온몸으로 내려찍는다
    rear = mix(**high, body={"r": (32, 0, 0), "p": (0, 9, 6)}, n0=(20, 0, 0), n1=(0, 0, 0), n2=(-30, 0, 0), n3=(-26, 0, 0), jaw=(-26, 0, 0), fu_r=(50, 0, 0), fl_r=(-60, 0, 0), fu_l=(50, 0, 0), fl_l=(-60, 0, 0), bu_r=(-32, 0, 0), bu_l=(-32, 0, 0), t0=(-22, 0, 0), t1=(-10, 0, 0))
    stomp = mix(**beat, body={"r": (-9, 0, 0), "p": (0, -5, -4)}, n0=(16, 0, 0), n1=(4, 0, 0), n2=(-6, 0, 0), n3=(-8, 0, 0), head=(-6, 0, 0), jaw=(-34, 0, 0), fu_r=(22, 0, 6), fl_r=(-14, 0, 0), fu_l=(22, 0, -6), fl_l=(-14, 0, 0), bu_r=(12, 0, 0), bu_l=(12, 0, 0), t0=(14, 0, 0))
    h = HIT["slam"]
    m.poses("slam", h + 1.1, "once", [(0, REST), (0.65, rear), (h - 0.14, rear), (h, stomp), (h + 0.5, stomp), (h + 1.1, REST)])
    # 앞발톱으로 땅을 찢는다
    cock = mix(body={"r": (12, -14, 8), "p": (0, 2, 3)}, fu_r=(74, 0, 14), fl_r=(-50, 0, 0), n0=(36, 14, 0), n1=(14, 8, 0), jaw=(-14, 0, 0), **wings(up=48, back=10, fold=-30, tip=-30))
    rip = mix(body={"r": (-8, 16, -5), "p": (0, -3, -5)}, fu_r=(44, -20, 0), fl_r=(-2, 0, 0), fu_l=(-10, 0, 0), n0=(28, -10, 0), n1=(8, -8, 0), jaw=(-30, 0, 0), **wings(up=14, back=10, fold=-30, tip=-30))
    h = HIT["fissure"]
    m.poses("fissure", h + 1.0, "once", [(0, REST), (0.55, cock), (h - 0.12, cock), (h, rip), (h + 0.45, rip), (h + 1.0, REST)])
    # 꼬리로 한 바퀴 휩쓴다
    def spin(turn, lag): return mix(root={"r": (0, turn, 0), "p": ZERO}, **{n: (4, lag, 0) for n in TAIL}, **spread, n0=(30, -lag * 2, 0), jaw=(-16, 0, 0), body={"r": ZERO, "p": (0, -3, 0)})
    h = HIT["ring"]
    m.poses("ring", h + 1.1, "once", [(0, REST), (0.6, spin(-30, 9)), (h - 0.15, spin(-40, 12)), (h + 0.1, spin(130, -13)), (h + 0.4, spin(320, -9)), (h + 0.65, spin(360, 0)), (h + 1.1, mix(root={"r": (0, 360, 0), "p": ZERO}))])
    # 날개를 치며 울부짖어 불덩이를 부른다
    roar = mix(**high, body={"r": (16, 0, 0), "p": (0, 4, 3)}, n0=(50, 0, 0), n1=(20, 0, 0), n2=(0, 0, 0), n3=(-6, 0, 0), head=(6, 0, 0), jaw=(-40, 0, 0), fu_r=(-14, 0, 0), fu_l=(-14, 0, 0), bu_r=(-16, 0, 0), bu_l=(-16, 0, 0))
    roar2 = {**roar, **beat, "body": {"r": (12, 0, 0), "p": (0, 1, 2)}}
    h = HIT["swords"]
    m.poses("swords", h + 0.9, "once", [(0, REST), (0.4, roar), (0.65, roar2), (0.95, roar), (1.2, roar2), (h - 0.1, roar), (h, roar2), (h + 0.35, roar2), (h + 0.9, REST)])
    # 불숨: 숨을 들이켰다가 왼쪽에서 오른쪽으로 쓸어 낸다 (Boss.breath 의 판정과 같은 각도·시간)
    inhale = mix(**wings(up=52, back=20, fold=-40, tip=-30), body={"r": (10, 0, 0), "p": (0, 2, 5)}, n0=(64, 0, 0), n1=(34, 0, 0), n2=(-40, 0, 0), n3=(-46, 0, 0), head=(-16, 0, 0), jaw=(-6, 0, 0))
    def blow(yaw): return mix(**spread, body={"r": (-4, yaw * 0.3, 0), "p": (0, -2, -3)}, n0=(18, yaw * 0.25, 0), n1=(4, yaw * 0.2, 0), n2=(-10, yaw * 0.15, 0), n3=(-14, yaw * 0.1, 0), head=(-12, 0, 0), jaw=(-44, 0, 0))
    h = HIT["breath"]
    m.poses("breath", h + SWEEP + 0.8, "once", [(0, REST), (0.7, inhale), (h - 0.2, inhale), (h, blow(FAN)), (h + SWEEP, blow(-FAN)), (h + SWEEP + 0.8, REST)])
    # 낙인: 한 사람을 노려보며 날개로 몸을 띄웠다가 내리꽂는다
    def hover(k, flap): return mix(**(high if flap else beat), root={"r": ZERO, "p": (0, 14 * k, 0)}, body={"r": (18, 0, 0), "p": ZERO}, n0=(24, 0, 0), n1=(4, 0, 0), n2=(-20, 0, 0), n3=(-24, 0, 0), head=(-12, 0, 0), jaw=(-20, 0, 0), fu_r=(-30, 0, 0), fl_r=(-30, 0, 0), fu_l=(-30, 0, 0), fl_l=(-30, 0, 0), bu_r=(-34, 0, 0), bl_r=(-20, 0, 0), bu_l=(-34, 0, 0), bl_l=(-20, 0, 0), t0=(-16, 0, 0))
    h = HIT["share"]
    m.poses("share", h + 1.1, "once", [(0, REST), (0.4, hover(0.2, True)), *[(0.4 + 0.3 * i, hover(min(1.3, 0.25 + 0.2 * i), i % 2 == 0)) for i in range(1, 8)], (h - 0.15, hover(1.4, True)), (h, {**stomp, "root": {"r": ZERO, "p": ZERO}}), (h + 0.5, stomp), (h + 1.1, REST)])

    thrash = lambda s: mix(**(high if s > 0 else spread), body={"r": (8, s * 8, s * 6), "p": (0, -3, 0)}, n0=(30, s * 20, 0), n1=(20, s * 14, 0), n2=(-6, s * -18, 0), head=(0, s * 14, s * 14), jaw=(-38, 0, 0), t0=(0, s * -14, 0), t2=(0, s * 20, 0))
    if whole:
        m.poses("transform", 2.1, "once", [(0, REST), *[(0.35 + 0.22 * i, thrash(1 if i % 2 else -1)) for i in range(7)], (1.85, roar), (2.1, roar)])
    else:
        m.poses("emerge", 1.4, "once", [(0, roar), (0.4, roar2), (0.8, roar), (1.4, REST)]); m.key("moon", "scale", (0, GONE), (0.3, GONE), (0.9, (1.3, 1.3, 1)), (1.4, ONE))
    fall = mix(**wings(up=-22, back=20, fold=-20, tip=-20), body={"r": (-4, 0, 14), "p": (0, -14, 0)}, n0=(-14, 16, 0), n1=(-10, 12, 0), n2=(-2, 8, 0), n3=(6, 6, 0), head=(8, 0, 20), jaw=(-22, 0, 0), fu_r=(40, 0, 30), fu_l=(40, 0, -34), bu_r=(-30, 0, 30), bu_l=(-30, 0, -34), t0=(-6, 14, 0), t1=(-4, 12, 0))
    m.poses("death", 2.0, "once", [(0, REST), (0.4, thrash(1)), (0.7, thrash(-1)), (1.2, fall), (2.0, fall)])
    m.key("root", "scale", (0, ONE), (1.65, ONE), (2.0, (1.1, 0.02, 1.1)))


# ── 이펙트 ──

def fx_meteor():
    """불덩이 바위가 떨어져 깨지고 둘레로 불길이 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_dragon_sword", el.FX, seed=19, dens=1)
    m.new_anim("play", 1.6, "once")
    t = el.SWORD_LAND
    b = m.bone("rock", (0, 12, 0))
    for i, (w, h, d, a) in enumerate(((26, 20, 22, 0), (20, 28, 18, 34), (18, 18, 28, 66))): r = m.bone(f"lump{i}", (0, 12, 0), (a * 0.4, a, a * 0.6), b); m.box(r, (0, 12, 0), (w, h, d), "char"); m.box(r, (0, 12, 0), (w * 0.7, h + 1.4, d * 0.7), "ember")
    trail = m.bone("trail", (0, 20, 0))
    for size, sides in (((34, 84, 0.1), ("north", "south")), ((0.1, 84, 34), ("east", "west"))): m.box(trail, (0, 62, 0), size, "flame", sides=sides)
    for n in ("rock", "trail"): m.key(n, "position", (0, (60, 190, 0)), (t, ZERO), (1.6, ZERO))
    m.key("rock", "rotation", (0, ZERO), (t, (220, 90, 0)), (1.6, (220, 90, 0))); m.key("rock", "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (t + 0.02, ONE), (t + 0.1, (1.25, 0.6, 1.25)), (1.1, (1.2, 0.5, 1.2)), (1.5, GONE), (1.6, GONE))
    m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE), (1.6, GONE))
    for i in range(10):
        a = math.tau * i / 10
        x, z = 26 * math.sin(a), -26 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-26, 0, 0), o)
        el.spike(m, c, x, z, 18, 7, 1.8); el.rise(m, c, t + 0.02, 20, 0.45, 0.25)
    return m


def fx_breath():
    """부채꼴로 쓸고 지나가는 불숨. 길이 16칸, SWEEP 초 동안 +FAN 도에서 -FAN 도까지 돈다"""
    m = el.Painted("jhfx_dragon_breath", el.FX, seed=23, dens=1)
    m.new_anim("play", SWEEP + 0.3, "once")
    fan = m.bone("fan")
    m.key(fan, "rotation", (0, (0, FAN, 0)), (SWEEP, (0, -FAN, 0)), (SWEEP + 0.3, (0, -FAN - 6, 0)))
    for i in range(9):                                                                                                     # 멀수록 굵어지는 불기둥
        z, w = -34 - 26 * i, 14 + 10 * i
        b = m.bone(f"puff{i}", (0, w * 0.4, z), (0, 0, 0), fan)
        y = w * 0.42
        m.box(b, (0, y, z), (w, w * 0.9, 0.1), "flame", sides=("north", "south"))
        for a in (45, -45): c = m.bone(f"p{i}_{a}", (0, y, z), (0, a, 0), b); m.box(c, (0, y, z), (w * 1.1, w * 0.95, 0.1), "flame", sides=("north", "south"))
        m.box(b, (0, y * 0.8, z), (w * 0.34, w * 0.3, 20), "ember"); m.box(b, (0, 0.5, z), (w * 0.9, 0.5, 26), "char", sides=("up",)); m.box(b, (0, 0.8, z), (w * 0.4, 0.5, 26), "ember", sides=("up",))
        t = 0.03 * i
        flick = [(t + 0.06 + 0.12 * k, ((1.12, 1.18, 1) if k % 2 else (0.92, 0.88, 1))) for k in range(int((SWEEP - t) / 0.12))]
        m.key(b, "scale", (0, GONE), (max(0.001, t), GONE), *flick, (SWEEP + 0.02 * i, ONE), (SWEEP + 0.1 + 0.02 * i, GONE), (SWEEP + 0.3, GONE))
    return m


def fissure():
    m = el.fx_fissure()
    m.name = "jhfx_dragon_fissure"
    return m


def build():
    out = []
    for ramps, makers in ((DRAKE, (drake,)), (OBSIDIAN, (obsidian,)), (PRIEST, (priest,)), (DRAGON, (lambda: dragon(1),)), (DRAGON2, (lambda: dragon(2),)),
                          (THEMES["dragon"], (fissure, lambda: el.fx_ring("jhfx_dragon_ring", 72, 144, 24, 46), lambda: el.fx_ring("jhfx_dragon_core", 0, 72, 14, 38), fx_meteor, fx_breath))):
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
    el.strip(B / "volcano_mobs.png", [el.shot(m, "idle", 0, y, 10, (320, 360), 6, 20) for m in mobs for y in (180, 220)])
    act = dict(yaw=225, size=(260, 300), scale=4.6, mid=20)
    el.strip(B / "volcano_mobs_anim.png", [el.shot(m, n, t, **act) for m in mobs for n, t in (("walk", 0.0), ("attack", 0.08), ("attack", 0.2))])
    el.strip(B / "volcano_boss.png", [el.shot(m, "idle", 0, y, 12, (620, 520), 3.6, 40) for m in (a, b) for y in (180, 225)])
    act = dict(yaw=230, size=(460, 420), scale=2.4, mid=44)
    el.strip(B / "volcano_boss_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "walk", 0.4), (a, "slam", 1.0), (a, "slam", 1.4), (a, "fissure", 0.8), (a, "fissure", 1.2))])
    el.strip(B / "volcano_boss_anim2.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "ring", 1.4), (b, "breath", 1.0), (b, "breath", 2.1), (a, "share", 2.6), (b, "death", 1.5))])
    el.strip(B / "volcano_fx.png", [el.shot(fx[1], "play", 0.4, 200, 35, (520, 400), 1.6, 10), el.shot(fx[3], "play", 0.4, 200, 15, (400, 400), 2.4, 60), el.shot(fx[4], "play", 0.75, 200, 40, (560, 400), 1.5, 10), el.shot(fx[4], "play", 0.2, 200, 40, (560, 400), 1.5, 10)])


if __name__ == "__main__":
    main()
