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

    @Test void stanceSeparatesLovingTornWaryAndBrokenContinuously() {
        assertEquals(Stance.LOVING, stance(85, dread(0, tie(85, 70))));
        double tornDread = dread(36, tie(85, 50));
        assertTrue(tornDread >= REFUGE_DREAD && tornDread < PLEAD_DREAD);
        assertEquals(Stance.TORN, stance(85, tornDread));
        assertTrue(torn(85, tornDread) > .7);
        assertEquals(Stance.WARY, stance(15, tornDread));
        assertEquals(Stance.BROKEN, stance(85, dread(75, tie(85, 30))));
        assertTrue(torn(85, .95) < torn(85, tornDread));
        assertEquals(0, torn(85, 0), 1e-9);
        assertTrue(pull(85, 0) > pull(85, .5) && pull(85, .5) > pull(85, 1));
    }

    @Test void ownerRetreatRadiusFollowsDreadNotStrangerThreshold() {
        assertEquals(0, retreatRadius(0), 1e-9);
        assertEquals(0, retreatRadius(REFUGE_DREAD - .01), 1e-9);
        assertTrue(retreatRadius(REFUGE_DREAD) >= 2.0);
        assertTrue(retreatRadius(.8) > retreatRadius(REFUGE_DREAD));
    }
}
