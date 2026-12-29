"""포탈 문 안에서 도는 별빛 소용돌이를 packs/rpg 에 그린다 (Portals.java 의 jhrpg:portal).

사용법 (MNSEVER 폴더에서):  python tools/gen_portal.py
미리보기: build/portal_preview.png
"""
import json
import math
from PIL import Image

from emblems import mix
from gen_board import J, ROOT

S, FRAMES = 32, 16
DEEP, MID, LIGHT, GOLD = (18, 20, 58), (54, 92, 196), (150, 226, 255), (255, 226, 150)


def frame(n):
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    turn = n / FRAMES * math.tau
    for y in range(S):
        for x in range(S):
            dx, dy = (x + 0.5) / S * 2 - 1, (y + 0.5) / S * 2 - 1
            r, a = math.hypot(dx, dy), math.atan2(dy, dx)
            wave = math.sin(a * 2 + r * 7 - turn) * 0.5 + 0.5          # 두 갈래로 감기는 팔. 한 바퀴에 처음 그림으로 돌아온다
            k = round(max(0, wave - r * 0.25) * 4) / 4                   # 도트답게 네 단계로 끊는다
            c = mix(mix(DEEP, MID, min(1, k * 1.6)), LIGHT, max(0, k - 0.5) * 1.5)
            c = mix(c, GOLD, max(0, 0.32 - r) * 2.4)
            alpha = 232 if r < 0.82 or abs(dx) < 0.94 and abs(dy) < 0.94 else 200
            img.putpixel((x, y), tuple(int(v) for v in c[:3]) + (alpha,))
    for i in range(9):                                                  # 안으로 빨려드는 별
        t = (n / FRAMES + i / 9) % 1
        a, r = i * 2.4 + t * 2.2, (1 - t) * 0.95
        x, y = int((math.cos(a) * r + 1) * S / 2), int((math.sin(a) * r + 1) * S / 2)
        if 0 <= x < S and 0 <= y < S:
            img.putpixel((x, y), (GOLD if i % 3 == 0 else (240, 250, 255)) + (255,))
    return img


def main():
    strip = Image.new("RGBA", (S, S * FRAMES))
    for n in range(FRAMES):
        strip.paste(frame(n), (0, n * S))
    path = J / "textures/item/portal.png"
    strip.save(path)
    write = lambda p, d: p.write_text(json.dumps(d, indent=2), encoding="utf-8", newline="\n")
    write(path.with_suffix(".png.mcmeta"), {"animation": {"frametime": 2, "interpolate": True}})
    write(J / "models/item/portal.json", {"textures": {"0": "jhrpg:item/portal", "particle": "jhrpg:item/portal"}, "elements": [
        {"from": [0, 0, 8], "to": [16, 16, 8], "faces": {f: {"uv": [0, 0, 16, 16], "texture": "#0"} for f in ("north", "south")}}]})
    write(J / "items/portal.json", {"model": {"type": "minecraft:model", "model": "jhrpg:item/portal"}})
    show = Image.new("RGBA", (S * 6 * 4, S * 8), (40, 44, 40, 255))
    for i in range(4):
        show.alpha_composite(frame(i * 4).resize((S * 6, S * 8), Image.NEAREST), (i * S * 6, 0))
    show.save(ROOT / "build/portal_preview.png")
    print("생성 완료: 포탈 소용돌이 -> packs/rpg")


if __name__ == "__main__":
    main()
