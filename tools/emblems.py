"""창 가운데에 들어가는 금색 문양 일러스트. gen_board.py 가 가져다 쓴다.

emblem(이름) -> 420x92 그림: 겹친 마름모 선 + 가운데 원형 메달 + 메달 안의 상징.
새 창(강화, 상점 등)에 문양이 필요하면 SYMBOLS 에 상징을 추가한다.
"""
import math
import random
from PIL import Image, ImageDraw

EW, EH = 420, 92
CX, CY = EW // 2, EH // 2
INK = (13, 10, 9, 255)
GOLD_L, GOLD, GOLD_D = (246, 222, 160, 255), (196, 158, 92, 255), (112, 84, 48, 255)
STEEL_L, STEEL, STEEL_D = (240, 244, 244, 255), (164, 174, 180, 255), (88, 96, 106, 255)


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def shape(img, points, light, fill, dark):
    """외곽선이 있는 다각형. 위쪽 가장자리는 밝게, 아래쪽 가장자리는 어둡게 칠한다."""
    mask = Image.new("1", img.size)
    ImageDraw.Draw(mask).polygon(points, fill=1)
    px, (w, h) = mask.load(), img.size

    def inside(x, y):
        return 0 <= x < w and 0 <= y < h and px[x, y]

    for y in range(h):
        for x in range(w):
            if inside(x, y):
                img.putpixel((x, y), light if not inside(x, y - 1) else dark if not inside(x, y + 1) else fill)
            elif any(inside(x + a, y + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                img.putpixel((x, y), INK)


# 영역별 색: (밝은 선, 중간, 어두운 선), 판 색, 제목 줄 색, 모서리 모양
THEMES = {
    "quest": ((GOLD_L, GOLD, GOLD_D), (29, 23, 20), (30, 34, 40), "step"),
    "forge": (((255, 212, 148, 255), (226, 122, 56, 255), (128, 56, 30, 255)), (32, 21, 18), (50, 27, 21), "spike"),
    "shop": (((240, 242, 176, 255), (156, 182, 86, 255), (78, 100, 48, 255)), (23, 27, 21), (29, 41, 31), "step"),
    "party": (((204, 230, 252, 255), (94, 152, 210, 255), (46, 82, 130, 255)), (20, 24, 32), (25, 36, 54), "plate"),
    "skill": (((236, 212, 255, 255), (162, 112, 224, 255), (86, 56, 138, 255)), (25, 20, 34), (38, 28, 56), "round"),
    "jewel": (((255, 220, 230, 255), (218, 124, 154, 255), (126, 60, 86, 255)), (31, 21, 26), (50, 28, 39), "round"),
    "codex": (((240, 214, 188, 255), (184, 72, 62, 255), (102, 38, 36, 255)), (28, 19, 18), (46, 25, 24), "spike"),
    "job": (((210, 240, 220, 255), (100, 168, 146, 255), (48, 92, 82, 255)), (20, 26, 25), (25, 41, 39), "step"),
    "dungeon": (((222, 226, 236, 255), (134, 142, 164, 255), (70, 76, 96, 255)), (22, 23, 28), (33, 35, 45), "plate"),
    "win": (((255, 246, 190, 255), (244, 192, 72, 255), (150, 100, 34, 255)), (38, 29, 16), (62, 45, 18), "step"),
    "fail": (((255, 186, 170, 255), (206, 62, 54, 255), (112, 30, 34, 255)), (31, 17, 18), (54, 21, 23), "spike"),
}


def p_quest(x, y, u, v):
    """겹친 마름모. s = |dx| + |dy| 가 같은 점이 마름모 하나다."""
    s = u + v
    a = {34: 0.55, 36: 0.95, 37: 0.95, 41: 0.45, 48: 0.8, 49: 0.8, 52: 0.35, 60: 0.6, 61: 0.6, 64: 0.28, 72: 0.42, 73: 0.42,
         84: 0.3, 85: 0.3, 97: 0.2, 98: 0.2, 112: 0.13, 128: 0.08}.get(s, 0)
    if a == 0 and v <= 40:
        if 42 <= s <= 47 and u % 3 == 0:
            a = 0.30
        elif 53 <= s <= 59 and v % 3 == 0:
            a = 0.20
        elif 65 <= s <= 71 and u % 4 == 0:
            a = 0.14
        elif 37 < s < 84 and u < 3 and u != 1:
            a = 0.25
    return a


def p_forge(x, y, u, v):
    """톱니바퀴와 사방으로 튀는 불꽃 줄기"""
    r, t = math.hypot(x, y), math.atan2(y, x)
    tooth = math.cos(t * 16) > 0
    edge = 42 if tooth else 37
    if abs(r - edge) < 0.8 or (37 <= r <= 42 and abs(math.cos(t * 16)) < 0.17):
        return 0.9
    if abs(r - 33.5) < 0.6:
        return 0.5
    if r > 47:
        k = (t / math.tau * 28) % 1
        n = int(t / math.tau * 28) % 3
        if abs(k - 0.5) * r * 0.22 < 0.9 and r < (150, 92, 116)[n]:
            return 0.75 * (1 - (r - 47) / 104) * (1 if int(r) % 9 < 6 else 0.4)
        if (x * 7349 + y * 9151) % 131 == 0:
            return max(0, 0.9 - r / 210)
    return 0


def p_shop(x, y, u, v):
    """비늘처럼 겹친 동전"""
    best = 0
    row = (y + 50) // 10
    for q in (row - 1, row, row + 1):
        cy = q * 10 - 45
        cx = round((x - (q % 2) * 10) / 20) * 20 + (q % 2) * 10
        r = math.hypot(x - cx, y - cy)
        if y <= cy + 1 and abs(r - 10) < 0.7:
            best = max(best, 0.75)
        elif y <= cy + 1 and abs(r - 6) < 0.6:
            best = max(best, 0.35)
    r = math.hypot(x, y)
    if abs(r - 34) < 0.7 or abs(r - 37) < 0.5:
        return 0.9
    return 0 if r < 38 else best * max(0, 1 - (u - 20) / 150)


def p_party(x, y, u, v):
    """가운데를 향하는 화살 무늬와 방패 테두리"""
    if u >= 34:
        k = u + v
        n = (k - 44) // 15
        if k >= 44 and (k - 44) % 15 < (4 if n % 2 == 0 else 1):
            return max(0, 0.85 - n * 0.095)
        return 0
    lim = 38 if y < 12 else 38 - (y - 12) * 0.95
    return 0.8 if y >= -40 and abs(u - lim) < 0.8 else 0


def star_edge(x, y, r, points, step):
    """원 안에 내접하는 별 도형의 선 위인가"""
    for i in range(points):
        a, b = math.tau * i / points - math.pi / 2, math.tau * (i + step) / points - math.pi / 2
        ax, ay, bx, by = math.cos(a) * r, math.sin(a) * r, math.cos(b) * r, math.sin(b) * r
        ln = math.hypot(bx - ax, by - ay)
        k = ((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / ln
        if 0 <= k <= ln and abs((x - ax) * (by - ay) - (y - ay) * (bx - ax)) / ln < 0.6:
            return True
    return False


def p_skill(x, y, u, v):
    """마법진: 가운데 큰 원과 양옆의 작은 원"""
    r, t = math.hypot(x, y), math.atan2(y, x)
    if abs(r - 41) < 0.7 or abs(r - 33.5) < 0.5:
        return 0.95
    if 35 < r < 39.5 and (math.floor(t / math.tau * 40) * 37) % 5 < 2 and int(r) % 2 == 0:
        return 0.6
    if 41 < r < 72 and star_edge(x, y, 72, 8, 3):
        return 0.45
    if abs(r - 72) < 0.6:
        return 0.4
    w = math.hypot(u - 112, y)
    if abs(w - 24) < 0.6 or abs(w - 21) < 0.5:
        return 0.6
    if w < 21 and star_edge(u - 112, y, 20, 6, 2):
        return 0.55
    w = math.hypot(u - 160, y)
    if abs(w - 12) < 0.6 or (w < 11 and star_edge(u - 160, y, 11, 4, 1)):
        return 0.35
    return 0


def p_jewel(x, y, u, v):
    """늘어뜨린 구슬 줄"""
    if abs(math.hypot(x, y) - 34) < 0.6:
        return 0.8
    for i, (span, drop, top, a) in enumerate(((66, 30, -42, 0.9), (104, 46, -42, 0.7), (146, 58, -42, 0.5), (190, 70, -42, 0.32))):
        if u > span:
            continue
        cy = top + drop * (1 - (u / span) ** 2) + i * 4
        step = 7 + i
        if (u % step - step / 2) ** 2 + (y - cy) ** 2 < (5 if (u // step) % 3 == 0 else 2.2):
            return a
        if abs(y - cy) < 0.6:
            return a * 0.5
    return 0


def p_codex(x, y, u, v):
    """양옆의 발톱 자국과 낡은 책장 결"""
    for i, (c, ln) in enumerate(((62, 34), (82, 41), (102, 36), (122, 24))):
        w = (1 - (y / ln) ** 2) * (3.4 - i * 0.4) if abs(y) < ln else 0
        off = abs(x - (c if x > 0 else -c) + y * 0.45)
        if w > 0 and off < w:
            return (0.95 if off < w * 0.45 else 0.6) * (1 - i * 0.17)
    if abs(math.hypot(x, y) - 34) < 0.6:
        return 0.8
    return 0.12 * max(0, 1 - u / 200) if y % 6 == 0 and (x * 31 + y * 17) % 23 > 5 and u > 36 else 0


def p_job(x, y, u, v):
    """왼쪽은 산(채광), 오른쪽은 물결(낚시)"""
    if abs(math.hypot(x, y) - 34) < 0.6:
        return 0.85
    if u < 38:
        return 0
    fade = max(0, 1 - (u - 38) / 155)
    if x < 0:
        ridge = abs((u + 8) % 52 - 26) * 1.15
        for n in range(6):
            if abs(y - (ridge - 34 + n * 11)) < 0.75:
                return (0.9 - n * 0.13) * fade
    else:
        for n in range(7):
            if abs(y - (n * 12 - 36 + 4 * math.sin(u / 7 + n * 1.3))) < 0.75:
                return (0.85 if n % 2 == 0 else 0.45) * fade
    return 0


def p_dungeon(x, y, u, v):
    """무너져 가는 벽돌"""
    r = math.hypot(x, y)
    if abs(r - 34) < 0.7:
        return 0.9
    if r < 36:
        return 0
    row = (y + 45) // 10
    col = (x + 400 + (row % 2) * 11) // 22
    if (col * 73 + row * 151) % 9 == 0:
        return 0
    fade = max(0, 1 - (u - 30) / 160)
    if (y + 45) % 10 == 0 or (x + 400 + (row % 2) * 11) % 22 == 0:
        return 0.65 * fade
    if (y + 45) % 10 == 1:
        return 0.22 * fade
    return 0.3 * fade if (col * 29 + row * 53) % 7 == 0 and (x + y) % 3 == 0 else 0


def p_win(x, y, u, v):
    """사방으로 뻗는 햇살과 반짝이"""
    r, t = math.hypot(x, y), math.atan2(y, x)
    if abs(r - 34) < 0.8 or abs(r - 38) < 0.6:
        return 1
    if r > 41:
        n = t / math.tau * 36
        long = int(math.floor(n)) % 2 == 0
        if abs(n % 1 - 0.5) < 0.24 and r < (190 if long else 96):
            return (0.8 if long else 0.55) * (1 - (r - 41) / (150 if long else 56))
        if (x * 7349 + y * 9151) % 97 == 0:
            return max(0, 1 - r / 200)
    return 0


def p_fail(x, y, u, v):
    """메달에서 번지는 금"""
    r = math.hypot(x, y)
    if abs(r - 34) < 0.7:
        return 0.9
    if r > 36:
        for i, slope in enumerate((-0.42, -0.12, 0.2, 0.5)):
            zig = abs((u + i * 9) % 26 - 13) * (0.7 if i % 2 else -0.7)
            if abs(y - (u * slope * 0.55 + zig + 4)) < 1.1 - u / 260:
                return max(0, 0.95 - (u - 30) / (120 + i % 3 * 24))
    return 0


PATTERNS = {"quest": p_quest, "forge": p_forge, "shop": p_shop, "party": p_party, "skill": p_skill, "jewel": p_jewel,
            "codex": p_codex, "job": p_job, "dungeon": p_dungeon,
            "win": p_win, "fail": p_fail}


def pattern(img, theme):
    light, mid, dark = THEMES[theme][0]
    draw = PATTERNS[theme]
    for py in range(EH):
        for px in range(EW):
            x, y = px - CX, py - CY
            u, v = abs(x), abs(y)
            a = draw(x, y, u, v) if v <= 43 else 0
            a *= 1 - max(0, v - 30) / 26              # 위아래로 갈수록 옅게
            if theme in ("quest", "forge", "party") and v == 0 and 62 <= u <= 190:
                a = max(a, 0.7 * (1 - (u - 62) / 128))
            if a > 0:
                img.putpixel((px, py), mix(dark[:3], light[:3], min(1, a)) + (round(255 * min(1, a * 1.25)),))
    if theme == "quest":
        for dx, r in ((62, 3), (86, 2), (106, 1)):
            for s in (-1, 1):
                x = CX + s * dx
                shape(img, [(x - r, CY), (x, CY - r), (x + r, CY), (x, CY + r)], light, mid, dark)
        for s in (-1, 1):
            y = CY + s * 40
            shape(img, [(CX - 3, y), (CX, y - 3), (CX + 3, y), (CX, y + 3)], light, mid, dark)


def medal(img, tint, theme):
    rnd = random.Random(12)
    light, mid, dark = (c[:3] for c in THEMES[theme][0])
    for y in range(EH):
        for x in range(EW):
            r = math.hypot(x - CX, y - CY)
            if r > 29.5:
                continue
            if r > 28.3:
                c = INK[:3]
            elif r > 25.8:
                k = max(0, min(1, 0.5 + ((x - CX) + (y - CY)) / 58))
                c = mix(light, mid, k * 2) if k < 0.5 else mix(mid, dark, k * 2 - 1)
            elif r > 24.6:
                c = INK[:3]
            elif r > 23.6:
                c = dark
            else:
                c = mix(tint, (12, 11, 14), min(1, r / 23))
                if rnd.random() < 0.035:
                    c = mix(c, light, rnd.choice([0.3, 0.5, 0.8]))
            img.putpixel((x, y), c + (255,))
    for i in range(24):   # 고리의 눈금
        a = math.tau * i / 24
        img.putpixel((round(CX + math.cos(a) * 27), round(CY + math.sin(a) * 27)), (dark if i % 6 else light) + (255,))

def at(points, flip=1):
    return [(CX + x * flip, CY + y) for x, y in points]


def sword(img, flip):
    shape(img, at([(-12, -16), (-8, -15), (8, 3), (5, 6), (-13, -11)], flip), STEEL_L, STEEL, STEEL_D)
    d = ImageDraw.Draw(img)
    d.line(at([(-11, -14), (5, 3)], flip), fill=STEEL_L)
    shape(img, at([(1, 9), (10, 0), (12, 2), (3, 11)], flip), GOLD_L, GOLD, GOLD_D)
    shape(img, at([(8, 7), (10, 6), (14, 11), (12, 13)], flip), (150, 100, 70, 255), (112, 68, 46, 255), (66, 38, 28, 255))
    shape(img, at([(12, 13), (14, 11), (16, 13), (14, 15)], flip), GOLD_L, GOLD, GOLD_D)


def swords(img):
    sword(img, 1)
    sword(img, -1)


def scroll(img):
    paper = ((255, 244, 214, 255), (226, 200, 150, 255), (160, 126, 82, 255))
    shape(img, at([(-9, -13), (9, -13), (9, 11), (-9, 11)]), *paper)
    shape(img, at([(-12, -16), (12, -16), (12, -12), (-12, -12)]), *paper)
    shape(img, at([(-12, 9), (12, 9), (12, 13), (-12, 13)]), *paper)
    d = ImageDraw.Draw(img)
    for x in (-14, 13):
        for y in (-16, 9):
            d.rectangle([CX + x, CY + y, CX + x + 1, CY + y + 4], fill=GOLD)
    for i, w in enumerate((12, 9, 12, 6)):
        d.line([CX - 6, CY - 8 + i * 4, CX - 6 + w, CY - 8 + i * 4], fill=(134, 98, 62, 255))
    shape(img, at([(2, 5), (5, 2), (8, 2), (11, 5), (11, 8), (8, 11), (5, 11), (2, 8)]), (236, 110, 92, 255), (178, 48, 44, 255), (104, 24, 28, 255))
    img.putpixel((CX + 6, CY + 5), (255, 206, 180, 255))


def lock(img):
    d = ImageDraw.Draw(img)
    for r, c in ((10, INK), (9, STEEL), (8, STEEL_L), (6, STEEL_D), (5, INK)):
        d.pieslice([CX - r, CY - 6 - r, CX + r, CY - 6 + r], 180, 360, fill=c)
        d.rectangle([CX - r, CY - 6, CX + r, CY], fill=c)
    shape(img, at([(-12, -3), (12, -3), (12, 14), (-12, 14)]), GOLD_L, GOLD, GOLD_D)
    d.rectangle([CX - 10, CY - 1, CX + 10, CY + 12], outline=GOLD_D)
    d.ellipse([CX - 3, CY + 1, CX + 3, CY + 7], fill=INK)
    d.polygon(at([(-1, 5), (1, 5), (3, 11), (-3, 11)]), fill=INK)


def laurel(img):
    leaf = ((206, 214, 130, 255), (126, 150, 74, 255), (66, 88, 48, 255))
    for flip in (1, -1):
        for a in range(-50, 81, 22):
            t = math.radians(a)
            x, y = math.cos(t) * 15, math.sin(t) * 15
            ux, uy = math.sin(t), -math.cos(t)
            pts = [(x - ux * 4, y - uy * 4), (x + math.cos(t) * 3, y + math.sin(t) * 3), (x + ux * 6 + math.cos(t) * 2, y + uy * 6 + math.sin(t) * 2),
                   (x - math.cos(t) * 2, y - math.sin(t) * 2)]
            shape(img, [(round(px), round(py)) for px, py in at(pts, flip)], *leaf)
    shape(img, at([(-9, 0), (-6, -3), (-2, 2), (7, -9), (10, -6), (-2, 8)]), GOLD_L, GOLD, GOLD_D)


def gate(img):
    stone = ((206, 194, 176, 255), (128, 116, 104, 255), (72, 64, 60, 255))
    shape(img, at([(-14, -9), (-9, -15), (9, -15), (14, -9), (14, 14), (-14, 14)]), *stone)
    d = ImageDraw.Draw(img)
    for y in (-8, -2, 4, 10):
        d.line([CX - 14, CY + y, CX - 10, CY + y], fill=stone[2])
        d.line([CX + 10, CY + y, CX + 14, CY + y], fill=stone[2])
    d.pieslice([CX - 9, CY - 11, CX + 9, CY + 7], 180, 360, fill=INK)
    d.rectangle([CX - 9, CY - 2, CX + 9, CY + 14], fill=INK)
    for y in range(-10, 14):
        for x in range(-8, 9):
            if img.getpixel((CX + x, CY + y)) == INK:
                k = 1 - math.hypot(x / 9, (y - 5) / 15)
                if k > 0:
                    img.putpixel((CX + x, CY + y), mix(INK[:3], (255, 170, 84), round(k * 6) / 6) + (255,))
    for x in range(-6, 7, 4):   # 쇠창살
        d.line([CX + x, CY - 9 + abs(x) // 2, CX + x, CY + 3], fill=(40, 34, 34, 255))
        img.putpixel((CX + x, CY + 4), STEEL)
    d.line([CX - 8, CY - 2, CX + 8, CY - 2], fill=(40, 34, 34, 255))


def star(img):
    pts = []
    for i in range(10):
        a, r = math.radians(-90 + i * 36), 16 if i % 2 == 0 else 7
        pts.append((round(math.cos(a) * r), round(math.sin(a) * r)))
    shape(img, at(pts), GOLD_L, GOLD, GOLD_D)
    d = ImageDraw.Draw(img)
    for i in range(0, 10, 2):   # 꼭짓점마다 한쪽 면만 밝게
        d.polygon(at([(0, 0), tuple(round(v * 0.86) for v in pts[i]), pts[i - 1]]), fill=GOLD_L)
    shape(img, at([(-3, 0), (0, -3), (3, 0), (0, 3)]), (255, 255, 244, 255), (250, 236, 190, 255), GOLD)


WOOD = ((190, 132, 84, 255), (134, 84, 50, 255), (76, 46, 32, 255))
IRON = (STEEL_L, STEEL, STEEL_D)
BRASS = (GOLD_L, GOLD, GOLD_D)
RUBY = ((255, 176, 176, 255), (208, 52, 70, 255), (112, 22, 44, 255))
SAPPHIRE = ((206, 238, 255, 255), (72, 148, 226, 255), (32, 70, 140, 255))
AMETHYST = ((240, 216, 255, 255), (164, 96, 226, 255), (84, 42, 140, 255))


def dot(img, x, y, r, colors):
    pts = [(round(x + math.cos(math.tau * i / 16) * r), round(y + math.sin(math.tau * i / 16) * r)) for i in range(16)]
    shape(img, at(pts), *colors)


def ring_shape(img, x, y, r, w, colors):
    for py in range(EH):
        for px in range(EW):
            q = math.hypot(px - CX - x, py - CY - y)
            if r - w - 1 < q < r + 1:
                inner = r - w < q < r
                k = (px - CX - x) + (py - CY - y)
                img.putpixel((px, py), (colors[0] if k < -r * 0.5 else colors[2] if k > r * 0.6 else colors[1]) if inner else INK)


def anvil(img):
    shape(img, at([(-15, -1), (13, -1), (13, 3), (6, 6), (5, 9), (9, 14), (-9, 14), (-5, 9), (-6, 6), (-11, 4)]), *IRON)
    shape(img, at([(-3, -8), (0, -11), (13, -18), (15, -15), (2, -6)]), *WOOD)
    shape(img, at([(-9, -9), (-3, -14), (3, -6), (-3, -2)]), (255, 214, 150, 255), (214, 120, 60, 255), (120, 56, 34, 255))
    for x, y in ((-12, -6), (-14, -9), (7, -5), (10, -4), (-9, -4)):
        img.putpixel((CX + x, CY + y), (255, 226, 130, 255))


def coins(img):
    for x, y, r in ((-7, 6, 7), (7, 7, 7), (0, -5, 9)):
        dot(img, x, y, r, (GOLD_L, (232, 186, 88, 255), GOLD_D))
        ring_shape(img, x, y, 3, 1, (GOLD_D, GOLD_D, GOLD_L))


def shield(img):
    shape(img, at([(-13, -13), (0, -16), (13, -13), (12, 3), (0, 16), (-12, 3)]), *IRON)
    shape(img, at([(-9, -10), (0, -12), (9, -10), (8, 2), (0, 11), (-8, 2)]), *SAPPHIRE)
    d = ImageDraw.Draw(img)
    d.rectangle([CX - 1, CY - 10, CX + 1, CY + 8], fill=STEEL_L)
    d.rectangle([CX - 7, CY - 4, CX + 7, CY - 2], fill=STEEL_L)
    dot(img, 0, -3, 3, BRASS)


def sword_shield(img):
    shape(img, at([(6, -17), (9, -17), (9, 6), (6, 6)]), *IRON)
    shape(img, at([(3, 6), (12, 6), (12, 8), (3, 8)]), *BRASS)
    shape(img, at([(6, 9), (9, 9), (9, 14), (6, 14)]), *WOOD)
    shape(img, at([(-14, -9), (-5, -11), (4, -9), (3, 4), (-5, 13), (-13, 4)]), *IRON)
    shape(img, at([(-11, -6), (-5, -8), (1, -6), (0, 3), (-5, 9), (-10, 3)]), *AMETHYST)


def greatsword(img):
    shape(img, at([(0, -18), (5, -13), (5, 5), (-5, 5), (-5, -13)]), *IRON)
    shape(img, at([(-1, -12), (1, -12), (1, 4), (-1, 4)]), *AMETHYST)
    shape(img, at([(-11, 3), (-8, 6), (8, 6), (11, 3), (9, 9), (-9, 9)]), *BRASS)
    shape(img, at([(-1, 10), (1, 10), (1, 15), (-1, 15)]), *WOOD)
    dot(img, 0, 17, 2, BRASS)


def dagger(img):
    shape(img, at([(13, -15), (15, -13), (3, 5), (-3, 0)]), *IRON)
    shape(img, at([(-7, -3), (-4, -4), (6, 5), (4, 8)]), *BRASS)
    shape(img, at([(-4, 3), (-1, 5), (-9, 13), (-12, 11)]), *WOOD)
    dot(img, -12, 13, 2, AMETHYST)


def spear(img):
    shape(img, at([(-14, 13), (-12, 15), (7, -5), (5, -7)]), *WOOD)
    shape(img, at([(16, -16), (12, -3), (8, -4), (4, -8), (3, -12)]), *IRON)
    shape(img, at([(2, -5), (5, -8), (8, -5), (5, -2)]), *AMETHYST)


def axe(img):
    shape(img, at([(-12, 14), (-9, 16), (9, -11), (6, -13)]), *WOOD)
    shape(img, at([(0, -8), (5, -17), (14, -13), (16, -2), (10, 4), (9, -4)]), *IRON)
    shape(img, at([(1, -9), (-5, -14), (-8, -8), (-4, -3)]), *IRON)


def bow(img):
    d = ImageDraw.Draw(img)
    pts = [(CX - 6 + math.cos(math.radians(a)) * 15, CY + math.sin(math.radians(a)) * 16) for a in range(-80, 81, 8)]
    for w, c in ((6, INK), (4, WOOD[1]), (2, WOOD[0])):
        d.line(pts, fill=c, width=w)
    d.line([CX - 4, CY - 16, CX - 4, CY + 16], fill=(226, 226, 236, 255))
    shape(img, at([(-13, -1), (9, -1), (9, 1), (-13, 1)]), *WOOD)
    shape(img, at([(9, -4), (16, 0), (9, 4)]), *IRON)
    shape(img, at([(-16, -4), (-11, -1), (-11, 1), (-16, 4)]), *AMETHYST)


def staff(img):
    shape(img, at([(-13, 14), (-11, 16), (5, -4), (3, -6)]), *WOOD)
    ring_shape(img, 7, -8, 9, 2, BRASS)
    dot(img, 7, -8, 5, AMETHYST)
    img.putpixel((CX + 5, CY - 10), (255, 255, 255, 255))


def gem(img):
    shape(img, at([(-9, -11), (9, -11), (15, -4), (0, 14), (-15, -4)]), *RUBY)
    d = ImageDraw.Draw(img)
    d.polygon(at([(-8, -10), (-3, -4), (-13, -4)]), fill=RUBY[0])
    d.polygon(at([(-2, -10), (2, -10), (5, -5), (-5, -5)]), fill=(238, 110, 124, 255))
    d.polygon(at([(-5, -3), (0, 12), (-12, -3)]), fill=(232, 88, 104, 255))
    d.polygon(at([(5, -3), (12, -3), (1, 11)]), fill=(156, 34, 58, 255))
    d.line(at([(-14, -4), (14, -4)]), fill=RUBY[2])


def ring(img):
    ring_shape(img, 0, 5, 11, 3, BRASS)
    shape(img, at([(-5, -14), (5, -14), (8, -10), (0, -2), (-8, -10)]), *RUBY)


def necklace(img):
    for i in range(-6, 7):
        t = i / 6
        dot(img, round(t * 14), round(4 - 18 * t * t), 2, BRASS)
    shape(img, at([(0, 2), (6, 8), (0, 16), (-6, 8)]), *SAPPHIRE)


def earring(img):
    for x in (-8, 8):
        ring_shape(img, x, -10, 4, 1, BRASS)
        shape(img, at([(x, -5), (x + 5, 5), (x + 3, 11), (x - 3, 11), (x - 5, 5)]), *AMETHYST)


def skull(img):
    bone = ((250, 240, 214, 255), (206, 190, 156, 255), (130, 110, 86, 255))
    shape(img, at([(-9, -14), (9, -14), (14, -8), (14, 1), (9, 6), (8, 14), (-8, 14), (-9, 6), (-14, 1), (-14, -8)]), *bone)
    d = ImageDraw.Draw(img)
    for s in (-1, 1):
        d.polygon(at([(3, -4), (10, -6), (10, 0), (6, 3), (3, 1)], s), fill=INK)
        d.rectangle([CX + s * 6 - 1, CY - 2, CX + s * 6, CY - 1], fill=(255, 84, 64, 255))
    d.polygon(at([(0, 3), (2, 7), (-2, 7)]), fill=INK)
    for x in range(-6, 7, 3):
        d.line([CX + x, CY + 10, CX + x, CY + 14], fill=bone[2])


def tools(img):
    shape(img, at([(-13, 12), (-11, 15), (7, -7), (5, -9)]), *WOOD)
    shape(img, at([(-5, -15), (3, -14), (10, -8), (14, 2), (12, 3), (7, -4), (1, -9), (-5, -12)]), *IRON)
    shape(img, at([(13, 14), (15, 12), (-13, -13), (-14, -11)]), *WOOD)
    d = ImageDraw.Draw(img)
    d.line(at([(-14, -12), (-15, 4)]), fill=(224, 236, 240, 255))
    d.arc([CX - 15, CY + 2, CX - 11, CY + 7], 0, 200, fill=STEEL_L)


def broken(img):
    """두 동강 난 검과 금 간 메달"""
    d = ImageDraw.Draw(img)
    for pts in ([(-23, -8), (-14, -4), (-9, -10), (-2, -3), (4, -7)], [(4, -7), (9, 1), (16, -2), (23, 6)], [(-2, -3), (-5, 6), (1, 12), (-3, 22)]):
        d.line(at(pts), fill=INK, width=3)
        d.line(at(pts), fill=(232, 96, 74, 255))
    shape(img, at([(-13, -17), (-9, -16), (-1, -7), (-4, -6), (-5, -3), (-14, -12)]), *IRON)
    shape(img, at([(3, 0), (6, 0), (12, 6), (9, 10), (2, 4), (4, 2)]), *IRON)
    shape(img, at([(5, 12), (14, 3), (16, 5), (7, 14)]), *BRASS)
    shape(img, at([(12, 11), (14, 9), (18, 14), (16, 16)]), *WOOD)
    for x, y in ((1, -12), (6, -10), (-9, 4), (-7, 12), (0, 5)):
        shape(img, at([(x, y - 1), (x + 2, y), (x, y + 2)]), *IRON)


def pot(img):
    """김이 오르는 솥"""
    d = ImageDraw.Draw(img)
    for x in (-8, 0, 8):
        d.line(at([(x, -11), (x + 2, -14), (x - 1, -17), (x + 1, -20)]), fill=(236, 226, 206, 255), width=2)
    for s in (1, -1):
        shape(img, at([(14, -2), (19, -2), (19, 4), (14, 4)], s), *BRASS)
    shape(img, at([(-15, -4), (15, -4), (14, 7), (9, 13), (-9, 13), (-14, 7)]), *IRON)
    shape(img, at([(-17, -8), (17, -8), (17, -4), (-17, -4)]), *IRON)
    shape(img, at([(-9, 17), (-5, 13), (0, 18), (5, 13), (9, 17), (4, 20), (-4, 20)]), (255, 236, 150, 255), (255, 150, 56, 255), (200, 60, 36, 255))


# 상징: (그리는 함수, 메달 안쪽 빛깔). none 은 빈 메달 (그 자리에 진짜 아이템이 놓인다)
def chart(img):
    """세 폭으로 접힌 지도와 나침반 바늘"""
    paper = ((255, 244, 214, 255), (226, 200, 150, 255), (150, 112, 70, 255))
    shade = ((236, 214, 170, 255), (196, 166, 118, 255), (128, 92, 58, 255))
    shape(img, at([(-20, -12), (-7, -16), (-7, 11), (-20, 15)]), *paper)
    shape(img, at([(-6, -16), (6, -12), (6, 15), (-6, 11)]), *shade)
    shape(img, at([(7, -12), (20, -16), (20, 11), (7, 15)]), *paper)
    d = ImageDraw.Draw(img)
    for a, b in (((-17, 8), (-12, 3)), ((-9, 4), (-4, -1)), ((-1, 0), (3, 4)), ((9, 3), (13, -2))):
        d.line(at([a, b]), fill=(168, 60, 48, 255), width=2)
    for s in (1, -1):
        d.line(at([(15 - 3 * s, -9), (15 + 3 * s, -3)]), fill=(196, 48, 48, 255), width=2)
    shape(img, at([(-15, -10), (-12, -5), (-15, 0), (-18, -5)]), (170, 220, 255, 255), (80, 140, 210, 255), (40, 80, 140, 255))


def wings(img, cx, cy, light, mid, dark, reach=4):
    """가운데 보석과 양쪽으로 펼친 깃. 창의 윗변과 아랫변 가운데에 얹는다"""
    d = ImageDraw.Draw(img)
    for s in (1, -1):
        for i in range(reach):
            x = cx + s * (6 + i * 5)
            shape(img, [(x, cy - 3 + i // 2), (x + s * (9 - i), cy - 4 + i), (x + s * (6 - i // 2), cy + 1), (x, cy + 2)], light, mid, dark)
        d.line([cx + s * (reach * 5 + 9), cy, cx + s * (reach * 5 + 20), cy], fill=dark)
    shape(img, [(cx - 7, cy), (cx, cy - 7), (cx + 7, cy), (cx, cy + 7)], light, mid, dark)
    shape(img, [(cx - 4, cy), (cx, cy - 4), (cx + 4, cy), (cx, cy + 4)], (255, 255, 255, 255), light, mid)


SYMBOLS = {"scroll": (scroll, (74, 56, 36)), "lock": (lock, (44, 52, 66)), "laurel": (laurel, (50, 62, 38)),
           "swords": (swords, (86, 38, 32)), "gate": (gate, (70, 46, 34)), "star": (star, (84, 66, 30)),
           "anvil": (anvil, (108, 46, 24)), "coins": (coins, (56, 70, 36)), "shield": (shield, (34, 54, 88)),
           "sword_shield": (sword_shield, (62, 44, 96)), "dagger": (dagger, (62, 44, 96)), "spear": (spear, (62, 44, 96)),
           "axe": (axe, (62, 44, 96)), "bow": (bow, (62, 44, 96)), "staff": (staff, (62, 44, 96)),
           "greatsword": (greatsword, (62, 44, 96)),
           "gem": (gem, (84, 40, 58)), "ring": (ring, (84, 40, 58)), "necklace": (necklace, (84, 40, 58)), "earring": (earring, (84, 40, 58)),
           "skull": (skull, (92, 30, 28)), "tools": (tools, (32, 74, 70)),
           "none_forge": (None, (126, 54, 26)), "none_shop": (None, (62, 78, 40)),
           "none_win": (None, (150, 108, 34)), "none_fail": (None, (96, 28, 28)),
           "broken": (broken, (70, 22, 24)), "chart": (chart, (40, 66, 88)), "pot": (pot, (110, 52, 28))}


def emblem(name, theme="quest"):
    draw, tint = SYMBOLS[name]
    img = Image.new("RGBA", (EW, EH), (0, 0, 0, 0))
    pattern(img, theme)
    medal(img, tint, theme)
    if draw:
        draw(img)
    return img