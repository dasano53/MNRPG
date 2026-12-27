"""정현공책RPG 보스 모델(.bbmodel) 생성기 — BetterModel 이 엔티티에 씌운다.

사용법 (MNSEVER 폴더에서):  py tools/gen_boss_models.py
출력: models/boss/*.bbmodel  →  server/plugins/BetterModel/models/ 에도 복사

규칙은 gen_fx_models.py 와 같다 (16px = 1블록, 앞쪽 = -Z, 원점 = 발밑).
애니메이션 이름:
  idle / walk  — BetterModel 이 서 있을 때/움직일 때 자동 재생 (loop)
  attack, slam, charge — 플러그인 보스 패턴이 재생 (once)
  death        — 죽을 때
"""
import random
import shutil
import sys
from pathlib import Path
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))  # py -I 로 돌려도 옆 파일을 읽도록
from gen_fx_models import Model, ROOT, SERVER

OUT = ROOT / "models/boss"


def stone_texture(seed=7):
    """잿빛 돌: 회색 잡음 + 어두운 균열 + 드문드문 잿불"""
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = rnd.randint(78, 104)
            img.putpixel((x, y), (v, v - 2, v - 6, 255))
    # 균열
    x = rnd.randint(2, 13)
    for y in range(16):
        x = max(0, min(15, x + rnd.choice((-1, 0, 0, 1))))
        img.putpixel((x, y), (44, 40, 40, 255))
        if rnd.random() < 0.25:
            img.putpixel((x, y), (255, 120, 40, 255))
    # 테두리 음영
    for i in range(16):
        for (px, py) in ((i, 0), (0, i)):
            r, g, b, a = img.getpixel((px, py))
            img.putpixel((px, py), (r + 18, g + 18, b + 18, a))
        for (px, py) in ((i, 15), (15, i)):
            r, g, b, a = img.getpixel((px, py))
            img.putpixel((px, py), (r - 22, g - 22, b - 22, a))
    return img


def dark_texture():
    """흑요석 같은 짙은 돌 (관절·받침)"""
    rnd = random.Random(3)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = rnd.randint(28, 44)
            img.putpixel((x, y), (v + 4, v, v + 8, 255))
    return img


def ember_texture():
    """잿불 핵: 가운데 노랗고 가장자리 주황"""
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5)) / 7.5
            img.putpixel((x, y), (255, int(230 - 120 * d), int(120 - 100 * d), 255))
    return img


# 뼈 회전 부호: 서 있는 몸은 -x 가 앞으로 숙이기, 늘어진 팔은 +x 가 앞으로 들기
STONE, DARK, EMBER = 0, 1, 2


def sentinel():
    """잿빛 파수꾼: 등이 굽은 돌 거신. 가슴에 잿불 핵, 등 뒤에 떠 있는 돌 파편."""
    m = Model("jhboss_sentinel", textures=[("stone", stone_texture()), ("dark", dark_texture()),
                                          ("ember", ember_texture())], out=OUT)
    root = m.bone("root", (0, 10, 0))
    body = m.bone("body", (0, 10, 0), parent=root)
    m.cube(body, (-7, 10, -4), (7, 23, 5), STONE)          # 몸통
    m.cube(body, (-8, 18, -5), (8, 24, 6), STONE)          # 어깨 판
    m.cube(body, (-3, 13, -4.6), (3, 18, -4), EMBER)       # 가슴 잿불 핵
    m.cube(body, (-5, 8, -3), (5, 11, 4), DARK)            # 허리
    head = m.bone("head", (0, 23, -2), parent=body)
    m.cube(head, (-4, 21, -7), (4, 27, 0), STONE)          # 머리 (어깨 사이로 앞으로 처짐)
    m.cube(head, (-3, 23.5, -7.4), (3, 24.5, -7), EMBER)   # 눈빛 틈
    m.cube(head, (-5, 26, -5), (5, 28, -1), DARK)          # 이마 돌판
    for side, sx in (("arm_r", -1), ("arm_l", 1)):
        arm = m.bone(side, (sx * 9, 22, 0), parent=body)
        x0, x1 = sorted((sx * 8, sx * 14))
        m.cube(arm, (x0, 9, -3), (x1, 23, 3), STONE)       # 팔
        f0, f1 = sorted((sx * 7.5, sx * 15))
        m.cube(arm, (f0, 2, -4), (f1, 9, 4), STONE)        # 주먹
        m.cube(arm, (f0 - 0.2, 5, -4.3), (f1 + 0.2, 6, 4.3), EMBER)  # 주먹 잿불 띠
    for side, sx in (("leg_r", -1), ("leg_l", 1)):
        leg = m.bone(side, (sx * 4, 10, 0), parent=root)
        x0, x1 = sorted((sx * 1.5, sx * 7))
        m.cube(leg, (x0, 0, -3), (x1, 10, 3), STONE)
        m.cube(leg, (x0 - 0.5, 0, -4), (x1 + 0.5, 2, 3), DARK)  # 발
    for i, (x, y, z) in enumerate(((-6, 30, 6), (0, 33, 7), (6, 30, 6))):
        shard = m.bone(f"shard{i}", (x, y, z), parent=body)
        m.cube(shard, (x - 1.5, y - 3, z - 1), (x + 1.5, y + 3, z + 1), STONE)
        m.cube(shard, (x - 0.5, y - 1, z - 1.3), (x + 0.5, y + 1, z + 1.3), EMBER)

    # 서 있을 때: 숨 쉬듯 들썩, 파편이 떠다닌다
    m.new_anim("idle", 2.4, "loop")
    m.key(body, "position", (0, (0, 0, 0)), (1.2, (0, -0.6, 0)), (2.4, (0, 0, 0)))
    m.key("arm_r", "rotation", (0, (0, 0, 0)), (1.2, (4, 0, 0)), (2.4, (0, 0, 0)))
    m.key("arm_l", "rotation", (0, (0, 0, 0)), (1.2, (4, 0, 0)), (2.4, (0, 0, 0)))
    for i in range(3):
        m.key(f"shard{i}", "position", (0, (0, 0, 0)), (0.6 + 0.3 * i, (0, 1.2, 0)), (2.4, (0, 0, 0)))
        m.key(f"shard{i}", "rotation", (0, (0, 0, 0)), (2.4, (0, 360, 0)))

    # 걸을 때: 무거운 발걸음
    m.new_anim("walk", 1.2, "loop")
    m.key("leg_r", "rotation", (0, (25, 0, 0)), (0.6, (-25, 0, 0)), (1.2, (25, 0, 0)))
    m.key("leg_l", "rotation", (0, (-25, 0, 0)), (0.6, (25, 0, 0)), (1.2, (-25, 0, 0)))
    m.key("arm_r", "rotation", (0, (-15, 0, 0)), (0.6, (15, 0, 0)), (1.2, (-15, 0, 0)))
    m.key("arm_l", "rotation", (0, (15, 0, 0)), (0.6, (-15, 0, 0)), (1.2, (15, 0, 0)))
    m.key(body, "position", (0, (0, 0, 0)), (0.3, (0, -1, 0)), (0.6, (0, 0, 0)), (0.9, (0, -1, 0)), (1.2, (0, 0, 0)))

    # 휘두르기: 오른 주먹을 들었다 내려친다
    m.new_anim("attack", 0.7, "once")
    m.key("arm_r", "rotation", (0, (0, 0, 0)), (0.3, (110, 0, -10)), (0.45, (35, 0, 0)), (0.7, (0, 0, 0)))
    m.key(body, "rotation", (0, (0, 0, 0)), (0.3, (0, 15, 0)), (0.45, (-14, -10, 0)), (0.7, (0, 0, 0)))

    # 대지 강타: 두 팔을 높이 들었다(예고) 땅을 내려친다 — 1.2초에 타격
    m.new_anim("slam", 1.7, "once")
    for arm in ("arm_r", "arm_l"):
        m.key(arm, "rotation", (0, (0, 0, 0)), (0.9, (165, 0, 0)), (1.05, (165, 0, 0)), (1.2, (62, 0, 0)), (1.4, (62, 0, 0)),
              (1.7, (0, 0, 0)))
    m.key(body, "rotation", (0, (0, 0, 0)), (0.9, (12, 0, 0)), (1.05, (12, 0, 0)), (1.2, (-34, 0, 0)), (1.4, (-34, 0, 0)), (1.7, (0, 0, 0)))
    m.key(root, "position", (0, (0, 0, 0)), (1.05, (0, 0, 0)), (1.2, (0, -2, 0)), (1.4, (0, -2, 0)), (1.7, (0, 0, 0)))

    # 돌진: 몸을 숙이고 팔을 뒤로
    m.new_anim("charge", 1.2, "once")
    m.key(body, "rotation", (0, (0, 0, 0)), (0.3, (-28, 0, 0)), (1.0, (-28, 0, 0)), (1.2, (0, 0, 0)))
    for arm in ("arm_r", "arm_l"):
        m.key(arm, "rotation", (0, (0, 0, 0)), (0.3, (-45, 0, 0)), (1.0, (-45, 0, 0)), (1.2, (0, 0, 0)))

    # 덮치기: 웅크렸다가 0.5초에 뛰어올라 1.2초에 두 주먹으로 떨어진다 (BossMoves.java 의 JUMP, windup)
    m.new_anim("leap", 1.8, "once")
    m.key(root, "position", (0, (0, 0, 0)), (0.4, (0, -4, 0)), (0.55, (0, 0, 0)), (1.15, (0, 0, 0)), (1.25, (0, -4, 0)), (1.8, (0, 0, 0)))
    m.key(body, "rotation", (0, (0, 0, 0)), (0.4, (-24, 0, 0)), (0.6, (18, 0, 0)), (1.05, (10, 0, 0)), (1.2, (-34, 0, 0)), (1.45, (-34, 0, 0)), (1.8, (0, 0, 0)))
    for arm in ("arm_r", "arm_l"):
        m.key(arm, "rotation", (0, (0, 0, 0)), (0.4, (-40, 0, 0)), (0.65, (160, 0, 0)), (1.08, (170, 0, 0)), (1.2, (62, 0, 0)), (1.45, (62, 0, 0)), (1.8, (0, 0, 0)))
    for leg, a in (("leg_r", 30), ("leg_l", -20)):
        m.key(leg, "rotation", (0, (0, 0, 0)), (0.4, (a, 0, 0)), (0.7, (-a, 0, 0)), (1.2, (a * 0.6, 0, 0)), (1.8, (0, 0, 0)))

    # 떠도는 파편: 두 팔을 뒤로 당겼다가 1초에 앞으로 밀어 날리고, 되돌아올 때까지 버틴다
    m.new_anim("shards", 3.6, "once")
    m.key(body, "rotation", (0, (0, 0, 0)), (0.6, (14, 0, 0)), (0.9, (14, 0, 0)), (1.0, (-24, 0, 0)), (3.0, (-20, 0, 0)), (3.6, (0, 0, 0)))
    for arm in ("arm_r", "arm_l"):
        m.key(arm, "rotation", (0, (0, 0, 0)), (0.6, (-50, 0, 0)), (0.9, (-50, 0, 0)), (1.0, (95, 0, 0)), (3.0, (88, 0, 0)), (3.6, (0, 0, 0)))
    for i in range(3):
        m.key(f"shard{i}", "scale", (0, (1, 1, 1)), (0.9, (1.6, 1.6, 1.6)), (1.0, (0.01, 0.01, 0.01)), (3.2, (0.01, 0.01, 0.01)), (3.6, (1, 1, 1)))

    # 등장: 하늘에서 떨어져 두 주먹으로 땅을 짚었다가 일어나 울부짖는다 (Boss.java 의 ENTER_HIT, ENTER_ROAR, ENTER)
    m.new_anim("entrance", 3.2, "once")
    m.key(root, "position", (0, (0, 260, 0)), (0.9, (0, -4, 0)), (1.45, (0, -4, 0)), (1.9, (0, 0, 0)), (3.2, (0, 0, 0)))
    m.key(body, "rotation", (0, (-34, 0, 0)), (1.45, (-34, 0, 0)), (1.9, (20, 0, 0)), (2.7, (20, 0, 0)), (3.2, (0, 0, 0)))
    for arm, s in (("arm_r", 1), ("arm_l", -1)):
        m.key(arm, "rotation", (0, (62, 0, 0)), (1.45, (62, 0, 0)), (1.9, (10, 0, 70 * s)), (2.7, (10, 0, 70 * s)), (3.2, (0, 0, 0)))

    # 쓰러짐
    m.new_anim("death", 1.6, "once")
    m.key(root, "rotation", (0, (0, 0, 0)), (0.5, (-10, 0, 0)), (1.2, (85, 0, 0)), (1.6, (85, 0, 0)))
    m.key(root, "position", (0, (0, 0, 0)), (1.2, (0, -6, 0)), (1.6, (0, -8, 0)))
    m.key(root, "scale", (0, (1, 1, 1)), (1.3, (1, 1, 1)), (1.6, (0.01, 0.01, 0.01)))
    return m


def main():
    made = [f().save() for f in (sentinel,)]
    if SERVER.exists():
        for p in made:
            shutil.copy(p, SERVER / p.name)
    print(f"보스 모델 {len(made)}개 -> {OUT.relative_to(ROOT)}" + (" (+ 서버 복사)" if SERVER.exists() else ""))
    for p in made:
        print("  " + p.stem)


if __name__ == "__main__":
    main()
