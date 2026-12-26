package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class CareTasteTest {
    @Test void everyoneHasALikingOfItsOwn() {
        var patient = CareTaste.licks(80, 80, 20, 40, .15, true);
        var bold = CareTaste.licks(30, 40, 85, 40, .15, true);
        var clever = CareTaste.licks(30, 30, 40, 90, .15, true);
        assertTrue(patient[0] > patient[1] && patient[0] > patient[2]);
        assertTrue(bold[1] > bold[0] && bold[1] > bold[2]);
        assertTrue(clever[2] > clever[0] && clever[2] > clever[1]);
        var attached = CareTaste.meals(85, 30, 30, 80, true);
        var lively = CareTaste.meals(20, 30, 85, 20, true);
        var caring = CareTaste.meals(30, 90, 30, 80, true);
        assertTrue(attached[0] > attached[1] && attached[0] > attached[2]);
        assertTrue(lively[1] > lively[0] && lively[1] > lively[2]);
        assertTrue(caring[2] > caring[0] && caring[2] > caring[1]);
    }

    @Test void theBodySetsTheLimit() {
        assertEquals(0, CareTaste.licks(50, 50, 85, 90, .15, false)[2]);
        assertEquals(0, CareTaste.meals(50, 90, 50, 50, false)[2]);
        assertEquals(0, CareTaste.licks(50, 50, 85, 50, .45, false)[1]);
        for (int n = 0; n <= 100; n += 10) {
            assertTrue(CareTaste.licks(n, n, n, n, .8, false)[0] > 0);
            assertTrue(CareTaste.meals(n, n, n, n, false)[0] > 0);
        }
    }
}
