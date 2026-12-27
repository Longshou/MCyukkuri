package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StrayDislikeTest {
    private static final Temperament KIND = new Temperament(55, 85, 35, 70, 60);
    private static final Temperament HIGH = new Temperament(85, 50, 70, 50, 85);
    private static final Temperament PROUD = new Temperament(50, 15, 88, 30, 20);

    @Test
    void appliesOnlyToPetsMeetingUnbondedStrays() {
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(false, true, false, 0, 0, 3, false, true, 50, PROUD, 65)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, false, false, 0, 0, 3, false, true, 50, PROUD, 65)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, true, 0, 0, 3, false, true, 50, PROUD, 65)));
    }

    @Test
    void existingBondOutweighsTaughtDislike() {
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 16, 0, 3, true, true, 100, PROUD, 75)));
        assertEquals(StrayDislike.Result.NONE, StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 12, 0, 0, false, true, 0, PROUD, 65)));
        double fresh = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 40, PROUD, 65)).distaste();
        double warm = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 8, 0, 3, false, true, 40, PROUD, 65)).distaste();
        assertTrue(warm < fresh);
    }

    @Test
    void kindAndHighNumbersKeepDistanceSilentlyWhileProudOnesSpeak() {
        var kind = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 30, KIND, 50));
        assertEquals(StrayDislike.Style.DISTANCE_ONLY, kind.style());
        assertTrue(kind.keepDistance() >= 3.5);

        var high = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 50, HIGH, 65));
        assertEquals(StrayDislike.Style.DISTANCE_ONLY, high.style());
        assertTrue(high.keepDistance() >= 3.5);

        var proudDirty = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 3, false, true, 40, PROUD, 65));
        assertEquals(StrayDislike.Style.SPEAK, proudDirty.style());
        assertTrue(proudDirty.keepDistance() >= 3.5);

        var proudClean = StrayDislike.weigh(new StrayDislike.Inputs(true, true, false, 0, 0, 0, false, true, 0, PROUD, 62));
        assertEquals(StrayDislike.Style.SPEAK, proudClean.style());
    }

    @Test
    void dirtyStrayWithJunkRaisesDistasteAndDirtyObserverLowersIt() {
        double cleanStray = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 0, false, true, 30, PROUD, 62)).distaste();
        double dirtyJunkStray = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 0, 3, true, true, 30, PROUD, 62)).distaste();
        double dirtyObserver = StrayDislike.weigh(
                new StrayDislike.Inputs(true, true, false, 0, 3, 0, false, true, 30, PROUD, 62)).distaste();
        assertTrue(dirtyJunkStray > cleanStray);
        assertTrue(dirtyObserver < cleanStray);
    }
}
