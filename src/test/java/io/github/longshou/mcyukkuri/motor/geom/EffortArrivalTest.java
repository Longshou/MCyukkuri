package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A paddle to a near point still moves the hull without overshooting or stalling pinned inside the radius. */
class EffortArrivalTest {
    @Test void aPointInsideTheRadiusIsNotReachedWithoutAStroke() {
        for (double from : new double[] {.15, .55, .6, .8}) assertTrue(Effort.arrival(from, .8) < from);
        assertTrue(Effort.arrival(.55, .6) < .5);
        assertEquals(.6, Effort.arrival(3, .6));
        assertTrue(Effort.arrival(.01, .6) >= .01);
        assertFalse(Effort.waypointArrived(.55, .6, .55, 0, false, 0, 0));
        assertFalse(Effort.waypointArrived(0.0, .6, 0.0, 0, false, 0, 0));
    }

    @Test void shortLegWithPriorMomentumArrivesOnCrossingInsteadOfOvershooting() {
        // Simulate HullAfloat.drift (drag = 0.88) coasting past a waypoint 0.50 ahead while turning (strokes == 0).
        double x = 0, v = .15, target = .50, radius = .60;
        boolean arrived = false;
        for (int tick = 0; tick < 20; tick++) {
            v *= .88;
            x += v;
            double dist = Math.abs(target - x);
            boolean crossed = Effort.crossed(0, 0, x, 0, target, 0);
            if (Effort.waypointArrived(.50, radius, dist, x, crossed, 0, 0)) {
                arrived = true;
                assertTrue(dist <= radius, "must arrive before coasting out of radius");
                break;
            }
        }
        assertTrue(arrived);
    }

    @Test void pinnedHullInsideRadiusArrivesBeforeNoProgressWindow() {
        double from = .50, radius = .60, best = from;
        int stale = 0, tick = 0;
        boolean arrived = false;
        for (tick = 1; tick < 40; tick++) {
            double dist = .48; // pinned by bank/hull/current inside radius
            if (dist < best - .01) { best = dist; stale = 0; } else stale++;
            if (Effort.waypointArrived(from, radius, dist, .02, false, tick, stale)) {
                arrived = true;
                break;
            }
        }
        assertTrue(arrived);
        assertTrue(tick < 30, "must resolve well before 40-tick NO_PROGRESS window, got " + tick);
    }

    @Test void reversingMomentumDoesNotPrematurelyTriggerPinnedAndOutsideRadiusNeverArrives() {
        assertFalse(Effort.waypointArrived(.50, .60, .55, .10, false, 10, 10));
        assertFalse(Effort.waypointArrived(.50, .60, .70, .80, true, 25, 25));
        assertTrue(Effort.waypointArrived(2.0, .60, .59, 1.41, false, 1, 0));
    }
}
