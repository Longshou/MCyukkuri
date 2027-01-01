package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class FloodProgressTest {
    @Test void endsOnlyAfterNoGainForStallLimitAndResetsOnDistanceOrHeightGain() {
        var progress = new FloodProgress();
        assertTrue(progress.step(4.0, 64.0));
        for (int i = 0; i < FloodProgress.STALL_LIMIT - 1; i++) {
            assertFalse(progress.step(4.05, 64.0));
            assertFalse(progress.stalled());
        }
        // Horizontal gain resets the stall counter
        assertTrue(progress.step(4.5, 64.0));
        assertEquals(0, progress.stallTicks());
        // Climbing higher resets the stall counter
        for (int i = 0; i < 40; i++) progress.step(4.5, 64.0);
        assertTrue(progress.step(4.5, 65.0));
        assertEquals(0, progress.stallTicks());
        // Full stall ends flight
        for (int i = 0; i < FloodProgress.STALL_LIMIT; i++) progress.step(4.5, 65.0);
        assertTrue(progress.stalled());
    }

    @Test void refusedFloodHoldsAcrossShortStepsUntilMovedAwayOrExpired() {
        assertTrue(FloodProgress.refusalHolds(true, true, 0.0, 500, 400, 16));
        assertTrue(FloodProgress.refusalHolds(true, false, 9.0, 300, 400, 16));
        assertFalse(FloodProgress.refusalHolds(true, false, 9.0, 500, 400, 16));
        assertFalse(FloodProgress.refusalHolds(true, false, 16.0, 300, 400, 16));
        assertFalse(FloodProgress.refusalHolds(false, true, 0.0, 300, 400, 16));
    }
}
