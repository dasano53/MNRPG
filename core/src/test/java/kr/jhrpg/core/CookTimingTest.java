package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CookTimingTest {
    @Test
    void needleGoesBackAndForth() {
        var t = new CookTiming(0.5, 0.05, 0.1, 20);
        assertEquals(0, t.position(0), 1e-9);
        assertEquals(0.5, t.position(10), 1e-9);
        assertEquals(1, t.position(20), 1e-9);
        assertEquals(0.5, t.position(30), 1e-9);
        assertEquals(0, t.position(40), 1e-9);
        assertEquals(0, t.position(-3), 1e-9);
        assertFalse(t.expired(79));
        assertTrue(t.expired(80));
    }

    @Test
    void closerIsBetter() {
        var t = new CookTiming(0.5, 0.05, 0.1, 20);
        assertEquals(CookTiming.Quality.PERFECT, t.judge(10));
        assertEquals(CookTiming.Quality.GOOD, t.judge(11.6));
        assertEquals(CookTiming.Quality.NORMAL, t.judge(15));
        assertEquals(CookTiming.Quality.PERFECT, t.judge(30));
    }

    @Test
    void zonesStayOnBarAndGrowWithLevel() {
        for (int level = 1; level <= 100; level++) for (double roll : new double[]{0, 0.5, 1}) {
            var t = CookTiming.of(level, 25, roll);
            assertTrue(t.target() - t.good() >= -1e-9 && t.target() + t.good() <= 1 + 1e-9);
            assertTrue(t.perfect() < t.good());
        }
        assertTrue(CookTiming.of(20, 1, 0).perfect() > CookTiming.of(1, 1, 0).perfect());
        assertTrue(CookTiming.of(1, 25, 0).sweepTicks() < CookTiming.of(1, 1, 0).sweepTicks());
    }
}
