package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

class WrapStrainTest {
    private static int ticksToStick(float bowel, double constitution) {
        var strain = new WrapStrain();
        int ticks = 0;
        while (!strain.stuck() && ticks < 200_000) { strain.wrapped(bowel, constitution, 20); ticks += 20; }
        return ticks;
    }

    @Test void aboutADayShiftedByFullnessAndConstitution() {
        assertEquals(WrapStrain.DAY, ticksToStick(50, 1), 40);
        assertTrue(ticksToStick(90, 1) < ticksToStick(30, 1));
        assertTrue(ticksToStick(50, 1.3) > ticksToStick(50, .8));
        assertEquals(200_000, ticksToStick(5, 1), "nothing to hold, nothing to get stuck");
    }

    @Test void itTopsOutAndRunsBackDownOnceOpen() {
        var strain = new WrapStrain();
        for (int i = 0; i < 100_000; i++) strain.wrapped(100, 1, 20);
        assertEquals(1, strain.swelling(), 1e-6);
        strain.open(2000);
        assertTrue(strain.stuck(), "only the stool leaving the body ends it");
        assertEquals(0, strain.swelling(), 1e-6);
        strain.released();
        assertFalse(strain.stuck());
        assertEquals(0, strain.strain(), 1e-6);
    }

    @Test void releaseAndNewWrapEndStrainAndLoadChecksFinite() {
        var strain = new WrapStrain();
        for (int i = 0; i < 100_000; i++) strain.wrapped(90, 1, 20);
        assertTrue(strain.stuck());
        assertEquals(1, strain.swelling(), 1e-6);
        // Released: both stuck and strain end so rewrapping cannot instantly re-constipate and no bulge lingers.
        strain.released();
        assertFalse(strain.stuck());
        assertEquals(0, strain.strain(), 1e-6);
        assertEquals(0, strain.swelling(), 1e-6);
        strain.wrapped(90, 1, 20);
        assertFalse(strain.stuck(), "rewrapping right after relief must not stick immediately");

        // Fresh wrap starts at nothing even if strain had built up earlier.
        strain.load(1.6f, true);
        strain.beginWrap();
        assertFalse(strain.stuck());
        assertEquals(0, strain.strain(), 1e-6);

        // Corrupt non-finite saved values reset cleanly; finite values clamp to 0..2.
        strain.load(Float.NaN, true);
        assertEquals(0, strain.strain(), 1e-6);
        assertFalse(strain.stuck());
        strain.load(Float.POSITIVE_INFINITY, true);
        assertEquals(0, strain.strain(), 1e-6);
        assertFalse(strain.stuck());
        strain.load(5.0f, true);
        assertEquals(2.0f, strain.strain(), 1e-6);
        assertTrue(strain.stuck());
        strain.load(-1.0f, false);
        assertEquals(0, strain.strain(), 1e-6);
    }

    @Test void letGoWaitsWhileWrappedOrCaregiverActive() {
        assertFalse(WrapStrain.mayLetGo(true, true, false, false, true), "wrapped cannot let go");
        assertFalse(WrapStrain.mayLetGo(false, true, false, true, true), "active caregiver owns release");
        assertFalse(WrapStrain.mayLetGo(false, true, true, false, true), "dry constipation still blocks release");
        assertFalse(WrapStrain.mayLetGo(false, true, false, false, false), "must be able to release here");
        assertFalse(WrapStrain.mayLetGo(false, false, false, false, true), "not stuck");
        assertTrue(WrapStrain.mayLetGo(false, true, false, false, true), "unattended unwrapped stuck body lets go");
    }

    @Test void assistCountsBladderAndRewrapCoolsWhenReasonRemains() {
        assertTrue(WrapStrain.canAssist(50, 0, false), "stool alone");
        assertTrue(WrapStrain.canAssist(0, 45, false), "bladder alone");
        assertTrue(WrapStrain.canAssist(0, 45, true), "constipated body can still pee");
        assertFalse(WrapStrain.canAssist(50, 10, true), "dry-constipated stool with low urine");
        assertFalse(WrapStrain.canAssist(5, 39, false), "neither bowel nor bladder ready");

        assertFalse(WrapStrain.coolAfterRewrap(0, false), "reason cleared after care");
        assertTrue(WrapStrain.coolAfterRewrap(0, true), "uncleared urge cools down instead of looping");
        assertTrue(WrapStrain.coolAfterRewrap(1, false), "soil left behind cools down instead of looping");
    }

    @Test void theLoudAskEarlyAndOftenTheTimidLateAndSeldom() {
        var loud = new Temperament(40, 20, 85, 50, 20);
        var shy = new Temperament(60, 70, 15, 50, 80);
        assertTrue(WrapStrain.askAt(loud) < WrapStrain.askAt(shy));
        assertTrue(WrapStrain.askEvery(loud) < WrapStrain.askEvery(shy));
        assertTrue(WrapStrain.askEvery(loud, true) < WrapStrain.askEvery(loud, false), "constipated calls more often");
        assertTrue(WrapStrain.askEvery(shy, true) < WrapStrain.askEvery(shy, false));
        assertTrue(WrapStrain.askEvery(loud, true) >= 100, "never every second");
        assertTrue(WrapStrain.petToiletRepeatDelay(loud, true) < WrapStrain.petToiletRepeatDelay(loud, false));
        assertTrue(WrapStrain.petToiletRepeatDelay(loud, true) < WrapStrain.petToiletRepeatDelay(shy, true));
        assertTrue(WrapStrain.petToiletRepeatDelay(loud, true) > 1200, "never spams inside request lifetime");
        assertTrue(WrapStrain.callVolume(loud, false) > WrapStrain.callVolume(shy, false));
        assertTrue(WrapStrain.callVolume(shy, true) > WrapStrain.callVolume(shy, false));
        assertTrue(WrapStrain.askAt(loud) >= 40 && WrapStrain.askAt(shy) <= 85);

        // Unanswered pleas stretch smoothly up to the cap, resetting identically at 0.
        assertEquals(WrapStrain.askEvery(loud, true), WrapStrain.askEvery(loud, true, 0));
        assertTrue(WrapStrain.askEvery(loud, true, 2) > WrapStrain.askEvery(loud, true, 0));
        assertTrue(WrapStrain.askEvery(shy, true, 6) > WrapStrain.askEvery(shy, true, 2));
        assertTrue(WrapStrain.askEvery(shy, true, 20) <= 2400);
        assertTrue(WrapStrain.askEvery(shy, false, 20) <= 3600);
    }
}
