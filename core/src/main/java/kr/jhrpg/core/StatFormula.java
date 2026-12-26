package kr.jhrpg.core;

/**
 * 스탯 -> 전투 수치 변환. 모든 계수는 config.yml 의 stats 에서 온다.
 * 운영 중 밸런스를 서버 재시작 없이 /rpg reload 로 바꿀 수 있게 하려는 것.
 */
public record StatFormula(
        double baseHp, double hpPerVit,
        double baseMana, double manaPerInt, double manaRegenPerSec, double manaRegenPerInt,
        double damagePerStr, double skillDamagePerInt,
        double critPerDex, double critMultiplier) {

    public double maxHp(PlayerProfile p) {
        return baseHp + hpPerVit * p.stat(Stat.VIT);
    }

    public double maxMana(PlayerProfile p) {
        return baseMana + manaPerInt * p.stat(Stat.INT);
    }

    /** 초당 마나 회복 */
    public double manaRegen(PlayerProfile p) {
        return manaRegenPerSec + manaRegenPerInt * p.stat(Stat.INT);
    }

    /** 평타 배율 (1.0 = 그대로) */
    public double attackMultiplier(PlayerProfile p) {
        return 1.0 + damagePerStr * p.stat(Stat.STR);
    }

    /** 스킬 배율 */
    public double skillMultiplier(PlayerProfile p) {
        return 1.0 + skillDamagePerInt * p.stat(Stat.INT) + damagePerStr * p.stat(Stat.STR) * 0.5;
    }

    /** 치명타 확률 (0~1) */
    public double critChance(PlayerProfile p) {
        return Math.min(1.0, critPerDex * p.stat(Stat.DEX));
    }
}
