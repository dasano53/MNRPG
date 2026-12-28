"""권능 밸런스 표: config.yml 의 무기·권능 수치로 보스 하나를 때릴 때의 값을 계산한다.

사용법 (MNSEVER 폴더에서):  python -X utf8 tools/balance.py [config.yml]
목표에서 15% 넘게 벗어난 권능은 끝에 <<< 가 붙고, 하나라도 있으면 종료 코드 1.

마나가 권능을 얼마나 쓸 수 있는지를 정하므로 '마나 1당 피해'를 맞춘다.
  목표 = 등급 값 * 무기 역할 * 종류 값   (견습 무기, 능력치 0 기준)
권능을 새로 넣거나 수치를 바꾸면 이 표를 다시 본다. HITS 는 봇으로 잰 '한 번 쓰면 보스가 맞는 횟수'다.
"""
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
GRADE = {"COMMON": 0.75, "RARE": 0.85, "EPIC": 0.95, "LEGENDARY": 1.1}
# 지키는 힘(방패·보호막)이나 거리가 있으면 낮게, 평타가 약하거나 몸이 약하면 높게
ROLE = {"SWORD": 0.85, "GREATSWORD": 1.1, "DAGGER": 1.1, "SPEAR": 1.0, "AXE": 1.05, "BOW": 0.9, "STAFF": 1.15}
# 한 명만 맞히거나 맞히기 어려우면 높게, 여럿을 맞히거나 끌고 묶으면 낮게
KIND = {"DASH": 0.9, "SLAM": 0.9, "FLURRY": 1.15, "VOLLEY": 1, "RAIN": 1, "LEAP": 0.95, "JUDGMENT": 1, "FISSURE": 0.95, "SWORDFALL": 1, "BOLT": 1, "FIELD": 1,
        "COUNTER": 1.25, "SUMMON": 1, "EXECUTE": 1.05, "BARRAGE": 1, "VENOM": 1.1, "BLINK": 1.15, "BOOMERANG": 1, "PULL": 0.8, "CHAIN": 0.95, "TRAP": 0.9}
INVULN = 0.9                          # 무적이 붙은 권능
BOW_SHOT = 1.6                        # Combat.SHOT: 활은 1초에 한 발, 공격력의 1.6배
SUPPORT = ("HEAL", "GUARD", "BARRIER", "BUFF")
FIGHT = 180                           # 보스전 길이(초)


def hits(s):
    """보스 하나가 맞는 횟수 (피해가 다른 타격은 그 비율로)"""
    n, kind = s.get("hits", 1), s["type"]
    return {"FLURRY": n, "FIELD": n, "SUMMON": n, "VENOM": n, "BOOMERANG": 2, "EXECUTE": 1.5, "COUNTER": 0.8, "TRAP": 1, "CHAIN": 1 + 0.5 * (n - 1),
            "BARRAGE": n * 0.65, "VOLLEY": min(n, 3 + n * 0.25), "RAIN": min(n, 3 + n * 0.25)}.get(kind, 1)


def basic(name, w):
    return w["damage"] * (BOW_SHOT if name == "BOW" else w["speed"])


def goal(weapon, s):
    """마나 1당 피해의 목표"""
    return GRADE[s["grade"]] * ROLE[weapon] * KIND[s["type"]] * (INVULN if s.get("invuln") else 1)


def sustained(conf, weapon, skills):
    """초당 피해: 평타 + 마나가 허락하는 만큼의 권능 (마나 값이 좋은 것부터)"""
    st = conf["stats"]
    mana = st["base-mana"] / FIGHT + st["mana-regen-per-sec"]
    total = 0
    for s in sorted(skills, key=lambda s: -per_mana(conf, weapon, s)):
        use = min(mana, s["mana"] / s["cooldown"])
        total += use * per_mana(conf, weapon, s)
        mana -= use
    return total


def per_mana(conf, weapon, s):
    return conf["weapons"][weapon]["damage"] * s["power"] * hits(s) / s["mana"]


def main():
    path = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "plugin/src/main/resources/config.yml"
    conf = yaml.safe_load(path.read_text(encoding="utf-8"))
    bad = []
    rows = []
    for weapon, skills in conf["powers"].items():
        w = conf["weapons"][weapon]
        print(f"\n{weapon}  평타 초당 {basic(weapon, w):.1f}")
        attack = [s for s in skills if s["type"] not in SUPPORT]
        for s in skills:
            head = f"  {s['grade'][:4]:5}{s['type']:10}{s['id']:16} 대기{s['cooldown']:>3} 마나{s['mana']:>3}"
            if s in attack:
                got, want = per_mana(conf, weapon, s), goal(weapon, s)
                off = got / want - 1
                print(f"{head}  한 번에 {got * s['mana']:6.1f}  마나당 {got:.2f} (목표 {want:.2f}, {off:+.0%})" + ("  <<<" if abs(off) > 0.15 else ""))
                if abs(off) > 0.15:
                    bad.append(s["id"])
            else:
                print(f"{head}  도움 {s['power']}")
        start = [s for s in attack if s["grade"] == "COMMON"]
        best = sorted(attack, key=lambda s: -per_mana(conf, weapon, s))[:4]
        rows.append((weapon, basic(weapon, w), sustained(conf, weapon, start), sustained(conf, weapon, best)))
    skill = {s["id"]: s for skills in conf["powers"].values() for s in skills}
    print("\n연계 (두 권능이 한 번에 주는 피해의 25% 안팎)")
    for l in conf["power-links"]["list"]:
        pair = [skill[l["from"]], skill[l["to"]]]
        share = l["power"] / sum(s["power"] * hits(s) for s in pair)
        off = abs(share - 0.25) > 0.04
        print(f"  {l['id']:13} {share:.0%}" + ("  <<<" if off else ""))
        if off:
            bad.append(l["id"])
    print("\n무기          평타  처음(일반만)  다 모은 뒤(좋은 것 넷)")
    for weapon, b, first, last in rows:
        print(f"  {weapon:11} {b:5.1f}   {b + first:6.1f}       {b + last:6.1f}")
    top = [r[1] + r[3] for r in rows]
    print(f"가장 센 무기 / 가장 약한 무기 = {max(top) / min(top):.2f}\n벗어난 권능 {len(bad)}개 {bad}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
