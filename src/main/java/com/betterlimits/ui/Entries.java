package com.betterlimits.ui;

import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitEngine;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Order, text and visibility of the placements in the blocks list. */
final class Entries {
    private Entries() {
    }

    /** Nearest first; other dimensions last, grouped by dimension. */
    static List<Placement> sorted(Collection<Placement> placements, BlockKey viewer) {
        return placements.stream()
                .sorted(Comparator.comparing((Placement placement) -> !sameDimension(placement.pos(), viewer))
                        .thenComparing(placement -> placement.pos().dimension())
                        .thenComparingLong(placement -> sameDimension(placement.pos(), viewer)
                                ? distanceSquared(placement.pos(), viewer) : 0))
                .toList();
    }

    static String distance(BlockKey pos, BlockKey viewer) {
        if (!sameDimension(pos, viewer)) {
            return "other dimension";
        }
        long blocks = Math.round(Math.sqrt(distanceSquared(pos, viewer)));
        return blocks == 1 ? "1 block away" : blocks + " blocks away";
    }

    /** Whether the record still exists, unchanged, and belongs to the viewer or their current team. */
    static boolean visible(LimitEngine engine, Settings settings, UUID viewer, Placement placement) {
        LimitGroup group = settings.group(placement.group());
        return group != null && (engine.list(viewer, group, false).contains(placement)
                || engine.list(viewer, group, true).contains(placement));
    }

    static String count(int count, int cap) {
        return cap == LimitGroup.UNLIMITED ? String.valueOf(count) : count + "/" + cap;
    }

    private static boolean sameDimension(BlockKey a, BlockKey b) {
        return a.dimension().equals(b.dimension());
    }

    private static long distanceSquared(BlockKey a, BlockKey b) {
        long x = a.x() - b.x();
        long y = a.y() - b.y();
        long z = a.z() - b.z();
        return x * x + y * y + z * z;
    }
}
