package io.github.longshou.mcyukkuri.predator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PredatorNeedsTest {
    @Test void hungerIsTheScaleNestPressureIsComparedOn() {
        assertEquals(70, PredatorNeeds.hunger(30));
        assertEquals(0, PredatorNeeds.hunger(130));
    }

    @Test void remainsAtHandAndNearPreyBeatSameHungerFarPrey() {
        assertTrue(PredatorNeeds.carrion(40, false) > PredatorNeeds.farPrey(40));
        assertTrue(PredatorNeeds.nearPrey(40) > PredatorNeeds.farPrey(40));
        assertTrue(PredatorNeeds.carrion(40, true) > PredatorNeeds.carrion(40, false));
    }

    @Test void homePullGrowsWithDarknessAndTiredness() {
        assertEquals(100, PredatorNeeds.homePull(true, false, 90));
        assertTrue(PredatorNeeds.homePull(false, true, 90) > PredatorNeeds.homePull(false, false, 90));
        assertTrue(PredatorNeeds.homePull(false, false, 10) > PredatorNeeds.homePull(false, false, 34));
    }

    @Test void theIdleFlightNotJustDoneIsStronger() {
        assertTrue(PredatorNeeds.perch(true) > PredatorNeeds.patrol(false));
        assertTrue(PredatorNeeds.patrol(true) > PredatorNeeds.perch(false));
    }
}
