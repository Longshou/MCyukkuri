package io.github.longshou.mcyukkuri.motor.geom;

import java.util.function.DoubleBinaryOperator;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightCourseTest {
    @Test void airborneOverlapCannotCoastOffTheWt06EdgeAfterContactEnds() {
        double x = -347.795, y = 64.361, z = 291.83;
        double inertia = -.012;
        double drop = FlightCourse.safeDrop(3, 1, 1);
        var step = new FlightCourse.Shove((dx, dz, driftX, driftZ) ->
                Double.isFinite(FlightCourse.landingAfter(x, y, z, x + driftX, z + driftZ, drop,
                        (px, pz) -> px >= -348 ? 64 : -60)));
        assertTrue(step.choose(0, -.015, 0, inertia, 0));
        assertEquals(0, step.x());
        assertNotEquals(0, step.z());
        assertTrue(x + (step.x() + inertia) / (1 - Ballistic.AIR_DRAG) >= -348);
    }

    @Test void shoveCanDescendASafeStepAndBracesAtAnUnsupportedCorner() {
        double drop = FlightCourse.safeDrop(3, .1, 1);
        double[] floor = {63};
        var shove = new FlightCourse.Shove((dx, dz, driftX, driftZ) ->
                Double.isFinite(FlightCourse.landingAfter(.99, 64, .99, .99 + driftX, .99 + driftZ, drop,
                        (x, z) -> x < 1 && z < 1 ? 64 : floor[0])));
        assertTrue(shove.choose(0, .03, .03, 0, 0));
        var right = new FlightCourse.Direction(.03, .03).rotate(Math.toDegrees(.5));
        assertEquals(right.x(), shove.x(), 1e-12);
        assertEquals(right.z(), shove.z(), 1e-12);
        floor[0] = -60;
        assertFalse(shove.choose(1, .03, .03, 0, 0));
        assertEquals(0, shove.x());
        assertEquals(0, shove.z());
    }

    @Test void positiveXWallAndPositiveZDropLeaveTheNegativeZProjectionOpen() {
        var shove = new FlightCourse.Shove((dx, dz, driftX, driftZ) -> dx <= 0 && driftZ <= 0);
        assertTrue(shove.choose(0, .03, 0, 0, 0));
        assertEquals(0, shove.x());
        assertEquals(-.03 * Math.sin(.5), shove.z(), 1e-12);
    }

    @Test void aThirdBodyBlocksANewOverlapAndAllowsMotionOutOfAnExistingOne() {
        assertFalse(FlightCourse.clearsNeighbour(false, .1, 0, .03, 0));
        assertFalse(FlightCourse.clearsNeighbour(true, .1, 0, -.03, 0));
        assertTrue(FlightCourse.clearsNeighbour(true, .1, 0, 0, -.03));
        var shove = new FlightCourse.Shove((dx, dz, driftX, driftZ) ->
                FlightCourse.clearsNeighbour(true, 0, -.2, dx, dz));
        assertTrue(shove.choose(0, .03, 0, 0, 0));
        assertTrue(shove.x() > 0 && shove.z() < 0);
    }

    @Test void repeatedRecoilCallbacksShareOneBudgetAcrossDirectionsAndRestartNextTick() {
        boolean[] open = {false};
        var shove = new FlightCourse.Shove((dx, dz, driftX, driftZ) -> open[0]);
        double cap = SeparationStep.SHOVE * SeparationStep.MAX_YIELD;
        assertFalse(shove.choose(10, cap, 0, 0, 0));
        open[0] = true;
        double total = 0;
        for (int i = 1; i <= 20; i++) {
            double strength = Math.min(i * .01, .05);
            shove.choose(10, i % 2 == 0 ? -strength : 0, i % 2 == 0 ? 0 : strength, 0, 0);
            total += Math.hypot(shove.x(), shove.z());
            assertEquals(strength, total, 1e-12);
        }
        assertTrue(shove.choose(11, 2 * cap, 0, 0, 0));
        assertEquals(cap, Math.hypot(shove.x(), shove.z()), 1e-12);
        assertTrue(shove.remaining(11, 2 * cap) <= 1e-12);
    }

    @Test void crossingTheThreatIsRejectedEvenWithADistantEndpoint() {
        var away = FlightCourse.awayUnit(2, 0, 0, 0, 0);
        assertEquals(Double.NEGATIVE_INFINITY, FlightCourse.scoreCandidate(2, 0, -8, 0, 0, 0, away));
        assertTrue(FlightCourse.passesNearThreat(2, 0, 2, 0, 0, 0, 3.8));
        assertTrue(FlightCourse.passesNearThreat(.2, 0, -4, 0, 0, 0, 3.8));
        assertFalse(FlightCourse.passesNearThreat(.2, 0, .2, 4, 0, 0, 3.8));
        assertTrue(FlightCourse.scoreCandidate(2, 0, 10, 0, 0, 0, away)
                > FlightCourse.scoreCandidate(2, 0, 6, 6, 0, 0, away));
    }

    @Test void commitUntilArrivalStallFlankOrTwoSeconds() {
        var dir = FlightCourse.awayUnit(0, 0, 0, 0, 0);
        assertFalse(FlightCourse.shouldReplan(39, false, false, dir, dir.rotate(50)));
        assertTrue(FlightCourse.shouldReplan(40, false, false, dir, dir));
        assertTrue(FlightCourse.shouldReplan(1, false, false, dir, dir.rotate(80)));
        assertTrue(FlightCourse.shouldReplan(1, true, false, dir, dir));
        assertTrue(FlightCourse.shouldReplan(1, false, true, dir, dir));
    }

    @Test void dropLimitFollowsBodySizeAndCannotExceedTheDamageFreeFall() {
        double baby = FlightCourse.safeDrop(3, .10, 1);
        double adult = FlightCourse.safeDrop(3, 1.4, 1);
        assertEquals(64, FlightCourse.landingAfter(0, 64.5, 0, 1, 0, baby, (x,z) -> 64));
        assertEquals(64, FlightCourse.landingAfter(0, 65, 0, 1, 0, baby, (x,z) -> 64));
        assertEquals(Double.NEGATIVE_INFINITY, FlightCourse.landingAfter(0, 65.5, 0, 1, 0, baby, (x,z) -> 64));
        assertEquals(61, FlightCourse.landingAfter(0, 64, 0, 1, 0, adult, (x,z) -> 61));
        assertEquals(Double.NEGATIVE_INFINITY, FlightCourse.landingAfter(0, 64, 0, 1, 0, adult, (x,z) -> 60.99));
    }

    @Test void aBodyPerchedPastAnEdgeMayStepWhileItsSoleStaysButNotStepOff() {
        // A column four blocks high ending at x=0; the body's middle hangs .39 past it, its .8 wide sole still on by .01.
        DoubleBinaryOperator floor = (x, z) -> x < 0 ? 68 : 64;
        assertFalse(FlightCourse.leadsOff(.39, 68, 0, .33, 0, 3, floor, () -> true), "the way back");
        assertTrue(FlightCourse.leadsOff(.39, 68, 0, .45, 0, 3, floor, () -> false), "past the last of the sole");
        assertTrue(FlightCourse.leadsOff(-.2, 68, 0, .1, 0, 3, floor, () -> true), "a body on its middle never walks out over the drop");
    }

    @Test void aSafeFarBankDoesNotHideAHoleOrFluidInTheMiddle() {
        for (double bottom : new double[]{-60, Double.NEGATIVE_INFINITY}) {
            assertEquals(Double.NEGATIVE_INFINITY, FlightCourse.landingAfter(0, 64, 0, 3, 0, 3,
                    (x,z) -> x >= 1 && x < 2 ? bottom : 64));
        }
        assertEquals(62, FlightCourse.landingAfter(.5, 64, 0, 2.5, 0, 1, (x,z) -> 64 - Math.floor(x)));
    }

    @Test void actualTurnOffTheHd04PadIsBlockedButTheStepAlongTheBrinkIsSafe() {
        DoubleBinaryOperator floor = (x,z) -> x < 33 ? 64 : -60;
        assertEquals(Double.NEGATIVE_INFINITY, FlightCourse.landingAfter(32.95450, 64, 525.18513, 33.09297, 525.14621, 3, floor));
        assertEquals(64, FlightCourse.landingAfter(32.95450, 64, 525.18513, 32.95450, 525.14621, 3, floor));
    }

    @Test void pickFanClearsWalledPenViaClearFanAndRespectsGridRoundedTargetDistance() {
        // Walled pen: corpse at (0, 64, 0), body at (-2, 64, 2) near the west/south walls (x >= -4.0, z <= 5.5).
        // Straight-away and +/-25..+/-100 either hit the walls or land inside the 5.5-block smell radius,
        // while the -110 deg ray in CLEAR_FAN clears both the threat corridor and the 5.5-block radius.
        var away = FlightCourse.awayUnit(-2, 2, 0, 0, 0);
        FlightCourse.FloorProbe pen = (x, z) -> (x >= -4.0 && z <= 5.5) ? new FlightCourse.Stand(x, 64, z) : null;
        FlightCourse.RouteProbe<FlightCourse.Stand> direct = stand ->
                new FlightCourse.Routed<>(stand, Math.floor(stand.x()) + .5, stand.y(), Math.floor(stand.z()) + .5);
        // Without minClear, the ordinary fan picks a short stub against the fence inside the 5.5-block smell radius.
        var stub = FlightCourse.pickFan(-2, 2, 0, 64, 0, 7.5, away, FlightCourse.FAN, 0, pen, direct);
        assertNotNull(stub);
        assertTrue(Math.hypot(Math.floor(stub.x()) + .5, Math.floor(stub.z()) + .5) < 5.5);
        // With CLEAR_FAN and minClear = 5.5, the short stub is rejected and the -110 deg exit clears the smell.
        var escaped = FlightCourse.pickFan(-2, 2, 0, 64, 0, 7.5, away, FlightCourse.CLEAR_FAN, 5.5, pen, direct);
        assertNotNull(escaped);
        assertTrue(Math.hypot(Math.floor(escaped.x()) + .5, Math.floor(escaped.z()) + .5) >= 5.5);

        // Flat corridor grid-rounding boundary: danger at (0.5, 64, 0.5), start at (1.6, 64, 0.5), clear=5.908, reach=7.908.
        // Stride 1.0 hits the far wall (> 6.7); stride 0.6 lands at x=6.345 (5.845 < 5.908), whose real rounded cell centre is (6.5, 64, 0.5) (6.0 >= 5.908).
        var corridorAway = FlightCourse.awayUnit(1.6, 0.5, 0.5, 0.5, 0);
        FlightCourse.FloorProbe corridor = (x, z) -> (x >= 0.5 && x <= 6.7 && Math.abs(z - 0.5) <= 0.5)
                ? new FlightCourse.Stand(x, 64, z) : null;
        FlightCourse.RouteProbe<String> rounded = stand ->
                new FlightCourse.Routed<>("cell6", Math.floor(stand.x()) + .5, 64, Math.floor(stand.z()) + .5);
        assertEquals("cell6", FlightCourse.pickFan(1.6, 0.5, 0.5, 64, 0.5, 7.908, corridorAway,
                FlightCourse.CLEAR_FAN, 5.908, corridor, rounded));

        // 3D distance: a target on a ledge 4 blocks higher is >= 5.5 in 3D (sqrt(4.4^2 + 4^2) = 5.95) even when horizontally 4.4 blocks away.
        FlightCourse.FloorProbe ledge = (x, z) -> (x >= 0 && x <= 4.5 && Math.abs(z) <= 0.5)
                ? new FlightCourse.Stand(x, 68, z) : null;
        FlightCourse.RouteProbe<String> high = stand -> new FlightCourse.Routed<>("ledge", stand.x(), 68, stand.z());
        assertEquals("ledge", FlightCourse.pickFan(1.1, 0, 0, 64, 0, 5.5, corridorAway,
                FlightCourse.CLEAR_FAN, 5.5, ledge, high));
    }
}
