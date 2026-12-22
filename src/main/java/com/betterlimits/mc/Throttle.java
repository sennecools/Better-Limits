package com.betterlimits.mc;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Remembers per player when something last happened. */
final class Throttle {
    private final Map<UUID, Long> last = new HashMap<>();
    private final long interval;

    Throttle(long interval) {
        this.interval = interval;
    }

    boolean recent(UUID player, long now) {
        Long at = last.get(player);
        return at != null && now - at < interval;
    }

    void mark(UUID player, long now) {
        last.put(player, now);
    }

    /** Marks and returns true, unless the previous mark is still recent. */
    boolean tryAcquire(UUID player, long now) {
        if (recent(player, now)) {
            return false;
        }
        mark(player, now);
        return true;
    }

    void forget(UUID player) {
        last.remove(player);
    }
}
