"""방어구에서 튀어나온 입체 장식(어깨·허리·등)을 아이템 모델로 생성한다. 갑옷을 입으면 플러그인(ArmorModels)이 붙인다.
출력: 리소스팩의 armor/deco_<세트>, armor/deco_<세트>_sneak (웅크린 자세). 플레이어에게 올라탄 거치대가 머리에 쓴다
사용법 (MNSEVER 폴더에서):  python tools/gen_armor_deco.py   (gen_armor.py 를 먼저 돌린 뒤)
미리보기: build/armor.png (장식까지 입은 모습)

좌표: 스킨 칸. 발바닥 y=0, 몸 가운데 x=8, 앞은 -z (그래서 x 가 작은 쪽이 왼팔). 입은 갑옷의 바깥 면은 몸통 x 3~13, 팔 x -1~5, z ±3, 어깨 위 y=25.
장식 그림의 모든 도트는 MARK 색 표시를 달고, 리소스팩의 item 셰이더가 카메라에 붙은 표시 도트를 지운다 (1인칭 시야를 가리지 않게).
"""
import numpy as np
from PIL import Image

import gen_armor as ga
import gen_greatsword as gs
from gen_armor import BLOOD, BLUE, BONE, FIRE, GOLD, HOT, ICE, LEAF, LOOK, NAVY, NIGHT, RED, ROSE, SILVER, SOOT, STEEL, VOID, WOOD
from gen_items import PACK, ROOT, write_json

MARK = (5, 10, 7)                                                # 색의 아래 4비트. packs/rpg/assets/minecraft/shaders/core/item.fsh 와 같아야 한다
UNIT = 0.9375                                                    # 플레이어는 스킨 칸보다 조금 작게 그려진다
STAND, STAND_SNEAK = 1.8, 1.5                                    # 올라탄 거치대의 발 높이 (서 있을 때, 웅크렸을 때)
HEAD = 1.501 - 1 / 16 + 0.25                                     # 거치대의 발에서 머리에 쓴 아이템의 가운데까지 (블록)
WORN = 0.625                                                     # 머리에 쓴 아이템이 그려지는 크기
DOWN, LEAN = 5.2, -28.65                                         # 웅크릴 때 몸통이 내려가고 숙는 정도 (바닐라와 같게)


class Deco(ga.Helm):
    """뼈마다 나눠 담는 큐브 모음. 어깨는 바깥으로 기울고 허리판은 벌어진다"""
    SIZE = 256
    BONES = {"body": ((8, 24, 0), (0, 0, 0)), "sh_l": ((3, 24, 0), (0, 0, 9)), "sh_r": ((13, 24, 0), (0, 0, -9)),
             "hip_f": ((8, 13.5, -3), (14, 0, 0)), "hip_b": ((8, 13.5, 3), (-14, 0, 0))}

    def __init__(self): super().__init__(); self.on, self.bones = "body", []

    def box(self, *a, **kw):
        super().box(*a, **kw); self.bones.append(self.on)

    def pair(self, x0, y0, z0, x1, *more, **kw):
        """양쪽에 하나씩. 어깨면 sh_r / sh_l 로 나눈다"""
        for side in "rl": self.one(side, x0, y0, z0, x1, *more, **kw)

    def one(self, side, x0, y0, z0, x1, *more, **kw):
        keep = self.on
        if keep == "sh": self.on = "sh_" + side
        if side == "l": self.box(x0, y0, z0, x1, *more, **kw)
        else: self.box(16 - x1, y0, z0, 16 - x0, *more, **kw)
        self.on = keep

    def model(self, name):
        """뼈의 기울기는 큐브마다 적는다. 아이템 모델의 칸(-16~32)에 들어오게 아래로 8, 뒤로 8 옮긴다"""
        els = []
        for e, b in zip(self.els, self.bones):
            (ox, oy, oz), turn = self.BONES[b]; move = lambda v: [round(v[0], 3), round(v[1] - 8, 3), round(v[2] + 8, 3)]
            el = {**e, "from": move(e["from"]), "to": move(e["to"])}
            for axis, a in zip("xyz", turn):
                if a: el["rotation"] = {"origin": [ox, oy - 8, oz + 8], "axis": axis, "angle": a}
            els.append(el)
        return {"credit": f"정현공책RPG {name}", "texture_size": [self.SIZE] * 2, "textures": {k: f"jhrpg:item/armor/{name}" for k in ("main", "particle")}, "elements": els}

    def save(self, name):
        px = self.img; on = px[..., 3] > 0
        for i, v in enumerate(MARK):                             # 가장 가까운 표시 색으로
            c = px[..., i].astype(int); px[..., i] = np.where(on, np.clip(np.round((c - v) / 16), 0, 15) * 16 + v, 0)
        Image.fromarray(px).save(PACK / f"textures/item/armor/{name}.png")
        model = self.model(name); pivot, mid = np.array([0, 24, 0]), np.array([0, 16, 0])  # 몸통이 숙는 자리, 모델의 가운데 (발바닥에서 잰 칸)
        for tail, stand, down, lean in (("", STAND, 0, 0), ("_sneak", STAND_SNEAK, DOWN, LEAN)):
            at = (pivot + gs.rot(lean, 0, 0) @ (mid - pivot) - (0, down, 0)) * UNIT - (0, (stand + HEAD) * 16, 0)
            head = {"head": {"rotation": [lean, 0, 0], "translation": [round(v / WORN, 3) for v in at], "scale": [UNIT / WORN] * 3}}
            write_json(PACK / f"models/item/armor/{name}{tail}.json", {**model, "display": head} if not tail else {"parent": f"jhrpg:item/armor/{name}", "display": head})
            write_json(PACK / f"items/armor/{name}{tail}.json", {"model": {"type": "minecraft:model", "model": f"jhrpg:item/armor/{name}{tail}"}})
        return model


def emblem(ramp, *rows):
    """바깥 면에 도트 그림을 새긴다 (글자 1칸 = 1도트, '.' 은 비움, 숫자는 밝기)"""
    def deco(d, x, y, put):
        if d not in ("east", "west"): return
        X, Y = (x * ga.K).astype(int), (y * ga.K).astype(int); w = X.max() + 1; ox, oy = (w - len(rows[0])) // 2, (Y.max() + 1 - len(rows)) // 2
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch != ".": put((X == i + ox) & (Y == j + oy), ramp, int(ch) / 9)
    return deco


def rim(ramp, tone=0.7, at="low"):
    """판 가장자리에 두른 테"""
    def deco(d, x, y, put):
        if d in ("up", "down"): return
        put(y > y.max() - 0.4 if at == "low" else y < 0.6, ramp, tone)
    return deco


def deco(s):
    d = Deco(); main, cloth, trim, gem = LOOK[s]
    if s == "novice":                                            # 겹친 가죽 어깨, 허리 주머니, 등에 멘 담요
        d.on = "sh"
        d.pair(-1.6, 23, -3.6, 4.4, 25, 3.6, main, lo=0.2, hi=0.55, deco=rim(BONE, 0.7)); d.pair(-1.9, 24.6, -3.9, 4.6, 26, 3.9, main, lo=0.45, hi=0.85)
        d.one("l", -2.2, 25.6, -3.1, 3.6, 26.9, 3.1, main, lo=0.55, hi=0.95); d.one("l", -2.4, 21.2, -3.2, -1.2, 25, 3.2, main, lo=0.3, hi=0.75, deco=emblem(LEAF, "...88...", "..8778..", ".877668.", ".876658.", "..8655..", "...85...", "...7....", "..7....."))
        d.on = "body"
        d.box(2.2, 13.8, 3.1, 13.8, 17.2, 6.5, LEAF, 0.3, 0.8); d.pair(1.8, 14.3, 3.6, 2.4, 16.7, 6, BONE, lo=0.4, hi=0.8)
        for x in (4, 10.6): d.box(x, 13.5, 2.9, x + 1.4, 17.5, 6.8, WOOD, 0.3, 0.8)
        d.box(9.6, 12.2, -4.7, 12.6, 15.4, -3, WOOD, 0.35, 0.8); d.box(9.4, 14.2, -4.95, 12.8, 15.7, -3, WOOD, 0.6, 1); d.box(10.7, 13.6, -5.2, 11.5, 14.6, -4.8, trim, 0.6, 1)
        d.box(3.6, 12.6, -4.2, 5.6, 14.8, -3, WOOD, 0.3, 0.7)
    elif s == "patrol":                                          # 겹친 강철 어깨판, 왼쪽에 푸른 문장 방패, 허리 가죽판
        d.on = "sh"
        d.pair(-1.7, 21.8, -3.6, 3.2, 23.6, 3.6, main, lo=0.2, hi=0.55, deco=rim(SILVER)); d.pair(-2, 23.2, -3.9, 4, 25, 3.9, main, lo=0.35, hi=0.75, deco=rim(SILVER)); d.pair(-1.8, 24.8, -3.7, 4.6, 26.4, 3.7, main, lo=0.55, hi=0.95)
        d.pair(-0.6, 26.2, -2.5, 3.6, 27.1, 2.5, SILVER, lo=0.6, hi=0.95)
        d.one("l", -3, 21, -2.8, -1.9, 26.8, 2.8, BLUE, lo=0.4, hi=0.8, deco=emblem(SILVER, "8888888", "8..8..8", "8..8..8", "8888888", "8..8..8", "8..8..8", ".8.8.8.", "..888..")); d.one("l", -2.8, 20, -1.6, -1.9, 21.2, 1.6, SILVER, lo=0.5, hi=0.8)
        d.on = "body"; d.box(6.4, 13.6, -4, 9.6, 16.4, -3, GOLD, 0.4, 0.9)
        for on, z in (("hip_f", -1), ("hip_b", 1)):
            d.on = on; za, zb = sorted((z * 3.1, z * 4))
            for x in (3.2, 9.4): d.box(x, 9.8, za, x + 3.4, 14, zb, WOOD, 0.3, 0.75, deco=rim(GOLD, 0.8)); d.box(x + 0.8, 9.1, za, x + 2.6, 9.9, zb, WOOD, 0.2, 0.4)
    elif s == "ash":                                             # 모난 돌판 어깨, 틈으로 새는 불씨, 뼈 등줄기
        d.on = "sh"
        d.pair(-1.8, 21.4, -3.6, 3, 23.4, 3.6, main, lo=0.2, hi=0.6, deco=rim(BONE, 0.6)); d.pair(-1.5, 23.3, -3.5, 4, 23.9, 3.5, HOT, lo=0.5, hi=0.75, lit=True); d.pair(-2.4, 23.8, -4, 4.5, 26.2, 4, main, lo=0.35, hi=0.85)
        d.pair(-3, 25.4, -2.9, -0.6, 27.4, 2.9, main, lo=0.5, hi=0.95); d.pair(-3.3, 26.6, -1.7, -1.7, 28.6, 1.7, BONE, lo=0.4, hi=0.9)
        d.one("l", -3.1, 21, -2.6, -2.3, 25.6, 2.6, SOOT, lo=0, hi=0.3, lit=True, deco=emblem(HOT, "....9..", "...89..", "..78...", ".678.8.", ".67788.", "5667778", "5.666.7", ".5..56."))
        d.one("l", -2.4, 25.8, -3.4, 2.4, 27, 3.4, main, lo=0.6, hi=1)
        d.on = "body"
        for q in range(5): d.box(6.8 - 0.1 * q, 22.2 - q * 2.1, 3, 9.2 + 0.1 * q, 23.6 - q * 2.1, 4.9 - 0.2 * q, BONE, 0.45, 0.9)
        for on, z in (("hip_f", -1), ("hip_b", 1)):
            d.on = on; za, zb = sorted((z * 3.1, z * 4.1))
            d.pair(3, 10.8, za, 6.4, 14, zb, main, lo=0.3, hi=0.75); d.pair(3.4, 9.4, za, 5.6, 11, zb, main, lo=0.15, hi=0.45); d.pair(4.1, 12.1, min(za, za + z * 0.4), 5.1, 13.1, max(zb, zb + z * 0.4), BONE, lo=0.6, hi=0.9)
    elif s == "frost":                                           # 털을 두른 은 어깨, 계단진 얼음 결정, 남색 자락
        d.on = "sh"
        d.pair(-1.7, 21.6, -3.6, 3, 23.4, 3.6, NAVY, lo=0.4, hi=0.8, deco=rim(SILVER, 0.8)); d.pair(-2, 23, -3.9, 4.2, 25.6, 3.9, SILVER, lo=0.4, hi=0.85)
        for z in (-4.2, -2, 0.2, 2.4): d.pair(-2.4 + 0.3 * (z in (-4.2, 2.4)), 22.6 + 0.5 * (z in (-2, 2.4)), z, -1.4, 24.6, z + 1.8, SILVER, lo=0.6, hi=1)
        for side, k in (("r", 1), ("l", 1.45)):
            for x, z, t in ((0.4, -0.2, 2.6), (2.4, 1.8, 1.7), (1.6, -2.2, 1.9)):
                h = t * k; d.one(side, x - 1, 25.3, z - 1, x + 1, 25.4 + h * 0.6, z + 1, ICE, lo=0.3, hi=0.65, lit=True); d.one(side, x - 0.55, 25.3 + h * 0.55, z - 0.55, x + 0.55, 25.4 + h, z + 0.55, ICE, lo=0.6, hi=0.95, lit=True)
        d.one("l", -2.9, 20.4, -2.3, -2, 24.4, 2.3, ICE, lo=0.35, hi=0.8, lit=True, deco=emblem(SILVER, "...9...", ".9.9.9.", "..999..", "9999999", "..999..", ".9.9.9.", "...9..."))
        d.on = "body"; d.box(6.7, 13.6, -4.2, 9.3, 16.2, -3, ICE, 0.45, 0.95, True)
        for on, z in (("hip_f", -1), ("hip_b", 1)):
            d.on = on; za, zb = sorted((z * 3.1, z * 3.9))
            d.pair(3, 10.6, za, 6.6, 14, zb, NAVY, lo=0.45, hi=0.9); d.pair(3, 9.9, za, 6.6, 10.7, zb, SILVER, lo=0.7, hi=0.95); d.pair(3, 9.1, za, 5, 10, zb, SILVER, lo=0.5, hi=0.8)
    elif s == "lord":                                            # 끝이 말려 올라간 금 어깨, 왼쪽에 타는 태양, 금 허리판
        d.on = "sh"
        d.pair(-1.8, 20.8, -3.6, 2.8, 22.6, 3.6, NIGHT, lo=0.6, hi=1, deco=rim(GOLD, 0.6)); d.pair(-2.1, 22.4, -3.9, 3.6, 24.2, 3.9, GOLD, lo=0.25, hi=0.65); d.pair(-2.4, 24, -4.2, 4.5, 26, 4.2, GOLD, lo=0.45, hi=0.9)
        d.pair(-3.2, 25, -3.3, -1.4, 27.2, 3.3, GOLD, lo=0.5, hi=0.95); d.pair(-3.7, 26.6, -2, -2.2, 28.6, 2, GOLD, lo=0.7, hi=1); d.pair(-0.8, 25.9, -2.6, 3.4, 26.7, 2.6, NIGHT, lo=0.7, hi=1)
        d.one("l", -3.3, 20.8, -2.8, -2.1, 25, 2.8, GOLD, lo=0.35, hi=0.8, deco=rim(GOLD, 1)); d.one("l", -3.8, 21.6, -1.6, -3.1, 24.4, 1.6, FIRE, lo=0.45, hi=0.95, lit=True)
        d.one("l", -3.1, 27.1, -1.3, -1.6, 29, 0.3, FIRE, lo=0.5, hi=0.8, lit=True); d.one("l", -2.8, 28.8, -0.8, -1.9, 30.2, 0.1, FIRE, lo=0.85, hi=1, lit=True); d.one("l", -1.9, 26.8, 0.4, -0.7, 28.4, 1.8, FIRE, lo=0.6, hi=0.9, lit=True)
        d.on = "body"; d.box(6.2, 13.2, -4.2, 9.8, 16.6, -3, GOLD, 0.4, 0.95); d.box(7, 14, -4.6, 9, 15.8, -4.1, FIRE, 0.5, 0.9, True)
        for on, z in (("hip_f", -1), ("hip_b", 1)):
            d.on = on; za, zb = sorted((z * 3.1, z * 4.1))
            d.pair(3, 10.8, za, 6.2, 14, zb, NIGHT, lo=0.6, hi=1, deco=rim(GOLD, 0.7)); d.pair(3, 9.8, za, 5.2, 10.9, zb, GOLD, lo=0.35, hi=0.7); d.pair(3, 9, za, 4.2, 9.9, zb, GOLD, lo=0.25, hi=0.5)
    else:                                                        # 붉은 빛이 새는 검은 어깨, 왼쪽에 걸린 초승달, 빛나는 등뼈
        d.on = "sh"
        d.pair(-1.8, 20.8, -3.6, 2.8, 22.6, 3.6, VOID, lo=0.4, hi=0.8); d.pair(-1.5, 22.5, -3.5, 3.4, 23, 3.5, BLOOD, lo=0.55, hi=0.7, lit=True); d.pair(-2.2, 22.9, -3.9, 3.8, 24.6, 3.9, VOID, lo=0.55, hi=0.95); d.pair(-1.9, 24.5, -3.7, 4.2, 24.9, 3.7, BLOOD, lo=0.55, hi=0.7, lit=True)
        d.pair(-2.5, 24.8, -4, 4.5, 26.3, 4, VOID, lo=0.65, hi=1); d.pair(-3.2, 25.6, -2.8, -1.2, 27.4, 2.8, VOID, lo=0.7, hi=1)
        d.one("r", -3.6, 26.8, -1.5, -2.2, 28.6, 1.5, VOID, lo=0.8, hi=1); d.one("r", -3.4, 28.4, -0.7, -2.5, 29.4, 0.7, BLOOD, lo=0.6, hi=0.8, lit=True)
        moon = [(-3.2, 20.2, -1.6, 21.2), (-4.2, 20.9, -2.4, 22.1), (-5, 21.8, -3.2, 23.4), (-5.4, 23.2, -3.7, 26.4), (-5, 26.2, -3.4, 28), (-4.3, 27.8, -2.9, 29), (-3.4, 28.8, -2.2, 29.7)]
        for i, (x0, y0, x1, y1) in enumerate(moon): d.one("l", x0, y0, -0.8, x1, y1, 0.8, BLOOD, lo=0.45 + 0.05 * i, hi=0.6 + 0.05 * i, lit=True)
        d.one("l", -3.6, 23.4, -1.3, -2.1, 26, 1.3, ROSE, lo=0.5, hi=0.95, lit=True)
        d.on = "body"
        for q in range(5): d.box(6.7, 22.2 - q * 2.1, 3, 9.3, 23.6 - q * 2.1, 4.6 - 0.15 * q, VOID, 0.7, 1); d.box(7.4, 22.5 - q * 2.1, 4, 8.6, 23.3 - q * 2.1, 5 - 0.15 * q, BLOOD, 0.55, 0.75, True)
        for on, z in (("hip_f", -1), ("hip_b", 1)):
            d.on = on; za, zb = sorted((z * 3.1, z * 4))
            d.pair(3, 10.9, za, 6.4, 14, zb, VOID, lo=0.6, hi=1, deco=rim(BLOOD, 0.55)); d.pair(3, 9.9, za, 5.4, 11, zb, VOID, lo=0.4, hi=0.7); d.pair(3, 9, za, 4.3, 10, zb, BLOOD, lo=0.35, hi=0.5)
    return d


def main():
    views = []
    for row, (s, ids) in enumerate(ga.IDS.items()):
        d = deco(s); m = d.save(f"deco_{s}")
        h = ga.helm(s); qs = ga.worn(*ga.cloth_maps(s, ga.WORN), h.model(ids[0]), Image.fromarray(h.img))
        turn = np.diag([-1.0, 1, -1])                            # 미리보기의 마네킹은 앞이 +z
        for q, e in zip(gs.quads({**m, "elements": [{k: v for k, v in e.items() if k != "rotation"} for e in m["elements"]]}, *[Image.fromarray(d.img)] * 2), [e for e in m["elements"] for _ in e["faces"]]):
            o, a, b, t, lit = q; r = np.eye(3); pin = np.zeros(3)
            if "rotation" in e: k = e["rotation"]; r = gs.rot(*(k["angle"] * (k["axis"] == n) for n in "xyz")); pin = np.array(k["origin"], float) - 8
            qs.append((turn @ (r @ (o - pin) + pin) + (0, 16, 0), turn @ r @ a, turn @ r @ b, t, lit))
        for x, ry in enumerate((-28, 152)):
            r = gs.rot(8, ry, 0); views.append((gs.render(qs, r, r @ np.array([0, -19.0, 0]), (380, 480), 10.5, (152, 156, 162)), row, x))
        print(f"  deco_{s}: 큐브 {len(d.els)}, 뼈 {len(set(d.bones))}")
    sheet = Image.new("RGB", (3 * 760, 2 * 480))
    for v, row, x in views: sheet.paste(v, (row % 3 * 760 + x * 380, row // 3 * 480))
    sheet.save(ROOT / "build/armor.png")


if __name__ == "__main__":
    main()
