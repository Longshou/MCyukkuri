package io.github.longshou.mcyukkuri.headwear;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HatTossTest {
    private static double chance(int boldness, double joy) { return HatToss.chance(boldness, joy, 80, false, false); }

    @Test void aTimidCalmMarisaTakesItByTheBrim() {
        assertEquals(0, chance(30, .1));
        assertFalse(HatToss.tosses(chance(30, .1), 0));
    }

    @Test void theBoldAndTheCheerfulTossItEitherIsEnough() {
        assertTrue(chance(90, 0) > .5);
        assertTrue(chance(30, .9) > .5);
        assertTrue(chance(90, .9) >= chance(90, 0));
        assertTrue(chance(70, 0) > 0 && chance(70, 0) < chance(90, 0));
    }

    @Test void evenTheBoldestAndMerriestMostlyVariesIt() {
        assertEquals(HatToss.MOST, chance(100, 1), 1e-9);
        assertFalse(HatToss.tosses(chance(100, 1), .9));
    }

    @Test void neverWithAChildInTheHatNorTheBigHat() {
        assertEquals(0, HatToss.chance(100, 1, 100, true, false));
        assertEquals(0, HatToss.chance(100, 1, 100, false, true));
    }

    @Test void aTiredBodyLeavesIt() {
        assertEquals(0, HatToss.chance(100, 1, 15, false, false));
        assertTrue(HatToss.chance(100, 1, 40, false, false) < chance(100, 1));
    }
}
