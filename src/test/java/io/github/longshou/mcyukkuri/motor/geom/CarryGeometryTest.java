package io.github.longshou.mcyukkuri.motor.geom;

import io.github.longshou.mcyukkuri.headwear.HullBounds;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarryGeometryTest {
    @Test void childOffHullFootprintStillLiftsAboveWater() {
        double hull = 64 + HullBounds.surface(HullBounds.RADIUS + .2);
        assertTrue(Double.isNaN(hull), "a child outside the hull has no surface beneath it");
        assertEquals(64.3, CarryGeometry.liftHeight(63.8, 64, hull, .3), 1e-9);
        assertEquals(64.6, CarryGeometry.liftHeight(63.8, 64, 64.3, .3), 1e-9);
        assertEquals(65, CarryGeometry.liftHeight(65, 64, hull, .3), 1e-9);
    }

    @Test void transferClearsTheCarrierAndDescendsOnlyAboveItsDestination() {
        var from = new Vec(10, 0, -1);
        var root = new Vec(6.93, 9.33, -2.52);
        for (var to : List.of(new Vec(2, 0, -8), new Vec(0, 10.6, 0))) {
            double height = to.y() + 4;
            Vec previous = from;
            for (int i = 0; i <= 1000; i++) {
                double tick = i * 50.0 / 1000;
                var p = CarryGeometry.transfer(from, to, root, CarryGeometry.BODY_LOW, CarryGeometry.BODY_HIGH,
                        2, height, tick, 19, 34, 50);
                assertFalse(p.y() < CarryGeometry.BODY_HIGH.y() && p.x() > CarryGeometry.BODY_LOW.x() - 2 + 1e-9
                        && p.x() < CarryGeometry.BODY_HIGH.x() + 2 - 1e-9 && p.z() > CarryGeometry.BODY_LOW.z() - 2 + 1e-9
                        && p.z() < CarryGeometry.BODY_HIGH.z() + 2 - 1e-9, "body intersection at " + p);
                assertTrue(Math.hypot(p.sub(previous).hlen(), p.y() - previous.y()) < .2, "continuous path at " + p);
                // Over the destination by the first third of the descent, still high above it until then.
                if (tick >= 34 + 16 / 3.0) { assertEquals(to.x(), p.x(), 1e-9); assertEquals(to.z(), p.z(), 1e-9); }
                else if (tick >= 34) assertTrue(p.y() - to.y() > .7 * (height - to.y()), "descends only near its destination at " + p);
                previous = p;
            }
            assertEquals(to, previous);
        }
    }
    @Test void raisedAndSideHeldBodiesClearTheCarrierWhileCrossingItsFaceDoesNot() {
        assertTrue(CarryGeometry.clearsBody(new Vec(11.7, 3.7, -4.2), 2.24, 3.36));
        assertTrue(CarryGeometry.clearsBody(new Vec(2, 10.6, 0), 2.24, 3.36));
        assertFalse(CarryGeometry.clearsBody(new Vec(5, 3.7, -4.2), 2.24, 3.36));
        assertTrue(CarryGeometry.clearsBody(new Vec(2, 1, -8), 2.24, 3.36));
    }
    @Test void braidReachUsesTheNearestBodyPointAndTheActualChainLength() {
        var root = new Vec(0, 1, 0);
        var low = new Vec(1, 0, -.1); var high = new Vec(1.2, .3, .1);
        assertEquals(Math.hypot(1, .7) - 1.3, CarryGeometry.reachGap(root, low, high, 1.3), 1e-9);
        assertTrue(CarryGeometry.reachGap(root, low, high, 1.3) < 0);
        assertTrue(CarryGeometry.reachGap(root, low, high, 1.2) > 0);
    }

    @Test void releaseConvergesAtPinnedAndUnpinnedFeetWithoutAcceptingHorizontalError() {
        var endpoint = new Vec(1, 0, 2);
        for (double support : new double[]{0, .04}) {
            double previous = Double.POSITIVE_INFINITY;
            for (int tick = 0; tick <= 10; tick++) {
                var feet = new Vec(1, support + (1 - tick / 10.0), 2);
                double remaining = CarryGeometry.releaseRemaining(feet, endpoint, support);
                assertTrue(remaining < previous);
                previous = remaining;
            }
            assertEquals(0, previous);
            assertEquals(.1, CarryGeometry.releaseRemaining(new Vec(1.1, support, 2), endpoint, support), 1e-9);
        }
        assertEquals(.04, CarryGeometry.releaseRemaining(new Vec(1, .04, 2), endpoint, 0), 1e-9,
                "the old unpinned endpoint never reached the .02 release tolerance");
    }


    @Test void sameBearingNeverSweepsAFullCircle() {
        for (double z : new double[]{-1, 1}) assertEquals(0, CarryGeometry.frontTurn(1, z, 2, z * 2));
    }

    @Test void liveMouthBlendIsContinuousAtLiftEndAndLoweringStart() {
        assertEquals(0, CarryGeometry.mouthBlend(0, 0));
        assertEquals(1, CarryGeometry.mouthBlend(1, 0));
        assertEquals(0, CarryGeometry.mouthBlend(1, 1));
        // With a 0.25-block mismatch between static seat and live lip, neither handoff may snap.
        double lipDelta = .25;
        assertEquals(lipDelta, lipDelta * CarryGeometry.mouthBlend(1 - 1e-6, 0), 1e-9);
        assertEquals(lipDelta, lipDelta * CarryGeometry.mouthBlend(1, 1e-6), 1e-9);
    }

    @Test void sweepTakesTheFrontEvenWhenTheRearArcIsShorter() {
        double turn = CarryGeometry.frontTurn(1, 1, -1, 1);
        assertTrue(Math.abs(turn) > Math.PI);
        assertTrue(CarryGeometry.swing(0, 0, 1, 1, -1, 1, turn, .5).z() < 0);
        assertTrue(CarryGeometry.swing(0, 0, 1, 1, -1, 1, CarryGeometry.otherTurn(turn), .5).z() > 0);
    }

    @Test void bothArcsKeepThePickupAndSetDown() {
        double front = CarryGeometry.frontTurn(2, -3, -4, -1);
        for (double turn : new double[]{front, CarryGeometry.otherTurn(front)}) {
            var start = CarryGeometry.swing(7, -2, 9, -5, 3, -3, turn, 0);
            var end = CarryGeometry.swing(7, -2, 9, -5, 3, -3, turn, 1);
            assertEquals(9, start.x(), 1e-9); assertEquals(-5, start.z(), 1e-9);
            assertEquals(3, end.x(), 1e-9); assertEquals(-3, end.z(), 1e-9);
        }
    }

    @Test void mouthLiftClearsTheHostBeforeCrossingAndArrivesAtTheLips() {
        var from = new Vec(0, 1, 0);
        var to = new Vec(2, .5, 0);
        double length = CarryGeometry.liftLength(from, to, 2);
        assertEquals(from, CarryGeometry.liftPoint(from, to, 2, 0));
        assertEquals(2, CarryGeometry.liftPoint(from, to, 2, (1 + 1.5) / length).y(), 1e-9, "held at the top while crossing");
        assertEquals(0, CarryGeometry.liftPoint(from, to, 2, .5 / length).x(), 1e-9, "straight up at first");
        assertEquals(to, CarryGeometry.liftPoint(from, to, 2, 1));
    }

    /** User 2026-11-05: no move-pause-move. Each route moves without a stop between its start and its end and never jumps. */
    @Test void routesMoveContinuouslyThroughTheirJoins() {
        var from = new Vec(10, 0, -1); var to = new Vec(2, 0, -8); var root = new Vec(6.93, 9.33, -2.52);
        int n = 2000;
        Vec previous = null, step = null;
        for (int i = 0; i <= n; i++) {
            double tick = i * 50.0 / n;
            var p = CarryGeometry.transfer(from, to, root, CarryGeometry.BODY_LOW, CarryGeometry.BODY_HIGH, 2, 4, tick, 19, 34, 50);
            if (previous != null) {
                var d = p.sub(previous);
                double speed = Math.sqrt(d.x() * d.x() + d.y() * d.y() + d.z() * d.z()) * n / 50;
                if (tick > 1 && tick < 49) assertTrue(speed > .02, "stopped at tick " + tick);
                if (step != null) assertTrue(Math.sqrt(Math.pow(d.x() - step.x(), 2) + Math.pow(d.y() - step.y(), 2) + Math.pow(d.z() - step.z(), 2))
                        < .02, "velocity jumps at tick " + tick);
                step = d;
            }
            previous = p;
        }
        var a = new Vec(0, 1, 0); var b = new Vec(2, .5, 0);
        previous = null;
        for (int i = 0; i <= n; i++) {
            var p = CarryGeometry.liftPoint(a, b, 2, i / (double) n);
            if (previous != null && i > n / 50 && i < n - n / 50) {
                var d = p.sub(previous);
                assertTrue(Math.sqrt(d.x() * d.x() + d.y() * d.y() + d.z() * d.z()) * n > .05, "lift stopped at " + i);
            }
            previous = p;
        }
        var k = CarryGeometry.phases(.5, .3, .7);
        assertArrayEquals(new double[]{1, .5, 0}, k, 1e-9);
    }

    @Test void mouthMotionDurationFollowsDistanceAndAbility() {
        assertEquals(10, CarryGeometry.motionTicks(.5, .05));
        assertEquals(20, CarryGeometry.motionTicks(1, .05));
        assertEquals(40, CarryGeometry.motionTicks(1, .025));
        var from = new Vec(0, 0, 0);
        var to = new Vec(0, .5, 0);
        assertEquals(to, CarryGeometry.liftPoint(from, to, .5, 1));
    }

    @Test void headReleaseLiftsClearEvenWhenHeadSeatDipsBelowStaticBodyTop() {
        double bodyTop = CarryGeometry.BODY_HIGH.y();
        // Non-head transfers keep the original max(fromY, toY + childHeight) ceiling.
        assertEquals(12.6, CarryGeometry.transferHeight(0, 10.6, 2.0, false, bodyTop), 1e-9);
        assertEquals(9.31, CarryGeometry.transferHeight(9.31, 0, 1.92, false, bodyTop), 1e-9);
        // Taking a baby off a carrier's head lifts above bodyTop even when a walk squash dips fromY slightly below 9.6.
        var from = new Vec(1.6, 9.31, -4.6);
        var to = new Vec(8.51, 0, -4.21);
        var root = new Vec(6.93, 9.33, -2.52);
        double height = CarryGeometry.transferHeight(from.y(), to.y(), 1.92, true, bodyTop);
        assertTrue(height > bodyTop + 1.0 && height < 12.0, "expected gentle lift above bodyTop, got " + height);
        // Every one of Release's 6 lowering samples along braid_head_take clears the carrier body top/sides.
        int ticks = 28, upEnd = 8, overEnd = 17;
        for (int i = 1; i <= 6; i++) {
            var p = CarryGeometry.transfer(from, to, root, CarryGeometry.BODY_LOW, CarryGeometry.BODY_HIGH,
                    1.6, height, ticks * i / 6.0, upEnd, overEnd, ticks);
            assertTrue(CarryGeometry.clearsBody(p, 1.28, 1.92), "sample " + i + " intersected carrier body at " + p);
        }
    }
}
