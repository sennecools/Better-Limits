package com.betterlimits.highlight;

import com.betterlimits.core.BlockKey;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Lifecycle of the client-only highlight entities, free of Minecraft types. */
public final class HighlightTracker {
    private static final int BEAM_INTERVAL = 10;

    public interface Sink {
        /** Spawns a highlight for this viewer only and returns its entity id. */
        int spawn(UUID viewer, BlockKey pos);

        void remove(UUID viewer, int entityId);

        void beam(UUID viewer, BlockKey pos);
    }

    private static final class Active {
        private final int entityId;
        private long expires;
        private long nextBeam;

        private Active(int entityId, long now) {
            this.entityId = entityId;
            this.nextBeam = now;
        }
    }

    private final Sink sink;
    private final long durationTicks;
    private final Map<UUID, Map<BlockKey, Active>> viewers = new HashMap<>();

    public HighlightTracker(Sink sink, long durationTicks) {
        this.sink = sink;
        this.durationTicks = durationTicks;
    }

    /** Highlighting a position again restarts its time without a second entity. */
    public void show(UUID viewer, BlockKey pos, long now) {
        viewers.computeIfAbsent(viewer, id -> new LinkedHashMap<>())
                .computeIfAbsent(pos, key -> new Active(sink.spawn(viewer, key), now))
                .expires = now + durationTicks;
    }

    public void tick(long now) {
        for (Iterator<Map.Entry<UUID, Map<BlockKey, Active>>> all = viewers.entrySet().iterator(); all.hasNext(); ) {
            Map.Entry<UUID, Map<BlockKey, Active>> entry = all.next();
            tick(entry.getKey(), entry.getValue(), now);
            if (entry.getValue().isEmpty()) {
                all.remove();
            }
        }
    }

    private void tick(UUID viewer, Map<BlockKey, Active> highlights, long now) {
        for (Iterator<Map.Entry<BlockKey, Active>> each = highlights.entrySet().iterator(); each.hasNext(); ) {
            Map.Entry<BlockKey, Active> entry = each.next();
            Active active = entry.getValue();
            if (now >= active.expires) {
                each.remove();
                sink.remove(viewer, active.entityId);
            } else if (now >= active.nextBeam) {
                active.nextBeam = now + BEAM_INTERVAL;
                sink.beam(viewer, entry.getKey());
            }
        }
    }

    /** Removes every highlight of a viewer who logged out or changed dimension. */
    public void clear(UUID viewer) {
        Map<BlockKey, Active> highlights = viewers.remove(viewer);
        if (highlights != null) {
            highlights.values().forEach(active -> sink.remove(viewer, active.entityId));
        }
    }

    public void clearAll() {
        Set.copyOf(viewers.keySet()).forEach(this::clear);
    }
}
