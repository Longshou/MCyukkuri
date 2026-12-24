package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        assertTrue(Gait.hop(1.5, Gait.temperament(100)) < Gait.HUMAN_WALK);
    }

    /** A walk from the origin facing {@code yaw} to a point: the widest it strays from the straight line and the ticks it takes, or -1 when it never gets there. */
    private static double[] walk(double x, double z, double yaw) {
        double px = 0, pz = 0, vx = 0, vz = 0, spin = 0, wide = 0, length = Math.hypot(x, z);
        for (int tick = 1; tick <= 200; tick++) {
            double left = Math.hypot(x - px, z - pz);
            if (left < .02) return new double[]{wide, tick};
            double toward = Math.toDegrees(Math.atan2(z - pz, x - px)) - 90;
            yaw += spin = Effort.swing(yaw, toward, 12, spin);
            double control = Math.min(Gait.GROUND_ATTRIBUTE, Math.sqrt(left * .2)) * Gait.facingShare(toward - yaw);
            double heading = Math.toRadians(yaw + 90);
            vx = vx * .546 + .98 * control * control * Math.cos(heading);
            vz = vz * .546 + .98 * control * control * Math.sin(heading);
            px += vx;
            pz += vz;
            wide = Math.max(wide, Math.abs(px * z - pz * x) / length);
        }
        return new double[]{wide, -1};
    }

    @Test void aWalkerCurvesOntoItsWayAndNeverCirclesAPoint() {
        for (double off : new double[]{0, 40, 90, 135, 180, -90})
            for (double far : new double[]{.05, .1, .2, .4, 1, 3}) {
                var way = walk(0, far, off);
                assertTrue(way[1] > 0, "never arrives at " + far + " from " + off);
                assertTrue(way[0] < .25, "swings " + way[0] + " wide on the way to " + far + " from " + off);
            }
    }

    @Test void aStepIsAsLongAsTheBodyFacesItsWay() {
        assertEquals(1, Gait.facingShare(0), 1e-9);
        assertEquals(.7071, Gait.facingShare(45), 1e-4);
        assertEquals(Gait.facingShare(-45), Gait.facingShare(405), 1e-9);
        assertEquals(0, Gait.facingShare(90), 1e-9);
        assertEquals(0, Gait.facingShare(180), 1e-9);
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
}
