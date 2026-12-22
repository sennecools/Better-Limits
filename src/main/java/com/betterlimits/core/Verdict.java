package com.betterlimits.core;

import java.util.UUID;

/** Result of a placement check. {@code owner} and {@code usage} are null when nobody is accountable. */
public record Verdict(Outcome outcome, UUID owner, Usage usage) {
    public enum Outcome { ALLOWED, PLAYER_LIMIT, TEAM_LIMIT, FAKE_PLAYER, NO_OWNER }

    public boolean allowed() {
        return outcome == Outcome.ALLOWED;
    }
}
