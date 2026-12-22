package com.betterlimits.core;

import java.util.Optional;
import java.util.UUID;

@FunctionalInterface
public interface Claims {
    Claims NONE = pos -> Optional.empty();

    /** The player accountable for the claimed chunk at this position; empty when unclaimed or unknown. */
    Optional<UUID> owner(BlockKey pos);
}
