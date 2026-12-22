package com.betterlimits.core;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Blocks that share one pair of caps, in config order. A cap of {@link #UNLIMITED} is not enforced; 0 forbids the
 * block.
 */
public record LimitGroup(String id, String name, Set<String> blocks, int perPlayer, int perTeam) {
    public static final int UNLIMITED = -1;

    public LimitGroup {
        blocks = Collections.unmodifiableSet(new LinkedHashSet<>(blocks));
    }
}
