package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HungerDriveTest {
    @Test
    void aCropWarningLetsTheDefiantChewLongerButNeverSwallow() {
        var timid = new Temperament(50, 75, 25, 50, 75);
        var bold = new Temperament(50, 10, 90, 50, 10);
        assertEquals(3, HungerDrive.cropYieldTick(timid, 1, 44));
        assertEquals(25, HungerDrive.cropYieldTick(bold, 1, 44));
        assertEquals(17, HungerDrive.cropYieldTick(bold, 1, 18));
    }

    @Test
    void fedBodiesKeepTheOrdinarySearchAndStarvingOnesDoubleIt() {
        assertEquals(1, HungerDrive.reachScale(60), 1e-9);
        assertEquals(1, HungerDrive.reachScale(30), 1e-9);
        assertEquals(1.5, HungerDrive.reachScale(15), 1e-9);
        assertEquals(2, HungerDrive.reachScale(0), 1e-9);
        assertEquals(3, HungerDrive.sweepAttempts(50));
        assertEquals(8, HungerDrive.sweepAttempts(0));
    }

    @Test
    void noticeRangeGrowsWithHungerAndBoldnessAndShrinksInTheDark() {
        assertEquals(8, HungerDrive.noticeRange(75, 50, false), 1e-9);
        assertEquals(8, HungerDrive.noticeRange(90, 50, false), 1e-9);
        assertEquals(20, HungerDrive.noticeRange(15, 50, false), 1e-9);
        assertEquals(20, HungerDrive.noticeRange(0, 50, false), 1e-9);
        assertEquals(14, HungerDrive.noticeRange(45, 50, false), 1e-9);
        assertTrue(HungerDrive.noticeRange(45, 80, false) > HungerDrive.noticeRange(45, 50, false));
        assertTrue(HungerDrive.noticeRange(45, 20, false) < HungerDrive.noticeRange(45, 50, false));
        assertEquals(.6 * 14, HungerDrive.noticeRange(45, 50, true), 1e-9);
        assertEquals(4, HungerDrive.noticeRange(75, 0, true), 1e-9);
        for (int n = 0; n <= 100; n += 5)
            for (int b = 0; b <= 100; b += 10) {
                double day = HungerDrive.noticeRange(n, b, false);
                assertTrue(day >= 4 && day <= 26.1);
                assertTrue(HungerDrive.noticeRange(n, b, true) <= day);
                if (n >= 5) assertTrue(HungerDrive.noticeRange(n - 5, b, false) >= day);
            }
    }

    @Test
    void sleeperWakesForHungerByRangeFromTwentyToThirty() {
        assertEquals(20, HungerDrive.wakeLevel(0), 1e-6);
        assertEquals(30, HungerDrive.wakeLevel(100), 1e-6);
        assertTrue(HungerDrive.wakeLevel(40) < HungerDrive.wakeLevel(90));
    }

    @Test
    void refusedFoodIsLeftAloneUntilExpiryOrTheBodyMovesOn() {
        var memory = new HungerDrive.Rejections();
        var item = UUID.randomUUID();
        memory.reject(item, 100, 0, 0);
        assertTrue(memory.rejected(item, 150, 2, 2));
        assertFalse(memory.rejected(item, 100 + HungerDrive.REJECT_TICKS, 2, 2));
        memory.reject(item, 100, 0, 0);
        assertFalse(memory.rejected(item, 150, 20, 0));
        assertFalse(memory.rejected(item, 151, 0, 0));
    }

    @Test
    void fruitlessSearchStandsUntilTheBodyMovesOrHungerWidensIt() {
        var memory = new HungerDrive.FruitlessSearch();
        assertFalse(memory.stands(0, 0, 13, 3, 1));
        memory.remember(0, 0, 13, 3);
        // Pacing the same pen with the same search: it stands, however long.
        assertTrue(memory.stands(2, 2, 13, 3, 1));
        // A narrower search (it ate a little) is inside the failed one.
        assertTrue(memory.stands(0, 0, 12, 3, 4));
        // One more destination to try, or enough extra reach for this body, is a new search.
        assertFalse(memory.stands(0, 0, 13, 4, 1));
        memory.remember(0, 0, 13, 3);
        assertTrue(memory.stands(0, 0, 15, 3, 4));
        assertFalse(memory.stands(0, 0, 14, 3, 1));
        memory.remember(0, 0, 13, 3);
        assertFalse(memory.stands(HungerDrive.REJECT_MOVED + 1, 0, 13, 3, 1));
        // Once dropped it stays dropped until a new failure is remembered.
        assertFalse(memory.stands(0, 0, 13, 3, 1));
        memory.remember(0, 0, 13, 3);
        memory.forget();
        assertFalse(memory.stands(0, 0, 13, 3, 1));
    }

    @Test
    void fruitlessSearchTrustFadesFasterWhenHungry() {
        var memory = new HungerDrive.FruitlessSearch();
        long starvingTrust = HungerDrive.FruitlessSearch.trustTicks(0, 50);
        long urgentTrust = HungerDrive.FruitlessSearch.trustTicks(HungerDrive.URGENT, 50);
        assertTrue(starvingTrust < urgentTrust);
        assertTrue(HungerDrive.FruitlessSearch.trustTicks(15, 90) < HungerDrive.FruitlessSearch.trustTicks(15, 10));

        // Saturated reach=64, attempts=8 at nutrition=0 still expires quickly instead of freezing forever.
        memory.remember(0, 0, 64, 8, 0f, 1000L);
        assertTrue(memory.everEmpty());
        assertTrue(memory.stands(0, 0, 64, 8, 2.5, 0f, 1000L + starvingTrust - 1, 50));
        assertFalse(memory.stands(0, 0, 64, 8, 2.5, 0f, 1000L + starvingTrust, 50));
        // Ever-empty stays set while retrying so last-resort food remains eligible until forget().
        assertTrue(memory.everEmpty());
        memory.forget();
        assertFalse(memory.everEmpty());

        // Dropping nutrition after remember also shortens the remaining trust window.
        memory.remember(0, 0, 64, 8, 28f, 1000L);
        assertTrue(memory.stands(0, 0, 64, 8, 2.5, 28f, 1000L + starvingTrust, 50));
        assertFalse(memory.stands(0, 0, 64, 8, 2.5, 0f, 1000L + starvingTrust, 50));
    }

    @Test
    void boldBodiesRetrySoonerThanTimidOnes() {
        assertEquals(4, HungerDrive.retryWidening(0), 1e-9);
        assertEquals(1, HungerDrive.retryWidening(100), 1e-9);
        assertEquals(1, HungerDrive.retryWidening(150), 1e-9);
        assertTrue(HungerDrive.retryWidening(70) < HungerDrive.retryWidening(30));
    }

    @Test
    void memoryStaysBounded() {
        var memory = new HungerDrive.Rejections();
        var first = UUID.randomUUID();
        memory.reject(first, 0, 0, 0);
        for (int i = 0; i < 40; i++) memory.reject(UUID.randomUUID(), i, 0, 0);
        var last = UUID.randomUUID();
        memory.reject(last, 50, 0, 0);
        assertTrue(memory.rejected(last, 51, 0, 0));
    }

    @Test
    void seekThresholdStartsBeforeUrgentAndRisesWithIntelligenceAndYoung() {
        float dull = HungerDrive.seekThreshold(20, false);
        float clever = HungerDrive.seekThreshold(90, false);
        float parent = HungerDrive.seekThreshold(50, true);
        float single = HungerDrive.seekThreshold(50, false);
        assertTrue(dull >= HungerDrive.URGENT && dull > 30);
        assertTrue(clever > dull);
        assertTrue(parent > single);
        assertTrue(HungerDrive.seekThreshold(100, true) <= 65);
        assertEquals(single, HungerDrive.seekThreshold(50, false, HungerDrive.REFERENCE_PACE), 1e-6);
        float slow = HungerDrive.seekThreshold(50, false, HungerDrive.REFERENCE_PACE * 0.4);
        assertTrue(slow > single, "slower body must set out earlier than a fast one");
        assertEquals(70f, HungerDrive.seekThreshold(100, true, 0.001), 1e-6);
    }

    @Test
    void unreachableTtlScalesWithBodyTravelTimeAndStaysBounded() {
        assertEquals(HungerDrive.UNREACHABLE_MIN_TTL, HungerDrive.unreachableTtl(12, 0.07));
        assertEquals(HungerDrive.UNREACHABLE_MIN_TTL, HungerDrive.unreachableTtl(10, 0));
        assertTrue(HungerDrive.unreachableTtl(6, 0.004) > 2000,
                "slow body walking 6 blocks needs memory longer than its trip");
        assertEquals(HungerDrive.UNREACHABLE_MAX_TTL, HungerDrive.unreachableTtl(20, 0.001));
    }

    @Test
    void unreachableTtlFadesWithHungerSoTrappedAndFreedBodiesRetry() {
        long base = HungerDrive.unreachableTtl(20, 0.001);
        assertEquals(base, HungerDrive.unreachableTtl(20, 0.001, HungerDrive.URGENT));
        assertEquals(base, HungerDrive.unreachableTtl(20, 0.001, 50f));
        long half = HungerDrive.unreachableTtl(20, 0.001, HungerDrive.URGENT / 2f);
        long starving = HungerDrive.unreachableTtl(20, 0.001, 0f);
        assertTrue(starving < half && half < base, "expected starving < half < urgent TTL");
        assertTrue(starving >= 120L && HungerDrive.unreachableTtl(12, 0.07, 0f) >= 120L);
    }
}
