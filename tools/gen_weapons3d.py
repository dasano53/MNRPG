"""정현공책RPG 3D 무기: 7종 × 4등급. 등급마다 실루엣이 다르다. 결과는 packs/rpg 의 weapon/<종류>[_<등급>]

사용법 (MNSEVER 폴더에서):  python tools/gen_weapons3d.py [종류 ...]
미리보기: build/weapons3d.png (줄 = 무기, 칸 = 등급마다 정면·비스듬히), build/weapons3d_hold.png (손에 든 모습)

gen_greatsword.py 의 방식(설계도 한 칸 = 0.4 단위, 칸마다 색과 반두께)을 그대로 쓴다. 군주 대검은 그 파일의 '잿불'.
좌표: x 는 자루 중심에서의 거리, y 는 아래(0)에서 위(120). 두 번째 판(b)은 90도 돌려 세워 두께감을 준다.
"""
import json, math, random, sys
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from PIL import Image, ImageDraw
from scipy.ndimage import distance_transform_edt
import gen_greatsword as gs

W, H, CX = gs.W, gs.H, gs.CX
TIERS = ["novice", "ash", "frost", "lord"]              # gear.yml 의 weapon-tiers. 첫 등급은 이름에 등급을 붙이지 않는다


def ramp(*stops, n=8):
    """색 몇 개를 어두움 → 밝음 n 단계로 잇는다"""
    s = np.array(stops, float)
    return [tuple(int(round(np.interp(i / (n - 1) * (len(s) - 1), range(len(s)), s[:, c]))) for c in range(3)) for i in range(n)]


IRON = ramp((40, 44, 54), (96, 106, 120), (164, 174, 184), (238, 244, 246))
WOOD = ramp((38, 22, 16), (86, 54, 32), (134, 90, 52), (184, 136, 84))
TAN = ramp((44, 26, 20), (98, 60, 38), (156, 108, 70), n=6)
STONE = ramp((18, 16, 24), (50, 46, 60), (98, 92, 110), (196, 190, 206))
COPPER = ramp((38, 18, 20), (104, 48, 36), (170, 92, 58), (232, 166, 116))
SOOT = ramp((14, 12, 18), (40, 32, 40), (84, 66, 72), n=6)
ICE = ramp((26, 58, 122), (60, 128, 200), (134, 206, 244), (240, 254, 255))
SILVER = ramp((44, 56, 96), (108, 130, 178), (184, 204, 232), (250, 253, 255))
NAVY = ramp((16, 20, 48), (40, 54, 108), (86, 108, 172), n=6)
BLACK, GOLD, HIDE = gs.STEEL, ramp(*gs.BRASS), gs.LEATHER
GLOW = {"novice": [(40, 70, 120), (56, 108, 170), (80, 150, 210), (120, 190, 236), (176, 224, 250), (236, 250, 255)],
        "ash": [(74, 24, 22), (122, 40, 26), (176, 66, 32), (220, 104, 48), (244, 156, 86), (255, 214, 156)],
        "frost": [(20, 84, 186), (32, 134, 226), (66, 186, 250), (128, 224, 255), (196, 246, 255), (250, 255, 255)],
        "lord": gs.EMBER}
METAL = {"novice": IRON, "ash": STONE, "frost": ICE, "lord": BLACK}
TRIM = {"novice": IRON, "ash": COPPER, "frost": SILVER, "lord": GOLD}
SHAFT = {"novice": WOOD, "ash": SOOT, "frost": NAVY, "lord": HIDE}
WRAP = {"novice": TAN, "ash": SOOT, "frost": NAVY, "lord": HIDE}


# ── 붓 ──

def sym(*right):
    """오른쪽 윤곽(위 → 아래)을 거울로 이어 닫는다"""
    return list(right) + [(-x, y) for x, y in reversed(right)]


def mask(pts):
    k = 4
    im = Image.new("L", (W * k, H * k))
    ImageDraw.Draw(im).polygon([((x + CX) * k, y * k) for x, y in pts], fill=255)
    return np.asarray(im, float).reshape(H, k, W, k).mean((1, 3)) > 127


def plate(a, pts, rp, h=0.8, bevel=3, trim=None, sharp=True, noise=True, body=1.5):
    """윤곽을 채운 판. 가장자리로 갈수록 얇고 밝다. trim: 경사면 안쪽의 상감 선"""
    m = mask(pts)
    d = distance_transform_edt(np.pad(m, 1))[1:-1, 1:-1]
    gy, gx = np.gradient(d)
    n = len(rp) - 1
    for y, ix in zip(*np.nonzero(m)):
        light = (0.62 * gx[y, ix] - 0.78 * gy[y, ix]) if d[y, ix] < bevel + 1 else 0      # 왼쪽 위에서 오는 빛
        q = d[y, ix]
        if q <= 1: t, th = (0.8 + 0.16 * light if sharp else 0.5 + 0.3 * light), (0.22 if sharp else 0.6)
        elif q <= bevel: t, th = 0.52 + 0.2 * light, (0.45 if sharp else 0.85)
        elif trim and q <= bevel + 1.05:
            a.put(ix, y, trim, (0.62 + 0.2 * light) * (len(trim) - 1), h * 0.82)
            continue
        else:
            r = random.Random(int(ix * 7919 + y * 104729)).random() if noise else 0.5
            t, th = body / 7 + 0.05 * ((ix < CX) - 0.5) + (0.1 if r > 0.88 else -0.08 if r < 0.1 else 0), 1
        a.put(ix, y, rp, t * n, round(h * th, 2))


def shard(a, x, y, ang, length, width, rp, h=0.7, glow=False):
    """긴 마름모 결정. 가운데 모서리를 경계로 한쪽은 밝고 한쪽은 어둡다. ang: 위쪽이 0, 오른쪽이 +"""
    dx, dy = math.sin(math.radians(ang)), math.cos(math.radians(ang))
    for iy in range(H):
        for ix in range(W):
            px, py = ix + 0.5 - CX - x, iy + 0.5 - y
            u, v = px * dx + py * dy, px * dy - py * dx
            if not 0 <= u <= length: continue
            w = width * (u / (length * 0.28) if u < length * 0.28 else (length - u) / (length * 0.72)) + 0.25
            if abs(v) > w: continue
            f = (0.78 if v * dy + u * 0 < 0 else 0.42) + 0.2 * u / length + (0.14 if abs(v) < 0.5 else 0)
            hh = round(h * (1 if abs(v) < w * 0.5 else 0.6), 2)
            if glow: a.put(ix, iy, gs.EMBER, f * 5, hh, min(1, f))
            else: a.put(ix, iy, rp, f * (len(rp) - 1), hh)


def curve(f, n=60): return [f(i / (n - 1)) for i in range(n)]


def horn(a, f, r0, r1, rp, h0, h1=0.35):
    gs.stroke(a, curve(f), r0, r1, [rp[round(i * (len(rp) - 1) / 6)] for i in range(7)], h0, h1)


def flame(a, f, r0, h=0.5, g0=1.0, g1=0.25):
    """빛나는 혀: 뿌리가 밝고 끝이 붉다"""
    for t in np.linspace(0, 1, 80):
        x, y = f(t)
        r = r0 * (1 - t) ** 0.8 + 0.3
        for iy in range(int(y - r), int(y + r) + 1):
            for ix in range(int(CX + x - r), int(CX + x + r) + 1):
                if math.hypot(ix + 0.5 - CX - x, iy + 0.5 - y) <= r and 0 <= ix < W and 0 <= iy < H:
                    g = g0 + (g1 - g0) * t
                    a.put(ix, iy, gs.EMBER, g * 5, h, g)


def vein(a, pts, g=0.9, fade=0.4, width=1):
    """판에 얕게 파인 빛나는 금. 이미 두꺼운 칸에만 새긴다"""
    n = len(pts) - 1
    for k, ((x0, y0), (x1, y1)) in enumerate(zip(pts, pts[1:])):
        for t in np.linspace(0, 1, int(max(abs(x1 - x0), abs(y1 - y0)) * 2) + 1):
            for w in range(width):
                ix, iy = int(math.floor(CX + x0 + (x1 - x0) * t - width / 2 + w + 0.5)), int(y0 + (y1 - y0) * t)
                if 0 <= ix < W and 0 <= iy < H and a.h[iy, ix] >= 0.4:
                    q = g - fade * (k + t) / n
                    a.put(ix, iy, gs.EMBER, q * 5, max(0.3, round(a.h[iy, ix] - 0.12, 2)), q)


def rod(a, y0, y1, r, rp, h=None, wrap=0, bow=lambda y: 0):
    """둥근 자루. wrap: 비스듬히 감은 끈의 간격"""
    for y in range(y0, y1):
        for ix in range(W):
            x = ix + 0.5 - CX - bow(y)
            if abs(x) > r: continue
            t = 0.5 - 0.3 * x / r
            if wrap: t += -0.3 if (y + ix) % wrap == 0 else 0.14 if (y + ix) % wrap == 1 else 0
            else: t += 0.14 * (random.Random(int(ix * 31 + y // 5)).random() - 0.5)
            a.put(ix, y, rp, t * (len(rp) - 1), (h or r * 0.42) * (1 if abs(x) < r * 0.62 else 0.65))


def ring(a, y, r, rp, h, tall=2):
    for iy in range(y, y + tall):
        for ix in range(W):
            x = ix + 0.5 - CX
            if abs(x) <= r: a.put(ix, iy, rp, (0.55 - 0.25 * x / r + 0.18 * (iy == y + tall - 1)) * (len(rp) - 1), h if abs(x) < r - 1 else h * 0.7)


def ball(a, x, y, r, rp, h, glow=False):
    for iy in range(int(y - r), int(y + r) + 1):
        for ix in range(int(CX + x - r), int(CX + x + r) + 1):
            dx, dy = ix + 0.5 - CX - x, iy + 0.5 - y
            q = math.hypot(dx, dy) / r
            if q > 1: continue
            t = 0.58 + 0.3 * (dy - dx) / r / 1.4 - 0.2 * q * q + (0.3 if math.hypot(dx + r * 0.3, dy - r * 0.35) < r * 0.28 else 0)
            hh = round(h * (1 if q < 0.55 else 0.8 if q < 0.82 else 0.5), 2)
            if glow: a.put(ix, iy, gs.EMBER, t * 5 + 0.8, hh, min(1, t + 0.15))
            else: a.put(ix, iy, rp, t * (len(rp) - 1), hh)


def gem(a, x, y, r, h, rim, rp):
    """마름모 보석과 테"""
    for iy in range(int(y - r * 1.4 - 3), int(y + r * 1.4 + 4)):
        for ix in range(W):
            dx, dy = ix + 0.5 - CX - x, iy + 0.5 - y
            d = abs(dx) + abs(dy) * 0.75
            if d <= r:
                f = 0.55 + (0.28 if dy > 0 else -0.14) + (0.16 if dx < 0 else 0)
                a.put(ix, iy, gs.EMBER, f * 5, h if d < r * 0.6 else h * 0.85, min(1, f))
            elif d <= r + rim: a.put(ix, iy, rp, (0.5 + (0.25 if dy > 0 else -0.15) + (0.12 if dx < 0 else -0.08)) * (len(rp) - 1), h * 0.75)


def handle(a, tier, y0, y1, r=2.4):
    """검·단검·대검 손잡이"""
    rod(a, y0, y1, r, WRAP[tier], wrap=4 if tier == "novice" else 5)
    if tier != "novice":
        for y in (y0, (y0 + y1) // 2, y1 - 2): ring(a, y, r + 0.9, TRIM[tier], 1.15)


# ── 검 ──

def sword(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    if tier == "novice":                                  # 곧은 병사의 검
        plate(a, sym((0, 98), (2.4, 93), (4.2, 85), (4.6, 27), (0, 27)), M, 0.75, 2.4)
        for y in range(32, 80):                           # 피홈
            for ix in (31, 32): a.put(ix, y, M, 1.6 if ix == 31 else 3.4, 0.5)
        handle(a, tier, 9, 25)
        plate(a, sym((0, 29), (11, 29), (12.4, 27), (11, 24.6), (0, 24.6)), M, 1.35, 1.6, sharp=False, body=3.4)
        ball(a, 0, 6.4, 3.4, M, 1.5)
        plate(b, sym((0, 28.6), (3, 28.6), (3, 25), (0, 25)), M, 1.2, 1.4, sharp=False, body=3)
    elif tier == "ash":                                   # 이가 빠지고 금이 간 넓은 검
        left = [(-6, 30), (-6.4, 46), (-4.2, 48), (-6.6, 52), (-6.8, 66), (-3.6, 69), (-6.8, 74), (-6.6, 88), (-3, 99)]
        right = [(1.6, 104), (5.6, 92), (6, 84), (3.8, 81), (6.2, 77), (6.2, 60), (4.4, 58), (6, 54), (6, 30)]
        plate(a, left + right, M, 0.85, 2.6, trim=None)
        vein(a, [(0, 34), (1, 44), (-1.4, 52), (0.8, 62), (-0.6, 74), (1.2, 84), (0.4, 95)], 1, 0.5, 2)
        for s, y in ((-1, 50), (1, 60), (-1, 72), (1, 82)): vein(a, [(0, y), (2.4 * s, y + 3), (4.4 * s, y + 4)], 0.75, 0.4)
        handle(a, tier, 9, 25)
        for s in (-1, 1):
            horn(a, lambda t: (s * (2 + 12 * t), 29 - 8 * t ** 1.7), 3, 1.1, T, 1.4)
            horn(a, lambda t: (s * (3 + 6 * t), 30 + 6 * t), 2, 0.8, M, 1)
        ball(a, 0, 28, 3.6, T, 1.7); ball(a, 0, 28, 2, M, 1.9, True)
        plate(a, sym((0, 9), (3.4, 7), (2.6, 2.4), (0, 1)), T, 1.3, 1.4, sharp=False, body=3)
    elif tier == "frost":                                 # 잎 모양 얼음 날, 양옆에 결정
        for s in (-1, 1):
            for y, n, w in ((40, 20, 3), (54, 19, 2.6), (68, 17, 2.2)): shard(a, s * 3.4, y, s * 27, n, w, M, 0.5)
        plate(a, sym((0, 107), (3, 95), (5.8, 80), (4.6, 58), (3.6, 44), (5.4, 32), (0, 32)), M, 0.85, 2.4, trim=SILVER, body=2.4)
        vein(a, [(0, 36), (0, 98)], 1, 0.2, 2)
        handle(a, tier, 9, 25)
        for s in (-1, 1):
            shard(a, s * 2, 28, s * 68, 17, 3, SILVER, 1.2)
            shard(a, s * 3, 27, s * 112, 11, 2.2, M, 0.9)
            shard(b, s * 1, 28, s * 60, 9, 2, M, 0.8)
        gem(a, 0, 28.5, 3.4, 1.8, 1.4, SILVER)
        shard(a, 0, 9, 180, 9, 2.8, M, 1.2)
    else:                                                 # 물결치는 불꽃 검
        cx = lambda y: 2.3 * math.sin((y - 30) / 7.6) * min(1, (y - 28) / 16)
        hw = lambda y: (5.8 - (y - 30) * 0.022) if y < 90 else 4.5 * max(0, (112 - y) / 22) ** 0.75
        ys = range(30, 113, 2)
        for s in (-1, 1):
            for k, y in enumerate((44, 60, 76, 92)):
                q = s if k % 2 else -s
                flame(a, lambda t: (cx(y) + q * (4 + 5.5 * t), y + 11 * t ** 1.5), 1.7, 0.42, 0.75, 0.15)
        plate(a, [(cx(y) - hw(y), y) for y in ys] + [(cx(y) + hw(y), y) for y in reversed(ys)], M, 0.85, 2.3, trim=GOLD)
        vein(a, [(cx(y), y) for y in range(34, 104, 2)], 1, 0.15, 2)
        handle(a, tier, 9, 25)
        for s in (-1, 1):
            horn(a, lambda t: (s * (3 + 15 * t - 2 * t ** 3), 29 - 3.4 * math.sin(math.pi * t * 0.85) + 14 * t ** 2.3), 3.3, 0.7, T, 1.5)
            horn(a, lambda t: (s * (2 + 8 * t), 27 - 7 * t ** 1.4), 2, 0.6, T, 1)
            horn(b, lambda t: (s * (2 + 6 * t), 27 + 4 * t ** 2), 2, 0.6, T, 0.9)
            horn(a, lambda t: (s * (1 + 4 * math.sin(math.pi * t * 0.75)), 7.4 - 6 * t), 1.6, 0.6, T, 0.9)
        gem(a, 0, 29.5, 3.6, 1.9, 1.6, GOLD); gem(a, 0, 5.4, 1.8, 1.2, 1, GOLD)


# ── 대검 ──

def greatsword(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    if tier == "lord":
        gs.blade(a); gs.cracks(a); gs.hilt(a); gs.cross_guard(b)
        return
    handle(a, tier, 8, 28, 2.7)
    if tier == "novice":                                  # 묵직한 쇠판 대검
        plate(a, sym((0, 116), (4, 112), (7.4, 104), (8, 38), (5, 35), (5, 28), (0, 28)), M, 0.95, 3)
        for y in range(40, 96):
            for ix in (29, 30, 33, 34): a.put(ix, y, M, 1.4 if ix in (29, 33) else 3.6, 0.7)
        plate(a, sym((0, 33), (14, 34), (16.5, 32.5), (15, 29), (0, 28)), M, 1.6, 1.8, sharp=False, body=3.4)
        for s in (-1, 1): ball(a, s * 15.4, 31.4, 2.4, M, 1.6)
        ball(a, 0, 5, 3.8, M, 1.7)
        plate(b, sym((0, 32), (4, 32), (4, 29), (0, 29)), M, 1.3, 1.4, sharp=False, body=3)
    elif tier == "ash":                                   # 끝이 비스듬히 부러진 톱날 대검
        left = [(-8, 34), (-9, 44)] + [q for y in range(46, 98, 13) for q in ((-11.5, y + 9), (-7.6, y + 11))] + [(-9, 108), (-5, 112)]
        right = [(-1, 108), (2, 112), (4, 104), (8, 106), (10, 94), (9.4, 74), (6.6, 71), (10, 66), (9.6, 48), (7, 34)]
        plate(a, left + right, M, 1, 3.2, trim=COPPER)
        vein(a, [(0, 38), (-2, 50), (1.6, 60), (-1, 72), (2, 84), (0, 94), (1, 103)], 1, 0.45, 2)
        for s, y in ((-1, 48), (1, 58), (-1, 70), (1, 82), (-1, 90)): vein(a, [(0, y), (3 * s, y + 4), (3.6 * s, y + 8), (6 * s, y + 10)], 0.8, 0.5)
        for s in (-1, 1):
            horn(a, lambda t: (s * (3 + 15 * t), 33 - 9 * t ** 1.6), 3.8, 1.3, T, 1.7)
            horn(a, lambda t: (s * (5 + 10 * t), 34 + 9 * t ** 1.3), 2.6, 0.9, M, 1.2)
            horn(b, lambda t: (s * (2 + 6 * t), 31 - 4 * t), 2.2, 0.8, T, 1)
        ball(a, 0, 32, 4.6, T, 1.9); ball(a, 0, 32, 2.6, M, 2.1, True)
        plate(a, sym((0, 9), (4.2, 7), (3, 1.6), (0, 0.6)), T, 1.5, 1.4, sharp=False, body=3)
    else:                                                 # 빙하 조각을 통째로 깎은 대검
        for s in (-1, 1):
            for y, n, w in ((42, 28, 4.4), (58, 27, 4), (74, 25, 3.4)): shard(a, s * 5, y, s * 24, n, w, M, 0.6)
        plate(a, sym((0, 119), (4, 108), (8.4, 92), (7.4, 70), (6, 52), (8, 38), (4, 33), (0, 33)), M, 1.05, 3, trim=SILVER, body=2.4)
        vein(a, [(0, 40), (0, 110)], 1, 0.2, 2)
        for y in (56, 72, 88):
            for s in (-1, 1): vein(a, [(0, y), (4.4 * s, y + 6)], 0.85, 0.4)
        for s in (-1, 1):
            shard(a, s * 3, 32, s * 62, 23, 4, SILVER, 1.5); shard(a, s * 3, 31, s * 96, 17, 3, M, 1.1); shard(a, s * 2, 30, s * 130, 10, 2.2, SILVER, 0.9)
            shard(b, s * 1, 32, s * 60, 12, 2.6, M, 1)
        gem(a, 0, 33, 4.4, 2, 1.8, SILVER)
        shard(a, 0, 9, 180, 9, 3.2, M, 1.4)


# ── 단검 ──

def dagger(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    if tier == "novice":                                  # 외날 칼
        plate(a, [(2.8, 27), (2.8, 58), (1.6, 66), (-1.4, 60), (-3.8, 48), (-3.8, 27)], M, 0.65, 2)
        handle(a, tier, 11, 26, 2.2)
        plate(a, sym((0, 28), (5.6, 28), (5.6, 25.4), (0, 25.4)), M, 1.2, 1.3, sharp=False, body=3.2)
        ball(a, 0, 9.4, 2.6, M, 1.2)
    elif tier == "ash":                                   # 갈고리처럼 굽은 칼
        spine = lambda t: (3 - 12 * t ** 2.2, 28 + 44 * t)
        w = lambda t: 4.6 * (1 - t ** 2.4) + 0.3
        ts = [i / 24 for i in range(25)]
        plate(a, [(spine(t)[0] + w(t) * 0.7, spine(t)[1]) for t in ts] + [(spine(t)[0] - w(t) - (1.8 if i % 6 == 4 else 0), spine(t)[1]) for i, t in reversed(list(enumerate(ts)))], M, 0.75, 2)
        vein(a, [(spine(t)[0] - 0.4, spine(t)[1]) for t in ts[2:20]], 0.95, 0.5)
        handle(a, tier, 11, 26, 2.2)
        horn(a, lambda t: (2 + 7 * t, 28 + 5 * t ** 2), 2.2, 0.7, T, 1.1); horn(a, lambda t: (-2 - 7 * t, 28 - 7 * t ** 1.5), 2.2, 0.7, T, 1.1)
        ball(a, 0, 28, 2.6, T, 1.4); ball(a, 0, 28, 1.4, M, 1.6, True)
        horn(a, lambda t: (-3 * math.sin(math.pi * t * 0.8), 10 - 8 * t), 2, 0.7, T, 1)
    elif tier == "frost":                                 # 고드름 세 갈래
        for s in (-1, 1): shard(a, s * 3.4, 30, s * 11, 32, 2.4, M, 0.55)
        shard(a, 0, 29, 0, 54, 4, M, 0.9)
        vein(a, [(0, 34), (0, 74)], 1, 0.2)
        handle(a, tier, 11, 26, 2.2)
        for s in (-1, 1): shard(a, s, 28, s * 74, 11, 2.2, SILVER, 1); shard(b, s, 28, s * 74, 6, 1.6, SILVER, 0.8)
        gem(a, 0, 28, 2.4, 1.4, 1.1, SILVER); shard(a, 0, 11, 180, 8, 2.2, M, 1)
    else:                                                 # 두 갈래로 갈라진 불꽃 이빨
        for s, top in ((-1, 80), (1, 68)):
            ts = [i / 24 for i in range(25)]
            c = lambda t: s * (1.2 + 5.6 * math.sin(math.pi * t) ** 1.2 * (1 - 0.35 * t))
            y = lambda t: 28 + (top - 28) * t
            w = lambda t: 3.3 * (1 - t) ** 0.6 + 0.2
            plate(a, [(c(t) - w(t), y(t)) for t in ts] + [(c(t) + w(t), y(t)) for t in reversed(ts)], M, 0.75, 1.8)
            vein(a, [(c(t), y(t)) for t in ts[1:21]], 1, 0.3)
        for s in (-1, 1):
            flame(a, lambda t: (s * (6.6 + 4.6 * t), 44 + 11 * t ** 1.4), 1.5, 0.4, 0.8, 0.2)
            horn(a, lambda t: (s * (2 + 9.5 * t), 28 - 2.4 * math.sin(math.pi * t) + 9 * t ** 2.4), 2.5, 0.6, T, 1.2)
            horn(b, lambda t: (s * (1 + 5 * t), 27 + 3 * t), 1.7, 0.6, T, 0.8)
            horn(a, lambda t: (s * (1 + 3 * math.sin(math.pi * t * 0.75)), 11 - 6 * t), 1.4, 0.5, T, 0.8)
        handle(a, tier, 11, 26, 2.2)
        gem(a, 0, 28.5, 2.8, 1.5, 1.3, GOLD); gem(a, 0, 9.4, 1.4, 1, 0.9, GOLD)


# ── 창 ──

def spear(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    top = {"novice": 92, "ash": 88, "frost": 86, "lord": 82}[tier]
    rod(a, 6, top, 1.7, SHAFT[tier], 0.75)
    rod(a, 38, 52, 2.1, WRAP[tier], 0.95, wrap=4)
    if tier == "novice":                                  # 잎 모양 창날
        plate(a, sym((0, 118), (2.6, 110), (4.4, 101), (3, 94), (0, 92)), M, 0.7, 2)
        ring(a, 88, 2.6, M, 1.2, 5); ring(a, 5, 2.2, M, 1, 4)
        for x, y in ((-3, 87), (3, 86)): horn(a, lambda t: (x * (0.6 + 0.5 * t), y - 6 * t), 1.3, 0.6, ramp((80, 20, 24), (150, 44, 44), (206, 92, 80)), 0.6)
    elif tier == "ash":                                   # 미늘과 갈고리가 달린 창
        plate(a, [(0, 119), (4.6, 108), (3.4, 106), (6.4, 100), (4, 98), (4.6, 92), (0, 88), (-4.6, 92), (-3.4, 100), (-5.4, 104), (-3.6, 108)], M, 0.8, 2)
        vein(a, [(0, 92), (0.8, 99), (-0.8, 106), (0, 114)], 1, 0.4)
        horn(a, lambda t: (-2 - 11 * math.sin(t * 1.9), 88 + 1 * t - 12 * t ** 2.2), 2.4, 0.6, M, 1)
        horn(a, lambda t: (2 + 8 * t, 88 + 7 * t ** 1.8), 2, 0.6, T, 0.9)
        ring(a, 85, 3, T, 1.3, 4); ring(a, 34, 2.7, T, 1.1); ring(a, 53, 2.7, T, 1.1)
        plate(a, sym((0, 9), (2.6, 8), (0, 0)), T, 0.9, 1.2, sharp=False, body=3)
    elif tier == "frost":                                 # 얼음 삼지창: 은빛 굽은 가지에서 곧게 선 세 갈래
        for s in (-1, 1):
            horn(a, lambda t: (s * 9.4 * math.sin(math.pi * t / 2), 84 + 9 * t ** 2.6), 2, 1.5, SILVER, 1.1, 0.9)
            plate(a, [(s * x, y) for x, y in ((7.4, 91), (11.4, 91), (12, 99), (9.6, 113), (7.8, 101))], M, 0.75, 1.6, body=3)
            shard(a, s * 11, 93, s * 128, 7, 1.7, M, 0.6)
            shard(b, s, 85, s * 60, 9, 1.8, SILVER, 0.8)
        plate(a, sym((0, 119), (2.4, 110), (4, 100), (2.2, 90), (0, 86)), M, 0.95, 2, body=3)
        vein(a, [(0, 90), (0, 114)], 1, 0.2, 2)
        gem(a, 0, 86, 2.8, 1.5, 1.3, SILVER); ring(a, 34, 2.7, SILVER, 1.1); ring(a, 53, 2.7, SILVER, 1.1)
        shard(a, 0, 11, 180, 11, 2.2, M, 0.9)
    else:                                                 # 불꽃 날개 언월창
        plate(a, sym((0, 119), (3, 108), (5.6, 98), (3.6, 90), (0, 86)), M, 0.9, 2.1, trim=GOLD)
        vein(a, [(0, 89), (0, 114)], 1, 0.2, 2)
        for s in (-1, 1):
            plate(a, [(s * x, y) for x, y in ((3, 84), (9, 86), (13.5, 93), (14.5, 106), (10.4, 97), (6, 92), (3, 91))], M, 0.7, 1.8)
            vein(a, [(s * 4, 88), (s * 9, 90), (s * 12.6, 97)], 0.9, 0.5)
            flame(a, lambda t: (s * (12 + 4 * t), 88 + 9 * t ** 1.5), 1.5, 0.35, 0.8, 0.2)
            horn(a, lambda t: (s * (2 + 9 * t), 83 - 9 * t ** 1.5), 2.2, 0.6, T, 1)
            horn(b, lambda t: (s * (1 + 7 * t), 84 + 9 * t ** 1.8), 2, 0.6, T, 0.9)
        gem(a, 0, 85, 3.2, 1.7, 1.5, GOLD)
        for y in (20, 34, 53, 70): ring(a, y, 2.7, T, 1.1)
        plate(a, sym((0, 12), (3, 9), (0, 0)), T, 1, 1.2, sharp=False, body=4)


# ── 도끼 (날은 왼쪽) ──

def axe(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    rod(a, 6, {"novice": 88, "ash": 90, "frost": 92, "lord": 92}[tier], 2.1, SHAFT[tier], 0.9)
    rod(a, 14, 30, 2.6, WRAP[tier], 1.15, wrap=4)
    if tier == "novice":                                  # 나무꾼 도끼
        plate(a, [(3.6, 84), (3.6, 73), (-3, 73), (-8, 68), (-14, 64), (-15.4, 72), (-15, 84), (-13, 90), (-7, 86), (-3, 84)], M, 1, 3)
        plate(a, sym((0, 86), (4, 86), (4, 71), (0, 71)), M, 1.5, 1.4, sharp=False, body=3.4)
        ball(a, 0, 6, 2.8, WOOD, 1.2)
    elif tier == "ash":                                   # 수염이 긴 이 빠진 도끼, 뒤에는 송곳
        plate(a, [(0, 88), (-6, 90), (-12, 98), (-17, 96), (-19, 86), (-16.6, 82), (-19.4, 77), (-18.6, 62), (-15, 52), (-12.6, 62), (-7, 71), (0, 73)], M, 1.05, 3.2, trim=COPPER)
        vein(a, [(-3, 80), (-7, 82), (-10, 78), (-14, 80)], 1, 0.4); vein(a, [(-9, 79), (-12, 70), (-14, 62)], 0.8, 0.4); vein(a, [(-8, 81), (-12, 90)], 0.8, 0.4)
        horn(a, lambda t: (3 + 13 * t, 82 - 6 * t ** 1.8), 3.2, 0.7, T, 1.4)
        horn(a, lambda t: (0.5 * t, 88 + 14 * t), 2.6, 0.6, M, 1.1)
        ball(a, 0, 80, 4.4, T, 1.9); ball(a, 0, 80, 2.4, M, 2.1, True)
        for y in (12, 31, 60): ring(a, y, 3.2, T, 1.3)
        plate(a, sym((0, 8), (3.4, 6), (0, 0)), T, 1.2, 1.3, sharp=False, body=3)
    elif tier == "frost":                                 # 얼음 결정이 부챗살로 퍼진 양날 도끼
        for s in (-1, 1):
            k = 1 if s < 0 else 0.72
            for ang, n, w in ((52, 24, 4.4), (74, 25, 4.8), (97, 25, 4.8), (120, 24, 4.2)): shard(a, s * 2, 82, s * ang, n * k, w * k + 0.6, M, 0.8)
            plate(a, [(s * x * k, y) for x, y in ((2, 90), (11, 95), (15.5, 88), (16.5, 80), (14.5, 70), (10, 66), (2, 74))], M, 1, 2.6, trim=SILVER, body=2.4)
            vein(a, [(s * 3, 82), (s * 13 * k, 88)], 0.9, 0.4); vein(a, [(s * 3, 82), (s * 13 * k, 76)], 0.9, 0.4)
            shard(b, s, 82, s * 80, 10, 2.4, M, 0.9)
        shard(a, 0, 88, 0, 22, 3.2, SILVER, 1.1)
        gem(a, 0, 82, 4, 2, 1.7, SILVER)
        for y in (12, 31, 58): ring(a, y, 3.2, SILVER, 1.3)
        shard(a, 0, 9, 180, 9, 2.8, M, 1.2)
    else:                                                 # 불타는 초승달 두 장
        for s in (-1, 1):
            k = 1 if s < 0 else 0.8
            for y0, dy in ((100, 14), (92, 12), (70, 10)): flame(a, lambda t: (s * k * (15 + 5 * t), y0 + dy * t ** 1.3 - 6), 1.9, 0.4, 0.8, 0.15)
            plate(a, [(s * x * k, y) for x, y in ((2, 88), (7, 91), (10, 99), (8, 110), (15, 104), (20, 93), (21, 81), (18, 68), (11, 58), (12, 68), (8, 76), (2, 78))], M, 1.1, 3, trim=GOLD)
            vein(a, [(s * k * x, y) for x, y in ((3, 83), (9, 84), (13.5, 88), (13.6, 98))], 1, 0.5, 2)
            vein(a, [(s * k * x, y) for x, y in ((9, 83), (13.5, 78), (14, 68))], 1, 0.5, 2)
            horn(a, lambda t: (s * (2 + 6 * math.sin(math.pi * t * 0.7)), 90 + 18 * t), 2.4, 0.6, T, 1.1)
            horn(b, lambda t: (s * (2 + 8 * t), 82 + 10 * t ** 2), 2.6, 0.7, T, 1.1)
        gem(a, 0, 83, 4.6, 2.2, 2, GOLD)
        for y in (12, 31, 48, 66): ring(a, y, 3.3, T, 1.35)
        horn(a, lambda t: (0, 8 - 7.5 * t), 2.6, 0.6, T, 1.2)


# ── 스태프 ──

def staff(a, b, tier):
    M, T = METAL[tier], TRIM[tier]
    if tier == "novice":                                  # 굽은 나뭇가지에 매단 푸른 돌
        rod(a, 2, 88, 1.9, WOOD, 0.9, bow=lambda y: 0.9 * math.sin(y / 11))
        rod(a, 38, 52, 2.4, TAN, 1.05, wrap=4, bow=lambda y: 0.9 * math.sin(y / 11))
        horn(a, lambda t: (0.9 + 9 * math.sin(t * 4.4) * (1 - 0.35 * t), 87 + 26 * math.sin(t * 2.2) - 6 * t ** 2), 2.6, 1, WOOD, 1.1, 0.6)
        horn(a, lambda t: (-1 - 5 * t, 86 + 7 * t), 1.6, 0.6, WOOD, 0.8)
        ball(a, 0.6, 100, 3.4, M, 1.5, True)
    elif tier == "ash":                                   # 돌 발톱이 움켜쥔 숯불
        rod(a, 3, 88, 2, SOOT, 0.9); rod(a, 38, 52, 2.4, SOOT, 1.05, wrap=4)
        ball(a, 0, 100, 6.4, M, 2.3, True)
        for x, y, r in ((-2, 102, 2.2), (3, 98, 1.8), (1, 105, 1.5), (-3, 97, 1.4)): ball(a, x, y, r, STONE, 2.5)
        for s in (-1, 1):
            horn(a, lambda t: (s * (2 + 9.5 * math.sin(math.pi * t * 0.86)), 86 + 28 * t), 3, 0.7, M, 1.4, 0.5)
            horn(b, lambda t: (s * (2 + 9 * math.sin(math.pi * t * 0.86)), 86 + 9 * t), 2.6, 0.7, M, 1.2, 0.5)
            horn(a, lambda t: (s * (2 + 8 * t), 86 - 7 * t ** 1.4), 2, 0.6, T, 1)
        ring(a, 84, 3.6, T, 1.6, 4)
        for y in (20, 36, 53, 68): ring(a, y, 2.8, T, 1.15)
        plate(a, sym((0, 8), (2.8, 6), (0, 0)), T, 1, 1.2, sharp=False, body=3)
    elif tier == "frost":                                 # 떠 있는 결정을 두른 눈꽃 고리
        rod(a, 8, 84, 1.9, NAVY, 0.9); rod(a, 38, 52, 2.3, NAVY, 1.05, wrap=4)
        for k in range(12):
            t = k * 30
            if t == 180: continue
            r = math.radians(t)
            shard(a, 11 * math.sin(r), 100 + 11 * math.cos(r), t, 8.5 if k % 2 == 0 else 5.5, 2, M, 0.6)
        for iy in range(84, 117):
            for ix in range(W):
                dx, dy = ix + 0.5 - CX, iy + 0.5 - 100
                if 9.4 <= math.hypot(dx, dy) <= 12: a.put(ix, iy, SILVER, 4 + 2 * (dy - dx) / 16, 1 if math.hypot(dx, dy) < 11.2 else 0.7)
        shard(a, 0, 91.5, 0, 17, 4, M, 1.4, True)
        for s in (-1, 1): shard(b, s * 3, 92, s * 18, 14, 2, M, 0.7); shard(a, s, 85, s * 52, 13, 2.4, SILVER, 1)
        gem(a, 0, 85, 2.8, 1.5, 1.2, SILVER)
        for y in (20, 36, 53, 68): ring(a, y, 2.8, SILVER, 1.15)
        shard(a, 0, 11, 180, 11, 2.2, M, 1)
    else:                                                 # 햇살 고리와 뿔 왕관 속의 불덩이
        rod(a, 8, 84, 2, HIDE, 0.95); rod(a, 38, 52, 2.5, HIDE, 1.1, wrap=5)
        for k in range(9):
            r = math.radians(-100 + k * 25)
            flame(a, lambda t: (math.sin(r) * (11 + 8 * t) + 1.4 * math.sin(t * 5), 98 + math.cos(r) * (11 + 8 * t)), 1.8, 0.4, 0.9, 0.2)
        for iy in range(82, 116):
            for ix in range(W):
                dx, dy = ix + 0.5 - CX, iy + 0.5 - 98
                q = math.hypot(dx, dy)
                if 9.8 <= q <= 12.8: a.put(ix, iy, GOLD, 3.8 + 2.4 * (dy - dx) / 16 - (int(math.degrees(math.atan2(dx, dy)) // 15) % 2) * 0.9, 1.2 if q < 12 else 0.8)
        ball(a, 0, 98, 5.6, M, 2.4, True); ball(b, 0, 98, 4.6, M, 1.8, True)
        for s in (-1, 1):
            horn(a, lambda t: (s * (2 + 19 * math.sin(math.pi * t * 0.6)), 84 + 31 * t ** 1.5), 3, 0.7, GOLD, 1.5, 0.4)
            horn(b, lambda t: (s * (2 + 9 * math.sin(math.pi * t * 0.8)), 84 + 7 * t), 2.2, 0.6, GOLD, 1)
            horn(a, lambda t: (s * (2 + 7 * t), 84 - 9 * t ** 1.4), 2.2, 0.6, GOLD, 1)
        gem(a, 0, 84, 3, 1.7, 1.4, GOLD)
        for y in (20, 36, 53, 68): ring(a, y, 3, GOLD, 1.2)
        horn(a, lambda t: (0, 11 - 10.5 * t), 2.4, 0.6, GOLD, 1.1)


# ── 활 (왼쪽을 겨눈다. 시위는 오른쪽) ──

BOW_X = 11                                               # 줌통이 중심에서 왼쪽으로 떨어진 거리


def bow(a, b, tier, pull=0):
    M, T = METAL[tier], TRIM[tier]
    half = {"novice": 42, "ash": 45, "frost": 47, "lord": 50}[tier]
    bend = pull * 1.6
    limb = lambda t, s: (-BOW_X + (15.5 + bend) * t ** 1.9 - (4.5 if tier != "novice" else 3) * max(0, t - 0.78) / 0.22, 60 + s * (half - bend * 0.8) * t)
    tip = lambda s: (limb(0.93, s)[0] + 1, limb(0.93, s)[1])
    nock = (tip(1)[0] + 1 + [0, 7, 13, 19][pull], 60)
    for s in (-1, 1):                                    # 시위
        for t in np.linspace(0, 1, 120):
            x, y = tip(s)[0] + (nock[0] - tip(s)[0]) * t, tip(s)[1] + (60 - tip(s)[1]) * t
            a.put(int(CX + x), int(y), GLOW[tier] if tier in ("frost", "lord") else ramp((150, 146, 130), (236, 232, 214)), 4, 0.2, 0.8 if tier in ("frost", "lord") else None)
    if pull:                                             # 화살
        for x in range(int(nock[0]) - 33, int(nock[0]) + 1):
            for iy in (59, 60): a.put(int(CX) + x, iy, SHAFT[tier], 4 if iy == 60 else 2, 0.4)
        x0 = nock[0] - 33
        plate(a, [(x0 - 5, 60), (x0 + 1, 63.4), (x0, 60), (x0 + 1, 56.6)], TRIM[tier], 0.6, 1.2)
        for k in range(6):
            for d in range(1, 4 - k // 3): a.put(int(CX + nock[0]) - 1 - k, 60 + d, T, 5, 0.25); a.put(int(CX + nock[0]) - 1 - k, 59 - d, T, 3, 0.25)
    for s in (-1, 1):
        L = lambda t: limb(t, s)
        if tier == "novice":
            horn(a, L, 2.5, 1.1, WOOD, 1, 0.55)
        elif tier == "ash":
            horn(a, L, 3, 1.2, M, 1.15, 0.55)
            for t in (0.3, 0.52, 0.74): horn(a, lambda q: (L(t)[0] - 1 - 5.4 * q, L(t)[1] + s * 5 * q), 1.8, 0.5, M, 0.8)
            vein(a, [L(t) for t in np.linspace(0.12, 0.82, 12)], 0.95, 0.4)
            for t in (0.2, 0.6): ball(a, *L(t), 2.6, T, 1.35)
        elif tier == "frost":
            for t, n in ((0.2, 11), (0.38, 14), (0.56, 14), (0.74, 11)): shard(a, *L(t), -38 if s > 0 else -142, n, 2.3, M, 0.55)
            horn(a, L, 2.8, 1, ICE, 1.1, 0.5)
            vein(a, [L(t) for t in np.linspace(0.1, 0.9, 14)], 1, 0.25)
            shard(a, *L(0.9), 20 if s > 0 else 160, 10, 2, SILVER, 0.7)
        else:
            for t, n in ((0.24, 9), (0.42, 12), (0.6, 12), (0.76, 9)): flame(a, lambda q: (L(t)[0] - 1 - n * 0.72 * q, L(t)[1] + s * n * q ** 1.3), 1.9, 0.42, 0.85, 0.15)
            horn(a, L, 3.2, 1.1, BLACK, 1.25, 0.6)
            vein(a, [L(t) for t in np.linspace(0.1, 0.9, 14)], 1, 0.2)
            horn(a, lambda q: (L(0.06)[0] - 1 - 9 * math.sin(q * 1.7), L(0.06)[1] + s * 17 * q), 2.4, 0.6, GOLD, 1.2)
            for t in (0.3, 0.66): ball(a, *L(t), 2.7, GOLD, 1.45)
            horn(a, lambda q: (L(0.9)[0] - 7 * q ** 1.6, L(0.9)[1] + s * 5 * q), 1.8, 0.5, GOLD, 0.8)
    for y in range(53, 67):                              # 줌통
        for ix in range(W):
            x = ix + 0.5 - CX + BOW_X
            if abs(x) <= 2.6: a.put(ix, y, WRAP[tier], (0.5 - 0.25 * x / 2.6 + (-0.25 if (y + ix) % 4 == 0 else 0.1)) * 5, 1.2 if abs(x) < 1.6 else 0.85)
    if tier != "novice":
        for y in (51, 67): ball(a, -BOW_X, y, 3, T, 1.5)
        gem(a, -BOW_X, 60, 1.8, 1.45, 0.9, T)


# ── 모델로 ──

#        그리기, 잡는 높이(칸), 3인칭·1인칭 배율, 그림이 차지하는 높이(칸): 인벤토리에서 가운데에 꽉 차게
KINDS = {"sword": (sword, 17, 0.8, 0.56, (0, 108)), "greatsword": (greatsword, 17, 0.92, 0.62, (0, 120)),
         "dagger": (dagger, 18, 0.72, 0.56, (3, 80)), "spear": (spear, 45, 0.95, 0.6, (0, 120)),
         "axe": (axe, 22, 0.8, 0.56, (0, 110)), "staff": (staff, 45, 0.9, 0.58, (0, 119)), "bow": (bow, 60, 0.8, 0.6, (10, 110))}


def display(kind):
    _, grip_y, s3, s1, (lo, hi) = KINDS[kind]
    grip = -16 + grip_y * gs.PX - 8                       # 모델 중심에서 손잡이까지

    def held(ry, rz, base, scale, hand):
        z, y = math.radians(rz), math.radians(ry)
        d = (-math.sin(z) * math.cos(y), math.cos(z), math.sin(z) * math.sin(y))
        return {"rotation": [0, ry, rz], "translation": [round(b + q * (hand - grip * scale), 2) for b, q in zip(base, d)], "scale": [scale] * 3}

    left = lambda d: {**d, "rotation": [d["rotation"][0], 90, -d["rotation"][2]]}
    third, first = held(-90, 10, (0, 4, 0.5), s3, -4.6), held(-90, -20, (1.13, 3.2, 1.13), s1, -4.2)
    third_left = left(third)
    if kind == "bow":                                     # 바닐라 활 자세에서 그림을 45도 세운 만큼만 덜 돌린다
        third = {"rotation": [-80, 260, -85], "translation": [-1, -2, 2.5], "scale": [s3] * 3}
        third_left = {"rotation": [-80, -280, 85], "translation": [-1, -2, 2.5], "scale": [s3] * 3}
        first = {"rotation": [0, -90, -20], "translation": [1.13, 3.2, 1.13], "scale": [s1] * 3}
    fit = 0.46 * 120 / (hi - lo)
    off = -((lo + hi) / 2 - 60) * gs.PX * math.sqrt(0.5)
    flat = lambda scale, lift=0, turn=1: [round(off * scale * turn, 2), round(off * scale + lift, 2), 0]
    return {"thirdperson_righthand": third, "thirdperson_lefthand": third_left,
            "firstperson_righthand": first, "firstperson_lefthand": left(first),
            "gui": {"rotation": [0, 0, -45], "translation": flat(fit), "scale": [round(fit, 3)] * 3},
            "ground": {"rotation": [0, 0, -45], "translation": flat(0.45, 4), "scale": [0.45] * 3},
            "fixed": {"rotation": [0, 180, 45], "translation": flat(0.62, 0, 1), "scale": [0.62] * 3}}


def make(job):
    """한 모델을 그려 저장하고 미리보기 그림을 돌려준다"""
    kind, tier, pull = job
    gs.EMBER = GLOW[tier]
    name = kind + ("" if tier == TIERS[0] else f"_{tier}") + (f"_pulling_{pull - 1}" if pull else "")
    a, b = gs.Art(), gs.Art()
    KINDS[kind][0](a, b, tier, *([pull] if kind == "bow" else []))
    els = gs.elements(a, False, 0) + gs.elements(b, True, gs.TW)
    for e in els:                                         # 두 판의 텍스처를 가로로 붙였으므로 u 를 반으로
        for f in e["faces"].values(): f["uv"][0], f["uv"][2] = round(f["uv"][0] / 2, 4), round(f["uv"][2] / 2, 4)
    coords = [n for e in els for n in e["from"] + e["to"]]
    assert -16 <= min(coords) and max(coords) <= 32, f"{name}: 큐브가 허용 범위(-16~32)를 벗어남"
    main, glow = gs.textures(a, b)
    tex = gs.PACK / "textures/item/weapon"
    lit = any("light_emission" in e for e in els)
    model = {"credit": f"정현공책RPG {name}", "texture_size": [gs.TW * 2, gs.TH], "gui_light": "front",
             "textures": {"main": f"jhrpg:item/weapon/{name}", "particle": f"jhrpg:item/weapon/{name}"},
             "elements": els, "display": display(kind)}
    main.save(tex / f"{name}.png")
    if lit:
        model["textures"]["glow"] = f"jhrpg:item/weapon/{name}_glow"
        glow.save(tex / f"{name}_glow.png")
        (tex / f"{name}_glow.png.mcmeta").write_text(json.dumps({"animation": {"width": gs.TW * 2, "height": gs.TH, "frametime": 3, "interpolate": True}}), encoding="utf-8")
    write(f"models/item/weapon/{name}.json", model)
    m = lambda t: {"type": "minecraft:model", "model": f"jhrpg:item/weapon/{t}"}
    if kind != "bow": write(f"items/weapon/{name}.json", {"model": m(name)})
    elif not pull: write(f"items/weapon/{name}.json", {"model": {
        "type": "minecraft:condition", "property": "minecraft:using_item", "on_false": m(name),
        "on_true": {"type": "minecraft:range_dispatch", "property": "minecraft:use_duration", "scale": 0.05,
                    "entries": [{"threshold": 0.65, "model": m(f"{name}_pulling_1")}, {"threshold": 0.9, "model": m(f"{name}_pulling_2")}],
                    "fallback": m(f"{name}_pulling_0")}}})
    qs, zero = list(gs.quads(model, main, glow)), np.zeros(3)
    views = [gs.render(qs, gs.rot(0, 0, 0), zero, (330, 640), 12.6), gs.render(qs, gs.rot(14, 42, 0), zero, (270, 640), 12.6)]
    man = gs.mannequin(model, qs) if pull in (0, 3) else []
    r = gs.rot(8, -55, 0)
    hold = gs.render(man, r, r @ np.array([0, -18.0, 0]) + np.array([6, 0, 0]), (420, 460), 9.5) if man else None
    return job, views, hold, len(els)


def write(path, data):
    p = gs.PACK / path
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="\n")


def main():
    kinds = sys.argv[1:] or list(KINDS)
    jobs = [(k, t, p) for k in kinds for t in TIERS for p in (range(4) if k == "bow" else (0,))]
    with ProcessPoolExecutor(6) as ex: done = {j: rest for j, *rest in ex.map(make, jobs)}
    sheet, hold = Image.new("RGB", (4 * 600, len(kinds) * 640)), Image.new("RGB", (4 * 420, len(kinds) * 460))
    for y, k in enumerate(kinds):
        for x, t in enumerate(TIERS):
            sheet.paste(done[k, t, 0][0][0], (x * 600, y * 640)); sheet.paste(done[k, t, 0][0][1], (x * 600 + 330, y * 640))
            hold.paste(done[k, t, 3 if k == "bow" else 0][1], (x * 420, y * 460))
    sheet.save(gs.ROOT / "build/weapons3d.png"); hold.save(gs.ROOT / "build/weapons3d_hold.png")
    print(f"모델 {len(jobs)}개, 큐브 {min(d[2] for d in done.values())}~{max(d[2] for d in done.values())}개 -> build/weapons3d.png")


if __name__ == "__main__":
    main()
