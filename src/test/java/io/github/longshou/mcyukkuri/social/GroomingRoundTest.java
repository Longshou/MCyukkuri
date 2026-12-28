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

    @Test void companionAtSameCoatLineIsGroomableAndFadesWithWorry() {
        assertEquals(0, GroomingRound.peerWant(70, 0, 50, 50, 0.8, 20), 1e-9);
        assertTrue(GroomingRound.peerWant(65, 0, 50, 50, 0.5, 0) > 0);
        // Both equally soiled: a caring, bonded body prioritizes licking its mate/young over itself.
        assertTrue(GroomingRound.peerWant(60, 0, 50, 50, 0.7, 20) > GroomingRound.selfWant(60, 0, 50, 50));
        // Mild worry lowers grooming wish; past the 35..55 boldness/control limit it fades to 0.
        double calm = GroomingRound.peerWant(50, 0, 50, 50, 0.5, 10);
        double worried = GroomingRound.peerWant(50, 35, 50, 50, 0.5, 10);
        assertTrue(worried > 0 && worried < calm);
        assertTrue(GroomingRound.selfWant(50, 35, 50, 50) > 0 && GroomingRound.selfWant(50, 35, 50, 50) < GroomingRound.selfWant(50, 0, 50, 50));
        assertEquals(0, GroomingRound.peerWant(50, 45, 50, 50, 0.8, 20), 1e-9);
        assertEquals(0, GroomingRound.selfWant(50, 45, 50, 50), 1e-9);
        assertTrue(GroomingRound.peerWant(50, 50, 100, 100, 0.8, 20) > 0);
        assertEquals(0, GroomingRound.peerWant(50, 55, 100, 100, 0.8, 20), 1e-9);
    }
}
