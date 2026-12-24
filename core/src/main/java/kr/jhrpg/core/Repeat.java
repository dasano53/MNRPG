package kr.jhrpg.core;

/** 의뢰를 다시 받을 수 있는 주기. 날짜는 epochDay (LocalDate.toEpochDay). */
public enum Repeat {
    NONE, DAILY, WEEKLY;

    /** doneDay 에 끝낸 의뢰를 today 에 다시 받을 수 있는가. 일일은 자정, 주간은 월요일 0시에 초기화된다. */
    public boolean resetSince(long doneDay, long today) {
        return switch (this) {
            case NONE -> false;
            case DAILY -> today > doneDay;
            case WEEKLY -> week(today) > week(doneDay);
        };
    }

    /** 1970-01-01 은 목요일이라 3일을 더해 월요일에서 주를 나눈다 */
    private static long week(long day) { return Math.floorDiv(day + 3, 7); }
}
