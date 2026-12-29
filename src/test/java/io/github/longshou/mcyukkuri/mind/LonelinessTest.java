package io.github.longshou.mcyukkuri.mind;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.life.ActivityClock;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.social.Temperament;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Young loneliness rules (12-28): babies and juveniles alone get restless within a few game hours, reach 非油症 in
 * roughly three to five real game days (including sleep) shifted by character, heal slowly with company, fade smoothly
 * through subadult to zero for adults, reject strangers as "kind", and act cautiously at night or far from home.
 */
class LonelinessTest {
    /** MindLife.sample's base "ease" relief, per minute, and sampler step. */
    private static final float EASE = 1f;
    private static final int SAMPLE = 100;
    private static final float PER_SAMPLE = SAMPLE / 1200f;
    private static final int MID = 50;

    private static Temperament temperament(int attachment, int boldness, int selfControl) {
        return new Temperament(MID, MID, boldness, attachment, selfControl);
    }

    /**
     * Simulates real 24000-tick game days with scheduled wild night sleep ([13000, 24000)):
     * asleep pauses aloneTicks and net unease rate is 0 (ease -1 + lonely_sleep +1).
     * Returns days to reach onset, or -1 if it never breaks before adulthood.
     */
    private static float daysToBreak(long startAge, int startTime, int attachment, int boldness, int selfControl) {
        var t = temperament(attachment, boldness, selfControl);
        float breakpoint = Sweetness.breakpoint(selfControl);
        int grace = Loneliness.graceTicks(t);
        int aloneTicks = 0, breakingTicks = 0;
        float unease = 0f;
        for (int tick = 0; tick < 20 * ActivityClock.DAY_TICKS; tick += SAMPLE) {
            long age = startAge + tick;
            if (Loneliness.ageWeight(age) <= 0f) return -1f;
            int tod = (startTime + tick) % ActivityClock.DAY_TICKS;
            boolean vanillaNight = tod >= ActivityClock.PET_SLEEP_START;
            boolean sleeping = ActivityClock.restTime(SpeciesProfile.Ecology.WILD, vanillaNight, tod, 0.0);
            if (sleeping) {
                // Sleep pauses aloneTicks and holds net rate at 0 once past grace.
                continue;
            }
            aloneTicks += SAMPLE;
            float rate = aloneTicks > grace ? Loneliness.ratePerMinute(t, age) - EASE : -EASE;
            unease = Math.clamp(unease + rate * PER_SAMPLE, 0f, 100f);
            if (unease >= breakpoint) {
                breakingTicks += SAMPLE;
                if (breakingTicks >= MindLife.ONSET_TICKS) return tick / (float) ActivityClock.DAY_TICKS;
            } else {
                breakingTicks = 0;
            }
        }
        return -1f;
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
    void realGameDaysIncludingSleepBreakInThreeToFiveDaysAndLateJuvenileFadesOut() {
        var needy = temperament(100, 0, 0);
        var average = temperament(50, 50, 50);
        var stoic = temperament(0, 100, 100);
        assertEquals(Loneliness.GRACE_MIN, Loneliness.graceTicks(needy));
        assertEquals(Loneliness.GRACE_MAX, Loneliness.graceTicks(stoic));
        assertTrue(Loneliness.graceTicks(average) > Loneliness.graceTicks(needy));
        assertTrue(Loneliness.graceTicks(average) < Loneliness.graceTicks(stoic));

        float needyDays = daysToBreak(GrowthTiming.BABY_END, 0, 100, 0, 0);
        float avgDays = daysToBreak(GrowthTiming.BABY_END, 0, 50, 50, 50);
        float stoicDays = daysToBreak(GrowthTiming.BABY_END, 0, 0, 100, 100);
        assertTrue(needyDays >= 2.9f && needyDays <= 3.3f, "needy dawn=" + needyDays);
        assertTrue(avgDays >= 3.3f && avgDays <= 4.1f, "avg dawn=" + avgDays);
        assertTrue(stoicDays >= 4.3f && stoicDays <= 5.2f, "stoic dawn=" + stoicDays);
        assertTrue(needyDays < avgDays && avgDays < stoicDays);
        float needyDusk = daysToBreak(GrowthTiming.BABY_END, ActivityClock.PET_SLEEP_START, 100, 0, 0);
        float stoicDusk = daysToBreak(GrowthTiming.BABY_END, ActivityClock.PET_SLEEP_START, 0, 100, 100);
        assertTrue(needyDusk >= 3.3f && needyDusk <= 3.8f, "needy dusk=" + needyDusk);
        assertTrue(stoicDusk >= 4.7f && stoicDusk <= 5.2f, "stoic dusk=" + stoicDusk);
        // Even a stoic/detached juvenile starting at BABY_END (day 3) breaks before subadult (day 9).
        assertTrue(GrowthTiming.BABY_END + stoicDusk * ActivityClock.DAY_TICKS < GrowthTiming.SUBADULT_START);
        // A late juvenile entering subadult within ~1 day fades below ease and never breaks.
        assertEquals(-1f, daysToBreak(GrowthTiming.SUBADULT_START - ActivityClock.DAY_TICKS, 0, 0, 100, 100));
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
    void strangerIsNotKindAndNightOrHomeDistanceWeighAgainstStrangers() {
        assertFalse(Loneliness.kindHuman(0, 0, 10, 25));
        assertFalse(Loneliness.kindHuman(9, 0, 10, 25));
        assertFalse(Loneliness.kindHuman(15, 25, 10, 25));
        assertTrue(Loneliness.kindHuman(10, 10, 10, 25));

        var bold = temperament(50, 90, 50);
        var timid = temperament(50, 10, 50);
        assertTrue(Loneliness.followKeepDistance(false, bold) < Loneliness.followKeepDistance(false, timid));
        assertTrue(Loneliness.followScore(false, bold, .1f, 6, false, 0, false)
                > Loneliness.followScore(false, timid, .1f, 6, false, 0, false));
        assertTrue(Loneliness.seekHeardScore(false, bold, .1f, 12, false, 0, false)
                > Loneliness.seekHeardScore(false, timid, .1f, 12, false, 0, false));
        // Growing loneliness pulls even a timid one toward company.
        assertTrue(Loneliness.followScore(false, timid, .8f, 6, false, 0, false)
                > Loneliness.followScore(false, timid, .05f, 6, false, 0, false));
        assertTrue(Loneliness.followScore(true, timid, .5f, 6, true, 14, true)
                > Loneliness.followScore(false, timid, .5f, 6, true, 14, true));
        // Night and distance from a safe home pull strongly against leaving for strangers, never against kin.
        assertTrue(Loneliness.followScore(false, bold, .5f, 6, true, 2, true)
                < Loneliness.followScore(false, bold, .5f, 6, false, 2, true));
        assertTrue(Loneliness.followScore(false, bold, .5f, 6, false, 16, true)
                < Loneliness.followScore(false, bold, .5f, 6, false, 2, true));
        assertTrue(Loneliness.seekHeardScore(false, bold, .5f, 12, true, 14, true)
                < Loneliness.seekHeardScore(false, bold, .5f, 12, false, 2, true));
        assertEquals(Loneliness.followScore(true, timid, .5f, 6, true, 16, true),
                Loneliness.followScore(true, timid, .5f, 6, false, 0, false), 1e-6);
        assertEquals(Loneliness.seekHeardScore(true, timid, .5f, 12, true, 16, true),
                Loneliness.seekHeardScore(true, timid, .5f, 12, false, 0, false), 1e-6);
        // All scores remain below parental follow (58).
        assertTrue(Loneliness.followScore(true, bold, 1f, 0, false, 0, false) < 58.0);
        assertTrue(Loneliness.seekHeardScore(true, bold, 1f, 0, false, 0, false) < 58.0);
    }

    @Test
    void attemptsTrackTwoUnreachableCallersIndependently() {
        var attempts = new Attempts();
        var sigA = WorldSignature.of(0, 0, 0, 10, 0, 0, Set.of());
        var sigB = WorldSignature.of(0, 0, 0, -10, 0, 0, Set.of());
        String keyA = "seek:" + UUID.randomUUID();
        String keyB = "seek:" + UUID.randomUUID();
        attempts.exclude(keyA, Reason.NO_PATH, 10.0, sigA);
        attempts.exclude(keyB, Reason.NO_PATH, 10.0, sigB);
        assertTrue(attempts.excluded(keyA, sigA));
        assertTrue(attempts.excluded(keyB, sigB));
        assertFalse(attempts.excluded(keyA, WorldSignature.of(1, 0, 0, 10, 0, 0, Set.of())));
    }

    @Test
    void callIntervalShortensAsLonelinessDeepensAndForNeedierYoung() {
        var needy = temperament(90, 10, 50);
        var calm = temperament(20, 80, 50);
        assertTrue(Loneliness.callInterval(needy, 0f) < Loneliness.callInterval(calm, 0f));
        assertTrue(Loneliness.callInterval(calm, 1f) < Loneliness.callInterval(calm, 0f));
    }

    @Test
    void reunionFallbackOrderAndTraitsForMemoryHomeAndStrangerPerson() {
        var bold = temperament(60, 85, 50);
        var timid = temperament(60, 15, 50);
        // Remembered kin always sits below a live sighting or call at equal distance.
        assertTrue(Loneliness.seekMemoryScore(bold, .5f, 10) < Loneliness.followScore(true, bold, .5f, 10, false, 0, false));
        assertTrue(Loneliness.seekMemoryScore(bold, .5f, 10) < Loneliness.seekHeardScore(true, bold, .5f, 10, false, 0, false));
        // Live/heard kin always outranks walking to an empty home.
        assertTrue(Loneliness.homeSeekScore(bold, 1f, .5f, 10, true) < Loneliness.seekHeardScore(true, bold, .5f, 10, false, 0, false));
        // Home beats stranger person when lost; courage, age and need raise both.
        assertTrue(Loneliness.homeSeekScore(timid, 1f, .2f, 12, true) > Loneliness.strangerPersonScore(timid, 1f, .2f, 6, false, 12, true));
        assertTrue(Loneliness.homeSeekScore(bold, 1f, .5f, 12, true) > Loneliness.homeSeekScore(bold, 1f, .5f, 12, false));
        assertTrue(Loneliness.homeSeekScore(bold, 1f, .5f, 12, false) > Loneliness.homeSeekScore(timid, 1f, .5f, 12, false));
        assertTrue(Loneliness.strangerPersonScore(bold, 1f, .8f, 6, false, 0, false)
                > Loneliness.strangerPersonScore(timid, 1f, .1f, 6, false, 0, false));
        assertTrue(Loneliness.strangerPersonScore(bold, 1f, .8f, 6, false, 0, false)
                > Loneliness.strangerPersonScore(bold, .2f, .8f, 6, false, 0, false));
        assertTrue(Loneliness.strangerPersonScore(bold, 1f, .5f, 6, true, 14, true)
                < Loneliness.strangerPersonScore(bold, 1f, .5f, 6, false, 0, false));
        // All fallback scores stay well below parental follow (58).
        assertTrue(Loneliness.seekMemoryScore(bold, 1f, 0) < 58.0);
        assertTrue(Loneliness.homeSeekScore(bold, 1f, 1f, 0, true) < 58.0);
        assertTrue(Loneliness.strangerPersonScore(bold, 1f, 1f, 0, false, 0, false) < 58.0);
    }

    @Test
    void resolvedStandArrivalStopsZeroTickLoopAndFrenzyRecoveryGrantsGrace() {
        // PD #1787: homePos was >6 blocks away across water while the resolved dry stand was 2.5 blocks away.
        assertFalse(Loneliness.shouldSeekResolved(2.5 * 2.5, 2.5));
        assertFalse(Loneliness.shouldSeekResolved(2.0 * 2.0, 2.5));
        assertTrue(Loneliness.shouldSeekResolved(2.6 * 2.6, 2.5));
        // WL #1560: recovering from frenzy with 6600 aloneTicks and grace=2400 must not leave aloneTicks > grace.
        assertEquals(1200, Loneliness.afterFrenzyRecovery(6600, 2400));
        assertEquals(400, Loneliness.afterFrenzyRecovery(800, 2400));
        assertEquals(0, Loneliness.afterFrenzyRecovery(0, 2400));
    }
}
