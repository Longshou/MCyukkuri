package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.coordination.DeadlineMap;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.NestSurvey;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Task;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PredatorFlightTest {
    /** A withdraw must carry the dive's own momentum forward, never reverse it (user 12-07: "立马一百八十度回头转身...不像生物"). */
    @Test void theWithdrawArcContinuesTheHeadingInsteadOfReversingIt() {
        Vec heading = new Vec(1, 0, 0);
        Vec unrelatedFacing = new Vec(0, 0, 1);
        Vec arc = PredatorFlight.withdrawArcPoint(heading, unrelatedFacing, 1, 10);
        // The arc's forward component must agree with the heading (positive dot product), never its reverse.
        assertTrue(arc.x() * heading.x() + arc.z() * heading.z() > 0, "arc " + arc + " does not continue the heading");
        // It is not a straight line back along the heading either: there is a real lateral (banking) component.
        assertNotEquals(0, arc.z(), 1e-9, "arc " + arc + " has no bank");
    }

    @Test void theWithdrawArcBanksToTheRequestedSide() {
        Vec heading = new Vec(1, 0, 0);
        Vec right = PredatorFlight.withdrawArcPoint(heading, heading, 1, 10);
        Vec left = PredatorFlight.withdrawArcPoint(heading, heading, -1, 10);
        assertEquals(-left.z(), right.z(), 1e-9);
        assertTrue(right.z() != 0);
    }

    @Test void theWithdrawArcFallsBackToFacingWhenMomentumIsNearZero() {
        Vec facing = new Vec(0, 0, 1);
        Vec arc = PredatorFlight.withdrawArcPoint(new Vec(0, 0, 0), facing, 1, 10);
        assertTrue(arc.x() * facing.x() + arc.z() * facing.z() > 0, "arc " + arc + " ignores the fallback facing");
    }

    @Test void theWithdrawArcNeverExceedsItsOwnDistanceByMuch() {
        Vec heading = new Vec(.6, 0, .8); // a non-axis-aligned heading
        Vec arc = PredatorFlight.withdrawArcPoint(heading, heading, 1, 10);
        assertTrue(arc.hlen() <= 10, "arc " + arc + " (" + arc.hlen() + ") overshoots the withdraw distance");
    }

    /** Braking velocity during CONTACT_HOLD must never reverse the pull-out arc when the stoop heading was recorded. */
    @Test void pullOutHeadingPrefersRecordedStoopOverBrakedVelocity() {
        Vec approach = new Vec(1, 0, 0);
        Vec brakedReverse = new Vec(-.15, 0, 0);
        Vec chosen = PredatorFlight.pullOutHeading(approach, brakedReverse);
        Vec arc = PredatorFlight.withdrawArcPoint(chosen, brakedReverse, 1, 6);
        assertTrue(arc.x() > 0, "braked velocity reversed the pull-out arc: " + arc);
        assertEquals(brakedReverse, PredatorFlight.pullOutHeading(null, brakedReverse));
    }

    @Test void swatLeadDistanceTracksFlightPaceAndStaysInBounds() {
        double slow = PredatorFlight.swatLeadDistance(.16, 9);
        double fast = PredatorFlight.swatLeadDistance(.25, 9);
        assertTrue(fast > slow, "faster sweep needs a longer windup lead");
        assertTrue(slow >= 1.1 && slow <= 2.5);
        assertTrue(fast >= 1.1 && fast <= 2.5);
        assertEquals(1.1, PredatorFlight.swatLeadDistance(.05, 9), 1e-9);
        assertEquals(2.5, PredatorFlight.swatLeadDistance(.40, 9), 1e-9);
    }

    @Test void flankHeadingPassesTargetOnRightWingWithZeroLateralError() {
        Vec from = new Vec(0, 0, 0), target = new Vec(3, 0, 1);
        double apart = .73;
        Vec line = PredatorFlight.flankHeading(from, target, apart, null);
        assertEquals(1.0, line.hlen(), 1e-9);
        Vec out = new Vec(line.z(), 0, -line.x());
        Vec flank = target.add(out.scale(apart));
        double latErr = Math.abs((from.x() - flank.x()) * out.x() + (from.z() - flank.z()) * out.z());
        assertEquals(0.0, latErr, 1e-9, "tangent ray must lie on the target's left flank line");
        double targetOnRight = (target.x() - from.x()) * (-out.x()) + (target.z() - from.z()) * (-out.z());
        assertEquals(apart, targetOnRight, 1e-9, "target must sit at distance apart on the right wing");
        // Inside the flank circle, preserve the fallback heading instead of snapping onto the centreline.
        Vec fb = new Vec(0, 0, 1);
        Vec close = PredatorFlight.flankHeading(new Vec(0, 0, 0), new Vec(.4, 0, 0), apart, fb);
        assertEquals(0.0, close.x(), 1e-9);
        assertEquals(1.0, close.z(), 1e-9);
    }

    @Test void claimingAHomeChecksItsPadBeforeContinuingToPerchSelection() {
        assertEquals(Task.CLEAR_PAD, NestSurvey.CLAIMED_HOME.chooseWork(() -> true));
        assertEquals(Task.NONE, NestSurvey.CLAIMED_HOME.chooseWork(() -> false));
    }

    @Test void surveyingWithoutAClaimDoesNotCheckThePadAgain() {
        assertEquals(Task.FOUND, NestSurvey.FOUNDING_SITE.chooseWork(() -> fail("no home claimed")));
        assertEquals(Task.NONE, NestSurvey.UNAVAILABLE.chooseWork(() -> fail("no home claimed")));
    }

    @Test void familyFlightsLandOnTheSameReserveAsPatrol() {
        for (var task : new PredatorFlight.Task[]{PredatorFlight.Task.DELIVER,PredatorFlight.Task.VISIT_YOUNG,
                PredatorFlight.Task.CARRY_YOUNG,PredatorFlight.Task.BROOD_FLIGHT,PredatorFlight.Task.PATROL,PredatorFlight.Task.RETURN}) {
            assertFalse(task.needsLanding(15));
            assertTrue(task.needsLanding(14.99));
        }
        assertFalse(PredatorFlight.Task.LAND.needsLanding(10));
        assertFalse(PredatorFlight.Task.GUARD_YOUNG.needsLanding(10));
        assertFalse(PredatorFlight.Task.GUARD_YOUNG.timedOut(2000));
        assertTrue(PredatorFlight.Task.SEARCH_PREY.needsLanding(14.99));
        assertFalse(PredatorFlight.Task.SEARCH_PREY.needsLanding(15));
    }

    @Test void aerialSearchOrbitCirclesTheLastSeenSpotFromApproachSide() {
        Vec spot = new Vec(10, 64, -4);
        Vec approach = new Vec(22, 66, -4);
        List<Vec> orbit = PredatorFlight.searchOrbit(spot, approach, 2.5);
        assertEquals(4, orbit.size());
        for (Vec wp : orbit) {
            assertEquals(66.5, wp.y(), 1e-9);
            double r = Math.hypot(wp.x() - spot.x(), wp.z() - spot.z());
            assertTrue(r >= 2.9 && r <= 4.3, "orbit radius " + r + " outside 3.0..4.2");
        }
        // First waypoint curves 90 deg from approach side (+X -> +Z), never reversing straight back through approach.
        assertEquals(spot.x(), orbit.get(0).x(), 1e-6);
        assertTrue(orbit.get(0).z() > spot.z());
    }
    @Test void anEarlyFlightRefusalBlocksTheSameVisitUntilItsDeadline() {
        var refused = new DeadlineMap<PredatorFlight.Visit>();
        var child = new UUID(0, 1);
        var firstStand = new PredatorFlight.Visit(child, 481, 482);
        var secondStand = new PredatorFlight.Visit(child, 481, 483);
        long retryAt = PredatorFlight.visitRetryAt(1061, 61);
        assertEquals(1801, retryAt);
        refused.put(firstStand, retryAt);
        assertTrue(refused.active(firstStand, 1062));
        assertTrue(refused.active(firstStand, 1800));
        assertFalse(refused.active(firstStand, 1801));
        assertFalse(refused.active(secondStand, 1062));
        refused.put(secondStand, PredatorFlight.visitRetryAt(1122, 61));
        assertTrue(refused.active(firstStand, 1123));
        assertTrue(refused.active(secondStand, 1123));
    }

    /** A first flight must be a visible circuit, not a hop to the next branch (user 12-11: "这个试飞太短了，根据飞行能力绕一圈"). */
    @Test void aStrongerFledglingFliesAWiderHigherLongerCircle() {
        Vec centre = new Vec(0, 70, 0), heading = new Vec(3, 70, 0);
        List<Vec> weak = PredatorFlight.firstFlightCircuit(centre, heading, .2);
        List<Vec> strong = PredatorFlight.firstFlightCircuit(centre, heading, .9);
        assertTrue(strong.size() >= 4 && strong.size() <= 6, "a circuit is 4-6 ring points");
        assertTrue(weak.size() >= 4 && weak.size() <= 6);
        assertTrue(strong.size() > weak.size(), "more practised wings take the ring in more legs");
        double weakRadius = PredatorFlight.firstFlightRadius(.2), strongRadius = PredatorFlight.firstFlightRadius(.9);
        assertTrue(strongRadius > weakRadius);
        assertEquals(3, PredatorFlight.firstFlightRadius(0), 1e-9);
        assertEquals(7, PredatorFlight.firstFlightRadius(1), 1e-9);
        assertEquals(1, PredatorFlight.firstFlightLift(0), 1e-9);
        assertEquals(2.2, PredatorFlight.firstFlightLift(1), 1e-9);
        for (var point : strong) {
            assertEquals(strongRadius, Math.hypot(point.x() - centre.x(), point.z() - centre.z()), 1e-9,
                    "every ring point keeps the capability's radius");
            assertEquals(centre.y() + PredatorFlight.firstFlightLift(.9), point.y(), 1e-9,
                    "the whole circuit is flown at one clearance height");
        }
    }

    /** The ring must be flyable by the engine's own sweep: its legs stay inside the eight-block direct-sweep limit. */
    @Test void everyCircuitLegIsAShortFlyableSweep() {
        Vec centre = new Vec(0, 70, 0), heading = new Vec(1, 70, 0);
        for (double capability : new double[]{0, .35, .65, 1}) {
            List<Vec> circuit = PredatorFlight.firstFlightCircuit(centre, heading, capability);
            for (int i = 0; i < circuit.size(); i++) {
                Vec from = circuit.get(i), to = circuit.get((i + 1) % circuit.size());
                double leg = Math.hypot(from.x() - to.x(), from.z() - to.z());
                assertTrue(leg <= 8, "leg " + i + " of a capability-" + capability + " circuit is " + leg + " blocks");
            }
        }
    }

    /** The ring starts one leg past the launch bearing and comes back round to that side, where the landing branch is. */
    @Test void theCircuitStartsOnTheTakeoffSideAndReturnsToIt() {
        Vec centre = new Vec(0, 70, 0);
        double radius = PredatorFlight.firstFlightRadius(1);
        List<Vec> east = PredatorFlight.firstFlightCircuit(centre, new Vec(5, 70, 0), 1);
        List<Vec> north = PredatorFlight.firstFlightCircuit(centre, new Vec(0, 70, -5), 1);
        assertEquals(Math.PI / 3, Math.atan2(east.getFirst().z(), east.getFirst().x()), 1e-9);
        assertEquals(-Math.PI / 2 + Math.PI / 3, Math.atan2(north.getFirst().z(), north.getFirst().x()), 1e-9);
        assertEquals(radius, east.getLast().x(), 1e-9);
        assertEquals(0, east.getLast().z(), 1e-9);
        assertEquals(0, north.getLast().x(), 1e-9);
        assertEquals(-radius, north.getLast().z(), 1e-9);
    }

    @Test void aFirstFlightCircuitKeepsItsOwnTimeBudgetForTheWholeRing() {
        assertFalse(PredatorFlight.Task.FIRST_FLIGHT.timedOut(PredatorFlight.FIRST_FLIGHT_LIMIT));
        assertTrue(PredatorFlight.Task.FIRST_FLIGHT.timedOut(PredatorFlight.FIRST_FLIGHT_LIMIT + 1));
        assertTrue(PredatorFlight.FIRST_FLIGHT_LIMIT > PredatorFlight.OTHER_TASK_LIMIT);
        // Low energy never forces a first flight down mid-circle: only the rest line lands a flying task.
        assertFalse(PredatorFlight.Task.FIRST_FLIGHT.needsLanding(0));
    }

    @Test void aTimedOutGroundVisitPausesOnlyItsOwnCondition() {
        assertFalse(PredatorFlight.Task.VISIT_YOUNG.timedOut(800));
        assertTrue(PredatorFlight.Task.VISIT_YOUNG.timedOut(801));
        var refused = new DeadlineMap<PredatorFlight.Visit>();
        var visit = new PredatorFlight.Visit(new UUID(0, 1), 481, 482);
        long retryAt = PredatorFlight.visitRetryAt(1801, 801);
        assertEquals(2601, retryAt);
        refused.put(visit, retryAt);
        assertTrue(refused.active(visit, 2600));
        assertFalse(refused.active(new PredatorFlight.Visit(new UUID(0, 2), 481, 482), 1802));
        assertFalse(refused.active(new PredatorFlight.Visit(visit.child(), 480, 482), 1802));
        assertFalse(refused.active(visit, 2601));
    }

    /** A fledgling's first flight is a range of its own practice, energy and boldness, not one fixed outcome. */
    @Test void aFirstFlightReserveGrowsWithPracticeAndShrinksWithEnergy() {
        // Lift over gravity of 1.063 at 95 energy, falling with the square root of energy: it holds down to 95 / 1.063^2.
        java.util.function.DoubleFunction<java.util.function.DoubleUnaryOperator> lift =
                top -> e -> top * Math.sqrt(e / 95);
        assertEquals(0, PredatorFlight.wingReserve(95, lift.apply(1)), 1e-9);
        assertEquals(0, PredatorFlight.wingReserve(95, lift.apply(.9)), 1e-9);
        assertTrue(PredatorFlight.wingReserve(95, lift.apply(1.2)) > PredatorFlight.wingReserve(95, lift.apply(1.063)));
        assertTrue(PredatorFlight.wingReserve(95, lift.apply(1.063)) > PredatorFlight.wingReserve(70, lift.apply(1.063 * Math.sqrt(70 / 95.))));
        assertEquals(95 / (1.063 * 1.063), 95 - PredatorFlight.wingReserve(95, lift.apply(1.063)), 1);
        // A stamina cliff over the point where the plain estimate runs out shortens the reserve against the plain square-root estimate.
        java.util.function.DoubleUnaryOperator cliff = e -> 1.063 * Math.sqrt(e / 95) * (e < 90 ? .35 + .65 * e / 90 : 1);
        assertTrue(PredatorFlight.wingReserve(95, cliff) < PredatorFlight.wingReserve(95, lift.apply(1.063)));
    }

    @Test void aTimidFledglingTurnsForHomeBeforeABoldOne() {
        double pace = .12;
        assertTrue(PredatorFlight.caution(10) > PredatorFlight.caution(90));
        double reserve = 5, distance = 6;
        assertTrue(PredatorFlight.tiring(reserve, distance, pace, 10));
        assertFalse(PredatorFlight.tiring(reserve, distance, pace, 90));
        // The nearer the perch the later it tires; a perch it cannot reach on the reserve left tires it at once.
        assertFalse(PredatorFlight.tiring(reserve, 1, pace, 10));
        assertTrue(PredatorFlight.tiring(0, 1, pace, 100));
    }

    @Test void unpractisedWingsWasteMoreEffortAndAGustCostsMore() {
        assertEquals(1, PredatorFlight.wingCost(.5, 0), 1e-9);
        assertEquals(1, PredatorFlight.wingCost(1, 1), 1e-9);
        assertEquals(1.47, PredatorFlight.wingCost(.53, 1), 1e-9);
        assertTrue(PredatorFlight.wingCost(.3, .6) > PredatorFlight.wingCost(.8, .6));
        assertTrue(PredatorFlight.wingCost(.5, .9) > PredatorFlight.wingCost(.5, .2));
    }

    @Test void carryDelayIsShapedByPersonalityWithinABoundedWindow() {
        assertEquals(20, PredatorFlight.carryDelay(100, 0));
        assertEquals(80, PredatorFlight.carryDelay(0, 100));
        assertTrue(PredatorFlight.carryDelay(90, 50) < PredatorFlight.carryDelay(20, 50),
                "higher attachment lifts the calmed chick sooner");
        assertTrue(PredatorFlight.carryDelay(50, 90) > PredatorFlight.carryDelay(50, 20),
                "higher self-control lingers longer beside the calmed chick");
        for (int a : new int[]{0, 30, 70, 100}) for (int c : new int[]{0, 30, 70, 100}) {
            int delay = PredatorFlight.carryDelay(a, c);
            assertTrue(delay >= 20 && delay <= 80, "carry delay out of range: " + delay);
        }
    }

    @Test void canopyHeadroomIncludesWornBonnetAbovePlatformTop() {
        double aeriePadY = 7 + 3.0 / 16.0;
        double bodyHeight = 0.60, bonnetHeight = 0.872;
        // Bare body height stops below y=8, while the worn bonnet reaches into cell.above() (y=8).
        assertTrue(PredatorFlight.headroomTop(aeriePadY, bodyHeight, bodyHeight) < 8.0);
        assertTrue(PredatorFlight.headroomTop(aeriePadY, bodyHeight, bonnetHeight) > 8.0);
        // On a flat branch at y=7.0, a 1-block clearance still fits the worn bonnet.
        assertTrue(PredatorFlight.headroomTop(7.0, bodyHeight, bonnetHeight) < 8.0);
    }
}
