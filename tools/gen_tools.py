"""직업 도구 그림(32x32)을 packs/rpg 에 생성한다 (Tools.java). 이름은 <직업>_<단계> (careers.yml 의 tools).

사용법 (MNSEVER 폴더에서):  python tools/gen_tools.py      미리보기: build/tools.png
"""
import math
from PIL import Image

import gen_gui as gui
from gen_gui import J, ROOT, rgb, write_json

N = 32
# 단계마다 자루, 띠, 날(어두운 쪽 → 밝은 쪽), 박힌 보석
SETS = {
    "miner": [("#8a6238", "#b8a888", ("#5c625c", "#8c948a", "#c4ccbc"), None), ("#5c3428", "#d8a048", ("#782830", "#b8483c", "#f08c60"), "#ffd070"), ("#30305c", "#f0c860", ("#3c4c98", "#78a0e8", "#e0f4ff"), "#fff4a8")],
    "farmer": [("#94703c", "#78a860", ("#58706c", "#98b4a8", "#dcf0e0"), None), ("#6c4830", "#d8d8e8", ("#606c90", "#a8b8d8", "#f4f8ff"), "#a8d8ff"), ("#704020", "#fff0b0", ("#b07020", "#f0b838", "#fff4a0"), "#ff8c48")],
    "butcher": [("#8c6840", "#c8a070", ("#686460", "#a09c94", "#dcd8cc"), None), ("#40302c", "#c06048", ("#2c3038", "#545c68", "#9ca8b4"), "#e07850"), ("#3c2850", "#f0c860", ("#6c6090", "#b0a8d8", "#f8f0ff"), "#ffe88c")],
    "fisher": [("#a8a050", "#6c8840", ("#c8c078",), "#e06048"), ("#246478", "#f09040", ("#48b0c8",), "#ffa850"), ("#2c2858", "#f0d080", ("#8c88e0",), "#fff8c0")],
}


def paint(shape):
    """shape(a, b) → 색 또는 None. a: 왼쪽 아래에서 오른쪽 위로 가는 거리, b: 거기서 왼쪽 위로 벗어난 거리"""
    im = Image.new("RGBA", (N, N))
    r = math.sqrt(0.5)
    for x in range(N):
        for y in range(N):
            c = shape((x + (N - 1 - y)) * r, ((N - 1 - y) - x) * r)
            if c: im.putpixel((x, y), rgb(c)[:3] + (255,))
    art = im.copy()
    for x in range(N):
        for y in range(N):
            near = [art.getpixel((x + i, y + j)) for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1)) if 0 <= x + i < N and 0 <= y + j < N]
            near = [c for c in near if c[3]]
            if not art.getpixel((x, y))[3] and near: im.putpixel((x, y), tuple(int(v * 0.3) for v in near[0][:3]) + (255,))
    return im


def shade(c, k): return "#%02x%02x%02x" % tuple(max(0, min(255, int(v * k))) for v in rgb(c)[:3])


def haft(a, b, wood, band, start, end, half=1.1):
    if not start <= a <= end or abs(b) > half: return None
    if start + 2 <= a < start + 4 or start + 8 <= a < start + 9.5: return band
    return shade(wood, 1.25 if b > 0.3 else 0.8 if b < -0.6 else 1)


def edge(blade, v): return blade[0] if v < 0.36 else blade[1] if v < 0.75 else blade[2]


def pickaxe(wood, band, blade, gem, n):
    def f(a, b):
        top = 35 - b * b / (26 + 3 * n)                                   # 양쪽으로 휜 머리
        thick = max(0, (4.6 + 0.5 * n) * (1 - (abs(b) / (13.5 + n * 0.8)) ** 2))
        if gem and math.hypot(a - 33, b) < 1.7: return gem
        if thick > 0.5 and top - thick <= a <= top: return edge(blade, (a - top + thick) / thick)
        if n == 2 and 5 < abs(b) < 8 and top < a < top + 2.2 - abs(abs(b) - 6.5): return band
        return haft(a, b, wood, band, 4, 33)
    return paint(f)


def sickle(wood, band, blade, gem, n):
    def f(a, b):
        ca, cb, r = 25.5, 5.5 + n * 0.3, 9.5 + n * 0.5                                     # 초승달 모양의 날
        d, ang = math.hypot(a - ca, b - cb), math.degrees(math.atan2(b - cb, a - ca))     # 0 = 위 끝, 90 = 왼쪽
        if gem and math.hypot(a - 20.5, b) < 1.6: return gem
        t = (ang + 125) / 265
        if 0 <= t <= 1:
            w = 4.2 * math.sin(min(1, 0.22 + (1 - t) * 0.95) * math.pi / 2) * (1 if t < 0.8 else (1 - t) * 5) + 0.3
            if r - w <= d <= r: return blade[2] if d < r - w + 1.3 else blade[1] if d < r - 1 else blade[0]
        return haft(a, b, wood, band, 4, 21, 1.4)
    return paint(f)


def knife(wood, band, blade, gem, n):
    def f(a, b):
        if gem and math.hypot(a - 15, b) < 1.5: return gem
        if 14 <= a < 16 and abs(b) < 3.4: return band                      # 코등이
        if a >= 16:
            tip = 38 + n * 1.2
            q = (a - 16) / (tip - 16)
            lo = -1.4 - (0.8 * math.sin(q * 5) if n == 2 else 0)
            hi = 5.6 + n * 0.5 if q < 0.55 else (5.6 + n * 0.5) * (1 - ((q - 0.55) / 0.45) ** 2) - 1.4 * ((q - 0.55) / 0.45)
            if q <= 1 and lo <= b <= hi:
                if math.hypot(a - 19.5, b - 3.2) < 0.9: return None        # 거는 구멍
                return blade[2] if b > hi - 1.4 else blade[0] if b < lo + 1.2 else blade[1]
        return haft(a, b, wood, band, 4, 14.5, 1.9)
    return paint(f)


def rod(wood, band, blade, gem, n, cast):
    def f(a, b):
        bow = -0.0045 * max(0, a - 14) ** 2                               # 끝으로 갈수록 휜 대
        if math.hypot(a - 11, b + 2.4) < 2 + n * 0.2: return band if math.hypot(a - 11, b + 2.4) > 1 else shade(band, 0.6)   # 얼레
        if 4 <= a < 13 and abs(b) <= 1.4: return shade(wood, 1.25 if b > 0.4 else 0.85)
        if 13 <= a <= 40 and abs(b - bow) <= 1.25 - (a - 13) * 0.018: return band if a % 8 < 1.3 else blade[0] if b >= bow else shade(blade[0], 0.7)
        return None
    im = paint(f)
    if not cast:
        x = max(x for x in range(N) if any(im.getpixel((x, y))[3] for y in range(12)))
        for y in range(6, 19): im.putpixel((min(x, 29), y), (236, 240, 244, 255))
        for i, c in enumerate((gem, "#f8f4e8", shade(gem, 0.6))):
            for k in (0, 1): im.putpixel((min(x, 29) - k, 19 + i), rgb(c)[:3] + (255,))
    return im


def save(name, im, parent="handheld"):
    gui.item(f"tool/{name}", im)
    write_json(J / f"models/item/tool/{name}.json", {"parent": f"minecraft:item/{parent}", "textures": {"layer0": f"jhrpg:item/tool/{name}"}})


if __name__ == "__main__":
    sheet = Image.new("RGBA", (4 * 36 + 4, 3 * 36 + 4), (96, 116, 104, 255))
    for i, (job, sets) in enumerate(SETS.items()):
        for n, s in enumerate(sets):
            name = f"{job}_{n + 1}"
            if job == "fisher":
                im = rod(*s, n, False)
                save(name, im, "handheld_rod")
                save(name + "_cast", rod(*s, n, True), "handheld_rod")
                (J / f"items/tool/{name}_cast.json").unlink()
                write_json(J / f"items/tool/{name}.json", {"model": {"type": "minecraft:condition", "property": "minecraft:fishing_rod/cast",
                    "on_true": {"type": "minecraft:model", "model": f"jhrpg:item/tool/{name}_cast"}, "on_false": {"type": "minecraft:model", "model": f"jhrpg:item/tool/{name}"}}})
            else:
                im = {"miner": pickaxe, "farmer": sickle, "butcher": knife}[job](*s, n)
                save(name, im)
            sheet.alpha_composite(im, (4 + i * 36, 4 + n * 36))
    sheet.resize((sheet.width * 7, sheet.height * 7), Image.NEAREST).save(ROOT / "build/tools.png")
    print("도구 12개, 미리보기: build/tools.png")
