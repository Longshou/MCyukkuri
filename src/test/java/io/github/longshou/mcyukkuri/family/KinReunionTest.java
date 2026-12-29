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

    @Test void childLostGraceLastsTwoToFiveSecondsByCharacter() {
        int clingy = KinReunion.childLostGrace(100, 0, 0);
        int calm = KinReunion.childLostGrace(0, 100, 100);
        assertEquals(40, clingy);
        assertEquals(100, calm);
        assertTrue(clingy < KinReunion.childLostGrace(50, 50, 50));
        assertTrue(KinReunion.childLostGrace(50, 50, 50) < calm);
    }

    @Test void reunionReliefGrowsWithTimeDistanceDangerAndAttachment() {
        float brief = KinReunion.reunionRelief(20, 3, false, 60);
        float shortStray = KinReunion.reunionRelief(200, 8, false, 60);
        float longSearch = KinReunion.reunionRelief(900, 20, false, 60);
        float dangerous = KinReunion.reunionRelief(300, 12, true, 60);
        float detachedLong = KinReunion.reunionRelief(900, 20, false, 10);
        float clingyLong = KinReunion.reunionRelief(900, 20, false, 95);

        assertFalse(KinReunion.tearyReunion(brief), "a one-second separation is a glad look, not tears");
        assertFalse(KinReunion.tearyReunion(shortStray), "a brief stray is a glad look, not tears");
        assertFalse(KinReunion.tearyReunion(KinReunion.reunionRelief(440, 17, false, 92)),
                "a 22-second parting stays dry even for a clingy parent");
        assertFalse(KinReunion.tearyReunion(KinReunion.reunionRelief(100, 6, true, 92)),
                "a 5-second rain parting stays dry until exposure lengthens");
        assertTrue(KinReunion.tearyReunion(longSearch), "a long search ends in tears");
        assertTrue(KinReunion.tearyReunion(dangerous), "danger deepens a medium search into tears");
        assertTrue(brief < shortStray && shortStray < longSearch);
        assertTrue(detachedLong < clingyLong);
        assertTrue(KinReunion.reunionRelief(300, 6, false, 60) < KinReunion.reunionRelief(300, 24, false, 60));
        assertTrue(KinReunion.reunionRelief(300, 6, false, 60) < KinReunion.reunionRelief(300, 6, true, 60));
    }

    @Test void lostChildProgressesThroughPlayNoticeCryOrBraveHome() {
        int grace = 60;
        assertEquals(KinReunion.ChildLostStage.PLAY, KinReunion.childLostStage(0, grace, 50, 50, 50, false));
        assertEquals(KinReunion.ChildLostStage.PLAY, KinReunion.childLostStage(20, grace, 50, 50, 50, false));
        assertEquals(KinReunion.ChildLostStage.NOTICE, KinReunion.childLostStage(30, grace, 50, 50, 50, false));
        assertEquals(KinReunion.ChildLostStage.CRY, KinReunion.childLostStage(60, grace, 80, 20, 20, false));
        assertEquals(KinReunion.ChildLostStage.BRAVE_HOME, KinReunion.childLostStage(60, grace, 20, 80, 75, false));
        // Babies always cry rather than setting out alone even when bold.
        assertEquals(KinReunion.ChildLostStage.CRY, KinReunion.childLostStage(60, grace, 0, 100, 100, true));
    }

    @Test void sleepPausesLostStateAndPreservesMainCeilings() {
        assertEquals(KinReunion.LostAction.PAUSE, KinReunion.lostAction(true, false));
        assertEquals(KinReunion.LostAction.EVALUATE, KinReunion.lostAction(true, true));
        assertEquals(KinReunion.LostAction.CLEAR, KinReunion.lostAction(false, false));
        assertEquals(KinReunion.LostAction.CLEAR, KinReunion.lostAction(false, true));

        // Main's lost-parent ceiling stays [60, 100] and separate-nest stays [20, 70].
        assertEquals(100f, KinReunion.lostParentCeiling(0), 1e-4);
        assertEquals(80f, KinReunion.lostParentCeiling(50), 1e-4);
        assertEquals(60f, KinReunion.lostParentCeiling(100), 1e-4);
        assertEquals(70f, KinReunion.separateNestCeiling(0), 1e-4);
        assertEquals(20f, KinReunion.separateNestCeiling(100), 1e-4);
    }

    @Test void sleepingChildKeepsCountingRealAbsenceOnlyWhenAlreadyLost() {
        assertEquals(0, KinReunion.advanceLostWhileAsleep(false, 0));
        assertEquals(40, KinReunion.advanceLostWhileAsleep(false, 40));
        assertEquals(120, KinReunion.advanceLostWhileAsleep(true, 100));
        assertEquals(1_000_000, KinReunion.advanceLostWhileAsleep(true, 999_990));
    }

    @Test void realReunionRequiresAbsenceTimeDistanceAndNotHiding() {
        assertFalse(KinReunion.isRealReunion(900, 20, true, true), "never call reunion while hiding");
        assertFalse(KinReunion.isRealReunion(120, 4, false, false), "brief step aside is not a reunion");
        assertFalse(KinReunion.isRealReunion(500, 4, false, false), "nearby wait is not a reunion");
        assertFalse(KinReunion.isRealReunion(120, 15, false, false), "quick dash out is not a reunion");
        assertTrue(KinReunion.isRealReunion(450, 12, false, false), "long distant parting counts");
        assertTrue(KinReunion.isRealReunion(320, 9, true, false), "shorter parting under danger counts");
    }

    @Test void shortReunionYieldsWhenEitherSideWarrantsTears() {
        assertEquals("reunion_brief", KinReunion.reunionEvent(false, false));
        assertEquals("reunion_relief", KinReunion.reunionEvent(true, false));
        assertEquals("reunion_relief", KinReunion.reunionEvent(false, true));
        assertEquals("reunion_relief", KinReunion.reunionEvent(true, true));
    }
}
