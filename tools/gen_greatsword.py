"""정현공책RPG 3D 대검 '잿불' — 도트 설계도 + 두께 지도를 큐브 모델로 쌓아 packs/rpg 에 생성한다.

사용법 (MNSEVER 폴더에서):  python tools/gen_greatsword.py
출력: models/textures/items 의 weapon/greatsword (모델 json 은 블록벤치에서 바로 열린다)
미리보기: build/greatsword_preview.png

설계도 좌표: x 는 검 중심에서의 거리(칸), y 는 자루 끝(0)에서 칼끝(H)까지. 한 칸 = PX 모델 단위.
칸마다 색(색상표의 단계)과 반두께(h)를 정하고, 두께가 같은 칸을 직사각형으로 묶어 큐브 하나로 만든다.
glow 칸은 light_emission 큐브 + 움직이는 텍스처라서 어두운 곳에서도 빛난다.
"""
import json, math, random
from pathlib import Path
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "packs/rpg/assets/jhrpg"
W, H, PX, FRAMES = 64, 120, 0.4, 8
TW, TH = 64, 128
CX = W / 2

# 어두움 → 밝음. 그림자는 차갑게, 빛은 따뜻하게 색조를 옮긴다
STEEL = [(17, 15, 24), (28, 26, 38), (42, 40, 54), (62, 60, 76), (92, 90, 106), (138, 134, 144), (192, 186, 186), (240, 232, 220)]
BRASS = [(44, 22, 26), (82, 42, 30), (128, 72, 34), (178, 112, 42), (222, 160, 62), (250, 210, 112), (255, 242, 190)]
LEATHER = [(24, 13, 18), (46, 22, 24), (74, 34, 30), (106, 52, 38), (140, 76, 50)]
EMBER = [(120, 20, 14), (186, 40, 14), (236, 84, 18), (255, 142, 36), (255, 200, 84), (255, 244, 190)]


# 날밑 문양의 오른쪽 절반 (위에서 아래로), 왼쪽은 거울상
RUNE = ["..#.....", "...#..#.", "....##..", "...##...", "..#..#..", "...##...", "..#.....", "..#....."]


class Art:
    def __init__(self):
        self.rgb = np.zeros((H, W, 3), float)
        self.h = np.zeros((H, W))              # 반두께, 0 = 빈칸
        self.glow = np.full((H, W), -1.0)      # 0~1 = 불씨 밝기

    def put(self, ix, y, ramp, t, h, glow=None):
        if not (0 <= ix < W and 0 <= y < H):
            return
        self.rgb[y, ix] = ramp[max(0, min(len(ramp) - 1, int(round(t))))]
        self.h[y, ix] = h
        self.glow[y, ix] = -1 if glow is None else max(0, min(1, glow))


def blade_half_width(y):
    """y 칸에서 칼날 반폭. 위로 갈수록 넓어지는 잎 모양 + 불꽃처럼 들린 미늘"""
    if y < 38: return 5.5
    if y < 45: return 5.5 + (y - 38) * 1.0              # 날밑 돌기
    if y < 50: return 12.5 - (y - 45) * 0.95
    if y < 96:
        f = ((y - 50) % 15.4) / 15.4                    # 미늘 3단: 천천히 벌어졌다가 뚝 끊긴다
        return 7.4 + (y - 50) / 46 * 2.6 + max(0, f - 0.35) ** 1.5 * 6.5
    t = (y - 96) / (H - 1 - 96)
    return 10.4 * (1 - t) ** 0.8 + 0.4


def blade(a):
    for y in range(33, H):
        w = blade_half_width(y)
        for ix in range(W):
            x = ix + 0.5 - CX
            d = w - abs(x)
            if d < 0: continue
            left = x < 0                                # 왼쪽 위에서 빛이 온다
            tip = max(0, (y - 97) / 22)
            if d < 1:                                   # 날
                a.put(ix, y, STEEL, 7 if left else 5.6, 0.18)
            elif d < 2:
                a.put(ix, y, STEEL, 6 if left else 4.4, 0.34)
            elif d < 3.1:                               # 경사면: 비스듬한 반사광
                band = ((y + (ix if left else -ix)) // 7) % 4 == 0
                a.put(ix, y, STEEL, (4.4 if left else 3) + band, 0.5)
            elif d < 4.1 and tip < 0.8:     # 놋쇠 상감 선
                a.put(ix, y, BRASS, (4 if left else 2.6) + (1 if y % 9 == 0 else 0), 0.62)
            else:                                       # 검은 몸통
                n = random.Random(ix * 7919 + y * 104729).random()
                a.put(ix, y, STEEL, (1.7 if left else 0.9) + (n > 0.86) - (n < 0.1), 0.78)


def cracks(a):
    """중심 홈과 거기서 갈라진 불씨 금. 몸통보다 얕게 파서 홈처럼 보인다"""
    rnd = random.Random(20)

    def ember(x, y, g):
        for ix in {int(math.floor(CX + x))}:
            if 0 <= y < H and a.h[y, ix] >= 0.75:
                a.put(ix, y, EMBER, g * 5, 0.66, g)

    for y in range(44, 106):
        g = 0.95 - 0.35 * abs((y - 75) / 31)
        for x in (-0.5, 0.5): ember(x, y, g)
    for y0 in range(54, 98, 9):                         # 잔금: 위로 비스듬히
        for s in (-1, 1):
            x, y = 1.5 * s, y0 + (4 if s > 0 else 0)
            for k in range(rnd.randint(6, 9)):
                ember(x, y, 0.8 - k * 0.07)
                if rnd.random() < 0.62: x += s
                if rnd.random() < 0.75: y += 1
    for y, row in enumerate(RUNE):                      # 날밑에 새긴 문양
        for k, ch in enumerate(row):
            if ch == "#":
                for ix in (32 + k, 31 - k): a.put(ix, 48 - y, BRASS, 5 if ix < 32 else 3.6, 0.78)
    for r in range(4):                                  # 칼끝 별
        for sx, sy in ((r, 0), (-r, 0), (0, r), (0, -r)):
            for ix in (31, 32):
                if a.h[104 + sy, ix + sx] > 0.6: a.put(ix + sx, 104 + sy, EMBER, 5 - r, 0.7, 1 - r * 0.2)


def stroke(a, pts, r0, r1, ramp, h0, h1):
    """점을 따라 굵기가 줄어드는 뿔. 위쪽 밝고 아래쪽 어둡게, 가운데가 두껍다"""
    best = {}
    n = len(pts)
    for i, (px, py) in enumerate(pts):
        t = i / (n - 1)
        r = r0 + (r1 - r0) * t
        for y in range(int(py - r) - 1, int(py + r) + 2):
            for ix in range(int(CX + px - r) - 1, int(CX + px + r) + 2):
                dx, dy = ix + 0.5 - CX - px, y + 0.5 - py
                q = math.hypot(dx, dy) / r
                if q <= 1 and q < best.get((ix, y), (9,))[0]: best[ix, y] = (q, t, dx / r, dy / r)
    for (ix, y), (q, t, dx, dy) in best.items():
        light = 3 + 2.2 * dy - 1.1 * dx - (1.4 if q > 0.8 and dy < 0 else 0)
        if (int(t * 26) % 5) == 0 and 0.12 < t < 0.8: light -= 1.3     # 마디 홈
        full = h0 + (h1 - h0) * t
        a.put(ix, y, ramp, light, max(0.2, round(full * (1 if q < 0.55 else 0.68) * 4) / 4))


def gem(a, cy, r, h, rim):
    for y in range(int(cy - r - 3), int(cy + r + 4)):
        for ix in range(W):
            x, dy = ix + 0.5 - CX, y + 0.5 - cy
            d = abs(x) + abs(dy) * 0.8
            if d <= r:
                f = 0.5 + (0.3 if dy > 0 else -0.12) + (0.18 if x < 0 else 0) - (d / r) * 0.12
                if d < r * 0.3: f = 1
                a.put(ix, y, EMBER, f * 5, h if d < r * 0.66 else h * 0.86, f)
            elif d <= r + rim:
                a.put(ix, y, BRASS, 3 + (1.6 if dy > 0 else -1) + (0.8 if x < 0 else -0.4), h * 0.76)


def hilt(a):
    for y in range(8, 28):                              # 손잡이: 비스듬히 감은 가죽
        for ix in range(W):
            x = ix + 0.5 - CX
            if abs(x) > 2.6: continue
            wrap = (y + ix) % 5
            t = 2.6 - 0.65 * x + (-1.6 if wrap == 0 else 0.9 if wrap == 1 else 0)
            a.put(ix, y, LEATHER, t, 0.95 if abs(x) < 1.6 else 0.62)
    for y0, r in ((8, 3.6), (17, 3.1), (26, 3.8)):      # 놋쇠 고리
        for y in (y0, y0 + 1):
            for ix in range(W):
                x = ix + 0.5 - CX
                if abs(x) <= r: a.put(ix, y, BRASS, 3.2 - 0.5 * x + (y - y0) * 1.2, 1.15 if abs(x) < r - 1 else 0.8)
    line = lambda f, n=60: [f(i / (n - 1)) for i in range(n)]
    for s in (-1, 1):
        # 날밑: 위로 치솟는 큰 뿔, 아래로 말린 작은 뿔
        stroke(a, line(lambda t: (s * (4 + 20 * t - 2.5 * t ** 3), 31 - 3.8 * math.sin(math.pi * t * 0.8) + 19 * t ** 2.4)), 4.1, 0.75, BRASS, 1.5, 0.4)
        stroke(a, line(lambda t: (s * (3 + 10.5 * t - 3 * t * t), 29 - 9.5 * t ** 1.5)), 2.5, 0.7, BRASS, 1.1, 0.4)
        # 검은 강철 깃: 큰 뿔 안쪽
        stroke(a, line(lambda t: (s * (7 + 8 * t), 34 + 13 * t ** 1.3)), 1.9, 0.6, STEEL, 0.8, 0.3)
        # 자루 끝 갈고리
        stroke(a, line(lambda t: (s * (1.5 + 4.5 * math.sin(math.pi * t * 0.75)), 6.6 - 5.6 * t)), 1.8, 0.7, BRASS, 0.95, 0.45)
    gem(a, 32, 4.3, 1.85, 1.8)
    gem(a, 4.4, 2.2, 1.2, 1.1)


def cross_guard(a):
    """앞뒤(z)로도 뻗는 작은 뿔. 옆에서 봐도 납작하지 않게 한다"""
    line = lambda f, n=50: [f(i / (n - 1)) for i in range(n)]
    for s in (-1, 1):
        stroke(a, line(lambda t: (s * (3 + 7 * t), 25.5 - 2.5 * math.sin(math.pi * t) + 5 * t ** 2.2)), 2.4, 0.7, BRASS, 0.9, 0.35)


def rects(a):
    """같은 두께 칸을 큰 직사각형부터 묶는다 → (x0, y0, x1, y1, h, glow)"""
    key = np.round(a.h, 2) * 10 + (a.glow >= 0) * 1000
    left = a.h > 0
    out = []
    while left.any():
        best = (0,)
        heights = np.zeros(W, int)
        for y in range(H):
            for x in range(W):
                heights[x] = 0 if not left[y, x] else heights[x] + 1 if y and left[y - 1, x] and key[y - 1, x] == key[y, x] else 1
            for x in range(W):
                m = heights[x]
                if not m: continue
                for x2 in range(x, W):
                    if not heights[x2] or key[y, x2] != key[y, x]: break
                    m = min(m, heights[x2])
                    if m * (x2 - x + 1) > best[0]: best = (m * (x2 - x + 1), x, y - m + 1, x2 + 1, y + 1)
        _, x0, y0, x1, y1 = best
        out.append((x0, y0, x1, y1, float(a.h[y0, x0]), bool(a.glow[y0, x0] >= 0)))
        left[y0:y1, x0:x1] = False
    return out


def elements(a, swap, uv_x):
    """swap: x 와 z 를 바꿔 90도 돌린 판. uv_x: 텍스처에서 이 판이 시작하는 칸"""
    out = []
    u = lambda x: round((x + uv_x) * 16 / TW, 4)
    v = lambda y: round((TH - y) * 16 / TH, 4)
    c = lambda n: round(n, 3)
    for x0, y0, x1, y1, h, glow in rects(a):
        tex = "#glow" if glow else "#main"
        X0, X1, Y0, Y1 = 8 + (x0 - CX) * PX, 8 + (x1 - CX) * PX, -16 + y0 * PX, -16 + y1 * PX
        solid = lambda ys, xs: bool((a.h[ys, xs] >= h).all()) if a.h[ys, xs].size else False
        f = {}
        front, back = [u(x0), v(y1), u(x1), v(y0)], [u(x1), v(y1), u(x0), v(y0)]
        side = {"lo": x0 == 0 or not solid(slice(y0, y1), x0 - 1), "hi": x1 == W or not solid(slice(y0, y1), x1)}
        lo, hi = [u(x0), v(y1), u(x0 + 1), v(y0)], [u(x1 - 1), v(y1), u(x1), v(y0)]
        if swap: f["west"], f["east"] = front, back
        else: f["south"], f["north"] = front, back
        if side["lo"]: f["north" if swap else "west"] = lo
        if side["hi"]: f["south" if swap else "east"] = hi
        rot = {"rotation": 90} if swap else {}
        if y1 == H or not solid(y1, slice(x0, x1)): f["up"] = [u(x0), v(y1), u(x1), v(y1 - 1)]
        if y0 == 0 or not solid(y0 - 1, slice(x0, x1)): f["down"] = [u(x0), v(y0 + 1), u(x1), v(y0)]
        faces = {k: {"uv": q, "texture": tex, **(rot if k in ("up", "down") else {})} for k, q in f.items()}
        frm, to = ([8 - h, Y0, X0], [8 + h, Y1, X1]) if swap else ([X0, Y0, 8 - h], [X1, Y1, 8 + h])
        e = {"from": [c(n) for n in frm], "to": [c(n) for n in to], "faces": faces}
        if glow: e.update(light_emission=15, shade=False)
        out.append(e)
    return out


def display():
    """검이 y 축으로 서 있으므로 바닐라 handheld(대각선 그림)보다 z 를 45도 덜 돌리고, 손잡이가 손에 오게 민다"""
    grip = -16 + 17 * PX - 8                             # 모델 중심에서 손잡이까지

    def held(rx, ry, rz, base, scale, hand):
        z, y, x = (math.radians(n) for n in (rz, ry, rx))
        dx, dy, dz = -math.sin(z), math.cos(z), 0.0       # 칼날 방향을 Rz → Ry → Rx 로 돌린다
        dx, dz = dx * math.cos(y), -dx * math.sin(y)
        dy, dz = dy * math.cos(x) - dz * math.sin(x), dy * math.sin(x) + dz * math.cos(x)
        k = hand - grip * scale
        return {"rotation": [rx, ry, rz], "translation": [round(b + d * k, 2) for b, d in zip(base, (dx, dy, dz))], "scale": [scale] * 3}

    third, first = held(0, -90, 10, (0, 4, 0.5), 0.92, -4.6), held(0, -90, -20, (1.13, 3.2, 1.13), 0.62, -4.2)
    left = lambda d: {**d, "rotation": [d["rotation"][0], 90, -d["rotation"][2]]}
    return {"thirdperson_righthand": third, "thirdperson_lefthand": left(third),
            "firstperson_righthand": first, "firstperson_lefthand": left(first),
            "gui": {"rotation": [0, 0, -45], "translation": [0, 0, 0], "scale": [0.46] * 3},
            "ground": {"rotation": [0, 0, -45], "translation": [0, 4, 0], "scale": [0.45] * 3},
            "fixed": {"rotation": [0, 180, 45], "translation": [0, 0, 0], "scale": [0.62] * 3}}


def textures(a, b):
    """main 은 정지 그림, glow 는 불씨가 칼끝으로 흐르는 FRAMES 장"""
    # 두 번째 판(가로 24칸)은 첫 판의 빈 오른쪽 아래가 아니라 별도 텍스처 폭에 붙인다
    main = np.zeros((TH, TW * 2, 4), np.uint8)
    glow = np.zeros((TH * FRAMES, TW * 2, 4), np.uint8)
    for art, ox in ((a, 0), (b, TW)):
        for y, x in zip(*np.nonzero(art.h > 0)):
            row = TH - 1 - y
            main[row, ox + x] = (*art.rgb[y, x], 255)
            for f in range(FRAMES):
                g = art.glow[y, x]
                rgb = art.rgb[y, x]
                if g >= 0:
                    w = 0.5 + 0.5 * math.sin(2 * math.pi * (y / 30 - f / FRAMES))
                    rgb = EMBER[int(round(max(0, min(1, g * 0.72 + 0.34 * w)) * 5))]
                glow[f * TH + row, ox + x] = (*rgb, 255)
    return Image.fromarray(main), Image.fromarray(glow)


# ── 미리보기 ──

def rot(rx, ry, rz):
    x, y, z = (math.radians(n) for n in (rx, ry, rz))
    X = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    Y = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    Z = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return X @ Y @ Z


CORNERS = {  # 면의 왼쪽 위, 오른쪽 위, 왼쪽 아래 꼭짓점 (0=from, 1=to)
    "south": ((0, 1, 1), (1, 1, 1), (0, 0, 1)), "north": ((1, 1, 0), (0, 1, 0), (1, 0, 0)),
    "west": ((0, 1, 0), (0, 1, 1), (0, 0, 0)), "east": ((1, 1, 1), (1, 1, 0), (1, 0, 1)),
    "up": ((0, 1, 0), (1, 1, 0), (0, 1, 1)), "down": ((0, 0, 1), (1, 0, 1), (0, 0, 0))}


def quads(model, main, glow):
    """모델 json 을 그대로 읽어 (원점, 가로, 세로, 색 배열, 발광) 목록으로"""
    tex = {"#main": np.asarray(main), "#glow": np.asarray(glow)[:TH]}
    for e in model["elements"]:
        p = (e["from"], e["to"])
        for side, face in e["faces"].items():
            o, a, b = (np.array([p[c[i]][i] for i in range(3)], float) - 8 for c in CORNERS[side])
            u0, v0, u1, v1 = face["uv"]
            t = tex[face["texture"]]
            sx, sy = t.shape[1] / 16, t.shape[0] / 16
            xs, ys = sorted((round(u0 * sx), round(u1 * sx))), sorted((round(v0 * sy), round(v1 * sy)))
            img = t[ys[0]:ys[1], xs[0]:xs[1], :3]
            if u1 < u0: img = img[:, ::-1]
            if v1 < v0: img = img[::-1]
            if face.get("rotation") == 90: img = np.rot90(img, -1)
            yield o, a - o, b - o, img, "light_emission" in e


def render(qs, m, t, size, scale, bg=(58, 60, 70)):
    """m 으로 돌리고 t 만큼 민 뒤 +z 쪽에서 본 직교 투영"""
    w, h = size
    img, zb = np.full((h, w, 3), bg, float), np.full((h, w), -1e9)
    sun = np.array([-0.45, 0.7, 0.55]); sun /= np.linalg.norm(sun)
    for o, a, b, tex, emit in qs:
        o, a, b = m @ o + t, m @ a, m @ b
        n = np.cross(b, a); n /= np.linalg.norm(n) + 1e-9
        if n[2] <= 0.001: continue
        k = 1 if emit else 0.55 + 0.45 * max(0, n @ sun)
        P = np.array([o, o + a, o + b, o + a + b])
        sx, sy = w / 2 + P[:, 0] * scale, h / 2 - P[:, 1] * scale
        x0, x1, y0, y1 = max(0, int(sx.min())), min(w, int(sx.max()) + 2), max(0, int(sy.min())), min(h, int(sy.max()) + 2)
        if x0 >= x1 or y0 >= y1: continue
        X, Y = np.meshgrid(np.arange(x0, x1) + 0.5, np.arange(y0, y1) + 0.5)
        M = np.array([[a[0], b[0]], [a[1], b[1]]])
        dx, dy = (X - w / 2) / scale - o[0], (h / 2 - Y) / scale - o[1]
        i = np.linalg.inv(M)
        s, r = i[0, 0] * dx + i[0, 1] * dy, i[1, 0] * dx + i[1, 1] * dy
        z = o[2] + a[2] * s + b[2] * r
        ok = (s >= 0) & (s < 1) & (r >= 0) & (r < 1) & (z > zb[y0:y1, x0:x1])
        c = tex[np.clip((r * tex.shape[0]).astype(int), 0, tex.shape[0] - 1), np.clip((s * tex.shape[1]).astype(int), 0, tex.shape[1] - 1)]
        if c.shape[-1] == 4: ok &= c[..., 3] > 127           # 투명한 칸은 건너뛴다
        img[y0:y1, x0:x1][ok] = (c[..., :3] * k)[ok]
        zb[y0:y1, x0:x1][ok] = z[ok]
    return Image.fromarray(img.clip(0, 255).astype(np.uint8))


def mannequin(model, qs):
    """바닐라의 손 아이템 변환을 그대로 적용해 손잡이가 손에 오는지 본다 (단위: 픽셀, y 위)"""
    out = []

    def box(x, y, z, w, h, d, col, m=np.eye(3), pv=np.zeros(3)):
        lo, hi = (x, y, z), (x + w, y + h, z + d)
        for c in CORNERS.values():
            o, a, b = (np.array([(lo, hi)[k[i]][i] for i in range(3)], float) for k in c)
            out.append((m @ o + pv, m @ (a - o), m @ (b - o), np.array([[col]], float), False))

    box(-4, 24, -4, 8, 8, 8, (190, 150, 125)); box(-4, 12, -2, 8, 12, 4, (70, 82, 104))
    box(-4, 0, -2, 4, 12, 4, (48, 50, 66)); box(0, 0, -2, 4, 12, 4, (48, 50, 66)); box(4, 12, -2, 4, 12, 4, (190, 150, 125))
    arm = rot(-18, 0, 0)                                  # 앞(+z)으로 살짝 든 오른팔, 어깨 (-5, 22, 0)
    pv = np.array([-5.0, 22, 0])
    box(-3, -10, -2, 4, 12, 4, (205, 165, 138), arm, pv)
    d = model["display"]["thirdperson_righthand"]
    # 손 기준: 팔 끝에서 아이템의 위(+y)가 앞(+z)을 보게 눕힌다
    hand = arm @ np.array([[-1.0, 0, 0], [0, 0, 1], [0, 1, 0]])
    at = arm @ np.array([-1.0, -10, 2]) + pv
    m = hand @ rot(*d["rotation"]) * d["scale"][0]
    t = hand @ np.array(d["translation"], float) + at
    return out + [(m @ o + t, m @ a, m @ b, c, e) for o, a, b, c, e in qs]


def main():
    a, b = Art(), Art()
    blade(a); cracks(a); hilt(a); cross_guard(b)
    els = elements(a, False, 0) + elements(b, True, TW)
    for e in els:                                         # 텍스처 두 판을 가로로 붙였으므로 u 를 반으로
        for f in e["faces"].values():
            f["uv"][0], f["uv"][2] = round(f["uv"][0] / 2, 4), round(f["uv"][2] / 2, 4)
    model = {"credit": "정현공책RPG 잿불 대검", "texture_size": [TW * 2, TH], "gui_light": "front",
             "textures": {"main": "jhrpg:item/weapon/greatsword", "glow": "jhrpg:item/weapon/greatsword_glow",
                          "particle": "jhrpg:item/weapon/greatsword"},
             "elements": els, "display": display()}
    main_png, glow_png = textures(a, b)
    tex = PACK / "textures/item/weapon"
    main_png.save(tex / "greatsword.png"); glow_png.save(tex / "greatsword_glow.png")
    (tex / "greatsword_glow.png.mcmeta").write_text(json.dumps(
        {"animation": {"width": TW * 2, "height": TH, "frametime": 3, "interpolate": True}}), encoding="utf-8")
    (PACK / "models/item/weapon/greatsword.json").write_text(json.dumps(model, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    (PACK / "items/weapon/greatsword.json").write_text(json.dumps(
        {"model": {"type": "minecraft:model", "model": "jhrpg:item/weapon/greatsword"}}, indent=2), encoding="utf-8")

    qs = list(quads(model, main_png, glow_png))
    zero = np.zeros(3)
    man = mannequin(model, qs)
    c = np.array([0, -18.0, 0])
    views = [render(qs, rot(0, 0, 0), zero, (400, 1000), 20), render(qs, rot(12, 40, 0), zero, (400, 1000), 20),
             render(qs, rot(0, 90, 0), zero, (240, 1000), 20),
             render(man, rot(8, -55, 0), rot(8, -55, 0) @ c + np.array([14, 0, 0]), (900, 1000), 12),
             render(qs, rot(0, 0, -45), zero, (400, 1000), 8)]
    sheet = Image.new("RGB", (sum(v.width for v in views), 1000))
    x = 0
    for v in views: sheet.paste(v, (x, 0)); x += v.width
    out = ROOT / "build/greatsword_preview.png"
    out.parent.mkdir(exist_ok=True); sheet.save(out)
    coords = [n for e in els for n in e["from"] + e["to"]]
    assert -16 <= min(coords) and max(coords) <= 32, "큐브가 허용 범위(-16~32)를 벗어남"
    print(f"대검: 큐브 {len(els)}개, 면 {sum(len(e['faces']) for e in els)}개 -> {out.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
