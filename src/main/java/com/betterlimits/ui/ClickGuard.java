package com.betterlimits.ui;

/** Decides which menu clicks may run an action. */
final class ClickGuard {
    static final int DELAY_TICKS = 4;

    private long readyAt;
    private boolean sealed;

    // Armed from the start so a double click cannot fall through into a menu that just opened.
    ClickGuard(long openedAt) {
        this.readyAt = openedAt + DELAY_TICKS;
    }

    boolean accept(boolean pickup, int button, long tick) {
        if (sealed || !pickup || button != 0 && button != 1 || tick < readyAt) {
            return false;
        }
        readyAt = tick + DELAY_TICKS;
        return true;
    }

    /** Rejects every further click, for a menu that is about to be left. */
    void seal() {
        sealed = true;
    }
}
