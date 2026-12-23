package com.betterlimits.core;

import java.util.UUID;

/** One limited block placed by {@code owner} at epoch milliseconds; {@code teamId} is the claiming team, or null. */
public record Placement(BlockKey pos, String group, UUID owner, long placedAt, UUID teamId) {
    public Placement(BlockKey pos, String group, UUID owner, long placedAt) {
        this(pos, group, owner, placedAt, null);
    }
}
