package io.github.longshou.mcyukkuri.body;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Pure clock boundaries and body-size scaling for remains dissolving in water (user ruling 2026-12-26). */
class RemainsWaterTest {
    @Test
    void adultSizeSoftensAt30sDissolvesAt80sAndVanishesAt120s() {
        assertEquals(RemainsWater.DRY, RemainsWater.stageFor(0));
        assertEquals(RemainsWater.DRY, RemainsWater.stageFor(RemainsWater.SOFTENED_TICKS - 1));
        assertEquals(RemainsWater.SOFTENED, RemainsWater.stageFor(RemainsWater.SOFTENED_TICKS));
        assertEquals(RemainsWater.SOFTENED, RemainsWater.stageFor(RemainsWater.DISSOLVING_TICKS - 1));
        assertEquals(RemainsWater.DISSOLVING, RemainsWater.stageFor(RemainsWater.DISSOLVING_TICKS));
        assertEquals(RemainsWater.DISSOLVING, RemainsWater.stageFor(RemainsWater.GONE_TICKS - 1));
        assertEquals(RemainsWater.GONE, RemainsWater.stageFor(RemainsWater.GONE_TICKS));
        assertEquals(RemainsWater.GONE, RemainsWater.stageFor(RemainsWater.GONE_TICKS * 2));
    }

    @Test
    void smallBodyDissolvesFasterAndLargeBodySlowerWithinClamp() {
        assertEquals(.5f, RemainsWater.sizeFactor(.32f), 1e-6f);
        assertEquals(1.5f, RemainsWater.sizeFactor(2.0f), 1e-6f);
        assertEquals(300, RemainsWater.threshold(RemainsWater.SOFTENED_TICKS, .4f));
        assertEquals(800, RemainsWater.threshold(RemainsWater.DISSOLVING_TICKS, .4f));
        assertEquals(1200, RemainsWater.threshold(RemainsWater.GONE_TICKS, .4f));
        assertEquals(RemainsWater.GONE, RemainsWater.stageFor(1200, .4f));
        assertEquals(RemainsWater.SOFTENED, RemainsWater.stageFor(1200, 1f));
        assertEquals(RemainsWater.SOFTENED, RemainsWater.stageFor(1200, 1.5f));
        assertEquals(3600, RemainsWater.threshold(RemainsWater.GONE_TICKS, 1.5f));
        assertEquals(RemainsWater.DISSOLVING, RemainsWater.stageFor(3599, 1.5f));
        assertEquals(RemainsWater.GONE, RemainsWater.stageFor(3600, 1.5f));
    }

    @Test
    void invalidScaleFallsBackToAdultAndGoneIsNotEdible() {
        for (float bad : new float[]{0f, -1f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertEquals(1f, RemainsWater.sizeFactor(bad), 1e-6f);
            assertEquals(RemainsWater.GONE_TICKS, RemainsWater.threshold(RemainsWater.GONE_TICKS, bad));
        }
        assertEquals("gone", RemainsWater.id(RemainsWater.GONE));
        assertFalse(CorpseFood.edible(6, RemainsRot.FRESH, RemainsWater.GONE));
    }
}
