package com.betterlimits.storage;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Placement;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Blocks to remove after an unclaim, and the removals their owners still have to hear about. Server thread only. */
public final class CleanupQueue {
    /** One block to remove once its chunk is loaded. {@code ownerPlayer} is told about the removal. */
    public record Job(BlockKey pos, String group, long placedAt, UUID ownerPlayer) {
        private boolean isFor(Placement placement) {
            return pos.equals(placement.pos()) && group.equals(placement.group())
                    && placedAt == placement.placedAt();
        }
    }

    private record Chunk(String dimension, int x, int z) {
        static Chunk of(BlockKey pos) {
            return new Chunk(pos.dimension(), pos.chunkX(), pos.chunkZ());
        }
    }

    private static final int VERSION = 1;
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);

    private final Path file;
    private final Map<Chunk, Map<BlockKey, Job>> byChunk = new LinkedHashMap<>();
    private final Map<UUID, Integer> notices = new LinkedHashMap<>();
    private boolean dirty;

    /** Empty when the file does not exist yet; a damaged file throws and is left untouched. */
    public CleanupQueue(Path file) throws IOException {
        this.file = file.toAbsolutePath();
        String text;
        try {
            text = Files.readString(this.file);
        } catch (NoSuchFileException e) {
            return;
        }
        try {
            read(text);
        } catch (IOException | JsonParseException | IllegalArgumentException | ArithmeticException e) {
            throw new IOException("damaged cleanup file " + this.file + ": " + e.getMessage(), e);
        }
    }

    /** Skips placements that are already queued; a newer placement replaces the job at its position. */
    public void enqueue(Collection<Placement> placements, UUID ownerPlayer) {
        for (Placement placement : placements) {
            Job queued = byChunk.getOrDefault(Chunk.of(placement.pos()), Map.of()).get(placement.pos());
            if (queued == null || !queued.isFor(placement)) {
                put(new Job(placement.pos(), placement.group(), placement.placedAt(), ownerPlayer));
                dirty = true;
            }
        }
    }

    /** A snapshot of every pending job, grouped by chunk. */
    public List<Job> jobs() {
        return byChunk.values().stream().flatMap(queued -> queued.values().stream()).toList();
    }

    /** A snapshot of the pending jobs in one chunk. */
    public List<Job> inChunk(String dimension, int chunkX, int chunkZ) {
        return List.copyOf(byChunk.getOrDefault(new Chunk(dimension, chunkX, chunkZ), Map.of()).values());
    }

    /** Ends a job, adding a notice when its block was dropped. Ignores a job that is no longer pending. */
    public void complete(Job job, boolean dropped) {
        Chunk chunk = Chunk.of(job.pos());
        Map<BlockKey, Job> queued = byChunk.get(chunk);
        if (queued == null || !queued.remove(job.pos(), job)) {
            return;
        }
        if (queued.isEmpty()) {
            byChunk.remove(chunk);
        }
        if (dropped) {
            notices.merge(job.ownerPlayer(), 1, Integer::sum);
        }
        dirty = true;
    }

    /** A snapshot of how many dropped blocks each player still has to be told about. */
    public Map<UUID, Integer> notices() {
        return Map.copyOf(notices);
    }

    /** Clears the notice of a player who has been told. */
    public void notified(UUID player) {
        if (notices.remove(player) != null) {
            dirty = true;
        }
    }

    /** Writes unsaved changes, if any; after a failure they stay unsaved for the next call. */
    public void save() throws IOException {
        if (!dirty) {
            return;
        }
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(write());
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
            channel.force(true);
        }
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        dirty = false;
    }

    /** The job this one replaces, or null. */
    private Job put(Job job) {
        return byChunk.computeIfAbsent(Chunk.of(job.pos()), chunk -> new LinkedHashMap<>()).put(job.pos(), job);
    }

    private String write() {
        JsonArray rows = new JsonArray();
        for (Job job : jobs()) {
            JsonObject row = new JsonObject();
            row.addProperty("dimension", job.pos().dimension());
            row.addProperty("x", job.pos().x());
            row.addProperty("y", job.pos().y());
            row.addProperty("z", job.pos().z());
            row.addProperty("group", job.group());
            row.addProperty("placedAt", job.placedAt());
            row.addProperty("ownerPlayer", job.ownerPlayer().toString());
            rows.add(row);
        }
        JsonObject counts = new JsonObject();
        notices.forEach((player, count) -> counts.addProperty(player.toString(), count));
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.add("jobs", rows);
        root.add("notices", counts);
        return root.toString();
    }

    private void read(String text) throws IOException {
        // The adapter keeps the reader strict, unlike JsonParser and Gson.fromJson.
        JsonReader reader = new JsonReader(new StringReader(text));
        if (!(JSON.read(reader) instanceof JsonObject root) || reader.peek() != JsonToken.END_DOCUMENT) {
            throw new IllegalArgumentException("expected a single object");
        }
        int version = number(root, "version").intValueExact();
        if (version != VERSION) {
            throw new IllegalArgumentException("unsupported version " + version);
        }
        if (!(root.get("jobs") instanceof JsonArray rows)) {
            throw new IllegalArgumentException("jobs must be an array");
        }
        if (!(root.get("notices") instanceof JsonObject counts)) {
            throw new IllegalArgumentException("notices must be an object");
        }
        for (JsonElement row : rows) {
            if (!(row instanceof JsonObject object)) {
                throw new IllegalArgumentException("a job must be an object");
            }
            Job job = job(object);
            if (put(job) != null) {
                throw new IllegalArgumentException("more than one job at " + job.pos());
            }
        }
        for (String player : counts.keySet()) {
            int count = number(counts, player).intValueExact();
            if (count <= 0 || notices.put(UUID.fromString(player), count) != null) {
                throw new IllegalArgumentException("bad notice for " + player);
            }
        }
    }

    private static Job job(JsonObject row) {
        BlockKey pos = new BlockKey(string(row, "dimension"), number(row, "x").intValueExact(),
                number(row, "y").intValueExact(), number(row, "z").intValueExact());
        return new Job(pos, string(row, "group"), number(row, "placedAt").longValueExact(),
                UUID.fromString(string(row, "ownerPlayer")));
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
