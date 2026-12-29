package io.github.longshou.mcyukkuri.predator;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PredatorMigrationBalanceTest {
    @Test void keepsGroundAfterRecentMealAndSingleDrySpell() {
        var fed = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                3.0, 6, 4000, false, false, false, 80, 80, 20, 40, 80, 1.0));
        assertFalse(fed.leave());
        assertEquals("recent_meal", fed.blockedReason());

        var oneNight = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                1.0, 1, 18000, false, false, false, 50, 50, 50, 40, 80, 1.0));
        assertFalse(oneNight.leave());
    }

    @Test void leavesAfterSustainedHungryNightsAndEmptyFlights() {
        var bold = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                2.0, 3, 30000, false, false, false, 85, 80, 25, 35, 80, 1.0));
        var timid = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                2.0, 3, 30000, false, false, false, 15, 25, 85, 35, 80, 1.0));
        assertTrue(bold.leave(), bold.text());
        assertFalse(timid.leave(), timid.text());
        assertTrue(bold.threshold() < timid.threshold());
    }

    @Test void nestlingAndWeaknessHoldPredatorBack() {
        var nestling = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                2.0, 3, 28000, true, false, false, 50, 50, 50, 35, 80, 1.0));
        var starvingWithNestling = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                6.0, 10, 90000, true, false, false, 95, 95, 10, 35, 80, 1.0));
        var weak = PredatorMigrationBalance.evaluate(new PredatorMigrationBalance.Inputs(
                4.0, 8, 60000, false, false, false, 80, 80, 20, 5, 10, 0.2));
        assertFalse(nestling.leave());
        assertEquals("nestling", nestling.blockedReason());
        assertFalse(starvingWithNestling.leave());
        assertEquals("nestling", starvingWithNestling.blockedReason());
        assertFalse(weak.leave());
        assertEquals("too_weak", weak.blockedReason());
    }

    @Test void perchScoringRequiresPreyAndDistanceWithoutForeignTerritory() {
        assertEquals(Double.NEGATIVE_INFINITY, PredatorMigrationBalance.perchScore(0, 10, 48, true, false, 0, 0, 50));
        assertEquals(Double.NEGATIVE_INFINITY, PredatorMigrationBalance.perchScore(3, 10, 16, true, false, 0, 0, 50));
        assertEquals(Double.NEGATIVE_INFINITY, PredatorMigrationBalance.perchScore(3, 10, 48, true, true, 0, 0, 50));
        double rich = PredatorMigrationBalance.perchScore(3, 8, 48, true, false, 0, 1, 50);
        double poor = PredatorMigrationBalance.perchScore(1, 20, 48, false, false, 0, 1, 50);
        assertTrue(rich > poor);
    }

    @Test void perchScoringFavorsQuietEdgeOverWatchedCrowdAndArmedDefenders() {
        double edge = PredatorMigrationBalance.perchScore(5, 15, 48, true, false, 0, 1, 50);
        double center = PredatorMigrationBalance.perchScore(14, 3, 48, true, false, 0, 10, 50);
        double defended = PredatorMigrationBalance.perchScore(5, 15, 48, true, false, 1, 1, 50);
        double timidCrowd = PredatorMigrationBalance.perchScore(6, 8, 48, true, false, 0, 6, 15);
        double boldCrowd = PredatorMigrationBalance.perchScore(6, 8, 48, true, false, 0, 6, 85);
        assertTrue(edge > center, "edge=" + edge + " center=" + center);
        assertTrue(edge > defended, "edge=" + edge + " defended=" + defended);
        assertTrue(boldCrowd > timidCrowd, "bold=" + boldCrowd + " timid=" + timidCrowd);
        assertTrue(Double.isFinite(defended));
    }

    @Test void followTargetPersistsUntilArrivalTimeoutOrDeadOrAbandonedLeader() {
        assertTrue(PredatorMigrationBalance.keepFollow(true, false, false, false, false, false), "unloaded leader keeps follow");
        assertTrue(PredatorMigrationBalance.keepFollow(true, false, false, true, true, true), "active leader keeps follow");
        assertFalse(PredatorMigrationBalance.keepFollow(true, true, false, true, true, true), "arrival clears follow");
        assertFalse(PredatorMigrationBalance.keepFollow(true, false, true, true, true, true), "timeout clears follow");
        assertFalse(PredatorMigrationBalance.keepFollow(true, false, false, true, false, true), "dead leader clears follow");
        assertFalse(PredatorMigrationBalance.keepFollow(true, false, false, true, true, false), "abandoned leader clears follow");
        assertFalse(PredatorMigrationBalance.keepFollow(false, false, false, true, true, true), "no follow stays false");
    }
}
