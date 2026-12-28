package io.github.longshou.mcyukkuri.entity.presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GaitHysteresisTest {
    @Test void aRealStandstillShowsIdleAtOnce() {
        // A walk bridges a shuffle of a few ticks only, then the standing clip shows at once.
        assertTrue(GaitHysteresis.showWalk(true, false, 0, false));
        assertTrue(GaitHysteresis.showWalk(false, true, 1, false));
        assertTrue(GaitHysteresis.showWalk(false, true, GaitHysteresis.STOP_TICKS - 1, false));
        assertFalse(GaitHysteresis.showWalk(false, true, GaitHysteresis.STOP_TICKS, false));
        assertFalse(GaitHysteresis.showWalk(false, false, 0, true));
        assertTrue(GaitHysteresis.STOP_TICKS >= 3 && GaitHysteresis.STOP_TICKS <= 5);
        // Once standing still the standing clip replaces the walk at once, however recently the walk started.
        assertEquals("idle", GaitHysteresis.hold("run", "idle", false, 0));
        assertEquals("idle", GaitHysteresis.hold("run", "idle", false, GaitHysteresis.HOLD_TICKS - 1));
        assertEquals("swagger_idle", GaitHysteresis.hold("swagger_walk", "swagger_idle", false, 1));
        // A brief pause holding a walk clip keeps the current walk gait rather than snapping run -> waddle on tick 1.
        assertEquals("run", GaitHysteresis.hold("run", "waddle", false, 0));
        assertEquals("waddle", GaitHysteresis.hold("waddle", "run", false, 0));
        // Starting to move shows its walk at once, and expressive clips are never held.
        assertEquals("run", GaitHysteresis.hold("idle", "run", true, 0));
        assertEquals("puff", GaitHysteresis.hold("run", "puff", true, 1));
    }

    @Test void aPauseOnTheWayKeepsTheWaddle() {
        // It turns round on the spot or lets a body pass, its way still in hand: no standing clip in between, but not for ever.
        assertTrue(GaitHysteresis.showWalk(false, true, GaitHysteresis.STOP_TICKS, true));
        assertTrue(GaitHysteresis.showWalk(false, true, GaitHysteresis.PAUSE_TICKS - 1, true));
        assertFalse(GaitHysteresis.showWalk(false, true, GaitHysteresis.PAUSE_TICKS, true));
    }

    @Test void theHoldOnlyDampsGaitChatterWhileStillMoving() {
        // walk<->run style flicker while moving holds for 1.0 s, then switches.
        assertEquals("swagger_walk", GaitHysteresis.hold("swagger_walk", "run", true, 1));
        assertEquals("swagger_walk", GaitHysteresis.hold("swagger_walk", "run", true, GaitHysteresis.HOLD_TICKS - 1));
        assertEquals("run", GaitHysteresis.hold("swagger_walk", "run", true, GaitHysteresis.HOLD_TICKS));
        // idle<->run flicker while moving: a standing request cannot repaint the moving walk inside the hold.
        assertEquals("run", GaitHysteresis.hold("run", "idle", true, 1));
        // A one-tick toggle storm while moving switches at most once per HOLD_TICKS.
        String shown = "run";
        long since = 0;
        int changes = 0;
        for (long tick = 1; tick <= 50; tick++) {
            String want = tick % 2 == 0 ? "run" : "swagger_walk";
            String next = GaitHysteresis.hold(shown, want, true, tick - since);
            if (!next.equals(shown)) {
                shown = next;
                since = tick;
                changes++;
            }
        }
        assertTrue(changes >= 1 && changes * GaitHysteresis.HOLD_TICKS <= 50);
    }

    @Test void ambientStandsYieldToBriefPauseAndExpressiveStandsWaitToWalk() {
        assertTrue(GaitHysteresis.yieldsToPause("droop"));
        assertTrue(GaitHysteresis.yieldsToPause("look_around"));
        assertTrue(GaitHysteresis.yieldsToPause("beg"));
        assertFalse(GaitHysteresis.yieldsToPause("sleep"));
        assertFalse(GaitHysteresis.yieldsToPause("greet"));
        assertFalse(GaitHysteresis.yieldsToPause("snuggle_right"));
        assertTrue(GaitHysteresis.waitsToWalk("greet"));
        assertTrue(GaitHysteresis.waitsToWalk("droop"));
        assertTrue(GaitHysteresis.waitsToWalk("puff"));
        assertTrue(GaitHysteresis.waitsToWalk("puff_teary"));
        assertFalse(GaitHysteresis.waitsToWalk("idle"));
        assertFalse(GaitHysteresis.waitsToWalk("swagger_idle"));
    }

    @Test void clipChoiceCoversStartStopBlockedSlowFrailCarriedPushedAndWater() {
        // Start: real displacement starts a walk immediately.
        assertTrue(GaitHysteresis.isMoving(0.03 * 0.03, "waddle"));
        assertTrue(GaitHysteresis.chooseWalk(true, false, 0, false, false, false, false));

        // Stop: sub-pixel drift does not count as movement, so walk ends at STOP_TICKS.
        assertFalse(GaitHysteresis.isMoving(0.0012 * 0.0012, "waddle"));
        assertFalse(GaitHysteresis.isMoving(0.002 * 0.002, "run"));
        assertFalse(GaitHysteresis.chooseWalk(false, true, GaitHysteresis.STOP_TICKS, false, false, false, false));

        // Blocked: wall-scrape below floor with a path in hand stops within about half a second (PAUSE_TICKS <= 10).
        assertTrue(GaitHysteresis.PAUSE_TICKS <= 10);
        assertFalse(GaitHysteresis.isMoving(0.002 * 0.002, "waddle"));
        assertTrue(GaitHysteresis.chooseWalk(false, true, GaitHysteresis.PAUSE_TICKS - 1, true, false, false, false));
        assertFalse(GaitHysteresis.chooseWalk(false, true, GaitHysteresis.PAUSE_TICKS, true, false, false, false));

        // Slow frail body: genuine slow pace (0.005 b/t) walks, while 0.0012 b/t coast stands still.
        assertTrue(GaitHysteresis.isMoving(0.005 * 0.005, "frail_walk"));
        assertFalse(GaitHysteresis.isMoving(0.0012 * 0.0012, "frail_walk"));
        assertTrue(GaitHysteresis.chooseWalk(
                GaitHysteresis.isMoving(0.005 * 0.005, "frail_walk"), false, 0, true, false, false, false));
        assertFalse(GaitHysteresis.chooseWalk(
                GaitHysteresis.isMoving(0.0012 * 0.0012, "frail_walk"), false, 0, true, false, false, false));

        // Slow crawl: median weak_crawl speed (0.0036 b/t) walks, sub-pixel jitter stands still.
        assertTrue(GaitHysteresis.isMoving(0.0036 * 0.0036, "weak_crawl"));
        assertFalse(GaitHysteresis.isMoving(0.001 * 0.001, "weak_crawl"));

        // Carried: never shows a ground walk even when the carrier moves.
        assertFalse(GaitHysteresis.chooseWalk(true, true, 0, true, true, false, false));

        // Pushed by a neighbour: does not start a walk from a stand.
        assertFalse(GaitHysteresis.chooseWalk(true, false, 0, false, false, false, true));

        // In water: never shows a ground walk.
        assertFalse(GaitHysteresis.chooseWalk(true, true, 0, true, false, true, false));
    }
}
