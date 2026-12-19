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
}
