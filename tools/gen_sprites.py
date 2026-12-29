"""Leira PixelFX 에서 내보낸 스프라이트 시트(assets/fx/*.png)를 리소스팩 글꼴로 바꾼다.

사용법 (MNSEVER 폴더에서):  py tools/gen_sprites.py

- 시트의 격자(가로·세로 칸 수)는 프레임 사이 투명 줄로 알아낸다.
- 모든 프레임에 공통인 여백을 잘라 내고, 256px 를 넘으면 줄인다 (글꼴 그림 한 장 상한).
- 이펙트마다 글꼴 jhrpg:fx/<이름> 하나: 프레임 i = 글자 U+E000+i.
- 플러그인이 읽을 프레임 정보는 plugin/src/main/resources/sprites.yml 에 쓴다.
"""
import json
import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "assets/fx"
PACK = ROOT / "packs/rpg/assets/jhrpg"
YML = ROOT / "plugin/src/main/resources/sprites.yml"
MAX = 256          # 글리프 한 장 최대 크기 (클라이언트 글꼴 텍스처 한 장 크기)
ALPHA = 8          # 이보다 옅으면 빈 픽셀로 본다
SHEET_COLS = 16    # 다시 묶을 때 한 줄의 프레임 수
# 비스듬히 본 시점으로 그려진 바닥 그림: 프레임에서 위쪽 top 비율을 잘라 내고 세로로 늘린
# "<이름>-ground" 를 따로 만든다 (stretch=None 이면 정원이 되게 정사각형으로). 게임에서는 땅에 눕혀 깐다.
GROUND = {
    "rune-circle": (0.53, None),
    "danger-zone": (0.40, None),
    "danger-circle-telegraph": (0.50, None),
    "donut-safe-zone": (0.40, None),
    "quicksand": (0.0, None),
    "sword-whirlwind": (0.10, None),
    "zephyr-cyclone-spin": (0.28, None),
    "cone-cleave-telegraph": (0.30, 1.8),     # 오른쪽이 앞(공격 방향)
    "charge-line-telegraph": (0.08, 1.6),
}
# 게임에서 어떻게 세우나 (Sprites.Mode). 적지 않으면 FACING(늘 카메라 정면).
#   UPRIGHT : 땅에 선 그림 — 세운 채 수평으로만 돈다
#   ALONG   : 오른쪽으로 나아가는 옆모습 그림 — 공격 방향으로 눕히고 시전자 눈 쪽으로 기울인다
#   GROUND  : 위에서 본 바닥 그림 — 땅에 붙인다 (-ground 는 자동)
# 보스의 폭발 (tools/gen_effects.py). 이름 = 보스의 id
BOOMS = ["ash_sentinel", "boar_king", "elder_tree", "iron_beetle", "wreck_hermit"]
MODE = {
    **{f"boom-{n}": "UPRIGHT" for n in BOOMS},
    **{n: "UPRIGHT" for n in ["healing-bloom", "ice-crystal", "ice-spikes", "icicle-fall", "lava-vent", "spike-trap",
                              "rune-trap", "cross-rift-telegraph", "holy-cross-judgement", "sword-blade-storm",
                              "orbiting-spirit-blades", "cooking-pot-success", "quest-marker", "enchant-item-glow"]},
    **{n: "ALONG" for n in ["arrow-shot", "fireball", "fireball-throw", "plasma-shot", "ice-lance-throw", "fire-breath",
                            "dash-strike", "sword-energy-wave", "sword-earth-splitter", "sword-frost-plunge",
                            "frost-glacier-slash", "sword-slash", "sword-flame-blade", "flame-searing-slash"]},
}
# 게임에서 아직 쓰지 않아 팩에 넣지 않는 그림 (팩은 깃허브 API 한도인 40MB 를 넘으면 올라가지 않는다). 쓰려면 여기서 이름을 지우고 다시 돌린다
UNUSED = {
    "boss-bar-ornate", "boss-bar-phases", "button-prompt-pulse", "charge-line-telegraph-ground",
    "charge-line-telegraph", "cone-cleave-telegraph-ground", "cone-cleave-telegraph", "cooking-pot-success",
    "crit-star-number", "cross-rift-telegraph", "danger-circle-telegraph-ground", "danger-circle-telegraph",
    "danger-zone", "donut-safe-zone-ground", "donut-safe-zone", "fire-breath", "fireball-throw", "fireball",
    "frost-glacier-slash", "ice-crystal", "icicle-fall", "lucky-clover", "merge-three-gems", "merge-tier-up",
    "merge-two-potions", "merge-two-swords", "miss-whiff", "mob-bar-mini", "orbiting-spirit-blades",
    "plasma-shot", "quest-marker", "quicksand-ground", "quicksand", "rune-circle", "runestone-orbit",
    "segmented-shield-bar", "sword-combo", "sword-slash", "sword-whirlwind",
}
# 프레임끼리 붙어 있어 칸 경계가 투명하지 않은 시트: (가로 칸, 세로 칸) 을 직접 적는다
GRID = {
    **{f"boom-{n}": (7, 2 if n == "wreck_hermit" else 4) for n in BOOMS},
    "holy-cross-judgement": (9, 8),
    "frost-glacier-slash": (8, 10),
    "void-rift-slash": (8, 8),
    "segmented-shield-bar": (7, 19),
}


def empty_line(px, fixed, length, vertical):
    for i in range(0, length, 2):
        if (px[fixed, i] if vertical else px[i, fixed])[3] > ALPHA:
            return False
    return True


def grid(im):
    """프레임 칸 수: 칸 경계가 모두 투명한 가장 큰 분할"""
    w, h = im.size
    px = im.load()

    def best(length, other, vertical):
        found = 1
        for k in range(2, length // 16 + 1):
            if length % k:
                continue
            step = length // k
            if all(empty_line(px, i * step, other, vertical) and empty_line(px, i * step - 1, other, vertical)
                   for i in range(1, k)):
                found = k
        return found

    return best(w, h, True), best(h, w, False)


def convert(path):
    im = Image.open(path).convert("RGBA")
    cols, rows = GRID.get(path.stem.lower()) or grid(im)
    cw, ch = im.width // cols, im.height // rows
    frames = [im.crop((c * cw, r * ch, (c + 1) * cw, (r + 1) * ch)) for r in range(rows) for c in range(cols)]
    while frames and frames[-1].getchannel("A").point(lambda a: 255 if a > ALPHA else 0).getbbox() is None:
        frames.pop()  # 격자를 채우려고 남은 빈 칸
    # 모든 프레임에 공통인 여백 자르기 (위치가 흔들리지 않게 같은 상자로)
    box = None
    for f in frames:
        b = f.getchannel("A").point(lambda a: 255 if a > ALPHA else 0).getbbox()
        if b:
            box = b if box is None else (min(box[0], b[0]), min(box[1], b[1]), max(box[2], b[2]), max(box[3], b[3]))
    boom = path.stem.removeprefix("boom-") in BOOMS
    if boom: box = (min(box[0], cw - box[2]), box[1], cw - min(box[0], cw - box[2]), box[3])  # 터지는 자리가 그림 한가운데에 오게
    frames = [f.crop(box) for f in frames]
    if boom:  # 글꼴은 오른쪽 빈칸을 폭에서 빼서 장마다 가운데가 달라진다. 보이지 않는 점으로 폭을 붙잡는다
        for f in frames:
            if f.getpixel((f.width - 1, 0))[3] == 0: f.putpixel((f.width - 1, 0), (0, 0, 0, 1))
    fw, fh = frames[0].size
    if max(fw, fh) > MAX:
        s = MAX / max(fw, fh)
        fw, fh = max(1, int(fw * s)), max(1, int(fh * s))
        frames = [f.resize((fw, fh), Image.LANCZOS) for f in frames]

    name = path.stem.lower()
    out = [write(name, frames)]
    if name in GROUND:
        frac, stretch = GROUND[name]
        top = int(fh * frac)
        gh = fw if stretch is None else max(1, round((fh - top) * stretch))
        if gh > MAX:  # 늘린 뒤에도 글리프 한 장 크기를 넘지 않게
            gw, gh = max(1, fw * MAX // gh), MAX
        else:
            gw = fw
        out.append(write(name + "-ground", [f.crop((0, top, fw, fh)).resize((gw, gh), Image.NEAREST) for f in frames]))
    print(f"  {name:22s} 격자 {cols}x{rows} -> 프레임 {len(frames)}개, {fw}x{fh}px")
    return out


def write(name, frames):
    """프레임들을 한 장으로 묶고 글꼴 jhrpg:fx/<name> 을 만든다"""
    if name in UNUSED:
        for old in (PACK / f"textures/font/fx/{name}.png", PACK / f"font/fx/{name}.json"): old.unlink(missing_ok=True)
        return None
    fw, fh = frames[0].size
    n = len(frames)
    sc = min(SHEET_COLS, n)
    sr = math.ceil(n / sc)
    sheet = Image.new("RGBA", (sc * fw, sr * fh))
    for i, f in enumerate(frames):
        sheet.paste(f, ((i % sc) * fw, (i // sc) * fh))
    (PACK / "textures/font/fx").mkdir(parents=True, exist_ok=True)
    (PACK / "font/fx").mkdir(parents=True, exist_ok=True)
    sheet.save(PACK / f"textures/font/fx/{name}.png", optimize=True)
    chars = ["".join(chr(0xE000 + r * sc + c) if r * sc + c < n else "\u0000" for c in range(sc)) for r in range(sr)]
    # height = 그림 높이 그대로(글꼴 1px = 그림 1px). ascent 도 같게 두면 그림 아래쪽이 글줄 바닥에 맞는다.
    font = {"providers": [{"type": "bitmap", "file": f"jhrpg:font/fx/{name}.png",
                           "height": fh, "ascent": fh, "chars": chars}]}
    (PACK / f"font/fx/{name}.json").write_text(json.dumps(font, ensure_ascii=True, indent=1), encoding="utf-8")
    return name, n, fw, fh


def main():
    lines = ["# tools/gen_sprites.py 가 만든다. 직접 고치지 말 것.",
             "# 이펙트 이름: 프레임 수, 프레임 크기(px), 세우는 방식(Sprites.Mode)"]
    for p in sorted(SRC.glob("*.png")):
        for name, n, w, h in filter(None, convert(p)):
            mode = "GROUND" if name.endswith("-ground") else MODE.get(name, "FACING")
            lines.append(f"{name}: {{frames: {n}, width: {w}, height: {h}, mode: {mode}}}")
    YML.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"완료: {YML.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
