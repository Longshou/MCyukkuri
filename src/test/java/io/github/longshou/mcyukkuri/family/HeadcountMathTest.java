package io.github.longshou.mcyukkuri.family;

import static io.github.longshou.mcyukkuri.family.HeadcountMath.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class HeadcountMathTest {
    @Test void graceAndNoticeFollowCleverAndAttachedParents() {
        assertEquals(60, grace(100));
        assertEquals(160, grace(0));
        assertEquals(100, notice(100, 100));
        assertEquals(400, notice(0, 0));
        assertTrue(notice(65, 55) < notice(15, 55), "the attached notice sooner");
        assertTrue(notice(65, 80) < notice(65, 20), "the clever notice sooner");
    }

    @Test void aGapIsNoticedOnlyWithinWhatSheCanCount() {
        // cap 3: three children, one missing: noticed and nameable
        assertTrue(noticed(2, 3, 3));
        assertTrue(exact(3, 3));
        // cap 3: six children, five seen: "many" either way, not noticed
        assertFalse(noticed(5, 6, 3));
        assertFalse(exact(6, 3));
        // cap 1: three children, two seen: both read as "more than one"; one seen: fewer
        assertFalse(noticed(2, 3, 1));
        assertTrue(noticed(1, 3, 1));
        assertFalse(noticed(3, 3, 3));
        // nothing missing, nothing noticed
        assertFalse(noticed(0, 0, 1));
    }

    @Test void coldParentWaitsOnceThenLeaves() {
        // attachment 15, a child that must be carried, no pressure, friendliness 20, intelligence 55
        var first = choose(15, true, 0, 40, 20, 55, 0);
        assertEquals(Choice.WAIT, first.choice());
        assertEquals(40, first.will(), .001);
        assertEquals(300 + 6 * 40, first.waitTicks());
        var second = choose(15, true, 0, 40, 20, 55, TRIED_WAIT);
        assertEquals(Choice.LEAVE, second.choice());
        assertEquals(25, second.will(), .001);
    }

    @Test void tearfulParentSearches() {
        var decision = choose(65, true, 0, 45, 20, 55, 0);
        assertEquals(Choice.SEARCH, decision.choice());
        assertEquals(90, decision.will(), .001);
        // a search already walked is not walked again: a wait, then she goes on
        assertEquals(Choice.WAIT, choose(65, true, 0, 45, 20, 55, TRIED_SEARCH).choice());
        assertEquals(Choice.LEAVE, choose(65, true, 0, 45, 20, 55, TRIED_SEARCH | TRIED_WAIT).choice());
    }

    @Test void pressureOfTheDayWearsTheWillDown() {
        // rain pulls her ashore: attachment 40, self-control 40, pressure 60 -> leaves without waiting
        var decision = choose(40, false, 60, 40, 50, 50, 0);
        assertEquals(Choice.LEAVE, decision.choice());
        assertEquals(40 - 60 * .8, decision.will(), .001);
        // the same parent without the pressure waits
        assertEquals(Choice.WAIT, choose(40, false, 0, 40, 50, 50, 0).choice());
        // self-control keeps more of the weight
        assertTrue(will(40, 60, 100) > will(40, 60, 0));
    }

    @Test void theBoundsMoveWithPersonality() {
        // a will just under the plain wait line becomes a wait for a friendly clever parent
        assertEquals(Choice.LEAVE, choose(33, false, 0, 40, 50, 50, 0).choice());
        assertEquals(Choice.WAIT, choose(33, false, 0, 40, 90, 90, 0).choice());
    }

    @Test void theReturnPullOnlyRisesAndTopsOut() {
        int lo = returnLo(65), hi = returnHi(65);
        assertEquals(160 + 2 * 35, lo);
        assertEquals(0, ramp(0, lo, hi));
        assertEquals(0, ramp(lo, lo, hi));
        assertEquals(.5, ramp(lo + 300, lo, hi), .001);
        assertEquals(1, ramp(hi, lo, hi));
        assertEquals(1, ramp(hi + 100000, lo, hi));
        assertTrue(returnLo(90) < returnLo(15), "the attached turn back sooner");
        for (long t = 0; t < hi + 200; t += 50) assertTrue(ramp(t + 50, lo, hi) >= ramp(t, lo, hi));
    }

    @Test void regionsAreFourByFourBlocks() {
        assertEquals(region(0, 0), region(3, 3));
        assertNotEquals(region(0, 0), region(4, 0));
        assertNotEquals(region(0, 0), region(0, 4));
        assertEquals(region(-1, -1), region(-4, -4));
        assertNotEquals(region(-1, -1), region(0, 0));
    }

    @Test void exploreWaitFollowsParentCalmnessAndWorry() {
        int calm = exploreWaitTicks(20, 90, 90, 0);
        int anxious = exploreWaitTicks(95, 20, 18, 40);
        int extreme = exploreWaitTicks(100, 0, 0, 100);
        assertTrue(calm > anxious, "calm detached parent waits longer than anxious attached parent");
        assertTrue(anxious > extreme);
        assertTrue(extreme >= 1800 && calm <= 5600);
        assertTrue(exploreWaitTicks(95, 50, 18, 0) >= 3000, "worried mother stays calm for a normal juvenile expedition");
    }
}
