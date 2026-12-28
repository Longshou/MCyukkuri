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
}
