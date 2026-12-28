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
    void windupTransitionsToImpactOrAborted() {
        assertEquals(StrikeCheck.Windup.WINDING, StrikeCheck.windupStage(99, 100, true));
        assertEquals(StrikeCheck.Windup.IMPACT, StrikeCheck.windupStage(100, 100, true));
        assertEquals(StrikeCheck.Windup.IMPACT, StrikeCheck.windupStage(102, 100, true));
        assertEquals(StrikeCheck.Windup.ABORTED, StrikeCheck.windupStage(99, 100, false));
        assertEquals(StrikeCheck.Windup.ABORTED, StrikeCheck.windupStage(100, 100, false));
    }

    @Test
    void landsAtImpactRequiresReachFrontAndSight() {
        assertTrue(StrikeCheck.landsAtImpact(true, true, true));
        assertFalse(StrikeCheck.landsAtImpact(false, true, true));
        assertFalse(StrikeCheck.landsAtImpact(true, false, true));
        assertFalse(StrikeCheck.landsAtImpact(true, true, false));
    }

    @Test
    void partingBeatMatchesTemperWithoutBlindPuff() {
        assertEquals(StrikeCheck.Parting.TEARY, StrikeCheck.partingStyle(false, true, 0.9));
        assertEquals(StrikeCheck.Parting.SNORT, StrikeCheck.partingStyle(true, true, 0.0));
        assertEquals(StrikeCheck.Parting.SNORT, StrikeCheck.partingStyle(true, false, 0.35));
        assertEquals(StrikeCheck.Parting.PURSED, StrikeCheck.partingStyle(true, false, 0.2));
    }
}
