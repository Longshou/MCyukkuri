package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PinContactTest {
    private final Vec forward = new Vec(0, 0, 1);

    @Test void rearContactSurvivesSmallLateralMotionWithoutAnyPositionCorrection() {
        assertTrue(PinContact.touches(new Vec(.3, 0, -1), forward, 1, 1));
        assertTrue(PinContact.touches(new Vec(.3, 0, -1.2), forward, 1, 1));
    }

    @Test void frontOverlapAndEscapedLandingAreNotContact() {
        assertFalse(PinContact.touches(new Vec(0, 0, 1), forward, 1, 1));
        assertFalse(PinContact.touches(new Vec(0, 0, -.9), forward, 1, 1));
        assertFalse(PinContact.touches(new Vec(0, 0, -1.3), forward, 1, 1));
        assertFalse(PinContact.touches(new Vec(0, .1, -1), forward, 1, 1));
    }

    @Test void ContactToleranceScalesWithTheSmallerBody() {
        assertTrue(PinContact.touches(new Vec(0, 0, -.6), forward, .5, .5));
        assertFalse(PinContact.touches(new Vec(0, 0, -.7), forward, .5, .5));
    }

    /** A body landed exactly on its aimed rear tangent still counts as contact even after the peer turns a little
     *  in place (the peer's own forward direction moving past the landing point), but not after turning far enough
     *  to put the landing squarely in front of it (review 12-07). */
    @Test void aPeersSmallTurnAfterLandingStillCounts() {
        assertTrue(PinContact.touches(new Vec(0, 0, -1), new Vec(.2, 0, .98), 1, 1));
        assertFalse(PinContact.touches(new Vec(0, 0, -1), new Vec(0, 0, -1), 1, 1));
    }
}
