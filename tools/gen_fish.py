"""월척 물고기 그림(32x32)을 packs/rpg 에 생성한다 (Angling.java). 이름은 jobs.yml 의 big-fish.waters 의 <물>_<day|night> 와 같아야 한다.

사용법 (MNSEVER 폴더에서):  python tools/gen_fish.py      미리보기: build/fish.png
"""
import math
from PIL import Image

import gen_gui as gui
from gen_gui import ROOT, rgb

N = 32


def fish(top, belly, fin, height, length=25, tail=6, bend=0.0, mark=None, spot="#ffffff", dorsal=3, eye="#ffe9a0", nose=0.42, lure=None):
    """머리가 왼쪽인 옆모습. height: 몸 높이의 반, bend: 몸의 휘어짐, nose: 가장 두꺼운 곳(0 머리 ~ 1 꼬리), mark: (t, v) → 무늬인가"""
    top, belly, fin, spot, eye = map(rgb, (top, belly, fin, spot, eye))
    im = Image.new("RGBA", (N, N))
    x0 = (N - length - tail) / 2

    def mid(x): return 16.5 + bend * math.sin((x - x0) / length * math.pi * 1.6)

    def half(t):                                     # 몸 높이의 반
        if t < 0 or t > 1: return 0
        k = t / nose if t < nose else 1 - (t - nose) / (1 - nose)
        return height * (math.sqrt(max(0, 1 - (1 - k) ** 2)) if t < nose else 0.16 + 0.84 * math.sin(k * math.pi / 2) ** 1.2)

    def shade(c, k): return tuple(max(0, min(255, int(v * k))) for v in c[:3]) + (255,)

    for x in range(N):
        t = (x + .5 - x0) / length
        for y in range(N):
            d = y + .5 - mid(x + .5)
            h = half(t)
            if 0 <= t <= 1 and abs(d) <= h:
                v = d / max(h, 1)
                c = top if v < 0.05 else belly
                k = 1.18 if v < -0.62 else 1.0 if v < 0.55 else 0.82
                if abs(v - 0.05) < 0.2 and (x + y) % 2: c = tuple((a + b) // 2 for a, b in zip(top, belly))
                if mark and t > 0.24 and mark(t, v): c, k = spot, 1.0 if v < 0.5 else 0.85
                if 0.2 < t < 0.25: k *= 0.72          # 아가미
                im.putpixel((x, y), shade(c, k))
            elif 1 < t and x < x0 + length + tail:   # 꼬리지느러미
                q = (x + .5 - x0 - length) / tail
                if (0.25 + 0.75 * q) * height * 0.95 >= abs(d) >= (q - 0.45) * height * 0.9: im.putpixel((x, y), shade(fin, 1.15 if d < 0 else 0.8))
            elif 0.3 < t < 0.82 and dorsal and h < -d <= h + dorsal * math.sin((t - 0.3) / 0.52 * math.pi) ** 0.7: im.putpixel((x, y), shade(fin, 1.1 if x % 3 else 0.75))
            elif 0.42 < t < 0.62 and h < d <= h + min(3, dorsal): im.putpixel((x, y), shade(fin, 0.8))
    ex, ey = int(x0 + length * 0.12), int(mid(x0 + length * 0.12) - height * 0.22)
    im.putpixel((ex, ey), eye); im.putpixel((ex + 1, ey), (18, 16, 26, 255))
    if lure:                                         # 이마에 매달린 등불
        for a, b in ((ex + 2, -3), (ex + 1, -4), (ex, -5), (ex - 1, -5)): im.putpixel((a, int(16 - height + b + 3)), shade(fin, 1))
        for a in (0, 1):
            for b in (0, 1): im.putpixel((ex - 3 + a, int(16 - height - 2 + b)), rgb(lure))
    art, dark = im.copy(), shade(top, 0.28)
    for x in range(N):
        for y in range(N):
            if not art.getpixel((x, y))[3] and any(0 <= x + a < N and 0 <= y + b < N and art.getpixel((x + a, y + b))[3] for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))): im.putpixel((x, y), dark)
    return im


stripes = lambda n, w: lambda t, v: math.sin(t * math.pi * n) > w and v < 0.6
dots = lambda a, b, w: lambda t, v: math.sin(t * a) * math.cos(v * b + t * 5) > w
line = lambda t, v: abs(v + 0.1) < 0.16

FISH = {
    "blossom_day": fish("#f08cb0", "#ffe4ec", "#d8507c", 7.5, 22, 6, mark=dots(30, 6, 0.5), spot="#fff4f8"),                        # 꽃비늘돔
    "blossom_night": fish("#5a66b8", "#d8dcff", "#8c7ce0", 6, 23, 7, 0.8, dots(16, 4, 0.55), "#ffe88c", 4),                         # 달무리잉어
    "ember_day": fish("#6e6a72", "#c8a898", "#d8582c", 7, 23, 5, mark=stripes(9, 0.6), spot="#f07838", dorsal=5, eye="#ff9a3c"),     # 잿등우럭
    "ember_night": fish("#582430", "#a83c34", "#e86830", 8.5, 20, 5, mark=dots(24, 7, 0.62), spot="#ffb848", nose=0.34, eye="#ffe070", lure="#ffd860"),  # 불씨아귀
    "rime_day": fish("#6cb4d8", "#f0fbff", "#4c88c0", 5.5, 24, 6, mark=dots(34, 8, 0.55), spot="#ffffff"),                          # 서리송어
    "rime_night": fish("#3c5a8c", "#c4dcf0", "#7cc8e8", 6.5, 24, 5, mark=dots(19, 9, 0.7), spot="#fff6b8", eye="#c8ffff"),          # 별눈대구
    "sea_day": fish("#3c78a0", "#eef6f8", "#28587c", 4.8, 25, 6, mark=stripes(11, 0.55), spot="#9cd0e4", dorsal=2),                 # 은물결삼치
    "sea_night": fish("#a8b4c8", "#f4f8ff", "#ffc85c", 3, 28, 3, 2.2, line, "#ffe08c", 2, nose=0.24),                               # 등불갈치
    "fresh_day": fish("#5c7c3c", "#dcd89c", "#48602c", 5.5, 24, 5, 0.6, dots(21, 5, 0.6), "#8cac50", 2, nose=0.28),                 # 이끼메기
    "fresh_night": fish("#2c2c44", "#6c6890", "#4c4878", 2.7, 28, 3, 4.2, line, "#a89ce0", 1.5, nose=0.2, eye="#d8c8ff"),            # 그믐장어
}

if __name__ == "__main__":
    sheet = Image.new("RGBA", (5 * 36 + 4, 2 * 36 + 4), (74, 104, 128, 255))
    for i, (name, im) in enumerate(FISH.items()):
        gui.item(f"fish/{name}", im)
        sheet.alpha_composite(im, (4 + i // 2 * 36, 4 + i % 2 * 36))
    sheet.resize((sheet.width * 6, sheet.height * 6), Image.NEAREST).save(ROOT / "build/fish.png")
    print(f"물고기 {len(FISH)}개, 미리보기: build/fish.png")
