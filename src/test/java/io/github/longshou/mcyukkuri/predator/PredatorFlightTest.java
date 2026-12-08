package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.coordination.DeadlineMap;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.NestSurvey;
import io.github.longshou.mcyukkuri.predator.PredatorFlight.Task;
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
                PredatorFlight.Task.BROOD_FLIGHT,PredatorFlight.Task.PATROL,PredatorFlight.Task.RETURN}) {
            assertFalse(task.needsLanding(15));
            assertTrue(task.needsLanding(14.99));
        }
        assertFalse(PredatorFlight.Task.LAND.needsLanding(10));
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
}
