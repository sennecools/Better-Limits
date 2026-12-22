package com.betterlimits.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PagesTest {
    @Test
    void emptyListHasOneEmptyPage() {
        assertEquals(new Pages(0, 1, 0, 0), Pages.of(0, 45, 3));
    }

    @Test
    void fullPageDoesNotSpillOver() {
        assertEquals(new Pages(0, 1, 0, 45), Pages.of(45, 45, 0));
    }

    @Test
    void lastPageHoldsTheRemainder() {
        assertEquals(new Pages(2, 3, 90, 91), Pages.of(91, 45, 2));
    }

    @Test
    void requestedPageIsClamped() {
        assertEquals(1, Pages.of(46, 45, 9).page());
        assertEquals(0, Pages.of(46, 45, -1).page());
    }
}
