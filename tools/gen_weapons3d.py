"""정현공책RPG 3D 무기: 7종 × 5등급과 이름난 무기 셋, 골드로 사는 겉모습 두 벌. 등급마다 모양과 색이 다르다. 결과는 packs/rpg 의 weapon/<종류>[_<등급>]

사용법 (MNSEVER 폴더에서):  python tools/gen_weapons3d.py [종류 ...]
미리보기: build/weapons3d.png (줄 = 무기, 칸 = 등급마다 정면·비스듬히), build/weapons3d_hold.png (손에 든 모습)

그림체: 바닐라 아이템처럼 대각선으로 놓인 큰 도트를 칸마다 다른 두께로 세운다. 색은 선명한 두세 가지, 무늬 잡음 없음.
좌표 (u, v): u 는 자루 끝(0)에서 무기 끝(약 60)까지, v 는 옆으로 벗어난 거리(음수 = 왼쪽 위). 단위는 칸.
"""
import json, math, sys
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from PIL import Image, ImageDraw
from scipy.ndimage import distance_transform_edt
import gen_greatsword as gs

N, PX, TEX, FRAMES = 44, 0.8, 64, 8                      # 그림 한 변(칸), 한 칸의 크기(모델 단위), 텍스처 한 변, 빛 움직임 장수
R2 = math.sqrt(2)
TIERS = ["novice", "ash", "frost", "lord", "blood"]               # gear.yml 의 weapon-tiers. 첫 등급은 이름에 등급을 붙이지 않는다
RELICS = {"greatsword": "echo", "dagger": "gloom", "spear": "dew"}    # 이름난 무기(Relics.java). 등급이 올라도 모습이 그대로다
LOOKS = ["petal", "star"]                                 # 골드로 사는 겉모습(Looks.java, config.yml 의 weapon-looks)

# 색상표: 어두움 → 밝음
STEEL = [(74, 92, 122), (118, 142, 168), (166, 190, 206), (214, 230, 234), (252, 255, 250)]
WOOD = [(82, 46, 36), (124, 74, 46), (170, 108, 60), (212, 150, 84), (240, 192, 124)]
LEAF = [(28, 84, 56), (44, 128, 64), (92, 176, 72), (168, 220, 98)]
RED = [(116, 26, 48), (180, 44, 58), (232, 88, 76), (255, 150, 116)]
COAL = [(36, 34, 48), (56, 54, 72), (84, 82, 104), (128, 126, 150), (190, 188, 204)]
HOT = [(126, 18, 44), (204, 36, 46), (252, 88, 48), (255, 170, 80), (255, 238, 170)]
BONE = [(110, 86, 88), (166, 140, 124), (216, 196, 166), (248, 238, 214)]
EYE = [(76, 18, 112), (150, 40, 190), (232, 104, 244), (255, 214, 255)]
SOOT = [(38, 26, 38), (62, 42, 56), (92, 62, 74)]
ICE = [(26, 58, 150), (30, 104, 206), (48, 160, 238), (104, 212, 250), (184, 244, 255), (255, 255, 255)]
SILVER = [(88, 108, 164), (142, 166, 212), (202, 220, 244), (250, 253, 255)]
NAVY = [(24, 28, 76), (36, 52, 122), (58, 88, 172)]
FIRE = [(112, 12, 46), (176, 18, 46), (230, 42, 40), (254, 98, 34), (255, 174, 50), (255, 238, 132)]
GOLD = [(126, 58, 30), (194, 108, 28), (244, 170, 42), (255, 220, 92), (255, 250, 196)]
NIGHT = [(26, 16, 36), (48, 28, 54), (80, 48, 80)]
SUN = [(206, 112, 30), (252, 186, 56), (255, 236, 132), (255, 253, 224)]
BLOOD = [(62, 6, 30), (124, 10, 42), (194, 16, 52), (242, 42, 72), (255, 118, 126), (255, 220, 218)]
ROSE = [(70, 8, 58), (138, 14, 84), (208, 26, 108), (250, 78, 150), (255, 168, 210), (255, 232, 244)]
VOID = [(18, 13, 22), (34, 25, 38), (56, 42, 58), (92, 70, 90)]
AMETHYST = [(46, 22, 88), (88, 38, 152), (146, 70, 222), (206, 146, 255), (246, 228, 255)]
CRAG = [(52, 58, 66), (84, 94, 100), (124, 136, 138), (170, 180, 176), (214, 220, 208)]
MOON = [(120, 128, 176), (186, 196, 232), (236, 240, 255), (255, 255, 255)]
DEW = [(24, 104, 92), (56, 168, 132), (128, 224, 176), (206, 252, 220), (255, 255, 255)]
PETAL = [(168, 58, 108), (230, 112, 156), (252, 164, 196), (255, 208, 224), (255, 246, 250)]
BARK = [(58, 34, 44), (98, 60, 66), (146, 98, 94), (196, 150, 134)]
DUSK = [(16, 16, 50), (32, 32, 92), (60, 58, 150), (112, 106, 214), (188, 186, 255)]
TEAL = [(16, 92, 116), (30, 178, 180), (120, 244, 220), (240, 255, 250)]


class Art:
    def __init__(self):
        self.rgb = np.zeros((N, N, 3), np.uint8)
        self.h = np.zeros((N, N))                        # 반두께(칸). 0 = 빈칸
        self.z = np.zeros((N, N))                        # 가운데가 앞뒤로 밀린 거리(칸)
        self.lit = np.zeros((N, N), bool)
        self.over = None                                 # 앞뒤로 휘감는 기운을 담는 둘째 층
        iy, ix = np.mgrid[0:N, 0:N] + 0.5
        self.u, self.v = (ix + iy) / R2, (ix - iy) / R2

    def paint(self, m, ramp, t, h, lit=False):
        """m 칸들에 색(t: 0~1)과 두께를 칠한다. t, h 는 숫자나 같은 크기의 배열"""
        ramp = np.array(ramp, np.uint8)
        k = np.clip(np.rint(np.broadcast_to(t, m.shape) * (len(ramp) - 1)), 0, len(ramp) - 1).astype(int)
        self.rgb[m] = ramp[k[m]]
        self.h[m] = np.round(np.broadcast_to(h, m.shape)[m] * 4) / 4      # 두께를 0.25칸 단위로 맞춰 큐브를 줄인다
        self.lit[m] = lit


# ── 붓 ──

def sym(*right):
    """v > 0 쪽 윤곽 [(u, v) ...] 을 거울로 이어 닫는다"""
    return list(right) + [(u, -v) for u, v in reversed(right)]


def mask(pts):
    k = 8
    im = Image.new("L", (N * k, N * k))
    ImageDraw.Draw(im).polygon([((u + v) / R2 * k, (u - v) / R2 * k) for u, v in pts], fill=255)
    return np.asarray(im, float).reshape(N, k, N, k).mean((1, 3)) > 127


def plate(a, pts, ramp, h=0.9, grad=(0.25, 0.6), rim=0.4, thin=True, axis="u", lit=False):
    """날·판. 뿌리에서 끝으로 색이 밝아지고, 테두리 한 칸은 더 밝다 (왼쪽 위가 가장 밝다)"""
    m = mask(pts)
    if not m.any(): return
    d = distance_transform_edt(np.pad(m, 1))[1:-1, 1:-1]
    gy, gx = np.gradient(d)
    s = a.u if axis == "u" else np.abs(a.v)
    f = (s - s[m].min()) / max(1, np.ptp(s[m]))
    light = np.sign(gx - gy)                             # 왼쪽 위를 향한 가장자리 +1
    t = grad[0] + (grad[1] - grad[0]) * f + np.where(d <= 1.01, rim * (0.8 + 0.35 * light), np.where(d <= 2.3, 0.1 * light, -0.06))
    a.paint(m, ramp, t, np.where(d <= 1.01, 0.45 * h, np.where(d <= 2.3, 0.75 * h, h)) if thin else np.where(d <= 1.01, 0.75 * h, h), lit)


def sweep(f, w, n=40):
    """굽은 날의 윤곽. f(t) → 가운데 (u, v), w(t) → 반폭"""
    ts = np.linspace(0, 1, n)
    return [(f(t)[0], f(t)[1] - max(0.2, w(t))) for t in ts] + [(f(t)[0], f(t)[1] + max(0.2, w(t))) for t in ts[::-1]]


def shard(a, u, v, ang, length, width, ramp, h=0.8, grad=(0.2, 0.95), lit=False):
    """끝이 뾰족한 결정·잎. ang: 무기 끝 방향이 0, v+ 쪽이 +. 가운데 모서리를 경계로 명암이 갈린다"""
    c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    p, q = (a.u - u) * c + (a.v - v) * s, (a.v - v) * c - (a.u - u) * s
    f = p / length
    w = width * np.where(f < 0.3, 0.45 + 0.55 * f / 0.3, (1 - f) / 0.7) + 0.35
    m = (f >= 0) & (f <= 1) & (np.abs(q) <= w)
    side = np.where(q * (1 if c >= 0 else -1) < 0, 0.12, -0.1)
    a.paint(m, ramp, grad[0] + (grad[1] - grad[0]) * f + side, h * np.where(np.abs(q) < w * 0.5, 1, 0.7), lit)


def horn(a, f, r0, r1, ramp, h=1.6, grad=(0.35, 0.75), lit=False):
    """굽은 뿔·덩굴. f(t) → (u, v)"""
    best, tt, dd = np.full((N, N), 9.0), np.zeros((N, N)), np.zeros((N, N))
    for t in np.linspace(0, 1, 90):
        u, v = f(t)
        r = r0 + (r1 - r0) * t
        q = np.hypot(a.u - u, a.v - v) / r
        k = q < best
        best[k], tt[k], dd[k] = q[k], t, ((u - a.u + 0) * 0 + (v - a.v) / r)[k]
    m = best <= 1
    a.paint(m, ramp, grad[0] + (grad[1] - grad[0]) * tt + 0.26 * dd, h * (1 - 0.55 * tt) * np.where(best < 0.6, 1, 0.75), lit)


def rod(a, u0, u1, r, ramp, wrap=None, step=4, h=None):
    """자루. wrap: 띠처럼 감은 천의 색상표"""
    m = (a.u >= u0) & (a.u <= u1) & (np.abs(a.v) <= r)
    t, h = 0.5 - 0.42 * a.v / r, (h or r) * np.where(np.abs(a.v) < r * 0.6, 1, 0.75)
    a.paint(m, ramp, t, h)
    if wrap: a.paint(m & ((a.u + a.v * 0.7) % step < step * 0.42), wrap, t, h + 0.25)


def band(a, u, r, ramp, h, w=1.5):
    m = (np.abs(a.u - u) <= w / 2 + 0.2) & (np.abs(a.v) <= r)
    a.paint(m, ramp, 0.62 - 0.35 * a.v / r, h)


def ball(a, u, v, r, ramp, h, lit=False):
    du, dv = a.u - u, a.v - v
    q = np.hypot(du, dv) / r
    t = 0.52 - 0.42 * dv / r - 0.1 * q + 0.35 * (np.hypot(du, dv + r * 0.45) < r * 0.34)
    a.paint(q <= 1, ramp, t, h * np.where(q < 0.55, 1, np.where(q < 0.85, 0.8, 0.55)), lit)


def gem(a, u, v, r, ramp, rim, h):
    """마름모 보석. 화면에서는 네모로 보인다"""
    d = np.maximum(np.abs(a.u - u + a.v - v), np.abs(a.u - u - a.v + v)) / R2
    a.paint(d <= r + 1, rim, 0.6 - 0.12 * (a.v - v), h * 0.85)
    a.paint(d <= r, ramp, 0.45 - 0.42 * (a.v - v) / r, h, True)
    a.paint(np.hypot(a.u - u, a.v - v + r * 0.75) < max(0.75, r * 0.4), [(255, 255, 255)], 1, h, True)


def bits(a, ramp, *pts, lit=False):
    """둘레에 떠 있는 조각 (u, v, 한 변의 칸 수, 밝기)"""
    for u, v, n, t in pts:
        x, y = int((u + v) / R2), int((u - v) / R2)
        m = np.zeros((N, N), bool)
        m[max(0, y):y + n, max(0, x):x + n] = True
        a.paint(m & (a.h == 0), ramp, t, 0.5 * n, lit)


def coil(a, f, ramp, turns, phase=0, t=(0.35, 0.68), n=700, h=0.4):
    """축을 감고 도는 기운. f(q) → (가운데 u, 가운데 v, 감는 방향 단위벡터 (du, dv), 반지름)"""
    if a.over is None: a.over = Art()
    o = a.over
    for q in np.linspace(0, 1, n):
        u, v, (du, dv), rad = f(q)
        w = 2 * math.pi * turns * q + phase
        u, v = u + du * rad * math.sin(w), v + dv * rad * math.sin(w)
        x, y = int((u + v) / R2), int((u - v) / R2)
        if not (0 <= x < N and 0 <= y < N): continue
        m = np.zeros((N, N), bool); m[y, x] = True
        o.paint(m, ramp, t[0] + (t[1] - t[0]) * (0.5 + 0.5 * math.cos(w)), h, True)
        o.z[y, x] = round(rad * math.cos(w) * 2) / 2


def both(f):
    for s in (-1, 1): f(s)


def line(a, pts, ramp, t=0.7, w=0.75, h=None, lit=True):
    """이미 칠한 판 위의 빛나는 선"""
    m = np.zeros((N, N), bool)
    for (u0, v0), (u1, v1) in zip(pts, pts[1:]):
        du, dv = u1 - u0, v1 - v0
        f = np.clip(((a.u - u0) * du + (a.v - v0) * dv) / (du * du + dv * dv), 0, 1)
        m |= np.hypot(a.u - u0 - f * du, a.v - v0 - f * dv) <= w
    m &= a.h > 0
    a.paint(m, ramp, t, np.maximum(a.h, 0.5) + 0.25 if h is None else h, lit)


def grip(a, tier, u0, u1, r=1.5):
    if tier == "novice": rod(a, u0, u1, r, WOOD, RED); band(a, u0, r + 0.8, STEEL, r + 0.6, 2.4)
    elif tier == "ash": rod(a, u0, u1, r, SOOT, BONE, 5); band(a, u0, r + 1, BONE, r + 0.7, 2.6)
    elif tier == "blood": rod(a, u0, u1, r, VOID, BLOOD, 5); gem(a, u0, 0, 1.2, BLOOD, VOID, r + 0.8)
    elif tier == "frost": rod(a, u0, u1, r, NAVY, SILVER, 6); shard(a, u0 + 2, 0, 180, 5, 2.2, ICE, r + 0.6)
    else: rod(a, u0, u1, r, NIGHT, GOLD, 5); gem(a, u0, 0, 1.4, TEAL, GOLD, r + 0.9)


# ── 골드로 사는 겉모습: 꽃비(petal), 별무리(star) ──

def blossom(a, u, v, r, h, turn=0):
    """다섯 잎 꽃"""
    d, g = np.hypot(a.u - u, a.v - v), np.degrees(np.arctan2(a.v - v, a.u - u)) - turn
    k = (g + 36) % 72 - 36                               # 잎 가운데에서 벗어난 각도
    edge = r * (0.62 + 0.4 * np.cos(np.radians(k * 2.3))) - 0.5 * (np.abs(k) < 6)
    a.paint(d <= edge + 0.25, PETAL, 0.3 + 0.62 * d / r - 0.25 * (np.abs(k) > 27), h)
    a.paint(d <= max(0.8, r * 0.27), SUN, 0.75, h + 0.4)


def sparkle(a, u, v, r, h):
    """네 갈래 별. 화면에서 가로세로로 뻗는다"""
    x, y = np.abs(a.u - u + a.v - v) / R2, np.abs(a.u - u - a.v + v) / R2
    m = np.sqrt(x) + np.sqrt(y) <= math.sqrt(r + 0.3)
    a.paint(m, SUN, 1 - 0.75 * np.hypot(x, y) / r, h, True)


def stars(a, pts, link=True):
    """날 위의 별자리"""
    if link: line(a, pts, DUSK, 0.95, 0.45)
    for u, v in pts: a.paint(np.hypot(a.u - u, a.v - v) < 0.95, SUN, 0.95, 2.1, True)


def petal(a, kind):
    if kind in ("sword", "greatsword", "dagger"):
        rod(a, 4, 15, 1.7 if kind == "greatsword" else 1.5, BARK, PETAL, 5)
        ball(a, 3.6, 0, 2.1, BARK, 2.2)
    if kind == "sword":                                  # 꽃잎이 물든 가는 날
        curve = lambda t: (17 + 43 * t, 3.4 * math.sin(t * 2.2) - 2.8 * t)
        plate(a, sweep(curve, lambda t: 2.7 + 0.5 * math.sin(t * 3) - 2.9 * t ** 6), PETAL, 1.2, (0.95, 0.3), 0.25)
        line(a, [curve(t) for t in np.linspace(0.05, 0.72, 10)], BARK, 0.45, 0.55, None, False)
        for t, g in ((0.3, 40), (0.52, -40)): line(a, [curve(t), (curve(t)[0] + 3.4, curve(t)[1] + (1.7 if g > 0 else -1.7))], BARK, 0.45, 0.5, None, False)
        both(lambda s: shard(a, 16, 1.5 * s, 66 * s, 8, 2, LEAF, 1.6))
        blossom(a, 16.4, 0, 4.4, 2.7)
        bits(a, PETAL, (56, 6, 2, 0.5), (47, -8, 1, 0.7), (39, 8, 2, 0.8), (30, -7, 1, 0.5))
    elif kind == "greatsword":                           # 끝이 갈라진 커다란 꽃잎 한 장
        plate(a, [(20, -3.6), (28, -5.6), (42, -8), (53, -7.4), (60, -3.4), (55.5, 0), (60, 3.4), (53, 7.4), (42, 8), (28, 5.6), (20, 3.6)], PETAL, 1.5, (0.95, 0.35), 0.25)
        line(a, [(21, 0), (50, 0)], PETAL, 0.12, 0.7, None, False)
        both(lambda s: (line(a, [(27, 0), (39, 4.4 * s)], PETAL, 0.2, 0.55, None, False), line(a, [(36, 0), (49, 4.6 * s)], PETAL, 0.2, 0.55, None, False)))
        both(lambda s: (shard(a, 18, 2 * s, 58 * s, 11, 2.8, LEAF, 2), blossom(a, 19.4, 6.4 * s, 3, 2.6, 30 * s)))
        blossom(a, 18.6, 0, 5, 3.2)
        bits(a, PETAL, (57, 10, 2, 0.6), (50, -12, 2, 0.8), (38, 12, 1, 0.5), (32, -10, 2, 0.6))
    elif kind == "dagger":                               # 떨어지는 꽃잎 모양 외날
        curve = lambda t: (17 + 28 * t, 5.4 * math.sin(t * 2.5) - 5 * t ** 2)
        plate(a, sweep(curve, lambda t: 2 + 3 * math.sin(t * 2.3) - 4 * t ** 4), PETAL, 1.3, (0.95, 0.3), 0.25)
        line(a, [curve(t) for t in np.linspace(0.05, 0.7, 10)], PETAL, 0.15, 0.55, None, False)
        shard(a, 15.5, -1, -72, 7, 1.9, LEAF, 1.6)
        blossom(a, 15.8, 0, 3.8, 2.5)
        bits(a, PETAL, (43, 7, 1, 0.6), (35, -6, 2, 0.8), (27, 9, 1, 0.5))
    elif kind == "spear":                                # 막 벌어지는 꽃봉오리
        horn(a, lambda t: (2 + 42 * t, 0.8 * math.sin(t * 9)), 1.5, 1.2, BARK, 1.4, (0.3, 0.75))
        rod(a, 20, 28, 1.7, BARK, PETAL, 3.4)
        both(lambda s: plate(a, [(44, 0), (47, 5 * s), (52, 5.6 * s), (57, 3 * s), (52, 1.4 * s)], PETAL, 1, (0.2, 0.6), 0.3))
        plate(a, sym((44, 1.6), (50, 3.2), (55, 2.4), (62, 0)), PETAL, 1.5, (0.95, 0.5), 0.2)
        both(lambda s: shard(a, 43, 0.6 * s, 48 * s, 8, 1.8, LEAF, 1.7))
        ball(a, 43.4, 0, 2.2, LEAF, 2.3)
        shard(a, 34, 1, 40, 6, 1.6, LEAF, 1.1); blossom(a, 14, 0, 2.6, 2)
        bits(a, PETAL, (58, 8, 2, 0.6), (50, -10, 1, 0.8), (38, -7, 2, 0.5))
    elif kind == "axe":                                  # 세 장이 부채처럼 펼친 꽃잎 날
        rod(a, 3, 47, 1.5, BARK); rod(a, 5, 15, 1.7, BARK, PETAL, 5); ball(a, 3.4, 0, 2, BARK, 2.1)
        for g, n in ((-52, 13), (-128, 13), (-90, 14.5)):
            c, k = math.cos(math.radians(g)), math.sin(math.radians(g))
            leaf = lambda p, q: (41 + p * c - q * k, p * k + q * c)
            plate(a, [leaf(0, -1), leaf(n * 0.55, -4.6), leaf(n * 0.95, -3), leaf(n * 0.86, 0), leaf(n * 0.95, 3), leaf(n * 0.55, 4.6), leaf(0, 1)], PETAL, 1.4 + 0.3 * (g == -90), (1, 0.35), 0.2, axis="v")
            line(a, [leaf(3, 0), leaf(n * 0.7, 0)], PETAL, 0.15, 0.5, None, False)
        shard(a, 42.5, 1, 62, 8, 2.2, LEAF, 1.6); shard(a, 39.5, 1, 118, 7, 2, LEAF, 1.6)
        blossom(a, 41, 0, 3.8, 2.9)
        bits(a, PETAL, (55, -5, 1, 0.8), (29, -13, 2, 0.6), (50, 8, 2, 0.5))
    elif kind == "staff":                                # 꽃송이를 매단 굽은 가지
        horn(a, lambda t: (2 + 38 * t, 0.8 * math.sin(t * 9)), 1.6, 1.4, BARK, 1.5, (0.3, 0.7))
        rod(a, 20, 28, 1.7, BARK, PETAL, 3.4)
        horn(a, lambda t: (40 + 17 * math.sin(t * 2.1), 8 * math.sin(t * 3.3) - 7 * t ** 2), 1.9, 0.9, BARK, 1.7, (0.35, 0.8))
        horn(a, lambda t: (39 + 7 * t, -8 * t ** 0.8), 1.4, 0.8, BARK, 1.4, (0.35, 0.8))
        shard(a, 37, 1, 55, 7, 1.8, LEAF, 1.2); shard(a, 52, 6, 30, 6, 1.7, LEAF, 1.2)
        blossom(a, 47, 0, 5.6, 3); blossom(a, 55, 5, 3.4, 2.4, 25); blossom(a, 46.4, -8.6, 3.2, 2.3, 50); blossom(a, 54, -6, 2.6, 2, 10)
        bits(a, PETAL, (40, 8, 2, 0.6), (36, -8, 1, 0.8), (59, -2, 1, 0.6))


def star(a, kind):
    if kind in ("sword", "greatsword", "dagger"):
        rod(a, 4, 15, 1.7 if kind == "greatsword" else 1.5, DUSK, MOON, 5)
        ball(a, 3.6, 0, 2, SUN, 2.2)
    if kind == "sword":                                  # 별자리를 새긴 곧은 밤빛 날
        plate(a, sym((17, 2.4), (30, 3), (50, 3.2), (55, 2.4), (61, 0)), DUSK, 1.2, (0.12, 0.62), 0.4)
        stars(a, [(22, 0.8), (29, -1), (35, 1), (43, -0.6), (50, 0.8)])
        both(lambda s: horn(a, lambda t: (16 + 3 * t ** 2, s * (1 + 6.6 * t)), 1.7, 0.9, SUN, 1.9, (0.35, 0.85)))
        sparkle(a, 16.6, 0, 5, 2.7)
        bits(a, SUN, (57, 5, 1, 1), (46, -8, 1, 0.8), (37, 8, 1, 0.9), (29, -8, 1, 0.7), lit=True)
    elif kind == "greatsword":                           # 큰 별이 뜬 넓은 밤하늘
        plate(a, [(20, -4.6), (34, -6), (51, -7), (61, 0), (51, 7), (34, 6), (20, 4.6)], DUSK, 1.5, (0.08, 0.6), 0.42)
        stars(a, [(23, 2), (28, -2.4), (33.5, 1.8)]); stars(a, [(47, -3.6), (52, -1), (50.4, 3.4)])
        sparkle(a, 41, 0, 7, 2.3)
        both(lambda s: horn(a, lambda t: (18 + 4 * t ** 2, s * (1.6 + 8.4 * t)), 2.4, 1.2, SUN, 2.3, (0.3, 0.85)))
        ball(a, 18.4, 0, 2.9, MOON, 3, True)
        bits(a, SUN, (57, 8, 1, 1), (47, -11, 2, 0.8), (36, 10, 1, 0.9), (28, -9, 1, 0.7), lit=True)
    elif kind == "dagger":                               # 꼬리를 끄는 별똥별
        curve = lambda t: (17 + 28 * t, 5 * math.sin(t * 2.3) - 4.4 * t ** 2)
        plate(a, sweep(curve, lambda t: 2.5 + 1.6 * math.sin(t * 2.6) - 3.6 * t ** 4), DUSK, 1.3, (0.15, 0.7), 0.4)
        line(a, [curve(t) for t in np.linspace(0.04, 0.6, 12)], SUN, 0.6, 0.5)
        sparkle(a, *curve(0.62), 3.2, 2)
        sparkle(a, 15.8, 0, 4.4, 2.5)
        bits(a, SUN, (44, 6, 1, 1), (36, -6, 1, 0.8), (27, 9, 1, 0.7), lit=True)
    elif kind == "spear":                                # 창끝에 걸린 샛별
        rod(a, 2, 46, 1.3, DUSK); rod(a, 20, 28, 1.5, DUSK, MOON, 3.4)
        for u in (10, 18.6, 29.4): band(a, u, 2, SUN, 2)
        ball(a, 3.4, 0, 1.9, SUN, 1.9)
        plate(a, sym((43, 1.6), (49, 4.4), (53, 3.4), (62, 0)), DUSK, 1.3, (0.15, 0.7), 0.4)
        line(a, [(50, 0), (58, 0)], SUN, 0.8, 0.5)
        both(lambda s: horn(a, lambda t: (42 + 7 * t ** 1.6, s * (1 + 7.4 * math.sin(t * 1.5))), 1.7, 0.8, SUN, 1.8, (0.35, 0.85)))
        sparkle(a, 47.6, 0, 4.6, 2.5)
        bits(a, SUN, (59, 5, 1, 1), (53, -9, 1, 0.8), (38, 6, 1, 0.7), lit=True)
    elif kind == "axe":                                  # 별을 품은 초승달 날
        rod(a, 3, 47, 1.5, DUSK); rod(a, 5, 15, 1.7, DUSK, MOON, 5); ball(a, 3.4, 0, 2, SUN, 2.1)
        d, g = np.hypot(a.u - 41, a.v + 4), np.hypot(a.u - 41, a.v - 1.4)
        a.paint((d <= 12.4) & (g >= 9) & (a.v < 0), DUSK, 0.2 + 0.05 * (d - 2), np.where(d > 11.2, 0.6, 1.4))
        a.paint((d <= 12.4) & (g >= 9) & (g < 10.2) & (a.v < 0), SUN, 0.6, 1.7, True)
        a.paint((np.abs(a.u - 41) < 1.3) & (a.v < 0) & (g < 9.6), SUN, 0.4, 1.5)
        sparkle(a, 41, -5.4, 3.6, 2.2)
        stars(a, [(33.4, -10.4), (38, -13.4), (44, -13.4), (48.6, -10.4)])
        plate(a, [(44, 1), (43, 5), (41, 7.4), (39, 5), (38, 1)], DUSK, 2, (0.3, 0.7), 0.3, axis="v")
        band(a, 47, 2.2, SUN, 2.2, 2); band(a, 35, 2.2, SUN, 2.2, 1.6); ball(a, 41, 0, 2.2, MOON, 2.8, True)
        bits(a, SUN, (56, -6, 1, 1), (27, -12, 1, 0.8), (47, 8, 1, 0.7), lit=True)
    elif kind == "staff":                                # 고리를 두른 작은 별
        rod(a, 2, 38, 1.3, DUSK); rod(a, 20, 28, 1.5, DUSK, MOON, 3.4)
        for u in (10, 18.6, 29.4): band(a, u, 2, SUN, 2)
        ball(a, 3.4, 0, 1.9, SUN, 1.9)
        both(lambda s: horn(a, lambda t: (36 + 9 * t, s * (1 + 7.6 * math.sin(t * 1.9))), 1.7, 0.8, SUN, 1.9, (0.35, 0.85)))
        ball(a, 48, 0, 5, DUSK, 4, True)
        for u, v, n in ((50, -2, 1.1), (46, 1.6, 0.9), (49.6, 2.4, 0.7)): a.paint(np.hypot(a.u - u, a.v - v) < n, SUN, 0.95, 4.2, True)
        coil(a, lambda q: (48 + 3.2 * math.cos(2 * math.pi * q), 0, (0, 1), 9), SUN, 1, 0, (0.45, 0.9), 500)
        sparkle(a, 58, 0, 3, 1.4)
        bits(a, SUN, (55, 9, 1, 1), (42, -11, 1, 0.8), (55, -9, 1, 0.7), lit=True)


# ── 검 ──

def sword(a, tier):
    if tier == "novice":
        plate(a, sym((17, 2.9), (44, 2.9), (51, 0)), STEEL, 0.9, (0.3, 0.6))
        line(a, [(18, 0), (42, 0)], STEEL, 0.12, 0.6, 0.6, False)
        grip(a, tier, 4, 15)
        plate(a, sym((18, 1), (17.6, 7), (15.4, 7.6), (14.4, 5), (14.6, 0)), WOOD, 1.9, (0.45, 0.7), 0.25, False)
        ball(a, 16.4, 0, 2, LEAF, 2.4)
    elif tier == "ash":                                  # 넓은 숯날, 가운데 불씨 금
        plate(a, [(17, -3.6), (46, -4.8), (57, 0.6), (48, 4), (17, 3.6)], COAL, 1.1, (0.05, 0.5), 0.4)
        line(a, [(17, 0), (25, 0.4), (30, -0.6), (37, -0.4), (43, 0.6), (50, -0.6)], HOT, 0.75, 0.85)
        both(lambda s: line(a, [(30 + s * 5, 0), (33 + s * 5, 2.4 * s)], HOT, 0.4, 0.6))
        grip(a, tier, 4, 15)
        both(lambda s: horn(a, lambda t: (16 + 7.5 * t ** 1.8, s * (2 + 6.8 * math.sin(t * 1.9))), 1.9, 0.8, BONE, 1.9))
        gem(a, 16.4, 0, 1.9, EYE, BONE, 2.6)
        bits(a, HOT, (53, 6, 1, 0.6), (42, 8, 2, 0.4), (38, -9, 1, 0.5), (49, -8, 1, 0.7), lit=True)
    elif tier == "frost":                                # 끝이 넓어지는 잎 모양 얼음 날
        plate(a, sym((18, 2.6), (26, 2.9), (41, 4.9), (48, 4), (60, 0)), ICE, 1.2, (0.1, 0.72), 0.4)
        line(a, [(19, 0), (52, 0)], ICE, 0.95, 0.6)
        grip(a, tier, 6, 16)
        both(lambda s: horn(a, lambda t: (17 + 3 * t ** 2, s * (1.5 + 7.5 * t)), 2, 1.2, SILVER, 2, (0.45, 0.95)))
        gem(a, 17, 0, 1.9, SUN, SILVER, 2.6)
        bits(a, ICE, (57, 5, 1, 0.8), (52, -7, 2, 0.6), (45, 9, 1, 1), (40, -9, 1, 0.8), lit=True)
    elif tier == "blood":                                # 검은 심에 핏빛 결정 날을 세운 장검
        plate(a, sym((17, 3.2), (30, 3.6), (50, 3), (62, 0)), BLOOD, 1.1, (0.25, 0.55), 0.25)
        plate(a, sym((17, 1.6), (48, 1.6), (55, 0)), VOID, 1.7, (0.2, 0.7), 0.2)
        for u in range(22, 49, 5): line(a, [(u, -0.6), (u + 2.2, 0.6)], ROSE, 0.7, 0.6)
        grip(a, tier, 3, 15)
        both(lambda s: (horn(a, lambda t: (15.5 + 6 * t ** 1.6, s * (1.5 + 7 * t)), 2.3, 1, VOID, 2.1, (0.5, 0.9)), horn(a, lambda t: (17 + 5 * t ** 1.6, s * (2 + 4.6 * t)), 0.9, 0.7, BLOOD, 2.4, (0.35, 0.65), True)))
        gem(a, 16.4, 0, 2, ROSE, VOID, 2.9)
        coil(a, lambda q: (19 + 38 * q, 0, (0, 1), 6 - 2.5 * q), BLOOD, 2.2)
    else:                                                # 끝이 휘어 오른 불꽃 날, 검은 심
        plate(a, [(18, -3.4), (36, -4.4), (50, -5.4), (60.5, -1.6), (50, 3), (36, 3.8), (18, 3.4)], FIRE, 1.2, (0.12, 0.7), 0.35)
        plate(a, sym((18, 1.3), (44, 1.3), (50, 0)), NIGHT, 1.7, (0.2, 0.6), 0.2)
        line(a, [(20, 0), (46, 0)], GOLD, 0.8, 0.55)
        grip(a, tier, 4, 15)
        both(lambda s: horn(a, lambda t: (16.5 + 10 * t ** 2.2, s * (1.5 + 8 * math.sin(t * 1.75))), 2.3, 0.9, GOLD, 2.1))
        gem(a, 17, 0, 2.2, TEAL, GOLD, 3)
        bits(a, FIRE, (57, 5, 1, 0.8), (50, -10, 2, 0.7), (45, 8, 2, 0.6), (37, -9, 1, 0.9), lit=True)


# ── 대검 ──

def greatsword(a, tier):
    if tier == "echo":                                   # 산울림: 산에서 떼어 낸 바위 날, 가운데서 번지는 메아리
        plate(a, [(19, -5), (27, -6.6), (36, -5.6), (47, -7.8), (56, -6), (61, -1), (57, 4), (49, 6.8), (40, 5.2), (30, 6.4), (19, 5)], CRAG, 1.5, (0.18, 0.6), 0.35)
        for q, t in ((24, 0.12), (42, 0.2), (53, 0.3)): line(a, [(q, -5), (q + 2.5, 0), (q + 1, 5)], CRAG, t, 0.7, None, False)     # 켜켜이 쌓인 바위 결
        for rad, t in ((8.4, 0.35), (5.6, 0.6), (2.6, 0.95)):
            ring = np.abs(np.hypot(a.u - 34, a.v) - rad) < 0.72
            a.paint(ring & (np.abs(a.v) < 5.2) & (a.h > 0), TEAL, t, 2, True)
        for u, v, n, t in ((22, -4.6, 3, 0.5), (29, 5, 3, 0.75), (47, -6.6, 3, 0.6), (51, 5, 2, 0.8)): ball(a, u, v, n / 1.6, LEAF, 2)
        rod(a, 3, 16, 1.7, WOOD, BONE, 3.6)
        plate(a, sym((21.5, 0), (21.5, 8), (18.5, 9.4), (15.5, 6.4), (15.5, 0)), CRAG, 2.5, (0.35, 0.6), 0.3, False)
        both(lambda s: ball(a, 19.4, 6.6 * s, 1.5, LEAF, 2.9))
        gem(a, 18.4, 0, 2, TEAL, CRAG, 3.3)
        ball(a, 3, 0, 2.5, CRAG, 2.6)
        bits(a, CRAG, (59, 6, 2, 0.7), (52, -11, 2, 0.6), (40, 9, 1, 0.8), (32, -10, 1, 0.7))
        return
    if tier == "novice":                                 # 통짜 쇠 대검
        plate(a, [(19, -4.2), (50, -5.2), (61, 1), (52, 4.4), (19, 4.4)], STEEL, 1.2, (0.25, 0.6), 0.35)
        plate(a, [(24, -1.3), (48, -1.3), (50, 0.4), (48, 1.3), (24, 1.3)], WOOD, 1.5, (0.4, 0.6), 0.2, False)
        for u in (28, 36, 44): ball(a, u, 0, 0.8, STEEL, 1.9)
        grip(a, tier, 3, 16, 1.7)
        plate(a, sym((20.5, 0), (20.5, 7), (18, 8.6), (16, 6), (16, 0)), WOOD, 2.3, (0.45, 0.7), 0.25, False)
        both(lambda s: ball(a, 18.4, 7 * s, 1.9, STEEL, 2.5))
        ball(a, 18.4, 0, 1.9, RED, 2.8)
    elif tier == "ash":                                  # 두꺼운 석판 날, 가운데 큰 눈
        plate(a, [(19, -5), (32, -6), (51, -6.8), (58, -3.6), (60.5, 1), (54, 5.2), (32, 5.6), (19, 5)], COAL, 1.3, (0.05, 0.45), 0.45)
        line(a, [(20, 0), (28, 0)], HOT, 0.7, 0.8); line(a, [(38, 0), (45, 0.6), (53, -1)], HOT, 0.8, 0.8)
        both(lambda s: (line(a, [(33, 0), (38, 4 * s)], HOT, 0.55, 0.6), line(a, [(33, 0), (27, 3.4 * s)], HOT, 0.45, 0.6), line(a, [(43, 0), (47, 3.4 * s)], HOT, 0.5, 0.6)))
        gem(a, 33, 0, 2.2, EYE, BONE, 2.3)
        grip(a, tier, 3, 16, 1.7)
        both(lambda s: horn(a, lambda t: (17.5 + 9 * t ** 2, s * (2 + 9 * math.sin(t * 1.8))), 2.4, 1, BONE, 2.3))
        ball(a, 17.6, 0, 2.6, COAL, 2.9)
        bits(a, HOT, (57, 8, 2, 0.5), (45, 11, 1, 0.7), (52, -9, 2, 0.6), (35, -12, 1, 0.5), lit=True)
    elif tier == "frost":                                # 통짜 빙하 날, 속이 환하다
        plate(a, sym((20, 4), (30, 4.8), (45, 6.8), (53, 5), (61.5, 0)), ICE, 1.5, (0.08, 0.66), 0.42)
        plate(a, sym((22, 0.5), (30, 2), (46, 2.2), (56, 0)), ICE, 1.9, (0.6, 1), 0.1, lit=True)
        grip(a, tier, 6, 17, 1.7)
        both(lambda s: horn(a, lambda t: (19 + 4 * t ** 2, s * (2 + 9.5 * t)), 2.6, 1.5, SILVER, 2.4, (0.45, 0.95)))
        gem(a, 19, 0, 2.5, SUN, SILVER, 3.1)
        bits(a, ICE, (56, 8, 2, 0.8), (51, -10, 2, 0.6), (43, 11, 1, 1), (38, -11, 1, 0.9), lit=True)
    elif tier == "blood":                                # 날에 핏빛 달이 박힌 흑철 대검
        plate(a, [(19, -5), (30, -6.4), (50, -7.6), (61.5, -0.6), (54, 5.4), (30, 6), (19, 5)], VOID, 1.4, (0.25, 0.6), 0.45)
        plate(a, [(20, -5.2), (30, -6.6), (50, -7.6), (61.5, -0.6), (50, -4.6), (30, -3.4), (20, -2.6)], BLOOD, 1.1, (0.3, 0.65), 0.25)
        line(a, [(42, 0.6), (55, -0.6)], ROSE, 0.75, 0.7); line(a, [(43, 3), (52, 2.2)], BLOOD, 0.6, 0.6)
        ball(a, 32, 0.4, 5.2, VOID, 2.4); ball(a, 32, 0.4, 4.2, BLOOD, 2.9, True)
        m = (np.hypot(a.u - 32, a.v - 0.4) < 4.2) & (np.hypot(a.u - 33.4, a.v + 1.4) > 4)
        a.paint(m, ROSE, 0.85, 2.9, True)                # 달의 밝은 가장자리
        grip(a, tier, 3, 16, 1.7)
        both(lambda s: (horn(a, lambda t: (17.5 + 8 * t ** 1.8, s * (2 + 9 * t)), 2.8, 1.1, VOID, 2.6, (0.5, 0.9)), horn(a, lambda t: (19.5 + 7 * t ** 1.8, s * (2.5 + 6.6 * t)), 0.9, 0.7, BLOOD, 2.9, (0.35, 0.65), True)))
        gem(a, 18, 0, 2.2, ROSE, VOID, 3.4)
        bits(a, BLOOD, (56, 8, 2, 0.6), (47, 10, 1, 0.8), (54, -10, 1, 0.7), (36, -12, 2, 0.5), lit=True)
    else:                                                # 붉은 판날, 검은 등, 길게 난 홈
        plate(a, [(20, -5), (34, -6), (49, -7.6), (60.5, -1), (55, 3.6), (45, 5.4), (20, 5)], FIRE, 1.4, (0.1, 0.62), 0.4)
        plate(a, [(20, 1), (48, 1), (57, 1.4), (55, 3.6), (45, 5.4), (20, 5)], NIGHT, 1.7, (0.25, 0.7), 0.3)
        for u0, u1, v in ((28, 38, -3.4), (41, 48, -3.4), (31, 46, -1)): line(a, [(u0, v), (u1, v)], GOLD, 0.85, 0.6)
        grip(a, tier, 3, 16, 1.7)
        both(lambda s: horn(a, lambda t: (18.5 + 12 * t ** 2.2, s * (2 + 9.5 * math.sin(t * 1.75))), 2.8, 1, GOLD, 2.6))
        plate(a, sym((23.5, 0), (21, 3.6), (17, 3.6), (14.5, 0)), NIGHT, 2.9, (0.4, 0.6), 0.3, False)
        gem(a, 19, 0, 2.6, TEAL, GOLD, 3.5)
        bits(a, FIRE, (58, 6, 2, 0.8), (47, 9, 2, 0.65), (54, -8, 1, 1), (38, -11, 2, 0.6), lit=True)


# ── 단검 ──

def dagger(a, tier):
    if tier == "gloom":                                  # 그믐: 거의 다 진 달. 검은 날에 가는 빛만 남았다
        curve = lambda t: (17 + 29 * t, 6.4 * math.sin(t * 2.4) - 6.5 * t ** 2)
        wide = lambda t: 2.9 + 1.5 * math.sin(t * 2.7) - 3.9 * t ** 3.4
        plate(a, sweep(curve, wide), VOID, 1.3, (0.1, 0.45), 0.2)
        for t in np.linspace(0.02, 0.97, 60):            # 바깥 날에만 남은 달빛
            u, v = curve(t)
            m = np.hypot(a.u - u, a.v - v - max(0.2, wide(t)) + 0.5) < 0.85
            a.paint(m & (a.h > 0), MOON, 0.45 + 0.5 * t, 0.8, True)
        rod(a, 5, 14, 1.5, VOID, MOON, 5)
        both(lambda s: horn(a, lambda t: (15.8 + 4.5 * t ** 2, s * (1 + 5.4 * t)), 1.8, 0.8, VOID, 2, (0.4, 0.85)))
        ball(a, 15.8, 0, 2.3, MOON, 2.2, True); ball(a, 16.6, -0.9, 1.9, VOID, 2.6)       # 그믐달 코등이
        ball(a, 4.6, 0, 1.7, VOID, 1.9)
        bits(a, MOON, (45, 5, 1, 0.9), (38, 10, 1, 0.6), (33, -6, 1, 0.4), lit=True)
        return
    # 네 등급 모두 칼날은 하나
    if tier == "novice":                                 # 등이 곧은 사냥칼
        plate(a, [(17, -2.8), (31, -3.4), (37, -2.4), (42, 1.8), (17, 1.8)], STEEL, 1, (0.3, 0.65))
        line(a, [(18, 0.6), (33, 0.6)], STEEL, 0.15, 0.6, 0.75, False)
        grip(a, tier, 5, 14, 1.5)
        plate(a, sym((17.5, 0), (17.5, 4.2), (14.8, 4.2), (14.8, 0)), WOOD, 1.8, (0.5, 0.7), 0.25, False)
    elif tier == "ash":                                  # 갈고리처럼 휜 외날
        curve = lambda t: (17 + 25 * t - 3 * t ** 3, 0.6 - 10 * t ** 2.2)
        plate(a, sweep(curve, lambda t: 3.6 * (1 - t ** 3) + 0.3), COAL, 1.2, (0.1, 0.6), 0.4)
        line(a, [curve(t) for t in np.linspace(0.04, 0.82, 12)], HOT, 0.75, 0.7)
        grip(a, tier, 5, 14, 1.5)
        both(lambda s: horn(a, lambda t: (15.5 + 3 * t ** 2, s * (1 + 4.5 * t)), 1.8, 1, BONE, 1.8))
        gem(a, 15.6, 0, 1.5, EYE, BONE, 2.3)
        bits(a, HOT, (40, -3, 1, 0.8), (32, 6, 1, 0.6), (33, -10, 1, 0.5), lit=True)
    elif tier == "frost":                                # 가운데가 통통한 얼음 송곳니
        plate(a, sym((17, 2.2), (25, 3.8), (32, 3.6), (46, 0)), ICE, 1.3, (0.1, 0.75), 0.4)
        line(a, [(18, 0), (39, 0)], ICE, 0.95, 0.7)
        grip(a, tier, 6, 14, 1.5)
        both(lambda s: horn(a, lambda t: (15.8 + 2 * t ** 2, s * (1 + 5 * t)), 1.7, 1.1, SILVER, 1.8, (0.45, 0.95)))
        gem(a, 16, 0, 1.6, SUN, SILVER, 2.4)
        bits(a, ICE, (43, 5, 1, 1), (37, -7, 1, 0.8), lit=True)
    elif tier == "blood":                                # 깎은 면이 살아 있는 굽은 장미 결정
        curve = lambda t: (17 + 30 * t, 3.8 * math.sin(t * 2.9) - 5 * t ** 2.6)
        plate(a, sweep(curve, lambda t: 3.2 + 1.6 * math.sin(t * 2.6) - 4 * t ** 3.6), ROSE, 1.3, (0.12, 0.75), 0.35)
        edge = lambda t, k: (curve(t)[0], curve(t)[1] + k * (3.2 + 1.6 * math.sin(t * 2.6) - 4 * t ** 3.6))
        for t0, t1, tone in ((0.05, 0.28, 0.1), (0.3, 0.52, 0.28), (0.54, 0.74, 0.5)):      # 결정면
            plate(a, [edge(t0, -0.1), edge(t1, 0), edge(t1 - 0.05, 0.8), edge(t0 + 0.03, 0.75)], ROSE, 1.5, (tone, tone + 0.12), 0.08, False)
        line(a, [edge(t, -0.35) for t in np.linspace(0.05, 0.8, 12)], ROSE, 0.95, 0.55)
        horn(a, lambda t: (15.5 - 12 * t, 1.4 * math.sin(t * 5)), 1.8, 1.4, VOID, 1.9, (0.4, 0.8))      # 물결치는 자루
        horn(a, lambda t: (4.5 + 3.5 * t, 5.5 * t), 1.6, 0.9, VOID, 1.7, (0.5, 0.9))
        both(lambda s: horn(a, lambda t: (15.5 + s * 3 * t, s * (1 + 5.6 * t)), 1.9, 0.9, VOID, 2, (0.5, 0.95)))
        gem(a, 15.8, 0, 1.5, BLOOD, VOID, 2.6)
        bits(a, ROSE, (46, 3, 1, 0.7), (39, -6, 1, 0.6), (33, 10, 1, 0.5), lit=True)
    else:                                                # 배가 부른 불꽃 곡도
        curve = lambda t: (17 + 29 * t, 3.4 * math.sin(t * 2.7) - 5.5 * t ** 2.4)
        plate(a, sweep(curve, lambda t: 2.8 + 1.8 * math.sin(t * 2.6) - 3.4 * t ** 4), FIRE, 1.3, (0.12, 0.85), 0.35)
        line(a, [curve(t) for t in np.linspace(0.04, 0.78, 12)], GOLD, 0.85, 0.65)
        grip(a, tier, 5, 14, 1.5)
        both(lambda s: horn(a, lambda t: (15.5 + 5 * t ** 2.2, s * (1 + 6 * math.sin(t * 1.7))), 1.9, 0.9, GOLD, 2))
        gem(a, 16.4, 0, 1.8, TEAL, GOLD, 2.7)
        bits(a, FIRE, (44, 3, 1, 0.8), (37, -7, 2, 0.7), (32, 9, 1, 0.9), lit=True)


# ── 창 ──

def shaft(a, tier, top):
    ramp, wrap, ring = {"novice": (WOOD, RED, STEEL), "ash": (SOOT, BONE, BONE), "frost": (NAVY, SILVER, SILVER), "lord": (NIGHT, GOLD, GOLD), "blood": (VOID, BLOOD, VOID)}[tier]
    rod(a, 2, top, 1.3, ramp)
    rod(a, 20, 28, 1.5, ramp, wrap, 3.4)
    if tier == "novice": band(a, 2.5, 1.9, ring, 1.9, 2.6)
    else:
        for u in (10, 18.6, 29.4): band(a, u, 2, ring, 2)
        if tier == "frost": shard(a, 5, 0, 180, 5, 1.9, ICE, 1.9)
        else: shard(a, 5, 0, 180, 5, 1.9, ring, 1.9)


def spear(a, tier):
    if tier == "dew":                                    # 이슬길: 갈대 자루에 풀잎 날, 끝에 맺힌 이슬
        rod(a, 2, 44, 1.2, WOOD)
        for u in (8, 15, 33, 39): band(a, u, 1.6, LEAF, 1.6, 1.4)                           # 갈대 마디
        rod(a, 20, 28, 1.5, WOOD, DEW, 3.4)
        plate(a, sym((43, 1.4), (47, 3.4), (52, 3), (62, 0)), DEW, 1.2, (0.15, 0.7), 0.35)
        line(a, [(44, 0), (58, 0)], DEW, 0.95, 0.6)
        both(lambda s: horn(a, lambda t: (41 + 9 * t - 3 * t ** 2, s * (1 + 7 * t ** 1.3)), 1.9, 0.6, LEAF, 1.5, (0.35, 0.95)))
        horn(a, lambda t: (38 - 7 * t, 1 + 5 * math.sin(t * 1.8)), 1.4, 0.5, LEAF, 1.2, (0.4, 0.9))
        gem(a, 42.6, 0, 1.4, DEW, LEAF, 2.4)
        shard(a, 5, 0, 180, 5, 1.8, DEW, 1.6)
        for u, v, rad in ((50.5, 8.6, 1.5), (56, -5.6, 1.2), (31, 7.6, 1.1)): ball(a, u, v, rad, DEW, 1.2, True)
        return
    shaft(a, tier, 46 if tier == "novice" else 43)
    if tier == "novice":
        plate(a, sym((46, 1.4), (50, 3.6), (60, 0)), STEEL, 1.1, (0.3, 0.7))
        band(a, 45.5, 2.4, WOOD, 2.2, 2.6)
        shard(a, 45, 1, 140, 9, 1.7, RED, 0.9); shard(a, 45, -1, 215, 7, 1.5, RED, 0.9)
    elif tier == "ash":                                  # 숯 창날과 뼈 받침
        plate(a, sym((44, 2.2), (50, 4.4), (55, 3.4), (61.5, 0)), COAL, 1.2, (0.1, 0.6), 0.45)
        line(a, [(45, 0), (57, 0)], HOT, 0.75, 0.8)
        both(lambda s: horn(a, lambda t: (42.5 + 5.5 * t ** 2, s * (1.5 + 6 * math.sin(t * 1.7))), 2, 0.9, BONE, 1.9))
        gem(a, 43, 0, 1.8, EYE, BONE, 2.6)
        bits(a, HOT, (58, 5, 1, 0.8), (53, -8, 2, 0.5), (47, 10, 1, 0.7), lit=True)
    elif tier == "frost":                                # 얼음 삼지창
        both(lambda s: (horn(a, lambda t: (43 + 5 * t ** 2.4, s * 6 * math.sin(t * 1.57)), 1.7, 1.5, SILVER, 1.7), plate(a, [(46, 4.6 * s), (46, 7.4 * s), (51, 7.4 * s), (56.5, 6 * s), (51, 4.6 * s)], ICE, 1, (0.2, 0.8), 0.4)))
        plate(a, sym((44, 1.4), (50, 2.6), (62, 0)), ICE, 1.3, (0.15, 0.8), 0.4)
        gem(a, 43, 0, 1.8, SUN, SILVER, 2.5)
        bits(a, ICE, (53, 10, 1, 1), (47, -11, 2, 0.7), (59, -5, 1, 0.9), lit=True)
    elif tier == "blood":                                # 핏빛 기운이 휘감은 흑창
        plate(a, sym((43, 1.8), (49, 4.4), (53, 3.6), (62, 0)), BLOOD, 1.3, (0.2, 0.6), 0.28)
        plate(a, sym((43, 1.6), (49, 1.7), (56, 0)), VOID, 1.8, (0.3, 0.6), 0.2)
        line(a, [(44, 0), (53, 0)], ROSE, 0.8, 0.55)
        both(lambda s: horn(a, lambda t: (41.5 + 6 * t ** 1.8, s * (1.5 + 4.6 * t)), 1.9, 0.9, VOID, 2, (0.5, 0.95)))
        gem(a, 42, 0, 1.8, ROSE, VOID, 2.8)
        coil(a, lambda q: (29 + 31 * q, 0, (0, 1), 3 + 3.6 * math.sin(math.pi * min(1, q * 1.15) ** 1.4)), BLOOD, 2.6)
        coil(a, lambda q: (6 + 13 * q, 0, (0, 1), 2.6), BLOOD, 1.3, 1, (0.4, 0.7), 300)
    else:                                                # 불꽃 창날을 감싼 금 초승달
        plate(a, sym((44, 2.4), (51, 4.6), (55, 3.8), (62, 0)), FIRE, 1.4, (0.2, 0.85), 0.35)
        line(a, [(46, 0), (57, 0)], GOLD, 0.95, 0.7)
        both(lambda s: horn(a, lambda t: (42 + 10 * t ** 2, s * (1.5 + 7.5 * math.sin(t * 1.75))), 2.3, 0.9, GOLD, 2.1))
        gem(a, 43, 0, 2, TEAL, GOLD, 2.9)
        bits(a, FIRE, (59, 5, 1, 0.9), (52, -12, 2, 0.7), (45, 12, 1, 0.8), lit=True)


# ── 도끼 (날은 왼쪽 위) ──

def axe(a, tier):
    ramp, wrap, ring = {"novice": (WOOD, RED, STEEL), "ash": (SOOT, BONE, BONE), "frost": (NAVY, SILVER, SILVER), "lord": (NIGHT, GOLD, GOLD), "blood": (VOID, BLOOD, VOID)}[tier]
    rod(a, 3, 47, 1.5, ramp)
    grip(a, tier, 5, 15, 1.6)
    if tier == "novice":
        plate(a, [(45, 0), (45, -4), (48, -6.4), (52, -7.6), (49, -11.4), (43, -13.4), (36, -13), (29.5, -10), (34, -7.6), (38, -4), (38, 0)], STEEL, 1.4, (0.25, 0.75), 0.35, axis="v")
        plate(a, sym((46.4, 0), (46.4, 2.6), (37, 2.6), (37, 0)), WOOD, 2.2, (0.5, 0.65), 0.2, False)
        both(lambda s: ball(a, 41.5 + 2.4 * s, 0, 0.9, STEEL, 2.8))
        band(a, 35, 2.2, RED, 2.2, 2.4)
    elif tier == "ash":                                  # 수염 도끼, 뒤는 뼈 망치
        plate(a, [(45, 0), (46, -5), (51.5, -8.6), (47, -12.6), (38, -13.6), (29, -11.6), (24.5, -8), (33, -7), (38, -4), (38, 0)], COAL, 1.5, (0.05, 0.55), 0.45, axis="v")
        line(a, [(41, -1), (41.6, -5), (39, -9)], HOT, 0.75, 0.8); line(a, [(41.6, -5), (46, -8.6)], HOT, 0.6, 0.6); line(a, [(39, -9), (32, -9.4)], HOT, 0.45, 0.6)
        plate(a, [(44.4, 1), (44.4, 6.4), (37.6, 6.4), (37.6, 1)], BONE, 2.4, (0.45, 0.75), 0.25, False)
        gem(a, 41, 0, 2.3, EYE, BONE, 3)
        bits(a, HOT, (53, -3, 1, 0.7), (30, -15, 2, 0.5), (46, -15, 1, 0.8), lit=True)
    elif tier == "frost":                                # 얼음 반달 날
        for s, k in ((-1, 1), (1, 0.5)):
            plate(a, [(46, 0), (49 - 2 * (1 - k), 5 * s * k), (41 + 12 * k, 7.6 * s * k), (41 + 8.5 * k, 11.4 * s * k), (41, 14 * s * k), (41 - 8.5 * k, 12 * s * k), (41 - 14 * k, 8 * s * k), (35, 5 * s * k), (37, 0)], ICE, 1.5, (0.05, 0.85), 0.35, axis="v")
        line(a, [(46, -7), (43, -9.4), (39, -9.4), (35, -7.4)], ICE, 1, 0.6)
        band(a, 47, 2.3, SILVER, 2.3, 2)
        gem(a, 41.5, 0, 2.5, SUN, SILVER, 3)
        bits(a, ICE, (54, -4, 1, 1), (29, -13, 2, 0.7), (48, 9, 1, 0.8), (33, 9, 1, 0.9), lit=True)
    elif tier == "blood":                                # 초승달 대낫
        arc = lambda t: (46 + 9 * t - 28 * t ** 2, 2 - 28.5 * t + 6 * t ** 2.4)
        w = lambda t: 6 * (1 - t ** 2.6) + 0.3
        ts = np.linspace(0, 1, 30)
        out = [(arc(t)[0] + w(t) * 0.75, arc(t)[1] - w(t) * 0.35 * t) for t in ts]
        inn = [(arc(t)[0] - w(t) * 0.75, arc(t)[1] + w(t) * 0.35 * t) for t in ts]
        plate(a, out + inn[::-1], BLOOD, 1.3, (0.25, 0.7), 0.28, axis="v")
        plate(a, out + [arc(t) for t in ts[::-1]], VOID, 1.7, (0.3, 0.7), 0.3, axis="v")                # 검은 등
        line(a, [((p[0] + arc(t)[0]) / 2, (p[1] + arc(t)[1]) / 2) for t, p in list(zip(ts, out))[4:22]], ROSE, 0.7, 0.5)
        plate(a, [(50, 1), (50.5, 5), (46, 8), (42, 7), (40, 1)], VOID, 2.2, (0.4, 0.8), 0.3, False)
        line(a, [(47.5, 3), (43, 5)], BLOOD, 0.6, 0.6)
        horn(a, lambda t: (39 - 9 * t, 1.5 + 3.4 * math.sin(math.pi * t)), 1, 0.8, BLOOD, 1.4, (0.5, 0.8), True)  # 자루를 도는 핏줄
        gem(a, 44.5, 0, 2.4, ROSE, VOID, 3.1)
        band(a, 34, 2.3, VOID, 2.3); band(a, 22, 2.3, BLOOD, 2.3)
        coil(a, lambda q: (17 + 17 * q, 0, (0, 1), 2.8), BLOOD, 1.6)
    else:                                                # 불타는 초승달 두 장
        for s, k in ((-1, 1), (1, 0.8)):
            plate(a, [(45, s), (46, 5 * s * k), (51, 7 * s * k), (48, 11.4 * s * k), (41, 13.6 * s * k), (34, 12.6 * s * k), (28, 7 * s * k), (36, 6 * s * k), (38, s)], FIRE, 1.4, (0.1, 0.85), 0.3, axis="v")
            plate(a, [(44.6, s), (45, 4.6 * s * k), (42, 7.6 * s * k), (38, 5 * s * k), (38, s)], NIGHT, 1.9, (0.3, 0.6), 0.3, axis="v")
            line(a, [(41.5, 2 * s), (41.6, 6 * s * k)], GOLD, 0.85, 0.65)
        gem(a, 41.5, 0, 2.7, TEAL, GOLD, 3.4)
        band(a, 47.4, 2.5, GOLD, 2.5, 2.2); band(a, 34, 2.4, GOLD, 2.4)
        bits(a, FIRE, (29, -14, 2, 0.7), (52, -11, 1, 0.9), (28, 11, 1, 0.8), (51, 11, 2, 0.8), lit=True)


# ── 스태프 ──

def staff(a, tier):
    shaft(a, tier, 42 if tier in ("novice", "ash") else 36)
    if tier == "novice":                                 # 소용돌이 가지에 맺힌 이슬
        horn(a, lambda t: (41 + 8 * t + 6.5 * math.sin(t * 5.2), 7 * math.sin(t * 4.6) * (1 - 0.2 * t)), 2.2, 1, WOOD, 2)
        ball(a, 49.5, 0.6, 2.7, ICE, 2.3, True)
        shard(a, 43, 1, 75, 7, 1.8, LEAF, 1); shard(a, 42, -1, -110, 6, 1.7, LEAF, 1); shard(a, 38, 1, 40, 5, 1.4, LEAF, 1)
    elif tier == "ash":                                  # 뼈 손가락이 쥔 숯불
        ball(a, 50, 0, 5, HOT, 3.4, True)
        ball(a, 49, -2.4, 1.6, COAL, 3.6); ball(a, 52, 1.8, 1.8, COAL, 3.4); ball(a, 47.4, 2, 1.2, COAL, 3.5)
        both(lambda s: (horn(a, lambda t: (42 + 17 * t, s * (1.5 + 8 * math.sin(t * 2.75))), 2.2, 0.8, BONE, 2.3)))
        gem(a, 42, 0, 1.8, EYE, BONE, 2.8)
        bits(a, HOT, (59, 0, 2, 0.7), (56, 9, 1, 0.6), (48, -13, 1, 0.8), (57, -8, 1, 0.9), lit=True)
    elif tier == "frost":                                # 은 고리 속 떠 있는 결정
        q = np.hypot(a.u - 45, a.v)
        a.paint((q >= 8) & (q <= 9.4), ICE, 0.55 - 0.04 * a.v, 1.1)
        a.paint((q >= 6.2) & (q <= 8), SILVER, 0.6 - 0.05 * a.v, 1.7)
        shard(a, 40, 0, 0, 10, 2.8, ICE, 2.3, (0.5, 1), True)
        both(lambda s: horn(a, lambda t: (35.5 + 4 * t, s * (1 + 5 * t)), 1.9, 1.3, SILVER, 2, (0.45, 0.9)))
        gem(a, 36, 0, 1.8, SUN, SILVER, 2.6)
        bits(a, ICE, (57, 4, 1, 1), (41, 13, 2, 0.8), (39, -13, 1, 0.9), (54, -9, 1, 1), lit=True)
    elif tier == "blood":                                # 해골이 받친 핏빛 달
        ball(a, 47.5, 0, 6.6, BLOOD, 4.2, True)
        a.paint((np.hypot(a.u - 47.5, a.v) < 6.6) & (np.hypot(a.u - 49.2, a.v + 2.2) > 6.4), BLOOD, 0.12, 3.4, True)    # 이지러진 그림자
        both(lambda s: horn(a, lambda t: (39 + 16 * t, s * (3.4 + 7.6 * math.sin(t * 2.5))), 1.9, 0.8, BONE, 2.4, (0.5, 0.9)))
        plate(a, sym((35, 0), (35, 2.8), (31, 2.6), (31, 0)), BONE, 2.6, (0.4, 0.6), 0.2, False)
        plate(a, sym((42.4, 0), (42, 3), (39.6, 5), (36.6, 5), (34.4, 3), (34.4, 0)), BONE, 3.4, (0.6, 0.85), 0.2, False)
        both(lambda s: (ball(a, 37.6, 2.4 * s, 1.75, VOID, 3.5), ball(a, 37.6, 2.2 * s, 0.8, BLOOD, 3.8, True)))
        line(a, [(35, 0), (35.8, 0)], VOID, 0.1, 0.5, 3.6, False)
        both(lambda s: line(a, [(31, 1.1 * s), (33, 1.1 * s)], VOID, 0.2, 0.4, 2.7, False))
        coil(a, lambda q: (47.5 + 4.4 * math.cos(2 * math.pi * q), 0, (0, 1), 9.8), BLOOD, 1, 0, (0.4, 0.7), 500)
        bits(a, BLOOD, (58, 3, 1, 0.8), (37, 11, 1, 0.6), (36, -11, 1, 0.7), lit=True)
    else:                                                # 불꽃을 두른 태양 고리와 금 초승달
        q = np.hypot(a.u - 45, a.v)
        a.paint(q <= 6, NIGHT, 0.4, 0.75)
        a.paint((q >= 7.4) & (q <= 9), FIRE, 0.55 + 0.05 * (a.u - 45), 1.2)
        a.paint((q >= 5.6) & (q <= 7.4), GOLD, 0.6 - 0.06 * a.v, 1.9)
        ball(a, 45, 0, 3.8, FIRE, 3, True); a.paint(np.hypot(a.u - 45, a.v + 0.6) < 1.9, GOLD, 0.95, 3.2, True)
        both(lambda s: horn(a, lambda t: (35.5 + 13 * t ** 1.6, s * (1.5 + 10.5 * math.sin(t * 1.75))), 2.2, 0.9, GOLD, 2.2))
        gem(a, 36, 0, 2, TEAL, GOLD, 3)
        bits(a, FIRE, (58, 2, 1, 1), (51, -13, 2, 0.8), (42, 14, 1, 0.9), lit=True)


# ── 활 (왼쪽 위를 겨눈다) ──

BOW_U, BOW_V = 30, -7                                    # 줌통 자리

def bow(a, tier, pull=0):
    half, bend = {"novice": 21, "ash": 22, "frost": 23, "lord": 24, "blood": 25, "petal": 23, "star": 23}[tier] - pull * 0.9, 8 + pull * 0.8
    limb = lambda t, s: (BOW_U + s * half * t, BOW_V + bend * t ** 1.8 - 3.2 * max(0, t - 0.8) / 0.2)
    tip = limb(0.86, 1)[1] + 0.6
    nock = tip + (0, 5, 9, 13)[pull]
    string, t = {"novice": (STEEL, 0.75), "ash": (HOT, 0.7), "frost": (ICE, 0.8), "lord": (GOLD, 0.8), "blood": (AMETHYST, 0.75), "petal": (PETAL, 0.9), "star": (SUN, 0.8)}[tier]
    for s in (-1, 1):                                    # 시위
        if tier == "blood":                              # 시위 대신 서로 꼬인 두 가닥의 기운
            du, dv = s * half * 0.86, tip - nock
            n = math.hypot(du, dv)
            for ph in (0, math.pi):
                coil(a, lambda q: (BOW_U + du * (1 - q), tip + (nock - tip) * q, (-dv / n, du / n), 1.9 * math.sin(math.pi * q)), AMETHYST, 1.5, ph, (0.45, 0.95), 300, 0.3)
            continue
        for q in np.linspace(0, 1, 90):
            u, v = BOW_U + s * half * 0.86 * (1 - q), tip + (nock - tip) * q
            x, y = int((u + v) / R2), int((u - v) / R2)
            m = np.zeros((N, N), bool); m[y, x] = True
            a.paint(m, string, t, 0.25, tier != "novice")
    if pull:                                             # 화살: 축을 v 방향으로 긋는다
        m = (np.abs(a.u - BOW_U) <= 0.75) & (a.v <= nock) & (a.v >= nock - 23)
        a.paint(m, WOOD if tier == "novice" else SOOT if tier == "ash" else NAVY if tier == "frost" else VOID if tier == "blood" else BARK if tier == "petal" else DUSK if tier == "star" else NIGHT, 0.6, 0.6)
        both(lambda s: shard(a, BOW_U, nock - 0.5, -90 + s * 28, 5, 1.2, {"novice": RED, "ash": BONE, "frost": SILVER, "lord": GOLD, "blood": AMETHYST, "petal": LEAF, "star": MOON}[tier], 0.5))
        shard(a, BOW_U, nock - 21, -90, 6, 2, {"novice": STEEL, "ash": HOT, "frost": ICE, "lord": FIRE, "blood": BLOOD, "petal": PETAL, "star": SUN}[tier], 0.9)
    for s in (-1, 1):
        L = lambda t: limb(t, s)
        if tier == "novice":
            horn(a, L, 2.1, 1, WOOD, 1.7, (0.45, 0.7))
            for t in (0.36, 0.66): ball(a, *L(t), 1.8, RED, 1.7)
        elif tier == "ash":
            horn(a, L, 2.9, 1.2, COAL, 1.7, (0.3, 0.7))
            horn(a, lambda t: L(0.12 + 0.62 * t), 0.8, 0.6, HOT, 2.2, (0.8, 0.5), True)
            horn(a, lambda t: (L(0.8)[0] + s * 6 * t, L(0.8)[1] - 6 * t ** 1.6), 1.9, 0.8, BONE, 1.6)
        elif tier == "frost":
            horn(a, lambda t: (L(t)[0], L(t)[1] - 1.8 * (1 - t ** 3)), 2.6, 1.1, ICE, 1.3, (0.25, 0.95))
            horn(a, L, 1.7, 1, SILVER, 1.8, (0.45, 0.9))
            ball(a, *L(0.5), 1.6, SUN, 2.2, True)
        elif tier == "blood":
            horn(a, lambda t: (L(t)[0], L(t)[1] - 2 * (1 - t ** 3)), 3, 1.1, VOID, 1.8, (0.3, 0.9))
            horn(a, L, 1.5, 0.9, AMETHYST, 2.1, (0.35, 0.8), True)
            horn(a, lambda t: (BOW_U + s * (3 + 8 * t), BOW_V - 2.6 - 4.4 * math.sin(t * 2.2)), 2, 0.9, HOT, 1.5, (0.35, 0.85), True)
            horn(a, lambda t: (L(0.88)[0] + s * 4 * t, L(0.88)[1] - 5 * t ** 1.4), 1.7, 0.8, VOID, 1.7, (0.5, 0.95))
        elif tier == "petal":                            # 꽃 핀 벚나무 가지
            horn(a, L, 2, 1, BARK, 1.7, (0.35, 0.8))
            for t, g, n in ((0.3, -120, 4.5), (0.62, -60, 5)): shard(a, *L(t), g if s > 0 else 180 - g, n, 1.6, LEAF, 1)
            blossom(a, *L(0.48), 3.6, 2.2, 20 * s); blossom(a, *L(0.84), 2.8, 2, 50 * s)
        elif tier == "star":                             # 밤하늘을 휘어 만든 활채, 별을 이은 줄
            horn(a, lambda t: (L(t)[0], L(t)[1] - 1.9 * (1 - t ** 3)), 3, 1.2, DUSK, 1.5, (0.2, 0.75))
            horn(a, L, 0.8, 0.6, SUN, 2.1, (0.5, 0.8), True)
            sparkle(a, *L(0.5), 3.4, 2.3); sparkle(a, *L(0.92), 2.8, 1.8)
        else:
            horn(a, lambda t: (L(t)[0], L(t)[1] - 2 * (1 - t ** 3)), 2.8, 1.1, FIRE, 1.4, (0.15, 0.75))
            horn(a, L, 1.8, 1.1, GOLD, 2, (0.45, 0.8))
            for t in (0.34, 0.62): gem(a, *L(t), 0.9, TEAL, GOLD, 2.4)
            horn(a, lambda t: (L(0.9)[0] + s * 3 * t, L(0.9)[1] - 6 * t), 1.6, 0.8, GOLD, 1.6)
    m = (np.abs(a.u - BOW_U) <= 4) & (np.abs(a.v - BOW_V) <= 1.8)
    ramp, wrap = {"novice": (WOOD, RED), "ash": (SOOT, BONE), "frost": (NAVY, SILVER), "lord": (NIGHT, GOLD), "blood": (VOID, AMETHYST), "petal": (BARK, PETAL), "star": (DUSK, MOON)}[tier]
    a.paint(m, ramp, 0.5 - 0.2 * (a.v - BOW_V), 1.8)
    a.paint(m & (a.u % 3.2 < 1.3), wrap, 0.6 - 0.15 * (a.v - BOW_V), 2)
    if tier == "petal": blossom(a, BOW_U, BOW_V, 3.4, 2.6)
    elif tier == "star": sparkle(a, BOW_U, BOW_V, 4, 2.6)
    elif tier != "novice": gem(a, BOW_U, BOW_V, 1.6, {"ash": EYE, "frost": SUN, "lord": TEAL, "blood": BLOOD}[tier], {"ash": BONE, "frost": SILVER, "lord": GOLD, "blood": VOID}[tier], 2.6)
    if tier != "novice" and not pull:
        bits(a, {"ash": HOT, "frost": ICE, "lord": FIRE, "blood": AMETHYST, "petal": PETAL, "star": SUN}[tier], (36, -17, 1, 0.8), (22, -17, 2, 0.6), (46, -12, 1, 0.9), (12, -11, 1, 0.8), lit=True)


# ── 모델로 ──

#        그리기, 잡는 자리(u, v), 3인칭·1인칭 배율
KINDS = {"sword": (sword, (10, 0), 0.72, 0.5), "greatsword": (greatsword, (10, 0), 0.82, 0.55), "dagger": (dagger, (10, 0), 0.72, 0.54),
         "spear": (spear, (24, 0), 0.86, 0.54), "axe": (axe, (10, 0), 0.76, 0.52), "staff": (staff, (24, 0), 0.8, 0.52),
         "bow": (bow, (BOW_U, BOW_V), 0.74, 0.55)}


def rects(a):
    """두께와 빛이 같은 칸을 큰 직사각형부터 묶는다"""
    key, left = a.z * 1e4 + a.h * 100 + a.lit, a.h > 0
    while left.any():
        best, run = (0,), np.zeros(N, int)
        for y in range(N):
            for x in range(N):
                run[x] = 0 if not left[y, x] else run[x] + 1 if y and left[y - 1, x] and key[y - 1, x] == key[y, x] else 1
            for x in range(N):
                m = run[x]
                for x2 in range(x, N):
                    if not run[x2] or key[y, x2] != key[y, x]: break
                    m = min(m, run[x2])
                    if m * (x2 - x + 1) > best[0]: best = (m * (x2 - x + 1), x, y - m + 1, x2 + 1, y + 1)
        _, x0, y0, x1, y1 = best
        yield x0, y0, x1, y1
        left[y0:y1, x0:x1] = False


def elements(a, mid, size, ox=0):
    """mid: 모델 가운데(8, 8)에 놓을 그림 좌표. size: 텍스처 한 변, ox: 이 층이 텍스처에서 시작하는 칸"""
    out = []
    uv = lambda *q: [round(n * 16 / size, 4) for n in q]
    for x0, y0, x1, y1 in rects(a):
        h, z, lit = a.h[y0, x0], a.z[y0, x0], a.lit[y0, x0]
        shut = lambda ys, xs: bool(((a.h[ys, xs] >= h) & (a.z[ys, xs] == z)).all())            # 옆 칸이 더 두꺼우면 안 보이는 면
        t, b, p, q = size - y1, size - y0, x0 + ox, x1 + ox
        f = {"south": uv(p, t, q, b), "north": uv(q, t, p, b)}
        if x0 == 0 or not shut(slice(y0, y1), x0 - 1): f["west"] = uv(p, t, p + 1, b)
        if x1 == N or not shut(slice(y0, y1), x1): f["east"] = uv(q - 1, t, q, b)
        if y1 == N or not shut(y1, slice(x0, x1)): f["up"] = uv(p, t, q, t + 1)
        if y0 == 0 or not shut(y0 - 1, slice(x0, x1)): f["down"] = uv(p, b - 1, q, b)
        c = lambda x, y, z: [round(8 + (x - mid[0]) * PX, 3), round(8 + (y - mid[1]) * PX, 3), round(8 + z * PX, 3)]
        e = {"from": c(x0, y0, z - h), "to": c(x1, y1, z + h), "faces": {k: {"uv": q, "texture": "#glow" if lit else "#main"} for k, q in f.items()}}
        if lit: e.update(light_emission=15, shade=False)
        out.append(e)
    return out


def textures(layers, size):
    """main 은 정지 그림, glow 는 밝은 띠가 끝으로 흐르는 FRAMES 장. 층은 가로로 TEX 칸씩 떨어뜨려 놓는다"""
    main, glow = np.zeros((size, size, 4), np.uint8), np.zeros((size * FRAMES, size, 4), np.uint8)
    for n, a in enumerate(layers):
        pic, xs = np.dstack([a.rgb, (a.h > 0) * 255]).astype(np.uint8), slice(n * TEX, n * TEX + N)
        main[size - N:, xs] = pic[::-1]
        for f in range(FRAMES):
            w = 0.5 + 0.5 * np.cos(2 * np.pi * (a.u / 22 - f / FRAMES))
            p = pic.copy()
            p[..., :3] = np.clip(a.rgb * (1 + 0.3 * w ** 3)[..., None] + (24 * w ** 3)[..., None], 0, 255)
            glow[(f + 1) * size - N:(f + 1) * size, xs] = p[::-1]
    return Image.fromarray(main), Image.fromarray(glow)


def display(kind, mid, size):
    _, (gu, gv), s3, s1 = KINDS[kind]
    g = np.array([(gu + gv) / R2 - mid[0], (gu - gv) / R2 - mid[1], 0]) * PX     # 모델 가운데에서 잡는 자리까지
    along = np.array([1, 1, 0]) / R2

    def held(r, at, scale, hand):
        """잡는 자리가 손 자리에 오게 민다. hand: 손에서 무기 방향으로 떨어진 거리"""
        m = gs.rot(*r)
        t = np.array(at) + m @ (along * hand - g * scale)
        return {"rotation": list(r), "translation": [round(float(n), 2) for n in t], "scale": [scale] * 3}

    if kind == "bow":                                    # 바닐라 활의 줌통 (-4.5, 4.5) 이 오는 자리에 맞춘다
        old = np.array([-4.5, 4.5, 0])
        third = held((-80, 260, -40), np.array([-1, -2, 2.5]) + gs.rot(-80, 260, -40) @ old * 0.9, s3, 0)
        first = held((0, -90, 25), np.array([1.13, 3.2, 1.13]) + gs.rot(0, -90, 25) @ old * 0.68, s1, 0)
    else:
        third, first = held((0, -90, 55), (0, 4, 0.5), s3, -4.6), held((0, -90, 25), (1.13, 3.2, 1.13), s1, -4.2)
    left = lambda d: {**d, "rotation": [d["rotation"][0], -d["rotation"][1], -d["rotation"][2]]}
    flat = lambda px, lift=0, turn=0: {"rotation": [0, turn, 0], "translation": [0, lift, 0], "scale": [round(px / size, 3)] * 3}
    return {"thirdperson_righthand": third, "thirdperson_lefthand": left(third), "firstperson_righthand": first, "firstperson_lefthand": left(first),
            "gui": flat(16.5), "ground": flat(13, 3), "fixed": flat(18, 0, 180)}


def make(job):
    """한 모델을 그려 저장하고 미리보기 그림을 돌려준다"""
    kind, tier, pull = job
    name = kind + ("" if tier == TIERS[0] else f"_{tier}") + (f"_pulling_{pull - 1}" if pull else "")
    a, rest = Art(), Art()
    if tier in LOOKS and kind != "bow": {"petal": petal, "star": star}[tier](a, kind)
    else: KINDS[kind][0](a, tier, *([pull] if pull else []))
    if pull: KINDS[kind][0](rest, tier)                  # 당기는 동안 흔들리지 않게 가운데는 안 당긴 활에 맞춘다
    ys, xs = np.nonzero((rest if pull else a).h)
    lo, hi = np.array([xs.min(), ys.min()]), np.array([xs.max(), ys.max()]) + 1
    mid, size = (lo + hi) / 2, float(max(hi - lo)) * PX
    layers = [a] + ([a.over] if a.over else [])
    ts = TEX * len(layers)
    els = [e for n, l in enumerate(layers) for e in elements(l, mid, ts, n * TEX)]
    coords = [n for e in els for n in e["from"] + e["to"]]
    assert -16 <= min(coords) and max(coords) <= 32, f"{name}: 큐브가 허용 범위(-16~32)를 벗어남"
    main, glow = textures(layers, ts)
    tex = gs.PACK / "textures/item/weapon"
    model = {"credit": f"정현공책RPG {name}", "texture_size": [ts, ts], "gui_light": "front",
             "textures": {"main": f"jhrpg:item/weapon/{name}", "particle": f"jhrpg:item/weapon/{name}"},
             "elements": els, "display": display(kind, mid, size)}
    main.save(tex / f"{name}.png")
    if any("light_emission" in e for e in els):
        model["textures"]["glow"] = f"jhrpg:item/weapon/{name}_glow"
        glow.save(tex / f"{name}_glow.png")
        (tex / f"{name}_glow.png.mcmeta").write_text(json.dumps({"animation": {"width": ts, "height": ts, "frametime": 3, "interpolate": True}}), encoding="utf-8")
    write(f"models/item/weapon/{name}.json", model)
    m = lambda t: {"type": "minecraft:model", "model": f"jhrpg:item/weapon/{t}"}
    if kind != "bow": write(f"items/weapon/{name}.json", {"model": m(name)})
    elif not pull: write(f"items/weapon/{name}.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:using_item", "on_false": m(name),
        "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_duration", "scale": 0.05,
                    "entries": [{"threshold": 0.65, "model": m(f"{name}_pulling_1")}, {"threshold": 0.9, "model": m(f"{name}_pulling_2")}],
                    "fallback": m(f"{name}_pulling_0")}}})
    qs, bg, z = list(gs.quads(model, main, glow.crop((0, 0, ts, ts)))), (152, 156, 162), np.zeros(3)
    views = [gs.render(qs, gs.rot(0, 0, 0), z, (400, 400), 10.5, bg), gs.render(qs, gs.rot(22, -38, 0), z, (360, 400), 10.5, bg)]
    r = gs.rot(8, -55, 0)
    hold = gs.render(gs.mannequin(model, qs), r, r @ np.array([0, -18.0, 0]) + np.array([9, 0, 0]), (420, 400), 8, bg) if pull in (0, 3) else None
    return job, views, hold, len(els)


def write(path, data):
    p = gs.PACK / path
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="\n")


def main():
    kinds = sys.argv[1:] or list(KINDS)
    tiers = lambda k: TIERS + LOOKS + [r for q, r in RELICS.items() if q == k]
    jobs = [(k, t, p) for k in kinds for t in tiers(k) for p in (range(4) if k == "bow" else (0,))]
    with ProcessPoolExecutor(6) as ex: done = {j: rest for j, *rest in ex.map(make, jobs)}
    sheet, hold = (Image.new("RGB", ((len(TIERS) + len(LOOKS) + 1) * w, len(kinds) * 400)) for w in (760, 420))
    for y, k in enumerate(kinds):
        for x, t in enumerate(tiers(k)):
            for n, v in enumerate(done[k, t, 0][0]): sheet.paste(v, (x * 760 + n * 400, y * 400))
            hold.paste(done[k, t, 3 if k == "bow" else 0][1], (x * 420, y * 400))
    sheet.save(gs.ROOT / "build/weapons3d.png"); hold.save(gs.ROOT / "build/weapons3d_hold.png")
    print(f"모델 {len(jobs)}개, 큐브 {min(d[2] for d in done.values())}~{max(d[2] for d in done.values())}개 -> build/weapons3d.png")


if __name__ == "__main__":
    main()
