package com.betterlimits.highlight;

import com.betterlimits.core.BlockKey;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HighlightTrackerTest {
    private static final UUID ANN = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final BlockKey A = new BlockKey("minecraft:overworld", 1, 2, 3);
    private static final BlockKey B = new BlockKey("minecraft:overworld", 4, 5, 6);

    private final Recorder sink = new Recorder();
    private final HighlightTracker tracker = new HighlightTracker(sink, 400);

    @Test
    void expiresAtTheExactDuration() {
        tracker.show(ANN, A, 100);
        assertEquals(List.of("spawn 1 " + ANN + " 1"), sink.lifecycle);

        run(100, 499);
        assertEquals(1, sink.lifecycle.size());

        tracker.tick(500);
        assertEquals(List.of("spawn 1 " + ANN + " 1", "remove " + ANN + " 1"), sink.lifecycle);

        run(501, 1000);
        tracker.clear(ANN);
        tracker.clearAll();
        assertEquals(2, sink.lifecycle.size());
    }

    @Test
    void refreshRestartsTheTimeWithoutASecondEntity() {
        tracker.show(ANN, A, 0);
        run(0, 300);
        tracker.show(ANN, A, 300);
        run(301, 699);
        assertEquals(1, sink.lifecycle.size());

        tracker.tick(700);
        assertEquals("remove " + ANN + " 1", sink.lifecycle.get(1));
        assertEquals(2, sink.lifecycle.size());
    }

    @Test
    void expiredPositionCanBeShownAgain() {
        tracker.show(ANN, A, 0);
        tracker.tick(400);
        tracker.show(ANN, A, 401);
        assertEquals("spawn 1 " + ANN + " 2", sink.lifecycle.get(2));
    }

    @Test
    void clearRemovesOnlyThatViewerAndOnlyOnce() {
        tracker.show(ANN, A, 0);
        tracker.show(ANN, B, 0);
        tracker.show(BOB, A, 0);

        tracker.clear(ANN);
        assertEquals(Set.of(3), sink.alive);

        tracker.clear(ANN);
        run(0, 399);
        assertEquals(Set.of(3), sink.alive);
        assertEquals(5, sink.lifecycle.size());

        tracker.tick(400);
        assertEquals(Set.of(), sink.alive);
        assertEquals(6, sink.lifecycle.size());
    }

    @Test
    void clearAllRemovesEverythingOnce() {
        tracker.show(ANN, A, 0);
        tracker.show(BOB, A, 0);
        tracker.show(BOB, B, 0);

        tracker.clearAll();
        tracker.clearAll();
        run(0, 500);

        assertEquals(Set.of(), sink.alive);
        assertEquals(6, sink.lifecycle.size());
        assertEquals(List.of(), sink.beams);
    }

    @Test
    void viewersExpireIndependently() {
        tracker.show(ANN, A, 0);
        tracker.show(BOB, A, 50);

        run(0, 400);
        assertEquals(Set.of(2), sink.alive);
        run(401, 450);
        assertEquals(Set.of(), sink.alive);
    }

    @Test
    void beamsEveryTenTicksPerHighlight() {
        tracker.show(ANN, A, 0);
        run(0, 9);
        assertEquals(List.of(ANN + " 1"), sink.beams);

        tracker.show(ANN, A, 9);
        run(10, 29);
        assertEquals(3, sink.beams.size());

        tracker.show(BOB, B, 30);
        run(30, 39);
        assertEquals(List.of(ANN + " 1", BOB + " 4"), sink.beams.subList(3, 5).stream().sorted().toList());
        assertEquals(5, sink.beams.size());
    }

    private void run(long from, long to) {
        for (long now = from; now <= to; now++) {
            tracker.tick(now);
        }
    }

    private static final class Recorder implements HighlightTracker.Sink {
        private final List<String> lifecycle = new ArrayList<>();
        private final List<String> beams = new ArrayList<>();
        private final Set<Integer> alive = new HashSet<>();
        private int lastId;

        @Override
        public int spawn(UUID viewer, BlockKey pos) {
            alive.add(++lastId);
            lifecycle.add("spawn " + pos.x() + " " + viewer + " " + lastId);
            return lastId;
        }

        @Override
        public void remove(UUID viewer, int entityId) {
            alive.remove(entityId);
            lifecycle.add("remove " + viewer + " " + entityId);
        }

        @Override
        public void beam(UUID viewer, BlockKey pos) {
            beams.add(viewer + " " + pos.x());
        }
    }
}
