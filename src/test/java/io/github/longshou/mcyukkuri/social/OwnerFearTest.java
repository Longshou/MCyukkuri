package io.github.longshou.mcyukkuri.social;

import static io.github.longshou.mcyukkuri.social.OwnerFear.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class OwnerFearTest {
    @Test void tieRisesWithAttachmentAndObedience() {
        assertEquals(0, tie(20, 20), 1e-9);
        assertEquals(1, tie(80, 90), 1e-9);
        assertTrue(tie(80, 20) > tie(50, 20));
        assertTrue(tie(50, 90) > tie(50, 50));
    }

    @Test void dreadIsContinuousAndSoftenedByTheTie() {
        assertEquals(0, dread(12, 0), 1e-9);
        assertEquals(1, dread(60, 0), 1e-9);
        double last = -1;
        for (int fear = 0; fear <= 100; fear++) {
            double now = dread(fear, .5);
            assertTrue(now >= last, "dread must not fall as fear rises");
            last = now;
        }
        assertTrue(dread(40, 1) < dread(40, 0), "a bound pet dreads the same fear less");
    }

    /** The old fixed refuge limit was fear 25: an unbound pet keeps it, a bound one looks to a mildly feared keeper a little longer. */
    @Test void refugeIntervalMatchesTheOldLimitAndShiftsWithTheBond() {
        assertTrue(dread(25, 0) < REFUGE_DREAD);
        assertTrue(dread(28, 0) >= REFUGE_DREAD);
        assertTrue(dread(28, 1) < REFUGE_DREAD);
        assertTrue(dread(45, 1) >= REFUGE_DREAD);
    }

    @Test void tiersAreOrdered() {
        assertTrue(SHRINK_DREAD < REFUGE_DREAD && REFUGE_DREAD < PLEAD_DREAD);
        assertTrue(dread(10, 0) < SHRINK_DREAD);
        assertTrue(dread(20, 0) >= SHRINK_DREAD);
        assertTrue(dread(60, 1) >= PLEAD_DREAD);
    }
}
