package com.betterlimits.core;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UsageTest {
    private static Usage usage(int player, int perPlayer, int team, int perTeam) {
        return new Usage(new LimitGroup("g", "Soul Surge", Set.of("mod:g"), perPlayer, perTeam), player, team);
    }

    @Test
    void textShowsCapsUnlessUnlimited() {
        assertEquals("Soul Surge: 5/8 (Team: 11/16)", usage(5, 8, 11, 16).text());
        assertEquals("Soul Surge: 5 (Team: 11/16)", usage(5, -1, 11, 16).text());
        assertEquals("Soul Surge: 5/8 (Team: 11)", usage(5, 8, 11, -1).text());
    }

    @Test
    void levelIsTheMoreSevereCap() {
        assertEquals(Usage.Level.OK, usage(5, 8, 11, 16).level());
        assertEquals(Usage.Level.WARN, usage(6, 8, 6, 16).level());
        assertEquals(Usage.Level.WARN, usage(1, 8, 12, 16).level());
        assertEquals(Usage.Level.FULL, usage(8, 8, 8, 16).level());
        assertEquals(Usage.Level.FULL, usage(6, 8, 16, 16).level());
        assertEquals(Usage.Level.FULL, usage(9, 8, 9, 16).level());
    }

    @Test
    void unlimitedIsNeverFullAndZeroAlwaysIs() {
        assertEquals(Usage.Level.OK, usage(1000, -1, 1000, -1).level());
        assertEquals(Usage.Level.FULL, usage(0, 0, 0, 16).level());
    }
}
