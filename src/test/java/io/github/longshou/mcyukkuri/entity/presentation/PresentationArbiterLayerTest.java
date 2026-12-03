package io.github.longshou.mcyukkuri.entity.presentation;

import static io.github.longshou.mcyukkuri.entity.presentation.PresentationArbiter.PersistentLayer;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Pure precedence of persistent non-goal layers in {@link PresentationArbiter#presentOrdinary}: water beats non-yukkuri seizure, with zero change for ordinary bodies. */
class PresentationArbiterLayerTest {
    private static final boolean[] FLAGS = {false, true};

    @Test void brokenBodyInWaterKeepsWaterLayerNeverSeizure() {
        for (boolean thawing : FLAGS)
            for (boolean onFire : FLAGS)
                for (boolean dying : FLAGS)
                    for (boolean mindGoalRunning : FLAGS)
                        assertEquals(PersistentLayer.WATER,
                                PersistentLayer.select(false, thawing, true, onFire, dying, mindGoalRunning, true),
                                "water beats broken-mind seizure: thawing=" + thawing + " fire=" + onFire + " dying=" + dying + " running=" + mindGoalRunning);
    }

    @Test void brokenBodyResumesSeizureOnLand() {
        assertEquals(PersistentLayer.MIND, PersistentLayer.select(false, false, false, false, false, false, true));
        assertEquals(PersistentLayer.NONE, PersistentLayer.select(false, false, false, false, false, true, true));
        assertEquals(PersistentLayer.COLD_STIFF, PersistentLayer.select(true, false, true, false, false, false, true));
        assertEquals(PersistentLayer.COLD_STIFF, PersistentLayer.select(true, false, false, false, false, false, true));
        assertEquals(PersistentLayer.COLD_THAW, PersistentLayer.select(false, true, false, false, false, false, true));
    }

    @Test void ordinaryBodiesAreUnchangedForEveryFlagCombination() {
        for (boolean coldStiff : FLAGS)
            for (boolean thawing : FLAGS)
                for (boolean inWater : FLAGS)
                    for (boolean onFire : FLAGS)
                        for (boolean dying : FLAGS)
                            for (boolean mindGoalRunning : FLAGS) {
                                PersistentLayer expected = coldStiff ? PersistentLayer.COLD_STIFF
                                        : thawing && !inWater && !onFire && !dying ? PersistentLayer.COLD_THAW
                                        : inWater ? PersistentLayer.WATER
                                        : PersistentLayer.NONE;
                                assertEquals(expected,
                                        PersistentLayer.select(coldStiff, thawing, inWater, onFire, dying, mindGoalRunning, false));
                            }
    }
}
