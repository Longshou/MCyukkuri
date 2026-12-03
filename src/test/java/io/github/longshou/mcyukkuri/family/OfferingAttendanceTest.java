package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Pure selection, hold, plea-timing and split-corridor rules for {@link OfferingAttendance}. */
class OfferingAttendanceTest {
    @Test void awakeFreeKinBeginAndHoldWhileAsleepCarriedOrBracingStayPut() {
        assertTrue(OfferingAttendance.Rules.canBegin(false, true, false, false));
        assertFalse(OfferingAttendance.Rules.canBegin(true, true, false, false));   // sleeping
        assertFalse(OfferingAttendance.Rules.canBegin(false, false, false, false)); // carried, mouth/hat passenger, in water, operated
        assertFalse(OfferingAttendance.Rules.canBegin(false, true, true, false));   // bracing for carrier Grab
        assertFalse(OfferingAttendance.Rules.canBegin(false, true, false, true));   // busy (brood/labor/birth/carrying/offering/dying)

        assertTrue(OfferingAttendance.Rules.canHold(false, true, false, false));
        assertFalse(OfferingAttendance.Rules.canHold(true, true, false, false));
        assertFalse(OfferingAttendance.Rules.canHold(false, false, false, false));
        assertFalse(OfferingAttendance.Rules.canHold(false, true, true, false));
        assertFalse(OfferingAttendance.Rules.canHold(false, true, false, true));
    }

    @Test void gaveUpOfferNeverReentersAndCarrierAwaitedNonRecipientStaysPut() {
        assertTrue(OfferingAttendance.Rules.eligibleOffer(false, false, false));
        assertFalse(OfferingAttendance.Rules.eligibleOffer(true, false, false));
        assertFalse(OfferingAttendance.Rules.eligibleOffer(true, true, false));
        assertFalse(OfferingAttendance.Rules.eligibleOffer(false, false, true));
        assertTrue(OfferingAttendance.Rules.eligibleOffer(false, true, true));
    }

    @Test void kinTieAndPullRangeTreatChildAndMateWithoutStageExclusion() {
        assertEquals(1.0, OfferingAttendance.Rules.kinTie(true, false), 1e-6);
        assertEquals(0.85, OfferingAttendance.Rules.kinTie(false, true), 1e-6);
        assertEquals(0.0, OfferingAttendance.Rules.kinTie(false, false), 1e-6);

        assertTrue(OfferingAttendance.Rules.inRange(true, 4.0, 12.0));
        assertFalse(OfferingAttendance.Rules.inRange(false, 2.0, 6.0));
        assertFalse(OfferingAttendance.Rules.inRange(true, 12.5, 12.0));
    }

    @Test void candidatePickPrefersRecipientThenStrongerPullThenCloserParent() {
        assertTrue(OfferingAttendance.Rules.prefers(true, 1.0, 25.0, false, 1.0, 1.0));
        assertFalse(OfferingAttendance.Rules.prefers(false, 1.0, 1.0, true, 1.0, 25.0));
        assertTrue(OfferingAttendance.Rules.prefers(false, 0.80, 9.0, false, 0.72, 4.0));
        assertTrue(OfferingAttendance.Rules.prefers(false, 0.75, 3.0, false, 0.75, 5.0));
        assertFalse(OfferingAttendance.Rules.prefers(false, 0.75, 5.0, false, 0.75, 3.0));
    }

    @Test void devotedClosenessRuleLetsCloseBabyPleadEarlierThanFartherKin() {
        assertFalse(OfferingAttendance.Rules.devoted(0.69));
        assertTrue(OfferingAttendance.Rules.devoted(0.70));

        // A close devoted baby (~1.55 blocks from parent) gets an earlier plea tick than a farther witness (~2.4 blocks).
        int closeBabyDelay = OfferingAttendance.Rules.pleaDelay(1.55);
        int fartherKinDelay = OfferingAttendance.Rules.pleaDelay(2.40);
        assertEquals(23, closeBabyDelay);
        assertEquals(27, fartherKinDelay);
        assertTrue(closeBabyDelay < fartherKinDelay);
        assertEquals(35, OfferingAttendance.Rules.pleaDelay(10.0));
    }

    @Test void splitCorridorAndLateralCleaveClearanceRemainOpen() {
        // Parent at origin facing +Z (fwd = (0, 1), right = (-1, 0)), recipient 2.0 blocks ahead -> corrLen = 2.5.
        assertFalse(OfferingAttendance.Rules.clearForSplit(0.0, 1.2, 0, 1, -1, 0, 2.5));  // front corridor
        assertFalse(OfferingAttendance.Rules.clearForSplit(0.8, 0.0, 0, 1, -1, 0, 2.5));  // right split half
        assertFalse(OfferingAttendance.Rules.clearForSplit(-0.8, 0.0, 0, 1, -1, 0, 2.5)); // left split half
        assertTrue(OfferingAttendance.Rules.clearForSplit(1.4, -1.0, 0, 1, -1, 0, 2.5));  // rear-side ring slot
        assertTrue(OfferingAttendance.Rules.clearForSplit(-1.5, 1.2, 0, 1, -1, 0, 2.5));  // outside front corridor
    }
}
