"""아래 구간(Lv.1~12) 모델 생성기: 사냥터·던전 몬스터 9종, 서리 묘소 보스 '서리관 묘지기' 1·2단계, 서리 이펙트 2종.
칠하는 법과 이펙트 뼈대는 gen_ember_lord.py, 몬스터의 동작은 gen_blossom.py 의 biped 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_lowland.py [--preview]
출력: models/boss/jhmob_{thorn,corpse,bonebow,withered,wraith,ghoul,rimebow,emberbow,crypt}.bbmodel, jhboss_warden{,2}.bbmodel, models/fx/jhfx_frost_{core,icicle}.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/lowland_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 늘어뜨린 팔은 x 회전이 + 면 앞으로 들린다.
공격 동작의 타격 시각(HIT)은 dungeons.yml 의 frost_warden windup 과 같아야 한다. 궁수의 attack 은 활을 놓는 순간 재생된다 (MobModels.java)
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import biped
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"glacier": 1.6, "blizzard": 1.2}
STORM = 3.5  # 눈보라가 부는 시간 (BossMoves.java 의 STORM)
BONE = [(92, 84, 72), (134, 124, 106), (174, 164, 142), (208, 200, 178), (238, 232, 214)]
WOOD = [(48, 32, 22), (76, 52, 34), (108, 76, 48), (142, 104, 66)]
IRON = [(40, 42, 50), (66, 70, 80), (96, 102, 114), (134, 140, 152), (186, 192, 200)]
FROST = THEMES["frost"]
ICE = FROST["ember"]
FIRE = [(150, 24, 12), (214, 62, 16), (250, 116, 28), (255, 182, 78), (255, 240, 190)]
FUR = [(116, 124, 140), (156, 164, 178), (194, 202, 212), (222, 228, 234), (244, 248, 250)]
THORN = dict(plate=[(28, 44, 24), (44, 68, 32), (64, 94, 42), (90, 124, 56), (128, 160, 78)], leather=WOOD, horn=[(120, 84, 46), (160, 118, 66), (196, 152, 92), (226, 190, 130), (246, 224, 178)],
             cloth=[(110, 18, 44), (154, 30, 62), (200, 52, 84), (232, 92, 116), (250, 150, 160)], ember=[(150, 20, 40), (210, 36, 52), (246, 84, 72), (255, 160, 120), (255, 230, 200)])
CORPSE = dict(leather=[(70, 88, 72), (94, 114, 90), (120, 140, 108), (150, 168, 132)], cloth=[(58, 44, 36), (82, 62, 48), (108, 84, 62), (134, 108, 80), (160, 134, 102)], plate=[(120, 94, 48), (156, 126, 64), (190, 158, 86), (218, 188, 112), (240, 216, 150)],
              horn=BONE, char=[(36, 40, 38), (50, 56, 52), (68, 76, 68), (90, 98, 88)], brass=IRON, ember=[(120, 150, 40), (164, 196, 60), (206, 232, 104), (234, 250, 164), (252, 255, 224)])
BOWBONE = dict(horn=BONE, plate=BONE, leather=WOOD, cloth=[(50, 74, 70), (68, 98, 90), (90, 124, 112), (118, 152, 136), (154, 184, 166)], brass=[(120, 40, 34), (164, 62, 46), (204, 96, 66), (232, 146, 104), (248, 200, 160)],
               char=[(30, 26, 26), (44, 38, 36), (62, 54, 50), (84, 74, 66)], ember=[(40, 110, 130), (60, 160, 176), (110, 206, 210), (180, 240, 236), (240, 255, 252)])
WITHERED = dict(cloth=[(112, 88, 56), (146, 118, 78), (178, 150, 104), (206, 180, 134), (230, 210, 168)], leather=[(74, 54, 38), (102, 76, 52), (132, 102, 70), (164, 130, 92)], horn=WOOD + [(178, 138, 92)], brass=IRON, plate=IRON,
                char=[(34, 26, 22), (50, 38, 30), (70, 54, 42), (92, 74, 58)], ember=[(180, 96, 20), (226, 142, 34), (250, 192, 70), (255, 226, 138), (255, 250, 220)])
WRAITH = dict(cloth=[(36, 34, 42), (54, 52, 62), (76, 74, 86), (102, 100, 114), (134, 132, 146)], leather=[(28, 26, 32), (42, 40, 48), (60, 58, 68), (82, 80, 92)], horn=[(110, 106, 116), (146, 142, 152), (182, 178, 186), (212, 208, 214), (240, 238, 242)], brass=IRON, plate=IRON,
              char=[(16, 14, 20), (24, 22, 28), (34, 32, 40), (48, 46, 54)], ember=THEMES["ash"]["ember"])
GHOUL = dict(leather=[(62, 92, 116), (86, 122, 146), (114, 154, 176), (150, 188, 204)], cloth=[(38, 44, 62), (54, 62, 84), (74, 84, 108), (98, 110, 134), (128, 140, 162)], horn=[(120, 190, 226), (158, 214, 240), (192, 232, 248), (220, 244, 252), (246, 254, 255)],
             plate=IRON, brass=IRON, char=[(20, 30, 48), (30, 44, 66), (44, 62, 88), (62, 84, 112)], ember=ICE)
RIME = dict(cloth=[(40, 60, 96), (56, 82, 124), (78, 108, 154), (108, 140, 182), (148, 178, 210)], horn=FUR, leather=[(44, 40, 56), (62, 58, 76), (84, 80, 100), (112, 108, 128)], plate=[(110, 176, 216), (146, 204, 234), (184, 226, 246), (216, 242, 252), (244, 254, 255)], brass=IRON,
            char=[(14, 20, 34), (22, 30, 48), (32, 42, 64), (46, 58, 82)], ember=ICE)
CINDER = dict(horn=[(30, 24, 26), (48, 38, 38), (70, 56, 52), (96, 78, 70), (132, 110, 98)], plate=[(26, 20, 24), (42, 32, 36), (62, 48, 50), (88, 70, 68), (124, 102, 94)], leather=[(40, 24, 22), (60, 36, 30), (84, 50, 40), (112, 70, 54)],
              cloth=[(80, 22, 18), (116, 34, 22), (154, 50, 30), (190, 76, 44), (220, 112, 70)], char=[(12, 8, 10), (20, 14, 16), (32, 22, 24), (46, 34, 34)], brass=IRON, ember=FIRE)
CRYPT = dict(plate=[(38, 48, 70), (56, 70, 98), (82, 98, 130), (116, 136, 168), (170, 190, 212)], brass=FROST["brass"], cloth=[(30, 34, 58), (44, 50, 82), (62, 70, 108), (86, 96, 136), (116, 128, 166)], horn=[(92, 100, 112), (124, 132, 144), (156, 164, 174), (188, 194, 202), (222, 226, 232)],
             leather=[(34, 34, 46), (50, 50, 64), (70, 70, 86), (94, 94, 112)], char=[(14, 18, 30), (22, 28, 44), (34, 42, 62), (48, 58, 80)], ember=ICE)
WARDEN = dict(plate=[(30, 40, 62), (46, 60, 90), (70, 88, 122), (104, 126, 162), (164, 188, 214)], brass=FROST["brass"], cloth=[(26, 30, 54), (38, 46, 78), (56, 66, 104), (80, 92, 134), (112, 126, 166)], horn=FUR,
              leather=[(40, 32, 38), (58, 46, 52), (80, 64, 68), (106, 86, 88)], char=[(12, 16, 28), (20, 26, 42), (30, 38, 58), (44, 54, 76)], ember=ICE)


def bone(m, name, at, rot, parent, *boxes):
    b = m.bone(name, at, rot, parent)
    for c, size, mat in boxes: m.box(b, c, size, mat)
    return b


def redo(m, name):
    """biped 가 만든 동작을 버린다 (같은 이름으로 새로 만들기 전에)"""
    m.anims[:] = [a for a in m.anims if a["name"] != name]


# ── 몬스터 ──

def thorn():
    """들장미 덤불이 등에 자란 거미. 다리는 가시 돋친 가지"""
    m = el.Painted("jhmob_thorn", el.BOSS, seed=120)
    root = m.bone("root"); body = m.bone("body", (0, 8, 0), parent=root)
    m.box(body, (0, 8, -2), (9, 5.6, 9), "leather"); abd = m.bone("abd", (0, 9, 3), (12, 0, 0), body)
    m.box(abd, (0, 10.4, 9), (13, 10, 13), "plate"); m.box(abd, (0, 15.6, 9), (9, 2.4, 9), "plate"); m.box(abd, (0, 9.6, 16), (8, 7, 2.4), "plate")
    for i, (x, y, z, a) in enumerate(((-5, 14, 6, 30), (5, 14, 7, -30), (-4, 15, 12, 22), (4.4, 15, 13, -24), (0, 16, 9, 4), (-6.6, 10, 10, 66), (6.6, 10, 9, -66), (0, 14, 15, 0))):
        bone(m, f"spike{i}", (x, y, z), (16 if z > 9 else -12, 0, a), abd, ((x, y + 2.4, z), (1.8, 5, 1.8), "horn"), ((x, y + 5.6, z), (0.9, 2.4, 0.9), "horn"))
    for x, y, z in ((-3, 17.2, 5), (3.6, 17, 10.6)):                                                                       # 들장미
        m.box(abd, (x, y, z), (4.4, 2, 4.4), "cloth"); m.box(abd, (x, y + 1.2, z), (2.4, 1.4, 2.4), "cloth"); m.box(abd, (x, y + 2.1, z), (1, 0.7, 1), "horn")
    head = m.bone("head", (0, 8, -6), parent=body)
    m.box(head, (0, 8, -8.6), (7.4, 5.6, 6), "leather"); m.box(head, (0, 11, -8), (6, 1.4, 4.4), "plate")
    for s in (1, -1):
        m.box(head, (s * 2, 9, -11.8), (1.8, 1.8, 0.6), "ember"); m.box(head, (s * 0.8, 10.6, -11.7), (0.9, 0.9, 0.5), "ember"); m.box(head, (s * 3.4, 10.4, -11), (0.9, 0.9, 0.8), "ember")
        bone(m, f"fang{s}", (s * 1.6, 6, -11), (14, 0, s * 6), head, ((s * 1.6, 4.4, -11.4), (1.3, 3.8, 1.5), "horn"))
        for k in range(4):
            z = -5 + k * 2.8
            hip = m.bone(f"leg{k}{s}", (s * 4, 8, z), (0, s * (30 - k * 22), 0), body); hi = m.bone(f"hi{k}{s}", (s * 4, 8, z), (0, 0, s * 34), hip)
            m.box(hi, (s * 9, 8, z), (10.6, 2, 2), "leather"); m.box(hi, (s * 9.6, 9.6, z), (1, 1.6, 1), "horn")
            lo = m.bone(f"lo{k}{s}", (s * 14, 8, z), (0, 0, s * -22), hi); m.box(lo, (s * 14, 1.6, z), (1.7, 14, 1.7), "leather"); m.box(lo, (s * 15.2, 4.4, z), (1.4, 0.9, 0.9), "horn")
    legs = [(k, s) for k in range(4) for s in (1, -1)]
    def step(t, amp=20): return {f"leg{k}{s}": (0, amp * math.sin(math.tau * t + math.pi * ((k + (s > 0)) % 2)), s * max(0, 14 * math.cos(math.tau * t + math.pi * ((k + (s > 0)) % 2)))) for k, s in legs}
    still = {**{f"leg{k}{s}": ZERO for k, s in legs}, "body": {"r": ZERO, "p": ZERO}, "abd": (0, 0, 0), "head": (0, 0, 0)}
    m.poses("idle", 2.0, "loop", [(0, still), (1.0, {**still, "body": {"r": ZERO, "p": (0, -0.7, 0)}, "abd": (5, 0, 0)}), (2.0, still)])
    m.poses("walk", 0.6, "loop", [(0.6 * i / 8, {**still, **step(i / 8), "abd": (3 * math.sin(math.tau * i / 4), 0, 0)}) for i in range(9)])
    up = {**still, "body": {"r": (26, 0, 0), "p": (0, 3, 2)}, "head": (14, 0, 0), **{f"leg0{s}": (0, 0, s * 46) for s in (1, -1)}}
    bite = {**still, "body": {"r": (-12, 0, 0), "p": (0, -1, -6)}, "head": (-18, 0, 0), **{f"leg0{s}": (0, s * 24, s * -8) for s in (1, -1)}}
    m.poses("attack", 0.6, "once", [(0, still), (0.08, up), (0.18, bite), (0.32, bite), (0.6, still)])
    m.poses("spawn", 0.7, "once", [(0, still), (0.7, still)]); m.key("root", "scale", (0, (0.2, 0.2, 0.2)), (0.3, (1.1, 1.1, 1.1)), (0.45, ONE), (0.7, ONE))
    curl = {**still, "body": {"r": (0, 0, 176), "p": (0, 2, 0)}, **{f"leg{k}{s}": (0, 0, s * 44) for k, s in legs}}
    m.poses("death", 0.95, "once", [(0, still), (0.4, curl), (0.95, curl)]); m.key("root", "scale", (0, ONE), (0.6, ONE), (0.95, GONE))
    return m


LEGS0 = {"legu_r": (2, 0, 2), "legl_r": (-4, 0, 0), "legu_l": (-2, 0, -2), "legl_l": (-3, 0, 0)}


def legs(m, root, mat, w=3.4, x=2.4, y=12, boot="leather"):
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"legu_{side}", (s * x, y, 0), parent=root); m.box(u, (s * x, y - 3, 0), (w, 6.4, w + 0.4), mat)
        lo = m.bone(f"legl_{side}", (s * x, y - 6, 0), parent=u); m.box(lo, (s * x, (y - 6) / 2 + 0.6, 0), (w * 0.86, y - 6, w), mat); m.box(lo, (s * x, 1, -0.8), (w + 0.6, 2, w + 2.4), boot)


def corpse():
    """길에서 쓰러진 나그네. 밀짚모자와 구멍 난 배낭, 한쪽 소매가 비어 뼈만 남았다"""
    m = el.Painted("jhmob_corpse", el.BOSS, seed=121)
    root = m.bone("root"); waist = m.bone("waist", (0, 12, 0), parent=root)
    m.box(waist, (0, 13.4, 0), (8.6, 3.6, 5), "cloth"); m.box(waist, (0, 14.6, 0), (9.2, 1.2, 5.6), "char"); m.box(waist, (0, 10.6, 0), (9, 4, 5.4), "cloth", fray=True)
    chest = m.bone("chest", (0, 15, 0), parent=waist)
    m.box(chest, (0, 19.4, 0), (9, 8.4, 5), "cloth"); m.box(chest, (1.6, 19, -2.7), (4, 5, 0.5), "char")
    for y in (17.6, 19.2, 20.8): m.box(chest, (1.6, y, -3), (3.6, 0.7, 0.5), "horn")                                          # 드러난 갈비
    m.box(chest, (-3, 19.6, -2.8), (1.4, 8.6, 0.6), "char"); m.box(chest, (0, 19.6, 4.6), (8, 8, 4), "char"); m.box(chest, (0, 24.4, 4.4), (9.4, 2.6, 3.4), "plate"); m.box(chest, (3, 18.4, 7), (3, 3, 1), "cloth")
    head = m.bone("head", (0, 23.6, 0), parent=chest)
    m.box(head, (0, 27.4, -0.4), (7.4, 7.4, 7), "leather"); m.box(head, (0, 23.6, -1.6), (5.4, 1.6, 4.4), "horn"); m.box(head, (0, 24.8, -4), (4.4, 1, 0.5), "char")
    for s in (1, -1): m.box(head, (s * 1.9, 28, -4), (1.9, 1.7, 0.5), "char")
    m.box(head, (1.9, 28, -4.3), (0.9, 0.9, 0.4), "ember"); m.box(head, (-2, 28, -4.3), (0.9, 0.9, 0.4), "ember")
    hat = m.bone("hat", (0, 31, 0), (-6, 0, 7), head); m.box(hat, (0, 31, 0), (15, 1, 15), "plate"); m.box(hat, (0, 33, 0), (8.6, 3.4, 8.6), "plate"); m.box(hat, (0, 35.2, 0), (5.4, 1.6, 5.4), "plate"); m.box(hat, (0, 32, 0), (9, 1.1, 9), "char")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 5.6, 22.4, 0), parent=chest); m.box(u, (s * 6.2, 19.6, 0), (3.4, 6.6, 3.8), "cloth", fray=s < 0)
        f = m.bone(f"armf_{side}", (s * 6.2, 16.4, 0), parent=u)
        if s > 0: m.box(f, (6.2, 13.4, 0), (3, 6, 3.2), "leather"); m.box(f, (6.2, 9.8, 0), (2.8, 2, 3), "leather")
        else: m.box(f, (-6.2, 13.2, 0), (1.3, 6.4, 1.3), "horn"); m.box(f, (-6.2, 9.6, 0), (2.4, 1.8, 1.4), "horn")
    m.bone("weapon", (6.2, 10, 0), parent="armf_r"); legs(m, root, "cloth", boot="char")
    biped(m, {"root": {"p": ZERO}, "chest": (-8, 0, 3), "head": (4, 0, 10), "armu_r": (62, 0, 4), "armf_r": (14, 0, 0), "weapon": ZERO, "armu_l": (40, 0, -6), "armf_l": (26, 0, 0), **LEGS0})
    return m


def bow(m, hand, x, y, limb, tip, span=15):
    """앞으로 든 왼손의 활. 팔을 90도 들면 팔의 -Z 가 위가 되므로 활채를 Z 방향으로 눕혀 만든다"""
    b = m.bone("bow", (x, y, 0), parent=hand); m.box(b, (x, y, 0), (1.8, 2, 5), "leather")
    for s in (1, -1):
        m.box(b, (x, y + 0.6, s * 5), (1.5, 1.7, 6), limb); a = m.bone(f"limb{s}", (x, y + 1, s * 7.6), (s * -30, 0, 0), b); m.box(a, (x, y + 1, s * (7.6 + (span - 7.6) / 2)), (1.3, 1.5, span - 7), limb); m.box(a, (x, y + 1, s * span), (1.9, 1.9, 1.9), tip)
    m.box(b, (x, y + 1 + (span - 7.6) * 0.5, 0), (0.4, 0.4, (7.6 + (span - 7.6) * 0.87) * 2), "horn")
    ar = m.bone("arrow", (x, y, 0), parent=b); m.box(ar, (x + 0.9, y + 3, 0), (0.7, 17, 0.7), "leather"); m.box(ar, (x + 0.9, y - 6.4, 0), (1.5, 2.6, 1.5), tip); m.box(ar, (x + 0.9, y + 11, 0), (1.8, 2.4, 0.4), "horn")
    return b


ARCHER = {"root": {"p": ZERO}, "chest": (0, -26, 0), "head": (0, 24, 0), "armu_l": (86, 26, 0), "armf_l": (2, 0, 0), "armu_r": (72, 14, 34), "armf_r": (54, 0, -76), "weapon": ZERO, "arrow": {"s": ONE}, **LEGS0}


def archer(m):
    """활을 당긴 채 걷고, 쏘는 순간(attack) 팔이 튕겼다가 새 화살을 메긴다"""
    biped(m, ARCHER); redo(m, "attack")
    loose = {**ARCHER, "armu_r": (60, 6, 62), "armf_r": (70, 0, -30), "armu_l": (92, 26, 0), "chest": (6, -30, 0), "arrow": {"s": GONE}}
    reach = {**ARCHER, "armu_r": (-24, 0, 24), "armf_r": (110, 0, 0), "armu_l": (62, 20, 0), "arrow": {"s": GONE}}
    m.poses("attack", 1.0, "once", [(0, ARCHER), (0.05, loose), (0.25, loose), (0.5, reach), (0.62, reach), (0.7, {**reach, "arrow": {"s": ONE}}), (1.0, ARCHER)])


def skull(m, head, y, eye, jaw=True):
    m.box(head, (0, y + 4.2, -0.2), (7.4, 6.6, 7.2), "horn"); m.box(head, (0, y + 1, -1.6), (5.4, 1.8, 4.4), "horn")
    for s in (1, -1): m.box(head, (s * 1.8, y + 4.4, -3.9), (2.1, 2, 0.5), "char"); m.box(head, (s * 1.8, y + 4.4, -4.2), (1, 1, 0.4), eye)
    m.box(head, (0, y + 2.4, -3.9), (1.1, 1.3, 0.5), "char")
    if jaw: m.box(head, (0, y + 0.9, -3.9), (4.2, 0.6, 0.4), "char")


def ribs(m, chest, y, core=None):
    m.box(chest, (0, y, 1), (2, 9, 2), "horn")
    for i in range(4): m.box(chest, (0, y + 3.4 - i * 2.2, -0.2), (8.4 - i * 0.8, 1.2, 5), "horn")
    if core: m.box(chest, (0, y + 0.4, -0.2), (5, 7, 3.4), core)


def arms(m, chest, y, mat, w=2, cuff=None):
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 5, y, 0), parent=chest); m.box(u, (s * 5.6, y - 3.2, 0), (w, 7, w), mat)
        f = m.bone(f"armf_{side}", (s * 5.6, y - 6.4, 0), parent=u); m.box(f, (s * 5.6, y - 9.4, 0), (w * 0.9, 6.4, w * 0.9), mat); m.box(f, (s * 5.6, y - 12.8, 0), (w + 0.4, 1.8, w + 0.6), mat)
        if cuff: m.box(f, (s * 5.6, y - 9.4, 0), (w + 1.2, 4, w + 1.2), cuff)
    m.bone("weapon", (5.6, y - 12.8, 0), parent="armf_r")


def bonebow():
    """깃털 머리띠와 털가죽 망토를 두른 고원 사냥꾼의 뼈. 사슴뿔로 짠 활"""
    m = el.Painted("jhmob_bonebow", el.BOSS, seed=122)
    root = m.bone("root"); waist = m.bone("waist", (0, 12, 0), parent=root); m.box(waist, (0, 13, 0), (6.4, 3, 4), "horn"); m.box(waist, (0, 11, 0), (8, 5, 5), "leather", fray=True)
    chest = m.bone("chest", (0, 15, 0), parent=waist); ribs(m, chest, 19)
    m.box(chest, (0, 24, 1), (12.4, 3, 7), "cloth"); m.box(chest, (0, 16.4, 3.8), (11, 14, 1), "cloth", fray=True); m.box(chest, (-1.4, 20, -3), (1.6, 9, 0.6), "leather")
    q = m.bone("quiver", (3, 20, 5), (0, 0, -24), chest); m.box(q, (3, 19, 5.6), (3.4, 10, 3), "leather")
    for x in (2, 3.2, 4.4): m.box(q, (x, 25.6, 5.6), (0.6, 4, 0.6), "horn"); m.box(q, (x, 27, 5.6), (1.2, 2, 0.5), "brass")
    head = m.bone("head", (0, 25, 0), parent=chest); skull(m, head, 25, "ember"); m.box(head, (0, 31.2, -0.2), (8, 1.6, 7.8), "brass")
    for i, (x, a, h) in enumerate(((2.4, -24, 8), (0.6, -6, 10), (-1.4, 14, 7))): bone(m, f"plume{i}", (x, 32, 3.4), (-18, 0, a), head, ((x, 32 + h / 2, 3.6), (1.8, h, 0.7), "brass" if i != 1 else "horn"), ((x, 32 + h, 3.6), (1.2, 2, 0.6), "char"))
    arms(m, chest, 23, "horn", cuff="leather"); bow(m, "armf_l", -5.6, 10.2, "horn", "horn"); legs(m, root, "horn", w=2)
    archer(m)
    return m


def withered():
    """붕대에 감긴 채 말라붙은 망령. 등에서 고목 가지가 뻗고 낫을 들었다"""
    m = el.Painted("jhmob_withered", el.BOSS, seed=123)
    root = m.bone("root"); waist = m.bone("waist", (0, 13, 0), parent=root); m.box(waist, (0, 14, 0), (6.4, 4, 4.4), "cloth"); m.box(waist, (0, 10, 0), (9, 7, 6), "cloth", fray=True)
    chest = m.bone("chest", (0, 16, 0), parent=waist)
    m.box(chest, (0, 20.6, 0), (9.6, 8.6, 5.4), "cloth"); m.box(chest, (0, 20.4, -2.9), (2.6, 6, 0.6), "char"); m.box(chest, (0, 20.4, -3.2), (1.2, 4, 0.5), "ember")
    for y in (18, 22): m.box(chest, (0, y, 0), (10.2, 1.4, 6), "leather")
    for i, (x, y, a, h) in enumerate(((-3.4, 24, 38, 11), (3, 24, -28, 13), (0, 25, 6, 9))):
        b = bone(m, f"twig{i}", (x, y, 2.6), (-24, 0, a), chest, ((x, y + h / 2, 2.6), (1.8, h, 1.8), "horn"))
        bone(m, f"fork{i}", (x, y + h * 0.7, 2.6), (0, 0, -48 if a > 0 else 48), b, ((x, y + h * 0.7 + 3, 2.6), (1.1, 6, 1.1), "horn"))
    head = m.bone("head", (0, 25, 0), parent=chest)
    m.box(head, (0, 29, -0.4), (7, 7.4, 7), "cloth"); m.box(head, (0, 29.6, -0.4), (7.6, 1.5, 7.6), "leather"); m.box(head, (0, 28, -4), (5, 1.8, 0.6), "char")
    for s in (1, -1): m.box(head, (s * 1.5, 28, -4.3), (1.1, 1, 0.4), "ember")
    strip = m.bone("strip", (3, 27, 3.4), (-26, 12, 0), head); m.box(strip, (3, 23, 3.8), (2, 9, 0.6), "cloth", fray=True)
    arms(m, chest, 24, "cloth", w=2.6); w = "weapon"
    m.box(w, (5.6, 17, 0), (1.3, 28, 1.3), "horn"); m.box(w, (5.6, 30, 0), (2, 2.4, 2.4), "leather")
    b = m.bone("sickle", (5.6, 30.4, 0), (10, 0, 0), w); m.box(b, (5.6, 30.6, -5), (1, 3.6, 9), "plate"); c = m.bone("sickle2", (5.6, 30.4, -9), (-32, 0, 0), b); m.box(c, (5.6, 30.4, -12), (0.9, 2.6, 7), "plate")
    legs(m, root, "cloth", w=2.8, y=13, boot="cloth")
    biped(m, {"root": {"p": ZERO}, "chest": (-14, 0, 0), "head": (12, 0, 0), "armu_r": (34, 0, 10), "armf_r": (50, 0, 0), "weapon": (-72, 0, 0), "armu_l": (24, 0, -14), "armf_l": (46, 0, 0), **LEGS0})
    return m


def wraith():
    """다리 없이 떠다니는 두건 쓴 재의 망령. 사슬에 묶인 손과 가슴의 불씨"""
    m = el.Painted("jhmob_wraith", el.BOSS, seed=124)
    root = m.bone("root"); waist = m.bone("waist", (0, 14, 0), parent=root)
    m.box(waist, (0, 13.4, 0), (9.4, 6, 6.4), "cloth"); t1 = m.bone("tail1", (0, 11, 0), (-10, 0, 0), waist); m.box(t1, (0, 8, 0.4), (7.6, 7, 5.4), "cloth", fray=True); t2 = m.bone("tail2", (0, 5.6, 1), (-20, 0, 0), t1); m.box(t2, (0, 3, 1), (4.6, 6, 3.6), "cloth", fray=True)
    chest = m.bone("chest", (0, 16, 0), parent=waist)
    m.box(chest, (0, 20.4, 0), (10, 9, 6), "cloth"); m.box(chest, (0, 20.4, -3), (4.4, 6.4, 0.8), "char"); m.box(chest, (0, 20.6, -3.4), (2.2, 3.4, 0.6), "ember")
    for s in (1, -1): bone(m, f"chain{s}", (s * 3, 24, -3), (0, 0, s * 22), chest, *[((s * 3, 22.6 - i * 1.9, -3.4), (1.2 if i % 2 else 0.7, 1.7, 0.7 if i % 2 else 1.2), "brass") for i in range(5)])
    m.box(chest, (0, 25, 0.4), (13, 3, 7.4), "cloth"); cape = m.bone("cape", (0, 25, 3.6), (-14, 0, 0), chest); m.box(cape, (0, 17, 4), (12, 16, 0.9), "cloth", fray=True)
    head = m.bone("head", (0, 25, 0), parent=chest)
    m.box(head, (0, 29.6, 0.6), (9, 8.4, 8), "cloth"); m.box(head, (0, 28.8, -3.4), (6, 6, 1), "char"); m.box(head, (0, 33.4, -2.4), (8, 1.8, 4), "cloth"); pt = m.bone("point", (0, 33, 3), (-44, 0, 0), head); m.box(pt, (0, 35.4, 3), (4.4, 5.4, 4), "cloth")
    for s in (1, -1): m.box(head, (s * 1.6, 29.4, -4.1), (1.5, 1.1, 0.5), "ember")
    m.box(head, (0, 26.8, -4.1), (3.2, 0.7, 0.4), "ember")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 6, 24, 0), parent=chest); m.box(u, (s * 6.8, 20.8, 0), (3.8, 7.4, 4.4), "cloth")
        f = m.bone(f"armf_{side}", (s * 6.8, 17.4, 0), parent=u); m.box(f, (s * 6.8, 14.4, 0), (4.8, 6.4, 5.6), "cloth", fray=True); m.box(f, (s * 6.8, 10.6, 0), (2, 3, 2), "horn")
        for k in (-1, 0, 1): bone(m, f"claw{k}{side}", (s * 6.8, 9.2, k * 1.1), (k * 10, 0, 0), f, ((s * 6.8, 7, k * 1.1), (0.8, 4.6, 0.8), "horn"))
        m.bone(f"legu_{side}", (s * 2, 12, 0), parent=root); m.bone(f"legl_{side}", (s * 2, 6, 0), parent=f"legu_{side}")
    m.bone("weapon", (6.8, 10, 0), parent="armf_r")
    biped(m, {"root": {"p": (0, 2, 0)}, "chest": (-8, 0, 0), "head": (8, 0, 0), "armu_r": (58, 0, 10), "armf_r": (20, 0, 0), "weapon": ZERO, "armu_l": (50, 0, -10), "armf_l": (30, 0, 0), "tail1": (0, 0, 0), "tail2": (0, 0, 0), **LEGS0})
    redo(m, "walk"); lean = lambda a: {"root": {"p": (0, 3 + a, 0)}, "chest": (-20, a * 3, 0), "head": (16, 0, 0), "armu_r": (66, 0, 14), "armf_r": (10, 0, 0), "armu_l": (62, 0, -14), "armf_l": (14, 0, 0), "tail1": (-20, 0, a * 6), "tail2": (-24, 0, a * 10)}
    m.poses("walk", 1.2, "loop", [(0, lean(1)), (0.6, lean(-1)), (1.2, lean(1))])
    return m


def ghoul():
    """얼음에 갇힌 채 일어난 구부정한 시체. 오른팔이 통째로 얼음 덩어리"""
    m = el.Painted("jhmob_ghoul", el.BOSS, seed=125)
    root = m.bone("root"); waist = m.bone("waist", (0, 11, 0), parent=root); m.box(waist, (0, 12.4, 0), (8.6, 4, 5.4), "cloth"); m.box(waist, (0, 9.6, 0), (9.4, 4.4, 6), "cloth", fray=True)
    chest = m.bone("chest", (0, 14, 0), parent=waist); m.box(chest, (0, 18.8, 0), (11, 9, 6.6), "leather"); m.box(chest, (-2.6, 18, -0.2), (6.4, 8, 7.4), "cloth")
    for y in (17, 19, 21): m.box(chest, (3, y, -3.5), (3.6, 0.8, 0.5), "char")
    for i, (x, z, h, a, r) in enumerate(((3, 2, 9, -20, -30), (-1, 3, 11, 6, -38), (-4, 2, 7, 28, -26), (5.4, 0, 7, -46, -8))):
        bone(m, f"ice{i}", (x, 21.6, z), (r, 0, a), chest, ((x, 21.6 + h / 2, z), (3, h, 3), "horn"), ((x, 22 + h, z), (1.6, 2.6, 1.6), "ember"))
    head = m.bone("head", (0, 22, -2.4), parent=chest); m.box(head, (0, 25.6, -4), (7.4, 7, 7), "leather"); m.box(head, (0, 22.4, -5), (5.6, 2, 5), "char"); m.box(head, (2.4, 28.4, -3.4), (4, 3, 7.4), "horn")
    for s in (1, -1): m.box(head, (s * 1.9, 26, -7.6), (1.8, 1.3, 0.5), "ember"); m.box(head, (s * 1.4, 23, -7.4), (0.8, 1.6, 0.8), "horn"); m.box(head, (s * 3, 21.2 - s, -6.6), (0.9, 3.4, 0.9), "horn")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 6.4, 21, 0), parent=chest); m.box(u, (s * 7.2, 17.6, 0), (3.8, 7.6, 4.2), "leather"); f = m.bone(f"armf_{side}", (s * 7.2, 14, 0), parent=u)
        if s > 0:
            m.box(f, (7.4, 9.6, 0), (6.4, 9, 7), "horn"); m.box(f, (7.4, 10, 0), (4, 6, 7.6), "ember")
            for i, (x, z, a, r) in enumerate(((5.6, -2, -10, 12), (9, -1, 14, 8), (7.4, 2, 2, -14))): bone(m, f"icicle{i}", (x, 5.4, z), (r, 0, a), f, ((x, 3, z), (2, 5.4, 2), "horn"))
        else:
            m.box(f, (-7.2, 10.8, 0), (3.2, 6.6, 3.6), "leather"); m.box(f, (-7.2, 6.8, 0), (3, 2, 3.4), "leather")
            for k in (-1, 0, 1): m.box(f, (-7.2, 5, k * 1.2 - 0.3), (0.8, 2.6, 0.8), "horn")
    m.bone("weapon", (7.4, 6, 0), parent="armf_r"); legs(m, root, "leather", w=3.8, x=2.8, y=11, boot="cloth")
    biped(m, {"root": {"p": ZERO}, "chest": (-24, 0, 4), "head": (20, 0, 0), "armu_r": (26, 0, 10), "armf_r": (14, 0, 0), "weapon": ZERO, "armu_l": (44, 0, -10), "armf_l": (30, 0, 0), **LEGS0})
    return m


def rimebow():
    """털깃 두건을 눌러쓴 서리 사냥꾼. 얼음을 깎은 활"""
    m = el.Painted("jhmob_rimebow", el.BOSS, seed=126)
    root = m.bone("root"); waist = m.bone("waist", (0, 12, 0), parent=root); m.box(waist, (0, 13.4, 0), (8, 3.6, 5), "leather"); m.box(waist, (0, 14.4, 0), (8.6, 1.4, 5.6), "brass"); m.box(waist, (0, 9.4, 0), (9.4, 7, 6), "cloth", fray=True)
    chest = m.bone("chest", (0, 15, 0), parent=waist); m.box(chest, (0, 19.4, 0), (8.8, 8.8, 5.2), "cloth"); m.box(chest, (0, 19, -2.8), (3.4, 7.6, 0.6), "leather"); m.box(chest, (0, 21, -3.2), (1.8, 1.8, 0.6), "ember")
    m.box(chest, (0, 24, 0), (13, 3.4, 8), "horn"); cape = m.bone("cape", (0, 24, 3.4), (-10, 0, 0), chest); m.box(cape, (0, 15, 4), (12, 18, 0.9), "cloth", fray=True)
    for x in (-3, -4.6): m.box(chest, (x, 25.6, 4.4), (0.7, 5, 0.7), "leather"); m.box(chest, (x, 28, 4.4), (1.4, 2, 0.5), "plate")
    head = m.bone("head", (0, 25.4, 0), parent=chest); m.box(head, (0, 29.4, 0.4), (8.6, 8, 8), "cloth"); m.box(head, (0, 29, -3.8), (6.4, 6.4, 0.8), "horn"); m.box(head, (0, 28.8, -4.1), (4.6, 4.8, 0.7), "char"); m.box(head, (0, 33.6, -3.2), (8, 1.8, 2.4), "horn")
    for s in (1, -1):
        m.box(head, (s * 1.3, 29.6, -4.6), (1.3, 1, 0.4), "ember"); bone(m, f"antler{s}", (s * 3.4, 33, 0), (-16, 0, s * -30), head, ((s * 3.4, 36, 0), (1.3, 6.4, 1.3), "plate"), ((s * 4.8, 37, 0), (3, 1, 1), "plate"), ((s * 3.4, 39.8, 0), (0.8, 2, 0.8), "ember"))
    arms(m, chest, 23.4, "cloth", w=3, cuff="horn"); b = bow(m, "armf_l", -5.6, 10.6, "plate", "ember", 17)
    for s in (1, -1): bone(m, f"shard{s}", (-5.6, 10.6, s * 5), (s * 40, 0, 0), b, ((-5.6, 9, s * 5), (1, 4.4, 1.6), "ember"))
    legs(m, root, "leather", w=3, boot="horn"); archer(m)
    return m


def emberbow():
    """갈비뼈 안에서 불이 타는 숯검댕이 해골. 머리 위로 불꽃이 솟는다"""
    m = el.Painted("jhmob_emberbow", el.BOSS, seed=127)
    root = m.bone("root"); waist = m.bone("waist", (0, 12, 0), parent=root); m.box(waist, (0, 13, 0), (6.6, 3, 4.2), "horn"); m.box(waist, (0, 10, 0), (8.4, 7, 5.2), "cloth", fray=True); m.box(waist, (0, 14, 0), (7.6, 1.3, 5), "leather")
    chest = m.bone("chest", (0, 15, 0), parent=waist); ribs(m, chest, 19, "ember"); m.box(chest, (0, 24.2, 0.4), (11.6, 2, 5.6), "plate")
    for s in (1, -1): p = m.bone(f"pad{s}", (s * 6, 24, 0), (0, 0, s * -16), chest); m.box(p, (s * 6.6, 24.6, 0), (5, 3, 6.4), "plate"); m.box(p, (s * 8.4, 26.6, 0), (1.2, 3, 1.4), "horn")
    head = m.bone("head", (0, 25.4, 0), parent=chest); skull(m, head, 25.4, "ember"); m.box(head, (0, 27, -3.4), (4, 0.7, 1.4), "ember")
    fire = m.bone("fire", (0, 32, 0), parent=head)
    m.box(fire, (0, 36.4, 0.6), (9, 10, 0.1), "flame", sides=("north", "south")); m.box(fire, (0, 36.4, 0.6), (0.1, 10, 9), "flame", sides=("east", "west"))
    q = m.bone("quiver", (3, 20, 4), (0, 0, -24), chest); m.box(q, (3, 19, 5), (3.4, 10, 3), "plate")
    for x in (2, 3.2, 4.4): m.box(q, (x, 25.4, 5), (0.7, 4, 0.7), "horn"); m.box(q, (x, 27.6, 5), (1, 1.2, 1), "ember")
    arms(m, chest, 23.4, "horn", cuff="plate"); bow(m, "armf_l", -5.6, 10.6, "plate", "ember", 16); legs(m, root, "horn", w=2.2, boot="plate"); archer(m)
    for a in m.anims:
        if a["name"] in ("idle", "walk"):
            m.anim, ln = a["animators"], 2.4 if a["name"] == "idle" else 1.0
            m.key("fire", "scale", *[(round(ln * i / 8, 3), (1 + 0.12 * (i % 2), 0.86 + 0.3 * (i % 2), 1)) for i in range(9)])
    return m


def crypt():
    """묘소를 지키는 갑옷. 관 뚜껑을 방패로, 서리 낀 장검을 들었다"""
    m = el.Painted("jhmob_crypt", el.BOSS, seed=128)
    root = m.bone("root"); waist = m.bone("waist", (0, 14, 0), parent=root); m.box(waist, (0, 15.4, 0), (10, 4, 6.6), "leather"); m.box(waist, (0, 16.4, 0), (11, 1.6, 7.6), "brass"); m.box(waist, (0, 10.4, -3.4), (5, 8, 0.9), "cloth", fray=True)
    for s in (1, -1): b = m.bone(f"tasset{s}", (s * 4, 15, 0), (0, 0, s * 12), waist); m.box(b, (s * 4.8, 11.8, 0), (3.4, 6.4, 7.4), "plate")
    chest = m.bone("chest", (0, 18, 0), parent=waist); m.box(chest, (0, 22.4, 0), (12.4, 9.4, 8), "plate", trim=True); m.box(chest, (0, 22.6, -4.3), (3, 5, 0.6), "ember"); m.box(chest, (0, 27.4, 0), (10, 1.6, 7), "plate")
    cape = m.bone("cape", (0, 26.6, 4.2), (-8, 0, 0), chest); m.box(cape, (0, 17.4, 4.8), (12, 19, 0.9), "cloth", fray=True)
    for s in (1, -1):
        p = m.bone(f"pad{s}", (s * 7.4, 26, 0), (0, 0, s * -10), chest); m.box(p, (s * 8.8, 26.4, 0), (6.4, 5, 8.6), "plate"); m.box(p, (s * 8.8, 24, 0), (7, 1, 9.2), "brass")
        for z in (-2.4, 1.6): bone(m, f"padice{s}{z}", (s * 9.4, 28.6, z), (z * 5, 0, s * -20), p, ((s * 9.4, 31, z), (1.7, 5.4, 1.7), "ember"))
    head = m.bone("head", (0, 28, 0), parent=chest); m.box(head, (0, 32, 0), (8.4, 8.4, 8.4), "plate"); m.box(head, (0, 32.6, -4.4), (6.6, 1.4, 0.6), "char"); m.box(head, (0, 29.8, -4.4), (1, 4.4, 0.6), "char"); m.box(head, (0, 33.8, -4.3), (9, 1.2, 1), "brass"); m.box(head, (0, 36.8, 0.6), (1.6, 2, 9), "brass")
    for s in (1, -1): m.box(head, (s * 1.8, 32.6, -4.8), (1.6, 0.9, 0.4), "ember")
    pl = m.bone("plume", (0, 37, 2), (-28, 0, 0), head); m.box(pl, (0, 40, 3), (2.4, 6, 8), "horn"); m.box(pl, (0, 36, 7.4), (2, 9, 3), "horn")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 7.6, 25.6, 0), parent=chest); m.box(u, (s * 8.8, 21.8, 0), (4.4, 7.6, 5), "leather"); f = m.bone(f"armf_{side}", (s * 8.8, 18, 0), parent=u); m.box(f, (s * 8.8, 14.8, 0), (5, 6.6, 5.6), "plate"); m.box(f, (s * 8.8, 10.8, 0), (4, 2.6, 4.6), "leather")
    w = m.bone("weapon", (8.8, 10.8, 0), parent="armf_r"); m.box(w, (8.8, 10.4, 0), (1.5, 7, 1.5), "leather"); m.box(w, (8.8, 6.4, 0), (2.4, 2.4, 2.4), "brass"); m.box(w, (8.8, 14.6, 0), (2, 2, 9), "brass"); m.box(w, (8.8, 25, 0), (1.4, 20, 4.4), "plate"); m.box(w, (8.8, 24, 0), (1.7, 17, 1.4), "ember"); m.box(w, (8.8, 36, -0.8), (1.2, 3, 2.6), "plate")
    sh = m.bone("shield", (-11.4, 14, 0), parent="armf_l")                                                               # 관 뚜껑: 위가 넓고 아래가 좁다
    for y, wd, h in ((22, 9, 5), (17, 12, 6), (10, 10.4, 8), (3.6, 8, 5)): m.box(sh, (-12.4, y, 0), (1.8, h, wd), "horn")
    m.box(sh, (-13.6, 13, 0), (0.8, 16, 2), "brass"); m.box(sh, (-13.6, 17, 0), (0.8, 2, 7), "brass"); m.box(sh, (-13.9, 17, 0), (0.8, 2, 2), "ember")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"legu_{side}", (s * 3.4, 14, 0), parent=root); m.box(u, (s * 3.4, 10.8, 0), (4.8, 6.6, 5.4), "leather"); lo = m.bone(f"legl_{side}", (s * 3.4, 7.4, 0), parent=u); m.box(lo, (s * 3.4, 4.4, 0), (5, 6, 5.6), "plate"); m.box(lo, (s * 3.4, 7.6, -2.8), (3.6, 2.6, 1.4), "brass"); m.box(lo, (s * 3.4, 1, -1.2), (5.2, 2, 8), "plate")
    biped(m, {"root": {"p": ZERO}, "chest": (-4, 0, 0), "head": (4, 0, 0), "armu_r": (22, 0, 10), "armf_r": (46, 0, 0), "weapon": (-46, 0, 0), "armu_l": (30, 0, -6), "armf_l": (10, 0, 0), "legu_r": (3, 0, 4), "legl_r": (-5, 0, 0), "legu_l": (-3, 0, -4), "legl_l": (-4, 0, 0)})
    return m


# ── 보스: 서리관 묘지기 ──

W_REST = {"root": {"p": ZERO}, "chest": (-8, 0, 0), "head": (6, 0, 0), "armu_r": (24, 0, 14), "armf_r": (52, 0, 0), "weapon": (-70, 0, 0), "armu_l": (16, 0, -16), "armf_l": (34, 0, 0),
          "legu_r": (4, 0, 5), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -5), "legl_l": (-4, 0, 0), "lid": (0, 0, 0), "coffin": {"r": ZERO, "p": ZERO}, "cape": (0, 0, 0)}


def wmix(**over): return {**W_REST, **over}


def warden(phase):
    """phase 1: 얼음 왕관을 쓰고 쇠사슬로 관을 짊어진 묘지기, 삽처럼 넓은 얼음 도끼창 / phase 2: 관이 열려 얼음 날개가 솟고 가면이 깨져 냉기가 샌다"""
    whole = phase == 1
    m = el.Painted("jhboss_warden" + ("" if whole else "2"), el.BOSS, seed=130 + phase, dens=1.6)
    root = m.bone("root"); waist = m.bone("waist", (0, 17, 0), parent=root)
    m.box(waist, (0, 19, 0), (11, 5, 7.6), "leather"); m.box(waist, (0, 20.4, 0), (12.4, 2, 9), "brass"); m.box(waist, (0, 20.4, -4.9), (4, 3.6, 1), "ember")
    m.box(waist, (0, 12, -4), (6, 12, 1), "cloth", fray=True); m.box(waist, (0, 12.6, 1), (13, 13, 8.6), "cloth", fray=True)
    for s in (1, -1): b = m.bone(f"tasset{s}", (s * 5, 18.4, 0), (0, 0, s * 14), waist); m.box(b, (s * 6, 14.4, 0), (3.6, 8, 8.6), "plate")
    chest = m.bone("chest", (0, 22, 0), parent=waist)
    m.box(chest, (0, 27.4, 0), (14, 11, 9), "plate", trim=whole); m.box(chest, (0, 23.4, 0), (11.6, 3, 8), "leather")
    if whole: m.box(chest, (0, 28, -4.9), (4, 4, 0.8), "ember")
    else:
        m.box(chest, (0, 27.4, -4.8), (8, 8, 0.8), "char"); m.box(chest, (0, 27.4, -5.2), (4.6, 6, 0.7), "ember")
        for s in (1, -1): m.box(chest, (s * 5.4, 25, -4.9), (1, 7, 0.7), "ember")
    m.box(chest, (0, 34, 0.4), (19, 4, 12), "horn"); m.box(chest, (0, 32, -4.6), (12, 3, 3), "horn")                         # 털 망토깃
    for s in (1, -1):
        m.box(chest, (s * 3.8, 27, -5), (1.4, 13, 0.9), "brass"); p = m.bone(f"pad{s}", (s * 9, 33, 0), (0, 0, s * -12), chest); m.box(p, (s * 10.6, 32.6, 0), (7, 5.4, 10), "plate"); m.box(p, (s * 10.6, 29.8, 0), (7.6, 1.2, 10.6), "brass")
        for i, (z, h) in enumerate(((-3, 6), (1, 9), (4, 6))): h += 0 if whole else 3; bone(m, f"padice{s}{i}", (s * 11.4, 35, z), (z * 4, 0, s * -(16 + i * 6)), p, ((s * 11.4, 35 + h / 2, z), (2.4, h, 2.4), "ember"))
    cape = m.bone("cape", (0, 33, 5), (-6, 0, 0), chest); m.box(cape, (0, 19, 6), (17, 28, 1), "cloth", fray=True)
    co = m.bone("coffin", (0, 30, 8), (0, 0, 14 if whole else 0), chest)                                                    # 짊어진 관
    for y, w, h in ((42, 11, 6), (35, 15, 8), (25, 13, 12), (15.4, 10, 7)): m.box(co, (0, y, 10.4), (w, h, 5), "leather"); m.box(co, (0, y, 13.4 if whole else 8.2), (w - 2.4, h, 0.8), "char")
    lid = m.bone("lid", (7.4, 30, 13), (0, 0, 0) if whole else (0, 118, 0), co)
    for y, w, h in ((42, 11.6, 6.6), (35, 15.6, 8), (25, 13.6, 12), (15.2, 10.6, 7.6)): m.box(lid, (0, y, 14), (w, h, 1.8), "horn" if not whole else "leather")
    m.box(lid, (0, 29, 15.2), (2, 24, 0.9), "brass"); m.box(lid, (0, 35, 15.2), (9, 2, 0.9), "brass"); m.box(lid, (0, 35, 15.6), (2.6, 2.6, 0.8), "ember")
    if whole:
        for y, w in ((38, 16.6), (22, 14.6)): m.box(co, (0, y, 11.4), (w, 1.7, 8.6), "brass")
    else:
        m.box(co, (0, 31, 13), (9, 24, 1), "ember")
        for s in (1, -1):                                                                                                  # 관에서 솟은 얼음 날개
            wg = m.bone(f"wing{s}", (s * 4, 36, 13), (0, s * 20, 0), co)
            for i, (a, ln, w) in enumerate(((-28, 27, 5), (-54, 31, 5.4), (-80, 25, 4.6), (-106, 18, 3.8))): bone(m, f"fe{i}{s}", (s * 4, 36, 13), (-10, 0, s * a), wg, ((s * 4, 36 + ln / 2, 13), (w, ln, 2), "plate" if i % 2 else "ember"), ((s * 4, 37 + ln, 13), (w * 0.5, 4, 1.4), "ember"))
    head = m.bone("head", (0, 35, -1), parent=chest)
    m.box(head, (0, 39.6, -1.4), (8.6, 9, 8.6), "char"); m.box(head, (0, 40, 1), (10, 10, 8), "cloth"); m.box(head, (0, 39.4, -6), (7, 8, 1), "brass" if whole else "horn"); m.box(head, (0, 36.6, -6.4), (3.6, 4.4, 1), "brass" if whole else "char")
    for s in (1, -1): m.box(head, (s * 1.9, 40.6, -6.7), (2.2, 1.1 if whole else 1.8, 0.5), "ember")
    m.box(head, (0, 44, -1), (10.6, 2.4, 10.6), "brass")
    for i in range(9):                                                                                                    # 얼음 왕관
        a = 360 * i / 9; h = (9 if i in (0,) else 6.4 if i % 2 else 5) + (0 if whole else 4); r = m.bone(f"crown{i}", (0, 45, -1), (0, a, 0), head); c = m.bone(f"tine{i}", (0, 45, -6), (12, 0, 0), r); m.box(c, (0, 45 + h / 2, -6), (2.2, h, 1.8), "ember")
    beard = m.bone("beard", (0, 36, -6), (-10, 0, 0), head)
    for x, h in ((-2.4, 5), (0, 8), (2.4, 6)): m.box(beard, (x, 35 - h / 2, -6), (1.8, h, 1.6), "horn")
    for side, s in (("r", 1), ("l", -1)):
        u = m.bone(f"armu_{side}", (s * 9.4, 31.6, 0), parent=chest); m.box(u, (s * 10.8, 26.6, 0), (4.6, 10, 5.4), "leather"); f = m.bone(f"armf_{side}", (s * 10.8, 21.8, 0), parent=u)
        m.box(f, (s * 10.8, 17.4, 0), (5.6, 8.6, 6.2), "plate"); m.box(f, (s * 10.8, 20.8, 0), (6.6, 1.6, 7.2), "brass"); m.box(f, (s * 10.8, 12.4, 0), (4.4, 3, 5), "leather")
        if s < 0:
            for i in range(5): m.box(f, (-13.4 + 0.2 * i, 14 - i * 2.2, 0), (1.4 if i % 2 else 0.8, 2, 0.8 if i % 2 else 1.4), "brass")
            for k in (-1, 0, 1): m.box(f, (-10.8, 10, k * 1.6), (1, 3, 1), "horn")
        u = m.bone(f"legu_{side}", (s * 4, 17, 0), parent=root); m.box(u, (s * 4, 13, 0), (5.4, 8, 6), "leather"); lo = m.bone(f"legl_{side}", (s * 4, 9, 0), parent=u)
        m.box(lo, (s * 4, 5.4, 0), (5.8, 7.6, 6.4), "plate"); m.box(lo, (s * 4, 9.4, -3.2), (4.4, 3, 1.6), "brass"); m.box(lo, (s * 4, 1.2, -1.6), (6.2, 2.4, 9.6), "plate")
    w = m.bone("weapon", (10.8, 12.4, 0), parent="armf_r")                                                                # 무덤 삽을 닮은 얼음 도끼창
    m.box(w, (10.8, 21, 0), (1.9, 54, 1.9), "leather"); m.box(w, (10.8, -6.6, 0), (3, 3, 3), "brass")
    for y in (10, 15, 40): m.box(w, (10.8, y, 0), (2.7, 1.6, 2.7), "brass")
    m.box(w, (10.8, 47, 0), (3.4, 5, 4.4), "brass"); m.box(w, (10.8, 55, 0), (2, 13, 12), "plate"); m.box(w, (10.8, 63.6, 0), (1.8, 5, 8.4), "plate"); m.box(w, (10.8, 67.4, 0), (1.5, 3.6, 4), "ember"); m.box(w, (10.8, 55, 0), (2.5, 10, 3), "ember")
    for z in (-6.8, 6.8): m.box(w, (10.8, 55, z), (1.3, 13.6, 2), "ember")
    if not whole:
        for i, (z, a) in enumerate(((-7, 50), (7, -50))): bone(m, f"wice{i}", (10.8, 50, z), (a, 0, 0), w, ((10.8, 54, z), (2, 10, 2.6), "ember"))
    biped(m, W_REST)
    for n in ("attack", "spawn", "death"): redo(m, n)
    raise_ = wmix(chest=(20, -6, 0), head=(8, 0, 0), armu_r=(158, 0, 6), armf_r=(24, 0, 0), weapon=(-30, 0, 0), armu_l=(140, 0, -10), armf_l=(40, 0, 0), legu_r=(-10, 0, 6), legu_l=(14, 0, -6), legl_l=(-18, 0, 0))
    crash = wmix(chest=(-40, 8, 0), head=(26, 0, 0), armu_r=(66, 0, -10), armf_r=(8, 0, 0), weapon=(-136, 0, 0), armu_l=(58, 0, 10), armf_l=(20, 0, 0), legu_r=(-26, 0, 6), legl_r=(-10, 0, 0), legu_l=(40, 0, -6), legl_l=(-44, 0, 0), root={"p": (0, -3, -2)}, cape=(-24, 0, 0))
    # 빙벽: 도끼창을 내리찍어 얼음벽을 밀어낸다
    h = HIT["glacier"]; m.poses("glacier", h + 0.9, "once", [(0, W_REST), (0.5, raise_), (h - 0.12, raise_), (h, crash), (h + 0.4, crash), (h + 0.9, W_REST)])
    # 눈보라: 도끼창 자루로 땅을 찍고 왼손으로 바람을 휘젓는다
    call = wmix(chest=(12, 0, 0), head=(26, 0, 0), armu_r=(100, 0, 20), armf_r=(30, 0, 0), weapon=(-126, 0, 0), armu_l=(160, 0, -26), armf_l=(10, 0, 0)); knock = {**call, "chest": (-14, 0, 0), "armu_r": (64, 0, 16), "armf_r": (30, 0, 0), "weapon": (-92, 0, 0), "armu_l": (70, 0, -20)}
    h = HIT["blizzard"]; stir = lambda s: {**call, "chest": (8, s * 16, 0), "armu_l": (140, 0, -40 + s * 34), "head": (20, s * -10, 0)}
    m.poses("blizzard", h + STORM + 0.6, "once", [(0, W_REST), (0.45, call), (h - 0.12, call), (h, knock), (h + 0.3, knock), *[(h + 0.3 + STORM * i / 7, stir(1 if i % 2 else -1)) for i in range(1, 7)], (h + STORM + 0.6, W_REST)])
    # 걸으면서 왼손을 들어 고드름을 부른다 (다리는 건드리지 않는다)
    up = {k: W_REST[k] for k in ("chest", "head", "armu_l", "armf_l")}; hand = {"chest": (6, 14, 0), "head": (16, 0, 0), "armu_l": (164, 0, -18), "armf_l": (12, 0, 0)}
    m.poses("meteor", 1.8, "once", [(0, up), (0.4, hand), (1.2, hand), (1.4, {**hand, "chest": (-10, 10, 0), "armu_l": (70, 0, -10)}), (1.8, up)])
    kneel = wmix(chest=(-34, 0, 0), head=(-10, 0, 0), armu_r=(56, 0, 10), armf_r=(30, 0, 0), weapon=(-84, 0, 0), armu_l=(50, 0, 10), armf_l=(60, 0, 0), legu_r=(-10, 0, 6), legl_r=(-76, 0, 0), legu_l=(76, 0, -6), legl_l=(-76, 0, 0), root={"p": (0, -8, 0)})
    burst = wmix(chest=(22, 0, 0), head=(24, 0, 0), armu_r=(60, 0, 74), armf_r=(20, 0, 0), weapon=(-60, 0, 0), armu_l=(40, 0, -80), armf_l=(20, 0, 0))
    if whole:
        shake = lambda s: {**kneel, "coffin": {"r": (0, 0, s * 7), "p": (0, 0, 1)}, "lid": (0, 6 + s * 5, 0)}
        m.poses("transform", 2.1, "once", [(0, W_REST), (0.45, kneel), *[(0.6 + 0.16 * i, shake(1 if i % 2 else -1)) for i in range(7)], (1.72, kneel), (1.85, burst), (2.1, burst)])
    else:
        m.poses("emerge", 1.4, "once", [(0, burst), (0.7, burst), (1.4, W_REST)])
        for s in (1, -1): m.key(f"wing{s}", "scale", (0, GONE), (0.1, GONE), (0.45, (1.2, 1.2, 1.2)), (0.7, ONE), (1.4, ONE))
        for a in m.anims:
            if a["name"] in ("idle", "walk"):
                m.anim, ln = a["animators"], 2.4 if a["name"] == "idle" else 1.0
                for s in (1, -1): m.key(f"wing{s}", "rotation", (0, ZERO), (ln / 2, (0, s * -12, s * 7)), (ln, ZERO))
    # 비석: 도끼창으로 땅을 찍어 비석을 세우고, 바람을 모았다가 4초에 터뜨린다
    m.poses("tombs", 4.9, "once", [(0, W_REST), (0.5, raise_), (0.88, raise_), (1.0, crash), (1.4, crash), *[(1.9 + 0.35 * i, stir(1 if i % 2 else -1)) for i in range(6)], (3.88, call), (4.0, knock), (4.4, knock), (4.9, W_REST)])
    if whole: el.entrance(m, W_REST, kneel, burst)
    fall = wmix(chest=(-70, 0, 8), head=(-20, 0, 14), armu_r=(30, 0, 30), armf_r=(10, 0, 0), weapon=(-40, 0, 40), armu_l=(30, 0, -20), legu_r=(34, 0, 8), legl_r=(-94, 0, 0), legu_l=(34, 0, -8), legl_l=(-94, 0, 0), root={"p": (0, -9, 0)})
    m.poses("death", 2.0, "once", [(0, W_REST), (0.3, {**burst, "head": (30, 0, 0)}), (0.8, kneel), (1.1, kneel), (1.5, fall), (2.0, fall)]); m.key("root", "scale", (0, ONE), (1.7, ONE), (2.0, (1, 0.03, 1)))
    return m


def fx_icicle():
    """거대한 고드름이 떨어져 박히고 둘레로 얼음 가시가 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_frost_icicle", el.FX, seed=29, dens=1); m.new_anim("play", 1.6, "once"); b, t = m.bone("ice", (0, 0, 0), (5, 25, -5)), el.SWORD_LAND
    for i, (y, h, w) in enumerate(((4, 14, 4), (16, 14, 8), (30, 16, 12), (46, 18, 16), (62, 16, 12), (75, 12, 7))): c = m.bone(f"seg{i}", (0, y, 0), (0, i * 31, 0), b); m.box(c, (0, y, 0), (w, h, w), "ember" if i % 2 else "plate"); m.box(c, (0, y, 0), (w * 0.6, h + 1, w * 1.12), "ember")
    trail = m.bone("trail", (0, 70, 0), parent=b)
    for size, sides in (((26, 60, 0.1), ("north", "south")), ((0.1, 60, 26), ("east", "west"))): m.box(trail, (0, 104, 0), size, "flame", sides=sides)
    m.key("ice", "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 2, 0)), (t + 0.12, ZERO), (1.6, ZERO)); m.key("ice", "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (1.25, ONE), (1.5, GONE), (1.6, GONE)); m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE), (1.6, GONE))
    for i in range(9):
        a = math.tau * i / 9; x, z = 20 * math.sin(a), -20 * math.cos(a); o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-28, 0, 0), o); el.spike(m, c, x, z, 20, 6.5, 0); el.rise(m, c, t + 0.02, 20, 0.5, 0.25)
    return m


def build():
    out = []
    icy = {**FROST, "plate": [(46, 104, 168), (76, 142, 200), (116, 182, 226), (164, 216, 242), (220, 244, 252)], "char": [(70, 130, 184), (104, 168, 214), (146, 204, 236), (196, 232, 248)]}
    for ramps, makers in ((THORN, (thorn,)), (CORPSE, (corpse,)), (BOWBONE, (bonebow,)), (WITHERED, (withered,)), (WRAITH, (wraith,)), (GHOUL, (ghoul,)), (RIME, (rimebow,)), (CINDER, (emberbow,)), (CRYPT, (crypt,)),
                          (WARDEN, (lambda: warden(1), lambda: warden(2))), (icy, (lambda: el.fx_ring("jhfx_frost_core", 0, 72, 14, 36), fx_icicle))):
        with colors(**ramps): out += [f() for f in makers]
    return out


def main():
    made = build()
    for m in made:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" not in sys.argv: return
    B, mobs, (a, b), fx = ROOT / "build", made[:9], made[9:11], made[11:]
    for k in range(3): el.strip(B / f"lowland_mobs{k + 1}.png", [el.shot(m, "idle", 0, y, 10, (300, 380), 7, 20) for m in mobs[k * 3:k * 3 + 3] for y in (180, 220)])
    act = dict(yaw=225, size=(200, 240), scale=4.2, mid=20)
    for k in range(2): el.strip(B / f"lowland_anim{k + 1}.png", [el.shot(m, n, t, **act) for m in mobs[k * 5:k * 5 + 5] for n, t in (("walk", 0.0), ("attack", 0.1), ("attack", 0.55 if m.name.endswith("bow") else 0.2))])
    el.strip(B / "lowland_boss.png", [el.shot(m, "idle", 0, y, 10, (480, 560), 6, 36) for m in (a, b) for y in (180, 220)] + [el.shot(a, "idle", 0, 30, 10, (480, 560), 6, 36)])
    act = dict(yaw=230, size=(360, 420), scale=4, mid=34)
    el.strip(B / "lowland_boss_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "glacier", 0.8), (a, "glacier", 1.7), (a, "meteor", 0.6), (a, "blizzard", 0.9), (b, "blizzard", 1.3), (b, "blizzard", 2.5), (a, "transform", 1.2), (b, "death", 1.6))])
    el.strip(B / "lowland_fx.png", [el.shot(fx[0], "play", 0.4, 200, 30, (460, 400), 2.4, 10), el.shot(fx[1], "play", 0.75, 200, 15, (400, 400), 3.6, 40)])


if __name__ == "__main__":
    main()
