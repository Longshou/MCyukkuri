package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StrikeCheckTest {
    @Test
    void inFrontFollowsMinecraftYawConvention() {
        // yaw 0 faces +Z
        assertTrue(StrikeCheck.inFront(0, 1, 0f));
        assertTrue(StrikeCheck.inFront(0.7, 0.7, 0f));
        assertFalse(StrikeCheck.inFront(0, -1, 0f));
        assertFalse(StrikeCheck.inFront(1, 0, 0f)); // exact side is outside the open front hemisphere

        // yaw 90 faces -X
        assertTrue(StrikeCheck.inFront(-1, 0, 90f));
        assertFalse(StrikeCheck.inFront(1, 0, 90f));

        // yaw -90 faces +X
        assertTrue(StrikeCheck.inFront(1, 0, -90f));
        assertFalse(StrikeCheck.inFront(-1, 0, -90f));

        // overlapping bodies always count as in front
        assertTrue(StrikeCheck.inFront(0, -0.1, 0f));
        assertTrue(StrikeCheck.inFront(-0.1, -0.1, 0f));
    }

    @Test
    void allowBlowRequiresReachFrontAndSightAndAllowsOneMissOnly() {
        assertEquals(StrikeCheck.Blow.SWING, StrikeCheck.allowBlow(true, true, true, 0));
        assertEquals(StrikeCheck.Blow.SWING, StrikeCheck.allowBlow(true, true, true, 1));

        // First miss/out-of-front recloses once; a repeated miss gives up instead of looping on empty air.
        assertEquals(StrikeCheck.Blow.RECLOSE, StrikeCheck.allowBlow(false, true, true, 0));
        assertEquals(StrikeCheck.Blow.RECLOSE, StrikeCheck.allowBlow(true, false, true, 0));
        assertEquals(StrikeCheck.Blow.RECLOSE, StrikeCheck.allowBlow(true, true, false, 0));
        assertEquals(StrikeCheck.Blow.GIVE_UP, StrikeCheck.allowBlow(false, true, true, 1));
        assertEquals(StrikeCheck.Blow.GIVE_UP, StrikeCheck.allowBlow(true, false, true, 1));
        assertEquals(StrikeCheck.Blow.GIVE_UP, StrikeCheck.allowBlow(true, true, false, 1));
    }

    @Test
    void givesUpOnSecondConsecutiveMissedSwing() {
        assertFalse(StrikeCheck.shouldGiveUpAfterMiss(0));
        assertFalse(StrikeCheck.shouldGiveUpAfterMiss(1));
        assertTrue(StrikeCheck.shouldGiveUpAfterMiss(2));
        assertTrue(StrikeCheck.shouldGiveUpAfterMiss(3));
    }

    @Test
    void partingBeatMatchesTemperWithoutBlindPuff() {
        assertEquals(StrikeCheck.Parting.TEARY, StrikeCheck.partingStyle(false, true, 0.9));
        assertEquals(StrikeCheck.Parting.SNORT, StrikeCheck.partingStyle(true, true, 0.0));
        assertEquals(StrikeCheck.Parting.SNORT, StrikeCheck.partingStyle(true, false, 0.35));
        assertEquals(StrikeCheck.Parting.PURSED, StrikeCheck.partingStyle(true, false, 0.2));
    }
}
