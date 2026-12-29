package io.github.longshou.mcyukkuri.status;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ThunderFearTest {
    @Test void neverHeardOrReloadedIsNeverFrightened() {
        assertFalse(ThunderFear.active(1000, Long.MIN_VALUE / 2, true, 20));
        assertFalse(ThunderFear.active(1000, Long.MIN_VALUE, true, 20));
        assertFalse(ThunderFear.active(500, 600, true, 20));
    }

    @Test void timidHoldsLongerThanBoldAndBothCloseWhenStormPasses() {
        int boldHold = ThunderFear.clapHold(80);
        int midHold = ThunderFear.clapHold(50);
        int timidHold = ThunderFear.clapHold(20);
        assertTrue(boldHold < midHold && midHold < timidHold);
        assertEquals(80, boldHold);
        assertEquals(200, timidHold);

        long clap = 340;
        // At 150 ticks after clap with storm cleared: bold (clapHold=90) is calm, timid (clapHold=200) still hides.
        assertFalse(ThunderFear.active(clap + 150, clap, false, 75));
        assertTrue(ThunderFear.active(clap + 150, clap, false, 20));
        // Once timid's hold elapses with storm cleared, it closes too.
        assertFalse(ThunderFear.active(clap + timidHold, clap, false, 20));
    }

    @Test void endlessStormStillCapsByBoldness() {
        long clap = 100;
        int boldCap = ThunderFear.stormCap(80);
        int timidCap = ThunderFear.stormCap(20);
        assertTrue(boldCap < timidCap);
        assertTrue(ThunderFear.active(clap + boldCap - 1, clap, true, 80));
        assertFalse(ThunderFear.active(clap + boldCap, clap, true, 80));
        assertTrue(ThunderFear.active(clap + timidCap - 1, clap, true, 20));
        assertFalse(ThunderFear.active(clap + timidCap, clap, true, 20));
    }

    @Test void ashoreNeedAndPresentationScaleWithBoldness() {
        assertEquals(60.0, ThunderFear.ashoreNeed(60, 20), 1e-6);
        assertTrue(ThunderFear.ashoreNeed(60, 50) > 30.0);
        assertTrue(ThunderFear.ashoreNeed(60, 80) < 30.0);

        assertEquals("horrified", ThunderFear.hideFace(20));
        assertEquals("thunder", ThunderFear.hideLine(20));
        assertEquals("teary", ThunderFear.hideFace(50));
        assertEquals("thunder", ThunderFear.hideLine(50));
        assertEquals("surprise", ThunderFear.hideFace(75));
        assertEquals("thunder", ThunderFear.hideLine(75));

        assertEquals("closed_smile", ThunderFear.calmFace(20));
        assertEquals("closed_smile", ThunderFear.calmFace(50));
        assertEquals("happy", ThunderFear.calmFace(75));
    }

    @Test void ambientStormGateHabituationMufflingAndParentSeeking() {
        assertTrue(ThunderFear.stormActive(true, true, 0.7f));
        assertFalse(ThunderFear.stormActive(false, true, 1.0f), "dry weather never claps");
        assertFalse(ThunderFear.stormActive(true, false, 1.0f), "plain rain never claps");
        assertFalse(ThunderFear.stormActive(true, true, 0.2f), "cloud-free storm buildup/rest never claps");

        int lo = ThunderFear.nextClapInterval(0.0), hi = ThunderFear.nextClapInterval(1.0);
        assertTrue(lo >= 280 && hi <= 640 && lo < hi);

        float openTimidYoung1 = ThunderFear.clapLoudness(20, 96, 20, true, 1, false);
        float openTimidYoung4 = ThunderFear.clapLoudness(20, 96, 20, true, 4, false);
        float muffledTimidYoung1 = ThunderFear.clapLoudness(20, 96, 20, true, 1, true);
        float boldAdult1 = ThunderFear.clapLoudness(20, 96, 80, false, 1, false);
        float boldAdult6 = ThunderFear.clapLoudness(20, 96, 80, false, 6, false);
        float farAdult1 = ThunderFear.clapLoudness(80, 96, 50, false, 1, false);
        assertTrue(openTimidYoung1 > openTimidYoung4, "repeated claps wear off");
        assertTrue(openTimidYoung1 > muffledTimidYoung1, "indoor walls muffle thunder");
        assertTrue(openTimidYoung1 > boldAdult1, "timid young scare harder than bold adults");
        assertTrue(boldAdult1 > boldAdult6, "adult habituates across claps");
        assertTrue(boldAdult6 >= 0.05f && ThunderFear.habituation(20, false) == 0.20);
        assertTrue(ThunderFear.habituation(20, true) == 0.45);
        assertTrue(farAdult1 < ThunderFear.clapLoudness(10, 96, 50, false, 1, false), "closer claps are louder");

        assertTrue(ThunderFear.seeksParent(openTimidYoung1, 20, true));
        assertFalse(ThunderFear.seeksParent(openTimidYoung1, 20, false), "adults do not seek parents");
        assertFalse(ThunderFear.seeksParent(openTimidYoung1, 80, true), "bold young hold steady");
        assertFalse(ThunderFear.seeksParent(0.30f, 20, true), "weak/habituated clap does not send young running");
    }
}
