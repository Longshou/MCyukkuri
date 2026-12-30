package io.github.longshou.mcyukkuri.settlement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import io.github.longshou.mcyukkuri.settlement.EgressPolicy.StepKind;
import org.junit.jupiter.api.Test;

class EgressGoalTest {
    @Test void theChargedJumpAndTheStepOfEarthComeAfterEveryOrdinaryWayAndBeforeCalling() {
        for (var over : new StepKind[] { StepKind.LEAP, StepKind.EARTH }) {
            assertEquals(StepKind.EXIT, EgressPolicy.chooseAction(true, true, true, false, false, false, over, true, 20f, 15f, 50, false));
            assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, false, true, false, false, over, true, 20f, 15f, 50, false));
            assertEquals(StepKind.JUMP, EgressPolicy.chooseAction(true, true, false, false, true, false, over, true, 20f, 10f, 90, false));
            assertEquals(over, EgressPolicy.chooseAction(true, true, false, false, false, false, over, true, 20f, 15f, 50, false));
        }
        // A young one or a carrier cannot build, but can still spring.
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, false, false, false, false, false, StepKind.EARTH, true, 20f, 15f, 50, false));
        assertEquals(StepKind.LEAP, EgressPolicy.chooseAction(true, false, false, false, false, false, StepKind.LEAP, true, 20f, 15f, 50, false));
        assertTrue(EgressPolicy.desire(10, 200, StepKind.LEAP) > 0 && EgressPolicy.desire(10, 200, StepKind.EARTH) > 0);
    }

    @Test void prefersWalkableExitThenSoftDigThenCallNeverStone() {
        // Deep cave with walkable ramp/mouth (10d wl01 marisa #250): walk out first even if soft dirt or kin exist.
        assertEquals(StepKind.EXIT, EgressPolicy.chooseAction(true, true, true, true, false, false, StepKind.NONE, true, 20f, 15f, 50, false));
        assertEquals(StepKind.EXIT, EgressPolicy.chooseAction(false, false, true, false, false, false, StepKind.NONE, false, 5f, 5f, 50, false));
        // Soft pit without walkable exit: scrape soft earth.
        assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, false, true, false, false, StepKind.NONE, false, 20f, 20f, 50, false));
        // Stone cave with no exit and no soft earth (wl02 H3 c81ce91c): call for help, never dig stone.
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, false, false, StepKind.NONE, true, 20f, 20f, 50, false));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, false, false, StepKind.NONE, false, 20f, 10f, 50, false));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(false, true, false, true, false, false, StepKind.NONE, true, 20f, 20f, 50, false));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, false, false, true, false, false, StepKind.NONE, true, 20f, 20f, 50, false));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, false, false, false, false, StepKind.NONE, false, 20f, 20f, 50, false));
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, true, true, false, false, StepKind.NONE, true, 20f, 30f, 50, false));
    }

    @Test void exitAndDigOutweighGrazeWhileCallShrinksWithHunger() {
        assertEquals(0.0, EgressPolicy.desire(25f, 200, StepKind.DIG));
        assertEquals(0.0, EgressPolicy.desire(10f, 200, StepKind.NONE));
        double exitMild = EgressPolicy.desire(20f, 0, StepKind.EXIT);
        double digMild = EgressPolicy.desire(20f, 0, StepKind.DIG);
        double digStarving = EgressPolicy.desire(5f, 300, StepKind.DIG);
        double callMild = EgressPolicy.desire(20f, 0, StepKind.CALL);
        double callStarving = EgressPolicy.desire(0f, 400, StepKind.CALL);
        assertTrue(exitMild > digMild && exitMild <= 70.0);
        assertTrue(digMild >= 46.0);
        assertTrue(digStarving > digMild);
        assertTrue(digStarving <= 68.0);
        assertTrue(callMild <= 28.0 && callStarving >= 22.0 && callStarving < callMild);
    }

    @Test void egressRequiresSurfaceProbeAndOpenToppedPitCountsAsBlocked() {
        assertFalse(EgressPolicy.shouldAttemptEgress(true, 300, 10f, false));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 200, 20f, true));
        assertFalse(EgressPolicy.shouldAttemptEgress(false, 40, 10f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(true, 0, 20f, true));
        assertTrue(EgressPolicy.shouldAttemptEgress(false, 160, 10f, true));
        assertTrue(EgressPolicy.MAX_SURFACE_DELTA_Y >= 13, "must detect y=60 cave below y=73 surface");
        assertEquals(3, EgressPolicy.MAX_DIG_DELTA_Y);
        // Open ground requires reachable food or reachable ground with no higher unreachable rim; a 12-block beach or pit floor is still shut in.
        assertTrue(EgressPolicy.isOpenGround(false, false, true, false));
        assertFalse(EgressPolicy.isOpenGround(false, false, true, true));
        assertTrue(EgressPolicy.isOpenGround(false, true, false, true));
        assertFalse(EgressPolicy.isOpenGround(true, true, true, false));
        assertFalse(EgressPolicy.isOpenGround(false, false, false, false));
    }

    @Test void repeatedCallsStopAcrossSuccessiveProbesAndGrowRarerWhenHungry() {
        assertTrue(EgressPolicy.callCooldown(5f) > EgressPolicy.callCooldown(22f));
        assertTrue(EgressPolicy.maxCalls(5f) < EgressPolicy.maxCalls(22f));
        // Simulate successive probes for a baby beside soft earth or timid body with no usable jump/dig: calls are never reset by a probe.
        int calls = 0;
        float nutrition = 22f;
        for (int probe = 0; probe < 10; probe++) {
            boolean exhausted = !EgressPolicy.canCall(calls, nutrition);
            var step = EgressPolicy.chooseAction(true, false, false, true, true, false, StepKind.NONE, true, 20f, nutrition, 10, exhausted);
            if (step == StepKind.CALL) calls++;
            nutrition = Math.max(0f, nutrition - 2f);
        }
        assertTrue(calls <= EgressPolicy.MAX_CALLS_WITHOUT_WAY, "calls must exhaust across probes instead of looping");
        assertFalse(EgressPolicy.canCall(calls, nutrition));
        assertFalse(EgressPolicy.crossPit(40f, false));
        assertFalse(EgressPolicy.crossPit(40f, true));
        assertFalse(EgressPolicy.crossPit(25f, false));
        assertTrue(EgressPolicy.crossPit(25f, true));
        assertTrue(EgressPolicy.crossPit(10f, false));
    }

    @Test void bodyAbilityDropsLimitYoungAndHungerShiftsJumpAndWait() {
        assertEquals(8f, EgressPolicy.minDigEnergy(20f), 1e-4f);
        assertEquals(4f, EgressPolicy.minDigEnergy(10f), 1e-4f);
        assertEquals(2f, EgressPolicy.minDigEnergy(5f), 1e-4f);
        double adultSafe = AbilityMath.safeDrop(1.0, 0.8, 0.75, true);
        double subadultSafe = AbilityMath.safeDrop(0.75, 0.5, 0.45, false);
        double babySafe = AbilityMath.safeDrop(0.5, 0.0, 0.0, false);
        assertTrue(adultSafe >= 2.9 && adultSafe <= 3.0);
        assertTrue(subadultSafe < 2.0 && babySafe < 1.0);
        assertEquals(2, EgressPolicy.safeDropHeight(adultSafe, 22f, 20));
        assertEquals(3, EgressPolicy.safeDropHeight(adultSafe, 5f, 80));
        assertEquals(1, EgressPolicy.safeDropHeight(subadultSafe, 5f, 100));
        assertEquals(0, EgressPolicy.safeDropHeight(babySafe, 5f, 100));
        assertFalse(EgressPolicy.jumpWilling(22f, 10));
        assertTrue(EgressPolicy.jumpWilling(22f, 60));
        assertTrue(EgressPolicy.jumpWilling(5f, 10));
        // When dig is unavailable, a bold or starving body jumps down safely instead of calling forever.
        assertEquals(StepKind.JUMP, EgressPolicy.chooseAction(true, true, false, false, true, false, StepKind.NONE, true, 20f, 18f, 60, false));
        assertEquals(StepKind.JUMP, EgressPolicy.chooseAction(true, true, false, false, true, false, StepKind.NONE, true, 20f, 12f, 10, true));
        // Low energy with a diggable soft wall waits to recover strength when hungry, exhausted, or alone.
        assertEquals(StepKind.WAIT_ENERGY, EgressPolicy.chooseAction(true, true, false, true, false, false, StepKind.NONE, false, 3f, 20f, 50, false));
        assertEquals(StepKind.WAIT_ENERGY, EgressPolicy.chooseAction(true, true, false, true, false, false, StepKind.NONE, true, 3f, 12f, 50, false));
        assertEquals(StepKind.WAIT_ENERGY, EgressPolicy.chooseAction(true, true, false, true, false, false, StepKind.NONE, true, 3f, 20f, 50, true));
        assertEquals(0.0, EgressPolicy.desire(12f, 100, StepKind.WAIT_ENERGY));
        assertTrue(EgressPolicy.desire(12f, 100, StepKind.JUMP) > EgressPolicy.desire(12f, 100, StepKind.CALL));
        assertTrue(EgressPolicy.desire(12f, 100, StepKind.DIG) > EgressPolicy.desire(12f, 100, StepKind.JUMP));
        // Exhausted calls never emit another CALL.
        assertEquals(StepKind.NONE, EgressPolicy.chooseAction(true, true, false, false, false, false, StepKind.NONE, true, 20f, 10f, 50, true));
        // Last-resort 1-block shallow wade when no exit, dig, or dry drop remains.
        assertEquals(StepKind.WADE, EgressPolicy.chooseAction(true, true, false, false, false, true, StepKind.NONE, true, 20f, 12f, 50, false));
        assertEquals(StepKind.WADE, EgressPolicy.chooseAction(true, true, false, false, false, true, StepKind.NONE, true, 20f, 22f, 50, true));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, false, true, StepKind.NONE, true, 20f, 22f, 50, false));
        assertTrue(EgressPolicy.desire(12f, 100, StepKind.WADE) > EgressPolicy.desire(12f, 100, StepKind.CALL));
        assertTrue(EgressPolicy.desire(12f, 100, StepKind.JUMP) > EgressPolicy.desire(12f, 100, StepKind.WADE));
    }

    @Test void wadeRequiresAnotherBankAndDisplacementAndHigherAimDigsUpward() {
        assertFalse(EgressPolicy.isDifferentBank(109, 60, 109, 60));
        assertFalse(EgressPolicy.isDifferentBank(109, 60, 110, 61));
        assertTrue(EgressPolicy.isDifferentBank(109, 60, 111, 60));
        assertFalse(EgressPolicy.leftWadeAnchor(109, 60, 111, 60));
        assertTrue(EgressPolicy.leftWadeAnchor(109, 60, 112, 60));
        assertFalse(EgressPolicy.wantsUpwardDig(63, 63));
        assertFalse(EgressPolicy.wantsUpwardDig(63, 61));
        assertTrue(EgressPolicy.wantsUpwardDig(63, 66));
        // Wade wetness ceiling grows with hunger (60 -> 85, never soaking to 100) and turns back on deep water or soaking limit.
        assertEquals(60f, EgressPolicy.maxWadeWetness(25f), 1e-4f);
        assertEquals(85f, EgressPolicy.maxWadeWetness(0f), 1e-4f);
        assertTrue(EgressPolicy.maxWadeWetness(10f) > EgressPolicy.maxWadeWetness(20f));
        assertFalse(EgressPolicy.wadeShouldTurnBack(true, 50f, 75f));
        assertTrue(EgressPolicy.wadeShouldTurnBack(false, 10f, 75f));
        assertTrue(EgressPolicy.wadeShouldTurnBack(true, 75f, 75f));
    }

    @Test void persistentAimPrefersUpwardDaylightAndHoldsUntilReachedOrImpossible() {
        // Upward aim (y=65) beats level (y=63) and downward (y=62) regardless of probe bearing.
        assertTrue(EgressPolicy.compareAims(81, 63, 46, 87, 65, 46, 81, 62, 52) < 0);
        assertTrue(EgressPolicy.compareAims(81, 63, 46, 87, 65, 46, 87, 63, 46) < 0);
        assertTrue(EgressPolicy.compareAims(81, 63, 46, 87, 63, 46, 81, 62, 52) < 0);
        // Same upward band prefers smaller vertical climb then closer horizontal distance.
        assertTrue(EgressPolicy.compareAims(81, 63, 46, 87, 65, 46, 85, 66, 42) < 0);
        assertTrue(EgressPolicy.compareAims(81, 63, 46, 85, 65, 46, 89, 65, 46) < 0);
        // Reached requires being within 2 blocks horizontally and at/within 1 block of target height.
        assertFalse(EgressPolicy.aimReached(81, 63, 46, 87, 65, 46));
        assertFalse(EgressPolicy.aimReached(86, 63, 46, 87, 65, 46));
        assertTrue(EgressPolicy.aimReached(86, 64, 46, 87, 65, 46));
        assertTrue(EgressPolicy.aimReached(87, 65, 46, 87, 65, 46));
        // Persistent aim is kept only while loaded, unreached, and still having a viable option.
        assertTrue(EgressPolicy.keepPersistentAim(true, true, false, true));
        assertFalse(EgressPolicy.keepPersistentAim(false, true, false, true));
        assertFalse(EgressPolicy.keepPersistentAim(true, false, false, true));
        assertFalse(EgressPolicy.keepPersistentAim(true, true, true, true));
        assertFalse(EgressPolicy.keepPersistentAim(true, true, false, false));
        // Wide bodies (e.g. pregnant adult >= 1.0 wide) require wider stair clearance matching WalkNodeEvaluator rounding.
        assertEquals(1, EgressPolicy.stairSpan(0.576));
        assertEquals(1, EgressPolicy.stairSpan(0.8));
        assertEquals(2, EgressPolicy.stairSpan(1.031));
        assertEquals(2, EgressPolicy.stairSpan(1.097));
        assertEquals(3, EgressPolicy.stairSpan(2.0));
        // RB #1442: reachable exit under cover prefers the higher pit rim over a pit-floor exit at the same height.
        assertTrue(EgressPolicy.compareExitAims(81, 63, 47, 86, 66, 49, 80, 63, 51) < 0);
        assertTrue(EgressPolicy.compareExitAims(81, 63, 47, 86, 66, 49, 82, 64, 48) < 0);
        assertTrue(EgressPolicy.compareExitAims(81, 63, 47, 80, 63, 51, 80, 61, 51) < 0);
        assertTrue(EgressPolicy.compareExitAims(81, 63, 47, 84, 63, 47, 88, 63, 47) < 0);
        // RB 2026122701/777123: stepping onto (82,64,46) must not finish mid-jump or perched outside the block rim where it slides back.
        assertFalse(EgressPolicy.stepReached(false, 81.5, 64.0, 46.5, 82, 64, 46));
        assertFalse(EgressPolicy.stepReached(true, 81.5, 64.0, 46.5, 82, 64, 46));
        assertFalse(EgressPolicy.stepReached(false, 82.5, 64.3, 46.5, 82, 64, 46));
        assertFalse(EgressPolicy.stepReached(true, 82.5, 63.8, 46.5, 82, 64, 46));
        assertFalse(EgressPolicy.stepReached(true, 81.9, 64.0, 46.5, 82, 64, 46));
        assertFalse(EgressPolicy.stepReached(true, 82.04, 64.0, 46.5, 82, 64, 46));
        assertTrue(EgressPolicy.stepReached(true, 82.06, 64.0, 46.5, 82, 64, 46));
        assertTrue(EgressPolicy.stepReached(true, 82.5, 64.0, 46.5, 82, 64, 46));
        // Starving body retries calling after hearing someone or waiting long, and reopens stalled steps once energy recovers or time passes.
        assertFalse(EgressPolicy.canCall(1, 7f, false, 100));
        assertTrue(EgressPolicy.canCall(1, 7f, true, 100));
        assertTrue(EgressPolicy.canCall(1, 7f, false, EgressPolicy.STARVING_RECALL_TICKS));
        assertFalse(EgressPolicy.canCall(2, 18f, true, EgressPolicy.STARVING_RECALL_TICKS));
        assertFalse(EgressPolicy.shouldReopenAttempts(10f, 1f, 4f, true, 900, true));
        assertFalse(EgressPolicy.shouldReopenAttempts(10f, 40f, 4f, false, 900, true));
        assertFalse(EgressPolicy.shouldReopenAttempts(10f, 40f, 4f, true, 100, false));
        assertTrue(EgressPolicy.shouldReopenAttempts(10f, 50f, 4f, true, 100, true));
        assertTrue(EgressPolicy.shouldReopenAttempts(10f, 20f, 4f, true, EgressPolicy.STUCK_RETRY_TICKS, false));
        assertFalse(EgressPolicy.shouldReopenAttempts(30f, 50f, 4f, true, EgressPolicy.STUCK_RETRY_TICKS, true));
    }

    @Test void anOpenWayOfAnotherGoalStopsTheAlternationAndAFlatStepIsNoWay() {
        // A boat body on a spit: while her way over the water is open nothing here scrapes, climbs or walks her back from it.
        assertTrue(EgressPolicy.leaveToOtherWay(true, false));
        // Ground she can simply walk out to is still taken, and with no other way the self-help weighing stands.
        assertFalse(EgressPolicy.leaveToOtherWay(true, true));
        assertFalse(EgressPolicy.leaveToOtherWay(false, false));
        // Walking one level cell toward a blocked aim counts only into ground she opened herself.
        assertFalse(EgressPolicy.levelStepLeads(false));
        assertTrue(EgressPolicy.levelStepLeads(true));
    }

    @Test void anImpassableWayGivesPlaceToTheNext() {
        // The leap is open, so it is taken before the water; once it failed here the crossing is next, then a call.
        assertEquals(StepKind.JUMP, EgressPolicy.chooseAction(true, true, false, false, true, true, StepKind.NONE, false, 20f, 10f, 80, false));
        assertEquals(StepKind.WADE, EgressPolicy.chooseAction(true, true, false, false, false, true, StepKind.NONE, false, 20f, 10f, 80, false));
        assertEquals(StepKind.CALL, EgressPolicy.chooseAction(true, true, false, false, false, false, StepKind.NONE, false, 20f, 10f, 80, false));
    }

    @Test void childrenComeAlongOrAreWeighedAgainstHunger() {
        // A grown child comes down by itself; a baby, or a drop past the child's own limit, does not.
        assertTrue(EgressPolicy.followsDown(false, 2.2, 2));
        assertFalse(EgressPolicy.followsDown(false, 1.4, 2));
        assertFalse(EgressPolicy.followsDown(true, 3.0, 2));
        // Nobody left behind: go at once, however attached. Somebody left: hunger weighed against attachment and road length,
        // still leaving before starvation frailty (nutrition 10) shuts off strength.
        assertTrue(EgressPolicy.goesFromYoung(false, 24f, 100));
        assertFalse(EgressPolicy.goesFromYoung(true, 24f, 0));
        assertTrue(EgressPolicy.goesFromYoung(true, 10f, 0));
        assertFalse(EgressPolicy.goesFromYoung(true, 20f, 80));
        assertTrue(EgressPolicy.goesFromYoung(true, 15f, 80));
        assertTrue(EgressPolicy.goesFromYoung(true, 11f, 100, 40.0));
        assertFalse(EgressPolicy.goesFromYoung(true, 18f, 50, 35.0));
        assertTrue(EgressPolicy.goesFromYoung(true, 18f, 50, 0.0));
        assertTrue(EgressPolicy.goesFromYoung(true, 1f, 100));
    }

    @Test void unproductiveDiggingYieldsRankAndStarvingFruitlessKeepsProbing() {
        assertFalse(EgressPolicy.digYields(0, 5f));
        assertFalse(EgressPolicy.digYields(1, 20f));
        assertTrue(EgressPolicy.digYields(2, 0f));
        assertTrue(EgressPolicy.digYields(3, 15f));
        // Once digging stalls without gaining height, LEAP/EARTH take rank; with no other way, DIG still runs as fallback.
        assertEquals(StepKind.EARTH, EgressPolicy.chooseAction(true, true, false, true, 3, false, false, StepKind.EARTH, true, 20f, 10f, 50, false));
        assertEquals(StepKind.LEAP, EgressPolicy.chooseAction(true, true, false, true, 3, false, false, StepKind.LEAP, true, 20f, 10f, 50, false));
        assertEquals(StepKind.DIG, EgressPolicy.chooseAction(true, true, false, true, 3, false, false, StepKind.NONE, true, 20f, 10f, 50, false));
        // Starving with an empty search and a blocked rim nearby does not clear egress just because one floor spot is reachable.
        assertFalse(EgressPolicy.isOpenGround(false, false, true, false, true, 5f, true));
        assertTrue(EgressPolicy.isOpenGround(false, false, true, false, true, 5f, false));
        assertTrue(EgressPolicy.isOpenGround(false, true, true, false, true, 5f, true));
    }
}
