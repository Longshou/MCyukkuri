package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class KinReunionTest {
    @Test void aCaregiverPresentWithinSixteenBlocksIsWithTheChild() {
        assertTrue(KinReunion.nearby(false, true, false), "seen within 16 blocks: with the child even outside the 8-block near band");
        assertTrue(KinReunion.nearby(true, false, false), "near in sight: with the child");
        assertTrue(KinReunion.nearby(false, false, true), "a post came between them a moment ago: still with the child");
        assertFalse(KinReunion.nearby(false, false, false), "neither near, present nor just seen: lost");
    }

    @Test void aHotTemperedMotherScoldsWhatSheFoundAndAGentleOneComfortsIt() {
        assertTrue(KinReunion.scolds(30, 80, 25, 40));
        assertFalse(KinReunion.scolds(85, 40, 60, 40));
        assertFalse(KinReunion.scolds(45, 60, 45, 100), "a child scared out of its wits is comforted first");
    }

    @Test void aChildThatSeesItsCaregiverIsNotLost() {
        assertFalse(KinReunion.lost(true, KinReunion.nearby(false, true, false), false, false, false, false, false),
                "present within 16 blocks: no lost cry");
        assertTrue(KinReunion.lost(true, false, false, false, false, false, false),
                "expecting a caregiver with none nearby: lost");
        assertFalse(KinReunion.lost(false, false, false, false, false, false, false), "no expectation: not lost");
        assertFalse(KinReunion.lost(true, false, true, false, false, false, false), "at home");
        assertFalse(KinReunion.lost(true, false, false, true, false, false, false), "tethered");
        assertFalse(KinReunion.lost(true, false, false, false, true, false, false), "practising flight");
        assertFalse(KinReunion.lost(true, false, false, false, false, true, false), "calmly out with its party");
        assertTrue(KinReunion.lost(true, false, false, false, false, true, true), "separated from its party: lost");
    }

    @Test void oneReunionBeatForADependentChildSeenCrying() {
        // The audit pair: lost last tick, caregiver now seen within 16 blocks -> not lost, and no kin_return (family_reunion plays instead).
        boolean lostLastTick = true;
        boolean nearbyNow = KinReunion.nearby(false, true, false);
        boolean lostNow = KinReunion.lost(true, nearbyNow, false, false, false, false, false);
        assertFalse(lostNow, "the caregiver is seen: the lost cry does not repeat");
        assertFalse(KinReunion.greetsReturn(false, false, false, lostLastTick),
                "the lost->found tick plays family_reunion, not joy.kin_return");

        // A child that was not lost last tick and sees the caregiver overdue: kin_return plays, no lost cry.
        assertTrue(KinReunion.greetsReturn(false, false, false, false));
        assertFalse(KinReunion.greetsReturn(false, false, false, true), "still lost: kin_return waits for the lost->found tick");
        assertFalse(KinReunion.greetsReturn(true, false, false, false), "grieving: no kin_return");
        assertTrue(KinReunion.greetsReturn(false, true, false, true), "adult unchanged");
        assertTrue(KinReunion.greetsReturn(false, false, true, true), "subadult unchanged");
        assertFalse(KinReunion.greetsReturn(true, true, false, false), "grieving adult unchanged");
    }
}
