package com.betterlimits.core;

/** Looks at the real world without ever loading a chunk. */
@FunctionalInterface
public interface BlockProbe {
    enum State { PRESENT, GONE, UNLOADED }

    State probe(BlockKey pos, LimitGroup group);
}
