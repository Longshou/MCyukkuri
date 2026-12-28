package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.social.Temperament;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Young loneliness rules (12-28): babies and juveniles alone get restless within a few game hours, reach 非油症 in
 * roughly three to five days shifted by character, heal slowly with company, fade smoothly through subadult to zero
 * for adults, and act on the need by courage.
 */
class LonelinessTest {
    /** MindLife.sample's base "ease" relief, per minute. */
    private static final float EASE = 1f;
    private static final int MID = 50;

    private static Temperament temperament(int attachment, int boldness, int selfControl) {
        return new Temperament(MID, MID, boldness, attachment, selfControl);
    }

    private static float daysToBreak(int attachment, int boldness, int selfControl) {
        var t = temperament(attachment, boldness, selfControl);
        float breakpoint = Sweetness.breakpoint(selfControl);
        float net = Loneliness.ratePerMinute(t, 0) - EASE;
        int grace = Loneliness.graceTicks(t);
        float minutes = breakpoint / net + grace / 1200f + MindLife.ONSET_TICKS / 1200f;
        return minutes / 20f;
    }

    @Test
    void ageWeightFadesSmoothlyAcrossSubadultAndIsZeroForAdults() {
        assertEquals(1f, Loneliness.ageWeight(0), 1e-6);
        assertEquals(1f, Loneliness.ageWeight(GrowthTiming.BABY_END), 1e-6);
        assertEquals(1f, Loneliness.ageWeight(GrowthTiming.SUBADULT_START - 1), 1e-6);
        assertEquals(1f, Loneliness.ageWeight(GrowthTiming.SUBADULT_START), 1e-6);
        long midSub = (GrowthTiming.SUBADULT_START + GrowthTiming.ADULT_START) / 2;
        assertEquals(.5f, Loneliness.ageWeight(midSub), 1e-4);
        assertTrue(Loneliness.ageWeight(GrowthTiming.SUBADULT_START + 10_000) > Loneliness.ageWeight(GrowthTiming.ADULT_START - 10_000));
        assertEquals(0f, Loneliness.ageWeight(GrowthTiming.ADULT_START), 1e-6);
        assertEquals(0f, Loneliness.ageWeight(GrowthTiming.ADULT_START + 100_000), 1e-6);
        assertEquals(0f, Loneliness.ratePerMinute(temperament(100, 0, 0), GrowthTiming.ADULT_START), 1e-6);
    }

    @Test
    void graceIsAFewGameHoursAndBreaksOccurInRoughlyThreeToFiveDaysByCharacter() {
        var needy = temperament(100, 0, 0);
        var average = temperament(50, 50, 50);
        var stoic = temperament(0, 100, 100);
        assertEquals(Loneliness.GRACE_MIN, Loneliness.graceTicks(needy));
        assertEquals(Loneliness.GRACE_MAX, Loneliness.graceTicks(stoic));
        assertTrue(Loneliness.graceTicks(average) > Loneliness.graceTicks(needy));
        assertTrue(Loneliness.graceTicks(average) < Loneliness.graceTicks(stoic));

        float needyDays = daysToBreak(100, 0, 0);
        float avgDays = daysToBreak(50, 50, 50);
        float stoicDays = daysToBreak(0, 100, 100);
        assertTrue(needyDays >= 2.7f && needyDays <= 3.3f, "needy days=" + needyDays);
        assertTrue(avgDays >= 3.5f && avgDays <= 4.3f, "avg days=" + avgDays);
        assertTrue(stoicDays >= 4.8f && stoicDays <= 5.6f, "stoic days=" + stoicDays);
        assertTrue(needyDays < avgDays && avgDays < stoicDays);
    }

    @Test
    void companyEasesImmediatelyAndHealsSlowlyInsteadOfSnappingToZero() {
        assertEquals(0f, Loneliness.easeRate(Loneliness.Company.NONE, 10_000), 1e-6);
        assertEquals(0f, Loneliness.easeRate(Loneliness.Company.KIN, 0), 1e-6);
        assertTrue(Loneliness.easeRate(Loneliness.Company.PEACEFUL, 1000) > 0f);
        assertTrue(Loneliness.easeRate(Loneliness.Company.KIN, 1000) > Loneliness.easeRate(Loneliness.Company.PEACEFUL, 1000));

        assertEquals(0, Loneliness.healTicks(Loneliness.Company.NONE, 100));
        int peacefulHeal = Loneliness.healTicks(Loneliness.Company.PEACEFUL, 100);
        int kinHeal = Loneliness.healTicks(Loneliness.Company.KIN, 100);
        assertTrue(peacefulHeal > 100 && kinHeal > peacefulHeal);
        // After 2 days alone, 100 ticks of kin does not wipe loneliness out.
        assertTrue(48_000 - kinHeal > 47_000);
    }

    @Test
    void courageShapesFollowingAndSeekingWhileStayingBelowParentalFollow() {
        var bold = temperament(50, 90, 50);
        var timid = temperament(50, 10, 50);
        assertTrue(Loneliness.followKeepDistance(false, bold) < Loneliness.followKeepDistance(false, timid));
        assertTrue(Loneliness.followScore(false, bold, .1f, 6) > Loneliness.followScore(false, timid, .1f, 6));
        assertTrue(Loneliness.seekHeardScore(bold, .1f, 12) > Loneliness.seekHeardScore(timid, .1f, 12));
        // Growing loneliness pulls even a timid one toward company.
        assertTrue(Loneliness.followScore(false, timid, .8f, 6) > Loneliness.followScore(false, timid, .05f, 6));
        assertTrue(Loneliness.followScore(true, timid, .5f, 6) > Loneliness.followScore(false, timid, .5f, 6));
        // All scores remain below parental follow (58).
        assertTrue(Loneliness.followScore(true, bold, 1f, 0) < 58.0);
        assertTrue(Loneliness.seekHeardScore(bold, 1f, 0) < 58.0);
    }

    @Test
    void callIntervalShortensAsLonelinessDeepensAndForNeedierYoung() {
        var needy = temperament(90, 10, 50);
        var calm = temperament(20, 80, 50);
        assertTrue(Loneliness.callInterval(needy, 0f) < Loneliness.callInterval(calm, 0f));
        assertTrue(Loneliness.callInterval(calm, 1f) < Loneliness.callInterval(calm, 0f));
    }
}
