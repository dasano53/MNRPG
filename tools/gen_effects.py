"""Effekseer 로 폭발과 활의 발사체를 그린다. 그림과 프로젝트를 모두 여기서 만들고 예제는 쓰지 않는다.

  EFFEKSEER=<녹화기 폴더> python -X utf8 tools/gen_effects.py [이름 ...]

나오는 것
  assets/fx/boom-<이름>.png    보스의 폭발. 이어서 gen_sprites.py 를 돌린다 (Sprites 가 원래 색 그대로 띄운다)
  assets/shots/<이름>.png      활의 발사체. 이어서 gen_shapes.py 를 돌린다 (Shapes 가 3색을 입힌다)
      <이름>     옆모습, 위쪽이 앞    <이름>eye  쏜 사람이 보는 뒷모습    <이름>pop  맞아서 터지는 모습

녹화기는 Effekseer 1.80.8 의 Tool/bin 을 복사한 폴더에서 Effekseer.dll 을 tools/effekseer/Host.cs 로 바꿔 컴파일한 것이다.
게임을 돌리거나 팩을 만들 때는 필요 없다. 그림을 고칠 때만 쓴다.
"""
import math
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
FX, SHOTS = ROOT / "assets/fx", ROOT / "assets/shots"
W = Path(tempfile.gettempdir()) / "jhrpg_effects"


# ───────────── 재료 그림 ─────────────
def noise(n, base, seed):
    r = np.random.default_rng(seed)
    out, amp, tot = np.zeros((n, n)), 1, 0
    for o in range(4):
        k = base * 2 ** o
        g = np.pad(r.random((k, k)), ((0, 1), (0, 1)), mode="wrap")
        out += np.asarray(Image.fromarray((g * 255).astype("uint8")).resize((n, n), Image.BICUBIC)) / 255 * amp
        tot += amp
        amp *= .55
    out /= tot
    return (out - out.min()) / np.ptp(out)


def grid(n):
    c = (np.arange(n) + .5) / n * 2 - 1
    x, y = np.meshgrid(c, -c)
    return x, y, np.hypot(x, y)


def save(name, light, a):
    light = np.broadcast_to(light, a.shape)
    Image.fromarray((np.clip(np.dstack([light] * 3 + [a]), 0, 1) * 255).astype("uint8")).save(W / f"Texture/{name}.png")


def poly(name, *layers, n=128):
    """(밝기, 다각형) 을 차례로 덮는다"""
    im = Image.new("LA", (n * 4, n * 4))
    d = ImageDraw.Draw(im)
    for light, pts in layers:
        d.polygon([((x + 1) / 2 * n * 4, (1 - y) / 2 * n * 4) for x, y in pts], fill=(round(light * 255), 255))
    v = np.asarray(im.resize((n, n), Image.BOX)).astype(float) / 255
    save(name, v[..., 0] / np.maximum(v[..., 1], 1e-3), v[..., 1])


def spokes(n, out, into, turn=0):
    return [(math.sin(math.radians(turn + 180 / n * i)) * (out if i % 2 == 0 else into), math.cos(math.radians(turn + 180 / n * i)) * (out if i % 2 == 0 else into)) for i in range(n * 2)]


def textures():
    (W / "Texture").mkdir(parents=True, exist_ok=True)
    # 뭉게구름: 4x4 칸 연속 그림. 가장자리부터 뜯기고 속이 비어 간다
    c, sheet = 128, np.zeros((512, 512, 4))
    x, y, r = grid(c)
    nz, n2 = noise(c, 4, 3), noise(c, 3, 9)
    for i in range(16):
        t = i / 15
        body = np.clip((.92 - r + (nz - .5) * .55) / .10, 0, 1) * np.clip((n2 * .75 + (1 - r) * .55 - t * 1.25 + .12) / .08, 0, 1)
        light = .34 + .66 * np.floor(np.clip(.62 + .5 * (nz - .4) + .28 * y - .12 * x, 0, 1) * 5) / 4.4
        cy, cx = i // 4 * c, i % 4 * c
        sheet[cy:cy + c, cx:cx + c] = np.dstack([light] * 3 + [body])
    Image.fromarray((np.clip(sheet, 0, 1) * 255).astype("uint8")).save(W / "Texture/puff.png")
    x, y, r = grid(256)
    k = np.abs((np.degrees(np.arctan2(y, x)) / 36 % 1) - .5) * 2
    save("flash", 1, np.clip((.22 + .75 * k ** 4) - r, 0, .25) * 4)
    x, y, r = grid(128)
    a = np.arctan2(y, x)
    save("spark", 1, (np.maximum(abs(x), abs(y)) < .8).astype(float))
    save("dot", np.where(r < .5, 1, .62), (r < .85).astype(float))
    save("ring", np.where(r < .82, 1, .6), ((r > .66) & (r < .95)).astype(float))
    save("bubble", np.where((x + .35) ** 2 + (y - .35) ** 2 < .05, 1, np.where(r > .7, .55, .3)), (r < .92).astype(float))
    for arms, name in ((2, "swirl"), (3, "vortex")):
        s = (a * arms / (2 * math.pi) + r * 1.1) % 1
        save(name, np.where(r < .26, 1, np.where(s < .22, 1, .6)), (((s < .5) & (r < .95 - .3 * s)) | (r < .26)).astype(float))
    moon = lambda dy, r0, r1: (np.hypot(x, y + .55) < r0) & (np.hypot(x, y + .55 + dy) > r1)
    save("crescent", np.where(moon(.22, 1.42, 1.38), 1, .6), moon(.42, 1.42, 1.36).astype(float) * (y > -.6))
    poly("dart", (.35, [(0, 1), (.3, .1), (0, -.9), (-.3, .1)]), (.65, [(0, .8), (.2, .1), (0, -.7), (-.2, .1)]), (1, [(0, .95), (.1, .1), (0, -.4), (-.1, .1)]))
    poly("tip", (.4, [(0, 1), (.62, -.55), (.2, -.3), (0, -.95), (-.2, -.3), (-.62, -.55)]), (.7, [(0, .9), (.42, -.35), (0, -.2), (-.42, -.35)]), (1, [(0, .95), (.16, -.1), (-.16, -.1)]))
    poly("glint", (.6, spokes(4, 1, .2)), (1, spokes(4, .7, .15)))
    poly("star", (.4, spokes(5, 1, .46)), (.7, spokes(5, .8, .36)), (1, spokes(5, .52, .22)))
    poly("leaf", (.45, [(0, 1), (.42, .25), (.3, -.45), (0, -1), (-.3, -.45), (-.42, .25)]), (.9, [(0, .7), (.2, .2), (0, -.6)]))
    poly("seed", (.35, [(0, 1), (.5, .3), (.45, -.45), (0, -.9), (-.45, -.45), (-.5, .3)]), (.68, [(0, .8), (.32, .25), (.26, -.4), (0, -.7), (-.3, -.3), (-.34, .25)]), (1, [(-.08, .6), (.06, .2), (-.12, -.3), (-.22, .1)]))
    poly("zig", (1, [(.1, 1), (-.42, .1), (-.02, .1), (-.3, -1), (.45, .28), (.05, .28), (.42, 1)]))
    poly("ray", (.35, [(0, 1), (.2, .55), (.07, -1), (-.07, -1), (-.2, .55)]), (1, [(0, .95), (.09, .5), (.02, -.8), (-.02, -.8), (-.09, .5)]))
    poly("rock", (.42, [(-.7, -.5), (-.5, .55), (.1, .85), (.75, .35), (.6, -.6), (-.1, -.85)]), (.75, [(-.5, -.1), (-.38, .45), (.1, .7), (.45, .3), (.1, 0)]), (1, [(-.35, .3), (.08, .62), (.2, .4)]))
    poly("splint", (.5, [(-.16, -1), (.2, -.8), (.24, .7), (0, 1), (-.2, .6)]), (.95, [(-.05, -.8), (.06, -.7), (.05, .7), (-.08, .5)]))
    poly("shard", (.45, [(0, 1), (.32, -.2), (.1, -1), (-.28, -.4)]), (1, [(0, .85), (.04, -.7), (-.2, -.35)]))


# ───────────── Effekseer 프로젝트 ─────────────
def rng(lo, hi): return f"<Center>{(lo + hi) / 2:g}</Center><Max>{hi:g}</Max><Min>{lo:g}</Min>"
def vec(b): return "".join(f"<{k}>{rng(*b[i])}</{k}>" for i, k in enumerate("XYZ"))
def col(c): return "".join(f"<{k}>{rng(c[i], c[i])}</{k}>" for i, k in enumerate("RGBA"))
def gray(v, a=255): return (v, v, v, a)


def node(name, tex, n, life, at=(0, 0), every=.01, blend=1, loc="", scale=((1, 1), (1, 1)), speed=(0, 0), c0=gray(255), c1=None, fade=0, rot="", flip=0, bill=0, wide=1):
    uv = f"<UV>2</UV><UVAnimation><Size><X>128</X><Y>128</Y></Size><FrameLength><Value>{flip}</Value></FrameLength><FrameCountX>4</FrameCountX><FrameCountY>4</FrameCountY><LoopType>0</LoopType></UVAnimation>" if flip else ""
    fd = f"<FadeOutType>1</FadeOutType><FadeOut><Frame>{fade}</Frame></FadeOut>" if fade else ""
    sc = lambda s: vec([(s[0] * wide, s[1] * wide), s, s])
    return f"""<Node><Name>{name}</Name>
<CommonValues><MaxGeneration><Value>{n}</Value></MaxGeneration><Life>{rng(*life)}</Life><GenerationTime>{rng(every, every)}</GenerationTime><GenerationTimeOffset>{rng(*at)}</GenerationTimeOffset></CommonValues>
{loc}{rot}
<ScalingValues><Type>2</Type><Easing><Start>{sc(scale[0])}</Start><End>{sc(scale[1])}</End><StartSpeed>{speed[0]}</StartSpeed><EndSpeed>{speed[1]}</EndSpeed></Easing></ScalingValues>
<RendererCommonValues><ColorTexture>Texture/{tex}.png</ColorTexture><AlphaBlend>{blend}</AlphaBlend><Filter>0</Filter>{uv}{fd}</RendererCommonValues>
<DrawingValues><Type>2</Type><Sprite><Billboard>{bill}</Billboard><ColorAll>2</ColorAll><ColorAll_Easing><Start>{col(c0)}</Start><End>{col(c1 or c0)}</End><StartSpeed>0</StartSpeed><EndSpeed>0</EndSpeed></ColorAll_Easing></Sprite></DrawingValues>
<Children/></Node>"""


def spread(w, lo, hi, sp=30): return f"<LocationValues><Type>2</Type><Easing><Start>{vec([(-.4, .4)] * 3)}</Start><End>{vec([(-w, w), (lo, hi), (-w, w)])}</End><StartSpeed>{sp}</StartSpeed><EndSpeed>-20</EndSpeed></Easing></LocationValues>"
def move(at, v, g=0): return f"<LocationValues><Type>1</Type><PVA><Location>{vec(at)}</Location><Velocity>{vec(v)}</Velocity><Acceleration>{vec([(0, 0), (g, g), (0, 0)])}</Acceleration></PVA></LocationValues>"
def fly(v, up, g): return move([(0, 0)] * 3, [(-v, v), up, (-v, v)], g)
def spin(lo, hi, turn=360): return f"<RotationValues><Type>1</Type><PVA><Rotation>{vec([(0, 0), (0, 0), (0, turn)])}</Rotation><Velocity>{vec([(0, 0), (0, 0), (lo, hi)])}</Velocity></PVA></RotationValues>"


def record(name, nodes, frames, step, size, dist, angle, up, skip=1, cols=8):
    """프로젝트를 쓰고 녹화해 투명한 프레임들을 돌려준다"""
    (W / f"{name}.efkproj").write_text(f"""<?xml version="1.0" encoding="utf-8"?>
<EffekseerProject><Root><Name>Root</Name><Children>{''.join(nodes)}</Children></Root><ToolVersion>1.43</ToolVersion><Version>3</Version><StartFrame>0</StartFrame><EndFrame>300</EndFrame><IsLoop>True</IsLoop></EffekseerProject>""", encoding="utf-8")
    host = Path(os.environ["EFFEKSEER"]) / "Effekseer.exe"
    out = subprocess.run([host, f"{name}.efkproj", name, *map(str, (frames, step, size, dist, angle, up, skip, cols))], cwd=W, capture_output=True, text=True, timeout=40)
    if not out.stdout.strip().endswith("ok"): raise SystemExit(f"{name}: 녹화하지 못함 {out.returncode} {out.stdout}")
    b, w = (np.asarray(Image.open(W / f"{name}_{k}.png").convert("RGB")).astype(float) for k in (0, 255))
    a = np.maximum(np.clip(1 - (w - b).mean(2) / 255, 0, 1), b.max(2) / 255)
    rgb = np.where(a[..., None] > 0, b / np.maximum(a[..., None], 1e-3), 0)
    im = np.dstack([np.clip(rgb, 0, 255), a * 255]).round().astype("uint8")
    return [im[i // cols * size:(i // cols + 1) * size, i % cols * size:(i % cols + 1) * size] for i in range(frames)]


# ───────────── 보스의 폭발 ─────────────
def smoke(c0, c1, n=16, w=3.2, top=5.6, at=8): return node("smoke", "puff", n, (50, 72), at=(at, at), every=.5, loc=spread(w, .6, top), scale=((1.4, 2.0), (3.0, 4.4)), speed=(20, 0), c0=(*c0, 255), c1=(*c1, 220), flip=4, rot=spin(-.6, .6), bill=3)
def fire(c0, c1, n=18, w=3.2, lo=.3, hi=4.8, life=(32, 46), size=(3.0, 4.2)): return node("fire", "puff", n, life, every=.35, loc=spread(w, lo, hi), scale=((1.4, 2.0), size), speed=(30, -10), c0=(*c0, 255), c1=(*c1, 255), flip=3 if life[0] > 25 else 2, rot=spin(-.6, .6), bill=3)
def flash(c0, c1, big=12): return node("flash", "flash", 1, (10, 10), blend=2, loc=move([(0, 0), (1.5, 1.5), (0, 0)], [(0, 0)] * 3), scale=((4, 4), (big, big)), speed=(30, -20), c0=(*c0, 255), c1=(*c1, 0))
def bits(tex, n, c0, c1, v=.19, up=(.10, .34), g=-.0075, size=(.5, .9), life=(30, 58)): return node(tex, tex, n, life, loc=fly(v, up, g), scale=((size[0], size[1]), (size[0] * .6, size[1] * .7)), c0=(*c0, 255), c1=(*c1, 255), rot=spin(-9, 9), bill=3)


BOOMS = {
    # 잿빛 파수꾼: 속만 붉은 잿더미가 부풀었다 흩어진다
    "ash_sentinel": lambda: [smoke((132, 124, 122), (70, 66, 72), 22, 3.4, 5.4, 3), fire((255, 140, 50), (120, 40, 30), 12, 2.6), fire((255, 226, 150), (240, 96, 30), 7, 1.4, .5, 2.6, (20, 28), (2.0, 2.8)), flash((255, 220, 170), (255, 120, 50), 10), bits("spark", 44, (255, 190, 90), (200, 50, 20), size=(.3, .5))],
    # 쿠르간: 낮고 넓은 흙먼지와 튀는 바위
    "boar_king": lambda: [smoke((176, 142, 96), (112, 88, 66), 22, 4.4, 3.4, 2), fire((206, 170, 112), (130, 100, 70), 14, 3.8, .2, 2.6), flash((255, 244, 206), (210, 170, 110), 9), bits("rock", 26, (188, 160, 126), (120, 98, 80), .17, (.16, .38), -.0095, (.8, 1.5)), bits("rock", 20, (150, 170, 96), (92, 104, 62), .22, (.10, .30), -.0095, (.4, .7))],
    # 도르벨: 잎과 나뭇조각이 치솟는다
    "elder_tree": lambda: [smoke((104, 128, 74), (62, 74, 56), 14, 3.4, 4.6, 5), fire((176, 214, 96), (74, 116, 54), 14, 3.0, .3, 4.2), fire((250, 255, 190), (170, 220, 90), 7, 1.6, .5, 2.8, (20, 28), (2.0, 2.8)), flash((250, 255, 214), (150, 220, 90), 10), bits("splint", 22, (190, 138, 84), (112, 78, 52), .17, (.16, .36), -.0085, (.9, 1.6)), bits("leaf", 34, (170, 226, 88), (240, 150, 178), .15, (.10, .30), -.0045, (.5, .9), (40, 72))],
    # 카르둔: 희푸른 섬광과 쇳조각, 쏟아지는 불똥
    "iron_beetle": lambda: [smoke((78, 80, 92), (44, 46, 58), 16, 3.0, 5.0, 6), fire((255, 176, 70), (150, 52, 26), 9, 2.4), fire((244, 250, 255), (150, 190, 240), 8, 1.6, .5, 2.8, (18, 26), (2.0, 2.8)), flash((244, 250, 255), (130, 180, 255), 15), bits("shard", 24, (206, 218, 234), (120, 130, 150), .22, (.14, .38), -.0085, (.9, 1.5)), bits("spark", 66, (255, 240, 170), (255, 120, 24), .25, (.06, .38), -.0085, (.24, .42))],
    # 무르간의 포탄: 작고 둥근 불덩이. 한꺼번에 여럿 터지므로 장수가 적다
    "wreck_hermit": lambda: [smoke((92, 80, 78), (52, 54, 66), 10, 2.4, 4.6, 8), fire((255, 168, 36), (186, 34, 14), 15), fire((255, 250, 176), (255, 150, 20), 10, 2.0, .6, 3.4, (22, 32), (2.6, 3.4)), flash((255, 252, 226), (255, 190, 80)), bits("spark", 24, (255, 240, 160), (255, 92, 18), size=(.34, .52))],
}


def boom(name):
    small = name == "wreck_hermit"
    size, ground, n = (64, 42, 14) if small else (128, 83, 28)   # ground: 이 줄 아래는 땅속이라 자른다
    fr = record("boom-" + name, BOOMS[name](), n, 5 if small else 3, 256, 13, 12, 1.9, cols=7)
    out = Image.new("RGBA", (size * 7, ground * (n // 7)))
    for i, f in enumerate(fr): out.paste(Image.fromarray(f).resize((size, size), Image.NEAREST).crop((0, 0, size, ground)), (i % 7 * size, i // 7 * ground))
    out.save(FX / f"boom-{name}.png", optimize=True)


# ───────────── 활의 발사체 ─────────────
PERIOD = 32   # 되풀이하는 길이(프레임). 8장을 4프레임마다 찍는다


def aim(p, end):
    """(옆, 앞, 깊이) 를 카메라가 보는 자리로. end: 뒤에서 본 모습"""
    x, y, z = p
    return [x, z, y] if end else [x, y, z]


def still(tex, size, y=0, light=255, end=False, turn=0, wide=1):
    """머리에 붙박인 그림. turn: 한 프레임에 도는 각도"""
    return node(tex, tex, 1, (900, 900), loc=move([(v, v) for v in aim((0, y, 0), end)], [(0, 0)] * 3), scale=((size, size), (size, size)), c0=gray(light), rot=spin(turn, turn, 0) if turn else "", wide=wide)


def trail(tex, every, life, size, spread_=.5, y=0, back=.16, c=(230, 90), end=False, turn=5, puff=0):
    """뒤로 흘러나오며 작아지는 알갱이"""
    at = aim(((-spread_, spread_), (y - .3, y + .3), (-spread_, spread_)), end)
    v = aim(((-.012, .012), (-back * 1.2, -back * .8), (-.012, .012)), end)
    return node("trail", tex, 400, life, every=every, loc=move(at, v), scale=((size * .8, size * 1.2), (size * .15, size * .3)), c0=gray(c[0]), c1=gray(c[1]), rot=spin(-turn, turn), flip=puff, bill=3)


def helix(tex, r, size, arms=1, y=0, back=.17, life=40, c=(255, 100), end=False, steps=16):
    """몸통을 감으며 뒤로 풀리는 띠. 자리마다 시간차를 두고 뿜는다"""
    out = []
    for k in range(steps):
        for m in range(arms):
            a = 2 * math.pi * (k / steps + m / arms)
            at = aim((r * math.cos(a), y, r * math.sin(a)), end)
            v = aim((0, -back, 0), end)
            out.append(node("helix", tex, 60, (life, life), at=(PERIOD * k / steps,) * 2, every=PERIOD, loc=move([(q, q) for q in at], [(q, q) for q in v]), scale=((size, size), (size * .3, size * .3)), c0=gray(c[0]), c1=gray(c[1]), bill=3))
    return out


# 이름: (옆, 뒤, 터짐에서 흩어지는 조각). 뒤나 터짐이 없으면 None
SHOTS_DEF = {
    # 평타: 가느다란 바람 촉과 한 가닥 소용돌이
    "dart": (lambda: helix("dot", 1.0, .75, 1, 2.4) + [trail("dot", 3, (30, 44), .5, .25, 1.5), still("dart", 2.6, 2.4)],
             lambda: helix("dot", 1.9, .9, 1, 0, end=True) + [still("swirl", 2.2, end=True, turn=-11.25)], "dart"),
    # 일제 사격: 초승달 칼바람
    "moonblade": (lambda: [trail("dot", 2, (22, 34), .55, 3, 1, .13), still("crescent", 4.6, 1.2)],
                  lambda: [trail("dot", 3, (20, 30), .5, 2.6, end=True), still("crescent", 4.2, 1.2, end=True), still("glint", 1.8, end=True)], "crescent"),
    # 관통 사격: 두 가닥으로 감긴 큰 나선 촉
    "drillwind": (lambda: helix("dot", 2.5, 1.35, 2, 2.2, .2, 36) + [trail("dot", 2, (26, 40), .7, .4, 1.4, .2), still("tip", 3.0, 2.3)],
                  lambda: helix("dot", 3.4, 1.2, 2, 0, end=True) + [still("vortex", 3.4, end=True, turn=-11.25)], "tip"),
    # 돌개바람 도약: 잎을 문 바람 덩어리
    "galeball": (lambda: [trail("leaf", 5, (28, 40), 1.1, 1.6, .6, .15), still("vortex", 3.4, 1.2, 190, turn=11.25), still("swirl", 2.0, 1.2, turn=-22.5)] + helix("leaf", 2.8, 1.0, 1, 1.0, .1, 26),
                 lambda: helix("leaf", 3.3, 1.1, 2, end=True) + [still("vortex", 3.6, 0, 190, True, 11.25), still("swirl", 2.0, end=True, turn=-22.5)], None),
    # 화살비: 반짝이는 빛 조각
    "glint": (lambda: [trail("glint", 5, (30, 44), .9, .7, 1.6, .17, (255, 120)), trail("spark", 3, (30, 44), .3, .3, 1.6, .19, (170, 80)), still("ray", 3.6, 1.0), still("glint", 2.2, 2.6)],
              lambda: [trail("spark", 4, (22, 34), .5, 1.2, end=True), still("glint", 3.4, end=True, turn=11.25)], "glint"),
    # 폭풍의 눈: 번개를 품은 먹구름
    "stormball": (lambda: [trail("puff", 3, (28, 40), 2.0, 1.0, .4, .13, (150, 80), puff=2), still("dot", 2.2, 1.6, 120), still("zig", 1.6, 1.6, turn=45)] + helix("zig", 2.4, .9, 1, 1.6, .06, 14, (255, 220)),
                  lambda: [trail("puff", 3, (26, 38), 2.4, 1.8, end=True, c=(150, 80), puff=2), still("dot", 2.2, 0, 120, True), still("zig", 1.8, end=True, turn=45)], None),
    # 유성 사격: 도는 별과 별가루
    "shootingstar": (lambda: [trail("star", 6, (32, 46), 1.1, 1.0, 1.0, .16, (255, 110)), trail("spark", 2, (28, 44), .34, 1.1, 1.2, .18, (220, 90)), trail("dot", 2, (22, 34), 1.2, .5, 1.6, .17, (150, 70)), still("star", 2.8, 2.0, turn=9)],
                     None, "star"),
    # 올가미 덫: 덩굴을 끄는 씨앗
    "vineseed": (lambda: helix("leaf", 1.5, 1.2, 2, 1.8, .16, 40, (255, 150), steps=8) + helix("dot", .9, .5, 1, 1.6, .17, 42, (200, 120)) + [still("seed", 2.2, 2.4)],
                 lambda: helix("leaf", 2.8, 1.3, 2, 0, c=(255, 150), end=True, steps=8) + [still("seed", 2.2, end=True, turn=11.25)], None),
    # 독화살: 거품이 이는 독 방울
    "toxin": (lambda: [trail("bubble", 3, (30, 46), 1.2, 1.1, .8, .13, (255, 170), turn=0), trail("dot", 2, (22, 34), 1.1, .5, 1.4, .15, (150, 90)), still("bubble", 2.4, 2.0), still("dart", 1.4, 3.6, 170)],
              lambda: [trail("bubble", 3, (22, 36), 1.3, 2.2, end=True, c=(255, 170), turn=0), still("bubble", 2.8, end=True)], None),
    # 별빛 폭격: 하늘에서 꽂히는 빛줄기와 뒤에 남는 고리
    "starbeam": (lambda: [node("rings", "ring", 60, (36, 36), every=8, loc=move([(0, 0), (1.5, 1.5), (0, 0)], [(0, 0), (-.15, -.15), (0, 0)]), scale=((.7, .7), (1.7, 1.7)), c0=gray(230), c1=gray(90), wide=1.4), trail("spark", 3, (28, 40), .36, .8, 1.6, .18), still("ray", 4.8, 0), still("glint", 1.5, 3.0, turn=11.25)],
                 None, "ray"),
}


def tones(f, n):
    """프레임을 n 칸의 어두움·중간·밝음으로"""
    k = f.shape[0] // n
    v = f.astype(float).reshape(n, k, n, k, 4)
    a = v[..., 3].mean((1, 3)) / 255
    light = (v[..., :3].mean(4) * v[..., 3]).sum((1, 3)) / np.maximum(v[..., 3].sum((1, 3)), 1)
    t = np.where(a < .4, 0, np.where(light > 196, 3, np.where(light > 112, 2, 1)))
    return Image.fromarray(np.dstack([np.array([0, 90, 170, 255], "uint8")[t], np.where(t > 0, 255, 0).astype("uint8")]), "LA")


still_flash = node("flash", "flash", 1, (7, 7), scale=((3, 3), (5, 5)), c0=gray(255), c1=gray(200))


def shot(name):
    side, end, piece = SHOTS_DEF[name]
    todo = [(name, side(), 4, 64)]
    if end: todo.append((name + "eye", end(), 4, 64))
    if piece:
        # 조각이 사방으로 튀는 것이 주인공이다. 가운데 섬광은 짧게
        burst = [node("piece", piece, 9, (22, 26), loc=f"<LocationValues><Type>2</Type><Easing><Start>{vec([(-.6, .6)] * 3)}</Start><End>{vec([(-4.6, 4.6), (-4.6, 4.6), (0, 0)])}</End><StartSpeed>30</StartSpeed><EndSpeed>-20</EndSpeed></Easing></LocationValues>", scale=((1.7, 2.3), (.5, .9)), c0=gray(255), c1=gray(120), rot=spin(-8, 8), bill=3),
                 node("spark", "spark", 16, (18, 26), loc=fly(.24, (-.24, .24), 0), scale=((.4, .6), (.2, .3)), c0=gray(220), c1=gray(90), bill=3), still_flash]
        todo.append((name + "pop", burst, 3, 48))
    for id_, nodes, step, n in todo:
        fr = record(id_, nodes, 8, step, 192, 8.5, 0, 0, 1 if id_.endswith("pop") else PERIOD * 3)
        out = Image.new("LA", (n * 8, n))
        for i, f in enumerate(fr): out.paste(tones(f, n), (i * n, 0))
        out.save(SHOTS / f"{id_}.png", optimize=True)


if __name__ == "__main__":
    SHOTS.mkdir(exist_ok=True)
    textures()
    want = sys.argv[1:] or [*BOOMS, *SHOTS_DEF]
    with ThreadPoolExecutor(4) as pool:   # 녹화기는 하나씩 따로 떠서 함께 돌아도 된다
        for q in pool.map(lambda q: (boom if q in BOOMS else shot)(q) or q, want): print(q, flush=True)
