package com.betterlimits.mc;

import com.betterlimits.config.ConfigStore;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Teams;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Writes straight into a real server chunk, as machines do that bypass both items and place events. */
class DirectPlacementTest {
    private static final UUID OWNER = new UUID(0, 1);
    private static final BlockPos FIRST = new BlockPos(8, 100, 8);
    private static final BlockPos SECOND = new BlockPos(10, 100, 8);
    private static final BlockPos THIRD = new BlockPos(12, 100, 8);
    private static final BlockPos PISTON = new BlockPos(4, 104, 4);
    private static final BlockPos NEAR = PISTON.east();
    private static final BlockPos FAR = PISTON.east(2);
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState LIMITED = Blocks.OAK_LOG.defaultBlockState();
    private static final BlockState SLIME = Blocks.SLIME_BLOCK.defaultBlockState();
    private static final String CONFIG = """
            {"limits": {"logs": {"name": "Logs", "blocks": ["minecraft:oak_log"], "perPlayer": 1, "perTeam": 1}}}
            """;

    @TempDir
    static Path serverDir;
    private static GameTestServer server;
    private static ServerLevel level;

    @TempDir
    Path configDir;
    private Controller controller;
    private PlacementGuard guard;
    private UUID claimant;

    @BeforeAll
    static void startServer() throws Exception {
        var access = LevelStorageSource.createDefault(serverDir.resolve("saves")).createAccess("world");
        // The server refuses to start without a test function; this one never runs because the server never ticks.
        TestFunction unused = new TestFunction("batch", "unused", "minecraft:unused", 1, 0L, true, helper -> { });
        server = GameTestServer.create(Thread.currentThread(), access, ServerPacksSource.createPackRepository(access),
                List.of(unused), BlockPos.ZERO);
        server.initServer();
        level = server.overworld();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            ServerLifecycleHooks.handleServerStopping(server);
            server.stopServer();
            ServerLifecycleHooks.handleServerStopped(server);
        }
        server = null;
        level = null;
    }

    @BeforeEach
    void setUp() throws Exception {
        Path file = Files.writeString(configDir.resolve("betterlimits.json"), CONFIG);
        ConfigStore config = new ConfigStore(file);
        config.reload();
        controller = new Controller(server, config, Teams.SOLO, pos -> Optional.ofNullable(claimant));
        guard = new PlacementGuard(controller, new Feedback());
        PlacementGuard.activate(guard);
    }

    @AfterEach
    void clearBlocks() {
        PlacementGuard.activate(null);
        write(FIRST, AIR);
        write(SECOND, AIR);
        write(THIRD, AIR);
        BlockPos.betweenClosed(PISTON.west(), PISTON.east(3).above()).forEach(pos -> write(pos, AIR));
    }

    @Test
    void anUnclaimedWriteIsDeniedAndKeepsTheOldBlock() {
        write(FIRST, STONE);

        assertNull(write(FIRST, LIMITED));
        assertEquals(STONE, level.getBlockState(FIRST));
        assertEquals(List.of(), records());
    }

    @Test
    void anAllowedWriteIsRecordedForTheClaimOwner() {
        claimant = OWNER;

        assertEquals(AIR, write(FIRST, LIMITED));
        assertEquals(LIMITED, level.getBlockState(FIRST));
        assertEquals(Set.of(key(FIRST)), recordedPositions());
        assertEquals(OWNER, records().getFirst().teamId());
    }

    @Test
    void aWriteOverTheLimitIsDeniedAndNotRecorded() {
        claimant = OWNER;
        standing(FIRST);

        assertNull(write(SECOND, LIMITED));
        assertEquals(AIR, level.getBlockState(SECOND));
        assertEquals(LIMITED, level.getBlockState(FIRST));
        assertEquals(Set.of(key(FIRST)), recordedPositions());
    }

    /** The claim is gone and the cap is full, so treating the update as a placement would deny it. */
    @Test
    void anUpdateOfTheSameBlockPassesAndKeepsItsRecord() {
        claimant = OWNER;
        standing(FIRST);
        List<Placement> before = records();
        claimant = null;
        BlockState turned = LIMITED.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);

        assertEquals(LIMITED, write(FIRST, turned));
        assertEquals(turned, level.getBlockState(FIRST));
        assertEquals(before, records());
    }

    /** Any mod can pass the moved flag, so on its own it does not prove that a block was relocated. */
    @Test
    void theMovedFlagDoesNotBypassClaims() {
        write(FIRST, STONE);

        assertNull(write(FIRST, LIMITED, true));
        assertEquals(STONE, level.getBlockState(FIRST));
        assertEquals(List.of(), records());
    }

    @Test
    void aCapturedWriteWithoutAPlaceEventIsDenied() {
        write(FIRST, STONE);

        level.captureBlockSnapshots = true;
        try {
            assertNull(write(FIRST, LIMITED));
        } finally {
            level.captureBlockSnapshots = false;
        }
        assertEquals(STONE, level.getBlockState(FIRST));
        assertEquals(List.of(), records());
    }

    @Test
    void capturedWritesWithoutAnEventStopAtTheLimit() {
        claimant = OWNER;

        capturing(() -> {
            assertEquals(AIR, write(FIRST, LIMITED));
            assertNull(write(SECOND, LIMITED));
            assertNull(write(THIRD, LIMITED));
            assertEquals(List.of(), records());
        });

        assertEquals(Set.of(key(FIRST)), standingPositions());
        assertEquals(standingPositions(), recordedPositions());
    }

    @Test
    void aRestoredCaptureLeavesNoRecordAndFreesItsPlace() {
        claimant = OWNER;

        capturing(() -> {
            assertTrue(level.setBlock(FIRST, LIMITED, Block.UPDATE_ALL));
            assertFalse(level.setBlock(SECOND, LIMITED, Block.UPDATE_ALL));
            restoreCaptured();
            assertEquals(Set.of(), standingPositions());
            assertEquals(AIR, write(THIRD, LIMITED));
        });

        assertEquals(Set.of(key(THIRD)), standingPositions());
        assertEquals(standingPositions(), recordedPositions());
    }

    /** The event only covers the part that was allowed, so on its own it would pass. */
    @Test
    void aCaptureWithARefusedPartIsCancelledAndRestoredWithoutARecord() {
        claimant = OWNER;

        capturing(() -> {
            assertTrue(level.setBlock(FIRST, LIMITED, Block.UPDATE_ALL));
            assertFalse(level.setBlock(SECOND, LIMITED, Block.UPDATE_ALL));
            level.captureBlockSnapshots = false;
            assertEquals(1, level.capturedBlockSnapshots.size());
            var event = new BlockEvent.EntityPlaceEvent(level.capturedBlockSnapshots.getFirst(), AIR, null);
            guard.check(event);
            assertTrue(event.isCanceled());
            restoreCaptured();
        });

        assertEquals(Set.of(), standingPositions());
        assertEquals(List.of(), records());
    }

    @Test
    void aPistonStillPushesAndPullsUnlimitedBlocks() {
        write(NEAR, STONE);
        assertTrue(push());
        assertEquals(STONE, landed(FAR));

        clearBlocks();
        PlacementGuard.activate(guard);
        write(FAR, STONE);
        pull();
        assertEquals(STONE, landed(NEAR));
        assertEquals(AIR, level.getBlockState(FAR));
    }

    @Test
    void aPistonDoesNotPushALimitedBlock() {
        standing(NEAR);

        assertFalse(push());
        assertFalse(level.getBlockState(PISTON).getValue(PistonBaseBlock.EXTENDED));
        assertEquals(LIMITED, level.getBlockState(NEAR));
        assertEquals(AIR, level.getBlockState(FAR));
        assertEquals(Set.of(key(NEAR)), recordedPositions());

        PlacementGuard.activate(null);
        assertTrue(push());
        assertEquals(LIMITED, landed(FAR));
    }

    @Test
    void aStickyPistonDoesNotPullALimitedBlock() {
        standing(FAR);

        pull();
        assertEquals(LIMITED, level.getBlockState(FAR));
        assertEquals(AIR, level.getBlockState(NEAR));
        assertEquals(Set.of(key(FAR)), recordedPositions());

        PlacementGuard.activate(null);
        pull();
        assertEquals(LIMITED, landed(NEAR));
    }

    @Test
    void aPistonDoesNotPushALimitedBlockStuckToSlime() {
        write(NEAR, SLIME);
        standing(NEAR.above());

        assertFalse(push());
        assertEquals(SLIME, level.getBlockState(NEAR));
        assertEquals(LIMITED, level.getBlockState(NEAR.above()));
        assertEquals(AIR, level.getBlockState(FAR));
        assertEquals(Set.of(key(NEAR.above())), recordedPositions());

        PlacementGuard.activate(null);
        assertTrue(push());
        assertEquals(LIMITED, landed(FAR.above()));
    }

    @Test
    void aStickyPistonDoesNotPullALimitedBlockStuckToSlime() {
        write(FAR, SLIME);
        standing(FAR.above());

        pull();
        assertEquals(SLIME, level.getBlockState(FAR));
        assertEquals(LIMITED, level.getBlockState(FAR.above()));
        assertEquals(AIR, level.getBlockState(NEAR));
        assertEquals(Set.of(key(FAR.above())), recordedPositions());

        PlacementGuard.activate(null);
        pull();
        assertEquals(LIMITED, landed(NEAR.above()));
    }

    /** Runs the block event that the level would run for a sticky piston that just got power. */
    private static boolean push() {
        write(PISTON.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        write(PISTON, piston(false));
        return level.getBlockState(PISTON).triggerEvent(level, PISTON, 0, Direction.EAST.get3DDataValue());
    }

    /** Runs the block event that the level would run for an extended sticky piston that just lost power. */
    private static void pull() {
        write(PISTON.west(), AIR);
        write(PISTON, piston(true));
        write(NEAR, Blocks.PISTON_HEAD.defaultBlockState()
                .setValue(PistonHeadBlock.FACING, Direction.EAST)
                .setValue(PistonHeadBlock.TYPE, PistonType.STICKY));
        assertTrue(level.getBlockState(PISTON).triggerEvent(level, PISTON, 1, Direction.EAST.get3DDataValue()));
    }

    private static BlockState piston(boolean extended) {
        return Blocks.STICKY_PISTON.defaultBlockState()
                .setValue(PistonBaseBlock.FACING, Direction.EAST)
                .setValue(PistonBaseBlock.EXTENDED, extended);
    }

    /** Finishes the move into this position, which otherwise takes a few ticks. */
    private static BlockState landed(BlockPos pos) {
        assertInstanceOf(PistonMovingBlockEntity.class, level.getBlockEntity(pos)).finalTick();
        return level.getBlockState(pos);
    }

    /** Runs an action as a machine whose block writes are captured, as during an item use. */
    private static void capturing(Runnable action) {
        try {
            PlacementGuard.attribute(null, () -> {
                level.captureBlockSnapshots = true;
                action.run();
                return null;
            });
        } finally {
            level.captureBlockSnapshots = false;
            level.capturedBlockSnapshots.clear();
        }
    }

    /** Reverts the captured writes in the way NeoForge does for a cancelled placement. */
    private static void restoreCaptured() {
        List<BlockSnapshot> snapshots = List.copyOf(level.capturedBlockSnapshots).reversed();
        boolean capture = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        level.capturedBlockSnapshots.clear();
        level.restoringBlockSnapshots = true;
        try {
            snapshots.forEach(snapshot -> snapshot.restore(snapshot.getFlags() | Block.UPDATE_CLIENTS));
        } finally {
            level.restoringBlockSnapshots = false;
            level.captureBlockSnapshots = capture;
        }
    }

    private static Set<BlockKey> standingPositions() {
        return Stream.of(FIRST, SECOND, THIRD)
                .filter(pos -> level.getBlockState(pos).is(LIMITED.getBlock()))
                .map(DirectPlacementTest::key)
                .collect(Collectors.toSet());
    }

    private static BlockState write(BlockPos pos, BlockState state) {
        return write(pos, state, false);
    }

    private static BlockState write(BlockPos pos, BlockState state, boolean moved) {
        return level.getChunkAt(pos).setBlockState(pos, state, moved);
    }

    /** Puts down a recorded limited block without involving the guard. */
    private void standing(BlockPos pos) {
        PlacementGuard.activate(null);
        write(pos, LIMITED);
        PlacementGuard.activate(guard);
        controller.engine().record(OWNER, group(), Set.of(key(pos)), 1000);
        assertEquals(Set.of(key(pos)), recordedPositions());
    }

    private List<Placement> records() {
        return controller.engine().list(OWNER, group(), false);
    }

    private Set<BlockKey> recordedPositions() {
        return Set.copyOf(records().stream().map(Placement::pos).toList());
    }

    private LimitGroup group() {
        return controller.settings().group("logs");
    }

    private static BlockKey key(BlockPos pos) {
        return PlacedBlocks.key(PlacedBlocks.dimension(level), pos);
    }
}
