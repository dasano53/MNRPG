"""마을 NPC 의 스킨과 입체 소품(모자·배낭·손에 든 연장)을 그린다. 플러그인의 Town.dress 가 마네킹에 입힌다.
출력: packs/rpg/assets/jhrpg/textures/entity/npc/<역할>.png (64x64 플레이어 스킨)
      items/npc/<소품>.json, models/item/npc/<소품>.json, textures/item/npc/<소품>.png
사용법 (tools 폴더에서):  PYTHONIOENCODING=utf8 python -B gen_npc.py     미리보기: build/npc_preview.png

좌표: 스킨 칸. 발바닥 y=0, 머리 y=24~32, 몸 가운데 x=0, +x 는 NPC 의 오른쪽, 앞은 -z.
"""
import json, math
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "packs/rpg/assets/jhrpg"


# ── 색 ── (어두움, 가운데, 밝음)
def ramp(d, m, l): return np.array([d, m, l], float)


R = {
    "tan": ramp((122, 68, 48), (196, 132, 96), (236, 182, 140)), "fair": ramp((168, 104, 88), (236, 188, 160), (255, 224, 200)), "old": ramp((140, 88, 70), (214, 162, 130), (244, 206, 176)),
    "auburn": ramp((44, 16, 14), (112, 48, 28), (178, 92, 44)), "brown": ramp((34, 20, 20), (92, 58, 38), (150, 104, 64)), "black": ramp((14, 13, 22), (40, 38, 54), (84, 84, 108)),
    "lilac": ramp((74, 58, 112), (158, 138, 196), (224, 212, 246)), "blond": ramp((134, 82, 36), (222, 170, 84), (255, 230, 158)), "white": ramp((132, 136, 152), (216, 218, 222), (255, 255, 250)),
    "moss": ramp((24, 40, 26), (66, 98, 48), (128, 156, 78)), "green": ramp((18, 52, 42), (42, 116, 78), (106, 184, 116)), "cream": ramp((142, 116, 92), (222, 204, 170), (252, 244, 220)),
    "leather": ramp((40, 20, 18), (112, 66, 38), (174, 116, 66)), "hide": ramp((62, 38, 26), (150, 102, 60), (208, 164, 106)), "dark": ramp((14, 13, 20), (44, 42, 54), (84, 82, 98)),
    "red": ramp((72, 14, 26), (166, 40, 42), (226, 92, 66)), "navy": ramp((14, 20, 44), (38, 58, 104), (84, 118, 170)), "blue": ramp((22, 52, 84), (56, 112, 152), (128, 186, 206)),
    "purple": ramp((36, 16, 62), (88, 48, 134), (150, 102, 196)), "gold": ramp((110, 58, 20), (218, 156, 50), (255, 234, 142)), "steel": ramp((40, 44, 58), (124, 130, 146), (220, 226, 232)),
    "teal": ramp((14, 56, 66), (42, 128, 132), (124, 204, 190)), "rose": ramp((112, 38, 66), (206, 100, 122), (248, 172, 176)), "straw": ramp((112, 74, 32), (206, 164, 82), (246, 218, 142)),
    "wood": ramp((52, 30, 22), (128, 84, 50), (186, 136, 84)), "wine": ramp((52, 14, 30), (122, 36, 52), (184, 78, 78)), "paper": ramp((170, 140, 98), (236, 216, 172), (255, 248, 222)),
    "glow": ramp((240, 130, 30), (255, 200, 84), (255, 248, 200)), "gem": ramp((20, 88, 150), (64, 190, 226), (214, 255, 255)), "fur": ramp((74, 56, 48), (150, 124, 104), (214, 192, 166)),
}


def tone(name, t):
    c = R[name]; t = min(1, max(0, t)) * 2
    c = c[0] + (c[1] - c[0]) * t if t < 1 else c[1] + (c[2] - c[1]) * (t - 1)
    return tuple(int(round(v)) for v in c)


def noise(*k):
    n = 0
    for v in k: n = (n * 31 + int(v) * 7919 + 17) * 1103515245 & 0x7fffffff; n ^= n >> 13
    return n % 1000 / 999


# ── 스킨 ──
#        이름: (왼쪽 위 칸, 너비, 높이, 깊이, 겉옷 칸)
PARTS = {"head": ((0, 0), 8, 8, 8, (32, 0)), "body": ((16, 16), 8, 12, 4, (16, 32)), "rarm": ((40, 16), 4, 12, 4, (40, 32)), "larm": ((32, 48), 4, 12, 4, (48, 48)),
         "rleg": ((0, 16), 4, 12, 4, (0, 32)), "lleg": ((16, 48), 4, 12, 4, (0, 48))}
SKIP = {".", " "}


def faces(part, outer=False):
    (x, y), w, h, d, o = PARTS[part]
    if outer: x, y = o
    return {"top": (x + d, y, w, d), "bottom": (x + d + w, y, w, d), "right": (x, y + d, d, h), "front": (x + d, y + d, w, h), "left": (x + d + w, y + d, d, h), "back": (x + d + w + d, y + d, w, h)}


class Skin:
    """key: 글자 → (색 이름, 밝기 0~1). 그림은 앞에서 마주 본 모습(글자 왼쪽 = NPC 의 오른쪽)"""

    def __init__(self, key):
        self.key = key; self.im = Image.new("RGBA", (64, 64)); self.px = self.im.load()

    def dot(self, box, face, u, v, ch, salt=0):
        if ch in SKIP: return
        x, y, w, h = box; name, t = self.key[ch]
        t += {"top": .12, "front": 0, "right": -.07, "left": -.07, "back": -.05, "bottom": -.22}[face]
        if face not in ("top", "bottom"):
            t += .07 - .16 * v / h                                                   # 위에서 내려오는 빛
            if h == 12 and u in (0, w - 1) and face in ("front", "back"): t -= .05    # 둥글게
        t += (noise(x + u, y + v, salt) - .5) * .11
        self.px[x + u, y + v] = tone(name, t) + (255,)

    def art(self, part, face, rows, outer=False, at=0):
        """한 면을 글자 그림으로"""
        box = faces(part, outer)[face]
        for v, row in enumerate(rows):
            for u, ch in enumerate(row):
                if u < box[2] and v + at < box[3]: self.dot(box, face, u, v + at, ch)

    def wrap(self, part, col, outer=False, top=None, bottom=None, skip=()):
        """옆 네 면을 줄마다 같은 색으로 두른다"""
        for face, box in faces(part, outer).items():
            if face in skip: continue
            for v in range(box[3]):
                ch = top if face == "top" else bottom if face == "bottom" else col[v] if v < len(col) else "."
                if ch is None: ch = col[0] if face == "top" else col[-1]
                for u in range(box[2]): self.dot(box, face, u, v, ch)

    def both(self, part, *a, **kw):
        for s in "rl": self.wrap(s + part, *a, **kw)

    def save(self, name):
        p = PACK / "textures/entity/npc"; p.mkdir(parents=True, exist_ok=True); self.im.save(p / (name + ".png"))


BASE = {"s": ("skin", .55), "S": ("skin", .74), "d": ("skin", .34), "n": ("skin", .42), "m": ("skin", .2), "h": ("hair", .5), "H": ("hair", .78), "j": ("hair", .24), "w": ("white", .86), "k": ("dark", .2), "K": ("dark", .5)}


def skin(face, hair, **key):
    """face: 살빛, hair: 머리색"""
    k = {c: (face if n == "skin" else hair if n == "hair" else n, t) for c, (n, t) in BASE.items()}
    k.update(key); return Skin(k)


def smith():
    s = skin("tan", "auburn", e=("brown", .3), R=("red", .5), r=("red", .2), c=("cream", .5), C=("cream", .75), L=("leather", .5), l=("leather", .26), A=("leather", .7), G=("gold", .6), t=("dark", .5), b=("dark", .22), g=("hide", .45), o=("dark", .1))
    s.wrap("head", "hRRjssss", top="h", bottom="d")
    for f in ("right", "left"): s.art("head", f, ["hhhhhhhh", "RRRRRRRR", "RRRRRRRR", "hhhhhsss", "hhhsssss", "hhjSssss", "hhjjsjjj", "jjsjjjjj"] if f == "right" else ["hhhhhhhh", "RRRRRRRR", "RRRRRRRR", "ssshhhhh", "ssssshhh", "ssssSjhh", "jjjsjjhh", "jjjjjsjj"])
    s.art("head", "front", ["hhhhhhhh", "RRRRRRRR", "rRRRRRRr", "sjjssjjs", "swessews", "SSsnnsSS", "jhjhhjhj", "hjhmmhjh"])
    s.art("head", "back", ["hhhhhhhh", "RRRRRRRR", "RRRrrRRR", "hhhRrhhh", "hhRhhrhh", "hhhhhhhh", "jhhjhhjh", "sjjjjjjs"])
    s.wrap("body", "cccccccccctt", top="c")
    s.art("body", "front", ["cLssssLc", "cLLssLLc", "cLLLLLLc", "cLALLLLc", "cLLLLoLc", "cLLLLLLc", "lllGGlll", "LLLLLLLL", "LAAALLLL", "LlllLLoL", "LlllLLLL", "LLLLLLLL"])
    s.art("body", "back", ["cLccccLc", "ccLccLcc", "cccLLccc", "cccLLccc", "ccLccLcc", "cLccccLc", "llllllll", "cccccccc", "cccccccc", "tttttttt", "tttttttt", "tttttttt"])
    for f in ("right", "left"): s.art("body", f, ["cccc", "cccc", "cccc", "cccc", "cccc", "cccc", "llll", "cccL", "cccL", "tttL", "tttL", "tttL"] if f == "right" else ["cccc"] * 6 + ["llll", "Lccc", "Lccc", "Lttt", "Lttt", "Lttt"])
    s.both("arm", "ccccSssddsss", top="c", bottom="l")
    s.both("arm", "...CC..lgggg", outer=True, top=".", bottom="l")
    s.both("leg", "ttttttttbbbb", bottom="o")
    s.both("leg", ".......lbbbb", outer=True, top=".", bottom=".")
    for q in "rl": s.art(q + "leg", "front", ["LLLL", "LLLL", "LLLL", "LLLL", "llll"], outer=True)
    s.save("enhance")


def merchant():
    s = skin("fair", "brown", e=("moss", .5), V=("green", .5), v=("green", .24), G=("gold", .6), g=("gold", .85), c=("cream", .62), C=("cream", .85), L=("leather", .5), l=("leather", .22), t=("leather", .36), b=("dark", .35), R=("wine", .55), r=("rose", .55), q=("wine", .3))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhss", "hhhhhsss", "hhhjSsss", "jhjjssss", "sjjsssss"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "sshhhhhh", "ssshhhhh", "sssSjhhh", "ssssjjhj", "sssssjjs"])
    s.art("head", "front", ["hhhhhhhh", "hHhhHhhh", "hssshssh", "sjjssjjs", "swessews", "rSsnnsSr", "sjjjjjjs", "ssdmmdss"])
    s.art("head", "back", ["hhhhhhhh"] * 5 + ["hjhhhhjh", "jhhjhhhj", "sjjjjjjs"])
    s.wrap("body", "cccccccLtttt", top="c")
    s.art("body", "front", ["VCcqqcCV", "VVcRRcVV", "GVVccVVG", "GVVCCVVG", "VGVccVGV", "VGVGGVGV", "vGVccVGv", "LLLGgLLL", "VVGttGVV", "VVGttGVV", "vGttttGv", "tttttttt"])
    s.art("body", "back", ["VVVVVVVV", "VVVVVVVV", "VVvVVvVV", "VVVVVVVV", "VVVvvVVV", "VVVVVVVV", "vVVVVVVv", "LLLLLLLL", "VVVVVVVV", "VVVvvVVV", "GGGvvGGG", "tttttttt"])
    for f in ("right", "left"): s.art("body", f, ["VVVV", "VccV", "VccV", "VVVV", "VVVV", "VVVV", "vVVv", "LLLL", "VVVV", "VVVV", "GGGG", "tttt"])
    s.both("arm", "ccccccccccss", top="V", bottom="d")
    s.both("arm", "VG.....CcG..", outer=True, top="V", bottom=".")
    s.both("leg", "tttttttbbbbb", bottom="k"); s.both("leg", "......GLL...", outer=True, top=".", bottom=".")
    s.save("shop")


def guide():
    s = skin("fair", "black", e=("blue", .6), N=("navy", .5), n2=("navy", .2), M=("navy", .72), x=("navy", .22), S2=("steel", .5), T=("steel", .6), U=("steel", .85), L=("leather", .5), l=("leather", .2), G=("gold", .62), c=("cream", .5), t=("dark", .55), b=("leather", .3), B=("leather", .55))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhhs", "hhhhhhss", "hhhhSsss", "hhhjssss", "jhjsssss"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "shhhhhhh", "sshhhhhh", "sssShhhh", "ssssjhhh", "sssssjhj"])
    s.art("head", "front", ["hhhhhhhh", "hhHhhHhh", "hshhshhh", "hjjshjjh", "swessews", "dSsnnsSs", "ssdssdss", "ssmmmsss"]); s.art("head", "back", ["hhhhhhhh"] * 6 + ["hjhhhjhh", "jhjhhjhj"])
    # 등 뒤로 젖힌 두건
    s.art("head", "back", ["........", "........", "........", "........", "........", ".xNNNNx.", "xNNxxNNx", "NNxxxxNN"], outer=True)
    for f, r in (("right", ["Nx......", "NNx....."]), ("left", ["......xN", ".....xNN"])): s.art("head", f, r, outer=True, at=6)
    s.wrap("body", "NNNttttLtttt", top="N")
    s.art("body", "front", ["NNMccMNN", "NLNGGNLN", "TLUTTTLT", "TULTTLUT", "TTTLLTTT", "xTTLLTTx", "xTLTTLTx", "lLLGGLLl", "NNLLLLNN", "NNxLLxNN", "NNxttxNN", "MMxttxMM"])
    s.art("body", "back", ["NNNNNNNN", "NNxNNxNN", "NNNNNNNN", "NxNNNNxN", "NxNNNNxN", "NNNxNNNN", "NNNxNNNN", "NxNNNNxN", "NxNNNNxN", "NNNxNNNN", "NNNxNNNN", "MMMMMMMM"])
    for f in ("right", "left"): s.art("body", f, ["NNNN", "NNNN", "TTTT", "TTTT", "TTTT", "xTTx", "xTTx", "LLLL", "NNNN", "NNNN", "NNNN", "MMMM"])
    s.both("arm", "NNNttttLLLss", top="N", bottom="d")
    s.both("arm", "UTTM...lBBl.", outer=True, top="T", bottom=".")
    s.both("leg", "tttttttbbbbb", bottom="k"); s.both("leg", "NNM....BlB..", outer=True, top=".", bottom=".")
    for q in "rl": s.art(q + "leg", "back", ["NNNN", "NNNN", "NxNN", "NxNN", "NNNx", "MMMM"], outer=True)
    s.save("dungeon")


def teacher():
    s = skin("fair", "lilac", e=("purple", .75), P=("purple", .5), p=("purple", .2), Q=("purple", .78), G=("gold", .62), g=("gold", .9), N=("navy", .3), c=("white", .7), r=("rose", .6), z=("gem", .7), b=("dark", .3))
    s.wrap("head", "hhhhhhhh", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhhs", "hhhhhhhs", "hhhhhhss", "hhhhhhss", "hhhhhhss"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "shhhhhhh", "shhhhhhh", "sshhhhhh", "sshhhhhh", "sshhhhhh"])
    s.art("head", "front", ["hhHhhHhh", "hHhhhhHh", "hhshhshh", "hsjssjsh", "hwessewh", "hrSssSrh", "hssmmssh", "hdssssdh"]); s.art("head", "back", ["hhhhhhhh", "hHhhhhHh", "hhhhhhhh", "hhjhhhhh", "hhjhhjhh", "hhjhhjhh", "hhhhhjhh", "hHhhhhHh"])
    s.art("head", "right", ["......HH", ".......h", "......h.", "hh....h.", "hhh...h.", "hhh...h.", "hhh...h.", "hhh...h."], outer=True); s.art("head", "left", ["HH......", "h.......", ".h......", ".h....hh", ".h...hhh", ".h...hhh", ".h...hhh", ".h...hhh"], outer=True)
    s.wrap("body", "PPPPPPGPPPPP", top="P")
    s.art("body", "front", ["PGcssczP".replace("z", "G"), "PPGccGPP", "PPPGGPPP", "PpPzzPpP", "PPPGGPPP", "pPPPPPPp", "GGGzzGGG", "PPQGGQPP", "PPQPPQPP", "PgQPPQPP", "PPQPPQgP", "PPQPPQPP"])
    s.art("body", "back", ["hhjhhhhh", "hhjhhjhh", "hhjhhjhh", "hhhhhjhh", "PhhhhjhP", "PhhjhhhP", "GGhjhhGG", "PPhjhhPP", "PPPhhPPP", "PgPPPPPP", "PPPPPgPP", "PPPPPPPP"])
    s.both("arm", "PPPPPPPPPGss", top="P", bottom="d"); s.both("arm", "GP....PQQG..", outer=True, top="Q", bottom=".")
    s.both("leg", "PPPPPPPPPPGb", bottom="b"); s.both("leg", "PPPPPPPPQG..", outer=True, top=".", bottom=".")
    for q in "rl": s.art(q + "leg", "front", ["PQPP", "PQPP", "PQgP", "PQPP", "gQPP", "PQPP", "PQPP", "PQPg", "PQPP", "GGGG"] if q == "l" else ["PPQP", "PPQP", "PPQP", "gPQP", "PPQP", "PPQP", "PgQP", "PPQP", "PPQP", "GGGG"], outer=True)
    s.save("skill")


def clerk():
    s = skin("fair", "brown", e=("brown", .5), W=("wine", .55), x=("wine", .24), X=("wine", .8), G=("gold", .62), c=("cream", .7), C=("cream", .95), L=("leather", .5), l=("leather", .22), t=("dark", .4), b=("leather", .34), r=("rose", .6), N=("navy", .4))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhhs", "hhhhhhhs", "hhhhjsss", "hhhjssss", "hhjsssss"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "shhhhhhh", "shhhhhhh", "sssjhhhh", "ssssjhhh", "sssssjhh"])
    s.art("head", "front", ["hhhhhhhh", "hhHHhhhh", "hhhhhshh", "hhhsssjh", "hwessewh", "srSnnSrs", "ssssssss", "dssmmssd"]); s.art("head", "back", ["hhhhhhhh", "hHhhhhHh", "hhhhhhhh", "hhhjjhhh", "hhjhhjhh", "hhhhhhhh", "jhhhhhhj", "sjhhhhjs"])
    s.wrap("body", "WWWWWWWLWWWW", top="W")
    s.art("body", "front", ["WCcNNcCW", "WWCNNCWW", "XWxcNxWX", "WWxccxWW", "WGxccxGW", "WWxccxWW", "WGxccxGW", "LLLGGLLL", "WWWxxWWW", "WWWxxWWW", "XXXxxXXX", "tttttttt"])
    s.art("body", "back", ["WCCCCCCW", "WWWWWWWW", "WWWxxWWW", "WWWxxWWW", "WWWWWWWW", "WWWxxWWW", "WWWxxWWW", "LLLGGLLL", "WWxWWxWW", "WWxWWxWW", "XXxWWxXX", "tttttttt"])
    # 어깨에서 비껴 멘 가방 끈
    s.art("body", "front", ["......L.", ".....L..", "....L...", "...L....", "..L.....", ".L......", "L......."], outer=True); s.art("body", "back", [".L......", "..L.....", "...L....", "....L...", ".....L..", "......L.", ".......L"], outer=True)
    s.both("arm", "WWWWWWWWWCss", top="W", bottom="d"); s.both("arm", "XW.....GXX..", outer=True, top="W", bottom=".")
    s.both("leg", "ttttttbbbbbb", bottom="k"); s.both("leg", "WWX...LL....", outer=True, top=".", bottom=".")
    s.save("quest")


def jeweler():
    s = skin("fair", "blond", e=("teal", .7), T=("teal", .5), x=("teal", .22), X=("teal", .78), G=("gold", .62), g=("gold", .9), c=("cream", .72), C=("cream", .95), L=("hide", .5), l=("leather", .34), z=("gem", .8), Z=("rose", .7), t=("navy", .34), b=("leather", .3), r=("rose", .66))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "llllllll", "hhhhhhhs", "hhhhhhhs", "hhhjSsss", "hhjGssss", "jjssssss"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "llllllll", "shhhhhhh", "shhhhhhh", "sssSjhhh", "ssssGjhh", "ssssssjj"])
    s.art("head", "front", ["hhHhhhhh", "hHhhhHhh", "llllllll", "hhsjsjsh".replace("jsjs", "sssj"), "hwessewh", "srSssSrs", "ssssssss", "dssmmssd"]); s.art("head", "back", ["hhhhhhhh", "hHhhhhHh", "llllllll", "hhjhhjhh", "hhhhhhhh", "jhhhhhhj", "sjhhhhjs", "ssjjjjss"])
    s.wrap("body", "TTTTTTTGTTTT", top="T")
    s.art("body", "front", ["TGssssGT", "TTGssGTT", "cTTGGTTc", "cCCZzCCc", "cCCCCCCc", "cLLCCCCc", "cLlCCGCc", "GGGgzGGG", "cCCCCCCc", "cLLLCCCc", "cLzLCCCc", "cLLLCCCc"])
    s.art("body", "back", ["TTTTTTTT", "TcTTTTcT", "TTcTTcTT", "TTTccTTT", "TTcTTcTT", "TcTTTTcT", "TTTTTTTT", "GGGccGGG", "TTcccTTT", "TTcTcTTT", "TTcTcTTT", "XXXXXXXX"])
    for f in ("right", "left"): s.art("body", f, ["TTTT", "TxxT", "TTTT", "TTTT", "TTTT", "TTTT", "TTTT", "GGGG", "TTTT", "TTTT", "TTTT", "XXXX"])
    s.both("arm", "TTTTXsssssGs", top="T", bottom="d"); s.both("arm", "XT..GG......", outer=True, top="X", bottom=".")
    s.both("leg", "TTTTTXttbbbb", bottom="k"); s.both("leg", "TTTTTGX.....", outer=True, top=".", bottom=".")
    for q in "rl": s.art(q + "leg", "front", ["CCCC", "CCCC", "CCCC", "cCCc"], outer=True)
    s.save("accessory")


def ranger():
    s = skin("tan", "brown", e=("moss", .85), M=("moss", .5), x=("moss", .2), X=("moss", .78), L=("leather", .5), l=("leather", .22), H2=("hide", .5), T=("hide", .55), U=("hide", .8), G=("gold", .55), F=("fur", .55), f=("fur", .3), t=("moss", .24), b=("leather", .38), g=("green", .7))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhss", "hhhhhsss", "hhhjSsgg", "hhjjssss", "jjjdssdd"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "sshhhhhh", "ssshhhhh", "ggsSjhhh", "ssssjjhh", "ddssdjjj"])
    s.art("head", "front", ["hhhhhhhh", "hhhhHhhh", "hshhsshh", "sjjssjjs", "swessews", "ggsnnsgg", "ssssssss", "djdmmdjd"]); s.art("head", "back", ["hhhhhhhh"] * 5 + ["hhjhhjhh", "jhhhhhhj", "jjhjjhjj"])
    s.wrap("body", "MMMMMMMLTTTT", top="F")
    s.art("body", "front", ["FFfFFfFF", "FfMGGMfF", "MMTTTTMM", "MxTUTTxM", "MxTTTLxM", "MxTTLTxM", "xxTLTTxx", "LLLGGLLL", "XTTTTTTX", "MTTTTTTM", "MtTTTTtM", "tttttttt"])
    s.art("body", "back", ["FFfFFfFF", "FfFFFFfF", "MMFffFMM", "MMxMMxMM", "XMMMMMMX", "MMxMMMMM", "MMMMMxMM", "MxMMMMMM", "MMMMxMMM", "XMMMMMxM", "MMxMMMMX", "xXxMXxXx"])
    s.both("arm", "TTTTTTTllLLs", top="F", bottom="d"); s.both("arm", "FFfXx..lULl.", outer=True, top="F", bottom=".")
    s.both("leg", "tttttttbbbbb", bottom="k"); s.both("leg", "TT....FfL...", outer=True, top=".", bottom=".")
    for q in "rl": s.art(q + "leg", "back", ["MMMM", "MxMM", "MMMX", "xXxx"], outer=True)
    s.save("wild")


def ferryman():
    s = skin("old", "white", e=("blue", .4), B=("blue", .5), x=("blue", .22), X=("blue", .8), N=("navy", .4), c=("cream", .6), C=("cream", .85), L=("straw", .5), l=("straw", .25), t=("cream", .36), W=("white", .9), b=("wood", .4))
    s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", ["hhhhhhhh", "hhhhhhhh", "hhhhhhss", "hhhhhsss", "hhhsssss", "hhjSsssd", "hhjjhhhh", "sjhhhhhh"]); s.art("head", "left", ["hhhhhhhh", "hhhhhhhh", "sshhhhhh", "ssshhhhh", "ssssshhh", "dsssSjhh", "hhhhjjhh", "hhhhhhjs"])
    s.art("head", "front", ["hhhhhhhh", "hsssssshh"[:8], "sdssssds", "HHHssHHH", "dwessewd", "sdSnnSds", "HHHHHHHH", "hHHmmHHh"]); s.art("head", "back", ["hhhhhhhh"] * 5 + ["hjhhhhjh", "sjhjjhjs", "ssssssss"])
    s.wrap("body", "BBBBBBBLcctt", top="B")
    s.art("body", "front", ["BXCddCXB", "BXCddCXB", "BBXCCXBB", "BBXCCXBB", "BxBXXBxB", "BBBBXBBB", "BBxBBXBB", "LlLLlLLL", "BBXBBBXB", "BxXccXxB", "XXXccXXX", "tttttttt"])
    s.art("body", "back", ["BBXXXXBB", "BBBBBBBB", "BBxWWxBB", "BBWBBWBB", "BBWBBWBB", "BBxWWxBB", "BBBBBBBB", "LLlLLlLL", "BBBxxBBB", "BBBxxBBB", "XXXxxXXX", "tttttttt"])
    s.both("arm", "BBBBBBBXssss", top="B", bottom="d"); s.both("arm", "BB...xBX....", outer=True, top="B", bottom=".")
    s.both("leg", "tttttttdsslb", bottom="b"); s.both("leg", "......cC...b", outer=True, top=".", bottom="b")
    for q in "rl": s.art(q + "leg", "front", ["ssss", "slls", "llll"], at=9)
    s.save("ferry")


# ── 소품 ──
SCALE = 1.6                                                      # 머리에 쓴 아이템은 모델 1.6칸이 스킨 1칸
TONES = 16


class Prop:
    """head: 스킨 좌표 그대로 몸 둘레에 놓는다 (머리 칸 아이템). hand: 원점이 쥔 손, +y 가 위, -z 가 앞"""

    def __init__(self, name, hand=False, tilt=72):
        self.name, self.hand, self.tilt, self.boxes = name, hand, tilt, []

    def box(self, x, y, z, w, h, d, mat, t=.5, rot=None, glow=0):
        """(x, y, z) 가운데, (w, h, d) 크기. rot=(축, 각도)"""
        self.boxes.append(((x, y, z), (w, h, d), mat, t, rot, glow)); return self

    def ring(self, y, r, h, mat, t=.5, z=0, x=0, thick=None):
        """팔각에 가까운 둥근 판: 네모 셋을 겹친다"""
        for w, d in ((r * 2, r * .84), (r * .84, r * 2), (r * 1.56, r * 1.56)): self.box(x, y, z, w, h, d, mat, t + (.02 if w > d else -.02 if w < d else 0))
        return self

    def save(self):
        mats = []
        for b in self.boxes:
            if (b[2], b[3]) not in mats: mats.append((b[2], b[3]))
        n = 32; side = 64 if len(mats) <= 4 else 128 if len(mats) <= 16 else 256; per = side // n
        assert len(mats) <= per * per, self.name
        im = Image.new("RGBA", (side, side)); px = im.load()
        for i, (m, t) in enumerate(mats):
            for v in range(n):
                for u in range(n):
                    grain = (noise(u // (2 if m in ("wood", "straw") else 1), v // (6 if m in ("wood", "straw") else 1), i) - .5) * (.3 if m in ("wood", "straw", "fur") else .14)
                    px[i % per * n + u, i // per * n + v] = tone(m, t + .1 - .012 * v + grain) + (255,)
        s = 1 if self.hand else SCALE; q = 16 / side; els = []
        for k, ((x, y, z), (w, h, d), m, t, rot, glow) in enumerate(self.boxes):
            c = (8 + x * s, 8 + (y if self.hand else y - 28) * s, 8 + z * s); half = (w * s / 2, h * s / 2, d * s / 2)
            e = {"from": [round(c[i] - half[i] - k * .002, 3) for i in range(3)], "to": [round(c[i] + half[i] + k * .002, 3) for i in range(3)], "faces": {}}
            assert all(-16 <= v <= 32 for v in e["from"] + e["to"]), (self.name, e)
            i = mats.index((m, t)); ox, oy = i % per * n, i // per * n
            a, b2 = int(noise(k, 1) * 8), int(noise(k, 2) * 4)
            for f, fw, fh in (("north", w, h), ("south", w, h), ("east", d, h), ("west", d, h), ("up", w, d), ("down", w, d)):
                fw, fh = min(n - a, max(1, fw)), min(n - b2, max(1, fh)); drop = 8 if f == "down" and fh + b2 + 8 <= n else 0
                e["faces"][f] = {"uv": [round(v * q, 3) for v in (ox + a, oy + b2 + drop, ox + a + fw, oy + b2 + drop + fh)], "texture": "#0"}
            if rot: e["rotation"] = {"origin": [round(v, 3) for v in c], "axis": rot[0], "angle": rot[1]}
            if glow: e["light_emission"] = glow
            els.append(e)
        model = {"credit": "정현공책RPG NPC", "gui_light": "front", "textures": {"0": f"jhrpg:item/npc/{self.name}", "particle": f"jhrpg:item/npc/{self.name}"}, "elements": els}
        if self.hand:
            d = {"rotation": [self.tilt, 0, 0], "translation": [0, .5, 1], "scale": [1, 1, 1]}
            model["display"] = {"thirdperson_righthand": d, "thirdperson_lefthand": d}
        for p, body in ((f"models/item/npc/{self.name}.json", model), (f"items/npc/{self.name}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/npc/{self.name}"}})):
            f = PACK / p; f.parent.mkdir(parents=True, exist_ok=True); f.write_text(json.dumps(body, ensure_ascii=False, separators=(",", ":")), encoding="utf-8", newline="\n")
        f = PACK / f"textures/item/npc/{self.name}.png"; f.parent.mkdir(parents=True, exist_ok=True); im.save(f)


def props():
    out = {}
    def new(name, **kw): out[name] = Prop(name, **kw); return out[name]
    # 대장장이: 땋은 수염, 이마에 올린 보안경
    p = new("enhance_head"); p.box(0, 23.4, -4.5, 5, 3, 1.4, "auburn", .5).box(0, 21.2, -4.4, 3.4, 2.4, 1.3, "auburn", .42).box(0, 19.7, -4.3, 2.2, .8, 1.5, "gold", .6).box(0, 18.5, -4.3, 1.8, 1.8, 1.1, "auburn", .5)
    for e in (-1, 1): p.box(e * 2, 30.2, -4.7, 2.8, 2.2, 1, "leather", .4).box(e * 2, 30.2, -5.2, 1.8, 1.3, .5, "gem", .5)
    p.box(0, 30.2, -4.6, 1.4, .7, .6, "gold", .5)
    for e in (-1, 1): p.box(e * 4.3, 30.2, 0, .6, .9, 9, "leather", .3)
    p = new("enhance_hand", hand=True, tilt=28); p.box(0, 4, 0, 1.3, 15, 1.3, "wood", .5).box(0, -2.6, 0, 1.7, 2, 1.7, "leather", .4).box(0, 12, 0, 4, 4, 8, "steel", .45).box(0, 12, -4.4, 4.8, 4.8, 1.4, "steel", .7).box(0, 12, 4.4, 4.8, 4.8, 1.4, "steel", .3).box(0, 12, 0, 4.4, 1, 3, "gold", .5)
    # 상인: 깃 꽂은 베레모, 짐을 잔뜩 얹은 배낭
    p = new("shop_head"); p.ring(32.6, 5.2, 1.4, "wine", .5, x=.6).ring(33.8, 3.8, 1.2, "wine", .62, x=1).box(0, 31.6, 0, 8.8, .9, 8.8, "wine", .3).box(3.4, 35, -2.6, .8, 5, 1.6, "cream", .8, ("z", -22.5)).box(3.2, 33.2, -3.6, 1.4, 1.4, .8, "gold", .7)
    p.box(0, 18.6, 5.2, 8.6, 9.6, 5.4, "hide", .45).box(0, 23.6, 5.4, 9, 1.6, 6, "leather", .5).box(0, 16.6, 8.4, 5.6, 4, 1.4, "leather", .5).box(0, 17.6, 9.2, 1.4, 1.4, .5, "gold", .7).box(0, 25.8, 5.6, 11, 3, 3, "red", .5)
    for e in (-1, 1): p.box(e * 3.4, 25.8, 5.6, 1, 3.4, 3.4, "leather", .3).box(e * 5.2, 17, 5.2, 2, 4.6, 3.2, "wine" if e < 0 else "green", .5).box(e * 2.6, 19.5, 2.4, 1.2, 8, .6, "leather", .4)
    p = new("shop_hand", hand=True, tilt=72); p.box(0, -2.6, -.4, 4.6, 4.4, 4.2, "hide", .5).box(0, -.1, -.4, 2.4, .9, 2.2, "gold", .55).box(0, .9, -.4, 3.4, 1.2, 3, "hide", .62).box(0, -2.4, -2.7, 1.8, 1.8, .5, "gold", .75)
    # 던전 안내인: 등에 멘 검과 밧줄, 등불
    p = new("dungeon_head"); p.box(0, 19.5, 3.6, 2, 13, 1, "leather", .4, ("z", 45)).box(-6.4, 25.9, 3.6, 1.2, 4.6, 1.2, "dark", .4, ("z", 45)).box(-4.8, 24.3, 3.6, 5, 1.2, 1.6, "gold", .55, ("z", 45)).box(-8.3, 27.8, 3.6, 1.8, 1.8, 1.8, "gold", .6, ("z", 45))
    for r, t in ((2.6, .5), (1.6, .4)): p.ring(15.2, r, 1, "straw", t, z=3.6, x=2)
    p.box(0, 23.8, 0, 9.4, 1.4, 5.4, "navy", .42).box(0, 23.4, -2.8, 1.8, 1.8, .7, "gold", .7)
    p = new("dungeon_hand", hand=True, tilt=72); p.box(0, -1.2, 0, .6, 2.4, .6, "dark", .5).box(0, -2.8, 0, 3.4, .8, 3.4, "dark", .45).box(0, -5.2, 0, 2.4, 4, 2.4, "glow", .6, glow=15).box(0, -7.6, 0, 4, 1, 4, "dark", .4)
    for e in (-1, 1):
        for g in (-1, 1): p.box(e * 1.5, -5.2, g * 1.5, .6, 4.2, .6, "dark", .5)
    # 권능의 스승: 끝이 꺾인 마법 모자
    p = new("skill_head"); p.ring(31.6, 8, .9, "purple", .36).box(0, 33.2, 0, 8.6, 2.6, 8.6, "purple", .46).box(0, 32.7, 0, 9, 1.2, 9, "gold", .56).box(0, 32.7, -4.7, 2, 2, .6, "gem", .6, glow=8).box(0, 35.6, .4, 6.4, 2.6, 6.4, "purple", .5).box(.4, 37.8, 1, 4.4, 2.6, 4.4, "purple", .54, ("x", 22.5)).box(.8, 39.2, 2.8, 2.6, 2.4, 3.2, "purple", .58, ("x", 45)).box(1, 38.8, 5, 1.6, 1.6, 1.6, "gold", .8, glow=8)
    for x, y in ((-2, 35.8), (1.8, 35.2)): p.box(x, y, -2.9, .8, .8, .3, "gold", .9)
    # 의뢰 게시판지기: 안경, 묶은 머리, 두루마리가 삐져나온 가방
    p = new("quest_head")
    for e in (-1, 1): p.box(e * 2, 26.6, -4.35, 2.7, .3, .3, "gold", .5).box(e * 2, 28.4, -4.35, 2.7, .3, .3, "gold", .5).box(e * 3.2, 27.5, -4.35, .3, 1.8, .3, "gold", .5).box(e * .8, 27.5, -4.35, .3, 1.8, .3, "gold", .5).box(e * 4.2, 28.2, -2, .3, .4, 4.8, "gold", .5)
    p.box(0, 27.7, -4.35, 1.4, .4, .4, "gold", .5).box(0, 29.2, 4.9, 2.6, 2.6, 2.2, "wine", .6).box(0, 26.2, 6, 3, 5, 2.4, "brown", .5, ("x", -22.5)).box(0, 22.8, 6.2, 2.2, 3.6, 1.8, "brown", .42)
    p.box(5.6, 15.6, .4, 2.4, 4.6, 6, "leather", .5).box(6.9, 16.6, .4, .5, 3, 6.4, "leather", .66).box(7.2, 15.4, .4, .4, 1.2, 1.2, "gold", .7)
    for z, t in ((-1.4, .7), (.6, .85), (2.2, .6)): p.box(5.6, 18.8, z, 1.3, 3.6, 1.3, "paper", t, ("x", 22.5 if z > 0 else -22.5))
    p = new("quest_hand", hand=True, tilt=40); p.box(0, 1.4, 0, 7, 9.5, .7, "wood", .5).box(0, 1.2, .6, 6, 8, .4, "paper", .6).box(0, 5.8, .8, 3, 1, .8, "gold", .6)
    for i in range(4): p.box(-.4 if i % 2 else 0, 3.4 - i * 1.5, .9, 4 - i % 2, .5, .1, "dark", .4)
    p.box(1.8, -2, .9, 1.3, 1.3, .3, "red", .5)
    # 세공사: 돋보기 안경, 올림머리와 비녀
    p = new("accessory_head"); p.box(0, 33, 2.4, 4.4, 3.4, 4.4, "blond", .55).box(0, 34.6, 2.4, 3, 1, 3, "blond", .7).box(0, 33.4, 2.4, 8, .7, .7, "gold", .6, ("z", 22.5)).box(-3.9, 35, 2.4, 1.5, 1.5, 1.5, "rose", .6).box(0, 29.6, 0, 8.7, 1, 8.7, "leather", .42)
    for e, r in ((-1, 2.2), (1, 3)): p.box(e * 2, 30, -5, r, r, 1.6, "gold", .5).box(e * 2, 30, -5.8, r - .8, r - .8, .5, "gem", .65)
    p.box(0, 20.6, -2.5, 1.2, 1.2, .6, "gem", .7, glow=6)
    p = new("accessory_hand", hand=True, tilt=50); p.box(0, 1.6, 0, 2.6, 2.6, 2.6, "gem", .6, ("y", 45), glow=10).box(0, 3.4, 0, 1.6, 1.2, 1.6, "gem", .8, ("y", 45), glow=10).box(0, -.2, 0, 1.6, 1.2, 1.6, "gem", .4, ("y", 45), glow=10).box(0, -1, 0, 3.2, .7, 3.2, "gold", .6)
    # 야생 길잡이: 깃털 달린 사냥 모자, 화살통
    p = new("wild_head"); p.box(0, 32, -.4, 10.6, .9, 12, "moss", .36).box(0, 33.4, .2, 8.4, 2.4, 8.2, "moss", .48).box(0, 35, .6, 6, 1.4, 6.4, "moss", .58).box(0, 32.8, .2, 8.8, .8, 8.6, "leather", .4).box(4.8, 35, 1.4, .5, 6, 1.6, "red", .55, ("x", -45)).box(4.7, 34, .6, .5, 4, 1.4, "cream", .7, ("x", -22.5))
    p.box(-1.6, 18.8, 4.4, 4, 11, 3.6, "leather", .46, ("z", 22.5)).box(-3.6, 23.2, 4.4, 4.4, 1, 4, "gold", .45, ("z", 22.5))
    for i, (x, z) in enumerate(((-5.4, 3.6), (-4.2, 5), (-3.6, 3.8))): p.box(x, 25.6 + i * .5, z, .5, 5, .5, "wood", .6, ("z", 22.5)).box(x - 1, 27.6 + i * .5, z, 1.5, 1.8, .4, ("red", "cream", "green")[i], .6, ("z", 22.5))
    # 뱃사공: 삿갓과 노
    p = new("ferry_head")
    for i, r in enumerate((8.6, 7, 5.4, 3.8, 2.2)): p.ring(31.4 + i * .95, r, 1, "straw", .42 + i * .06)
    p.box(0, 36.4, 0, 1.6, 1, 1.6, "leather", .5)
    for e in (-1, 1): p.box(e * 4.3, 27.4, -1, .4, 8, .5, "red", .4)
    p = new("ferry_hand", hand=True, tilt=72); p.box(0, 3, 0, 1.4, 29, 1.4, "wood", .5).box(0, 18, 0, 3.4, 1.4, 1.6, "wood", .36).box(0, .6, 0, 1.9, 3, 1.9, "cream", .5).box(0, -10.4, 0, 4.6, 8, .9, "wood", .62).box(0, -14.6, 0, 3.4, 1.2, 1, "wood", .5)
    for p in out.values(): p.save()
    return out


# ── 미리보기 ──
def rotm(ax, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    return np.array({"x": [[1, 0, 0], [0, c, -s], [0, s, c]], "y": [[c, 0, s], [0, 1, 0], [-s, 0, c]], "z": [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[ax], float)


def render(role, props, yaw, size=(300, 480), zoom=9.4):
    """스킨과 소품을 네모마다 광선으로 그린다. 네모의 옆면 이름은 모델 좌표(-z 앞) 기준"""
    tex = np.asarray(Image.open(PACK / f"textures/entity/npc/{role}.png"), float); W, H = size
    X, Y = np.meshgrid((np.arange(W) - W / 2) / zoom, (H * .955 - np.arange(H)) / zoom)
    view = rotm("y", yaw) @ rotm("x", -12); d = view @ np.array([0, 0, 1.0]); right = view @ np.array([-1.0, 0, 0]); up = view @ np.array([0, 1.0, 0])
    o = np.array([0, 0, 0]) + X[..., None] * right + (Y - 16)[..., None] * up + np.array([0, 16, 0]) - d * 80
    best = np.full((H, W), 1e9); col = np.zeros((H, W, 3)); col[:] = (52, 58, 72)
    sun = np.array([.35, .75, -.55]); sun /= np.linalg.norm(sun)
    def cube(c, half, M, sample, glow=False):
        Mi = M.T; lo = (o - c) @ Mi.T; ld = Mi @ d; ld = np.where(abs(ld) < 1e-9, 1e-9, ld)
        a, b = (-half - lo) / ld, (half - lo) / ld; near, far = np.minimum(a, b), np.maximum(a, b); t = near.max(-1); ok = (t < far.min(-1)) & (t < best)
        ax = near.argmax(-1); p = lo + ld * t[..., None]
        for A in range(3):
            m = ok & (ax == A)
            if not m.any(): continue
            sgn = -np.sign(ld[A]); f = {(0, 1): "right", (0, -1): "left", (1, 1): "top", (1, -1): "bottom", (2, 1): "back", (2, -1): "front"}[(A, int(sgn))]
            q = (p[m] + half) / (2 * half); nrm = np.zeros(3); nrm[A] = sgn; lit = 1.05 if glow else .66 + .42 * max(0, (M @ nrm) @ sun)
            rgb, alpha = sample(f, q); idx = np.argwhere(m)[alpha]; best[idx[:, 0], idx[:, 1]] = t[m][alpha]; col[idx[:, 0], idx[:, 1]] = rgb[alpha] * lit
    def skinbox(part, c, half, outer, grow, M=np.eye(3)):
        fs = faces(part, outer)
        def sample(f, q):
            x, y, w, h = fs[f]; u = {"right": q[:, 2], "left": q[:, 2], "front": q[:, 0], "back": q[:, 0], "top": q[:, 0], "bottom": q[:, 0]}[f]
            u = {"right": 1 - u, "left": u, "front": 1 - u, "back": u, "top": 1 - u, "bottom": 1 - u}[f]; v = 1 - q[:, 2] if f in ("top", "bottom") else 1 - q[:, 1]
            if f == "top": v = 1 - q[:, 2]
            tx = tex[(y + np.clip(v * h, 0, h - .01)).astype(int), (x + np.clip(u * w, 0, w - .01)).astype(int)]; return tx[:, :3], tx[:, 3] > 0
        cube(np.array(c, float), np.array(half, float) + grow, M, sample)
    hand = props.get(role + "_hand"); T = rotm("x", 18) if hand or role in ("skill", "wild") else np.eye(3); pivot = np.array([5, 22, 0.0])
    for outer, g in ((False, 0), (True, .3)):
        skinbox("head", (0, 28, 0), (4, 4, 4), outer, g * 1.6); skinbox("body", (0, 18, 0), (4, 6, 2), outer, g)
        skinbox("larm", (-6, 18, 0), (2, 6, 2), outer, g); skinbox("rarm", pivot + T @ np.array([1, -4, 0.0]), (2, 6, 2), outer, g, T)
        skinbox("rleg", (2, 6, 0), (2, 6, 2), outer, g * .98); skinbox("lleg", (-2, 6, 0), (2, 6, 2), outer, g)
    def draw(p, place):
        for k, (c, wh, m, t, rot, glow) in enumerate(p.boxes):
            c, M = place(np.array(c, float), rotm(*rot) if rot else np.eye(3))
            def sample(f, q, m=m, t=t, k=k):
                v = 1 - q[:, 1]; n = np.array([noise(int(a * 9), int(b * 9), k) for a, b in zip(q[:, 0] + q[:, 2], v)]) if len(q) else np.zeros(0)
                return np.array([tone(m, t + .1 - .1 * b + (a - .5) * .16) for a, b in zip(n, v)], float).reshape(-1, 3), np.ones(len(q), bool)
            cube(c, np.array(wh) / 2 + k * .001, M, sample, glow)
    if role + "_head" in props: draw(props[role + "_head"], lambda c, M: (c, M))
    if hand:
        # 손의 좌표: 모델 +y 앞, +z 위 (팔 기준). display 회전 뒤 팔 기울기를 곱한다
        A = np.array([[1, 0, 0], [0, 0, 1], [0, -1, 0]], float); D = rotm("x", hand.tilt); grip = pivot + T @ np.array([1, -10 + 1, -2.5])
        draw(hand, lambda c, M: (grip + T @ (A @ (D @ c)), T @ A @ D @ M))
    return Image.fromarray(np.clip(col, 0, 255).astype(np.uint8))


ROLES = ("shop", "enhance", "dungeon", "skill", "quest", "accessory", "wild", "ferry")


def job(a): return render(*a)


def main():
    for f in (smith, merchant, guide, teacher, clerk, jeweler, ranger, ferryman): f()
    p = props()
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(8) as ex: ims = list(ex.map(job, [(r, p, y) for y in (28, 205) for r in ROLES]))
    sheet = Image.new("RGB", (300 * 8, 960))
    for i, im in enumerate(ims): sheet.paste(im, (i % 8 * 300, i // 8 * 480))
    (ROOT / "build").mkdir(exist_ok=True); sheet.save(ROOT / "build/npc_preview.png")


if __name__ == "__main__": main()
