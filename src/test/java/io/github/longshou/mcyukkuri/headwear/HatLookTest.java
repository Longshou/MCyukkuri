package io.github.longshou.mcyukkuri.headwear;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HatLookTest {
    @Test void brimAndHeadRidersAreHitFromAnyAngleWhileHollowRidersNeedTheOpening() {
        assertTrue(HullBounds.riderHitVisible(false, 0.0));
        assertTrue(HullBounds.riderHitVisible(false, 0.4));
        assertFalse(HullBounds.riderHitVisible(false, -0.1));
        assertTrue(HullBounds.riderHitVisible(true, -0.3));
    }
}
