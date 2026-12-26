package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LandGridTest {
    @Test
    void sixteenLandsOfTwentyByTwenty() {
        var area = new int[LandGrid.COUNT];
        for (int x = -200; x < 200; x++) for (int z = -200; z < 200; z++) {
            int cell = LandGrid.cellAt(x, z);
            if (cell < 0) continue;
            area[cell]++;
            int lx = x - LandGrid.originX(cell), lz = z - LandGrid.originZ(cell);
            assertTrue(lx >= 0 && lz >= 0 && lx < 20 && lz < 20);
        }
        assertEquals(16, area.length);
        for (int n : area) assertEquals(400, n);
    }

    @Test
    void roadsSurroundEveryLand() {
        for (int cell = 0; cell < LandGrid.COUNT; cell++) {
            int x = LandGrid.originX(cell), z = LandGrid.originZ(cell);
            assertTrue(x - LandGrid.ROAD >= LandGrid.MIN && x + 28 <= LandGrid.MAX && z - LandGrid.ROAD >= LandGrid.MIN && z + 28 <= LandGrid.MAX);
            assertEquals(-1, LandGrid.cellAt(x - 1, z));
            assertEquals(-1, LandGrid.cellAt(x, z + 20));
        }
    }
}
