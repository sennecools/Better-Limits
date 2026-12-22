package com.betterlimits.core;

/** A block position in a dimension, such as {@code minecraft:overworld}. */
public record BlockKey(String dimension, int x, int y, int z) {
    public int chunkX() {
        return x >> 4;
    }

    public int chunkZ() {
        return z >> 4;
    }
}
