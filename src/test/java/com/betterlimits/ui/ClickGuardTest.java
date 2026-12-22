package com.betterlimits.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickGuardTest {
    private static final long OPENED = 100;
    private static final long READY = OPENED + ClickGuard.DELAY_TICKS;

    @Test
    void acceptsLeftAndRightPickupOnceArmed() {
        assertTrue(new ClickGuard(OPENED).accept(true, 0, READY));
        assertTrue(new ClickGuard(OPENED).accept(true, 1, READY));
    }

    @Test
    void rejectsClicksRightAfterOpening() {
        ClickGuard guard = new ClickGuard(OPENED);
        assertFalse(guard.accept(true, 0, OPENED));
        assertFalse(guard.accept(true, 0, READY - 1));
    }

    @Test
    void rejectsEverythingButPlainMouseClicks() {
        ClickGuard guard = new ClickGuard(OPENED);
        assertFalse(guard.accept(false, 0, READY));
        assertFalse(guard.accept(true, 2, READY));
        assertFalse(guard.accept(true, -1, READY));
        assertFalse(guard.accept(true, 40, READY));
    }

    @Test
    void rejectedClicksDoNotDelayTheNextOne() {
        ClickGuard guard = new ClickGuard(OPENED);
        guard.accept(false, 0, READY);
        assertTrue(guard.accept(true, 0, READY));
    }

    @Test
    void spacesAcceptedClicks() {
        ClickGuard guard = new ClickGuard(OPENED);
        assertTrue(guard.accept(true, 0, READY));
        assertFalse(guard.accept(true, 0, READY));
        assertFalse(guard.accept(true, 0, READY + ClickGuard.DELAY_TICKS - 1));
        assertTrue(guard.accept(true, 0, READY + ClickGuard.DELAY_TICKS));
    }

    @Test
    void staysClosedOnceSealed() {
        ClickGuard guard = new ClickGuard(OPENED);
        assertTrue(guard.accept(true, 0, READY));
        guard.seal();
        assertFalse(guard.accept(true, 0, READY + 1000));
    }
}
