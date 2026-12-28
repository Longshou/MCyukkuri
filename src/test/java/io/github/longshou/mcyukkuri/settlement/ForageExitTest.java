package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ForageExitTest {
    @Test
    void latchesOnceOutsideDoorwayAndResetsWhenBackInsideShelter() {
        assertTrue(ForageExit.needsExitWalk(false, false, true));
        assertFalse(ForageExit.leftHome(false, false, true));

        // Stepping clear of the entrance latches leftHome.
        assertTrue(ForageExit.leftHome(false, false, false));
        assertFalse(ForageExit.needsExitWalk(false, false, false));

        // Walking back across the doorway cell toward a meadow behind the hill does not reopen the exit walk.
        assertTrue(ForageExit.leftHome(true, false, true));
        assertFalse(ForageExit.needsExitWalk(false, true, true));

        // Being put back inside the shelter interior clears the latch so the resumed trip exits properly.
        assertFalse(ForageExit.leftHome(true, true, true));

        // Communal hunts skip the household exit walk.
        assertFalse(ForageExit.needsExitWalk(true, false, true));
    }
}
