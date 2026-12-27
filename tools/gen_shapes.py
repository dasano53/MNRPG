"""권능 이펙트 그림: 계단진 도트로 된 3색 도형. 게임에서는 두께가 있는 아이템 모델로 뜬다.

  python -X utf8 tools/gen_shapes.py            팩(packs/rpg)과 plugin/src/main/resources/shapes.yml 에 쓴다
  python -X utf8 tools/gen_shapes.py --preview  build/shapes.png 만 그린다

색은 여기서 정하지 않는다. 어두움(1)·중간(2)·밝음(3) 세 겹을 따로 그려 두고, 플러그인(Shapes.java)이 겹마다 색을 입힌다.
투명하게 흐려지지 않는다: 얇아지거나 조각나며 사라진다.
좌표: x 오른쪽, y 위쪽, 가운데가 0, 가장자리가 1.

세 가지 흐름(mode):
  flow  frames 를 수명 전체에 고르게 나눠 넘긴다 (휘두르기, 퍼지는 고리)
  hold  앞의 grow 장으로 나타나 멈춰 있다가, 마지막 BREAK 장으로 부서진다 (방패, 검, 마법진)
  loop  수명 동안 되풀이한다 (불꽃, 번개)
"""
import json
import math
import shutil
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "packs/rpg/assets/jhrpg"
YML = ROOT / "plugin/src/main/resources/shapes.yml"
BREAK = 4
SHAPES = {}


def shape(mode, size=48, frames=8):
    def add(f):
        SHAPES[f.__name__] = (mode, size, frames, f)
        return f
    return add


# ── 그리기 도구 ──
def grid(n):
    c = (np.arange(n) + 0.5) / n * 2 - 1
    x, y = np.meshgrid(c, -c)
    return x, y, np.hypot(x, y), np.degrees(np.arctan2(x, y))   # 각도: 위가 0, 오른쪽이 +90


def poly(n, *shapes):
    """다각형들을 합친 칸"""
    img = Image.new("1", (n * 4, n * 4))
    d = ImageDraw.Draw(img)
    for pts in shapes:
        d.polygon([((x + 1) / 2 * n * 4, (1 - y) / 2 * n * 4) for x, y in pts], fill=1)
    return np.asarray(img.resize((n, n), Image.NEAREST))


def line(n, pts, w):
    img = Image.new("1", (n, n))
    d = ImageDraw.Draw(img)
    d.line([((x + 1) / 2 * n, (1 - y) / 2 * n) for x, y in pts], fill=1, width=max(1, round(w * n / 2)))
    return np.asarray(img)


def shift(m, dx, dy):
    out = np.zeros_like(m)
    h, w = m.shape
    out[max(0, dy):h + min(0, dy), max(0, dx):w + min(0, dx)] = m[max(0, -dy):h + min(0, -dy), max(0, -dx):w + min(0, -dx)]
    return out


def bevel(m, depth=1):
    """칸을 3색으로: 테두리는 어둡게, 왼쪽 위 안쪽은 밝게"""
    inner = m & shift(m, 1, 0) & shift(m, -1, 0) & shift(m, 0, 1) & shift(m, 0, -1)
    lit = inner & ~(shift(inner, depth, depth) & shift(inner, depth, 0) & shift(inner, 0, depth))
    return np.where(lit, 3, np.where(inner, 2, np.where(m, 1, 0)))


def over(*tones):
    """뒤에 오는 그림이 위에 놓인다"""
    out = tones[0].copy()
    for t in tones[1:]:
        out = np.where(t > 0, t, out)
    return out


def tone(m, k):
    return np.where(m, k, 0)


def turned(pts, deg, r=0):
    a = math.radians(deg)
    return [(x * math.cos(a) + (y + r) * math.sin(a), -x * math.sin(a) + (y + r) * math.cos(a)) for x, y in pts]


def noise(n, cell, seed):
    r = np.random.default_rng(seed).random((n // cell + 1, n // cell + 1))
    return np.kron(r, np.ones((cell, cell)))[:n, :n]


def broken(t, k, seed):
    """k 만큼(0~1) 조각나 없어진 그림"""
    n = t.shape[0]
    v = noise(n, max(2, n // 16), seed) * 0.7 + noise(n, 1, seed + 1) * 0.3 + (t == 3) * 0.12
    return np.where(v > k * 0.95, t, 0)


def crescent(n, tail, lead, thick, outer=0.98, fat=1.6):
    """tail~lead 도를 잇는 초승달. 앞(lead) 쪽이 두껍다. 바깥 날이 밝고 안쪽이 어둡다"""
    x, y, r, a = grid(n)
    if lead - tail < 1:
        return np.zeros((n, n), int)
    out = np.zeros((n, n), int)
    for wrap in (-360, 0, 360):
        u = (a + wrap - tail) / (lead - tail)
        on = (u > 0) & (u < 1)
        w = np.where(on, thick * np.sin(np.pi * np.clip(u, 0, 1) ** fat), 0)
        q = (outer - r) / np.maximum(w, 1e-6)
        out = over(out, np.where(~(on & (q >= 0) & (q <= 1)), 0, np.where(q < 0.28, 3, np.where(q < 0.68, 2, 1))))
    return out


# ── 휘두르기·퍼지기 (flow) ──
@shape("flow", 64)
def arc(n, t):
    """두꺼운 초승달 검기. 휘둘러 나타나고 꼬리부터 가늘어진다"""
    lead = -105 + 210 * min(1, t / 0.4 + 0.25)
    tail = -105 + 200 * max(0, (t - 0.45) / 0.55) ** 1.4
    return crescent(n, tail, lead, 0.62 * (1 - 0.8 * max(0, (t - 0.35) / 0.65)))


@shape("flow", 64)
def claw(n, t):
    """나란한 할퀸 자국 셋"""
    out = np.zeros((n, n), int)
    for i, (dx, s) in enumerate(((-0.5, 0.8), (0, 1), (0.5, 0.8))):
        k = np.clip(t * 1.5 - i * 0.12 + 0.35, 0, 1)
        z = max(0, (t - 0.45) / 0.55)
        a, b = 0.92 * s, 0.92 * s - 1.84 * s * k
        a = a - (a - b) * z ** 1.5
        w = 0.15 * s * (1 - 0.7 * z)
        mid = (a + b) / 2
        out = over(out, bevel(poly(n, [(dx + 0.25, a), (dx + 0.03 + w, mid), (dx - 0.25, b), (dx + 0.03 - w, mid)])))
    return out


@shape("flow", 64)
def ring(n, t):
    """퍼지며 가늘어지는 도트 고리"""
    x, y, r, a = grid(n)
    e = 1 - (1 - t) ** 2
    o, w = 0.3 + 0.68 * e, 0.24 * (1 - t) + 0.035
    q = (o - r) / w
    m = (q >= 0) & (q <= 1)
    if t > 0.5:
        m &= (np.sin(np.radians(a * 7)) + np.sin(np.radians(a * 11 + 40))) > (t - 0.5) * 3 - 1.4
    return np.where(~m, 0, np.where(q < 0.35, 3, np.where(q < 0.7, 2, 1)))


@shape("flow", 64)
def burst(n, t):
    """부딪친 자리에서 터지는 들쭉날쭉한 별. 속부터 비어 간다"""
    x, y, r, a = grid(n)
    k = np.abs(((a / 360 * 12) % 1) - 0.5) * 2
    big = np.where(np.floor(a / 360 * 12 + 0.5) % 2 == 0, 1.0, 0.66)
    edge = (0.18 + 0.8 * big * k ** 2.2) * min(1, 0.45 + t * 1.6)
    hole = max(0, t - 0.3) / 0.7
    m = (r < edge) & (r > edge * hole ** 0.7)
    q = r / np.maximum(edge, 1e-6)
    return np.where(~m, 0, np.where(q < 0.45 + hole * 0.4, 3, np.where(q < 0.8 + hole * 0.15, 2, 1)))


@shape("flow", 32)
def streak(n, t):
    """아래에서 위로 뻗는 가시. 뻗은 뒤 밑동부터 끊어진다"""
    x, y, r, a = grid(n)
    top = -1 + 2 * min(1, 0.45 + t * 1.8)
    low = -1 + 1.9 * max(0, (t - 0.4) / 0.6) ** 1.3
    u = np.clip((y - low) / max(top - low, 1e-3), 0, 1)
    w = np.maximum(0.42 * np.sin(np.pi * u ** 0.8) * (1 - 0.6 * max(0, t - 0.4)), 0.04)
    q = np.abs(x) / w
    return np.where((y <= low) | (y >= top) | (q >= 1), 0, np.where(q < 0.35, 3, np.where(q < 0.72, 2, 1)))


@shape("flow", 48)
def puff(n, t):
    """피어올랐다 뜯겨 나가는 연기"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for cx, cy, s in ((-0.35, -0.2, 0.5), (0.4, -0.1, 0.46), (0, 0.3, 0.52), (-0.1, -0.45, 0.42), (0.35, 0.42, 0.34), (-0.5, 0.35, 0.3)):
        g = 0.55 + 0.6 * t
        dx, dy = x - cx * g, y - cy * g - 0.15 * t
        d = np.hypot(dx, dy) / (s * (0.7 + 0.35 * t))
        out = over(out, np.where(d > 1, 0, np.where(d > 0.8, 1, np.where(dx - dy < -0.05, 3, 2))))
    return broken(out, max(0, t * 1.25 - 0.3), 7)


@shape("flow", 48)
def splash(n, t):
    """튀어 오르는 왕관 모양 물방울"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    h, g = math.sin(math.pi * min(1, 0.2 + t * 0.95)), 0.8 + 0.3 * t
    for i, dx in enumerate((-0.75, -0.42, -0.1, 0.24, 0.55, 0.8)):
        top = -0.9 + (1.5 if i % 2 else 1.05) * h
        out = over(out, bevel(poly(n, [(dx * 0.6 - 0.14, -0.95), (dx * 0.6 + 0.14, -0.95), (dx * g + 0.03, top), (dx * g - 0.03, top)])),
                   bevel(np.hypot(x - dx * g, y - top - 0.12) < 0.1 + 0.03 * (i % 2)))
    return broken(out, max(0, t - 0.55) * 1.6, 3)


# ── 되풀이 (loop) ──
@shape("loop", 32, 4)
def bolt(n, t):
    """매번 다르게 꺾이는 번개. 아래에서 위로"""
    rnd = np.random.default_rng(int(t * 100) + 5)
    pts = [(0, -1.02)] + [(rnd.uniform(-0.45, 0.45), -1 + 2 * k / 6) for k in range(1, 6)] + [(0, 1.02)]
    k = rnd.integers(1, 5)
    fork = [pts[k], (pts[k][0] + rnd.choice((-0.5, 0.5)), pts[k][1] + 0.35), (pts[k][0] + rnd.choice((-0.6, 0.6)), pts[k][1] + 0.6)]
    return over(tone(line(n, fork, 0.14), 1), tone(line(n, pts, 0.3), 1), tone(line(n, pts, 0.19), 2), tone(line(n, pts, 0.07), 3))


@shape("loop", 32, 6)
def flame(n, t):
    """혀처럼 흔들리는 불꽃"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    ph = t * 2 * math.pi
    for w, h, c in ((0.72, 1.95, 1), (0.5, 1.45, 2), (0.26, 0.9, 3)):
        u = np.clip((y + 1) / h, 0, 1)
        sway = 0.22 * u * np.sin(ph + u * 4.2) + 0.06 * np.sin(2 * ph + u * 9)
        lick = w * (1 - u) ** 0.75 * (0.75 + 0.25 * np.sin(u * 11 - ph * 2)) * np.minimum(1, 0.55 + u * 3)
        out = over(out, tone((u < 1) & (np.abs(x - sway) < lick), c))
    return out


# ── 서 있는 그림 (hold). t 는 나타나는 정도 0~1 ──
@shape("hold", 64, 3)
def crack(n, t):
    """바닥이 갈라진 자국"""
    rnd = np.random.default_rng(11)
    out = np.zeros((n, n), int)
    r = grid(n)[2]

    def way(deg, l):
        return l * np.array([math.sin(math.radians(deg)), math.cos(math.radians(deg))])
    for i in range(9):
        base, pts, p = 40 * i + rnd.uniform(-10, 10), [(0, 0)], np.zeros(2)
        for k in range(6):
            ang = base + rnd.uniform(-38, 38)
            p = p + way(ang, 0.175)
            pts.append(tuple(p))
            if k == 2:
                out = over(out, tone(line(n, [tuple(p), tuple(p + way(ang + rnd.choice((-55, 55)), 0.3))], 0.05), 1))
        out = over(out, tone(line(n, pts[:4], 0.12), 1), tone(line(n, pts[3:], 0.06), 1), tone(line(n, pts[:4], 0.045), 2))
    return np.where(r < 0.25 + 0.8 * t, over(out, tone(r < 0.13, 2), tone(r < 0.07, 3)), 0)


@shape("hold", 64, 1)
def wheel(n, t):
    """돌리면 회오리가 되는 세 겹 칼바람"""
    out = np.zeros((n, n), int)
    for k, (o, span, w) in enumerate(((0.98, 115, 0.3), (0.72, 110, 0.22), (0.5, 110, 0.15))):
        for i in range(2):
            mid = 180 * i + 65 * k
            out = over(out, crescent(n, mid - span / 2, mid + span / 2, w, o))
    return out


@shape("hold", 48, 1)
def shield(n, t):
    m = poly(n, [(-0.72, 0.8), (0, 0.96), (0.72, 0.8), (0.7, 0.05), (0.42, -0.55), (0, -0.98), (-0.42, -0.55), (-0.7, 0.05)])
    i = poly(n, [(-0.5, 0.6), (0, 0.72), (0.5, 0.6), (0.48, 0.05), (0.28, -0.42), (0, -0.7), (-0.28, -0.42), (-0.48, 0.05)])
    cross = poly(n, [(-0.1, 0.55), (0.1, 0.55), (0.1, -0.5), (-0.1, -0.5)], [(-0.36, 0.3), (0.36, 0.3), (0.36, 0.1), (-0.36, 0.1)])
    return over(bevel(m, 2), tone(i, 1), tone(i & shift(i, 1, 1) & shift(i, -1, -1), 2), tone(cross, 3))


@shape("hold", 64, 1)
def sword(n, t):
    """날이 아래를 보는 큰 검"""
    blade = poly(n, [(-0.19, 0.45), (0.19, 0.45), (0.19, -0.7), (0, -1), (-0.19, -0.7)])
    guard = poly(n, [(-0.5, 0.64), (-0.42, 0.42), (0.42, 0.42), (0.5, 0.64), (0.14, 0.53), (-0.14, 0.53)])
    grip = poly(n, [(-0.055, 0.5), (0.055, 0.5), (0.055, 0.86), (-0.055, 0.86)], [(0, 0.78), (0.11, 0.89), (0, 1), (-0.11, 0.89)])
    return over(bevel(blade, 2), bevel(guard), bevel(grip))


@shape("hold", 64, 1)
def spear(n, t):
    """날이 위를 보는 창"""
    shaft = poly(n, [(-0.045, -1), (0.045, -1), (0.045, 0.4), (-0.045, 0.4)])
    head = poly(n, [(0, 1), (0.17, 0.5), (0.07, 0.32), (-0.07, 0.32), (-0.17, 0.5)])
    wing_ = poly(n, [(-0.3, 0.52), (-0.08, 0.26), (0.08, 0.26), (0.3, 0.52), (0.08, 0.38), (-0.08, 0.38)])
    return over(tone(shaft, 1), tone(shaft & shift(shaft, 1, 0), 2), bevel(wing_), bevel(head, 2))


@shape("hold", 64, 1)
def axe(n, t):
    """날이 오른쪽을 보는 큰 도끼"""
    x, y, r, a = grid(n)
    d = np.hypot(x - 0.18, y - 0.39)
    shaft = poly(n, [(-0.16, -1), (-0.05, -1), (-0.05, 0.95), (-0.16, 0.95)])
    head = poly(n, [(-0.1, 0.72), (0.42, 0.98), (0.42, -0.2), (-0.1, 0.12)]) | ((d < 0.66) & (x > 0.3))
    back = poly(n, [(-0.14, 0.62), (-0.52, 0.42), (-0.14, 0.24)])
    return over(bevel(shaft), bevel(back), bevel(head, 2), tone(head & (d > 0.5) & (x > 0.3), 3))


@shape("hold", 48, 1)
def arrow(n, t):
    """빛의 화살. 촉이 위"""
    shaft = poly(n, [(-0.06, -0.8), (0.06, -0.8), (0.06, 0.45), (-0.06, 0.45)])
    head = poly(n, [(0, 1), (0.3, 0.3), (0, 0.46), (-0.3, 0.3)])
    fins = [poly(n, [(0, -0.42 - k), (0.26, -0.62 - k), (0.26, -0.8 - k), (0, -0.6 - k), (-0.26, -0.8 - k), (-0.26, -0.62 - k)]) for k in (0, 0.2)]
    return over(bevel(fins[0]), bevel(fins[1]), tone(shaft, 2), bevel(head, 2))


@shape("hold", 32, 1)
def knife(n, t):
    """날이 위를 보는 비수"""
    blade = poly(n, [(0.02, 1), (0.2, 0.55), (0.18, -0.3), (-0.14, -0.3), (-0.12, 0.6)])
    grip = poly(n, [(-0.07, -0.35), (0.1, -0.35), (0.1, -0.95), (-0.07, -0.95)], [(-0.26, -0.26), (0.3, -0.26), (0.3, -0.42), (-0.26, -0.42)])
    return over(tone(grip, 1), bevel(blade, 2))


@shape("hold", 64, 1)
def wing(n, t):
    """오른쪽으로 펼친 날개. 왼쪽 아래가 어깨"""
    out = np.zeros((n, n), int)
    for i in range(8):
        l = 1.75 - abs(i - 2.2) * 0.17
        f = turned([(-0.1, 0), (-0.13, l * 0.75), (0, l), (0.13, l * 0.8), (0.1, 0)], 8 + i * 14)
        out = over(out, bevel(poly(n, [(x - 0.86, y - 0.75) for x, y in f])))
    return out


@shape("hold", 32, 1)
def feather(n, t):
    m = poly(n, [(0, 1), (0.3, 0.4), (0.24, -0.4), (0.03, -0.62), (-0.03, -0.62), (-0.24, -0.4), (-0.3, 0.4)])
    cut = poly(n, [(0.35, 0.1), (0.08, 0), (0.35, -0.08)], [(-0.35, -0.12), (-0.08, -0.2), (-0.35, -0.3)])
    return over(bevel(m & ~cut), tone(poly(n, [(-0.04, 0.7), (0.04, 0.7), (0.04, -1), (-0.04, -1)]), 1))


def sigil(n, t, parts):
    x, y, r, a = grid(n)
    out = over(tone(np.abs(r - 0.94) < 0.045, 2), tone(np.abs(r - 0.84) < 0.02, 1), tone(np.abs(r - 0.55) < 0.025, 2), *parts)
    return np.where(r < 0.3 + 0.75 * t, out, 0)


@shape("hold", 64, 3)
def holy(n, t):
    """빛의 성역: 십자와 햇살"""
    ray = [poly(n, turned([(-0.07, 0), (0, 0.26), (0.07, 0)], 30 * i, 0.56)) for i in range(12)]
    cross = poly(n, [(-0.07, 0.48), (0.07, 0.48), (0.07, -0.48), (-0.07, -0.48)], [(-0.48, 0.07), (0.48, 0.07), (0.48, -0.07), (-0.48, -0.07)])
    dia = poly(n, [(0, 0.24), (0.24, 0), (0, -0.24), (-0.24, 0)])
    return sigil(n, t, [tone(m, 3 if i % 3 == 0 else 2) for i, m in enumerate(ray)] + [tone(cross, 2), bevel(dia)])


@shape("hold", 64, 3)
def arcane(n, t):
    """비전: 겹친 별과 룬"""
    stars = [tone(line(n, [turned([(0, 0.84)], 120 * i + 60 * k)[0] for i in range(4)], 0.055), 2 + k) for k in (0, 1)]
    runes = [bevel(poly(n, turned([(-0.08, 0), (0, 0.09), (0.08, 0), (0, -0.09)], 60 * i + 30, 0.7))) for i in range(6)]
    return sigil(n, t, stars + runes + [bevel(grid(n)[2] < 0.17)])


@shape("hold", 64, 3)
def scope(n, t):
    """사냥꾼의 표적: 네 갈래 조준선과 화살촉"""
    x, y, r, a = grid(n)
    out = over(tone((np.abs(r - 0.88) < 0.05) & (np.abs(((a + 45) % 90) - 45) > 14), 2), tone((np.abs(r - 0.42) < 0.03) & (np.abs((a % 90) - 45) > 12), 1))
    for i in range(4):
        out = over(out, bevel(poly(n, turned([(-0.15, 0.32), (0, 0), (0.15, 0.32), (0, 0.22)], 90 * i, 0.5))),
                   tone(poly(n, turned([(-0.03, 0.8), (0.03, 0.8), (0.03, 1), (-0.03, 1)], 90 * i)), 3))
    return np.where(r < 0.3 + 0.75 * t, over(out, tone(r < 0.07, 3)), 0)


@shape("hold", 32, 1)
def hex(n, t):
    """보호막 한 칸"""
    a, b, c = (poly(n, [turned([(0, s)], 60 * i)[0] for i in range(6)]) for s in (0.97, 0.76, 0.42))
    return over(tone(a & ~b, 2), tone(a & ~shift(a, 1, 1), 3), tone(c, 1), tone(c & shift(c, 2, 2), 2))


@shape("hold", 64, 1)
def banner(n, t):
    """세워 둔 깃발"""
    pole = poly(n, [(-0.62, -1), (-0.52, -1), (-0.52, 0.92), (-0.62, 0.92)], [(-0.57, 1), (-0.45, 0.88), (-0.57, 0.76), (-0.69, 0.88)])
    cloth = poly(n, [(-0.52, 0.78), (-0.1, 0.68), (0.3, 0.8), (0.72, 0.66), (0.5, 0.36), (0.72, 0.02), (0.3, 0.14), (-0.1, 0.02), (-0.52, 0.12)])
    return over(bevel(cloth, 2), tone(poly(n, [(0, 0.6), (0.16, 0.42), (0, 0.18), (-0.16, 0.42)]), 3), bevel(pole))


@shape("hold", 48, 1)
def fang(n, t):
    """위턱의 이빨 한 줄 (뒤집어 아래턱으로도 쓴다)"""
    gum = poly(n, [(-0.95, 0.75), (-0.6, 0.98), (0.6, 0.98), (0.95, 0.75), (0.8, 0.5), (-0.8, 0.5)])
    teeth = [poly(n, [(x - w, 0.58), (x + w, 0.58), (x * 0.92, 0.58 - l)]) for x, w, l in ((-0.62, 0.16, 1.2), (-0.3, 0.12, 0.6), (0, 0.12, 0.5), (0.3, 0.12, 0.6), (0.62, 0.16, 1.2))]
    return over(bevel(gum, 2), *[bevel(m) for m in teeth])


@shape("hold", 64, 1)
def moon(n, t):
    x, y, r, a = grid(n)
    m = (r < 0.96) & (np.hypot(x - 0.36, y - 0.2) > 0.72)
    return over(bevel(m, 3), tone(m & (np.hypot(x + 0.5, y + 0.35) < 0.12), 1), tone(m & (np.hypot(x + 0.15, y + 0.76) < 0.08), 1))


@shape("hold", 32, 1)
def drop(n, t):
    x, y, r, a = grid(n)
    return over(bevel((np.hypot(x, y + 0.35) < 0.56) | poly(n, [(0, 1), (0.5, -0.12), (-0.5, -0.12)])), tone(np.hypot(x + 0.2, y + 0.3) < 0.13, 3))


@shape("hold", 32, 1)
def pillar(n, t):
    """빛기둥 (가로로 줄여 가늘게 없앤다)"""
    w = np.abs(grid(n)[0]) + noise(n, 4, 21)[:, :1] * 0.12
    return np.where(w > 0.98, 0, np.where(w > 0.74, 1, np.where(w > 0.4, 2, 3)))


@shape("hold", 48, 1)
def snow(n, t):
    out = np.zeros((n, n), int)
    for i in range(6):
        out = over(out, tone(line(n, turned([(0, 0), (0, 0.95)], 60 * i), 0.12), 2))
        for h, l in ((0.45, 0.28), (0.7, 0.2)):
            out = over(out, tone(line(n, turned([(-l, h + l * 0.8), (0, h), (l, h + l * 0.8)], 60 * i), 0.07), 1))
    return over(out, tone(grid(n)[2] < 0.2, 3), *[tone(line(n, turned([(0, 0), (0, 0.8)], 60 * i), 0.04), 3) for i in range(6)])


@shape("hold", 32, 1)
def icicle(n, t):
    """아래로 뾰족한 고드름"""
    return over(bevel(poly(n, [(-0.36, 0.9), (0.36, 0.95), (0.24, 0.1), (0, -1), (-0.26, 0.2)]), 2), tone(poly(n, [(-0.16, 0.8), (-0.02, 0.8), (-0.03, -0.3)]), 3))


@shape("hold", 48, 1)
def star(n, t):
    """네 갈래로 길게 빛나는 별"""
    x, y, r, a = grid(n)

    def s(k):
        return np.abs(x) ** 0.5 + np.abs(y) ** 0.5 < k ** 0.5
    return over(tone(np.abs(x + y) ** 0.5 + np.abs(x - y) ** 0.5 < 0.86, 1), tone(s(1), 2), tone(s(0.72), 3))


@shape("hold", 48, 1)
def hole(n, t):
    """검은 구체와 빛나는 테"""
    x, y, r, a = grid(n)
    return np.where(r < 0.62, 1, np.where(r < 0.72, 3, np.where(r < 0.9 + 0.07 * np.sin(np.radians(a * 5)), 2, 0)))


@shape("hold", 64, 3)
def lotus(n, t):
    """바닥에 피는 꽃"""
    out = np.zeros((n, n), int)
    for need, c, l, w, off in ((0.9, 8, 0.96, 0.24, 0), (0.6, 8, 0.7, 0.19, 22.5), (0, 6, 0.42, 0.14, 0)):
        if t > need:
            out = over(out, *[bevel(poly(n, turned([(0, 0.05), (w, l * 0.55), (0, l), (-w, l * 0.55)], 360 / c * i + off))) for i in range(c)])
    return over(out, tone(grid(n)[2] < 0.12, 3))


@shape("hold", 32, 1)
def leaf(n, t):
    return over(bevel(poly(n, [(0, 1), (0.42, 0.35), (0.4, -0.2), (0, -0.75), (-0.4, -0.2), (-0.42, 0.35)]), 2), tone(poly(n, [(-0.05, 0.75), (0.05, 0.75), (0.05, -1), (-0.05, -1)]), 1))


@shape("hold", 48, 1)
def skull(n, t):
    x, y, r, a = grid(n)
    m = (np.hypot(x, (y - 0.22) * 1.05) < 0.76) | poly(n, [(-0.42, -0.2), (0.42, -0.2), (0.36, -0.92), (-0.36, -0.92)])
    holes = (np.hypot((np.abs(x) - 0.32) * 1.1, y - 0.1) < 0.22) | poly(n, [(0, -0.12), (0.1, -0.36), (-0.1, -0.36)])
    gaps = m & (y < -0.55) & (np.abs(((x + 1) * 5.5) % 1 - 0.5) > 0.36)
    return np.where(holes | gaps, 0, bevel(m, 3))


@shape("hold", 48, 1)
def drum(n, t):
    """위에서 본 북: 가죽과 못, 짐승 발자국"""
    x, y, r, a = grid(n)
    nails = [bevel(np.hypot(x - 0.85 * math.sin(math.radians(30 * i)), y - 0.85 * math.cos(math.radians(30 * i))) < 0.09) for i in range(12)]
    paw = [tone(np.hypot(x - cx, y - cy) < s, 3) for cx, cy, s in ((0, -0.16, 0.24), (-0.3, 0.18, 0.12), (0, 0.32, 0.12), (0.3, 0.18, 0.12))]
    return over(np.where(r > 0.97, 0, np.where(r > 0.72, 1, 2)), *nails, *paw)


@shape("hold", 48, 1)
def jaw(n, t):
    """톱니 덫의 반쪽. 아래가 경첩"""
    x, y, r, a = grid(n)
    teeth = [bevel(poly(n, turned([(-0.13, 0), (0, 0.34), (0.13, 0)], d, 0.64))) for d in range(-75, 76, 25)]
    return over(*teeth, bevel((r > 0.52) & (r < 0.72) & (y > -0.1)))


@shape("hold", 48, 1)
def rock(n, t):
    """땅에서 솟은 돌기둥"""
    m = poly(n, [(-0.5, -1), (-0.62, -0.1), (-0.3, 0.62), (0.05, 0.98), (0.34, 0.5), (0.6, -0.2), (0.52, -1)])
    return over(bevel(m, 3), tone(poly(n, [(0.05, 0.9), (0.3, 0.45), (0.12, -0.2), (0.3, -1), (0.02, -1), (-0.06, -0.1)]), 1))


@shape("hold", 64, 3)
def frost(n, t):
    """바닥에 번지는 성에"""
    rnd = np.random.default_rng(4)
    out = np.zeros((n, n), int)
    for i in range(12):
        l, d = 0.95 if i % 2 == 0 else 0.7, 30 * i + rnd.uniform(-5, 5)
        out = over(out, tone(line(n, turned([(0, 0), (0, l)], d), 0.07), 2))
        for h in np.arange(0.3, l, 0.17):
            s = 0.2 * (1.1 - h)
            out = over(out, tone(line(n, turned([(-s, h + s), (0, h), (s, h + s)], d), 0.045), 1))
    r = grid(n)[2]
    return np.where(r < 0.25 + 0.8 * t, over(out, tone(r < 0.12, 3)), 0)


@shape("hold", 64, 1)
def comet(n, t):
    """머리가 위인 혜성"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for k, (w, l, c) in enumerate(((0.6, 1.55, 1), (0.42, 1.25, 2), (0.24, 0.85, 3))):
        u = np.clip((0.55 - y) / l, 0, 1)
        out = over(out, tone((y <= 0.55) & (u < 1) & (np.abs(x) < w * (1 - u) ** 0.8 * (0.9 + 0.1 * np.sin(y * 26 + k))), c))
    d = np.hypot(x, y - 0.55)
    return over(out, tone(d < 0.43, 1), tone(d < 0.36, 2), tone(d < 0.22, 3))


@shape("hold", 48, 1)
def cone(n, t):
    """포효: 앞(위)으로 겹겹이 퍼지는 소리결"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    d, ang = np.hypot(x, y + 1), np.degrees(np.arctan2(x, y + 1))
    jag = 0.06 * np.abs(((ang / 9) % 2) - 1)
    for o, w in ((0.55, 0.12), (1.05, 0.15), (1.6, 0.2)):
        q = (o + jag - d) / w
        out = over(out, np.where((np.abs(ang) > 40) | (q < 0) | (q > 1), 0, np.where(q < 0.35, 3, np.where(q < 0.7, 2, 1))))
    return out


@shape("hold", 32, 1)
def link(n, t):
    """사슬 고리 둘"""
    x, y, r, a = grid(n)
    d = [np.hypot(x / 0.42, (y - c) / 0.55) for c in (0.45, -0.45)]
    return over(*[bevel((k < 1) & (k > 0.5)) for k in d])


@shape("hold", 48, 1)
def eye(n, t):
    x, y, r, a = grid(n)
    m = np.abs(y) < 0.5 * (1 - np.abs(x) ** 1.6)
    return over(bevel(m, 2), tone(m & (r < 0.36), 3), tone(m & (np.abs(x) < 0.12 * (1 - (np.abs(y) / 0.42) ** 2)), 1))


@shape("hold", 48, 1)
def heart(n, t):
    """피의 서약: 단검에 꿰인 심장"""
    x, y, r, a = grid(n)
    h = (x * 1.25) ** 2 + ((y + 0.05) * 1.25 - np.sqrt(np.abs(x * 1.25)) * 0.75) ** 2 < 0.62
    return over(bevel(h, 3), tone(poly(n, [(-0.06, 0.98), (0.06, 0.98), (0.06, -0.8), (0, -1), (-0.06, -0.8)], [(-0.22, 0.76), (0.22, 0.76), (0.22, 0.66), (-0.22, 0.66)]), 1))


@shape("hold", 48, 1)
def spiral(n, t):
    """안으로 말려드는 소용돌이"""
    x, y, r, a = grid(n)
    q = (a / 360 * 3 + r * 2.6) % 1 / (0.55 * (0.35 + r))
    return np.where((r > 0.97) | (q > 1), 0, np.where(q < 0.35, 3, np.where(q < 0.7, 2, 1)))


# ── 내보내기 ──
def sheet(name):
    """프레임마다 0~3 의 칸"""
    mode, n, frames, f = SHAPES[name]
    if mode == "loop":
        return [f(n, i / frames) for i in range(frames)]
    if mode == "flow":
        return [f(n, i / (frames - 1) * 0.97) for i in range(frames)]
    grown = [f(n, (i + 1) / frames) for i in range(frames)]
    return grown + [broken(grown[-1], (i + 1) / (BREAK + 1), 31) for i in range(BREAK)]


def rgba(t, colors):
    out = np.zeros((*t.shape, 4), np.uint8)
    for k, c in enumerate(colors):
        out[t == k + 1] = (*c, 255)
    return Image.fromarray(out)


def preview():
    cols, cell, names = 9, 76, list(SHAPES)
    pal = [((23, 60, 90), (47, 190, 220), (225, 255, 250)), ((90, 18, 8), (255, 90, 31), (255, 208, 112)), ((60, 30, 90), (142, 63, 228), (227, 182, 255)), ((150, 100, 30), (255, 215, 102), (255, 251, 224))]
    half = (len(names) + 1) // 2
    img = Image.new("RGB", (cols * cell * 2, half * cell), (58, 62, 70))
    d = ImageDraw.Draw(img)
    for i, name in enumerate(names):
        ox, oy = i // half * cols * cell, i % half * cell
        for c, t in enumerate(sheet(name)[:cols]):
            im = rgba(t, pal[i % 4]).resize((cell - 6, cell - 6), Image.NEAREST)
            img.paste(im, (ox + c * cell + 3, oy + 3), im)
        d.text((ox + 4, oy + 2), name, fill=(255, 255, 0))
    out = ROOT / "build/shapes.png"
    out.parent.mkdir(exist_ok=True)
    img.save(out)
    print(out, len(names))


def write():
    dirs = [PACK / d for d in ("textures/item/shape", "models/item/shape", "items/shape")]
    for d in dirs:
        shutil.rmtree(d, ignore_errors=True)
        d.mkdir(parents=True)
    tex, models, items = dirs
    yml, count = ["# tools/gen_shapes.py 가 만든다. frames: 그림 수, mode: 넘기는 방식, grow: HOLD 에서 나타나는 장 수"], 0
    for name, (mode, n, frames, _) in SHAPES.items():
        entries = []
        for i, t in enumerate(sheet(name)):
            for k in (1, 2, 3):
                im = np.zeros((n, n, 4), np.uint8)
                im[t == k] = 255
                Image.fromarray(im).save(tex / f"{name}_{i}_{k}.png", optimize=True)
            (models / f"{name}_{i}.json").write_text(json.dumps({"parent": "minecraft:item/generated", "textures": {f"layer{k}": f"jhrpg:item/shape/{name}_{i}_{k + 1}" for k in range(3)}}))
            tints = [{"type": "minecraft:custom_model_data", "index": k, "default": c} for k, c in enumerate((0x404040, 0xA0A0A0, 0xFFFFFF))]
            entries.append({"threshold": i, "model": {"type": "minecraft:model", "model": f"jhrpg:item/shape/{name}_{i}", "tints": tints}})
        (items / f"{name}.json").write_text(json.dumps({"model": {"type": "minecraft:range_dispatch", "property": "minecraft:custom_model_data", "index": 0, "entries": entries, "fallback": entries[0]["model"]}}))
        yml.append(f"{name}: {{ frames: {len(entries)}, mode: {mode.upper()}, grow: {frames if mode == 'hold' else 0} }}")
        count += len(entries)
    YML.write_text("\n".join(yml) + "\n", encoding="utf-8", newline="\n")
    print(f"도형 {len(SHAPES)}개, 그림 {count}장")


if __name__ == "__main__":
    preview() if "--preview" in sys.argv else write()
