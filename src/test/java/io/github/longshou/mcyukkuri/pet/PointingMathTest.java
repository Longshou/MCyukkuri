package io.github.longshou.mcyukkuri.pet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class PointingMathTest {
    @Test void settlesStrictlyAfterOneSecond() {
        var state = PointingMath.State.EMPTY;
        var spot = new PointingMath.Spot(3, 0, 4);
        for (int tick = 1; tick < PointingMath.SETTLE_TICKS; tick++) {
            state = state.step(spot);
            assertEquals(tick, state.stillTicks());
            assertFalse(state.settledNow(), "must not settle at tick " + tick);
            assertFalse(state.dispatched());
        }
        assertTrue(PointingMath.SETTLE_TICKS > 20, "strictly more than one second (20 ticks)");
        state = state.step(spot);
        assertTrue(state.settledNow(), "fires once on tick " + PointingMath.SETTLE_TICKS);
        assertTrue(state.dispatched());
        state = state.step(spot);
        assertFalse(state.settledNow(), "must not fire twice for the same resting spot");
        assertTrue(state.dispatched());
    }

    @Test void smallJitterKeepsTimerWhileMovingResetsIt() {
        var a = new PointingMath.Spot(2, 0, 2);
        var jitter = new PointingMath.Spot(2.2, 0, 2.2);
        var far = new PointingMath.Spot(3.0, 0, 2);
        var state = PointingMath.State.EMPTY;
        for (int i = 0; i < 15; i++) state = state.step(a);
        state = state.step(jitter);
        assertEquals(16, state.stillTicks());
        state = state.step(far);
        assertEquals(1, state.stillTicks());
        assertFalse(state.dispatched());
        assertFalse(state.settledNow());
        state = state.step(null);
        assertNull(state.anchor());
        assertEquals(0, state.stillTicks());
    }

    @Test void blockHitOffsetSkipsCeilingsAndStepsOffSideFaces() {
        assertNull(PointingMath.offsetFromHit(1, 3, 1, 0, -1, 0, 0.3));
        assertEquals(new PointingMath.Spot(1, 1, 1), PointingMath.offsetFromHit(1, 1, 1, 0, 1, 0, 0.3));
        var side = PointingMath.offsetFromHit(1, 1, 1, 1, 0, 0, 0.3);
        assertNotNull(side);
        assertEquals(1.3, side.x(), 1e-9);
        assertEquals(1.0, side.y(), 1e-9);
        assertEquals(1.0, side.z(), 1e-9);
    }
}
