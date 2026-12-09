package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PileKeepingTest {
    @Test void aLivingBuilderAlwaysHoldsItsPile() {
        assertTrue(PileKeeping.held(true, Double.POSITIVE_INFINITY));
    }

    @Test void aDeadBuildersPileStaysHeldOnlyWithAHeirWithinSixteenBlocks() {
        assertTrue(PileKeeping.held(false, 16 * 16));
        assertFalse(PileKeeping.held(false, 16 * 16 + .01));
        assertFalse(PileKeeping.held(false, Double.POSITIVE_INFINITY), "no mate or dependent in the loaded level: the pile is free");
    }
}
