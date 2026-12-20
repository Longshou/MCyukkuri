package io.github.longshou.mcyukkuri.motor.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ContactStandTest {
    private static final double CLEARANCE = .015;

    @Test void coreHalfKeepsCourtRearOutsideBlockedBoxAtEveryBearing() {
        double[][] pairs = {{.8, .8}, {.9, .7}, {.7, .95}, {1.2, .8}};
        for (var pair : pairs) {
            double actorW = pair[0], peerW = pair[1];
            double dist = ContactStand.courtRear(peerW, actorW);
            for (int deg = 0; deg < 360; deg += 15) {
                double rad = Math.toRadians(deg);
                double dx = Math.cos(rad) * dist, dz = Math.sin(rad) * dist;
                double core = ContactStand.coreHalf(actorW, peerW, dx, dz, CLEARANCE);
                if (core >= 0) {
                    double blocked = core + actorW * .5 + CLEARANCE;
                    assertTrue(Math.max(Math.abs(dx), Math.abs(dz)) > blocked,
                            "stand inside blocked box at deg=" + deg + " actorW=" + actorW + " peerW=" + peerW);
                }
            }
        }
    }

    @Test void coreHalfCapsAtPeerHalfWidthWhenStandIsFar() {
        assertEquals(.4, ContactStand.coreHalf(.8, .8, 2.0, 0, CLEARANCE), 1e-9);
    }

    @Test void coreHalfReturnsNegativeWhenPointCoreWouldEncloseStand() {
        assertTrue(ContactStand.coreHalf(.8, .8, .2, .2, CLEARANCE) < 0);
    }
}
