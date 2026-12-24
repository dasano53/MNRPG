package kr.jhrpg.core;

/**
 * 요리 불 맞추기: 바늘이 막대 위를 0~1 사이로 오가고, 멈춘 자리가 목표에 가까울수록 품질이 좋다.
 * @param target 목표 자리
 * @param perfect 완벽 칸의 반폭
 * @param good 좋음 칸의 반폭 (완벽 칸을 포함)
 * @param sweepTicks 끝에서 끝까지 가는 틱 수
 */
public record CookTiming(double target, double perfect, double good, int sweepTicks) {
    /** 바늘이 이만큼 오갈 때까지 멈추지 않으면 보통 품질로 끝난다 */
    private static final int SWEEPS = 4;

    /** power = 음식 효과 배율 */
    public enum Quality {
        NORMAL("보통", 1.0), GOOD("좋은", 1.25), PERFECT("완벽한", 1.5);

        public final String displayName;
        public final double power;

        Quality(String displayName, double power) {
            this.displayName = displayName;
            this.power = power;
        }
    }

    /**
     * 요리 레벨이 높을수록 칸이 넓고, 어려운 요리일수록 바늘이 빠르다.
     * @param roll 0~1 난수. 목표 자리를 정한다.
     */
    public static CookTiming of(int cookLevel, int recipeLevel, double roll) {
        double good = 0.10 + 0.002 * cookLevel;
        return new CookTiming(good + roll * (1 - 2 * good), 0.03 + 0.001 * cookLevel, good, Math.max(14, 32 - recipeLevel / 2));
    }

    public double position(double ticks) {
        double t = Math.max(0, ticks) / sweepTicks % 2;
        return t <= 1 ? t : 2 - t;
    }

    public Quality judge(double ticks) {
        double off = Math.abs(position(ticks) - target);
        return off <= perfect ? Quality.PERFECT : off <= good ? Quality.GOOD : Quality.NORMAL;
    }

    public boolean expired(int ticks) { return ticks >= sweepTicks * SWEEPS; }
}
