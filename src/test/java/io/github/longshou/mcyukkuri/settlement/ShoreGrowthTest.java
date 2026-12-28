package io.github.longshou.mcyukkuri.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What counts as growing by the water. */
class ShoreGrowthTest {
    @Test void aCaneOfAnyHeightIsBittenAtItsSecondSegmentOnly() {
        for (int height = 1; height <= 5; height++) for (int bite = 0; bite < height; bite++) {
            int at = bite;
            assertTrue(ShoreGrowth.caneShoot(down -> at - down >= 0) == (bite == 1), height + " " + bite);
        }
    }

    @Test void waterUpToTwoUnderAndThreeBesideCounts() {
        assertTrue(ShoreGrowth.byWater((x, y, z) -> x == 3 && y == -2 && z == -3));
        assertTrue(ShoreGrowth.byWater((x, y, z) -> x == 1 && y == -1 && z == 0));
        assertFalse(ShoreGrowth.byWater((x, y, z) -> x == 4 || y == -3 || y == 1));
    }
}
