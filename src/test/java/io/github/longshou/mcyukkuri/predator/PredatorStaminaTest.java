package io.github.longshou.mcyukkuri.predator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PredatorStaminaTest {
    @Test
    void theRestLineIsAlwaysBelowTheHuntLineAndAboveTheFlightLandingLine() {
        for (int boldness = 0; boldness <= 100; boldness += 5) {
            for (double hunger = 0; hunger <= 1; hunger += .25) {
                double rest = PredatorStamina.restLine(boldness), hunt = PredatorStamina.huntLine(boldness, hunger);
                assertTrue(rest >= PredatorFlight.REST_ENERGY, "rest line under the landing line at boldness " + boldness);
                assertTrue(rest < hunt, "no prowl band at boldness " + boldness + " hunger " + hunger);
                assertTrue(hunt >= 20, "hunt line under the idle pass floor");
            }
        }
    }

    @Test
    void huntingStaminaIsOrdinaryUnlessHungryAndBoldShiftsItDown() {
        assertEquals(30, PredatorStamina.huntLine(100, 0));
        assertTrue(PredatorStamina.huntLine(100, 1) < PredatorStamina.huntLine(0, 1));
        assertTrue(PredatorStamina.huntLine(50, 1) < PredatorStamina.huntLine(50, .5));
    }

    @Test
    void theBoldRestLaterThanTheTimid() {
        assertTrue(PredatorStamina.restLine(100) < PredatorStamina.restLine(0));
        assertEquals(15, PredatorStamina.restLine(100));
        assertEquals(20, PredatorStamina.restLine(0));
    }

    @Test
    void theFinishFloorSitsSafelyBetweenZeroAndTheFlightLandingLine() {
        for (int boldness = 0; boldness <= 100; boldness += 5) {
            double floor = PredatorStamina.finishFloor(boldness);
            assertTrue(floor >= 6, "finish floor leaves too little energy to land at boldness " + boldness);
            assertTrue(floor < PredatorFlight.REST_ENERGY, "no finishing band at boldness " + boldness);
        }
        assertTrue(PredatorStamina.finishFloor(100) < PredatorStamina.finishFloor(0));
        assertEquals(6, PredatorStamina.finishFloor(100));
        assertEquals(10, PredatorStamina.finishFloor(0));
    }
}
