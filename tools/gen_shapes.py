"""권능 이펙트 그림: 계단진 도트로 된 3색 도형. 게임에서는 두께가 있는 아이템 모델로 뜬다.

  python -X utf8 tools/gen_shapes.py            팩(packs/rpg)과 plugin/src/main/resources/shapes.yml 에 쓴다
  python -X utf8 tools/gen_shapes.py --preview  build/shapes.png 만 그린다

색은 여기서 정하지 않는다. 어두움(1)·중간(2)·밝음(3) 세 겹을 따로 그려 두고, 플러그인(Shapes.java)이 겹마다 색을 입힌다.
사라질 때는 얇아지거나 조각난다. 큰 그림(VEIL)은 뒤가 비치게 반투명하다.
도형 하나는 권능 하나만 쓴다. 새 권능에는 새 도형을 그린다 (tools/check_fx.py 가 확인한다).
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
# 어두움·중간·밝음의 불투명도. 화면을 크게 덮는 그림은 뒤의 적이 보여야 한다
SOLID, GLASS = (255, 255, 255), (70, 115, 190)
VEIL = set("""fist shield wall buckler gust wheel spiral guillotine cloud accretion sunflare ink beast puff spore scope frost comet tornado firecol holy
arcane lotus ring burst crack drum hole meteorite reprisal cone brand arc crossed slab flame
web annual halo rosette eclipse shock thunderhead reaper zodiac galaxy orrery astrolabe petal""".split())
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


# ── 권능마다 하나씩인 그림 ──
def disc(n, cx, cy, s, k=1.0):
    x, y, r, a = grid(n)
    return np.hypot(x - cx, (y - cy) * k) < s


@shape("hold", 32, 1)
def chevron(n, t):
    """바닥에 켜지는 돌진 화살표"""
    return over(*[bevel(poly(n, [(-0.9, k - 0.5), (0, k + 0.3), (0.9, k - 0.5), (0.9, k - 0.85), (0, k - 0.05), (-0.9, k - 0.85)])) for k in (-0.1, 0.65)])


@shape("hold", 48, 2)
def laurel(n, t):
    """월계관"""
    out = np.zeros((n, n), int)
    for i in range(int(8 * t)):
        for s in (-1, 1):
            d = s * (165 - i * 19)
            c = (0.68 * math.sin(math.radians(d)), 0.68 * math.cos(math.radians(d)))
            leaf_ = turned([(0, 0.34), (0.13, 0.05), (0, -0.2), (-0.13, 0.05)], d - s * 62)
            out = over(out, bevel(poly(n, [(x + c[0], y + c[1]) for x, y in leaf_])))
    return out


@shape("hold", 64, 1)
def buckler(n, t):
    """위에서 본 둥근 방패: 가운데 징과 여덟 살"""
    x, y, r, a = grid(n)
    ribs = [tone(poly(n, turned([(-0.05, 0.25), (0.05, 0.25), (0.08, 0.8), (-0.08, 0.8)], 45 * i)), 3) for i in range(8)]
    rivets = [bevel(disc(n, 0.88 * math.sin(math.radians(45 * i + 22)), 0.88 * math.cos(math.radians(45 * i + 22)), 0.07)) for i in range(8)]
    return over(tone(r < 0.98, 1), tone((r < 0.8) & (r > 0.76), 3), tone(r < 0.76, 2), *ribs, *rivets, bevel(r < 0.28, 2))


@shape("hold", 48, 1)
def wall(n, t):
    """성벽 한 칸: 벽돌과 총안"""
    m = poly(n, [(-0.98, -1), (0.98, -1), (0.98, 0.5), (-0.98, 0.5)], *[[(c - 0.22, 0.4), (c + 0.22, 0.4), (c + 0.22, 0.95), (c - 0.22, 0.95)] for c in (-0.76, 0, 0.76)])
    x, y, r, a = grid(n)
    row = np.floor((y + 1) * 3.2)
    seam = (((y + 1) * 3.2) % 1 < 0.14) | (((x + row * 0.31) * 1.6) % 1 < 0.08)
    return over(bevel(m, 2), tone(m & seam & (y < 0.5), 1))


@shape("hold", 48, 1)
def crossed(n, t):
    """맞댄 칼 두 자루"""
    out = np.zeros((n, n), int)
    for s in (-1, 1):
        out = over(out, bevel(poly(n, turned([(-0.09, -0.5), (0.09, -0.5), (0.07, 0.8), (0, 1), (-0.07, 0.8)], 42 * s))), bevel(poly(n, turned([(-0.27, -0.42), (0.27, -0.42), (0.27, -0.55), (-0.27, -0.55)], 42 * s))),
                   tone(poly(n, turned([(-0.05, -0.55), (0.05, -0.55), (0.05, -0.95), (-0.05, -0.95)], 42 * s)), 1))
    return out


@shape("flow", 64, 10)
def reprisal(n, t):
    """한 바퀴를 도는 가는 칼금. 날 끝에 짧은 살이 선다"""
    x, y, r, a = grid(n)
    head, tail = 400 * min(1, t * 1.7), 400 * max(0, t * 1.5 - 0.5)
    b = a % 360
    on = (b < head) & (b > tail)
    out = np.where(on & (np.abs(r - 0.86) < 0.06), 3, np.where(on & (np.abs(r - 0.8) < 0.1), 2, 0))
    for i in range(12):
        if tail < 30 * i < head:
            out = over(out, bevel(poly(n, turned([(-0.08, 0), (0.05, 0.22), (0.1, 0)], 30 * i, 0.76))))
    return out


@shape("hold", 48, 1)
def helm(n, t):
    """강철 투구"""
    dome = poly(n, [(-0.7, -0.1), (-0.62, 0.45), (-0.3, 0.8), (0, 0.88), (0.3, 0.8), (0.62, 0.45), (0.7, -0.1), (0.62, -0.8), (0.12, -0.98), (0.12, -0.3), (-0.12, -0.3), (-0.12, -0.98), (-0.62, -0.8)])
    slit = poly(n, [(-0.55, 0.16), (-0.1, 0.04), (-0.1, -0.1), (-0.5, -0.02)], [(0.55, 0.16), (0.1, 0.04), (0.1, -0.1), (0.5, -0.02)])
    crest = poly(n, [(-0.08, 0.98), (0.08, 0.98), (0.08, 0.1), (-0.08, 0.1)])
    return np.where(slit, 0, over(bevel(dome, 3), bevel(crest)))


@shape("loop", 64, 4)
def phoenix(n, t):
    """날갯짓하는 불새. 머리가 위(앞)"""
    f = math.sin(t * 2 * math.pi) * 0.14
    out = np.zeros((n, n), int)
    for i in range(6):
        for s in (-1, 1):
            tip = (s * (0.98 - 0.09 * i), 0.42 - 0.24 * i + f)
            out = over(out, bevel(poly(n, [(s * 0.08, 0.35 - 0.08 * i), (s * 0.5, 0.5 - 0.14 * i + f / 2), tip, (s * 0.4, 0.18 - 0.14 * i)])))
    for x0, l in ((-0.22, 0.75), (0.22, 0.75), (0, 1)):
        out = over(out, bevel(poly(n, [(-0.08, -0.1), (0.08, -0.1), (x0 + 0.07, -l + 0.1), (x0, -l), (x0 - 0.07, -l + 0.1)])))
    return over(out, bevel(poly(n, [(0, 1), (0.13, 0.66), (0.17, 0.2), (0, -0.3), (-0.17, 0.2), (-0.13, 0.66)]), 2))


@shape("flow", 64)
def sunflare(n, t):
    """땅에 번지는 톱니 태양. 가운데부터 비어 간다"""
    x, y, r, a = grid(n)
    e = 0.45 + 0.55 * min(1, t * 2)
    out = np.zeros((n, n), int)
    for i in range(16):
        l = (0.98 if i % 2 == 0 else 0.72) * e
        out = over(out, bevel(poly(n, turned([(-0.13, 0.35 * e), (0.02, l * 0.75), (0.16, l), (0.13, 0.35 * e)], 22.5 * i))))
    out = over(out, tone(np.abs(r - 0.4 * e) < 0.07, 3))
    return broken(np.where(r < 0.75 * max(0, t - 0.35) / 0.65, 0, out), max(0, t - 0.6) * 1.8, 9)


@shape("hold", 64, 2)
def brand(n, t):
    """땅에 지져진 낙인: 저울과 불탄 테"""
    x, y, r, a = grid(n)
    rim = (r > 0.8) & (r < 0.95 + 0.04 * np.sin(np.radians(a * 9)))
    beam_ = poly(n, [(-0.06, 0.6), (0.06, 0.6), (0.06, -0.5), (-0.06, -0.5)], [(-0.58, 0.44), (0.58, 0.44), (0.58, 0.32), (-0.58, 0.32)], [(-0.28, -0.48), (0.28, -0.48), (0.28, -0.6), (-0.28, -0.6)])
    pans = poly(n, *[[(c - 0.26, -0.02), (c + 0.26, -0.02), (c + 0.12, -0.2), (c - 0.12, -0.2)] for c in (-0.5, 0.5)])
    cord = line(n, [(-0.72, 0), (-0.5, 0.36), (-0.28, 0)], 0.04) | line(n, [(0.72, 0), (0.5, 0.36), (0.28, 0)], 0.04)
    return np.where(r < 0.5 + 0.6 * t, over(tone(rim, 1), tone(rim & (r < 0.88), 2), tone(cord, 2), bevel(beam_), bevel(pans), tone(beam_ & shift(beam_, 1, 1), 3)), 0)


@shape("hold", 64, 1)
def silhouette(n, t):
    """달리는 사람의 그림자"""
    limb = lambda pts, w: line(n, pts, w)
    m = disc(n, 0.12, 0.74, 0.19) | limb([(0.06, 0.56), (-0.06, -0.05)], 0.3) | limb([(0.05, 0.45), (0.38, 0.22), (0.62, 0.42)], 0.13) | limb([(0, 0.42), (-0.36, 0.28), (-0.52, 0)], 0.13)
    m |= limb([(-0.04, -0.05), (0.34, -0.36), (0.26, -0.9)], 0.17) | limb([(-0.08, -0.05), (-0.3, -0.45), (-0.74, -0.68)], 0.17)
    scarf = poly(n, [(0.02, 0.58), (-0.5, 0.74), (-0.95, 0.56), (-0.5, 0.56), (-0.1, 0.44)])
    return over(tone(scarf, 2), bevel(m, 1), tone(disc(n, 0.2, 0.77, 0.05), 3))


@shape("hold", 48, 3)
def thorn(n, t):
    """땅에서 휘어 솟는 가시덩굴"""
    out = np.zeros((n, n), int)
    for x0, lean, h in ((-0.35, -0.5, 1.2), (0.3, 0.55, 1.35), (0, 0.1, 1.9)):
        h *= t
        pts = [(x0, -1), (x0 + lean * 0.7, -1 + h * 0.45), (x0 + lean * 0.35, -1 + h)]
        out = over(out, bevel(poly(n, [(x0 - 0.16, -1), (pts[1][0] - 0.1, pts[1][1]), pts[2], (pts[1][0] + 0.08, pts[1][1]), (x0 + 0.16, -1)])))
        for s in (-1, 1):
            out = over(out, tone(poly(n, [(pts[1][0], pts[1][1] - 0.1), (pts[1][0] + 0.3 * s, pts[1][1] + 0.12), (pts[1][0], pts[1][1] + 0.08)]), 3))
    return out


@shape("flow", 64)
def ink(n, t):
    """바닥에 엎질러진 먹물. 튄 방울이 멀리 간다"""
    x, y, r, a = grid(n)
    e = 1 - (1 - min(1, t * 1.6 + 0.2)) ** 3
    edge = (0.56 + 0.1 * np.sin(np.radians(a * 5)) + 0.08 * np.sin(np.radians(a * 8 + 60))) * e
    m = r < edge
    for i in range(11):
        d, far, s = 33 * i, (0.62 + 0.3 * ((i * 7) % 5) / 5) * e, 0.05 + 0.02 * (i % 3)
        m |= disc(n, far * math.sin(math.radians(d)), far * math.cos(math.radians(d)), s)
    out = np.where(m & (r > edge - 0.06), 2, np.where(m, 1, 0))
    return broken(over(out, tone(m & (np.abs(r - edge + 0.12) < 0.02), 3)), max(0, t - 0.55) * 2, 5)


@shape("hold", 48, 1)
def shuriken(n, t):
    x, y, r, a = grid(n)
    out = over(*[bevel(poly(n, turned([(-0.2, 0.05), (-0.06, 0.55), (0.24, 0.98), (0.26, 0.5), (0.2, 0.05)], 90 * i))) for i in range(4)])
    return np.where(r < 0.12, 0, over(out, tone(r < 0.3, 1), tone(np.abs(r - 0.24) < 0.04, 3)))


@shape("loop", 32, 4)
def bat(n, t):
    f = 0.42 * math.sin(t * 2 * math.pi)
    out = np.zeros((n, n), int)
    for s in (-1, 1):
        out = over(out, bevel(poly(n, [(s * 0.1, 0.2), (s * 0.5, 0.25 + f), (s * 0.98, 0.1 + f * 1.4), (s * 0.78, -0.15 + f), (s * 0.55, -0.02 + f * 0.6), (s * 0.35, -0.3 + f * 0.4), (s * 0.1, -0.2)])))
    return over(out, bevel(poly(n, [(-0.2, 0.55), (-0.08, 0.32), (0.08, 0.32), (0.2, 0.55), (0.18, 0), (0, -0.5), (-0.18, 0)])), tone(disc(n, -0.09, 0.2, 0.07) | disc(n, 0.09, 0.2, 0.07), 3))


@shape("hold", 32, 1)
def bubble(n, t):
    x, y, r, a = grid(n)
    return over(np.where((r < 0.95) & (r > 0.74), np.where(r > 0.85, 1, 2), 0), tone(disc(n, -0.35, 0.35, 0.17), 3), tone(disc(n, 0.42, -0.4, 0.1), 2))


@shape("hold", 64, 1)
def scythe(n, t):
    """사신의 낫. 날이 왼쪽으로 휜다"""
    x, y, r, a = grid(n)
    pole = poly(n, [(0.42, -1), (0.52, -1), (0.62, 0.9), (0.52, 0.9)])
    blade = (np.hypot(x - 0.5, y + 0.25) < 1.16) & (np.hypot(x - 0.62, y + 0.62) > 1.3) & (y > -0.2) & (x < 0.62)
    return over(bevel(pole), bevel(blade, 2), tone(disc(n, 0.56, 0.78, 0.1), 3))


@shape("hold", 48, 1)
def sabre(n, t):
    """휜 그림자 칼. 끝이 위"""
    x, y, r, a = grid(n)
    blade = (np.hypot(x + 1.05, y - 0.1) < 1.32) & (np.hypot(x + 1.3, y - 0.22) > 1.38) & (y > -0.5)
    return over(bevel(blade, 1), bevel(poly(n, [(-0.3, -0.42), (0.36, -0.48), (0.36, -0.6), (-0.3, -0.56)])), tone(poly(n, [(-0.06, -0.55), (0.1, -0.55), (0.02, -1), (-0.14, -1)]), 1))


@shape("loop", 48, 4)
def drill(n, t):
    """물살이 감긴 뿔. 끝이 위(앞)"""
    x, y, r, a = grid(n)
    w = np.clip((1 - y) / 2, 0, 1) * 0.72
    q = ((y * 2.4 + x / np.maximum(w, 0.05) * 0.45 - t) % 1)
    return np.where((np.abs(x) > w) | (q > 0.62), 0, np.where(q < 0.2, 3, np.where(q < 0.42, 2, 1)))


@shape("loop", 48, 4)
def wave(n, t):
    """말리는 물결 한 자락"""
    x, y, r, a = grid(n)
    top = -0.15 + 0.12 * np.sin((x * 1.5 + t) * 2 * math.pi)
    curl = (np.hypot(x - 0.25, y - 0.2) < 0.55) & (np.hypot(x - 0.4, y - 0.1) > 0.38) & (x < 0.72)
    m = (y < top) & (y > -0.95)
    return over(np.where(~m, 0, np.where(y > top - 0.14, 3, np.where(y > top - 0.42, 2, 1))), bevel(curl))


@shape("hold", 32, 1)
def beam(n, t):
    """가는 심지와 띄엄띄엄 끊긴 두 줄"""
    x, y, r, a = grid(n)
    dash = np.sin((y + 1) * 16) > -0.2
    return over(tone((np.abs(np.abs(x) - 0.72) < 0.14) & dash, 1), tone(np.abs(x) < 0.34, 2), tone(np.abs(x) < 0.16, 3))


@shape("hold", 64, 1)
def trident(n, t):
    """끝이 위를 보는 삼지창"""
    m = poly(n, [(-0.05, -1), (0.05, -1), (0.05, 0.2), (-0.05, 0.2)], [(0, 1), (0.1, 0.62), (0.06, 0.1), (-0.06, 0.1), (-0.1, 0.62)])
    side = [poly(n, [(s * 0.04, 0.02), (s * 0.44, 0.2), (s * 0.4, 0.56), (s * 0.5, 0.88), (s * 0.3, 0.6), (s * 0.32, 0.3), (s * 0.04, 0.18)]) for s in (-1, 1)]
    return over(bevel(side[0]), bevel(side[1]), bevel(m))


@shape("hold", 64, 1)
def gust(n, t):
    """돌리면 회오리가 되는 가는 물결선 셋 (가운데가 비었다)"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for i in range(3):
        b = (a - 120 * i) % 360
        rad = 0.66 + 0.28 * b / 105
        out = over(out, np.where((b < 105) & (np.abs(r - rad) < 0.035 + 0.03 * np.sin(np.radians(b / 105 * 180))), np.where(b > 75, 3, np.where(b > 35, 2, 1)), 0))
    return out


@shape("flow", 48)
def ripple(n, t):
    """물 위의 겹동심원 (끊긴 점선)"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for k, c in ((0, 3), (0.3, 2), (0.6, 1)):
        o = 0.95 * min(1, t * 1.3) - k * 0.7
        if o > 0.08:
            out = over(out, tone((np.abs(r - o) < 0.05) & (np.sin(np.radians(a * (4 + 6 * k) + 200 * k)) > -0.5 + t * 0.8), c))
    return out


@shape("loop", 48, 6)
def tentacle(n, t):
    """물속에서 감아 오르는 촉수"""
    x, y, r, a = grid(n)
    u = (y + 1) / 1.9
    mid = 0.42 * u * np.sin(u * 5 + t * 2 * math.pi) + 0.1
    w = 0.3 * np.clip(1 - u, 0, 1) ** 0.7 + 0.04
    m = (u < 1) & (np.abs(x - mid) < w)
    cup = m & (x - mid > w * 0.35) & ((y * 6) % 1 < 0.5)
    return over(bevel(m, 2), tone(cup, 3))


@shape("loop", 32, 4)
def circuit(n, t):
    """직각으로 꺾이는 마력 회로. 마디에 네모 구슬"""
    rnd = np.random.default_rng(int(t * 100) + 9)
    pts, x0 = [(0, -1.02)], 0
    for k in range(4):
        yy, x1 = -0.7 + 0.45 * k, float(rnd.choice((-0.6, -0.25, 0.25, 0.6)))
        pts += [(x0, yy), (x1, yy)]
        x0 = x1
    pts += [(x0, 0.85), (0, 0.85), (0, 1.02)]
    knots = [poly(n, [(px - 0.13, py - 0.05), (px + 0.13, py - 0.05), (px + 0.13, py + 0.05), (px - 0.13, py + 0.05)]) for px, py in pts[1:-1:2]]
    return over(tone(line(n, pts, 0.24), 1), tone(line(n, pts, 0.13), 2), *[tone(k, 3) for k in knots])


@shape("hold", 64, 2)
def beast(n, t):
    """포효하는 짐승의 얼굴"""
    x, y, r, a = grid(n)
    ax = np.abs(x)
    mane = r < 0.82 + 0.14 * np.abs(np.sin(np.radians(a * 6.5)))
    face = (np.hypot(ax * 1.15, y - 0.08) < 0.62)
    ears = poly(n, [(-0.72, 0.4), (-0.62, 0.95), (-0.3, 0.6)], [(0.72, 0.4), (0.62, 0.95), (0.3, 0.6)])
    eyes = poly(n, [(-0.46, 0.34), (-0.14, 0.16), (-0.4, 0.14)], [(0.46, 0.34), (0.14, 0.16), (0.4, 0.14)])
    mouth = np.hypot(x * 1.15, (y + 0.32) * (1.9 - t)) < 0.34
    teeth = poly(n, [(-0.26, -0.12), (-0.16, -0.12), (-0.2, -0.34)], [(0.26, -0.12), (0.16, -0.12), (0.2, -0.34)], [(-0.2, -0.56), (-0.1, -0.56), (-0.15, -0.38)], [(0.2, -0.56), (0.1, -0.56), (0.15, -0.38)])
    out = over(tone(mane, 1), tone(ears, 1), bevel(face, 3), tone(poly(n, [(-0.1, 0.06), (0.1, 0.06), (0, -0.06)]), 1))
    return over(np.where(mouth, 0, out), tone(eyes, 3), tone(teeth, 3))


@shape("hold", 48, 1)
def slab(n, t):
    """떠오른 땅 조각: 결이 층층인 납작한 판"""
    x, y, r, a = grid(n)
    m = poly(n, [(-0.95, -0.35), (-0.7, 0.5), (-0.1, 0.78), (0.62, 0.62), (0.96, 0.05), (0.7, -0.5), (0.1, -0.85), (-0.6, -0.72)])
    return over(bevel(m, 2), tone(m & (((x * 0.4 + y) * 3.1) % 1 < 0.13), 1), tone(m & (np.abs(x - 0.25 * np.sin(y * 5)) < 0.05), 3))


@shape("hold", 64, 1)
def twinaxe(n, t):
    """양날 도끼"""
    x, y, r, a = grid(n)
    pole = poly(n, [(-0.05, -1), (0.05, -1), (0.05, 0.95), (-0.05, 0.95)])
    head = (np.hypot(np.abs(x) - 0.25, y - 0.4) < 0.62) & (np.hypot(x, y - 1.25) > 0.6) & (np.hypot(x, y + 0.45) > 0.6)
    return over(bevel(pole), bevel(head, 2), tone(head & (np.hypot(np.abs(x) - 0.25, y - 0.4) > 0.5), 3), bevel(disc(n, 0, 0.4, 0.13)))


@shape("hold", 64, 1)
def fist(n, t):
    """내리치는 바위 주먹. 손마디가 아래"""
    out = bevel(poly(n, [(-0.4, 1), (0.4, 1), (0.52, 0.3), (-0.52, 0.3)]), 2)
    out = over(out, bevel(poly(n, [(-0.8, 0.4), (0.7, 0.45), (0.8, -0.3), (-0.8, -0.3)]), 3))
    for i in range(4):
        c = -0.6 + 0.4 * i
        out = over(out, bevel(poly(n, [(c - 0.2, -0.05), (c + 0.2, -0.05), (c + 0.18, -0.85), (c, -0.98), (c - 0.18, -0.85)]), 2))
    return over(out, bevel(poly(n, [(0.98, 0.35), (0.98, -0.1), (0.3, -0.42), (0.1, -0.2), (0.62, 0.1)]), 2), tone(line(n, [(-0.3, 0.95), (-0.12, 0.6), (-0.34, 0.35), (-0.1, 0.05)], 0.05), 3))


@shape("flow", 48)
def gouge(n, t):
    """도끼가 찍고 지나간 벌어진 자국과 튀는 나무쪽"""
    k = max(0, t - 0.4) / 0.6
    out = bevel(poly(n, [(-0.85, 0.5), (0.1, 0.24 * (1 - k)), (0.85, -0.45), (-0.05, -0.3 * (1 - k))]))
    for i, d in enumerate((20, 75, 130, 200, 255, 310)):
        far = 0.3 + 0.62 * t
        c = (far * math.sin(math.radians(d)), far * math.cos(math.radians(d)))
        out = over(out, bevel(poly(n, [(x + c[0], y + c[1]) for x, y in turned([(-0.07, -0.14), (0.07, -0.1), (0.04, 0.15), (-0.06, 0.1)], d * 2 + 90 * t)])))
    return broken(out, max(0, t - 0.6) * 1.8, 13)


@shape("hold", 64, 1)
def guillotine(n, t):
    """비스듬한 단두 칼날"""
    x, y, r, a = grid(n)
    top = poly(n, [(-0.9, 0.95), (0.9, 0.95), (0.9, 0.62), (-0.9, 0.62)])
    blade = poly(n, [(-0.82, 0.62), (0.82, 0.62), (0.82, -0.2), (-0.82, -0.95)])
    edge = blade & ~shift(blade, 0, -6)
    return over(bevel(top, 2), bevel(blade, 3), tone(edge, 3), *[tone(disc(n, c, 0.78, 0.08), 3) for c in (-0.6, 0, 0.6)])


@shape("loop", 64, 6)
def tornado(n, t):
    """옆에서 본 깔때기 회오리"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for i in range(9):
        cy = -0.9 + 0.22 * i
        w = 0.14 + 0.1 * i
        cx = 0.1 * math.sin(i * 0.8 + t * 2 * math.pi)
        e = np.hypot((x - cx) / w, (y - cy) / (0.05 + 0.016 * i))
        gap = np.sin((x - cx) / w * 3 + i * 2.1 + t * 2 * math.pi) > -0.35
        out = over(out, np.where((e < 1) & (e > 0.45) & gap, 1 + (i + int(t * 6)) % 3, 0))
    return out


@shape("hold", 32, 1)
def plus(n, t):
    """회복의 십자"""
    return bevel(poly(n, [(-0.28, 0.9), (0.28, 0.9), (0.28, 0.28), (0.9, 0.28), (0.9, -0.28), (0.28, -0.28), (0.28, -0.9), (-0.28, -0.9), (-0.28, -0.28), (-0.9, -0.28), (-0.9, 0.28), (-0.28, 0.28)]), 2)


@shape("hold", 32, 4)
def rune(n, t):
    """룬이 새겨진 네모 판. 장마다 글자가 다르다"""
    k = round(t * 4) - 1
    glyph = [[(-0.3, -0.5), (-0.3, 0.5), (0.3, 0.1), (-0.3, -0.1)], [(-0.35, 0.5), (0.35, -0.5), (0.35, 0.5), (-0.35, -0.5)], [(0, -0.55), (0, 0.55), (0.4, 0.15), (0, 0.15), (-0.4, 0.5)], [(-0.4, -0.4), (0, 0.55), (0.4, -0.4), (-0.4, 0.1), (0.4, 0.1)]][k]
    m = poly(n, [(-0.95, 0.7), (-0.7, 0.95), (0.7, 0.95), (0.95, 0.7), (0.95, -0.7), (0.7, -0.95), (-0.7, -0.95), (-0.95, -0.7)])
    return over(tone(m, 1), tone(m & ~shift(shift(m, 2, 2), -4, -4) & (np.maximum(*map(np.abs, grid(n)[:2])) > 0.82), 2), tone(line(n, glyph, 0.16), 3))


@shape("loop", 64, 6)
def firecol(n, t):
    """두 가닥이 꼬여 오르는 불기둥 (사이가 비었다)"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for k in (0, 1):
        ph = y * 3.6 - t * 2 * math.pi + math.pi * k
        mid, near = 0.55 * np.sin(ph), np.cos(ph)
        w = 0.17 + 0.07 * near + 0.05 * np.sin(y * 19 + k)
        q = np.abs(x - mid) / w
        out = over(out, np.where(q > 1, 0, np.where(near < -0.2, 1, np.where(q < 0.4, 3, 2))))
    return np.where(y > 0.55 + 0.4 * np.sin(x * 9 + t * 2 * math.pi), 0, out)


@shape("hold", 64, 1)
def cloud(n, t):
    """눈구름"""
    m = np.zeros((n, n), bool)
    for cx, cy, s in ((-0.55, -0.1, 0.38), (-0.15, 0.15, 0.48), (0.35, 0.05, 0.42), (0.68, -0.15, 0.28)):
        m |= disc(n, cx, cy, s)
    return bevel(m & (grid(n)[1] > -0.38), 4)


@shape("hold", 64, 1)
def meteorite(n, t):
    """별이 박힌 운석"""
    x, y, r, a = grid(n)
    m = r < 0.86 + 0.08 * np.sin(np.radians(a * 5)) + 0.05 * np.sin(np.radians(a * 9))
    pits = [over(tone(disc(n, cx, cy, s), 1), tone(disc(n, cx + 0.04, cy - 0.04, s * 0.6), 2)) for cx, cy, s in ((-0.35, 0.3, 0.2), (0.4, 0.42, 0.14), (0.05, -0.55, 0.17), (-0.55, -0.25, 0.12))]
    gem = poly(n, [(0.32, 0.2), (0.4, -0.02), (0.62, -0.1), (0.4, -0.18), (0.32, -0.4), (0.24, -0.18), (0.02, -0.1), (0.24, -0.02)])
    return over(bevel(m, 4), *pits, tone(gem, 3))


@shape("hold", 64, 1)
def accretion(n, t):
    """검은 별을 두른 부서진 고리와 부스러기"""
    x, y, r, a = grid(n)
    v = noise(n, 3, 17)
    m = (r > 0.62) & (r < 0.97) & (v > 0.3 + 0.9 * np.abs(r - 0.78))
    return np.where(~m, 0, np.where(r < 0.72, 3, np.where(r < 0.85, 2, 1)))


@shape("loop", 32, 4)
def sprite(n, t):
    """도깨비불 정령: 외눈과 초승달 뿔, 흔들리는 꼬리"""
    f = 0.2 * math.sin(t * 2 * math.pi)
    tail = poly(n, [(-0.5, -0.05), (0.5, -0.05), (0.2 + f / 2, -0.6), (f, -1), (-0.15 + f / 2, -0.55)])
    horns = poly(n, *[[(s * 0.25, 0.45), (s * 0.62, 0.98), (s * 0.5, 0.3)] for s in (-1, 1)])
    return over(tone(tail, 1), bevel(horns), bevel(disc(n, 0, 0.12, 0.55), 2), tone(disc(n, 0, 0.12, 0.24), 3), tone(disc(n, 0, 0.12, 0.11), 1))


@shape("hold", 48, 1)
def spore(n, t):
    """독 포자: 울퉁불퉁한 덩이와 떠다니는 알갱이"""
    m = disc(n, -0.2, 0.1, 0.42) | disc(n, 0.28, -0.1, 0.36) | disc(n, 0.05, -0.42, 0.26)
    dots = [bevel(disc(n, cx, cy, s)) for cx, cy, s in ((-0.75, 0.55, 0.12), (0.7, 0.55, 0.14), (0.8, -0.6, 0.1), (-0.65, -0.65, 0.13), (0.15, 0.8, 0.1))]
    return over(bevel(m, 3), tone(disc(n, 0.3, -0.05, 0.1), 3), tone(disc(n, -0.05, -0.1, 0.07), 1), *dots)


# ── 권능 연계의 마무리 ──
@shape("hold", 48, 1)
def bell(n, t):
    """종: 넓은 아랫단과 추, 띠 두 줄"""
    body = poly(n, [(-0.2, 0.72), (0.2, 0.72), (0.42, 0.5), (0.5, -0.2), (0.78, -0.55), (-0.78, -0.55), (-0.5, -0.2), (-0.42, 0.5)])
    x, y, r, a = grid(n)
    bands = body & ((np.abs(y - 0.32) < 0.05) | (np.abs(y + 0.18) < 0.05))
    loop = disc(n, 0, 0.8, 0.17) & ~disc(n, 0, 0.8, 0.08)
    return over(tone(loop, 2), bevel(disc(n, 0, -0.66, 0.17)), bevel(body, 3), tone(bands, 1), tone(poly(n, [(-0.32, 0.45), (-0.22, 0.45), (-0.3, -0.45), (-0.45, -0.45)]) & ~bands, 3))


@shape("hold", 48, 1)
def anvil(n, t):
    """모루: 뿔이 난 윗면과 벌어진 발"""
    top = poly(n, [(-0.95, 0.5), (0.7, 0.5), (0.7, 0.12), (-0.35, 0.12), (-0.55, 0.3)])
    waist = poly(n, [(-0.25, 0.14), (0.5, 0.14), (0.3, -0.35), (-0.05, -0.35)])
    foot = poly(n, [(-0.3, -0.3), (0.55, -0.3), (0.78, -0.65), (-0.53, -0.65)])
    return over(bevel(waist, 2), bevel(foot, 2), bevel(top, 2), tone(poly(n, [(-0.5, 0.46), (0.62, 0.46), (0.62, 0.38), (-0.4, 0.38)]), 3))


@shape("hold", 64, 3)
def web(n, t):
    """거미줄: 여덟 가닥과 안으로 휜 가로줄"""
    out = np.zeros((n, n), bool)
    for i in range(8):
        a, b = math.radians(45 * i), math.radians(45 * i + 45)
        out |= line(n, [(0, 0), (0.97 * t * math.sin(a), 0.97 * t * math.cos(a))], 0.045)
        for k in (0.25, 0.48, 0.71, 0.93):
            if k > t:
                continue
            m = (a + b) / 2
            out |= line(n, [(k * math.sin(a), k * math.cos(a)), (0.78 * k * math.sin(m), 0.78 * k * math.cos(m)), (k * math.sin(b), k * math.cos(b))], 0.04)
    x, y, r, a = grid(n)
    return over(tone(out, 2), tone(out & (r < 0.45), 3), tone(disc(n, 0, 0, 0.07), 1))


@shape("hold", 48, 1)
def anchor(n, t):
    """닻: 고리와 가로대, 양쪽으로 휜 갈고리"""
    x, y, r, a = grid(n)
    q = np.hypot(x, y + 0.2)
    hook = (q < 0.76) & (q > 0.56) & (y < -0.3)
    tips = poly(n, *[[(s * 0.95, -0.36), (s * 0.45, -0.36), (s * 0.74, -0.02)] for s in (-1, 1)])
    stem = poly(n, [(-0.1, 0.6), (0.1, 0.6), (0.1, -0.85), (-0.1, -0.85)], [(-0.42, 0.42), (0.42, 0.42), (0.42, 0.26), (-0.42, 0.26)])
    loop = disc(n, 0, 0.76, 0.21) & ~disc(n, 0, 0.76, 0.1)
    return over(tone(loop, 3), bevel(hook | tips | stem))


@shape("hold", 64, 3)
def annual(n, t):
    """나이테: 비뚤비뚤한 껍질 안의 겹겹 고리와 갈라진 금"""
    x, y, r, a = grid(n)
    q = np.hypot(x - 0.08, y - 0.05) * (1 + 0.05 * np.sin(np.radians(a * 5)) + 0.03 * np.cos(np.radians(a * 9))) / t
    rings = (q * 6.5) % 1 < 0.34
    split = poly(n, [(0.08, 0.05), (0.95, 0.45), (0.85, 0.62)])
    out = np.where(q > 0.93, 0, np.where(q > 0.8, 1, np.where(rings, 2, 0)))
    return np.where(split & (q < 0.93), 0, np.where((q < 0.1), 3, out))


@shape("hold", 48, 1)
def kite(n, t):
    """방패연: 네모난 종이에 둥근 구멍, 살 다섯과 꼬리 셋"""
    paper = poly(n, [(-0.6, 0.95), (0.6, 0.95), (0.6, -0.5), (-0.6, -0.5)])
    ribs = line(n, [(-0.6, 0.95), (0.6, -0.5)], 0.05) | line(n, [(0.6, 0.95), (-0.6, -0.5)], 0.05) | line(n, [(0, 0.95), (0, -0.5)], 0.05)
    tails = line(n, [(-0.45, -0.5), (-0.55, -0.75), (-0.4, -0.97)], 0.09) | line(n, [(0, -0.5), (0.1, -0.75), (-0.05, -0.97)], 0.09) | line(n, [(0.45, -0.5), (0.35, -0.75), (0.5, -0.97)], 0.09)
    brow = paper & poly(n, [(-0.6, 0.95), (0.6, 0.95), (0.6, 0.72), (-0.6, 0.72)])
    out = over(tone(tails, 3), bevel(paper, 2), tone(ribs & paper, 1), tone(brow, 3))
    return np.where(disc(n, 0, 0.22, 0.24), 0, out)


@shape("hold", 48, 1)
def hourglass(n, t):
    """모래시계: 두 유리와 받침, 떨어지다 멈춘 모래"""
    glass = poly(n, [(-0.5, 0.75), (0.5, 0.75), (0.06, 0), (-0.06, 0)], [(-0.5, -0.75), (0.5, -0.75), (0.06, 0), (-0.06, 0)])
    inner = poly(n, [(-0.36, 0.7), (0.36, 0.7), (0.02, 0.08), (-0.02, 0.08)], [(-0.36, -0.7), (0.36, -0.7), (0.02, -0.08), (-0.02, -0.08)])
    sand = poly(n, [(-0.22, 0.42), (0.22, 0.42), (0.02, 0.05), (-0.02, 0.05)], [(-0.34, -0.7), (0.34, -0.7), (0, -0.32)])
    caps = poly(n, [(-0.66, 0.95), (0.66, 0.95), (0.66, 0.74), (-0.66, 0.74)], [(-0.66, -0.95), (0.66, -0.95), (0.66, -0.74), (-0.66, -0.74)])
    return over(np.where(inner, 0, tone(glass, 2)), tone(sand, 3), bevel(caps, 1))


# ── 전설 권능마다 하나씩 더하는 큰 그림 ──
@shape("hold", 64, 3)
def halo(n, t):
    """심판의 후광: 가운데가 빈 겹고리와 길고 짧은 햇살"""
    x, y, r, a = grid(n)
    ray = [bevel(poly(n, turned([(-0.055, 0), (0, 0.34 if i % 2 == 0 else 0.18), (0.055, 0)], 15 * i, 0.64))) for i in range(24)]
    return np.where(r > 1.05 - t, over(*ray, tone(np.abs(r - 0.6) < 0.05, 2), tone(np.abs(r - 0.6) < 0.018, 3), tone(np.abs(r - 0.48) < 0.02, 1)), 0)


@shape("hold", 64, 3)
def rosette(n, t):
    """밖을 겨눈 칼 열두 자루가 이룬 꽃"""
    out = tone(np.abs(grid(n)[2] - 0.34) < 0.03, 2)
    for i in range(12):
        l = (0.98 if i % 2 == 0 else 0.76) * (0.5 + 0.5 * t)
        out = over(out, bevel(poly(n, turned([(-0.055, 0.34), (0.055, 0.34), (0.05, l - 0.12), (0, l), (-0.05, l - 0.12)], 30 * i))), tone(poly(n, turned([(-0.12, 0.4), (0.12, 0.4), (0.12, 0.35), (-0.12, 0.35)], 30 * i)), 3))
    return out


@shape("hold", 64, 1)
def crown(n, t):
    """군주의 왕관: 불꽃처럼 솟은 다섯 뿔과 보석 띠"""
    m = poly(n, [(-0.8, -0.7), (0.8, -0.7), (0.92, 0.35), (0.6, -0.05), (0.48, 0.65), (0.2, 0.05), (0, 0.98), (-0.2, 0.05), (-0.48, 0.65), (-0.6, -0.05), (-0.92, 0.35)])
    gem = [bevel(poly(n, [(c, -0.32), (c + 0.1, -0.46), (c, -0.6), (c - 0.1, -0.46)])) for c in (-0.55, -0.28, 0, 0.28, 0.55)]
    return over(bevel(m, 3), tone(poly(n, [(-0.78, -0.26), (0.78, -0.26), (0.78, -0.66), (-0.78, -0.66)]), 1), *gem)


@shape("hold", 32, 1)
def petal(n, t):
    """불붙은 꽃잎. 끝이 갈라졌다"""
    m = poly(n, [(0, -1), (0.46, -0.35), (0.62, 0.35), (0.36, 0.95), (0.02, 0.6), (-0.32, 0.98), (-0.62, 0.35), (-0.46, -0.35)])
    return over(bevel(m, 2), tone(line(n, [(0, -0.9), (0, 0.4)], 0.08), 3), tone(line(n, [(0, -0.4), (0.3, 0.3)], 0.05) | line(n, [(0, -0.4), (-0.3, 0.3)], 0.05), 1))


@shape("hold", 64, 3)
def eclipse(n, t):
    """달이 삼킨 해: 검은 원과 새어 나오는 빛살"""
    x, y, r, a = grid(n)
    q = np.radians(a)
    edge = (0.72 + 0.12 * np.sin(q * 9) + 0.1 * np.sin(q * 14 + 1) + 0.05 * np.sin(q * 23)) * (0.4 + 0.6 * t)
    return np.where(r < 0.5 * (0.4 + 0.6 * t), 1, np.where(r < 0.56 * (0.4 + 0.6 * t), 3, np.where(r < edge, 2, 0)))


@shape("hold", 48, 1)
def mask(n, t):
    """그림자의 탈: 가늘게 웃는 여우 얼굴"""
    m = poly(n, [(-0.9, 0.98), (-0.42, 0.62), (0.42, 0.62), (0.9, 0.98), (0.8, 0.05), (0.34, -0.62), (0, -0.96), (-0.34, -0.62), (-0.8, 0.05)])
    holes = poly(n, *[[(0.14 * s, 0.06), (0.4 * s, 0.34), (0.66 * s, 0.32), (0.42 * s, 0.08)] for s in (-1, 1)])
    mark = poly(n, *[[(0.6 * s, -0.02), (0.26 * s, -0.16), (0.56 * s, -0.14)] for s in (-1, 1)], [(0, 0.56), (0.09, 0.32), (0, 0.14), (-0.09, 0.32)])
    return np.where(holes, 0, over(bevel(m, 2), tone(mark, 3), tone(line(n, [(-0.26, -0.44), (0, -0.62), (0.26, -0.44)], 0.07), 1)))


@shape("flow", 64)
def shock(n, t):
    """소리를 넘을 때의 충격 고리: 바깥으로 삐친 물보라. 가운데는 늘 비어 있다"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for i in range(20):
        l = 0.1 + 0.16 * ((i * 7) % 5) / 4
        out = over(out, bevel(poly(n, turned([(-0.1, 0), (0.12, l), (0.1, 0)], 18 * i, 0.72))))
    w = 0.1 * (1 - t) + 0.02
    return broken(over(out, tone(np.abs(r - 0.72) < w, 2), tone(np.abs(r - 0.74) < w * 0.45, 3)), max(0, t - 0.35) * 1.4, 13)


@shape("loop", 64, 4)
def thunderhead(n, t):
    """번개를 품은 먹구름: 배가 번쩍인다"""
    x, y, r, a = grid(n)
    out = np.zeros((n, n), int)
    for cx, cy, s in ((-0.62, -0.02, 0.3), (0.64, 0, 0.3), (-0.3, 0.2, 0.4), (0.32, 0.22, 0.38), (0, 0.36, 0.4), (0, -0.02, 0.42)):
        q = np.hypot(x - cx, (y - cy) * 1.15) / s
        out = over(out, np.where(q > 1, 0, np.where(q > 0.82, 1, np.where(y - cy > 0.12, 2, 1))))
    k = int(t * 4)
    x0 = (-0.45, 0.3, -0.05, 0.5)[k]
    return over(out, tone(line(n, [(x0, 0.1), (x0 + 0.13, -0.24), (x0 - 0.06, -0.4), (x0 + 0.1, -0.92)], 0.08), 3), tone((out > 0) & (np.hypot(x - x0, y + 0.1) < 0.22), 3))


@shape("hold", 64, 4)
def peak(n, t):
    """솟구친 봉우리: 결을 따라 녹은 바위가 흐른다"""
    h = -1 + 1.98 * t
    m = poly(n, [(-0.8, -1), (-0.5, -0.4 * t - 0.3), (-0.3, h * 0.55), (-0.02, h), (0.2, h * 0.7), (0.42, h * 0.2 - 0.2), (0.8, -1)])
    vein = line(n, [(0, h - 0.3), (-0.12, h * 0.35 - 0.2), (0.12, -0.3), (-0.05, -1)], 0.11) | line(n, [(0.12, -0.3), (0.42, -0.95)], 0.08) | line(n, [(-0.12, h * 0.35 - 0.2), (-0.45, -0.9)], 0.07)
    return over(bevel(m, 3), tone(m & shift(m, -2, 0) & shift(m, 2, 0) & vein, 3))


@shape("hold", 64, 3)
def reaper(n, t):
    """두건을 쓴 처형자: 빈 얼굴에 눈 둘, 뜯긴 옷자락"""
    robe = poly(n, [(0, 0.98), (0.3, 0.8), (0.36, 0.46), (0.78, 0.24), (0.96, -0.5), (0.72, -0.34), (0.66, -0.98), (0.42, -0.62), (0.2, -1), (0, -0.66), (-0.2, -1), (-0.42, -0.62), (-0.66, -0.98), (-0.72, -0.34), (-0.96, -0.5), (-0.78, 0.24), (-0.36, 0.46), (-0.3, 0.8)])
    x, y, r, a = grid(n)
    face = np.hypot(x / 0.2, (y - 0.6) / 0.24) < 1
    eyes = poly(n, *[[(0.03 * s, 0.56), (0.15 * s, 0.66), (0.12 * s, 0.55)] for s in (-1, 1)])
    fold = line(n, [(-0.2, 0.3), (-0.34, -0.6)], 0.05) | line(n, [(0.2, 0.3), (0.34, -0.6)], 0.05) | line(n, [(0, 0.26), (0, -0.55)], 0.05)
    return np.where(y > 1 - 2.1 * t, over(np.where(robe, 2, 0), bevel(robe, 2), tone(robe & fold, 1), tone(face, 1), tone(eyes, 3)), 0)


@shape("hold", 64, 3)
def zodiac(n, t):
    """별자리판: 별을 이은 금과 눈금 테"""
    x, y, r, a = grid(n)
    out = over(tone(np.abs(r - 0.95) < 0.03, 2), tone((r > 0.84) & (r < 0.92) & ((a % 15) < 3), 1), tone(np.abs(r - 0.82) < 0.015, 1))
    spots = [(-0.62, 0.3), (-0.3, 0.56), (0.02, 0.36), (0.36, 0.6), (0.62, 0.2), (0.3, -0.06), (0.46, -0.52), (0, -0.66), (-0.2, -0.24), (-0.6, -0.4)]
    for i, j in ((0, 1), (1, 2), (2, 3), (3, 4), (4, 5), (5, 6), (6, 7), (7, 8), (8, 9), (8, 2), (5, 8)):
        out = over(out, tone(line(n, [spots[i], spots[j]], 0.035), 1))
    for i, (cx, cy) in enumerate(spots):
        s = 0.16 if i % 3 == 0 else 0.1
        out = over(out, tone(poly(n, [(cx + (s if k % 2 == 0 else s * 0.35) * math.sin(math.pi * k / 4), cy + (s if k % 2 == 0 else s * 0.35) * math.cos(math.pi * k / 4)) for k in range(8)]), 3))
    return np.where(r < 0.3 + 0.75 * t, out, 0)


@shape("hold", 64, 3)
def galaxy(n, t):
    """두 팔을 벌린 은하와 흩어진 별"""
    x, y, r, a = grid(n)
    arm = (a / 180 + r * 1.9) % 1
    w = 0.42 * (1.05 - r)
    stars = np.random.default_rng(17).random((n, n)) > 0.978
    out = over(tone(stars & (r < 0.97), 3), np.where((arm < w) & (r < 0.96), np.where(arm < w * 0.35, 3, np.where(arm < w * 0.7, 2, 1)), 0), tone(r < 0.22, 2), tone(r < 0.13, 3))
    return np.where(r < 0.25 + 0.8 * t, out, 0)


@shape("hold", 64, 3)
def orrery(n, t):
    """행성의 길: 가는 고리 셋 위의 크고 작은 별"""
    x, y, r, a = grid(n)
    out = over(*[tone(np.abs(r - q) < 0.02, 2) for q in (0.9, 0.68, 0.46)])
    for q, d, s in ((0.9, 20, 0.09), (0.9, 200, 0.06), (0.68, 110, 0.12), (0.68, 290, 0.05), (0.46, 60, 0.07), (0.46, 240, 0.09)):
        out = over(out, bevel(disc(n, q * math.sin(math.radians(d)), q * math.cos(math.radians(d)), s)))
    return np.where(r > 1.05 - t, out, 0)


@shape("hold", 64, 3)
def astrolabe(n, t):
    """정령을 부르는 별시계: 눈금 테, 세 초승달, 겹삼각"""
    x, y, r, a = grid(n)
    out = over(tone(np.abs(r - 0.93) < 0.035, 2), tone((r > 0.76) & (r < 0.86) & ((a % 30) < 5), 3))
    out = over(out, *[tone(line(n, [turned([(0, 0.72)], 120 * i + 60 * k)[0] for i in range(4)], 0.035), 1 + k) for k in (0, 1)])
    for i in range(3):
        cx, cy = turned([(0, 0.5)], 120 * i)[0]
        out = over(out, bevel((np.hypot(x - cx, y - cy) < 0.16) & (np.hypot(x - cx * 1.2, y - cy * 1.2) > 0.13)))
    return np.where(r < 0.3 + 0.75 * t, out, 0)


# ── 활의 발사체 (tools/gen_effects.py 가 Effekseer 로 그려 둔 것) ──
def drawn(path):
    im = np.asarray(Image.open(path).convert("LA"))
    n = im.shape[0]
    t = np.where(im[..., 1] == 0, 0, np.searchsorted((0, 130, 210), im[..., 0], "right"))
    frames = [t[:, i:i + n] for i in range(0, im.shape[1], n)]
    flow = path.stem.endswith("pop")
    SHAPES[path.stem] = ("flow" if flow else "loop", n, len(frames), lambda _, q: frames[round(q / 0.97 * (len(frames) - 1)) if flow else round(q * len(frames))])


for f in sorted((ROOT / "assets/shots").glob("*.png")): drawn(f)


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
    cols, cell, names = 7, 64, list(SHAPES)
    pal = [((23, 60, 90), (47, 190, 220), (225, 255, 250)), ((90, 18, 8), (255, 90, 31), (255, 208, 112)), ((60, 30, 90), (142, 63, 228), (227, 182, 255)), ((150, 100, 30), (255, 215, 102), (255, 251, 224))]
    half = (len(names) + 2) // 3
    img = Image.new("RGB", (cols * cell * 3, half * cell), (58, 62, 70))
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
                im[t == k] = (255, 255, 255, (GLASS if name in VEIL else SOLID)[k - 1])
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
