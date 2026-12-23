package com.betterlimits.config;

import com.betterlimits.core.LimitGroup;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ConfigJson {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String HELP = "_help";

    private ConfigJson() {
    }

    static String write(Settings settings) {
        JsonObject limits = new JsonObject();
        for (LimitGroup group : settings.groups()) {
            limits.add(group.id(), group(group));
        }
        JsonObject root = new JsonObject();
        root.add(HELP, help());
        root.addProperty("blockFakePlayers", settings.blockFakePlayers());
        root.addProperty("requireOwnClaim", settings.requireOwnClaim());
        root.add("limits", limits);
        return GSON.toJson(root) + "\n";
    }

    // JSON has no comments, so the documentation travels as data that read() ignores.
    private static JsonObject help() {
        JsonObject help = new JsonObject();
        help.addProperty("blockFakePlayers", "Deny limited blocks to machines that place as a fake player. "
                + "When false they count for the owner of the claimed chunk; unclaimed chunks are denied.");
        help.addProperty("requireOwnClaim", "With FTB Chunks installed, only allow limited blocks in chunks "
                + "claimed by the player's own team; unclaimed and allied chunks are denied.");
        help.addProperty("limits", "One entry per limit: name, blocks (\"namespace:id\") that share the caps, "
                + "perPlayer and perTeam. -1 is unlimited, 0 forbids the block. A block may be in one entry only.");
        return help;
    }

    private static JsonObject group(LimitGroup group) {
        JsonObject json = new JsonObject();
        json.addProperty("name", group.name());
        json.add("blocks", GSON.toJsonTree(List.copyOf(group.blocks())));
        json.addProperty("perPlayer", group.perPlayer());
        json.addProperty("perTeam", group.perTeam());
        return json;
    }

    /** Throws IllegalArgumentException naming the bad key. */
    static Settings read(String json) {
        Table root = new Table("", parse(json));
        root.discard(HELP);
        root.require("limits");
        Settings defaults = Settings.defaults();
        boolean blockFakePlayers = root.bool("blockFakePlayers", defaults.blockFakePlayers());
        boolean requireOwnClaim = root.bool("requireOwnClaim", defaults.requireOwnClaim());
        Table limits = root.table("limits");
        root.done();
        List<LimitGroup> groups = new ArrayList<>();
        for (String id : limits.keys()) {
            groups.add(group(id, limits.table(id)));
        }
        return new Settings(blockFakePlayers, requireOwnClaim, groups);
    }

    private static LimitGroup group(String id, Table table) {
        table.require("name", "blocks", "perPlayer", "perTeam");
        LimitGroup group = new LimitGroup(id, table.string("name"), table.strings("blocks"),
                table.integer("perPlayer"), table.integer("perTeam"));
        table.done();
        return group;
    }

    // Read token by token: Gson's tree parser is lenient and silently keeps the last duplicate key.
    private static Map<?, ?> parse(String text) {
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            if (value(reader) instanceof Map<?, ?> root && reader.peek() == JsonToken.END_DOCUMENT) {
                return root;
            }
            throw new IllegalArgumentException("invalid JSON: expected a single object");
        } catch (IOException e) {
            throw new IllegalArgumentException("invalid JSON: " + e.getMessage(), e);
        }
    }

    private static Object value(JsonReader reader) throws IOException {
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                Map<String, Object> object = new LinkedHashMap<>();
                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    if (object.put(key, value(reader)) != null) {
                        throw new IllegalArgumentException("duplicate key at " + reader.getPath());
                    }
                }
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                List<Object> array = new ArrayList<>();
                reader.beginArray();
                while (reader.hasNext()) {
                    array.add(value(reader));
                }
                reader.endArray();
                yield array;
            }
            case STRING -> reader.nextString();
            case NUMBER -> new BigDecimal(reader.nextString());
            case BOOLEAN -> reader.nextBoolean();
            default -> throw new IllegalArgumentException("unexpected " + reader.peek() + " at " + reader.getPath());
        };
    }

    // Keys are removed as they are read, so whatever is left is a typo.
    private static final class Table {
        private final String path;
        private final Map<String, Object> values = new LinkedHashMap<>();

        Table(String path, Map<?, ?> object) {
            this.path = path;
            object.forEach((key, value) -> values.put((String) key, value));
        }

        List<String> keys() {
            return List.copyOf(values.keySet());
        }

        void discard(String key) {
            values.remove(key);
        }

        void require(String... keys) {
            for (String key : keys) {
                if (!values.containsKey(key)) {
                    throw invalid(key, "is required");
                }
            }
        }

        int integer(String key) {
            if (values.remove(key) instanceof BigDecimal number) {
                try {
                    return number.intValueExact();
                } catch (ArithmeticException e) {
                    throw invalid(key, "must be a whole number in range");
                }
            }
            throw invalid(key, "must be a whole number");
        }

        boolean bool(String key, boolean fallback) {
            Object value = values.remove(key);
            if (value == null) {
                return fallback;
            }
            if (value instanceof Boolean bool) {
                return bool;
            }
            throw invalid(key, "must be true or false");
        }

        String string(String key) {
            if (values.remove(key) instanceof String string) {
                return string;
            }
            throw invalid(key, "must be a string");
        }

        Set<String> strings(String key) {
            if (!(values.remove(key) instanceof List<?> list)) {
                throw invalid(key, "must be an array");
            }
            Set<String> strings = new LinkedHashSet<>();
            for (Object element : list) {
                if (!(element instanceof String string)) {
                    throw invalid(key, "must contain only strings");
                }
                strings.add(string);
            }
            return strings;
        }

        Table table(String key) {
            if (values.remove(key) instanceof Map<?, ?> object) {
                return new Table(path + key + ".", object);
            }
            throw invalid(key, "must be an object");
        }

        void done() {
            if (!values.isEmpty()) {
                throw invalid(values.keySet().iterator().next(), "is not a known setting");
            }
        }

        private IllegalArgumentException invalid(String key, String problem) {
            return new IllegalArgumentException(path + key + " " + problem);
        }
    }
}
