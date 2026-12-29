package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The 非油症 course numbers: ranges at the stat corners, directions of every stat, the death table and the per-body draw. */
class NonYukkuriCourseTest {
    private static final int MID = 50;

    private static void within(int value, int low, int high, String what) {
        assertTrue(value >= low && value <= high, what + " " + value + " not in [" + low + ", " + high + "]");
    }

    @Test void frenzyLastsTenToTwentyMinutesAndTheTimidSelfControlledHoldOutLonger() {
        // Without the draw: 12000-24000 ticks; with it, plus or minus a tenth.
        within(NonYukkuriCourse.frenzyTicks(100, 0, 0), 12000, 12000, "bold, impulsive");
        within(NonYukkuriCourse.frenzyTicks(0, 100, 0), 24000, 24000, "timid, self-controlled");
        for (int bold = 0; bold <= 100; bold += 25)
            for (int sc = 0; sc <= 100; sc += 25)
                within(NonYukkuriCourse.frenzyTicks(bold, sc, NonYukkuriCourse.JITTER), 12000, 26400, "frenzy " + bold + "/" + sc);
        assertTrue(NonYukkuriCourse.frenzyTicks(20, MID, 0) > NonYukkuriCourse.frenzyTicks(80, MID, 0), "timid outlasts bold");
        assertTrue(NonYukkuriCourse.frenzyTicks(MID, 80, 0) > NonYukkuriCourse.frenzyTicks(MID, 20, 0), "self-control outlasts");
    }

    @Test void theSicknessCapIsShorterForBabiesAndSelfControlHoldsItOff() {
        within(NonYukkuriCourse.fatalTicks(true, 0, -NonYukkuriCourse.JITTER), 21600, 21600, "baby low");
        within(NonYukkuriCourse.fatalTicks(true, 100, NonYukkuriCourse.JITTER), 39600, 39600, "baby high");
        within(NonYukkuriCourse.fatalTicks(false, 0, -NonYukkuriCourse.JITTER), 32400, 32400, "adult low");
        within(NonYukkuriCourse.fatalTicks(false, 100, NonYukkuriCourse.JITTER), 59400, 59400, "adult high");
        for (int sc = 0; sc <= 100; sc += 25) {
            assertTrue(NonYukkuriCourse.fatalTicks(true, sc, 0) < NonYukkuriCourse.fatalTicks(false, sc, 0), "babies go first at " + sc);
            assertTrue(NonYukkuriCourse.fatalTicks(false, sc, 0) < 72000, "always shorter than the old hour");
        }
        assertTrue(NonYukkuriCourse.fatalTicks(false, 80, 0) > NonYukkuriCourse.fatalTicks(false, 20, 0));
    }

    @Test void theWitheringStartsByClockOrByHealth() {
        assertFalse(NonYukkuriCourse.withering(11999, 12000, 1f));
        assertTrue(NonYukkuriCourse.withering(12000, 12000, 1f));
        assertFalse(NonYukkuriCourse.withering(100, 12000, .46f));
        assertTrue(NonYukkuriCourse.withering(100, 12000, NonYukkuriCourse.WITHER_HEALTH), "an already weak body withers at once");
        assertTrue(NonYukkuriCourse.withering(100, 12000, .1f));
    }

    @Test void trembleBoutsAreLongerForTheBoldImpulsiveEnergeticAndShortInTheWithering() {
        within(NonYukkuriCourse.trembleTicks(false, 0, 100, 1f, 0), 60, 60, "frenzy shortest");
        within(NonYukkuriCourse.trembleTicks(false, 100, 0, 1f, 100), 140, 140, "frenzy longest");
        assertTrue(NonYukkuriCourse.trembleTicks(false, 80, MID, 1f, MID) > NonYukkuriCourse.trembleTicks(false, 20, MID, 1f, MID), "bold");
        assertTrue(NonYukkuriCourse.trembleTicks(false, MID, 20, 1f, MID) > NonYukkuriCourse.trembleTicks(false, MID, 80, 1f, MID), "impulsive");
        assertTrue(NonYukkuriCourse.trembleTicks(false, MID, MID, 1f, 90) > NonYukkuriCourse.trembleTicks(false, MID, MID, 1f, 10), "energetic");
        within(NonYukkuriCourse.trembleTicks(true, 0, MID, 0f, 0), 30, 30, "spasm shortest");
        within(NonYukkuriCourse.trembleTicks(true, 100, MID, 1f, 0), 70, 70, "spasm longest");
        for (int bold = 0; bold <= 100; bold += 50)
            for (int sc = 0; sc <= 100; sc += 50)
                for (float health = 0; health <= 1; health += .25f) {
                    within(NonYukkuriCourse.trembleTicks(false, bold, sc, health, 50), 60, 140, "frenzy tremble");
                    assertTrue(NonYukkuriCourse.trembleTicks(true, bold, sc, health, 50) < NonYukkuriCourse.trembleTicks(false, bold, sc, health, 50),
                            "withering spasms are shorter than frenzy bouts");
                }
    }

    @Test void lockUpsShareGrowsAsItWithersAndTimidSelfControlledLockLonger() {
        within(NonYukkuriCourse.rigidTicks(false, 100, 0, 1f), 25, 25, "frenzy shortest");
        within(NonYukkuriCourse.rigidTicks(false, 0, 100, 1f), 65, 65, "frenzy longest");
        assertTrue(NonYukkuriCourse.rigidTicks(false, 20, MID, 1f) > NonYukkuriCourse.rigidTicks(false, 80, MID, 1f), "timid");
        assertTrue(NonYukkuriCourse.rigidTicks(false, MID, 80, 1f) > NonYukkuriCourse.rigidTicks(false, MID, 20, 1f), "self-controlled");
        within(NonYukkuriCourse.rigidTicks(true, MID, MID, 1f), 80, 80, "withering, healthy");
        within(NonYukkuriCourse.rigidTicks(true, MID, MID, 0f), 180, 180, "withering, dying");
        float last = 0;
        for (float health = 1; health >= 0; health -= .125f) {
            int rigid = NonYukkuriCourse.rigidTicks(true, MID, MID, health);
            assertTrue(rigid >= last, "lengthens as health falls");
            last = rigid;
        }
        // The share of lock-up in a cycle: a quarter-ish in the frenzy, most of it once withering at low health.
        float frenzy = share(false, MID, MID, 1f), late = share(true, MID, MID, .2f);
        assertTrue(frenzy < .4f && late > .6f, "frenzy " + frenzy + " withering " + late);
    }

    private static float share(boolean withering, int bold, int sc, float health) {
        int rigid = NonYukkuriCourse.rigidTicks(withering, bold, sc, health);
        return rigid / (float) (rigid + NonYukkuriCourse.trembleTicks(withering, bold, sc, health, 50));
    }

    @Test void everyBoutIsLongEnoughToReadAndNeverZero() {
        for (var withering : new boolean[] {false, true})
            for (int bold = 0; bold <= 100; bold += 50)
                for (int sc = 0; sc <= 100; sc += 50)
                    for (float health = 0; health <= 1; health += .25f)
                        for (float energy = 0; energy <= 100; energy += 50) {
                            assertTrue(NonYukkuriCourse.rigidTicks(withering, bold, sc, health) >= 25);
                            assertTrue(NonYukkuriCourse.trembleTicks(withering, bold, sc, health, energy) >= 30);
                        }
    }

    @Test void screamsAreCloseInTheFrenzyAndSparseWhenWithering() {
        within(NonYukkuriCourse.shoutInterval(false, 0f), 60, 60, "frenzy first");
        within(NonYukkuriCourse.shoutInterval(false, .9999f), 129, 129, "frenzy last");
        within(NonYukkuriCourse.shoutInterval(true, 0f), 180, 180, "withering first");
        within(NonYukkuriCourse.shoutInterval(true, .9999f), 359, 359, "withering last");
    }

    @Test void witheringDrainIsSlowerForTheHealthyAndSelfControlled() {
        within(NonYukkuriCourse.witherInterval(0, 0f), 1200, 1200, "fastest");
        within(NonYukkuriCourse.witherInterval(100, 1f), 2000, 2000, "slowest");
        assertTrue(NonYukkuriCourse.witherInterval(MID, .9f) > NonYukkuriCourse.witherInterval(MID, .3f));
        assertTrue(NonYukkuriCourse.witherInterval(90, .5f) > NonYukkuriCourse.witherInterval(10, .5f));
    }

    @Test void theDrawIsFixedPerBodyBoundedAndSpreadsBodiesOfEqualStats() {
        var id = UUID.fromString("00000000-0000-4000-8000-000000000042");
        assertEquals(NonYukkuriCourse.jitter(id), NonYukkuriCourse.jitter(id));
        float low = 1, high = -1;
        for (int i = 0; i < 500; i++) {
            float j = NonYukkuriCourse.jitter(new UUID(i * 7919L, i * 104729L + 3));
            assertTrue(Math.abs(j) <= NonYukkuriCourse.JITTER + 1e-6f, "bounded " + j);
            low = Math.min(low, j);
            high = Math.max(high, j);
        }
        assertTrue(low < -.08f && high > .08f, "it spreads over the range: " + low + " to " + high);
    }

    /** The death scene (scripts/museum_scenarios_parts/09c_sweetness.py) re-derives this draw in Python to seed a baby 1500 ticks short of its cap. */
    @Test void theDrawAgreesWithTheSceneHelperThatSeedsTheDeathScene() {
        var baby = UUID.fromString("ffee4236-fdc3-f550-643a-42039e5588f5");
        assertEquals(22888, NonYukkuriCourse.fatalTicks(true, 0, NonYukkuriCourse.jitter(baby)), 1, "scene: round(24000 x (1 + j)) = 22888");
    }

    @Test void acuteBlowAdvancesBreakdownEvenWithBaseEaseWhileActiveReliefReversesIt() {
        // non_yukkuri_course: unease=100 with only baseline ease (-1/min), awake and not comforted -> breaks as on main.
        assertEquals(1, NonYukkuriCourse.stepBreakingTicks(0, false, 100f, 88f, false, -1f));
        assertEquals(501, NonYukkuriCourse.stepBreakingTicks(500, false, 95f, 88f, false, -1f));
        // Standing pressure at or above breakpoint advances.
        assertEquals(501, NonYukkuriCourse.stepBreakingTicks(500, false, 95f, 88f, true, 1.5f));
        // Active relief (sleep or comfort) with net negative rate eases the clock back without jumping to 0.
        assertEquals(499, NonYukkuriCourse.stepBreakingTicks(500, false, 95f, 88f, true, -2f));
        assertEquals(0, NonYukkuriCourse.stepBreakingTicks(0, false, 95f, 88f, true, -2f));
        // Prevention or falling below breakpoint resets the clock.
        assertEquals(0, NonYukkuriCourse.stepBreakingTicks(500, true, 100f, 88f, false, 2f));
        assertEquals(0, NonYukkuriCourse.stepBreakingTicks(500, false, 87.9f, 88f, false, 2f));
    }

    @Test void frenzyHealsFasterWithComfortAndKinWhileStrangerAloneStaysSlowAndHurtResets() {
        int attachedImpulsive = NonYukkuriCourse.frenzyRecoveryGoal(100, 0);
        int detachedControlled = NonYukkuriCourse.frenzyRecoveryGoal(0, 100);
        assertEquals(800 * 4, attachedImpulsive);
        assertEquals(2000 * 4, detachedControlled);
        assertTrue(NonYukkuriCourse.frenzyRecoveryGoal(50, 0) > attachedImpulsive);
        // Active comfort is 3x standing kin, kin is 4x peaceful peer, solitude decays, hurt resets to 0.
        assertEquals(12, NonYukkuriCourse.stepFrenzyRecovery(0, false, true, true, false));
        assertEquals(4, NonYukkuriCourse.stepFrenzyRecovery(0, false, false, true, false));
        assertEquals(1, NonYukkuriCourse.stepFrenzyRecovery(0, false, false, false, true));
        assertEquals(0, NonYukkuriCourse.stepFrenzyRecovery(1, false, false, false, false));
        assertEquals(0, NonYukkuriCourse.stepFrenzyRecovery(0, false, false, false, false));
        assertEquals(0, NonYukkuriCourse.stepFrenzyRecovery(2500, true, true, true, true));
        // non_yukkuri_course: attachment=50, selfControl=0 -> goal=4000; 1700 post-hit ticks of a fence stranger stays well below recovery.
        int sceneGoal = NonYukkuriCourse.frenzyRecoveryGoal(50, 0);
        int afterHit = 0;
        for (int t = 0; t < 1700; t++) afterHit = NonYukkuriCourse.stepFrenzyRecovery(afterHit, false, false, false, true);
        assertTrue(afterHit < sceneGoal, "post-hit stranger alone must not snap recovery in non_yukkuri_course: " + afterHit + " >= " + sceneGoal);
    }

    @Test void peacefulStrangerComfortsFrenzyByTemperNeverWhenHarshFearfulOrDisliked() {
        double warmYoung = NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, true, 0, 0);
        double warmAdult = NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, false, 0, 0);
        double warmLiked = NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, true, 20, 0);
        double timid = NonYukkuriCourse.strangerComfortChance(80, 70, 10, 50, true, 0, 0);
        assertTrue(warmYoung > 0.3 && warmYoung <= 0.70, "warmYoung=" + warmYoung);
        assertTrue(warmAdult > 0.0 && warmAdult < warmYoung, "warmAdult=" + warmAdult + " warmYoung=" + warmYoung);
        assertTrue(warmLiked > warmYoung, "warmLiked=" + warmLiked);
        assertTrue(timid < warmYoung, "timid=" + timid);
        // Harsh/selfish, disliked, and fearful strangers stay away.
        assertEquals(0.0, NonYukkuriCourse.strangerComfortChance(15, 20, 70, 30, true, 0, 0));
        assertEquals(0.0, NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, true, -1, 0));
        assertEquals(0.0, NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, true, 0, 40));
        assertEquals(0.0, NonYukkuriCourse.strangerComfortChance(80, 70, 65, 70, true, 0, 30));
    }
}
