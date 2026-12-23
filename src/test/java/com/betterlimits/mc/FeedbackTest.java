package com.betterlimits.mc;

import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Usage;
import com.betterlimits.core.Verdict;
import com.betterlimits.core.Verdict.Outcome;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FeedbackTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Verdict capped(Outcome outcome, int perPlayer, int perTeam) {
        LimitGroup group = new LimitGroup("soul_surge", "Soul Surge", Set.of("a:b"), perPlayer, perTeam);
        return new Verdict(outcome, new UUID(0, 1), new Usage(group, 5, 11));
    }

    private static Verdict withoutUsage(Outcome outcome) {
        return new Verdict(outcome, new UUID(0, 1), null);
    }

    private static String reason(Outcome outcome, int perPlayer, int perTeam) {
        return Feedback.reason(capped(outcome, perPlayer, perTeam));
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

    @Test
    void capDenialsShowTheCountsAndLinkToTheMenu() {
        assertEquals("Limit reached - Soul Surge: 5/5 (Team: 11/16)",
                Feedback.headline(capped(Outcome.PLAYER_LIMIT, 5, 16)));
        assertEquals("Limit reached - Soul Surge: 5/8 (Team: 11/11)",
                Feedback.headline(capped(Outcome.TEAM_LIMIT, 8, 11)));
        assertEquals("You reached your own limit for Soul Surge (5/5). [/limits]",
                Feedback.chat(capped(Outcome.PLAYER_LIMIT, 5, 16)).getString());
        assertEquals("Your team reached its limit for Soul Surge (11/11). [/limits]",
                Feedback.chat(capped(Outcome.TEAM_LIMIT, 8, 11)).getString());
    }

    @Test
    void aMissingClaimIsExplainedWithoutUsage() {
        Verdict verdict = withoutUsage(Outcome.CLAIM_REQUIRED);

        assertEquals("Not in your team's claim", Feedback.headline(verdict));
        assertEquals("This block can only be placed in chunks claimed by your own team.",
                Feedback.chat(verdict).getString());
    }

    @Test
    void unavailableClaimsAreExplainedWithoutUsage() {
        Verdict verdict = withoutUsage(Outcome.CLAIM_UNAVAILABLE);

        assertEquals("Claims unavailable", Feedback.headline(verdict));
        assertEquals("This block cannot be placed right now because claims cannot be checked.",
                Feedback.chat(verdict).getString());
    }

    @Test
    void outcomesThatDenyNoPlayerHaveNoFeedback() {
        for (Outcome outcome : Set.of(Outcome.ALLOWED, Outcome.FAKE_PLAYER, Outcome.NO_OWNER)) {
            Verdict verdict = withoutUsage(outcome);

            assertThrows(IllegalArgumentException.class, () -> Feedback.headline(verdict));
            assertThrows(IllegalArgumentException.class, () -> Feedback.chat(verdict));
        }
    }
}
