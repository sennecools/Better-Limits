package com.betterlimits.core;

import java.util.UUID;

/** Who is placing: only a {@link Kind#PLAYER} has an id and can bypass. */
public record Placer(Kind kind, UUID id, boolean bypass) {
    public enum Kind { PLAYER, FAKE, OTHER }

    public static Placer player(UUID id, boolean bypass) {
        return new Placer(Kind.PLAYER, id, bypass);
    }

    public static Placer fake() {
        return new Placer(Kind.FAKE, null, false);
    }

    /** An entity or machine without any player behind it. */
    public static Placer other() {
        return new Placer(Kind.OTHER, null, false);
    }
}
