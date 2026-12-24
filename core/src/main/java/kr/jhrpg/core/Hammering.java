package kr.jhrpg.core;

import java.util.random.RandomGenerator;

/**
 * 망치질: 화면에 나온 숫자 키를 차례로 누른다. 맞힌 비율이 의뢰받은 장비를 돕는 정도가 된다.
 * 숫자 키는 '들고 있는 칸이 바뀜'으로만 알 수 있어서, 지금 든 칸과 바로 앞의 숫자는 나오지 않는다.
 */
public record Hammering(int[] keys) {
    /** @param held 지금 들고 있는 칸 (1~9) */
    public static Hammering of(int length, int held, RandomGenerator random) {
        var keys = new int[length];
        int prev = held;
        for (int i = 0; i < length; i++) {
            int k;
            do k = random.nextInt(1, 10); while (k == held || k == prev);
            keys[i] = prev = k;
        }
        return new Hammering(keys);
    }

    /** 맞힌 개수에 따른 도움 배율: 하나도 못 맞히면 0.5, 모두 맞히면 1.2 */
    public double power(int hits) { return hits >= keys.length ? 1.2 : 0.5 + 0.5 * hits / keys.length; }
}
