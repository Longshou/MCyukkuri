package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
import io.github.longshou.mcyukkuri.mind.Loneliness;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test void aRealNeedOutweighsAFreshWish() {
        // set_out subtracts twice the need that holds her ashore: a meal she is as hungry for as the errand line is enough
        assertTrue(wish(8000, true, 20, true) - 2 * NeedDesire.meal(40) < 20);
    }

    @Test void awayFromHomeOnlyASpentBodyDozesABoldOneSooner() {
        assertTrue(SleepWakeMath.dozeEnergy(0) < SleepWakeMath.dozeEnergy(100));
        assertTrue(SleepWakeMath.dozeEnergy(100) <= 20);
    }

    @Test void nothingPressesOnTheMindForManyDays() {
        assertEquals(0, WaterHome.longing(WaterHome.GRACE, new Temperament(50, 50, 0, 100, 50), false));
    }

    @Test void thenItBreaksSeveralTimesAsSlowlyAsALonelyChildAndMakingDoSlowsIt() {
        for (var t : new Temperament[] {new Temperament(50, 50, 0, 100, 50), new Temperament(50, 50, 30, 70, 50), new Temperament(50, 50, 50, 50, 50)}) {
            double child = Loneliness.GRACE / 1200.0 + 100 / (Loneliness.ratePerMinute(t) - 1.0);
            double water = WaterHome.GRACE / 1200.0 + 100 / (WaterHome.longing(WaterHome.GRACE + 1, t, false) - 1.0);
            double making = WaterHome.GRACE / 1200.0 + 100 / (WaterHome.longing(WaterHome.GRACE + 1, t, true) - 1.0);
            assertTrue(water >= 3 * child, t + " " + water + " " + child);
            assertTrue(making > water);
        }
    }
}
