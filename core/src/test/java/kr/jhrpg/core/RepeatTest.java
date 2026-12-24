package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class RepeatTest {
    private static long day(int year, int month, int day) { return LocalDate.of(year, month, day).toEpochDay(); }

    @Test
    void dailyResetsAtMidnight() {
        assertFalse(Repeat.DAILY.resetSince(day(2026, 12, 25), day(2026, 12, 25)));
        assertTrue(Repeat.DAILY.resetSince(day(2026, 12, 25), day(2026, 12, 26)));
    }

    @Test
    void weeklyResetsOnMondayEvenAcrossYears() {
        long monday = day(2026, 12, 28);
        assertEquals(DayOfWeek.MONDAY, LocalDate.ofEpochDay(monday).getDayOfWeek());
        assertTrue(Repeat.WEEKLY.resetSince(monday - 1, monday));
        for (int i = 0; i < 7; i++) assertFalse(Repeat.WEEKLY.resetSince(monday, monday + i));
        assertTrue(Repeat.WEEKLY.resetSince(monday, monday + 7));
    }

    @Test
    void normalNeverResets() { assertFalse(Repeat.NONE.resetSince(0, 100_000)); }
}
