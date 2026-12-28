package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A paddle to a near point still moves the hull. */
class EffortArrivalTest {
    @Test void aPointInsideTheRadiusIsNotReachedWithoutAStroke() {
        for (double from : new double[] {.15, .55, .6, .8}) assertTrue(Effort.arrival(from, .8) < from);
        assertTrue(Effort.arrival(.55, .6) < .5);
        assertEquals(.6, Effort.arrival(3, .6));
        assertTrue(Effort.arrival(.01, .6) >= .01);
    }
}
