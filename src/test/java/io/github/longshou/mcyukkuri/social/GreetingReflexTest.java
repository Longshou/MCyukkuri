package io.github.longshou.mcyukkuri.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GreetingReflexTest {
    @Test void shoutDelayStaggersNearQuickBeforeFarTimidHidden() {
        int nearQuick = GreetingMath.shoutDelayTicks(2.0, 80, 80, false);
        int farSlow = GreetingMath.shoutDelayTicks(12.0, 20, 20, false);
        int hidden = GreetingMath.shoutDelayTicks(6.0, 50, 50, true);
        int open = GreetingMath.shoutDelayTicks(6.0, 50, 50, false);
        assertTrue(nearQuick < open);
        assertTrue(open < hidden);
        assertTrue(open < farSlow);
    }

    @Test void gladWarmthRewardsFriendlyOwnPetSlightlyAboveStranger() {
        assertEquals(1.0f, GreetingMath.gladWarmth(false, 80), 0.0001f);
        assertEquals(1.0f, GreetingMath.gladWarmth(true, 0), 0.0001f);
        float warm = GreetingMath.gladWarmth(true, 50);
        assertTrue(warm > 1.0f && warm <= 1.3f);
    }
}
