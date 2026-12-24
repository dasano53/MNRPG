"""벚꽃섬 모델 생성기: 달토끼·꽃도깨비·석등 정령, 보스 '구미호 은월' 1·2단계, 달빛 이펙트 4종. 칠하는 법과 이펙트 뼈대는 gen_ember_lord.py 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_blossom.py [--preview]
출력: models/boss/jhmob_{moon_rabbit,dokkaebi,lantern}.bbmodel, jhboss_fox{,2}.bbmodel, models/fx/jhfx_moon_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/blossom_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 공격 동작의 타격 시각(HIT)은 dungeons.yml 의 moon_fox windup 과 같아야 한다.
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.2, "fissure": 1.1, "ring": 1.3, "swords": 1.5}
PINK = [(110, 34, 70), (170, 60, 104), (222, 98, 140), (246, 146, 178), (255, 190, 210), (255, 226, 236)]
WHITE = [(186, 176, 208), (204, 196, 222), (222, 215, 235), (230, 226, 240), (246, 244, 252), (255, 255, 255)]
MOONLIT = THEMES["moon"]["ember"]
GOLD = [(94, 54, 20), (150, 94, 30), (204, 146, 48), (240, 194, 84), (255, 234, 150)]
RABBIT = dict(cloth=WHITE, horn=PINK, leather=[(30, 40, 92), (48, 66, 140), (76, 104, 190), (124, 156, 228)], brass=GOLD, ember=PINK,
              char=[(44, 28, 40), (60, 40, 54), (84, 58, 72), (110, 78, 92)], plate=[(92, 54, 30), (132, 82, 46), (172, 114, 66), (206, 150, 92), (232, 186, 128)])
GOBLIN = dict(cloth=[(120, 30, 66), (170, 50, 92), (214, 84, 124), (240, 130, 160), (252, 180, 198), (255, 216, 226)],
              leather=[(20, 86, 92), (32, 122, 124), (54, 164, 158), (104, 206, 190)], horn=[(150, 96, 30), (190, 130, 44), (226, 170, 66), (246, 206, 104), (255, 236, 160)],
              brass=GOLD, plate=[(66, 38, 30), (98, 58, 42), (134, 84, 58), (172, 116, 80), (208, 156, 112)], ember=GOLD,
              char=[(38, 22, 34), (54, 32, 46), (76, 46, 62), (100, 64, 82)])
LANTERN = dict(plate=[(62, 66, 84), (92, 98, 116), (126, 132, 150), (164, 170, 184), (206, 210, 218)], brass=PINK[1:], cloth=PINK, horn=PINK, leather=PINK[:4],
               ember=[(200, 90, 40), (244, 150, 60), (255, 200, 100), (255, 236, 170), (255, 252, 226)], char=[(44, 48, 62), (58, 62, 78), (76, 82, 98), (98, 104, 120)])
FOX = dict(cloth=WHITE, horn=PINK, leather=[(52, 34, 92), (78, 52, 128), (110, 78, 168), (152, 118, 206)], brass=GOLD, ember=MOONLIT,
           char=[(36, 22, 60), (54, 34, 84), (78, 52, 112), (106, 76, 144)], plate=[(70, 50, 116), (104, 78, 156), (144, 114, 196), (188, 160, 226), (228, 208, 246)])


# ── 두 발로 걷는 몬스터 ──

def rabbit():
    """달에서 내려온 토끼. 떡메를 양손으로 든다"""
    m = el.Painted("jhmob_moon_rabbit", el.BOSS, seed=40)
    root = m.bone("root"); waist = m.bone("waist", (0, 7, 0), parent=root)
    m.box(waist, (0, 9.4, 0), (11, 7, 9), "cloth"); m.box(waist, (0, 9, 5.4), (4.6, 4.6, 3.6), "cloth")                     # 꼬리
    chest = m.bone("chest", (0, 12, 0), parent=waist)
    m.box(chest, (0, 14.4, 0), (9.6, 6, 8), "cloth"); m.box(chest, (0, 14.2, 0.2), (10.6, 5.6, 8.6), "leather")              # 조끼
    m.box(chest, (0, 14, -4.3), (3.6, 5.8, 0.6), "cloth"); m.box(chest, (0, 11.4, 0), (11.2, 1.6, 9.4), "horn"); m.box(chest, (0, 11.2, -5), (3, 2.4, 0.9), "brass")
    head = m.bone("head", (0, 17.4, 0), parent=chest)
    m.box(head, (0, 22, -0.4), (11, 9, 9.4), "cloth"); m.box(head, (0, 20, -5.6), (5.6, 3.6, 1.8), "cloth")
    m.box(head, (0, 21.6, -6.4), (1.8, 1.1, 0.8), "horn")
    for s in (1, -1):
        m.box(head, (s * 3.4, 23, -5.3), (1.9, 2.6, 0.6), "ember"); m.box(head, (s * 4.7, 20.2, -5.2), (1.8, 1.2, 0.5), "horn")
        ear = m.bone(f"ear_{'r' if s > 0 else 'l'}", (s * 2.8, 26, 0.6), (-8, 0, s * -9), head)
        m.box(ear, (s * 2.9, 30.4, 0.6), (3.8, 9.6, 2), "cloth"); m.box(ear, (s * 2.9, 30, -0.6), (2, 7.4, 0.5), "horn")
        tip = m.bone(f"tip_{'r' if s > 0 else 'l'}", (s * 2.9, 35, 0.6), (0, 0, 0) if s > 0 else (-70, 0, 0), ear)           # 한쪽 귀는 접혔다
        m.box(tip, (s * 2.9, 36.8, 0.6), (3.2, 4.4, 1.8), "cloth"); m.box(tip, (s * 2.9, 36.4, -0.5), (1.6, 3, 0.5), "horn")
    for x, y in ((-3.8, 26.8), (-5.4, 25.8), (-4.6, 28)): m.box(head, (x, y, -3.4), (1.9, 1.7, 1.9), "horn")                 # 귀밑 벚꽃
    m.box(head, (-4.6, 26.8, -4.2), (1.1, 1.1, 1.1), "brass")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 5.4, 16.4, 0), parent=chest)
        m.box(up, (s * 6.2, 14, 0), (3.2, 5.4, 3.6), "leather"); fo = m.bone(f"armf_{side}", (s * 6.2, 11.6, 0), parent=up)
        m.box(fo, (s * 6.2, 9.6, 0), (3.4, 4.6, 3.8), "cloth")
        if side == "r":                                                                                                 # 떡메
            w = m.bone("weapon", (6.2, 8.4, 0), parent=fo)
            m.box(w, (6.2, 17, 0), (1.5, 24, 1.5), "plate"); m.box(w, (6.2, 28, 0), (6.4, 6.4, 12), "plate")
            for z in (-5, 5): m.box(w, (6.2, 28, z), (7, 7, 1.6), "brass")
            m.box(w, (6.2, 24, 0), (2.4, 1.6, 2.4), "horn")
        leg = m.bone(f"legu_{side}", (s * 3, 7, 0), parent=root); m.box(leg, (s * 3.2, 5, 0), (4.4, 5, 5.4), "cloth")
        lo = m.bone(f"legl_{side}", (s * 3.2, 3, 0), parent=leg); m.box(lo, (s * 3.2, 1.3, -1.8), (4.2, 2.6, 8.4), "cloth")
    rest = {"root": {"p": ZERO}, "chest": (-4, 0, 0), "head": (4, 0, 0), "armu_r": (28, 0, 8), "armf_r": (50, 0, 0), "weapon": (-44, 0, 0), "armu_l": (20, 0, -8), "armf_l": (40, 0, 0),
            "legu_r": ZERO, "legl_r": ZERO, "legu_l": ZERO, "legl_l": ZERO, "ear_r": (-8, 0, -9), "ear_l": (-8, 0, 9)}
    biped(m, rest, hop=5)
    return m


def dokkaebi():
    """벚나무 아래 사는 외뿔 도깨비. 둥근 못을 박은 방망이"""
    m = el.Painted("jhmob_dokkaebi", el.BOSS, seed=41)
    root = m.bone("root"); waist = m.bone("waist", (0, 13, 0), parent=root)
    m.box(waist, (0, 15, 0), (14, 7, 10), "leather"); m.box(waist, (0, 13.6, 0), (15, 4, 11), "horn")                       # 호피 아랫도리
    for x in (-5, 0, 5): m.box(waist, (x, 13.4, -5.7), (1.4, 4, 0.5), "char"); m.box(waist, (x + 1, 13.4, 5.7), (1.4, 4, 0.5), "char")
    m.box(waist, (0, 10.4, -5.4), (6, 5, 0.8), "horn"); m.box(waist, (0, 16, 0), (15.4, 1.8, 11.4), "cloth")
    chest = m.bone("chest", (0, 18, 0), parent=waist)
    m.box(chest, (0, 22.6, 0), (16, 10, 11), "leather"); m.box(chest, (0, 19.6, -5.4), (10, 5, 1.4), "leather")             # 볼록한 배
    m.box(chest, (0, 26.8, 1), (18, 3.4, 11), "plate"); m.box(chest, (4, 23, -5.8), (3, 11, 0.8), "plate")                 # 어깨끈
    for x, y, z in ((-8, 29, -3), (-6, 29.4, 1), (-9, 28.8, 2)): m.box(chest, (x, y, z), (3.4, 2, 3.4), "cloth")          # 어깨에 쌓인 꽃
    head = m.bone("head", (0, 28, -1), parent=chest)
    m.box(head, (0, 32.6, -2), (12, 9.4, 10), "leather"); m.box(head, (0, 30, -7.2), (8, 4, 1.4), "leather")
    m.box(head, (0, 29.4, -8), (6.4, 1.2, 0.6), "char")
    m.box(head, (0, 32, -8), (3, 2.6, 2), "leather")
    for s in (1, -1):
        m.box(head, (s * 2.4, 30.4, -8.2), (1.2, 2.2, 1), "horn")                                                         # 삐죽 솟은 아랫니
        m.box(head, (s * 3.2, 34, -7.2), (2.8, 1.9, 0.6), "ember"); m.box(head, (s * 3, 34, -7.6), (1, 1.4, 0.4), "char")
        m.box(head, (s * 3.4, 35.8, -7.3), (4.4, 1.4, 1.2), "char"); m.box(head, (s * 6.8, 32.6, -1.6), (2, 4, 3), "leather")
    m.box(head, (0, 38, -1), (13, 3.6, 11), "char"); m.box(head, (0, 33.6, 3.6), (13, 9.6, 2.6), "char")                   # 더벅머리
    for s in (1, -1): m.box(head, (s * 6, 34.8, -1), (2, 7, 7), "char")
    horn = m.bone("horn", (0, 39, -4), (-14, 0, 0), head)
    m.box(horn, (0, 41.4, -4), (4, 4, 4), "horn"); m.box(horn, (0, 44.4, -4), (2.6, 3.4, 2.6), "horn"); m.box(horn, (0, 46.6, -4), (1.4, 2, 1.4), "horn")
    for x, z in ((5, -4), (6.4, -2.4), (4.2, -1.6)): m.box(head, (x, 40.4, z), (2.4, 1.8, 2.4), "cloth")
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 9, 26, 0), parent=chest); m.box(up, (s * 10, 22, 0), (5.4, 9, 6), "leather")
        fo = m.bone(f"armf_{side}", (s * 10, 18, 0), parent=up); m.box(fo, (s * 10, 14.6, 0), (6, 7.6, 6.6), "leather"); m.box(fo, (s * 10, 16.4, 0), (6.8, 2.6, 7.4), "cloth")
        m.box(fo, (s * 10, 9.8, 0), (5.4, 3.4, 5.8), "leather")
        if side == "r":                                                                                                 # 도깨비방망이
            w = m.bone("weapon", (10, 10, 0), parent=fo)
            m.box(w, (10, 13, 0), (2.4, 12, 2.4), "char"); m.box(w, (10, 6.6, 0), (3.4, 2, 3.4), "brass")
            m.box(w, (10, 22, 0), (5, 8, 5), "plate"); m.box(w, (10, 29, 0), (6.6, 8, 6.6), "plate"); m.box(w, (10, 33.8, 0), (5, 2, 5), "plate")
            for y in (18.6, 25.4): m.box(w, (10, y, 0), (6.4, 1.6, 6.4), "brass")
            for y in (28, 31.4):
                for dx, dz in ((3.4, 0), (-3.4, 0), (0, 3.4), (0, -3.4)): m.box(w, (10 + dx, y, dz), (1.5, 1.5, 1.5), "brass")
        leg = m.bone(f"legu_{side}", (s * 4, 12, 0), parent=root); m.box(leg, (s * 4.2, 9, 0), (6, 7, 7), "leather")
        lo = m.bone(f"legl_{side}", (s * 4.2, 6, 0), parent=leg); m.box(lo, (s * 4.2, 3.8, 0), (5.4, 5.6, 6), "leather"); m.box(lo, (s * 4.2, 1, -1.2), (6, 2, 8.6), "plate")
    rest = {"root": {"p": ZERO}, "chest": (-10, 0, 0), "head": (8, 0, 0), "armu_r": (20, 0, 12), "armf_r": (46, 0, 0), "weapon": (-32, 0, 0), "armu_l": (14, 0, -14), "armf_l": (26, 0, 0),
            "legu_r": (4, 0, 5), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -5), "legl_l": (-4, 0, 0)}
    biped(m, rest)
    return m


def lantern():
    """밤마다 걸어 다니는 석등. 불집이 얼굴이다"""
    m = el.Painted("jhmob_lantern", el.BOSS, seed=42)
    root = m.bone("root"); waist = m.bone("waist", (0, 9, 0), parent=root)
    m.box(waist, (0, 10, 0), (13, 3, 13), "plate"); m.box(waist, (0, 12.4, 0), (9, 2, 9), "char")
    chest = m.bone("chest", (0, 13, 0), parent=waist)
    m.box(chest, (0, 16.4, 0), (7, 7, 7), "plate"); m.box(chest, (0, 20.6, 0), (12, 2.4, 12), "plate")
    m.box(chest, (0, 14.8, 0), (8.4, 1.6, 8.4), "brass")
    head = m.bone("head", (0, 21.6, 0), parent=chest)
    m.box(head, (0, 26.4, 0), (8.6, 8.6, 8.6), "ember")                                                                 # 불집
    for sx in (1, -1):
        for sz in (1, -1): m.box(head, (sx * 5, 26.4, sz * 5), (2.4, 9.4, 2.4), "plate")
        m.box(head, (sx * 2.2, 27.6, -4.6), (1.7, 3, 0.6), "char")                                                         # 눈
    m.box(head, (0, 24, -4.6), (3.4, 1, 0.6), "char"); m.box(head, (0, 22.4, 0), (12.6, 1.4, 12.6), "char")
    m.box(head, (0, 32, 0), (18, 2.4, 18), "plate"); m.box(head, (0, 34.2, 0), (13, 2.4, 13), "plate"); m.box(head, (0, 36.4, 0), (8, 2.4, 8), "plate")
    for sx in (1, -1):
        for sz in (1, -1): m.box(head, (sx * 8.4, 33.6, sz * 8.4), (2.6, 2.4, 2.6), "plate")                               # 들린 추녀
    m.box(head, (0, 39, 0), (3.6, 3.2, 3.6), "plate"); m.box(head, (0, 41.2, 0), (2, 1.6, 2), "ember")
    for x, y, z, w in ((-5.4, 34, -5.6, 4), (4.6, 36, -2, 3), (-3, 38, 1, 2.6), (6, 33.8, 6, 4)): m.box(head, (x, y, z), (w, 1.4, w), "horn")   # 내려앉은 꽃잎
    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 6, 20, 0), parent=chest); m.box(up, (s * 8, 17, 0), (4, 7, 4.4), "plate")
        fo = m.bone(f"armf_{side}", (s * 8, 14, 0), parent=up); m.box(fo, (s * 8, 10.6, 0), (6, 7, 6.6), "plate"); m.box(fo, (s * 8, 13, 0), (6.6, 1.4, 7.2), "brass")
        m.box(fo, (s * 8, 7, 0), (4, 0.8, 4.4), "ember")
        leg = m.bone(f"legu_{side}", (s * 3.4, 9, 0), parent=root); m.box(leg, (s * 3.4, 6.6, 0), (4.4, 5, 4.8), "char")
        lo = m.bone(f"legl_{side}", (s * 3.4, 4.6, 0), parent=leg); m.box(lo, (s * 3.4, 2, -0.4), (6, 4, 7.4), "plate")
    m.bone("weapon", (8, 8, 0), parent="armf_r")
    rest = {"root": {"p": ZERO}, "chest": (-3, 0, 0), "head": (0, 0, 0), "armu_r": (10, 0, 14), "armf_r": (30, 0, 0), "weapon": ZERO, "armu_l": (10, 0, -14), "armf_l": (30, 0, 0),
            "legu_r": ZERO, "legl_r": ZERO, "legu_l": ZERO, "legl_l": ZERO}
    biped(m, rest)
    return m


def biped(m, rest, hop=0.0):
    """idle·walk·attack·spawn·death. 모두 같은 뼈 이름을 쓴다. hop: 걸을 때 깡충 뛰는 높이"""
    def mix(**over): return {**rest, **over}
    cx, cy, cz = rest["chest"]
    hx, hy, hz = rest["head"]
    m.poses("idle", 2.4, "loop", [(0, rest), (1.2, mix(chest=(cx - 3, cy, cz), head=(hx + 3, 0, 4))), (2.4, rest)])

    def stride(a, y):
        return mix(legu_r=(a, 0, 3), legl_r=(-abs(a) * 0.9 if a < 0 else -6, 0, 0), legu_l=(-a, 0, -3), legl_l=(-6 if a < 0 else -abs(a) * 0.9, 0, 0),
                   chest=(cx - 5, a * 0.25, a * 0.12), root={"p": (0, y, 0)})
    if hop:
        up = mix(legu_r=(-34, 0, 3), legl_r=(-20, 0, 0), legu_l=(-34, 0, -3), legl_l=(-20, 0, 0), chest=(cx - 14, 0, 0), root={"p": (0, hop, 0)}, ear_r=(-34, 0, -9), ear_l=(-34, 0, 9))
        crouch = mix(legu_r=(30, 0, 3), legl_r=(-26, 0, 0), legu_l=(30, 0, -3), legl_l=(-26, 0, 0), chest=(cx - 4, 0, 0), root={"p": (0, -0.6, 0)}, ear_r=(8, 0, -9), ear_l=(8, 0, 9))
        m.poses("walk", 0.7, "loop", [(0, crouch), (0.3, up), (0.6, crouch), (0.7, crouch)])
    else:
        m.poses("walk", 1.0, "loop", [(0, stride(30, -0.8)), (0.25, stride(0, 0)), (0.5, stride(-30, -0.8)), (0.75, stride(0, 0)), (1.0, stride(30, -0.8))])
    # 바닐라 근접 공격은 피해가 먼저 들어가므로 들어 올리는 동작을 아주 짧게 한다
    lift = mix(armu_r=(150, 0, 4), armf_r=(30, 0, 0), armu_l=(120, 0, -4), armf_l=(30, 0, 0), chest=(cx + 16, -8, 0), weapon=tuple(v * 0.6 for v in rest["weapon"]))
    cut = mix(armu_r=(62, 0, -12), armf_r=(8, 0, 0), armu_l=(50, 0, 10), armf_l=(20, 0, 0), chest=(cx - 24, 12, 0), head=(hx + 14, 0, 0), weapon=(rest["weapon"][0] and -96, 0, 0),
              legu_r=(-20, 0, 4), legu_l=(30, 0, -4), legl_l=(-28, 0, 0), root={"p": (0, -1, -1.5)})
    m.poses("attack", 0.65, "once", [(0, rest), (0.08, lift), (0.18, cut), (0.34, cut), (0.65, rest)])
    m.poses("spawn", 0.9, "once", [(0, mix(root={"p": (0, 9, 0)}, chest=(cx - 20, 0, 0))), (0.4, mix(root={"p": (0, -1.4, 0)}, legu_r=(30, 0, 4), legl_r=(-40, 0, 0), legu_l=(30, 0, -4), legl_l=(-40, 0, 0))), (0.9, rest)])
    m.key("root", "scale", (0, (0.2, 0.2, 0.2)), (0.3, ONE), (0.9, ONE))
    down = mix(chest=(-60, 0, 10), head=(-24, 0, 12), armu_r=(20, 0, 24), armf_r=(10, 0, 0), armu_l=(20, 0, -24), legu_r=(30, 0, 8), legl_r=(-90, 0, 0), legu_l=(30, 0, -8), legl_l=(-90, 0, 0), root={"p": (0, -4, 0)})
    m.poses("death", 0.95, "once", [(0, rest), (0.15, mix(chest=(cx + 20, 0, 6), head=(hx + 20, 0, 0))), (0.55, down), (0.95, down)])
    m.key("root", "scale", (0, ONE), (0.6, ONE), (0.95, (1, 0.04, 1)))


# ── 보스: 구미호 은월 ──

FOX_REST = {"root": {"p": ZERO}, "body": {"r": ZERO, "p": ZERO}, "neck": (0, 0, 0), "head": (0, 0, 0), "jaw": (0, 0, 0),
            **{f"{a}{b}_{s}": (0, 0, 0) for a in "fb" for b in "ul" for s in "rl"}, "tails": (0, 0, 0)}


def fmix(**over): return {**FOX_REST, **over}


def fox(phase):
    """phase 1: 꼬리 셋을 늘어뜨린 흰 여우 / phase 2: 아홉 꼬리를 펼치고 달무리를 등에 진다"""
    m = el.Painted("jhboss_fox" + ("" if phase == 1 else "2"), el.BOSS, seed=50 + phase, dens=1.5)
    full = phase == 2
    root = m.bone("root"); body = m.bone("body", (0, 20, 2), parent=root)
    m.box(body, (0, 21.4, -7), (12, 13, 12), "cloth"); m.box(body, (0, 21, 4), (10, 11, 12), "cloth"); m.box(body, (0, 21.6, 12), (11, 12, 7), "cloth")
    m.box(body, (0, 28, 1), (6, 1.4, 20), "horn")                                                                       # 등줄기 분홍 갈기
    for z, h in ((-10, 5), (-5, 4), (0, 3.4), (5, 2.8)): m.box(body, (0, 28.6 + h / 2, z), (3, h, 4.2), "cloth")
    m.box(body, (0, 21, -13.4), (11, 12, 3), "cloth"); m.box(body, (0, 17, -14.6), (7, 7, 2.4), "cloth")                   # 가슴 털
    for s in (1, -1):
        m.box(body, (s * 6.4, 24, -7), (0.9, 6, 8), "leather"); m.box(body, (s * 6.7, 24, -7), (0.7, 2.6, 4), "ember")       # 어깨 문양
        m.box(body, (s * 5.8, 22.6, 11.6), (0.8, 5, 5), "leather"); m.box(body, (s * 6, 22.6, 11.6), (0.8, 2.2, 2.2), "ember")
    neck = m.bone("neck", (0, 25, -12), (0, 0, 0), body)
    m.box(neck, (0, 29, -13.6), (8.6, 11, 9), "cloth"); m.box(neck, (0, 25.4, -14), (10.6, 3, 10.6), "leather")            # 목줄과 방울
    for x in (-3.8, 0, 3.8): m.box(neck, (x, 23.6 - (x == 0), -19.6), (2.6, 2.6, 2.4), "brass")
    head = m.bone("head", (0, 33, -14), parent=neck)
    m.box(head, (0, 35.4, -17), (11, 9.4, 9.6), "cloth"); m.box(head, (0, 33.2, -23.6), (5.4, 4, 5), "cloth"); m.box(head, (0, 35.2, -23), (3.4, 1.4, 5.6), "horn")
    m.box(head, (0, 34.8, -26.4), (2.2, 1.6, 1), "char")
    m.box(head, (0, 38.6, -22), (2, 2.4, 0.6), "ember")                                                                 # 이마의 달
    for s in (1, -1):
        n = "r" if s > 0 else "l"
        m.box(head, (s * 5.8, 33.4, -15.4), (2.4, 6, 6), "cloth"); m.box(head, (s * 3.5, 36.2, -21.8), (4, 2.6, 0.5), "char"); m.box(head, (s * 3.3, 36.2, -22.2), (2.6, 1.4, 0.5), "ember")
        m.box(head, (s * 3.8, 37.3, -22), (3.6, 0.8, 0.6), "horn"); m.box(head, (s * 3.6, 33.6, -21.9), (2.4, 0.7, 0.5), "horn")   # 눈썹과 볼 화장
        ear = m.bone(f"ear_{n}", (s * 3.6, 39.4, -15.6), (4, s * -8, s * -14), head)
        m.box(ear, (s * 3.8, 42.4, -15.6), (4.8, 6.4, 2.4), "cloth"); m.box(ear, (s * 3.8, 47, -15.6), (3, 4, 2), "cloth"); m.box(ear, (s * 3.8, 49.6, -15.6), (1.6, 2, 1.6), "horn")
        m.box(ear, (s * 3.8, 43, -17), (2.6, 5.6, 0.5), "horn")
    jaw = m.bone("jaw", (0, 32, -20), parent=head); m.box(jaw, (0, 30.8, -23), (4.4, 1.6, 5), "cloth"); m.box(jaw, (0, 31.7, -23), (3, 0.4, 3.6), "horn")
    for s in (1, -1): m.box(head, (s * 1.9, 31, -25.4), (0.8, 1.8, 0.8), "cloth")
    for x, y, z in ((5, 41, -19.4), (6.6, 40, -18), (4.6, 41.4, -17.2)): m.box(head, (x, y, z), (2.4, 1.8, 2.4), "horn")       # 귀밑 꽃
    m.box(head, (5.4, 41.2, -18.4), (1.3, 1.6, 1.3), "brass")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"fu_{side}", (s * 4, 18, -8), parent=body); m.box(u, (s * 4.4, 14, -8), (5, 10, 6.4), "cloth")
        lo = m.bone(f"fl_{side}", (s * 4.4, 9.6, -8), parent=u); m.box(lo, (s * 4.4, 6.4, -8), (3.6, 8, 4), "cloth"); m.box(lo, (s * 4.4, 3.6, -8), (4.2, 3, 4.6), "leather")
        m.box(lo, (s * 4.4, 1.2, -9.2), (5, 2.4, 6.6), "cloth"); m.box(lo, (s * 4.4, 6.4, -8), (4.4, 1.4, 4.8), "brass")
        u = m.bone(f"bu_{side}", (s * 4, 20, 11), parent=body); m.box(u, (s * 4.6, 15.6, 11), (5.6, 11, 9), "cloth")
        lo = m.bone(f"bl_{side}", (s * 4.4, 10, 14), parent=u); m.box(lo, (s * 4.4, 6.4, 14.4), (3.6, 8.4, 4), "cloth"); m.box(lo, (s * 4.4, 3.4, 14.2), (4.2, 3, 4.6), "leather")
        m.box(lo, (s * 4.4, 1.2, 13), (5, 2.4, 6.6), "cloth")
    tails = m.bone("tails", (0, 25, 14.6), parent=body)
    spread = [(0, 52), (30, 62), (-30, 62)] if not full else [(0, 24), (22, 28), (-22, 28), (44, 32), (-44, 32), (64, 40), (-64, 40), (84, 50), (-84, 50)]
    for i, (fan, lean) in enumerate(spread):
        a = m.bone(f"t{i}", (0, 25, 14.6), (lean, 0, -fan), tails); y = 25
        m.box(a, (0, y + 5, 14.6), (4.6, 11, 4.6), "cloth")
        b = m.bone(f"t{i}b", (0, y + 10, 14.6), (14 if full else 18, 0, 0), a); m.box(b, (0, y + 16, 14.6), (7, 13, 7), "cloth")
        c = m.bone(f"t{i}c", (0, y + 22, 14.6), (-34 if full else -44, 0, 0), b); m.box(c, (0, y + 26.6, 14.6), (6, 10, 6), "horn"); m.box(c, (0, y + 32.6, 14.6), (3.4, 4, 3.4), "ember" if full else "horn")
    if full:
        halo = m.bone("halo", (0, 34, 9), parent=body)                                                                    # 달무리
        for i in range(16):
            b = m.bone(f"h{i}", (0, 34, 9), (0, 0, 360 * i / 16), halo)
            m.box(b, (0, 34 + 21, 9), (8.6, 1.8 if i % 2 else 3, 1.2), "ember")
        orbit = m.bone("orbit", (0, 26, 0), parent=root)                                                                   # 여우불
        for i in range(6):
            t = math.tau * i / 6
            x, y, z = 27 * math.cos(t), 20 + 8 * (i % 3), 27 * math.sin(t)
            b = m.bone(f"fire{i}", (x, y, z), (0, 45, 0), orbit); m.box(b, (x, y, z), (2.6, 2.6, 2.6), "ember"); m.box(b, (x, y + 2.2, z), (1.4, 2, 1.4), "ember")
    fox_moves(m, full, len(spread))
    return m


def fox_moves(m, full, n):
    def sway(length, size=7, times=1):
        for i in range(n):
            s = size if i % 2 else -size
            m.key(f"t{i}", "rotation", *[(length * k / (4 * times), (0, 0, s * math.sin(math.pi * k / 2 + i))) for k in range(4 * times + 1)])
            m.key(f"t{i}c", "rotation", *[(length * k / (4 * times), (s * math.cos(math.pi * k / 2 + i), 0, s)) for k in range(4 * times + 1)])
        if full:
            m.key("orbit", "rotation", (0, ZERO), (length / 2, (0, 180, 0)), (length, (0, 360, 0)))
            m.key("halo", "rotation", (0, ZERO), (length, (0, 0, 45)))

    m.poses("idle", 3.2, "loop", [(0, FOX_REST), (1.6, fmix(neck=(-4, 0, 0), head=(5, 0, 3), body={"r": (0, 0, 0), "p": (0, -0.6, 0)})), (3.2, FOX_REST)]); sway(3.2)

    def pace(a, b, y):
        return fmix(fu_r=(a, 0, 0), fl_r=(-max(0, b) * 1.2, 0, 0), fu_l=(-a, 0, 0), fl_l=(-max(0, -b) * 1.2, 0, 0), bu_r=(-a, 0, 0), bl_r=(max(0, -b) * 0.9, 0, 0), bu_l=(a, 0, 0), bl_l=(max(0, b) * 0.9, 0, 0),
                    body={"r": (0, 0, a * 0.06), "p": (0, y, 0)}, neck=(-10, 0, 0), head=(10, 0, 0))
    m.poses("walk", 1.0, "loop", [(0, pace(28, 0, 0)), (0.25, pace(0, -34, 0.8)), (0.5, pace(-28, 0, 0)), (0.75, pace(0, 34, 0.8)), (1.0, pace(28, 0, 0))]); sway(1.0, 5)

    # 몸 앞쪽을 들면 body 가 + 로 돈다. 뒷발로 버티도록 뒷다리는 반대로 돌린다
    rear = fmix(body={"r": (38, 0, 0), "p": (0, 5, 4)}, bu_r=(-36, 0, 0), bu_l=(-36, 0, 0), bl_r=(-6, 0, 0), bl_l=(-6, 0, 0), fu_r=(30, 0, 0), fl_r=(-70, 0, 0), fu_l=(30, 0, 0), fl_l=(-70, 0, 0), neck=(-20, 0, 0), head=(-10, 0, 0), jaw=(-26, 0, 0))
    pounce = fmix(body={"r": (-10, 0, 0), "p": (0, -5, -3)}, fu_r=(46, 0, 6), fl_r=(-30, 0, 0), fu_l=(46, 0, -6), fl_l=(-30, 0, 0), bu_r=(-12, 0, 0), bu_l=(-12, 0, 0), bl_r=(34, 0, 0), bl_l=(34, 0, 0), neck=(-14, 0, 0), head=(20, 0, 0), tails=(-16, 0, 0))
    h = HIT["slam"]
    m.poses("slam", h + 1.1, "once", [(0, FOX_REST), (0.55, rear), (h - 0.12, rear), (h, pounce), (h + 0.5, pounce), (h + 1.1, FOX_REST)])
    # 발톱 가르기: 오른 앞발을 들어 땅을 긁는다
    raise_ = fmix(body={"r": (16, -14, 0), "p": (0, 1, 3)}, bu_r=(-16, 0, 0), bu_l=(-16, 0, 0), fu_r=(96, 0, 14), fl_r=(-50, 0, 0), fu_l=(-14, 0, 0), neck=(-8, 14, 0), head=(-4, 0, 8), jaw=(-14, 0, 0))
    swipe = fmix(body={"r": (-12, 16, 0), "p": (0, -3, -4)}, bu_r=(-14, 0, 0), bl_r=(24, 0, 0), bu_l=(4, 0, 0), fu_r=(44, 0, -18), fl_r=(-6, 0, 0), fu_l=(-10, 0, 0), fl_l=(-20, 0, 0), neck=(-6, -12, 0), head=(14, 0, 0), jaw=(-22, 0, 0), tails=(-14, 0, 14))
    h = HIT["fissure"]
    m.poses("fissure", h + 1.0, "once", [(0, FOX_REST), (0.5, raise_), (h - 0.12, raise_), (h, swipe), (h + 0.45, swipe), (h + 1.0, FOX_REST)])
    # 꼬리 휘돌리기
    coil = fmix(body={"r": (-6, -40, 0), "p": (0, -4, 0)}, fu_r=(26, 0, 0), fl_r=(-44, 0, 0), fu_l=(26, 0, 0), fl_l=(-44, 0, 0), bu_r=(16, 0, 0), bl_r=(20, 0, 0), bu_l=(16, 0, 0), bl_l=(20, 0, 0), tails=(20, 0, -20), neck=(0, 24, 0))
    def spin(a): return fmix(body={"r": (0, a, 0), "p": (0, 2, 0)}, tails=(34, 0, 0), jaw=(-20, 0, 0), neck=(-6, 0, 0))
    h = HIT["ring"]
    m.poses("ring", h + 1.0, "once", [(0, FOX_REST), (0.6, coil), (h - 0.2, coil), (h, spin(150)), (h + 0.15, spin(260)), (h + 0.35, spin(360)), (h + 1.0, fmix(body={"r": (0, 360, 0), "p": ZERO}))])
    # 달 부르기: 고개를 젖혀 운다
    howl = fmix(body={"r": (8, 0, 0), "p": (0, 0, 1)}, bu_r=(-8, 0, 0), bu_l=(-8, 0, 0), fu_r=(-8, 0, 0), fu_l=(-8, 0, 0), neck=(26, 0, 0), head=(40, 0, 0), jaw=(-30, 0, 0), tails=(-24, 0, 0))
    bow = fmix(body={"r": (-8, 0, 0), "p": (0, -2, 0)}, bu_r=(8, 0, 0), bu_l=(8, 0, 0), fu_r=(20, 0, 0), fl_r=(-26, 0, 0), fu_l=(20, 0, 0), fl_l=(-26, 0, 0), neck=(-26, 0, 0), head=(6, 0, 0), tails=(14, 0, 0))
    h = HIT["swords"]
    m.poses("swords", h + 0.9, "once", [(0, FOX_REST), (0.55, howl), (h - 0.16, howl), (h, bow), (h + 0.4, bow), (h + 0.9, FOX_REST)])

    lie = fmix(body={"r": (0, 0, 0), "p": (0, -12, 0)}, fu_r=(84, 0, 6), fl_r=(-20, 0, 0), fu_l=(84, 0, -6), fl_l=(-20, 0, 0), bu_r=(60, 0, 8), bl_r=(-110, 0, 0), bu_l=(60, 0, -8), bl_l=(-110, 0, 0), neck=(-40, 0, 0), head=(-10, 0, 0))
    burst = {**howl, "tails": (-34, 0, 0), "root": {"p": (0, 3, 0)}}
    if not full:
        shake = [(0.5 + 0.1 * i, {**lie, "neck": (-40, 0, 5 if i % 2 else -5)}) for i in range(1, 12)]
        m.poses("transform", 2.1, "once", [(0, FOX_REST), (0.5, lie), *shake, (1.85, burst), (2.1, burst)])
    else:
        m.poses("emerge", 1.4, "once", [(0, burst), (0.9, burst), (1.4, FOX_REST)])
        m.key("tails", "scale", (0, (0.3, 0.3, 0.3)), (0.35, (1.15, 1.15, 1.15)), (0.55, ONE), (1.4, ONE)); m.key("halo", "scale", (0, GONE), (0.5, (1.2, 1.2, 1.2)), (0.7, ONE), (1.4, ONE))
    m.poses("death", 2.0, "once", [(0, FOX_REST), (0.45, burst), (1.1, lie), (2.0, {**lie, "neck": (-52, 0, 14)})])
    m.key("root", "scale", (0, ONE), (1.6, ONE), (2.0, (1.1, 0.02, 1.1)))


# ── 이펙트 ──

def fx_shard():
    """초승달이 떨어져 꽂히고 둘레로 결정이 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_moon_sword", el.FX, seed=14, dens=1)
    m.new_anim("play", 1.6, "once")
    b, t = m.bone("shard", (0, 0, 0), (10, 25, 8)), el.SWORD_LAND
    for i in range(11):                                                                                                 # 초승달: 가운데가 두껍고 양 끝이 뾰족하다
        k = (i - 5) / 5
        a = m.bone(f"arc{i}", (0, 34, 0), (0, 0, 118 * k), b)
        wide = 13 * (1 - k * k) + 3
        m.box(a, (0, 34 - 30 + wide / 2, 0), (12.6, wide, 4 + wide * 0.5), "ember"); m.box(a, (0, 34 - 30.6, 0), (13, 1.6, 5 + wide * 0.5), "plate")
    trail = m.bone("trail", (0, 60, 0), parent=b)
    for size, sides in (((24, 60, 0.1), ("north", "south")), ((0.1, 60, 24), ("east", "west"))): m.box(trail, (0, 88, 0), size, "flame", sides=sides)
    m.key("shard", "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 3, 0)), (t + 0.12, ZERO), (1.3, ZERO), (1.6, (0, -40, 0)))
    m.key("shard", "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (1.35, ONE), (1.6, GONE)); m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE))
    for i in range(8):
        a = math.tau * i / 8
        x, z = 22 * math.sin(a), -22 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-32, 0, 0), o)
        el.spike(m, c, x, z, 20, 7); el.rise(m, c, t + 0.02, 17, 0.45, 0.25)
    return m


def fissure():
    m = el.fx_fissure()
    m.name = "jhfx_moon_fissure"
    return m


def build():
    out = []
    for ramps, makers in ((RABBIT, (rabbit,)), (GOBLIN, (dokkaebi,)), (LANTERN, (lantern,)), (FOX, (lambda: fox(1), lambda: fox(2))),
                          (THEMES["moon"], (fissure, lambda: el.fx_ring("jhfx_moon_ring", 72, 144, 22, 40), lambda: el.fx_ring("jhfx_moon_core", 0, 72, 13, 34), fx_shard))):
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
    el.strip(B / "blossom_mobs.png", [el.shot(m, "idle", 0, y, 10, (300, 420), 7, 22) for m in mobs for y in (180, 215)])
    act = dict(yaw=225, size=(250, 300), scale=5, mid=20)
    el.strip(B / "blossom_mobs_anim.png", [el.shot(m, n, t, **act) for m in mobs for n, t in (("walk", 0.3), ("attack", 0.08), ("attack", 0.2))])
    big = dict(size=(560, 520), scale=6, mid=32)
    el.strip(B / "blossom_fox.png", [el.shot(m, "idle", 0, y, **big) for m in (a, b) for y in (180, 222)])
    act = dict(yaw=235, size=(400, 380), scale=4, mid=28)
    el.strip(B / "blossom_fox_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "walk", 0), (a, "slam", 1.0), (a, "slam", 1.3), (a, "fissure", 0.9), (a, "fissure", 1.2))])
    el.strip(B / "blossom_fox_anim2.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "ring", 0.9), (b, "ring", 1.45), (b, "swords", 1.0), (a, "transform", 1.2), (b, "death", 1.5))])
    el.strip(B / "blossom_fx.png", [el.shot(fx[0], "play", 0.62, 235, 25, (520, 400), 1.9, 10), el.shot(fx[1], "play", 0.4, 200, 35, (520, 400), 1.6, 10), el.shot(fx[3], "play", 0.3, 200, 15, (300, 400), 2.4, 70), el.shot(fx[3], "play", 0.7, 200, 15, (400, 400), 4, 30)])


if __name__ == "__main__":
    main()
