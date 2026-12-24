"""정현공책RPG 장신구 15종(반지·목걸이·귀걸이 × 5등급)의 32x32 도트 그림 + 모델 + 정의를 packs/rpg 에 생성한다.
군주·혈월 등급은 보석이 은은하게 빛나는 움직이는 그림이다.

사용법 (MNSEVER 폴더에서):  python tools/gen_accessories.py
결과 미리보기: build/accessories.png (줄 = 부위, 칸 = 등급)
"""
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image

from gen_items import PACK, ROOT, write_json
from gen_weapons3d import AMETHYST, BLOOD, BONE, COAL, FIRE, GOLD, HOT, ICE, LEAF, NIGHT, ROSE, SILVER, SOOT, TEAL, VOID, WOOD

N, FRAMES = 32, 12
Y, X = np.mgrid[0:N, 0:N].astype(float)
COPPER = [(78, 34, 26), (134, 62, 38), (194, 100, 56), (236, 152, 92), (255, 210, 158)]
ASHEN = [(44, 38, 56), (84, 78, 100), (128, 122, 146), (180, 174, 194), (226, 222, 234)]
GLASS = [(48, 92, 132), (92, 156, 196), (148, 208, 232), (204, 240, 250), (255, 255, 255)]


class Pic:
    """먼저 그린 것이 뒤에 깔린다. lit 은 빛나는 칸"""
    def __init__(self):
        self.rgb = np.zeros((N, N, 3)); self.on = np.zeros((N, N), bool); self.lit = np.zeros((N, N), bool)

    def paint(self, mask, ramp, tone, lit=False):
        idx = np.clip(np.round(np.broadcast_to(tone, (N, N)) * (len(ramp) - 1)), 0, len(ramp) - 1).astype(int)
        self.rgb[mask] = np.array(ramp, float)[idx][mask]
        self.on |= mask; self.lit[mask] = lit

    def solid(self, mask, ramp, tone, lit=False, edge=0):
        """둘레에 어두운 테두리를 두르고 칠한다"""
        grow = mask.copy()
        grow[1:] |= mask[:-1]; grow[:-1] |= mask[1:]; grow[:, 1:] |= mask[:, :-1]; grow[:, :-1] |= mask[:, 1:]
        self.paint(grow & ~mask, ramp, edge); self.paint(mask, ramp, tone, lit)


def band(p, x, y, rx, ry, w, ramp, lit=False, part=None):
    """둥근 고리. 왼쪽 위에서 빛을 받는다. part(각도) 로 일부만"""
    d = np.hypot((X - x) / rx, (Y - y) / ry)
    k = (d - 1) * min(rx, ry) / (w / 2)                         # -1 안쪽 ~ 1 바깥쪽
    m = np.abs(k) <= 1
    a = np.arctan2(Y - y, X - x)
    if part is not None: m &= part(a)
    light = np.cos(a + 2.2)
    p.solid(m, ramp, 0.5 + 0.34 * light * np.clip(k + 0.35, -1, 1) + 0.12 * (k < 0.4), lit)


def poly(pts):
    m = np.zeros((N, N), bool)
    for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
        if y0 == y1: continue
        m ^= ((Y < y0) != (Y < y1)) & (X < (x1 - x0) * (Y - y0) / (y1 - y0) + x0)
    return m


def cut(p, pts, ramp, lit=True, c=None):
    """깎은 보석: 가운데에서 갈라진 면마다 밝기가 다르다"""
    m = poly(pts); c = c or tuple(np.mean(pts, 0))
    tone = np.zeros((N, N)); best = np.full((N, N), -9.0)
    for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
        mx, my = (x0 + x1) / 2 - c[0], (y0 + y1) / 2 - c[1]
        n = math.hypot(mx, my) or 1
        dot = ((X - c[0]) * mx + (Y - c[1]) * my) / n / n
        t = 0.52 + 0.36 * (-mx * 0.6 - my * 0.8) / n
        tone = np.where(dot > best, t, tone); best = np.maximum(best, dot)
    p.solid(m, ramp, np.where(best < 0.34, tone + 0.18, tone), lit)
    gx, gy = int(c[0] - 1), int(c[1] - 1)
    q = np.zeros((N, N), bool); q[gy, gx] = True
    p.paint(q & m, ramp, 1, lit)


def orb(p, x, y, r, ramp, lit=True):
    d = np.hypot(X - x, Y - y)
    p.solid(d <= r, ramp, 0.86 - 0.62 * np.hypot(X - x + r * 0.4, Y - y + r * 0.45) / (r * 1.45), lit)
    p.paint(np.hypot(X - x + r * 0.42, Y - y + r * 0.42) < max(0.75, r * 0.26), ramp, 1, lit)


def horn(p, f, r0, r1, ramp, lit=False, t=(0.35, 0.8)):
    """굵기가 줄어드는 굽은 가지. f(q) → (x, y)"""
    m = np.zeros((N, N), bool); tone = np.zeros((N, N))
    for q in np.linspace(0, 1, 60):
        x, y = f(q); r = r0 + (r1 - r0) * q
        near = np.hypot(X - x, Y - y) <= r
        tone = np.where(near, t[0] + (t[1] - t[0]) * q + np.where((X - x) + (Y - y) < 0, 0.14, -0.08), tone); m |= near
    p.solid(m, ramp, tone, lit)


def wire(p, f, ramp, lit=False, t=0.7, n=160, part=lambda q: True):
    m = np.zeros((N, N), bool)
    for q in np.linspace(0, 1, n):
        x, y = f(q)
        if part(q) and 0 <= round(x) < N and 0 <= round(y) < N: m[round(y), round(x)] = True
    p.paint(m, ramp, t, lit)


def dots(p, ramp, *at, lit=True):
    for x, y, t in at:
        m = np.zeros((N, N), bool); m[y, x] = True
        p.paint(m, ramp, t, lit)


def both(f):
    for s in (-1, 1): f(s)


def chain(p, ramp, heavy=False):
    """목에서 내려와 펜던트 위(16, 14)에서 만나는 줄"""
    for s in (-1, 1):
        for i, q in enumerate(np.linspace(0, 1, 9 if heavy else 13)):
            x, y = 15.5 + s * (12 * (1 - q) ** 0.75), 1.5 + 11.5 * q ** 1.25
            m = np.hypot(X - x, Y - y) <= (1.5 if heavy else 1) - 0.35 * (i % 2)
            p.solid(m, ramp, 0.78 if i % 2 == 0 else 0.45)


# ── 반지 ──

def ring(p, t):
    if t == "novice":                                            # 두드려 만든 구리 고리
        band(p, 15.5, 17, 9.5, 9.5, 4.6, COPPER)
        for a in range(0, 360, 45): dots(p, COPPER, (round(15.5 + 9.6 * math.cos(math.radians(a + 20))), round(17 + 9.6 * math.sin(math.radians(a + 20))), 0.25), lit=False)
        cut(p, [(12.5, 6), (18.5, 6), (20.5, 9), (15.5, 12.6), (10.5, 9)], TEAL, False)
    elif t == "ash":                                             # 갈라진 숯 고리에 남은 불씨
        band(p, 15.5, 18.6, 9.2, 9.2, 5.2, ASHEN)
        for pts in ([(7, 15), (6, 19), (8, 22)], [(24, 14), (25, 18), (23, 22), (24, 24)], [(12, 28), (15, 26), (18, 28)]):
            for a, b in zip(pts, pts[1:]): wire(p, lambda q: (a[0] + (b[0] - a[0]) * q, a[1] + (b[1] - a[1]) * q), HOT, True, 0.65)
        both(lambda s: horn(p, lambda q: (15.5 + s * (7.5 - 2.4 * q), 12.5 - 8 * q), 2, 1.1, BONE, t=(0.45, 0.9)))
        cut(p, [(12, 4.5), (19, 4.5), (22, 8.5), (19, 13.5), (12, 13.5), (9, 8.5)], HOT)
    elif t == "frost":                                           # 얼음 결정이 돋은 은고리
        band(p, 15.5, 20, 8.6, 8.6, 3.4, SILVER)
        both(lambda s: cut(p, [(15.5 + s * 3, 13), (15.5 + s * 5, 5.5), (15.5 + s * 9.6, 4.6), (15.5 + s * 9, 11), (15.5 + s * 6, 14.5)], ICE))
        cut(p, [(15.5, 0.6), (19.6, 5.5), (19, 12.5), (15.5, 15.6), (12, 12.5), (11.4, 5.5)], ICE)
        p.paint((np.abs(X - 15.5) < 5) & (np.abs(Y - 15) < 1), SILVER, np.where(X < 15, 0.9, 0.6))
    elif t == "lord":                                            # 왕관 받침 위의 태양석
        band(p, 15.5, 19.6, 8.8, 8.8, 5, GOLD)
        band(p, 15.5, 19.6, 8.8, 8.8, 1.2, NIGHT, part=lambda a: np.sin(a) > -0.45)
        both(lambda s: horn(p, lambda q: (15.5 + s * (5 + 5.4 * math.sin(q * 2)), 14 - 10.5 * q), 2.3, 1, GOLD, t=(0.45, 0.95)))
        orb(p, 15.5, 9, 6, FIRE)
        both(lambda s: orb(p, 15.5 + s * 7, 16, 1.6, TEAL))
        dots(p, FIRE, (15, 1, 0.8), (16, 0, 1), (5, 7, 0.7), (26, 7, 0.7))
    else:                                                        # 검은 뿔이 붉은 달을 움켜쥔 고리
        band(p, 15.5, 19.8, 8.6, 8.6, 5, VOID)
        band(p, 15.5, 19.8, 8.6, 8.6, 1.3, BLOOD, True, lambda a: np.sin(a * 3 + 1) > -0.2)
        both(lambda s: horn(p, lambda q: (15.5 + s * (6 + 5 * math.sin(q * 2.6)), 17 - 14.5 * q), 2.5, 0.9, VOID, t=(0.55, 1)))
        orb(p, 15.5, 9.5, 6.2, BLOOD)
        p.paint((np.hypot(X - 15.5, Y - 9.5) < 6.2) & (np.hypot(X - 13.6, Y - 7.8) > 6.4), ROSE, 0.62, True)
        orbit = lambda q: (15.5 + 12.6 * math.cos(2 * math.pi * q), 11 + 3.4 * math.sin(2 * math.pi * q) - 2.5 * math.cos(2 * math.pi * q))
        wire(p, orbit, BLOOD, True, 0.72, part=lambda q: not 0.56 < q < 0.94)
        dots(p, ROSE, (3, 6, 0.7), (28, 14, 0.8), (22, 1, 0.6))


# ── 목걸이 ──

def necklace(p, t):
    x = 15.5
    if t == "novice":                                            # 가죽끈에 매단 바람무늬 옥돌
        both(lambda s: horn(p, lambda q: (x + s * 12 * (1 - q) ** 0.75, 1.5 + 11 * q ** 1.25), 0.9, 0.9, WOOD, t=(0.5, 0.7)))
        d = np.hypot(X - x, Y - 21)
        p.solid(d <= 7.4, TEAL, 0.62 - 0.035 * (X - x + Y - 21))
        wire(p, lambda q: (x + 0.5 + 5.4 * q * math.cos(q * 10 - 1), 21 + 5.4 * q * math.sin(q * 10 - 1)), TEAL, False, 1, 240)
        band(p, x, 12.6, 1.8, 1.8, 1.6, WOOD)
    elif t == "ash":                                             # 불씨가 든 잿빛 향로
        chain(p, SOOT)
        p.solid(poly([(x - 3, 13), (x + 3, 13), (x + 7.5, 18), (x + 7.5, 24), (x + 3, 30), (x - 3, 30), (x - 7.5, 24), (x - 7.5, 18)]), ASHEN, 0.62 - 0.03 * (X - x + Y - 20))
        cut(p, [(x, 14.6), (x + 6, 21.5), (x, 28.6), (x - 6, 21.5)], HOT)
        p.paint((np.abs(X - x) < 1) & (Y > 15) & (Y < 28), ASHEN, 0.3); p.paint((np.abs(Y - 21.5) < 0.6) & (np.abs(X - x) < 5.4), ASHEN, 0.3)
        band(p, x, 12.2, 1.9, 1.9, 1.6, BONE)
    elif t == "frost":                                           # 서리관 아래 매달린 긴 결정
        chain(p, SILVER)
        both(lambda s: cut(p, [(x + s * 4.5, 17), (x + s * 9, 17.5), (x + s * 7.6, 24.6), (x + s * 4.6, 22)], ICE))
        cut(p, [(x - 4, 17), (x + 4, 17), (x + 4.6, 22.5), (x, 31.4), (x - 4.6, 22.5)], ICE, c=(x, 21.5))
        p.solid(poly([(x - 9.4, 19), (x - 9.4, 11.4), (x - 5, 15.4), (x, 10), (x + 5, 15.4), (x + 9.4, 11.4), (x + 9.4, 19)]), SILVER, 0.82 - 0.028 * (X - x) - 0.03 * (Y - 14))
        dots(p, ICE, (15, 16, 0.6), (16, 16, 0.5), (9, 16, 0.5), (22, 16, 0.5), (15, 15, 0.8), (16, 15, 0.6))
    elif t == "lord":                                            # 금빛 가지가 감싼 숲의 심장
        chain(p, GOLD, True)
        both(lambda s: horn(p, lambda q: (x + s * (2 + 9.4 * math.sin(q * 2.5)), 30.5 - 17 * q), 1.6, 1.2, GOLD, t=(0.4, 0.95)))
        both(lambda s: cut(p, [(x + s * 7, 14.4), (x + s * 13.6, 10.6), (x + s * 13, 17), (x + s * 9, 19)], LEAF, False))
        heart = (np.hypot(X - x + 3.1, Y - 18.6) <= 4) | (np.hypot(X - x - 3.1, Y - 18.6) <= 4) | (poly([(x - 6.8, 20.4), (x + 6.8, 20.4), (x, 28.6)]))
        p.solid(heart, LEAF, 0.95 - 0.07 * (X - x + 4 + Y - 17), True)
        dots(p, LEAF, (12, 17, 1), (13, 16, 1), (12, 16, 1), (11, 18, 1))
        band(p, x, 13, 2, 2, 1.8, GOLD)
    else:                                                        # 검은 초승달에 안긴 핏방울
        chain(p, VOID, True)
        m = (np.hypot(X - x, Y - 20.5) <= 10.6) & (np.hypot(X - x, Y - 17.4) > 8.9)
        p.solid(m, VOID, 0.75 - 0.03 * (X - x) + 0.02 * (Y - 26))
        wire(p, lambda q: (x + 9.6 * math.cos(math.pi * q), 20.3 + 9.6 * math.sin(math.pi * q)), BLOOD, True, 0.6, part=lambda q: 0.1 < q < 0.9)
        cut(p, [(x, 12.6), (x + 3.4, 17.4), (x + 4.8, 21.4), (x, 26.6), (x - 4.8, 21.4), (x - 3.4, 17.4)], BLOOD, c=(x, 20.4))
        orb(p, x, 20.5, 2, ROSE)
        band(p, x, 11.6, 2, 2, 1.8, VOID)
        dots(p, BLOOD, (4, 13, 0.7), (27, 12, 0.8), (24, 8, 0.6), (6, 30, 0.6))


# ── 귀걸이 (한 쌍) ──

def earring(p, t):
    for x, y in ((22.5, 3.5), (8.5, 0.5)):                       # 뒤, 앞
        hook = {"novice": SILVER, "ash": SOOT, "frost": SILVER, "lord": GOLD, "blood": VOID}[t]
        band(p, x, y + 4, 2.6, 3, 1.5, hook, part=lambda a: ~((a > 0.4) & (a < 1.5)))
        if t == "novice":                                        # 유리 방울
            p.solid((np.hypot(X - x, Y - y - 17) <= 5) | poly([(x, y + 7.5), (x + 4.6, y + 15.5), (x - 4.6, y + 15.5)]), GLASS, 0.72 - 0.05 * (X - x + Y - y - 15))
            dots(p, GLASS, (int(x - 2), int(y + 15), 1), (int(x - 2), int(y + 16), 1), (int(x - 1), int(y + 14), 1), lit=False)
        elif t == "ash":                                         # 숯 고리 안의 불씨
            band(p, x, y + 15, 5.2, 6.4, 3, ASHEN)
            cut(p, [(x, y + 11), (x + 2.8, y + 15), (x, y + 19.2), (x - 2.8, y + 15)], HOT)
            horn(p, lambda q: (x, y + 23 + 3.4 * q), 1.3, 0.7, BONE, t=(0.6, 0.9))
        elif t == "frost":                                       # 눈꽃과 고드름
            cut(p, [(x, y + 14), (x + 2.8, y + 17), (x, y + 27.6), (x - 2.8, y + 17)], ICE, c=(x, y + 18.5))
            for a in range(0, 180, 60):
                dx, dy = 5.4 * math.sin(math.radians(a)), 5.4 * math.cos(math.radians(a))
                horn(p, lambda q: (x - dx + 2 * dx * q, y + 12 - dy + 2 * dy * q), 0.9, 0.9, SILVER, t=(0.8, 0.8))
            cut(p, [(x, y + 9), (x + 3, y + 12), (x, y + 15), (x - 3, y + 12)], ICE)
        elif t == "lord":                                        # 해 모양 금판과 불꽃 방울
            p.solid(np.hypot(X - x, Y - y - 12) <= 5.4 + 0.8 * np.cos(8 * np.arctan2(Y - y - 12, X - x)), GOLD, 0.68 - 0.045 * (X - x + Y - y - 12))
            orb(p, x, y + 12, 2.9, FIRE)
            horn(p, lambda q: (x + 1.1 * math.sin(q * 5), y + 20.5 + 6.6 * q), 2.5, 0.7, FIRE, True, (0.45, 1))
            both(lambda s: orb(p, x + s * 4.2, y + 19, 1.1, TEAL))
        else:                                                    # 검은 초승달과 붉은 결정
            p.solid((np.hypot(X - x, Y - y - 13) <= 6) & (np.hypot(X - x, Y - y - 10.4) > 4.6), VOID, 0.8 - 0.05 * (X - x))
            orb(p, x, y + 11, 2.4, ROSE)
            cut(p, [(x, y + 18), (x + 2.9, y + 21), (x, y + 28.4), (x - 2.9, y + 21)], BLOOD, c=(x, y + 22))
            wire(p, lambda q: (x + 5 * math.cos(q * 6.28), y + 22 + 1.8 * math.sin(q * 6.28) - 1.2 * math.cos(q * 6.28)), BLOOD, True, 0.7, part=lambda q: q < 0.55)
            dots(p, BLOOD, (int(x + 5), int(y + 7), 0.7))


# 아이템 id 는 gear.yml 의 gear
IDS = {
    ring: ("copper_ring", "ember_ring", "frost_ring", "lord_ring", "blood_ring"),
    necklace: ("wind_pendant", "ash_pendant", "frost_pendant", "heart_pendant", "blood_pendant"),
    earring: ("glass_earring", "ember_earring", "frost_earring", "lord_earring", "blood_earring"),
}
TIERS = ("novice", "ash", "frost", "lord", "blood")


def main():
    out = PACK / "textures/item/accessory"; out.mkdir(parents=True, exist_ok=True)
    sheet = Image.new("RGB", (5 * 300, 3 * 230), (70, 74, 84))
    for row, (draw, ids) in enumerate(IDS.items()):
        for col, (tier, name) in enumerate(zip(TIERS, ids)):
            p = Pic(); draw(p, tier)
            glow = tier in ("lord", "blood")
            frames = []
            for f in range(FRAMES if glow else 1):
                w = np.where(p.lit, 0.5 + 0.5 * np.cos(2 * np.pi * ((X + Y) / 40 - f / FRAMES)), 0) ** 3 if glow else np.zeros((N, N))
                rgb = np.clip(p.rgb * (1 + 0.32 * w)[..., None] + (26 * w)[..., None], 0, 255)
                frames.append(np.dstack([rgb, p.on * 255]).astype(np.uint8))
            Image.fromarray(np.vstack(frames)).save(out / f"{name}.png")
            if glow: write_json(out / f"{name}.png.mcmeta", {"animation": {"frametime": 3, "interpolate": True}})
            write_json(PACK / f"models/item/accessory/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/accessory/{name}"}})
            write_json(PACK / f"items/accessory/{name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/accessory/{name}"}})
            im = Image.fromarray(frames[0])
            for size, at in ((192, (4, 19)), (64, (216, 60))):
                big = im.resize((size, size), Image.NEAREST); sheet.paste(big, (col * 300 + at[0], row * 230 + at[1]), big)
    sheet.save(ROOT / "build/accessories.png")
    print("장신구 15개 -> build/accessories.png")


if __name__ == "__main__":
    main()
