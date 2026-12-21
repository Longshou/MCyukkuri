package io.github.longshou.mcyukkuri.life;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NeedDesireTest {
    @Test
    void everyDesireStaysOnTheChoosersScale() {
        for (float meter = -10; meter <= 110; meter += 5) {
            for (double value : new double[] {NeedDesire.meal(meter), NeedDesire.drink(meter, true), NeedDesire.drink(meter, false),
                    NeedDesire.relief(meter), NeedDesire.rest(meter, true), NeedDesire.rest(meter, false), NeedDesire.nap(meter),
                    NeedDesire.errand(meter)}) {
                assertTrue(value >= 0 && value <= 100, "desire " + value + " at " + meter);
            }
        }
    }

    @Test
    void hungerGrowsAsNutritionFalls() {
        assertTrue(NeedDesire.meal(10) > NeedDesire.meal(30));
        assertTrue(NeedDesire.meal(30) > NeedDesire.meal(70));
        assertEquals(100, NeedDesire.meal(0), 1e-9);
    }

    @Test
    void aStarvingBodyOutweighsAMildThirstAndAFullBowelOutweighsASnack() {
        assertTrue(NeedDesire.meal(5) > NeedDesire.drink(45, true));
        assertTrue(NeedDesire.relief(95) > NeedDesire.meal(70));
        assertTrue(NeedDesire.relief(50) < NeedDesire.meal(30));
    }

    @Test
    void aBodyThatCannotSleepAsItIsWarmsBeforeItIsOnlyUncomfortable() {
        assertTrue(NeedDesire.warmth(true) > NeedDesire.warmth(false));
    }

    @Test
    void restComesFromTirednessOrFromItsOwnTime() {
        assertTrue(NeedDesire.rest(10, false) > NeedDesire.rest(35, false));
        assertEquals(48, NeedDesire.rest(90, true), 1e-9);
        assertEquals(25, NeedDesire.rest(90, false), 1e-9);
    }

    @Test
    void foodErrandsAndLeisureScaleByStateAndTraits() {
        assertTrue(NeedDesire.stallErrand(15, 1, 0) > NeedDesire.stallErrand(15, 0, 1));
        assertTrue(NeedDesire.raidErrand(15, 1, 1) > NeedDesire.raidErrand(15, 0, 0));
        assertTrue(NeedDesire.garbageErrand(5, 0) > NeedDesire.garbageErrand(25, 100));
        assertTrue(NeedDesire.begErrand(15, 1, 1) > NeedDesire.begErrand(15, 0, 0));
        assertTrue(NeedDesire.cropErrand(15, 1) > NeedDesire.cropErrand(15, 0));
        assertTrue(NeedDesire.graze(15, true, false) > NeedDesire.graze(15, false, false));
        assertTrue(NeedDesire.graze(15, false, false) > NeedDesire.graze(60, false, false));
        for (float n = 0; n < HungerDrive.URGENT; n += 5) {
            assertTrue(NeedDesire.garbageErrand(n, 50) >= NeedDesire.graze(n, true, true) * 1.15 + 5, "bin must beat graze at n=" + n);
            assertTrue(NeedDesire.stallErrand(n, 0.5, 0.5) >= NeedDesire.graze(n, true, true) * 1.15 + 5, "stall must beat graze at n=" + n);
        }
        assertTrue(NeedDesire.bedClaim(20, true) > NeedDesire.bedClaim(90, false));
        assertTrue(NeedDesire.homeOccupy(80, 95, false, false) > NeedDesire.bedClaim(95, false) * 1.15 + 5);
        assertTrue(NeedDesire.homeOccupy(38, 95, false, false) < 41);
        assertTrue(NeedDesire.homeOccupy(60, 20, true, false) > NeedDesire.homeOccupy(60, 95, false, true));
        assertTrue(NeedDesire.seeOff(0.85, 0.5, 0.85) > 80);
        assertTrue(NeedDesire.seeOff(0.85, 0.5, 0.85) > NeedDesire.seeOff(0.2, 0.3, 0.2));
        assertTrue(NeedDesire.outingRest(20) > NeedDesire.outingRest(80));
        assertTrue(NeedDesire.sweetTempt(0, 100) > NeedDesire.sweetTempt(1, 0));
        for (double v : new double[] {
                NeedDesire.stallErrand(0, 1, 0), NeedDesire.raidErrand(0, 1, 1),
                NeedDesire.garbageErrand(0, 0), NeedDesire.begErrand(0, 1, 1),
                NeedDesire.cropErrand(0, 1), NeedDesire.graze(0, true, true),
                NeedDesire.bedClaim(0, true), NeedDesire.outingRest(0),
                NeedDesire.sweetTempt(0, 100)
        }) {
            assertTrue(v >= 0 && v <= 100, "desire out of range: " + v);
        }
    }
}
