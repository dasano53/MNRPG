"""정현공책RPG 3D 무기: 7종 × 4등급. 등급마다 모양과 색이 다르다. 결과는 packs/rpg 의 weapon/<종류>[_<등급>]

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
TIERS = ["novice", "ash", "frost", "lord"]               # gear.yml 의 weapon-tiers. 첫 등급은 이름에 등급을 붙이지 않는다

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
TEAL = [(16, 92, 116), (30, 178, 180), (120, 244, 220), (240, 255, 250)]


class Art:
    def __init__(self):
        self.rgb = np.zeros((N, N, 3), np.uint8)
        self.h = np.zeros((N, N))                        # 반두께(칸). 0 = 빈칸
        self.lit = np.zeros((N, N), bool)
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


def cut(a, pts):
    m = mask(pts)
    a.h[m] = 0


def shard(a, u, v, ang, length, width, ramp, h=0.8, grad=(0.2, 0.95), lit=False):
    """끝이 뾰족한 결정·잎·깃. ang: 무기 끝 방향이 0, v+ 쪽이 +. 가운데 모서리를 경계로 명암이 갈린다"""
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
    elif tier == "frost": rod(a, u0, u1, r, NAVY, SILVER, 6); shard(a, u0 + 2, 0, 180, 5, 2.2, ICE, r + 0.6)
    else: rod(a, u0, u1, r, NIGHT, GOLD, 5); gem(a, u0, 0, 1.4, TEAL, GOLD, r + 0.9)


# ── 검 ──

def sword(a, tier):
    if tier == "novice":
        plate(a, sym((17, 2.9), (44, 2.9), (51, 0)), STEEL, 0.9, (0.3, 0.6))
        line(a, [(18, 0), (42, 0)], STEEL, 0.12, 0.6, 0.6, False)
        grip(a, tier, 4, 15)
        plate(a, sym((18, 1), (17.6, 7), (15.4, 7.6), (14.4, 5), (14.6, 0)), WOOD, 1.9, (0.45, 0.7), 0.25, False)
        ball(a, 16.4, 0, 2, LEAF, 2.4)
        shard(a, 17.5, 3, 50, 7, 1.7, LEAF, 0.9)
    elif tier == "ash":                                  # 한쪽이 크게 떨어져 나간 넓은 날
        plate(a, [(17, -3.6), (27, -4.8), (29, -2.6), (32, -5.4), (45, -5), (54, -1.6), (50, 1), (46, 4.4), (38, 4.8), (36, 2), (33, 4.6), (17, 3.6)], COAL, 1.1, (0.05, 0.5), 0.4)
        line(a, [(17, 0), (25, 0.4), (30, -0.6), (37, -0.4), (43, 0.6), (49, -0.6)], HOT, 0.75, 0.85)
        both(lambda s: line(a, [(30 + s * 5, 0), (33 + s * 5, 2.6 * s)], HOT, 0.4, 0.6))
        grip(a, tier, 4, 15)
        both(lambda s: horn(a, lambda t: (16 + 7.5 * t ** 1.8, s * (2 + 6.8 * math.sin(t * 1.9))), 1.9, 0.8, BONE, 1.9))
        gem(a, 16.4, 0, 1.9, EYE, BONE, 2.6)
        bits(a, HOT, (51, 5, 1, 0.6), (42, 8, 2, 0.4), (55, 3, 1, 0.8), (38, -9, 1, 0.5), (47, -8, 1, 0.7), lit=True)
    elif tier == "frost":
        both(lambda s: [shard(a, u, 2.2 * s, 30 * s, n, 2.2, ICE, 0.7, (0.25, 0.9)) for u, n in ((22, 11), (30, 10), (38, 9))])
        plate(a, sym((18, 2.8), (30, 3.4), (44, 3), (57, 0)), ICE, 1.2, (0.12, 0.72), 0.4)
        line(a, [(19, 0), (50, 0)], ICE, 0.95, 0.6)
        grip(a, tier, 6, 16)
        both(lambda s: (shard(a, 16.5, 1.5 * s, 62 * s, 11, 2.4, SILVER, 1.7, (0.35, 1)), shard(a, 16, 1.5 * s, 112 * s, 7, 1.8, ICE, 1.3)))
        gem(a, 17, 0, 1.9, SUN, SILVER, 2.5)
        bits(a, ICE, (56, 5, 1, 0.8), (52, -6, 2, 0.6), (47, 8, 1, 1), (42, -10, 1, 0.8), (59, -3, 1, 1), lit=True)
    else:                                                # 불꽃 결이 물결치는 넓은 날, 금 날개 가드
        plate(a, [(18, -3.4), (25, -5.4), (24, -6.6), (33, -5.2), (32, -7.4), (43, -5.2), (42, -7), (52, -3), (59, 0.4), (50, 3), (49, 5), (41, 4.4), (40, 6.6), (32, 4.6), (30, 6.4), (24, 4.4), (18, 3.4)], FIRE, 1.2, (0.12, 0.7), 0.35)
        plate(a, sym((18, 1.3), (44, 1.3), (50, 0)), NIGHT, 1.7, (0.2, 0.6), 0.2)
        line(a, [(20, 0), (46, 0)], GOLD, 0.8, 0.55)
        grip(a, tier, 4, 15)
        both(lambda s: (horn(a, lambda t: (16.5 + 10 * t ** 2.2, s * (1.5 + 9.5 * math.sin(t * 1.75))), 2.3, 0.8, GOLD, 2.1),
                        shard(a, 16, 4 * s, 128 * s, 6, 1.7, GOLD, 1.5)))
        gem(a, 17, 0, 2.2, TEAL, GOLD, 3)
        bits(a, FIRE, (56, 6, 1, 0.8), (51, -9, 2, 0.7), (45, 9, 2, 0.6), (38, -10, 1, 0.9), (60, -2, 1, 1), lit=True)


# ── 대검 ──

def greatsword(a, tier):
    if tier == "novice":                                 # 통짜 쇠 대검
        plate(a, [(19, -4.2), (50, -5.2), (61, 1), (52, 4.4), (19, 4.4)], STEEL, 1.2, (0.25, 0.6), 0.35)
        plate(a, [(24, -1.3), (48, -1.3), (50, 0.4), (48, 1.3), (24, 1.3)], WOOD, 1.5, (0.4, 0.6), 0.2, False)
        for u in (28, 36, 44): ball(a, u, 0, 0.8, STEEL, 1.9)
        grip(a, tier, 3, 16, 1.7)
        plate(a, sym((20.5, 0), (20.5, 7), (18, 8.6), (16, 6), (16, 0)), WOOD, 2.3, (0.45, 0.7), 0.25, False)
        both(lambda s: ball(a, 18.4, 7 * s, 1.9, STEEL, 2.5))
        shard(a, 19, -4, -38, 8, 1.9, LEAF, 1); shard(a, 19, -5, -80, 6, 1.6, LEAF, 1); ball(a, 18.4, 0, 1.9, RED, 2.8)
    elif tier == "ash":                                  # 톱날 석판, 가운데 큰 눈
        plate(a, [(19 + (u - 19) * 1.13, v * 0.88) for u, v in [(19, -5), (24, -8), (25, -5.4), (31, -9), (32, -6), (39, -9.6), (40, -6.4), (49, -8), (55, -2), (52, 0), (54, 4), (47, 6), (46, 8.6), (39, 6), (38, 8.8), (31, 5.8), (30, 8), (24, 5), (19, 5)]], COAL, 1.3, (0.05, 0.45), 0.45)
        line(a, [(20, 0), (28, 0)], HOT, 0.7, 0.8); line(a, [(38, 0), (44, 0.6), (50, -1)], HOT, 0.8, 0.8)
        both(lambda s: (line(a, [(33, 0), (38, 4.4 * s)], HOT, 0.55, 0.6), line(a, [(33, 0), (27, 3.6 * s)], HOT, 0.45, 0.6), line(a, [(42, 0), (46, 3.6 * s)], HOT, 0.5, 0.6)))
        gem(a, 33, 0, 2.2, EYE, BONE, 2.3)
        grip(a, tier, 3, 16, 1.7)
        both(lambda s: (horn(a, lambda t: (17.5 + 9 * t ** 2, s * (2 + 9 * math.sin(t * 1.8))), 2.4, 0.9, BONE, 2.3), shard(a, 17, 3 * s, 118 * s, 7, 1.8, BONE, 1.6)))
        ball(a, 17.6, 0, 2.6, COAL, 2.9)
        bits(a, HOT, (58, 2, 1, 0.8), (52, 9, 2, 0.5), (44, 12, 1, 0.7), (56, -7, 2, 0.6), (34, -13, 1, 0.5), lit=True)
    elif tier == "frost":                                # 빙하 덩어리 날
        both(lambda s: [shard(a, u, 3.4 * s, 26 * s, n, 3, ICE, 0.9, (0.2, 0.85)) for u, n in ((22, 15), (32, 14), (41, 11))])
        plate(a, sym((20, 4), (29, 5.4), (46, 5), (60, 0)), ICE, 1.5, (0.08, 0.66), 0.42)
        plate(a, sym((22, 0.5), (30, 2), (46, 1.6), (54, 0)), ICE, 1.9, (0.6, 1), 0.1, lit=True)
        grip(a, tier, 6, 17, 1.7)
        both(lambda s: (shard(a, 18.5, 1.5 * s, 58 * s, 15, 3, SILVER, 2.1, (0.3, 1)), shard(a, 18, 1.5 * s, 92 * s, 11, 2.4, ICE, 1.7), shard(a, 17.5, 1.5 * s, 128 * s, 7, 1.8, SILVER, 1.4)))
        gem(a, 19, 0, 2.5, SUN, SILVER, 3.1)
        bits(a, ICE, (58, 6, 2, 0.8), (54, -9, 2, 0.6), (48, 12, 1, 1), (60, -4, 1, 1), (40, -14, 1, 0.9), lit=True)
    else:                                                # 붉은 판날, 검은 등, 길게 난 홈
        plate(a, [(20, -5), (26, -8), (47, -9.4), (60, -2), (56, 1), (52, 0.6), (50, 4), (44, 3.4), (42, 6.6), (35, 5), (33, 7.6), (27, 5.4), (20, 5)], FIRE, 1.4, (0.1, 0.62), 0.4)
        plate(a, [(20, 1), (46, 1), (50, 3), (44, 3.4), (42, 6.6), (35, 5), (33, 7.6), (27, 5.4), (20, 5)], NIGHT, 1.7, (0.25, 0.7), 0.3)
        for u0, u1, v in ((28, 38, -4.2), (41, 48, -4.2), (31, 45, -1.6)): line(a, [(u0, v), (u1, v)], GOLD, 0.85, 0.6)
        grip(a, tier, 3, 16, 1.7)
        both(lambda s: (horn(a, lambda t: (18.5 + 12 * t ** 2.2, s * (2 + 10.5 * math.sin(t * 1.75))), 2.8, 0.9, GOLD, 2.6),
                        horn(a, lambda t: (17 - 7 * t ** 1.4, s * (2 + 6 * t)), 1.9, 0.7, GOLD, 1.8)))
        plate(a, sym((23.5, 0), (21, 3.6), (17, 3.6), (14.5, 0)), NIGHT, 2.9, (0.4, 0.6), 0.3, False)
        gem(a, 19, 0, 2.6, TEAL, GOLD, 3.5)
        bits(a, FIRE, (57, 5, 2, 0.8), (50, 9, 2, 0.65), (43, 11, 1, 0.9), (56, -8, 1, 1), (38, -13, 2, 0.6), lit=True)


# ── 단검 ──

def dagger(a, tier):
    if tier == "novice":
        plate(a, [(17, -2.4), (31, -2.8), (38, 1), (30, 2.4), (17, 2.4)], STEEL, 0.9, (0.3, 0.65))
        grip(a, tier, 5, 14, 1.4)
        plate(a, sym((17.5, 0), (17.5, 4.4), (14.8, 4.4), (14.8, 0)), WOOD, 1.8, (0.5, 0.7), 0.25, False)
        shard(a, 16, 3, 70, 6, 1.6, LEAF, 0.9)
    elif tier == "ash":                                  # 낫처럼 휜 칼
        horn(a, lambda t: (17 + 25 * t - 3 * t ** 3, 1 - 10 * t ** 2.2), 3.2, 0.8, COAL, 1.1, (0.2, 0.75))
        horn(a, lambda t: (17 + 24 * t - 3 * t ** 3, 0.4 - 9.4 * t ** 2.1), 0.9, 0.5, HOT, 1.6, (0.8, 0.4), True)
        for u, v in ((24, 3), (30, 1.4)): shard(a, u, v, 60, 5, 1.6, COAL, 0.8, (0.3, 0.9))
        grip(a, tier, 5, 14, 1.4)
        both(lambda s: horn(a, lambda t: (15.5 + 4 * t ** 2, s * (1 + 6 * t)), 1.7, 0.7, BONE, 1.7))
        gem(a, 15.6, 0, 1.5, EYE, BONE, 2.3)
        bits(a, HOT, (41, -13, 1, 0.8), (40, -3, 1, 0.5), (34, 5, 1, 0.6), lit=True)
    elif tier == "frost":                                # 얼음 송곳 세 갈래
        both(lambda s: shard(a, 17, 2 * s, 20 * s, 18, 2.2, ICE, 0.8, (0.25, 0.9)))
        plate(a, sym((17, 2.2), (30, 2.6), (44, 0)), ICE, 1.2, (0.12, 0.75), 0.4)
        grip(a, tier, 6, 14, 1.4)
        both(lambda s: shard(a, 15.5, s, 76 * s, 9, 2, SILVER, 1.6, (0.35, 1)))
        gem(a, 16, 0, 1.6, SUN, SILVER, 2.3)
        bits(a, ICE, (42, 5, 1, 1), (38, -9, 1, 0.8), (45, -3, 1, 0.9), lit=True)
    else:                                                # 갈라진 불꽃 이빨 두 개
        horn(a, lambda t: (17 + 29 * t, -1.2 - 6.4 * math.sin(t * math.pi * 0.95) * (1 - 0.3 * t)), 2.6, 0.7, FIRE, 1.2, (0.15, 1))
        horn(a, lambda t: (17 + 21 * t, 1.2 + 5.6 * math.sin(t * math.pi * 0.95) * (1 - 0.3 * t)), 2.4, 0.7, FIRE, 1.2, (0.15, 1))
        grip(a, tier, 5, 14, 1.4)
        both(lambda s: horn(a, lambda t: (15.5 + 7 * t ** 2.2, s * (1 + 7.5 * math.sin(t * 1.75))), 1.9, 0.7, GOLD, 1.9))
        gem(a, 16.4, 0, 1.8, TEAL, GOLD, 2.6)
        bits(a, FIRE, (30, 0, 2, 0.8), (37, 0, 1, 1), (44, 5, 1, 0.8), (40, -10, 1, 0.7), lit=True)


# ── 창 ──

def shaft(a, tier, top):
    ramp, wrap, ring = {"novice": (WOOD, RED, STEEL), "ash": (SOOT, BONE, BONE), "frost": (NAVY, SILVER, SILVER), "lord": (NIGHT, GOLD, GOLD)}[tier]
    rod(a, 2, top, 1.3, ramp)
    rod(a, 20, 28, 1.5, ramp, wrap, 3.4)
    if tier == "novice": band(a, 2.5, 1.9, ring, 1.9, 2.6)
    else:
        for u in (10, 18.6, 29.4): band(a, u, 2, ring, 2)
        if tier == "frost": shard(a, 5, 0, 180, 5, 1.9, ICE, 1.9)
        else: shard(a, 5, 0, 180, 5, 1.9, ring, 1.9)


def spear(a, tier):
    shaft(a, tier, 46 if tier == "novice" else 43)
    if tier == "novice":
        plate(a, sym((46, 1.4), (50, 3.6), (60, 0)), STEEL, 1.1, (0.3, 0.7))
        band(a, 45.5, 2.4, WOOD, 2.2, 2.6)
        shard(a, 45, 1, 140, 9, 1.7, RED, 0.9); shard(a, 45, -1, 215, 7, 1.5, RED, 0.9); shard(a, 44, -1.4, -62, 6, 1.6, LEAF, 0.9)
    elif tier == "ash":                                  # 뼈 갈고리와 숯 창날
        plate(a, [(44, -2.4), (48, -4.8), (50, -3), (53, -4), (61, 0), (54, 3), (52, 2.2), (49, 4.6), (44, 2.4)], COAL, 1.2, (0.1, 0.6), 0.45)
        line(a, [(45, 0), (57, 0)], HOT, 0.75, 0.8)
        horn(a, lambda t: (43 + 5 * math.sin(t * 3) - 5 * t, -2 - 9 * t), 2.2, 0.8, BONE, 1.8)
        horn(a, lambda t: (43 + 6 * t ** 1.6, 2 + 6 * t), 2, 0.8, BONE, 1.8)
        gem(a, 43, 0, 1.8, EYE, BONE, 2.6)
        bits(a, HOT, (59, 4, 1, 0.8), (55, -7, 2, 0.5), (52, 8, 1, 0.7), lit=True)
    elif tier == "frost":                                # 얼음 삼지창
        both(lambda s: (horn(a, lambda t: (43 + 5 * t ** 2.4, s * 6 * math.sin(t * 1.57)), 1.7, 1.5, SILVER, 1.7), plate(a, [(46, 4.4 * s), (46, 7.6 * s), (50, 7.8 * s), (57, 5.6 * s), (50, 4.6 * s)], ICE, 1, (0.2, 0.8), 0.4)))
        plate(a, sym((44, 1.4), (50, 2.6), (62, 0)), ICE, 1.3, (0.15, 0.8), 0.4)
        both(lambda s: shard(a, 42, s, 125 * s, 7, 1.8, ICE, 1.3))
        gem(a, 43, 0, 1.8, SUN, SILVER, 2.5)
        bits(a, ICE, (55, 10, 1, 1), (49, -11, 2, 0.7), (60, -5, 1, 0.9), (44, 9, 1, 0.8), lit=True)
    else:                                                # 불꽃 날개를 편 창
        both(lambda s: [shard(a, u, 2 * s, g * s, n, 2.2, FIRE, 1, (0.15, 0.95)) for u, g, n in ((44, 40, 14), (43, 66, 12), (42, 95, 9))])
        plate(a, sym((45, 2), (50, 3.4), (62, 0)), FIRE, 1.4, (0.3, 0.85), 0.35)
        line(a, [(46, 0), (57, 0)], GOLD, 0.95, 0.7)
        both(lambda s: horn(a, lambda t: (42.5 + 4 * t ** 2, s * (1 + 5.6 * t)), 1.8, 0.8, GOLD, 2))
        gem(a, 43, 0, 2, TEAL, GOLD, 2.9)
        bits(a, FIRE, (58, 6, 1, 0.9), (53, -11, 2, 0.7), (57, -6, 1, 1), (46, 13, 1, 0.8), lit=True)


# ── 도끼 (날은 왼쪽 위) ──

def axe(a, tier):
    ramp, wrap, ring = {"novice": (WOOD, RED, STEEL), "ash": (SOOT, BONE, BONE), "frost": (NAVY, SILVER, SILVER), "lord": (NIGHT, GOLD, GOLD)}[tier]
    rod(a, 3, 47, 1.5, ramp)
    grip(a, tier, 5, 15, 1.6)
    if tier == "novice":
        plate(a, [(45, 0), (45, -4), (48, -6.4), (52, -7.6), (49, -11.4), (43, -13.4), (36, -13), (29.5, -10), (34, -7.6), (38, -4), (38, 0)], STEEL, 1.4, (0.25, 0.75), 0.35, axis="v")
        plate(a, sym((46.4, 0), (46.4, 2.6), (37, 2.6), (37, 0)), WOOD, 2.2, (0.5, 0.65), 0.2, False)
        both(lambda s: ball(a, 41.5 + 2.4 * s, 0, 0.9, STEEL, 2.8))
        shard(a, 37, 1, 130, 8, 1.8, LEAF, 1); shard(a, 37, -1, 215, 6, 1.6, LEAF, 1)
    elif tier == "ash":                                  # 수염 도끼와 뼈 송곳
        plate(a, [(44, 0), (46, -5), (52, -9), (47, -12), (44, -11), (42.6, -13.6), (36, -13), (35, -11), (28, -12), (24, -8), (31, -6), (37, -2), (38, 0)], COAL, 1.5, (0.05, 0.55), 0.45, axis="v")
        line(a, [(41, -1), (41.6, -5), (39, -8.4)], HOT, 0.75, 0.8); line(a, [(41.6, -5), (46, -8.4)], HOT, 0.6, 0.6); line(a, [(39, -8.4), (32, -9)], HOT, 0.45, 0.6)
        horn(a, lambda t: (41 - 5 * t ** 2, 2 + 11 * t), 2.6, 0.8, BONE, 2)
        horn(a, lambda t: (45 + 8 * t, 0), 2.1, 0.8, BONE, 2)
        gem(a, 41, 0, 2.3, EYE, BONE, 3)
        bits(a, HOT, (52, -4, 1, 0.7), (30, -15, 2, 0.5), (47, -15, 1, 0.8), (25, -12, 1, 0.6), lit=True)
    elif tier == "frost":                                # 결정이 부챗살로 퍼진 양날
        for s, k in ((-1, 1), (1, 0.75)):
            for g, n in ((44, 13), (68, 14.5), (92, 15.5), (116, 14.5)): shard(a, 41, 1.5 * s, g * s, n * k, 3.2 * k + 0.5, ICE, 1.1, (0.15, 1))
            plate(a, [(46, s), (49, 7 * s * k), (42, 9.6 * s * k), (34, 7 * s * k), (37, s)], ICE, 1.6, (0.08, 0.5), 0.45, axis="v")
        shard(a, 45, 0, 0, 13, 2.4, SILVER, 1.7, (0.35, 1))
        gem(a, 41.5, 0, 2.5, SUN, SILVER, 3)
        bits(a, ICE, (53, -9, 1, 1), (31, -14, 2, 0.7), (52, 9, 2, 0.8), (30, 12, 1, 0.9), (57, -4, 1, 0.9), lit=True)
    else:                                                # 불타는 초승달 두 장
        for s, k in ((-1, 1), (1, 0.8)):
            plate(a, [(45, s), (46, 5 * s * k), (51, 7 * s * k), (48, 11.4 * s * k), (41, 13.6 * s * k), (34, 12.6 * s * k), (28, 7 * s * k), (36, 6 * s * k), (38, s)], FIRE, 1.4, (0.1, 0.85), 0.3, axis="v")
            plate(a, [(44.6, s), (45, 4.6 * s * k), (42, 7.6 * s * k), (38, 5 * s * k), (38, s)], NIGHT, 1.9, (0.3, 0.6), 0.3, axis="v")
            line(a, [(41.5, 2 * s), (41.6, 6 * s * k)], GOLD, 0.85, 0.65)
            horn(a, lambda t: (46 + 9 * t, s * (1 + 5 * math.sin(t * 2.6))), 1.8, 0.8, GOLD, 1.8)
        gem(a, 41.5, 0, 2.7, TEAL, GOLD, 3.4)
        band(a, 34, 2.4, GOLD, 2.4)
        bits(a, FIRE, (31, -14, 2, 0.7), (52, -12, 1, 0.9), (30, 12, 1, 0.8), (54, 11, 2, 0.8), (25, -9, 1, 0.6), lit=True)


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
        both(lambda s: (horn(a, lambda t: (42 + 17 * t, s * (1.5 + 8 * math.sin(t * 2.75))), 2.2, 0.8, BONE, 2.3), shard(a, 42, 2 * s, 100 * s, 7, 1.9, BONE, 1.7)))
        gem(a, 42, 0, 1.8, EYE, BONE, 2.8)
        bits(a, HOT, (59, 0, 2, 0.7), (56, 9, 1, 0.6), (48, -13, 1, 0.8), (57, -8, 1, 0.9), lit=True)
    elif tier == "frost":                                # 눈꽃 고리 속 떠 있는 결정
        for k in range(8):
            r = math.radians(k * 45)
            if k != 4: shard(a, 44 + 6.6 * math.cos(r), 6.6 * math.sin(r), k * 45, 6.5 if k % 2 == 0 else 4.5, 1.9, ICE, 1.1, (0.35, 1))
        q = np.hypot(a.u - 44, a.v)
        a.paint((q >= 5.8) & (q <= 7.3), SILVER, 0.6 - 0.05 * a.v, 1.6)
        shard(a, 39.4, 0, 0, 9.4, 2.5, ICE, 2.2, (0.5, 1), True)
        both(lambda s: shard(a, 35, s, 60 * s, 9, 2, SILVER, 1.7, (0.35, 1)))
        gem(a, 36, 0, 1.8, SUN, SILVER, 2.5)
        bits(a, ICE, (57, 5, 1, 1), (40, 14, 2, 0.8), (38, -14, 1, 0.9), (56, -6, 1, 1), lit=True)
    else:                                                # 태양 고리와 금 뿔
        for k in range(9):
            r = math.radians(-120 + k * 30)
            shard(a, 44 + 6 * math.cos(r), 6 * math.sin(r), -120 + k * 30, 7.5 if k % 2 == 0 else 5.5, 2.1, FIRE, 1.1, (0.25, 1))
        q = np.hypot(a.u - 44, a.v)
        a.paint(q <= 5, NIGHT, 0.4, 0.75)
        a.paint((q >= 5.2) & (q <= 6.9), GOLD, 0.6 - 0.07 * a.v, 1.9)
        ball(a, 44, 0, 3.3, FIRE, 3, True); a.paint(np.hypot(a.u - 44, a.v + 0.6) < 1.7, GOLD, 0.95, 3.2, True)
        both(lambda s: horn(a, lambda t: (36 + 14 * t ** 1.5, s * (1.5 + 11 * math.sin(t * 1.9))), 2.1, 0.8, GOLD, 2.1))
        gem(a, 36, 0, 2, TEAL, GOLD, 3)
        bits(a, FIRE, (59, 2, 1, 1), (50, -14, 2, 0.8), (38, 15, 1, 0.9), lit=True)


# ── 활 (왼쪽 위를 겨눈다) ──

BOW_U, BOW_V = 30, -7                                    # 줌통 자리

def bow(a, tier, pull=0):
    half, bend = {"novice": 21, "ash": 22, "frost": 23, "lord": 24}[tier] - pull * 0.9, 8 + pull * 0.8
    limb = lambda t, s: (BOW_U + s * half * t, BOW_V + bend * t ** 1.8 - 3.2 * max(0, t - 0.8) / 0.2)
    tip = limb(0.86, 1)[1] + 0.6
    nock = tip + (0, 5, 9, 13)[pull]
    string, t = {"novice": (STEEL, 0.75), "ash": (HOT, 0.7), "frost": (ICE, 0.8), "lord": (GOLD, 0.8)}[tier]
    for s in (-1, 1):                                    # 시위
        for q in np.linspace(0, 1, 90):
            u, v = BOW_U + s * half * 0.86 * (1 - q), tip + (nock - tip) * q
            x, y = int((u + v) / R2), int((u - v) / R2)
            m = np.zeros((N, N), bool); m[y, x] = True
            a.paint(m, string, t, 0.25, tier != "novice")
    if pull:                                             # 화살: 축을 v 방향으로 긋는다
        m = (np.abs(a.u - BOW_U) <= 0.75) & (a.v <= nock) & (a.v >= nock - 23)
        a.paint(m, WOOD if tier == "novice" else SOOT if tier == "ash" else NAVY if tier == "frost" else NIGHT, 0.6, 0.6)
        both(lambda s: shard(a, BOW_U, nock - 0.5, -90 + s * 28, 5, 1.2, {"novice": RED, "ash": BONE, "frost": SILVER, "lord": GOLD}[tier], 0.5))
        shard(a, BOW_U, nock - 21, -90, 6, 2, {"novice": STEEL, "ash": HOT, "frost": ICE, "lord": FIRE}[tier], 0.9)
    for s in (-1, 1):
        L = lambda t: limb(t, s)
        if tier == "novice":
            horn(a, L, 2.1, 1, WOOD, 1.7, (0.45, 0.7))
            for t in (0.36, 0.66): ball(a, *L(t), 1.8, RED, 1.7)
            shard(a, *L(0.3), -90 + s * 40, 6, 1.6, LEAF, 0.9)
        elif tier == "ash":
            for t, n in ((0.3, 8), (0.52, 8), (0.72, 6)): shard(a, *L(t), -90 + s * 48, n, 2, COAL, 1, (0.25, 0.95))
            horn(a, L, 2.5, 1.1, COAL, 1.7, (0.3, 0.6))
            horn(a, lambda t: L(0.12 + 0.62 * t), 0.8, 0.6, HOT, 2.2, (0.8, 0.5), True)
            horn(a, lambda t: (L(0.8)[0] + s * 6 * t, L(0.8)[1] - 6 * t ** 1.6), 1.9, 0.8, BONE, 1.6)
        elif tier == "frost":
            for t, n in ((0.2, 10), (0.4, 12), (0.6, 11), (0.78, 8)): shard(a, *L(t), -90 + s * 52, n, 2.3, ICE, 1, (0.2, 1))
            horn(a, L, 2.1, 1, SILVER, 1.7, (0.4, 0.9))
            shard(a, *L(0.92), 0 if s > 0 else 180, 6, 1.7, ICE, 1.1)
            ball(a, *L(0.5), 1.6, SUN, 2.2, True)
        else:
            for t, n in ((0.26, 10), (0.46, 11), (0.66, 10), (0.84, 7)): shard(a, *L(t), -90 + s * 44, n, 2.4, FIRE, 1, (0.2, 1))
            horn(a, L, 2.5, 1.1, GOLD, 2, (0.4, 0.8))
            for t in (0.34, 0.62): gem(a, *L(t), 0.9, TEAL, GOLD, 2.4)
            horn(a, lambda t: (L(0.9)[0] + s * 3 * t, L(0.9)[1] - 6 * t), 1.6, 0.8, GOLD, 1.6)
    m = (np.abs(a.u - BOW_U) <= 4) & (np.abs(a.v - BOW_V) <= 1.8)
    ramp, wrap = {"novice": (WOOD, RED), "ash": (SOOT, BONE), "frost": (NAVY, SILVER), "lord": (NIGHT, GOLD)}[tier]
    a.paint(m, ramp, 0.5 - 0.2 * (a.v - BOW_V), 1.8)
    a.paint(m & (a.u % 3.2 < 1.3), wrap, 0.6 - 0.15 * (a.v - BOW_V), 2)
    if tier != "novice": gem(a, BOW_U, BOW_V, 1.6, {"ash": EYE, "frost": SUN, "lord": TEAL}[tier], {"ash": BONE, "frost": SILVER, "lord": GOLD}[tier], 2.6)
    if tier != "novice" and not pull:
        bits(a, {"ash": HOT, "frost": ICE, "lord": FIRE}[tier], (36, -17, 1, 0.8), (22, -17, 2, 0.6), (46, -12, 1, 0.9), (12, -11, 1, 0.8), lit=True)


# ── 모델로 ──

#        그리기, 잡는 자리(u, v), 3인칭·1인칭 배율
KINDS = {"sword": (sword, (10, 0), 0.72, 0.5), "greatsword": (greatsword, (10, 0), 0.82, 0.55), "dagger": (dagger, (10, 0), 0.72, 0.54),
         "spear": (spear, (24, 0), 0.86, 0.54), "axe": (axe, (10, 0), 0.76, 0.52), "staff": (staff, (24, 0), 0.8, 0.52),
         "bow": (bow, (BOW_U, BOW_V), 0.74, 0.55)}


def rects(a):
    """두께와 빛이 같은 칸을 큰 직사각형부터 묶는다"""
    key, left = a.h * 100 + a.lit, a.h > 0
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


def elements(a, mid):
    """mid: 모델 가운데(8, 8)에 놓을 그림 좌표"""
    out = []
    uv = lambda *q: [round(n * 16 / TEX, 4) for n in q]
    for x0, y0, x1, y1 in rects(a):
        h, lit = a.h[y0, x0], a.lit[y0, x0]
        shut = lambda ys, xs: bool((a.h[ys, xs] >= h).all())            # 옆 칸이 더 두꺼우면 안 보이는 면
        t, b = TEX - y1, TEX - y0
        f = {"south": uv(x0, t, x1, b), "north": uv(x1, t, x0, b)}
        if x0 == 0 or not shut(slice(y0, y1), x0 - 1): f["west"] = uv(x0, t, x0 + 1, b)
        if x1 == N or not shut(slice(y0, y1), x1): f["east"] = uv(x1 - 1, t, x1, b)
        if y1 == N or not shut(y1, slice(x0, x1)): f["up"] = uv(x0, t, x1, t + 1)
        if y0 == 0 or not shut(y0 - 1, slice(x0, x1)): f["down"] = uv(x0, b - 1, x1, b)
        c = lambda x, y, z: [round(8 + (x - mid[0]) * PX, 3), round(8 + (y - mid[1]) * PX, 3), round(8 + z * PX, 3)]
        e = {"from": c(x0, y0, -h), "to": c(x1, y1, h), "faces": {k: {"uv": q, "texture": "#glow" if lit else "#main"} for k, q in f.items()}}
        if lit: e.update(light_emission=15, shade=False)
        out.append(e)
    return out


def textures(a):
    """main 은 정지 그림, glow 는 밝은 띠가 끝으로 흐르는 FRAMES 장"""
    main, glow = np.zeros((TEX, TEX, 4), np.uint8), np.zeros((TEX * FRAMES, TEX, 4), np.uint8)
    on = a.h > 0
    pic = np.dstack([a.rgb, on * 255]).astype(np.uint8)
    main[TEX - N:, :N] = pic[::-1]
    for f in range(FRAMES):
        w = 0.5 + 0.5 * np.cos(2 * np.pi * (a.u / 22 - f / FRAMES))
        p = pic.copy()
        p[..., :3] = np.clip(a.rgb * (1 + 0.3 * w ** 3)[..., None] + (24 * w ** 3)[..., None], 0, 255)
        glow[f * TEX + TEX - N:(f + 1) * TEX, :N] = p[::-1]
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
    KINDS[kind][0](a, tier, *([pull] if pull else []))
    if pull: KINDS[kind][0](rest, tier)                  # 당기는 동안 흔들리지 않게 가운데는 안 당긴 활에 맞춘다
    ys, xs = np.nonzero((rest if pull else a).h)
    lo, hi = np.array([xs.min(), ys.min()]), np.array([xs.max(), ys.max()]) + 1
    mid, size = (lo + hi) / 2, float(max(hi - lo)) * PX
    els = elements(a, mid)
    coords = [n for e in els for n in e["from"] + e["to"]]
    assert -16 <= min(coords) and max(coords) <= 32, f"{name}: 큐브가 허용 범위(-16~32)를 벗어남"
    main, glow = textures(a)
    tex = gs.PACK / "textures/item/weapon"
    model = {"credit": f"정현공책RPG {name}", "texture_size": [TEX, TEX], "gui_light": "front",
             "textures": {"main": f"jhrpg:item/weapon/{name}", "particle": f"jhrpg:item/weapon/{name}"},
             "elements": els, "display": display(kind, mid, size)}
    main.save(tex / f"{name}.png")
    if a.lit[a.h > 0].any():
        model["textures"]["glow"] = f"jhrpg:item/weapon/{name}_glow"
        glow.save(tex / f"{name}_glow.png")
        (tex / f"{name}_glow.png.mcmeta").write_text(json.dumps({"animation": {"width": TEX, "height": TEX, "frametime": 3, "interpolate": True}}), encoding="utf-8")
    write(f"models/item/weapon/{name}.json", model)
    m = lambda t: {"type": "minecraft:model", "model": f"jhrpg:item/weapon/{t}"}
    if kind != "bow": write(f"items/weapon/{name}.json", {"model": m(name)})
    elif not pull: write(f"items/weapon/{name}.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:using_item", "on_false": m(name),
        "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_duration", "scale": 0.05,
                    "entries": [{"threshold": 0.65, "model": m(f"{name}_pulling_1")}, {"threshold": 0.9, "model": m(f"{name}_pulling_2")}],
                    "fallback": m(f"{name}_pulling_0")}}})
    qs, bg, z = list(gs.quads(model, main, glow.crop((0, 0, TEX, TEX)))), (152, 156, 162), np.zeros(3)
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
    jobs = [(k, t, p) for k in kinds for t in TIERS for p in (range(4) if k == "bow" else (0,))]
    with ProcessPoolExecutor(6) as ex: done = {j: rest for j, *rest in ex.map(make, jobs)}
    sheet, hold = Image.new("RGB", (4 * 760, len(kinds) * 400)), Image.new("RGB", (4 * 420, len(kinds) * 400))
    for y, k in enumerate(kinds):
        for x, t in enumerate(TIERS):
            for n, v in enumerate(done[k, t, 0][0]): sheet.paste(v, (x * 760 + n * 400, y * 400))
            hold.paste(done[k, t, 3 if k == "bow" else 0][1], (x * 420, y * 400))
    sheet.save(gs.ROOT / "build/weapons3d.png"); hold.save(gs.ROOT / "build/weapons3d_hold.png")
    print(f"모델 {len(jobs)}개, 큐브 {min(d[2] for d in done.values())}~{max(d[2] for d in done.values())}개 -> build/weapons3d.png")


if __name__ == "__main__":
    main()
