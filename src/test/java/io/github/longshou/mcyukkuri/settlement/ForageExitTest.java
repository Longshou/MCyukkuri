package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ForageExitTest {
    @Test
    void latchesOnceOutsideDoorwayAndNeverReentersExitWalk() {
        assertTrue(ForageExit.needsExitWalk(false, false, true));
        assertFalse(ForageExit.leftHome(false, true));

        // Stepping clear of the entrance latches leftHome.
        assertTrue(ForageExit.leftHome(false, false));
        assertFalse(ForageExit.needsExitWalk(false, false, false));

        // Walking back across the doorway cell toward a meadow behind the hill does not reopen the exit walk.
        assertTrue(ForageExit.leftHome(true, true));
        assertFalse(ForageExit.needsExitWalk(false, true, true));

        // Communal hunts skip the household exit walk.
        assertFalse(ForageExit.needsExitWalk(true, false, true));
    }
}
