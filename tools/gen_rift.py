"""보스방에 벌어지는 틈의 움직이는 그림을 packs/rpg 에 생성한다 (Rift.java). 어둠 속에서 누군가 이쪽을 들여다본다.

사용법 (MNSEVER 폴더에서):  python tools/gen_rift.py      미리보기: build/rift.png
"""
import math
import random
from PIL import Image

import gen_gui as gui
from gen_gui import J, ROOT, write_json

N, FRAMES = 64, 12
BLINK = {5: 0.45, 6: 0.0, 7: 0.45}                       # 눈을 감는 그림과 뜬 정도


def edge(y, side):
    """가운데 금에서 y 줄의 가장자리까지. 삐죽삐죽하게 찢어진다"""
    k = math.sin(math.pi * (y + .5) / N)
    jag = random.Random(f"{side}{y // 5}").uniform(-2.6, 2.6)
    return max(0, 15 * k ** 1.5 + jag * k)


def lean(y): return N / 2 + 3.2 * math.sin(y / N * 5.2)


def frame(f, shut=1):
    im = Image.new("RGBA", (N, N))
    turn = 2 * math.pi * f / FRAMES
    for y in range(N):
        for x in range(N):
            d = x + .5 - lean(y)
            e = edge(y, d > 0) + 0.5 * math.sin(turn + y * 0.5)
            gap = e - abs(d)                             # 가장자리에서 안쪽으로
            if e < 0.6 or gap < -1.4: continue
            if gap < 0: c = (196, 120, 255, 150)
            elif gap < 1.3: c = (250, 236, 255, 255)
            elif gap < 2.6: c = (206, 130, 255, 255)
            elif gap < 4.2: c = (122, 58, 190, 255)
            else:                                        # 안쪽: 소용돌이치는 어둠
                a, r = math.atan2(y - N / 2, d * 2), math.hypot(d * 2, y - N / 2)
                v = math.sin(a * 2 + r * 0.32 - turn)
                c = (58, 28, 104, 255) if v > 0.72 else (34, 16, 66, 255) if v > 0 else (16, 8, 34, 255)
                for s in (-1, 1):                        # 두 눈
                    ex, ey = d - s * 5, y - 27
                    slant = ey + s * ex * 0.45
                    if abs(ex) < 3.2 and abs(slant) < 1.9 * shut * math.sqrt(max(0, 1 - (ex / 3.2) ** 2)) + (0.5 if shut else 0) and shut:
                        c = (255, 246, 210, 255) if abs(ex - s * -0.6) < 1.1 else (255, 190, 92, 255)
            im.putpixel((x, y), c)
    stars = random.Random(4)
    for i in range(14):                                  # 반짝이는 별
        x, y = stars.randrange(18, 46), stars.randrange(8, 56)
        if im.getpixel((x, y))[:3] in ((34, 16, 66), (16, 8, 34)) and (f + i) % FRAMES < 5: im.putpixel((x, y), (208, 190, 255, 255))
    return im


if __name__ == "__main__":
    frames = [frame(f) for f in range(FRAMES)] + [frame(f, k) for f, k in BLINK.items()]
    strip = Image.new("RGBA", (N, N * len(frames)))
    sheet = Image.new("RGBA", (6 * (N + 4), 3 * (N + 4)), (70, 74, 84, 255))
    for i, im in enumerate(frames):
        strip.paste(im, (0, N * i))
        sheet.alpha_composite(im, (i % 6 * (N + 4) + 2, i // 6 * (N + 4) + 2))
    gui.item("rift", strip)
    write_json(J / "textures/item/rift.png.mcmeta", {"animation": {"frametime": 3, "frames": [*range(FRAMES)] * 2 + [FRAMES + list(BLINK).index(f) if f in BLINK else f for f in range(FRAMES)]}})
    sheet.resize((sheet.width * 3, sheet.height * 3), Image.NEAREST).save(ROOT / "build/rift.png")
    print("틈 그림, 미리보기: build/rift.png")
