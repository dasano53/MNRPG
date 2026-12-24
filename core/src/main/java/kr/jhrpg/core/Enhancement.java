package kr.jhrpg.core;

import java.util.Arrays;
import java.util.random.RandomGenerator;

/**
 * 장비 강화 상태 (노드 강화).
 * - 장비마다 시도 횟수(attempts)가 정해져 있고, 옵션 노드 N개 중 하나를 골라 강화를 시도한다.
 * - 성공하면 그 노드 +1, 실패하면 시도 횟수만 줄어든다.
 * - 노드는 maxLevel 까지. destroyFrom 이상에서 실패하면 파괴 확률이 있고, 보호권이 있으면 파괴를 막는다.
 * 확률과 수치는 Rules 로 받는다 (config.yml).
 */
public final class Enhancement {
    public record Rules(int attempts, int nodes, int maxLevel, int destroyFrom,
                        double[] successChance, double destroyChance) {
        /** successChance[i] = 현재 노드 레벨 i 에서 i+1 로 갈 확률 */
        public double successAt(int level) {
            return successChance[Math.min(level, successChance.length - 1)];
        }

        /** 모든 단계의 성공 확률을 bonus 만큼 올린 규칙 */
        public Rules boosted(double bonus) {
            return new Rules(attempts, nodes, maxLevel, destroyFrom, Arrays.stream(successChance).map(c -> Math.min(1, c + bonus)).toArray(), destroyChance);
        }
    }

    public enum Result { SUCCESS, FAIL, DESTROYED, NO_ATTEMPTS, MAXED }

    private int attemptsLeft;
    private final int[] nodes;
    private boolean destroyed;

    public Enhancement(Rules rules) {
        this.attemptsLeft = rules.attempts();
        this.nodes = new int[rules.nodes()];
    }

    public Enhancement(int attemptsLeft, int[] nodes, boolean destroyed) {
        this.attemptsLeft = attemptsLeft;
        this.nodes = nodes.clone();
        this.destroyed = destroyed;
    }

    public int attemptsLeft() { return attemptsLeft; }
    public int node(int i) { return nodes[i]; }
    public int[] nodes() { return nodes.clone(); }
    public boolean destroyed() { return destroyed; }

    public Result attempt(int node, boolean protectedByScroll, Rules rules, RandomGenerator random) {
        if (destroyed || attemptsLeft <= 0) return Result.NO_ATTEMPTS;
        if (nodes[node] >= rules.maxLevel()) return Result.MAXED;
        attemptsLeft--;
        if (random.nextDouble() < rules.successAt(nodes[node])) {
            nodes[node]++;
            return Result.SUCCESS;
        }
        if (nodes[node] >= rules.destroyFrom() && !protectedByScroll
                && random.nextDouble() < rules.destroyChance()) {
            destroyed = true;
            return Result.DESTROYED;
        }
        return Result.FAIL;
    }

    @Override
    public String toString() {
        return "Enhancement{left=" + attemptsLeft + ", nodes=" + Arrays.toString(nodes) + ", destroyed=" + destroyed + "}";
    }
}
