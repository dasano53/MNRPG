"""성장 속도 점검표: 레벨마다 몇 마리, 몇 분을 잡아야 하고 골드가 얼마나 쌓이는지 설정 파일로 셈한다.

python tools/growth.py            (pyyaml 필요)

혼자, 검, 전투 포인트는 모두 힘, 그 레벨에 낄 수 있는 등급의 장비(강화 없음)라고 본다.
실제 사냥에서 재야 아는 값은 아래 세 상수뿐이다. 실제로 재 보고 고친다.
"""
from pathlib import Path

import yaml

UPTIME = 0.7        # 싸우는 동안 평타가 맞는 비율
MOVE = 2.0          # 한 마리 잡고 다음 몬스터까지 가는 초
SWING = 1.6         # 철검의 초당 휘두르기

ROOT = Path(__file__).resolve().parent.parent / "plugin/src/main/resources"
load = lambda name: yaml.safe_load((ROOT / name).read_text(encoding="utf-8"))
cfg, dun, gear, quests = load("config.yml"), load("dungeons.yml"), load("gear.yml"), load("quests.yml")["quests"]
mobs, run, fields = dun["mobs"], dun["runaway"], sorted(dun["fields"].values(), key=lambda f: f["level"])
tiers = list(gear["weapon-tiers"].items())

need = lambda level: round(cfg["leveling"]["base"] * level ** cfg["leveling"]["exponent"])


def mob_gold(hp):
    soft = cfg["gold-soft-health"]
    return cfg["gold-per-mob-health"] * (hp if hp <= soft else soft * (hp / soft) ** cfg["gold-soft-power"])


def tier_at(level): return [t for t in tiers if t[1]["level"] <= level][-1]


def gear_attack(tier):
    return sum(g.get("attack", 0) for g in gear["gear"].values() if g["tier"] == tier and g["slot"] in ("HEAD", "CHEST", "LEGS", "FEET", "RING", "NECKLACE", "EARRING"))


def dps(level, mastery):
    tid, t = tier_at(level)
    st = cfg["stats"]
    base = cfg["weapons"]["SWORD"]["damage"] * t["power"] * (1 + cfg["mastery"]["damage-per-level"] * mastery)
    strength = level - 1
    hit = base * (1 + st["damage-per-str"] * strength) * (1 + gear_attack(tid)) * SWING * UPTIME
    skill = base * (1 + st["damage-per-str"] * strength * 0.5) * 0.09 * st["mana-regen-per-sec"]      # 권능은 마나 1에 계수 0.09 쯤
    return hit + skill


def mastery_level(total):
    m, level = cfg["mastery"], 0
    while level < m["max-level"] and total >= (n := m["base"] * (level + 1) ** m["exponent"]):
        total, level = total - n, level + 1
    return level


def main():
    print(f"{'Lv':>3} {'필요 경험치':>9} {'사냥터':<14}{'한 마리 초':>7}{'마리':>6}{'분':>6}{'누적 시간':>8}{'시간당 골드':>9}{'누적 골드':>10}")
    total = minutes = gold = 0
    for level in range(1, 50):
        f = [x for x in fields if x["level"] <= level][-1]
        weight = sum(w for _, w in f["spawns"])
        avg = lambda fn: sum(fn(mobs[m]["hp"]) * w for m, w in f["spawns"]) / weight
        hp = avg(lambda h: h)
        sec = max(f["respawn"], hp / dps(level, mastery_level(total)) + MOVE)
        kills = need(level) / (hp * cfg["exp-per-mob-health"])
        per = avg(mob_gold) * (1 + run["chance"] * run["worth"])      # 줄행랑 궤짝을 모두 잡을 때
        minutes += kills * sec / 60
        gold += kills * per
        total += need(level)
        print(f"{level:>3} {need(level):>12,} {f['name']:<12}{sec:>9.1f}{kills:>8.0f}{kills * sec / 60:>7.0f}{minutes / 60:>9.1f}{per * 3600 / sec:>12,.0f}{gold:>12,.0f}")
    print("\n이야기 의뢰: 받을 수 있는 레벨과, 그 의뢰 보상이 그 레벨 필요 경험치의 몇 % 인지")
    for q in quests.values():
        if q.get("daily") or q.get("weekly") or q.get("job") or not q.get("rewards"):
            continue
        level = q.get("min-level", 1)
        print(f"  Lv.{level:<3}{q['name']:<20} 경험치 {q['rewards'].get('exp', 0) / need(level):>5.0%}   골드 {q['rewards'].get('gold', 0):,}")
    story = [q["rewards"] for q in quests.values() if q.get("rewards") and not (q.get("daily") or q.get("weekly") or q.get("job"))]
    print(f"  합계 경험치 {sum(r.get('exp', 0) for r in story):,} (1~50 필요 {total:,}), 골드 {sum(r.get('gold', 0) for r in story):,}")
    print("\n던전 한 바퀴: 몬스터 체력 합, 보상")
    for d in sorted(dun["dungeons"].values(), key=lambda d: d["min-level"]):
        level = d["min-level"]
        hp = mobs[d["boss"]]["hp"] + sum(mobs[m]["hp"] * n for w in d["waves"] or [] for m, n in w)
        boss = mobs[d["boss"]]["hp"]
        killed = sum(mobs[m]["hp"] * n for w in d["waves"] or [] for m, n in w) + min(1024, boss)
        t = hp / dps(level, 5) / 60 + 1.5
        exp = d["rewards"]["exp"] + killed
        print(f"  Lv.{level:<3}{d['name']:<14}{'토벌' if d.get('raid') else '    '} 체력 {hp:>6,}  혼자 {t:>4.1f}분  경험치 {exp:>6,} (레벨의 {exp / need(level):.0%})  골드 {d['rewards']['gold']:,}")


if __name__ == "__main__":
    main()
