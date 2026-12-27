"""정현공책RPG 보스 '잿불 군주 바르칸' 생성기: 1·2단계 모델과 공격 이펙트 4종.

사용법 (MNSEVER 폴더에서):  python tools/gen_ember_lord.py [--preview]
출력: models/boss/jhboss_ember_lord{,2}.bbmodel, models/fx/jhfx_ember_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/ember_lord_*.png

좌표: 앞 = -Z, 보스의 오른손 = +X, 발밑 = 원점. 키 약 38px 로 만들고 게임에서 scale 로 키운다.
회전: 오른손 법칙 그대로, Rz·Ry·Rx 순서 (Blockbench 5 형식 = BetterModel 이 그대로 읽는다).
  x 가 + 이면 아래로 늘어뜨린 팔이 앞으로 올라오고, 몸통은 뒤로 젖혀진다.
공격 애니메이션의 타격 시각(HIT)은 dungeons.yml 의 windup 과 같아야 한다.
"""
import math
import random
import shutil
import sys
from pathlib import Path
import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gen_greatsword as gs
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO, Model

BOSS, FX = ROOT / "models/boss", ROOT / "models/fx"
ATLAS = 512                   # 텍스처 크기
SIDES = ("north", "east", "south", "west", "up", "down")
BONEW = [(52, 36, 34), (88, 66, 56), (128, 102, 84), (170, 144, 116), (208, 186, 152), (236, 222, 192)]
CLOTH = [(26, 8, 14), (44, 12, 18), (70, 18, 22), (98, 26, 26), (128, 40, 32), (160, 60, 42)]
CHAR = [(14, 10, 14), (24, 18, 22), (36, 28, 32), (52, 42, 44), (74, 62, 60), (104, 90, 84)]
RAMPS = {"plate": gs.STEEL[:7], "brass": gs.BRASS, "cloth": CLOTH, "horn": BONEW, "char": CHAR, "ember": gs.EMBER, "leather": gs.LEATHER, "flame": gs.EMBER}
HIT = {"fissure": 1.1, "ring": 1.3, "swords": 1.5, "cleave": 1.1}
CLEAVE_GAP = 0.7  # 다음 베기까지 (BossMoves.java 의 CLEAVE_GAP)


def flame(w, h, rnd):
    """갈래 진 불꽃: 아래는 노랗고 위로 갈수록 붉게, 바깥은 투명"""
    img = np.zeros((h, w, 4), np.uint8)
    tongues = [(rnd.uniform(0.12, 0.88), rnd.uniform(0.45, 0.8), rnd.uniform(0.12, 0.2)) for _ in range(4)] + [(0.5, 1.0, 0.3)]
    phase = rnd.random() * 6
    for y in range(h):
        up = 1 - y / max(1, h - 1)
        for x in range(w):
            u = (x + 0.5) / w + 0.07 * math.sin(up * 9 + phase) * up
            f = max((1 - up / top) ** 0.75 - abs(u - c) / half if up < top else -1 for c, top, half in tongues)
            if f > 0: img[y, x] = (*gs.EMBER[int(max(0, min(5, 1 + f * 4.6 + (0.6 - up) * 1.6)))], 255)
    return img


def paint(mat, w, h, side, rnd, trim=False, fray=False):
    """면 하나를 칠한다. 위는 밝고 아래는 어둡게, 모서리는 닳아서 빛나게"""
    ramp = RAMPS[mat]
    mid = {"plate": 2.3, "brass": 3, "cloth": 2.4, "horn": 3, "char": 1.9, "ember": 3, "leather": 2, "flame": 3}[mat]
    yy, xx = np.mgrid[0:h, 0:w]
    t = mid + (0.5 - yy / max(1, h - 1)) * 1.3
    if side == "up": t = np.full((h, w), mid + 1.0)
    if side == "down": t = np.full((h, w), mid - 1.4)
    noise = np.array([[rnd.random() for _ in range(w)] for _ in range(h)])
    t += (noise > 0.88) * 0.7 - (noise < 0.12) * 0.7
    out_ramp = {}
    if mat == "cloth":
        t += np.sin(xx * 1.15 + math.sin(rnd.random() * 6)) * 0.9
    elif mat == "horn":
        t += np.where((yy + xx // 2) % 5 == 0, -1.1, 0)
    elif mat == "ember":
        d = np.maximum(abs(xx - (w - 1) / 2) / max(1, w / 2), abs(yy - (h - 1) / 2) / max(1, h / 2))
        t = 5.2 - d * 2.6 + (noise > 0.8) * 0.8 - (noise < 0.15)
    elif mat == "char":
        for _ in range(max(1, w * h // 90)):                 # 갈라진 틈 사이 불씨
            x, y = rnd.randrange(w), rnd.randrange(h)
            for k in range(rnd.randint(4, 10)):
                if 0 <= x < w and 0 <= y < h: out_ramp[y, x] = ("ember", 1.2 + rnd.random() * 2.6 - k * 0.12)
                x += rnd.choice((-1, 0, 1)); y += rnd.choice((0, 1, 1))
    elif mat == "flame":
        return flame(w, h, rnd)
    if mat in ("plate", "brass", "leather", "char") and w > 2 and h > 2:
        t[0, :] += 1.7; t[:, 0] += 0.8; t[-1, :] -= 1.2; t[:, -1] -= 0.8
    if mat == "plate" and w >= 12 and h >= 12 and side not in ("up", "down"):
        c = w // 2                                            # 가운데 능선과 가로 이음매
        t[1:-1, c - 1] += 1.1; t[1:-1, c] -= 0.9
        y = h * 5 // 8
        t[y, 1:-1] -= 1.5; t[y + 1, 1:-1] += 0.9
        for _ in range(3):                                    # 긁힌 자국
            x, y = rnd.randrange(2, w - 5), rnd.randrange(2, h - 5)
            for k in range(rnd.randint(2, 4)): t[y + k, x + k] += 1.8
    img = np.zeros((h, w, 4), np.uint8)
    for y in range(h):
        for x in range(w):
            rp, v = ramp, t[y, x]
            if (y, x) in out_ramp: rp, v = RAMPS["ember"], out_ramp[y, x][1]
            if trim and w > 4 and h > 4 and min(x, y, w - 1 - x, h - 1 - y) < 2:
                e = min(x, y, w - 1 - x, h - 1 - y)
                rp, v = gs.BRASS, (4.4 if (y <= 1 or x <= 1) else 2.4) - (0 if e == 0 else 1.2)
                if min(x, w - 1 - x) < 2 and min(y, h - 1 - y) < 2: v = 5.4 if e == 0 else 4
            img[y, x] = (*rp[int(max(0, min(len(rp) - 1, round(v))))], 255)
    if fray and side in ("north", "south"):
        for x in range(w):                                    # 해진 끝단과 타들어 간 가장자리
            cut = int(rnd.random() * 5 + (3 if x % 7 in (0, 1) else 0))
            if cut: img[h - cut:, x, 3] = 0
            if h - cut - 1 >= 0: img[h - cut - 1, x, :3] = gs.EMBER[1 + (x % 3 == 0)]
    return img


class Painted(Model):
    """큐브 면마다 전용 그림을 칠해 한 장(ATLAS)에 모으는 모델"""
    def __init__(self, name, out, seed=1, dens=2):
        """dens: 1px 당 텍셀 수. 이펙트는 크고 비슷한 조각이 많아 1 로 하고 그림을 돌려 쓴다"""
        self.dens, self.cache = dens, {}
        self.rnd = random.Random(seed)
        self.atlas = np.zeros((ATLAS, ATLAS, 4), np.uint8)
        self.shelf = [0, 0, 0]
        super().__init__(name, textures=[("body", None, ATLAS, ATLAS), ("sword", None), ("glow", None)], out=out)

    def _place(self, img):
        h, w = img.shape[:2]
        x, y, row = self.shelf
        if x + w > ATLAS: x, y, row = 0, y + row, 0
        assert y + h <= ATLAS, "텍스처가 가득 참"
        self.atlas[y:y + h, x:x + w] = img
        self.shelf = [x + w, y, max(row, h)]
        return [x, y, x + w, y + h]

    def box(self, bone, c, size, mat, trim=False, fray=False, sides=SIDES):
        """가운데 c, 크기 size 인 큐브. 불씨(ember)는 스스로 빛난다"""
        w, h, d = size
        dims = {"north": (w, h), "south": (w, h), "east": (d, h), "west": (d, h), "up": (w, d), "down": (w, d)}
        uv = {}
        for s in sides:
            fw, fh = (max(1, round(n * self.dens)) for n in dims[s])
            made = self.cache.setdefault((mat, fw, fh, s in ("up", "down")), [])
            if self.dens <= 1 and len(made) >= 2:
                uv[s] = self.rnd.choice(made)
            else:
                uv[s] = self._place(paint(mat, fw, fh, s, self.rnd, trim, fray))
                made.append(uv[s])
        self.cube(bone, [a - b / 2 for a, b in zip(c, size)], [a + b / 2 for a, b in zip(c, size)], 0,
                  uv=uv, emit=15 if mat in ("ember", "flame") else 0)

    def sword(self, bone, hand, scale, flip=False):
        """잿불 대검(gen_greatsword)을 손 위치에 그대로 붙인다. flip: 칼끝이 아래"""
        a, b = gs.Art(), gs.Art()
        gs.blade(a); gs.cracks(a); gs.hilt(a); gs.cross_guard(b)
        main, glow = gs.textures(a, b)
        self.textures[1] = ("sword", main)
        self.textures[2] = ("glow", glow.crop((0, 0, main.width, main.height)))
        grip, sg = -16 + 17 * gs.PX, -1 if flip else 1
        for e in gs.elements(a, False, 0) + gs.elements(b, True, gs.TW):
            p = [[hand[0] + (q[0] - 8) * scale, hand[1] + (q[1] - grip) * scale * sg, hand[2] + (q[2] - 8) * scale] for q in (e["from"], e["to"])]
            uv = {}
            for side, f in e["faces"].items():
                u = [f["uv"][0] / 2, f["uv"][1], f["uv"][2] / 2, f["uv"][3]]
                if flip:
                    side = {"up": "down", "down": "up"}.get(side, side)
                    u = [u[0], u[3], u[2], u[1]]
                uv[side] = {"uv": u, **({"rotation": f["rotation"]} if "rotation" in f else {})}
            lit = "light_emission" in e
            self.cube(bone, [min(m, n) for m, n in zip(*p)], [max(m, n) for m, n in zip(*p)], 2 if lit else 1, uv=uv, emit=15 if lit else 0)

    def poses(self, name, length, loop, frames):
        """frames: [(시각, {뼈: (rx, ry, rz) 또는 {"r": .., "p": .., "s": ..}})]. 앞 자세에서 적지 않은 뼈는 그대로 유지"""
        self.new_anim(name, length, loop)
        tracks, state = {}, {}
        names = {b for _, pose in frames for b in pose}
        for t, pose in frames:
            for b in names:
                v = pose.get(b)
                if v is not None:
                    v = v if isinstance(v, dict) else {"r": v}
                    for ch, val in v.items(): state[b, ch] = val
            for k, val in state.items(): tracks.setdefault(k, []).append((t, val))
        for (b, ch), keys in tracks.items():
            self.key(b, {"r": "rotation", "p": "position", "s": "scale"}[ch], *keys)

    def save(self):
        blank = Image.new("RGBA", (16, 16))
        used = max(1, self.shelf[1] + self.shelf[2])
        assert used <= ATLAS
        self.textures[0] = ("body", Image.fromarray(self.atlas), ATLAS, ATLAS)
        self.textures = [t if t[1] is not None else (t[0], blank) for t in self.textures]
        return super().save()


def _lift(pose, y):
    """자세 전체를 y 만큼 옮긴다"""
    r = pose.get("root", {})
    r = r if isinstance(r, dict) else {"r": r}
    x0, y0, z0 = r.get("p", ZERO)
    return {**pose, "root": {**r, "p": (x0, y0 + y, z0)}}


def entrance(m, rest, land, roar, sky=False, skip=()):
    """보스 등장. 0.9초에 하늘에서 내려앉거나(sky) 땅을 뚫고 솟고, 1.9초에 울부짖는다 (Boss.java 의 ENTER_HIT, ENTER_ROAR, ENTER)"""
    way = [(0, 260), (0.9, 0)] if sky else [(0, -110), (0.6, -110), (0.9, 7), (1.05, 0)]
    frames = [(t, _lift(land, y)) for t, y in way] + [(1.45, _lift(land, 0)), (1.9, _lift(roar, 0)), (2.7, _lift(roar, 0)), (3.2, _lift(rest, 0))]
    m.poses("entrance", 3.2, "once", [(t, {k: v for k, v in p.items() if k not in skip}) for t, p in frames])


# 대검을 어깨에 걸친 기본 자세 (모든 동작이 여기서 시작해 여기로 돌아온다)
REST = {"armu_r": (18, 0, 12), "armf_r": (112, 0, 0), "weapon": (-88, 0, 0), "armu_l": (-6, 0, -12), "armf_l": (24, 0, 0),
        "chest": (0, 0, 0), "waist": {"r": (0, 0, 0), "p": (0, 0, 0)}, "head": (-4, 0, 0),
        "legu_r": (4, 0, 5), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -5), "legl_l": (-4, 0, 0),
        "cape1": (-6, 0, 0), "cape2": (-6, 0, 0), "cape3": (-4, 0, 0), "root": {"p": (0, 0, 0)}}


def mix(**over):
    return {**REST, **over}


def lord(phase):
    """phase 1: 놋쇠 테를 두른 검은 갑옷 / phase 2: 갑옷이 깨지고 숯처럼 갈라진 몸, 등에서 불씨 날개"""
    m = Painted("jhboss_ember_lord" + ("" if phase == 1 else "2"), BOSS, seed=phase)
    armor = phase == 1
    skin = "plate" if armor else "char"
    root = m.bone("root", (0, 0, 0))
    waist = m.bone("waist", (0, 17, 0), parent=root)
    m.box(waist, (0, 17.5, 0), (8, 4, 5), "leather")
    m.box(waist, (0, 18.6, 0), (9, 1.6, 6), "brass")
    m.box(waist, (0, 18.4, -3.2), (2.6, 2.6, 0.8), "ember")                   # 허리띠 보석
    for name, x, z, w, d in (("skirt_f", 0, -3.2, 5, 0.8), ("skirt_b", 0, 3.2, 6, 0.8)):
        b = m.bone(name, (x, 17.5, z), parent=waist)
        m.box(b, (x, 12.5, z), (w, 10, d), "cloth", fray=True)
        if armor: m.box(b, (x, 15.3, z + (-0.5 if z < 0 else 0.5)), (w - 0.6, 4, 0.6), "plate", trim=True)
    for name, s in (("tasset_r", 1), ("tasset_l", -1)):
        b = m.bone(name, (s * 4.2, 18, 0), (0, 0, s * 10), waist)
        m.box(b, (s * 4.8, 14.8, 0), (1.4, 7, 5.6), skin, trim=armor)
        m.box(b, (s * 5.3, 17, 0), (1.4, 3, 6.4), skin, trim=armor)

    chest = m.bone("chest", (0, 19.5, 0), parent=waist)
    m.box(chest, (0, 21.2, 0), (8.6, 4, 5.4), skin)
    m.box(chest, (0, 26, 0), (12, 7, 7.4), skin, trim=armor)
    if armor:
        m.box(chest, (3.1, 26.2, -4), (5, 5.4, 1.2), "plate"); m.box(chest, (-3.1, 26.2, -4), (5, 5.4, 1.2), "plate")
        m.box(chest, (0, 26.4, -4.4), (2.2, 6.4, 1.4), "brass")
        m.box(chest, (0, 27, -5), (1.4, 2.6, 0.8), "ember")
        m.box(chest, (0, 30.4, 0.6), (8, 2.6, 7), "plate", trim=True)         # 목 가리개
    else:
        m.box(chest, (0, 26, -3.6), (4.4, 4.4, 1.4), "ember")                 # 드러난 심장
        for x, y, w, h in ((3.4, 27.6, 3.4, 0.8), (-3.4, 27.6, 3.4, 0.8), (3.6, 24.4, 3, 0.8), (-3.6, 24.4, 3, 0.8),
                           (0, 22, 0.9, 3), (2.4, 21.6, 0.7, 2.4), (-2.4, 21.6, 0.7, 2.4)):
            m.box(chest, (x, y, -3.7), (w, h, 0.8), "ember")                  # 갈비뼈 틈의 불씨
        for s in (1, -1):                                                     # 깨지고 남은 갑옷 조각
            b = m.bone(f"scrap_{'r' if s > 0 else 'l'}", (s * 5, 28, -3), (0, s * -14, s * 9), chest)
            m.box(b, (s * 5, 27.4, -4), (3, 4.6, 1.2), "plate", trim=True)

    head = m.bone("head", (0, 31, 0), parent=chest)
    m.box(head, (0, 34, -0.4), (6, 6.4, 6.4), skin)
    if armor:
        m.box(head, (0, 33, -3.9), (4.6, 3.4, 1), "plate")                    # 면갑
        m.box(head, (0, 31.8, -4.2), (1.4, 3, 1), "brass")
        for s in (1, -1): m.box(head, (s * 1.5, 34.9, -3.7), (1.8, 0.7, 0.7), "ember")
        m.box(head, (0, 36.6, -3.8), (6.8, 1.3, 1.2), "brass")
        m.box(head, (0, 38.4, -3.7), (1.4, 3, 1), "brass"); m.box(head, (0, 37.4, 1), (1.2, 1.6, 7), "brass")
    else:
        for s in (1, -1): m.box(head, (s * 1.6, 34.8, -3.8), (2, 1, 0.6), "ember")
        m.box(head, (0, 32, -3.7), (3.6, 0.7, 0.6), "ember")                  # 갈라진 입
        for i, (x, z, h) in enumerate(((-2, -1, 3), (0.2, -0.6, 4.6), (2.1, -1, 3.2), (-1.2, 1.8, 3.8), (1.3, 2, 3.4))):
            f = m.bone(f"flame{i}", (x, 37, z), parent=head)                  # 타오르는 머리
            m.box(f, (x, 37 + h / 2, z), (1.7, h, 1.7), "ember"); m.box(f, (x, 37 + h, z), (0.9, h * 0.6, 0.9), "ember")
    for name, s in (("horn_r", 1), ("horn_l", -1)):                           # 세 마디로 휘어 오르는 뿔
        a = m.bone(name, (s * 3, 35.6, 0), (0, 0, s * -62), head)
        m.box(a, (s * 3, 37.4, 0), (2.4, 4.4, 2.4), "horn")
        b = m.bone(name + "2", (s * 3, 39.2, 0), (-14, 0, s * 36), a)
        m.box(b, (s * 3, 41, 0), (1.8, 4.2, 1.8), "horn")
        c = m.bone(name + "3", (s * 3, 42.8, 0), (-12, 0, s * 30), b)
        m.box(c, (s * 3, 44.4, 0), (1.1, 3.8, 1.1), "horn" if armor else "ember")

    for side, s in (("r", 1), ("l", -1)):
        up = m.bone(f"armu_{side}", (s * 7.2, 28, 0), parent=chest)
        m.box(up, (s * 7.6, 24.6, 0), (3.6, 8, 4), skin)
        if armor:                                                             # 두 겹 견갑과 가시
            p = m.bone(f"pauldron_{side}", (s * 7, 29, 0), (0, 0, s * -12), up)
            m.box(p, (s * 8.6, 29.6, 0), (6.4, 3.8, 7.6), "plate", trim=True)
            m.box(p, (s * 9.2, 26.9, 0), (5.4, 3, 6.8), "plate", trim=True)
            for z in (-2, 2): m.box(p, (s * 10.6, 32.4, z), (1.2, 2.8, 1.2), "brass")
        else:
            for x, y, h in ((7.6, 31, 4.5), (9, 30, 3)): m.box(up, (s * x, y, 0), (1.8, h, 1.8), "char")
            m.box(up, (s * 7.6, 25, -2.1), (0.8, 5, 0.6), "ember")
        fo = m.bone(f"armf_{side}", (s * 7.6, 20.8, 0), parent=up)
        m.box(fo, (s * 7.6, 17, 0), (4.2, 7, 4.6), skin, trim=armor)
        m.box(fo, (s * 7.6, 20.6, 0), (4.6, 1.4, 5), "brass" if armor else "char")
        m.box(fo, (s * 7.6, 12.4, 0), (3.4, 3, 3.8), "leather" if armor else "char")
        if not armor: m.box(fo, (s * 7.6, 17, -2.4), (0.8, 5, 0.6), "ember")
        if side == "r":
            w = m.bone("weapon", (s * 7.6, 12.4, 0), parent=fo)
            m.sword(w, (s * 7.6, 12.4, 0), 0.85)

        leg = m.bone(f"legu_{side}", (s * 2.6, 16.5, 0), parent=root)
        m.box(leg, (s * 2.8, 12.6, 0), (4.2, 8, 4.6), skin)
        lo = m.bone(f"legl_{side}", (s * 2.8, 9, 0), parent=leg)
        m.box(lo, (s * 2.8, 5.2, 0), (4.6, 7.4, 5), skin, trim=armor)
        m.box(lo, (s * 2.8, 9, -2.6), (3.6, 2.8, 1.4), "brass" if armor else "char")
        m.box(lo, (s * 2.8, 1, -1), (4.8, 2, 7), skin)
        m.box(lo, (s * 2.8, 0.9, -5), (2.6, 1.4, 1.6), "brass" if armor else "horn")
        if not armor: m.box(lo, (s * 2.8, 5, -2.7), (0.8, 4.6, 0.6), "ember")

    cape = chest
    for i, (y, h, w) in enumerate(((29.5, 9, 11), (20.5, 9, 12), (11.5, 8, 13)) if armor else ((29.5, 7, 9),)):
        cape = m.bone(f"cape{i + 1}", (0, y, 4.2 if i == 0 else 4.4), parent=cape)
        m.box(cape, (0, y - h / 2, 4.4), (w, h, 0.6), "cloth", fray=i == 2 or not armor)
    if not armor:                                                             # 불씨 날개: 뼈대 셋에 깃 하나씩
        for side, s in (("r", 1), ("l", -1)):
            wing = m.bone(f"wing_{side}", (s * 3, 28, 4), (0, s * -28, 0), chest)
            for j, (ang, ln) in enumerate(((38, 20), (68, 17), (100, 13))):
                b = m.bone(f"feather_{side}{j}", (s * 3, 28, 4), (0, 0, s * -ang), wing)
                m.box(b, (s * 3, 28 + ln / 2, 4.2), (1.7, ln, 1.7), "char")
                m.box(b, (s * 3 + s * 1.8, 28 + ln * 0.6, 4.2), (2.2, ln * 0.72, 0.6), "ember")
                m.box(b, (s * 3, 28 + ln + 1.4, 4.2), (0.9, 3, 0.9), "ember")
    for i in range(4):                                                        # 주위를 도는 숯덩이
        a = math.pi / 2 * i + 0.6
        x, y, z = 12 * math.cos(a), 21 + 4 * (i % 2), 12 * math.sin(a)
        if i == 0: orbit = m.bone("orbit", (0, 22, 0), parent=root)
        c = m.bone(f"coal{i}", (x, y, z), (20 * i, 30, 15), orbit)
        m.box(c, (x, y, z), (1.8, 1.8, 1.8), "char"); m.box(c, (x, y, z), (1.1, 2.4, 1.1), "ember")

    animate(m, armor)
    return m


def animate(m, armor):
    cape = lambda a, b=None, c=None: {"cape1": (a, 0, 0), **({"cape2": (b if b is not None else a, 0, 0), "cape3": (c if c is not None else a, 0, 0)} if armor else {})}
    drop = () if armor else ("cape2", "cape3")

    def poses(name, length, loop, frames):
        m.poses(name, length, loop, [(t, {k: v for k, v in f.items() if k not in drop}) for t, f in frames])

    def ambient(length):
        """숯덩이 공전, 불꽃, 날갯짓 — 반복 동작에만"""
        m.key("orbit", "rotation", (0, ZERO), (length / 2, (0, 180, 0)), (length, (0, 360, 0)))
        if armor: return
        for i in range(5):
            p = i * 0.13
            m.key(f"flame{i}", "scale", (0, (1, 0.8 + p, 1)), (length * 0.3, (1, 1.35 - p, 1)), (length * 0.65, (1, 0.75 + p, 1)), (length, (1, 0.8 + p, 1)))
        for side, s in (("r", 1), ("l", -1)):
            m.key(f"wing_{side}", "rotation", (0, ZERO), (length / 2, (0, s * -14, s * 7)), (length, ZERO))

    breathe = mix(chest=(-3, 0, 0), armu_r=(20, 0, 13), armu_l=(-3, 0, -15), head=(-1, 0, 0), waist={"r": (0, 0, 0), "p": (0, -0.5, 0)},
                  **cape(-12, -10, -8))
    poses("idle", 3.0, "loop", [(0, REST), (1.5, breathe), (3.0, REST)])
    ambient(3.0)

    def stride(a, y):
        return mix(legu_r=(a, 0, 3), legl_r=(-abs(a) * 0.9 if a < 0 else -8, 0, 0), legu_l=(-a, 0, -3), legl_l=(-8 if a < 0 else -abs(a) * 0.9, 0, 0),
                   armu_l=(a * 0.8, 0, -10), chest=(-6, a * 0.2, 0), root={"p": (0, y, 0)}, **cape(-20, -12, -10))
    poses("walk", 1.4, "loop", [(0, stride(26, -0.8)), (0.35, stride(0, 0)), (0.7, stride(-26, -0.8)), (1.05, stride(0, 0)), (1.4, stride(26, -0.8))])
    ambient(1.4)

    # 균열 참격: 머리 위로 치켜들었다가(예고) HIT 에 땅을 내려친다
    lift = mix(armu_r=(150, 0, 8), armf_r=(40, 0, 0), weapon=(-128, 0, 0), armu_l=(145, 0, 14), armf_l=(46, 0, 0), chest=(14, 0, 0), head=(-10, 0, 0),
               legu_r=(-14, 0, 4), legl_r=(-8, 0, 0), legu_l=(20, 0, -4), legl_l=(-22, 0, 0), **cape(-4, -4, -4))
    smash = mix(armu_r=(74, 0, -10), armf_r=(14, 0, 0), weapon=(-148, 0, 0), armu_l=(70, 0, 22), armf_l=(22, 0, 0), chest=(-38, 0, 0), head=(20, 0, 0),
                waist={"r": (-8, 0, 0), "p": (0, -3, -2)}, legu_r=(-32, 0, 5), legl_r=(-14, 0, 0), legu_l=(52, 0, -5), legl_l=(-48, 0, 0),
                root={"p": (0, -2.4, 0)}, **cape(-46, -20, -10))
    h = HIT["fissure"]
    poses("fissure", h + 1.1, "once", [(0, REST), (0.45, lift), (h - 0.12, mix(**{**lift, "chest": (19, 0, 0)})), (h, smash), (h + 0.55, smash), (h + 1.1, REST)])

    # 불의 고리: 칼을 거꾸로 돌려 두 손으로 들었다가 HIT 에 땅에 꽂는다
    high = mix(armu_r=(128, 0, -14), armf_r=(38, 0, 0), weapon=(14, 0, 0), armu_l=(128, 0, 16), armf_l=(40, 0, 0), chest=(8, 0, 0), head=(6, 0, 0), **cape(-10))
    plant = mix(armu_r=(84, 0, -20), armf_r=(30, 0, 0), weapon=(80, 0, 0), armu_l=(84, 0, 24), armf_l=(32, 0, 0), chest=(-14, 0, 0), head=(-6, 0, 0),
                root={"p": (0, -2.6, 0)}, legu_r=(28, 0, 8), legl_r=(-44, 0, 0), legu_l=(28, 0, -8), legl_l=(-44, 0, 0), **cape(-26, -12, -8))
    h = HIT["ring"]
    poses("ring", h + 1.0, "once", [(0, REST), (0.5, high), (h - 0.13, high), (h, plant), (h + 0.55, plant), (h + 1.0, REST)])

    # 검의 비: 왼손을 하늘로 뻗었다가 HIT 에 움켜쥐고 끌어내린다
    call = mix(armu_l=(165, 0, -10), armf_l=(8, 0, 0), chest=(10, -14, 0), head=(24, 0, 0), armu_r=(6, 0, 24), armf_r=(30, 0, 0), weapon=(-140, 0, 0), **cape(-14))
    pull = mix(armu_l=(48, 0, 6), armf_l=(70, 0, 0), chest=(-18, 12, 0), head=(4, 0, 0), armu_r=(-10, 0, 26), armf_r=(30, 0, 0), weapon=(-104, 0, 0),
               root={"p": (0, -1.2, 0)}, legu_r=(-10, 0, 6), legu_l=(18, 0, -6), legl_l=(-20, 0, 0), **cape(-30, -14, -10))
    h = HIT["swords"]
    poses("swords", h + 0.8, "once", [(0, REST), (0.5, call), (h - 0.15, call), (h, pull), (h + 0.35, pull), (h + 0.8, REST)])

    # 갈라 베기: 오른쪽 → 왼쪽(→ 2단계는 오른쪽) 반원을 크게 휘두른다. 몸통을 반대로 감았다가 벤다
    def swing(turn, bow=-10): return mix(armu_r=(82, 0, 40 if turn < 0 else -30), armf_r=(12, 0, 0), weapon=(-92, 0, 0), armu_l=(20, 0, -50), armf_l=(30, 0, 0), chest=(bow, turn, 0), head=(4, -turn * 0.6, 0),
                                         legu_r=(-16, 0, 8), legl_r=(-10, 0, 0), legu_l=(24, 0, -8), legl_l=(-24, 0, 0), root={"p": (0, -1.6, 0)}, **cape(-26, -12, -8))
    h, cuts = HIT["cleave"], 2 if armor else 3
    seq = [(0, REST), (0.5, swing(70, 4)), (h - 0.12, swing(78, 6))]
    for k in range(cuts):
        s, t = (-1 if k % 2 == 0 else 1), h + CLEAVE_GAP * k
        seq += [(t + 0.04, swing(s * 70)), (t + 0.45, swing(s * 78, 2))]
    poses("cleave", h + CLEAVE_GAP * (cuts - 1) + 1.1, "once", [*seq, (h + CLEAVE_GAP * (cuts - 1) + 1.1, REST)])

    kneel = mix(armu_r=(30, 0, 8), armf_r=(30, 0, 0), weapon=(-128, 0, 0), armu_l=(34, 0, 10), armf_l=(60, 0, 0), chest=(-30, 0, 0), head=(-22, 0, 0),
                root={"p": (0, -7, 0)}, legu_r=(84, 0, 6), legl_r=(-88, 0, 0), legu_l=(-4, 0, -6), legl_l=(-84, 0, 0), **cape(-34, -10, -6))
    burst = mix(armu_r=(10, 0, 74), armf_r=(24, 0, 0), weapon=(-70, 0, 0), armu_l=(10, 0, -74), armf_l=(24, 0, 0), chest=(22, 0, 0), head=(26, 0, 0),
                root={"p": (0, 1.5, 0)}, **cape(-60, -20, -10))
    if armor:                                                                 # 무릎 꿇고 떨다가 갑옷이 터진다 → 이 순간 2단계 모델로 바뀐다
        shake = [(0.5 + 0.1 * i, {**kneel, "chest": (-30, 0, 3 if i % 2 else -3)}) for i in range(12)]
        poses("transform", 2.1, "once", [(0, REST), (0.5, kneel)] + shake[1:] + [(1.85, burst), (2.1, burst)])
    else:
        poses("emerge", 1.4, "once", [(0, burst), (0.8, {**burst, "chest": (26, 0, 0)}), (1.4, REST)])
        for side, s in (("r", 1), ("l", -1)):
            m.key(f"wing_{side}", "scale", (0, GONE), (0.25, (1.35, 1.35, 1.35)), (0.8, ONE), (1.4, ONE))

    # 불가위: 칼을 옆으로 벌렸다가 앞으로 맞물린다
    h = 1.4; poses("shear", h + 1.5, "once", [(0, REST), (0.5, swing(70, 4)), (h, swing(78, 6)), (h + 0.9, swing(-70)), (h + 1.1, swing(-70)), (h + 1.5, REST)])
    if armor: entrance(m, REST, kneel, burst, skip=drop)

    fall = mix(armu_r=(24, 0, 20), armf_r=(20, 0, 0), weapon=(-60, 0, 0), armu_l=(20, 0, -24), armf_l=(20, 0, 0), chest=(-46, 0, 0), head=(-30, 0, 0),
               root={"p": (0, -9, 0)}, legu_r=(20, 0, 8), legl_r=(-100, 0, 0), legu_l=(20, 0, -8), legl_l=(-100, 0, 0), **cape(-40, -8, -4))
    poses("death", 2.0, "once", [(0, REST), (0.4, mix(chest=(16, 0, 6), head=(20, 0, 0))), (0.9, kneel), (1.4, fall), (2.0, fall)])
    m.key("root", "scale", (0, ONE), (1.5, ONE), (2.0, (0.02, 0.02, 0.02)))


# ── 공격 이펙트 ──

def spike(m, bone, x, z, h, w, fire=1.0):
    """위로 갈수록 가늘어지며 비뚤어지는 숯 바위 + 밑동에서 타오르는 불꽃(엇갈린 판 두 장)"""
    rnd, y, ox, oz = m.rnd, 0, 0.0, 0.0
    for k, (part, width) in enumerate(((0.34, 1), (0.27, 0.74), (0.22, 0.48), (0.17, 0.24))):
        hh, ww = h * part, max(0.8, w * width)
        m.box(bone, (x + ox, y + hh / 2, z + oz), (ww, hh + 0.4, ww), "char", sides=("north", "east", "south", "west", "up"))
        if k < 3: m.box(bone, (x + ox, y + hh, z + oz), (ww * 0.8, 1, ww * 0.8), "ember", sides=("north", "east", "south", "west"))
        y += hh
        ox += rnd.uniform(-0.12, 0.12) * w; oz += rnd.uniform(-0.12, 0.12) * w
    if fire:
        fh, fw = h * 1.05 * fire, w * 2.4
        m.box(bone, (x, fh / 2, z), (fw, fh, 0.1), "flame", sides=("north", "south"))
        m.box(bone, (x, fh / 2, z), (0.1, fh, fw), "flame", sides=("east", "west"))


def rise(m, b, t, h, hold, out):
    m.key(b, "position", (0, (0, -h - 4, 0)), (t, (0, -h - 4, 0)), (t + 0.08, (0, 2, 0)), (t + 0.14, ZERO), (t + hold, ZERO), (t + hold + out, (0, -h - 4, 0)))
    m.key(b, "scale", (0, GONE), (max(0.001, t - 0.01), GONE), (t, ONE), (t + hold + out * 0.8, ONE), (t + hold + out, GONE))


def fx_fissure(blocks=14, step=0.035):
    """앞으로 달려 나가는 균열. i 번째 칸은 i*step 초에 솟는다 (Boss.java 의 판정 속도와 같아야 함)"""
    m = Painted("jhfx_ember_fissure", FX, seed=5, dens=1)
    m.new_anim("play", 1.7, "once")
    rnd, x = random.Random(8), 0.0
    for i in range(blocks):
        x = max(-7, min(7, x + rnd.uniform(-5, 5)))
        z, h = -16 * i - 14, rnd.uniform(20, 32) + i * 0.7
        b = m.bone(f"seg{i}", (x, 0, z), (rnd.uniform(-12, 4), rnd.uniform(0, 80), rnd.uniform(-9, 9)))
        spike(m, b, x, z, h, 9)
        rise(m, b, i * step, h, 0.55, 0.3)
        s = rnd.choice((-1, 1))
        c = m.bone(f"side{i}", (x + s * 9, 0, z + 5), (rnd.uniform(-10, 10), 30, s * -24))
        spike(m, c, x + s * 9, z + 5, h * 0.55, 5.5, 0)
        rise(m, c, i * step + 0.04, h * 0.55, 0.45, 0.3)
        g = m.bone(f"crack{i}", (x, 0.4, z), (0, rnd.uniform(-20, 20), 0))
        m.box(g, (x, 0.4, z), (5, 0.5, 19), "ember", sides=("up",)); m.box(g, (x, 0.3, z), (13, 0.4, 17), "char", sides=("up",))
        m.key(g, "scale", (0, GONE), (max(0.001, i * step - 0.02), GONE), (i * step + 0.04, ONE), (1.4, ONE), (1.7, GONE))
    return m


def fx_ring(name, r0, r1, count, height):
    """반지름 r0~r1(px) 고리에서 불기둥이 솟는다. r0=0 이면 원 전체"""
    m = Painted(name, FX, seed=int(r1), dens=1)
    m.new_anim("play", 1.4, "once")
    rnd = random.Random(int(r1))
    rows = max(1, round((r1 - r0) / 34))
    k = 0
    for row in range(rows):
        r = r0 + (r1 - r0) * (row + 0.5) / rows
        n = max(3, round(count * r / r1))
        for i in range(n):
            a = 2 * math.pi * (i + 0.5 * (row % 2)) / n
            x, z, h = r * math.sin(a), -r * math.cos(a), height * rnd.uniform(0.75, 1.2)
            b = m.bone(f"col{k}", (x, 0, z), (0, -math.degrees(a), 0), None); k += 1
            c = m.bone(f"lean{k}", (x, 0, z), (rnd.uniform(-16, 4), 0, rnd.uniform(-10, 10)), b)
            spike(m, c, x, z, h * 0.75, 9, 1.7)
            rise(m, c, 0.03 * row + rnd.uniform(0, 0.05), h, 0.5, 0.3)
    for i in range(12):                                       # 바닥 테두리
        a = 360 * i / 12
        for j, r in enumerate((r0, r1) if r0 else (r1,)):
            ln = 2 * math.pi * r / 12 * 1.03
            b = m.bone(f"rim{j}_{i}", (0, 0.5, 0), (0, a, 0))
            m.box(b, (0, 0.5, -r), (ln, 0.6, 3.5), "ember", sides=("up", "north", "south"))
            m.key(b, "scale", (0, (0.6, 1, 0.6)), (0.12, ONE), (1.0, ONE), (1.3, (1, 0.02, 1)), (1.4, GONE))
    return m


SWORD_LAND = 0.5  # 검이 땅에 꽂히는 시각 (Boss.java 와 같아야 함)


def fx_sword():
    """하늘에서 거대한 잿불 대검이 떨어져 꽂히고, 둘레로 가시가 솟은 뒤 불씨로 흩어진다"""
    m = Painted("jhfx_ember_sword", FX, seed=9, dens=1)
    m.new_anim("play", 1.6, "once")
    b = m.bone("blade", (0, 0, 0), (8, 25, 5))
    tip = (gs.H - 17) * gs.PX * 1.5
    m.sword(b, (0, tip - 9, 0), 1.5, flip=True)
    t = SWORD_LAND
    m.key(b, "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 2, 0)), (t + 0.12, ZERO), (1.3, ZERO), (1.6, (0, -30, 0)))
    m.key(b, "scale", (0, (0.6, 0.6, 0.6)), (0.15, ONE), (1.35, ONE), (1.6, GONE))
    for i in range(7):
        a = 2 * math.pi * i / 7
        x, z = 18 * math.sin(a), -18 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0))
        c = m.bone(f"spk{i}", (x, 0, z), (-30, 0, 0), o)
        spike(m, c, x, z, 20, 7)
        rise(m, c, t + 0.02, 17, 0.45, 0.25)
    return m


# ── 미리보기 ──

def zyx(r):
    x, y, z = (math.radians(n) for n in r)
    X = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    Y = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    Z = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return Z @ Y @ X


def posed(m, anim, t):
    """저장할 데이터(뼈 나무 + 키프레임)를 그대로 계산해 면 목록으로"""
    a = next(a for a in m.anims if a["name"] == anim)
    groups, cubes = {g["uuid"]: g for g in m.groups}, {e["uuid"]: e for e in m.elements}
    tex = [np.asarray(x[1].convert("RGBA")) for x in m.textures]
    uvs = [(x[2], x[3]) if len(x) > 2 else (16, 16) for x in m.textures]

    def sample(uid, ch, default):
        ks = sorted((k["time"], [float(k["data_points"][0][q]) for q in "xyz"]) for k in a["animators"].get(uid, {"keyframes": []})["keyframes"] if k["channel"] == ch)
        if not ks: return np.array(default, float)
        return np.array([np.interp(t, [k[0] for k in ks], [k[1][i] for k in ks]) for i in range(3)])

    out = []

    def walk(node, M, T, po):
        g = groups[node["uuid"]]
        o = np.array(g["origin"], float)
        T = T + M @ (o - po + sample(g["uuid"], "position", ZERO))
        M = M @ zyx(np.array(g["rotation"]) + sample(g["uuid"], "rotation", ZERO)) @ np.diag(sample(g["uuid"], "scale", ONE))
        for c in node["children"]:
            if isinstance(c, dict): walk(c, M, T, o); continue
            e = cubes[c]
            p = (e["from"], e["to"])
            for side, f in e["faces"].items():
                if f["texture"] is None: continue
                q, qa, qb = (np.array([p[k[i]][i] for i in range(3)], float) - o for k in gs.CORNERS[side])
                img, (uw, uh) = tex[f["texture"]], uvs[f["texture"]]
                u0, v0, u1, v1 = f["uv"]
                xs, ys = sorted((round(u0 / uw * img.shape[1]), round(u1 / uw * img.shape[1]))), sorted((round(v0 / uh * img.shape[0]), round(v1 / uh * img.shape[0])))
                im = img[ys[0]:max(ys[1], ys[0] + 1), xs[0]:max(xs[1], xs[0] + 1)]
                if u1 < u0: im = im[:, ::-1]
                if v1 < v0: im = im[::-1]
                if f.get("rotation") == 90: im = np.rot90(im, -1)
                item = (M @ q + T, M @ (qa - q), M @ (qb - q), im, bool(e["light_emission"]))
                out.append(item)
    for n in m.outliner: walk(n, np.eye(3), np.zeros(3), np.zeros(3))
    return out


def shot(m, anim, t, yaw=205, pitch=10, size=(420, 560), scale=8, mid=22):
    r = gs.rot(pitch, yaw, 0)
    return gs.render(posed(m, anim, t), r, r @ np.array([0, -mid, 0.0]), size, scale)


def strip(path, shots):
    out = Image.new("RGB", (sum(s.width for s in shots), max(s.height for s in shots)))
    x = 0
    for s in shots: out.paste(s, (x, 0)); x += s.width
    path.parent.mkdir(exist_ok=True); out.save(path)


def preview():
    a, b = lord(1), lord(2)
    a.save(); b.save()
    B = ROOT / "build"
    strip(B / "ember_lord_1.png", [shot(a, "idle", 0, y) for y in (180, 215, 270, 0)])
    strip(B / "ember_lord_2.png", [shot(b, "idle", 0, y) for y in (180, 215, 270, 0)])
    act = dict(yaw=235, size=(380, 460), scale=5.2, mid=24)
    strip(B / "ember_lord_anim.png", [shot(a, "walk", 0.0, **act), shot(a, "fissure", 0.9, **act), shot(a, "fissure", 1.2, **act),
                                      shot(a, "ring", 0.9, **act), shot(a, "ring", 1.4, **act), shot(a, "swords", 1.0, **act), shot(a, "swords", 1.55, **act), shot(a, "cleave", 0.95, **act), shot(a, "cleave", 1.15, **act), shot(a, "cleave", 1.85, **act)])
    strip(B / "ember_lord_anim2.png", [shot(a, "transform", 1.2, **act), shot(a, "transform", 1.95, **act), shot(b, "emerge", 0.3, **act), shot(b, "death", 1.4, **act)])
    fx = [f() for f in EFFECTS]
    for f in fx: f.save()
    strip(B / "ember_lord_fx.png", [shot(fx[0], "play", 0.62, 235, 25, (560, 420), 1.9, 10), shot(fx[1], "play", 0.4, 200, 35, (560, 420), 1.6, 10),
                                    shot(fx[2], "play", 0.4, 200, 30, (400, 420), 2.6, 10), shot(fx[3], "play", 0.25, 200, 15, (260, 420), 2, 90), shot(fx[3], "play", 0.7, 200, 15, (380, 420), 4, 34)])


EFFECTS = (fx_fissure, lambda: fx_ring("jhfx_ember_ring", 72, 144, 22, 40), lambda: fx_ring("jhfx_ember_core", 0, 72, 13, 34), fx_sword)


def main():
    made = [m.save() for m in (lord(1), lord(2), *(f() for f in EFFECTS))]
    if SERVER.exists():
        for p in made: shutil.copy(p, SERVER / p.name)
    for p in made: print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    print(f"잿불 군주 모델 {len(made)}개" + (" (+ 서버 복사)" if SERVER.exists() else ""))


if __name__ == "__main__":
    preview() if "--preview" in sys.argv else main()
