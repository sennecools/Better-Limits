package com.betterlimits.config;

import com.betterlimits.core.LimitGroup;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigStoreTest {
    @TempDir
    Path dir;

    private Path file() {
        return dir.resolve("config/betterlimits.json");
    }

    private ConfigStore storeWith(String json) throws IOException {
        Files.createDirectories(file().getParent());
        Files.writeString(file(), json);
        return new ConfigStore(file());
    }

    private static void assertSettings(Settings expected, Settings actual) {
        assertEquals(expected.blockFakePlayers(), actual.blockFakePlayers());
        assertEquals(expected.requireOwnClaim(), actual.requireOwnClaim());
        assertEquals(List.copyOf(expected.groups()), List.copyOf(actual.groups()));
    }

    private static String limits(String entries) {
        return "{\"limits\": {" + entries + "}}";
    }

    private static String limit(String id, String blocks, String perPlayer, String perTeam) {
        return "\"" + id + "\": {\"name\": \"A\", \"blocks\": " + blocks + ", \"perPlayer\": " + perPlayer
                + ", \"perTeam\": " + perTeam + "}";
    }

    @Test
    void defaults() {
        Settings settings = new ConfigStore(file()).get();

        assertTrue(settings.blockFakePlayers());
        assertTrue(settings.requireOwnClaim());
        assertEquals(List.of(
                new LimitGroup("soul_surge", "Soul Surge", Set.of("industrialforegoingsouls:soul_surge"), 8, 16),
                new LimitGroup("fertile_lily_pad", "Fertile Lily Pad", Set.of("reliquary:fertile_lily_pad"), 8, 16)),
                List.copyOf(settings.groups()));
        assertSame(settings.group("soul_surge"), settings.groupOf("industrialforegoingsouls:soul_surge"));
        assertNull(settings.group("other"));
        assertNull(settings.groupOf("minecraft:stone"));
    }

    @Test
    void reloadWritesADocumentedDefaultFileThatReadsBackAsDefaults() throws IOException {
        ConfigStore store = new ConfigStore(file());
        store.reload();

        JsonObject written = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
        Set<String> documented = written.getAsJsonObject("_help").keySet();
        Set<String> settings = new HashSet<>(written.keySet());
        settings.remove("_help");
        assertEquals(settings, documented);
        assertSettings(Settings.defaults(), store.get());
    }

    @Test
    void roundTripKeepsEveryValueAndTheOrder() {
        Set<String> blocks = new LinkedHashSet<>(List.of("mod:z/one", "mod:a", "other-mod:m.x"));
        Settings settings = new Settings(false, false, List.of(new LimitGroup("z", "Zed's <best>", blocks, -1, 0),
                new LimitGroup("a", "Ay", Set.of("mod:b"), 0, -1)));

        Settings read = ConfigJson.read(ConfigJson.write(settings));

        assertSettings(settings, read);
        assertEquals(List.copyOf(blocks), List.copyOf(read.group("z").blocks()));
    }

    @Test
    void reloadPicksUpEditsWithoutRewritingTheFile() throws IOException {
        String json = "{\"blockFakePlayers\": false, \"limits\": {}}";
        ConfigStore store = storeWith(json);
        store.reload();

        assertFalse(store.get().blockFakePlayers());
        assertTrue(store.get().groups().isEmpty());
        assertEquals(json, Files.readString(file()));
    }

    @Test
    void existingFilesWithoutRequireOwnClaimRequireIt() throws IOException {
        String json = "{\"blockFakePlayers\": false, \"limits\": {}}";
        ConfigStore store = storeWith(json);
        store.reload();

        assertTrue(store.get().requireOwnClaim());
        assertEquals(json, Files.readString(file()));

        Files.writeString(file(), "{\"requireOwnClaim\": false, \"limits\": {}}");
        store.reload();

        assertFalse(store.get().requireOwnClaim());
        assertTrue(store.get().blockFakePlayers());
    }

    @Test
    void constructorWithoutRequireOwnClaimRequiresIt() {
        assertTrue(new Settings(false, List.of()).requireOwnClaim());
    }

    @Test
    void invalidFilesNameTheBadKeyAndKeepThePreviousSettings() throws IOException {
        ConfigStore store = storeWith(limits(limit("a", "[\"mod:a\"]", "1", "2")));
        store.reload();
        Settings previous = store.get();

        String one = "[\"mod:a\"]";
        Map<String, String> invalid = new LinkedHashMap<>();
        invalid.put("", "invalid JSON");
        invalid.put("[]", "invalid JSON");
        invalid.put("{\"limits\": }", "invalid JSON");
        invalid.put("{\"limits\": {}} {}", "invalid JSON");
        invalid.put("{limits: {}}", "invalid JSON");
        invalid.put("{\"limits\": {}, \"limits\": {}}", "limits");
        invalid.put("{\"limits\": null}", "limits");
        invalid.put("{}", "limits");
        invalid.put("{\"limits\": []}", "limits");
        invalid.put("{\"limits\": {}, \"limit\": {}}", "limit is not a known setting");
        invalid.put("{\"limits\": {}, \"blockFakePlayers\": 1}", "blockFakePlayers");
        invalid.put("{\"limits\": {}, \"requireOwnClaim\": \"yes\"}", "requireOwnClaim must be true or false");
        invalid.put(limits("\"a\": 1"), "limits.a");
        invalid.put(limits("\"a\": {\"blocks\": [\"mod:a\"], \"perPlayer\": 1, \"perTeam\": 1}"), "limits.a.name");
        invalid.put(limits("\"a\": {\"name\": \"A\", \"perPlayer\": 1, \"perTeam\": 1}"), "limits.a.blocks");
        invalid.put(limits("\"a\": {\"name\": \"A\", \"blocks\": [\"mod:a\"], \"perTeam\": 1}"),
                "limits.a.perPlayer");
        invalid.put(limits("\"a\": {\"name\": \"A\", \"blocks\": [\"mod:a\"], \"perPlayer\": 1}"),
                "limits.a.perTeam");
        invalid.put(limits("\"a\": {\"name\": \" \", \"blocks\": [\"mod:a\"], \"perPlayer\": 1, \"perTeam\": 1}"),
                "limits.a.name");
        invalid.put(limits("\"a\": {\"name\": \"A\", \"blocks\": [\"mod:a\"], \"perPlayer\": 1, \"perTeam\": 1, "
                + "\"perServer\": 1}"), "limits.a.perServer");
        invalid.put(limits(limit("Not Valid", one, "1", "1")), "limits.Not Valid");
        invalid.put(limits(limit("a", "[]", "1", "1")), "limits.a.blocks");
        invalid.put(limits(limit("a", "\"mod:a\"", "1", "1")), "limits.a.blocks");
        invalid.put(limits(limit("a", "[1]", "1", "1")), "limits.a.blocks");
        invalid.put(limits(limit("a", "[\"stone\"]", "1", "1")), "limits.a.blocks");
        invalid.put(limits(limit("a", "[\"mod:Not Valid\"]", "1", "1")), "limits.a.blocks");
        invalid.put(limits(limit("a", one, "-2", "1")), "limits.a.perPlayer");
        invalid.put(limits(limit("a", one, "1", "-2")), "limits.a.perTeam");
        invalid.put(limits(limit("a", one, "1.5", "1")), "limits.a.perPlayer");
        invalid.put(limits(limit("a", one, "1", "4294967297")), "limits.a.perTeam");
        invalid.put(limits(limit("a", one, "\"1\"", "1")), "limits.a.perPlayer");
        invalid.put(limits(limit("a", one, "1", "1") + ", " + limit("b", one, "1", "1")),
                "limits.b.blocks: mod:a is already in limits.a");
        invalid.put(limits(limit("a", one, "1", "1") + ", " + limit("a", "[\"mod:b\"]", "1", "1")), "limits.a");
        for (Map.Entry<String, String> entry : invalid.entrySet()) {
            String json = entry.getKey();
            Files.writeString(file(), json);
            String message = assertThrows(IllegalArgumentException.class, store::reload, json).getMessage();
            assertTrue(message.contains(entry.getValue()), json + " -> " + message);
            assertSame(previous, store.get(), json);
        }
    }
}
