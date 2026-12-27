"""필드 보스 모델 생성기: 제단에 나타나는 바위갈기 멧돼지 '쿠르간', 천년 벚나무 '도르벨', 흑철 뿔벌레 '카르둔'.
칠하는 법은 gen_ember_lord.py 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_altar.py [--preview]
출력: models/boss/jhboss_{boar,elder,beetle}.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/altar_*.png

좌표: 앞 = -Z, 오른쪽 = +X, 발밑 = 원점. 뼈에 준 각도에 동작 값이 더해진다. x 회전이 + 면 앞으로 뻗은 것은 들리고 위로 선 것은 뒤로 눕는다.
공격 동작의 타격 시각(HIT)은 dungeons.yml 의 windup 과 같아야 한다.
"""
import math
import shutil
import sys

import gen_ember_lord as el
from gen_chests import colors
from gen_fx_models import ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.2, "boulder": 1.2, "stampede": 1.1, "cage": 2.4, "gale": 1.4, "pincer": 1.8, "recall": 2.2}
SIDES = (("r", 1), ("l", -1))
tau = math.tau
IVORY = [(92, 76, 58), (142, 122, 92), (188, 168, 132), (224, 208, 174), (246, 238, 214)]
BOAR = dict(leather=[(44, 28, 22), (68, 44, 32), (98, 66, 44), (134, 94, 62)], plate=[(40, 46, 42), (64, 72, 62), (92, 102, 84), (126, 136, 110), (170, 178, 146)],
            cloth=[(20, 14, 16), (32, 24, 24), (48, 36, 32), (68, 52, 42), (92, 70, 54), (120, 94, 70)], horn=IVORY, char=[(18, 12, 14), (28, 20, 20), (40, 30, 28), (58, 44, 38)],
            brass=[(32, 52, 26), (52, 82, 34), (80, 118, 46), (118, 158, 66), (166, 200, 100)], ember=[(130, 70, 10), (196, 120, 20), (240, 176, 48), (255, 220, 120), (255, 248, 210)])
ELDER = dict(leather=[(52, 34, 30), (82, 56, 44), (116, 82, 62), (150, 112, 84)], plate=[(40, 26, 26), (64, 44, 38), (92, 66, 54), (124, 92, 74), (164, 128, 102)],
             cloth=[(150, 58, 92), (196, 88, 124), (226, 124, 156), (244, 164, 188), (252, 200, 214), (255, 230, 236)], horn=[(96, 70, 52), (134, 102, 76), (172, 138, 104), (206, 174, 136), (234, 208, 172)],
             char=[(24, 14, 18), (36, 22, 26), (52, 32, 34), (72, 48, 46)], brass=[(38, 56, 28), (62, 88, 38), (92, 124, 52), (130, 162, 76), (178, 204, 116)],
             ember=[(170, 40, 100), (226, 80, 140), (255, 140, 184), (255, 200, 220), (255, 244, 248)])
BEETLE = dict(leather=[(26, 22, 34), (42, 36, 52), (62, 54, 74), (88, 78, 100)], plate=[(14, 16, 28), (26, 32, 52), (42, 54, 82), (68, 88, 122), (122, 150, 184)],
              cloth=[(110, 56, 20), (150, 84, 30), (190, 116, 44), (220, 150, 68), (240, 186, 104), (252, 220, 160)], horn=[(30, 28, 40), (52, 50, 68), (82, 82, 106), (124, 126, 152), (186, 190, 212)],
              char=[(10, 8, 16), (18, 16, 28), (28, 26, 42), (42, 40, 62)], brass=[(86, 48, 18), (138, 82, 28), (190, 124, 46), (230, 172, 80), (252, 220, 146)],
              ember=[(150, 30, 10), (214, 70, 16), (250, 124, 30), (255, 190, 84), (255, 242, 196)])


def z0(*names): return {n: ZERO for n in names}


def pose(rest):
    return lambda **over: {**rest, **over}


# ── 바위갈기 멧돼지 ──

LEGS = [a + b + "_" + s for a in "fb" for b in "ul" for s in "rl"]


def boar():
    """등에 이끼 낀 바위를 지고 네 갈래 엄니를 가진 멧돼지"""
    m = el.Painted("jhboss_boar", el.BOSS, seed=201, dens=1.4)
    root = m.bone("root"); body = m.bone("body", (0, 20, 6), parent=root)
    m.box(body, (0, 25, -7), (24, 23, 18), "leather"); m.box(body, (0, 23.5, 8), (20, 19, 15), "leather"); m.box(body, (0, 23, 18), (15, 15, 7), "leather")
    m.box(body, (0, 13.4, 0), (15, 3, 24), "char")
    for i, (x, y, z, w, h, d, a) in enumerate(((-6, 38, -10, 11, 7, 10, 12), (6, 39, -8, 10, 9, 9, -10), (0, 39, 0, 13, 8, 9, 4), (-6, 35, 7, 9, 6, 9, 14), (6, 35, 8, 9, 7, 8, -12), (0, 33, 16, 9, 6, 7, 6))):  # 등의 바위
        b = m.bone(f"rock{i}", (x, y, z), (a * 0.6, a, -a), body); m.box(b, (x, y, z), (w, h, d), "plate"); m.box(b, (x, y + h / 2 + 0.3, z), (w * 0.8, 1.2, d * 0.8), "brass")
    for s in (1, -1):
        b = m.bone(f"guard{s}", (s * 12, 30, -8), (0, 0, s * -14), body); m.box(b, (s * 13, 27, -8), (3.4, 14, 14), "plate"); m.box(b, (s * 14.4, 28, -8), (1.4, 8, 8), "plate"); m.box(b, (s * 13.4, 34.4, -8), (3, 1.2, 12), "brass")
        m.box(body, (s * 10.4, 25, 9), (1, 9, 1.6), "ember"); m.box(body, (s * 10.4, 23, 13), (1, 6, 1.4), "ember")
    for i in range(6):                                                                                                         # 갈기
        z = -20 + i * 3.2; b = m.bone(f"mane{i}", (0, 34, z), (22 - i * 3, 0, 0), body); m.box(b, (0, 39 + (2 if i in (1, 2) else 0), z), (3.4, 11, 3.6), "cloth", fray=True)
        for s in (1, -1): c = m.bone(f"mane{i}{s}", (s * 4, 34, z), (22 - i * 3, 0, s * -24), body); m.box(c, (s * 4, 38, z), (2.8, 8, 3.2), "cloth", fray=True)
    neck = m.bone("neck", (0, 25, -14), parent=body); m.box(neck, (0, 25, -19), (19, 19, 10), "leather"); m.box(neck, (0, 15.6, -19), (11, 2, 8), "cloth", fray=True)
    head = m.bone("head", (0, 24, -22), parent=neck)
    m.box(head, (0, 25, -28), (16, 16, 13), "leather"); m.box(head, (0, 21.5, -38), (11, 10, 9), "leather"); m.box(head, (0, 21.6, -43.4), (9, 8, 3), "char")
    for s, a in SIDES: m.box(head, (a * 2.2, 21.8, -45), (1.8, 2.6, 0.6), "ember")
    m.box(head, (0, 33.6, -28), (12, 3.4, 12), "plate"); m.box(head, (0, 28.4, -36), (8, 3, 8), "plate"); m.box(head, (0, 35.6, -28), (8, 1, 8), "brass")
    for s, a in SIDES:
        m.box(head, (a * 7, 27.6, -34.8), (2.6, 2.4, 1), "ember"); m.box(head, (a * 7, 29.8, -34.6), (5, 1.8, 2), "plate")
        e = m.bone(f"ear_{s}", (a * 7, 32, -24), (-10, 0, a * -34), head); m.box(e, (a * 7, 36, -24), (4, 9, 1.8), "leather"); m.box(e, (a * 7, 35.4, -25), (2.2, 6, 0.6), "cloth")
        t = m.bone(f"tusk_{s}", (a * 6, 19, -39), (0, a * -14, a * -52), head); m.box(t, (a * 6, 23, -39), (3.4, 9, 3.4), "horn")                           # 위로 말려 오르는 엄니
        t2 = m.bone(f"tusk2_{s}", (a * 6, 27, -39), (0, 0, a * 46), t); m.box(t2, (a * 6, 31, -39), (2.8, 9, 2.8), "horn")
        t3 = m.bone(f"tusk3_{s}", (a * 6, 35, -39), (8, 0, a * 26), t2); m.box(t3, (a * 6, 37.6, -39), (1.8, 6, 1.8), "horn")
        t = m.bone(f"small_{s}", (a * 7, 18, -33), (0, 0, a * -66), head); m.box(t, (a * 7, 21, -33), (2.4, 7, 2.4), "horn"); t2 = m.bone(f"small2_{s}", (a * 7, 24, -33), (0, 0, a * 50), t); m.box(t2, (a * 7, 26.6, -33), (1.6, 6, 1.6), "horn")
    jaw = m.bone("jaw", (0, 18, -28), parent=head); m.box(jaw, (0, 16.4, -35), (9, 3.4, 14), "leather"); m.box(jaw, (0, 18.4, -36), (6, 0.8, 10), "char")
    for s, a in SIDES:
        for n, x, z, top, k in (("f", 8, -11, 19, 1.1), ("b", 7.4, 14, 19, 1)):
            u = m.bone(f"{n}u_{s}", (a * x, top, z), parent=body); m.box(u, (a * (x + 1), top - 4, z), (8.4 * k, 12, 9.4 * k), "leather")
            lo = m.bone(f"{n}l_{s}", (a * (x + 1), 11, z), parent=u); m.box(lo, (a * (x + 1), 7, z), (5.8, 9, 6), "leather"); m.box(lo, (a * (x + 1), 2.2, z - 0.6), (7, 4.4, 7.6), "char"); m.box(lo, (a * (x + 1), 8, z - 3.2), (6.4, 4, 1.4), "plate")
    t = m.bone("tail", (0, 28, 21), (-24, 0, 0), body); m.box(t, (0, 27.6, 25), (1.8, 1.8, 8), "leather"); m.box(t, (0, 27.6, 30), (3.4, 3.4, 4), "cloth", fray=True)

    rest = {"root": {"r": ZERO, "p": ZERO}, "body": {"r": ZERO, "p": ZERO}, **z0("neck", "head", "jaw", "tail", *LEGS)}; P = pose(rest)
    m.poses("idle", 3.0, "loop", [(3 * k / 4, P(body={"r": ZERO, "p": (0, -0.7 * math.sin(tau * k / 4), 0)}, neck=(-2 * math.sin(tau * k / 4), 3 * math.cos(tau * k / 4), 0), jaw=(-6 - 5 * math.sin(tau * k / 4), 0, 0), tail=(0, 16 * math.sin(tau * k / 4), 0))) for k in range(5)])

    def gait(k, amp, bob):
        s, c = math.sin(tau * k / 4), math.cos(tau * k / 4)
        return P(body={"r": (bob * s, 0, 0), "p": (0, abs(c) * bob * 0.4, 0)}, neck=(-bob * s, 0, 0), fu_r=(amp * s, 0, 0), fl_r=(-max(0, amp * c), 0, 0), fu_l=(-amp * s, 0, 0), fl_l=(-max(0, -amp * c), 0, 0),
                 bu_r=(-amp * s, 0, 0), bl_r=(-max(0, -amp * c), 0, 0), bu_l=(amp * s, 0, 0), bl_l=(-max(0, amp * c), 0, 0), tail=(0, 10 * s, 0))
    m.poses("walk", 0.9, "loop", [(0.9 * k / 4, gait(k, 26, 3)) for k in range(5)])
    rear = P(body={"r": (34, 0, 0), "p": (0, 8, 6)}, neck=(10, 0, 0), head=(14, 0, 0), jaw=(-26, 0, 0), fu_r=(40, 0, 0), fl_r=(-70, 0, 0), fu_l=(52, 0, 0), fl_l=(-60, 0, 0), bu_r=(-34, 0, 0), bu_l=(-34, 0, 0))
    stomp = P(body={"r": (-10, 0, 0), "p": (0, -4, -4)}, neck=(-8, 0, 0), head=(6, 0, 0), jaw=(-20, 0, 0), fu_r=(24, 0, 0), fl_r=(-16, 0, 0), fu_l=(24, 0, 0), fl_l=(-16, 0, 0), bu_r=(12, 0, 0), bu_l=(12, 0, 0))
    h = HIT["slam"]; m.poses("slam", h + 0.8, "once", [(0, rest), (0.6, rear), (h - 0.12, rear), (h, stomp), (h + 0.35, stomp), (h + 0.8, rest)])
    dig = P(body={"r": (-14, 0, 0), "p": (0, -4, -3)}, neck=(-24, 0, 0), head=(-26, 0, 0), fu_r=(18, 0, 0), fl_r=(-20, 0, 0), fu_l=(18, 0, 0), fl_l=(-20, 0, 0), bu_r=(14, 0, 0), bu_l=(14, 0, 0))
    toss = P(body={"r": (12, 0, 0), "p": (0, 2, 2)}, neck=(34, 0, 0), head=(34, 0, 0), jaw=(-24, 0, 0), bu_r=(-12, 0, 0), bu_l=(-12, 0, 0))
    h = HIT["boulder"]; frames = [(0, rest), (0.4, dig), (h - 0.2, dig), (h, toss)]
    for i in range(1, 5): frames += [(h + 0.8 * i - 0.35, dig), (h + 0.8 * i, toss)]
    m.poses("boulder", h + 4.0, "once", [*frames, (h + 4.0, rest)])
    paw = lambda k: P(body={"r": (-8, 0, 0), "p": (0, -2, 0)}, neck=(-14, 0, 0), head=(-10, 0, 0), fu_r=(34 if k else -20, 0, 0), fl_r=(-50 if k else 0, 0, 0), jaw=(-14, 0, 0), tail=(30, 0, 0))
    m.poses("stampede", HIT["stampede"], "once", [(0, rest), *[(0.2 + 0.2 * i, paw(i % 2 == 0)) for i in range(4)], (HIT["stampede"], paw(False))])
    m.poses("run", 2.4, "once", [(round(0.1 * k, 1), {**gait(k, 46, 9), "head": (-16, 0, 0), "jaw": (-18, 0, 0)}) for k in range(25)])
    down = lambda s: P(body={"r": (-4, 0, s * 5), "p": (0, -8, 0)}, neck=(-20, s * 14, s * 8), head=(-10, 0, s * 12), jaw=(-28, 0, 0), fu_r=(50, 0, 14), fl_r=(-60, 0, 0), fu_l=(50, 0, -14), fl_l=(-60, 0, 0), bu_r=(-40, 0, 14), bl_r=(60, 0, 0), bu_l=(-40, 0, -14), bl_l=(60, 0, 0))
    m.poses("dizzy", 4.0, "once", [(0, stomp), *[(0.3 + 0.5 * i, down(1 if i % 2 else -1)) for i in range(7)], (4.0, rest)])
    el.entrance(m, rest, stomp, rear)
    fall = P(body={"r": (0, 0, 84), "p": (-8, -8, 0)}, neck=(-10, 0, 0), jaw=(-30, 0, 0), fu_r=(20, 0, 10), fu_l=(-10, 0, 0), bu_r=(-20, 0, 10), bu_l=(14, 0, 0))
    m.poses("death", 2.0, "once", [(0, rest), (0.35, rear), (0.8, down(1)), (1.25, fall), (2.0, fall)]); m.key("root", "scale", (0, ONE), (1.65, ONE), (2.0, (1.1, 0.02, 1.1)))
    return m


# ── 천년 벚나무 ──

def elder():
    """뿌리로 걷는 늙은 벚나무. 줄기에 얼굴이 있고 어깨와 머리에 꽃이 피었다"""
    m = el.Painted("jhboss_elder", el.BOSS, seed=211, dens=1.2)
    root = m.bone("root"); waist = m.bone("waist", (0, 18, 0), parent=root)
    m.box(waist, (0, 21, 0), (17, 9, 14), "leather"); m.box(waist, (0, 16, 0), (13, 4, 11), "plate")
    trunk = m.bone("trunk", (0, 25, 0), parent=waist)
    m.box(trunk, (0, 31, 0), (20, 13, 16), "leather"); m.box(trunk, (0, 42, 0), (25, 12, 19), "leather"); m.box(trunk, (0, 50, 0), (19, 6, 15), "leather")
    for x, y, z, w, hh in ((-9, 33, -8.4, 3, 15), (8.6, 31, -8.4, 3.4, 13), (-4, 27, -8.4, 2.6, 8), (4.4, 27.4, -8.6, 2.4, 9), (-12, 42, -5, 2.6, 13), (12, 41, -4, 2.6, 14), (0, 33, 8.6, 5, 16), (-7, 38, 9.4, 3, 18), (7, 37, 9.4, 3, 16)): m.box(trunk, (x, y, z), (w, hh, 2.4), "plate")
    for s, a in SIDES:                                                                                                         # 얼굴: 옹이 눈과 갈라진 입
        m.box(trunk, (a * 5.4, 43.4, -9.8), (5.6, 5, 1.6), "char"); m.box(trunk, (a * 5.2, 43.2, -10.6), (2.8, 2.6, 0.8), "ember")
        b = m.bone(f"brow_{s}", (a * 5.4, 47, -10), (0, 0, a * 16), trunk); m.box(b, (a * 5.4, 47, -10.6), (8, 2.4, 3), "plate")
        for i, zz in enumerate((-2, 4)): m.box(trunk, (a * (12.6 - i), 47.8, zz), (4, 2, 6), "brass")
    m.box(trunk, (0, 40, -11), (3, 6, 3.6), "leather"); m.box(trunk, (0, 34.6, -8.6), (10, 3, 1.4), "char"); m.box(trunk, (0, 34.6, -9.2), (7, 1.2, 0.8), "ember")
    for x, ln in ((-5, 9), (-2.4, 12), (0, 14), (2.4, 11), (5, 8)): b = m.bone(f"beard{x}", (x, 33, -9.4), (4, 0, 0), trunk); m.box(b, (x, 33 - ln / 2, -9.6), (2.4, ln, 1.2), "brass", fray=True)
    crown = m.bone("crown", (0, 52, 0), parent=trunk)
    for i, (ax, az, ln) in enumerate(((-30, 26, 15), (-24, -30, 14), (26, 20, 14), (28, -24, 13), (0, 4, 18))):
        b = m.bone(f"twig{i}", (0, 52, 0), (ax, 0, az), crown); m.box(b, (0, 52 + ln / 2, 0), (4, ln, 4), "leather")
    puffs = ((0, 72, 0, 24, 13, 24), (-14, 66, -6, 18, 12, 18), (14, 67, -4, 19, 12, 18), (-9, 66, 11, 19, 12, 17), (10, 66, 12, 18, 11, 17), (0, 80, 1, 15, 7, 15), (0, 63, -11, 15, 8, 11))
    for i, (x, y, z, w, hh, d) in enumerate(puffs):
        b = m.bone(f"puff{i}", (x, y, z), (0, 11 * i, 0), crown); m.box(b, (x, y, z), (w, hh, d), "cloth"); m.box(b, (x, y, z), (w * 0.7, hh + 3, d * 0.7), "cloth"); m.box(b, (x, y, z), (w + 3, hh * 0.6, d * 0.66), "cloth"); m.box(b, (x, y, z), (w * 0.66, hh * 0.6, d + 3), "cloth")
    for i, (x, z, ln) in enumerate(((-18, -9, 14), (18, -8, 16), (-17, 10, 12), (17, 14, 13), (-6, -17, 7), (7, -17, 8))): b = m.bone(f"vine{i}", (x, 62, z), parent=crown); m.box(b, (x, 62 - ln / 2, z), (3, ln, 0.6), "cloth", fray=True)
    for s, a in SIDES:                                                                                                         # 팔: 굵은 가지와 뿌리 손가락
        up = m.bone(f"armu_{s}", (a * 13, 46, 0), parent=trunk); m.box(up, (a * 16, 40, 0), (8, 16, 9), "leather"); m.box(up, (a * 16, 47, 0), (13, 6, 13), "cloth"); m.box(up, (a * 17, 50, 0), (9, 4, 9), "cloth"); m.box(up, (a * 20, 40, 0), (1.6, 11, 4), "plate")
        fo = m.bone(f"armf_{s}", (a * 16, 32, 0), parent=up); m.box(fo, (a * 16, 24, 0), (10, 17, 10), "leather"); m.box(fo, (a * 16, 29, -5.4), (6, 8, 2), "plate"); m.box(fo, (a * 21.4, 24, 0), (1.6, 12, 5), "brass")
        for i, (dx, dz, tilt) in enumerate(((-3.6, -3.6, 10), (0.4, -4.4, 14), (4, -2.6, 8), (0, 4, -14))): f = m.bone(f"fin{i}_{s}", (a * 16 + dx, 16, dz), (tilt, 0, 0), fo); m.box(f, (a * 16 + dx, 11.6, dz), (2.6, 9, 2.6), "plate")
        t = m.bone(f"spur_{s}", (a * 19, 30, 3), (-30, 0, a * -44), fo); m.box(t, (a * 19, 35, 3), (2.4, 11, 2.4), "plate"); m.box(t, (a * 19, 41, 3), (6, 5, 6), "cloth")
        leg = m.bone(f"legu_{s}", (a * 6, 18, 0), parent=root); m.box(leg, (a * 6.6, 13, 0), (8, 11, 9), "leather")
        lo = m.bone(f"legl_{s}", (a * 6.8, 9, 0), parent=leg); m.box(lo, (a * 6.8, 5, 0), (9, 10, 10), "leather")
        for i, (dx, dz, yaw) in enumerate(((0, -7, 0), (5, -4, -50), (5, 4, -130), (-1, 7, 180), (-5, -3, 60))): r = m.bone(f"toe{i}_{s}", (a * 6.8, 2, 0), (0, yaw * a, 0), lo); m.box(r, (a * 6.8, 1.6, -8), (3.2, 3.2, 9), "plate"); m.box(r, (a * 6.8, 0.9, -13), (2, 1.8, 4), "plate")

    names = ("trunk", "crown", "armu_r", "armf_r", "armu_l", "armf_l", "legu_r", "legl_r", "legu_l", "legl_l")
    rest = {"root": {"r": ZERO, "p": ZERO}, "waist": ZERO, **z0(*names), "armu_r": (6, 0, 10), "armf_r": (18, 0, -6), "armu_l": (6, 0, -10), "armf_l": (18, 0, 6)}; P = pose(rest)

    def bloom(length):
        for i in range(len(puffs)): k = 0.03 + 0.01 * (i % 3); m.key(f"puff{i}", "scale", (0, ONE), (length * (0.4 + 0.03 * i), (1 + k, 1 - k, 1 + k)), (length, ONE))
        for i in range(6): m.key(f"vine{i}", "rotation", (0, ZERO), (length * 0.3, (0, 0, 9)), (length * 0.75, (6, 0, -9)), (length, ZERO))
    m.poses("idle", 4.0, "loop", [(k, P(trunk=(2 * math.sin(tau * k / 4), 0, 1.6 * math.cos(tau * k / 4)), armu_r=(6 + 4 * math.sin(tau * k / 4), 0, 12), armu_l=(6 - 4 * math.sin(tau * k / 4), 0, -12))) for k in range(5)]); bloom(4.0)

    def step(k):
        s, c = math.sin(tau * k / 4), math.cos(tau * k / 4)
        return P(root={"r": ZERO, "p": (0, abs(c) - 1, 0)}, trunk=(-5, -5 * s, -4 * s), legu_r=(24 * s, 0, 0), legl_r=(-max(0, 26 * c), 0, 0), legu_l=(-24 * s, 0, 0), legl_l=(-max(0, -26 * c), 0, 0), armu_r=(-22 * s, 0, 12), armu_l=(22 * s, 0, -12))
    m.poses("walk", 1.8, "loop", [(1.8 * k / 4, step(k)) for k in range(5)]); bloom(1.8)
    lift = P(trunk=(14, 0, 0), armu_r=(150, 0, 14), armf_r=(24, 0, 0), armu_l=(150, 0, -14), armf_l=(24, 0, 0), legu_r=(-8, 0, 0), legu_l=(-8, 0, 0), crown=(6, 0, 0))
    smash = P(root={"r": ZERO, "p": (0, -4, -2)}, trunk=(-40, 0, 0), crown=(12, 0, 0), armu_r=(80, 0, -6), armf_r=(6, 0, 0), armu_l=(80, 0, 6), armf_l=(6, 0, 0), legu_r=(24, 0, 0), legl_r=(-40, 0, 0), legu_l=(-8, 0, 0), legl_l=(-14, 0, 0))
    h = HIT["slam"]; m.poses("slam", h + 0.9, "once", [(0, rest), (0.6, lift), (h - 0.12, lift), (h, smash), (h + 0.4, smash), (h + 0.9, rest)])
    sink = P(root={"r": ZERO, "p": (0, -5, 0)}, trunk=(-28, 0, 0), crown=(14, 0, 0), armu_r=(58, 0, 8), armf_r=(4, 0, 0), armu_l=(58, 0, -8), armf_l=(4, 0, 0), legu_r=(34, 0, 8), legl_r=(-52, 0, 0), legu_l=(34, 0, -8), legl_l=(-52, 0, 0))
    wring = P(trunk=(10, 0, 0), crown=(8, 0, 0), armu_r=(96, 0, -34), armf_r=(40, 0, -20), armu_l=(96, 0, 34), armf_l=(40, 0, 20))
    h = HIT["cage"]; m.poses("cage", h + 0.9, "once", [(0, rest), (0.5, sink), *[(0.5 + 0.2 * i, {**sink, "trunk": (-28, 0, 3 if i % 2 else -3)}) for i in range(1, 8)], (h - 0.2, sink), (h, wring), (h + 0.4, wring), (h + 0.9, rest)])
    wave = lambda s: P(trunk=(4, s * 26, s * 8), crown=(0, s * 12, s * 10), armu_r=(70, 0, 60 if s > 0 else 20), armf_r=(20, 0, 0), armu_l=(70, 0, -20 if s > 0 else -60), armf_l=(20, 0, 0), legu_r=(0, 0, 8), legu_l=(0, 0, -8))
    m.poses("gale", 7.4, "once", [(0, rest), (0.6, lift), *[(HIT["gale"] + 0.5 * i, wave(1 if i % 2 else -1)) for i in range(11)], (7.4, rest)])
    el.entrance(m, rest, sink, lift)
    fall = P(root={"r": (-78, 0, 0), "p": (0, 2, 0)}, armu_r=(30, 0, 60), armu_l=(30, 0, -60), crown=(-10, 0, 0))
    m.poses("death", 2.0, "once", [(0, rest), (0.4, lift), (0.8, P(trunk=(-10, 0, 10))), (1.35, fall), (2.0, fall)]); m.key("root", "scale", (0, ONE), (1.65, ONE), (2.0, (1.1, 0.02, 1.1)))
    return m


# ── 흑철 뿔벌레 ──

BUG = [f"{b}{i}_{s}" for b in "ut" for i in range(3) for s in "rl"]


def beetle():
    """강철 껍질을 두른 사슴벌레. 껍질 틈으로 불씨가 새고, 화가 나면 껍질을 벌려 날개를 편다"""
    m = el.Painted("jhboss_beetle", el.BOSS, seed=221, dens=1.3)
    root = m.bone("root"); body = m.bone("body", (0, 17, 4), parent=root)
    m.box(body, (0, 15, 8), (23, 9, 30), "leather"); m.box(body, (0, 11, 6), (16, 3, 26), "char"); m.box(body, (0, 21, 10), (21, 6, 26), "ember")                      # 껍질 밑의 불
    for i in range(4): m.box(body, (0, 10.4, -2 + i * 6), (18, 1.6, 3), "plate")
    for s, a in SIDES:                                                                                                         # 딱지날개
        sh = m.bone(f"shell_{s}", (a * 5, 24, -5), (0, a * 2, 0), body)
        m.box(sh, (a * 6.8, 23, 8), (13.4, 10, 27), "plate"); m.box(sh, (a * 6.4, 28.4, 8), (10, 2.6, 22), "plate"); m.box(sh, (a * 6.2, 20.6, 23.4), (11.6, 9, 6), "plate"); m.box(sh, (a * 5.6, 18.6, 27.6), (8.6, 6, 4), "plate")
        m.box(sh, (a * 13.8, 21, 8), (1.6, 3, 25), "brass"); m.box(sh, (a * 0.9, 29.2, 8), (1, 2, 24), "brass")
        for i, z in enumerate((-1, 6, 13, 20)): t = m.bone(f"spike{i}_{s}", (a * 8, 29, z), (24, 0, a * -20), sh); m.box(t, (a * 8, 32 - i * 0.4, z), (3, 7 - i, 3.4), "horn")
        for z in (2, 9.5, 17): m.box(sh, (a * 13.6, 25, z), (0.9, 5, 1.6), "ember")
        w = m.bone(f"wing_{s}", (a * 5, 25, -2), (0, 0, 0), body); m.box(w, (a * 6, 24.6, 14), (9, 0.6, 30), "cloth", fray=True)
    chest = m.bone("chest", (0, 18, -7), parent=body); m.box(chest, (0, 19, -12), (25, 13, 12), "plate"); m.box(chest, (0, 26, -12), (17, 3, 9), "plate"); m.box(chest, (0, 13, -12), (15, 4, 10), "leather"); m.box(chest, (0, 19, -5.6), (22, 9, 2), "ember")
    m.box(chest, (0, 26.4, -17), (14, 1.6, 2), "brass"); h0 = m.bone("horn0", (0, 27, -12), (-34, 0, 0), chest); m.box(h0, (0, 33, -12), (4, 13, 4), "horn"); h1 = m.bone("horn1", (0, 39, -12), (-26, 0, 0), h0); m.box(h1, (0, 43, -12), (2.8, 9, 2.8), "horn"); m.box(h1, (0, 48, -12), (1.4, 3, 1.4), "ember")
    head = m.bone("head", (0, 17, -18), parent=chest); m.box(head, (0, 17, -22), (15, 9, 9), "plate"); m.box(head, (0, 22, -22), (10, 2, 7), "plate"); m.box(head, (0, 13.4, -25), (8, 3, 5), "char")
    for s, a in SIDES:
        m.box(head, (a * 7, 18.4, -24.4), (2.8, 3.4, 4), "ember"); m.box(head, (a * 7, 20.8, -24), (3.6, 1.6, 5), "horn")
        an = m.bone(f"feel_{s}", (a * 4, 21, -26), (34, a * -28, 0), head); m.box(an, (a * 4, 21, -31), (1, 1, 11), "horn"); m.box(an, (a * 4, 21, -37), (2.2, 2.2, 3), "brass")
        j = m.bone(f"jaw_{s}", (a * 4.6, 16, -26), (0, a * -34, 0), head); m.box(j, (a * 4.6, 16, -33), (5, 4.4, 15), "horn"); m.box(j, (a * 2.4, 16, -36), (3, 3, 3), "horn")                  # 큰턱: 바깥으로 벌어졌다 안으로 휜다
        j2 = m.bone(f"jaw2_{s}", (a * 4.6, 16, -40), (0, a * 38, 0), j); m.box(j2, (a * 4.6, 16, -46), (3.8, 3.6, 13), "horn"); m.box(j2, (a * 2.2, 16, -45), (3, 2.6, 2.6), "horn")
        j3 = m.bone(f"jaw3_{s}", (a * 4.6, 16, -52), (0, a * 34, 0), j2); m.box(j3, (a * 4.6, 16, -55.4), (2.4, 2.6, 8), "horn"); m.box(j3, (a * 4.6, 16, -60), (1.2, 1.4, 3), "ember")
        for i, (z, yaw) in enumerate(((-12, 28), (2, 0), (14, -28))):
            u = m.bone(f"u{i}_{s}", (a * 10, 15, z), (0, a * yaw, a * 34), body); m.box(u, (a * 17, 15, z), (15, 4.4, 4.8), "plate"); m.box(u, (a * 24, 15, z), (3.4, 5.4, 5.6), "brass")
            t = m.bone(f"t{i}_{s}", (a * 24, 15, z), (0, 0, a * -104), u); m.box(t, (a * 33, 15, z), (18, 3.2, 3.6), "horn"); m.box(t, (a * 43, 15, z), (4, 2, 2), "char"); m.box(t, (a * 33, 17, z), (3, 3, 1.4), "horn")

    rest = {"root": {"r": ZERO, "p": ZERO}, "body": {"r": ZERO, "p": ZERO}, **z0("chest", "head", "shell_r", "shell_l", "wing_r", "wing_l", "jaw_r", "jaw_l", "feel_r", "feel_l", *BUG)}; P = pose(rest)
    jaws = lambda a: {"jaw_r": (0, -a, 0), "jaw_l": (0, a, 0)}
    opened = {"shell_r": (30, -34, 26), "shell_l": (30, 34, -26)}
    m.poses("idle", 3.0, "loop", [(0.75 * k, P(body={"r": ZERO, "p": (0, 0.7 * math.sin(tau * k / 4), 0)}, feel_r=(10 * math.sin(tau * k / 4), 0, 0), feel_l=(-10 * math.sin(tau * k / 4), 0, 0), **jaws(5 * math.sin(tau * k / 4)))) for k in range(5)])

    def crawl(k, amp=20):
        out = {}
        for i in range(3):
            for s, a in SIDES: q = tau * k / 4 + (math.pi if (i + (s == "l")) % 2 else 0); out[f"u{i}_{s}"] = (0, amp * math.sin(q) * a, a * max(0, 16 * math.cos(q)))
        return out
    m.poses("walk", 0.7, "loop", [(0.7 * k / 4, P(body={"r": (0, 2 * math.sin(tau * k / 4), 0), "p": ZERO}, **crawl(k))) for k in range(5)])
    rear = P(body={"r": (30, 0, 0), "p": (0, 7, 5)}, chest=(10, 0, 0), head=(14, 0, 0), **jaws(24), **opened, u0_r=(0, 20, 30), u0_l=(0, -20, -30))
    stomp = P(body={"r": (-8, 0, 0), "p": (0, -5, -3)}, chest=(-8, 0, 0), head=(-6, 0, 0), **jaws(-14))
    h = HIT["slam"]; m.poses("slam", h + 0.8, "once", [(0, rest), (0.6, rear), (h - 0.12, rear), (h, stomp), (h + 0.35, stomp), (h + 0.8, rest)])
    wide = P(body={"r": (4, 0, 0), "p": (0, 0, 6)}, chest=(4, 0, 0), head=(6, 0, 0), **jaws(44)); snap = P(body={"r": (-4, 0, 0), "p": (0, -2, -9)}, head=(-4, 0, 0), **jaws(-26))
    h = HIT["pincer"]; frames = [(0, rest), (0.6, wide), (h - 0.12, wide), (h, snap)]
    for i in range(1, 4): frames += [(h + 1.3 * i - 0.5, wide), (h + 1.3 * i - 0.12, wide), (h + 1.3 * i, snap)]
    m.poses("pincer", h + 4.8, "once", [*frames, (h + 4.8, rest)])
    buzz = lambda s: P(body={"r": (20, 0, 0), "p": (0, 9 + s, 0)}, chest=(8, 0, 0), **jaws(20), **opened, wing_r=(16 * s, -60, 20 + 22 * s), wing_l=(16 * s, 60, -20 - 22 * s))
    h = HIT["recall"]; m.poses("recall", h + 0.9, "once", [(0, rest), *[(round(0.4 + 0.1 * i, 2), buzz(1 if i % 2 else -1)) for i in range(int((h - 0.5) / 0.1))], (h, stomp), (h + 0.4, stomp), (h + 0.9, rest)])
    el.entrance(m, rest, stomp, rear, sky=True)
    curl = {f"u{i}_{s}": (0, 0, a * 50) for i in range(3) for s, a in SIDES} | {f"t{i}_{s}": (0, 0, a * -30) for i in range(3) for s, a in SIDES}
    fall = P(root={"r": (0, 0, 176), "p": (0, 27, 0)}, **curl, **jaws(-20))
    m.poses("death", 2.0, "once", [(0, rest), (0.35, rear), (0.75, stomp), (1.3, fall), (2.0, fall)]); m.key("root", "scale", (0, ONE), (1.65, ONE), (2.0, (1.1, 0.02, 1.1)))
    return m


def main():
    made = []
    for ramps, f in ((BOAR, boar), (ELDER, elder), (BEETLE, beetle)):
        with colors(**ramps): made.append(f())
    for m in made:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" not in sys.argv: return
    B = ROOT / "build"
    el.strip(B / "altar.png", [el.shot(m, "idle", 0, y, 12, (420, 420), s, mid) for m, s, mid in zip(made, (5, 4.2, 4.4), (24, 42, 22)) for y in (180, 225)])
    act = dict(yaw=230, size=(330, 330), scale=3.4)
    a, b, c = made
    el.strip(B / "altar_anim.png", [el.shot(m, n, t, mid=d, **act) for m, n, t, d in ((a, "slam", 0.8, 28), (a, "stampede", 0.4, 24), (a, "dizzy", 1.0, 20), (a, "boulder", 1.2, 24), (b, "slam", 1.2, 40), (b, "cage", 1.0, 40), (b, "gale", 1.9, 40), (c, "slam", 0.8, 26), (c, "pincer", 1.0, 22), (c, "recall", 1.0, 26))])


if __name__ == "__main__":
    main()
