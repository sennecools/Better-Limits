package com.betterlimits.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** In-memory index of every recorded placement. Used from the server thread only. */
public final class Placements {
    private record Bucket(UUID owner, String group) {
        static Bucket of(Placement placement) {
            return new Bucket(placement.owner(), placement.group());
        }
    }

    private final Map<BlockKey, Placement> byPosition = new HashMap<>();
    private final Map<Bucket, Set<Placement>> byOwner = new HashMap<>();
    private long revision;

    public Placements(Collection<Placement> initial) {
        initial.forEach(this::put);
        revision = 0;
    }

    /** Adds a placement, replacing any record at the same position. */
    public void put(Placement placement) {
        if (placement.equals(get(placement.pos()))) {
            return;
        }
        remove(placement.pos());
        byPosition.put(placement.pos(), placement);
        byOwner.computeIfAbsent(Bucket.of(placement), bucket -> new HashSet<>()).add(placement);
        revision++;
    }

    /** The removed record, or null. */
    public Placement remove(BlockKey pos) {
        Placement removed = byPosition.remove(pos);
        if (removed != null) {
            byOwner.computeIfPresent(Bucket.of(removed), (bucket, owned) -> {
                owned.remove(removed);
                return owned.isEmpty() ? null : owned;
            });
            revision++;
        }
        return removed;
    }

    /** The record at this position, or null. */
    public Placement get(BlockKey pos) {
        return byPosition.get(pos);
    }

    /** Placements of a group owned by any of these players, oldest first. */
    public List<Placement> of(String group, Collection<UUID> owners) {
        List<Placement> found = new ArrayList<>();
        for (UUID owner : Set.copyOf(owners)) {
            found.addAll(owned(owner, group));
        }
        found.sort(Comparator.comparingLong(Placement::placedAt));
        return found;
    }

    /** Like {@code of(group, owners).size()}, without the records at the ignored positions. */
    public int count(String group, Collection<UUID> owners, Set<BlockKey> ignored) {
        Set<UUID> counted = Set.copyOf(owners);
        int count = 0;
        for (UUID owner : counted) {
            count += owned(owner, group).size();
        }
        for (BlockKey pos : ignored) {
            Placement placement = get(pos);
            if (placement != null && placement.group().equals(group) && counted.contains(placement.owner())) {
                count--;
            }
        }
        return count;
    }

    /** A snapshot of every record. */
    public List<Placement> all() {
        return List.copyOf(byPosition.values());
    }

    /** Increases with every change, so that a saver can tell whether anything is unsaved. */
    public long revision() {
        return revision;
    }

    private Set<Placement> owned(UUID owner, String group) {
        return byOwner.getOrDefault(new Bucket(owner, group), Set.of());
    }
}
