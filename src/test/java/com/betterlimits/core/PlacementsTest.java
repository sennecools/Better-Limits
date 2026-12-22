package com.betterlimits.core;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementsTest {
    private static final UUID ANN = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);

    private static BlockKey at(int x) {
        return new BlockKey("minecraft:overworld", x, 64, 0);
    }

    private static Placement placed(int x, String group, UUID owner, long time) {
        return new Placement(at(x), group, owner, time);
    }

    @Test
    void listsAGroupOfSeveralOwnersOldestFirst() {
        Placement newest = placed(1, "a", ANN, 30);
        Placement oldest = placed(2, "a", BOB, 10);
        Placement middle = placed(3, "a", ANN, 20);
        Placements placements = new Placements(List.of(newest, oldest, middle, placed(4, "b", ANN, 5)));

        assertEquals(List.of(oldest, middle, newest), placements.of("a", Set.of(ANN, BOB)));
        assertEquals(List.of(middle, newest), placements.of("a", List.of(ANN, ANN)));
        assertEquals(List.of(), placements.of("c", Set.of(ANN)));
        assertEquals(4, placements.all().size());
    }

    @Test
    void countIgnoresOnlyMatchingRecords() {
        Placements placements = new Placements(List.of(placed(1, "a", ANN, 1), placed(2, "a", ANN, 1),
                placed(3, "a", BOB, 1), placed(4, "b", ANN, 1)));

        assertEquals(2, placements.count("a", Set.of(ANN), Set.of()));
        assertEquals(3, placements.count("a", Set.of(ANN, BOB), Set.of()));
        assertEquals(2, placements.count("a", List.of(ANN, ANN), Set.of()));
        assertEquals(1, placements.count("a", Set.of(ANN), Set.of(at(1), at(3), at(4), at(99))));
    }

    @Test
    void putReplacesTheRecordAtTheSamePosition() {
        Placements placements = new Placements(List.of(placed(1, "a", ANN, 1)));
        Placement replacement = placed(1, "b", BOB, 2);
        placements.put(replacement);

        assertEquals(replacement, placements.get(at(1)));
        assertEquals(0, placements.count("a", Set.of(ANN), Set.of()));
        assertEquals(1, placements.count("b", Set.of(BOB), Set.of()));
        assertEquals(List.of(replacement), placements.all());
    }

    @Test
    void removeReturnsTheRecordOnce() {
        Placement only = placed(1, "a", ANN, 1);
        Placements placements = new Placements(List.of(only));

        assertEquals(only, placements.remove(at(1)));
        assertNull(placements.remove(at(1)));
        assertNull(placements.get(at(1)));
        assertEquals(List.of(), placements.of("a", Set.of(ANN)));
    }

    @Test
    void revisionMovesOnlyWithRealChanges() {
        Placement only = placed(1, "a", ANN, 1);
        Placements placements = new Placements(List.of(only));
        long loaded = placements.revision();

        placements.put(only);
        placements.remove(at(2));
        assertEquals(loaded, placements.revision());

        placements.put(placed(2, "a", ANN, 1));
        long added = placements.revision();
        assertTrue(added > loaded);
        placements.remove(at(2));
        assertTrue(placements.revision() > added);
    }
}
