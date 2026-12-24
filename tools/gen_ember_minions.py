"""정현공책RPG 바르칸의 부하 모델 생성기: 재투성이 병사, 잿불 기사. 재질은 gen_ember_lord.py 와 같다.
잿불 대검은 바르칸만 든다: 부하의 무기는 불씨가 거의 없는 낡은 것으로 따로 만든다.

사용법 (MNSEVER 폴더에서):  python tools/gen_ember_minions.py [--preview]
출력: models/boss/jhmob_cinder_{soldier,knight}.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/ember_minions.png
동작: idle, walk (자동) / spawn(땅에서 솟음), attack, death (MobModels.java 가 재생)
"""
import shutil
import sys

import gen_ember_lord as el
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

# 좌표는 보스와 같은 38px 키 기준. 허스크는 1.95칸이라 줄이고, 위더 스켈레톤은 2.4칸이라 그대로 쓴다
SCALE = {"soldier": 0.84, "knight": 1.0}


def minion(kind):
    k, knight = SCALE[kind], kind == "knight"
    m = el.Painted(f"jhmob_cinder_{kind}", el.BOSS, seed=21 if knight else 20)
    skin = "plate" if knight else "char"

    def bone(name, at, rot=(0, 0, 0), parent=None):
        return m.bone(name, tuple(v * k for v in at), rot, parent)

    def box(b, c, size, mat, **kw):
        m.box(b, tuple(v * k for v in c), tuple(v * k for v in size), mat, **kw)

    root = bone("root", (0, 0, 0))
    waist = bone("waist", (0, 17, 0), parent=root)
    box(waist, (0, 17.6, 0), (7.6, 3.6, 4.8), "leather")
    box(waist, (0, 18.8, 0), (8.4, 1.3, 5.6), "brass" if knight else "leather")
    box(waist, (0, 18.6, -3), (2, 2, 0.8), "ember")
    for name, z in (("skirt_f", -2.9), ("skirt_b", 2.9)):                     # 군주의 망토와 같은 천
        b = bone(name, (0, 17.5, z), parent=waist)
        box(b, (0, 12.8, z), (4.6, 9.4, 0.7), "cloth", fray=True)

    chest = bone("chest", (0, 19.5, 0), parent=waist)
    box(chest, (0, 21.2, 0), (7.4, 4, 4.8), skin)
    box(chest, (0, 25.8, 0), (10.4, 6.4, 6), skin, trim=knight)
    if knight:
        box(chest, (0, 26, -3.4), (2, 5.6, 1.2), "brass"); box(chest, (0, 26.6, -4), (1.2, 2.2, 0.7), "ember")
        box(chest, (0, 29.6, 0.4), (7, 1.8, 6), "plate", trim=True)
    else:
        box(chest, (1.6, 26.4, -3.2), (6.4, 4.6, 1), "plate", trim=True)      # 반쯤 떨어져 나간 흉갑
        for x, y, w, h in ((-3.2, 27, 2.6, 0.8), (-3, 24.8, 2.6, 0.8), (0, 22, 0.8, 2.6), (-2, 21.6, 0.7, 2)):
            box(chest, (x, y, -3.1), (w, h, 0.7), "ember")

    head = bone("head", (0, 30.4, 0), parent=chest)
    box(head, (0, 33.4, -0.3), (5.8, 6, 6), skin)
    if knight:
        box(head, (0, 32, -3.5), (4.4, 3, 0.9), "plate"); box(head, (0, 34.2, -3.3), (4.4, 0.9, 0.7), "ember")
        box(head, (0, 35.7, -3.4), (6.4, 1.1, 1), "brass"); box(head, (0, 36.7, 0.4), (1, 1.3, 6.4), "brass")
    else:
        for s in (1, -1): box(head, (s * 1.5, 33.8, -3.4), (1.7, 1, 0.6), "ember")
        box(head, (0, 31.2, -3.3), (2.8, 0.7, 0.6), "ember")
        box(head, (0.8, 36.3, -0.2), (5, 1.6, 6.8), "plate", trim=True)       # 깨진 투구
        box(head, (3.1, 34.2, 0.2), (0.9, 3.6, 5.4), "plate")
    for name, s in (("horn_r", 1), ("horn_l", -1)):
        a = bone(name, (s * 2.8, 35, 0), (0, 0, s * -60), head)
        if not knight and s > 0:                                              # 부러진 쪽
            box(a, (s * 2.8, 36, 0), (2, 2.2, 2), "horn"); continue
        box(a, (s * 2.8, 36.6, 0), (2, 3.6, 2), "horn")
        b = bone(name + "2", (s * 2.8, 38, 0), (-10, 0, s * 44), a)
        box(b, (s * 2.8, 39.7, 0), (1.3, 3.8, 1.3), "horn")

    for side, s in (("r", 1), ("l", -1)):
        up = bone(f"armu_{side}", (s * 6.4, 27.6, 0), parent=chest)
        box(up, (s * 6.8, 24.4, 0), (3.2, 7.6, 3.6), skin)
        if knight or s > 0:                                                   # 병사는 오른쪽 견갑만 남았다
            p = bone(f"pauldron_{side}", (s * 6.2, 28.4, 0), (0, 0, s * -12), up)
            box(p, (s * 7.6, 28.8, 0), (5.2, 3.2, 6.2), "plate", trim=True)
            box(p, (s * 9, 30.8, 0), (1.1, 2.2, 1.1), "brass")
        fo = bone(f"armf_{side}", (s * 6.8, 20.8, 0), parent=up)
        box(fo, (s * 6.8, 17.2, 0), (3.6, 6.6, 4), skin, trim=knight)
        box(fo, (s * 6.8, 13, 0), (3, 2.6, 3.4), "leather" if knight else "char")
        if side == "r":
            w = bone("weapon", (6.8, 13, 0), parent=fo)
            if knight:
                # 낡은 한손 도끼. 휘두르면 -Z 쪽이 앞서므로 날을 그쪽에 둔다
                box(w, (6.8, 17, 0), (1.1, 19, 1.3), "leather")
                for y in (11.2, 14.8): box(w, (6.8, y, 0), (1.5, 0.8, 1.7), "horn")
                box(w, (6.8, 7.3, 0), (1.7, 1.4, 1.9), "plate"); box(w, (6.8, 27, 0), (1.5, 1.4, 1.7), "plate")
                box(w, (6.8, 23.6, -0.2), (1.9, 4, 2.6), "plate")
                box(w, (6.8, 23.6, -2.4), (1.2, 4.6, 2.4), "plate"); box(w, (6.8, 23.4, -4.2), (0.9, 6.8, 1.8), "plate")
                box(w, (6.8, 23.8, -5.5), (0.5, 7.6, 1), "horn"); box(w, (6.8, 19.7, -4.6), (0.6, 1.4, 1.6), "plate")
                box(w, (6.8, 23.8, 2), (1, 1.8, 2.2), "plate")
            else:                                                             # 금 간 불씨 검, 끝이 부러졌다
                box(w, (6.8, 13, 0), (1.2, 6, 1.2), "leather"); box(w, (6.8, 9.6, 0), (1.8, 1.4, 1.8), "brass")
                box(w, (6.8, 16.4, 0), (6.4, 1.4, 1.8), "brass")
                box(w, (6.8, 23.6, 0), (3, 13, 0.9), "plate"); box(w, (6.8, 23.2, 0), (0.8, 12, 1.2), "ember")
                box(w, (6.2, 31.2, 0), (1.8, 2.6, 0.9), "plate"); box(w, (8.6, 20.4, 0), (1, 2.4, 0.8), "plate")
        elif knight:
            h = bone("shield", (-6.8, 13, 0), parent=fo)
            box(h, (-6.8, 14, -2.6), (9.6, 12, 1.2), "plate", trim=True)
            box(h, (-6.8, 6.8, -2.6), (6, 3, 1.1), "plate", trim=True)
            box(h, (-6.8, 13.6, -3.5), (1.6, 11, 0.7), "brass"); box(h, (-6.8, 14.6, -3.9), (3, 3, 0.8), "ember")

        leg = bone(f"legu_{side}", (s * 2.4, 16.5, 0), parent=root)
        box(leg, (s * 2.5, 12.6, 0), (3.8, 8, 4.2), skin)
        lo = bone(f"legl_{side}", (s * 2.5, 9, 0), parent=leg)
        box(lo, (s * 2.5, 5.2, 0), (4.1, 7.4, 4.5), skin, trim=knight)
        box(lo, (s * 2.5, 1, -0.9), (4.2, 2, 6), skin)
        if knight: box(lo, (s * 2.5, 8.8, -2.4), (3.2, 2.4, 1.2), "brass")
        else: box(lo, (s * 2.5, 5.4, -2.4), (0.8, 3.6, 0.5), "ember")

    cape = chest
    if knight:
        for i, (y, h) in enumerate(((28.6, 9), (19.6, 9))):
            cape = bone(f"cape{i + 1}", (0, y, 3.5), parent=cape)
            box(cape, (0, y - h / 2, 3.7), (9 + i, h, 0.6), "cloth", fray=i == 1)

    animate(m, knight)
    return m


def animate(m, knight):
    rest = {"root": {"r": ZERO, "p": ZERO}, "chest": (-6, 0, 0), "head": (2, 0, 0), "legu_r": (6, 0, 4), "legl_r": (-10, 0, 0),
            "legu_l": (-6, 0, -4), "legl_l": (-4, 0, 0)}
    if knight:                                                                # 방패를 앞에 세우고 칼은 비스듬히 세운다
        rest |= {"armu_r": (16, 0, 10), "armf_r": (64, 0, 0), "weapon": (-112, 0, 0), "armu_l": (30, 0, 10), "armf_l": (52, 0, 0),
                 "shield": (-76, 0, 0), "cape1": (-4, 0, 0), "cape2": (-4, 0, 0)}
    else:                                                                     # 구부정하게 칼끝을 늘어뜨린다
        rest |= {"chest": (-16, 0, 4), "head": (12, 0, -6), "armu_r": (14, 0, 8), "armf_r": (26, 0, 0), "weapon": (-134, 0, 0),
                 "armu_l": (34, 0, -6), "armf_l": (30, 0, 0)}

    def mix(**over): return {**rest, **{b: v for b, v in over.items() if b in rest}}
    cx, cy, cz = rest["chest"]
    breathe = mix(chest=(cx + 4, cy, cz), armu_l=tuple(a + b for a, b in zip(rest["armu_l"], (4, 0, -3))), cape1=(-9, 0, 0), cape2=(-8, 0, 0))
    m.poses("idle", 2.4, "loop", [(0, rest), (1.2, breathe), (2.4, rest)])

    def stride(a, y):
        return mix(legu_r=(a, 0, 2), legl_r=(-abs(a) if a < 0 else -8, 0, 0), legu_l=(-a, 0, -2), legl_l=(-8 if a < 0 else -abs(a), 0, 0),
                   chest=(cx - 5, a * 0.2, cz), root={"r": ZERO, "p": (0, y, 0)}, cape1=(-18, 0, 0), cape2=(-12, 0, 0))
    m.poses("walk", 1.0, "loop", [(0, stride(28, -0.7)), (0.25, stride(0, 0)), (0.5, stride(-28, -0.7)), (0.75, stride(0, 0)), (1.0, stride(28, -0.7))])

    # 바닐라 근접 공격은 피해가 먼저 들어가므로 들어 올리는 동작을 아주 짧게 한다
    lift = mix(armu_r=(138, 0, 6), armf_r=(34, 0, 0), weapon=(-120, 0, 0), chest=(8, -14, 0), cape1=(-2, 0, 0))
    cut = mix(armu_r=(58, 0, -16), armf_r=(12, 0, 0), weapon=(-170, 0, 0), chest=(-26, 16, 0), head=(14, 0, 0),
              legu_r=(-22, 0, 4), legu_l=(34, 0, -4), legl_l=(-32, 0, 0), root={"r": ZERO, "p": (0, -1, -1.5)}, cape1=(-34, 0, 0), cape2=(-14, 0, 0))
    m.poses("attack", 0.65, "once", [(0, rest), (0.08, lift), (0.18, cut), (0.32, cut), (0.65, rest)])

    # 재에서 몸을 일으킨다
    crouch = mix(chest=(-50, 0, 0), head=(-20, 0, 0), legu_r=(60, 0, 6), legl_r=(-90, 0, 0), legu_l=(60, 0, -6), legl_l=(-90, 0, 0), root={"r": ZERO, "p": (0, -30, 0)})
    m.poses("spawn", 1.0, "once", [(0, crouch), (0.55, {**crouch, "root": {"r": ZERO, "p": (0, -6, 0)}}), (1.0, rest)])

    # 시체는 1초 뒤 사라지므로 그 안에 무너져 재가 된다
    down = mix(chest=(-58, 0, 8), head=(-30, 0, 0), armu_r=(20, 0, 20), armf_r=(10, 0, 0), armu_l=(20, 0, -20), legu_r=(24, 0, 8), legl_r=(-104, 0, 0),
               legu_l=(24, 0, -8), legl_l=(-104, 0, 0), root={"r": ZERO, "p": (0, -8, 0)})
    m.poses("death", 0.95, "once", [(0, rest), (0.15, mix(chest=(18, 0, 6), head=(20, 0, 0))), (0.55, down), (0.95, down)])
    m.key("root", "scale", (0, ONE), (0.6, ONE), (0.95, (1, 0.04, 1)))


def main():
    models = [minion(k) for k in SCALE]
    for m in models:
        p = m.save()
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" in sys.argv:
        big, act = dict(size=(330, 430), scale=8, mid=20), dict(yaw=230, size=(280, 300), scale=5, mid=18)
        for m in models:
            el.strip(ROOT / f"build/{m.name}.png", [el.shot(m, "idle", 0, y, **big) for y in (180, 215, 0)])
            el.strip(ROOT / f"build/{m.name}_anim.png", [el.shot(m, a, t, **act) for a, t in (("walk", 0), ("attack", 0.08), ("attack", 0.2), ("spawn", 0.55), ("death", 0.55))])


if __name__ == "__main__":
    main()
