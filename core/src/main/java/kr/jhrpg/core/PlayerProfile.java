package kr.jhrpg.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** 플레이어 한 명의 성장 상태. 저장/로드는 plugin 쪽 저장소가 맡는다. */
public final class PlayerProfile {
    public final UUID id;
    private int level = 1;
    private long exp;
    private int combatPoints;
    private int lifePoints;
    private final Map<Stat, Integer> stats = new EnumMap<>(Stat.class);
    private double mana;
    private long gold;
    private final SkillBook skills = new SkillBook();
    /** 무기마다 쌓인 숙련 경험치 */
    private final Map<WeaponType, Long> mastery = new EnumMap<>(WeaponType.class);

    public PlayerProfile(UUID id) {
        this.id = id;
    }

    public int level() { return level; }
    public long exp() { return exp; }
    public int combatPoints() { return combatPoints; }
    public int lifePoints() { return lifePoints; }
    public int stat(Stat s) { return stats.getOrDefault(s, 0); }
    public Map<Stat, Integer> stats() { return Map.copyOf(stats); }
    public double mana() { return mana; }
    public long gold() { return gold; }
    public SkillBook skills() { return skills; }
    public long mastery(WeaponType w) { return mastery.getOrDefault(w, 0L); }
    public Map<WeaponType, Long> mastery() { return Map.copyOf(mastery); }

    public void addMastery(WeaponType w, long exp) { mastery.merge(w, exp, Long::sum); }

    public void setMana(double mana) { this.mana = mana; }

    /** 골드를 더한다 (음수 불가). */
    public void addGold(long amount) {
        if (amount < 0) throw new IllegalArgumentException("음수 골드: " + amount);
        gold += amount;
    }

    /** 골드를 쓴다. 모자라면 false 이고 아무것도 바뀌지 않는다. */
    public boolean spendGold(long amount) {
        if (amount < 0 || gold < amount) return false;
        gold -= amount;
        return true;
    }

    /** 저장소에서 불러올 때만 쓴다. */
    public void restoreGold(long gold) { this.gold = gold; }

    /** 저장소에서 불러올 때만 쓴다. */
    public void restore(int level, long exp, int combatPoints, int lifePoints, Map<Stat, Integer> stats) {
        this.level = level;
        this.exp = exp;
        this.combatPoints = combatPoints;
        this.lifePoints = lifePoints;
        this.stats.clear();
        this.stats.putAll(stats);
    }

    /** 경험치를 더하고 오른 레벨 수를 돌려준다. levelCap 에서 멈추면 한 레벨 분량까지만 쌓아 둔다 (상한이 풀리면 바로 1레벨 오름). */
    public int addExp(long amount, Leveling leveling, int levelCap) {
        exp += amount;
        int gained = 0;
        while (level < levelCap && exp >= leveling.expToNext(level)) {
            exp -= leveling.expToNext(level);
            level++;
            gained++;
            combatPoints++;
            if (level % 5 == 0) lifePoints++;
        }
        if (level >= levelCap) exp = Math.min(exp, leveling.expToNext(level));
        return gained;
    }

    /** 쓴 포인트를 모두 돌려받는다. */
    public void resetStats() {
        stats.forEach((s, n) -> {
            if (s.combat) combatPoints += n;
            else lifePoints += n;
        });
        stats.clear();
    }

    /** 포인트를 써서 스탯을 올린다. 포인트가 모자라면 false. */
    public boolean spend(Stat stat, int amount) {
        if (amount <= 0) return false;
        if (stat.combat) {
            if (combatPoints < amount) return false;
            combatPoints -= amount;
        } else {
            if (lifePoints < amount) return false;
            lifePoints -= amount;
        }
        stats.merge(stat, amount, Integer::sum);
        return true;
    }
}
