package com.betterlimits.core;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@FunctionalInterface
public interface Claims {
    Claims NONE = new Claims() {
        @Override
        public Optional<UUID> owner(BlockKey pos) {
            return Optional.empty();
        }

        @Override
        public boolean installed() {
            return false;
        }
    };

    /** The player accountable for the claimed chunk at this position; empty when unclaimed or unknown. */
    Optional<UUID> owner(BlockKey pos);

    /** The claim on the chunk at this position; empty only when unclaimed, else {@link Unavailable} is thrown. */
    default Optional<Claim> claim(BlockKey pos) {
        return owner(pos).map(player -> new Claim(player, player));
    }

    /** Whether a claim mod is installed, even if its claims are unavailable. */
    default boolean installed() {
        return true;
    }

    /** The team holding a claim; {@code ownerPlayer} is null if no player is accountable, as for a server team. */
    record Claim(UUID teamId, UUID ownerPlayer) {
        public Claim {
            Objects.requireNonNull(teamId, "teamId");
        }
    }

    /** Claims or teams cannot be read, because their mod is not ready or a lookup failed. */
    final class Unavailable extends RuntimeException {
        public Unavailable(String message) {
            super(message);
        }

        public Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
