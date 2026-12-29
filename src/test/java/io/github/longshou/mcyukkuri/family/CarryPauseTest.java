package io.github.longshou.mcyukkuri.family;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CarryPauseTest {
    private static CarryPause.Facts base(long now) {
        return new CarryPause.Facts(
                now, 4, 64, 0, 2, 64, 0,
                true, 0, 64, 0,
                80, false, false, false, false, false,
                false, false, false,
                false, false, false, false);
    }

    private static CarryPause pause(String reason) {
        return pause(reason, null);
    }

    private static CarryPause pause(String reason, String needCause) {
        return new CarryPause(100, reason, needCause, 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
    }

    private static CarryPause.Facts with(CarryPause.Facts f,
            double childX, double carrierX, boolean hasHome, int homeX,
            float childNutrition, boolean feedingPossible, boolean carrierNeedActive,
            boolean carrierEating, boolean carrierSleeping, boolean carrierBroken,
            boolean danger, boolean marching, boolean hasErrand,
            boolean wet, boolean cold, boolean crying, boolean night) {
        return new CarryPause.Facts(
                f.now(), childX, 64, 0, carrierX, 64, 0,
                hasHome, homeX, 64, 0,
                childNutrition, feedingPossible, carrierNeedActive, carrierEating, carrierSleeping, carrierBroken,
                danger, marching, hasErrand,
                wet, cold, crying, night);
    }

    @Test void noReasonHoldsForeverExceptActiveSleepBesideSafeChild() {
        String[] reasons = {
                "feeding", "arrived_home", "reached_nest", "reached_cover",
                "carrier_need", "carrier_eating", "carrier_broken",
                "no_home", "errand_ended", "migration_ended",
                "seat_blocked", "timeout", "release", "predator_set_down", "other"
        };
        for (String r : reasons) {
            var p = pause(r, "hunger");
            var f = with(base(p.maxUntil()), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, false, false, false, false);
            assertFalse(p.stillHolds(f), r + " must expire at maxUntil");
        }
    }

    @Test void sleepingParentHoldsWithoutFadingUntilDistressOrDeparture() {
        var p = pause("carrier_sleeping");
        var safe = with(base(p.maxUntil() + 20_000), 4, 2, true, 0, 80, false, false, false, true, false, false, true, false, false, false, false, true);
        assertEquals(1.0, p.holdWeight(safe), "holds all night without fading even during march");
        assertTrue(p.stillHolds(safe));
        assertFalse(p.stillHolds(with(safe, 4, 2, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, true)), "awake");
        assertFalse(p.stillHolds(with(safe, 4, 12.5, true, 0, 80, false, false, false, true, false, false, false, false, false, false, false, true)), "beyond 8 blocks");
        assertFalse(p.stillHolds(with(safe, 4, 2, true, 0, 80, false, false, false, true, false, true, false, false, false, false, false, true)), "danger");
        assertFalse(p.stillHolds(with(safe, 4, 2, true, 0, 80, false, false, false, true, false, false, false, false, true, false, false, true)), "wet");
        assertFalse(p.stillHolds(with(safe, 4, 2, true, 0, 80, false, false, false, true, false, false, false, false, false, true, false, true)), "cold");
        assertFalse(p.stillHolds(with(safe, 4, 2, true, 0, 80, false, false, false, true, false, false, false, false, false, false, true, true)), "crying");
    }

    @Test void everyReasonWeighsLessWithTimeAndPerceivedNeedOrDanger() {
        String[] reasons = {
                "feeding", "arrived_home", "reached_nest", "reached_cover",
                "carrier_need", "carrier_eating", "carrier_broken",
                "no_home", "errand_ended", "migration_ended",
                "seat_blocked", "timeout", "release", "predator_set_down"
        };
        for (String r : reasons) {
            var p = pause(r, "hunger");
            var calm = with(base(100), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, false, false, false, false);
            assertTrue(p.stillHolds(calm), r + " holds while calm and fresh");
            var later = with(base(350), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, false, false, false, false);
            assertTrue(p.holdWeight(later) < p.holdWeight(calm), r + " fades with time");
            var danger = with(base(50), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, true, false, false, false, false, false, false);
            assertFalse(p.stillHolds(danger), r + " reopens on perceived danger");
            var wetCold = with(base(50), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, true, true, false, false);
            assertFalse(p.stillHolds(wetCold), r + " reopens for a wet cold child");
            var cryingNight = with(base(50), 4, 2, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, false, false, true, true);
            assertEquals("feeding".equals(r), p.stillHolds(cryingNight), r + ": a crying child at night reopens it, unless its meal is just being served");
            var far = with(base(50), 4, 12.5, !"no_home".equals(r), 0, 20, true, true, true, true, true, false, false, false, false, false, false, false);
            assertFalse(p.stillHolds(far), r + " reopens when child is far out of the way");
        }
    }

    @Test void aHungryOneCryingAtNightIsFedNotLiftedAgain() {
        var p = pause("feeding");
        var f = base(110);
        assertTrue(p.stillHolds(with(f, 4, 2, true, 0, 20, true, false, false, false, false, false, false, false, false, false, true, true)));
        assertFalse(p.stillHolds(with(f, 4, 2, true, 0, 20, true, false, false, false, false, true, false, false, false, false, true, true)), "danger still lifts it");
    }

    @Test void feedingRequiresActualMealOpportunityAndMovesAwayOrEats() {
        var p = new CarryPause(200, "feeding", null, 4, 64, 0, 2, 64, 0, true, 0, 64, 0);
        // No food / not feeding: must NOT block even while hungry and near.
        assertFalse(p.stillHolds(with(base(220), 4.1, 2, true, 0, 20, false, false, false, false, false, false, false, false, false, false, false, false)));
        // Possible meal, hungry, near, calm: holds during fade.
        assertTrue(p.stillHolds(with(base(220), 4.1, 2, true, 0, 20, true, false, false, false, false, false, false, false, false, false, false, false)));
        // Child fed or moved away: reopens.
        assertFalse(p.stillHolds(with(base(220), 4.1, 2, true, 0, 45, true, false, false, false, false, false, false, false, false, false, false, false)));
        assertFalse(p.stillHolds(with(base(220), 6.0, 2, true, 0, 20, true, false, false, false, false, false, false, false, false, false, false, false)));
    }

    @Test void reachedCoverAndNestReopenWhenParentLeaves() {
        for (String r : new String[]{"reached_cover", "reached_nest", "arrived_home"}) {
            var p = pause(r);
            assertTrue(p.stillHolds(with(base(200), 4.2, 2.2, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
            assertFalse(p.stillHolds(with(base(200), 4.2, 4.5, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
        }
    }

    @Test void carrierNeedHoldsOnSpecificNeedCauseAndReleasesWhenCleared() {
        var hunger = pause("carrier_need", "hunger");
        assertTrue(hunger.stillHolds(with(base(150), 4, 2, true, 0, 80, false, true, false, false, false, false, false, false, false, false, false, false)));
        assertFalse(hunger.stillHolds(with(base(150), 4, 2, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
        // Marching overrides non-incapable pauses, including carrier_need.
        assertFalse(hunger.stillHolds(with(base(150), 4, 2, true, 0, 80, false, true, false, false, false, false, true, false, false, false, false, false)));
    }

    @Test void wetAloneOvercomesFadedHoldAndErrandOrMigrationEndReopen() {
        var p = pause("errand_ended");
        assertTrue(p.stillHolds(with(base(100), 4, 2, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
        assertFalse(p.stillHolds(with(base(100), 4, 2, true, 0, 80, false, false, false, false, false, false, false, true, false, false, false, false)));
        assertFalse(p.stillHolds(with(base(300), 4, 2, true, 0, 80, false, false, false, false, false, false, false, false, true, false, false, false)));

        var seat = pause("seat_blocked");
        assertTrue(seat.stillHolds(with(base(200), 4.1, 2.1, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
        assertFalse(seat.stillHolds(with(base(200), 6.0, 2.1, true, 0, 80, false, false, false, false, false, false, false, false, false, false, false, false)));
    }

    @Test void carryDoesNotRestartWhileSetDownIsAlreadyRequested() {
        assertTrue(CarryPause.shouldBeginCarry(true, false, false, false, false));
        assertFalse(CarryPause.shouldBeginCarry(true, false, false, false, true));
        assertFalse(CarryPause.shouldBeginCarry(false, false, false, false, false));
        assertFalse(CarryPause.shouldBeginCarry(true, true, false, false, false));
        assertFalse(CarryPause.shouldBeginCarry(true, false, true, false, false));
        assertFalse(CarryPause.shouldBeginCarry(true, false, false, true, false));
    }
}
