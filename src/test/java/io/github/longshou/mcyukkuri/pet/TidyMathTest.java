package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TidyMathTest {
    @Test void aBrightPetKeepsMoreBoxesInMindAndSortsMoreSurely() {
        assertEquals(1, TidyMath.boxes(0));
        assertEquals(5, TidyMath.boxes(100));
        assertEquals(0, TidyMath.sorts(10, 3));
        assertEquals(1, TidyMath.sorts(90, 3), 1e-9);
        for (int intelligence = 0; intelligence < 100; intelligence += 5) {
            assertTrue(TidyMath.sorts(intelligence + 5, 2) >= TidyMath.sorts(intelligence, 2));
            assertTrue(TidyMath.sorts(intelligence, 3) >= TidyMath.sorts(intelligence, 1));
        }
    }

    @Test void theSameThingCountsBeforeAnySharedKind() {
        assertTrue(TidyMath.kinship(true, 0) > TidyMath.kinship(false, 40));
        assertTrue(TidyMath.kinship(false, 2) > TidyMath.kinship(false, 1));
    }

    @Test void aMouthfulIsAQuarterOfAStackAndNeverNothing() {
        assertEquals(16, TidyMath.mouthful(64));
        assertEquals(4, TidyMath.mouthful(16));
        assertEquals(1, TidyMath.mouthful(1));
    }

    @Test void tidyingIsAQuietErrandThatAFlightyPetPutsOff() {
        assertTrue(TidyMath.want(100, 1, false) > TidyMath.want(0, 0, false));
        assertTrue(TidyMath.want(0, 0, true) > TidyMath.want(100, 1, false));
        assertTrue(TidyMath.rest(1, 3, 1) < TidyMath.rest(0, 1, 1));
        assertTrue(TidyMath.rest(1, 3, 0) > 0);
    }
}
