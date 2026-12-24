package io.github.longshou.mcyukkuri.predator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.life.NeedDesire;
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
        assertEquals(100, PredatorNeeds.homePull(true, false, false, 90, 0));
        assertTrue(PredatorNeeds.homePull(false, true, false, 90, 0) > PredatorNeeds.homePull(false, false, false, 34, 0));
        assertTrue(PredatorNeeds.homePull(false, false, false, 10, 0) > PredatorNeeds.homePull(false, false, false, 34, 0));
    }

    @Test void aRestedOneIsDrawnHomeByDayOnlyFromBeyondItsRange() {
        assertEquals(0, PredatorNeeds.homePull(false, false, false, 90, 0));
        double stray = NeedDesire.homeward(60);
        assertEquals(stray, PredatorNeeds.homePull(false, false, false, 90, stray));
        assertTrue(stray > PredatorNeeds.perch(true) && stray > PredatorNeeds.patrol(true));
    }

    @Test void theFedOneFliesHomeAndTheHungryOneTakesThePreyItSeesOnTheWay() {
        double stray = NeedDesire.homeward(60);
        assertTrue(PredatorNeeds.farPrey(50) > PredatorNeeds.homePull(false, false, false, 80, stray));
        assertTrue(PredatorNeeds.farPrey(70) < PredatorNeeds.homePull(false, false, false, 80, stray));
        assertTrue(PredatorNeeds.farPrey(50) < PredatorNeeds.homePull(false, true, false, 80, stray));
    }

    @Test void theTiredOneWouldRatherFlyHomeThanAnythingButARealHunger() {
        for (int energy = 15; energy < 25; energy++)
            assertTrue(PredatorNeeds.homePull(false, false, false, energy, 0) >= PredatorNeeds.hunger(40), "energy " + energy);
    }

    @Test void aNestThatEndsTheColdBeatsAnyOtherShelterFromIt() {
        assertTrue(PredatorNeeds.homePull(false, false, true, 90, 0) > NeedDesire.warmth(true));
        assertTrue(PredatorNeeds.homePull(false, true, true, 90, 0) > NeedDesire.warmth(true));
        assertTrue(PredatorNeeds.homePull(false, true, false, 90, 0) < NeedDesire.warmth(true));
        assertTrue(PredatorNeeds.homePull(false, true, true, 90, 0) < PredatorNeeds.homePull(true, false, false, 90, 0));
    }

    @Test void theIdleFlightNotJustDoneIsStronger() {
        assertTrue(PredatorNeeds.perch(true) > PredatorNeeds.patrol(false));
        assertTrue(PredatorNeeds.patrol(true) > PredatorNeeds.perch(false));
    }
}
