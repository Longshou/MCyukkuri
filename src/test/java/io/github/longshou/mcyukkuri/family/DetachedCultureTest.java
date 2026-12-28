package io.github.longshou.mcyukkuri.family;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DetachedCultureTest {
    @Test void orangeJuiceSuppliesMuchMoreGrowthThanSugar() {
        int duration = 400;
        assertEquals(40, DetachedCulture.sugarFuel(duration, true));
        assertEquals(400, DetachedCulture.juiceFuel(duration, true));
        assertTrue(DetachedCulture.juiceFuel(duration, true) > DetachedCulture.sugarFuel(duration, true));
        assertEquals(200, DetachedCulture.sugarFuel(duration, false));
        assertEquals(2000, DetachedCulture.juiceFuel(duration, false));
    }

    @Test void orangeJuiceRipensFasterAndClampsAtDuration() {
        int duration = 400;
        int total = 0;
        for (int t = 0; t < 20; t++) total += DetachedCulture.juiceStep(0, duration, t);
        assertEquals(30, total);
        assertEquals(1, DetachedCulture.juiceStep(399, duration, 0));
        assertEquals(0, DetachedCulture.juiceStep(400, duration, 0));
    }

    @Test void orangeJuiceNourishmentAndLiquidHeight() {
        assertFalse(DetachedCulture.juiceNourished(0, 0));
        assertFalse(DetachedCulture.juiceNourished(10, 20));
        assertTrue(DetachedCulture.juiceNourished(20, 20));
        assertTrue(DetachedCulture.juiceNourished(100, 0));
        assertTrue(DetachedCulture.juiceTopUnits(1, false) > DetachedCulture.juiceTopUnits(0, false));
        assertTrue(DetachedCulture.juiceTopUnits(4, false) > DetachedCulture.juiceTopUnits(1, false));
        assertEquals("orange_juice", DetachedCulture.cultureName(true, 100, 10));
        assertEquals("sugar_water", DetachedCulture.cultureName(true, 0, 10));
        assertEquals("dry", DetachedCulture.cultureName(false, 100, 0));
    }

    @Test void liquidLevelsCoverEmptyWaterSugarJuiceAndDraining() {
        assertEquals(DetachedCulture.LiquidKind.EMPTY,
                DetachedCulture.liquidLevel(false, 3, false, 0, 0, 200, 0, 0, 0, 2000, 0).kind());
        assertEquals(DetachedCulture.LiquidKind.EMPTY,
                DetachedCulture.liquidLevel(true, 0, false, 0, 0, 200, 0, 0, 0, 2000, 0).kind());
        assertEquals(DetachedCulture.LiquidKind.EMPTY,
                DetachedCulture.liquidLevel(true, 2, true, 0, 0, 200, 50, 0, 0, 2000, 0).kind());

        var water = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 0, 0, 2000, 0);
        assertEquals(DetachedCulture.LiquidKind.WATER, water.kind());
        assertTrue(water.topUnits() > 1.5f);

        var sugarFull = DetachedCulture.liquidLevel(true, 2, false, 4, 0, 200, 0, 0, 0, 2000, 0);
        var sugarLow = DetachedCulture.liquidLevel(true, 2, false, 0, 50, 200, 40, 0, 0, 2000, 0);
        var sugarSpent = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 40, 0, 0, 2000, 0);
        assertEquals(DetachedCulture.LiquidKind.SUGAR_WATER, sugarFull.kind());
        assertEquals(DetachedCulture.LiquidKind.SUGAR_WATER, sugarLow.kind());
        assertEquals(DetachedCulture.LiquidKind.SUGAR_WATER, sugarSpent.kind());
        assertTrue(sugarFull.topUnits() > water.topUnits());
        assertTrue(sugarLow.topUnits() > sugarSpent.topUnits() && sugarLow.topUnits() < water.topUnits());
        assertTrue(sugarSpent.topUnits() > 0.36f);

        var juice1 = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 1, 0, 2000, 0);
        var juiceStart = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 0, 2000, 2000, 1);
        var juiceMid = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 0, 1000, 2000, 100);
        var juiceDry = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 0, 0, 2000, 200);
        var juice4 = DetachedCulture.liquidLevel(true, 2, false, 0, 0, 200, 0, 4, 0, 2000, 0);
        assertEquals(DetachedCulture.LiquidKind.ORANGE_JUICE, juice1.kind());
        assertEquals(juice1.topUnits(), juiceStart.topUnits(), 0.001f);
        assertTrue(juice4.topUnits() > juice1.topUnits() && juice4.topUnits() <= 3.25f);
        assertTrue(juiceMid.topUnits() > juiceDry.topUnits() && juiceMid.topUnits() < juice1.topUnits());
        assertTrue(juiceDry.topUnits() > 0.36f);
    }
}
