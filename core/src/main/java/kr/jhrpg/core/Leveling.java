package kr.jhrpg.core;

/** 다음 레벨까지 필요 경험치 = base * level^exponent. 수치는 config.yml 에서 조정한다. */
public record Leveling(double base, double exponent) {
    public long expToNext(int level) {
        return Math.max(1, Math.round(base * Math.pow(level, exponent)));
    }
}
