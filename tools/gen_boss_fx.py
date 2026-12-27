"""보스 전용 공격에 쓰는 이펙트 모델 (BossMoves.java 의 prop). 한 보스가 한 가지씩만 쓴다.

  python tools/gen_boss_fx.py [--preview]
결과: models/fx/jhfx_{ember_cleave, frost_wall, moss_{quake,root,seed}, moon_{foxfire,moonlight,tail}, tide_{whirl,shell,hook}, sun_{geyser,venom,beam}, dragon_{trail,comet}}.bbmodel
미리보기: build/boss_fx1.png, build/boss_fx2.png
앞 = -Z, 오른쪽 = +X, 16px = 1칸. 시간과 크기는 BossMoves.java 의 상수와 같아야 한다.
"""
import math
import random
import shutil
import sys

import gen_ember_lord as el
from gen_blossom import FOX
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

ICY = dict(THEMES["frost"], plate=[(46, 104, 168), (76, 142, 200), (116, 182, 226), (164, 216, 242), (220, 244, 252)], char=[(70, 130, 184), (104, 168, 214), (146, 204, 236), (196, 232, 248)])
POISON = dict(char=[(22, 34, 14), (36, 56, 20), (54, 84, 28), (78, 116, 38)], ember=[(60, 110, 20), (104, 168, 28), (156, 216, 48), (206, 246, 104), (244, 255, 196)])
SIDE = ("north", "south", "east", "west")


def model(name, length, seed):
    m = el.Painted("jhfx_" + name, el.FX, seed=seed, dens=1)
    m.new_anim("play", length, "once")
    return m


def flame(m, bone, x, z, w, h, y=0):
    """엇갈린 불꽃 판 두 장"""
    m.box(bone, (x, y + h / 2, z), (w, h, 0.1), "flame", sides=("north", "south"))
    m.box(bone, (x, y + h / 2, z), (0.1, h, w), "flame", sides=("east", "west"))


def turn(m, bone, t0, t1, a0, a1):
    """y 축으로 고르게 돈다. 클라이언트가 직선으로 이어 붙이므로 0.1초마다 끊어 준다"""
    n = max(1, round((t1 - t0) / 0.1))
    m.key(bone, "rotation", *[(round(t0 + (t1 - t0) * i / n, 3), (0, a0 + (a1 - a0) * i / n, 0)) for i in range(n + 1)])


def show(m, bone, t0, t1, end, grow=0.12, out=0.2):
    m.key(bone, "scale", (0, GONE), *([(t0, GONE)] if t0 else []), (t0 + grow, ONE), (t1, ONE), (t1 + out, GONE), *([(end, GONE)] if t1 + out < end else []))


# ── 바르칸 ──
def ember_cleave():
    """오른쪽(+X) 반원을 앞에서 뒤로 훑는 불의 칼자국. 반지름 9칸"""
    m = model("ember_cleave", 1.4, 41)
    for row, (r, n, h) in enumerate(((46, 3, 20), (92, 5, 28), (132, 7, 36))):
        for i in range(n):
            deg = -80 + 160 * i / (n - 1); a = math.radians(deg); x, z = r * math.cos(a), r * math.sin(a)
            o = m.bone(f"o{row}_{i}", (x, 0, z), (0, -deg, 0)); b = m.bone(f"s{row}_{i}", (x, 0, z), (m.rnd.uniform(-14, 14), 0, -18), o)
            el.spike(m, b, x, z, h, 9, 1.5); el.rise(m, b, 0.12 * i / (n - 1), h, 0.4, 0.3)
    for i in range(9):                                                                                                   # 바깥을 따라 번쩍이는 칼날
        deg = -80 + 20 * i; b = m.bone(f"arc{i}", (0, 12, 0), (0, -deg, 0)); m.box(b, (138, 12, 0), (10, 2, 50), "ember"); m.box(b, (128, 12, 0), (16, 0.6, 50), "flame", sides=("up", "down"))
        show(m, f"arc{i}", 0.012 * i, 0.22 + 0.02 * i, 1.4, 0.04, 0.15)
    return m


def ember_shard():
    """날아가며 도는 잿돌 파편. 6초"""
    m = model("ember_shard", 6.0, 61); b = m.bone("spin", (0, 14, 0))
    for y, w, h, mat in ((14, 13, 12, "char"), (23, 8, 8, "char"), (29, 4, 5, "ember"), (5, 8, 8, "char"), (0, 4, 4, "ember")): m.box(b, (0, y, 0), (w, h, w), mat)
    m.box(b, (0, 14, 0), (14, 3, 14), "ember", sides=SIDE); flame(m, b, 0, 0, 26, 40)
    turn(m, "spin", 0, 6.0, 0, 360 * 7)
    return m


def ember_blade():
    """누운 불의 가윗날. 길이 14칸, 앞(-Z)으로 뻗는다"""
    m = model("ember_blade", 2.0, 62); root = m.bone("blade")
    for i in range(7):
        z, w = -20 - 32 * i, 16 - i * 1.6; b = m.bone(f"s{i}", (0, 12, z), (0, 0, 0), root)
        m.box(b, (0, 12, z), (w, 5, 32), "char", trim=True); m.box(b, (0, 12, z), (w + 5, 2, 32), "ember"); m.box(b, (0, 24, z), (0.1, 24, 32), "flame", sides=("east", "west"))
        show(m, b, 0.01 * i, 1.0, 2.0, 0.06, 0.25)
    return m


# ── 묘지기 ──
def frost_tomb():
    """바람을 막아 주는 비석. 폭 3칸, 높이 4칸. 땅에서 솟아 6초 서 있다"""
    m = model("frost_tomb", 6.0, 63); b = m.bone("stone")
    m.box(b, (0, 4, 0), (56, 8, 24), "char", trim=True); m.box(b, (0, 32, 0), (44, 50, 13), "plate", trim=True); m.box(b, (0, 60, 0), (32, 8, 12), "plate", trim=True); m.box(b, (0, 67, 0), (18, 6, 10), "plate")
    for s in (-1, 1): m.box(b, (0, 40, s * 7), (4, 26, 1.4), "ember"); m.box(b, (0, 45, s * 7), (18, 4, 1.4), "ember")
    for i, (x, z, h) in enumerate(((-24, 8, 22), (25, -7, 26), (20, 9, 16))): c = m.bone(f"spk{i}", (x, 0, z), (0, 0, -x * 0.7), b); el.spike(m, c, x, z, h, 8, 0)
    m.key("stone", "position", (0, (0, -80, 0)), (0.75, (0, -80, 0)), (1.0, (0, 3, 0)), (1.1, ZERO), (6.0, ZERO))
    return m


def frost_wall():
    """밀려오는 얼음벽 한 조각. 폭 3칸, 10초 동안 서 있다"""
    m = model("frost_wall", 10.0, 42); b = m.bone("wall")
    for x, w, h, d in ((-17, 14, 58, 12), (-3, 15, 74, 15), (12, 15, 64, 13), (20.5, 7, 46, 10)):
        m.box(b, (x, h / 2, 0), (w, h, d), "plate", trim=True); m.box(b, (x, h + 3, 0), (w * 0.6, 8, d * 0.6), "ember")
        m.box(b, (x + 1, h * 0.55, -d / 2 - 0.4), (2, h * 0.5, 1), "ember")
    for i, (x, h) in enumerate(((-14, 20), (0, 26), (15, 18))): c = m.bone(f"spk{i}", (x, 0, -9), (-24, 0, 0), b); el.spike(m, c, x, -9, h, 9, 0)
    m.key("wall", "position", (0, (0, -80, 0)), (0.2, (0, 2, 0)), (0.28, ZERO), (10.0, ZERO))
    return m


# ── 거상 ──
QUAKE_SPEED, QUAKE_REACH = 0.42, 22


def moss_quake():
    """발밑에서 퍼져 나가는 돌 물결. 한 틱에 QUAKE_SPEED 칸"""
    end = QUAKE_REACH / QUAKE_SPEED / 20
    m, n, far = model("moss_quake", end + 0.2, 43), 20, QUAKE_REACH * 16
    wide = 2 * math.pi * far / n
    for i in range(n):
        o = m.bone(f"o{i}", (0, 0, 0), (0, 360 * i / n, 0)); b = m.bone(f"wave{i}", (0, 0, 0), (0, 0, 0), o)
        for k in range(3):
            h = m.rnd.uniform(7, 13); x = wide * (k - 1) / 3
            m.box(b, (x, h / 2, 0), (wide / 3 + 1, h, m.rnd.uniform(9, 13)), "plate"); m.box(b, (x, h, m.rnd.uniform(-1, 1)), (wide / 3 * 0.7, 2.5, 8), "cloth")
        m.box(b, (0, 1.5, 6), (wide, 2, 5), "ember", sides=("up", "south", "north"))
        m.key(b, "position", (0, ZERO), (end, (0, 0, -far)), (end + 0.2, (0, -16, -far - 10))); m.key(b, "scale", (0, (0.02, 0.4, 1)), (0.2, (0.2 / end, 1, 1)), (end, ONE), (end + 0.2, (1, 0.2, 1)))
    return m


def moss_root():
    """땅에서 솟아 감아드는 뿌리. 반지름 1.7칸"""
    m = model("moss_root", 1.3, 44)
    for i in range(5):
        a = math.tau * i / 5; x, z, h = 15 * math.sin(a), -15 * math.cos(a), m.rnd.uniform(18, 26)
        o = m.bone(f"o{i}", (x, 0, z), (0, -math.degrees(a), 0)); b = m.bone(f"r{i}", (x, 0, z), (-26, 0, m.rnd.uniform(-10, 10)), o); c = m.bone(f"t{i}", (x, h, z), (58, 0, 0), b)
        m.box(b, (x, h / 2, z), (7, h, 7), "horn"); m.box(c, (x, h + 8, z), (5, 17, 5), "horn"); m.box(c, (x, h + 19, z), (2.6, 8, 2.6), "ember"); m.box(b, (x, h * 0.7, z - 4), (9, 4, 2), "cloth")
        el.rise(m, b, 0.02 * i, h + 20, 0.6, 0.35)
    b = m.bone("mid"); m.box(b, (0, 19, 0), (10, 38, 10), "horn", trim=True); m.box(b, (0, 42, 0), (6, 10, 6), "ember"); m.box(b, (0, 24, 0), (14, 6, 14), "cloth"); el.rise(m, b, 0, 48, 0.55, 0.35)
    return m


def moss_seed():
    """부풀어 오르다 5초 뒤 터질 씨앗. 밟아서 뭉갠다"""
    m = model("moss_seed", 5.5, 45); b = m.bone("pod")
    m.box(b, (0, 6, 0), (15, 12, 15), "cloth", trim=True); m.box(b, (0, 13, 0), (12, 6, 12), "ember"); m.box(b, (0, 17, 0), (7, 4, 7), "horn")
    for a in (0, 90, 180, 270): c = m.bone(f"leaf{a}", (0, 1, 0), (0, a, 0), b); d = m.bone(f"tip{a}", (0, 1, -8), (24, 0, 0), c); m.box(d, (0, 1, -16), (9, 1.6, 17), "cloth"); m.box(d, (0, 2, -16), (2, 0.8, 15), "ember", sides=("up",))
    keys = [(0, GONE), (0.25, ONE)]
    t = 0.25
    while t < 5: step = max(0.12, 0.5 - t * 0.075); k = 1 + t * 0.09; keys += [(round(t + step / 2, 3), (k * 1.14,) * 3), (round(min(5.2, t + step), 3), (k,) * 3)]; t += step
    m.key("pod", "scale", *keys, (5.5, (1.6, 1.6, 1.6)))
    return m


# ── 은월 ──
def moon_foxfire():
    """쫓아오는 여우불"""
    m = model("moon_foxfire", 7.5, 46); b, s = m.bone("fire", (0, 12, 0)), m.bone("spin", (0, 12, 0))
    m.box(b, (0, 12, 0), (10, 10, 10), "ember"); flame(m, b, 0, 0, 24, 34, 2)
    for a in (0, 120, 240): r = math.radians(a); m.box(s, (17 * math.sin(r), 12, 17 * math.cos(r)), (4, 4, 4), "ember")
    m.key("fire", "scale", (0, GONE), *[(round(0.15 + 0.15 * i, 3), (1, 1.16 if i % 2 else 0.92, 1)) for i in range(48)], (7.5, ONE)); turn(m, "spin", 0, 7.5, 0, 1800)
    return m


def moon_moonlight():
    """안전한 원: 달빛 기둥과 위에 뜬 초승달. 반지름 3.2칸"""
    m, r = model("moon_moonlight", 4.0, 47), 51
    for i in range(12):
        b = m.bone(f"rim{i}", (0, 0, 0), (0, 30 * i, 0)); m.box(b, (0, 0.8, -r), (28, 1.2, 3), "ember", sides=("up", "north", "south"))
        if i % 2 == 0: m.box(b, (0, 45, -r), (1.6, 90, 0.4), "ember", sides=("north", "south"))
        show(m, f"rim{i}", 0, 3.6, 4.0, 0.3, 0.3)
    c = m.bone("moon", (0, 100, 0))
    for i in range(9): a = math.radians(-100 + 25 * i); w = 13 - abs(i - 4) * 2.4; m.box(c, (24 * math.cos(a), 100 + 24 * math.sin(a), 0), (w, w, 5), "brass", trim=False)
    m.box(c, (4, 100, 0), (6, 6, 6), "ember"); turn(m, "moon", 0, 4.0, 0, 360); show(m, "moon", 0, 3.6, 4.0, 0.4, 0.3)
    return m


def moon_tail():
    """앞으로 내려치는 거대한 여우 꼬리. 길이 13칸, 부챗살 한 칸(45도)"""
    m = model("moon_tail", 1.1, 48); root = m.bone("tail", (0, 4, 0))
    for z, w, h, mat in ((-20, 16, 14, "cloth"), (-48, 32, 20, "cloth"), (-80, 50, 26, "cloth"), (-114, 66, 30, "cloth"), (-146, 62, 28, "cloth"), (-174, 44, 22, "horn"), (-196, 22, 14, "ember")):
        m.box(root, (0, h / 2, z), (w, h, 36), mat, trim=mat == "cloth", fray=True)
        if mat == "cloth": m.box(root, (0, h * 0.35, z), (w + 8, h * 0.5, 26), "horn" if z < -140 else "cloth")
    m.key("tail", "rotation", (0, (34, 0, 0)), (0.05, ZERO), (0.12, (5, 0, 0)), (0.2, ZERO), (0.6, ZERO), (1.1, (-3, 0, 0)))
    m.key("tail", "scale", (0, (0.7, 0.7, 1)), (0.05, ONE), (0.6, ONE), (1.0, (0.1, 0.1, 1)), (1.1, GONE))
    for i in range(6): s = -1 if i % 2 else 1; z = -50 - 26 * i; x = s * (14 + 9 * i); b = m.bone(f"dust{i}", (x, 0, z), (0, 0, s * -30)); flame(m, b, x, z, 18, 30); el.rise(m, b, 0.05, 30, 0.2, 0.25)
    return m


def moon_slash():
    """바닥에 새겨지는 십자 할퀸 자국. 한쪽 길이 12칸"""
    m = model("moon_slash", 1.0, 64)
    for k in range(4):
        root = m.bone(f"arm{k}", (0, 0, 0), (0, 90 * k, 0))
        for i in range(6):
            z, w = -16 - 32 * i, 26 - i * 3; b = m.bone(f"s{k}_{i}", (0, 2, z), (0, 0, 0), root)
            m.box(b, (0, 1.4, z), (w, 0.6, 32), "flame", sides=("up",)); m.box(b, (0, 2.2, z), (w * 0.35, 1.2, 32), "ember"); m.box(b, (0, 13 - i, z), (0.1, 26 - 2 * i, 32), "flame", sides=("east", "west"))
            show(m, b, 0.012 * i, 0.45, 1.0, 0.05, 0.35)
    return m


# ── 무르간 ──
def tide_whirl():
    """도는 소용돌이. 반지름 7칸, 3.3초"""
    m, end = model("tide_whirl", 3.3, 49), 3.3
    for ring, (arms, r0, spin) in enumerate(((5, 0, 900), (5, 36, 640))):
        s = m.bone(f"spin{ring}"); turn(m, f"spin{ring}", 0, end, 0, spin)
        for a in range(arms):
            for k in range(4):
                r = r0 + 14 + 20 * k; ang = 360 * a / arms - k * 24 + ring * 30; h = 5 + r * 0.13
                b = m.bone(f"w{ring}_{a}_{k}", (0, 0, 0), (0, ang, 0), s); m.box(b, (0, h / 2, -r), (22 + r * 0.16, h, 8), "ember" if k % 2 else "char"); m.box(b, (0, h + 1, -r), (18 + r * 0.14, 2.4, 5), "cloth")
        show(m, f"spin{ring}", 0, end - 0.25, end, 0.4, 0.2)
    return m


def tide_shell():
    """포탄이 떨어져 솟는 물기둥. 반지름 2칸"""
    m = model("tide_shell", 1.1, 50); b = m.bone("jet"); m.box(b, (0, 26, 0), (14, 52, 14), "ember"); m.box(b, (0, 54, 0), (20, 10, 20), "cloth"); m.box(b, (0, 6, 0), (30, 10, 30), "char"); el.rise(m, b, 0, 56, 0.3, 0.4)
    for i in range(4): a = math.tau * (i + 0.5) / 4; x, z = 20 * math.sin(a), -20 * math.cos(a); o = m.bone(f"o{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"s{i}", (x, 0, z), (-34, 0, 0), o); m.box(c, (x, 14, z), (8, 28, 5), "ember"); m.box(c, (x, 29, z), (6, 5, 6), "cloth"); el.rise(m, c, 0.03, 30, 0.25, 0.35)
    return m


def tide_hook():
    """사람을 따라다니는 닻과 허리에 감긴 사슬"""
    m = model("tide_hook", 4.0, 51); c, a = m.bone("chain", (0, 14, 0)), m.bone("anchor", (0, 62, 0))
    for i in range(10): b = m.bone(f"l{i}", (0, 14, 0), (0, 36 * i, 0), c); m.box(b, (0, 14, -14), (8, 3 if i % 2 else 6, 6 if i % 2 else 3), "brass")
    m.box(a, (0, 62, 0), (4, 34, 4), "brass", trim=True); m.box(a, (0, 74, 0), (20, 4, 4), "horn"); m.box(a, (0, 82, 0), (9, 7, 2.5), "brass"); m.box(a, (0, 45, 0), (22, 5, 5), "brass", trim=True)
    for s in (-1, 1): b = m.bone(f"fluke{s}", (s * 11, 45, 0), (0, 0, s * -34), a); m.box(b, (s * 11, 52, 0), (5, 16, 5), "brass"); m.box(b, (s * 11, 60, 0), (9, 4, 3), "ember")
    turn(m, "chain", 0, 4.0, 0, 720); turn(m, "anchor", 0, 4.0, 0, 540); m.key("anchor", "position", (0, (0, 60, 0)), (0.2, (0, -3, 0)), (0.3, ZERO), (4.0, ZERO)); m.key("chain", "scale", (0, (3, 1, 3)), (0.25, ONE), (4.0, ONE))
    return m


# ── 사르한 ──
def sun_geyser():
    """발밑에서 솟구치는 모래 기둥. 반지름 4.5칸"""
    m = el.fx_ring("jhfx_sun_geyser", 24, 72, 12, 36)
    for i, (x, z, h, w) in enumerate(((0, 0, 104, 24), (14, 10, 74, 15), (-15, 7, 82, 15), (2, -16, 66, 14))):
        b = m.bone(f"jet{i}", (x, 0, z), (m.rnd.uniform(-7, 7), 20 * i, m.rnd.uniform(-7, 7)))
        for k in range(4): m.box(b, (x, h * (k + 0.5) / 4, z), (w * (1 + 0.14 * k), h / 4 + 1, w * (1 + 0.14 * k)), "plate" if k % 2 else "char")
        m.box(b, (x, h + 3, z), (w * 0.8, 6, w * 0.8), "ember"); el.rise(m, b, 0.02 * i, h, 0.35, 0.4)
    return m


def sun_venom():
    """남아서 끓는 독 웅덩이. 반지름 3칸, 8.5초"""
    m = model("sun_venom", 8.5, 53); p = m.bone("pool")
    for i, (x, z, w, d, y) in enumerate(((0, 0, 88, 50, 0.9), (0, 0, 50, 88, 1.1), (0, 0, 72, 72, 0.7))): m.box(p, (x, y, z), (w, 0.6, d), "char", sides=("up",))
    for x, z, w, d in ((-12, 8, 30, 18), (16, -14, 24, 26), (-20, -20, 16, 16), (20, 20, 18, 14)): m.box(p, (x, 1.6, z), (w, 0.8, d), "ember", sides=("up", *SIDE))
    m.key("pool", "scale", (0, (0.1, 1, 0.1)), (0.2, (1.05, 1, 1.05)), (0.3, ONE), (8.0, ONE), (8.5, (0.05, 1, 0.05)))
    for i in range(6):
        a = math.tau * i / 6 + 0.4; r = 14 + 6 * (i % 3); x, z = r * math.sin(a), r * math.cos(a); b = m.bone(f"bub{i}", (x, 0, z)); m.box(b, (x, 4, z), (7, 7, 7), "ember")
        keys, t = [(0, GONE)], 0.3 + 0.2 * i
        while t < 7.4: keys += [(round(t, 3), GONE), (round(t + 0.5, 3), ONE), (round(t + 0.6, 3), (1.4, 0.2, 1.4)), (round(t + 0.65, 3), GONE)]; t += 1.25
        m.key(b, "scale", *keys, (8.5, GONE))
    return m


DIAL, DIAL_TURN, BEAM = 5.0, 200, 24


def sun_beam():
    """해시계의 빛줄기. 길이 24칸, DIAL 초 동안 왼쪽으로 DIAL_TURN 도 돈다"""
    m = model("sun_beam", DIAL + 0.4, 54); root = m.bone("beam")
    for i in range(8):
        z, w = -24 - 48 * i, 15 + i * 1.2; b = m.bone(f"seg{i}", (0, 16, z), (0, 0, 0), root)
        m.box(b, (0, 16, z), (w * 0.55, w * 0.55, 48), "ember"); m.box(b, (0, 16, z), (w * 1.5, 0.4, 48), "flame", sides=("up", "down")); m.box(b, (0, 0.8, z), (32, 0.6, 48), "char", sides=("up",)); m.box(b, (0, 1.3, z), (14, 0.6, 48), "ember", sides=("up",))
        t = 0.02 * i; m.key(b, "scale", (0, GONE), (t + 0.08, ONE), *[(round(0.3 + 0.2 * k, 3), (1.18 if (k + i) % 2 else 0.9, 1, 1)) for k in range(int((DIAL - 0.3) / 0.2))], (DIAL, ONE), (DIAL + 0.3, (0.02, 0.02, 1)), (DIAL + 0.4, GONE))
    turn(m, "beam", 0, DIAL, 0, DIAL_TURN)
    return m


def sun_shade():
    """떠도는 그늘: 검은 해가 머리 위에 떠 있고 바닥에 둥근 그늘이 진다. 반지름 4칸, 10초"""
    m = model("sun_shade", 10.0, 65); g = m.bone("ground"); d = m.bone("disc", (0, 130, 0))
    for a, w in ((0, 118), (45, 118), (90, 118), (135, 118)): b = m.bone(f"g{a}", (0, 0, 0), (0, a, 0), g); m.box(b, (0, 0.6 + a / 100, 0), (w, 0.4, 50), "char", sides=("up",))
    for a in (0, 45): b = m.bone(f"d{a}", (0, 130, 0), (0, a, 0), d); m.box(b, (0, 130, 0), (46, 10, 46), "char"); m.box(b, (0, 130, 0), (58, 3, 58), "ember")
    for i in range(8): b = m.bone(f"ray{i}", (0, 130, 0), (0, 45 * i, 0), d); m.box(b, (0, 130, -42), (7, 2, 26), "ember"); m.box(b, (0, 130, -56), (3, 1.4, 14), "ember")
    for b in ("ground", "disc"): m.key(b, "scale", (0, GONE), (0.6, ONE), (9.6, ONE), (10.0, GONE))
    turn(m, "disc", 0, 10.0, 0, 540)
    return m


# ── 이그람 ──
def dragon_lance():
    """날아가는 불벼락 창. 길이 7칸, 앞(-Z)이 창끝"""
    m = model("dragon_lance", 2.0, 66); b = m.bone("lance", (0, 18, 0))
    m.box(b, (0, 18, 10), (5, 5, 84), "char"); m.box(b, (0, 18, 10), (7, 2, 80), "ember")
    for i, (z, w, l) in enumerate(((-34, 18, 14), (-46, 12, 12), (-56, 6, 10))): m.box(b, (0, 18, z), (w, 4, l), "ember"); m.box(b, (0, 18, z), (4, w, l), "ember")
    m.box(b, (0, 18, 20), (34, 0.1, 110), "flame", sides=("up", "down")); m.box(b, (0, 18, 20), (0.1, 34, 110), "flame", sides=("east", "west"))
    m.key("lance", "rotation", *[(round(0.1 * i, 2), (0, 0, 60 * i)) for i in range(21)])
    return m


TRAIL_LEAD, TRAIL = 0.6, 3.5


def dragon_trail():
    """용이 지나간 길 4칸. TRAIL_LEAD 뒤 불이 붙어 TRAIL 초 동안 탄다. 폭 5칸"""
    end = TRAIL_LEAD + TRAIL + 0.3
    m = model("dragon_trail", end, 55); g = m.bone("ground"); m.box(g, (0, 0.7, 0), (80, 0.6, 64), "char", sides=("up",))
    for i in range(5): m.box(g, (-32 + 16 * i, 1.2, m.rnd.uniform(-10, 10)), (4, 0.7, 40), "ember", sides=("up",))
    m.key("ground", "scale", (0, (0.2, 1, 1)), (0.3, ONE), (end - 0.3, ONE), (end, (0.05, 1, 1)))
    for i in range(8):
        x, z, h = -30 + 20 * (i % 4) + m.rnd.uniform(-4, 4), (-16 if i < 4 else 16) + m.rnd.uniform(-6, 6), m.rnd.uniform(30, 46)
        b = m.bone(f"f{i}", (x, 0, z), (0, m.rnd.uniform(0, 80), 0)); flame(m, b, x, z, 26, h); m.box(b, (x, 3, z), (7, 6, 7), "ember")
        t = TRAIL_LEAD; m.key(b, "scale", (0, GONE), (t - 0.02, GONE), (t + 0.06, (1.2, 1.7, 1.2)), *[(round(t + 0.25 + 0.15 * k, 3), (1, 1.15 if (k + i) % 2 else 0.85, 1)) for k in range(20)], (end - 0.1, (0.6, 0.3, 0.6)), (end, GONE))
    return m


COMET_FALL = 1.5


def dragon_comet():
    """하늘에서 떨어지는 혈월. COMET_FALL 에 땅에 닿는다"""
    m, t = model("dragon_comet", 3.4, 56), COMET_FALL; m.dens = 0.5; b = m.bone("fall", (0, 40, 0)); s = m.bone("moon", (0, 40, 0), (14, 0, 20), b); R = 56
    for i in range(7):
        y = -48 + 16 * i; r = math.sqrt(R * R - y * y); mat = "cloth" if i % 2 else "char"
        m.box(s, (0, 40 + y, 0), (r * 1.98, 16, r * 1.1), mat, trim=False); m.box(s, (0, 40 + y, 0), (r * 1.1, 16, r * 1.98), mat); m.box(s, (0, 40 + y, 0), (r * 1.6, 16.2, r * 1.6), mat)
        m.box(s, (0, 40 + y + 8, 0), (r * 1.66, 2, r * 1.66), "ember", sides=SIDE)
    for i in range(4): c = m.bone(f"tail{i}", (0, 80, 0), (0, 45 * i, 0), b); m.box(c, (0, 130, 0), (100 - i * 10, 150, 0.1), "flame", sides=("north", "south"))
    m.key("fall", "position", (0, (0, 560, 0)), (t, ZERO), (t + 0.1, (0, -14, 0)), (2.6, (0, -14, 0)), (3.2, (0, -110, 0)), (3.4, (0, -110, 0))); m.key("fall", "scale", (0, (0.5, 0.5, 0.5)), (0.4, ONE), (2.9, ONE), (3.3, GONE), (3.4, GONE)); turn(m, "moon", 0, t, 0, 160)
    for i in range(4): m.key(f"tail{i}", "scale", (0, ONE), (t, ONE), (t + 0.15, GONE), (3.4, GONE))
    for row, (r, n, h) in enumerate(((78, 10, 50), (120, 14, 34))):
        for i in range(n): a = math.tau * (i + row * 0.5) / n; x, z = r * math.sin(a), -r * math.cos(a); o = m.bone(f"o{row}_{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"k{row}_{i}", (x, 0, z), (-30, 0, 0), o); el.spike(m, c, x, z, h, 12, 1.2); el.rise(m, c, t + 0.05 * row, h, 0.9, 0.4)
    return m


MAKERS = (({}, (ember_cleave, ember_shard, ember_blade)), (ICY, (frost_wall, frost_tomb)), (THEMES["moss"], (moss_quake, moss_root, moss_seed)), (THEMES["moon"], (moon_foxfire, moon_moonlight, moon_slash)), (FOX, (moon_tail,)),
          (THEMES["tide"], (tide_whirl, tide_shell, tide_hook)), (THEMES["sun"], (sun_geyser, sun_beam, sun_shade)), (POISON, (sun_venom,)), (THEMES["dragon"], (dragon_trail, dragon_comet, dragon_lance)))


def main():
    made = []
    for ramps, makers in MAKERS:
        with colors(**ramps): made += [f() for f in makers]
    for m in made:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" not in sys.argv: return
    by = {m.name[5:]: m for m in made}
    looks = (("ember_cleave", 0.25, 2.2), ("frost_wall", 1, 5), ("moss_quake", 0.6, 2), ("moss_root", 0.3, 5), ("moss_seed", 3, 6), ("moon_foxfire", 1, 6), ("moon_moonlight", 1, 3.2), ("moon_tail", 0.3, 1.7),
             ("tide_whirl", 1.5, 2), ("tide_shell", 0.2, 4.5), ("tide_hook", 1, 4), ("sun_geyser", 0.3, 2.8), ("sun_venom", 1, 4), ("sun_beam", 1, 0.9), ("dragon_trail", 1.5, 4), ("dragon_comet", 0.9, 1.2),
             ("ember_shard", 0.4, 6), ("ember_blade", 0.5, 1.5), ("frost_tomb", 2, 4), ("moon_slash", 0.3, 1.1), ("sun_shade", 2, 2.2), ("dragon_lance", 0.1, 2.6))
    for k in range(3): el.strip(ROOT / f"build/boss_fx{k + 1}.png", [el.shot(by[n], "play", t, 215, 28, (300, 340), s, 30) for n, t, s in looks[k * 8:k * 8 + 8]])


if __name__ == "__main__":
    main()
