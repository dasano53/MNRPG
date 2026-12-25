package kr.jhrpg.core;

/** 무기 숙련도. 저장하는 것은 쌓인 경험치뿐이고 레벨은 여기서 셈한다 (설정을 바꿔도 기록이 어긋나지 않게). */
public record Mastery(Leveling leveling, int maxLevel, double damagePerLevel) {
    /** need = 다음 레벨까지 필요한 양. 최대 레벨이면 0 */
    public record State(int level, long exp, long need) {}

    public State state(long total) {
        int level = 0;
        while (level < maxLevel) {
            long need = leveling.expToNext(level + 1);
            if (total < need) return new State(level, total, need);
            total -= need;
            level++;
        }
        return new State(level, 0, 0);
    }

    public double damageMultiplier(long total) { return 1 + damagePerLevel * state(total).level(); }
}
