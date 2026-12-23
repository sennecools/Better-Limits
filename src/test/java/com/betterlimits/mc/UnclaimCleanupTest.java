package com.betterlimits.mc;

import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.BlockProbe.State;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Placements;
import com.betterlimits.mc.UnclaimCleanup.Chunk;
import com.betterlimits.storage.CleanupQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class UnclaimCleanupTest {
    private static final String WORLD = "minecraft:overworld";
    private static final UUID TEAM = new UUID(9, 9);
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID MEMBER = new UUID(0, 2);
    private static final LimitGroup SURGE = new LimitGroup("surge", "Surge", Set.of("mod:surge"), 8, 16);
    private static final Placement FIRST = placement(WORLD, -1, -16, MEMBER);
    private static final Placement SECOND = placement(WORLD, -16, -1, OWNER);
    private static final Placement NEXT_CHUNK = placement(WORLD, 0, -1, MEMBER);
    private static final Placement OTHER_DIMENSION = placement("mod:mining", -1, -16, MEMBER);

    private final Map<BlockKey, State> world = new HashMap<>();
    private final List<BlockKey> probed = new ArrayList<>();
    private final List<BlockKey> dropped = new ArrayList<>();
    private final Set<BlockKey> stuck = new HashSet<>();
    private final Set<UUID> online = new HashSet<>(Set.of(OWNER));
    private final List<String> told = new ArrayList<>();
    private final Placements placements = new Placements(List.of(FIRST, SECOND, NEXT_CHUNK, OTHER_DIMENSION));

    @TempDir
    Path dir;

    private Settings settings = new Settings(true, true, List.of(SURGE));
    private Runnable duringDrop = () -> { };
    private CleanupQueue queue;
    private UnclaimCleanup cleanup;

    @BeforeEach
    void setUp() throws IOException {
        placements.all().forEach(placement -> world.put(placement.pos(), State.PRESENT));
        queue = new CleanupQueue(dir.resolve("cleanup.json"));
        cleanup = start();
    }

    private static Placement placement(String dimension, int x, int z, UUID owner) {
        return new Placement(new BlockKey(dimension, x, 64, z), "surge", owner, 1000);
    }

    private UnclaimCleanup start() {
        return new UnclaimCleanup(() -> settings, placements, queue, (pos, group) -> {
            probed.add(pos);
            return world.get(pos);
        }, this::drop, (player, count) -> online.contains(player) && told.add(player + " " + count));
    }

    private boolean drop(BlockKey pos) {
        duringDrop.run();
        if (stuck.contains(pos)) {
            return false;
        }
        world.put(pos, State.GONE);
        return dropped.add(pos);
    }

    private void unclaim() {
        cleanup.unclaimed(WORLD, -1, -1, TEAM, OWNER);
    }

    private void tick(int times) {
        for (int i = 0; i < times; i++) {
            cleanup.tick();
        }
    }

    @Test
    void dropsEveryRecordedBlockOfTheChunkOnceAndTellsTheOwner() {
        unclaim();
        assertEquals(List.of(), dropped);

        tick(3);
        assertEquals(2, dropped.size());
        assertEquals(Set.of(FIRST.pos(), SECOND.pos()), Set.copyOf(dropped));
        assertEquals(Set.of(NEXT_CHUNK, OTHER_DIMENSION), Set.copyOf(placements.all()));
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(OWNER + " 2"), told);
    }

    @Test
    void anUnloadedChunkWaitsUntilItLoadsWithoutBeingProbedEveryTick() {
        world.put(FIRST.pos(), State.UNLOADED);
        world.put(SECOND.pos(), State.UNLOADED);
        unclaim();
        tick(3 * UnclaimCleanup.RETRY_TICKS);
        assertEquals(2, probed.size());
        assertEquals(2, queue.jobs().size());
        assertEquals(List.of(), dropped);

        world.put(FIRST.pos(), State.PRESENT);
        world.put(SECOND.pos(), State.PRESENT);
        cleanup.loaded(WORLD, 0, -1);
        tick(1);
        assertEquals(List.of(), dropped);

        cleanup.loaded(WORLD, -1, -1);
        assertEquals(List.of(), dropped);
        tick(1);
        assertEquals(Set.of(FIRST.pos(), SECOND.pos()), Set.copyOf(dropped));
        assertEquals(List.of(OWNER + " 2"), told);
    }

    @Test
    void aChunkThatBecomesAccessibleWithoutALoadEventIsFoundByASlowRetry() {
        world.put(FIRST.pos(), State.UNLOADED);
        world.put(SECOND.pos(), State.UNLOADED);
        unclaim();
        tick(2 * UnclaimCleanup.UNLOADED_RETRY_TICKS);
        assertEquals(6, probed.size());
        assertEquals(2, queue.jobs().size());

        world.put(FIRST.pos(), State.PRESENT);
        world.put(SECOND.pos(), State.PRESENT);
        tick(UnclaimCleanup.UNLOADED_RETRY_TICKS - 1);
        assertEquals(List.of(), dropped);
        tick(1);
        assertEquals(Set.of(FIRST.pos(), SECOND.pos()), Set.copyOf(dropped));
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(OWNER + " 2"), told);
    }

    @Test
    void aBlockThatIsGoneOnlyLosesItsRecord() {
        world.put(FIRST.pos(), State.GONE);
        unclaim();
        tick(1);

        assertEquals(List.of(SECOND.pos()), dropped);
        assertNull(placements.get(FIRST.pos()));
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(OWNER + " 1"), told);
    }

    @Test
    void aNewerPlacementAtTheSamePositionStays() {
        Placement newer = new Placement(FIRST.pos(), "surge", OWNER, FIRST.placedAt() + 1);
        unclaim();
        placements.put(newer);
        placements.remove(SECOND.pos());
        tick(1);

        assertEquals(List.of(), dropped);
        assertEquals(newer, placements.get(FIRST.pos()));
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(), told);
    }

    @Test
    void aBlockThatCouldNotBeDroppedIsRetriedLater() {
        stuck.add(FIRST.pos());
        unclaim();
        tick(1);
        assertEquals(List.of(SECOND.pos()), dropped);
        assertEquals(FIRST, placements.get(FIRST.pos()));

        stuck.clear();
        tick(UnclaimCleanup.RETRY_TICKS - 1);
        assertEquals(List.of(SECOND.pos()), dropped);
        tick(1);
        assertEquals(List.of(SECOND.pos(), FIRST.pos()), dropped);
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(OWNER + " 1", OWNER + " 1"), told);
    }

    @Test
    void jobsFromBeforeARestartRunOnTheFirstTick() {
        queue.enqueue(List.of(FIRST), OWNER);
        cleanup = start();
        tick(1);

        assertEquals(List.of(FIRST.pos()), dropped);
        assertEquals(List.of(), queue.jobs());
    }

    @Test
    void anOfflineOwnerIsToldOnceAfterLoggingIn() {
        online.clear();
        unclaim();
        tick(2);
        assertEquals(List.of(), told);
        assertEquals(Map.of(OWNER, 2), queue.notices());

        online.add(OWNER);
        tick(2);
        assertEquals(List.of(OWNER + " 2"), told);
        assertEquals(Map.of(), queue.notices());
    }

    @Test
    void withoutATeamOwnerEveryBlocksOwnerIsTold() throws IOException {
        online.add(MEMBER);
        cleanup.unclaimed(WORLD, -1, -1, TEAM, null);
        queue.save();
        tick(1);

        assertEquals(Set.of(OWNER + " 1", MEMBER + " 1"), Set.copyOf(told));
    }

    @Test
    void aChunkUnclaimedDuringADropWaitsForTheNextTick() {
        duringDrop = () -> cleanup.unclaimed(WORLD, 0, -1, TEAM, OWNER);
        unclaim();
        tick(1);
        assertEquals(Set.of(FIRST.pos(), SECOND.pos()), Set.copyOf(dropped));

        duringDrop = () -> { };
        tick(1);
        assertEquals(Set.of(FIRST.pos(), SECOND.pos(), NEXT_CHUNK.pos()), Set.copyOf(dropped));
    }

    @Test
    void blocksAreAlsoDroppedWhenTheyMayStandOutsideClaims() {
        settings = new Settings(true, false, List.of(SURGE));
        unclaim();
        tick(1);

        assertEquals(Set.of(FIRST.pos(), SECOND.pos()), Set.copyOf(dropped));
        assertEquals(List.of(), queue.jobs());
        assertEquals(List.of(OWNER + " 2"), told);
    }

    @Test
    void allowingBlocksOutsideClaimsKeepsTheQueue() {
        world.put(FIRST.pos(), State.UNLOADED);
        unclaim();
        settings = new Settings(true, false, List.of(SURGE));
        tick(1);
        assertEquals(1, queue.jobs().size());

        world.put(FIRST.pos(), State.PRESENT);
        cleanup.loaded(WORLD, -1, -1);
        tick(1);
        assertEquals(List.of(SECOND.pos(), FIRST.pos()), dropped);
    }

    @Test
    void onlyBlocksOnAChunkEdgeNeedTheChunkNextToThatEdge() {
        assertEquals(Set.of(), touched(-2, -15));
        assertEquals(Set.of(), touched(1, 14));
        assertEquals(Set.of(new Chunk(WORLD, -2, -1)), touched(-16, -8));
        assertEquals(Set.of(new Chunk(WORLD, 1, 0)), touched(15, 8));
        assertEquals(Set.of(new Chunk(WORLD, 0, -1), new Chunk(WORLD, -1, -2)), touched(-1, -16));
    }

    private static Set<Chunk> touched(int x, int z) {
        return Set.copyOf(UnclaimCleanup.touchedNeighbours(new BlockKey(WORLD, x, 64, z)));
    }

    @Test
    void aBlockThatIsNoLongerLimitedStays() {
        unclaim();
        settings = new Settings(true, true, List.of());
        tick(1);

        assertEquals(List.of(), dropped);
        assertEquals(List.of(), queue.jobs());
    }

    @Test
    void theNoticeCountsTheBlocks() {
        assertEquals("1 limited block was dropped as items because the chunk was unclaimed.",
                UnclaimCleanup.notice(1));
        assertEquals("3 limited blocks were dropped as items because the chunk was unclaimed.",
                UnclaimCleanup.notice(3));
    }
}
