package io.github.longshou.mcyukkuri.life;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class UrinePuddleMathTest {
    @Test void dryFadesWithinOneMinuteAndRainWashesAwayQuickly() {
        assertEquals(1200f, UrinePuddleMath.LIFETIME);
        assertEquals(255, UrinePuddleMath.alpha(1200f));
        assertEquals(255, UrinePuddleMath.alpha(600f));
        assertEquals(128, UrinePuddleMath.alpha(300f));
        assertEquals(0, UrinePuddleMath.alpha(0f));
        assertEquals(0f, UrinePuddleMath.nextLife(1200f, 1200, false, false));
        assertTrue(UrinePuddleMath.nextLife(1200f, 60, true, false) < 500f);
        assertEquals(0f, UrinePuddleMath.nextLife(1200f, 100, true, false));
        assertEquals(0f, UrinePuddleMath.nextLife(1200f, 70, true, true));
    }

    @Test void footprintDetectsStepInAndClearMiss() {
        assertTrue(UrinePuddleMath.insideFootprint(0, 0, 0.3, 0.4, 0, 0.25));
        assertFalse(UrinePuddleMath.insideFootprint(0, 0, 0.3, 1.0, 0, 0.25));
        // Still body inside or formed underneath never steps in; contributor never steps in own puddle.
        assertFalse(UrinePuddleMath.steppedInto(0, 0, 0.3, 0.1, 0, 0.1, 0, 0.25, false, false));
        assertFalse(UrinePuddleMath.steppedInto(0, 0, 0.3, 0.1, 0, 0.2, 0, 0.25, false, false));
        assertFalse(UrinePuddleMath.steppedInto(0, 0, 0.3, 1.0, 0, 0.4, 0, 0.25, true, false));
        // Moving from outside into the footprint triggers once.
        assertTrue(UrinePuddleMath.steppedInto(0, 0, 0.3, 1.0, 0, 0.4, 0, 0.25, false, false));
        assertFalse(UrinePuddleMath.steppedInto(0, 0, 0.3, 1.0, 0, 0.4, 0, 0.25, false, true));
    }

    @Test void witnessFilterExcludesSleepingDyingBrokenFleeingHidingAndPassengers() {
        assertTrue(UrinePuddleMath.canBeWitness(true, false, false, false, false, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(false, false, false, false, false, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, true, false, false, false, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, false, true, false, false, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, false, false, true, false, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, false, false, false, true, false, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, false, false, false, false, true, false));
        assertFalse(UrinePuddleMath.canBeWitness(true, false, false, false, false, false, true));
    }
}
