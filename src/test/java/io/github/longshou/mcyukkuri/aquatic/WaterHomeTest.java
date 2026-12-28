package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
import io.github.longshou.mcyukkuri.mind.Loneliness;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The wish to be on the water, the light doze away from it, and how slowly being unable to get back breaks a mind. */
class WaterHomeTest {
    private static double wish(long away, boolean dusk, double energy, boolean rain) {
        return WaterHome.wish(50, away, dusk, energy, rain);
    }

    @Test void theWishIsTheHomewardPullFromTheFirstMomentAshore() {
        assertEquals(NeedDesire.homeward(50), wish(0, false, 100, false), 1e-9);
    }

    @Test void itGrowsWithTimeAshoreDuskTirednessAndRain() {
        double fresh = wish(0, false, 100, false);
        assertTrue(wish(3000, false, 100, false) > fresh);
        assertTrue(wish(8000, false, 100, false) > wish(3000, false, 100, false));
        assertTrue(wish(0, true, 100, false) > fresh);
        assertTrue(wish(0, false, 20, false) > fresh);
        assertTrue(wish(0, false, 100, true) > fresh);
        assertTrue(WaterHome.wish(100, 4000, false, 100, false) > WaterHome.wish(10, 4000, false, 100, false));
    }

    /** The pull of hunger as the goal reads it (drive/aquatic: hunger_from 55, hunger_slope 3). */
    private static double hunger(int nutrition) { return Math.max(0, 55 - nutrition) * 3; }

    @Test void realHungerWithFoodInReachOutweighsTheStrongestWish() {
        double strongest = WaterHome.wish(100, 8000, true, 0, true);
        assertTrue(WaterHome.weighed(strongest, 0, hunger(30), 0, false) < 20);
        assertTrue(WaterHome.weighed(wish(0, false, 100, false), 0, 0, 0, false) >= 20);
    }

    @Test void hungerAndFoodPlacesWeighStayAgainstLookElsewhere() {
        // Fed: hunger neither keeps her ashore nor sends her looking elsewhere.
        assertEquals(new WaterHome.FoodPull(0, 0), WaterHome.food(0, false, true, true));
        // Food in reach here: stay to eat.
        assertEquals(new WaterHome.FoodPull(45, 0), WaterHome.food(45, true, false, true));
        // Hungry ashore, nothing within 8 blocks yet, not searched out: stay so foraging sweeps 12-24 blocks first.
        var sweep = WaterHome.food(hunger(40), false, false, true);
        assertEquals(45, sweep.stay());
        assertEquals(0, sweep.seek());
        assertTrue(WaterHome.weighed(wish(0, false, 100, false), sweep.seek(), sweep.stay(), 0, false) < 20);
        // Searched out here with an unbare bank (or larder) elsewhere: leave to look elsewhere.
        var leave = WaterHome.food(hunger(40), false, true, true);
        assertEquals(0, leave.stay());
        assertEquals(45, leave.seek());
        assertTrue(WaterHome.weighed(Math.max(wish(0, false, 100, false), 60), leave.seek(), leave.stay(), 0, false) > 60);
        // Searched out here with NO unbare bank (e.g. barren 4x4 puddle, or water_side without boat): do not bounce back.
        var bareBoth = WaterHome.food(hunger(14), false, true, false);
        assertEquals(123, bareBoth.stay());
        assertEquals(0, bareBoth.seek());
        assertTrue(WaterHome.weighed(WaterHome.wish(100, 8000, true, 0, true), bareBoth.seek(), bareBoth.stay(), 0, false) < 0);
    }

    @Test void theNightAshoreWeighsAndWhatHoldsHerEndsIt() {
        assertTrue(WaterHome.weighed(80, 0, 0, 60, false) < WaterHome.weighed(80, 0, 0, 0, false));
        assertTrue(WaterHome.weighed(80, 0, 0, 0, false) < WaterHome.weighed(80, 40, 0, 0, false));
        assertEquals(0, WaterHome.weighed(100, 60, 0, 0, true));
    }

    @Test void sheSaysItNowAndThenAnAttachedOneSooner() {
        assertTrue(WaterHome.sayGap(100) < WaterHome.sayGap(0));
        assertTrue(WaterHome.sayGap(100) >= 1200);
    }

    @Test void awayFromHomeOnlyASpentBodyDozesABoldOneSooner() {
        assertTrue(SleepWakeMath.dozeEnergy(0) < SleepWakeMath.dozeEnergy(100));
        assertTrue(SleepWakeMath.dozeEnergy(100) <= 20);
    }

    private static final Temperament[] CLINGING = {new Temperament(50, 50, 0, 100, 50), new Temperament(50, 50, 30, 70, 50), new Temperament(50, 50, 40, 60, 50)};

    @Test void nothingPressesOnTheMindForManyDaysAndThenItStartsFromNothing() {
        for (var t : CLINGING) {
            assertEquals(0, WaterHome.longing(WaterHome.GRACE, t, false));
            assertTrue(WaterHome.longing(WaterHome.GRACE + 20, t, false) < .01f);
            float before = 0;
            for (long away = WaterHome.GRACE; away <= WaterHome.GRACE + 2L * WaterHome.GROWS; away += 1200) {
                float now = WaterHome.longing(away, t, false);
                assertTrue(now >= before && now - before < .1f, t + " " + away);
                before = now;
            }
        }
    }

    @Test void theBoldAndDetachedNeverFeelIt() {
        var easy = new Temperament(50, 50, 100, 0, 50);
        assertTrue(Loneliness.ratePerMinute(easy) <= 1);
        assertEquals(0, WaterHome.longing(Long.MAX_VALUE / 2, easy, false));
    }

    @Test void itBreaksSeveralTimesAsSlowlyAsALonelyChildAndMakingDoSlowsIt() {
        for (var t : CLINGING) {
            long full = WaterHome.GRACE + WaterHome.GROWS;
            double child = Loneliness.GRACE / 1200.0 + 100 / (Loneliness.ratePerMinute(t) - 1.0);
            double water = WaterHome.GRACE / 1200.0 + 100 / (WaterHome.longing(full, t, false) - 1.0);
            double making = WaterHome.GRACE / 1200.0 + 100 / (WaterHome.longing(full, t, true) - 1.0);
            assertTrue(water >= 3 * child, t + " " + water + " " + child);
            assertTrue(making > water);
        }
    }

    @Test void cruiseWeighsEnergyAgainstShoreReserveInsteadOfFixedThreshold() {
        double speed = 0.08, cost = 1.0 / 80.0;
        double nearReserve = WaterHome.shoreReserve(2.0, speed, cost);
        double farReserve = WaterHome.shoreReserve(20.0, speed, cost);
        double legCost = WaterHome.paddleCost(8.0, speed, cost);
        assertTrue(farReserve > nearReserve);
        assertTrue(WaterHome.RAIN_ESCAPE_ENERGY > farReserve);
        // Below shore reserve + leg cost: cannot afford cruising.
        assertEquals(0, WaterHome.cruiseWant(30, nearReserve + legCost * 0.5, legCost, nearReserve));
        // Well above shore reserve + leg cost: keeps full desire even below old fixed 30 energy.
        assertEquals(30, WaterHome.cruiseWant(30, 12.0, legCost, nearReserve), 1e-9);
        // Farther from shore with low energy: reserve shrinks or zeros cruise desire.
        assertTrue(WaterHome.cruiseWant(30, farReserve + legCost * 0.5, legCost, farReserve) == 0);
        assertTrue(WaterHome.cruiseWant(30, farReserve + legCost + 1.0, legCost, farReserve) < 30);
    }

    @Test void captainDisabledCoversDeadMadStuckAndLongAsleepButNotPeacefulNight() {
        assertTrue(WaterHome.captainDisabled(true, false, false, 0, false));
        assertTrue(WaterHome.captainDisabled(false, true, false, 0, false));
        assertTrue(WaterHome.captainDisabled(false, false, true, 0, false));
        assertTrue(WaterHome.captainDisabled(false, false, false, WaterHome.LONG_ASLEEP_TICKS, true));
        // Peaceful night sleep with dry fed riders does not count as incapacitated.
        assertFalse(WaterHome.captainDisabled(false, false, false, WaterHome.LONG_ASLEEP_TICKS * 5, false));
        // Short daytime nap before LONG_ASLEEP_TICKS is also not incapacitated.
        assertFalse(WaterHome.captainDisabled(false, false, false, WaterHome.LONG_ASLEEP_TICKS - 1, true));
    }
}
