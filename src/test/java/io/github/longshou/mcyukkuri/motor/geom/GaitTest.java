package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GaitTest {
    private static double groundPace(double attribute, double request, double factor) {
        double control = Gait.groundControl(attribute * request, factor);
        return .98 * control * control / (1 - .60 * Ballistic.AIR_DRAG);
    }

    @Test void strongestGroundRequestsStayBelowAPlayerAndRetainPaceOrder() {
        double adult = Gait.GROUND_ATTRIBUTE;
        double ordinary = groundPace(adult, 1, 1);
        double young = groundPace(adult * Math.sqrt(.55), 1, 1);
        double loaded = groundPace(adult, 1, .7);
        double panic = groundPace(adult * 1.3, 1.2, 1);
        double urgentChen = groundPace(adult * 1.2 * 1.3, 1.8, Gait.temperament(100));
        assertTrue(young < ordinary && loaded < ordinary && ordinary < panic && panic < urgentChen);
        assertTrue(ordinary < Gait.HUMAN_WALK / 2 && urgentChen < Gait.HUMAN_WALK);
    }

    @Test void PredatorChaseOutpacesGroundFlightWithoutAnOverspeedDive() {
        double prey = groundPace(Gait.GROUND_ATTRIBUTE * 1.2 * 1.3, 1.2, Gait.temperament(100));
        double chase = Gait.flight(Gait.FLIGHT_ATTRIBUTE, 1.2, 1, Gait.temperament(0));
        double dive = Gait.flight(Gait.FLIGHT_ATTRIBUTE, 1.6, 1, Gait.temperament(100));
        double young = Gait.flight(Gait.FLIGHT_ATTRIBUTE, 1.2, .55, Gait.temperament(0));
        assertTrue(prey < chase && young < chase && chase < dive && dive < Gait.HUMAN_WALK);
    }

    @Test void poweredSwimAndShortStepsHaveHeadroomEvenWithLargeDataFactors() {
        assertTrue(Gait.swim(.045, 1) > Gait.swim(.03, 1));
        assertTrue(Gait.swim(10, 1) < Gait.walk(10, 1));
        assertTrue(Gait.walk(10, 1) < Gait.HUMAN_WALK);
        assertTrue(Gait.hop(.45, 1) < Gait.hop(1, 1));
        assertTrue(Gait.hop(.40, 1) < Gait.leap(.40, 1));
        assertEquals(Gait.hop(1, 1), Gait.leap(1, 1), 1e-9);
        assertEquals(Gait.HUMAN_WALK * (.24 + .60 * .40), Gait.hop(.40, 1), 1e-9);
        assertEquals(Gait.HUMAN_WALK * (.48 + .36 * .40), Gait.leap(.40, 1), 1e-9);
        assertTrue(Gait.hop(1.5, Gait.temperament(100)) < Gait.HUMAN_WALK);
        assertTrue(Gait.leap(1.5, Gait.temperament(100)) < Gait.HUMAN_WALK);
    }

    /** A walk from the origin facing {@code yaw} to a point: the widest it strays from the straight line and the ticks it takes, or -1 when it never gets there. */
    private static double[] walk(double x, double z, double yaw) {
        double px = 0, pz = 0, vx = .05 * Math.cos(Math.toRadians(yaw + 90)), vz = .05 * Math.sin(Math.toRadians(yaw + 90)), spin = 0, wide = 0;
        double length = Math.hypot(x, z), slowest = 1;
        for (int tick = 1; tick <= 200; tick++) {
            double left = Math.hypot(x - px, z - pz);
            if (left < .02) return new double[]{wide, tick, slowest};
            double toward = Math.toDegrees(Math.atan2(z - pz, x - px)) - 90;
            yaw += spin = Effort.swing(yaw, toward, 12, spin);
            double control = Math.min(Gait.GROUND_ATTRIBUTE, Math.sqrt(left * .2)) * Gait.facingShare(toward - yaw, left);
            double heading = Math.toRadians(yaw + 90);
            vx = vx * .546 + .98 * control * control * Math.cos(heading);
            vz = vz * .546 + .98 * control * control * Math.sin(heading);
            px += vx;
            pz += vz;
            wide = Math.max(wide, Math.abs(px * z - pz * x) / length);
            if (left > .6) slowest = Math.min(slowest, Math.hypot(vx, vz));
        }
        return new double[]{wide, -1, slowest};
    }

    @Test void aWalkerCurvesOntoItsWayAndNeverCirclesAPoint() {
        for (double off : new double[]{0, 40, 90, 135, 180, -90})
            for (double far : new double[]{.05, .1, .2, .4, 1, 3}) {
                var way = walk(0, far, off);
                assertTrue(way[1] > 0, "never arrives at " + far + " from " + off);
                assertTrue(way[0] < .3, "swings " + way[0] + " wide on the way to " + far + " from " + off);
                assertTrue(way[2] > .008, "stops dead on the way to " + far + " from " + off + ": " + way[2]);
            }
    }

    @Test void aStepIsAsLongAsTheBodyFacesItsWayAndOnlyANearPointIsTurnedToFirst() {
        assertEquals(1, Gait.facingShare(0, 3), 1e-9);
        assertEquals(.7071, Gait.facingShare(45, 3), 1e-4);
        assertEquals(Gait.facingShare(-45, 3), Gait.facingShare(405, 3), 1e-9);
        assertEquals(.55, Gait.facingShare(180, 3), 1e-9);
        assertEquals(.055, Gait.facingShare(180, .06), 1e-9);
        assertEquals(1, Gait.blockedFacingShare(0), 1e-9);
        assertEquals(0, Gait.blockedFacingShare(90), 1e-9);
        assertEquals(0, Gait.blockedFacingShare(180), 1e-9);
    }

    @org.junit.jupiter.api.Test void aFlierRisesThroughTheDownstrokeAndRepeatsEveryWingbeat() {
        double low = Gait.flapBob(Gait.FLAP_PERIOD * .25), high = Gait.flapBob(Gait.FLAP_PERIOD * .75);
        org.junit.jupiter.api.Assertions.assertTrue(low < -.04 && high > .04);
        org.junit.jupiter.api.Assertions.assertEquals(Gait.flapBob(.1), Gait.flapBob(.1 + Gait.FLAP_PERIOD), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(0, Gait.flapBob(0), 1e-9);
    }

    @org.junit.jupiter.api.Test void aSpentWalkKeepsALoweredCarriageThatBreathes() {
        for (double t = 0; t < 2.4; t += .1)
            org.junit.jupiter.api.Assertions.assertTrue(Gait.tiredSag(t) > .9 && Gait.tiredSag(t) < .96);
    }

    @Test void turnRadiusMatchesChordGeometry() {
        assertEquals(0, Gait.turnRadius(0, 12), 1e-9);
        assertEquals(0, Gait.turnRadius(.1, 0), 1e-9);
        double r = Gait.turnRadius(.1, 12);
        assertEquals(.1, 2 * r * Math.sin(Math.toRadians(6)), 1e-9);
        assertTrue(Gait.turnRadius(.1, 6) > r);
    }

    @Test void shortSideStepDoesNotPivotOrReverseYaw() {
        assertTrue(Gait.isShortSideStep(0.6 * 0.6));
        assertTrue(Gait.isShortSideStep(0.99 * 0.99));
        assertFalse(Gait.isShortSideStep(1.0 * 1.0));
        // Forward close turn inside turning circle still pivots, while a short sideways give-way step never pivots.
        assertTrue(Gait.mustPivot(0.5, 0.14, 12, 90, false));
        assertFalse(Gait.mustPivot(0.5, 0.14, 12, 90, true));
        assertFalse(Gait.mustPivot(1.5, 0.14, 12, 90, false));
        assertFalse(Gait.mustPivot(0.5, 0.14, 12, 10, false));
    }
}
