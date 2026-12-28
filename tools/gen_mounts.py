"""탈것 그림 생성기: 말 세 마리의 털과 마구(말 갑옷 자리에 입힌다), 창에 쓰는 말 머리 그림, 말을 탔을 때의 화면 막대.

사용법 (MNSEVER 폴더에서):  python tools/gen_mounts.py
출력: packs/rpg 의 equipment/mount_*.json, textures/entity/equipment/horse_body/mount_*.png, item/mount/*, 바닐라 jump_bar·vehicle 하트
미리보기: build/mounts_preview.png

게임의 말 모델(64x64 펼친 그림)을 두 배로 칠한다. id 는 config.yml 의 mounts 와 같아야 한다 (Mounts.java).
"""
import math
import random

from PIL import Image, ImageDraw

from gen_gui import J, ROOT, item, write_json
from gen_hud import exp_bars

K = 2
# (이름, 펼친 자리 u v, 크기 가로 높이 세로). gen 순서대로 면은 서·북(앞)·동·남(뒤), 위·아래
BOXES = {"head": (0, 13, 6, 5, 7), "mouth": (0, 25, 4, 5, 5), "neck": (0, 35, 4, 12, 7), "body": (0, 32, 10, 10, 22),
         "leg": (48, 21, 4, 11, 4), "tail": (42, 36, 3, 14, 4), "mane": (56, 36, 2, 16, 2), "ear": (19, 16, 2, 3, 1)}
MOUNTS = {
    "breeze": dict(coat=[(94, 50, 26), (134, 76, 38), (170, 104, 54), (204, 140, 80)], hair=[(222, 190, 132), (244, 222, 172), (188, 148, 92)], sock=(240, 226, 200), hoof=(64, 46, 36),
                   cloth=[(34, 74, 48), (50, 106, 64), (76, 142, 84)], trim=[(126, 84, 30), (206, 156, 66), (246, 212, 124)], eye=(28, 18, 16), mark="leaf"),
    "rime": dict(coat=[(150, 172, 200), (186, 206, 226), (216, 230, 242), (242, 249, 255)], hair=[(84, 160, 214), (146, 210, 242), (222, 246, 255)], sock=(120, 186, 226), hoof=(58, 82, 122),
                 cloth=[(36, 54, 104), (52, 80, 144), (82, 118, 188)], trim=[(104, 122, 150), (182, 200, 220), (244, 250, 255)], eye=(40, 110, 190), mark="flake"),
    "night": dict(coat=[(18, 15, 34), (30, 25, 54), (44, 38, 76), (64, 56, 104)], hair=[(108, 58, 178), (164, 104, 232), (226, 184, 255)], sock=(120, 74, 190), hoof=(214, 170, 82),
                  cloth=[(56, 24, 78), (84, 38, 112), (120, 60, 150)], trim=[(134, 92, 34), (218, 170, 72), (255, 230, 144)], eye=(255, 222, 120), mark="star"),
}
MARKS = {"leaf": ("....x..", "..xxx..", ".xxxoo.", "xxxoxx.", "xxoxxx.", ".oxxx..", "o......"),
         "flake": ("...x...", ".x.x.x.", "..xxx..", "xxxoxxx", "..xxx..", ".x.x.x.", "...x..."),
         "star": ("...x...", "...x...", "..xox..", "xxoooxx", "..xox..", "...x...", "...x...")}


def rects(name):
    """면 -> (x, y, w, h) 칠할 자리"""
    u, v, w, h, d = BOXES[name]
    f = {"up": (u + d, v, w, d), "down": (u + d + w, v, w, d), "west": (u, v + d, d, h), "north": (u + d, v + d, w, h), "east": (u + d + w, v + d, d, h), "south": (u + d + w + d, v + d, w, h)}
    return {k: tuple(n * K for n in r) for k, r in f.items()}


def paint(m, seed):
    img, rnd = Image.new("RGBA", (64 * K, 64 * K)), random.Random(seed)
    coat, hair, cloth, trim = m["coat"], m["hair"], m["cloth"], m["trim"]

    def fill(name, side, f):
        x0, y0, w, h = rects(name)[side]
        for y in range(h):
            for x in range(w):
                img.putpixel((x0 + x, y0 + y), (*f(x, y, w, h), 255))

    def fur(shade=0.0):
        """위가 밝고 아래가 어두운 털. 짧은 결이 아래로 흐른다"""
        streak = {}
        def f(x, y, w, h):
            n = streak.setdefault((x, y // 3), rnd.random())
            t = 0.78 - 0.62 * y / max(1, h - 1) + (n - 0.5) * 0.3 + shade
            return coat[max(0, min(3, int(t * 4)))]
        return f

    def strands(x, y, w, h):
        t = math.sin(x * 1.9 + math.sin(y * 0.35 + x) * 1.2)
        return hair[2] if t > 0.72 else hair[0] if t < -0.35 else hair[1]

    for name in ("head", "mouth", "neck", "body", "ear"):
        for side in ("west", "north", "east", "south"): fill(name, side, fur())
        fill(name, "up", lambda x, y, w, h: coat[3 if rnd.random() < 0.3 else 2]); fill(name, "down", lambda x, y, w, h: coat[1 if rnd.random() < 0.25 else 0])
    for name in ("mane", "tail"):
        for side in ("up", "down", "west", "north", "east", "south"): fill(name, side, strands)

    def leg(x, y, w, h):
        if y >= h - 3: return m["hoof"]
        if y >= h - 10 - (x * 7 % 3): return m["sock"] if (x + y) % 5 else tuple(int(c * 0.88) for c in m["sock"])
        return coat[1 if rnd.random() < 0.7 else 2]
    for side in ("west", "north", "east", "south"): fill("leg", side, leg)
    fill("leg", "up", lambda *a: coat[1]); fill("leg", "down", lambda *a: m["hoof"])

    # ── 마구: 등을 덮는 천 (가운데에서 뒤까지), 금테와 술, 문양 ──
    def band(side, x, w):
        """옆면에서 머리 쪽 끝부터 센 칸"""
        return w - 1 - x if side == "west" else x
    for side in ("west", "east"):
        x0, y0, w, h = rects("body")[side]
        for y in range(h):
            for x in range(w):
                b, low = band(side, x, w), 13 - (1 if x % 6 in (0, 1) else 0)
                if 10 <= b <= 36 and y <= low:
                    edge = b in (10, 11, 35, 36) or y >= low - 1
                    c = trim[1 if edge and (x + y) % 4 else 2] if edge else cloth[2 if y < 2 else 0 if rnd.random() < 0.2 else 1]
                    img.putpixel((x0 + x, y0 + y), (*c, 255))
                if 0 <= b < 10 and y in (8, 9): img.putpixel((x0 + x, y0 + y), (*trim[1 if y == 8 else 0], 255))        # 가슴끈
        mark = MARKS[m["mark"]]
        for j, row in enumerate(mark):
            for i, ch in enumerate(row):
                if ch == ".": continue
                b = 25 + i
                x = w - 1 - b if side == "west" else b
                img.putpixel((x0 + x, y0 + 3 + j), (*trim[2 if ch == "x" else 1], 255))
    x0, y0, w, h = rects("body")["up"]
    for y in range(h):          # 위에서 본 등: 앞이 y 의 어느 쪽인지는 옆면과 이어지게 맞춘다
        for x in range(w):
            b = h - 1 - y if UP_FRONT_LAST else y
            if 10 <= b <= 36: img.putpixel((x0 + x, y0 + y), (*(trim[1] if b in (10, 11, 35, 36) else cloth[2 if (x + y) % 7 == 0 else 1]), 255))
    x0, y0, w, h = rects("body")["north"]
    for x in range(w):
        for y, c in ((8, trim[1]), (9, trim[0])): img.putpixel((x0 + x, y0 + y), (*c, 255))
    for i, j in ((9, 7), (10, 7), (8, 8), (9, 8), (10, 8), (11, 8), (8, 9), (9, 9), (10, 9), (11, 9), (9, 10), (10, 10)): img.putpixel((x0 + i, y0 + j), (*trim[2 if j < 9 else 1], 255))

    # ── 얼굴: 눈, 이마 띠와 보석, 콧등 무늬, 콧구멍 ──
    for side in ("west", "east"):
        x0, y0, w, h = rects("head")[side]
        for i, j, c in ((2, 3, m["eye"]), (3, 3, m["eye"]), (2, 4, m["eye"]), (3, 4, (250, 250, 250)), (2, 2, coat[0]), (3, 2, coat[0]), (4, 3, coat[0])):
            b = i + 1
            img.putpixel((x0 + (w - 1 - b if side == "west" else b), y0 + j), (*c, 255))
        for y in range(h):
            x = w - 1 - 9 if side == "west" else 9
            img.putpixel((x0 + x, y0 + y), (*trim[1 if y % 3 else 0], 255))
        x0, y0, w, h = rects("mouth")[side]
        for x in range(w): img.putpixel((x0 + x, y0 + 3), (*trim[1 if x % 3 else 0], 255))
    x0, y0, w, h = rects("head")["north"]
    for x in range(w): img.putpixel((x0 + x, y0 + 1), (*trim[1 if x % 3 else 2], 255))
    for i, j in ((5, 0), (6, 0), (5, 1), (6, 1), (5, 2), (6, 2)): img.putpixel((x0 + i, y0 + j), (*hair[2 if j == 0 else 0], 255))
    for j in range(4, h):
        for i in (5, 6): img.putpixel((x0 + i, y0 + j), (*m["sock"], 255))
    x0, y0, w, h = rects("mouth")["north"]
    for i in (1, 6):
        for j in (2, 3): img.putpixel((x0 + i, y0 + j), (*coat[0], 255))
    x0, y0, w, h = rects("mouth")["up"]
    for y in range(h):
        for x in (3, 4): img.putpixel((x0 + x, y0 + y), (*m["sock"], 255))

    if m["mark"] == "star":     # 밤하늘 털에 박힌 별
        for name, side, n in (("body", "west", 16), ("body", "east", 16), ("neck", "west", 9), ("neck", "east", 9), ("body", "up", 6), ("body", "south", 6)):
            x0, y0, w, h = rects(name)[side]
            for _ in range(n):
                p = x0 + rnd.randrange(w), y0 + rnd.randrange(h)
                if img.getpixel(p)[:3] in coat: img.putpixel(p, (*rnd.choice(((255, 255, 255), (255, 232, 160), hair[2])), 255))
    return img


UP_FRONT_LAST = True


def head_icon(m):
    """옆에서 본 말 머리 (32x32)"""
    coat, hair, trim = m["coat"], m["hair"], m["trim"]
    ink = (16, 12, 14)
    if m["mark"] == "star":     # 어두운 창에서도 보이게 밝은 테와 한 단 밝은 털
        ink, coat = (150, 126, 214), [*coat[1:], (92, 82, 142)]
    img = Image.new("RGBA", (32, 32)); d = ImageDraw.Draw(img)
    d.polygon([(17, 1), (21, 4), (26, 10), (30, 17), (29, 21), (24, 22), (20, 18), (20, 24), (23, 31), (4, 31), (5, 20), (9, 9), (15, 5)], fill=coat[2], outline=ink)
    d.polygon([(6, 30), (7, 21), (11, 12), (13, 20), (13, 30)], fill=coat[1])
    d.line([(19, 5), (28, 17)], fill=coat[3], width=1)
    d.polygon([(15, 0), (18, 1), (18, 6), (14, 6)], fill=coat[1], outline=ink)
    for i, (x, y) in enumerate(((13, 3), (10, 6), (7, 10), (5, 14), (3, 19), (2, 24))):         # 갈기
        d.polygon([(x + 3, y), (x + 6, y + 4), (x + 1, y + 9), (x - 1, y + 5)], fill=hair[i % 2], outline=ink); d.point([(x + 2, y + 3), (x + 2, y + 4)], fill=hair[2])
    d.line([(23, 6), (18, 17)], fill=trim[1]); d.line([(27, 12), (22, 19)], fill=trim[1]); d.line([(19, 16), (23, 18)], fill=trim[0])
    d.rectangle([20, 9, 21, 10], fill=m["eye"]); d.point((20, 9), fill=(255, 255, 255)); d.point((28, 18), fill=coat[0])
    d.line([(7, 27), (21, 25)], fill=trim[1], width=2); d.rectangle([13, 25, 15, 28], fill=trim[2], outline=ink)
    return img


def bell_icon():
    """가죽끈에 매단 금빛 방울 셋 (32x32)"""
    ink = (24, 16, 12)
    img = Image.new("RGBA", (32, 32)); d = ImageDraw.Draw(img)
    d.arc([5, 1, 27, 23], 190, 350, fill=ink, width=5); d.arc([6, 2, 26, 22], 192, 348, fill=(142, 84, 46), width=3); d.arc([6, 2, 26, 22], 210, 300, fill=(188, 122, 70), width=1)
    for x, y, r in ((6, 17, 5), (26, 17, 5), (16, 21, 7)):
        d.ellipse([x - r, y - r, x + r, y + r], fill=(206, 146, 48), outline=ink); d.ellipse([x - r + 1, y - r + 1, x + r - 3, y + r - 4], fill=(246, 204, 100))
        d.point([(x - 2, y - 2), (x - 1, y - 3), (x - 2, y - 3)], fill=(255, 246, 206)); d.line([x - r + 2, y + 1, x + r - 2, y + 1], fill=(126, 78, 26)); d.line([x, y + 1, x, y + r - 1], fill=ink)
    return img


def main():
    out = Image.new("RGBA", (3 * 400, 520), (54, 58, 66, 255))
    for i, (name, m) in enumerate(MOUNTS.items()):
        img = paint(m, 70 + i)
        path = J / f"textures/entity/equipment/horse_body/mount_{name}.png"; path.parent.mkdir(parents=True, exist_ok=True); img.save(path)
        write_json(J / f"equipment/mount_{name}.json", {"layers": {"horse_body": [{"texture": f"jhrpg:mount_{name}"}]}})
        icon = head_icon(m); item(f"mount/{name}", icon)
        out.alpha_composite(img.resize((384, 384), 0), (i * 400 + 8, 0)); out.alpha_composite(icon.resize((128, 128), 0), (i * 400 + 130, 388))
    item("mount/bell", bell_icon())
    hud = J.parent / "minecraft/textures/gui/sprites/hud"; (hud / "heart").mkdir(parents=True, exist_ok=True)
    back, full = exp_bars()                                              # 경험치 막대와 같은 금테에 하늘빛
    r, g, b, a = full.split()
    px = back.load()
    sky = Image.merge("RGBA", (b, g, r.point(lambda v: min(255, v + 60)), a))
    mask = Image.new("L", full.size); mask.paste(255, (1, 1, 181, 4))
    jump = full.copy(); jump.paste(sky, (0, 0), mask)
    for x in range(18, 181, 18):
        for y in (1, 2, 3): jump.putpixel((x, y), px[x, y])
    back.save(hud / "jump_bar_background.png"); jump.save(hud / "jump_bar_progress.png"); back.save(hud / "jump_bar_cooldown.png")
    for n in ("container", "full", "half"): Image.new("RGBA", (9, 9)).save(hud / f"heart/vehicle_{n}.png")
    out.save(ROOT / "build/mounts_preview.png")
    print(f"탈것 {len(MOUNTS)}마리 -> packs/rpg, 미리보기 build/mounts_preview.png")


if __name__ == "__main__":
    main()
