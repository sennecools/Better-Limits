package com.betterlimits.ui;

/** One page of a list: entries {@code from} (inclusive) to {@code to} (exclusive). */
record Pages(int page, int count, int from, int to) {
    static Pages of(int size, int perPage, int requested) {
        int count = Math.max(1, Math.ceilDiv(size, perPage));
        int page = Math.clamp(requested, 0, count - 1);
        int from = page * perPage;
        return new Pages(page, count, from, Math.min(size, from + perPage));
    }
}
