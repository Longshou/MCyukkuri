package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.WaitMath.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class WaitMathTest {
    @Test void patienceIsAnIntervalMovedBySelfControl() {
        assertEquals(900, patience(0, false));
        assertEquals(3900, patience(100, false));
        assertTrue(patience(40, false) < patience(70, false), "the self-controlled wait longer");
        // out-of-range scores stay inside the interval
        assertEquals(900, patience(-5, false));
        assertEquals(3900, patience(250, false));
    }

    @Test void aColdOrderShortensTheWaitButNotBelowItsOwnInterval() {
        assertEquals((int) (patience(40, false) * .6), patience(40, true));
        assertTrue(patience(100, true) > patience(0, false), "a patient child told coldly still waits longer than an impatient one told warmly");
    }

    @Test void itWaitsQuietlyThenHoldsTheSpotCallingThenLetsGo() {
        int p = patience(40, false);
        assertTrue(waiting(0, p));
        assertTrue(waiting(p, p));
        assertFalse(waiting(p + 1, p), "past its patience it is a lost young again (it cries)");
        assertTrue(holding(p + 1, p), "but it still holds the spot for as long again");
        assertTrue(holding(hold(p), p));
        assertFalse(holding(hold(p) + 1, p), "then the memory goes and the young is as before");
        assertEquals(2 * p, hold(p));
    }
}
