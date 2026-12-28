package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StalkRulesTest {
    @Test void allowsUpToThreeStalksOnly() {
        assertTrue(StalkRules.canAddBrood(false, 0, false));
        assertTrue(StalkRules.canAddBrood(false, 0, true));
        assertTrue(StalkRules.canAddBrood(false, 1, true));
        assertTrue(StalkRules.canAddBrood(false, 2, true));
        assertFalse(StalkRules.canAddBrood(false, 3, true));
        assertFalse(StalkRules.canAddBrood(false, 1, false));
        assertFalse(StalkRules.canAddBrood(true, 0, true));
    }

    @Test void birthSizeDecreasesWithStalkCountAndMotherTotalAndRespectsCaps() {
        float[] caps = {0.19f, 0.19f, 0.165f, 0.13f, 0.107f};
        float prev = 1f;
        for (int n = 1; n <= 5; n++) {
            float mid = StalkRules.stemBirthScale(n, n, 0.10f, caps[n - 1], 0.5);
            assertTrue(mid < prev, "count " + n + " must be smaller than " + (n - 1) + ": " + mid + " vs " + prev);
            assertTrue(mid >= 0.10f && mid <= caps[n - 1], "out of bounds for " + n + ": " + mid);
            float lo = StalkRules.stemBirthScale(n, n, 0.10f, caps[n - 1], 0.0);
            float hi = StalkRules.stemBirthScale(n, n, 0.10f, caps[n - 1], 1.0);
            assertTrue(hi > lo && lo >= 0.10f && hi <= caps[n - 1], "jitter must stay small and valid for " + n);
            prev = mid;
        }
        float oneAlone = StalkRules.stemBirthScale(1, 1, 0.10f, 0.19f, 0.5);
        float oneOfTwo = StalkRules.stemBirthScale(1, 2, 0.10f, 0.19f, 0.5);
        float oneOfThree = StalkRules.stemBirthScale(1, 3, 0.10f, 0.19f, 0.5);
        assertTrue(oneOfTwo < oneAlone && oneOfThree < oneOfTwo);

        float threeAlone = StalkRules.stemBirthScale(3, 3, 0.10f, 0.165f, 0.5);
        float threeOfSix = StalkRules.stemBirthScale(3, 6, 0.10f, 0.165f, 0.5);
        float threeOfNine = StalkRules.stemBirthScale(3, 9, 0.10f, 0.165f, 0.5);
        assertTrue(threeOfSix < threeAlone && threeOfNine < threeOfSix);
        assertEquals(0.10f, StalkRules.stemBirthScale(3, 9, 0.10f, 0.165f, 0.5), 1e-5f);
    }

    @Test void earlyFallSurvivalChecksEightyPercentBoundary() {
        assertFalse(StalkRules.survivesEarlyFall(0.799f));
        assertFalse(StalkRules.survivesEarlyFall(Float.NaN));
        assertTrue(StalkRules.survivesEarlyFall(0.80f));
        assertTrue(StalkRules.survivesEarlyFall(0.95f));
    }

    @Test void crowdedBirthDetectsSingleLargeStalkAndMultiStalkLoad() {
        assertFalse(StalkRules.isCrowdedBirth(1, 1));
        assertFalse(StalkRules.isCrowdedBirth(3, 3));
        assertFalse(StalkRules.isCrowdedBirth(2, 4));
        assertTrue(StalkRules.isCrowdedBirth(4, 4));
        assertTrue(StalkRules.isCrowdedBirth(5, 5));
        assertTrue(StalkRules.isCrowdedBirth(3, 5));
        assertTrue(StalkRules.isCrowdedBirth(2, 6));
    }

    @Test void stuntedAdultFactorStaysWithinEightyToNinetyPercent() {
        float mild = StalkRules.stuntedAdultFactor(20f, 0.5);
        float severe = StalkRules.stuntedAdultFactor(80f, 0.5);
        assertTrue(mild >= 0.80f && mild <= 0.90f);
        assertTrue(severe >= 0.80f && severe <= 0.90f);
        assertTrue(severe < mild);
        assertTrue(StalkRules.stuntedAdultFactor(0f, 1.0) <= 0.90f);
        assertTrue(StalkRules.stuntedAdultFactor(100f, 0.0) >= 0.80f);
    }

    @Test void carrierInitiatesCourtshipRegardlessOfUuidOrder() {
        // Carrier always initiates against a non-carrier peer, even when carrier UUID > peer UUID.
        assertTrue(StalkRules.mayInitiate(true, false, false));
        assertTrue(StalkRules.mayInitiate(true, false, true));
        assertFalse(StalkRules.mayInitiate(false, true, true));
        assertFalse(StalkRules.mayInitiate(false, true, false));
        // Ordinary pairs (neither or both carrying) keep UUID order.
        assertTrue(StalkRules.mayInitiate(false, false, true));
        assertFalse(StalkRules.mayInitiate(false, false, false));
        assertTrue(StalkRules.mayInitiate(true, true, true));
        assertFalse(StalkRules.mayInitiate(true, true, false));
    }

    @Test void carrierAlwaysRemainsMotherInMixedPair() {
        assertEquals(0, StalkRules.forcedCarrierMother(true, false));
        assertEquals(1, StalkRules.forcedCarrierMother(false, true));
        assertEquals(-1, StalkRules.forcedCarrierMother(false, false));
        assertEquals(-1, StalkRules.forcedCarrierMother(true, true));
    }

    @Test void voluntaryRepeatStalkWeighsOwedDraw() {
        assertFalse(StalkRules.canAffordAnotherStalk(64f, 0f));
        assertTrue(StalkRules.canAffordAnotherStalk(65f, 0f));
        assertFalse(StalkRules.canAffordAnotherStalk(70f, 36f));
        assertTrue(StalkRules.canAffordAnotherStalk(88f, 36f));
        assertFalse(StalkRules.canAffordAnotherStalk(100f, 72f));
        // Act metabolism burn is subtracted once at courtship start.
        assertFalse(StalkRules.canAffordAnotherStalk(84f, 40f, 5f));
        assertTrue(StalkRules.canAffordAnotherStalk(85f, 40f, 5f));
    }

    @Test void carrierAffordabilityIsCheckedOnceAtCourtshipStart() {
        // Before entering a round: must pass both the start nutrition line and owed + act burn reserve.
        assertFalse(StalkRules.carrierCanProceed(false, 79f, 36f, 4f));
        assertTrue(StalkRules.carrierCanProceed(false, 80f, 36f, 4f));
        // Once committed in the round: stalk draw may take nutrition below 65 without breaking or fizzling the round.
        assertTrue(StalkRules.carrierCanProceed(true, 64f, 20f, 4f));
        assertTrue(StalkRules.carrierCanProceed(true, 40f, 0f, 0f));
    }

    @Test void summedDepletionRespectsZeroNutritionGrace() {
        assertEquals(9f, StalkRules.clampedDepletionDamage(27f, 10f, true), 1e-5f);
        assertEquals(0f, StalkRules.clampedDepletionDamage(2.16f, 1f, true), 1e-5f);
        assertEquals(0f, StalkRules.clampedDepletionDamage(1.08f, 0.5f, true), 1e-5f);
        assertEquals(1.08f, StalkRules.clampedDepletionDamage(1.08f, 1f, false), 1e-5f);
        assertEquals(0f, StalkRules.clampedDepletionDamage(Float.NaN, 10f, false), 1e-5f);
    }
}
