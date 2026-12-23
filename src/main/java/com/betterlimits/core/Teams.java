package com.betterlimits.core;

import java.util.Set;
import java.util.UUID;

/** Current team membership, always read live so that counts follow the people and not the team. */
@FunctionalInterface
public interface Teams {
    Teams SOLO = Set::of;

    /** The current members of the player's team, always including the player. */
    Set<UUID> members(UUID player);

    /** The id of the player's current team, their own without one; throws {@link Claims.Unavailable} if unknown. */
    default UUID teamId(UUID player) {
        return player;
    }
}
