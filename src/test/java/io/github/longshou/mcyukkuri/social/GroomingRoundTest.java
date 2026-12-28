package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroomingRoundTest {
    @Test void aForeignReactionBlocksStartButTheLicksOwnReactionRunsToContactAndCleans() {
        assertFalse(GroomingRound.mayRun(true, true, true));
        assertTrue(GroomingRound.mayRun(true, false, true));

        // JunkContact.start() immediately holds a relieved reaction for the 48-tick comfort_lick clip.
        float hygiene = 30;
        boolean hasReaction = false;
        boolean cleaned = false;
        long nextAt = 0;
        int length = 48;
        assertTrue(GroomingRound.mayRun(true, hasReaction, true));
        hasReaction = true;
        for (int elapsed = 1; elapsed <= length; elapsed++) {
            assertTrue(GroomingRound.mayRun(true, hasReaction, false), "canceled at tick " + elapsed);
            if (elapsed == length) {
                hygiene = Math.min(100, hygiene + GroomingRound.ROUND);
                nextAt = GroomingRound.nextAt(100 + elapsed);
                cleaned = true;
            }
        }
        assertTrue(cleaned);
        assertEquals(45f, hygiene);
        assertEquals(148 + GroomingRound.COOLDOWN, nextAt);
    }

    @Test void realInterruptionStopsARunningLick() {
        assertFalse(GroomingRound.mayRun(false, true, false));
        assertFalse(GroomingRound.mayRun(false, false, false));
    }

    @Test void companionAtSameCoatLineIsGroomableAndCaringPrefersIt() {
        assertEquals(0, GroomingRound.peerWant(70, 0, 0.8, 20), 1e-9);
        assertTrue(GroomingRound.peerWant(65, 0, 0.5, 0) > 0);
        // Both equally soiled: a caring, bonded body prioritizes licking its mate/young over itself.
        assertTrue(GroomingRound.peerWant(60, 0, 0.7, 20) > GroomingRound.selfWant(60, 0));
        // Mild worry lowers grooming wish instead of zeroing it.
        double calm = GroomingRound.peerWant(50, 0, 0.5, 10);
        double worried = GroomingRound.peerWant(50, 35, 0.5, 10);
        assertTrue(worried > 0 && worried < calm);
        assertTrue(GroomingRound.selfWant(50, 35) > 0 && GroomingRound.selfWant(50, 35) < GroomingRound.selfWant(50, 0));
    }
}
