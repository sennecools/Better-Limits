package com.betterlimits.ui;

import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.BlockProbe;
import com.betterlimits.core.Claims;
import com.betterlimits.core.LimitEngine;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Placements;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntriesTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final String END = "minecraft:the_end";
    private static final BlockKey VIEWER = new BlockKey(OVERWORLD, 0, 64, 0);
    private static final UUID ALICE = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final LimitGroup GROUP = new LimitGroup("surge", "Surge", Set.of("mod:surge"), 8, 16);
    private static final Settings SETTINGS = new Settings(true, List.of(GROUP));

    private Set<UUID> team = Set.of(ALICE, BOB);

    private static Placement at(String dimension, int x, int y, int z) {
        return new Placement(new BlockKey(dimension, x, y, z), GROUP.id(), BOB, 1);
    }

    private LimitEngine engine(Placements placements) {
        return new LimitEngine(() -> SETTINGS, placements,
                player -> team.contains(player) ? team : Set.of(player), Claims.NONE,
                (pos, group) -> BlockProbe.State.PRESENT);
    }

    @Test
    void nearestComesFirstAndOtherDimensionsLast() {
        Placement nether = at(NETHER, 0, 64, 0);
        Placement end = at(END, 0, 64, 0);
        Placement far = at(OVERWORLD, -500, 64, 0);
        Placement near = at(OVERWORLD, 3, 64, 0);
        Placement below = at(OVERWORLD, 0, 4, 0);

        assertEquals(List.of(near, below, far, end, nether),
                Entries.sorted(List.of(nether, far, end, below, near), VIEWER));
    }

    @Test
    void blocksInOneOtherDimensionKeepTheirOrder() {
        Placement first = at(NETHER, 900, 64, 0);
        Placement second = at(NETHER, 1, 64, 0);

        assertEquals(List.of(first, second), Entries.sorted(List.of(first, second), VIEWER));
    }

    @Test
    void sortsAcrossTheWholeWorldWithoutOverflow() {
        BlockKey corner = new BlockKey(OVERWORLD, -30_000_000, 64, -30_000_000);
        Placement opposite = at(OVERWORLD, 30_000_000, 64, 30_000_000);
        Placement near = at(OVERWORLD, -29_000_000, 64, -30_000_000);

        assertEquals(List.of(near, opposite), Entries.sorted(List.of(opposite, near), corner));
    }

    @Test
    void distanceIsRoundedAndReadable() {
        assertEquals("0 blocks away", Entries.distance(VIEWER, VIEWER));
        assertEquals("1 block away", Entries.distance(new BlockKey(OVERWORLD, 1, 64, 0), VIEWER));
        assertEquals("5 blocks away", Entries.distance(new BlockKey(OVERWORLD, 3, 68, 0), VIEWER));
        assertEquals("other dimension", Entries.distance(new BlockKey(NETHER, 0, 64, 0), VIEWER));
    }

    @Test
    void unlimitedCapShowsOnlyTheCount() {
        assertEquals("5/8", Entries.count(5, 8));
        assertEquals("0/0", Entries.count(0, 0));
        assertEquals("5", Entries.count(5, LimitGroup.UNLIMITED));
    }

    @Test
    void blockOfATeamMateIsVisibleUntilTheTeamChanges() {
        Placement placement = at(OVERWORLD, 1, 64, 1);
        LimitEngine engine = engine(new Placements(List.of(placement)));
        assertTrue(Entries.visible(engine, SETTINGS, ALICE, placement));

        team = Set.of(ALICE);

        assertFalse(Entries.visible(engine, SETTINGS, ALICE, placement));
        assertTrue(Entries.visible(engine, SETTINGS, BOB, placement));
    }

    @Test
    void formerMemberStillSeesTheirOwnBlockInTheOldTeamsClaim() {
        UUID party = new UUID(9, 1);
        Placement placement = new Placement(new BlockKey(OVERWORLD, 1, 64, 1), GROUP.id(), BOB, 1, party);
        LimitEngine engine = new LimitEngine(() -> SETTINGS, new Placements(List.of(placement)), Set::of,
                pos -> Optional.of(party), (pos, group) -> BlockProbe.State.PRESENT);

        assertFalse(engine.list(BOB, GROUP, true).contains(placement));
        assertTrue(Entries.visible(engine, SETTINGS, BOB, placement));
        assertFalse(Entries.visible(engine, SETTINGS, ALICE, placement));
    }

    @Test
    void removedOrReplacedRecordIsNotVisible() {
        Placement placement = at(OVERWORLD, 1, 64, 1);
        Placements placements = new Placements(List.of(placement));
        LimitEngine engine = engine(placements);

        placements.put(new Placement(placement.pos(), GROUP.id(), BOB, 2));
        assertFalse(Entries.visible(engine, SETTINGS, ALICE, placement));

        placements.remove(placement.pos());
        assertFalse(Entries.visible(engine, SETTINGS, ALICE, placement));
    }

    @Test
    void recordOfARemovedGroupIsNotVisible() {
        Placement placement = at(OVERWORLD, 1, 64, 1);
        LimitEngine engine = engine(new Placements(List.of(placement)));

        assertFalse(Entries.visible(engine, new Settings(true, List.of()), ALICE, placement));
    }
}
