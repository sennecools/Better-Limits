package com.betterlimits.storage;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Placements;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementFileTest {
    private static final Placement FIRST = new Placement(new BlockKey("minecraft:overworld", -30_000_000, -64, 7),
            "surge", new UUID(-1, 1), 1_790_000_000_000L, new UUID(7, 7));
    private static final Placement SECOND = new Placement(new BlockKey("mod:mining/deep", 1, 319, -2),
            "lily", new UUID(5, -9), 0);

    @TempDir
    Path dir;

    private Path path;
    private PlacementFile file;

    @BeforeEach
    void setUp() {
        path = dir.resolve("data/betterlimits/placements.json");
        file = new PlacementFile(path);
    }

    @Test
    void missingFileIsEmptyAndNotCreated() throws IOException {
        assertEquals(List.of(), file.load());
        assertTrue(Files.notExists(path));
    }

    @Test
    void roundTrip() throws IOException {
        file.save(List.of(FIRST, SECOND));
        assertEquals(List.of(FIRST, SECOND), new PlacementFile(path).load());

        file.save(List.of(SECOND));
        assertEquals(List.of(SECOND), file.load());

        file.save(List.of());
        assertEquals(List.of(), file.load());
        try (Stream<Path> files = Files.list(path.getParent())) {
            assertEquals(List.of(path), files.toList());
        }
    }

    @Test
    void fileIsCompactAndVersioned() throws IOException {
        file.save(List.of(SECOND));

        assertEquals("{\"version\":2,\"placements\":[{\"dimension\":\"mod:mining/deep\",\"x\":1,\"y\":319,\"z\":-2,"
                + "\"group\":\"lily\",\"owner\":\"" + SECOND.owner() + "\",\"placedAt\":0,\"teamId\":null}]}",
                Files.readString(path));
    }

    @Test
    void legacyFileLoadsWithoutTeamsAndIsUpgradedOnSave() throws IOException {
        String legacy = "{\"version\":1,\"placements\":[{\"dimension\":\"mod:mining/deep\",\"x\":1,\"y\":319,\"z\":-2,"
                + "\"group\":\"lily\",\"owner\":\"" + SECOND.owner() + "\",\"placedAt\":0}]}";
        Files.createDirectories(path.getParent());
        Files.writeString(path, legacy);

        assertEquals(List.of(SECOND), file.load());
        assertEquals(legacy, Files.readString(path));

        file.save(file.load());
        assertTrue(Files.readString(path).startsWith("{\"version\":2,"));
        assertEquals(List.of(SECOND), file.load());
    }

    @Test
    void everyClaimChangeIsARevisionThatSurvivesSaving() throws IOException {
        Placements placements = new Placements(List.of(SECOND));
        for (UUID team : Arrays.asList(new UUID(7, 7), new UUID(8, 8), null)) {
            Placement changed = new Placement(SECOND.pos(), SECOND.group(), SECOND.owner(), SECOND.placedAt(), team);
            long before = placements.revision();
            placements.put(changed);
            long after = placements.revision();
            assertTrue(after > before);
            placements.put(changed);
            assertEquals(after, placements.revision());
            assertEquals(List.of(changed), placements.of(SECOND.group(), List.of(SECOND.owner())));

            file.save(placements.all());
            assertEquals(List.of(changed), file.load());
        }
    }

    @Test
    void damagedFileThrowsAndStaysUntouched() throws IOException {
        file.save(List.of(FIRST));
        String good = Files.readString(path);

        for (String bad : List.of(
                "",
                "null",
                "[]",
                "{}",
                "\0\0\0\0",
                good.substring(0, good.length() / 2),
                good + good,
                good.replace("\"version\":2", "\"version\":3"),
                good.replace("\"version\":2,", ""),
                "{\"version\":2}",
                "{\"version\":2,\"placements\":[1]}",
                good.replace("\"y\":-64,", ""),
                good.replace("-64", "\"-64\""),
                good.replace("-64", "0.5"),
                good.replace("-64", "4294967297"),
                good.replace("\"surge\"", "null"),
                good.replace(FIRST.owner().toString(), "somebody"),
                good.replace(",\"teamId\":\"" + FIRST.teamId() + "\"", ""),
                good.replace("\"" + FIRST.teamId() + "\"", "7"),
                good.replace(FIRST.teamId().toString(), "some team"))) {
            assertNotEquals(good, bad);
            Files.writeString(path, bad);
            assertThrows(IOException.class, file::load, bad);
            assertEquals(bad, Files.readString(path));
        }
    }

    @Test
    void failedWriteLeavesTheOldFile() throws IOException {
        file.save(List.of(FIRST));
        Files.createDirectory(path.resolveSibling("placements.json.tmp"));

        assertThrows(IOException.class, () -> file.save(List.of(SECOND)));
        assertEquals(List.of(FIRST), file.load());
    }
}
