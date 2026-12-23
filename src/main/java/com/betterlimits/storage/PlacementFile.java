package com.betterlimits.storage;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Placement;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** The placement records on disk, replaced atomically as a whole. */
public final class PlacementFile {
    private static final int VERSION = 2;
    /** Its rows have no teamId. */
    private static final int LEGACY_VERSION = 1;
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);

    private final Path file;

    public PlacementFile(Path file) {
        this.file = file.toAbsolutePath();
    }

    /** Empty when the file does not exist yet; a damaged file throws and is left untouched. */
    public List<Placement> load() throws IOException {
        String text;
        try {
            text = Files.readString(file);
        } catch (NoSuchFileException e) {
            return List.of();
        }
        try {
            return read(text);
        } catch (IOException | JsonParseException | IllegalArgumentException | ArithmeticException e) {
            throw new IOException("damaged placement file " + file + ": " + e.getMessage(), e);
        }
    }

    public void save(Collection<Placement> placements) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(write(placements));
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
            channel.force(true);
        }
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String write(Collection<Placement> placements) {
        JsonArray rows = new JsonArray();
        for (Placement placement : placements) {
            JsonObject row = new JsonObject();
            row.addProperty("dimension", placement.pos().dimension());
            row.addProperty("x", placement.pos().x());
            row.addProperty("y", placement.pos().y());
            row.addProperty("z", placement.pos().z());
            row.addProperty("group", placement.group());
            row.addProperty("owner", placement.owner().toString());
            row.addProperty("placedAt", placement.placedAt());
            row.addProperty("teamId", placement.teamId() == null ? null : placement.teamId().toString());
            rows.add(row);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.add("placements", rows);
        return root.toString();
    }

    private static List<Placement> read(String text) throws IOException {
        // The adapter keeps the reader strict, unlike JsonParser and Gson.fromJson.
        JsonReader reader = new JsonReader(new StringReader(text));
        if (!(JSON.read(reader) instanceof JsonObject root) || reader.peek() != JsonToken.END_DOCUMENT) {
            throw new IllegalArgumentException("expected a single object");
        }
        int version = number(root, "version").intValueExact();
        if (version != VERSION && version != LEGACY_VERSION) {
            throw new IllegalArgumentException("unsupported version " + version);
        }
        if (!(root.get("placements") instanceof JsonArray rows)) {
            throw new IllegalArgumentException("placements must be an array");
        }
        List<Placement> placements = new ArrayList<>(rows.size());
        for (JsonElement row : rows) {
            if (!(row instanceof JsonObject object)) {
                throw new IllegalArgumentException("a placement must be an object");
            }
            placements.add(placement(object, version));
        }
        return placements;
    }

    private static Placement placement(JsonObject row, int version) {
        BlockKey pos = new BlockKey(string(row, "dimension"), number(row, "x").intValueExact(),
                number(row, "y").intValueExact(), number(row, "z").intValueExact());
        return new Placement(pos, string(row, "group"), UUID.fromString(string(row, "owner")),
                number(row, "placedAt").longValueExact(), version == LEGACY_VERSION ? null : teamId(row));
    }

    private static UUID teamId(JsonObject row) {
        return row.get("teamId") instanceof JsonNull ? null : UUID.fromString(string(row, "teamId"));
    }

    private static String string(JsonObject object, String key) {
        if (object.get(key) instanceof JsonPrimitive value && value.isString()) {
            return value.getAsString();
        }
        throw new IllegalArgumentException(key + " must be a string");
    }

    private static BigDecimal number(JsonObject object, String key) {
        if (object.get(key) instanceof JsonPrimitive value && value.isNumber()) {
            return value.getAsBigDecimal();
        }
        throw new IllegalArgumentException(key + " must be a number");
    }
}
