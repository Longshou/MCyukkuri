package io.github.longshou.mcyukkuri.intent;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A refused GoTo.Travel walk stays closed until the physical signature or probed route leg changes. */
class TravelRetryTest {
    private static final WorldSignature HERE = WorldSignature.of(5.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of(10));

    @Test
    void unchangedWorldStaysClosedAndSkipsRouteProbeUntilRecheck() {
        var retry = new TravelRetry();
        var probes = new AtomicInteger();
        retry.failed(HERE, null, 100);

        for (long t = 100; t < 100 + TravelRetry.ROUTE_RECHECK_TICKS; t++) {
            assertFalse(retry.allows(HERE, t, () -> { probes.incrementAndGet(); return null; }));
        }
        assertEquals(0, probes.get(), "must not re-probe route while inside the unchanged failure window");

        long recheck = 100 + TravelRetry.ROUTE_RECHECK_TICKS;
        assertFalse(retry.allows(HERE, recheck, () -> { probes.incrementAndGet(); return null; }));
        assertEquals(1, probes.get(), "must probe once at the recheck tick");

        assertFalse(retry.allows(HERE, recheck + 1, () -> { probes.incrementAndGet(); return null; }));
        assertEquals(1, probes.get(), "failed recheck must push the next probe window forward");
    }

    @Test
    void reopensImmediatelyWhenTargetWalkerOrBlockerChanges() {
        var retry = new TravelRetry();
        var probes = new AtomicInteger();
        WorldSignature targetMoved = WorldSignature.of(6.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of(10));
        WorldSignature walkerMoved = WorldSignature.of(5.0, 64.0, 5.0, 2.0, 64.0, 5.0, Set.of(10));
        WorldSignature blockerChanged = WorldSignature.of(5.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of());

        retry.failed(HERE, null, 100);
        assertTrue(retry.allows(targetMoved, 101, () -> { probes.incrementAndGet(); return null; }));
        assertFalse(retry.allows(HERE, 102, () -> null), "looking elsewhere must not forget the failed stand");

        retry.failed(HERE, null, 100);
        assertTrue(retry.allows(walkerMoved, 101, () -> { probes.incrementAndGet(); return null; }));

        retry.failed(HERE, null, 100);
        assertTrue(retry.allows(blockerChanged, 101, () -> { probes.incrementAndGet(); return null; }));
        assertEquals(0, probes.get());
    }

    @Test
    void aStandThatFlickersToAndFroEndsTheWalkAndOneThatMovesOnDoesNot() {
        var retry = new TravelRetry();
        retry.setOut();
        assertTrue(retry.leadsOn(0, 64, 0));
        assertFalse(retry.leadsOn(0, 64, 0), "from where it already set out");

        retry.setOut();
        assertTrue(retry.leadsOn(0, 64, 0));
        assertTrue(retry.leadsOn(.4, 64, 0));
        assertFalse(retry.leadsOn(0, 64, 0), "there and back again");

        retry.setOut();
        for (double x = 0; x < 6; x += .15)
            assertTrue(retry.leadsOn(x, 64, 0), "behind a body that goes on, at " + x);
    }

    @Test
    void reopensWhenRouteProbeFindsDifferentLegAndClearsOnDone() {
        var retry = new TravelRetry();
        retry.failed(HERE, null, 100);
        long recheck = 100 + TravelRetry.ROUTE_RECHECK_TICKS;
        assertTrue(retry.allows(HERE, recheck, () -> "new_leg"));
        assertFalse(retry.active());

        retry.failed(HERE, "old_leg", 200);
        assertFalse(retry.allows(HERE, 200 + TravelRetry.ROUTE_RECHECK_TICKS, () -> "old_leg"));
        assertTrue(retry.allows(HERE, 200 + 2 * TravelRetry.ROUTE_RECHECK_TICKS, () -> "other_leg"));

        retry.failed(HERE, "stalled_leg", 250);
        assertTrue(retry.allowsWalk(HERE, 251, () -> "stalled_leg"), "a stalled walk on a routable stand starts again");
        retry.failed(HERE, null, 260);
        assertFalse(retry.allowsWalk(HERE, 261, () -> null));

        retry.failed(HERE, null, 300);
        retry.clear();
        assertTrue(retry.allows(HERE, 300, () -> null));
    }

    @Test
    void remembersMultipleBlockedTargetsAndSkipsNearbyPocketUntilMovedOrBackoffEnds() {
        var retry = new TravelRetry();
        WorldSignature tuftA = WorldSignature.of(5.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of());
        WorldSignature tuftB = WorldSignature.of(12.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of());

        retry.failed(tuftA, "legA", 100);
        retry.failed(tuftB, "legB", 105);

        assertTrue(retry.heldClosed(tuftA, 110), "second failure must not erase the first");
        assertTrue(retry.heldClosed(tuftB, 110));
        assertTrue(retry.failedNear(7.0, 64.0, 5.0, 1.0, 64.0, 5.0, 5.0, 110), "neighbor inside 5-block pocket is skipped");
        assertFalse(retry.failedNear(7.0, 64.0, 5.0, 3.0, 64.0, 5.0, 5.0, 110), "moving away reopens the pocket");
        assertFalse(retry.failedNear(7.0, 64.0, 5.0, 1.0, 64.0, 5.0, 5.0, 100 + TravelRetry.STALL_BACKOFF_TICKS), "backoff expiry reopens");
        assertFalse(retry.heldClosed(tuftA, 100 + TravelRetry.STALL_BACKOFF_TICKS));

        for (int i = 0; i < TravelRetry.MAX_FAILED + 2; i++) {
            retry.failed(WorldSignature.of(20.0 + i * 2, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of()), "leg" + i, 500 + i);
        }
        assertFalse(retry.heldClosed(tuftA, 500), "bounded queue evicts oldest entries");
    }

    @Test
    void noRouteFailureStaysClosedPastScanWindowWhileAllowsStillRechecksAndHarvestFailSkipsOnlyItsStand() {
        var retry = new TravelRetry();
        WorldSignature noRoute = WorldSignature.of(5.0, 64.0, 5.0, 1.0, 64.0, 5.0, Set.of());
        retry.failed(noRoute, null, 100);

        // Pure candidate checks hold no-route past the 40-tick forage rescan until STALL_BACKOFF_TICKS expires.
        assertTrue(retry.heldClosed(noRoute, 140), "40-tick rescan must still skip failed no-route stand");
        assertTrue(retry.failedNear(7.0, 64.0, 5.0, 1.0, 64.0, 5.0, 5.0, 140));
        assertFalse(retry.heldClosed(noRoute, 100 + TravelRetry.STALL_BACKOFF_TICKS));
        // admits/allows still probes at ROUTE_RECHECK_TICKS (20t).
        var probes = new AtomicInteger();
        assertFalse(retry.allows(noRoute, 100 + TravelRetry.ROUTE_RECHECK_TICKS, () -> { probes.incrementAndGet(); return null; }));
        assertEquals(1, probes.get());

        // Harvest failure on arrival skips only that stand, never a 5-block patch.
        retry.clear();
        retry.failedStand(noRoute, "legA", 200);
        assertTrue(retry.heldClosed(noRoute, 240));
        assertFalse(retry.failedNear(7.0, 64.0, 5.0, 1.0, 64.0, 5.0, 5.0, 240), "harvest failure must not close neighboring plants");
        assertFalse(retry.failedNear(5.0, 64.0, 5.0, 1.0, 64.0, 5.0, 5.0, 240));
    }
}
