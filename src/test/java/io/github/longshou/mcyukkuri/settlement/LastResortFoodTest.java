package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LastResortFoodTest {
    @Test
    void startsUnknownAndReadsDoNotMutateOrOpenLastResort() {
        var cache = new PitSlave.LastResortFood();
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(100));
        assertFalse(cache.allowsLastResort(100));
        assertTrue(cache.due(100));
        // Repeated offer-side reads must not advance state or suppress the pending check.
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(100));
        assertFalse(cache.allowsLastResort(140));
        assertTrue(cache.due(140));
    }

    @Test
    void refusedBudgetIsUnknownNotYesAndRetriesSoon() {
        var cache = new PitSlave.LastResortFood();
        cache.record(PitSlave.OtherFood.UNKNOWN, 100);
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(100));
        assertFalse(cache.allowsLastResort(100));
        assertFalse(cache.due(104));
        assertTrue(cache.due(105));

        cache.record(PitSlave.OtherFood.FOUND, 200);
        assertEquals(PitSlave.OtherFood.FOUND, cache.state(200));
        assertFalse(cache.allowsLastResort(200));
        assertFalse(cache.due(239));
        assertTrue(cache.due(240));

        // Once the previous FOUND check is due, a budget refusal clears it to UNKNOWN instead of holding YES.
        cache.record(PitSlave.OtherFood.UNKNOWN, 240);
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(240));
        assertFalse(cache.allowsLastResort(240));
        assertTrue(cache.due(245));
    }

    @Test
    void noneAllowsLastResortAcrossOneTransientRefusalThenExpires() {
        var cache = new PitSlave.LastResortFood();
        cache.record(PitSlave.OtherFood.NONE, 100);
        assertTrue(cache.allowsLastResort(100));
        assertTrue(cache.allowsLastResort(139));
        assertFalse(cache.due(139));
        assertTrue(cache.due(140));

        // One busy tick retries promptly without flickering an active walk, then expires if still refused.
        cache.record(PitSlave.OtherFood.UNKNOWN, 140);
        assertTrue(cache.allowsLastResort(140));
        assertTrue(cache.due(145));
        cache.record(PitSlave.OtherFood.UNKNOWN, 180);
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(180));
        assertFalse(cache.allowsLastResort(180));
    }

    @Test
    void resetAndBackwardClockReturnToUnknown() {
        var cache = new PitSlave.LastResortFood();
        cache.record(PitSlave.OtherFood.NONE, 500);
        assertTrue(cache.allowsLastResort(500));
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(400));
        assertFalse(cache.allowsLastResort(400));
        assertTrue(cache.due(400));

        cache.reset();
        assertEquals(PitSlave.OtherFood.UNKNOWN, cache.state(500));
        assertFalse(cache.allowsLastResort(500));
        assertTrue(cache.due(500));
    }

    @Test
    void granaryAndForageCombineAndFoundAlwaysBlocksLastResort() {
        assertEquals(PitSlave.OtherFood.FOUND, PitSlave.LastResortFood.combine(PitSlave.OtherFood.FOUND, PitSlave.OtherFood.NONE));
        assertEquals(PitSlave.OtherFood.FOUND, PitSlave.LastResortFood.combine(PitSlave.OtherFood.UNKNOWN, PitSlave.OtherFood.FOUND));
        assertEquals(PitSlave.OtherFood.UNKNOWN, PitSlave.LastResortFood.combine(PitSlave.OtherFood.UNKNOWN, PitSlave.OtherFood.NONE));
        assertEquals(PitSlave.OtherFood.NONE, PitSlave.LastResortFood.combine(PitSlave.OtherFood.NONE, PitSlave.OtherFood.NONE));

        // A reachable granary reported on the next check immediately shuts off an active NONE cache.
        var cache = new PitSlave.LastResortFood();
        cache.record(PitSlave.OtherFood.NONE, 100);
        assertTrue(cache.allowsLastResort(120));
        cache.record(PitSlave.LastResortFood.combine(PitSlave.OtherFood.FOUND, PitSlave.OtherFood.NONE), 140);
        assertEquals(PitSlave.OtherFood.FOUND, cache.state(140));
        assertFalse(cache.allowsLastResort(140));
    }
}
