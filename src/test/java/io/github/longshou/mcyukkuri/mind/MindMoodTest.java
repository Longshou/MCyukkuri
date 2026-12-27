package io.github.longshou.mcyukkuri.mind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The two mood numbers (user 12-16 好受程度、激动程度): how they move, rest, remember their low and survive a reload. */
class MindMoodTest {
    /** A bold, self-controlled, detached adult and a timid, impulsive, clinging one (same seed: the traits alone differ). */
    static final MindMood.Traits BOLD = new MindMood.Traits(85, 75, 25, 55, 10, false, 0x8000),
            TIMID = new MindMood.Traits(15, 30, 80, 55, 10, false, 0x8000);

    static MindMood.Pulls none() { return new MindMood.Pulls(); }

    /** Ticks until {@code test} holds, running {@code pulls} each tick (at most a game hour). */
    static int until(MindMood mood, MindMood.Traits t, Supplier<MindMood.Pulls> pulls, java.util.function.Predicate<MindMood> test) {
        for (int tick = 0; tick < 72000; tick++) {
            if (test.test(mood)) return tick;
            mood.advance(pulls.get(), t);
        }
        return Integer.MAX_VALUE;
    }

    @Test void withNoCauseItRestsNearItsOwnPoint() {
        var friendly = new MindMood();
        for (int i = 0; i < 2400; i++) friendly.advance(none(), new MindMood.Traits(50, 50, 50, 95, 0, false, 0x8000));
        var uneasy = new MindMood();
        for (int i = 0; i < 2400; i++) uneasy.advance(none(), new MindMood.Traits(50, 50, 50, 20, 80, false, 0x8000));
        assertTrue(friendly.comfort() > uneasy.comfort(), "friendliness rests higher, unease lower");
        assertTrue(friendly.comfort() <= .2f + 1e-4f && uneasy.comfort() >= -.2f - 1e-4f, "no cause, no celebration");
        var young = new MindMood();
        for (int i = 0; i < 2400; i++) young.advance(none(), new MindMood.Traits(50, 50, 50, 50, 0, true, 0x8000));
        var adult = new MindMood();
        for (int i = 0; i < 2400; i++) adult.advance(none(), new MindMood.Traits(50, 50, 50, 50, 0, false, 0x8000));
        assertTrue(young.activation() > adult.activation(), "the young rest a little more alert");
    }

    @Test void aStandingEaseLiftsWhereItRestsAndNoMore() {
        var plain = new MindMood();
        var owner = new MindMood();
        for (int i = 0; i < 2400; i++) {
            plain.advance(none(), BOLD);
            owner.advance(none().content(.18f), BOLD);
        }
        assertEquals(plain.comfort() + .18f, owner.comfort(), 1e-3f);
    }

    @Test void sorrowDampsTheStandingEase() {
        var plain = new MindMood();
        var owner = new MindMood();
        for (int i = 0; i < 2400; i++) {
            plain.advance(none().negative(.5f, "sad"), BOLD);
            owner.advance(none().negative(.5f, "sad").content(.18f), BOLD);
        }
        assertEquals(plain.comfort() + .09f, owner.comfort(), 1e-3f);
    }

    @Test void comfortFallsFastAndClimbsBackSlowly() {
        for (var t : new MindMood.Traits[] {BOLD, TIMID}) {
            var mood = new MindMood();
            int fall = until(mood, t, () -> none().negative(.9f, "sad"), m -> m.comfort() <= -.85f);
            int climb = until(mood, t, MindMoodTest::none, m -> m.comfort() >= 0);
            assertTrue(fall < 40, "into a deep low within two seconds: " + fall);
            assertTrue(climb >= 20 * 25 && climb <= 20 * 110, "out of it by itself in about 30-90 s: " + climb);
            assertTrue(climb > 10 * fall, "falling fast, rising slowly");
        }
    }

    @Test void comfortSleepAndAGoodMealSpeedTheClimbSeveralFold() {
        for (var t : new MindMood.Traits[] {BOLD, TIMID}) {
            var alone = deep(t);
            int unaided = until(alone, t, MindMoodTest::none, m -> m.comfort() >= 0);
            var held = deep(t);
            int comforted = until(held, t, () -> none().positive(.5f).soothing(), m -> m.comfort() >= 0);
            var asleep = deep(t);
            int slept = until(asleep, t, () -> none().soothing(), m -> m.comfort() >= 0);
            var fed = deep(t);
            fed.relish(.6f);
            int meal = until(fed, t, MindMoodTest::none, m -> m.comfort() >= 0);
            assertTrue(comforted * 2.5f < unaided && slept * 2.5f < unaided, unaided + " alone, " + comforted + " comforted, " + slept + " asleep");
            assertTrue(meal < unaided, "a good meal helps too: " + meal);
        }
    }

    static MindMood deep(MindMood.Traits t) {
        var mood = new MindMood();
        mood.restore(-.9f, 1, "sad");
        mood.advance(none(), t);
        return mood;
    }

    @Test void theBoldComeOutOfAFrightSoonerAndTheTimidFallIntoItSooner() {
        var bold = new MindMood();
        var timid = new MindMood();
        bold.restore(-.9f, 2, "fear");
        timid.restore(-.9f, 2, "fear");
        assertTrue(until(bold, BOLD, MindMoodTest::none, m -> m.comfort() >= 0) < until(timid, TIMID, MindMoodTest::none, m -> m.comfort() >= 0));
        var boldFall = new MindMood();
        var timidFall = new MindMood();
        assertTrue(until(timidFall, TIMID, () -> none().negative(.8f, "fear"), m -> m.comfort() <= -.6f)
                < until(boldFall, BOLD, () -> none().negative(.8f, "fear"), m -> m.comfort() <= -.6f));
        assertTrue(BOLD.marginDown() < TIMID.marginDown(), "the timid reach a fright sooner");
    }

    @Test void aFreshStimulusRaisesActivationAtOnceButNeverFlipsComfort() {
        var mood = new MindMood();
        mood.restore(.6f, .3f, null);
        mood.spike(3);
        assertEquals(3, mood.activation(), 1e-6f, "at once");
        assertEquals(.6f, mood.comfort(), 1e-6f, "comfort has not moved");
        mood.advance(none().negative(.5f, "fear"), BOLD);
        assertTrue(mood.comfort() > .5f, "one tick later it is still on its own side: " + mood.comfort());
        int settled = until(mood, BOLD, MindMoodTest::none, m -> m.activation() < 1);
        assertTrue(settled > 20 * 4, "activation settles moderately: " + settled);
    }

    @Test void acuteDangerComesFirstWhateverElsePulls() {
        var mood = new MindMood();
        for (int i = 0; i < 400; i++) mood.advance(none().acute(.7f, "fear").negative(.35f, "sad").positive(.5f).soothing(), BOLD);
        assertEquals(-.7f, mood.comfort(), .02f, "the danger in front, care does not hide it");
        assertEquals("fear", mood.low());
        assertEquals(2.8f, mood.activation(), .05f);
        for (int i = 0; i < 4000; i++) mood.advance(none().negative(.35f, "sad").positive(.5f).soothing(), BOLD);
        assertTrue(mood.comfort() > 0 && mood.comfort() < .4f, "contact and hunger left: a little above zero " + mood.comfort());
    }

    @Test void competingCausesTakeTheStrongestOfEachSide() {
        var pulls = none().negative(.3f, "fear").negative(.6f, "sad").negative(.2f, "anger").positive(.1f).positive(.4f);
        var mood = new MindMood();
        for (int i = 0; i < 2000; i++) mood.advance(pulls, BOLD);
        assertEquals("sad", mood.low(), "the strongest negative names the low");
        assertTrue(mood.comfort() < -.1f && mood.comfort() > -.4f, "P - N with a little rest: " + mood.comfort());
        assertEquals(2.4f, mood.activation(), .05f, "four times the strongest weight");
    }

    @Test void theLowIsForgottenOnlyOnceComfortIsBack() {
        var mood = new MindMood();
        for (int i = 0; i < 100; i++) mood.advance(none().negative(.8f, "fear"), BOLD);
        assertEquals("fear", mood.low());
        for (int i = 0; i < 20; i++) mood.advance(none(), BOLD);
        assertEquals("fear", mood.low(), "while it climbs back the low is still about the fright");
        until(mood, BOLD, MindMoodTest::none, m -> m.comfort() >= 0);
        mood.advance(none(), BOLD);
        assertNull(mood.low());
    }

    @Test void aReloadMidRecoveryGoesOnFromTheSameNumbers() {
        var mood = new MindMood();
        for (int i = 0; i < 60; i++) mood.advance(none().negative(.9f, "sad"), TIMID);
        for (int i = 0; i < 300; i++) mood.advance(none(), TIMID);
        var reloaded = new MindMood();
        reloaded.restore(mood.comfort(), mood.activation(), mood.low());
        for (int i = 0; i < 600; i++) { mood.advance(none(), TIMID); reloaded.advance(none(), TIMID); }
        assertEquals(mood.comfort(), reloaded.comfort(), 1e-5f);
        assertEquals(mood.activation(), reloaded.activation(), 1e-5f);
        assertEquals(mood.low(), reloaded.low());
        var garbage = new MindMood();
        garbage.restore(5, -2, "");
        assertEquals(1, garbage.comfort());
        assertEquals(0, garbage.activation());
        assertNull(garbage.low());
    }

    @Test void aMoodNotAdvancedStaysWhereItIs() {
        // An inert body (cold-stiff, held by a scene) is not advanced (MindLife#tick): its mood is frozen with it.
        var mood = new MindMood();
        mood.restore(-.5f, 2, "fear");
        assertEquals(-.5f, mood.comfort());
        assertEquals(2, mood.activation());
    }

    @Test void theCourseGivesOnePullThatTapersToItsEnd() {
        assertEquals(.8f, EmotionCourse.Stage.pull(.8f, 0, 2000), 1e-6f);
        assertEquals(.8f, EmotionCourse.Stage.pull(.8f, 99, 2000), 1e-6f);
        float easing = EmotionCourse.Stage.pull(.8f, 1200, 2000), late = EmotionCourse.Stage.pull(.8f, 1900, 2000);
        assertTrue(easing < .8f && late < easing && late > 0, easing + " " + late);
        assertEquals(0, EmotionCourse.Stage.pull(.8f, 2000, 2000), 1e-6f);
    }
}
