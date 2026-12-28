"""바람 활터의 과녁과 깃발 (Archery.java). 고리의 크기는 Archery 의 INNER, MIDDLE 과 같아야 한다.
   python tools/gen_range.py"""
import json, math
from pathlib import Path
from PIL import Image

PACK = Path(__file__).resolve().parent.parent / "packs/rpg/assets/jhrpg"
INNER, MIDDLE = .35, .7


def rnd(*k): return (math.sin(sum(v * q for v, q in zip(k, (12.9898, 78.233, 37.719)))) * 43758.5453) % 1


def shade(c, t): return tuple(max(0, min(255, int(v * t))) for v in c) + (255,)


def save(name, im, elements):
    for p, body in ((f"models/item/range/{name}.json", {"credit": "정현공책RPG", "textures": {"0": f"jhrpg:item/range/{name}", "particle": f"jhrpg:item/range/{name}"}, "elements": elements}),
                    (f"items/range/{name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/range/{name}"}})):
        f = PACK / p; f.parent.mkdir(parents=True, exist_ok=True); f.write_text(json.dumps(body, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="\n")
    f = PACK / f"textures/item/range/{name}.png"; f.parent.mkdir(parents=True, exist_ok=True); im.save(f)


def target():
    """짚을 감아 엮은 둥근 과녁. 바깥은 바다빛, 안은 살구빛, 한가운데는 바람개비 무늬의 붉은 원"""
    n = 32; im = Image.new("RGBA", (64, 64)); px = im.load()
    for v in range(n):
        for u in range(n):
            x, y = (u + .5) / 16 - 1, (v + .5) / 16 - 1; d = math.hypot(x, y); a = math.atan2(y, x)
            grain = .92 + .16 * rnd(u, v, 1) - .1 * (y + x) * .5
            if d <= INNER: c = (250, 206, 92) if d < .12 or math.sin(a * 4 + d * 14) > .62 else (214, 66, 58)
            elif d <= MIDDLE: c = (247, 226, 190)
            else: c = (44, 122, 136)
            if abs(d - INNER) < .035 or abs(d - MIDDLE) < .035: c = (92, 52, 40)
            if d > .93: c = (138, 92, 52)
            px[u, v] = shade(c, grain)
            px[u + 32, v] = shade((196, 158, 92), .8 + .3 * rnd(int(d * 12), int(a * 9), 2))   # 뒷면의 짚
            px[u, v + 32] = shade((126, 82, 48), .8 + .3 * rnd(u // 6, v, 3))                    # 옆면과 말뚝의 나무
    els = []
    for k, (w, h) in enumerate(((16, 6.6), (14.6, 9.2), (12.2, 12.2), (9.2, 14.6), (6.6, 16))):   # 겹친 네모로 둥글게
        x0, y0, t = 8 - w / 2, 8 - h / 2, 1.2 - k * .02
        uv = [x0 / 2, y0 / 2, 8 - x0 / 2, 8 - y0 / 2]
        back = [8 + x0 / 2, y0 / 2, 16 - x0 / 2, 8 - y0 / 2]
        side = {"uv": [0, 8, 1, 8 + h / 2], "texture": "#0"}
        els.append({"from": [x0, y0, 8 - t], "to": [16 - x0, 16 - y0, 8 + t], "faces": {
            "south": {"uv": uv, "texture": "#0"}, "north": {"uv": back, "texture": "#0"}, "east": side, "west": side,
            "up": {"uv": [0, 8, w / 2, 9], "texture": "#0"}, "down": {"uv": [0, 8, w / 2, 9], "texture": "#0"}}})
    pole = {"uv": [1, 8, 1.8, 16], "texture": "#0"}
    els.append({"from": [7.2, -14, 5.6], "to": [8.8, 8, 6.8], "faces": {f: pole for f in ("north", "south", "east", "west")}})
    save("target", im, els)


def pennant():
    """깃대에서 +x 로 뻗는 꼬리깃발"""
    im = Image.new("RGBA", (32, 32)); px = im.load()
    for u in range(32):
        for v in range(32):
            c = (232, 92, 70) if (u // 8) % 2 == 0 else (250, 240, 214)
            px[u, v] = shade((250, 206, 92) if v in (0, 31) else c, 1.04 - .22 * (v / 31) - .1 * rnd(u, v, 5))
    els = []
    for i in range(6):
        h = 7 - i * .95; x = 8 + i * 3.6; y = 8 - h / 2 - (i % 2) * .35
        face = {"uv": [i * 2.6, 0, i * 2.6 + 2.6, 16], "texture": "#0"}
        els.append({"from": [round(x, 2), round(y, 2), 7.7 + (i % 2) * .3], "to": [round(x + 3.7, 2), round(y + h, 2), 8.1 + (i % 2) * .3], "faces": {f: face for f in ("north", "south", "east", "west", "up", "down")}})
    save("pennant", im, els)


if __name__ == "__main__":
    target(); pennant(); print("과녁과 깃발 완료")
