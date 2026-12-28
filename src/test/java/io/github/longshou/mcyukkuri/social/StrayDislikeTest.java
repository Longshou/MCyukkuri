package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StrayDislikeTest {
    private static final Temperament KIND = new Temperament(55, 85, 35, 70, 60);
    private static final Temperament KIND_CURIOUS = new Temperament(75, 90, 75, 75, 65);
    private static final Temperament AVERAGE = new Temperament(50, 55, 50, 50, 50);
    private static final Temperament HIGH = new Temperament(85, 50, 70, 50, 85);
    private static final Temperament PROUD = new Temperament(50, 15, 88, 30, 20);

    @Test
    void appliesOnlyToPetsMeetingUnbondedStrays() {
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(false, true, false, 0, 0, 3, false, true, 50, 1.0, false, false, PROUD, 65)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, false, false, 0, 0, 3, false, true, 50, 1.0, false, false, PROUD, 65)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, true, 0, 0, 3, false, true, 50, 1.0, false, false, PROUD, 65)));
    }

    @Test
    void existingBondOutweighsHabitualDislike() {
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 16, 0, 3, true, true, 100, 1.0, false, false, PROUD, 75)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 12, 0, 0, false, true, 0, 1.0, false, false, PROUD, 65)));
        double fresh = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 40, 1.0, false, false, PROUD, 65)).distaste();
        double warm = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 8, 0, 3, false, true, 40, 1.0, false, false, PROUD, 65)).distaste();
        assertTrue(warm < fresh);
    }

    @Test
    void kindnessCuriosityLonelinessAndApproachCanWinOverDislike() {
        // Average adult pet still keeps away from most strays.
        var avgDirty = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, false, false, AVERAGE, 48));
        assertEquals(StrayDislike.Style.DISTANCE_ONLY, avgDirty.style());
        // Kind, curious younger pet can accept a clean stray and form a bond.
        var openYoung = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 0, false, true, 15, 0.5, false, false, KIND_CURIOUS, 48));
        assertEquals(StrayDislike.Style.NONE, openYoung.style());
        // Lonely or warm approach pulls distaste downward.
        double baseline = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, false, false, AVERAGE, 48)).distaste();
        double lonely = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, true, false, AVERAGE, 48)).distaste();
        double approached = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, false, true, AVERAGE, 48)).distaste();
        assertTrue(lonely > 0 && lonely < baseline);
        assertTrue(approached > 0 && approached < baseline);
        // Grown, obedient pets carry stronger habitual dislike than untrained babies.
        double baby = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 2, false, true, 0, 0.0, false, false, AVERAGE, 48)).distaste();
        double adult = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 2, false, true, 100, 1.0, false, false, AVERAGE, 48)).distaste();
        assertTrue(adult > baby);
    }

    @Test
    void kindAndHighNumbersKeepDistanceSilentlyWhileProudOnesSpeak() {
        var kind = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, false, false, KIND, 50));
        assertEquals(StrayDislike.Style.DISTANCE_ONLY, kind.style());
        assertTrue(kind.keepDistance() >= 3.5);

        var high = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, 1.0, false, false, HIGH, 65));
        assertEquals(StrayDislike.Style.DISTANCE_ONLY, high.style());
        assertTrue(high.keepDistance() >= 3.5);

        var proudDirty = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 40, 1.0, false, false, PROUD, 65));
        assertEquals(StrayDislike.Style.SPEAK, proudDirty.style());
        assertTrue(proudDirty.keepDistance() >= 3.5);

        var proudClean = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 0, false, true, 30, 1.0, false, false, PROUD, 65));
        assertEquals(StrayDislike.Style.SPEAK, proudClean.style());
    }

    @Test
    void avoidScoreAlwaysLosesToAnsweringGreetingAndPenalizesGreet() {
        // answerWant() is 72 + 0.17 * friendliness (>= 72).
        assertTrue(StrayDislike.avoidScore(1.0) < 72.0);
        assertTrue(StrayDislike.greetPenalty(0.5) > 0);
        assertEquals(0.0, StrayDislike.greetPenalty(0.0));
    }

    @Test
    void dirtyStrayWithJunkRaisesDistasteAndDirtyObserverLowersIt() {
        double cleanStray = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 0, false, true, 30, 1.0, false, false, PROUD, 62)).distaste();
        double dirtyJunkStray = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, true, true, 30, 1.0, false, false, PROUD, 62)).distaste();
        double dirtyObserver = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 3, 0, false, true, 30, 1.0, false, false, PROUD, 62)).distaste();
        assertTrue(dirtyJunkStray > cleanStray);
        assertTrue(dirtyObserver < cleanStray);
    }
}
