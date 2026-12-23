package com.betterlimits.core;

import java.util.UUID;

/** Result of a placement check. {@code usage} is null if no cap was checked, {@code owner} if nobody is accountable. */
public record Verdict(Outcome outcome, UUID owner, Usage usage) {
    public enum Outcome { ALLOWED, PLAYER_LIMIT, TEAM_LIMIT, FAKE_PLAYER, NO_OWNER, CLAIM_REQUIRED, CLAIM_UNAVAILABLE }

    public boolean allowed() {
        return outcome == Outcome.ALLOWED;
    }
}
