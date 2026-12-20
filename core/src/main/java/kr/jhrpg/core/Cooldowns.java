package kr.jhrpg.core;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** 키(예: "uuid:skillId")별 쿨다운. 시계를 주입받아서 테스트할 수 있다. */
public final class Cooldowns {
    private final Map<String, Long> readyAt = new HashMap<>();
    private final LongSupplier clock;

    public Cooldowns(LongSupplier clockMillis) {
        this.clock = clockMillis;
    }

    public long remainingMillis(String key) {
        return Math.max(0, readyAt.getOrDefault(key, 0L) - clock.getAsLong());
    }

    public boolean ready(String key) {
        return remainingMillis(key) == 0;
    }

    public void start(String key, long millis) {
        readyAt.put(key, clock.getAsLong() + millis);
    }

    public void clearPrefix(String prefix) {
        readyAt.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
