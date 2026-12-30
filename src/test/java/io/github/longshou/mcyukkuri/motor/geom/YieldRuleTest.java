package io.github.longshou.mcyukkuri.motor.geom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The direction of the give-way decision: the stronger body keeps, the nearer place yields, a dead end behind costs the most. */
class YieldRuleTest {
    private static double score(double massA, double massB, boolean carryA, boolean carryB, double urgA, double urgB, int boldA, int boldB) {
        return YieldRule.score(massA, massB, carryA, carryB, urgA, urgB, boldA, boldB, .5, .5);
    }

    @Test void heavier_carrying_urgent_or_bolder_body_scores_as_keeping() {
        assertTrue(score(1.5, 1, false, false, 0, 0, 50, 50) > 0);
        assertTrue(score(1, 1, true, false, 0, 0, 50, 50) > 0);
        assertTrue(score(1, 1, false, false, 1, 0, 50, 50) > 0);
        assertTrue(score(1, 1, false, false, 0, 0, 90, 15) > 0);
        assertEquals(0, score(1, 1, false, false, 0, 0, 50, 50), 1e-9);
        assertEquals(-score(1.5, 1, true, false, .5, 0, 80, 20), score(1, 1.5, false, true, 0, .5, 20, 80), 1e-9);
    }

    @Test void stronger_body_pays_more_to_yield_and_so_keeps_at_equal_walks() {
        double strong = YieldRule.cost(3, score(1.5, 1, true, false, 1, 0, 90, 15)), weak = YieldRule.cost(3, score(1, 1.5, false, true, 0, 1, 15, 90));
        assertTrue(strong > weak);
        assertTrue(YieldRule.aYields(weak, strong, 2, 1));
        assertFalse(YieldRule.aYields(strong, weak, 1, 2));
    }

    @Test void nearer_place_yields_unless_the_other_is_much_weaker() {
        double equal = score(1, 1, false, false, 0, 0, 50, 50);
        assertTrue(YieldRule.aYields(YieldRule.cost(1, equal), YieldRule.cost(6, equal), 9, 1));
        assertFalse(YieldRule.aYields(YieldRule.cost(6, equal), YieldRule.cost(1, equal), 1, 9));
        // A timid body with a place twice as near yields; a heavy, carrying, urgent one with a much farther place keeps.
        double heavy = score(1.5, 1, true, false, 1, 0, 90, 15);
        assertFalse(YieldRule.aYields(YieldRule.cost(1, heavy), YieldRule.cost(1.5, -heavy), 1, 2));
    }

    @Test void dead_end_behind_costs_more_than_an_open_way_and_a_found_place() {
        double found = YieldRule.walkCost(true, 8, 8), open = YieldRule.walkCost(false, 0, YieldRule.REACH), wall = YieldRule.walkCost(false, 0, 3);
        assertTrue(wall > open);
        assertTrue(open > found);
        // The weaker body behind a wall never yields into it while the other has any way (even none within reach but open).
        double weakWall = YieldRule.cost(wall, -.6), strongOpen = YieldRule.cost(open, .6);
        assertTrue(YieldRule.aYields(strongOpen, weakWall, 1, 2));
    }

    @Test void exactly_one_yields_whoever_asks_and_the_one_that_cannot_never_does() {
        double[] costs = {0, 1.2, 1.3, 3, 3.1, 16, 36};
        for (boolean aCan : new boolean[] {true, false}) for (boolean bCan : new boolean[] {true, false}) {
            if (!aCan && !bCan) continue;
            for (double a : costs) for (double b : costs) for (int idA : new int[] {1, 2}) {
                int idB = 3 - idA;
                boolean fromA = YieldRule.aYields(aCan, bCan, a, b, idA, idB), fromB = YieldRule.aYields(bCan, aCan, b, a, idB, idA);
                assertTrue(fromA != fromB, "both or neither yield for " + a + "/" + b + " ids " + idA + "/" + idB);
                if (!aCan) assertFalse(fromA);
                if (!bCan) assertFalse(fromB);
                // The same inputs always give the same answer (the decision is stored once, but any later asker agrees).
                assertEquals(fromA, YieldRule.aYields(aCan, bCan, a, b, idA, idB));
            }
        }
    }

    @Test void ties_go_to_the_lower_id() {
        assertTrue(YieldRule.aYields(3, 3.1, 1, 2));
        assertFalse(YieldRule.aYields(3, 3.1, 2, 1));
    }

    @Test void a_given_up_walk_returns_only_after_a_real_change_not_on_the_clock() {
        // The body standing where it was: refused however much time passes (the rule has no time input).
        // Two adults (0.8 wide each): the cap holds.
        assertFalse(YieldRule.refusalLifted(true, true, 0, 1.6));
        assertFalse(YieldRule.refusalLifted(true, true, YieldRule.STAYED, 1.6));
        assertTrue(YieldRule.refusalLifted(false, true, 0, 1.6));
        assertTrue(YieldRule.refusalLifted(true, false, 0, 1.6));
        assertTrue(YieldRule.refusalLifted(true, true, YieldRule.STAYED + .01, 1.6));
    }

    @Test void two_small_bodies_count_a_move_past_their_widths_as_gone() {
        // Two red young (0.144 wide): the sibling that held the way moved 0.48 to its own seat (pred_family_night), the way is free.
        assertTrue(YieldRule.refusalLifted(true, true, .48, .288));
        assertFalse(YieldRule.refusalLifted(true, true, .25, .288));
    }

    @Test void detour_skips_the_yielder_only_while_it_is_still_clearing() {
        assertTrue(YieldRule.exemptFromDetour(false, false)); // Includes walking to a replacement stand.
        assertFalse(YieldRule.exemptFromDetour(true, false)); // Watching the keeper pass.
        assertFalse(YieldRule.exemptFromDetour(false, true)); // A minor veer ends without watching.
    }

    @Test void nest_exit_order_is_strictly_acyclic_capped_once_and_skipped_when_urgent() {
        // The exact 3-body case that cycled under a 0.05 tolerance: (.08, id=1), (.04, id=2), (.00, id=3).
        assertFalse(YieldRule.nestExitAhead(.08, 1, .04, 2));
        assertTrue(YieldRule.nestExitAhead(.04, 2, .08, 1));
        assertFalse(YieldRule.nestExitAhead(.04, 2, .00, 3));
        assertTrue(YieldRule.nestExitAhead(.00, 3, .04, 2));
        assertFalse(YieldRule.nestExitAhead(.08, 1, .00, 3));
        assertTrue(YieldRule.nestExitAhead(.00, 3, .08, 1));
        // Equal distance breaks ties strictly by smaller id.
        assertTrue(YieldRule.nestExitAhead(.04, 1, .04, 2));
        assertFalse(YieldRule.nestExitAhead(.04, 2, .04, 1));
        assertFalse(YieldRule.nestExitAhead(.04, 2, .04, 2));
        // Single exit-order cap stops waiting at BED_EXIT_WAIT regardless of which mate is ahead.
        assertTrue(YieldRule.shouldWaitNestExitOrder(false, -1, 100, true));
        assertTrue(YieldRule.shouldWaitNestExitOrder(false, 100, 100 + YieldRule.BED_EXIT_WAIT - 1, true));
        assertFalse(YieldRule.shouldWaitNestExitOrder(false, 100, 100 + YieldRule.BED_EXIT_WAIT, true));
        // Panic, fire, water or other urgent exits never queue behind a departing mate.
        assertFalse(YieldRule.shouldWaitNestExitOrder(true, -1, 100, true));
        assertFalse(YieldRule.shouldWaitNestExitOrder(false, -1, 100, false));
    }

    @Test void urgent_nest_exit_squeezes_and_retries_wake_only_when_needed_and_never_during_birth() {
        // Never squeeze or force-retry without urgent need, during birth, or against an awake blocker.
        assertFalse(YieldRule.shouldSqueezeBedExit(false, 500, false, true));
        assertFalse(YieldRule.shouldSqueezeBedExit(true, 500, true, true));
        assertFalse(YieldRule.shouldSqueezeBedExit(true, 500, false, false));
        assertFalse(YieldRule.shouldSqueezeBedExit(true, YieldRule.BED_SQUEEZE_WAIT - 1, false, true));
        assertTrue(YieldRule.shouldSqueezeBedExit(true, YieldRule.BED_SQUEEZE_WAIT, false, true));

        // Wake retry: never during birth or when unwakeable; urgent retries after BED_RETRY_WAKE_WAIT, non-urgent waits ordinary RETRY.
        assertFalse(YieldRule.shouldRetryBedWake(true, true, true, 10_000, 6000));
        assertFalse(YieldRule.shouldRetryBedWake(true, false, false, 10_000, 6000));
        assertTrue(YieldRule.shouldRetryBedWake(true, false, true, Long.MAX_VALUE, 6000));
        assertFalse(YieldRule.shouldRetryBedWake(true, false, true, YieldRule.BED_RETRY_WAKE_WAIT - 1, 6000));
        assertTrue(YieldRule.shouldRetryBedWake(true, false, true, YieldRule.BED_RETRY_WAKE_WAIT, 6000));
        assertFalse(YieldRule.shouldRetryBedWake(false, false, true, YieldRule.BED_RETRY_WAKE_WAIT, 6000));
        assertTrue(YieldRule.shouldRetryBedWake(false, false, true, 6000, 6000));

        // Awake same-nest squeezing: only urgent, after BED_SQUEEZE_WAIT, outside birth, same nest.
        assertFalse(YieldRule.shouldSqueezeAwakeNestMate(false, 500, false, true));
        assertFalse(YieldRule.shouldSqueezeAwakeNestMate(true, 500, true, true));
        assertFalse(YieldRule.shouldSqueezeAwakeNestMate(true, 500, false, false));
        assertFalse(YieldRule.shouldSqueezeAwakeNestMate(true, YieldRule.BED_SQUEEZE_WAIT - 1, false, true));
        assertTrue(YieldRule.shouldSqueezeAwakeNestMate(true, YieldRule.BED_SQUEEZE_WAIT, false, true));
    }

    @Test void ordinary_nest_exit_hops_after_wait_and_reopens_only_on_real_change() {
        // Non-urgent exits try a careful hop after BED_EXIT_WAIT, never during birth or via the urgent branch.
        assertFalse(YieldRule.shouldHopOrdinaryNestExit(false, YieldRule.BED_EXIT_WAIT - 1, false));
        assertTrue(YieldRule.shouldHopOrdinaryNestExit(false, YieldRule.BED_EXIT_WAIT, false));
        assertFalse(YieldRule.shouldHopOrdinaryNestExit(true, YieldRule.BED_EXIT_WAIT, false));
        assertFalse(YieldRule.shouldHopOrdinaryNestExit(false, YieldRule.BED_EXIT_WAIT, true));

        // Same nest, same unchanged sleeping unwakeable non-able blocker, non-urgent: stays refused regardless of time.
        assertFalse(YieldRule.nestExitRefusalLifted(false, true, false, true, true, false, false, false, false));
        // Same nest, awake unwakeable busy blocker staying unchanged: stays refused.
        assertFalse(YieldRule.nestExitRefusalLifted(false, true, false, false, false, false, false, false, false));
        // Any real change lifts the refusal immediately.
        assertTrue(YieldRule.nestExitRefusalLifted(true, true, false, true, true, false, false, false, false));
        assertTrue(YieldRule.nestExitRefusalLifted(false, false, false, true, true, false, false, false, false));
        assertTrue(YieldRule.nestExitRefusalLifted(false, true, true, true, true, false, false, false, false));
        assertTrue(YieldRule.nestExitRefusalLifted(false, true, false, true, false, false, false, false, false));
        assertTrue(YieldRule.nestExitRefusalLifted(false, true, false, true, true, false, true, false, false));
        assertTrue(YieldRule.nestExitRefusalLifted(false, true, false, false, false, false, false, false, true));
        // An awake blocker falling asleep does not lift the refusal.
        assertFalse(YieldRule.nestExitRefusalLifted(false, true, false, false, true, false, false, false, false));
        // A wakeable blocker becoming unwakeable (night falling) does not lift the refusal.
        assertFalse(YieldRule.nestExitRefusalLifted(false, true, false, true, true, true, false, false, false));
        // An able blocker becoming busy does not lift the refusal.
        assertFalse(YieldRule.nestExitRefusalLifted(false, true, false, false, false, false, false, true, false));
    }

    @Test void weighted_nest_exit_order_prefers_urgency_then_hunger_and_nearer_door_and_is_transitive() {
        // Life-threat (tier 2) outranks urgent hunger (tier 1), which outranks ordinary (tier 0), regardless of distance.
        assertTrue(YieldRule.nestExitAhead(2, 80, 9.0, 9, 1, 0, 0.1, 1));
        assertFalse(YieldRule.nestExitAhead(1, 0, 0.1, 1, 2, 80, 9.0, 9));
        assertTrue(YieldRule.nestExitAhead(1, 25, 4.0, 9, 0, 50, 0.1, 1));
        assertFalse(YieldRule.nestExitAhead(0, 50, 0.1, 1, 1, 25, 4.0, 9));
        // Both hungry: clearly hungrier goes first even from slightly farther back (1.73m vs 1.00m).
        assertTrue(YieldRule.nestExitAhead(1, 0, 3.0, 2, 1, 25, 1.0, 1));
        assertFalse(YieldRule.nestExitAhead(1, 25, 1.0, 1, 1, 0, 3.0, 2));
        // Both nearly equally hungry: nearer the door goes first.
        assertTrue(YieldRule.nestExitAhead(1, 26, 1.0, 2, 1, 24, 3.0, 1));
        assertFalse(YieldRule.nestExitAhead(1, 24, 3.0, 1, 1, 26, 1.0, 2));
        // Both ordinary: distance only, matching the original rule.
        assertTrue(YieldRule.nestExitAhead(0, 10, 0.5, 2, 0, 90, 2.0, 1));
        // Strictly antisymmetric and transitive across 3 competing nest-mates (different sizes/positions/hunger).
        record M(int tier, double nut, double distSq, int id) {}
        M[] mates = {
                new M(1, 0, 3.0, 10),
                new M(1, 15, 0.25, 5),
                new M(1, 26, 0.1, 2),
                new M(0, 40, 0.05, 1)
        };
        for (var a : mates) for (var b : mates) {
            if (a == b) {
                assertFalse(YieldRule.nestExitAhead(a.tier, a.nut, a.distSq, a.id, b.tier, b.nut, b.distSq, b.id));
                continue;
            }
            boolean bAhead = YieldRule.nestExitAhead(b.tier, b.nut, b.distSq, b.id, a.tier, a.nut, a.distSq, a.id);
            boolean aAhead = YieldRule.nestExitAhead(a.tier, a.nut, a.distSq, a.id, b.tier, b.nut, b.distSq, b.id);
            assertTrue(bAhead != aAhead);
            for (var c : mates) {
                if (bAhead && YieldRule.nestExitAhead(c.tier, c.nut, c.distSq, c.id, b.tier, b.nut, b.distSq, b.id)) {
                    assertTrue(YieldRule.nestExitAhead(c.tier, c.nut, c.distSq, c.id, a.tier, a.nut, a.distSq, a.id));
                }
            }
        }
    }
}
