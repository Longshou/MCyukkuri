package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CarryPauseTest {
    private static CarryPause.Facts facts(
            long now,
            double childX, double childZ,
            double carrierX, double carrierZ,
            boolean hasHome, int homeX, int homeZ,
            float childNutrition,
            boolean feedingThisChild,
            boolean carrierNeedsBlock,
            boolean carrierEating,
            boolean carrierSleeping,
            boolean carrierBroken,
            boolean dangerPresent,
            boolean marching,
            boolean hasErrand) {
        return new CarryPause.Facts(
                now, childX, 64, childZ, carrierX, 64, carrierZ,
                hasHome, homeX, 64, homeZ,
                childNutrition, feedingThisChild, carrierNeedsBlock, carrierEating, carrierSleeping, carrierBroken,
                dangerPresent, marching, hasErrand);
    }

    @Test void arrivedHomeHoldsAfterSettleUntilChildMovesOrHomeChanges() {
        var p = new CarryPause(100, "arrived_home", 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
        // Past flat cooldown, still in same spot with same home: stays paused.
        assertTrue(p.stillHolds(facts(500, 4.2, 0, 2.0, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));
        // Child moved away from where it was set down: reopens.
        assertFalse(p.stillHolds(facts(500, 6.0, 0, 2.0, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));
        // Home changed: reopens.
        assertFalse(p.stillHolds(facts(500, 4.2, 0, 2.0, 0, true, 10, 0, 80, false, false, false, false, false, false, false, false)));
        // March or danger overrides arrived_home.
        assertFalse(p.stillHolds(facts(500, 4.2, 0, 2.0, 0, true, 0, 0, 80, false, false, false, false, false, false, true, false)));
        assertFalse(p.stillHolds(facts(500, 4.2, 0, 2.0, 0, true, 0, 0, 80, false, false, false, false, false, true, false, false)));
    }

    @Test void carrierNeedHoldsWhileNeedPersistsEvenAfterCooldown() {
        var p = new CarryPause(100, "carrier_need", 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
        assertTrue(p.stillHolds(facts(900, 10, 0, 10, 0, true, 0, 0, 80, false, true, false, false, false, false, false, false)));
        assertFalse(p.stillHolds(facts(10, 4, 0, 2, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));
    }

    @Test void feedingHoldsNearSetDownUntilFedOrMoved() {
        var p = new CarryPause(200, "feeding", 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
        assertTrue(p.stillHolds(facts(600, 4.2, 0, 2.0, 0, true, 0, 0, 25, false, false, false, false, false, false, false, false)));
        assertFalse(p.stillHolds(facts(600, 4.2, 0, 2.0, 0, true, 0, 0, 45, false, false, false, false, false, false, false, false)));
        assertFalse(p.stillHolds(facts(600, 7.0, 0, 2.0, 0, true, 0, 0, 25, false, false, false, false, false, false, false, false)));
    }

    @Test void seatBlockedAndNoHomeWaitForChangedConditions() {
        var seat = new CarryPause(100, "seat_blocked", 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
        assertTrue(seat.stillHolds(facts(500, 4.1, 0, 2.1, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));
        assertFalse(seat.stillHolds(facts(500, 6.0, 0, 2.1, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));

        var noHome = new CarryPause(100, "no_home", 4, 64, 0, 2, 64, 0, false, 0, 0, 0);
        assertTrue(noHome.stillHolds(facts(500, 9, 0, 9, 0, false, 0, 0, 80, false, false, false, false, false, false, false, false)));
        assertFalse(noHome.stillHolds(facts(500, 9, 0, 9, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));
    }

    @Test void carrierEatingSleepingBrokenAndErrandReleaseWhenStateClears() {
        var eating = new CarryPause(100, "carrier_eating", 0, 64, 0, 0, 64, 0, true, 0, 64, 0);
        assertTrue(eating.stillHolds(facts(500, 0, 0, 0, 0, true, 0, 0, 80, false, false, true, false, false, false, false, false)));
        assertFalse(eating.stillHolds(facts(500, 0, 0, 0, 0, true, 0, 0, 80, false, false, false, false, false, false, false, false)));

        var errand = new CarryPause(100, "errand_ended", 4, 64, 0, 2, 64, 0, false, 0, 0, 0);
        assertTrue(errand.stillHolds(facts(500, 4, 0, 2, 0, false, 0, 0, 80, false, false, false, false, false, false, false, false)));
        assertFalse(errand.stillHolds(facts(500, 4, 0, 2, 0, false, 0, 0, 80, false, false, false, false, false, false, false, true)));
    }
}
