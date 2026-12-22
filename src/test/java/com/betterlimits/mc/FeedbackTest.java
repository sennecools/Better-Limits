package com.betterlimits.mc;

import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Usage;
import com.betterlimits.core.Verdict;
import com.betterlimits.core.Verdict.Outcome;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeedbackTest {
    private static String reason(Outcome outcome, int perPlayer, int perTeam) {
        LimitGroup group = new LimitGroup("soul_surge", "Soul Surge", Set.of("a:b"), perPlayer, perTeam);
        return Feedback.reason(new Verdict(outcome, new UUID(0, 1), new Usage(group, 5, 11)));
    }

    @Test
    void namesTheCapThatWasHit() {
        assertEquals("You reached your own limit for Soul Surge (5/5).", reason(Outcome.PLAYER_LIMIT, 5, 16));
        assertEquals("Your team reached its limit for Soul Surge (11/11).", reason(Outcome.TEAM_LIMIT, 8, 11));
    }

    @Test
    void aZeroCapReadsAsForbidden() {
        assertEquals("Soul Surge cannot be placed on this server.", reason(Outcome.PLAYER_LIMIT, 0, 16));
        assertEquals("Soul Surge cannot be placed on this server.", reason(Outcome.TEAM_LIMIT, 8, 0));
    }
}
