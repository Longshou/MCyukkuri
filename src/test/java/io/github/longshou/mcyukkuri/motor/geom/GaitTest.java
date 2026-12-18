package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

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
        assertTrue(Gait.hop(1.5, Gait.temperament(100)) < Gait.HUMAN_WALK);
    }

    @Test void turnsInPlaceUntilTheWalkerCanFaceTheStand() {
        // FG-02, seed 11202026, tick 2080: the mother is within her footprint but still turning toward the stand.
        double dx = -747.6607333824422 - (-747.7381);
        double dz = 308.4000000357628 - 308.4613;
        double distance = Math.hypot(dx, dz);
        double headingError = Math.toDegrees(Math.atan2(dz, dx)) - 90 - 186;
        assertTrue(Gait.needsStandingTurn(distance, .8, headingError, 12));
        assertTrue(Gait.needsStandingTurn(distance, .8, headingError - 720, 12));
        assertFalse(Gait.needsStandingTurn(.5, .8, headingError, 12));
        for (int tick = 0; tick < 3; tick++) {
            assertTrue(Gait.needsStandingTurn(distance, .8, headingError, 12));
            headingError -= Effort.turn(0, headingError, 12);
        }
        assertFalse(Gait.needsStandingTurn(distance, .8, headingError, 12));
        assertFalse(Gait.needsStandingTurn(distance, .8, 350, 12));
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
    @Test void aWalkTurnsOntoTheLastClearSegmentBeforeRoundingACorner() {
        assertTrue(Gait.needsStandingTurn(1, .8, 90, 12, true));
        assertFalse(Gait.needsStandingTurn(1, .8, 90, 12, false));
        assertFalse(Gait.needsStandingTurn(1, .8, 372, 12, true));
    }
}
