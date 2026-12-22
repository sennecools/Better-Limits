package com.betterlimits.mc;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThrottleTest {
    private static final UUID ALICE = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);

    private final Throttle throttle = new Throttle(40);

    @Test
    void refusesUntilTheIntervalHasPassed() {
        assertTrue(throttle.tryAcquire(ALICE, 100));
        assertFalse(throttle.tryAcquire(ALICE, 139));
        assertTrue(throttle.tryAcquire(ALICE, 140));
    }

    @Test
    void aRefusalDoesNotExtendTheInterval() {
        throttle.tryAcquire(ALICE, 0);
        throttle.tryAcquire(ALICE, 39);
        assertTrue(throttle.tryAcquire(ALICE, 40));
    }

    @Test
    void playersAreIndependentAndForgettable() {
        throttle.mark(ALICE, 0);
        assertTrue(throttle.recent(ALICE, 1));
        assertFalse(throttle.recent(BOB, 1));
        throttle.forget(ALICE);
        assertFalse(throttle.recent(ALICE, 1));
    }
}
