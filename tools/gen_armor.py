"""정현공책RPG 방어구 6벌(견습·순찰대·잿빛·서리·군주·혈월)을 packs/rpg 에 생성한다.
- 갑옷·다리·신발: 입은 모습은 equipment/<세트>.json + textures/entity/equipment/humanoid[_leggings]/<세트>.png (256x128)
- 투구: 머리에 쓰면 큐브로 된 입체 모델(models/item/armor/<id>_worn), 인벤토리에서는 그 모델을 작게 찍은 도트 그림
- 아이템 정의: items/armor/<id>.json (id 는 gear.yml 의 gear)

사용법 (MNSEVER 폴더에서):  python tools/gen_armor.py
미리보기: build/armor.png (줄마다 앞모습·뒷모습), build/armor_icons.png
"""
import json
import math

import numpy as np
from PIL import Image

import gen_greatsword as gs
from gen_accessories import ASHEN, COPPER
from gen_items import PACK, ROOT, write_json
from gen_weapons3d import BLOOD, BONE, FIRE, GOLD, HOT, ICE, LEAF, NAVY, NIGHT, RED, ROSE, SILVER, SOOT, STEEL, VOID, WOOD

K = 2                                                            # 스킨 한 칸을 몇 도트로 그릴지 (투구·아이템 그림)
WORN = 4                                                         # 입은 갑옷은 무늬가 뭉개지지 않게 더 촘촘히
BLUE = [(26, 44, 92), (40, 72, 140), (62, 108, 188), (112, 160, 226)]
IDS = {                                                          # 투구, 갑옷, 다리, 신발
    "novice": ("novice_helm", "novice_vest", "novice_pants", "novice_boots"),
    "patrol": ("patrol_helm", "patrol_mail", "patrol_greaves", "patrol_boots"),
    "ash": ("ash_helm", "ash_plate", "ash_legs", "ash_boots"),
    "frost": ("frost_helm", "frost_plate", "frost_legs", "frost_boots"),
    "lord": ("lord_helm", "lord_plate", "lord_legs", "lord_boots"),
    "blood": ("blood_helm", "blood_plate", "blood_legs", "blood_boots"),
}


# ── 평면 칠하기 ──

def pick(ramp, tone, shape):
    idx = np.clip(np.round(np.broadcast_to(tone, shape) * (len(ramp) - 1)), 0, len(ramp) - 1).astype(int)
    return np.array(ramp, float)[idx]


class Face:
    """몸의 한 면. x 는 가운데에서 잰 거리, y 는 위에서 잰 거리 (단위: 스킨 칸)"""
    def __init__(self, img, x, y, w, h):
        self.px = img[y * K:(y + h) * K, x * K:(x + w) * K]
        self.y, self.x = np.mgrid[0:h * K, 0:w * K] / K + 0.5 / K
        self.x -= w / 2; self.w, self.h = w, h

    def fill(self, m, ramp, tone):
        m = np.broadcast_to(m, self.x.shape)
        self.px[m] = np.dstack([pick(ramp, tone, m.shape), np.full(m.shape, 255)])[m]

    def plate(self, m, ramp, lo=0.3, hi=0.72):
        """볼록한 판: 위·왼쪽 모서리는 밝고 아래·오른쪽 모서리는 어둡다"""
        m = np.broadcast_to(m, self.x.shape)
        if not m.any(): return
        pad = np.pad(m, 1)
        up, down, left, right = pad[:-2, 1:-1], pad[2:, 1:-1], pad[1:-1, :-2], pad[1:-1, 2:]
        ys, xs = np.nonzero(m)
        fy = (np.mgrid[0:m.shape[0], 0:m.shape[1]][0] - ys.min()) / max(1, np.ptp(ys))
        tone = hi - (hi - lo) * fy - 0.05 * (self.x / self.w * 2)
        tone = np.where(~up, hi + 0.2, np.where(~left, hi, tone))
        self.fill(m, ramp, np.where(~down, lo - 0.3, np.where(~right, lo - 0.15, tone)))

    # 재질. 도트가 크게 보이도록 무늬 하나가 2칸 안팎이다

    def scales(self, m, ramp, w=2.0, h=1.5, lo=0.3, hi=0.8):
        """아래로 겹친 비늘"""
        row = np.floor(self.y / h); x = (self.x + row % 2 * w / 2) % w - w / 2; y = self.y - row * h
        gap = y > h * (1 - 0.6 * (2 * x / w) ** 2) - 0.3
        self.fill(m, ramp, np.where(gap, lo - 0.3, hi - (hi - lo) * y / h) - 0.012 * self.y)

    def folds(self, m, ramp, p=2.0, lo=0.2, hi=0.6, shift=0.0):
        """세로 주름"""
        q = (self.x + shift + 0.25 * np.floor(self.y / 3)) % p / p
        self.fill(m, ramp, np.where(q < 0.26, hi + 0.18, np.where(q > 0.74, lo - 0.12, (lo + hi) / 2)) - 0.012 * self.y)

    def quilt(self, m, ramp, p=2.6, lo=0.35, hi=0.7):
        """누빈 가죽: 마름모 바느질"""
        a, b = (self.x + self.y) % p, (self.x - self.y) % p
        self.fill(m, ramp, np.where((a < 0.5) | (b < 0.5), lo - 0.25, hi - 0.16 * (a + b) / p))

    def studs(self, ramp, *at, r=0.36):
        for x, y in at:
            self.fill(np.hypot(self.x - x - 0.25, self.y - y - 0.3) < r + 0.1, ramp, 0); self.fill(np.hypot(self.x - x, self.y - y) < r, ramp, 1)

    def line(self, ramp, tone, *pts, w=0.3):
        """꺾은선 (금, 핏줄, 새김)"""
        for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
            dx, dy = x1 - x0, y1 - y0; q = np.clip(((self.x - x0) * dx + (self.y - y0) * dy) / (dx * dx + dy * dy or 1), 0, 1)
            self.fill(np.hypot(self.x - x0 - q * dx, self.y - y0 - q * dy) < w, ramp, tone)

    def fur(self, y0, ramp=None):
        """목둘레 털"""
        jag = np.array([0.0, 0.7, 0.3, 1.0])[(np.floor(self.x * 1 + 8) % 4).astype(int)]
        self.fill(self.y < y0 + jag, ramp or BONE, np.where(self.y > y0 + jag - 0.5, 0.35, 0.95 - 0.12 * jag))

    def torn(self, y0, step=1.0, deep=1.1):
        """해진 천 끝: 이 높이보다 위쪽 칸"""
        return self.y < y0 - np.array([0.0, 0.8, 0.2, 1.0, 0.4])[(np.floor(self.x / step + 10) % 5).astype(int)] * deep


def faces(img, x, y, w, h, d):
    """스킨 상자 펼침: 오른쪽·앞·왼쪽·뒤·위"""
    return {"right": Face(img, x, y + d, d, h), "front": Face(img, x + d, y + d, w, h), "left": Face(img, x + d + w, y + d, d, h),
            "back": Face(img, x + d * 2 + w, y + d, w, h), "top": Face(img, x + d, y, w, d)}


# 세트마다 (판, 안감, 테두리, 보석) 색
LOOK = {
    "novice": (WOOD, LEAF, COPPER, COPPER), "patrol": (STEEL, BLUE, SILVER, RED), "ash": (ASHEN, SOOT, BONE, HOT),
    "frost": (SILVER, NAVY, ICE, ICE), "lord": (NIGHT, FIRE, GOLD, FIRE), "blood": (VOID, BLOOD, BLOOD, ROSE),
}


def body(s, img):
    """갑옷 몸통과 팔"""
    main, cloth, trim, gem = LOOK[s]
    for side, f in faces(img, 16, 16, 8, 12, 4).items():
        x, y, ax = f.x, f.y, np.abs(f.x)
        if side == "top": f.plate(ax >= 2.5, main); continue
        front, back = side == "front", side == "back"; wide = front or back
        if s == "novice":                                        # 누빈 가죽 조끼, 털 깃, 가죽 띠를 늘어뜨린 치마
            f.folds(y < 11.8, cloth); f.quilt(y < 7.4, main)
            if front:
                f.folds((ax < 1) & (y < 7.4), cloth, 1.0)
                for q in (-1, 1): f.line(main, 0.95, (q * 1.2, 0), (q * 1.2, 7.4), w=0.26)
                for q in (2.4, 4.2, 6): f.line(BONE, 0.7, (-1.3, q - 0.5), (1.3, q + 0.5)); f.line(BONE, 1, (-1.3, q + 0.5), (1.3, q - 0.5))
            if back: f.plate(np.abs(x - (y - 3.8) * 0.9) < 0.8, SOOT, 0.5, 0.9); f.studs(trim, (-1.8, 1.8), (1.8, 5.8))
            f.plate((y > 7) & (y < 8.6), SOOT, 0.5, 0.95)
            f.plate((y > 8.6) & (y < 11.2) & ((x + 4) % 2 < 1.55), main, 0.3, 0.75)
            f.studs(trim, *((q, 10.2) for q in (-3.3, -1.3, 0.7, 2.7)))
            if front: f.plate((ax < 1.1) & (y > 6.8) & (y < 8.9), trim, 0.5, 0.95); f.fill((ax < 0.5) & (np.abs(y - 7.9) < 0.5), SOOT, 0.2); f.plate((x > 1.9) & (x < 3.7) & (y > 7.6) & (y < 9.8), WOOD, 0.45, 0.95)
            f.fur(1.1)
        elif s == "patrol":                                      # 사슬 위에 방패 문장을 단 겉옷, 어깨에 멘 가죽 띠
            f.scales(y < 11.8, main, 1.5, 1.0, 0.25, 0.75)
            if wide:
                f.folds((ax < 3) & f.torn(11.8, 1.5, 0.6), cloth, 2.0, 0.35, 0.7); f.fill((np.abs(ax - 2.75) < 0.27) & (y < 11), trim, 0.85)
                if front:
                    f.plate((ax < 1.9) & (y > 1.8) & (y < 6.8 - 0.5 * ax ** 1.6), trim, 0.5, 1); f.fill((ax < 1.35) & (y > 2.4) & (y < 6 - 0.6 * ax ** 1.6), gem, 0.45 + 0.35 * (x < 0))
                    f.line(trim, 1, (0, 2.6), (0, 5.8), w=0.27); f.line(trim, 1, (-1.2, 3.7), (1.2, 3.7), w=0.27)
                else: f.line(trim, 0.85, (0, 1), (0, 7.6), w=0.5); f.line(trim, 0.85, (-2.4, 3), (2.4, 3), w=0.5)
                f.plate(np.abs(x * (1 if front else -1) + 3.4 - (y + 1) * 0.72) < 0.62, WOOD, 0.35, 0.8)
            f.plate((y > 7.8) & (y < 9.3), WOOD, 0.3, 0.8); f.studs(GOLD, *((q, 8.5) for q in (-3, -1.8, 1.8, 3)))
            if front: f.plate((ax < 1) & (y > 7.6) & (y < 9.6), GOLD, 0.5, 0.95)
        elif s == "ash":                                         # 겹겹이 못 박은 판, 불씨가 새는 금, 해진 천
            f.folds(f.torn(11.9), SOOT, 1.6, 0.3, 0.9)
            for y0, y1 in ((8.4, 10.2), (6.6, 8.7), (0, 6.9)): f.plate((y > y0) & (y < y1 - 0.14 * ax ** 1.5), main, 0.25, 0.72 if y0 else 0.8)
            f.studs(BONE, (-3.2, 7.4), (3.2, 7.4), (-3.2, 9.1), (3.2, 9.1), (-3.2, 1.2), (3.2, 1.2))
            if front:
                for q in (-1, 1):
                    crack = [(q * 0.9, 4.2), (q * 1.9, 3.3), (q * 2.3, 4.4), (q * 3.4, 3.6)], [(q * 0.8, 4.6), (q * 1.5, 5.8), (q * 2.6, 6)], [(q * 2.3, 4.4), (q * 2.7, 5.2)]
                    for c in crack: f.line(SOOT, 0, *c, w=0.52)
                    for c in crack: f.line(gem, 0.7, *c, w=0.27)
                f.line(gem, 0.6, (-1.6, 7.4), (-0.4, 8.2), (0.6, 7.6), (1.8, 9.2), w=0.27)
                f.plate(ax + np.abs(y - 4) < 2.1, trim, 0.5, 0.95); f.fill(ax + np.abs(y - 4) < 1.35, gem, 0.72 - 0.2 * (x + y - 4))
            elif back:                                           # 뼈 등줄기
                f.line(SOOT, 0, (0, 0.5), (0, 10), w=1.1)
                for q in range(6): f.plate((ax < 1.5 - 0.12 * q) & (np.abs(y - 1.2 - 1.6 * q) < 0.62), trim, 0.45, 0.95)
                for q in (-1, 1): f.line(gem, 0.7, (q * 1.8, 2.4), (q * 2.6, 3.4), (q * 2.2, 4.4), (q * 3.2, 5.2), w=0.27)
            else: f.line(gem, 0.65, (-0.6, 2.2), (0.3, 3.2), (-0.2, 4.4), (0.8, 5.6), w=0.27)
        elif s == "frost":                                       # 털 깃, 은비늘 배, 주름진 남색 치마
            f.folds(y < 11.8, cloth, 2.0, 0.35, 0.9); f.fill(np.abs(y - 11.3) < 0.27, main, 0.8)
            f.scales((y > 4.5) & (y < 8.8), main, 2.0, 1.45, 0.4, 0.95); f.plate(y < 6.4 - 0.45 * np.abs(ax - 2), main, 0.4, 0.85)
            f.plate((y > 8.4) & (y < 9.7), cloth, 0.6, 1); f.studs(gem, *((q, 9) for q in (-3, -1.6, 1.6, 3)))
            if front:
                for q in (-1, 1): f.line(cloth, 0.7, (q * 3.4, 2), (q * 2.6, 4.4), (q * 1.2, 5.6), w=0.27); f.line(gem, 0.5, (q * 3, 1.6), (q * 2.1, 3.8), w=0.27)
                f.plate(ax * 1.5 + np.abs(y - 4.4) < 2.7, cloth, 0.3, 0.8); f.plate(ax * 1.7 + np.abs(y - 4.4) < 2.1, gem, 0.45, 0.9); f.fill((np.abs(x + 0.25) < 0.26) & (y > 3) & (y < 5), gem, 1)
                f.plate(ax * 1.2 + np.abs(y - 9) < 1.3, gem, 0.5, 0.95)
            elif back:                                           # 눈꽃 문장
                f.plate((ax < 3) & (y > 1.8) & (y < 7.8 - 0.4 * ax), cloth, 0.4, 0.9)
                for q in range(3):
                    dx, dy = 2 * math.sin(q * math.pi / 3), 2 * math.cos(q * math.pi / 3); f.line(gem, 0.8, (-dx, 4.6 - dy), (dx, 4.6 + dy), w=0.3)
                f.studs(gem, (0, 4.6), r=0.6)
            f.fur(1.3, SILVER)
        elif s == "lord":                                        # 금 덩굴을 새긴 가슴, 금비늘 배, 붉은 주름치마
            f.folds(y < 11.9, cloth, 2.0, 0.15, 0.5); f.fill(np.abs(y - 11.2) < 0.3, trim, 0.7)
            f.scales((y > 5) & (y < 9), trim, 2.0, 1.4, 0.25, 0.75); f.plate(y < 6.9 - 0.32 * np.abs(ax - 2) ** 1.4, main, 0.5, 1)
            f.line(trim, 0.55, *((q / 2, 6.6 - 0.32 * abs(abs(q / 2) - 2) ** 1.4) for q in range(-8, 9)))
            f.plate((y > 8.6) & (y < 10), trim, 0.35, 0.8)
            for q in (-1, 1):
                if wide: f.line(trim, 0.6, *((q * (2.6 + (1.5 - 0.17 * k) * math.cos(k * 0.75 + 1.2)), 3.6 + (1.7 - 0.2 * k) * math.sin(k * 0.75 + 1.2)) for k in range(9)), w=0.27)
                f.studs(gem, (q * 2.9, 9.1))
            if wide: f.line(trim, 0.75, (-4, 0.7), (-1.6, 0.9), (0, 2.2), (1.6, 0.9), (4, 0.7), w=0.42)
            if front:
                f.plate(np.hypot(x, y - 4.4) < 2, trim, 0.45, 0.95); f.fill(np.hypot(x, y - 4.4) < 1.3, gem, 0.75 - 0.2 * (x + y - 4.4)); f.plate((ax < 1.3) & (y > 8.3) & (y < 10.4), trim, 0.6, 1); f.fill((ax < 0.6) & (np.abs(y - 9.3) < 0.55), gem, 0.5)
            elif back:                                           # 불꽃 문장
                w = np.interp(y, [2, 3.2, 5, 6.2, 6.8], [0, 0.7, 1.6, 1.5, 0.6]); f.fill((np.abs(x + 0.4 * np.sin(y * 1.8)) < w + 0.45) & (y > 1.6) & (y < 7), trim, 0.55); f.fill((np.abs(x + 0.4 * np.sin(y * 1.8)) < w) & (y > 2) & (y < 6.6), gem, np.clip(1.15 - 0.14 * y, 0, 1))
        else:                                                    # 갈비뼈 사이로 붉은 빛이 새는 흑갑
            f.folds(f.torn(12), cloth, 1.7, 0.1, 0.42); f.fill(y < 10, cloth, 0.3 + 0.12 * (y > 6)); f.plate(y < 4.6, main, 0.6, 1)
            for q in range(4):                                   # 갈비뼈
                f.plate(np.abs(y - 5.2 - 1.35 * q - 0.16 * (4 - ax)) < 0.52, main, 0.5, 1.0)
            f.line(main, 1, (0, 4), (0, 9.6), w=0.5)
            if front:
                f.fill((np.hypot(x, y - 3.8) < 3.3) & (np.hypot(x, y - 2.6) > 2.7), trim, 0.62 - 0.05 * x)
                f.plate(np.hypot(x, y - 3) < 1.75, main, 0.5, 1); f.fill(np.hypot(x, y - 3) < 1.25, gem, 0.72 - 0.22 * (x + y - 3))
                for q in (-1, 1): f.line(trim, 0.6, (q * 2, 1.8), (q * 3, 1.1), (q * 3.9, 1.5), w=0.27)
            elif back:                                           # 빛나는 등줄기
                for q in range(6): f.plate((ax < 1.35) & (np.abs(y - 1.1 - 1.55 * q) < 0.6), main, 0.7, 1); f.fill((ax < 0.55) & (np.abs(y - 1.1 - 1.55 * q) < 0.3), trim, 0.65)
                for q in (-1, 1): f.line(trim, 0.6, (q * 1.4, 1), (q * 2.4, 2), (q * 2.2, 3.2), (q * 3.5, 4), w=0.27)
            else: f.line(trim, 0.6, (-1, 0.8), (0, 2), (-0.4, 3), (0.9, 4.2), w=0.27)
            f.plate((y > 9.4) & (y < 10.6), main, 0.6, 1); f.studs(trim, *((q, 9.9) for q in (-2.8, -1, 1, 2.8)))
    for side, f in faces(img, 40, 16, 4, 12, 4).items():
        x, y, ax = f.x, f.y, np.abs(f.x)
        if side == "top": f.plate(ax < 9, trim if s == "lord" else main, 0.5, 0.85); f.plate((ax < 1.2) & (np.abs(y - 2) < 1.2), main, 0.6, 1); continue
        out = side != "left"                                     # 안쪽 면은 단순하게
        if s == "novice":
            f.folds(y < 11, cloth, 1.6); f.quilt(y < 3.2, main); f.fill(np.abs(y - 3.2) < 0.3, main, 0.05); f.line(BONE, 0.9, (-2, 2.6), (2, 2.6), w=0.2)
            f.plate((y > 7) & (y < 10.8), main, 0.25, 0.7)
            for q in (7.8, 9, 10.1): f.line(BONE, 0.85, (-0.9, q - 0.4), (0.9, q + 0.4), w=0.26); f.line(BONE, 0.6, (-0.9, q + 0.4), (0.9, q - 0.4), w=0.26)
        elif s == "patrol":
            f.scales(y < 7.6, main, 1.5, 1.0, 0.25, 0.75); f.plate(y < 2, main, 0.6, 0.95); f.plate((y > 1.8) & (y < 3.6), main, 0.45, 0.8); f.studs(SILVER, (-1.3, 1), (1.3, 1), (-1.3, 2.8), (1.3, 2.8))
            f.plate((y > 7) & (y < 11), WOOD, 0.3, 0.75); f.plate((y > 7) & (y < 8.1), cloth, 0.5, 0.9); f.studs(SILVER, (-1.1, 9.4), (0.1, 9.4), (1.3, 9.4))
        elif s == "ash":
            f.folds(y < 7.4, SOOT, 1.4, 0.3, 0.8)
            for y0, y1 in ((3.6, 5.4), (1.9, 3.9), (0, 2.2)): f.plate((y > y0) & (y < y1 - 0.15 * ax), main, 0.35, 0.85)
            f.studs(BONE, (-1.4, 1), (1.4, 1), (-1.4, 4.3), (1.4, 4.3)); f.plate((y > 6.8) & (y < 11), main, 0.2, 0.7); f.fill(np.abs(y - 7.3) < 0.3, trim, 0.75)
            f.line(gem, 0.7, (-1.4, 8.2), (-0.4, 9), (0.4, 8.4), (1.2, 10), w=0.27)
            if out: f.plate(ax + np.abs(y - 2.5) < 1.6, trim, 0.6, 1); f.fill(ax + np.abs(y - 2.5) < 0.85, gem, 0.75)
        elif s == "frost":
            f.folds(y < 7.4, cloth, 1.4, 0.35, 0.8); f.scales((y > 2.4) & (y < 5.4), main, 2.0, 1.4, 0.4, 0.95); f.plate(y < 3, main, 0.5, 0.95); f.plate((y > 6.8) & (y < 11), main, 0.35, 0.8); f.plate((y > 6.8) & (y < 7.8), cloth, 0.5, 1)
            if out:
                for q, h in ((-1.2, 1.9), (0, 2.8), (1.2, 1.7)): f.plate(np.abs(x - q) * 2.4 + np.abs(y - 1.9) < h * 0.8, gem, 0.45, 0.95)
                f.line(gem, 0.6, (-1.2, 10.2), (0, 8.6), (1.2, 10.2), w=0.27)
        elif s == "lord":
            f.folds(y < 7.4, cloth, 1.4, 0.15, 0.45); f.scales((y > 3) & (y < 6), main, 2.0, 1.3, 0.5, 1.1); f.plate(y < 2.1, trim, 0.5, 0.95); f.plate((y > 1.9) & (y < 3.7 - 0.2 * ax), trim, 0.3, 0.75); f.fill(np.abs(y - 6) < 0.27, trim, 0.6)
            f.plate((y > 6.8) & (y < 11), main, 0.5, 1); f.plate((y > 6.8) & (y < 7.8), trim, 0.5, 0.9); f.fill(np.abs(y - 10.7) < 0.3, trim, 0.55)
            f.line(trim, 0.6, (-1.3, 8.6), (0, 9.8), (1.3, 8.6), w=0.27)
            if out: f.plate(np.hypot(x, y - 1.7) < 1.35, trim, 0.6, 1); f.fill(np.hypot(x, y - 1.7) < 0.85, gem, 0.8 - 0.25 * (x + y - 1.7))
        else:
            f.fill(y < 7.4, cloth, 0.22); f.line(cloth, 0.5, (-1, 5), (0.4, 6), (-0.2, 7.2), w=0.27)
            for y0, y1 in ((3.5, 5.6), (1.8, 4), (0, 2.4)): f.plate((y > y0) & (y < y1 - 0.2 * ax), main, 0.6, 1); f.fill(np.abs(y - y1 + 0.2 * ax) < 0.27, trim, 0.55)
            f.plate((y > 6.8) & (y < 11), main, 0.5, 1); f.line(trim, 0.62, (-1.3, 7.4), (-0.3, 8.4), (-0.7, 9.4), (0.5, 10.6), w=0.27); f.line(trim, 0.45, (-0.3, 8.4), (1.2, 8), w=0.27)
            if out: f.fill((np.hypot(x, y - 1.5) < 1.4) & (np.hypot(x, y - 0.8) > 1), trim, 0.7)


def legs(s, img):
    """허리와 다리 (leggings 그림)"""
    main, cloth, trim, gem = LOOK[s]
    for side, f in faces(img, 16, 16, 8, 12, 4).items():
        if side == "top": continue
        x, y, ax = f.x, f.y, np.abs(f.x)
        f.folds(y > 7, cloth, 2.0, 0.2, 0.5); f.plate((y > 7.5) & (y < 9.6), WOOD if s in ("novice", "patrol") else main, 0.35, 0.8)
        f.studs(trim if s != "patrol" else GOLD, (-3, 8.4), (3, 8.4))
        if side == "front": f.plate((ax < 1.3) & (y > 7.2) & (y < 9.9), trim if s != "blood" else VOID, 0.5, 0.95); f.fill((ax < 0.7) & (np.abs(y - 8.5) < 0.7), gem, 0.7)
    for side, f in faces(img, 0, 16, 4, 12, 4).items():
        if side == "top": continue
        x, y, ax = f.x, f.y, np.abs(f.x); fr, out = side == "front", side == "right"
        if s == "novice":                                        # 주름 바지에 덧댄 가죽, 허벅지 주머니
            f.folds(y < 9.6, cloth, 1.7, 0.25, 0.6)
            if fr: f.quilt((ax < 1.6) & (y > 3.8) & (y < 6.8), main, 2.0); f.line(BONE, 0.9, (-1.6, 3.8), (1.6, 3.8), w=0.24); f.line(BONE, 0.6, (-1.6, 6.8), (1.6, 6.8), w=0.24)
            if out: f.plate((ax < 1.4) & (y > 1.4) & (y < 4.2), WOOD, 0.35, 0.85); f.fill((ax < 1.4) & (np.abs(y - 2.3) < 0.25), WOOD, 0); f.studs(trim, (0, 2.9))
        elif s == "patrol":                                      # 사슬 허벅지, 못 박은 무릎판, 옆줄
            f.folds(y < 9.6, cloth, 1.7, 0.35, 0.7); f.scales(y < 4.4, main, 1.5, 1.0, 0.25, 0.75); f.fill(np.abs(y - 4.4) < 0.27, trim, 0.8)
            if out: f.fill((ax < 0.55) & (y > 4.4) & (y < 9.6), trim, 0.8)
            else: f.plate((ax < 1.7) & (y > 4.8) & (y < 7.4), main, 0.45, 0.95); f.studs(SILVER, (-1, 5.9), (1, 5.9))
        elif s == "ash":                                         # 못 박은 판을 겹친 허벅지, 금이 간 무릎
            f.folds(y < 9.6, SOOT, 1.4, 0.3, 0.8)
            for y0, y1 in ((5.6, 9.4), (3.2, 5.2), (1.5, 3.6), (0, 1.9)): f.plate((y > y0) & (y < y1 - 0.15 * ax) & (ax < (1.8 if y0 > 5 else 9)), main, 0.28, 0.8)
            f.studs(BONE, (-1.4, 2.4), (1.4, 2.4), (-1.4, 4.1), (1.4, 4.1)); f.line(gem, 0.7, (-0.9, 6.8), (0.1, 7.4), (-0.3, 8.2), (0.9, 9), w=0.27)
            if fr: f.plate(ax * 1.1 + np.abs(y - 5.4) < 1.9, trim, 0.5, 0.95); f.fill(ax * 1.1 + np.abs(y - 5.4) < 1, gem, 0.72)
        elif s == "frost":                                       # 은비늘 허벅지, 얼음 무릎, 새긴 정강이
            f.folds(y < 9.6, cloth, 1.4, 0.35, 0.8); f.scales(y < 5, main, 2.0, 1.45, 0.4, 0.95); f.plate((y > 5) & (y < 9.4) & (ax < 1.8), main, 0.4, 0.85)
            f.line(gem, 0.55, (-1.2, 7.4), (0, 8.6), (1.2, 7.4), w=0.27)
            if fr or out: f.plate(ax * 1.4 + np.abs(y - 5.3) < 2.3, gem, 0.45, 0.95); f.fill((np.abs(x + 0.25) < 0.26) & (y > 4.2) & (y < 5.8), gem, 1)
        elif s == "lord":                                        # 금테 두른 비늘, 태양 무릎, 금 덩굴
            f.folds(y < 9.6, cloth, 1.4, 0.15, 0.45); f.scales(y < 4.6, main, 2.0, 1.45, 0.5, 1.1); f.fill(np.abs(y - 4.4) < 0.3, trim, 0.6); f.plate((y > 4.6) & (y < 9.4) & (ax < 1.8), main, 0.5, 1)
            f.line(trim, 0.6, (-1.1, 7.2), (0, 8.4), (1.1, 7.2), w=0.27); f.line(trim, 0.45, (0, 8.4), (0, 9.4), w=0.27)
            if out: f.plate((ax < 1.5) & (y < 4 - ax), trim, 0.35, 0.85); f.studs(gem, (0, 1.6), r=0.55)
            if fr: f.plate(np.hypot(x, y - 5.5) < 1.65, trim, 0.5, 1); f.fill(np.hypot(x, y - 5.5) < 0.95, gem, 0.8 - 0.25 * (x + y - 5.5))
        else:                                                    # 붉은 빛이 새는 검은 근육판
            f.fill(y < 9.6, cloth, 0.28)
            for y0, y1 in ((5.4, 9.4), (3.5, 5.5), (1.8, 3.8), (0, 2.1)): f.plate((y > y0) & (y < y1 - 0.25 * ax) & (ax < (1.75 if y0 > 5 else 9)), main, 0.55, 1); f.fill((np.abs(y - y1 + 0.25 * ax) < 0.27) & (y0 < 5), trim, 0.55)
            f.line(trim, 0.62, (-0.8, 6.6), (0.2, 7.4), (-0.4, 8.2), (0.8, 9.2), w=0.27)
            if out: f.line(trim, 0.6, (1.2, 0.6), (0.1, 1.6), (0.7, 2.8), (-0.6, 4), w=0.27)
            if fr: f.plate(ax * 1.2 + np.abs(y - 5.4) < 2.1, main, 0.7, 1); f.fill(ax * 1.2 + np.abs(y - 5.4) < 1.15, gem, 0.72 - 0.15 * (x + y - 5.4))


def boots(s, img):
    for side, f in faces(img, 0, 16, 4, 12, 4).items():
        if side != "top": boot(f, s, 0 if s in ("novice", "patrol") else 1, side)


# 신발 목이 바지 위로 계단지게 솟는 높이 (바깥 면 8단: 뒤 → 앞)
CUFF = {"novice": (0, 0, 0.5, 1, 1, 0.5, 0, 0), "patrol": (0, 0.5, 1, 2, 2, 1, 0.5, 0), "ash": (1, 2.5, 2.5, 1, 1, 1.5, 1.5, 0), "frost": (0, 1, 0, 2, 3, 1, 2, 0),
        "lord": (3, 2.5, 2, 1, 0.5, 1, 1.5, 0.5), "blood": (3.5, 3, 2, 1.5, 0.5, 0, 1, 2)}


def boot(f, s, high, side):
    main, cloth, trim, gem = LOOK[s]
    x, y, ax = f.x, f.y, np.abs(f.x)
    step = np.clip(((x + 2) * 2).astype(int), 0, 7); cuff = np.array(CUFF[s])
    top = 7.6 - high - {"right": cuff[step], "back": np.where(x > 0, cuff[0] * (step - 3) / 4, 0), "front": np.where(ax < 1, 1.2 * high, 0)}.get(side, 0)
    f.plate(y > top, main if s != "patrol" else WOOD, 0.3, 0.75); f.plate((y > top) & (y < top + 1.4), trim if s != "blood" else VOID, 0.45, 0.85)
    f.plate(y > 10.8, SOOT if s in ("novice", "patrol", "ash") else main, 0.2, 0.6)
    if s == "blood": f.fill(np.abs(y - top - 1.6) < 0.3, trim, 0.62)
    if high:                                                     # 겹친 발등판
        f.plate((y > 9.2) & (y < 11 - 0.25 * ax), main, 0.35, 0.8); f.plate(ax + np.abs(y - 9.4) < 1.4, trim if s != "blood" else VOID, 0.5, 1); f.fill(ax + np.abs(y - 9.4) < 0.8, gem, 0.7)
    else:                                                        # 조임 가죽끈
        for q in (9.4, 10.4): f.fill(np.abs(y - q) < 0.27, SOOT, 0.7); f.studs(trim, (0, q), r=0.4)


# ── 투구 (큐브 모델). 머리는 4~12, 앞은 z 가 작은 쪽 ──

class Helm:
    SIZE = 256

    def __init__(self):
        self.els, self.img = [], np.zeros((self.SIZE, self.SIZE, 4), np.uint8); self.at = [0, 0, 0]

    def patch(self, w, h):
        w, h = max(1, math.ceil(w * K)), max(1, math.ceil(h * K)); x, y, row = self.at
        if x + w > self.SIZE: x, y, row = 0, y + row, 0
        assert y + h <= self.SIZE, "투구 그림이 가득 참"
        self.at = [x + w, y, max(row, h)]
        return x, y, w, h

    def box(self, x0, y0, z0, x1, y1, z1, ramp, lo=0.35, hi=0.75, lit=False, deco=None):
        """deco(면, x, y, 칠하기): 앞면(north) 등에 무늬. x, y 는 면의 왼쪽 위에서 잰 칸"""
        e = 0.004 * (len(self.els) % 25)                         # 겹친 면이 깜빡이지 않게 조금씩 다르게
        fs = {}
        for d, w, h, k in (("north", x1 - x0, y1 - y0, 0), ("south", x1 - x0, y1 - y0, -0.06), ("east", z1 - z0, y1 - y0, -0.03),
                           ("west", z1 - z0, y1 - y0, -0.03), ("up", x1 - x0, z1 - z0, 0.14), ("down", x1 - x0, z1 - z0, -0.25)):
            x, y, pw, ph = self.patch(w, h)
            Y, X = np.mgrid[0:ph, 0:pw]
            tone = hi + k - (hi - lo) * Y / max(1, ph - 1) * (d not in ("up", "down"))
            if min(pw, ph) > 2: tone = np.where((Y == 0) | (X == 0), tone + 0.16, np.where((Y == ph - 1) | (X == pw - 1), tone - 0.2, tone))
            rgb = pick(ramp, tone, (ph, pw))
            if deco:
                def put(m, r, t): rgb[m] = pick(r, t, m.shape)[m]
                deco(d, (X + 0.5) / K, (Y + 0.5) / K, put)
            self.img[y:y + ph, x:x + pw] = np.dstack([rgb, np.full((ph, pw), 255)])
            c = 16 / self.SIZE
            fs[d] = {"uv": [x * c, y * c, (x + pw) * c, (y + ph) * c], "texture": "#main"}
        el = {"from": [round(v - e, 3) for v in (x0, y0, z0)], "to": [round(v + e, 3) for v in (x1, y1, z1)], "faces": fs}
        if lit: el |= {"light_emission": 13, "shade": False}
        self.els.append(el)

    def pair(self, x0, *rest, **kw):
        y0, z0, x1, *more = rest
        self.box(x0, y0, z0, x1, *more, **kw); self.box(16 - x1, y0, z0, 16 - x0, *more, **kw)

    def curve(self, f, r0, r1, ramp, n=8, lit=False, lo=0.45, hi=0.75, two=True):
        """좌우 한 쌍의 굽은 뿔. f(q) → (x, y, z)"""
        for q in np.linspace(0, 1, n):
            x, y, z = f(q); r = r0 + (r1 - r0) * q; b = 0.25 * q
            (self.pair if two else self.box)(x - r, y - r, z - r, x + r, y + r, z + r, ramp, lo=lo + b, hi=min(1, hi + b), lit=lit)

    def model(self, name):
        return {"credit": f"정현공책RPG {name}", "texture_size": [self.SIZE] * 2, "textures": {"main": f"jhrpg:item/armor/{name}_worn", "particle": f"jhrpg:item/armor/{name}_worn"},
                "elements": self.els, "display": {"head": {"scale": [1.6, 1.6, 1.6]}}}


def shell(h, ramp, face=10, low=4.6, visor=False, **kw):
    """투구 껍데기: 정수리·뒤·옆·이마·볼"""
    h.box(3.2, 11.6, 3.2, 12.8, 13.2, 12.8, ramp, 0.5, 0.85); h.box(4.2, 13, 4.2, 11.8, 14, 11.8, ramp, 0.6, 0.95)
    h.box(3, low, 11.8, 13, 12.4, 13, ramp, 0.3, 0.7); h.pair(3, low, 4, 4.1, 12.4, 12.4, ramp, lo=0.3, hi=0.7)
    h.box(3, face, 2.9, 13, 12.4, 4.2, ramp, 0.45, 0.85)
    if visor: h.pair(3, low, 2.9, 7.4, 7.6, 4, ramp, lo=0.25, hi=0.65); h.pair(3, 7, 2.9, 4.4, face + 0.4, 4, ramp)


def helm(s):
    h = Helm(); main, cloth, trim, gem = LOOK[s]
    if s == "novice":                                            # 귀덮개 달린 가죽 모자와 깃털
        shell(h, main, 10.4, 7.4); h.box(2.7, 9.8, 2.6, 13.3, 11, 13.3, SOOT, 0.5, 0.9)
        h.box(7.2, 9.6, 2.3, 8.8, 11.2, 3, trim, 0.6, 0.95); h.pair(2.8, 5, 6, 4, 8, 10, main, lo=0.25, hi=0.6)
        for i, q in enumerate(np.linspace(0, 1, 6)): h.box(12.8, 10.5 + 5.5 * q, 6 + 4 * q ** 2, 13.4, 12.6 + 5.5 * q, 8.6 + 3.4 * q ** 2 - 1.5 * (q > 0.9), LEAF, 0.4 + 0.08 * i, 0.7 + 0.05 * i)
    elif s == "patrol":                                          # 챙 넓은 강철 모자와 붉은 술
        shell(h, main, 10.4, 6); h.box(1.6, 10, 1.4, 14.4, 10.9, 14.4, main, 0.6, 0.95); h.box(3, 10.8, 2.8, 13, 11.9, 13.1, BLUE, 0.5, 0.9)
        h.box(7.3, 12, 3, 8.7, 14.8, 13, SILVER, 0.6, 0.95)
        for i in range(5): h.box(7.2, 14.4 + [0.4, 0.9, 1.1, 0.8, 0][i] - 0.8, 3.6 + i * 2.1, 8.8, 15.2 + [0.4, 0.9, 1.1, 0.8, 0][i], 5.8 + i * 2.1, RED, 0.4, 0.85)
        h.box(7.4, 13, 13, 8.6, 14.4, 14.6, RED, 0.3, 0.7); h.box(7.6, 9, 14, 8.4, 13.4, 15, RED, 0.2, 0.7)
    elif s == "ash":                                             # 눈구멍에 불씨가 남은 파수 투구
        def cracks(d, x, y, put):
            if d in ("north", "east", "west", "south"): put(np.abs(x - 2.6 - 0.5 * np.sign(np.sin(y * 4))) < 0.3, HOT, 0.75)
        shell(h, main, 9.4, 4, visor=True); h.box(4.2, 7, 3.6, 11.8, 9.8, 4, SOOT, 0, 0.1)
        h.pair(4.7, 7.9, 3.3, 6.9, 8.9, 4, HOT, lo=0.7, hi=0.9, lit=True)
        h.box(7.3, 4.4, 2.4, 8.7, 13.6, 3.6, trim, 0.45, 0.9); h.box(7.3, 13, 2.8, 8.7, 14.8, 12.6, trim, 0.5, 0.9)
        h.pair(2.5, 6.4, 5.6, 3.6, 11.2, 10.4, main, lo=0.4, hi=0.8, deco=cracks)
        h.pair(4.6, 4.8, 2.6, 5.2, 6.8, 3.2, SOOT, lo=0, hi=0.2); h.pair(5.9, 4.8, 2.6, 6.5, 6.8, 3.2, SOOT, lo=0, hi=0.2)
    elif s == "frost":                                           # 얼음 관을 쓴 은투구
        shell(h, main, 9.8, 4.6); h.pair(3, 4.6, 2.9, 5, 10, 4.2, main); h.box(7.4, 7.2, 2.6, 8.6, 11, 3.6, main, 0.6, 0.95)
        h.box(2.6, 10.8, 2.4, 13.4, 12.6, 13.4, NAVY, 0.5, 0.95); h.box(2.5, 12.2, 2.3, 13.5, 12.8, 13.5, SILVER, 0.7, 1)
        for x, z, t in ((8, 2.8, 6.4), (4.6, 2.9, 4.2), (11.4, 2.9, 4.2), (2.9, 6, 3.4), (13.1, 6, 3.4), (2.9, 10, 2.4), (13.1, 10, 2.4)):
            w = 1.25 if x == 8 else 0.95
            h.box(x - w, 12.4, z - 0.7, x + w, 12.4 + t * 0.6, z + 0.7, ICE, 0.3, 0.7, True); h.box(x - w * 0.6, 12.4 + t * 0.55, z - 0.5, x + w * 0.6, 12.4 + t * 0.85, z + 0.5, ICE, 0.55, 0.85, True); h.box(x - w * 0.28, 12.4 + t * 0.8, z - 0.3, x + w * 0.28, 12.4 + t, z + 0.3, ICE, 0.9, 1, True)
        h.box(7, 10.6, 2, 9, 12.8, 2.8, ICE, 0.5, 0.95, True)
    elif s == "lord":                                            # 금뿔과 불꽃 갈기
        shell(h, main, 9.6, 4, visor=True); h.box(4.2, 7, 3.6, 11.8, 10, 4, NIGHT, 0, 0); h.pair(4.8, 8, 3.3, 7, 8.9, 4, FIRE, lo=0.75, hi=0.95, lit=True)
        h.box(2.7, 9.8, 2.5, 13.3, 11.2, 13.3, trim, 0.45, 0.85); h.box(7.2, 5, 2.4, 8.8, 10.6, 3.4, trim, 0.4, 0.9); h.pair(2.9, 4, 2.7, 7.2, 4.8, 13, trim, lo=0.35, hi=0.7)
        h.box(6.8, 10.2, 1.9, 9.2, 12.8, 2.8, trim, 0.6, 1); h.box(7.2, 10.7, 1.6, 8.8, 12.3, 2.4, FIRE, 0.6, 0.95, True)
        h.curve(lambda q: (2.4 - 4.6 * math.sin(q * 1.9), 10.8 + 9 * q ** 1.5, 6.6 - 1.6 * q), 1.5, 0.45, trim, 9)
        for i in range(7):                                       # 정수리에서 뒤로 넘어가는 불꽃
            z, t = 3.6 + i * 1.75, 2.2 + 2.6 * math.sin((i + 1) * 0.55) + (0.9 if i % 2 else 0)
            h.box(7.1, 13.4, z, 8.9, 13.4 + t * 0.6, z + 1.8, FIRE, 0.35, 0.65, True); h.box(7.4, 13.4 + t * 0.55, z + 0.4, 8.6, 13.4 + t, z + 1.9, FIRE, 0.7, 1, True)
        for i in range(4): h.box(7.1, 9.4 - i * 2 + 1.6, 13 + i * 0.35, 8.9, 13.6 - i * 2, 15.2 - i * 0.35, FIRE, 0.3 + 0.12 * i, 0.55 + 0.12 * i, True)
    else:                                                        # 붉은 달을 등진 검은 투구
        shell(h, main, 9.6, 4, visor=True); h.box(4.2, 7, 3.6, 11.8, 10, 4, VOID, 0, 0); h.pair(4.6, 8, 3.3, 7, 8.8, 4, BLOOD, lo=0.6, hi=0.8, lit=True)
        h.box(7.3, 4.2, 2.3, 8.7, 13.8, 3.5, main, 0.6, 1); h.pair(4.9, 4.8, 2.7, 5.5, 7.4, 3.2, BLOOD, lo=0.4, hi=0.65, lit=True)
        h.box(2.8, 9.8, 2.6, 13.2, 10.5, 13.2, BLOOD, 0.45, 0.6, True); h.box(6.9, 10.4, 1.9, 9.1, 12.8, 2.8, VOID, 0.8, 1); h.box(7.3, 10.8, 1.6, 8.7, 12.4, 2.4, ROSE, 0.55, 0.9, True)
        h.curve(lambda q: (2.6 - 3.4 * math.sin(q * 1.5), 11.2 + 2.6 * math.sin(q * 2.2), 6 + 9.5 * q), 1.45, 0.5, main, 8, hi=0.95, lo=0.6)
        g = lambda x, y: (math.hypot(x - 8, y - 17) <= 9.4) and (math.hypot(x - 8, y - 19.6) > 8.2)          # 뒤에 뜬 초승달
        for iy in range(26):
            y = 5.5 + iy; run = [i for i in range(20) if g(-1.5 + i, y + 0.5)]
            for part in ([i for i in run if i < 10], [i for i in run if i >= 10]):
                if part: h.box(-2 + part[0], y, 15.2, -1 + part[-1], y + 1, 16, BLOOD, 0.4 + 0.012 * iy, 0.5 + 0.018 * iy, True)
    return h


# ── 아이템 그림 ──

def outline(rgba, col=(20, 14, 26)):
    on = rgba[..., 3] > 0; p = np.pad(on, 1)
    grow = (p[:-2, 1:-1] | p[2:, 1:-1] | p[1:-1, :-2] | p[1:-1, 2:]) & ~on
    rgba[grow] = (*col, 255)
    return rgba


def icon(s, slot, tex, leg, h, model):
    """32x32 도트 그림. 갑옷·다리는 입은 그림의 앞면을 그대로 옮긴다"""
    out = np.zeros((32, 32, 4), np.uint8)
    def paste(src, x, y):
        a = src[..., 3] > 0; out[y:y + src.shape[0], x:x + src.shape[1]][a] = src[a]
    cut = lambda img, x, y, w, hh: img[y * K:(y + hh) * K, x * K:(x + w) * K].copy()
    if slot == 0:
        qs, key = list(gs.quads(model, h.img, h.img)), (255, 0, 255)
        r = gs.rot(12, 152, 0); pts = np.array([r @ p for o, a, b, *_ in qs for p in (o, o + a, o + b, o + a + b)])
        lo, hi = pts.min(0), pts.max(0); scale = 29.5 / max(hi[0] - lo[0], hi[1] - lo[1])
        im = np.array(gs.render(qs, r, -(lo + hi) / 2, (32, 32), scale, key)); on = (im != key).any(-1)
        out = np.dstack([im, on * 255]).astype(np.uint8)
    elif slot == 1:
        arm = cut(tex, 44, 20, 4, 7); paste(arm, 1, 6); paste(arm[:, ::-1], 23, 6); paste(cut(tex, 20, 20, 8, 12), 8, 4)
        out[4:6, 14:18] = 0                                      # 목둘레
    elif slot == 2:
        l = cut(leg, 4, 20, 4, 10); paste(l, 7, 10); paste(l[:, ::-1], 17, 10); w = cut(leg, 20, 27, 8, 4); paste(np.concatenate([w[:, :1], w, w[:, -1:]], 1), 7, 4)
    else:
        for ox, oy in ((14, 2), (2, 6)):                         # 옆에서 본 장화 한 켤레
            img = np.zeros((22, 16, 4), np.uint8); f = Face.__new__(Face)
            f.px = img; yy, xx = np.mgrid[0:22, 0:16]; f.x, f.y, f.w, f.h = (xx - 8.0) / 2, yy / 22 * 6.6 + 5.4, 8, 6
            main, _, trim, gem = LOOK[s]; m = (xx < 9) | (yy > 13) & (xx < 9 + (yy - 12) * 1.6)
            f.plate(m, WOOD if s == "patrol" else main, 0.35, 0.85); f.plate(m & (yy > 18), SOOT if s in ("novice", "patrol", "ash") else trim, 0.3, 0.6)
            f.plate((yy < 5) & (xx < 10), trim if s != "blood" else VOID, 0.5, 0.95); f.plate((yy > 11) & (yy < 14) & (xx < 9), trim, 0.35, 0.65)
            if s not in ("novice", "patrol"): f.fill(np.abs(xx - 4.5) + np.abs(yy - 8.5) < 3, gem, 0.72)
            on = outline(np.pad(img, ((1, 1), (1, 1), (0, 0)))); a = on[..., 3] > 0; yy0, xx0 = oy - 1, ox - 1
            sub = out[yy0:yy0 + 24, xx0:xx0 + 18]; sub[a[:sub.shape[0], :sub.shape[1]]] = on[:sub.shape[0], :sub.shape[1]][a[:sub.shape[0], :sub.shape[1]]]
        return out
    return outline(out)


# ── 미리보기: 마네킹에 입혀 본다 (앞은 +z) ──

def skinbox(x, y, z, w, h, d, inf, tex, uv, mirror=False):
    x0, y0, z0, x1, y1, z1 = x - inf, y - inf, z - inf, x + w + inf, y + h + inf, z + d + inf
    k = tex.shape[1] // 64
    cut = lambda ax, ay, aw, ah: tex[ay * k:(ay + ah) * k, ax * k:(ax + aw) * k]
    u, v = uv
    t = {"r": cut(u, v + d, d, h), "f": cut(u + d, v + d, w, h), "l": cut(u + d + w, v + d, d, h), "b": cut(u + 2 * d + w, v + d, w, h), "t": cut(u + d, v, w, d)}
    if mirror: t = {k: a[:, ::-1] for k, a in ({**t, "r": t["l"], "l": t["r"]}).items()}
    V = lambda *a: np.array(a, float); W, H, D = x1 - x0, y1 - y0, z1 - z0
    for o, a, b, k in ((V(x0, y1, z1), V(W, 0, 0), V(0, -H, 0), "f"), (V(x1, y1, z0), V(-W, 0, 0), V(0, -H, 0), "b"), (V(x0, y1, z0), V(0, 0, D), V(0, -H, 0), "r"),
                       (V(x1, y1, z1), V(0, 0, -D), V(0, -H, 0), "l"), (V(x0, y1, z0), V(W, 0, 0), V(0, 0, D), "t")):
        yield o, a, b, t[k].astype(float), False


def worn(tex, leg, model, img):
    out = []
    flat = lambda c: np.full((64 * K, 64 * K, 4), (*c, 255), float)
    skin, shirt = flat((196, 152, 122)), flat((92, 92, 100))
    head = flat((196, 152, 122)); head[12 * K:13 * K, 10 * K:11 * K] = head[12 * K:13 * K, 13 * K:14 * K] = (40, 40, 60, 255)
    out += skinbox(-4, 24, -4, 8, 8, 8, 0, head, (0, 0)); out += skinbox(-4, 12, -2, 8, 12, 4, 0, shirt, (16, 16))
    for x, m in ((-8, False), (4, True)): out += skinbox(x, 12, -2, 4, 12, 4, 0, skin, (40, 16)); out += skinbox(x, 12, -2, 4, 12, 4, 1, tex, (40, 16), m)
    for x, m in ((-3.98, False), (-0.02, True)):
        out += skinbox(x, 0, -2, 4, 12, 4, 0, shirt, (0, 16)); out += skinbox(x, 0, -2, 4, 12, 4, 0.5, leg, (0, 16), m); out += skinbox(x, 0, -2, 4, 12, 4, 0.98, tex, (0, 16), m)
    out += skinbox(-4, 12, -2, 8, 12, 4, 1.01, tex, (16, 16)); out += skinbox(-4, 12, -2, 8, 12, 4, 0.5, leg, (16, 16))
    turn = np.diag([-1.0, 1, -1])
    for o, a, b, t, emit in gs.quads(model, img, img): out.append((turn @ o + (0, 28, 0), turn @ a, turn @ b, t, emit))
    return out


def cloth_maps(s, k):
    """입은 그림 두 장(갑옷·신발, 다리)을 한 칸 k 도트로"""
    global K
    old, K = K, k
    tex, leg = (np.zeros((32 * k, 64 * k, 4), np.uint8) for _ in range(2))
    body(s, tex); boots(s, tex); legs(s, leg)
    K = old
    return tex, leg


def main():
    A = PACK / "textures"; views, icons = [], Image.new("RGB", (4 * 140, len(IDS) * 140), (70, 74, 84))
    for d in ("item/armor", "entity/equipment/humanoid", "entity/equipment/humanoid_leggings"): (A / d).mkdir(parents=True, exist_ok=True)
    m = lambda n: {"type": "minecraft:model", "model": f"jhrpg:item/armor/{n}"}
    for row, (s, ids) in enumerate(IDS.items()):
        tex, leg = cloth_maps(s, WORN); small = cloth_maps(s, K)
        Image.fromarray(tex).save(A / f"entity/equipment/humanoid/{s}.png"); Image.fromarray(leg).save(A / f"entity/equipment/humanoid_leggings/{s}.png")
        write_json(PACK / f"equipment/{s}.json", {"layers": {k: [{"texture": f"jhrpg:{s}"}] for k in ("humanoid", "humanoid_leggings")}})
        h = helm(s); model = h.model(ids[0]); img = Image.fromarray(h.img)
        assert all(-16 <= v <= 32 for e in h.els for v in e["from"] + e["to"]), s
        img.save(A / f"item/armor/{ids[0]}_worn.png"); write_json(PACK / f"models/item/armor/{ids[0]}_worn.json", model)
        for slot, name in enumerate(ids):
            im = Image.fromarray(icon(s, slot, *small, h, model)); im.save(A / f"item/armor/{name}.png")
            big = im.resize((128, 128), Image.NEAREST); icons.paste(big, (slot * 140 + 6, row * 140 + 6), big)
            write_json(PACK / f"models/item/armor/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/armor/{name}"}})
            write_json(PACK / f"items/armor/{name}.json", {"model": m(name) if slot else {"type": "minecraft:select", "property": "minecraft:display_context",
                       "cases": [{"when": "head", "model": m(name + "_worn")}], "fallback": m(name)}})
        qs = worn(tex, leg, model, img)
        for x, (ry, rx) in enumerate(((-28, 8), (152, 8))):
            r = gs.rot(rx, ry, 0); views.append((gs.render(qs, r, r @ np.array([0, -19.0, 0]), (380, 480), 10.5, (152, 156, 162)), row, x))
        print(s, "투구 큐브", len(h.els))
    sheet = Image.new("RGB", (3 * 760, 2 * 480))
    for v, row, x in views: sheet.paste(v, (row % 3 * 760 + x * 380, row // 3 * 480))
    sheet.save(ROOT / "build/armor.png"); icons.save(ROOT / "build/armor_icons.png")


if __name__ == "__main__":
    main()
