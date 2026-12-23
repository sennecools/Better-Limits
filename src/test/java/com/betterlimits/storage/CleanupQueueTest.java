package com.betterlimits.storage;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Placement;
import com.betterlimits.storage.CleanupQueue.Job;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanupQueueTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final UUID ALICE = new UUID(-1, 1);
    private static final UUID BOB = new UUID(5, -9);
    private static final Placement FIRST = placement(OVERWORLD, -1, -16, 1_790_000_000_000L);
    private static final Placement SAME_CHUNK = placement(OVERWORLD, -16, -1, 5);
    private static final Placement NEXT_CHUNK = placement(OVERWORLD, 0, -1, 0);
    private static final Placement OTHER_DIMENSION = placement("mod:mining/deep", -1, -16, 7);

    @TempDir
    Path dir;

    private Path path;
    private CleanupQueue queue;

    @BeforeEach
    void setUp() throws IOException {
        path = dir.resolve("data/betterlimits/cleanup.json");
        queue = new CleanupQueue(path);
    }

    private static Placement placement(String dimension, int x, int z, long placedAt) {
        return new Placement(new BlockKey(dimension, x, -64, z), "surge", new UUID(3, 3), placedAt);
    }

    private static Job job(Placement placement, UUID ownerPlayer) {
        return new Job(placement.pos(), placement.group(), placement.placedAt(), ownerPlayer);
    }

    private CleanupQueue restart() throws IOException {
        queue.save();
        return new CleanupQueue(path);
    }

    @Test
    void missingFileIsEmptyAndNotCreated() throws IOException {
        queue.save();

        assertEquals(List.of(), queue.jobs());
        assertEquals(Map.of(), queue.notices());
        assertTrue(Files.notExists(path));
    }

    @Test
    void jobsAndNoticesSurviveARestart() throws IOException {
        queue.enqueue(List.of(FIRST, OTHER_DIMENSION), ALICE);
        queue.enqueue(List.of(NEXT_CHUNK), BOB);
        queue.complete(job(OTHER_DIMENSION, ALICE), true);

        queue = restart();
        assertEquals(List.of(job(FIRST, ALICE), job(NEXT_CHUNK, BOB)), queue.jobs());
        assertEquals(Map.of(ALICE, 1), queue.notices());

        queue.complete(job(FIRST, ALICE), true);
        queue.complete(job(NEXT_CHUNK, BOB), false);
        queue = restart();
        assertEquals(List.of(), queue.jobs());
        assertEquals(Map.of(ALICE, 2), queue.notices());

        queue.notified(ALICE);
        queue = restart();
        assertEquals(Map.of(), queue.notices());
        try (Stream<Path> files = Files.list(path.getParent())) {
            assertEquals(List.of(path), files.toList());
        }
    }

    @Test
    void fileIsCompactAndVersioned() throws IOException {
        queue.enqueue(List.of(FIRST, NEXT_CHUNK), ALICE);
        queue.complete(job(FIRST, ALICE), true);
        queue.save();

        assertEquals("{\"version\":1,\"jobs\":[{\"dimension\":\"minecraft:overworld\",\"x\":0,\"y\":-64,\"z\":-1,"
                + "\"group\":\"surge\",\"placedAt\":0,\"ownerPlayer\":\"" + ALICE + "\"}],\"notices\":{\"" + ALICE
                + "\":1}}", Files.readString(path));
    }

    @Test
    void duplicateEnqueueKeepsTheQueuedJob() throws IOException {
        queue.enqueue(List.of(FIRST, FIRST), ALICE);
        queue.enqueue(List.of(FIRST), BOB);
        assertEquals(List.of(job(FIRST, ALICE)), queue.jobs());

        queue = restart();
        Files.delete(path);
        queue.enqueue(List.of(FIRST), ALICE);
        queue.save();
        assertEquals(List.of(job(FIRST, ALICE)), queue.jobs());
        assertTrue(Files.notExists(path));
    }

    @Test
    void newerPlacementReplacesTheJobAtItsPosition() {
        Placement newer = new Placement(FIRST.pos(), "lily", FIRST.owner(), FIRST.placedAt() + 1);
        queue.enqueue(List.of(FIRST), ALICE);
        queue.enqueue(List.of(newer), BOB);
        assertEquals(List.of(job(newer, BOB)), queue.jobs());

        queue.complete(job(FIRST, ALICE), true);
        assertEquals(List.of(job(newer, BOB)), queue.jobs());
        assertEquals(Map.of(), queue.notices());
    }

    @Test
    void groupsByChunkWithNegativeCoordinates() throws IOException {
        queue.enqueue(List.of(FIRST, NEXT_CHUNK, SAME_CHUNK, OTHER_DIMENSION), ALICE);

        for (CleanupQueue each : List.of(queue, restart())) {
            assertEquals(List.of(job(FIRST, ALICE), job(SAME_CHUNK, ALICE)), each.inChunk(OVERWORLD, -1, -1));
            assertEquals(List.of(job(NEXT_CHUNK, ALICE)), each.inChunk(OVERWORLD, 0, -1));
            assertEquals(List.of(job(OTHER_DIMENSION, ALICE)), each.inChunk("mod:mining/deep", -1, -1));
            assertEquals(List.of(), each.inChunk(OVERWORLD, 0, 0));
            assertEquals(4, each.jobs().size());
        }
    }

    @Test
    void jobsCanBeCompletedWhileIterating() {
        queue.enqueue(List.of(FIRST, SAME_CHUNK, NEXT_CHUNK), ALICE);

        for (Job job : queue.inChunk(OVERWORLD, -1, -1)) {
            queue.complete(job, true);
        }
        assertEquals(List.of(), queue.inChunk(OVERWORLD, -1, -1));
        for (Job job : queue.jobs()) {
            queue.complete(job, true);
        }
        assertEquals(List.of(), queue.jobs());
        assertEquals(Map.of(ALICE, 3), queue.notices());
    }

    @Test
    void noticesCountDroppedBlocksPerPlayer() {
        queue.enqueue(List.of(FIRST, SAME_CHUNK, NEXT_CHUNK), ALICE);
        queue.enqueue(List.of(OTHER_DIMENSION), BOB);
        queue.complete(job(FIRST, ALICE), true);
        queue.complete(job(FIRST, ALICE), true);
        queue.complete(job(SAME_CHUNK, ALICE), true);
        queue.complete(job(NEXT_CHUNK, ALICE), false);
        queue.complete(job(OTHER_DIMENSION, BOB), true);
        assertEquals(Map.of(ALICE, 2, BOB, 1), queue.notices());

        for (UUID player : queue.notices().keySet()) {
            queue.notified(player);
        }
        assertEquals(Map.of(), queue.notices());
    }

    @Test
    void damagedFileThrowsAndStaysUntouched() throws IOException {
        queue.enqueue(List.of(FIRST, NEXT_CHUNK), ALICE);
        queue.complete(job(NEXT_CHUNK, ALICE), true);
        queue.save();
        String good = Files.readString(path);
        String row = good.substring(good.indexOf('[') + 1, good.indexOf(']'));

        for (String bad : List.of(
                "",
                "null",
                "[]",
                "{}",
                "\0\0\0\0",
                good.substring(0, good.length() / 2),
                good + good,
                good.replace("\"version\":1", "\"version\":2"),
                good.replace("\"version\":1,", ""),
                "{\"version\":1,\"jobs\":[]}",
                "{\"version\":1,\"notices\":{}}",
                "{\"version\":1,\"jobs\":[1],\"notices\":{}}",
                "{\"version\":1,\"jobs\":[],\"notices\":[]}",
                good.replace(row, row + "," + row),
                good.replace("\"y\":-64,", ""),
                good.replace("-64", "\"-64\""),
                good.replace("-64", "0.5"),
                good.replace("-64", "4294967297"),
                good.replace("\"surge\"", "null"),
                good.replace("\"ownerPlayer\":\"" + ALICE, "\"ownerPlayer\":\"somebody"),
                good.replace("{\"" + ALICE, "{\"somebody"),
                good.replace(ALICE + "\":1", ALICE + "\":0"),
                good.replace(ALICE + "\":1", ALICE + "\":\"1\""))) {
            Files.writeString(path, bad);
            assertThrows(IOException.class, () -> new CleanupQueue(path), bad);
            assertEquals(bad, Files.readString(path));
        }
        Files.writeString(path, good);
        assertEquals(List.of(job(FIRST, ALICE)), new CleanupQueue(path).jobs());
    }

    @Test
    void failedSaveKeepsTheOldFileAndIsRetried() throws IOException {
        queue.enqueue(List.of(FIRST), ALICE);
        queue.save();
        Path blocker = Files.createDirectory(path.resolveSibling("cleanup.json.tmp"));
        queue.enqueue(List.of(NEXT_CHUNK), ALICE);

        assertThrows(IOException.class, queue::save);
        assertThrows(IOException.class, queue::save);
        assertEquals(List.of(job(FIRST, ALICE)), new CleanupQueue(path).jobs());

        Files.delete(blocker);
        assertEquals(List.of(job(FIRST, ALICE), job(NEXT_CHUNK, ALICE)), restart().jobs());
    }
}
