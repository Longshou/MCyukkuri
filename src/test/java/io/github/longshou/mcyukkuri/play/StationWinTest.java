package io.github.longshou.mcyukkuri.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StationWinTest {
    @Test
    void windowCoversGloatAndWalk() {
        long until = StationWin.until(1000, 30);
        assertEquals(1000 + 30 + StationWin.CARRY_AFTER_GLOAT, until);
        assertTrue(StationWin.carries(1000, until, true, true, false));
        assertTrue(StationWin.carries(until, until, true, true, false));
    }

    @Test
    void expiresAfterWindow() {
        assertFalse(StationWin.carries(StationWin.until(0, 30) + 1, StationWin.until(0, 30), true, true, false));
    }

    @Test
    void lostWhenGoneUnwantedOrGivenUp() {
        long until = StationWin.until(0, 30);
        assertFalse(StationWin.carries(10, until, false, true, false));
        assertFalse(StationWin.carries(10, until, true, false, false));
        assertFalse(StationWin.carries(10, until, true, true, true));
    }
}
