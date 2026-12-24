package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NewGroundTest {
    /** The middle at the origin, the home 24 blocks east of it. */
    private static boolean housed(double x, double z) { return NewGround.holds(x, z, 0, 0, 24, 0); }

    @Test void besideTheWayItIsNoWiderThanAtItsEnds() {
        assertTrue(housed(12, 0));
        assertTrue(housed(12, 8));
        assertFalse(housed(12, 8.1));
        assertFalse(housed(12, -8.1));
    }

    @Test void itEndsEightBlocksBehindTheHomeAndBehindTheMiddle() {
        assertTrue(housed(32, 0));
        assertFalse(housed(32.1, 0));
        assertFalse(housed(30, 6), "round the home, not square");
        assertTrue(housed(-8, 0));
        assertFalse(housed(-8.1, 0));
    }

    @Test void withoutAHomeItIsTheGroundRoundTheMiddle() {
        assertTrue(NewGround.holds(0, 8, 0, 0, 0, 0));
        assertFalse(NewGround.holds(6, 6, 0, 0, 0, 0));
        assertFalse(NewGround.holds(12, 0, 0, 0, 0, 0));
    }
}
