"""귀한 전리품의 빛기둥을 packs/rpg 에 생성한다 (Loot.java). 흰 그림이고 색은 custom_model_data 의 색으로 물들인다.

사용법 (MNSEVER 폴더에서):  python tools/gen_loot.py
"""
import math
from PIL import Image

from gen_gui import J, write_json

W, H = 16, 64

if __name__ == "__main__":
    im = Image.new("RGBA", (W, H))
    for x in range(W):
        for y in range(H):
            up = 1 - (y + 0.5) / H                                       # 0 바닥 ~ 1 꼭대기
            d = abs(x + 0.5 - W / 2) / (W / 2)
            core = max(0, 1 - d / (0.34 - 0.16 * up)) ** 0.6             # 위로 갈수록 가는 심
            halo = max(0, 1 - d) ** 2 * 0.45
            foot = max(0, 1 - up * 9) * max(0, 1 - d) * 0.6              # 바닥에 번진 빛
            a = min(1, (core * 0.75 + halo) * (1 - up) ** 1.15 + foot)
            im.putpixel((x, y), (255, 255, 255, int(235 * a)))
    (J / "textures/item/loot").mkdir(parents=True, exist_ok=True)
    im.save(J / "textures/item/loot/beam.png")
    face = {"uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0}
    write_json(J / "models/item/loot/beam.json", {"textures": {"0": "jhrpg:item/loot/beam", "particle": "jhrpg:item/loot/beam"},
        "elements": [{"from": [2, -16, 8], "to": [14, 32, 8], "shade": False, "faces": {"north": face, "south": face}}]})
    write_json(J / "items/loot/beam.json", {"model": {"type": "minecraft:model", "model": "jhrpg:item/loot/beam", "tints": [{"type": "minecraft:custom_model_data", "index": 0, "default": 0xFFFFFF}]}})
    print("빛기둥 생성")
