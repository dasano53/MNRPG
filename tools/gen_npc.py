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


# ── 이야기 인물 (quests.yml 의 story.people) ──
SIDE = {"short": ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhss", "hhhhhsss", "hhhjSsss", "hhjjssss", "jhjsssss"], "long": ["hhhhhhhh", "hhhhhhhh", "hhhhhhhh", "hhhhhhhs", "hhhhhhhs", "hhhhhhss", "hhhhhhss", "hhhhhhss"],
        "beard": ["hhhhhhhh", "hhhhhhhh", "hhhhhhss", "hhhhhsss", "hhhhssss", "hhjSsssj", "hhjjhhhh", "sjhhhhhh"]}


def person(name, base, hair, front, body, back, side, arm, over, leg, boot, skirt=None):
    """옆 얼굴은 SIDE 의 머리 모양을 왼쪽에 뒤집어 쓴다. over, boot: 겉옷 층의 팔과 다리. skirt: 다리 앞 겉옷"""
    s = base; s.wrap("head", "hhhhhsss", top="h", bottom="d")
    s.art("head", "right", SIDE[hair]); s.art("head", "left", [r[::-1] for r in SIDE[hair]]); s.art("head", "front", front)
    s.art("head", "back", ["hhhhhhhh", "hHhhhhHh", "hhhhhhhh", "hhjhhjhh", "hhhhhhhh", "hjhhhhjh"] + (["hhjhhjhh", "hHhhhhHh"] if hair == "long" else ["jhhjjhhj", "sjjjjjjs"]))
    if hair == "long":
        for f, r in (("right", ["........", "........", "........", "hh......", "hhh.....", "hhh.....", "hhh.....", "hhh....."]), ("left", ["........", "........", "........", "......hh", ".....hhh", ".....hhh", ".....hhh", ".....hhh"])): s.art("head", f, r, outer=True)
    s.wrap("body", "".join(r[0] for r in side), top=body[0][0])
    s.art("body", "front", body); s.art("body", "back", back)
    s.art("body", "right", side); s.art("body", "left", [r[::-1] for r in side])
    s.both("arm", arm, top=arm[0], bottom="d"); s.both("arm", over, outer=True, top=over[0], bottom=".")
    s.both("leg", leg, bottom="k"); s.both("leg", boot, outer=True, top=".", bottom=".")
    if skirt:
        for q in "rl": s.art(q + "leg", "front", skirt if q == "r" else [r[::-1] for r in skirt], outer=True)
    s.save(name)


def people():
    # 순찰대장 가온: 강철 흉갑과 붉은 띠
    person("gaon", skin("tan", "black", e=("brown", .45), A=("steel", .55), a=("steel", .26), B=("steel", .86), R=("red", .52), r=("red", .26), G=("gold", .62), L=("leather", .5), l=("leather", .22), N=("navy", .4), n2=("navy", .2)), "short",
           ["hhhhhhhh", "hhHhhhHh", "hhshhssh", "jjjssjjj", "swessewd", "sSsnnsds", "sssssdss", "sjjmmjjs"],
           ["NABBBBAN", "ABAAAABA", "ARAAAABA", "ARRAAABA", "AaRRAAaA", "AAaRRaAA", "aAAaRRAa", "LLLGGLLL", "RNNAANNR", "RNaAAaNR", "RNNllNNR", "rNNllNNr"],
           ["NAAAAAAN", "ABAAAABA", "RRRRRRRR", "RRrRRrRR", "RRRRRRRR", "RrRRRRrR", "RRRRRRRR", "RRrRRrRR", "RRRRRRRR", "RrRRRRrR", "RRRRRRRR", "rrRrrRrr"],
           ["AAAA", "AaaA", "AaaA", "AAAA", "NNNN", "NNNN", "AaaA", "LLLL", "RNNR", "RNNR", "RNNR", "rNNr"], "NNNNNNNLLLss", "ABAa...AABa.", "NNNNNNNNllll", "AAa...ABAa..")
    # 종지기 온새: 쪽진 흰머리, 숄, 긴 치마
    person("onsae", skin("old", "white", e=("dark", .5), A=("navy", .62), a=("navy", .3), B=("blue", .75), C=("cream", .8), c=("cream", .5), G=("gold", .6), W=("wine", .5), w2=("wine", .3), V=("fur", .7), v=("fur", .4), r=("rose", .5)), "short",
           ["hhHhhHhh", "hHhssHhH", "hhssssHh", "sHHssHHs", "sjjssjjs", "rdSnnSdr", "sdssssds", "ssdmmdss"],
           ["VVCccCVV", "VvVCCVvV", "VVvVVvVV", "vVVGGVVv", "cvVVVVvc", "CCvVVvCC", "CCCvvCCC", "WWWWWWWW", "AAABBAAA", "AaABBAaA", "AaABBAaA", "AaABBAaA"],
           ["VVVVVVVV", "VvVVVVvV", "VVvVVvVV", "vVVvvVVv", "VvVVVVvV", "vVvVVvVv", "CvVvvVvC", "WWWWWWWW", "AAAAAAAA", "AaAAAAaA", "AaAAAAaA", "AaAAAAaA"],
           ["VVVV", "VvvV", "VVVV", "vVVv", "vVVv", "CvvC", "CCCC", "WWWW", "AAAA", "AaAA", "AaAA", "AaAA"], "CCCCCCCCCCss", "VVvVv.......", "AAAAAAAAAAAk", "AAAAAAAAABB.", ["AaAB", "AaAB", "AaAB", "AAaB", "AaAB", "AaAB", "AaAB", "AAaB", "AaAB", "GGGG"])
    # 떠난 기사 도담: 그을린 갑옷, 아직 붉은 금
    person("dodam", skin("fair", "auburn", e=("gold", .6), A=("dark", .62), a=("dark", .3), B=("steel", .5), F=("glow", .3), f=("red", .5), G=("gold", .42), L=("leather", .42), l=("leather", .2), W=("wine", .34), v=("wine", .16)), "short",
           ["hhhhhhhh", "hhhHhhhh", "hhhhsshh", "hjjssjjs", "hwessews", "sSsnndss", "sjssssds", "jhjmmjhj"],
           ["ABBAABBA", "AFAAAABA", "AAFAAAAA", "AfFAAaAA", "aAAfAAAa", "AaAFAAaA", "AAaAfaAA", "LlLGGLlL", "WAAWWAAW", "WaAWWAaW", "vWWvvWWv", "vvWvvWvv"],
           ["WWWWWWWW", "WvWWWWvW", "WWWvvWWW", "WvWWWWvW", "WWvWWvWW", "WWWvvWWW", "vWWWWWWv", "LlLLLLlL", "WWvWWvWW", "WvWWWWvW", "vWWvvWWv", "vvWvvWvv"],
           ["AAAA", "AaBA", "AAAA", "AFaA", "AfAA", "AaaA", "AAAA", "LLLL", "WAAW", "WaaW", "vWWv", "vvvv"], "aaaaaaaaLLss", "ABAF....ABAa", "aaaaaaaaaaaa", "ABA...BAFAAa")
    # 숲 학자 이든: 이끼빛 겉옷, 잎사귀 깃
    person("iden", skin("fair", "blond", e=("green", .6), A=("moss", .56), a=("moss", .26), B=("green", .72), C=("cream", .82), c=("cream", .5), G=("gold", .6), L=("hide", .5), l=("leather", .3), T=("leather", .55), t=("leather", .32), P=("rose", .7)), "long",
           ["hhHhhHhh", "hHhhhhHh", "hhhsshhh", "hhsssshh", "hwessewh", "hsSnnSsh", "hssssssh", "hhsmmshh"],
           ["ABCccCBA", "BACCCCAB", "AACCCCAA", "AlCCcCAA", "AAlCcCAA", "AAClCCAA", "aACClCAa", "LLLGLlLL", "AATTTTAA", "AaTTTTaA", "AATTTTAA", "BAttttAB"],
           ["ABBAABBA", "AABBBBAA", "AAABBAAA", "AAAaaAAA", "AABaaBAA", "AAAaaAAA", "AAAaaAAA", "LLLLLLLL", "AABAABAA", "AAAaaAAA", "ABAaaABA", "BABBBBAB"],
           ["BAAB", "AAAA", "AaaA", "AAAA", "AAAA", "AaaA", "AAAA", "LLLL", "AAAA", "AaaA", "AAAA", "BABB"], "AAAAAAAACCss", "BAB....aBB..", "TTTTTTTttttt", "AAAaB..TLt..")
    # 꽃무녀 하린: 흰 저고리와 붉은 치마
    person("harin", skin("fair", "black", e=("wine", .55), A=("white", .85), a=("white", .55), R=("red", .56), r=("red", .3), Q=("rose", .74), P=("rose", .62), G=("gold", .66), W=("wine", .5), b=("dark", .3)), "long",
           ["hhHhhHhh", "hHhhhhHh", "hhhhhhhh", "hhshhshh", "hwessewh", "hPSssSPh", "hssssssh", "hdsPPsdh"],
           ["ARsssaRA", "AARsRaAA", "AaARAAaA", "AAAWWAAA", "AAaWWWAA", "RRRWRWRR", "RRrWRWRR", "RRRWRRRR", "RrRRrRRr", "RRRQRRRR", "RrRRRRrR", "RRrRRrRR"],
           ["AAhhhhAA", "AAhjhhAA", "AahhjhaA", "AAhhhhAA", "AAhjhhAA", "RRRhhRRR", "RRrWWrRR", "RRRWWRRR", "RrRRRRrR", "RRRQQRRR", "RrRRRRrR", "RRrRRrRR"],
           ["AAAA", "AaaA", "AAAA", "AAAA", "AaaA", "RRRR", "RrRR", "RRRR", "RrRR", "RRRR", "RrRR", "RRrR"], "AAAAAAAAAAss", "AA....aAQQ..", "RRRRRRRRRRRA", "RRRRRRRRRGG.", ["RrRR", "RrRR", "RrRQ", "RRrR", "QrRR", "RrRR", "RrRR", "RRrQ", "RrRR", "GGGG"])
    # 등대지기 노을: 노란 비옷
    person("noeul", skin("tan", "auburn", e=("blue", .6), A=("straw", .62), a=("straw", .3), B=("gold", .78), N=("navy", .42), n2=("navy", .2), C=("cream", .75), c=("cream", .45), G=("gold", .6), L=("leather", .5), b=("dark", .3), K2=("dark", .5)), "beard",
           ["hhhhhhhh", "hhhhhhhh", "hsssshsh", "hhhsshhh", "swessews", "sdSnnSds", "hhhhhhhh", "hjhmmhjh"],
           ["BANCCNAB", "ABNccNBA", "AANCCNAA", "AAGNNAAA", "AAANNAAA", "aAGNNAAa", "AAANNAAA", "AAGNNAAA", "ABANNABA", "AaGNNAaA", "AAANNAAA", "BBBNNBBB"],
           ["BAAAAAAB", "AAAaaAAA", "AAAAAAAA", "AaAAAAaA", "AAAAAAAA", "AAAaaAAA", "AAAaaAAA", "AAAAAAAA", "ABAAAABA", "AaAaaAaA", "AAAaaAAA", "BBBBBBBB"],
           ["AAAA", "AaaA", "AAAA", "AAAA", "AAAA", "AaaA", "AAAA", "AAAA", "ABBA", "AaaA", "AAAA", "BBBB"], "AAAAAAAAAass", "BA......aBB.", "NNNNNNbbbbbb", "AAAB..bbb...")
    # 유적 사냥꾼 라온: 두건과 고글, 주머니 많은 조끼
    person("raon", skin("tan", "brown", e=("teal", .65), A=("hide", .52), a=("hide", .28), B=("hide", .78), C=("cream", .74), c=("cream", .46), T=("teal", .55), t2=("teal", .3), G=("gold", .64), L=("leather", .5), l=("leather", .22), R=("red", .52), b=("leather", .36)), "short",
           ["hhhhhhhh", "hhhHhhhh", "hhsshhsh", "sjjssjjs", "swessews", "sSsnnsSs", "sssssdss", "ssmmmsss"],
           ["TTCssCTT", "TTTTTTTT", "ACTTTTCA", "AaCTTCaA", "AACCCCAA", "BAlCCBBA", "AACLCAAA", "LLLGGLLL", "CcCCCCLL", "BBCCCCLl", "BACccCLL", "cccccccc"],
           ["TTTTTTTT", "AATTTTAA", "AAATTAAA", "AaAAAAaA", "AAAAAAAA", "AABBBBAA", "AABaaBAA", "LLLLLLLL", "CCCCCCCC", "CcCCCCcC", "CCCccCCC", "cccccccc"],
           ["TAAT", "AAAA", "AaaA", "AAAA", "AAAA", "ABBA", "AaaA", "LLLL", "CLLC", "CLlC", "CLLC", "cccc"], "CCCCsssslLLs", "CcC....LGL..", "cccccccbbbbb", "..LL...bLb..")
    # 기록관 누리: 긴 수염, 뼈 장식을 단 잿빛 옷
    person("nuri", skin("old", "white", e=("purple", .6), A=("fur", .36), a=("fur", .14), B=("fur", .62), P=("purple", .46), p=("purple", .22), O=("paper", .72), o=("paper", .4), G=("gold", .6), L=("leather", .45), l=("leather", .22)), "beard",
           ["shhhhhhs", "ssssssss", "sdssssds", "HHHssHHH", "swessews", "sdSnnSds", "HHHHHHHH", "hHHmmHHh"],
           ["AOHHHHOA", "AAOHHOAA", "APAHHAPA", "APAOOAPA", "APaAAaPA", "OPAAAAPO", "APAaaAPA", "LLLOOLLL", "APAAAAPA", "APaAAaPA", "GPAAAAPG", "APAaaAPA"],
           ["AOOAAOOA", "AAAOOAAA", "PPPooPPP", "PpPOOPpP", "PPPooPPP", "PpPOOPpP", "PPPooPPP", "LLLLLLLL", "AAPPPPAA", "AaPPPPaA", "GAPPPPAG", "AAPppPAA"],
           ["OAAO", "AAAA", "APPA", "APPA", "APPA", "APPA", "APPA", "LLLL", "APPA", "AaaA", "GAAG", "AAAA"], "AAAAAAAAPPss", "OAO...aAOO..", "AAAAAAAAAAGl", "AAAAAAAAAPP.", ["APAA", "APAA", "APaA", "GPAA", "APAA", "APAa", "APAA", "APAA", "APAA", "GGGG"])
    # ── 숨은 스승 (careers.yml 의 masters) ──
    # 늙은 대장장이 모루: 그을린 가죽 앞치마, 불티 자국
    person("moru", skin("old", "white", e=("glow", .3), A=("leather", .4), a=("leather", .2), B=("leather", .62), C=("dark", .62), c=("dark", .34), F=("glow", .3), G=("steel", .55), R=("red", .4), b=("dark", .3)), "beard",
           ["shhhhhhs", "ssssssss", "sdssssds", "HHHssHHH", "swessews", "sdSnnSds", "HHhhhhHH", "hHHmmHHh"],
           ["CBHHHHBC", "CBAHHABC", "CBAAAABC", "CAAaAAAC", "cAABBAAc", "BAABBAAB", "GAAAAAAG", "BBBBBBBB", "AAaAAAAA", "AFAAAaAA", "AaAAFAAA", "aAAaAAaA"],
           ["CCBCCBCC", "CCCBBCCC", "CCCBBCCC", "CCBCCBCC", "CBCCCCBC", "cCCccCCc", "BBBGGBBB", "cCCccCCc", "CcCCCCcC", "CCCccCCC", "CcCCCCcC", "ccCccCcc"],
           ["CCCC", "CccC", "CCCC", "CCcC", "cCCc", "BBBB", "BBBB", "GBBG", "AAAA", "AaaA", "AAAA", "aAAa"], "CCCCssssBBBB", "BcB.....GbG.", "ccccccccbbbb", "AAAAAAa.....", ["AAAA", "AaAA", "AAAA", "AAFA", "AAAA", "aAAa"])
    # 밭지기 이랑: 머릿수건, 꽃무늬 옷, 흙 묻은 앞치마
    person("irang", skin("tan", "white", e=("brown", .4), A=("rose", .5), a=("rose", .26), Q=("gold", .72), C=("cream", .8), c=("cream", .48), V=("moss", .6), v=("moss", .34), T=("wood", .4), G=("green", .6)), "short",
           ["hhHhhHhh", "hHhssHhH", "hhssssHh", "sHHssHHs", "sjjssjjs", "sdSnnSds", "sdssssds", "ssdmmdss"],
           ["AACccCAA", "AQACCAQA", "AAAVVAAA", "aAVVVVAa", "AAVGGVAA", "QAVVVVAQ", "AAVvvVAA", "CCCCCCCC", "ACCCCCCA", "ACcCCcCA", "QCCTCCCQ", "ACCCCcCA"],
           ["AAAQAAAA", "AVAAAAVA", "AAVAAVAA", "QAAVVAAQ", "AAVAAVAA", "AVAAAAVA", "AAAQAAAA", "CCCCCCCC", "AAACCAAA", "AQAACAQA", "AAACAAAA", "aAAaaAAa"],
           ["AAAA", "AQaA", "AAAA", "AaQA", "AAAA", "AaaA", "QAAA", "CCCC", "AAAA", "AQAA", "AAaA", "aAAa"], "AAAAAAAAssss", "AQA...aACC..", "vvvvvvvvTTTT", "AAAAAAAAa...", ["CCCA", "CCcA", "CCCQ", "CcCA", "CCCA", "CTCA", "CCCA", "ccCa"])
    # 떠돌이 사냥꾼 억새: 털가죽을 두른 옷, 볼의 칠
    person("eoksae", skin("tan", "black", e=("gold", .5), A=("hide", .36), a=("hide", .16), B=("fur", .62), b=("fur", .36), R=("red", .5), L=("leather", .5), l=("leather", .22), G=("paper", .7), M=("moss", .4), m2=("moss", .22)), "long",
           ["hhhhhhhh", "hhHhhhHh", "hhhsshhh", "hhsssshh", "hwessewh", "hRsnnsRh", "hssssssh", "hhsmmshh"],
           ["BBBssBBB", "BbBBBBbB", "bBbGGbBb", "AbBBBBbA", "AAbBBbLA", "AaAbbLAA", "AAALLAaA", "LLLGGLLL", "MMAAAAMM", "MMMAAMMM", "MmMMMMmM", "MMMMMMMM"],
           ["BBBBBBBB", "BbBBBBbB", "BBbBBbBB", "bBBBBBBb", "BbBBBBbB", "bBbBBbBb", "AbBbbBbA", "LLLLLLLL", "MMMMMMMM", "MmMMMMmM", "MMMmmMMM", "mMMMMMMm"],
           ["BBBB", "BbbB", "bBBb", "AbbA", "AAAA", "AaaA", "AAAA", "LLLL", "MMMM", "MmMM", "MMmM", "mMMm"], "AAAAssssLlLs", "BBBb....GLG.", "MMMMMMMMllll", "MMm....BBb..")
    # 그물 깁는 여울: 물빛 저고리, 걷어 올린 바지
    person("yeoul", skin("fair", "green", e=("gem", .55), A=("blue", .56), a=("blue", .28), B=("teal", .72), C=("cream", .8), c=("cream", .5), N=("navy", .42), G=("paper", .72), P=("rose", .7), O=("gold", .62)), "long",
           ["hhHhhHhh", "hHhhhhHh", "hhhsshhh", "hhsssshh", "hwessewh", "hPSnnSPh", "hssssssh", "hhsmmshh"],
           ["BACssCAB", "ABCCCCBA", "AABCCBAA", "AAABBAAA", "AaAABAaA", "AAAAABAA", "aAAAABAa", "NNNOONNN", "CCCCCCCC", "CcCCCCcC", "CCCccCCC", "cCCCCCCc"],
           ["BAAhhAAB", "AAAhhAAA", "ABAhhABA", "AABhhBAA", "AAABBAAA", "AAABBAAA", "AABAABAA", "NNNNNNNN", "CCCCCCCC", "CCcCCcCC", "CCCccCCC", "cCCCCCCc"],
           ["BAAB", "AAAA", "AaaA", "AAAA", "AAAA", "AaaA", "AAAA", "NNNN", "CCCC", "CccC", "CCCC", "cCCc"], "AAAAAAssssss", "BAA..aB.....", "CCCCCCCsssss", "CCc...cc....")

    # ── 바람 활터 ──
    # 활터지기 한결: 바람빛 띠를 두른 흰 활옷, 한쪽 팔의 가죽 토시
    person("hangyeol", skin("fair", "auburn", e=("teal", .6), A=("white", .82), a=("white", .52), T=("teal", .56), t2=("teal", .3), R=("red", .54), G=("gold", .64), L=("leather", .5), l=("leather", .24), N=("navy", .44), n2=("navy", .22)), "short",
           ["hhHhhhHh", "hhhhHhhh", "TTTTTTTT", "hsshhssh", "swessews", "sSsnnsSs", "sssssdss", "ssmmmsss"],
           ["TAAssAAT", "LTAAsATA", "ALTAATAA", "AALTTAAa", "aAALTAAA", "AAATLAAa", "aATAALAA", "RRRGGRRR", "ATAAAATA", "ATaAAaTA", "ATAAAATA", "TTTttTTT".replace("t", "T")],
           ["TAAAAAAT", "ATAAAALA", "AATAALAA", "AAATLAAA", "AAALTAAA", "AALAATAA", "ALAAAATA", "RRRRRRRR", "ATAAAATA", "ATaAAaTA", "ATAAAATA", "TTTTTTTT"],
           ["TAAT", "AAAA", "AaaA", "AAAA", "AAAA", "AaaA", "AAAA", "RRRR", "ATTA", "AaaA", "AAAA", "TTTT"], "AAAAAALLLLss", "TA..aTLlL...", "NNNNNNNNllll", "AAT.....LL..")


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
    # 권능의 스승이 짚은 지팡이
    p = new("skill_hand", hand=True, tilt=72); p.box(0, 1, 0, 1.3, 28, 1.3, "wood", .4).box(0, 15.6, 0, 2.6, 1.4, 2.6, "gold", .55).box(0, 19.4, 0, 3.4, 3.4, 3.4, "gem", .65, ("y", 45), glow=12).box(0, 22, 0, 1.8, 2, 1.8, "gem", .85, ("y", 45), glow=12).box(0, -12.8, 0, 1.9, 1.4, 1.9, "gold", .5)
    for e in (-1, 1): p.box(e * 2.5, 18.6, 0, .9, 5.4, 1.1, "gold", .6, ("z", e * -22.5)).box(0, 18.6, e * 2.5, 1.1, 5.4, .9, "gold", .52, ("x", e * 22.5))
    # 야생 길잡이의 활
    p = new("wild_hand", hand=True, tilt=72); p.box(0, 0, 0, 1.6, 5, 1.8, "leather", .4)
    for e in (-1, 1): p.box(0, e * 5.4, -.4, 1.2, 7, 1.4, "wood", .55, ("x", e * -22.5)).box(0, e * 10.6, 1.7, 1, 6, 1.1, "wood", .65, ("x", e * -22.5)).box(0, e * 12.8, 3.6, 1.2, 1.4, 1.2, "gold", .55)
    p.box(0, 0, 3.9, .3, 25, .3, "cream", .8)
    # 순찰대장 가온: 깃 달린 투구, 어깨 갑옷, 깃발 단 창
    p = new("gaon_head"); p.box(0, 32.2, 0, 9.2, 2, 9.2, "steel", .5).box(0, 33.8, 0, 7.4, 1.6, 7.6, "steel", .66).box(0, 31, 0, 9.6, 1, 9.6, "gold", .5).box(0, 35.4, .6, 1.8, 2.4, 8, "red", .5).box(0, 36.6, 2.6, 1.4, 2, 6.6, "red", .65).box(0, 33.6, 5.6, 1.4, 5, 1.6, "red", .42).box(0, 29.4, -4.9, 1.1, 3, .7, "steel", .6)
    for e in (-1, 1): p.box(e * 4.7, 28.4, .6, .7, 5, 6, "steel", .42).box(e * 6.4, 24.4, 0, 5, 1.8, 5.8, "steel", .6).box(e * 7.2, 23, 0, 4.4, 1.6, 5.2, "steel", .45).box(e * 6.4, 25.5, 0, 3.4, .7, 4, "gold", .55)
    p = new("gaon_hand", hand=True, tilt=72); p.box(0, 2, 0, 1.2, 30, 1.2, "wood", .45).box(0, 18.4, 0, 2.2, 1.4, 2.2, "gold", .55).box(0, 20.8, 0, 2.4, 4, .9, "steel", .7).box(0, 23, 0, 1.2, 1.8, .7, "steel", .9).box(3.6, 13.6, 0, 6.4, 7, .4, "red", .5).box(6.6, 9.8, 0, 1.6, 1.6, .4, "red", .36).box(2, 9.8, 0, 2.4, 1.6, .4, "red", .36).box(3.6, 13.8, 0, 2.2, 2.2, .7, "gold", .65)
    # 종지기 온새: 쪽머리와 비녀, 숄 매듭, 손종
    p = new("onsae_head"); p.box(0, 27.4, 5, 4.4, 4, 2.8, "white", .55).box(0, 27.4, 6.4, 2.8, 2.6, 1, "white", .75).box(0, 27.8, 5.4, 8.6, .8, .8, "gold", .55).box(4.6, 27.8, 5.4, 1.3, 1.3, 1.3, "wine", .6).box(0, 32, 0, 8.7, .7, 8.7, "white", .5)
    p.box(0, 23.4, 0, 9.4, 1.6, 5.6, "fur", .6).box(0, 21.6, -2.6, 2, 2, .9, "gold", .6)
    for e in (-1, 1): p.box(e * 1.4, 19.6, -2.7, 1.3, 3.4, .5, "fur", .5, ("z", e * 22.5)).box(e * 5, 21.8, 0, 3.8, 3.4, 5.4, "fur", .5)
    p = new("onsae_hand", hand=True, tilt=72); p.box(0, 0, 0, 1.1, 4.4, 1.1, "wood", .45).ring(-2.8, 1.4, 1, "gold", .75).ring(-4.2, 2.1, 2, "gold", .62).ring(-6, 2.7, 1.8, "gold", .52).ring(-7.3, 3.3, .9, "gold", .4).box(0, -8.2, 0, 1.4, 1.4, 1.4, "dark", .4)
    # 떠난 기사 도담: 두건, 한쪽만 남은 뿔 어깨, 부러진 검
    p = new("dodam_head"); p.box(0, 32.4, .4, 9.2, 1, 9.4, "wine", .3).box(0, 28.4, 4.7, 9.2, 8.6, 1.2, "wine", .26).box(0, 23.8, 1, 9.8, 1.8, 6.4, "wine", .34)
    for e in (-1, 1): p.box(e * 4.6, 28.8, 1, .9, 7.4, 7.6, "wine", .3)
    p.box(6.8, 24.2, 0, 5.4, 2.2, 6, "dark", .6).box(7.6, 22.4, 0, 4.4, 1.8, 5.4, "dark", .42).box(8.8, 26.8, 0, 1.6, 4.4, 1.6, "dark", .75, ("z", -22.5)).box(6.6, 25.5, -1.4, 2.6, .4, .6, "glow", .3, glow=12).box(7.8, 23, -3, .5, 1.8, .4, "glow", .3, glow=12)
    p = new("dodam_hand", hand=True, tilt=60); p.box(0, -1, 0, 1.4, 6, 1.4, "leather", .35).box(0, -4.4, 0, 2, 1.4, 2, "dark", .6).box(0, 2.6, 0, 7, 1.4, 1.8, "dark", .55).box(0, 7.6, 0, 3, 9, .9, "steel", .4).box(-.6, 12.8, 0, 1.6, 2.2, .8, "steel", .5).box(.9, 12.4, 0, .9, 1, .7, "steel", .6).box(0, 6.4, 0, .6, 6, 1.1, "glow", .3, glow=12)
    # 숲 학자 이든: 둥근 안경, 잎 관, 화분을 얹은 배낭, 책
    p = new("iden_head")
    for e in (-1, 1): p.box(e * 2, 26.6, -4.35, 2.7, .3, .3, "gold", .5).box(e * 2, 28.4, -4.35, 2.7, .3, .3, "gold", .5).box(e * 3.2, 27.5, -4.35, .3, 1.8, .3, "gold", .5).box(e * .8, 27.5, -4.35, .3, 1.8, .3, "gold", .5).box(e * 4.2, 28.2, -2, .3, .4, 4.8, "gold", .5)
    p.box(0, 30.8, 0, 8.8, .8, 8.8, "wood", .45)
    for i, (x, z, a) in enumerate(((-4.4, -3, 22.5), (4.4, -3, -22.5), (-4.6, 1.4, 45), (4.6, 1.4, -45), (-1.6, -4.6, 0), (1.8, -4.6, 22.5))): p.box(x, 32, z, 1.4, 2.6, .8, "green", .5 + i % 3 * .12, ("z", a))
    p.box(0, 18.4, 4.8, 7.6, 9, 4.8, "hide", .5).box(0, 23, 5, 8, 1.2, 5.2, "leather", .45).box(-1.6, 24.8, 5, 3, 2.4, 3, "red", .36).box(-1.6, 27, 5, 3.6, 2.4, 3.6, "green", .55).box(-1.6, 28.8, 5, 1.6, 1.6, 1.6, "rose", .7).box(2.6, 25.4, 5, 1.6, 3.4, 1.6, "paper", .7).box(0, 17.6, 7.4, 4.6, 3.6, 1, "leather", .5)
    p = new("iden_hand", hand=True, tilt=40); p.box(0, 1.4, 0, 5.6, 7.6, 1.6, "paper", .6).box(0, 1.4, .95, 6.2, 8.2, .5, "moss", .45).box(0, 1.4, -.95, 6.2, 8.2, .5, "moss", .45).box(-3, 1.4, 0, .6, 8.2, 2.2, "moss", .32).box(.4, 1.8, 1.3, 2.4, 2.4, .3, "gold", .65)
    # 꽃무녀 하린: 꽃 화관과 늘어진 끈, 방울대
    p = new("harin_head"); p.box(0, 32.2, 0, 8.8, .8, 8.8, "gold", .55).box(0, 34, -2.8, 3, 3, 1.6, "rose", .7).box(0, 34, -3.8, 1.2, 1.2, .6, "gold", .8)
    for e in (-1, 1): p.box(e * 2.9, 33.6, -2.6, 2.4, 2.4, 1.4, "white", .8, ("z", e * 22.5)).box(e * 4.4, 33, -.4, 1.4, 2, 2, "rose", .55).box(e * 4.7, 29, -1.6, .5, 6.4, 1, "red", .55).box(e * 4.7, 25.4, -1.6, .8, 1, 1.2, "gold", .65).box(e * 2.6, 19.4, -2.7, 1.1, 5, .4, "red", .55)
    p.box(0, 21.8, -2.8, 4.6, 1.8, .7, "red", .6).box(0, 21.8, -3.2, 1.4, 1.6, .5, "gold", .65).box(0, 19.4, 2.9, 3, 11, .8, "black", .35).box(0, 14.4, 3.1, 3.4, 1, 1, "red", .55)
    p = new("harin_hand", hand=True, tilt=60); p.box(0, 1, 0, 1, 11, 1, "red", .5).box(0, -5, 0, 1.5, 1.2, 1.5, "gold", .6).box(0, 7, 0, 5, .7, .7, "gold", .6).box(0, 7, 0, .7, .7, 5, "gold", .6).box(0, 10, 0, 1.8, 1.8, 1.8, "gold", .75)
    for x, z in ((-2.5, 0), (2.5, 0), (0, -2.5), (0, 2.5)): p.box(x, 5.8, z, 1.6, 1.6, 1.6, "gold", .7).box(x, 8.4, z, 1.4, 1.4, 1.4, "gold", .55)
    p.box(.9, -6.6, 0, .5, 4.4, 1, "rose", .6).box(-.9, -7.2, 0, .5, 5.6, 1, "white", .7)
    # 등대지기 노을: 챙 넓은 비모자, 큰 등불
    p = new("noeul_head"); p.box(0, 31.6, .8, 11.6, .9, 12.4, "straw", .5).box(0, 33, 0, 8.8, 2.2, 8.8, "straw", .6).box(0, 34.6, 0, 6.8, 1.4, 6.8, "straw", .7).box(0, 30.6, 6.4, 9.6, 1.6, 1.6, "straw", .42).box(0, 32.6, 0, 9, .7, 9, "navy", .4).box(0, 23.8, 0, 9.2, 1.8, 5.6, "navy", .5).box(0, 24.4, 2.6, 7, 2.8, 1.4, "straw", .5)
    p.ring(14.8, 2.4, 1.2, "cream", .5, x=-4.8)
    p = new("noeul_hand", hand=True, tilt=72); p.box(0, -1, 0, .8, 1, 4.4, "dark", .5).box(0, -2.6, 2, .7, 3, .7, "dark", .45).box(0, -2.6, -2, .7, 3, .7, "dark", .45).ring(-4.2, 2.7, 1, "gold", .5).box(0, -7.4, 0, 3.4, 5.4, 3.4, "glow", .75, glow=15).ring(-10.6, 3, 1.2, "gold", .42)
    for e in (-1, 1):
        for g in (-1, 1): p.box(e * 2.1, -7.4, g * 2.1, .6, 5.4, .6, "gold", .5)
    # 유적 사냥꾼 라온: 두건, 고글, 말아 멘 지도, 곡괭이
    p = new("raon_head"); p.box(0, 32, .2, 9, 1.8, 9, "cream", .62).box(0, 30.4, 0, 9.2, 1.4, 9.2, "cream", .46).box(0, 29.6, 5, 4, 3, 1.4, "cream", .5).box(-1.4, 26, 5.4, 1.8, 5.4, .8, "cream", .55, ("z", 22.5)).box(1.4, 25.6, 5.4, 1.8, 6, .8, "cream", .44, ("z", -22.5)).box(0, 31, -4.8, 1.4, .7, .6, "gold", .5)
    for e in (-1, 1): p.box(e * 2.1, 31, -5, 3, 2.4, 1.2, "leather", .45).box(e * 2.1, 31, -5.7, 2, 1.5, .5, "gem", .5)
    p.box(0, 20.4, 3.8, 14, 2.8, 2.8, "paper", .6, ("z", 22.5)).box(0, 20.4, 3.8, 2, 3.2, 3.2, "red", .5, ("z", 22.5))
    p = new("raon_hand", hand=True, tilt=40); p.box(0, 3.4, 0, 1.3, 17, 1.3, "wood", .5).box(0, 12, 0, 2, 2.2, 2.6, "gold", .5).box(0, 12.2, -3.4, 1.4, 1.8, 5, "steel", .6, ("x", -22.5)).box(0, 12.2, 3.4, 1.4, 1.8, 5, "steel", .5, ("x", 22.5)).box(0, 10.4, -6.4, 1, 1.4, 2.4, "steel", .8, ("x", -45)).box(0, 10.4, 6.4, 1, 1.4, 2.4, "steel", .7, ("x", 45)).box(0, -4.6, 0, 1.7, 1.6, 1.7, "leather", .4)
    # 기록관 누리: 용뼈 관, 가슴까지 내려온 수염, 등에 진 큰 책, 뼈 지팡이
    p = new("nuri_head"); p.box(0, 31.8, 0, 8.9, 1.2, 8.9, "paper", .5).box(0, 33, -4.2, 1.8, 3, 1.2, "paper", .7).box(0, 31.8, -4.8, 1.4, 1.4, .6, "purple", .75, glow=8)
    for e in (-1, 1): p.box(e * 3, 33.2, -3.8, 1.3, 2.6, 1.1, "paper", .62, ("z", e * -22.5)).box(e * 5, 33.8, .6, 1.6, 4.8, 1.8, "paper", .55, ("z", e * -22.5)).box(e * 6.2, 36.8, .6, 1.1, 2.6, 1.3, "paper", .75).box(e * 6.2, 24.2, 0, 4.4, 1.6, 5.4, "paper", .5).box(e * 7, 25.6, 0, 1.2, 1.6, 1.2, "paper", .7)
    p.box(0, 23.4, -4.4, 5.4, 3.4, 1.4, "white", .6).box(0, 20.8, -4.2, 4, 3, 1.3, "white", .5).box(0, 18.4, -3.9, 2.4, 2.6, 1.1, "white", .42).box(0, 19, 4, 7.6, 10, 2.8, "paper", .55).box(0, 19, 5.6, 8.2, 10.6, .6, "purple", .4).box(0, 19, 2.5, 8.2, 10.6, .6, "purple", .34).box(0, 18.6, 6, 3.4, 3.4, .5, "gold", .6)
    p = new("nuri_hand", hand=True, tilt=72); p.box(0, 1, 0, 1.5, 27, 1.5, "paper", .5).box(0, 6, 0, 2.1, 1.2, 2.1, "leather", .4).box(0, 11, 0, 2.1, 1.2, 2.1, "leather", .4).box(0, 16.8, -.4, 4, 4, 4.8, "paper", .62).box(0, 15.8, -3.6, 2.8, 2, 2.4, "paper", .54)
    for e in (-1, 1): p.box(e * 2.6, 19.4, 1, 1, 4.4, 1.2, "paper", .74, ("z", e * -22.5)).box(e * 1.5, 17.2, -2.7, 1, 1, .5, "purple", .8, glow=12)
    # 늙은 대장장이 모루: 이마 띠와 보안경, 등에 진 모루, 달군 집게
    p = new("moru_head"); p.box(0, 30.8, 0, 8.8, 1.4, 8.8, "red", .36).box(0, 23.2, -4.5, 6, 3.4, 1.4, "white", .55).box(0, 20.6, -4.4, 4.4, 3, 1.3, "white", .46).box(0, 18.6, -4.2, 2.4, 1.6, 1.1, "white", .38)
    for e in (-1, 1): p.box(e * 2, 31, -4.8, 2.8, 2.2, 1, "dark", .5).box(e * 2, 31, -5.3, 1.8, 1.3, .5, "glow", .4, glow=6).box(e * 3, 19, 3, 1.2, 9, 1, "leather", .4)
    p.box(0, 21.4, 5.6, 11, 2.6, 5, "steel", .46).box(6.6, 21.8, 5.6, 3, 1.6, 3, "steel", .6).box(0, 19, 5.4, 4.4, 2.6, 3.4, "steel", .34).box(0, 17, 5.4, 7, 1.8, 4.4, "steel", .42).box(-2.6, 23, 5.6, 3.4, .8, 1.4, "glow", .35, glow=12)
    p = new("moru_hand", hand=True, tilt=50)
    for e in (-1, 1): p.box(e * .7, 1, 0, .8, 11, .9, "dark", .5).box(e * 1.2, 8, 0, .9, 4, 1, "dark", .6)
    p.box(0, 4, 0, 2.6, 1.2, 1.4, "steel", .6).box(0, 10.6, 0, 2, 4.4, 2, "glow", .3, glow=15).box(0, 13.4, 0, 1.4, 1.8, 1.4, "glow", .6, glow=15)
    # 밭지기 이랑: 수건을 두른 밀짚모자, 호박을 담은 바구니, 호미
    p = new("irang_head"); p.ring(31.6, 7.6, .9, "straw", .5).ring(32.9, 5, 1.9, "straw", .6).ring(34.4, 3.6, 1.2, "straw", .7).box(0, 32.3, 0, 9.6, .8, 9.6, "rose", .5).box(3.6, 33.4, -4.6, 1.8, 1.8, .9, "gold", .8).box(2, 33.2, -4.8, 1.3, 1.3, .7, "white", .8)
    for e in (-1, 1): p.box(e * 4.4, 27, -.6, .5, 7.6, 2.4, "rose", .5).box(e * 2.8, 19, 2.7, 1.1, 9, .8, "wood", .4)
    p.box(0, 23.4, -2.2, 4, 1.4, 4.6, "rose", .56).box(0, 17.4, 5.2, 8, 6.4, 5, "wood", .56).box(0, 20.8, 5.2, 8.8, 1, 5.8, "wood", .7).box(-1.8, 22.4, 5.2, 3.8, 3, 3.8, "gold", .4).box(-1.8, 24.4, 5.2, .9, 1.4, .9, "moss", .5).box(2.2, 22.6, 5.4, 1.4, 4.4, 1.4, "red", .75, ("z", -22.5)).box(3, 25, 5.4, 1.8, 2, 1.8, "green", .6)
    p = new("irang_hand", hand=True, tilt=72); p.box(0, 4, 0, 1.2, 26, 1.2, "wood", .5).box(0, 16.6, -.6, 1.8, 1.8, 2.6, "dark", .5).box(0, 15.4, -3.6, 4.6, 1, 4.8, "steel", .5, ("x", 22.5)).box(0, 14, -5.8, 4.8, .8, 1.6, "steel", .8, ("x", 22.5)).box(0, 1, 0, 1.6, 2.4, 1.6, "rose", .5)
    # 떠돌이 사냥꾼 억새: 털 두건, 억새 이삭, 훈제 고기를 매단 짐
    p = new("eoksae_head"); p.box(0, 32.4, .6, 9.4, 1.8, 9.4, "fur", .5).box(0, 28.6, 4.8, 9.4, 7.6, 1.4, "fur", .4).box(0, 34, 1, 7, 1.6, 7, "fur", .62).box(0, 31.4, -4.4, 9.2, 1.2, 1.2, "fur", .74)
    for e in (-1, 1): p.box(e * 4.8, 29.4, 1, 1, 6, 7, "fur", .44).box(e * 3.2, 35.4, .4, 2.2, 2.4, 1.4, "fur", .56).box(e * 5.4, 23.8, 0, 5, 2.2, 6, "fur", .5)
    for i, (x, a) in enumerate(((3.6, -22.5), (5, -22.5), (4.4, 0))): p.box(x, 35 + i * .6, 3 + i * .8, .4, 7, .4, "straw", .5, ("z", a)).box(x + (1.7 if a else 0), 39 + i * .6, 3 + i * .8, 1.2, 4.2, 1.2, "cream", .7, ("z", a))
    p.box(0, 20.4, 4.8, 9.4, 1.4, 1.4, "wood", .4)
    for x, t in ((-3.2, .34), (0, .44), (3.2, .36)): p.box(x, 19.1, 4.8, .4, 1.8, .4, "straw", .5).box(x, 16.6, 4.8, 2.2, 3.8, 2, "red", t).box(x, 14.4, 4.8, 1, 1.2, 1, "cream", .8)
    p = new("eoksae_hand", hand=True, tilt=40); p.box(0, -.6, 0, 1.4, 5.4, 1.4, "leather", .4).box(0, 2.6, 0, 1.8, .9, 2.4, "gold", .5).box(0, 7.4, -.8, .9, 9, 4.4, "steel", .5).box(0, 7.4, -3.3, .5, 9, .9, "steel", .85).box(0, 12.4, .2, .9, 1.4, 2.4, "steel", .6).box(0, -3.8, 0, 1.8, 1.2, 1.8, "cream", .7)
    # 그물 깁는 여울: 물새 깃을 꽂은 두건, 어깨에 걸친 그물, 낚싯대
    # 활터지기: 깃 꽂은 머리띠와 등의 화살통, 활
    p = new("hangyeol_head"); p.box(0, 30, 0, 8.8, 1.1, 8.8, "teal", .5).box(4.7, 32.4, 1.2, .5, 5.4, 1.6, "white", .8, ("x", -22.5)).box(4.7, 31.8, 2.8, .5, 4, 1.4, "red", .6, ("x", -45)).box(0, 29.8, 4.8, 1.8, 1.8, .8, "gold", .6)
    p.box(1.6, 19.2, 4, 3.6, 9.6, 3, "leather", .45).box(1.6, 23.6, 4, 4, 1.1, 3.4, "gold", .55).box(1.6, 15, 4, 4, 1, 3.4, "leather", .3)
    for ax, az in ((.6, 3.4), (2.4, 3.6), (1.4, 4.8)): p.box(ax, 26, az, .5, 5, .5, "wood", .6).box(ax, 28, az, 1.4, 2, .4, "white" if ax > 1 else "red", .7)
    p = new("hangyeol_hand", hand=True, tilt=70); p.box(0, 0, 0, 1.4, 4, 1.4, "leather", .45)
    for e in (-1, 1): p.box(0, e * 4.4, -.5, 1.1, 5.4, 1.1, "wood", .5).box(0, e * 8.6, .6, 1, 4, 1, "wood", .62).box(0, e * 11, 1.9, .9, 2, .9, "gold", .6)
    p.box(0, 0, 2.2, .25, 22, .25, "cream", .85)
    p = new("yeoul_head"); p.box(0, 32.2, 0, 8.9, 1, 8.9, "teal", .5).box(0, 30.8, 0, 8.8, 1.2, 8.8, "teal", .36).box(4.8, 34.4, 1, .5, 5.4, 1.6, "white", .8, ("x", -22.5)).box(4.8, 33.6, 2.6, .5, 4.4, 1.4, "blue", .7, ("x", -45)).box(4.8, 31.2, 0, .8, 1.8, 1.8, "gem", .7, glow=5)
    p.box(0, 27.2, 4.8, 3, 9, 1.4, "green", .5).box(0, 22.2, 4.9, 2.4, 1, 1.8, "gem", .6)
    for i in range(5): p.box(-5.4 + i * 2.7, 23.6 - i * 1.7, -2.7, .5, 5.4, .5, "cream", .6, ("z", 45)).box(-5.4 + i * 2.7, 23.6 - i * 1.7, -2.8, .5, 5.4, .5, "cream", .45, ("z", -45))
    for i in range(4): p.box(-4.4 + i * 2.9, 20 - i * 1.6 + 2, 3 if i < 3 else 2.8, 2.4, 2.4, .7, "paper", .4 + i * .08, ("z", 45))
    for x, y, m in ((-6.2, 22.8, "red"), (-1, 20, "gold"), (4.2, 17, "red")): p.box(x, y, -3.1, 1.6, 1.6, 1.2, m, .6)
    p = new("yeoul_hand", hand=True, tilt=60); p.box(0, 2, 0, 1.2, 10, 1.2, "wood", .4).box(0, 11, 0, .9, 10, .9, "wood", .55).box(0, 19, 0, .6, 8, .6, "wood", .7).box(0, -1.6, 0, 1.7, 3, 1.7, "teal", .5).box(1, 3.6, 0, 1.6, 2, 2, "gold", .55).box(0, 22.4, -1.6, .25, .25, 3.4, "cream", .8).box(0, 16.6, -3.2, .25, 11.8, .25, "cream", .8).box(0, 10, -3.2, 1.2, 1.6, 1.2, "red", .6)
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
    hand = props.get(role + "_hand"); T = rotm("x", 18) if hand else np.eye(3); pivot = np.array([5, 22, 0.0])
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
PEOPLE = ("gaon", "onsae", "dodam", "iden", "harin", "noeul", "raon", "nuri", "moru", "irang", "eoksae", "yeoul", "hangyeol")


def portrait(role):
    """대화 창의 메달에 놓을 얼굴"""
    im = Image.open(PACK / f"textures/entity/npc/{role}.png"); f = im.crop((8, 8, 16, 16)); o = im.crop((40, 8, 48, 16)); f.paste(o, (0, 0), o)
    f.resize((16, 16), Image.NEAREST).save(PACK / f"textures/item/npc/{role}_face.png")
    for p, body in ((f"models/item/npc/{role}_face.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"jhrpg:item/npc/{role}_face"}, "display": {"gui": {"scale": [1.9, 1.9, 1.9]}}}), (f"items/npc/{role}_face.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/npc/{role}_face"}, "oversized_in_gui": True})):
        (PACK / p).write_text(json.dumps(body, separators=(",", ":")), encoding="utf-8", newline="\n")


def job(a): return render(*a)


def main():
    for f in (smith, merchant, guide, teacher, clerk, jeweler, ranger, ferryman, people): f()
    p = props()
    for r in ("quest",) + PEOPLE: portrait(r)
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(8) as ex: ims = list(ex.map(job, [(r, p, y) for rs in (ROLES, PEOPLE) for y in (28, 205) for r in rs]))
    sheet = Image.new("RGB", (300 * 8, (len(ims) + 7) // 8 * 480))
    for i, im in enumerate(ims): sheet.paste(im, (i % 8 * 300, i // 8 * 480))
    (ROOT / "build").mkdir(exist_ok=True); sheet.save(ROOT / "build/npc_preview.png")


if __name__ == "__main__": main()
