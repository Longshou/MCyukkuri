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
    }

    @Test void theLoudAskEarlyAndOftenTheTimidLateAndSeldom() {
        var loud = new Temperament(40, 20, 85, 50, 20);
        var shy = new Temperament(60, 70, 15, 50, 80);
        assertTrue(WrapStrain.askAt(loud) < WrapStrain.askAt(shy));
        assertTrue(WrapStrain.askEvery(loud) < WrapStrain.askEvery(shy));
        assertTrue(WrapStrain.askAt(loud) >= 40 && WrapStrain.askAt(shy) <= 85);
    }
}
