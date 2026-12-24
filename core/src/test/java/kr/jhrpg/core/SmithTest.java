package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

class SmithTest {
    @Test
    void hammeringNeverAsksForAKeyThatCannotBeSeen() {
        var rng = RandomGenerator.of("L64X128MixRandom");
        for (int n = 0; n < 2000; n++) {
            int held = n % 9 + 1, prev = held;
            for (int k : Hammering.of(6, held, rng).keys()) {
                assertTrue(k >= 1 && k <= 9);
                assertNotEquals(held, k);
                assertNotEquals(prev, k);
                prev = k;
            }
        }
        var h = Hammering.of(6, 1, rng);
        assertEquals(0.5, h.power(0));
        assertEquals(1.2, h.power(6));
        assertTrue(h.power(5) < 1);
    }

    @Test
    void boostRaisesEveryChanceButNotAboveOne() {
        var r = new Enhancement.Rules(20, 3, 8, 6, new double[]{0.95, 0.2}, 0.1).boosted(0.1);
        assertEquals(1, r.successAt(0));
        assertEquals(0.3, r.successAt(1), 1e-9);
        assertEquals(20, r.attempts());
        assertEquals(0.1, r.destroyChance());
    }
}
