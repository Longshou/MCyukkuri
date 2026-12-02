package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraumaFoodTest {
    private static final float WEAK = BodyLife.WEAK_HEALTH_RATIO;

    @Test
    void aboveTheWeakLineNothingIsKept() {
        assertTrue(TraumaFood.next(-1, 6, 1f, .5f, false, 0, WEAK) < 0);
    }

    @Test
    void aBlowCrossingTheLineKeepsTheWeakLineFilling() {
        assertEquals(6 * WEAK, TraumaFood.next(-1, 6, .6f, .1f, false, 0, WEAK), 1e-6);
        assertEquals(6 * .2f, TraumaFood.next(-1, 6, .2f, .1f, false, 0, WEAK), 1e-6);
    }

    @Test
    void aCrossingBiteKeepsWhatItLeft() {
        assertEquals(6 * .2f, TraumaFood.next(-1, 6, .45f, .2f, true, 0, WEAK), 1e-6);
    }

    @Test
    void aLethalLeakAfterTheCrossingLeavesTheBalanceLessItsOwnLoss() {
        float entry = TraumaFood.next(-1, 6, .45f, .2f, true, 0, WEAK);
        float left = TraumaFood.next(entry, 6, .1f, 0f, false, 6 * .1f, WEAK);
        assertEquals(6 * .2f - 6 * .1f, left, 1e-6);
        assertTrue(left > 0);
    }

    @Test
    void theBalanceNeverGoesBelowZero() {
        assertEquals(0, TraumaFood.next(.3f, 6, .1f, 0f, false, 5f, WEAK));
    }
}
