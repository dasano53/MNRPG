"""토벌 보스 '이끼 거상 오르둔' 생성기: 1·2단계 모델과 공격 이펙트 4종. 칠하는 법과 이펙트 뼈대는 gen_ember_lord.py 를 쓴다.

사용법 (MNSEVER 폴더에서):  python tools/gen_colossus.py [--preview]
출력: models/boss/jhboss_colossus{,2}.bbmodel, models/fx/jhfx_moss_*.bbmodel  →  서버 BetterModel/models 에도 복사
미리보기: build/colossus.png, build/colossus_anim.png, build/colossus_fx.png

좌표: 앞 = -Z, 오른손 = +X, 발밑 = 원점. 키 약 56px 로 만들고 게임에서 scale 2.6 으로 키운다 (약 9칸).
공격 동작의 타격 시각(HIT)은 dungeons.yml 의 moss_colossus windup 과 같아야 한다.
이펙트의 길이·반지름·타이밍은 잿불 것과 같다 (Boss.java 가 같은 상수를 쓴다).
"""
import math
import random
import shutil
import sys

import gen_ember_lord as el
from gen_chests import THEMES, colors
from gen_fx_models import GONE, ONE, ROOT, SERVER, ZERO

HIT = {"slam": 1.3, "fissure": 1.1, "ring": 1.3, "swords": 1.5}
STONE = dict(THEMES["moss"], plate=[(30, 34, 34), (52, 58, 54), (78, 86, 78), (108, 116, 102), (144, 150, 130), (186, 190, 166)],
             char=[(20, 26, 24), (34, 42, 36), (50, 60, 50), (68, 80, 66), (92, 104, 84), (120, 132, 104)],
             brass=[(36, 40, 28), (58, 66, 40), (84, 94, 56), (114, 124, 76), (150, 158, 104)],
             leather=[(34, 26, 20), (56, 42, 30), (82, 62, 42), (112, 86, 58)])

REST = {"root": {"p": (0, 0, 0)}, "waist": {"r": (0, 0, 0), "p": (0, 0, 0)}, "chest": (-10, 0, 0), "head": (8, 0, 0),
        "armu_r": (12, 0, 10), "armf_r": (18, 0, -6), "armu_l": (12, 0, -10), "armf_l": (18, 0, 6),
        "legu_r": (6, 0, 5), "legl_r": (-6, 0, 0), "legu_l": (-4, 0, -5), "legl_l": (-4, 0, 0)}


def mix(**over):
    return {**REST, **over}


def colossus(phase):
    """phase 1: 이끼 덮인 돌갑옷 / phase 2: 가슴이 갈라져 숲의 심장이 드러나고 온몸의 틈이 빛난다"""
    m = el.Painted("jhboss_colossus" + ("" if phase == 1 else "2"), el.BOSS, seed=30 + phase, dens=1.5)
    whole = phase == 1
    rock = "plate" if whole else "char"
    root = m.bone("root", (0, 0, 0))
    waist = m.bone("waist", (0, 15, 0), parent=root)
    m.box(waist, (0, 16, 0), (14, 6, 10), rock)
    m.box(waist, (0, 13.4, -5), (7, 8, 1.4), "cloth", fray=True); m.box(waist, (0, 13, 5), (9, 8, 1.4), "cloth", fray=True)
    for s in (1, -1): m.box(waist, (s * 6.4, 14.6, 0), (3, 6, 8), "plate", trim=whole)

    chest = m.bone("chest", (0, 19, 0), parent=waist)
    m.box(chest, (0, 21.6, 0), (16, 6, 12), rock)
    m.box(chest, (0, 32, 1), (26, 17, 17), rock)                               # 바위산 같은 몸통
    m.box(chest, (0, 41.4, 3), (20, 4, 13), rock)
    if whole:
        for s in (1, -1):
            m.box(chest, (s * 6.6, 32.6, -8.4), (10.6, 11, 2.6), "plate", trim=True)
            m.box(chest, (s * 5, 24.2, -6.6), (6.6, 4.4, 2), "plate")
        m.box(chest, (0, 32, -9.4), (3.6, 13, 2), "brass"); m.box(chest, (0, 34, -10.4), (2, 5, 1), "ember")   # 가슴의 봉인 돌
    else:
        m.box(chest, (0, 31.6, -7.8), (9, 10, 2.4), "ember"); m.box(chest, (0, 31.6, -9), (5, 6, 1.6), "ember")  # 숲의 심장
        for s in (1, -1):
            for i, (y, a) in enumerate(((37.4, 24), (32, 0), (26.6, -24))):    # 심장을 움켜쥔 나무뿌리 갈비뼈
                b = m.bone(f"rib_{'r' if s > 0 else 'l'}{i}", (s * 11, y, -8), (0, s * 14, s * a), chest)
                m.box(b, (s * 7.4, y, -9.4), (8.6, 2, 2.4), "horn")
            m.box(chest, (s * 9, 24.6, -7.8), (1, 6, 0.8), "ember"); m.box(chest, (s * 12.2, 33, -7.7), (0.9, 9, 0.8), "ember")
    # 등에 진 폐허: 부러진 기둥 셋과 나무 한 그루
    for i, (x, z, h, r) in enumerate(((-8, 7, 12, (14, 0, 12)), (-1, 10, 8, (20, 0, 0)), (4, 6, 6, (8, 0, -6)))):
        b = m.bone(f"pillar{i}", (x, 42, z), r, chest)
        m.box(b, (x, 42 + h / 2, z), (4, h, 4), "plate"); m.box(b, (x, 43, z), (5.2, 2, 5.2), "brass"); m.box(b, (x + 0.6, 42.6 + h, z), (2.6, 2, 3), "plate")
    tree = m.bone("tree", (9, 41, 5), (6, 0, -10), chest)
    m.box(tree, (9, 46, 5), (2.6, 11, 2.6), "horn"); m.box(tree, (9, 54, 5), (12, 6, 11), "cloth"); m.box(tree, (8, 58.4, 5), (8, 4, 8), "cloth"); m.box(tree, (13.4, 51, 3), (6, 4, 6), "cloth")
    if not whole:
        for x, y, z in ((3.4, 55, 2), (8, 57, -0.6), (14.6, 53, 1), (10, 60.4, 3)): m.box(tree, (x, y, z), (1.6, 1.6, 1.6), "ember")   # 빛나는 열매
    m.box(chest, (-3, 43.6, 2), (15, 1.6, 12), "cloth")                        # 어깨를 덮은 이끼
    for x, w in ((-9.4, 6), (8.6, 7)): m.box(chest, (x, 38.6, -8.2 if not whole else -10), (w, 7, 0.9), "cloth", fray=True)

    head = m.bone("head", (0, 38, -8), parent=chest)
    m.box(head, (0, 39, -12), (10, 9, 9), rock)
    m.box(head, (0, 43, -14.6), (11.4, 2.6, 5), "plate")
    m.box(head, (0, 38.2, -16.8), (2.6, 5.4, 1.4), "plate")                    # 콧등
    for s in (1, -1):
        m.box(head, (s * 2.9, 39.6, -16.4), (2.6, 1.5, 0.6), "ember")
        b = m.bone(f"brow_{'r' if s > 0 else 'l'}", (s * 1, 40.8, -16.6), (0, 0, s * 20), head)    # 찌푸린 눈두덩이 눈을 반쯤 덮는다
        m.box(b, (s * 3.6, 41.4, -16.8), (6.6, 2.4, 2.4), "plate")
        m.box(head, (s * 4.4, 37, -15.8), (2.2, 3.6, 2.2), rock)
    jaw = m.bone("jaw", (0, 36, -11), parent=head)
    m.box(jaw, (0, 34.6, -13.2), (9, 3.6, 8), "plate"); m.box(jaw, (0, 36.5, -12), (6, 0.5, 5), "ember")   # 입을 벌릴 때만 보이는 빛
    for x in (-3.4, 3.4): m.box(jaw, (x, 36.8, -16.4), (1.4, 3, 1.4), "horn")   # 엄니
    for x in (-3.2, 0, 3.2): m.box(jaw, (x, 32, -16), (2.4, 5, 1), "cloth", fray=True)      # 이끼 수염
    m.box(head, (0, 44.2, -11), (9, 1.4, 8), "cloth")
    for s in (1, -1):                                                          # 나뭇가지 뿔
        a = m.bone(f"antler_{'r' if s > 0 else 'l'}", (s * 4, 43, -11), (0, 0, s * -42), head)
        m.box(a, (s * 4, 47, -11), (2, 9, 2), "horn")
        b = m.bone(f"antler2_{'r' if s > 0 else 'l'}", (s * 4, 50, -11), (10, 0, s * 38), a)
        m.box(b, (s * 4, 54, -11), (1.5, 8, 1.5), "horn")
        c = m.bone(f"antler3_{'r' if s > 0 else 'l'}", (s * 4, 48, -11), (-34, 0, s * -30), a)
        m.box(c, (s * 4, 51, -11), (1.2, 6, 1.2), "horn"); m.box(b, (s * 4, 58.4, -11), (0.9, 2, 0.9), "ember")

    for side, s in (("r", 1), ("l", -1)):                                      # 땅에 닿을 듯한 거대한 팔
        up = m.bone(f"armu_{side}", (s * 14.5, 38, 1), parent=chest)
        m.box(up, (s * 16, 39, 1), (11, 10, 13), "plate", trim=whole); m.box(up, (s * 16.4, 44.6, 1), (9, 1.6, 11), "cloth")
        for z in (-2.5, 3.5): m.box(up, (s * 19.4, 45.6, z), (2.4, 4, 2.4), rock)
        m.box(up, (s * 16.4, 30, 1), (7.4, 10, 8.4), rock)
        if not whole: m.box(up, (s * 16.4, 30, -3.4), (1.2, 8, 0.8), "ember")
        fo = m.bone(f"armf_{side}", (s * 16.4, 25.4, 1), parent=up)
        m.box(fo, (s * 16.4, 25, 1), (8.4, 3, 9.4), "horn")
        m.box(fo, (s * 16.6, 17.4, 0.6), (11, 13, 12), rock, trim=whole)
        m.box(fo, (s * 22.2, 18, 0.6), (1, 10, 9), "cloth"); m.box(fo, (s * 16.6, 23.4, -5.6), (8, 5, 0.9), "cloth", fray=True)
        m.box(fo, (s * 16.6, 7.6, 0), (9.6, 7, 10), "plate")                   # 주먹
        for i in range(3): m.box(fo, (s * (13.6 + i * 3), 6.4, -5.6), (2.6, 5, 2.4), rock)
        m.box(fo, (s * 11.4, 8, -2.4), (2.4, 4.6, 3.6), rock)
        if whole: m.box(fo, (s * 16.6, 17, -5.6), (2, 7, 0.8), "ember")
        else:
            for x, h in ((14, 6), (16.6, 10), (19.4, 7)): m.box(fo, (s * x, 17, -5.7), (1.1, h, 0.8), "ember")

        leg = m.bone(f"legu_{side}", (s * 5, 14.6, 0), parent=root)
        m.box(leg, (s * 5.4, 11, 0), (8, 8, 9), rock)
        lo = m.bone(f"legl_{side}", (s * 5.6, 8, 0), parent=leg)
        m.box(lo, (s * 5.8, 4.6, 0), (9.6, 8, 10.4), "plate", trim=whole); m.box(lo, (s * 5.8, 1, -2.4), (10, 2, 12), rock)
        m.box(lo, (s * 5.8, 8.6, -5), (6, 3, 1.4), "cloth", fray=True)
        if not whole: m.box(lo, (s * 5.8, 5, -5.4), (1.2, 5, 0.8), "ember")
    if not whole:                                                              # 심장에서 새어 나와 맴도는 빛씨
        orbit = m.bone("orbit", (0, 34, 0), parent=root)
        for i in range(6):
            a = math.tau * i / 6
            x, y, z = 25 * math.cos(a), 30 + 7 * (i % 3), 25 * math.sin(a)
            b = m.bone(f"seed{i}", (x, y, z), (30 * i, 45, 0), orbit)
            m.box(b, (x, y, z), (1.8, 1.8, 1.8), "ember")
    animate(m, whole)
    return m


def animate(m, whole):
    def ambient(length):
        m.key("tree", "rotation", (0, ZERO), (length / 2, (0, 0, 3)), (length, ZERO))
        if not whole: m.key("orbit", "rotation", (0, ZERO), (length / 2, (0, 180, 0)), (length, (0, 360, 0)))

    breathe = mix(chest=(-13, 0, 0), head=(12, 0, 0), waist={"r": (0, 0, 0), "p": (0, -0.8, 0)}, armu_r=(15, 0, 13), armu_l=(15, 0, -13), jaw=(-4, 0, 0))
    m.poses("idle", 4.0, "loop", [(0, mix(jaw=ZERO)), (2.0, breathe), (4.0, mix(jaw=ZERO))]); ambient(4.0)

    def stride(a, y):
        return mix(legu_r=(a, 0, 5), legl_r=(-abs(a) if a < 0 else -6, 0, 0), legu_l=(-a, 0, -5), legl_l=(-6 if a < 0 else -abs(a), 0, 0),
                   chest=(-14, a * 0.35, -a * 0.12), armu_r=(12 - a * 0.9, 0, 9), armu_l=(12 + a * 0.9, 0, -9), root={"p": (0, y, 0)})
    m.poses("walk", 2.0, "loop", [(0, stride(26, -1.2)), (0.5, stride(0, 0.4)), (1.0, stride(-26, -1.2)), (1.5, stride(0, 0.4)), (2.0, stride(26, -1.2))]); ambient(2.0)

    open_, shut = (-22, 0, 0), ZERO
    # 두 주먹 강타
    up = mix(armu_r=(160, 0, 14), armf_r=(24, 0, -10), armu_l=(160, 0, -14), armf_l=(24, 0, 10), chest=(16, 0, 0), head=(-6, 0, 0), jaw=open_,
             legu_r=(-6, 0, 7), legu_l=(-6, 0, -7), waist={"r": (6, 0, 0), "p": (0, 1, 0)})
    down = mix(armu_r=(78, 0, -8), armf_r=(8, 0, 0), armu_l=(78, 0, 8), armf_l=(8, 0, 0), chest=(-52, 0, 0), head=(34, 0, 0), jaw=shut,
               root={"p": (0, -3, 0)}, legu_r=(30, 0, 9), legl_r=(-44, 0, 0), legu_l=(30, 0, -9), legl_l=(-44, 0, 0), waist={"r": (-8, 0, 0), "p": (0, -1, -2)})
    h = HIT["slam"]
    m.poses("slam", h + 1.2, "once", [(0, mix(jaw=shut)), (0.6, up), (h - 0.14, {**up, "chest": (21, 0, 0)}), (h, down), (h + 0.5, down), (h + 1.2, mix(jaw=shut))])
    # 땅 가르기: 오른 주먹을 뒤로 크게 당겼다가 땅을 긁어 올린다
    back = mix(armu_r=(-52, 0, 34), armf_r=(40, 0, 0), armu_l=(48, 0, -8), armf_l=(30, 0, 0), chest=(-6, -34, 0), head=(6, 28, 0), jaw=shut, legu_r=(-18, 0, 6), legu_l=(22, 0, -6), legl_l=(-24, 0, 0))
    rip = mix(armu_r=(92, 0, -16), armf_r=(10, 0, 0), armu_l=(-30, 0, -26), armf_l=(24, 0, 0), chest=(-34, 34, 0), head=(20, -24, 0), jaw=open_,
              root={"p": (0, -2, 0)}, legu_r=(28, 0, 6), legl_r=(-30, 0, 0), legu_l=(-20, 0, -6), legl_l=(-16, 0, 0))
    h = HIT["fissure"]
    m.poses("fissure", h + 1.1, "once", [(0, mix(jaw=shut)), (0.5, back), (h - 0.14, back), (h, rip), (h + 0.5, rip), (h + 1.1, mix(jaw=shut))])
    # 발 구르기: 오른발을 높이 들었다가 밟는다
    lift = mix(legu_r=(74, 0, 10), legl_r=(-60, 0, 0), legu_l=(-8, 0, -8), chest=(8, 10, -10), armu_r=(30, 0, 50), armu_l=(30, 0, -50), head=(0, 0, 6), jaw=open_, root={"p": (0, 0.6, 0)})
    stomp = mix(legu_r=(16, 0, 10), legl_r=(-22, 0, 0), legu_l=(14, 0, -10), legl_l=(-26, 0, 0), chest=(-26, 0, 0), armu_r=(20, 0, 22), armu_l=(20, 0, -22), head=(20, 0, 0), jaw=shut, root={"p": (0, -2.6, 0)})
    h = HIT["ring"]
    m.poses("ring", h + 1.0, "once", [(0, mix(jaw=shut)), (0.6, lift), (h - 0.12, lift), (h, stomp), (h + 0.5, stomp), (h + 1.0, mix(jaw=shut))])
    # 바위 비: 두 팔을 벌려 하늘에 포효한 뒤 끌어내린다
    roar = mix(armu_r=(70, 0, 78), armf_r=(50, 0, 0), armu_l=(70, 0, -78), armf_l=(50, 0, 0), chest=(20, 0, 0), head=(30, 0, 0), jaw=(-34, 0, 0))
    pull = mix(armu_r=(50, 0, 8), armf_r=(60, 0, 0), armu_l=(50, 0, -8), armf_l=(60, 0, 0), chest=(-30, 0, 0), head=(16, 0, 0), jaw=shut, root={"p": (0, -1.6, 0)}, legu_r=(20, 0, 7), legl_r=(-28, 0, 0), legu_l=(20, 0, -7), legl_l=(-28, 0, 0))
    h = HIT["swords"]
    m.poses("swords", h + 0.9, "once", [(0, mix(jaw=shut)), (0.55, roar), (h - 0.16, {**roar, "head": (34, 0, 0)}), (h, pull), (h + 0.4, pull), (h + 0.9, mix(jaw=shut))])

    kneel = mix(armu_r=(64, 0, -4), armf_r=(6, 0, 0), armu_l=(64, 0, 4), armf_l=(6, 0, 0), chest=(-42, 0, 0), head=(-8, 0, 0), jaw=shut,
                root={"p": (0, -6, 0)}, legu_r=(56, 0, 8), legl_r=(-86, 0, 0), legu_l=(56, 0, -8), legl_l=(-86, 0, 0))
    burst = mix(armu_r=(30, 0, 88), armf_r=(30, 0, 0), armu_l=(30, 0, -88), armf_l=(30, 0, 0), chest=(26, 0, 0), head=(26, 0, 0), jaw=(-34, 0, 0), root={"p": (0, 1, 0)})
    if whole:
        shake = [(0.5 + 0.1 * i, {**kneel, "chest": (-42, 0, 3 if i % 2 else -3)}) for i in range(1, 12)]
        m.poses("transform", 2.1, "once", [(0, mix(jaw=shut)), (0.5, kneel), *shake, (1.85, burst), (2.1, burst)])
    else:
        m.poses("emerge", 1.4, "once", [(0, burst), (0.8, {**burst, "chest": (30, 0, 0)}), (1.4, mix(jaw=shut))])
    fall = mix(armu_r=(120, 0, 30), armf_r=(10, 0, 0), armu_l=(120, 0, -30), armf_l=(10, 0, 0), chest=(-70, 0, 6), head=(-14, 0, 10), jaw=(-20, 0, 0),
               root={"p": (0, -8, 0)}, legu_r=(40, 0, 10), legl_r=(-100, 0, 0), legu_l=(40, 0, -10), legl_l=(-100, 0, 0))
    m.poses("death", 2.0, "once", [(0, mix(jaw=shut)), (0.5, {**burst, "chest": (18, 0, 6)}), (1.0, kneel), (1.45, fall), (2.0, fall)])
    m.key("root", "scale", (0, ONE), (1.6, ONE), (2.0, (1.1, 0.02, 1.1)))


def fx_boulder():
    """이끼 낀 바위가 떨어져 박히고 둘레로 돌가시가 솟는다. 떨어지는 시각은 잿불 검과 같다 (SWORD_LAND)"""
    m = el.Painted("jhfx_moss_sword", el.FX, seed=12, dens=1)
    m.new_anim("play", 1.6, "once")
    b, t = m.bone("rock", (0, 10, 0), (14, 25, 9)), el.SWORD_LAND
    m.box(b, (0, 13, 0), (26, 22, 24), "plate"); m.box(b, (3, 24, -1), (18, 8, 17), "plate"); m.box(b, (-6, 4, 2), (16, 9, 18), "char")
    m.box(b, (0, 13, 0), (27, 3, 25), "ember"); m.box(b, (4, 28.6, -1), (17, 2, 16), "cloth"); m.box(b, (-4, 21, -12.4), (14, 8, 1), "cloth", fray=True)
    trail = m.bone("trail", (0, 40, 0), parent=b)
    for a, size, sides in ((0, (22, 56, 0.1), ("north", "south")), (1, (0.1, 56, 22), ("east", "west"))): m.box(trail, (0, 60, 0), size, "flame", sides=sides)
    m.key("rock", "position", (0, (0, 190, 0)), (t, ZERO), (t + 0.06, (0, 3, 0)), (t + 0.12, ZERO), (1.3, ZERO), (1.6, (0, -34, 0)))
    m.key("rock", "rotation", (0, (-60, 40, 20)), (t, ZERO)); m.key("trail", "scale", (0, ONE), (t, ONE), (t + 0.08, GONE))
    m.key("rock", "scale", (0, (0.7, 0.7, 0.7)), (0.15, ONE), (1.35, ONE), (1.6, GONE))
    for i in range(8):
        a = math.tau * i / 8
        x, z = 24 * math.sin(a), -24 * math.cos(a)
        o = m.bone(f"out{i}", (x, 0, z), (0, -math.degrees(a), 0)); c = m.bone(f"spk{i}", (x, 0, z), (-32, 0, 0), o)
        el.spike(m, c, x, z, 22, 7.5); el.rise(m, c, t + 0.02, 19, 0.45, 0.25)
    return m


def named(m, name):
    m.name = name
    return m


def build():
    with colors(**STONE):
        return [colossus(1), colossus(2), named(el.fx_fissure(), "jhfx_moss_fissure"), el.fx_ring("jhfx_moss_ring", 72, 144, 22, 40),
                el.fx_ring("jhfx_moss_core", 0, 72, 13, 34), fx_boulder()]


def main():
    made = build()
    paths = [m.save() for m in made]
    for p in paths:
        if "--preview" not in sys.argv and SERVER.exists(): shutil.copy(p, SERVER / p.name)
        print(f"  {p.stem}: {p.stat().st_size // 1024}KB")
    if "--preview" not in sys.argv: return
    a, b, *fx = made
    B, view = ROOT / "build", dict(size=(420, 460), scale=6, mid=30)
    el.strip(B / "colossus.png", [el.shot(m, "idle", 0, y, **view) for m in (a, b) for y in (180, 215)] + [el.shot(a, "idle", 0, 20, **view)])
    el.strip(B / "colossus_face.png", [el.shot(m, n, t, yaw, 6, (460, 420), 16, 38) for m, n, t, yaw in ((a, "idle", 0, 180), (a, "idle", 0, 215), (b, "swords", 1.0, 215))])
    act = dict(yaw=225, size=(330, 360), scale=4.2, mid=28)
    el.strip(B / "colossus_anim.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "walk", 0), (a, "slam", 1.0), (a, "slam", 1.4), (a, "fissure", 0.9), (a, "fissure", 1.2))])
    el.strip(B / "colossus_anim2.png", [el.shot(m, n, t, **act) for m, n, t in ((a, "ring", 1.0), (a, "ring", 1.4), (b, "swords", 1.0), (a, "transform", 1.2), (b, "death", 1.5))])
    el.strip(B / "colossus_fx.png", [el.shot(fx[0], "play", 0.62, 235, 25, (520, 400), 1.9, 10), el.shot(fx[1], "play", 0.4, 200, 35, (520, 400), 1.6, 10), el.shot(fx[3], "play", 0.3, 200, 15, (300, 400), 2.4, 70), el.shot(fx[3], "play", 0.7, 200, 15, (400, 400), 4, 20)])


if __name__ == "__main__":
    main()
