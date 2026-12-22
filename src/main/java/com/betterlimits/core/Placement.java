package com.betterlimits.core;

import java.util.UUID;

/** One placed limited block. {@code placedAt} is epoch milliseconds. */
public record Placement(BlockKey pos, String group, UUID owner, long placedAt) {
}
