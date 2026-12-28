"""등 꾸밈 그림을 packs/rpg 에 생성한다 (Looks.java, config.yml 의 back-looks).
갑옷 세트마다 equipment/<세트>_<꾸밈>.json 을 만들어 갑옷 겹에 wings 겹을 더한다. 게임이 접은 겉날개 자리에 그리므로 따라다니는 물건이 없다.
두 날개는 등 가운데에서 겹치므로 가운데를 넘은 안쪽은 비우고, 바깥 면 한 장만 칠한다(앞에서도 비친다).

사용법 (MNSEVER 폴더에서):  python tools/gen_backs.py      미리보기: build/backs.png
"""
import math
import random
from PIL import Image

import gen_gui as gui
from gen_gui import J, ROOT, write_json
from gen_armor import IDS

K, TURN = 4, math.radians(15)                                    # 스킨 한 칸의 도트 수, 접은 날개가 벌어진 각도


def mix(a, b, t):
    t = max(0, min(1, t))
    return tuple(int(x + (y - x) * t) for x, y in zip(a, b))


def leaf(dx, dy, r, turn):
    """단풍잎. 안이면 (가운데에서의 거리 0~1, 잎맥인지)"""
    d, a = math.hypot(dx, dy) / r, math.atan2(dx, dy) - turn
    lobe = 0.5 + 0.5 * abs(math.cos(a * 2.5)) ** 1.6
    if abs(a) > 2.5: lobe *= 0.75
    return (d / lobe, abs(math.sin(a * 2.5)) < 0.16 and d > 0.15) if d < lobe else None


def maple():
    rnd, leaves = random.Random(7), []
    for row in range(8, -1, -1):                                 # 아랫줄부터 놓아 윗줄이 덮는다
        y = 0.6 + row * 2.1
        for c in range(6):
            x = c * 2.3 + (row % 2) * 1.15 + rnd.uniform(-0.3, 0.3)
            if x < 3.9 + 0.27 * y: leaves.append((x, y + rnd.uniform(-0.3, 0.3), rnd.uniform(1.9, 2.3), rnd.uniform(-0.5, 0.5), rnd.uniform(-0.18, 0.18)))
    def f(x, y):
        for lx, ly, r, turn, tone in reversed(leaves):
            hit = leaf(x - lx, y - ly, r, turn)
            if hit:
                t = ly / 17 + tone
                c = mix((250, 206, 92), (236, 120, 44), t * 2) if t < 0.5 else mix((236, 120, 44), (164, 34, 40), t * 2 - 1)
                return mix(c, (255, 236, 170), 0.4) if hit[1] else mix(c, (70, 16, 24), 0.55 * max(0, hit[0] - 0.55) / 0.45)
    return f


def moth():
    def f(x, y):
        fore = 4.6 + 0.42 * y if y < 11 else 9.2 - (y - 11) ** 2 * 0.55                     # 앞날개
        bow, tail = math.hypot((x - 3.3) / 3.3, (y - 12.4) / 3.8), 3.2 + 0.05 * (y - 14) ** 2    # 둥근 뒷날개와 휘어 나가는 꼬리
        half = 0.95 * math.sqrt(max(0, 1 - max(0, (y - 18.8) / 1.6) ** 2))
        for ex, ey, r in ((6.1, 8.6, 1.35), (3.7, 13.6, 1.15)):                                # 눈 무늬
            d = math.hypot(x - ex, (y - ey) * 0.9) / r
            if d < 0.35: return (52, 34, 66)
            if d < 0.6: return (250, 226, 130)
            if d < 0.8: return (214, 120, 150)
            if d < 1: return (244, 252, 226)
        if y < 14 and x < fore:
            if x > fore - 0.7: return (142, 78, 112) if x > fore - 0.35 else (206, 140, 164)
            if abs(math.sin(math.atan2(x, y + 2.5) * 13)) < 0.12: return (128, 196, 150)
            return mix((226, 250, 214), (150, 222, 172), (x / fore) * 0.8 + y * 0.02)
        if bow < 1 or 14 < y < 20.4 and abs(x - tail) < half:
            if bow > 0.9 and abs(x - tail) > half - 0.35: return (222, 206, 120)
            return mix((190, 238, 190), (112, 194, 160), (y - 10) / 9)
    return f


def crane():
    feathers = []                                                    # x, y, 길이, 너비, 기울기, 줄
    for i in range(7): feathers.append((0.9 + i * 1.12, 8.6 - i * 0.35, 11.6 - i * 0.75, 0.95, 0.03 + i * 0.045, 3))
    for i in range(7): feathers.append((0.6 + i * 1.08, 5.4 - i * 0.2, 7.4 - i * 0.25, 0.9, 0.02 + i * 0.04, 2))
    for i in range(6): feathers.append((0.5 + i * 1.05, 2.4, 5.2, 0.85, 0.02 + i * 0.035, 1))
    for i in range(6): feathers.append((0.4 + i * 0.95, -0.6, 4.4, 0.8, i * 0.03, 0))
    def f(x, y):
        for fx, fy, n, w, lean, row in reversed(feathers):
            t = (y - fy) / n
            if not 0 <= t <= 1: continue
            d = abs(x - fx - (y - fy) * lean) / (w * (1 if t < 0.75 else math.sqrt(max(0, 1 - ((t - 0.75) / 0.25) ** 2))) + 1e-6)
            if d > 1: continue
            c = mix((255, 255, 255), (206, 216, 232), t * 0.7 + (0.35 if d > 0.72 else 0))
            if row == 3 and t > 0.42: c = mix((58, 62, 84), (24, 24, 38), (t - 0.42) * 2)
            if row == 2 and t > 0.86: c = (214, 58, 62)
            return mix(c, (255, 255, 255), 0.25) if d < 0.13 else c
    return f


BACKS = {"maple": maple(), "moth": moth(), "crane": crane()}


def wing(f):
    """한쪽 날개의 바깥 면. 텍스처 왼쪽이 어깨 바깥쪽"""
    im = Image.new("RGBA", (64 * K, 32 * K))
    for c in range(10 * K):
        for r in range(20 * K):
            lx, ly = 1 - 12 * (c + 0.5) / (10 * K), -1 + 22 * (r + 0.5) / (20 * K)
            x, y = 5 + lx * math.cos(TURN) + ly * math.sin(TURN), ly * math.cos(TURN) - lx * math.sin(TURN)
            col = f(x, y) if x >= 0 else None
            if col: im.putpixel((36 * K + c, 2 * K + r), (*col, 255))
    return im


def flat(f, size, scale, edge=False):
    """등에서 본 모습 (양쪽)"""
    im = Image.new("RGBA", (size, size))
    for c in range(size):
        for r in range(size):
            col = f(abs(c + 0.5 - size / 2) / scale, (r + 0.5) / scale - 0.8)
            if col: im.putpixel((c, r), (*col, 255))
    if edge:
        art = im.copy()
        for c in range(size):
            for r in range(size):
                if not art.getpixel((c, r))[3] and any(0 <= c + i < size and 0 <= r + j < size and art.getpixel((c + i, r + j))[3] for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))): im.putpixel((c, r), (36, 26, 40, 255))
    return im


if __name__ == "__main__":
    out = J / "textures/entity/equipment/wings"
    out.mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGBA", (3 * 340, 340 + 140), (96, 116, 104, 255))
    for i, (name, f) in enumerate(BACKS.items()):
        wing(f).save(out / f"{name}.png")
        gui.item(f"back/{name}", flat(f, 32, 1.45, True))
        for look in IDS:
            write_json(J / f"equipment/{look}_{name}.json", {"layers": {**{k: [{"texture": f"jhrpg:{look}"}] for k in ("humanoid", "humanoid_leggings")}, "wings": [{"texture": f"jhrpg:{name}"}]}})
        sheet.alpha_composite(flat(f, 330, 14.5), (i * 340 + 5, 5))
        sheet.alpha_composite(flat(f, 32, 1.45, True).resize((128, 128), Image.NEAREST), (i * 340 + 106, 345))
    sheet.save(ROOT / "build/backs.png")
    print("등 꾸밈", len(BACKS), "벌, 미리보기: build/backs.png")
