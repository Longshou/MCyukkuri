package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.life.NeedDesire;
import io.github.longshou.mcyukkuri.life.SleepWakeMath;
import io.github.longshou.mcyukkuri.mind.Loneliness;
import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.status.RainShelter;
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

    @Test void aChildSheMeansToFindHoldsHerAshoreOnlyUntilHungerPresses() {
        assertTrue(WaterHome.searchBeforeWater(true, 60));
        assertFalse(WaterHome.searchBeforeWater(true, 0));
        assertFalse(WaterHome.searchBeforeWater(false, 60));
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
        assertEquals(0, WaterHome.longing(Long.MAX_VALUE / 2, easy, false));
    }

    @Test void amphibiousShoreWishesGrowWithTimeAndSocialBond() {
        assertEquals(0, WaterHome.sunWish(500, false, false, 50, 50));
        assertEquals(0, WaterHome.sunWish(5000, false, false, 50, 50));
        assertEquals(0, WaterHome.sunWish(5000, true, true, 50, 50));
        assertEquals(0, WaterHome.sunWish(100, true, false, 50, 50));
        double early = WaterHome.sunWish(1500, true, false, 80, 30);
        double late = WaterHome.sunWish(4000, true, false, 80, 30);
        assertTrue(late > early && early > 0);
        assertTrue(WaterHome.sunBaskTicks(90, 20) > WaterHome.sunBaskTicks(10, 90));
        assertEquals(0, WaterHome.meetWish(90, 90, 90, true, 20));
        double kinNear = WaterHome.meetWish(80, 80, 60, true, 3);
        double strangerFar = WaterHome.meetWish(30, 30, 30, false, 12);
        assertTrue(kinNear > strangerFar && strangerFar > 0);
    }

    @Test void amphibiousReturnHoldsForPassengersYoungAndNonAmphibiousBroodAshore() {
        assertFalse(WaterHome.amphibiousHeld(false, false, false, false, false, false, 80));
        assertTrue(WaterHome.amphibiousHeld(true, false, false, false, false, false, 80));
        assertTrue(WaterHome.amphibiousHeld(false, true, false, false, false, false, 80));
        assertTrue(WaterHome.amphibiousHeld(false, false, true, false, false, false, 80));
        assertTrue(WaterHome.amphibiousHeld(false, false, false, true, false, false, 80));
        assertTrue(WaterHome.amphibiousHeld(false, false, false, false, true, false, 80));
        assertTrue(WaterHome.amphibiousHeld(false, false, false, false, false, true, 80));
        assertTrue(WaterHome.amphibiousHeld(false, false, false, false, false, false, 10));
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

    @Test void captainDisabledDependsOnObservedIssueCourageAgeAndFreshWatch() {
        var none = WaterHome.CaptainIssue.NONE;
        var dead = WaterHome.CaptainIssue.DEAD;
        var mad = WaterHome.CaptainIssue.MAD;
        var spent = WaterHome.CaptainIssue.SPENT;
        var gone = WaterHome.CaptainIssue.OUT_OF_REACH;
        // Normal life (sleeping/eating/visible errand ashore => NONE) never disables.
        assertFalse(WaterHome.captainDisabled(none, Long.MAX_VALUE / 2, 100, true));
        // Bold adult reacts sooner than timid adult, and adults sooner than young.
        assertTrue(WaterHome.captainGrace(dead, 100, true) < WaterHome.captainGrace(dead, 0, true));
        assertTrue(WaterHome.captainGrace(gone, 50, true) < WaterHome.captainGrace(gone, 50, false));
        assertTrue(WaterHome.captainGrace(mad, 50, true) < WaterHome.captainGrace(spent, 50, true));
        assertTrue(WaterHome.captainGrace(spent, 50, true) < WaterHome.captainGrace(gone, 50, true));
        long deadWait = WaterHome.captainGrace(dead, 50, true);
        assertFalse(WaterHome.captainDisabled(dead, deadWait - 1, 50, true));
        assertTrue(WaterHome.captainDisabled(dead, deadWait, 50, true));
        // Watch continuity resets on stale gaps, different hats/captains or changed issues.
        assertTrue(WaterHome.watchContinues(true, true, true, WaterHome.WATCH_STALE_TICKS));
        assertFalse(WaterHome.watchContinues(true, true, true, WaterHome.WATCH_STALE_TICKS + 1));
        assertFalse(WaterHome.watchContinues(false, true, true, 1));
        assertFalse(WaterHome.watchContinues(true, false, true, 1));
        assertFalse(WaterHome.watchContinues(true, true, false, 1));
    }

    @Test void onlyStarvingGrownWithNothingElseLeftMayWadeOneBlockToSeenBank() {
        assertFalse(WaterHome.mayWadeLastResort(false, true, true, false, false, true));
        assertFalse(WaterHome.mayWadeLastResort(true, true, false, false, false, true));
        assertFalse(WaterHome.mayWadeLastResort(true, true, true, false, true, true));
        assertFalse(WaterHome.mayWadeLastResort(true, true, true, true, false, true));
        assertFalse(WaterHome.mayWadeLastResort(true, true, true, false, false, false));
        assertFalse(WaterHome.mayWadeLastResort(true, false, true, false, false, true));
        assertTrue(WaterHome.mayWadeLastResort(true, true, true, false, false, true));
        assertTrue(WaterHome.mayAbandonBoat(true, true, false, false, true, false));
        assertFalse(WaterHome.mayAbandonBoat(true, false, false, true, false, true));
        assertFalse(WaterHome.mayAbandonBoat(false, true, true, true, false, true));
    }

    @Test void youngRainHuddleFollowsPersonalToleranceNotFlatThreshold() {
        float timidSmart = RainShelter.tolerance(0, 100);
        float boldDim = RainShelter.tolerance(100, 0);
        assertTrue(timidSmart < boldDim && boldDim < 15f);
        assertTrue(WaterHome.youngRainHuddle(true, timidSmart, timidSmart));
        assertFalse(WaterHome.youngRainHuddle(true, timidSmart, boldDim));
        assertTrue(WaterHome.youngRainHuddle(true, boldDim, boldDim));
        assertFalse(WaterHome.youngRainHuddle(false, 20f, timidSmart));
    }

    @Test void rainRefugeWeighsCoverAgainstBankWithEnergyBeforehand() {
        double speed = 0.008, cost = 1.0 / 80.0;
        // Thunder overrides dry cover and sends her ashore when possible; otherwise waits to recover.
        assertEquals(WaterHome.RainRefuge.COME_ASHORE,
                WaterHome.chooseRainRefuge(true, true, true, 0, true, false, 10, 5, speed, cost));
        assertEquals(WaterHome.RainRefuge.NONE,
                WaterHome.chooseRainRefuge(true, true, true, 0, false, false, 10, 0, speed, cost));
        // Already dry under cover stays put without spending energy.
        assertEquals(WaterHome.RainRefuge.SHELTER_AFLOAT,
                WaterHome.chooseRainRefuge(false, true, true, 0, true, true, 1, 0, speed, cost));
        // Both affordable: free shore hop wins immediately; otherwise nearer wins.
        assertEquals(WaterHome.RainRefuge.COME_ASHORE,
                WaterHome.chooseRainRefuge(false, false, true, 1.5, true, true, 1.0, 20, speed, cost));
        assertEquals(WaterHome.RainRefuge.SHELTER_AFLOAT,
                WaterHome.chooseRainRefuge(false, false, true, 2.0, true, false, 4.0, 20, speed, cost));
        assertEquals(WaterHome.RainRefuge.COME_ASHORE,
                WaterHome.chooseRainRefuge(false, false, true, 4.0, true, false, 2.0, 20, speed, cost));
        // Energy counts beforehand: #1789 woke at 15 with cover 10 blocks away (cost 15.625) and bank 2 blocks away (cost 3.125).
        assertEquals(WaterHome.RainRefuge.COME_ASHORE,
                WaterHome.chooseRainRefuge(false, false, true, 10.0, true, false, 2.0, 15.0, speed, cost));
        assertEquals(WaterHome.RainRefuge.SHELTER_AFLOAT,
                WaterHome.chooseRainRefuge(false, false, true, 2.0, true, false, 10.0, 15.0, speed, cost));
        // Neither affordable in one leg: positive energy advances toward the cheaper refuge; spent rests first.
        assertEquals(WaterHome.RainRefuge.COME_ASHORE,
                WaterHome.chooseRainRefuge(false, false, true, 14.0, true, false, 11.0, 15.0, speed, cost));
        assertEquals(WaterHome.RainRefuge.SHELTER_AFLOAT,
                WaterHome.chooseRainRefuge(false, false, true, 11.0, true, false, 14.0, 15.0, speed, cost));
        assertEquals(WaterHome.RainRefuge.NONE,
                WaterHome.chooseRainRefuge(false, false, true, 11.0, true, false, 14.0, 0.0, speed, cost));
        assertEquals(WaterHome.RainRefuge.NONE,
                WaterHome.chooseRainRefuge(false, false, false, 0.0, false, false, 0.0, 15.0, speed, cost));
    }

    @Test void reclaimLosesWeightOnRepeatedStallsAndStarvationWhileKeepingCloseFedWish() {
        // Close or well-fed with no stalled streak keeps full reclaim desire.
        assertEquals(85, WaterHome.reclaimWant(85, 0, 80, 20, false), 1e-9);
        assertEquals(85, WaterHome.reclaimWant(85, 0, 10, 3, false), 1e-9);
        // Repeated interrupted/failed attempts without progress decay reclaim smoothly (RB #1451).
        double once = WaterHome.reclaimWant(85, 1, 80, 20, false);
        double twice = WaterHome.reclaimWant(85, 2, 80, 20, false);
        double thrice = WaterHome.reclaimWant(85, 3, 80, 20, false);
        assertTrue(once < 85 && twice < once && thrice < twice);
        // Starving far from hat drops reclaim below floor / urgent forage (34..36) so foraging and shelter win.
        assertTrue(WaterHome.reclaimWant(85, 0, 0, 20, true) <= 20);
        assertTrue(WaterHome.reclaimWant(85, 1, 0, 3, true) <= 20);
        assertTrue(WaterHome.reclaimWant(85, 3, 0, 20, true) < 20);
    }

    @Test void loneSailingYoungEscalatesShoreReturnWithHungerWithoutBoatFood() {
        assertEquals(60, WaterHome.youngAfloatShoreWant(60, 0, false, true), 1e-9);
        assertEquals(60, WaterHome.youngAfloatShoreWant(60, 165, true, true), 1e-9);
        double hungryNoSpot = WaterHome.youngAfloatShoreWant(60, 100, false, false);
        double hungrySpot = WaterHome.youngAfloatShoreWant(60, 100, false, true);
        assertTrue(hungryNoSpot >= 60 + 15, "must climb past DriveMath.LAPSE_RISE (15) to reopen refused landing");
        assertTrue(hungrySpot > hungryNoSpot);
        assertEquals(100, WaterHome.youngAfloatShoreWant(60, 165, false, true), 1e-9);
    }

    @Test void boatFoodWaitsForRainColdAndLowStrengthWhileHungerRisesContinuously() {
        // Calm, warm, rested: keeps normal appetite (nutrition 65 => 30).
        assertEquals(30, WaterHome.boatFoodDesire(30, 65f, false, 0, 80, 6), 1e-9);
        assertEquals(48, WaterHome.boatFoodDesire(48, 59f, true, 0, 80, 6), 1e-9);
        // Rain or cold: nearly-full snacks (nut 59..69) wait completely.
        assertEquals(0, WaterHome.boatFoodDesire(30, 65f, false, 32, 80, 6), 1e-9);
        assertEquals(0, WaterHome.boatFoodDesire(36, 63f, false, 53, 80, 6), 1e-9);
        assertEquals(0, WaterHome.boatFoodDesire(48, 59f, true, 55, 80, 6), 1e-9);
        // Deeper hunger competes continuously against cold/rain; starving still eats from larder or with energy left.
        double mild = WaterHome.boatFoodDesire(100, 35f, false, 60, 80, 6);
        double hungry = WaterHome.boatFoodDesire(100, 20f, false, 60, 80, 6);
        assertTrue(hungry > mild && mild >= 0);
        assertEquals(100, WaterHome.boatFoodDesire(100, 10f, false, 90, 0, 6), 1e-9);
        assertEquals(0, WaterHome.boatFoodDesire(100, 10f, true, 90, 0, 6), 1e-9);
        // Paddling bites yield when strength drops below shore reserve unless starving.
        assertEquals(0, WaterHome.boatFoodDesire(60, 40f, true, 0, 2.0, 6.0), 1e-9);
        assertTrue(WaterHome.boatFoodDesire(60, 40f, true, 0, 4.0, 6.0) < 60);
    }

    @Test void coldBoatReturnsToShoreWhenWokenChilledOrLowOnEnergy() {
        double speed = 0.04, cost = 1.0 / 80.0;
        assertFalse(WaterHome.boatColdReturn(false, false, 0.8, 10, 4, speed, cost, true));
        // Mild chill with plenty of strength does not force urgent return yet (ordinary warmth pull still competes).
        assertFalse(WaterHome.boatColdReturn(true, true, 0.1, 80, 4, speed, cost, false));
        // Woken from a spent cold rest at energy 15 forces immediate return ashore.
        assertTrue(WaterHome.boatColdReturn(true, false, 0.05, 15.0, 8, speed, cost, true));
        // Deep chill or energy barely covering the bank distance forces urgent return.
        assertTrue(WaterHome.boatColdReturn(true, true, 0.35, 80, 4, speed, cost, false));
        assertTrue(WaterHome.boatColdReturn(true, false, 0.50, 80, 4, speed, cost, false));
        assertTrue(WaterHome.boatColdReturn(true, false, 0.05, 5.0, 8, speed, cost, false));
    }

    @Test void boatFailureBandsReopenWhenEnergyRecoversOrColdDeepens() {
        assertTrue(WaterHome.energyBand(0.17) != WaterHome.energyBand(12.69));
        assertEquals(WaterHome.energyBand(0.0), WaterHome.energyBand(5.0));
        assertTrue(WaterHome.energyBand(12.69) < WaterHome.energyBand(30.0));
        assertEquals(0, WaterHome.coldBand(false, false, 0.9));
        assertTrue(WaterHome.coldBand(true, true, 0.25) < WaterHome.coldBand(true, true, 0.50));
        assertTrue(WaterHome.coldBand(true, true, 0.50) < WaterHome.coldBand(true, true, 0.75));
        assertTrue(WaterHome.coldBand(true, false, 0.25) != WaterHome.coldBand(true, true, 0.25));
    }

    @Test void kindActiveParentBracesHeadAndSpentBrimRidersAgainstRockingOnly() {
        // PD #1781 (friendliness=84, attachment=90, int=68) holds head baby #1783 and spent brim juv #1784 during ROCKING.
        assertFalse(WaterHome.rockThrowsRider(true, true, 84, 90, 68, 67, 67));
        assertFalse(WaterHome.rockThrowsRider(false, true, 84, 90, 68, 0, 67));
        assertFalse(WaterHome.rockThrowsRider(false, true, 84, 90, 68, 15, 67));
        // Strong brim riders can still fall on hard rock.
        assertTrue(WaterHome.rockThrowsRider(false, true, 84, 90, 68, 50, 67));
        // Simple-kind parent (int<=25, friend>=75) holds too.
        assertFalse(WaterHome.rockThrowsRider(false, true, 80, 20, 20, 0, 40));
        // Cold/detached, absent, or spent parent still sheds honestly.
        assertTrue(WaterHome.rockThrowsRider(true, true, 20, 20, 60, 0, 67));
        assertTrue(WaterHome.rockThrowsRider(false, true, 20, 20, 60, 0, 67));
        assertTrue(WaterHome.rockThrowsRider(true, false, 84, 90, 68, 0, 0));
        assertTrue(WaterHome.rockThrowsRider(true, true, 84, 90, 68, 0, 0));
    }

    @Test void voyageMustEndWhenEnergyHungerOrHeavyLoadOutweighsMarginToShore() {
        double speed = 0.04, cost = 1.0 / 80.0;
        // Fed, rested, light load: voyage continues.
        assertFalse(WaterHome.voyageMustEnd(60f, 80, 4, speed, cost, false, false));
        // Hungry with food right in reach and plenty of strength: stay and eat first.
        assertFalse(WaterHome.voyageMustEnd(8f, 80, 4, speed, cost, true, false));
        // Starving without food in reach: must end voyage urgently.
        assertTrue(WaterHome.voyageMustEnd(8f, 80, 4, speed, cost, false, false));
        // Low energy relative to bank distance: must end voyage urgently even while fed.
        assertTrue(WaterHome.voyageMustEnd(60f, 6.0, 8, speed, cost, true, false));
        // Heavy load while hungry or tiring ends voyage urgently; light hungry body close to bank stays ordinary.
        assertTrue(WaterHome.voyageMustEnd(18f, 80, 4, speed, cost, false, true));
        assertTrue(WaterHome.voyageMustEnd(60f, 12.0, 4, speed, cost, false, true));
        assertFalse(WaterHome.voyageMustEnd(25f, 80, 4, speed, cost, false, false));
        // Long voyage with no food in reach relative to remaining nutrition ends before starvation.
        assertTrue(WaterHome.voyageMustEnd(18f, 80, 16, speed, cost, false, false));
    }
}
