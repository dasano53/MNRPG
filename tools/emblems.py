"""창 가운데에 들어가는 금색 문양 일러스트. gen_board.py 가 가져다 쓴다.

emblem(이름) -> 420x92 그림: 겹친 마름모 선 + 가운데 원형 메달 + 메달 안의 상징.
상징은 CC0 도트 그림(art.py)이다. 새 창에 문양이 필요하면 SYMBOLS 에 추가한다.
"""
import math
import random
from PIL import Image, ImageDraw

from art import art, bright, on_black, outline, stack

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
    "land": (((236, 244, 178, 255), (138, 176, 74, 255), (70, 98, 40, 255)), (25, 25, 18), (40, 42, 24), "plate"),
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


def p_land(x, y, u, v):
    """가운데로 모이는 밭고랑과 이랑 위의 새싹"""
    r = math.hypot(x, y)
    if abs(r - 34) < 0.7:
        return 0.9
    if r < 37:
        return 0
    fade = max(0, 1 - (u - 34) / 160)
    row = y - u * 0.10
    if abs((row + 60) % 15 - 7.5) < 0.8:
        return 0.75 * fade
    a, b = u % 18 - 9, (row + 60) % 15 - 7.5          # 이랑마다 갈라진 새싹
    if -6 < b < -0.8 and abs(abs(a) - (-b - 1) * 0.7) < 0.7:
        return 0.95 * fade
    return 0


PATTERNS = {"quest": p_quest, "forge": p_forge, "shop": p_shop, "party": p_party, "skill": p_skill, "jewel": p_jewel,
            "codex": p_codex, "job": p_job, "dungeon": p_dungeon,
            "win": p_win, "fail": p_fail, "land": p_land}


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


def pair(name, size=None):
    """무기 두 자루를 엇갈리게"""
    return stack(44, (art(name, size), 2, 0), (art(name, size, flip=True), -2, 0))


def broken():
    """가운데가 부러져 벌어진 검"""
    sword = art("W_Sword006")
    w, h = sword.size
    out = Image.new("RGBA", (w + 8, h + 8), (0, 0, 0, 0))
    for y in range(h):
        for x in range(w):
            jag = (x - y) % 4 // 2
            far = x + y > w - 2 + jag                          # 자루 쪽
            out.putpixel((x + (7 if far else 0), y + (7 if far else 0)), sword.getpixel((x, y)))
    return out


def earring():
    img = Image.new("RGBA", (40, 40), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    drop = art("I_Ruby", 21)
    for x, y in ((9, 0), (30, 5)):
        for c, n in ((INK, 4), (GOLD_L, 2)):
            d.arc([x - 5, y + 1, x + 5, y + 13], 150, 60, fill=c, width=n)
        d.ellipse([x - 3, y + 11, x + 3, y + 16], fill=GOLD, outline=INK)
        img.alpha_composite(drop, (x - drop.width // 2, y + 14))
    return img


def wheat(size=44):
    """리본으로 묶은 밀 한 단"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    ear = ((255, 236, 150, 255), (232, 176, 62, 255), (160, 100, 30, 255))
    for x, top in ((-13, 9), (13, 9), (-7, 4), (7, 4), (0, 1)):                    # 바깥 이삭부터
        base = (22 + x // 4, 29)
        d.line([base, (22 + x, top + 6)], fill=INK, width=4)
        d.line([base, (22 + x, top + 6)], fill=ear[1], width=2)
        for n in range(4):
            y = top + n * 4
            cx = 22 + x - round(x * n * 0.08)
            for s in (-1, 1):
                shape(img, [(cx, y + 4), (cx + s * 4, y), (cx + s * 4, y + 3), (cx, y + 7)], *ear)
    for x in (-8, -3, 3, 8):                                                       # 묶은 아래의 밑동
        d.line([22 + x // 3, 30, 22 + x, 41], fill=INK, width=4)
        d.line([22 + x // 3, 30, 22 + x, 40], fill=ear[1], width=2)
    shape(img, [(16, 28), (28, 28), (29, 33), (15, 33)], (244, 130, 110, 255), (196, 62, 54, 255), (118, 30, 34, 255))
    return img


def fish(size=46):
    """튀어 오르는 물고기"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    fin = ((255, 190, 130, 255), (226, 118, 66, 255), (142, 60, 40, 255))
    shape(img, [(34, 22), (44, 11), (42, 23), (45, 35)], *fin)
    shape(img, [(16, 14), (24, 6), (31, 15)], *fin)
    shape(img, [(19, 31), (25, 38), (28, 30)], *fin)
    shape(img, [(2, 23), (7, 16), (15, 13), (25, 14), (36, 21), (36, 25), (25, 32), (15, 33), (7, 30)], (222, 244, 252, 255), (112, 172, 208, 255), (50, 92, 138, 255))
    d.polygon([(4, 25), (15, 27), (34, 24), (25, 30), (15, 31), (8, 29)], fill=(214, 232, 236, 255))
    for x, y in ((18, 18), (23, 18), (28, 20), (20, 22), (25, 22)):
        d.arc([x - 2, y - 2, x + 2, y + 2], 270, 90, fill=(62, 112, 156, 255))
    d.line([13, 16, 14, 28], fill=(50, 92, 138, 255))
    d.ellipse([6, 18, 11, 23], fill=(255, 250, 236, 255), outline=INK)
    d.rectangle([8, 20, 9, 21], fill=INK)
    return img


def meat(size=46):
    """뼈가 붙은 고기와 뒤에 비스듬히 놓인 식칼"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    shape(img, [(20, 1), (42, 12), (36, 24), (14, 13)], STEEL_L, STEEL, STEEL_D)
    shape(img, [(15, 12), (12, 18), (2, 13), (5, 7)], (206, 150, 96, 255), (142, 90, 52, 255), (84, 48, 30, 255))
    d.point([(6, 11), (10, 13)], fill=GOLD_L)
    bone = ((255, 252, 240, 255), (232, 222, 200, 255), (164, 148, 124, 255))
    shape(img, [(30, 33), (38, 38), (43, 36), (44, 40), (41, 44), (37, 43), (28, 38)], *bone)
    shape(img, [(5, 27), (9, 20), (18, 17), (28, 20), (33, 27), (32, 36), (25, 42), (14, 41), (7, 36)], (246, 150, 122, 255), (184, 66, 52, 255), (104, 28, 30, 255))
    d.ellipse([11, 23, 25, 35], fill=(226, 104, 84, 255), outline=(255, 206, 184, 255))
    d.ellipse([16, 27, 20, 31], fill=bone[0], outline=bone[2])
    return img


def ore():
    """곡괭이와 캐낸 원석"""
    return stack(46, (art("iron_pickaxe"), 1, -3), (art("I_Sapphire", 17), -13, 12), (art("I_Ruby", 15), 13, 13))


def basket(size=46):
    """밀, 당근, 물고기를 담은 바구니"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    img.alpha_composite(wheat().crop((0, 0, 44, 30)), (-0, 0))
    small = fish().rotate(-62, Image.Resampling.NEAREST, expand=True)
    small = small.crop(small.getbbox())
    small.thumbnail((24, 26), Image.Resampling.LANCZOS)
    img.alpha_composite(small, (23, 4))
    shape(img, [(8, 9), (14, 12), (17, 28), (11, 28)], (255, 196, 110, 255), (238, 128, 44, 255), (156, 70, 24, 255))
    for x in (6, 9, 12):
        d.line([10, 9, x, 3], fill=(116, 180, 74, 255), width=1)
    shape(img, [(3, 25), (43, 25), (38, 44), (8, 44)], (226, 172, 108, 255), (160, 104, 58, 255), (92, 54, 32, 255))
    for y in (30, 35, 40):
        d.line([7, y, 39, y], fill=(92, 54, 32, 255))
        for x in range(8 + y % 2 * 3, 38, 6):
            d.line([x, y - 4, x, y - 1], fill=(206, 150, 92, 255))
    d.rectangle([2, 23, 44, 27], fill=(196, 140, 84, 255), outline=INK)
    d.line([3, 24, 43, 24], fill=(244, 204, 140, 255))
    return img


def stall(size=46):
    """줄무늬 차양을 친 장터 가게"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    wood = ((226, 172, 108, 255), (160, 104, 58, 255), (92, 54, 32, 255))
    for x in (6, 37):
        d.rectangle([x, 14, x + 3, 43], fill=wood[1], outline=INK)
    for x, y, r, c in ((14, 26, 4, (214, 62, 52, 255)), (22, 26, 4, (240, 170, 56, 255)), (30, 26, 4, (110, 176, 74, 255)), (18, 21, 4, (240, 170, 56, 255)), (26, 21, 4, (214, 62, 52, 255))):
        d.ellipse([x - r, y - r, x + r, y + r], fill=c, outline=INK)
        d.point([(x - 1, y - 2), (x - 2, y - 1)], fill=(255, 246, 222, 255))
    shape(img, [(3, 29), (43, 29), (41, 42), (5, 42)], *wood)
    for x in range(10, 40, 7):
        d.line([x, 32, x, 40], fill=wood[2])
    stripe = ((96, 156, 214, 255), (240, 240, 232, 255))
    for i in range(6):                                       # 차양: 아래로 넓어지는 띠와 둥근 끝단
        a, b = 8 + i * 5, 2 + i * 7
        d.polygon([(a, 3), (a + 5, 3), (b + 7, 15), (b, 15)], fill=stripe[i % 2])
        d.pieslice([b, 11, b + 7, 19], 0, 180, fill=stripe[i % 2], outline=INK)
    d.line([8, 2, 38, 2], fill=INK, width=2)
    d.line([8, 3, 2, 15], fill=INK)
    d.line([38, 3, 44, 15], fill=INK)
    return img


# 보자기 색: (밝은, 가운데, 어두운), 안감
WRAPS = (((236, 112, 104, 255), (196, 58, 66, 255), (120, 28, 46, 255), (248, 208, 120, 255)),
         ((126, 176, 232, 255), (64, 110, 184, 255), (34, 58, 116, 255), (246, 226, 236, 255)),
         ((250, 214, 118, 255), (218, 160, 54, 255), (142, 90, 28, 255), (196, 66, 78, 255)),
         ((160, 214, 142, 255), (84, 152, 92, 255), (38, 88, 62, 255), (250, 232, 170, 255)))


def parcel(size=46, wrap=0):
    """네 귀를 모아 묶은 보자기 꾸러미. 매듭의 두 귀가 나비처럼 벌어지고 안감이 보인다"""
    light, fill, dark, lining = WRAPS[wrap]
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    k = size / 32

    def at(*pts):
        return [(round(x * k), round(y * k)) for x, y in pts]
    shape(img, at((5, 15), (27, 15), (29, 20), (28, 27), (25, 30), (7, 30), (4, 27), (3, 20)), light, fill, dark)
    for a, b in (((16, 15), (6, 28)), ((16, 15), (26, 28)), ((16, 15), (12, 29)), ((16, 15), (20, 29))):   # 매듭으로 모이는 주름
        d.line(at(a, b), fill=dark)
    for x, y in ((8, 21), (24, 21), (16, 25)):                                                              # 안감 빛 꽃무늬
        cx, cy = round(x * k), round(y * k)
        d.point([(cx - 1, cy), (cx + 1, cy), (cx, cy - 1), (cx, cy + 1)], fill=lining)
        d.point([(cx, cy)], fill=light)
    for m in (1, -1):
        ear = [(16 + m * x, y) for x, y in ((0, 14), (4, 5), (10, 2), (13, 6), (10, 12))]
        shape(img, at(*ear), light, fill, dark)
        shape(img, at(*[(16 + m * x, y) for x, y in ((5, 9), (9, 5), (11, 7), (8, 11))]), lining, lining, dark)
    shape(img, at((13, 11), (19, 11), (20, 15), (18, 18), (14, 18), (12, 15)), light, fill, dark)
    return img


def notice(size=46):
    """지붕을 얹은 길가 알림판. 핀으로 꽂은 종이들 가운데 한 장에 깃발이 그려져 있다"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    wood = ((214, 160, 100, 255), (150, 98, 56, 255), (88, 52, 32, 255))
    for x in (8, 35):
        d.rectangle([x, 12, x + 3, 44], fill=wood[1], outline=INK)
    shape(img, [(4, 13), (42, 13), (42, 37), (4, 37)], *wood)
    for y in (21, 29):
        d.line([5, y, 41, y], fill=wood[2])
    shape(img, [(23, 1), (45, 11), (45, 14), (1, 14), (1, 11)], (150, 196, 236, 255), (74, 122, 184, 255), (38, 66, 116, 255))
    paper = ((255, 250, 232, 255), (240, 226, 190, 255), (186, 160, 116, 255))
    shape(img, [(7, 18), (16, 17), (17, 28), (8, 29)], *paper)
    shape(img, [(32, 17), (39, 18), (38, 27), (31, 26)], *paper)
    shape(img, [(17, 17), (30, 17), (30, 35), (17, 35)], *paper)
    for a, b, c in ((9, 21, 14), (9, 24, 13), (33, 21, 37), (33, 23, 36), (19, 32, 28)):
        d.line([a, b, c, b], fill=paper[2])
    d.line([21, 20, 21, 30], fill=wood[2])
    d.polygon([(22, 20), (28, 22), (22, 25)], fill=(214, 66, 58, 255))
    for x, y in ((11, 18), (35, 18), (23, 18)):
        d.ellipse([x - 1, y - 1, x + 1, y + 1], fill=GOLD_L, outline=INK)
    return img


def compass(size=46):
    """뚜껑을 연 놋쇠 나침반"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([18, 0, 27, 8], outline=INK, width=4)
    d.ellipse([19, 1, 26, 7], outline=GOLD, width=2)
    for r, c in ((19, INK), (18, GOLD_D), (17, GOLD), (14, INK), (13, (236, 226, 196, 255))):
        d.ellipse([22 - r, 26 - r, 23 + r, 26 + r], fill=c)
    d.arc([5, 9, 40, 43], 200, 300, fill=GOLD_L, width=2)
    for a in range(0, 360, 45):                                      # 방위 눈금
        k, r = math.radians(a), 11
        x, y = 22.5 + math.cos(k) * r, 26 + math.sin(k) * r
        d.point([(round(x), round(y))] if a % 90 else [(round(x), round(y)), (round(x - math.cos(k)), round(y - math.sin(k)))], fill=(120, 92, 60, 255))
    shape(img, [(30, 16), (25, 28), (20, 24)], (255, 150, 130, 255), (214, 66, 58, 255), (130, 30, 34, 255))
    shape(img, [(15, 36), (25, 28), (20, 24)], STEEL_L, STEEL, STEEL_D)
    d.ellipse([21, 24, 24, 27], fill=GOLD_L, outline=INK)
    return img


def podium(size=46):
    """1·2·3 등 시상대와 금·은·동 메달"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    gold, silver, bronze = ((255, 240, 170, 255), (244, 192, 72, 255), (150, 100, 34, 255)), ((250, 252, 255, 255), (188, 200, 214, 255), (104, 116, 134, 255)), ((255, 206, 160, 255), (206, 128, 74, 255), (120, 66, 38, 255))
    for x, top, metal in ((2, 27, silver), (30, 32, bronze), (15, 20, gold)):
        w = 14 if x != 15 else 16
        d.rectangle([x, top, x + w, 43], fill=metal[1], outline=INK)
        d.rectangle([x + 1, top + 1, x + w - 1, top + 3], fill=metal[0])
        d.line([x + w - 1, top + 4, x + w - 1, 42], fill=metal[2])
        c, r = x + w // 2, 5 if x != 15 else 7
        cy = top - r - 2
        d.ellipse([c - r, cy - r, c + r, cy + r], fill=metal[1], outline=INK)
        d.ellipse([c - r + 2, cy - r + 2, c + r - 2, cy + r - 2], outline=metal[0])
        d.point([(c - 1, cy - 1), (c, cy - 1), (c - 1, cy)], fill=(255, 255, 255, 255))
    for i, rows in ((23, ("010", "110", "010", "010", "111")), (9, ("110", "001", "010", "100", "111")), (37, ("110", "001", "010", "001", "110"))):
        y = {23: 28, 9: 33, 37: 37}[i]
        for j, row in enumerate(rows):
            for k, bit in enumerate(row):
                if bit == "1":
                    d.point([(i - 1 + k, y + j)], fill=INK)
    return img


def hourglass(size=46):
    """붉은 모래가 거의 다 떨어진 놋쇠 모래시계"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    glass, shine = (150, 196, 204, 255), (226, 246, 246, 255)
    sand = ((255, 172, 110, 255), (226, 92, 58, 255), (146, 42, 38, 255))
    d.polygon([(11, 7), (34, 7), (34, 13), (25, 22), (25, 24), (34, 33), (34, 39), (11, 39), (11, 33), (20, 24), (20, 22), (11, 13)], fill=glass, outline=INK)
    d.polygon([(18, 17), (27, 17), (23, 21), (22, 21)], fill=sand[1])                   # 위에 남은 모래
    d.line([18, 17, 27, 17], fill=sand[0])
    d.line([22, 22, 22, 32], fill=sand[0])
    d.polygon([(13, 38), (13, 36), (22, 29), (23, 29), (32, 36), (32, 38)], fill=sand[1])   # 쌓인 모래
    d.line([14, 35, 22, 29], fill=sand[0])
    d.line([13, 38, 32, 38], fill=sand[2])
    d.line([13, 9, 13, 13], fill=shine)
    d.line([14, 14, 17, 17], fill=shine)
    d.line([13, 32, 16, 29], fill=shine)
    for x in (6, 37):                                                                     # 기둥
        d.rectangle([x, 6, x + 2, 40], fill=GOLD, outline=INK)
        d.ellipse([x - 1, 20, x + 3, 25], fill=GOLD_L, outline=INK)
    for y in (2, 39):                                                                     # 위아래 받침
        d.rectangle([4, y, 41, y + 5], fill=GOLD, outline=INK)
        d.line([5, y + 1, 40, y + 1], fill=GOLD_L)
        d.line([5, y + 4, 40, y + 4], fill=GOLD_D)
    return img


def horseshoe(size=46):
    """못이 박힌 무쇠 편자"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for r, w, c in ((19, 11, INK), (18, 9, STEEL_D), (17, 7, STEEL)):
        d.arc([23 - r, 21 - r, 23 + r, 21 + r], 125, 55, fill=c, width=w)
    d.arc([7, 5, 39, 37], 180, 290, fill=STEEL_L, width=2)
    for s in (1, -1):                                                                     # 끝의 턱
        x = 23 + s * 9
        d.rectangle([x - 5, 34, x + 5, 40], fill=STEEL, outline=INK)
        d.line([x - 4, 35, x + 4, 35], fill=STEEL_L)
    for a in (150, 185, 220, 320, 355, 390):                                              # 금못
        k = math.radians(a)
        x, y = round(23 + math.cos(k) * 13.5), round(21 + math.sin(k) * 13.5)
        d.rectangle([x - 1, y - 1, x + 1, y + 1], fill=GOLD_L, outline=INK)
    return img


def swap(size=46):
    """금화를 사이에 두고 오가는 두 화살표"""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for s in (1, -1):
        body = [(23 + s * x, 23 + s * y) for x, y in ((-19, -9), (-19, -17), (7, -17), (7, -22), (19, -13), (7, -4), (7, -9))]
        shape(img, body, *((GOLD_L, GOLD, INK) if s > 0 else (STEEL_L, STEEL, INK)))
    for r, c in ((9, INK), (8, GOLD), (6, GOLD_L), (4, GOLD)):
        d.ellipse([23 - r, 23 - r, 23 + r, 23 + r], fill=c)
    d.rectangle([22, 20, 24, 26], fill=GOLD_L)
    return img


# 이름: (메달 안의 그림, 메달 바탕색)
SYMBOLS = {
    "compass": (compass, (40, 66, 58)),
    "scroll": (lambda: art("I_Scroll"), (74, 56, 36)), "lock": (lambda: art("I_Key03"), (44, 52, 66)), "laurel": (lambda: art("Ac_Medal01"), (50, 62, 38)),
    "swords": (lambda: pair("W_Sword006"), (86, 38, 32)), "gate": (lambda: outline(bright(art("w_yale_cave", 42), 1.25)), (70, 46, 34)), "star": (lambda: art("S_Holy05"), (84, 66, 30)),
    "anvil": (lambda: stack(48, (on_black("w_anvil"), 0, 8), (art("W_Mace003", flip=True), 2, -9)), (108, 46, 24)),
    "coins": (lambda: stack(46, (art("I_Chest02"), 0, -3), (art("I_GoldCoin", 17), -12, 11), (art("I_GoldCoin", 17), 1, 14), (art("I_GoldCoin", 17), 13, 11)), (56, 70, 36)),
    "shield": (lambda: art("E_Gold01"), (34, 54, 88)),
    "sword_shield": (lambda: stack(44, (art("W_Sword003"), 5, -4), (art("E_Metal04"), -4, 4)), (62, 44, 96)),
    "dagger": (lambda: pair("W_Gold_Dagger"), (62, 44, 96)), "spear": (lambda: art("W_Gold_Spear"), (62, 44, 96)),
    "axe": (lambda: art("W_Gold_Axe"), (62, 44, 96)), "bow": (lambda: art("W_Gold_Bow"), (62, 44, 96)), "staff": (lambda: art("W_Staff06"), (62, 44, 96)),
    "greatsword": (lambda: art("W_Gold_Sword"), (62, 44, 96)),
    "gem": (lambda: stack(44, (art("I_Sapphire", 24), -9, 5), (art("I_Ruby"), 5, -1)), (84, 40, 58)), "ring": (lambda: art("Ac_Ring02"), (84, 40, 58)),
    "necklace": (lambda: art("Ac_Necklace01"), (84, 40, 58)), "earring": (earring, (84, 40, 58)),
    "skull": (lambda: art("skull_candle"), (92, 30, 28)), "tools": (lambda: stack(44, (art("W_Mace003", flip=True), -3, 1), (art("iron_pickaxe"), 2, 0)), (32, 74, 70)),
    "none_forge": (None, (126, 54, 26)), "none_quest": (None, (40, 52, 74)), "none_shop": (None, (62, 78, 40)), "none_win": (None, (150, 108, 34)), "none_fail": (None, (96, 28, 28)),
    "broken": (broken, (70, 22, 24)), "chart": (lambda: art("I_Map"), (40, 66, 88)), "pot": (lambda: on_black("w_cauldron"), (110, 52, 28)), "farm": (lambda: outline(bright(art("w_farm", 46, hue=(206, 66, 48)), 1.15)), (74, 88, 40)),
    "ore": (ore, (40, 74, 74)), "wheat": (wheat, (74, 88, 40)), "meat": (meat, (92, 38, 34)), "fish": (fish, (28, 58, 96)), "basket": (basket, (56, 70, 36)),
    "stall": (stall, (34, 54, 88)), "podium": (podium, (110, 78, 28)), "parcel": (parcel, (92, 34, 44)), "notice": (notice, (28, 62, 88)), "hourglass": (hourglass, (70, 46, 34)), "horseshoe": (horseshoe, (58, 78, 40)), "swap": (swap, (34, 62, 88))}


def emblem(name, theme="quest"):
    draw, tint = SYMBOLS[name]
    img = Image.new("RGBA", (EW, EH), (0, 0, 0, 0))
    pattern(img, theme)
    medal(img, tint, theme)
    if draw:
        ink = draw()
        ink = ink.crop(ink.getbbox())
        img.alpha_composite(ink, (CX - ink.width // 2, CY - ink.height // 2))
    return img