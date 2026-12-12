package dev.utf28.corpunk.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The one property the client's volume gate leans on: a stamp is never lower than one handed out before it.
 */
class SnapshotOrderTest {

    @Test
    void everyStampIsGreaterThanTheOneBeforeIt() {
        int first = SnapshotOrder.next();
        int second = SnapshotOrder.next();
        assertTrue(second > first, "the client drops anything stamped below what it already holds");
    }
}
